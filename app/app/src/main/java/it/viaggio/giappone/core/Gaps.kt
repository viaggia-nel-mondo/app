package it.viaggio.giappone.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Il giorno da cui vengono gli orari quando quelli del giorno chiesto non ci sono, e di quali mezzi si tratta: "bus e tram ATM". */
data class Usual(val day: LocalDate, val who: String)

/**
 * I buchi negli orari pubblicati. Nell'ultima settimana del 2026 a Milano c'erano la metropolitana, le corriere e qualche navetta, ma quasi nessun bus o tram di ATM: al posto del bus di zona si vedeva proporre una corriera.
 * Se dalle fermate lì intorno non parte quasi più niente, mentre una settimana prima si partiva, gli orari non sono ancora usciti: si usano quelli di quel giorno, dicendolo.
 */
object Gaps {
    /** I mezzi di un tipo di una certa fonte: i bus di ATM. */
    data class Group(val feed: String, val kind: String)
    /** Una fermata e i mezzi che ci passano. */
    class Halt(val id: String, val pos: LatLon, modes: Collection<String>) { val groups = modes.mapNotNull(::kind).distinct().map { Group(feed(id), it) } }
    /** Una partenza. */
    class Pass(val stop: String, mode: String, val agency: String, val at: Instant) { val group = Group(feed(stop), kind(mode).orEmpty()) }
    /** Le partenze intorno a un punto nell'ora e mezza dopo [from]. Non [whole]: ce n'erano altre, e l'elenco arriva solo fino all'ultima. */
    class Sheet(all: List<Pass>, from: Instant, whole: Boolean) {
        private val until = from.plusSeconds(WINDOW * 60L)
        private val by = all.filter { it.at >= from && it.at < until }.groupBy { it.group }
        private val minutes = if (whole || all.isEmpty()) WINDOW else minutesBetween(from, minOf(until, all.maxOf { it.at })).coerceIn(1, WINDOW)
        fun count(g: Group) = by[g].orEmpty().size
        fun served(g: Group) = by[g].orEmpty().distinctBy { it.stop }.size
        fun rate(g: Group) = count(g).toDouble() / minutes
        fun agency(g: Group) = by[g].orEmpty().firstOrNull { it.agency.isNotBlank() }?.agency.orEmpty()
        private fun kin(kind: String) = by.entries.filter { it.key.kind.isNotEmpty() && (it.key.kind in ROAD) == (kind in ROAD) }
        /** Le fermate da cui si parte con le altre fonti. */
        fun beside(g: Group) = kin(g.kind).filter { it.key.feed != g.feed }.flatMap { it.value }.distinctBy { it.stop }.size
        /** Le partenze al minuto di ogni fonte. */
        fun feeds(kind: String): Map<String, Double> = kin(kind).groupBy({ it.key.feed }, { it.value.size }).mapValues { it.value.sum().toDouble() / minutes }
    }
    /** Bus e tram si contano insieme, metropolitana e treni di città anche: un archivio può chiamare treno ciò che un altro chiama metropolitana. */
    private val ROAD = setOf("bus", "tram")

    /** La fonte degli orari è scritta davanti al codice di ogni fermata. */
    fun feed(stop: String) = stop.substringBefore('_')
    fun kind(mode: String): String? = when (mode) { "BUS" -> "bus"; "TRAM" -> "tram"; "SUBWAY" -> "metro"; "REGIONAL_RAIL", "SUBURBAN", "REGIONAL_FAST_RAIL" -> "treni"; else -> null }
    fun modes(kinds: Collection<String>) = listOfNotNull("BUS,TRAM".takeIf { kinds.any { it in ROAD } }, "SUBWAY,REGIONAL_RAIL,REGIONAL_FAST_RAIL,SUBURBAN".takeIf { kinds.any { it !in ROAD } }).joinToString(",")
    const val WINDOW = 90

    /** I mezzi con fermate vicine da cui, a quest'ora, non passa quasi niente. Può essere normale: decide il confronto con un giorno uguale. */
    fun thin(halts: List<Halt>, now: Sheet): Set<Group> = halts.flatMap { it.groups }.groupingBy { it }.eachCount().filter { (g, n) -> now.served(g) * 3 < n && now.beside(g) < 3 * n }.keys
    /** Qui vicino passavano, e ora non più. */
    fun lost(g: Group, now: Sheet, then: Sheet) = then.count(g) >= 3 && now.served(g) * 3 <= then.served(g)
    /** Lo stesso vale in tutta la zona, dove i mezzi erano tanti: una corsa per la scuola che si ferma nelle vacanze non è un buco. */
    fun broken(g: Group, now: Sheet, then: Sheet) = then.rate(g) >= .7 && now.rate(g) + moved(g, now, then) <= .35 * then.rate(g)
    /** Quante al minuto ne danno in più le altre fonti. Alla fine del 2026 la metropolitana di Tokyo era passata da un archivio a un altro: il vecchio era vuoto, ma non mancava niente. */
    private fun moved(g: Group, now: Sheet, then: Sheet): Double { val old = then.feeds(g.kind); return now.feeds(g.kind).entries.sumOf { (f, r) -> if (f == g.feed) 0.0 else maxOf(0.0, r - (old[f] ?: 0.0)) } }

    /** I giorni da cui copiare, dal più vicino: stesso giorno della settimana, domenica per le feste. A Natale, a Capodanno e il primo maggio quasi ovunque i mezzi si fermano prima, e nessun altro giorno somiglia. */
    fun models(d: LocalDate): List<LocalDate> {
        if (code(d) in setOf(101, 501, 1225)) return emptyList()
        val want = if (holiday(d)) DayOfWeek.SUNDAY else d.dayOfWeek
        return (1L..42L).map(d::minusDays).filter { it.dayOfWeek == want && !holiday(it) }.take(5)
    }
    private fun code(d: LocalDate) = d.monthValue * 100 + d.dayOfMonth
    /** Le feste più comuni, in cui i mezzi hanno un altro orario. */
    fun holiday(d: LocalDate): Boolean = code(d) in setOf(101, 106, 425, 501, 602, 815, 1101, 1208, 1225, 1226) || d == easter(d.year).plusDays(1)
    private fun easter(y: Int): LocalDate {
        val a = y % 19; val b = y / 100; val c = y % 100; val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30; val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7; val m = (a + 11 * h + 22 * l) / 451; val n = h + l - 7 * m + 114
        return LocalDate.of(y, n / 31, n % 31 + 1)
    }

    /** Porta le corse di un giorno uguale ([note]) al giorno chiesto. Restano solo quelle che usano davvero un mezzo senza orari: le altre si conoscono già. */
    fun carry(l: List<Itinerary>, lost: Set<Group>, note: Usual, wanted: LocalDate, zone: ZoneId): List<Itinerary> {
        val days = java.time.temporal.ChronoUnit.DAYS.between(note.day, wanted)
        fun on(t: Instant) = t.atZone(zone).plusDays(days).toInstant()
        fun on(s: Stop) = s.copy(arr = s.arr?.let(::on), dep = s.dep?.let(::on), track = null)
        return l.filter { i -> i.rides.any { r -> r.from.id != null && Group(feed(r.from.id), kind(r.mode).orEmpty()) in lost } }.map { i ->
            i.copy(start = on(i.start), end = on(i.end), estimated = true, usual = note, legs = i.legs.map { x ->
                x.copy(start = on(x.start), end = on(x.end), from = on(x.from), to = on(x.to), stops = x.stops.map(::on), realTime = false, cancelled = false, planStart = null, planEnd = null)
            })
        }
    }
    /** "bus e tram ATM". Un nome che non si legge si tace. */
    fun who(l: Collection<Pair<Group, String>>): String = l.map { (g, a) -> g.kind to a.takeIf { s -> s.none { it.code > 0x24f } }.orEmpty() }.groupBy({ it.second }, { it.first })
        .map { (a, k) -> k.distinct().sorted().joinToString(" e ") + if (a.isBlank()) "" else " $a" }.joinToString(", ")

    private val long = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN)
    /** Da dire una volta sola, sopra l'elenco. */
    fun notice(l: List<Itinerary>, wanted: LocalDate, today: LocalDate): String? {
        val u = l.firstNotNullOfOrNull { it.usual } ?: return null; val feast = holiday(wanted) || code(wanted).let { it >= 1223 || it <= 106 }
        return "🕘 Gli orari di ${u.who} per ${if (wanted == today) "oggi" else wanted.format(long)} non sono ancora disponibili. Le corse con «circa» usano quelli di ${u.day.format(long)}: linee e fermate di solito non cambiano, i minuti sì" +
            (if (feast) ", e nei giorni di festa ne passano meno" else "") + ". Guarda l'orario alla fermata."
    }
}