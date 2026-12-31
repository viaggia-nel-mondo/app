package it.viaggio.giappone.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.json.JSONObject

/** Quando si può comprare un ingresso, a partire dal giorno della visita. Le ore sono giapponesi. */
sealed interface SaleRule {
    /** Tutto il mese della visita insieme, il giorno [day] di [before] mesi prima; con [draw] è un sorteggio che si chiude a fine mese. */
    data class Month(val before: Int, val day: Int, val time: LocalTime? = null, val draw: Boolean = false) : SaleRule
    data class Same(val before: Int, val time: LocalTime?) : SaleRule
    data class Days(val before: Int) : SaleRule
    /** Nessuna data pubblicata: si prenota appena si è deciso il giorno. */
    data object Soon : SaleRule
}

/** [at] manca quando l'ora non è pubblicata. */
data class Opening(val day: LocalDate, val at: Instant?, val until: LocalDate? = null)

/** Un ingresso che si esaurisce. [official]: la regola è stata letta sul sito ufficiale il giorno [Advance.CHECKED]. */
class Attraction(
    val id: String, val emoji: String, val name: String, val pos: LatLon?, val cat: Cat, val url: String, val rule: SaleRule, val official: Boolean, val note: String,
    val names: List<String> = emptyList(), val rough: Boolean = false, val warn: (LocalDate) -> String? = { null },
) {
    fun opening(visit: LocalDate): Opening? {
        fun made(d: LocalDate, t: LocalTime?, until: LocalDate? = null) = Opening(d, t?.let { d.atTime(it).atZone(Advance.TOKYO).toInstant() }, until)
        return when (val r = rule) {
            is SaleRule.Month -> visit.withDayOfMonth(1).minusMonths(r.before.toLong()).let { m -> made(m.withDayOfMonth(r.day), r.time, if (r.draw) m.plusMonths(1).minusDays(1) else null) }
            // Il 31 di un mese che non c'è: si apre il primo del mese dopo.
            is SaleRule.Same -> visit.minusMonths(r.before.toLong()).let { d -> made(if (d.dayOfMonth != visit.dayOfMonth) d.plusDays(1) else d, r.time) }
            is SaleRule.Days -> made(visit.minusDays(r.before.toLong()), null)
            SaleRule.Soon -> null
        }
    }
}

/** Scelte dell'utente su un ingresso: giorno, promemoria, "non mi interessa". */
data class Pick(val date: LocalDate? = null, val remind: Boolean = false, val hidden: Boolean = false) {
    fun toJson(): JSONObject = JSONObject().putOpt("d", date?.toString()).put("r", remind).put("x", hidden)
    companion object {
        fun map(json: String?): Map<String, Pick> = json?.let { s -> JSONObject(s).let { o -> o.keys().asSequence().associateWith { k -> o.getJSONObject(k).let { Pick(it.str("d")?.let(LocalDate::parse), it.optBoolean("r"), it.optBoolean("x")) } } } }.orEmpty()
        fun json(m: Map<String, Pick>): String = JSONObject().apply { m.filterValues { it != Pick() }.forEach { (k, v) -> put(k, v.toJson()) } }.toString()
    }
}

object Advance {
    val TOKYO: ZoneId = ZoneId.of("Asia/Tokyo")
    val CHECKED: LocalDate = LocalDate.of(2026, 12, 26)
    private const val NEAR_KM = 50.0

    enum class State { PRESTO, APERTO, SORTEGGIO, SCADUTO, LIBERO }
    data class Item(val a: Attraction, val date: LocalDate, val chosen: Boolean, val near: Boolean, val booked: Wish?, val pick: Pick) {
        val opening = a.opening(date)
        fun state(now: Instant): State {
            val o = opening ?: return State.LIBERO
            val today = now.atZone(TOKYO).toLocalDate()
            return if (o.at?.let { now < it } ?: (today < o.day)) State.PRESTO else if (o.until == null) State.APERTO else if (today <= o.until) State.SORTEGGIO else State.SCADUTO
        }
    }

    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d)
    val all = listOf(
        Attraction("ghibli", "🏛️", "Museo Ghibli (Mitaka)", LatLon(35.6962, 139.5704), Cat.MUSEO, "https://www.ghibli-museum.jp/en/tickets/", SaleRule.Month(1, 10, LocalTime.of(10, 0)), true,
            "Biglietti per tutto il mese in una volta sola. Al museo non si vendono.", listOf("Ghibli Museum", "Museo Ghibli")),
        Attraction("sky", "🌇", "Shibuya Sky", LatLon(35.6583, 139.7023), Cat.PANORAMA, "https://www.shibuya-scramble-square.com/sky/ticket/", SaleRule.Days(14), true,
            "L'ora non è scritta sul sito: di solito è mezzanotte in Giappone. Il tramonto finisce per primo.") { if (it == day(2027, 1, 19)) "Quel giorno è chiuso." else null },
        Attraction("planets", "💧", "teamLab Planets (Toyosu)", LatLon(35.6494, 139.7897), Cat.MUSEO, "https://teamlabplanets.dmm.com/en/ticket", SaleRule.Month(3, 25), true,
            "Il sito dice solo \"fine mese\", circa due mesi prima. All'ingresso non si vendono.", listOf("teamLab Planets"), rough = true) { if (it == day(2027, 1, 14) || it == day(2027, 2, 4)) "Quel giorno risulta chiuso: controlla il calendario sul sito." else null },
        Attraction("borderless", "✨", "teamLab Borderless (Azabudai)", LatLon(35.6606, 139.7407), Cat.MUSEO, "https://www.teamlab.art/e/tokyo/", SaleRule.Soon, true,
            "Ingresso a orario, può esaurirsi. Il prezzo cambia con il giorno.", listOf("teamLab Borderless")),
        Attraction("disney", "🎡", "Tokyo Disneyland o DisneySea", LatLon(35.6327, 139.8814), Cat.FAMIGLIA, "https://www.tokyodisneyresort.jp/en/ticket/index.html", SaleRule.Same(2, LocalTime.of(14, 0)), true,
            "Un biglietto vale per un parco e un giorno.", listOf("Disneyland", "DisneySea", "Tokyo Disney Resort")),
        Attraction("potter", "🪄", "Studio Tour Harry Potter (Tokyo)", LatLon(35.7456, 139.6457), Cat.FAMIGLIA, "https://www.wbstudiotour.jp/en/tickets/", SaleRule.Soon, true,
            "Ingresso a orario. In biglietteria restano solo i posti avanzati.", listOf("Harry Potter", "Warner Bros Studio Tour")),
        Attraction("park", "🌳", "Parco Ghibli (Nagoya)", LatLon(35.1751, 137.0888), Cat.FAMIGLIA, "https://ghibli-park.jp/en/ticket/", SaleRule.Month(2, 10, LocalTime.of(14, 0)), true,
            "I biglietti del parco non si comprano sul posto.", listOf("Ghibli Park", "Parco Ghibli")),
        Attraction("usj", "🎢", "Universal Studios Japan (Osaka)", LatLon(34.6656, 135.4325), Cat.FAMIGLIA, "https://www.usj.co.jp/web/en/us/tickets", SaleRule.Same(2, null), false,
            "Il sito non dice quando apre la vendita: due mesi è quanto riportano le guide. Il primo a finire è l'Express Pass.", listOf("Universal Studios", "USJ"), rough = true),
        Attraction("nintendo", "🎮", "Museo Nintendo (Uji)", LatLon(34.8926, 135.7842), Cat.MUSEO, "https://museum-tickets.nintendo.com/en", SaleRule.Month(3, 1, draw = true), true,
            "Prima c'è un sorteggio, poi si vendono i posti rimasti. Serve un account Nintendo.", listOf("Nintendo Museum", "Museo Nintendo")) { if (it.dayOfWeek.value == 2) "Il martedì è chiuso, salvo festivi." else null },
        Attraction("biovortex", "🌀", "teamLab Biovortex (Kyoto)", LatLon(34.9836, 135.7650), Cat.MUSEO, "https://www.teamlab.art/e/kyoto/", SaleRule.Soon, true,
            "Ingresso a orario, può esaurirsi.", listOf("teamLab Biovortex")),
        Attraction("saihoji", "🌿", "Saihoji, il tempio del muschio (Kyoto)", LatLon(34.9919, 135.6838), Cat.TEMPIO, "https://intosaihoji.com/en/nichinichi/", SaleRule.Same(2, null), false,
            "Solo su prenotazione, almeno un giorno prima. I due mesi vengono dalle guide.", listOf("Saihoji", "Kokedera"), rough = true) { if (it >= day(2027, 1, 12) && it <= day(2027, 3, 4)) "Dal 12 gennaio al 4 marzo 2027 circa la visita normale è sospesa: restano solo eventi speciali." else null },
        Attraction("katsura", "🍵", "Villa imperiale di Katsura (Kyoto)", LatLon(34.9839, 135.7103), Cat.ATTRAZIONE, "https://kyoto-gosho.kunaicho.go.jp/en/katsura-rikyu/visit", SaleRule.Month(3, 1), false,
            "Visita guidata su richiesta, anche in inglese. Qualche posto si dà la mattina stessa, con il passaporto.", listOf("Katsura Imperial Villa", "Villa imperiale di Katsura"), rough = true),
    )

    /** I treni lunghi fra un alloggio e il successivo. */
    fun trains(beds: List<Lodging>): List<Pair<Attraction, LocalDate>> = beds.filter { it.dated && Geo.inJapan(it.pos) }.sortedBy { it.checkIn }.zipWithNext().filter { (a, b) -> Geo.km(a.pos, b.pos) > 100 }.map { (a, b) ->
        Attraction("treno/${b.checkIn}", "🚄", "Treno: ${a.name} → ${b.name}", null, Cat.SERVIZI, "https://smart-ex.jp/en/", SaleRule.Same(1, LocalTime.of(10, 0)), true,
            "Il sito vale per la linea Tokyo–Kyoto–Osaka–Hiroshima–Fukuoka. Prenota se viaggi con valigie grandi o in giorni di festa: negli altri casi spesso basta la stazione.") to b.checkIn!!
    }

    /** Prima ciò che è vicino a dove si dorme, poi per data di apertura. Gli ingressi già passati spariscono. */
    fun items(trip: Trip?, beds: List<Lodging>, wishes: List<Wish>, picks: Map<String, Pick>, now: Instant): List<Item> {
        val today = now.atZone(TOKYO).toLocalDate()
        if (trip == null || trip.end < today) return emptyList()
        val days = (0..trip.nights).map { trip.start.plusDays(it.toLong()) }.filter { it >= today }
        // Il giorno dell'arrivo e quello della partenza sono i meno adatti.
        val good = days.filter { it > trip.start && it < trip.end }.ifEmpty { days }
        val list = all.map { a ->
            val p = picks[a.id] ?: Pick()
            val b = wishes.firstOrNull { w -> w.fixed && matches(a, w) }
            fun close(d: LocalDate) = listOf(d, d.minusDays(1)).any { n -> Nights.lodging(beds, n)?.let { Geo.km(it.pos, a.pos!!) < NEAR_KM } == true }
            val fit = if (beds.isEmpty()) good else good.filter(::close)
            val wanted = wishes.any { w -> !w.done && matches(a, w) }
            val d = b?.date ?: p.date?.takeIf { it >= today } ?: fit.firstOrNull { a.warn(it) == null } ?: fit.firstOrNull() ?: good.first()
            Item(a, d, b != null || p.date == d, fit.isNotEmpty() || wanted || p.date != null, b, p)
        } + trains(beds).filter { it.second >= today }.map { (a, d) -> Item(a, d, true, true, null, picks[a.id] ?: Pick()) }
        return list.filter { it.date >= today }.sortedBy { it.opening?.at ?: it.opening?.day?.atStartOfDay(TOKYO)?.toInstant() ?: now }
    }
    fun matches(a: Attraction, w: Wish): Boolean {
        val s = (a.names + a.name).maxOf { Match.score(it, w.name) }
        val km = if (w.place == null || a.pos == null) null else Geo.km(a.pos, w.place.pos)
        // Il nome da solo non basta: il Museo Ghibli e il Parco Ghibli stanno in due città diverse.
        return s >= .8 && (km == null || km < 3) || s >= .4 && km != null && km < .3
    }

    /** Promemoria: la sera prima alle 20 del telefono e, se l'ora è nota, dieci minuti prima dell'apertura. */
    fun notices(items: List<Item>, phone: ZoneId): List<Notice> = items.filter { it.pick.remind && !it.pick.hidden && it.booked == null }.flatMap { i ->
        val o = i.opening ?: return@flatMap emptyList()
        val here = (o.at ?: o.day.atTime(9, 0).atZone(TOKYO).toInstant()).atZone(phone)
        val end = here.toInstant().plusSeconds(86_400)
        val hour = here.toLocalTime().toString().take(5)
        val eve = here.toLocalDate().minusDays(1).atTime(20, 0).atZone(phone).toInstant()
        val kind = if (o.until != null) "il sorteggio" else "la vendita"
        listOfNotNull(
            Notice(eve, here.toInstant(), "${i.a.id}/${i.date}/sera", "Domani apre $kind: ${i.a.name}", if (o.at != null) "Alle $hour, ora del tuo telefono." else if (i.a.rough) "La data è indicativa: controlla il sito." else "L'ora non è pubblicata: controlla il sito.", true),
            if (o.at != null) Notice(o.at.minusSeconds(600), end, "${i.a.id}/${i.date}/ora", "Tra poco apre $kind: ${i.a.name}", "Alle $hour, ora del tuo telefono. Apri l'app per andare al sito.", true)
            else Notice(maxOf(here.toInstant(), here.toLocalDate().atTime(9, 0).atZone(phone).toInstant()), end, "${i.a.id}/${i.date}/ora", "Oggi dovrebbe aprire $kind: ${i.a.name}", "Apri l'app per andare al sito e controllare.", true),
        )
    }
    /** La stessa ora in Giappone e sul telefono, quando sono diverse. */
    fun bothTimes(at: Instant, phone: ZoneId): String {
        val jp: ZonedDateTime = at.atZone(TOKYO); val me = at.atZone(phone)
        val a = jp.toLocalTime().toString().take(5)
        if (jp.toLocalDateTime() == me.toLocalDateTime()) return "alle $a"
        return "alle $a in Giappone (da te le ${me.toLocalTime().toString().take(5)}" + (if (me.toLocalDate() != jp.toLocalDate()) " del ${me.dayOfMonth}/${me.monthValue}" else "") + ")"
    }
}