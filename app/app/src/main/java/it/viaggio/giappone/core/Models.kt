package it.viaggio.giappone.core

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import org.json.JSONArray
import org.json.JSONObject

private val HM = DateTimeFormatter.ofPattern("HH:mm")

fun Instant.local(zone: ZoneId = ZONE): ZonedDateTime = atZone(zone)
fun Instant.hm(zone: ZoneId = ZONE): String = local(zone).format(HM)
fun minutesBetween(a: Instant, b: Instant) = Duration.between(a, b).toMinutes().toInt()
fun durationText(min: Int): String = when {
    min < 60 -> "$min min"
    min % 60 == 0 -> "${min / 60} h"
    else -> "${min / 60} h ${min % 60} min"
}

data class LatLon(val lat: Double, val lon: Double)

enum class Cat(val label: String, val emoji: String, val visitMin: Int, val indoor: Boolean, val sight: Boolean) {
    TEMPIO("Templi", "⛩️", 50, false, true),
    MUSEO("Musei", "🏛️", 90, true, true),
    PARCO("Parchi", "🌳", 60, false, true),
    PANORAMA("Panorami", "🌇", 45, false, true),
    ATTRAZIONE("Attrazioni", "⭐", 60, false, true),
    FAMIGLIA("Parchi divertimento e zoo", "🎡", 150, false, true),
    SHOPPING("Mercati e negozi", "🛍️", 60, true, false),
    ONSEN("Onsen e bagni", "♨️", 90, true, false),
    CIBO("Ristoranti", "🍜", 60, true, false),
    BAR("Bar e caffè", "☕", 45, true, false),
    SERVIZI("Servizi utili", "🏧", 10, true, false);
    companion object
}

/** Dove si mangia o si beve: le mappe non hanno voti, quindi si mostrano per distanza e orario. */
val Cat.food get() = this == Cat.CIBO || this == Cat.BAR
/** L'ordine dei filtri in Esplora: prima ciò che serve più volte al giorno. */
val Cat.Companion.shown get() = Cat.entries.sortedByDescending { it.food }

/** Fuori dal Giappone "tempio" è qualunque luogo di culto: il nome segue quello più comune sul posto. */
private val temples = setOf("TH", "VN", "KH", "LA", "MM", "CN", "TW", "HK", "KR", "IN", "NP", "LK", "BT", "MN", "ID", "SG")
private val mosques = setOf("TR", "MA", "EG", "TN", "DZ", "LY", "AE", "OM", "QA", "SA", "BH", "KW", "JO", "IR", "IQ", "SY", "YE", "PK", "BD", "MY", "BN", "MV", "UZ", "TJ", "TM", "AZ", "SN", "ML", "MR")
fun Cat.title(l: Land) = when {
    l.japan -> label
    this == Cat.TEMPIO -> if (l.italy) "Chiese" else if (l.code in temples) "Templi" else if (l.code in mosques) "Moschee e templi" else "Chiese e templi"
    this == Cat.ONSEN -> "Terme e spa"
    else -> label
}
fun Cat.icon(l: Land) = when {
    l.japan -> emoji
    this == Cat.TEMPIO -> if (l.code in temples) "🛕" else if (l.code in mosques) "🕌" else "⛪"
    this == Cat.CIBO -> "🍽️"
    else -> emoji
}

/** Una moschea di Tokyo non si segna con il torii dei santuari, né una di Londra con il campanile. */
private val faiths = listOf("🕌" to Regex("(?i)\\b(moschea|mosque|masjid|camii?)\\b"), "🕍" to Regex("(?i)\\b(sinagoga|synagogue)\\b"), "⛪" to Regex("(?i)\\b(chiesa|church|cattedrale|cathedral|basilica|duomo|cappella|chapel)\\b"))
/** L'aeroporto di un volo salvato ha il suo simbolo. */
fun Place.icon(l: Land) = if (flight || cat == Cat.SERVIZI && name.startsWith("Aeroporto")) "✈️" else when (cat) {
    Cat.SERVIZI -> Seek.icon(description)
    Cat.TEMPIO -> "$name. ${description.orEmpty()}".let { t -> faiths.firstOrNull { it.second.containsMatchIn(t) }?.first }
    else -> Niche.kind(this)?.emoji
} ?: cat.icon(l)

data class Place(
    val id: String,
    val name: String,
    val localName: String,
    val cat: Cat,
    val pos: LatLon,
    val hours: String? = null,
    val fee: String? = null,
    val website: String? = null,
    val wikidata: String? = null,
    val description: String? = null,
    val image: String? = null,
    val fame: Int = 0,
) {
    val flight: Boolean get() = id.startsWith("wish/volo/")
    /** Lo stesso luogo, anche quando una volta arriva dalle mappe e una da Wikidata. */
    fun twin(o: Place) = id == o.id || wikidata != null && wikidata == o.wikidata
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("local", localName).put("cat", cat.name)
        .put("lat", pos.lat).put("lon", pos.lon).putOpt("hours", hours).putOpt("fee", fee).putOpt("web", website)
        .putOpt("wd", wikidata).putOpt("desc", description).putOpt("img", image).put("fame", fame)

    companion object {
        fun fromJson(o: JSONObject) = Place(
            o.getString("id"), o.getString("name"), o.optString("local"), Cat.valueOf(o.getString("cat")),
            LatLon(o.getDouble("lat"), o.getDouble("lon")), o.str("hours"), o.str("fee"), o.str("web"),
            o.str("wd"), o.str("desc"), o.str("img"), o.optInt("fame"),
        )
    }
}

/** [zone] è il fuso della fermata: un treno può partire da Parigi e arrivare a Londra. */
data class Stop(val name: String, val id: String?, val pos: LatLon, val arr: Instant?, val dep: Instant?, val track: String? = null, val zone: ZoneId? = null)

data class Leg(
    val mode: String,
    val line: String,
    val agency: String,
    val headsign: String,
    val from: Stop,
    val to: Stop,
    val start: Instant,
    val end: Instant,
    val stops: List<Stop> = emptyList(),
    val polyline: String = "",
    val precision: Int = 6,
    val realTime: Boolean = false,
    val cancelled: Boolean = false,
    /** L'orario scritto sul tabellone: con [realTime] quello vero può essere diverso. */
    val planStart: Instant? = null,
    val planEnd: Instant? = null,
    /** Il colore ufficiale della linea, "FCFF01"; vuoto se la compagnia non lo pubblica. */
    val color: String = "",
) {
    /** Minuti di ritardo alla partenza, negativi se è in anticipo. */
    val late: Int? get() = if (!realTime || planStart == null) null else Math.round((start.epochSecond - planStart.epochSecond) / 60.0).toInt()
    val isWalk get() = mode == "WALK"
    /** Corsa senza orario ufficiale: durata stimata. */
    val isEstimate get() = mode == "ESTIMATE" || mode.endsWith("_EST")
    val minutes get() = minutesBetween(start, end)
    val startText get() = start.hm(from.zone ?: from.pos.zone)
    val endText get() = end.hm(to.zone ?: to.pos.zone)
    /** La strada da disegnare. Di alcune linee l'archivio manda punti dall'altra parte del mondo: allora si va di fermata in fermata. */
    fun path(): List<LatLon> {
        val reach = Geo.km(from.pos, to.pos) * 4 + 60; fun around(p: LatLon) = Geo.km(from.pos, p) + Geo.km(p, to.pos) < reach
        val line = if (polyline.isEmpty()) emptyList() else Geo.decode(polyline, precision)
        return if (line.size > 1 && line.all(::around)) line else listOf(from.pos) + stops.map { it.pos }.filter(::around) + to.pos
    }
}

/** Un tragitto completo. [estimated] = calcolato a distanza, senza orari ufficiali. [usual]: gli orari sono quelli di un altro giorno uguale, perché quelli giusti non sono ancora usciti. */
data class Itinerary(val start: Instant, val end: Instant, val transfers: Int, val legs: List<Leg>, val estimated: Boolean = false, val usual: Usual? = null) {
    val minutes get() = minutesBetween(start, end)
    val startZone: ZoneId get() = legs.firstOrNull()?.from?.let { it.zone ?: it.pos.zone } ?: ZONE
    val endZone: ZoneId get() = legs.lastOrNull()?.to?.let { it.zone ?: it.pos.zone } ?: ZONE
    val startText get() = start.hm(startZone)
    val endText get() = end.hm(endZone)
    val walkMinutes get() = legs.filter { it.isWalk }.sumOf { it.minutes }
    val rides get() = legs.filter { !it.isWalk }
    /** Minuti che avanzano nel cambio più stretto, tolto il tempo a piedi tra le due corse; null se diretto. */
    val tightestChange: Int? get() {
        val at = legs.indices.filter { !legs[it].isWalk }
        return at.zipWithNext { a, b -> minutesBetween(legs[a].end, legs[b].start) - legs.subList(a + 1, b).sumOf { it.minutes } }.minOrNull()
    }
    val usesNozomi get() = legs.any { it.line.startsWith("Nozomi") || it.line.startsWith("Mizuho") }
    val usesShinkansen get() = legs.any { it.mode == "HIGHSPEED_RAIL" && Geo.inJapan(it.from.pos) }

    /** Permanenze lunghe tra due corse consecutive: sono le soste volute (o le attese). */
    fun pauses(minMinutes: Int = 25): List<Pause> = rides.zipWithNext().mapNotNull { (a, b) ->
        val m = minutesBetween(a.end, b.start)
        if (m >= minMinutes) Pause(a.to.name, a.end, b.start, a.to.zone ?: a.to.pos.zone) else null
    }
}

data class Pause(val name: String, val from: Instant, val until: Instant, val zone: ZoneId = ZONE)

sealed interface DayItem {
    data class Travel(val from: String, val fromPos: LatLon, val to: String, val toPos: LatLon, val trip: Itinerary) : DayItem
    data class Visit(val place: Place, val start: Instant, val end: Instant, val warnings: List<String>) : DayItem
    data class Meal(val start: Instant, val end: Instant, val near: String, val pos: LatLon) : DayItem
    /** Come si chiama, in un programma, il punto in cui ci si trova, letto dal telefono. Vale solo per chi lo ha in mano: agli altri non si manda ([Together]). */
    companion object { const val HERE = "La mia posizione" }
}

/** [zone] è il fuso del posto: il programma si può preparare da casa. */
data class DayPlan(val items: List<DayItem>, val notes: List<String>, val skipped: List<String>, val zone: ZoneId = ZONE) {
    val visits get() = items.filterIsInstance<DayItem.Visit>()
}

fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k).takeIf { it.isNotBlank() }
fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }