package it.viaggio.giappone.net

import it.viaggio.giappone.core.*
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject

data class Via(val stopId: String, val name: String, val pos: LatLon, val minutes: Int)
/** [town]: una città, un paese o un'isola, dove un viaggio può avere la sua base; [big]: una città che si conosce anche da lontano; [hamlet]: poche case; [wide]: una regione, troppo grande per partire dal suo centro; [rail]: una fermata su rotaia, non la palina di un bus. */
data class Found(val name: String, val detail: String, val pos: LatLon, val stopId: String?, val town: Boolean = false, val hamlet: Boolean = false, val wide: Boolean = false, val road: String = "", val rail: Boolean = false, val big: Boolean = false)

/** Orari dei mezzi da Transitous (dati aperti, senza chiave): copre i paesi che pubblicano i propri orari. */
class Transit(private val http: Http, private val limit: DailyLimit) {
    private val base = "https://api.transitous.org/api"
    private inline fun <T> read(service: String = "Transitous", block: () -> T): T = http.legible(service, block)

    suspend fun plan(
        from: LatLon, to: LatLon, time: Instant, arriveBy: Boolean = false,
        vias: List<Via> = emptyList(), windowMinutes: Int = 90, ttl: Long = 10, every: Boolean = false,
    ): List<Itinerary> {
        if (Zones.onMiyajima(from) != Zones.onMiyajima(to)) return viaFerry(from, to, time, arriveBy, vias, windowMinutes)
        val zone = Zones.shared(from, to)
        // Finestra e cammino crescenti: con quelli stretti alcune tratte reali risultano vuote.
        val found = query(from, to, time, arriveBy, vias, windowMinutes, 1500, ttl, every = every)
            .ifEmpty { query(from, to, time, arriveBy, vias, windowMinutes * if (zone != null) 1 else 3, 3000, ttl, every = every) }
            .ifEmpty { snapped(from, to, time, arriveBy, vias, windowMinutes * 2) }
        // Nelle zone a bus un'alternativa stimata evita di proporre giri assurdi in treno.
        return if (zone != null && vias.isEmpty() && Geo.km(from, to) > 1.2) found + estimatedBus(from, to, time, arriveBy) else found
    }

    /**
     * Le corse per la pagina Trasporti. Oltre i 20 km i pullman si chiedono a parte: il servizio dà poche risposte per volta e,
     * dove ci sono treni più veloci, non li nomina mai. [live]: si parte adesso, i ritardi vanno riletti spesso.
     */
    suspend fun board(from: LatLon, to: LatLon, time: Instant, arriveBy: Boolean, vias: List<Via>, live: Boolean): List<Itinerary> = coroutineScope {
        val usual = async { if (vias.isNotEmpty() || Geo.km(from, to) !in .5..100.0) emptyList() else try { usual(from, to, time, arriveBy) } catch (_: IOException) { emptyList() } }
        val coaches = async { if (vias.isNotEmpty() || Geo.km(from, to) !in 20.0..1500.0) emptyList() else try {
            // I ritardi dei pullman quasi mai si conoscono: basta rileggerli ogni dieci minuti.
            query(from, to, if (live) tens(time) else time, arriveBy, vias, 240, 3000, 10, "COACH,BUS,SUBWAY,TRAM,FERRY").filter { arriveBy || it.start >= time }
        } catch (_: IOException) { emptyList() } }
        val main = plan(from, to, time, arriveBy, vias, ttl = if (live) 1 else 10, every = true)
        Rides.mix(Rides.choose(Rides.blend(main, usual.await()), arriveBy), coaches.await(), time.atZone(from.zone).toLocalDate(), arriveBy)
    }
    private fun tens(t: Instant): Instant = Instant.ofEpochSecond(t.epochSecond / 600 * 600)

    /** Le corse di un giorno uguale, se per quello chiesto mancano gli orari dei mezzi di città alla partenza o all'arrivo (vedi [Gaps]). Dove gli orari ci sono costa due domande piccole. */
    private suspend fun usual(from: LatLon, to: LatLon, time: Instant, arriveBy: Boolean): List<Itinerary> = coroutineScope {
        val zone = from.zone; val wanted = time.atZone(zone).toLocalDate(); val days = Gaps.models(wanted); if (days.isEmpty()) return@coroutineScope emptyList()
        // A chi vuole arrivare entro un'ora interessano le corse di prima.
        val at = tens(if (arriveBy) time.minusSeconds(Gaps.WINDOW * 60L) else time).atZone(zone); fun on(d: java.time.LocalDate) = at.toLocalDate().minusDays(ChronoUnit.DAYS.between(d, wanted)).atTime(at.toLocalTime()).atZone(zone).toInstant()
        class End(val p: LatLon, val now: Gaps.Sheet, val thin: Set<Gaps.Group>)
        val ends = listOf(from, to).map { p -> async { val halts = halts(p).filter { Geo.km(it.pos, p) < NEAR / 1000.0 }; val now = around(p, NEAR, at.toInstant(), 100); End(p, now, Gaps.thin(halts, now)) } }.awaitAll().filter { it.thin.isNotEmpty() }
        if (ends.isEmpty()) return@coroutineScope emptyList()
        for (d in days) {
            // Il primo giorno, tornando indietro, in cui quei mezzi c'erano ancora.
            val lost = ends.map { e -> async { around(e.p, NEAR, on(d), 100, past = true).let { then -> e to e.thin.filter { g -> Gaps.lost(g, e.now, then) } } } }.awaitAll().filter { it.second.isNotEmpty() }
            if (lost.isEmpty()) continue
            val sure = lost.map { (e, l) -> async {
                val modes = Gaps.modes(l.map { it.kind }); val now = async { around(e.p, WIDE, at.toInstant(), 250, modes) }; val then = async { around(e.p, WIDE, on(d), 250, modes, past = true) }
                l.filter { Gaps.broken(it, now.await(), then.await()) }.map { it to then.await().agency(it) }
            } }.awaitAll().flatten().distinctBy { it.first }
            if (sure.isEmpty()) return@coroutineScope emptyList()
            val back = ChronoUnit.DAYS.between(d, wanted); val t = tens(time).atZone(zone).minusDays(back).toInstant()
            return@coroutineScope Gaps.carry(query(from, to, t, arriveBy, emptyList(), Gaps.WINDOW, 1500, 30, every = true), sure.map { it.first }.toSet(), Usual(d, Gaps.who(sure)), wanted, zone)
                .filter { if (arriveBy) it.end <= time else it.start >= time }
        }
        emptyList()
    }

    private suspend fun stops(p: LatLon): List<JSONObject> {
        val url = "$base/v1/map/stops?min=${area(LatLon(p.lat - 0.012, p.lon - 0.016))}&max=${area(LatLon(p.lat + 0.012, p.lon + 0.016))}&language=en"
        return read { JSONArray(http.get(url, "Transitous", WEEK, limit)).objects() }
    }
    private suspend fun halts(p: LatLon) = read { stops(p).mapNotNull { o -> Gaps.Halt(o.str("stopId") ?: return@mapNotNull null, LatLon(o.getDouble("lat"), o.getDouble("lon")), o.optJSONArray("modes")?.let { m -> List(m.length()) { m.optString(it) } }.orEmpty()) } }
    /** Le partenze intorno a un punto, arrotondato a un centinaio di metri. Servono solo a capire se mancano orari; quelle dei giorni passati non cambiano più. */
    private suspend fun around(p: LatLon, meters: Int, t: Instant, n: Int, modes: String = "", past: Boolean = false): Gaps.Sheet {
        val url = "$base/v5/stoptimes?center=${area(p)}&radius=$meters&time=$t&n=$n&language=${Land.of(p).language}" + if (modes.isEmpty()) "" else "&mode=$modes"
        return read {
            val l = JSONObject(http.get(url, "Transitous", if (past) WEEK else 30, limit)).optJSONArray("stopTimes").objects().mapNotNull { o ->
                val s = o.optJSONObject("place") ?: return@mapNotNull null
                Gaps.Pass(s.str("stopId") ?: return@mapNotNull null, o.optString("mode"), o.str("agencyName").orEmpty(), time(s.str("departure") ?: return@mapNotNull null))
            }
            // Un elenco tagliato può avere qualche voce in meno di quelle chieste (140 su 150, visto il 29/12/2026): è tutto lì solo se sono molte meno.
            Gaps.Sheet(l, t, l.size < n / 2)
        }
    }

    /** Vero se vicino a un punto si conosce almeno una fermata di autobus o pullman. */
    suspend fun busesNear(p: LatLon): Boolean = read { stops(p).any { o -> o.optJSONArray("modes")?.toString()?.let { "BUS" in it || "COACH" in it } == true } }

    /** Il centro di parchi e palazzi può non essere raggiungibile a piedi sulla mappa: si parte e si arriva alle stazioni più vicine. */
    private suspend fun snapped(from: LatLon, to: LatLon, time: Instant, arriveBy: Boolean, vias: List<Via>, window: Int): List<Itinerary> {
        val a = nearestStation(from) ?: return emptyList()
        val b = nearestStation(to) ?: return emptyList()
        if (Geo.km(a.pos, b.pos) < 0.3) return emptyList()
        val wa = walkMinutes(from, a.pos) * 60L; val wb = walkMinutes(b.pos, to) * 60L
        val t = if (arriveBy) time.minusSeconds(wb) else time.plusSeconds(wa)
        return query(a.pos, b.pos, t, arriveBy, vias, window, 900).map { i ->
            val first = Leg("WALK", "", "", "", Stop("Partenza", null, from, null, i.start.minusSeconds(wa)), a, i.start.minusSeconds(wa), i.start)
            val last = Leg("WALK", "", "", "", b, Stop("Arrivo", null, to, i.end.plusSeconds(wb), null), i.end, i.end.plusSeconds(wb))
            i.copy(start = first.start, end = last.end, legs = listOf(first) + i.legs + last)
        }
    }

    /** La stazione principale in un punto: preferisce quella Shinkansen, poi la più importante. */
    suspend fun stationAt(p: LatLon): Stop? {
        val url = "$base/v1/map/stops?min=${area(LatLon(p.lat - 0.006, p.lon - 0.007))}&max=${area(LatLon(p.lat + 0.006, p.lon + 0.007))}&language=en"
        return read {
            JSONArray(http.get(url, "Transitous", 60 * 24 * 7, limit)).objects()
                .filter { it.optJSONArray("modes")?.toString()?.contains("RAIL") == true }
                .maxByOrNull { (if ("HIGHSPEED" in it.getJSONArray("modes").toString()) 1.0 else 0.0) + it.optDouble("importance", 0.0) }
                ?.let(::parseStop)
        }
    }

    private suspend fun nearestStation(p: LatLon): Stop? {
        val dy = 0.018; val dx = 0.022
        val url = "$base/v1/map/stops?min=${area(LatLon(p.lat - dy, p.lon - dx))}&max=${area(LatLon(p.lat + dy, p.lon + dx))}&language=en"
        return read {
            JSONArray(http.get(url, "Transitous", 60 * 24 * 7, limit)).objects()
                .filter { o -> o.optJSONArray("modes")?.toString()?.let { "RAIL" in it || "SUBWAY" in it || "TRAM" in it } == true }
                .map(::parseStop).minByOrNull { Geo.km(it.pos, p) }
        }
    }

    private suspend fun viaFerry(from: LatLon, to: LatLon, time: Instant, arriveBy: Boolean, vias: List<Via>, window: Int): List<Itinerary> {
        val outbound = Zones.onMiyajima(to)
        val pier = "Miyajimaguchi"; val isle = "Molo di Miyajima"
        // 10 minuti di traversata più l'attesa media: le corse sono frequenti ma senza orari aperti.
        val sea = 20L * 60
        return if (outbound) {
            val w = walkMinutes(Zones.miyajimaPier, to) * 60L
            val land = if (Geo.km(from, Zones.miyajimaguchi) < 0.7) listOf(Itinerary(time, time, 0, emptyList())) else plan(from, Zones.miyajimaguchi, if (arriveBy) time.minusSeconds(sea + w) else time, arriveBy, vias, window)
            land.map { i ->
                val e = i.end.plusSeconds(sea)
                i.copy(end = e.plusSeconds(w), transfers = i.transfers + 1, estimated = true, legs = i.legs + ferry(pier, Zones.miyajimaguchi, isle, Zones.miyajimaPier, i.end, e) +
                    Leg("WALK", "", "", "", Stop(isle, null, Zones.miyajimaPier, e, e), Stop("Arrivo", null, to, null, null), e, e.plusSeconds(w)))
            }
        } else {
            val w = walkMinutes(from, Zones.miyajimaPier) * 60L
            val start = if (arriveBy) time.minusSeconds(3 * 3600L) else time
            val s = start.plusSeconds(w); val e = s.plusSeconds(sea)
            val land = plan(Zones.miyajimaguchi, to, if (arriveBy) time else e, arriveBy, vias, window)
            land.map { i ->
                val e2 = i.start; val s2 = e2.minusSeconds(sea); val s0 = s2.minusSeconds(w)
                i.copy(start = s0, transfers = i.transfers + 1, estimated = true, legs = listOf(
                    Leg("WALK", "", "", "", Stop("Partenza", null, from, null, s0), Stop(isle, null, Zones.miyajimaPier, null, null), s0, s2),
                    ferry(isle, Zones.miyajimaPier, pier, Zones.miyajimaguchi, s2, e2)) + i.legs)
            }
        }
    }

    private fun ferry(a: String, pa: LatLon, b: String, pb: LatLon, s: Instant, e: Instant) = Leg("FERRY_EST", "Traghetto", "", "", Stop(a, null, pa, null, s), Stop(b, null, pb, e, null), s, e)

    private suspend fun query(from: LatLon, to: LatLon, time: Instant, arriveBy: Boolean, vias: List<Via>, window: Int, walk: Int, ttl: Long = 10, modes: String? = null, every: Boolean = false): List<Itinerary> {
        val t = time.truncatedTo(ChronoUnit.MINUTES)
        val url = buildString {
            append("$base/v5/plan?fromPlace=${c(from)}&toPlace=${c(to)}&time=$t&arriveBy=$arriveBy")
            append("&searchWindow=${window * 60}&numItineraries=5&language=${Land.of(from).language}&maxPreTransitTime=$walk&maxPostTransitTime=$walk&maxDirectTime=2700")
            if (modes != null) append("&transitModes=$modes")
            if (vias.isNotEmpty()) {
                append("&via=${vias.joinToString(",") { enc(it.stopId) }}")
                append("&viaMinimumStay=${vias.joinToString(",") { it.minutes.toString() }}")
            }
        }
        val all = read {
            val o = JSONObject(http.get(url, "Transitous", ttl, limit))
            (o.optJSONArray("direct").objects().takeIf { vias.isEmpty() }.orEmpty() + o.optJSONArray("itineraries").objects()).map(::parseItinerary)
        }
        // Con [every] restano anche le corse battute da un'altra: chi chiama sceglie strada per strada.
        return all.filter { i -> i.legs.none { it.cancelled } }.let { if (every) distinct(it) else prune(it, arriveBy) }
    }

    /** Corse con orario vero che arrivano entro [by], dalla più tarda. Le stime sono escluse: un ultimo treno non si indovina. */
    suspend fun lateRides(from: LatLon, to: LatLon, by: Instant): List<Itinerary> {
        fun real(l: List<Itinerary>) = l.filter { i -> i.rides.isNotEmpty() && !i.estimated }
        return real(query(from, to, by, true, emptyList(), 300, 1500))
            .ifEmpty { real(query(from, to, by, true, emptyList(), 900, 2400)) }
            .ifEmpty { real(snapped(from, to, by, true, emptyList(), 900)) }
            .sortedByDescending { it.start }
    }

    /** La prima corsa del mattino dopo la notte [night]. */
    suspend fun firstRide(from: LatLon, to: LatLon, night: java.time.LocalDate): Itinerary? {
        val t = night.plusDays(1).atTime(4, 0).atZone(from.zone).toInstant()
        return query(from, to, t, false, emptyList(), 240, 1500).filter { it.rides.isNotEmpty() }.minByOrNull { it.end }
    }

    /** Indirizzi scritti in giapponese, dall'archivio dell'istituto geografico nazionale (GSI). */
    suspend fun address(text: String): List<Found> = read("Indirizzi GSI") {
        JSONArray(http.get("https://msearch.gsi.go.jp/address-search/AddressSearch?q=${enc(text)}", "Indirizzi GSI", 60 * 24 * 14)).objects().take(5).mapNotNull { o ->
            val c = o.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
            Found(o.optJSONObject("properties")?.optString("title").orEmpty(), "Indirizzo", LatLon(c.getDouble(1), c.getDouble(0)), null)
        }.filter { Geo.inJapan(it.pos) }
    }

    /** Ciò che Photon risponde, voce per voce. */
    private suspend fun <T : Any> komoot(path: String, ttl: Long, each: (JSONObject) -> T?): List<T> = read("Photon") { JSONObject(http.get("https://photon.komoot.io/$path", "Photon", ttl)).optJSONArray("features").objects().mapNotNull(each) }
    /** Vie e numeri civici dal servizio dei mezzi, di riserva a [photon]. Propone anche le vie che si somigliano: chi chiama controlla. */
    suspend fun addresses(text: String, near: LatLon?, cc: String? = null): List<Found> = read {
        JSONArray(http.get("$base/v1/geocode?text=${enc(text)}&type=ADDRESS&language=it,en" + near?.let { "&place=${area(it)}" }.orEmpty(), "Transitous", 60 * 24 * 7, limit)).objects()
            .filter { it.optString("type") == "ADDRESS" && (cc == null || it.str("country") == cc) }
            .map { o -> Found(o.optString("name"), (o.optJSONArray("areas").objects().map { it.optString("name") } + listOfNotNull(o.str("zip"), o.str("country")?.let(Land::name))).distinct().joinToString(", "), LatLon(o.getDouble("lat"), o.getDouble("lon")), null, road = o.str("street") ?: o.optString("name")) }
    }

    /** Negozi, locali e monumenti che si chiamano così, scritti come negli archivi delle mappe: hanno lo stesso codice. Prima i più vicini a [near]. Perdona gli errori di battitura, ma non sa che cosa è famoso. */
    suspend fun named(text: String, near: LatLon?): List<JSONObject> = read {
        JSONArray(http.get("$base/v1/geocode?text=${enc(text)}&type=PLACE&language=it,en&numResults=40" + near?.let { "&place=${area(it)}&placeBias=5" }.orEmpty(), "Transitous", 60 * 24 * 7, limit)).objects().mapNotNull { o ->
            val id = o.optString("id").split('/').takeIf { it.size == 2 && it[0] in setOf("node", "way", "relation") } ?: return@mapNotNull null
            // "cafe_16", "place_6": è il nome di un disegno, ma basta a dire che cos'è quando le mappe non rispondono.
            val sort = o.optString("category").replace(Regex("_\\d+$"), ""); val tag = if (sort == "place" || Towns.settled(sort) || sort in setOf("quarter", "suburb", "neighbourhood")) "place:${if (sort == "place") "suburb" else sort}" else Seek.things.firstNotNullOfOrNull { t -> t.kinds.firstOrNull { it.substringAfter(':') == sort } }
            JSONObject().put("type", id[0]).put("id", id[1].toLongOrNull() ?: return@mapNotNull null).put("lat", o.getDouble("lat")).put("lon", o.getDouble("lon"))
                .put("tags", JSONObject().put("name", o.optString("name")).also { g -> tag?.let { g.put(it.substringBefore(':'), it.substringAfter(':')) } })
        }
    }

    /** Vie, alberghi e locali in tutto il mondo da Photon (OpenStreetMap). Con [cc] solo in quel paese. */
    suspend fun photon(text: String, near: LatLon?, cc: String? = null): List<Found> {
        if (cc == "IT" && near != null) return italian(text, near)
        val path = "api/?q=${enc(text)}&limit=8&lang=en" + near?.let { "&lat=%.2f&lon=%.2f".format(java.util.Locale.US, it.lat, it.lon) }.orEmpty()
        return komoot(path, 60 * 24 * 7) { o ->
            val p = o.optJSONObject("properties") ?: return@komoot null; val c = o.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@komoot null
            val code = p.str("countrycode"); if (cc != null && code != cc) return@komoot null
            val road = listOfNotNull(p.str("street") ?: p.str("name").takeIf { p.str("osm_key") == "highway" }, p.str("housenumber")).joinToString(" "); val name = p.str("name") ?: road
            if (name.isBlank()) null else Found(name, listOf(road.takeIf { it != name }.orEmpty(), p.str("city") ?: p.str("county").orEmpty(), code?.takeIf { it != Land.now.code }?.let(Land::name).orEmpty()).filter { it.isNotBlank() }.joinToString(", "), LatLon(c.getDouble(1), c.getDouble(0)), null, road = p.str("street").orEmpty())
        }.distinctBy { it.name + it.detail }
    }

    /** Paese e fuso veri di un punto: vicino a un confine l'elenco degli aeroporti può sbagliare. */
    suspend fun learn(p: LatLon): Boolean {
        val o = read { JSONArray(http.get("$base/v1/reverse-geocode?place=${area(p)}&language=en", "Transitous", 60 * 24 * 30, limit)).objects().firstOrNull { it.str("country") != null && it.str("tz") != null && Geo.km(LatLon(it.getDouble("lat"), it.getDouble("lon")), p) < 3 } } ?: return false
        return World.learn(p, o.str("country"), o.str("tz"))
    }

    /** La città di un punto, in caratteri latini. */
    suspend fun town(p: LatLon): String? {
        val o = try { komoot("reverse?lat=%.3f&lon=%.3f&lang=en".format(java.util.Locale.US, p.lat, p.lon), 60 * 24 * 60) { it }.firstOrNull()?.optJSONObject("properties") } catch (_: IOException) { null }
        Towns.tidy(o?.str("city") ?: o?.str("town") ?: o?.str("village") ?: o?.str("county"))?.let { return it }
        val areas = read { JSONArray(http.get("$base/v1/reverse-geocode?place=${area(p)}&language=en", "Transitous", 60 * 24 * 60, limit)).objects().firstOrNull()?.optJSONArray("areas").objects() }
        return (areas.firstOrNull { it.optBoolean("default") } ?: areas.lastOrNull { it.optDouble("adminLevel") in 6.0..8.0 })?.str("name")
    }

    /** Come [photon] per l'Italia. Da solo scambia "Via Torino, Milano" con Torino: qui si controlla la città. */
    suspend fun italian(text: String, near: LatLon): List<Found> {
        suspend fun ask(q: String) = komoot("api/?q=${enc(q)}&limit=8" + "&lat=%.2f&lon=%.2f".format(java.util.Locale.US, near.lat, near.lon) + "&bbox=6.6,35.4,18.6,47.1", 60 * 24 * 7) { o ->
            val p = o.optJSONObject("properties") ?: return@komoot null; val c = o.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@komoot null
            if (p.str("countrycode") != "IT") null else Streets.Hit(p.str("name").orEmpty(), p.str("street") ?: p.str("name").takeIf { p.str("osm_key") == "highway" }.orEmpty(), p.str("housenumber").orEmpty(), p.str("city") ?: p.str("county").orEmpty(), LatLon(c.getDouble(1), c.getDouble(0)))
        }
        if (!Streets.looks(text)) return ask(text).take(5).map { Found(it.name.ifBlank { "${it.street} ${it.number}".trim() }, listOf("${it.street} ${it.number}".trim(), it.city).filter { s -> s.isNotBlank() }.joinToString(", "), it.pos, null) }
        val full = Streets.pick(text, ask(text)); if (full.any { it.number.isNotBlank() } || Streets.number(text) == null) return full.map { Found("${it.street} ${it.number}".trim(), it.city, it.pos, null) }
        val road = Streets.pick(text, full + ask(Streets.plain(text)))
        return road.take(3).map { Found(it.street, "${it.city} · numero civico non trovato, è il centro della via", it.pos, null) }
    }

    /** Il quartiere di un codice postale, scritto in giapponese: serve a cercare gli indirizzi in caratteri latini. Al servizio va solo il codice. */
    suspend fun postal(zip: String): String? =
        read("Codici postali") { JSONObject(http.get("https://zipcloud.ibsnet.co.jp/api/search?zipcode=${enc(zip)}", "Codici postali", 60 * 24 * 60)).optJSONArray("results").objects().singleOrNull()?.let { it.optString("address1") + it.optString("address2") + it.optString("address3") } }

    /** Nome e quartiere in giapponese, da mostrare a un tassista. */
    suspend fun japanese(name: String, pos: LatLon): Pair<String, String> = read {
        val title = JSONArray(http.get("$base/v1/geocode?text=${enc(name)}&language=ja&place=${c(pos)}", "Transitous", 60 * 24 * 14, limit)).objects()
            .firstOrNull { Geo.km(LatLon(it.getDouble("lat"), it.getDouble("lon")), pos) < 0.12 }?.optString("name").orEmpty()
        // È l'indirizzo dell'hotel, non di chi viaggia: qui dieci metri in meno darebbero il numero del palazzo accanto.
        val near = JSONArray(http.get("$base/v1/reverse-geocode?place=${"%.5f,%.5f".format(java.util.Locale.US, pos.lat, pos.lon)}&language=ja", "Transitous", 60 * 24 * 14, limit)).objects().firstOrNull()
        val areas = near?.optJSONArray("areas").objects().filter { it.optDouble("adminLevel") in 4.0..10.0 }.sortedBy { it.optDouble("adminLevel") }.map { it.optString("name") }
        // "歌舞伎町" è già dentro "歌舞伎町一丁目"
        title to areas.filterIndexed { i, a -> areas.drop(i + 1).none { it.startsWith(a) } }.joinToString("")
    }

    suspend fun search(text: String, near: LatLon?, stopsOnly: Boolean = false, cc: String? = null): List<Found> {
        val url = "$base/v1/geocode?text=${enc(text)}&language=${if (cc == null && !Land.now.japan) "it,en" else Land(cc ?: "JP", ZONE).language}" + (near?.let { "&place=${area(it)}" } ?: "") + if (stopsOnly) "&type=STOP" else ""
        return read { JSONArray(http.get(url, "Transitous", 60 * 24, limit)).objects()
            .filter { cc == null || it.str("country") == null || it.str("country") == cc }
            .map { o ->
                val areas = o.optJSONArray("areas").objects().filter { it.optDouble("adminLevel") in 4.0..8.0 }.map { Towns.area(it.optString("name"), o.str("country")) }
                val sort = if (o.optString("type") == "PLACE") o.optString("category") else ""; val town = Towns.settled(sort); val wide = Towns.region(sort)
                val rides = o.optJSONArray("modes").let { a -> (0 until (a?.length() ?: 0)).mapTo(mutableSetOf()) { a!!.optString(it) } }
                val kind = when { sort == "island" -> "Isola"; town -> "Città o paese"; sort == "hamlet" -> "Borgo"; wide -> "Regione"; o.optString("type") == "STOP" -> stopKind(rides); o.optString("type") == "ADDRESS" -> "Indirizzo"; else -> "Luogo" }
                val pos = LatLon(o.getDouble("lat"), o.getDouble("lon")); World.learn(pos, o.str("country"), o.str("tz"))
                val far = o.str("country")?.takeIf { it != Land.now.code }?.let(Land::name)
                Found(
                    named(o.optString("name"), o.str("country") == "IT"), (listOf(kind) + (if (far == null) areas.distinct().takeLast(2) else areas.distinct().take(2)) + listOfNotNull(far)).joinToString(" · "),
                    pos, o.str("id").takeIf { o.optString("type") == "STOP" }, town, sort == "hamlet", wide, rail = rides.any(::onRails), big = town && (sort == "city" || sort.startsWith("place")),
                )
            }.filter { cc == null || Land.of(it.pos).code == cc }.distinctBy { it.name + it.detail } }
    }

    /** Luoghi famosi da Wikipedia: trova "Fushimi Inari" anche quando si è a Tokyo. */
    suspend fun landmarks(text: String, cc: String? = null): List<Found> {
        val out = mutableListOf<Found>()
        for (l in listOf("it", "en")) read("Wikipedia") {
            val url = "https://$l.wikipedia.org/w/api.php?action=query&generator=search&gsrsearch=${enc(text)}&gsrlimit=6&prop=coordinates%7Cdescription&colimit=10&format=json"
            val pages = JSONObject(http.get(url, "Wikipedia", 60 * 24 * 14)).optJSONObject("query")?.optJSONObject("pages") ?: return@read
            pages.keys().asSequence().map { pages.getJSONObject(it) }.sortedBy { it.optInt("index") }.forEach { o ->
                val k = o.optJSONArray("coordinates")?.optJSONObject(0) ?: return@forEach
                val pos = LatLon(k.getDouble("lat"), k.getDouble("lon"))
                if ((cc == null || Land.of(pos).code == cc) && out.none { Geo.km(it.pos, pos) < 0.25 }) out += Found(o.getString("title"), o.str("description") ?: "Luogo da Wikipedia", pos, null)
            }
        }
        // Prima i titoli che contengono davvero le parole cercate.
        val words = text.lowercase().split(' ', '-').filter { it.length > 2 }
        return out.sortedByDescending { f -> words.count { it in f.name.lowercase() } }.take(4)
    }

    /** Per un tragitto, che comincia da una porta: una decina di metri. */
    internal fun c(p: LatLon) = "%.4f,%.4f".format(java.util.Locale.US, p.lat, p.lon)
    /** Per tutto il resto basta la zona, un centinaio di metri: a un servizio non serve sapere dove sta di preciso chi cerca. */
    internal fun area(p: LatLon) = "%.3f,%.3f".format(java.util.Locale.US, p.lat, p.lon)
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    companion object {
        private fun train(mode: String) = "RAIL" in mode || mode == "SUBURBAN" || mode == "LONG_DISTANCE"
        private fun onRails(mode: String) = train(mode) || mode == "SUBWAY" || mode == "METRO" || mode == "TRAM"
        /** Che fermata è, da ciò che ci passa: "Duomo" è una metropolitana e anche tre paline del bus. */
        internal fun stopKind(modes: Set<String>): String {
            val metro = "SUBWAY" in modes || "METRO" in modes
            return when { modes.any(::train) -> if (metro) "Stazione e metro" else "Stazione"; metro -> "Metro"; "TRAM" in modes -> "Fermata del tram"; "FERRY" in modes -> "Imbarco"; "BUS" in modes || "COACH" in modes -> "Fermata del bus"; else -> "Stazione o fermata" }
        }
        /** Chi scrive "Duomo" a Milano vuole il suo, non quello di Napoli: se qui intorno c'è qualcosa che si chiama così, ciò che è lontano va in fondo. Se però è il nome di una città grande, come Siena, resta prima lei; a un paese passa davanti solo la stazione che si chiama proprio così: a Milano "Loreto" e "Rogoredo" sono quelle. */
        internal fun nearFirst(q: String, here: LatLon, all: List<Found>): List<Found> {
            fun words(s: String) = Seek.plain(s).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
            fun near(f: Found) = !f.town && !f.wide && Geo.km(f.pos, here) < 40
            val ask = words(q); val town = all.firstOrNull { it.town && words(it.name) == ask }
            if (ask.isEmpty() || town?.big == true) return all
            if (town != null) {
                // "Milano Rogoredo" e "Rogoredo M3" si chiamano Rogoredo: la città è scritta accanto, la sigla è quella della linea.
                val halls = all.filter { f -> val n = words(f.name); val own = words(f.detail); f.rail && near(f) && (n == ask || n.filterNot { it in own || Regex("m\\d|fs|fnm?").matches(it) } == ask) }
                return halls + (all - halls.toSet())
            }
            fun hit(f: Found) = near(f) && words(f.name).let { n -> ask.all { w -> n.any { it.startsWith(w) } } }
            if (all.none(::hit)) return all
            val (close, far) = all.partition { it.town || it.wide || near(it) }
            // Le paline dei bus dopo la metropolitana con lo stesso nome.
            val last = close.indexOfLast { it.rail && hit(it) }; val (poles, first) = close.take(last + 1).partition { it.stopId != null && !it.rail }
            return first + poles + close.drop(last + 1) + far
        }

        /** Metri entro cui si guardano le fermate di partenza e arrivo, e quelli della zona con cui si confrontano. */
        private const val NEAR = 600; private const val WIDE = 4000
        private const val WEEK = 60L * 24 * 7
        private fun distinct(l: List<Itinerary>) = l.distinctBy { i -> Triple(i.start, i.end, i.rides.map { it.line to it.from.name }) }
        /** Toglie doppioni e soluzioni battute in tutto (parte prima, arriva dopo, più cambi). */
        fun prune(list: List<Itinerary>, arriveBy: Boolean): List<Itinerary> {
            val u = distinct(list)
            val keep = u.filter { a ->
                u.none { b ->
                    b !== a && b.start >= a.start && b.end <= a.end && b.transfers <= a.transfers && b.walkMinutes <= a.walkMinutes + 5 &&
                        (b.start > a.start || b.end < a.end || b.transfers < a.transfers || b.walkMinutes < a.walkMinutes)
                }
            }
            return if (arriveBy) keep.sortedByDescending { it.start } else keep.sortedBy { it.end }
        }

        fun walkMinutes(a: LatLon, b: LatLon) = maxOf(1, Math.ceil(Geo.km(a, b) * 1.3 / 4.5 * 60).toInt())

        fun estimatedBus(from: LatLon, to: LatLon, time: Instant, arriveBy: Boolean): Itinerary {
            val sec = Zones.busMinutes(from, to) * 60L
            val s = if (arriveBy) time.minusSeconds(sec) else time
            return Itinerary(s, s.plusSeconds(sec), 0, listOf(Leg("BUS_EST", "Autobus urbano", "", "", Stop("Partenza", null, from, null, s), Stop("Arrivo", null, to, s.plusSeconds(sec), null), s, s.plusSeconds(sec))), estimated = true)
        }

        /** Il migliore per chi è in vacanza: arrivo presto, ma pochi cambi e poca strada a piedi. */
        fun best(list: List<Itinerary>, depart: Instant): Itinerary? =
            list.minByOrNull { minutesBetween(depart, it.end) + 5 * it.transfers + 0.35 * it.walkMinutes + if (it.legs.any { l -> l.mode == "BUS_EST" }) 8 else 0 }

        /**
         * Dove gli orari pubblicati sono incompleti il servizio propone giri di ore per pochi chilometri. Se a piedi si arriva prima si va a piedi;
         * se è troppo lontano e il viaggio dura più che a piedi non c'è niente di credibile (nullo): meglio una stima che lo dice.
         */
        fun sensible(list: List<Itinerary>, from: LatLon, to: LatLon, fromName: String, toName: String, depart: Instant): Itinerary? {
            val i = best(list, depart) ?: return null; val foot = walkMinutes(from, to)
            if (i.rides.isEmpty() || minutesBetween(depart, i.end) <= foot + 5) return i
            if (foot > 75) return i.takeIf { it.minutes < foot }
            val end = depart.plusSeconds(foot * 60L)
            return Itinerary(depart, end, 0, listOf(Leg("WALK", "", "", "", Stop(fromName, null, from, null, depart), Stop(toName, null, to, end, null), depart, end)), estimated = true)
        }

        fun parseItinerary(o: JSONObject): Itinerary {
            val legs = o.optJSONArray("legs").objects().map(::parseLeg)
            return Itinerary(time(o.getString("startTime")), time(o.getString("endTime")), o.optInt("transfers"), legs, o.optBoolean("estimated"))
        }

        private fun parseLeg(o: JSONObject): Leg {
            val g = o.optJSONObject("legGeometry")
            val mode = o.optString("mode"); val land = Land.of(parseStop(o.getJSONObject("from")).pos)
            return Leg(
                mode, if (mode == "WALK" || mode == "ESTIMATE") "" else if (mode.endsWith("_EST")) o.optString("routeShortName") else if (!land.italy && !land.japan) Names.world(o.str("displayName"), o.str("routeShortName"), o.str("routeLongName"), mode, o.str("agencyName")) else if (land.italy) Names.italian(o.str("routeShortName"), o.str("routeLongName"), mode) else Names.japan(o.str("routeShortName"), o.str("routeLongName"), mode, o.str("agencyName")), o.str("agencyName") ?: "",
                toward(o.str("headsign"), o.optJSONObject("tripTo")?.str("name"), land), parseStop(o.getJSONObject("from"), land.italy), parseStop(o.getJSONObject("to"), land.italy),
                time(o.getString("startTime")), time(o.getString("endTime")), o.optJSONArray("intermediateStops").objects().map { parseStop(it, land.italy) },
                g?.optString("points") ?: "", g?.optInt("precision", 6) ?: 6, o.optBoolean("realTime"),
                // Il servizio segna "cancellati" anche i cambi a piedi quando manca il tempo reale: contano solo i mezzi.
                mode != "WALK" && o.optBoolean("cancelled"),
                o.str("scheduledStartTime")?.let(::time), o.str("scheduledEndTime")?.let(::time), o.str("routeColor").orEmpty(),
            )
        }

        /** Dove va: quello che c'è scritto sul mezzo, o il capolinea. I treni di città di Parigi al posto della destinazione hanno una sigla di quattro lettere: si dice il capolinea, con la sigla accanto. */
        internal fun toward(sign: String?, end: String?, land: Land): String =
            if (sign != null && end != null && land.code == "FR" && Regex("[A-Z]{4}").matches(sign)) "${named(end, false)} ($sign)"
            // A Roma dopo il capolinea c'è la sigla interna della linea, "Battistini (MA)". In Giappone il tipo di treno sta davanti: "(Local) Hikarigaoka".
            else named(sign ?: end ?: "", land.italy).let { s -> if (land.italy) s.replace(Regex(" \\(M[A-C]1?\\)$"), "") else Regex("\\(([^)]+)\\) (.+)").matchEntire(s)?.let { "${it.groupValues[2]} (${it.groupValues[1]})" } ?: s }
        private val kinds = Regex(" (?:Underground|DLR|Rail) Station$")
        private fun named(s: String, italy: Boolean) = Names.readable(s).let { if (italy) Names.tidy(it) else Names.station(it).replace(kinds, "") }
        private fun parseStop(o: JSONObject, italy: Boolean = false) = Stop(
            when (val n = o.optString("name")) { "START" -> "Partenza"; "END" -> "Arrivo"; else -> named(n, italy) },
            o.str("stopId"), LatLon(o.getDouble("lat"), o.getDouble("lon")), o.str("arrival")?.let(::time), o.str("departure")?.let(::time), o.str("track"), o.str("tz")?.let { try { java.time.ZoneId.of(it) } catch (_: java.time.DateTimeException) { null } },
        )

        private fun time(s: String): Instant = OffsetDateTime.parse(s).toInstant()

        fun toJson(i: Itinerary): JSONObject = JSONObject().put("startTime", i.start.toString()).put("endTime", i.end.toString())
            .put("transfers", i.transfers).put("estimated", i.estimated)
            .put("legs", JSONArray(i.legs.map { l ->
                JSONObject().put("mode", l.mode).put("routeShortName", l.line).put("agencyName", l.agency).put("headsign", l.headsign).putOpt("routeColor", l.color.ifEmpty { null })
                    .put("from", stop(l.from)).put("to", stop(l.to)).put("startTime", l.start.toString()).put("endTime", l.end.toString())
                    .put("intermediateStops", JSONArray(l.stops.map(::stop))).put("realTime", l.realTime)
                    .putOpt("scheduledStartTime", l.planStart?.toString()).putOpt("scheduledEndTime", l.planEnd?.toString())
                    .put("legGeometry", JSONObject().put("points", l.polyline).put("precision", l.precision))
            }))

        private fun stop(s: Stop) = JSONObject().put("name", s.name).putOpt("stopId", s.id).put("lat", s.pos.lat).put("lon", s.pos.lon)
            .putOpt("arrival", s.arr?.toString()).putOpt("departure", s.dep?.toString()).putOpt("track", s.track).putOpt("tz", s.zone?.id)

        fun estimate(from: LatLon, to: LatLon, fromName: String, toName: String, depart: Instant): Itinerary {
            val min = Geo.estimateMinutes(from, to)
            val end = depart.plusSeconds(min * 60L)
            val walk = Geo.km(from, to) * 1.3 / 4.5 * 60 <= min + 1
            return Itinerary(
                depart, end, 0,
                listOf(Leg(if (walk) "WALK" else "ESTIMATE", "", "", "", Stop(fromName, null, from, null, depart), Stop(toName, null, to, end, null), depart, end)),
                estimated = true,
            )
        }
    }
}

object Names {
    /** Nome da mostrare per la destinazione di una stazione o corsa. */
    private val trains = listOf(
        "スーパーはこね" to "Super Hakone ", "メトロはこね" to "Metro Hakone ", "はこね" to "Hakone ", "こうや" to "Koya ", "ラピート" to "Rapi:t ", "スカイライナー" to "Skyliner ", "シティライナー" to "City Liner ", "のぞみ" to "Nozomi ", "ひかり" to "Hikari ", "こだま" to "Kodama ", "みずほ" to "Mizuho ", "さくら" to "Sakura ", "つばめ" to "Tsubame ",
        "はやぶさ" to "Hayabusa ", "はやて" to "Hayate ", "やまびこ" to "Yamabiko ", "なすの" to "Nasuno ", "つばさ" to "Tsubasa ", "こまち" to "Komachi ",
        "ときわ" to "Tokiwa ", "とき" to "Toki ", "たにがわ" to "Tanigawa ", "かがやき" to "Kagayaki ", "はくたか" to "Hakutaka ", "あさま" to "Asama ", "つるぎ" to "Tsurugi ",
        "かもめ" to "Kamome ", "はるか" to "Haruka ", "サンダーバード" to "Thunderbird ", "しらさぎ" to "Shirasagi ", "ひだ" to "Hida ", "しなの" to "Shinano ",
        "エアポート" to "Airport ", "北斗" to "Hokuto ", "ライラック" to "Lilac ", "カムイ" to "Kamui ", "すずらん" to "Suzuran ", "おおぞら" to "Ozora ", "とかち" to "Tokachi ", "オホーツク" to "Okhotsk ", "宗谷" to "Soya ", "つがる" to "Tsugaru ", "いなほ" to "Inaho ",
        "ひたち" to "Hitachi ", "踊り子" to "Odoriko ", "成田エクスプレス" to "Narita Express ", "しおさい" to "Shiosai ", "わかしお" to "Wakashio ", "くろしお" to "Kuroshio ", "こうのとり" to "Kounotori ", "きのさき" to "Kinosaki ", "はしだて" to "Hashidate ", "まいづる" to "Maizuru ",
        "スーパーはくと" to "Super Hakuto ", "やくも" to "Yakumo ", "しおかぜ" to "Shiokaze ", "いしづち" to "Ishizuchi ", "うずしお" to "Uzushio ", "南風" to "Nanpu ", "南紀" to "Nanki ", "ソニック" to "Sonic ", "にちりん" to "Nichirin ", "きりしま" to "Kirishima ", "ゆふいんの森" to "Yufuin no Mori ", "みどり" to "Midori ",
        "しまかぜ" to "Shimakaze ", "ひのとり" to "Hinotori ", "スペーシア" to "Spacia ", "リバティ" to "Liberty ", "けごん" to "Kegon ", "きぬ" to "Kinu ",
        "あずさ" to "Azusa ", "かいじ" to "Kaiji ", "みやこ路快速" to "Miyakoji Rapid ", "新快速" to "Special Rapid ", "区間快速" to "Section Rapid ",
        "快速特急" to "Rapid Ltd. Exp. ", "特急" to "Ltd. Express ", "準急" to "Semi Express ", "急行" to "Express ", "快速" to "Rapid ", "普通" to "Local ", "各停" to "Local ",
    )
    private val japanese = Regex("[\\u3040-\\u30ff\\u4e00-\\u9fff]")

    fun line(short: String?, long: String?, mode: String): String {
        var s = java.text.Normalizer.normalize(short.orEmpty(), java.text.Normalizer.Form.NFKC)
        // Alcune fonti mettono un identificativo interno al posto del nome della linea.
        if (Regex("^\\d{5,}$").matches(s)) s = ""
        // La lettera davanti è il simbolo della linea sui cartelli di JR West: attaccata al nome non si capisce.
        s = s.replace(Regex("^[A-Z](?=[\\u3040-\\u30ff\\u4e00-\\u9fff])"), "")
        for ((jp, en) in trains) if (jp in s) s = s.replace(jp, en)
        s = s.replace("号", "").replace(Regex("\\s+"), " ").trim()
        val l = long?.takeUnless { japanese.containsMatchIn(it) || Regex("^\\d{5,}$").matches(it) }
        return when {
            l != null && s.isNotEmpty() && s.length <= 4 -> "$l ($s)"
            s.isNotEmpty() -> if (japanese.containsMatchIn(s) && !s.startsWith(kind(mode))) "${kind(mode)} $s" else s
            l != null -> l
            else -> kind(mode)
        }
    }
    private fun kind(m: String) = if (m == "HIGHSPEED_RAIL") "Shinkansen" else mode(m)

    /** Se la fonte non dice la linea si dice almeno di chi è: in Giappone ogni compagnia ha i suoi ingressi e i suoi biglietti. */
    fun japan(short: String?, long: String?, mode: String, agency: String?): String {
        val name = line(short, long, mode); if (name != "Treno" && name != "Metro") return name
        val a = agency.orEmpty().trim()
        if (a == "JR" || a.startsWith("JR ") || "旅客鉄道" in a) return "Treno JR"
        return companies.firstOrNull { it.first in a }?.second ?: name
    }
    private val companies = listOf(
        "東京メトロ" to "Tokyo Metro", "東京都交通局" to "Metro Toei", "都営" to "Metro Toei", "大阪市高速電気軌道" to "Osaka Metro", "京都市交通局" to "Metro di Kyoto", "神戸市交通局" to "Metro di Kobe", "名古屋市交通局" to "Metro di Nagoya",
        "横浜市交通局" to "Metro di Yokohama", "札幌市交通局" to "Metro di Sapporo", "仙台市交通局" to "Metro di Sendai", "福岡市交通局" to "Metro di Fukuoka", "阪急電鉄" to "Treno Hankyu", "阪神電気鉄道" to "Treno Hanshin", "京阪電気鉄道" to "Treno Keihan",
        "近畿日本鉄道" to "Treno Kintetsu", "南海電気鉄道" to "Treno Nankai", "山陽電気鉄道" to "Treno Sanyo", "神戸電鉄" to "Treno Shintetsu", "叡山電鉄" to "Treno Eizan", "京福電気鉄道" to "Tram Randen", "名古屋鉄道" to "Treno Meitetsu", "西日本鉄道" to "Treno Nishitetsu",
        "広島電鉄" to "Tram Hiroden", "広島高速交通" to "Astram Line", "京王電鉄" to "Treno Keio", "小田急電鉄" to "Treno Odakyu", "東急電鉄" to "Treno Tokyu", "西武鉄道" to "Treno Seibu", "東武鉄道" to "Treno Tobu", "京成電鉄" to "Treno Keisei", "京浜急行電鉄" to "Treno Keikyu",
        "相模鉄道" to "Treno Sotetsu", "江ノ島電鉄" to "Treno Enoden", "箱根登山鉄道" to "Treno Hakone Tozan", "富士急行" to "Treno Fujikyu", "富士山麓電気鉄道" to "Treno Fujikyu", "東京臨海高速鉄道" to "Treno Rinkai", "首都圏新都市鉄道" to "Tsukuba Express", "ゆりかもめ" to "Yurikamome", "東京モノレール" to "Tokyo Monorail", "大阪モノレール" to "Osaka Monorail",
    )

    /** "อาคารไทมส์;Times Square": alcune fonti scrivono il nome in due lingue. Si tiene la parte leggibile. */
    fun readable(s: String): String {
        if (';' !in s) return s
        val p = s.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        return p.firstOrNull { t -> t.count { it.isLetter() && it.code < 0x250 } * 2 > t.count(Char::isLetter) } ?: p.firstOrNull() ?: s
    }

    /** I numeri di servizio: "123456", e in Gran Bretagna "SN130801". Su un tabellone non ci sono. */
    private val inner = Regex("\\d{6,}|[A-Z]{2}\\d{6}")
    private val train = Regex("(?i)express|rail|train|\\bline\\b|overground|^treno")
    /** Altri paesi: "Metro 14", "Bus 38", "AVE 03103", "Treno Southern". Riletto da un programma salvato resta uguale. */
    fun world(display: String?, short: String?, long: String?, mode: String, agency: String? = null): String {
        // Alcune fonti mettono codici interni come "FRPNO -> GBSPX" al posto del nome della linea.
        val s = listOf(display, short).firstNotNullOfOrNull { t -> t?.trim()?.let(::readable)?.takeIf { it.isNotEmpty() && it.length <= 38 && "->" !in it && !inner.matches(it) && (!rail(mode) || latin(it)) } }.orEmpty()
        val kind = when (mode) { "SUBWAY" -> "Metro"; "TRAM" -> "Tram"; "BUS", "COACH" -> "Bus"; "FERRY" -> "Traghetto"; else -> "" }
        return when {
            s.isEmpty() -> listOfNotNull(long, agency.takeIf { rail(mode) }).map { readable(it).trim() }.firstOrNull { it.length in 2..32 && "->" !in it && (!rail(mode) || latin(it)) }?.let { if (rail(mode) && !train.containsMatchIn(it)) "Treno $it" else it } ?: mode(mode)
            kind.isEmpty() -> if (s.all(Char::isDigit)) "Treno $s" else s
            s.startsWith(kind, true) || s == mode(mode) -> s
            else -> "$kind $s"
        }
    }

    private fun rail(mode: String) = mode.endsWith("RAIL") || mode in setOf("SUBURBAN", "LONG_DISTANCE", "NIGHT_RAIL")
    private fun latin(s: String) = s.any { it.isDigit() || it.isLetter() && it.code < 0x250 }

    /** "Metro M3", "Tram 1", "S6". Riletto da un programma salvato resta uguale. */
    fun italian(short: String?, long: String?, mode: String): String {
        // A Roma la linea A nei dati si chiama "MEA": sui cartelli è solo "A".
        val s = short.orEmpty().trim().takeUnless { Regex("\\d{6,}").matches(it) }.orEmpty().let { t -> if (mode == "SUBWAY") Regex("ME([A-C]1?)").matchEntire(t)?.groupValues?.get(1) ?: t else t }
        val kind = when (mode) { "SUBWAY" -> "Metro"; "TRAM" -> "Tram"; "BUS", "COACH" -> "Bus"; "HIGHSPEED_RAIL" -> "Alta velocità"; else -> "" }
        return when {
            s.isEmpty() -> long?.trim()?.takeIf { it.length in 2..40 } ?: kind.ifEmpty { mode(mode) }
            kind.isEmpty() || s.startsWith(kind) -> s
            mode == "SUBWAY" && s.all(Char::isDigit) -> "Metro M$s"
            else -> "$kind $s"
        }
    }

    fun mode(m: String) = when (m) {
        "WALK" -> "A piedi"
        "HIGHSPEED_RAIL" -> "Alta velocità"
        "SUBWAY" -> "Metro"
        "BUS", "COACH" -> "Autobus"
        "TRAM" -> "Tram"
        "FERRY" -> "Traghetto"
        "AIRPLANE" -> "Aereo"
        "FUNICULAR", "AERIAL_LIFT", "CABLE_CAR" -> "Funivia o funicolare"
        "ESTIMATE" -> "Tragitto stimato"
        else -> "Treno"
    }

    private val short = mapOf("v.le" to "Viale", "vle" to "Viale", "p.za" to "Piazza", "p.zza" to "Piazza", "pza" to "Piazza", "pzza" to "Piazza", "p.le" to "Piazzale", "ple" to "Piazzale", "l.go" to "Largo", "c.so" to "Corso", "cso" to "Corso", "p.ta" to "Porta", "f.lli" to "Fratelli", "staz." to "Stazione", "osp." to "Ospedale")
    private val loud = Regex("(?<![\\p{L}.])\\p{Lu}{4,}(?![\\p{L}.])")
    private val streets = setOf("Via", "Viale", "Piazza", "Piazzale", "Largo", "Corso", "Vicolo", "Strada")
    private val joined = setOf("di", "da", "del", "dello", "della", "dei", "degli", "delle", "dal", "dalla", "al", "allo", "alla", "ai", "agli", "alle", "in", "e", "ed", "a", "su", "sul", "sulla", "per", "con", "la", "le", "lo", "il", "i", "gli", "ex")
    private val capital = setOf("fs", "fn", "fnm", "ma", "mb", "mc", "ii", "iii", "iv", "vii", "viii", "ix", "xi", "xii", "xiii", "xiv", "xv", "xvi", "xvii", "xviii", "xix", "xx", "xxi", "xxii", "xxiii", "xxiv", "xxv")
    /** Le fermate italiane scritte tutte minuscole o tutte maiuscole: "v.le ungheria" -> "Viale Ungheria", "ROGOREDO FS" -> "Rogoredo FS", "via pizzolpasso via del futurismo" -> "Via Pizzolpasso / Via del Futurismo". Quelle già scritte bene restano. */
    fun tidy(s: String): String {
        // "MILANO Mecenate": solo la città è gridata. "Giovanni XXIII" invece va bene così.
        if (s.length < 3 || s.any(Char::isLowerCase) && s.any(Char::isUpperCase)) return loud.replace(s) { m -> if (m.value.all { it in "IVXLC" }) m.value else m.value[0] + m.value.drop(1).lowercase() }
        fun up(w: String) = w.replaceFirstChar(Char::uppercaseChar)
        fun piece(w: String, first: Boolean): String {
            if (w in capital || Regex("m\\d|(?:[a-z]\\.){2,}[a-z]?").matches(w)) return w.uppercase()
            if (!first && w in joined) return w
            val q = w.indexOfFirst { it == '\'' || it == '’' }
            if (q in 1 until w.lastIndex) return w.substring(0, q + 1).let { a -> if (!first && (q == 1 && a[0] == 'd' || a.dropLast(1) in setOf("dell", "all", "nell", "dall", "sull"))) a else up(a) } + up(w.substring(q + 1))
            return up(w)
        }
        val out = ArrayList<String>()
        for (w in s.lowercase().trim().split(Regex("\\s+"))) {
            val word = short[w] ?: Regex("[^\\s\\-/()]+").replace(w) { m -> piece(m.value, out.isEmpty() || m.range.first > 0) }
            if (word in streets && out.isNotEmpty() && out.last() !in setOf("/", "-") && out.first() in streets) out += "/"
            out += word
        }
        return out.joinToString(" ")
    }

    /** "SHIN-OSAKA" -> "Shin-Osaka"; lascia intatti i nomi già scritti bene. */
    fun station(s: String): String {
        if (s.length < 3 || s.any { it.isLowerCase() }) return s
        val b = StringBuilder()
        var up = true
        for (ch in s) { b.append(if (up) ch.uppercaseChar() else ch.lowercaseChar()); up = !ch.isLetterOrDigit() && ch != '\'' }
        return b.toString()
    }
}