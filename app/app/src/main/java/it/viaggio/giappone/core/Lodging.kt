package it.viaggio.giappone.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.math.ceil
import kotlin.math.max
import org.json.JSONArray
import org.json.JSONObject

/** Dove si dorme. [checkIn] compreso, [checkOut] escluso; senza date vale per tutte le notti non coperte da altri. */
data class Lodging(
    val id: String, val name: String, val pos: LatLon,
    val checkIn: LocalDate? = null, val checkOut: LocalDate? = null,
    val taxiNote: String = "", val localName: String = "", val localArea: String = "",
    val booked: Boolean = true, val booking: String = "",
) {
    val dated get() = checkIn != null && checkOut != null
    /** Non è un hotel ma il centro di una città, finché non se ne sceglie uno vero. */
    val guess get() = id.startsWith(CITY)
    fun covers(night: LocalDate) = dated && night >= checkIn!! && night < checkOut!!

    fun toJson(): JSONObject = JSONObject().put("id", id).put("n", name).put("a", pos.lat).put("o", pos.lon)
        .putOpt("in", checkIn?.toString()).putOpt("out", checkOut?.toString()).put("t", taxiNote).put("ln", localName).put("la", localArea).put("b", booked).put("bn", booking)

    companion object {
        const val CITY = "citta"
        fun fromJson(o: JSONObject) = Lodging(
            o.getString("id"), o.getString("n"), LatLon(o.getDouble("a"), o.getDouble("o")),
            o.str("in")?.let(LocalDate::parse), o.str("out")?.let(LocalDate::parse), o.optString("t"), o.optString("ln"), o.optString("la"),
            o.optBoolean("b", true), o.optString("bn"),
        )
        fun list(json: String?): List<Lodging> = json?.let { JSONArray(it).objects().map(::fromJson) }.orEmpty()
    }
}

/** Durata del viaggio: [end] è il giorno della partenza, quindi l'ultima notte è quella prima. */
data class Trip(val start: LocalDate, val end: LocalDate, val taste: Taste = Taste()) {
    /** I gusti stanno in coda alle date: le versioni prima della 2.6 leggono solo le prime due parti. */
    fun text() = "$start/$end" + if (taste == Taste()) "" else "/${taste.text()}"
    companion object { fun of(s: String?): Trip? = s?.split("/")?.let { Trip(LocalDate.parse(it[0]), LocalDate.parse(it[1]), Taste.of(it.getOrNull(2))) } }
    val nights get() = java.time.temporal.ChronoUnit.DAYS.between(start, end).toInt()
    val days get() = nights + 1

    /** Periodi senza alloggio, come coppie check-in / check-out da prenotare. */
    fun missing(all: List<Lodging>): List<Pair<LocalDate, LocalDate>> {
        val out = mutableListOf<Pair<LocalDate, LocalDate>>()
        for (i in 0 until nights) {
            val n = start.plusDays(i.toLong())
            if (Nights.lodging(all, n) != null) continue
            val last = out.lastOrNull()
            if (last != null && last.second == n) out[out.lastIndex] = last.first to n.plusDays(1) else out += n to n.plusDays(1)
        }
        return out
    }
    fun covered(all: List<Lodging>) = nights - missing(all).sumOf { java.time.temporal.ChronoUnit.DAYS.between(it.first, it.second).toInt() }
}

object Nights {
    /** Fine del servizio: gli ultimi treni arrivano entro l'una e mezza, i primi partono dopo le 4:30. */
    private val close = LocalTime.of(3, 30)

    fun lodging(all: List<Lodging>, night: LocalDate): Lodging? =
        all.filter { it.covers(night) }.maxByOrNull { it.checkIn!! } ?: all.firstOrNull { !it.dated }

    /** Da dove comincia e dove finisce una giornata: al mattino da dove si è dormito e, se non si sa, da dove si dormirà. Il centro della città scelta conta solo nelle notti senza alloggio; dopo [last] il viaggio è finito. */
    fun ends(all: List<Lodging>, day: LocalDate, last: LocalDate?): Pair<LatLon?, LatLon?> {
        val night = lodging(all, day)?.pos
        return (lodging(all.filter { it.id != Lodging.CITY }, day.minusDays(1))?.pos ?: night) to night.takeIf { day != last }
    }

    /** Un alloggio vero prende il posto di quello ancora da scegliere nelle stesse notti. */
    fun settle(l: List<Lodging>): List<Lodging> {
        val real = l.filter { it.dated && !it.guess }
        return l.flatMap { g ->
            if (!g.guess || !g.dated) return@flatMap listOf(g)
            val runs = mutableListOf<Pair<LocalDate, LocalDate>>()
            generateSequence(g.checkIn) { it.plusDays(1) }.takeWhile { it < g.checkOut }.filter { n -> real.none { it.covers(n) } }.forEach { n ->
                val last = runs.lastOrNull(); if (last?.second == n) runs[runs.lastIndex] = last.first to n.plusDays(1) else runs += n to n.plusDays(1)
            }
            runs.mapIndexed { i, (a, b) -> g.copy(id = if (i == 0) g.id else "${g.id}x$i", checkIn = a, checkOut = b) }
        }
    }

    /** La notte da mostrare all'apertura: stanotte, oppure la prossima con un alloggio se per stanotte non ce n'è. */
    fun next(all: List<Lodging>, tonight: LocalDate): LocalDate =
        if (lodging(all, tonight) != null) tonight else all.filter { it.dated && it.checkIn!! > tonight }.minOfOrNull { it.checkIn!! } ?: tonight

    /** Alle 00:40 si è ancora nella notte del giorno prima. */
    fun current(now: ZonedDateTime): LocalDate = if (now.toLocalTime() < close) now.toLocalDate().minusDays(1) else now.toLocalDate()

    /** Limite di arrivo: l'ora scelta (dopo mezzanotte se piccola) oppure la fine del servizio. */
    fun limit(night: LocalDate, by: LocalTime?, zone: java.time.ZoneId = ZONE): Instant {
        val t = by ?: close
        return (if (t < LocalTime.of(5, 0)) night.plusDays(1) else night).atTime(t).atZone(zone).toInstant()
    }

    /**
     * L'ultima corsa comoda: niente mezz'ora a piedi o tre cambi in più solo per partire dieci minuti dopo.
     * I cambi con meno di [SAFE_CHANGE] minuti di margine, camminata esclusa, si evitano: perdere la coincidenza dell'ultima corsa vuol dire restare fermi.
     * Quella davvero ultima resta in elenco come riserva.
     */
    fun easiest(list: List<Itinerary>): Itinerary? {
        val sorted = list.sortedByDescending { it.start }
        val last = sorted.firstOrNull() ?: return null
        fun safe(i: Itinerary) = (i.tightestChange ?: 99) >= SAFE_CHANGE
        val hour = sorted.filter { minutesBetween(it.start, last.start) <= 60 }
        val pool = hour.filter(::safe).ifEmpty { hour }
        val walk = pool.minOf { it.walkMinutes }; val changes = pool.minOf { it.transfers }
        return pool.firstOrNull { it.walkMinutes <= walk + 8 && it.transfers <= changes + 1 } ?: last
    }

    const val SAFE_CHANGE = 4
    const val MARGIN = 10
    fun leave(i: Itinerary): Instant = i.start.minusSeconds(MARGIN * 60L)
}

/** Indirizzi italiani: riconosce una via e scarta gli omonimi in altre città. */
object Streets {
    data class Hit(val name: String, val street: String, val number: String, val city: String, val pos: LatLon)
    private val road = Regex("^\\s*(via|viale|v\\.le|corso|c\\.so|piazza|piazzale|p\\.za|p\\.zza|largo|vicolo|alzaia|ripa|bastioni|strada|lungo\\w+|galleria|foro)\\b", RegexOption.IGNORE_CASE)
    private val civic = Regex("(?<=[\\p{L},.])\\s*,?\\s+(\\d{1,4})(?:\\s*/?\\s*[a-z])?(?=\\s|,|$)", RegexOption.IGNORE_CASE)
    fun looks(q: String) = road.containsMatchIn(q)
    fun number(q: String) = civic.find(q)?.groupValues?.get(1)
    fun plain(q: String) = q.replace(Regex("\\b\\d{5}\\b"), " ").replace(civic, " ").replace(",", " ").replace(Regex("\\s+"), " ").trim()
    private fun words(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").split(Regex("[^a-z0-9]+")).filter { it.length > 1 }
    /** Restano le vie con tutte le parole scritte, tolto il nome della città; se la città non è scritta vale qualunque. */
    fun pick(q: String, hits: List<Hit>): List<Hit> {
        val asked = words(plain(q)); val n = number(q)
        return hits.filter { h -> h.street.isNotBlank() && (n == null || h.number.isBlank() || h.number.takeWhile(Char::isDigit) == n) && asked.toMutableList().let { left -> val s = words(h.street); s.all { left.remove(it) } && words(h.city).let { c -> left.all { it in c } } } }
            .sortedBy { it.number.isBlank() }.distinctBy { Triple(it.street, it.number, it.city) }
    }
}

/** Stima di un taxi con le tariffe di Tokyo (aprile 2026) o di Milano (2026: 4,10 € e 1,32 €/km di giorno, partenza più alta la sera e nei festivi). */
data class TaxiEstimate(val km: Double, val minutes: Int, val low: Int, val high: Int, val night: Boolean) {
    companion object {
        /** Nullo dove non si conoscono le tariffe: un prezzo inventato è peggio di nessun prezzo. */
        fun of(a: LatLon, b: LatLon, at: Instant): TaxiEstimate? {
            val km = Geo.km(a, b) * 1.35; val land = Land.of(a)
            if (!land.japan && !land.italy) return null
            if (land.italy) {
                val z = at.atZone(Land.ITALIA.zone); val late = z.hour >= 21 || z.hour < 6; val minutes = (6 + km / (if (km > 15) 40.0 else 18.0) * 60).toInt()
                val cost = (if (late) 7.9 else if (z.dayOfWeek.value == 7) 6.6 else 4.1) + km * 1.32
                return TaxiEstimate(km, minutes, ceil(cost).toInt(), ceil(cost * 1.45 + 1).toInt(), late)
            }
            val h = at.local(Land.GIAPPONE.zone).hour; val night = h >= 22 || h < 5
            val base = (500 + ceil(max(0.0, km - 1.0) / 0.232) * 100) * if (night) 1.2 else 1.0
            fun round(x: Double) = (ceil(x / 100) * 100).toInt()
            return TaxiEstimate(km, (6 + km / (if (km > 15) 35.0 else 20.0) * 60).toInt(), round(base), round(base * 1.35), night)
        }
        fun minutes(km: Double) = (6 + km / (if (km > 15) 40.0 else 20.0) * 60).toInt()
    }
}

/** Coordinate copiate da Google Maps, da sole o dentro un link completo. */
object Coordinates {
    private val pin = Regex("!3d(-?\\d{1,2}\\.\\d+)!4d(-?\\d{1,3}\\.\\d+)")
    private val plain = Regex("(-?\\d{1,2}\\.\\d{3,})\\s*,\\s*(-?\\d{1,3}\\.\\d{3,})")
    fun find(text: String): LatLon? = (pin.find(text) ?: plain.find(text))?.let { LatLon(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }?.takeIf { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 }
}