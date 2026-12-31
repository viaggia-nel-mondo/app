package it.viaggio.giappone.core

import java.net.URLEncoder
import java.time.LocalDate
import java.util.Locale
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Il giro di un viaggio, giorno per giorno: solo città e luoghi. È quello che resta da riguardare di un viaggio concluso ed è quello che si manda agli amici.
 * Fuori restano nomi, date, alloggi, voli, biglietti, codici, note, orari delle prenotazioni e spese.
 */
class SharedTour(val title: String, val dest: String, val days: List<Day>) {
    class Item(val place: Place, val minutes: Int? = null)
    /** [city]: dove si dorme, come centro della città e mai come indirizzo dell'alloggio. */
    class Day(val city: City?, val items: List<Item>)

    val places get() = days.sumOf { it.items.size }
    val cities get() = days.mapNotNull { it.city?.name }.distinct()
    /** "9 giorni, 34 luoghi" */
    val size get() = (if (days.size == 1) "1 giorno" else "${days.size} giorni") + ", " + if (places == 1) "1 luogo" else "$places luoghi"

    fun rename(t: String) = SharedTour(Shared.line(t, NAME).ifEmpty { title }, dest, days)
    /** Senza i luoghi tolti da chi manda: giorno e posizione nell'elenco. */
    fun without(off: Set<Pair<Int, Int>>) = SharedTour(title, dest, days.mapIndexed { d, x -> Day(x.city, x.items.filterIndexed { i, _ -> d to i !in off }) })

    fun text(): String = JSONObject().put("tipo", MARK).put("formato", 1).put("titolo", title).put("paese", dest).put("giorni", JSONArray(days.map { d ->
        JSONObject().putOpt("citta", d.city?.toJson()).put("luoghi", JSONArray(d.items.map { Shared.json(it.place, true).putOpt("min", it.minutes) }))
    })).toString(1)

    /** Per chi non ha l'app: un messaggio da leggere, con la mappa di ogni giorno. */
    fun message(done: Boolean): String = buildString {
        append("🗺️ $title, $size\n").append(if (done) "Il giro che ho fatto, giorno per giorno:" else "Il giro che ho preparato, giorno per giorno:")
        days.forEachIndexed { i, d ->
            append("\n\nGiorno ${i + 1}").append(d.city?.takeIf { cities.size > 1 }?.let { ", ${it.name}" } ?: "")
            if (d.items.isEmpty()) append("\nGiorno libero") else append("\n${d.items.joinToString(" · ") { it.place.name }}\n${map(d.items.map { it.place })}")
        }
        append("\n\nFatto con l'app Viaggia nel mondo")
    }

    companion object {
        private const val MARK = "viaggio-tour"
        const val NAME = 60; private const val DAYS = 60; private const val PLACES = 40
        fun isTour(s: String) = s.length < 3_000_000 && s.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("{") && "\"$MARK\"" in s

        /** Il percorso a piedi su Google Maps: al massimo nove luoghi fra il primo e l'ultimo. */
        fun map(l: List<Place>): String {
            fun at(p: Place) = "%.5f,%.5f".format(Locale.US, p.pos.lat, p.pos.lon)
            if (l.size == 1) return "https://www.google.com/maps/search/?api=1&query=" + URLEncoder.encode(l[0].localName.ifBlank { l[0].name } + " " + at(l[0]), "UTF-8")
            val k = l.take(11)
            return "https://www.google.com/maps/dir/?api=1&origin=${at(k.first())}&destination=${at(k.last())}" + (if (k.size > 2) "&waypoints=" + k.subList(1, k.size - 1).joinToString("%7C", transform = ::at) else "") + "&travelmode=walking"
        }

        /** Il file arriva da fuori: si tiene solo ciò che ha senso. Nullo se non si legge o è vuoto. */
        fun read(s: String): SharedTour? = try {
            val o = JSONObject(s.trim().removePrefix("\uFEFF"))
            if (o.optString("tipo") != MARK) null else {
                val l = o.getJSONArray("giorni").objects().take(DAYS).map { d ->
                    Day(City.of(d.optJSONObject("citta")), d.optJSONArray("luoghi").objects().take(PLACES).mapNotNull { x -> Shared.place(x, true)?.let { Item(it, x.optInt("min").takeIf { m -> m in 15..840 }) } })
                }
                SharedTour(Shared.line(o.optString("titolo"), NAME).ifEmpty { "Un viaggio" }, o.optString("paese").take(2).filter { it in 'A'..'Z' }.takeIf { it.length == 2 }.orEmpty(), l).takeIf { it.places > 0 }
            }
        } catch (_: JSONException) { null }

        /**
         * Ricava il giro da ciò che è salvato: le tappe di ogni giorno, i posti segnati come visti e gli ingressi prenotati.
         * [town] dà il nome della città di un punto, nullo se non lo si conosce.
         */
        fun of(title: String, dest: String, trip: Trip, beds: List<Lodging>, plans: Map<LocalDate, List<Item>>, wishes: List<Wish>, seen: List<SeenPlace>, town: (LatLon) -> String?): SharedTour {
            val centres = (Curated.world + Curated.italy + Curated.cities).associate { it.first to it.second }
            val raw = (0 until trip.days.coerceIn(1, DAYS)).map { trip.start.plusDays(it.toLong()) }.map { d ->
                val l = plans[d].orEmpty().filter { !it.place.flight && it.place.cat != Cat.SERVIZI }.toMutableList()
                fun add(p: Place) { if (!p.flight && p.cat != Cat.SERVIZI && l.none { it.place.id == p.id || Match.overlap(it.place, p) }) l += Item(p) }
                wishes.filter { it.fixed && it.date == d && it.kind != WishKind.ARRIVO && it.kind != WishKind.PARTENZA }.sortedBy { it.time }.forEach { w -> w.place?.let(::add) }
                val bed = (if (d >= trip.end) null else Nights.lodging(beds, d)) ?: Nights.lodging(beds, d.minusDays(1))
                // Un posto visto vicino a casa il giorno della partenza non fa parte del giro.
                seen.filter { it.day == d && (bed == null || Geo.km(it.pos, bed.pos) < 200) }.reversed().forEach { s -> add(Place(s.id, s.name, "", s.cat ?: Cat.ATTRAZIONE, s.pos)) }
                val near = l.map { it.place.pos }; val middle = if (near.isEmpty()) null else LatLon(near.sumOf { it.lat } / near.size, near.sumOf { it.lon } / near.size)
                val name = bed?.let { town(it.pos) } ?: middle?.let(town)
                // Il centro noto della città; altrimenti un punto fra le tappe, arrotondato a circa un chilometro.
                val at = name?.let { centres[it] } ?: middle?.takeIf { m -> bed == null || Geo.km(m, bed.pos) < 30 }?.let { LatLon(Math.round(it.lat * 100) / 100.0, Math.round(it.lon * 100) / 100.0) }
                Triple(name, at, l.take(PLACES))
            }
            // La stessa città ha lo stesso centro in tutti i giorni, anche in quelli senza tappe.
            val middle = raw.filter { it.first != null && it.second != null }.groupBy({ it.first!! }, { it.second!! }).mapValues { it.value.first() }
            return SharedTour(title, dest, raw.map { (n, _, l) -> Day(n?.let { middle[it] }?.let { City(n, it) }, l) })
        }
    }

    /** Le notti nella stessa città, come alloggi ancora da scegliere: chi riceve il giro mette i suoi. Un giorno senza città vale come quello prima. */
    fun beds(start: LocalDate, id: () -> String): List<Lodging> {
        val out = mutableListOf<Lodging>(); var c = days.firstNotNullOfOrNull { it.city } ?: return emptyList(); var from = 0; val nights = maxOf(1, days.size - 1)
        fun close(to: Int) { if (to > from) out += Lodging(id(), "${c.name}, hotel da scegliere", c.pos, start.plusDays(from.toLong()), start.plusDays(to.toLong()), booked = false); from = to }
        for (n in 0 until nights) { val x = days[n].city ?: continue; if (x.name != c.name) { close(n); c = x } }
        close(nights); return out
    }
}