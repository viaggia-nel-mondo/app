package it.viaggio.giappone.core

import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Come si mostrano le corse trovate: giorno per giorno, pullman compresi, con i ritardi quando si sanno. */
object Rides {
    private val long = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN)
    /** Fino a quest'ora una partenza dopo mezzanotte è ancora "stanotte". */
    private const val NIGHT = 4
    private val road = setOf("BUS", "COACH")

    fun day(i: Itinerary): LocalDate = i.start.atZone(i.startZone).toLocalDate()
    private fun early(i: Itinerary) = i.start.atZone(i.startZone).hour < NIGHT
    fun byRoad(i: Itinerary) = i.rides.any { it.mode in road }
    /** La stessa corsa resta riconoscibile anche se il ritardo cambia. */
    fun key(i: Itinerary) = i.legs.filter { !it.isWalk }.joinToString("|") { "${it.line}/${it.from.name}/${it.planStart ?: it.start}" }.ifEmpty { "piedi" }

    /** La strada di un tragitto: le stesse linee nello stesso ordine. */
    fun way(i: Itinerary) = i.rides.joinToString("›") { "${it.mode}/${it.line}" }.ifEmpty { "piedi" }
    /** Una scheda per ogni strada diversa, con dentro le sue partenze: sei tram uguali non sono sei scelte. Prima la più comoda. */
    fun ways(l: List<Itinerary>, arrive: Boolean = false): List<List<Itinerary>> = rank(l.groupBy(::way).values.toList(), arrive)
    /**
     * In città conta quanto si sta in giro, più che partire subito: metà dell'attesa, tre minuti per cambio, e cinque in più per chi passa di rado, perché se lo si perde si resta lì.
     * Nei viaggi lunghi ogni treno è una scelta a sé, e si legge meglio in ordine d'orario.
     */
    private fun rank(l: List<List<Itinerary>>, arrive: Boolean): List<List<Itinerary>> {
        if (l.all { w -> w.all { it.minutes >= LONG } }) return l
        fun cost(i: Itinerary): Double { val a = i.start.epochSecond / 60.0; val b = i.end.epochSecond / 60.0; return (if (arrive) b / 2 - a else b - a / 2) + 3 * i.transfers + .35 * i.walkMinutes }
        fun rare(w: List<Itinerary>) = w[0].rides.isNotEmpty() && w.sortedBy { it.start }.zipWithNext { a, b -> minutesBetween(a.start, b.start) }.none { it <= 45 }
        return l.sortedBy { w -> w.minOf(::cost) + if (rare(w)) 5 else 0 }
    }
    private const val LONG = 75
    private fun varied(l: List<Itinerary>, max: Int) = l.groupBy(::way).values.take(max).flatMap { it.take(EACH) }
    private const val EACH = 4
    private fun sorted(l: List<Itinerary>, arrive: Boolean) = if (arrive) l.sortedByDescending { it.start } else l.sortedBy { it.end }

    /**
     * Le strade che vale la pena mostrare, ognuna con le sue prossime partenze. Il servizio ne dà decine quasi uguali, ma togliendo tutte quelle battute da un'altra sparirebbero scelte vere:
     * a Milano un bus con la metro gialla fa arrivare un minuto prima di un tram con la blu e la rossa, ma chi ha il tram sotto casa vuole vederlo.
     */
    fun choose(l: List<Itinerary>, arrive: Boolean): List<Itinerary> {
        fun effort(i: Itinerary) = i.minutes + 5 * i.transfers + .35 * i.walkMinutes
        val (foot, rides) = l.partition { it.rides.isEmpty() }; if (rides.isEmpty()) return sorted(foot, arrive)
        // Della stessa strada non serve la corsa che parte prima e arriva dopo un'altra.
        val all = rides.groupBy(::way).values.map { w -> w.sortedBy { it.walkMinutes }.distinctBy { it.start to it.end }.filter { a -> w.none { b -> b.start >= a.start && b.end <= a.end && (b.start > a.start || b.end < a.end) } }.let { if (arrive) it.sortedByDescending { i -> i.start } else it.sortedBy { i -> i.start } } }
        // Le stime delle zone a bus non si confrontano: servono proprio dove gli orari proporrebbero giri assurdi.
        val (guess, known) = all.partition { w -> w.all { it.estimated && it.usual == null } }; val best = known.minOfOrNull { w -> w.minOf(::effort) } ?: 0.0
        val quick = rides.minOf { it.minutes }; val good = rank(known.filter { w -> w.minOf(::effort) <= best * 1.5 + 15 }.sortedBy { w -> if (arrive) -w[0].start.epochSecond else w[0].end.epochSecond }, arrive).take(if (quick >= LONG) 8 else 6)
        return sorted((good + guess).flatMap { it.take(EACH) } + foot.filter { it.minutes <= maxOf(20, quick + 10) }, arrive)
    }
    /** Alle corse vere si aggiungono quelle di un giorno uguale ([Gaps]), senza ripetere una strada che c'è già. */
    fun blend(real: List<Itinerary>, usual: List<Itinerary>): List<Itinerary> { val known = real.map(::way).toSet(); return real + usual.filter { it.rides.isNotEmpty() && way(it) !in known } }

    /** Lo stesso pullman con metro diverse per raggiungerlo è una scelta sola. */
    private fun coach(i: Itinerary) = i.legs.firstOrNull { it.mode == "COACH" }?.let { "${it.line}/${it.planStart ?: it.start}" } ?: key(i)

    /**
     * Unisce le corse migliori ai pullman: di solito sono più lenti dei treni e da soli resterebbero fuori.
     * Il servizio degli orari riempie l'elenco con le corse del giorno dopo: se oggi ce ne sono abbastanza si tolgono.
     */
    fun mix(main: List<Itinerary>, coaches: List<Itinerary>, wanted: LocalDate, arrive: Boolean): List<Itinerary> {
        val first = varied(main, 8); val known = first.map(::key).toSet(); val fast = first.filter { it.rides.isNotEmpty() }.minOfOrNull { it.minutes }
        val more = coaches.filter { i -> byRoad(i) && key(i) !in known && i.transfers <= 3 && (fast == null || i.minutes <= fast * 3 + 60) }
            .sortedWith(compareBy({ day(it) != wanted }, { i -> i.rides.none { it.mode == "COACH" } }, { it.end }, { it.minutes })).distinctBy(::coach).take(3)
        val all = first + more; val now = all.filter { day(it) == wanted }
        val kept = if (now.count { it.rides.isNotEmpty() } >= 3) all.filter { day(it) == wanted || (day(it) == wanted.plusDays(1) && early(it)) } else all
        return sorted(kept, arrive)
    }


    /** Un gruppo per giorno, in ordine; dentro ogni giorno resta l'ordine ricevuto. */
    fun byDay(l: List<Itinerary>): List<Pair<LocalDate, List<Itinerary>>> = l.groupBy(::day).toSortedMap().toList()

    /** "Oggi, lunedì 28 dicembre", "Domani, martedì 29 dicembre". */
    fun title(d: LocalDate, today: LocalDate, trips: List<Itinerary> = emptyList()): String = when {
        d == today -> "Oggi, "
        d == today.plusDays(1) && trips.isNotEmpty() && trips.all(::early) -> "Stanotte dopo mezzanotte, "
        d == today.plusDays(1) -> "Domani, "
        else -> ""
    }.let { it + d.format(long).let { t -> if (it.isEmpty()) t.replaceFirstChar(Char::uppercase) else t } }

    /** Detto chiaro quando nel giorno chiesto non c'è più niente e si vedono corse di un altro giorno. */
    fun missing(l: List<Itinerary>, wanted: LocalDate, today: LocalDate): String? {
        val r = l.filter { it.rides.isNotEmpty() }; if (r.isEmpty() || r.any { day(it) == wanted }) return null
        val other = r.minOf(::day); val name = if (wanted == today) "oggi" else wanted.format(long)
        if (other < wanted) return "Per arrivare in tempo si parte prima: ${other.format(long)}."
        return "Per $name non trovo altre corse negli orari che conosco. La prima è di " + (if (other == today.plusDays(1)) "domani, " else "") + "${other.format(long)}."
    }

    /** Quanto manca, solo se si parte a breve. */
    fun leaves(i: Itinerary, now: Instant): String? {
        val r = i.rides.firstOrNull() ?: return null; val m = minutesBetween(now, i.start)
        return when { r.isEstimate || i.start.isBefore(now.minusSeconds(60)) || m > 90 -> null; m <= 0 -> "parti adesso"; i.usual != null -> "parti tra circa $m min"; else -> "parti tra $m min" }
    }

    /** Pochi minuti per salire su un mezzo che non passa di continuo. Gli orari danno due minuti anche a chi, a Tokyo, scende dal treno di città e prende quello veloce, dall'altra parte della stazione. */
    fun tight(a: Leg, b: Leg): Boolean = b.mode in RARE && !a.isEstimate && minutesBetween(a.end, b.start) < 10
    private val RARE = setOf("HIGHSPEED_RAIL", "LONG_DISTANCE", "NIGHT_RAIL", "COACH", "FERRY")

    /** Il ritardo di una corsa seguita in diretta: "in orario", "6 min di ritardo". Nullo se si conosce solo l'orario. */
    fun delay(l: Leg): String? {
        if (!l.realTime) return null; val m = l.late ?: return "in diretta"
        return when { m >= 1 -> "$m min di ritardo"; m <= -1 -> "${-m} min in anticipo"; else -> "in orario" }
    }
}
