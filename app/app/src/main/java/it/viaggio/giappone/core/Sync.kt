package it.viaggio.giappone.core

import java.time.LocalDate
import java.time.LocalTime
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Una voce sincronizzata: il testo (nullo se cancellata) e quando è cambiata. Un viaggio cancellato ricorda il nome, nel caso torni. */
data class Rec(val v: String?, val t: Long, val gone: Boolean = v == null)

class SyncException(message: String) : Exception(message)

/**
 * I viaggi come elenco di voci, ognuna con la data dell'ultima modifica: per unire due dispositivi vince la più recente.
 * L'unione dà lo stesso risultato in qualunque ordine, quindi due telefoni che salvano insieme non si cancellano i dati.
 *
 * Chiavi: "viaggio|box", "viaggio|trip", "viaggio|lodgings|id", "viaggio|wishes|id", "viaggio|tickets|id", "viaggio|plan|giorno", "|book|id", "|seen|id" (posti visti), "|seenreg|id" (regioni segnate a mano), "|set|dispositivo" (tema e notifiche, uno per telefono).
 */
object Sync {
    /**
     * 2: ci sono anche i posti visti; 3: spese, compagni e assicurazione; 4: viaggi conclusi, città scelta e giornate passate.
     * Un'app più vecchia li crederebbe cancellati, o riaprirebbe un viaggio concluso: deve fermarsi e chiedere l'aggiornamento.
     */
    const val FORMAT = 4
    private const val MARK = "viaggio-nel-mondo-sync"
    private const val DAY = 86_400_000L
    private val lists = listOf("lodgings", "wishes", "tickets") + Box.extra
    /** Le voci con un codice a caso: solo queste dicono che due viaggi sono lo stesso. Lo stesso compagno, o lo stesso luogo scartato, può stare in viaggi diversi. */
    private val unique = setOf("lodgings", "wishes", "tickets", "spend", "safe")
    private val uid = Regex("[a-z0-9]{8,40}")
    fun newUid() = java.util.UUID.randomUUID().toString().replace("-", "")

    /** Lo stesso contenuto dà sempre lo stesso testo, qualunque sia l'ordine dei campi. */
    fun canon(x: Any?): String = when (x) {
        is JSONObject -> x.keys().asSequence().sorted().filter { !x.isNull(it) }.joinToString(",", "{", "}") { JSONObject.quote(it) + ":" + canon(x.get(it)) }
        is JSONArray -> (0 until x.length()).joinToString(",", "[", "]") { canon(x.get(it)) }
        is String -> JSONObject.quote(x)
        is Number -> JSONObject.numberToString(x)
        else -> x.toString()
    }

    private fun str(all: Map<String, *>, k: String) = all[k] as? String

    /** Quello che c'è adesso sul telefono. Se qualcosa non si legge si ferma: un dato rovinato non deve sembrare cancellato. */
    fun collect(all: Map<String, *>, boxes: List<Box>, uids: Map<String, String>): Map<String, String> = try {
        val out = HashMap<String, String>()
        for (b in boxes) {
            val u = uids[b.id] ?: continue
            out["$u|box"] = canon(b.save())
            str(all, b.id + "trip")?.let { out["$u|trip"] = it }; str(all, b.id + Pilot.KEY)?.let { out["$u|${Pilot.KEY}"] = it }
            for (l in lists) str(all, b.id + l)?.let { s -> JSONArray(s).objects().forEach { o -> out["$u|$l|${o.getString("id")}"] = canon(o) } }
            all.keys.filter { it.startsWith(b.id + "plan/") }.forEach { k -> str(all, k)?.let { out["$u|plan|${k.substring(b.id.length + 5)}"] = canon(JSONObject(it)) } }
        }
        str(all, "book")?.let { s -> JSONObject(s).let { o -> o.keys().forEach { k -> out["|book|$k"] = canon(o.getJSONObject(k)) } } }
        str(all, SeenPlace.KEY)?.let { s -> JSONArray(s).objects().forEach { o -> out["|seen|${o.getString("id")}"] = canon(o) } }
        str(all, SeenPlace.REGIONS)?.let { s -> JSONObject(s).let { o -> o.keys().forEach { k -> out["|seenreg|$k"] = canon(o.getJSONObject(k)) } } }
        str(all, Habits.DEVICE)?.let { d -> Habits.of(all).text()?.let { out[Habits.MARK + d] = it } }
        out
    } catch (_: JSONException) { throw SyncException("Un dato salvato su questo telefono è rovinato: non sincronizzo, per non rovinare anche gli altri.") }

    /** Vero se c'è qualcosa da portare altrove: un viaggio vuoto e senza nome non serve. */
    fun worth(all: Map<String, *>, b: Box) =
        // Il primo viaggio nasce da solo, con il suo paese: finché è vuoto lascia il posto a quelli che arrivano.
        b.name.isNotBlank() || b.town != null || b.closed != null || b.id.isNotEmpty() && b.dest.isNotBlank() || str(all, b.id + "trip") != null || lists.any { (str(all, b.id + it) ?: "[]").length > 2 } || all.keys.any { it.startsWith(b.id + "plan/") }

    /** Dà un'identità comune ai viaggi: se quello online ha le stesse voci (per esempio da una copia ripristinata) è lo stesso viaggio, non uno nuovo. */
    fun identify(all: Map<String, *>, boxes: List<Box>, uids: Map<String, String>, cloud: Map<String, Rec>): Pair<Map<String, String>, Set<String>> {
        val out = uids.filterKeys { id -> boxes.any { it.id == id } }.toMutableMap(); val adopted = HashSet<String>()
        for (b in boxes) if (b.id !in out && worth(all, b)) {
            val mine = collect(all, listOf(b), mapOf(b.id to "x")).keys.map { it.substringAfter('|') }.filter { it.substringBefore('|') in unique && !it.endsWith("|vecchio") }.toSet()
            val same = cloud.entries.filter { !it.value.gone && it.key.substringAfter('|') in mine }.map { it.key.substringBefore('|') }
                .filter { u -> u !in out.values && cloud["$u|box"]?.gone == false }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            out[b.id] = same?.also { adopted += it } ?: newUid()
        }
        return out to adopted
    }

    /** Segna cosa è cambiato dall'ultima volta. [old]: viaggi appena riconosciuti online, dove a parità di voce vale quella online. */
    fun advance(before: Map<String, Rec>, now: Map<String, String>, at: Long, old: Set<String> = emptySet()): Map<String, Rec> {
        val out = HashMap(before)
        now.forEach { (k, v) -> val b = before[k]; if (b == null || b.gone || b.v != v) out[k] = Rec(v, if (b == null && k.substringBefore('|') in old) 1 else maxOf(at, (b?.t ?: 0) + 1)) }
        // Le impostazioni degli altri telefoni non sono di questo: non le ha cancellate nessuno.
        before.forEach { (k, r) -> if (!r.gone && k !in now && !k.startsWith(Habits.MARK)) out[k] = Rec(r.v.takeIf { k.endsWith("|box") }, maxOf(at, r.t + 1), true) }
        return out
    }

    private fun newer(a: Rec, b: Rec) = if (a.t != b.t) (if (a.t > b.t) a else b) else if (a.gone != b.gone) (if (a.gone) b else a) else if (a.v.orEmpty() >= b.v.orEmpty()) a else b

    fun merge(a: Map<String, Rec>, b: Map<String, Rec>): Map<String, Rec> {
        val out = HashMap(a); b.forEach { (k, r) -> out[k] = out[k]?.let { newer(it, r) } ?: r }
        // Qualcuno ha aggiunto o cambiato qualcosa dopo che un altro dispositivo aveva cancellato il viaggio: il viaggio torna, con quella voce.
        for ((k, r) in out.entries.filter { it.key.endsWith("|box") && it.value.gone && it.value.v != null }.map { it.key to it.value }) {
            val u = k.removeSuffix("box"); val last = out.entries.filter { it.key.startsWith(u) && it.key != k && !it.value.gone }.maxOfOrNull { it.value.t }
            if (last != null && last > r.t) out[k] = Rec(r.v, last)
        }
        return out
    }

    /** Le cancellazioni molto vecchie non servono più a nessuno. */
    fun prune(m: Map<String, Rec>, now: Long): Map<String, Rec> {
        val phones = m.filterKeys { it.startsWith(Habits.MARK) }.entries.sortedByDescending { it.value.t }.take(5).map { it.key }.toSet()
        return m.filter { (k, r) -> (!r.gone || now - r.t < 400 * DAY) && (!k.startsWith(Habits.MARK) || k in phones) }
    }

    fun write(m: Map<String, Rec>): String = JSONObject().put("tipo", MARK).put("formato", FORMAT)
        .put("voci", JSONObject().apply { m.toSortedMap().forEach { (k, r) -> put(k, JSONObject().put("t", r.t).putOpt("v", r.v).apply { if (r.gone) put("x", true) }) } }).toString()

    fun read(text: String): Map<String, Rec> = try {
        val o = JSONObject(text)
        if (o.optString("tipo") != MARK) throw SyncException("I dati online non sono quelli dell'app.")
        if (o.getInt("formato") > FORMAT) throw SyncException("Un altro dispositivo usa una versione più nuova: aggiorna l'app anche qui.")
        val l = o.getJSONObject("voci")
        l.keys().asSequence().associateWith { k -> l.getJSONObject(k).let { Rec(it.str("v"), it.getLong("t"), it.optBoolean("x")) } }
    } catch (_: JSONException) { throw SyncException("I dati online sono rovinati: non cambio nulla su questo telefono.") }

    /** I file dei biglietti ancora in uso. Le foto delle versioni fino alla 2.4 non contano più: spariscono anche da qui. */
    fun files(m: Map<String, Rec>): Set<String> = m.filter { !it.value.gone && "|tickets|" in it.key && m[it.key.substringBefore('|') + "|box"]?.gone == false }
        .flatMap { (_, r) -> JSONObject(r.v!!).optJSONArray("fi")?.let { a -> (0 until a.length()).map(a::getString) }.orEmpty() }.filterNot { it.endsWith(".jpg") }.toSet()

    /** Cosa cambiare sul telefono: valori da scrivere (nullo = togliere), elenco dei viaggi e loro identità. */
    class Change(val put: Map<String, String?>, val boxes: List<Box>, val uids: Map<String, String>)

    /** Porta sul telefono lo stato unito. Ogni voce si ricontrolla: se una non si legge non cambia nulla. */
    fun apply(m: Map<String, Rec>, all: Map<String, *>, boxes: List<Box>, uids: Map<String, String>): Change = try {
        val put = HashMap<String, String?>(); val ids = uids.toMutableMap(); val list = mutableListOf<Box>()
        fun set(k: String, v: String?) { if (str(all, k) != v) put[k] = v }
        val back = uids.entries.associate { it.value to it.key }
        val live = m.filterKeys { it.endsWith("|box") }.mapKeys { it.key.removeSuffix("|box") }.filterKeys(uid::matches)
        fun fill(u: String, id: String) {
            val mine = m.filterKeys { it.startsWith("$u|") }.filterValues { !it.gone }.mapKeys { it.key.substring(u.length + 1) }
            set(id + "trip", mine["trip"]?.v?.also { Trip.of(it) }); set(id + Pilot.KEY, mine[Pilot.KEY]?.v)
            for (l in lists) {
                val now = mine.filterKeys { it.startsWith("$l|") }.mapKeys { it.key.substringAfter('|') }
                val had = str(all, id + l)?.let { JSONArray(it).objects() }.orEmpty(); val order = had.map { it.getString("id") }
                // Se non è cambiato nulla il testo resta quello che è, senza riscriverlo.
                if (now.size == had.size && had.all { now[it.getString("id")]?.v == canon(it) }) continue
                val items = now.entries.sortedWith(compareBy({ order.indexOf(it.key).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it.key })).map { JSONObject(it.value.v!!) }.let { x -> if (l == "lodgings") x.sortedBy { it.str("in") ?: "9999" } else x }
                val text = JSONArray(items).toString()
                put[id + l] = if (items.isEmpty()) null else when (l) {
                    "lodgings" -> text.also { Lodging.list(it) }
                    "wishes" -> JSONArray(Wish.list(text).map { w -> w.copy(link = Import.savedLink(w.link)) }.map { it.toJson() }).toString()
                    "people" -> text.also { Person.list(it) }
                    "spend" -> text.also { Expense.list(it) }
                    "safe" -> text.also { Cover.list(it) }
                    Skip.KEY -> text.also { Skip.list(it) }
                    else -> text.also { Ticket.list(it) }.let { Ticket.dropPhotos(it) ?: it }
                }
            }
            val days = mine.filterKeys { it.startsWith("plan|") }.mapKeys { it.key.substring(5) }.onEach { (d, r) -> require(JSONObject(r.v!!).getString("day") == LocalDate.parse(d).toString()) }
            val open = str(all, id + "dayplan")?.let { JSONObject(it).optString("day") }
            for (d in days.keys + all.keys.filter { it.startsWith(id + "plan/") }.map { it.substring(id.length + 5) }) {
                val v = days[d]?.v; if (str(all, "${id}plan/$d")?.let { canon(JSONObject(it)) } == v) continue
                put["${id}plan/$d"] = v; if (d == open) put[id + "dayplan"] = v
            }
        }
        for (b in boxes) {
            val u = uids[b.id]; if (u == null) { if (worth(all, b)) list += b; continue }
            val r = live[u]
            if (r == null || r.gone) { Box.keys(b.id, all.keys).forEach { put[it] = null }; ids.remove(b.id); continue }
            list += Box.of(b.id, JSONObject(r.v!!)); fill(u, b.id)
        }
        for ((u, r) in live.entries.sortedBy { it.value.t }) if (!r.gone && u !in back) {
            val id = Box.fresh().id; list += Box.of(id, JSONObject(r.v!!)); ids[id] = u; fill(u, id)
        }
        val picks = JSONObject(); m.forEach { (k, r) -> if (k.startsWith("|book|") && !r.gone) picks.put(k.substring(6), JSONObject(r.v!!)) }
        val now = str(all, "book")?.let { canon(JSONObject(it)) } ?: "{}"
        if (now != canon(picks)) put["book"] = Pick.json(Pick.map(picks.toString()))
        val had = str(all, SeenPlace.KEY)?.let { JSONArray(it).objects() }.orEmpty(); val order = had.map { it.getString("id") }
        val places = m.filter { it.key.startsWith("|seen|") && !it.value.gone }.mapKeys { it.key.substring(6) }
        if (places.size != had.size || had.any { places[it.getString("id")]?.v != canon(it) })
            put[SeenPlace.KEY] = SeenPlace.json(SeenPlace.list(JSONArray(places.entries.sortedWith(compareBy({ order.indexOf(it.key).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it.key })).map { JSONObject(it.value.v!!) }).toString()))
        val marks = JSONObject(); m.forEach { (k, r) -> if (k.startsWith("|seenreg|") && !r.gone) marks.put(k.substring(9), JSONObject(r.v!!)) }
        if ((str(all, SeenPlace.REGIONS)?.let { canon(JSONObject(it)) } ?: "{}") != canon(marks)) put[SeenPlace.REGIONS] = SeenPlace.json(SeenPlace.regions(marks.toString()))
        Change(put, list.ifEmpty { boxes.filter { it.id !in uids }.take(1).ifEmpty { listOf(Box("")) } }, ids)
    } catch (_: JSONException) { throw SyncException(BAD) } catch (_: RuntimeException) { throw SyncException(BAD) }
    private const val BAD = "Un dato online non si legge: non cambio nulla su questo telefono."

    fun time(at: Long): String = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).let { (if (it.toLocalDate() == LocalDate.now()) "oggi" else "il ${it.dayOfMonth}/${it.monthValue}") + " alle " + it.toLocalTime().truncatedTo(java.time.temporal.ChronoUnit.MINUTES).let(LocalTime::toString) }
}

/** Tema e notifiche scelti su un telefono. Si riprendono su un telefono nuovo; dopo, ognuno tiene i suoi. */
data class Habits(val theme: String = "glass", val sun: Boolean = false, val alerts: Boolean = false, val lead: Int? = null, val check: Boolean = false, val auto: Boolean? = null) {
    /** Nullo se non è stato scelto niente: non c'è nulla da salvare. */
    fun text(): String? = if (this == Habits()) null else Sync.canon(JSONObject().put("t", theme).put("s", sun).put("a", alerts).putOpt("l", lead).put("c", check).putOpt("v", auto))
    companion object {
        const val DEVICE = "device"; const val MARK = "|set|"
        val themes = setOf("glass", "minimal", "nero")
        fun of(all: Map<String, *>) = Habits((all["theme"] as? String)?.takeIf { it in themes } ?: "glass", all["sun"] == true, all["alerts"] == true, all["al_lead"] as? Int, all["al_check"] == true, all["seenauto"] as? Boolean)
        fun read(s: String?): Habits? = try { s?.let { JSONObject(it) }?.let { o -> Habits(o.optString("t").takeIf { it in themes } ?: "glass", o.optBoolean("s"), o.optBoolean("a"), if (o.has("l")) Notices.lead(o.optInt("l")) else null, o.optBoolean("c"), if (o.has("v")) o.optBoolean("v") else null) } } catch (_: JSONException) { null }
        /** Quelle dell'ultimo telefono usato, diverso da questo. */
        fun last(m: Map<String, Rec>, device: String?): Habits? = m.filter { it.key.startsWith(MARK) && !it.value.gone && it.key != MARK + device }.maxByOrNull { it.value.t }?.value?.v.let(::read)
    }
}

/** Dove stanno i dati comuni: una cartella riservata all'app nell'account dell'utente. */
interface Cloud {
    class Item(val id: String, val name: String, val changed: Long)
    fun list(): List<Item>
    fun read(id: String): ByteArray
    fun create(name: String, bytes: ByteArray)
    fun update(id: String, bytes: ByteArray)
    fun delete(id: String)
}

/** Un giro di sincronizzazione. Non scrive sul telefono: dà le modifiche, che si applicano solo se nel frattempo niente è cambiato. */
class Syncer(private val cloud: Cloud, private val readFile: (String) -> ByteArray?, private val hasFile: (String) -> Boolean) {
    class Result(val change: Sync.Change, val state: Map<String, Rec>, val images: Map<String, ByteArray>, val missing: Int)

    /** [before]: lo stato dell'ultima volta. Se è andato perso (nullo) non si sa che cosa è cambiato qui: a parità di voce vale quella online, e non si cancella niente. */
    fun run(all: Map<String, *>, boxes: List<Box>, uids: Map<String, String>, before: Map<String, Rec>?, now: Long): Result {
        val items = cloud.list(); val states = items.filter { it.name == NAME }.sortedBy { it.id }
        val texts = states.map { String(cloud.read(it.id)) }
        val far = texts.map(Sync::read).fold(emptyMap<String, Rec>()) { a, b -> Sync.merge(a, b) }
        val (ids, found) = Sync.identify(all, boxes, uids, far); val old = if (before == null) ids.values.toSet() + "" else found
        val near = Sync.advance(before.orEmpty(), Sync.collect(all, boxes, ids), now, old)
        val state = Sync.prune(Sync.merge(near, far), now)
        val change = Sync.apply(state, all, boxes, ids)
        // Prima le immagini, poi l'elenco che le nomina: chi legge a metà non trova biglietti senza foto.
        val want = Sync.files(state); val there = items.filter { it.name != NAME }.groupBy { it.name }
        for (n in want) if (n !in there) readFile(n)?.let { cloud.create(n, it) }
        val images = HashMap<String, ByteArray>(); var missing = 0
        for (n in want) if (!hasFile(n)) { val f = there[n]?.firstOrNull(); if (f == null) missing++ else images[n] = cloud.read(f.id) }
        val text = Sync.write(state)
        if (states.isEmpty()) cloud.create(NAME, text.toByteArray()) else if (text != texts[0] || states.size > 1) cloud.update(states[0].id, text.toByteArray())
        // Due dispositivi collegati nello stesso momento possono creare due elenchi: qui sono già uniti.
        states.drop(1).forEach { cloud.delete(it.id) }
        // Un'immagine recente può essere di un altro dispositivo che sta ancora salvando.
        there.forEach { (n, l) -> if (n !in want) l.filter { now - it.changed > 86_400_000L }.forEach { cloud.delete(it.id) } }
        return Result(change, state, images, missing)
    }
    companion object { const val NAME = "viaggi.json" }
}
