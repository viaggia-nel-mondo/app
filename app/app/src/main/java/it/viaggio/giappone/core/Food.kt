package it.viaggio.giappone.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import org.json.JSONException
import org.json.JSONObject

/** Dove mangiare o bere: le mappe libere non hanno voti, quindi contano orario e distanza. */
object Food {
    /** Vero o falso solo se gli orari si conoscono. Dopo mezzanotte vale ancora la sera prima. */
    fun open(p: Place, d: LocalDate, t: LocalTime): Boolean? {
        val m = t.hour * 60 + t.minute; val today = OpeningHours.intervals(p.hours, d) ?: return null
        return today.any { m in it } || OpeningHours.intervals(p.hours, d.minusDays(1)).orEmpty().any { m + 1440 in it }
    }
    fun near(l: List<Place>, at: LatLon, d: LocalDate, t: LocalTime): List<Place> =
        l.filter { it.cat.food }.distinctBy { it.id }.sortedWith(compareBy({ when (open(it, d, t)) { true -> 0; null -> 1; false -> 2 } }, { Geo.km(at, it.pos) })).take(150)

    /** Quanti negozi particolari al massimo, tra gli altri luoghi. */
    private const val ODD = 80
    /** L'elenco di Esplora. I locali si accendono apposta: stanno in cima, ma non fanno sparire i luoghi da vedere. */
    fun first(l: List<Place>, at: LatLon, now: LocalDateTime, rainy: Boolean): List<Place> {
        val eat = near(l, at, now.toLocalDate(), now.toLocalTime())
        fun best(p: Place) = Ranking.score(p, at, now.toLocalDate(), rainy)
        val (odd, rest) = l.filter { !it.cat.food }.partition(Niche::has); val shops = odd.sortedByDescending { best(it) + Niche.worth(it) }.take(ODD)
        return eat + (rest + shops).sortedByDescending(::best).take(250 - eat.size)
    }
}

/** Un luogo che va su un altro telefono o che ne arriva: non porta nulla di chi lo manda e, in arrivo, si tiene solo ciò che ha senso. */
object Shared {
    private val known = Regex("(node|way|relation)/\\d{1,19}|wd/Q\\d{1,12}")
    fun line(s: String, n: Int) = s.filter { it >= ' ' || it == '\n' }.replace('\n', ' ').trim().take(n)
    /** I codici interni, come quello di una prenotazione, restano a casa. */
    fun json(p: Place, image: Boolean): JSONObject = p.copy(id = p.id.takeIf(known::matches).orEmpty(), image = p.image.takeIf { image }, fame = 0).toJson()
    /** Nullo se manca il nome o la posizione non esiste. */
    fun place(l: JSONObject, image: Boolean): Place? {
        val at = LatLon(l.optDouble("lat"), l.optDouble("lon")); val name = line(l.optString("name"), 120)
        if (at.lat !in -90.0..90.0 || at.lon !in -180.0..180.0 || name.isEmpty()) return null
        return Place(l.optString("id").takeIf(known::matches).orEmpty(), name, line(l.optString("local"), 120), Cat.entries.firstOrNull { it.name == l.optString("cat") && it != Cat.SERVIZI } ?: Cat.ATTRAZIONE, at,
            l.str("hours")?.let { line(it, 300) }, l.str("fee")?.let { line(it, 60) }, l.str("web")?.take(300)?.takeIf { it.startsWith("https://") || it.startsWith("http://") }, l.str("wd")?.takeIf { Regex("Q\\d{1,12}").matches(it) }, l.str("desc")?.let { line(it, 200) },
            l.str("img")?.let { line(it, 240) }?.takeIf { image && '/' !in it && it.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif", "tif", "tiff", "svg") })
    }
}

/** Un luogo da mandare a un compagno di viaggio, con due righe. Non contiene nulla del viaggio di chi lo manda. */
class Tip(val place: Place, val note: String) {
    fun text(): String = JSONObject().put("tipo", MARK).put("formato", 1).put("nota", note.take(NOTE)).put("luogo", Shared.json(place, false)).toString(1)

    companion object {
        private const val MARK = "viaggio-luogo"
        const val NOTE = 300
        fun isTip(s: String) = s.length < 20_000 && s.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("{") && "\"$MARK\"" in s

        /** Arriva da fuori: si tiene solo ciò che ha senso. Nullo se non si legge. */
        fun read(s: String): Tip? = try {
            val o = JSONObject(s.trim().removePrefix("\uFEFF"))
            if (o.optString("tipo") != MARK) null else Shared.place(o.getJSONObject("luogo"), false)?.let { Tip(it, Shared.line(o.optString("nota"), NOTE)) }
        } catch (_: JSONException) { null }
    }
}