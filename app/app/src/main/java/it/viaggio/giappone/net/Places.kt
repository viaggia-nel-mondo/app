package it.viaggio.giappone.net

import it.viaggio.giappone.core.*
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject

/**
 * Gli archivi di OpenStreetMap che si offrono a qualsiasi app, senza iscrizione (regole lette il 28/12/2026): dresel.systems, con un archivio per continente, e private.coffee per tutto il mondo.
 * Quello principale, overpass-api.de, è riservato a chi disegna le mappe: https://wiki.openstreetmap.org/wiki/Overpass_API
 */
private fun openArchives(cc: String) = listOfNotNull(Regions.of(cc)?.let { "https://ovp.dresel.systems/api${if (it == "eu") "" else "-$it"}/interpreter" }, "https://overpass.private.coffee/api/interpreter")

/** Luoghi da OpenStreetMap; notorietà, descrizioni in italiano e foto da Wikidata. */
class Places(private val http: Http, private val transit: Transit? = null, private val archives: (String) -> List<String> = ::openArchives, private val patience: Long = 28_000) {
    /** Una condizione sulle mappe: [key] vale uno dei [values], e poi [rest]. Le torri si cercano come torri e poi si guarda se ci si sale: chiedere subito quelle panoramiche costa da solo venti secondi. */
    internal class Pick(val key: String, val values: String, val rest: String = "[name]")
    private fun picks(c: Cat, japan: Boolean) = when (c) {
        Cat.TEMPIO -> listOf(Pick("amenity", "place_of_worship", (if (japan) "[religion~\"^(buddhist|shinto)$\"]" else "") + CARD))
        Cat.MUSEO -> listOf(Pick("tourism", "museum|gallery"))
        Cat.PARCO -> listOf(Pick("leisure", "park|garden|nature_reserve", CARD))
        Cat.PANORAMA -> listOf(Pick("tourism", "viewpoint"), Pick("man_made", "tower", "[\"tower:type\"=observation][name]"))
        Cat.ATTRAZIONE -> listOf(Pick("tourism", "attraction"), Pick("historic", if (japan) "castle" else "castle|monument|archaeological_site", CARD))
        Cat.FAMIGLIA -> listOf(Pick("tourism", "zoo|aquarium|theme_park"), Pick("leisure", "water_park"))
        Cat.SHOPPING -> listOf(Pick("shop", "mall|department_store"), Pick("amenity", "marketplace"))
        Cat.ONSEN -> listOf(Pick("amenity", "public_bath")) + if (japan) emptyList() else listOf(Pick("leisure", "spa|sauna"))
        Cat.CIBO -> listOf(Pick("amenity", "restaurant|fast_food|food_court"))
        Cat.BAR -> listOf(Pick("amenity", "cafe|bar|pub|biergarten"), Pick("shop", "coffee|pastry"))
        Cat.SERVIZI -> listOf(Pick("shop", "convenience", ""), Pick("amenity", "atm|toilets|pharmacy|luggage_locker", ""))
    }
    private fun one(key: String, values: String) = if ('|' in values) "[$key~\"^($values)$\"]" else "[$key=$values]"

    /**
     * La domanda di Esplora e degli itinerari. Per ogni chiave si raccoglie una volta sola tutto ciò che serve in quel raggio, poi si filtra: scritta come un elenco di condizioni l'archivio non finiva entro 40 secondi, così ne bastano da 4 a 15 (28/12/2026).
     * [known]: si parte da ciò che ha una scheda su Wikidata. [food] ha un elenco a parte, prima i più vicini: in centro i locali sono migliaia e non devono togliere posto alle cose da vedere.
     */
    internal fun wide(seen: List<Pair<Pick, Int>>, food: List<Pick>, c: String, radius: Int, known: Boolean): String {
        val s = StringBuilder("[out:json][timeout:40];"); val pick = StringBuilder(); var n = 0
        if (known) for ((r, l) in seen.groupBy { it.second }) {
            s.append("nwr(around:$r,$c)$CARD->.w$n;"); l.groupBy({ it.first.key to it.first.rest }, { it.first.values }).forEach { (k, v) -> pick.append("nwr.w$n${one(k.first, v.joinToString("|"))}${k.second.replace(CARD, "")};") }; n++
        } else for ((k, l) in seen.groupBy { it.first.key to it.second }) {
            s.append("nwr(around:${k.second},$c)${one(k.first, l.joinToString("|") { it.first.values })}->.s$n;")
            l.groupBy({ it.first.rest }, { it.first.values }).let { g -> g.forEach { (rest, v) -> pick.append("nwr.s$n${if (g.size == 1) "" else one(k.first, v.joinToString("|"))}$rest;") } }; n++
        }
        if (pick.isNotEmpty()) s.append("($pick);out center tags ${if (known) 3000 else 1200};")
        if (food.isNotEmpty()) {
            val rings = listOf(300, 1000).filter { it == 300 || it <= radius }; val sets = food.groupBy { it.key }.entries.mapIndexed { i, (k, l) -> s.append("nwr(around:${rings.last()},$c)${one(k, l.joinToString("|") { it.values })}[name]->.f$i;"); "f$i" }
            for (r in rings) s.append(sets.joinToString("", "(", ");out center tags 900;") { if (r == rings.last()) ".$it;" else "nwr.$it(around:$r,$c);" })
        }
        return s.toString()
    }
    /** I negozi particolari di Esplora, prima i più vicini. */
    private suspend fun shops(center: LatLon, radiusM: Int): List<Place> = minOf(radiusM, 3000).let { r -> enrich(fetch(shopQuestion(spot(center), r), Land.of(center))).filter { Geo.km(center, it.pos) * 1000 <= r * 1.15 } }
    internal fun shopQuestion(c: String, radius: Int) = "[out:json][timeout:30];(${Niche.tags.joinToString("") { "nwr(around:$radius,$c)$it;" }})->.o;" + (if (radius > 1000) "nwr.o(around:700,$c);out center tags 200;" else "") + ".o out center tags 400;"
    /** I negozi particolari per gli itinerari: chi scrive i suoi orari, e i generi più rari comunque. Prima i più vicini. */
    suspend fun odd(center: LatLon, radiusM: Int): List<Place> = fetch(oddQuestion(spot(center), radiusM), Land.of(center)).filter { Niche.has(it) && Geo.km(center, it.pos) * 1000 <= radiusM * 1.15 }
    internal fun oddQuestion(c: String, radius: Int): String {
        val (shop, craft) = Niche.tags.map { "nwr(around:$radius,$c)$it" }
        return "[out:json][timeout:30];$shop->.a;$craft[opening_hours]->.b;(nwr.a[opening_hours];nwr.a[shop~\"^(${Niche.rarest})$\"];.b;)->.o;nwr.o(around:${radius / 3},$c);out center tags 250;.o out center tags 500;"
    }
    /** I parchi divertimento raggiungibili in giornata, dal più noto. L'elenco è nell'app: le mappe aggiungono gli orari, e Wikidata dice chi nel frattempo ha chiuso. */
    suspend fun parks(center: LatLon, km: Double = PARK_KM): List<Place> = detail(withContext(Dispatchers.IO) { Fame.parks(center, km).take(PARKS) }, Land.of(center), setOf(Cat.FAMIGLIA))
    /** Gli stessi, subito e senza rete. */
    fun parksNow(center: LatLon, km: Double = PARK_KM): List<Place> = Fame.parks(center, km).take(PARKS).map(::card)
    /** Centro arrotondato a circa 200 m: spostandosi di poco si riusa la cache. */
    private fun spot(p: LatLon) = "%.3f,%.3f".format(java.util.Locale.US, Math.round(p.lat * 500) / 500.0, Math.round(p.lon * 500) / 500.0)
    /** Ciò che ha trovato Esplora. [missed]: i generi per cui manca una risposta, e [why] il motivo. */
    class View(val list: List<Place>, val missed: Set<Cat>, val why: IOException?)
    /**
     * Esplora. Le cose da vedere, i locali, i servizi e i negozi particolari sono domande separate, due per volta: chieste insieme a Milano duravano 37 secondi, e l'app si arrendeva prima (29/12/2026).
     * Così ciò che arriva si vede subito, chi tarda non toglie il resto, e accendendo o spegnendo un genere si richiede solo ciò che manca. [sofar]: l'elenco man mano che cresce.
     */
    suspend fun explore(center: LatLon, radiusM: Int, cats: Set<Cat>, sofar: suspend (List<Place>) -> Unit = {}): View = coroutineScope {
        val asks = ArrayList<Pair<Set<Cat>, suspend () -> List<Place>>>()
        for (group in groups) {
            val want = group.filter { it in cats }.toSet(); if (want.isEmpty()) continue
            // I locali costano poco e si chiedono sempre insieme. Delle cose da vedere si chiede solo ciò che serve, a meno che la risposta per tutte ci sia già o stia arrivando.
            val ask = if (want.any { it.food } || known(question(center, radiusM, group))) group else want
            asks += Pair(want) { around(center, radiusM, ask).filter { it.cat in want || it.cat !in group } }
        }
        if (Cat.SHOPPING in cats) asks += Pair(setOf(Cat.SHOPPING)) { shops(center, radiusM) }
        val door = Semaphore(2); val turn = Mutex(); val all = LinkedHashMap<String, Place>(); val missed = LinkedHashSet<Cat>(); var why: IOException? = null
        asks.map { (c, ask) -> launch {
            try { val l = door.withPermit { ask() }; turn.withLock { l.forEach { all.putIfAbsent(it.wikidata ?: it.id, it) }; sofar(all.values.toList()) } }
            catch (e: IOException) { turn.withLock { missed += c; why = why ?: e } }
        } }.joinAll()
        View(all.values.toList(), missed, why)
    }
    private val groups = listOf(Cat.entries.filter { it.sight }.toSet(), Cat.entries.filter { it.food }.toSet()) + Cat.entries.filter { !it.sight && !it.food }.map(::setOf)
    /** [known]: solo luoghi con una scheda su Wikidata. Serve per cercare lontano senza ricevere migliaia di voci minori. */
    suspend fun around(center: LatLon, radiusM: Int, cats: Set<Cat>, known: Boolean = false, patient: Boolean = false): List<Place> =
        enrich(fetch(question(center, radiusM, cats, known), Land.of(center), if (patient) 12_000 else 6000), patient).filter { Geo.km(center, it.pos) * 1000 <= radiusM * 1.15 }
    private fun question(center: LatLon, radiusM: Int, cats: Set<Cat>, known: Boolean = false): String {
        val land = Land.of(center); val (food, seen) = cats.sorted().partition { it.food }
        val body = seen.flatMap { cat -> val r = if (cat.sight || known) radiusM else minOf(radiusM, if (cat == Cat.ONSEN || cat == Cat.SHOPPING) 3000 else 1000); picks(cat, land.japan).map { it to r } }
        return wide(body, food.flatMap { picks(it, land.japan) }, spot(center), radiusM, known)
    }

    /**
     * Per i programmi. Si parte dai luoghi più noti, che l'app conosce già ([Fame]): in una città grande bastano e avanzano, e alle mappe si chiedono solo i loro orari. Guardare tutto ciò che c'è a Londra o a Parigi costa all'archivio mezzo minuto, e a volte non ce la fa.
     * Se quelli noti sono meno di [need] si guardano anche le mappe: nelle città piccole è una domanda leggera. [far]: anche i famosissimi appena fuori città. [likes]: generi scelti da chi viaggia, da cercare comunque. [parksKm]: fin dove guardare per i parchi divertimento, che quasi mai sono in città.
     */
    suspend fun sights(center: LatLon, radiusM: Int, cats: Set<Cat>, known: Boolean = false, need: Int = 40, far: Boolean = false, likes: Set<Cat> = emptySet(), parksKm: Double = 0.0): List<Place> = coroutineScope {
        val spots = withContext(Dispatchers.IO) { Fame.near(center, radiusM / 1000.0, if (far) FAR_FAME else radiusM / 1000.0) }.filter { it.cat in cats }.take(TOP); val enough = spots.size >= need
        val parks = if (parksKm > 0) withContext(Dispatchers.IO) { Fame.parks(center, parksKm) }.filter { p -> spots.none { it.id == p.id } }.take(PARKS) else emptyList()
        val rare = if (enough) likes.filter { c -> c in cats && spots.count { it.cat == c } < 4 }.toSet() else emptySet()
        val extra = async { if (rare.isEmpty()) emptyList() else try { around(center, minOf(radiusM, 5000), rare) } catch (_: ServiceException) { emptyList() } }
        val best = detail(parks + spots, Land.of(center), cats)
        if (enough && best.size - parks.size >= need * 3 / 4) return@coroutineScope best + extra.await().filter { p -> best.none { it.twin(p) } }
        val maps = try { around(center, radiusM, cats, known, patient = true) } catch (e: ServiceException) { if (best.size < 12) throw e; return@coroutineScope best }
        val have = maps.mapNotNull { it.wikidata }.toSet()
        // Senza sapere quanto sono noti, tutti i luoghi sembrano uguali: meglio fermarsi e riprovare che proporne di qualsiasi.
        if (known && best.isEmpty() && have.size >= 20 && have.count { !cards.containsKey(it) } > have.size / 4) throw ServiceException("La ricerca dei luoghi non risponde. Riprova tra qualche minuto.")
        merge(maps, best.associateBy { it.wikidata }) + best.filter { it.wikidata !in have }.map { p ->
            // Gli orari si conoscono solo dalle mappe: li prende dalla voce dello stesso luogo, se c'è.
            if (p.hours != null) p else maps.firstOrNull { it.hours != null && it.cat == p.cat && Match.overlap(it, p) }?.let { p.copy(hours = it.hours, website = it.website) } ?: p
        }
    }
    /** Chi è rimasto senza scheda prende quella dell'elenco dei noti: San Paolo a Londra non deve valere quanto una galleria qualsiasi. */
    internal fun merge(maps: List<Place>, top: Map<String?, Place>): List<Place> = maps.map { p ->
        if (p.fame > 0 || p.wikidata == null) p else top[p.wikidata]?.let { f -> p.copy(name = f.name, description = f.description ?: p.description, image = f.image, fame = f.fame) } ?: p
    }

    /** Le risposte che arrivano tardi non si buttano: chi le aspettava va avanti, ma restano sul telefono per la prossima volta. */
    private val late = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private suspend fun <T> soon(ms: Long, block: suspend () -> T): T? = late.async { try { block() } catch (_: IOException) { null } catch (_: org.json.JSONException) { null } }.let { d -> withTimeoutOrNull(ms) { d.await() } }
    private fun card(s: Fame.Spot) = Place("wd/${s.id}", s.name.replaceFirstChar { it.uppercase() }, "", s.cat, s.pos, description = s.desc.let { if (it.startsWith("~")) Describe.italian(it.drop(1)) else it }.ifEmpty { null }, image = s.photo, wikidata = s.id, fame = s.fame)
    /** Nome, descrizione e foto li ha l'elenco dell'app. Wikidata dice se nel frattempo un luogo ha chiuso, le mappe gli orari dei più noti: si aspettano per qualche secondo, poi si fa con quello che c'è. */
    private suspend fun detail(spots: List<Fame.Spot>, land: Land, cats: Set<Cat>): List<Place> = if (spots.isEmpty()) emptyList() else coroutineScope {
        val tags = spots.take(MOST).map { it.id }.sorted().chunked(MOST / 2).map { ids -> async { soon(12_000) { codes(ids, land) }.orEmpty() } }
        val own = spots.map(::card)
        val l = soon(7000) { enrich(own) } ?: own
        join(spots, l, tags.awaitAll().fold(emptyMap()) { a, b -> a + b }, land, cats)
    }
    /** I luoghi noti intorno a un punto che sono già nell'app: subito e senza rete, ma senza orari. */
    suspend fun now(center: LatLon, km: Double, cats: Set<Cat>): List<Place> = withContext(Dispatchers.IO) { Fame.near(center, km).filter { it.cat in cats }.take(TOP).map(::card) }
    /** Gli orari di chi ancora non li ha, chiesti tutti insieme. Se le mappe non rispondono presto si resta con quello che c'è. */
    suspend fun timed(l: List<Place>): List<Place> {
        val ids = l.filter { it.hours == null }.mapNotNull { it.wikidata }.distinct().sorted().take(MOST / 2); if (ids.isEmpty()) return l
        val tags = soon(12_000) { codes(ids, Land.of(l[0].pos)) } ?: return l
        return l.map { p ->
            fun tag(k: String) = tags[p.wikidata].orEmpty().firstNotNullOfOrNull { it.getJSONObject("tags").str(k) }
            if (p.hours != null || p.wikidata == null) p else p.copy(hours = tag("opening_hours"), website = p.website ?: tag("website") ?: tag("contact:website"))
        }
    }
    /** Le voci delle mappe con questi codici di Wikidata, dovunque siano: trenta codici costano qualche secondo. */
    private suspend fun codes(ids: List<String>, land: Land): Map<String, List<JSONObject>> =
        elements("[out:json][timeout:25];(" + ids.joinToString("") { "nwr[wikidata=$it];" } + ");out center tags;", land.code).filter { it.has("tags") }.groupBy { it.getJSONObject("tags").optString("wikidata") }
    /** Le mappe sanno orari, sito e nome sul posto. Chi nel frattempo ha chiuso resta fuori, e di due nomi per gli stessi scavi se ne tiene uno. */
    internal fun join(spots: List<Fame.Spot>, cards: List<Place>, tags: Map<String, List<JSONObject>>, land: Land, cats: Set<Cat>): List<Place> {
        val kept = ArrayList<Pair<Fame.Spot, String>>()
        return cards.mapIndexedNotNull { i, p ->
            if (p.name.isBlank() || p.fame == 0 || kept.any { (s, n) -> Fame.oneVisit(s, n, spots[i], p.name) }) return@mapIndexedNotNull null; kept += spots[i] to p.name
            val l = tags[p.wikidata].orEmpty(); val own = l.firstNotNullOfOrNull { parse(it, land) }; fun tag(k: String) = l.firstNotNullOfOrNull { it.getJSONObject("tags").str(k) }
            val q = p.copy(hours = tag("opening_hours"), website = tag("website") ?: tag("contact:website"))
            if (own == null) q else q.copy(id = own.id, localName = own.localName.ifBlank { p.localName }, cat = own.cat.takeIf { it in cats } ?: p.cat, pos = own.pos, fee = own.fee)
        }.distinctBy { it.id }
    }
    /** Attrazioni note vicino a ciascuna fermata, per proporre dove scendere lungo il viaggio. */
    suspend fun nearStops(stops: List<LatLon>, radiusM: Int = 2000): List<Place> {
        val near = stops.joinToString("") { s -> "nwr(around:$radiusM,%.4f,%.4f)$CARD;".format(java.util.Locale.US, s.lat, s.lon) }; val faith = if (stops.all(Geo::inJapan)) "[religion~\"^(buddhist|shinto)$\"]" else ""
        return enrich(fetch("[out:json][timeout:40];($near)->.w;(nwr.w[tourism~\"^(museum|attraction|zoo|aquarium|theme_park)$\"];nwr.w[historic=castle];nwr.w[leisure=garden];nwr.w[amenity=place_of_worship]$faith[wikipedia];);out center tags 1200;", stops.firstOrNull()?.let(Land::of) ?: Land.now))
    }

    /** Scheda di OpenStreetMap (orari, sito, foto) per luoghi già trovati per nome. Chi non ha riscontro resta com'è. */
    suspend fun complete(list: List<Place>): Map<String, Place> {
        val out = HashMap<String, Place>()
        for (part in list.chunked(15)) {
            val near = part.joinToString("") { p -> "nwr(around:250,%.4f,%.4f)[name];".format(java.util.Locale.US, p.pos.lat, p.pos.lon) }
            val all = enrich(fetch("[out:json][timeout:40];($near)->.n;(" + listOf("tourism", "historic", "leisure", "amenity", "shop").joinToString("") { "nwr.n[$it];" } + ");out center tags 1500;", Land.of(part[0].pos)))
            for (p in part) all.filter { Geo.km(it.pos, p.pos) < .4 }.map { maxOf(Match.score(p.name, it.name), Match.score(p.name, it.localName), if (p.localName.isBlank()) 0.0 else Match.score(p.localName, it.localName)) to it }
                .filter { it.first >= .75 }.maxWithOrNull(compareBy({ it.first }, { it.second.fame }))?.second?.let { o ->
                    out[p.id] = p.copy(localName = p.localName.ifBlank { o.localName }, cat = if (o.cat == Cat.SERVIZI) p.cat else o.cat, hours = o.hours, fee = o.fee, website = o.website, wikidata = o.wikidata, description = o.description, image = o.image, fame = o.fame)
                }
        }
        return out
    }

    private suspend fun fetch(q: String, land: Land, wait: Long = 6000): List<Place> = elements(q, land.code, wait).mapNotNull { parse(it, land) }.distinctBy { it.wikidata ?: it.id }
    /** Una domanda in corso, e quanti la aspettano. */
    private class Flight { val waiting = AtomicInteger(); lateinit var job: Deferred<List<JSONObject>> }
    private val flights = ConcurrentHashMap<String, Flight>()
    /** Se la risposta c'è già, o sta arrivando. */
    private fun known(q: String) = flights.containsKey(q) || http.has(mapOf("data" to q), KEEP)
    /**
     * Chi fa una domanda già in corso aspetta la stessa risposta: l'archivio continua a lavorare anche se lo si lascia, e a chi gliela rifà uguale risponde con un errore (visto il 29/12/2026).
     * Per questo nemmeno chi si stanca la interrompe: quando arriva resta sul telefono, e al "Riprova" è già lì. [wait]: dopo quanto chiedere anche al secondo archivio. Per un itinerario le domande sono grosse e la risposta giusta arriva più tardi.
     */
    private suspend fun elements(q: String, cc: String, wait: Long = 6000): List<JSONObject> {
        val f = flights.compute(q) { _, old -> (old ?: Flight().also { n -> n.job = late.async { try { ask(q, cc, wait) { n.waiting.get() > 0 } } finally { flights.remove(q, n) } } }).also { it.waiting.incrementAndGet() } }!!
        return try { withTimeoutOrNull(if (wait > 8000) 60_000 else patience) { f.job.await() } ?: throw http.slow("OpenStreetMap") } finally { f.waiting.decrementAndGet() }
    }
    private suspend fun ask(q: String, cc: String, wait: Long, wanted: () -> Boolean): List<JSONObject> {
        // Un archivio può rispondere "tempo scaduto" con un elenco vuoto o a metà. E un continente può non comprendere un'isola lontana: il suo "niente" da solo non basta.
        val o = try { JSONObject(http.race(archives(cc), mapOf("data" to q), "OpenStreetMap", KEEP, wait, if (wait > 8000) 60_000 else 8000, if (wait > 8000) 60_000 else 45_000, wanted) { u, t -> t.trimStart().startsWith("{") && !broken(t) && ("private.coffee" in u || "\"type\"" in t) }) }
            catch (_: JSONException) { throw ServiceException("La ricerca dei luoghi non risponde. Riprova più tardi.") }
        if (broken(o.optString("remark"))) throw ServiceException("La ricerca dei luoghi ci mette troppo. Riprova tra poco.")
        return o.optJSONArray("elements").objects()
    }
    private fun broken(s: String) = "runtime error" in s

    // ---------------------------------------------------------------- uscite delle stazioni
    /** Le uscite intorno ad alcune stazioni, e le vie su cui sbucano: a Milano non hanno un numero. Si chiede con il punto delle stazioni, mai con quello di chi viaggia. */
    suspend fun gates(stations: List<LatLon>): List<Gate> = if (stations.isEmpty()) emptyList() else elements(gateQuestion(stations), Land.of(stations[0]).code).let(::gatesOf)
    internal fun gateQuestion(stations: List<LatLon>): String {
        val doors = stations.map { "%.3f,%.3f".format(java.util.Locale.US, it.lat, it.lon) }.distinct().sorted().joinToString("") { p -> "node(around:400,$p)[railway~\"^(subway_entrance|train_station_entrance)$\"];" }
        return "[out:json][timeout:20];($doors)->.e;.e out;way(around.e:35)[highway][highway!~\"^(footway|steps|corridor|path|elevator|cycleway|service|proposed|construction)$\"][name];out tags geom;"
    }
    internal fun gatesOf(l: List<JSONObject>): List<Gate> {
        val roads = l.filter { it.optString("type") == "way" }.mapNotNull { w ->
            // Il sottopasso che porta alla stazione non è la via su cui si esce.
            val n = w.optJSONObject("tags")?.str("name")?.takeUnless { it.contains("sottopass", true) } ?: return@mapNotNull null
            n to w.optJSONArray("geometry").objects().map { LatLon(it.getDouble("lat"), it.getDouble("lon")) }.ifEmpty { return@mapNotNull null }
        }
        return Gates.named(l.filter { it.optString("type") == "node" && it.optJSONObject("tags")?.has("railway") == true }.map { o ->
            val g = o.getJSONObject("tags"); Gate(LatLon(o.getDouble("lat"), o.getDouble("lon")), g.str("ref").orEmpty(), g.str("name").orEmpty(), (g.str("name:en") ?: g.str("name:ja-Latn") ?: g.str("name:ja_rm")).orEmpty(), g.optString("highway") == "elevator" || g.optString("elevator") == "yes")
        }, roads)
    }

    // ---------------------------------------------------------------- "Cercami…"
    /** Ciò che ha trovato una ricerca a parole: [reach] fin dove si è guardato, in metri; [named] se ha trovato proprio quel nome; [keep] ciò che serve anche altrove quando manca internet; [short] se viene dalla riserva, con meno luoghi e senza orari. */
    class Haul(val list: List<Place>, val reach: Int, val named: Boolean, val keep: List<Place>, val short: Boolean = false)

    /** "Cercami ramen": ciò che c'è intorno ad [at], allargando da solo finché si trova qualcosa. [past]: metri già guardati, per cercare più lontano. */
    suspend fun find(a: Seek.Ask, at: LatLon, past: Int = 0, sofar: (Haul) -> Unit = {}): Haul {
        val land = Land.of(at)
        if (a.name.isNotEmpty()) {
            val l = try { named(a, at, land) } catch (e: IOException) { if (a.things.isEmpty()) throw e; emptyList() }
            if (l.isNotEmpty() || a.things.isEmpty()) return Haul(l, a.within ?: 0, true, emptyList())
        }
        a.things.singleOrNull()?.takeIf { it.signs.isNotEmpty() && past == 0 }?.let { t ->
            val l = try { signs(t, at, a.within ?: (FAR_KM * 1000).toInt(), land) } catch (_: IOException) { emptyList() }; if (l.isNotEmpty()) return Haul(l, a.reach.last(), false, emptyList())
        }
        // I parchi divertimento l'app li conosce già: quelli grandi, che sono quasi sempre fuori città, si trovano al primo colpo.
        val parks = if (past == 0 && a.diet.isEmpty() && a.things.any { it.label == Seek.PARKS }) withContext(Dispatchers.IO) { Fame.parks(at, (a.within ?: a.reach.last()) / 1000.0) }.map(::card) else emptyList()
        fun plus(l: List<Pair<Place, Boolean>>) = l + parks.filter { p -> l.none { (q, _) -> Match.overlap(q, p) || Geo.km(q.pos, p.pos) < 3 && Match.score(p.name, q.name) >= .8 } }.map { it to true }
        val steps = a.reach.filter { it > past }.ifEmpty { listOf(a.reach.last()) }.let { l -> if (a.diet.isNotEmpty() && l.size > 2) l.drop(1) else l }; var got = emptyList<Pair<Place, Boolean>>(); var reach = steps[0]
        for (r in steps) {
            reach = r
            // Con gli archivi fermi c'è Photon, che dà i più vicini di un tipo; se si era già trovato qualcosa, basta quello.
            try { got = plus(kinds(a, at, r, land)) } catch (e: ServiceException) { if (got.isNotEmpty()) break; val l = plus(spare(a, at, a.reach.last(), land).map { it to false }).map { it.first }; if (l.isEmpty()) throw e; return Haul(l, a.reach.last(), false, emptyList(), short = true) }
            // Una cosa rara di cui ce ne sono tre in zona è trovata, e di uno zoo ne basta uno: guardare tutta la regione costa mezzo minuto, e c'è "Cerca più lontano".
            if (got.size >= if (r <= 2000) 6 else if (r < 12000) 3 else 1) break
            if (got.isNotEmpty() && r != steps.last()) sofar(Haul(got.map { it.first }, r, false, emptyList()))
        }
        return Haul(got.map { it.first }, reach, false, got.filter { it.second }.map { it.first })
    }
    /** Foto, descrizioni e notorietà: arrivano dopo, così l'elenco compare subito. */
    suspend fun dress(l: List<Place>): List<Place> = if (l.none { it.wikidata != null }) l else enrich(l).mapIndexed { i, p ->
        // Di una farmacia conta che è una farmacia, non quello che ne dice l'enciclopedia; e un quartiere resta un quartiere.
        val old = l[i]; if (old.cat == Cat.SERVIZI) p.copy(description = old.description) else if (old.id.startsWith("way/") || old.id.startsWith("node/") || old.id.startsWith("relation/")) p else old
    }

    /** Ciò che si riconosce solo dall'insegna, come i caffè con i gatti: sulle mappe sono caffè qualsiasi. Si cercano le parole che ci scrivono sopra. */
    private suspend fun signs(t: Seek.Thing, at: LatLon, radius: Int, land: Land): List<Place> {
        val hits = t.signs.flatMap { w -> try { photon(w, at, 14) } catch (e: IOException) { instead(e, w, at) } }
            .distinctBy { it.optString("type") + it.optLong("id") }.filter { Geo.km(at, LatLon(it.getDouble("lat"), it.getDouble("lon"))) * 1000 < radius && it.getJSONObject("tags").let { g -> g.has("amenity") || g.has("shop") || g.has("leisure") || g.has("tourism") } }
        val full = full(hits, land)
        return hits.mapNotNull { h -> val o = full[h.optString("type") + h.optLong("id")]?.takeIf { it.has("tags") } ?: h; val g = o.getJSONObject("tags"); val m = tagsOf(g); if (m.filterKeys { "name" in it }.values.any { t.rx!!.containsMatchIn(it) }) wide(o, g, m, land, t)?.let { it to false } else null }.let(::single).map { it.first }
    }
    /** Ciò che si chiama così vicino ad [at], o nel mondo. */
    private suspend fun photon(name: String, at: LatLon?, zoom: Int): List<JSONObject> {
        val here = at?.let { "&lat=%.3f&lon=%.3f&zoom=$zoom&location_bias_scale=0.1&limit=40&lang=en".format(java.util.Locale.US, it.lat, it.lon) } ?: "&limit=8&lang=en"
        return http.legible("Photon") { JSONObject(http.get("https://photon.komoot.io/api/?q=${java.net.URLEncoder.encode(name, "UTF-8")}$here", "Photon", 60 * 24 * 7)).optJSONArray("features").objects().mapNotNull(::hit) }
    }
    /** La riserva di [photon] quando tace: il servizio dei mezzi. Se manca anche lui vale l'errore di prima. */
    private suspend fun instead(e: IOException, name: String, at: LatLon?): List<JSONObject> = try { transit?.named(name, at) } catch (_: IOException) { null } ?: throw e
    /** Le etichette complete dei risultati trovati per nome. Se le mappe non rispondono restano nome e posizione. */
    private suspend fun full(hits: List<JSONObject>, land: Land): Map<String, JSONObject> = if (hits.isEmpty()) emptyMap() else try {
        elements("[out:json][timeout:20];(" + hits.groupBy { it.optString("type") }.entries.joinToString("") { (t, l) -> "$t(id:${l.joinToString(",") { it.optLong("id").toString() }});" } + ");out center tags;", land.code).associateBy { it.optString("type") + it.optLong("id") }
    } catch (_: ServiceException) { emptyMap() }

    /** La riserva: i più vicini di quel tipo secondo Photon. Non conosce orari né cucine, quindi per un piatto si cerca il suo nome sulle insegne. */
    private suspend fun spare(a: Seek.Ask, at: LatLon, radius: Int, land: Land): List<Place> {
        if (a.diet.isNotEmpty()) return emptyList()
        val at2 = "lat=%.3f&lon=%.3f&limit=50&lang=en".format(java.util.Locale.US, at.lat, at.lon)
        return a.things.flatMap { t ->
            val food = listOf("restaurant", "fast_food", "cafe", "bar", "pub").joinToString("") { "&osm_tag=amenity:$it" }
            val dish = t.tags.any { it.startsWith(Seek.EAT) }
            listOfNotNull(if (t.kinds.isNotEmpty()) "reverse?$at2&radius=${radius / 1000.0}" + t.kinds.joinToString("") { "&osm_tag=$it" } else null, if (dish) "api/?q=${java.net.URLEncoder.encode(t.words[0], "UTF-8")}&$at2&zoom=16&location_bias_scale=0.1$food" else null)
                .flatMap { u -> http.legible("Photon") { JSONObject(http.get("https://photon.komoot.io/$u", "Photon", 60 * 24)).optJSONArray("features").objects().mapNotNull(::hit) } }.mapNotNull { h -> val g = h.getJSONObject("tags"); wide(h, g, tagsOf(g), land, t) }
        }.filter { Geo.km(at, it.pos) * 1000 <= radius }.map { it to false }.let(::single).map { it.first }
    }
    /** Un risultato di Photon scritto come quelli degli archivi. */
    private fun hit(f: JSONObject): JSONObject? {
        val p = f.optJSONObject("properties") ?: return null; val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return null
        val type = when (p.optString("osm_type")) { "N" -> "node"; "W" -> "way"; "R" -> "relation"; else -> return null }
        return JSONObject().put("type", type).put("id", p.optLong("osm_id")).put("lat", c.getDouble(1)).put("lon", c.getDouble(0)).put("tags", JSONObject().putOpt("name", p.str("name")).put(p.optString("osm_key").ifEmpty { "place" }, p.optString("osm_value")))
    }
    private fun tagsOf(t: JSONObject): Map<String, String> = t.keys().asSequence().associateWith { t.optString(it) }

    /**
     * La domanda per gli archivi. Prima si raccolgono i candidati in un colpo solo, poi si filtrano: rifare tutto per ogni filtro e per ogni cerchio costa da due a dieci volte tanto (misurato il 28/12/2026: i templi di Kyoto in 9 secondi invece che in più di 44).
     * L'archivio non dà i più vicini, ma i primi del suo elenco: con cerchi via via più larghi quelli vicini ci sono sempre. [areas]: anche ciò che sulla mappa è un insieme di pezzi, come un parco.
     */
    internal fun question(tags: List<String>, areas: Boolean, c: String, radius: Int, diet: List<Seek.Diet> = emptyList()): String {
        val what = if (areas) "nwr" else "nw"; val here = "(around:$radius,$c)"; val first = StringBuilder(); val pick = StringBuilder(); var n = 0
        if (diet.isNotEmpty()) {
            // Chi segna le opzioni vegane o senza glutine è poca gente: si parte da lì, e poi si guarda che cosa cucina.
            fun only(d: Seek.Diet, from: String) = "($what$from[\"${d.tag}\"~\"^(yes|only)$\"];$what$from[cuisine~\"${d.tag.substringAfter(':')}\",i];)->.d;"
            first.append(only(diet[0], here)); diet.drop(1).forEach { first.append(only(it, ".d")) }; tags.forEach { pick.append("$what.d$it;") }
        } else for ((k, l) in tags.groupBy { t -> if (t.startsWith("[shop")) "[shop]" else Seek.head(t) }) {
            val key = if (l.size == 1) Seek.head(l[0]) else k
            if (l.size == 1 && l[0] == key) pick.append("$what$here$key;")
            else { val s = "s${n++}"; first.append("$what$here$key->.$s;"); l.forEach { t -> pick.append("$what.$s${t.removePrefix(key)};") } }
        }
        return "[out:json][timeout:20];$first($pick)->.a;" + listOf(radius / 8, radius / 3).filter { it >= 100 }.joinToString("") { "$what.a(around:$it,$c);out center tags 350;" } + ".a out center tags 250;"
    }
    /** Vero accanto a ogni luogo che Esplora conosce già di suo. */
    private suspend fun kinds(a: Seek.Ask, at: LatLon, radius: Int, land: Land): List<Pair<Place, Boolean>> {
        val c = "%.3f,%.3f".format(java.util.Locale.US, at.lat, at.lon)
        val tags = a.things.flatMap { it.tags }.distinct()
        return elements(question(tags, a.things.any { !it.cat.food && it.reach[0] >= 1200 }, c, radius, a.diet), land.code).distinctBy { it.optString("type") + it.optLong("id") }.mapNotNull { o ->
            val t = o.optJSONObject("tags") ?: return@mapNotNull null; val m = tagsOf(t)
            val sign = listOfNotNull(m["name"], m["name:en"]).joinToString(" "); val thing = a.things.firstOrNull { it.has(m) } ?: a.things.first()
            if (thing.no?.containsMatchIn(sign) == true && m["cuisine"].orEmpty().split(';').none { it.trim() == Seek.plain(thing.label) }) return@mapNotNull null
            if (m["access"] in setOf("private", "no") || m["disused"] == "yes" || m["abandoned"] == "yes") return@mapNotNull null
            if (thing.label == Niche.LABEL && Niche.chain(m)) return@mapNotNull null
            wide(o, t, m, land, thing)?.let { it to (category(t) != null) }
        }.filter { (p, _) -> Geo.km(at, p.pos) * 1000 <= radius * 1.1 }.let(::single)
    }
    /** Lo stesso posto segnato due volte, come punto e come edificio: ne basta uno. */
    private fun single(l: List<Pair<Place, Boolean>>): List<Pair<Place, Boolean>> {
        val seen = HashMap<String, MutableList<Place>>()
        return l.sortedByDescending { (p, _) -> listOf(p.hours, p.website, p.description, p.wikidata).count { it != null } }.filter { (p, _) ->
            val same = seen.getOrPut(p.name.lowercase() + "|" + p.localName) { ArrayList() }; val near = if (p.cat == Cat.SERVIZI && p.localName.isBlank()) .008 else .06
            if (same.any { Geo.km(it.pos, p.pos) < near }) false else { same += p; true }
        }
    }

    /** Un nome proprio: Photon conosce anche quelli in altre lingue e perdona gli errori, le mappe aggiungono orari e tipo. [near] falso: qui intorno non c'è, si prendono i più conosciuti del mondo. */
    private suspend fun named(a: Seek.Ask, at: LatLon, here: Land, near: Boolean = true): List<Place> {
        val hits = try { photon(a.name, at.takeIf { near }, 16) } catch (e: IOException) {
            // Il servizio dei mezzi non sa che cosa è famoso: per i posti lontani c'è prima il nostro elenco.
            if (!near) withContext(Dispatchers.IO) { Fame.named(a.name) }.let { l -> if (l.isNotEmpty()) return l.map(::card) }
            instead(e, a.name, at.takeIf { near })
        }.filter { it.getJSONObject("tags").has("name") }.distinctBy { it.optString("type") + it.optLong("id") }
        if (hits.isEmpty()) return emptyList()
        val land = if (near) here else Land.of(LatLon(hits[0].getDouble("lat"), hits[0].getDouble("lon")))
        val full = full(hits, land)
        val want = a.rest.ifEmpty { a.name }; val whole = Seek.plain(a.name); val exact = HashSet<String>(); val asked = HashSet<String>()
        val l = hits.mapNotNull { h ->
            val o = full[h.optString("type") + h.optLong("id")]?.takeIf { it.has("tags") } ?: h; val t = o.getJSONObject("tags"); val m = tagsOf(t)
            val names = m.filter { (k, _) -> k == "name" || k.startsWith("name:") || "_name" in k || k.startsWith("brand") && "wiki" !in k }.values + h.getJSONObject("tags").optString("name")
            if (names.none { Seek.match(want, it) >= .99 }) return@mapNotNull null
            // Il quartiere o la stazione che si chiamano proprio così vengono prima dei negozi che ne portano il nome.
            val area = "place" in m || m["railway"] == "station" || m["boundary"] == "administrative"; val road = "highway" in m && m["highway"] != "bus_stop"
            val same = names.any { Seek.plain(it) == whole }; val rank = if (area && same) 0 else if (area || road || m.keys.none { it in poi }) 2 else 1
            val thing = a.things.firstOrNull { it.has(m) }; wide(o, t, m, land, thing)?.let { if (same) exact += it.id; if (thing != null) asked += it.id; rank to it }
        }
        // Le vie e i palazzi contano solo se non c'è altro: "Starbucks" è un caffè, non la fermata del bus lì davanti.
        val best = if (l.any { it.first < 2 && Geo.km(at, it.second.pos) < FAR_KM }) l.filter { it.first < 2 } else l
        // Lontano da qui conta la fama: la Torre di Pisa, non le pizzerie che si chiamano così. Di una catena di negozi, che non ha un posto famoso, valgono i più vicini.
        if (!near) return best.filter { it.second.wikidata != null || full.isEmpty() }.sortedWith(compareBy({ it.first == 2 }, { it.second.id !in exact })).map { it.second }.distinctBy { it.wikidata ?: it.id }.take(5)
        val close = best.filter { Geo.km(at, it.second.pos) < (a.within?.div(1000.0) ?: FAR_KM) }
        if (close.isEmpty()) return if (a.within != null) emptyList() else named(a, at, here, false).ifEmpty { best.sortedBy { Geo.km(at, it.second.pos) }.take(5).map { it.second } }
        val one = single(close.map { it.second to false }).mapTo(HashSet()) { it.first.id }
        // "Museo Ghibli": prima i musei, poi l'orologio che porta quel nome.
        return close.sortedWith(compareBy({ it.first != 0 }, { a.things.isNotEmpty() && it.second.id !in asked }, { Geo.km(at, it.second.pos) })).map { it.second }.filter { it.id in one }.distinctBy { it.wikidata ?: it.id }
    }
    private val poi = setOf("shop", "amenity", "tourism", "leisure", "historic", "natural", "craft", "office", "attraction", "man_made", "healthcare", "aeroway")

    /** Come [parse], ma per ciò che si è cercato a parole: valgono anche lavanderie, fontanelle e tutto ciò che non è un luogo da visitare. */
    private fun wide(o: JSONObject, t: JSONObject, m: Map<String, String>, land: Land, wanted: Seek.Thing?): Place? {
        val c = o.optJSONObject("center") ?: o; if (!c.has("lat")) return null
        val kind = wanted ?: Seek.kind(m); val service = kind?.cat == Cat.SERVIZI
        val cat = if (service) Cat.SERVIZI else category(t) ?: kind?.cat ?: if ("shop" in m || "craft" in m) Cat.SHOPPING else if (listOf("tourism", "historic", "leisure", "place", "attraction", "natural").any { it in m }) Cat.ATTRAZIONE else Cat.SERVIZI
        val local = m["name"].orEmpty(); val latin = local.isNotEmpty() && local.none { it.isLetter() && it.code > 0x24F }
        val label = if (m["railway"] == "subway_entrance") "Ingresso della metro" else kind?.one ?: when (m["place"]) { "city", "town" -> "Città"; "village", "hamlet" -> "Paese"; "island", "islet" -> "Isola"; null -> if ("highway" in m) "Strada" else if ("building" in m) "Edificio" else null; else -> "Quartiere" }
        val owner = listOf("brand:en", "operator:en", "brand", "operator").firstNotNullOfOrNull { k -> m[k]?.takeIf { v -> v.isNotBlank() && v.none { it.isLetter() && it.code > 0x24F } } }
        val name = m["name:it"] ?: local.takeIf { latin } ?: m["name:en"] ?: m["int_name"] ?: m["name:ja_rm"] ?: m["name:ja-Latn"] ?: owner?.let { if (service) "${kind!!.one} · $it" else it } ?: (if (service) kind!!.one else null) ?: local.ifBlank { label.orEmpty() }
        if (name.isBlank()) return null
        val more = listOfNotNull(
            if (m["access"] == "customers") "solo clienti" else null, if (service && m["amenity"] == "hospital" && m["emergency"] == "yes") "con pronto soccorso" else null, m["stars"]?.takeIf { it.length == 1 && it[0].isDigit() }?.let { "$it stelle" },
            if (m["wheelchair"] == "yes" && m["amenity"] == "toilets") "accessibile" else null, if (m["changing_table"] == "yes") "con fasciatoio" else null, m["vending"]?.let { v -> vending.entries.filter { it.key in v }.joinToString(" e ") { it.value }.ifEmpty { null } },
        )
        val about = when (cat) {
            Cat.CIBO, Cat.BAR -> cuisine(t) ?: kind?.takeIf { !it.broad }?.label?.lowercase()
            Cat.SERVIZI -> (listOfNotNull(label) + more).joinToString(", ").ifEmpty { null }
            Cat.SHOPPING -> Niche.of(m)?.label ?: label
            Cat.ATTRAZIONE, Cat.FAMIGLIA -> label
            else -> kind(cat, t) ?: label
        }
        return Place("${o.optString("type")}/${o.optLong("id")}", oneOf(name).replaceFirstChar { it.uppercase() }, oneOf(local), cat, LatLon(c.getDouble("lat"), c.getDouble("lon")), m["opening_hours"], m["charge"] ?: m["fee"], m["website"] ?: m["contact:website"],
            m["wikidata"]?.substringBefore(';')?.takeIf { Regex("^Q\\d+$").matches(it) }, about)
    }
    private val vending = mapOf("drink" to "bibite", "coffee" to "caffè", "food" to "cibo", "snack" to "snack", "ice_cream" to "gelati", "water" to "acqua", "sweets" to "dolci", "toys" to "giocattoli", "SIM" to "SIM", "umbrella" to "ombrelli")

    /** [patient]: per un itinerario si aspetta che il servizio accetti altre richieste. Senza la notorietà sceglierebbe luoghi qualsiasi. */
    private suspend fun enrich(list: List<Place>, patient: Boolean = false): List<Place> {
        val today = System.currentTimeMillis() / 86_400_000; loadCards()
        // I tentativi in più valgono per tutta la ricerca, non per ogni blocco: con il servizio fermo si deve dirlo in fretta.
        var spare = if (patient) 2 else 0; var lost = 0
        for (chunk in list.mapNotNull { it.wikidata }.distinct().filter { id -> cards[id].let { it == null || today - it.day > CARD_DAYS } }.sorted().chunked(300)) {
            while (true) try {
                val got = wikidata(chunk); saveCards(chunk.associateWith { got[it]?.copy(day = today) ?: Facts(null, null, null, 0, today) }); break
            } catch (_: ServiceException) {
                // Restano nome e posizione delle mappe, o la scheda di qualche settimana fa.
                val wait = http.rest; if (spare == 0 || wait > 90_000) { lost++; break }
                spare--; delay(maxOf(wait + 500, 3000))
            }
            if (lost > 1 || http.rest > 90_000) break
        }
        return list.map { p ->
            val f = p.wikidata?.let { cards[it] } ?: return@map p
            // Una scheda vuota è di una voce unita a un'altra, o scritta come un avvenimento: non toglie ciò che si sapeva già.
            if (f.name == null && p.fame > 0) return@map p
            p.copy(name = (f.name ?: p.name).replaceFirstChar { it.uppercase() }, localName = p.localName.ifBlank { if (Geo.inJapan(p.pos)) f.local.orEmpty() else "" }, description = if (Niche.has(p)) p.description else f.desc ?: p.description, image = f.image, fame = f.links)
        }
    }

    private data class Facts(val name: String?, val desc: String?, val image: String?, val links: Int, val day: Long = 0, val local: String? = null)
    /** Le schede già lette restano sul telefono, una per luogo: spostandosi di poco non si richiedono, e valgono anche senza rete. */
    private val cards = ConcurrentHashMap<String, Facts>(); private var loaded = false
    private fun loadCards() = synchronized(cards) {
        // Le righe senza gli ultimi due campi sono di versioni che non riconoscevano i luoghi chiusi: valgono senza rete, poi si rileggono.
        if (loaded) return@synchronized; loaded = true; val l = http.lines(CARDS)
        for (s in l) { val f = s.split('\t'); if (f.size >= 6) cards[f[0]] = Facts(f[3].ifEmpty { null }, f[4].ifEmpty { null }, f[5].ifEmpty { null }, f[2].toIntOrNull() ?: 0, f.getOrNull(7)?.let { f[1].toLongOrNull() } ?: 0, f.getOrNull(7)?.ifEmpty { null }) }
        // Le voci più vecchie lasciano il posto: il file non cresce all'infinito.
        if (l.size > CARD_MAX * 3 / 2) { cards.entries.sortedByDescending { it.value.day }.drop(CARD_MAX).forEach { cards.remove(it.key) }; http.keep(CARDS, cards.map { (id, c) -> line(id, c) }, all = true) }
    }
    private fun saveCards(l: Map<String, Facts>) = synchronized(cards) { cards += l; http.keep(CARDS, l.map { (id, c) -> line(id, c) }, all = false) }
    private fun line(id: String, c: Facts) = listOf(id, c.day.toString(), c.links.toString(), c.name, c.desc, c.image, "2", c.local).joinToString("\t") { it.orEmpty().replace(Regex("[\t\r\n]+"), " ") }
    internal companion object {
        private const val KEEP = 60 * 24 * 7L; private const val CARDS = "schede.txt"; private const val CARD_DAYS = 30L; private const val CARD_MAX = 12_000; private const val CARD = "[wikidata]"
        /** Una data di chiusura più vecchia di così di solito è storia: la Certosa di Pavia chiuse nel 1946, il Castello di Osaka è "cessato" nel 1868, e si visitano. */
        private const val RECENT = 2000
        /** Oltre questa distanza un nome trovato non è "qui vicino": vale solo se non ce n'è di più vicini. */
        const val FAR_KM = 40.0
        /** Quanti luoghi noti si tengono, e di quanti si chiedono gli orari alle mappe. */
        private const val TOP = 200; private const val MOST = 60; private const val PARKS = 12
        /** Fin dove un luogo famosissimo vale il viaggio anche se è fuori città: le Piramidi sono a 12 km dal Cairo, Versailles a 17 da Parigi. */
        private const val FAR_FAME = 22.0
        private val over = Regex("(?i)^(former|defunct|closed|abandoned|ex) (\\p{L}+ )?(zoo|aquarium|acquario|aviary|theme park|amusement park|water park|parco (a tema|((di|dei) )?divertimenti?|acquatico)|museum|museo|art gallery|department store|shopping (mall|cent(er|re))|centro commerciale)\\b")
        /** "former zoo in Bangkok": la scheda stessa dice che non c'è più niente da visitare. */
        fun ended(desc: String?) = desc != null && over.containsMatchIn(desc)
    }

    /** Le voci su persone e avvenimenti non valgono: il Memoriale di New York si chiamerebbe "Attentati dell'11 settembre 2001". Resta il nome della mappa. */
    private suspend fun wikidata(ids: List<String>): Map<String, Facts> {
        fun lab(v: String, prop: String, lang: String) = "OPTIONAL{?i $prop ?$v FILTER(lang(?$v)=\"$lang\")}"
        val q = "SELECT ?i ?links ?it ?en ?mul ?ja ?dit ?den ?img ?gone ?shut WHERE { VALUES ?i {${ids.joinToString(" ") { "wd:$it" }}} ?i wikibase:sitelinks ?links. " +
            lab("it", "rdfs:label", "it") + lab("en", "rdfs:label", "en") + lab("mul", "rdfs:label", "mul") + lab("ja", "rdfs:label", "ja") +
            lab("dit", "schema:description", "it") + lab("den", "schema:description", "en") + "OPTIONAL{?i wdt:P18 ?img} OPTIONAL{?i wdt:P576 ?gone} OPTIONAL{?i wdt:P3999 ?shut} FILTER NOT EXISTS{?i wdt:P31 wd:Q5} FILTER NOT EXISTS{?i wdt:P585 ?when} }"
        val rows = http.legible("Wikidata") { JSONObject(http.post("https://query.wikidata.org/sparql", mapOf("query" to q), "Wikidata", 60 * 24 * 14, "application/sparql-results+json")).getJSONObject("results").optJSONArray("bindings").objects() }
        fun JSONObject.v(k: String): String? = optJSONObject(k)?.str("value")
        fun JSONObject.id(): String = v("i")!!.substringAfterLast('/')
        // Chiuso da poco: non si propone per primo.
        val gone = rows.filter { b -> listOf("gone", "shut").any { (b.v(it)?.take(4)?.toIntOrNull() ?: 0) >= RECENT } || ended(b.v("den")) || ended(b.v("dit")) }.map { it.id() }.toSet()
        return rows.associate { b ->
            val file = b.v("img")?.substringAfterLast('/')?.let { URLDecoder.decode(it, "UTF-8") }
            b.id() to Facts(b.v("it") ?: b.v("en") ?: b.v("mul"), b.v("dit") ?: b.v("den")?.let(Describe::italian), file, if (b.id() in gone) 0 else b.v("links")?.toIntOrNull() ?: 0, local = b.v("ja"))
        }
    }

    /** Chi disegna le mappe scrive più nomi dello stesso posto in una riga, divisi da ";": basta il primo. */
    private fun oneOf(name: String) = name.split(';').map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: name.trim()
    internal fun parse(o: JSONObject, land: Land): Place? {
        val t = o.optJSONObject("tags") ?: return null
        val c = o.optJSONObject("center") ?: o
        if (!c.has("lat")) return null
        val cat = category(t) ?: return null
        val local = t.str("name") ?: ""
        // Dove si usa il nostro alfabeto vale il nome scritto sull'insegna, altrove quello inglese.
        val name = t.str("name:it") ?: t.str("name")?.takeIf { n -> n.none { it.isLetter() && it.code > 0x24F } && !land.japan } ?: t.str("name:en") ?: t.str("int_name") ?: t.str("name:ja_rm") ?: service(t, land.japan) ?: local
        if (name.isBlank()) return null
        val detail = when (cat) {
            Cat.CIBO, Cat.BAR -> cuisine(t)
            Cat.SERVIZI -> service(t, land.japan)
            // Di un negozio conta che cosa vende, di un parco se ci si passa la giornata. Con il nome scritto solo in giapponese, thai o arabo si dice almeno che cos'è.
            else -> Niche.of(tagsOf(t))?.label?.takeIf { cat == Cat.SHOPPING } ?: if (t.optString("tourism") != "theme_park" && t.optString("leisure") != "water_park" && name.any { it.isLetter() && it.code < 0x250 }) null else kind(cat, t)
        }
        return Place(
            "${o.optString("type")}/${o.optLong("id")}", oneOf(name), oneOf(local), cat, LatLon(c.getDouble("lat"), c.getDouble("lon")),
            t.str("opening_hours"), t.str("charge") ?: t.str("fee"), t.str("website") ?: t.str("contact:website"),
            t.str("wikidata")?.substringBefore(';')?.takeIf { Regex("^Q\\d+$").matches(it) }, detail,
        )
    }

    private val dishes = mapOf("ramen" to "ramen", "sushi" to "sushi", "udon" to "udon", "soba" to "soba", "noodle" to "noodle", "yakitori" to "yakitori", "yakiniku" to "carne alla griglia", "tonkatsu" to "cotolette tonkatsu", "okonomiyaki" to "okonomiyaki", "takoyaki" to "takoyaki", "tempura" to "tempura", "curry" to "curry", "gyudon" to "ciotole di riso e manzo", "donburi" to "ciotole di riso", "izakaya" to "izakaya", "kaiseki" to "kaiseki",
        "japanese" to "cucina giapponese", "italian" to "cucina italiana", "chinese" to "cucina cinese", "korean" to "cucina coreana", "thai" to "cucina thailandese", "vietnamese" to "cucina vietnamita", "indian" to "cucina indiana", "french" to "cucina francese", "spanish" to "cucina spagnola", "greek" to "cucina greca", "turkish" to "cucina turca", "mexican" to "cucina messicana", "american" to "cucina americana", "regional" to "cucina locale", "local" to "cucina locale", "asian" to "cucina asiatica", "international" to "cucina internazionale", "mediterranean" to "cucina mediterranea",
        "pizza" to "pizza", "pasta" to "pasta", "burger" to "hamburger", "sandwich" to "panini", "kebab" to "kebab", "chicken" to "pollo", "fish" to "pesce", "seafood" to "pesce", "steak_house" to "carne", "barbecue" to "barbecue", "tapas" to "tapas", "vegetarian" to "vegetariano", "vegan" to "vegano", "breakfast" to "colazione", "coffee_shop" to "caffè", "coffee" to "caffè", "tea" to "tè", "cake" to "dolci", "dessert" to "dolci", "ice_cream" to "gelato", "bakery" to "forno", "pastry" to "pasticceria", "crepe" to "crêpe", "donut" to "ciambelle", "juice" to "succhi")
    /** "Bar · cocktail", "Ramen, pesce": il tipo di locale in italiano, più ciò che segnala per chi non mangia tutto. */
    private fun cuisine(t: JSONObject): String? {
        val kind = when (t.optString("amenity")) { "bar" -> "bar"; "pub" -> "pub"; "biergarten" -> "birreria all'aperto"; "fast_food" -> "veloce"; "food_court" -> "area ristoro"; "cafe" -> "caffetteria"; else -> null }
        val what = t.str("cuisine")?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() }?.map { dishes[it] ?: it.replace('_', ' ') }?.distinct()?.take(4).orEmpty().filter { it != "caffè" || kind != "caffetteria" }
        val diet = listOfNotNull(if (t.optString("diet:vegan") in setOf("yes", "only")) "opzioni vegane" else if (t.optString("diet:vegetarian") in setOf("yes", "only")) "opzioni vegetariane" else null, if (t.optString("diet:gluten_free") in setOf("yes", "only")) "senza glutine" else null, if (t.optString("diet:halal") in setOf("yes", "only")) "halal" else null).filter { it !in what }
        return (listOfNotNull(kind) + what + diet).joinToString(", ").ifEmpty { null }
    }

    private fun kind(c: Cat, t: JSONObject): String? = when (c) {
        Cat.TEMPIO -> when (t.optString("religion")) { "shinto" -> "santuario shintoista"; "buddhist" -> "tempio buddista"; "hindu" -> "tempio induista"; "muslim" -> "moschea"; "christian" -> "chiesa"; "jewish" -> "sinagoga"; else -> "luogo di culto" }
        Cat.MUSEO -> "museo"; Cat.PARCO -> if (t.optString("leisure") == "garden") "giardino" else "parco"; Cat.PANORAMA -> "punto panoramico"; Cat.FAMIGLIA -> when (t.optString("tourism")) { "zoo" -> "zoo"; "aquarium" -> "acquario"; "theme_park" -> "parco divertimenti"; else -> "parco acquatico" }; Cat.SHOPPING -> "mercato o negozi"; Cat.ONSEN -> "terme e bagni"
        else -> null
    }

    private fun service(t: JSONObject, japan: Boolean): String? = when {
        t.optString("shop") == "convenience" -> if (japan) "Convenience store" else "Minimarket"
        else -> when (t.optString("amenity")) {
            "atm" -> "Bancomat"; "toilets" -> "Bagno pubblico"; "pharmacy" -> "Farmacia"; "luggage_locker" -> "Armadietti per bagagli"; else -> null
        }
    }

    private fun category(t: JSONObject): Cat? {
        val tourism = t.optString("tourism"); val amenity = t.optString("amenity"); val leisure = t.optString("leisure"); val shop = t.optString("shop")
        return when {
            tourism in setOf("zoo", "aquarium", "theme_park") || leisure == "water_park" -> Cat.FAMIGLIA
            tourism == "museum" || tourism == "gallery" -> Cat.MUSEO
            amenity == "place_of_worship" -> Cat.TEMPIO
            t.optString("historic") in setOf("castle", "monument", "archaeological_site") -> Cat.ATTRAZIONE
            leisure in setOf("park", "garden", "nature_reserve") -> Cat.PARCO
            tourism == "viewpoint" || t.optString("tower:type") == "observation" -> Cat.PANORAMA
            amenity == "public_bath" || leisure == "spa" || leisure == "sauna" -> Cat.ONSEN
            amenity in setOf("restaurant", "fast_food", "food_court") -> Cat.CIBO
            amenity in setOf("cafe", "bar", "pub", "biergarten") || shop == "coffee" || shop == "pastry" -> Cat.BAR
            shop == "convenience" || amenity in setOf("atm", "toilets", "pharmacy", "luggage_locker") -> Cat.SERVIZI
            shop in setOf("mall", "department_store") || amenity == "marketplace" -> Cat.SHOPPING
            tourism == "attraction" -> Cat.ATTRAZIONE
            else -> tagsOf(t).let { m -> if (Niche.of(m) != null && !Niche.chain(m)) Cat.SHOPPING else null }
        }
    }
}