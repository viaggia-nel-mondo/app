package it.viaggio.giappone.core

import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Un desiderio è senza data; gli altri hanno un giorno preciso e, quasi sempre, un'ora. */
enum class WishKind(val emoji: String) { DESIDERIO("💛"), PRENOTAZIONE("📌"), ARRIVO("🛬"), PARTENZA("🛫") }

/** Qualcosa da vedere o già prenotato. Senza [place] il post è salvato ma il luogo è ancora da riconoscere. */
data class Wish(
    val id: String, val name: String, val place: Place? = null, val kind: WishKind = WishKind.DESIDERIO,
    val date: LocalDate? = null, val time: LocalTime? = null, val minutes: Int? = null, val note: String = "", val link: String = "", val done: Boolean = false,
) {
    val fixed get() = kind != WishKind.DESIDERIO && date != null

    fun toJson(): JSONObject = JSONObject().put("id", id).put("n", name).putOpt("p", place?.toJson()).put("k", kind.name)
        .putOpt("d", date?.toString()).putOpt("t", time?.toString()).putOpt("m", minutes).put("o", note).put("l", link).put("x", done)

    companion object {
        fun fromJson(o: JSONObject) = Wish(
            o.getString("id"), o.getString("n"), o.optJSONObject("p")?.let(Place::fromJson), WishKind.valueOf(o.getString("k")),
            o.str("d")?.let(LocalDate::parse), o.str("t")?.let(LocalTime::parse), if (o.has("m")) o.getInt("m") else null, o.optString("o"), o.optString("l"), o.optBoolean("x"),
        )
        fun list(json: String?): List<Wish> = json?.let { JSONArray(it).objects().map(::fromJson) }.orEmpty()
    }
}

/** Quanto letto da un file o da una mail: va sempre rivisto prima di salvarlo. */
data class Draft(
    val trip: Trip? = null, val hotels: List<Hotel> = emptyList(), val items: List<Item> = emptyList(), val problems: List<String> = emptyList(), val source: String = "", val tickets: List<Ticket> = emptyList(),
) {
    data class Hotel(val name: String, val address: String, val localAddress: String, val phone: String, val checkIn: LocalDate?, val checkOut: LocalDate?, val booking: String, val pos: LatLon?)
    data class Item(val kind: WishKind, val name: String, val localName: String, val address: String, val area: String, val cat: Cat, val date: LocalDate?, val time: LocalTime?, val minutes: Int?, val note: String, val link: String, val pos: LatLon?)
    /** Per un volo in partenza conta l'ora in cui essere in aeroporto: tre ore prima, anche se è la sera precedente. */
    companion object { fun wish(i: Item, place: Place?, id: String): Wish {
        val base = Wish(id, i.name, place, i.kind, i.date, i.time, i.minutes, i.note, i.link)
        if (i.kind != WishKind.PARTENZA || i.date == null || i.time == null) return base
        val at = i.date.atTime(i.time).minusHours(3)
        return base.copy(date = at.toLocalDate(), time = at.toLocalTime(), minutes = 180, note = "Volo alle ${i.time} del ${i.date.dayOfMonth}/${i.date.monthValue}: in aeroporto 3 ore prima." + if (i.note.isBlank()) "" else " ${i.note}")
    } }
    val empty get() = trip == null && hotels.isEmpty() && items.isEmpty() && tickets.isEmpty()
}

/** Controlla i link salvati. L'importazione da Instagram non c'è più dalla 2.5: i post aggiunti prima restano apribili. */
object Import {
    private val instagram = Regex("https://(?:www\\.)?instagram\\.com/(?:[A-Za-z0-9_.]+/)?(p|reel|reels|tv)/([A-Za-z0-9_-]{5,40})")
    private fun postLink(text: String): String? = instagram.find(text)?.let { "https://www.instagram.com/${if (it.groupValues[1] == "p") "p" else "reel"}/${it.groupValues[2]}/" }

    /** I link salvati possono essere solo post di Instagram o luoghi di Google Maps, anche quando arrivano da una copia. */
    fun savedLink(s: String): String = postLink(s) ?: s.take(300).takeIf(MapsList::isMaps).orEmpty()
}

/** Quanto si somigliano due nomi di luogo: serve a non accettare a occhi chiusi il primo risultato di una ricerca. */
object Match {
    private val generic = setOf("the", "hotel", "temple", "shrine", "station", "park", "museum", "tempio", "santuario", "parco", "museo", "giardino", "garden", "castle", "castello", "restaurant", "ristorante", "cafe", "caffe", "market", "mercato", "tokyo", "kyoto", "osaka", "nara", "japan", "giappone", "paris", "parigi", "london", "londra", "roma", "rome", "bangkok", "museu", "musee", "di", "le", "la", "les", "el", "de", "del", "della", "of", "in", "and", "jr", "monte", "mount", "mt", "tower", "torre", "ji", "jinja", "dera", "jo")
    private fun norm(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKD).replace(Regex("[\\u0300-\\u036f]"), "").lowercase()
    private fun words(s: String) = norm(s).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    /** Lo stesso luogo sotto nomi diversi ("Osaka Castle" e "Castello di Osaka"). */
    fun same(a: Place, b: Place): Boolean = (a.wikidata != null && a.wikidata == b.wikidata) ||
        (Geo.km(a.pos, b.pos) < .6 && a.localName.isNotBlank() && b.localName.isNotBlank() && score(a.localName, b.localName) >= .85) ||
        (Geo.km(a.pos, b.pos) < .15 && score(a.name, b.name) >= .75)

    private val words2 = mapOf("castello" to "castle", "parco" to "park", "giardino" to "garden", "giardini" to "garden", "gardens" to "garden", "tempio" to "temple", "santuario" to "shrine", "museo" to "museum", "torre" to "tower", "porta" to "gate", "palazzo" to "palace", "ponte" to "bridge", "chateau" to "castle", "schloss" to "castle", "jardin" to "garden", "parc" to "park", "musee" to "museum")
    private val small = setOf("di", "le", "la", "les", "el", "de", "del", "della", "dell", "of", "in", "and", "the", "jr", "d", "l", "e", "a", "il", "ji", "jo", "dera", "jinja")
    private val royal = Regex("(?i)castell|castle|palazzo (imperiale|reale)|(imperial|royal) palace|\\bpalace\\b|residenza (imperiale|reale)")
    private fun core(s: String) = words(s).map { words2[it] ?: it }.filter { it !in small }.toSet()

    /** Lo stesso luogo, o due pezzi dello stesso complesso ("Castello di Osaka" e "Osaka Castle Park"): visitarne uno è come vederli entrambi. */
    fun overlap(a: Place, b: Place): Boolean {
        // Un negozio particolare accanto a un museo non è il museo: è proprio quello che si cerca.
        if (Niche.has(a) || Niche.has(b)) return a.twin(b) || same(a, b)
        val km = Geo.km(a.pos, b.pos); if (km < .12) return true
        if (a.wikidata != null && a.wikidata == b.wikidata) return true
        if (km > 1.2) return false
        if (same(a, b)) return true
        // Il Castello di Edo è il Palazzo imperiale di Tokyo: due voci, un posto solo.
        if (km < .8 && a.cat == Cat.ATTRAZIONE && b.cat == Cat.ATTRAZIONE && royal.containsMatchIn("${a.name} ${a.description.orEmpty()}") && royal.containsMatchIn("${b.name} ${b.description.orEmpty()}")) return true
        val la = norm(a.localName).filter(Char::isLetterOrDigit); val lb = norm(b.localName).filter(Char::isLetterOrDigit)
        val short = minOf(la.length, lb.length); val cjk = la.any { it.code in 0x3040..0x9fff } && lb.any { it.code in 0x3040..0x9fff }
        if (cjk && short >= 3 && (la.startsWith(lb) || lb.startsWith(la))) return true
        val ka = core(a.name); val kb = core(b.name); val less = if (ka.size <= kb.size) ka else kb; val more = if (ka.size <= kb.size) kb else ka
        if (less.isEmpty() || !more.containsAll(less)) return false
        // Una parola sola può essere il nome del quartiere: vale solo se i due luoghi si toccano.
        return less.size >= 2 || km < .4 && less.single().length >= 4
    }

    fun score(wanted: String, found: String): Double {
        val a = words(wanted); val b = words(found); if (a.isEmpty() || b.isEmpty()) return 0.0
        val ja = a.joinToString(""); val jb = b.joinToString("")
        if (ja == jb) return 1.0
        val short = minOf(ja.length, jb.length); val cjk = ja.any { it.code in 0x3040..0x9fff }
        // Il trovato può dire di più ("音羽山清水寺"), non di meno: "Shibuya" non è "Shibuya Sky".
        if (short >= (if (cjk) 2 else 5) && ja in jb && a.any { it !in generic }) return if (cjk) 0.9 else 0.8
        if (cjk && short >= 2 && jb in ja) return 0.9 * jb.length / ja.length
        val ka = a.filter { it !in generic }.toSet(); val kb = b.filter { it !in generic }.toSet()
        if (ka.isEmpty() || kb.isEmpty()) return 0.0
        return 0.9 * (ka intersect kb).size / ka.size
    }
}

/** Distribuisce i desideri sui giorni del viaggio: vicino a dove si dorme, insieme a ciò che è vicino, intorno alle prenotazioni. */
object Spread {
    const val NEAR_KM = 60.0
    data class Day(val date: LocalDate, val bed: Lodging?, val fixed: List<Wish>, val wishes: List<Wish>)
    class Result(val days: List<Day>, val left: List<Wish>)

    fun of(trip: Trip, lodgings: List<Lodging>, all: List<Wish>, perDay: Int, tickets: List<Ticket> = emptyList()): Result {
        val fixed = all.filter { it.fixed }.groupBy { it.date!! }
        val days = (0..trip.nights).map { trip.start.plusDays(it.toLong()) }
        val out = days.associateWith { mutableListOf<Wish>() }
        // Un impegno di tutto il giorno, come un parco a tema, non lascia posto ad altro; il giorno del volo resta quasi libero.
        fun room(d: LocalDate): Int {
            val f = fixed[d].orEmpty()
            return when {
                Whole.day(d, all, tickets) != null -> 0
                f.any { it.kind == WishKind.ARRIVO || it.kind == WishKind.PARTENZA } -> 1
                f.any { it.place != null && (it.minutes ?: it.place.cat.visitMin) >= 300 } -> 0
                f.any { (it.time ?: LocalTime.NOON) < LocalTime.of(17, 0) } -> perDay - 1
                else -> perDay
            }
        }
        // L'ultima notte è già passata: quel giorno si parte da dove si è dormito.
        fun bed(d: LocalDate) = if (d >= trip.end) null else Nights.lodging(lodgings, d)
        fun moving(d: LocalDate): Boolean { val a = Nights.lodging(lodgings, d.minusDays(1)); val b = bed(d); return a != null && b != null && Geo.km(a.pos, b.pos) > 25 }
        fun base(d: LocalDate): Lodging? = (bed(d) ?: Nights.lodging(lodgings, d.minusDays(1)))
        val left = mutableListOf<Wish>()
        // Prima quelli più lontani dall'alloggio, che hanno meno giorni adatti e trascinano con sé i vicini.
        val todo = all.filter { it.kind == WishKind.DESIDERIO && it.place != null && !it.done }
            .sortedByDescending { w -> days.mapNotNull(::base).minOfOrNull { Geo.km(it.pos, w.place!!.pos) } ?: 0.0 }
        for (w in todo) {
            val p = w.place!!.pos
            val best = days.filter { d -> out.getValue(d).size < room(d) }.mapNotNull { d ->
                val b = base(d) ?: return@mapNotNull null
                val km = Geo.km(b.pos, p); if (km > NEAR_KM) return@mapNotNull null
                val mates = out.getValue(d).map { it.place!!.pos } + fixed[d].orEmpty().mapNotNull { it.place?.pos }
                val shut = OpeningHours.intervals(w.place.hours, d)?.isEmpty() == true
                d to km + (if (mates.isEmpty()) 4.0 else 1.6 * mates.minOf { Geo.km(it, p) }) + 0.5 * out.getValue(d).size + (if (moving(d)) 8.0 else 0.0) + if (shut) 500.0 else 0.0
            }.minByOrNull { it.second }
            if (best == null || best.second >= 500) left += w else out.getValue(best.first) += w
        }
        return Result(days.map { d -> Day(d, bed(d), fixed[d].orEmpty().sortedBy { it.time ?: LocalTime.MIN }, out.getValue(d)) }, left)
    }
}
