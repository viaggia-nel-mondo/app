package it.viaggio.giappone.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.ln

enum class Pace(val label: String, val stops: Int, val stretch: Double) {
    RILASSATO("Rilassato", 3, 1.25), NORMALE("Normale", 4, 1.0), INTENSO("Intenso", 6, 0.85)
}

object Ranking {
    /** Notorietà contro distanza, corretti da meteo e apertura nel giorno scelto. */
    fun score(p: Place, from: LatLon, day: LocalDate, rainy: Boolean, sight: Boolean = p.cat.sight): Double {
        val km = Geo.km(from, p.pos)
        if (!sight) return 40 - km * 30
        // I simboli di una città valgono il tragitto: senza la seconda parte un luogo minore accanto all'hotel li supera.
        var s = 20 * ln(1.0 + p.fame) + .25 * (p.fame - 25).coerceIn(0, 100) - km * 3.0
        if (p.hours != null) s += 3
        if (OpeningHours.intervals(p.hours, day)?.isEmpty() == true) s -= 200
        if (rainy) s += if (p.cat.indoor) 12 else -12
        return s
    }
}

/** Un volo dentro la giornata. Con [to] si riparte dall'aeroporto di arrivo, dopo l'atterraggio [land]; senza, è l'ultimo impegno del giorno: si torna a casa, o si va dove l'ora è un'altra. */
data class Hop(val to: LatLon? = null, val name: String = "", val land: Instant? = null) {
    /** Il tempo di scendere e ritirare la valigia. */
    val ready: Instant? get() = land?.plus(30, ChronoUnit.MINUTES)
}

data class DayRequest(
    val day: LocalDate, val start: LocalTime, val end: LocalTime,
    val from: LatLon, val fromName: String, val back: LatLon?, val backName: String,
    val pace: Pace, val rainy: Boolean, val lunch: Boolean = true,
    /** Tappe con un'ora prenotata, in minuti dalla mezzanotte. */
    val fixed: Map<String, Int> = emptyMap(),
    /** Prenotazioni del giorno, anche senza ora: non si scartano mai. */
    val must: Set<String> = emptySet(),
    /** Cose che si vuole davvero vedere: passano davanti ai luoghi solo famosi. */
    val liked: Set<String> = emptySet(),
    val minutes: Map<String, Int> = emptyMap(),
    val taste: Taste = Taste(),
    /** Il giorno è già preso da un impegno di tutta la giornata: si tengono solo le prenotazioni. */
    val whole: Boolean = false,
    /** L'ora d'inizio non si può anticipare: si è appena atterrati, o la giornata è già cominciata. */
    val firm: Boolean = false,
    /** I voli del giorno, per tappa. */
    val hops: Map<String, Hop> = emptyMap(),
    /** Tappe confermate da chi viaggia: non si scartano, ma a differenza delle prenotazioni gli orari di apertura valgono. */
    val kept: Set<String> = emptySet(),
    /** Quante tappe in tutto, contando le confermate ma non le prenotazioni: chi ne cambia una non se ne ritrova tre. Se manca decide il ritmo. */
    val total: Int? = null,
    /** I generi di negozi particolari già in programma negli altri giorni: si cambia. */
    val shops: Set<String> = emptySet(),
) {
    fun minute(i: Instant) = ChronoUnit.MINUTES.between(day.atStartOfDay(from.zone).toInstant(), i).toInt()
}

/** Che cosa si vuole al posto di una tappa: qualsiasi cosa, un genere solo, oppure un negozio particolare. */
data class Want(val cat: Cat? = null, val niche: Boolean = false) {
    val any get() = cat == null && !niche
    fun ok(p: Place) = if (niche) Niche.has(p) else cat == null || p.cat == cat
}

/** Costruisce la giornata: sceglie, ordina e mette in orario le tappe con i mezzi reali. */
class Planner(private val transit: suspend (LatLon, LatLon, String, String, Instant) -> Itinerary) {

    fun visitMinutes(p: Place, pace: Pace, taste: Taste = Taste()) = if (p.fullDay) PARK_MIN else (((if (p.brief) BRIEF_MIN else if (Niche.has(p)) Niche.MIN else p.cat.visitMin) * pace.stretch * (taste.party?.visits ?: 1.0)) / 5).toInt() * 5

    private fun duration(p: Place, r: DayRequest) = r.minutes[p.id] ?: visitMinutes(p, r.pace, r.taste)
    /** Gli orari del giorno. Un negozio particolare che non li dice si visita quando quasi tutti sono aperti. */
    private fun hours(p: Place, d: LocalDate) = OpeningHours.intervals(p.hours ?: if (Niche.has(p)) Niche.USUAL else null, d)
    /** Si può proporre quel giorno: non è chiuso e, se è un parco, è la stagione giusta. */
    private fun open(p: Place, d: LocalDate) = OpeningHours.intervals(p.hours, d)?.isEmpty() != true && (!p.fullDay || Season.open(p, d))
    /** Vero se si sa che quel giorno è chiuso. */
    fun shut(p: Place, d: LocalDate) = !open(p, d)

    /** Quante tappe fa di solito chi viaggia con questo ritmo. */
    fun usual(r: DayRequest) = maxOf(2, r.pace.stops - (r.taste.party?.fewer ?: 0))

    fun propose(cands: List<Place>, r: DayRequest, must: List<Place> = emptyList()): List<Place> {
        if (r.whole) return order(must, r)
        fun score(p: Place) = if (p.id in r.liked) 200 - 3 * Geo.km(r.from, p.pos)
            // A un parco si dedica il giorno: un'ora di strada pesa poco.
            else if (p.fullDay) Ranking.score(p, p.pos, r.day, r.rainy, true) - .3 * Geo.km(r.from, p.pos) + r.taste.bonus(p.cat)
            else Ranking.score(p, r.from, r.day, r.rainy, true) + Geo.km(r.from, p.pos) + r.taste.bonus(p.cat) - (if (holiday(p, r.day)) 60 else 0)
        val stops = r.total ?: maxOf(usual(r), r.kept.size); val booked = must.filter { it.id !in r.kept }.map { it.id }.toSet()
        val pool = cands.filter { r.taste.wants(it) && !Niche.has(it) && open(it, r.day) || it.id in r.liked }.sortedByDescending(::score).take(60).toMutableList()
        val chosen = must.toMutableList()
        // Due luoghi da mezz'ora valgono una tappa sola, tranne quando si sostituiscono tappe già contate. I negozi particolari sono in più.
        fun busy() = chosen.count { it.id !in booked && !Niche.has(it) } - (if (r.total != null) 0 else chosen.count { it !in must && it.brief } / 2)
        while (busy() < stops && pool.isNotEmpty()) {
            val best = pool.maxBy { p ->
                val near = (chosen.map { it.pos } + r.hops.values.mapNotNull { it.to } + r.from).minOf { Geo.estimateMinutes(it, p.pos) }
                // La prima tappa decide la zona: lì la distanza è già nel punteggio. Le altre le si raccolgono intorno.
                score(p) - (if (p.cat in r.taste.likes) 9 else 14) * chosen.count { it.cat == p.cat } - (if (chosen.isEmpty()) .2 else .6) * near
            }
            pool.remove(best)
            // Due voci a pochi metri, o con lo stesso nome, sono quasi sempre lo stesso complesso (es. un castello e il suo parco).
            if (chosen.any { if (best.id in r.liked) Geo.km(it.pos, best.pos) < 0.12 else Match.overlap(it, best) }) continue
            // Un parco a tema vuole il giorno per sé.
            if (best.fullDay && chosen.isNotEmpty()) continue
            if (OpeningHours.intervals(best.hours, r.day)?.isEmpty() == true) continue
            val trial = order(chosen + best, r)
            // Al parco si pranza lì, quindi l'ora del pranzo non va aggiunta.
            if (fits(trial, if (best.fullDay) r.copy(lunch = false) else r)) { chosen += best; if (best.fullDay) break }
        }
        return aside(cands, order(chosen, r), r)
    }

    /**
     * Per chi ama i negozi particolari, uno al giorno in più: il più interessante tra quelli di strada, se c'è tempo. Non toglie mai il posto a un'altra tappa.
     * A Capodanno, a Natale e, fuori dal Giappone, la domenica si guarda solo chi scrive i suoi orari: gli altri di solito sono chiusi.
     */
    private fun aside(cands: List<Place>, day: List<Place>, r: DayRequest): List<Place> {
        if (!r.taste.niche || day.isEmpty() || day.any { it.fullDay || Niche.has(it) }) return day
        val japan = Geo.inJapan(r.from); val rest = r.day.dayOfYear == 1 || !japan && (r.day.dayOfWeek.value == 7 || r.day.monthValue == 12 && r.day.dayOfMonth == 25)
        if (r.day.dayOfYear == 1 && japan) return day
        val tight = finish(day, r) == null
        return cands.filter { Niche.has(it) && !(rest && it.hours == null) && hours(it, r.day)?.isNotEmpty() == true && day.none { p -> Match.overlap(p, it) } }
            .map { p -> p to day.minOf { Geo.estimateMinutes(it.pos, p.pos) } }.filter { it.second <= NEARBY }.sortedByDescending { (p, m) -> Niche.worth(p) - 1.5 * m - (if (p.description in r.shops) 20 else 0) }.take(15)
            .firstNotNullOfOrNull { (p, _) -> order(day + p, r).takeIf { fits(it, r) && (tight || finish(it, r) != null) } } ?: day
    }

    /**
     * Che cosa mettere al posto di [out] senza toccare le altre tappe: prima i desideri, poi i luoghi più noti che non allungano troppo il giro, di generi diversi.
     * Restano fuori quelli chiusi quel giorno e quelli con cui la giornata non finirebbe più in tempo. Con [want] solo un genere, anche se non è tra i gusti del viaggio.
     */
    fun instead(cands: List<Place>, stops: List<Place>, out: Place, r: DayRequest, max: Int = 12, want: Want = Want()): List<Place> {
        val n = stops.indexOfFirst { it.id == out.id }; if (n < 0) return emptyList()
        val rest = stops.filter { it.id != out.id }; val prev = stops.getOrNull(n - 1)
        val a = prev?.let { r.hops[it.id]?.to ?: it.pos } ?: r.from; val b = stops.getOrNull(n + 1)?.pos ?: r.back ?: a
        val shop = want.niche
        fun worth(p: Place) = (if (p.id in r.liked) 200.0 else if (shop) Niche.worth(p) else Ranking.score(p, p.pos, r.day, r.rainy, true) + r.taste.bonus(p.cat) - (if (holiday(p, r.day)) 60 else 0)) -
            (if (p.fullDay) .15 else .6) * (Geo.estimateMinutes(a, p.pos) + Geo.estimateMinutes(p.pos, b) - Geo.estimateMinutes(a, b)) - 9 * rest.count { it.cat == p.cat } +
            // Chi cambia un parco di solito ne vuole un altro.
            (if (p.fullDay && out.fullDay) 30 else 0)
        val tight = fits(stops, r)
        // I negozi particolari si propongono solo a chi li chiede.
        val pool = cands.filter { c -> (if (!want.any) want.ok(c) else r.taste.wants(c) && !Niche.has(c) || c.id in r.liked) && !(c.fullDay && rest.isNotEmpty()) && open(c, r.day) && !Match.overlap(c, out) && rest.none { Match.overlap(it, c) } }
            .distinctBy { it.wikidata ?: it.id }.map { it to worth(it) }.sortedByDescending { it.second }.take(80).filter { (c, _) -> !tight || fits(stops.map { if (it.id == out.id) c else it }, r) }.toMutableList()
        val l = mutableListOf<Place>()
        // Un genere già comparso scende: a chi non è piaciuto un museo non si propongono dodici musei.
        fun alike(a: Place, b: Place) = if (shop) a.description == b.description else a.cat == b.cat
        while (l.size < max && pool.isNotEmpty()) { val best = pool.maxBy { (p, w) -> w - 8 * l.count { alike(it, p) } }; pool.remove(best); if (l.none { Match.overlap(it, best.first) }) l += best.first }
        return l
    }

    /** A tempi stimati: si arriva puntuali alle prenotazioni e il resto finisce entro sera, pranzo compreso. */
    private fun fits(list: List<Place>, r: DayRequest): Boolean {
        var at = r.from; var t = r.start.toSecondOfDay() / 60; val end = r.end.toSecondOfDay() / 60; var eaten = !r.lunch
        for ((n, p) in list.withIndex()) {
            if (!eaten && t >= 12 * 60) { t += 60; eaten = true }
            t += Geo.estimateMinutes(at, p.pos)
            r.fixed[p.id]?.let { due -> if (t > due) return false; if (due - t >= 60) eaten = true; t = due }
            t += duration(p, r); at = p.pos
            r.hops[p.id]?.let { h -> if (h.to == null) { if (n < list.lastIndex) return false } else { at = h.to; t = maxOf(t, r.minute(h.ready!!)) } }
            if (p.id !in r.must && t > end) return false
        }
        if (list.isEmpty() || list.last().id in r.must) return true
        return t + (if (eaten) 0 else 60) + (r.back?.let { Geo.estimateMinutes(at, it) } ?: 0) <= end
    }

    /**
     * Se avanza tempo le visite durano di più, fino a tre quarti in più del solito, invece di aggiungere luoghi qualsiasi.
     * Restano fuori le durate già decise e le prenotazioni. Il margine copre la differenza tra tempi stimati e orari veri.
     */
    fun stretch(list: List<Place>, r: DayRequest, margin: Int = 25): Map<String, Int> {
        val free = list.filter { it.id !in r.must && it.id !in r.minutes }; if (free.isEmpty()) return emptyMap()
        val base = free.associate { it.id to duration(it, r) }; val out = base.toMutableMap(); val end = r.end.toSecondOfDay() / 60 - margin
        fun ok() = finish(list, r.copy(minutes = r.minutes + out))?.let { it <= end } == true
        if (!ok()) return emptyMap()
        val open = free.toMutableList()
        while (open.isNotEmpty()) for (p in open.toList()) {
            val now = out.getValue(p.id); val next = now + 10
            if (p.fullDay || Niche.has(p) || next > base.getValue(p.id) * 1.75) { open.remove(p); continue }
            out[p.id] = next; if (!ok()) { out[p.id] = now; open.remove(p) }
        }
        return out.filter { it.value != base[it.key] }
    }

    /** Quando finisce la giornata a tempi stimati, rientro e pranzo compresi. Nullo se si arriva tardi a una prenotazione o si resta oltre la chiusura. */
    private fun finish(list: List<Place>, r: DayRequest): Int? {
        var at = r.from; var t = r.start.toSecondOfDay() / 60; var eaten = !r.lunch || r.start >= LocalTime.of(14, 0)
        for ((n, p) in list.withIndex()) {
            if (p.cat == Cat.CIBO && t + Geo.estimateMinutes(at, p.pos) in 11 * 60..14 * 60 + 30) eaten = true
            if (!eaten && t >= 11 * 60 + 45) { t += 60; eaten = true }
            t += Geo.estimateMinutes(at, p.pos)
            r.fixed[p.id]?.let { due -> if (t + 10 > due) return null; if (due - t >= 60) eaten = true; t = due }
            if (p.id !in r.must) hours(p, r.day)?.let { iv ->
                val slot = iv.firstOrNull { it.last >= t + 20 } ?: return null
                t = maxOf(t, slot.first); if (t + duration(p, r) + 15 > slot.last) return null
            }
            t += duration(p, r); at = p.pos
            r.hops[p.id]?.let { h -> if (h.to == null) { if (n < list.lastIndex) return null } else { at = h.to; t = maxOf(t, r.minute(h.ready!!)) } }
        }
        if (!eaten) t += 60
        // Dopo l'ultima prenotazione, per esempio una cena, l'ora di fine giornata non conta.
        return if (list.last().id in r.must) 0 else t + (r.back?.let { Geo.estimateMinutes(at, it) } ?: 0)
    }

    /** Con un impegno di prima mattina si esce prima del solito: qui a tempi stimati, mai prima delle 5. */
    fun early(r: DayRequest, stops: List<Place>): DayRequest {
        if (r.firm) return r
        val first = stops.filter { it.id in r.fixed }.minByOrNull { r.fixed.getValue(it.id) } ?: return r
        val start = r.start.toSecondOfDay() / 60; val leave = maxOf(DAWN, r.fixed.getValue(first.id) - Geo.estimateMinutes(r.from, first.pos) - 10)
        return if (leave >= start) r else r.copy(start = LocalTime.of(leave / 60, leave % 60))
    }

    /** Ordine migliore tenendo conto di strada, attese all'apertura e chiusure. */
    fun order(list: List<Place>, r: DayRequest): List<Place> {
        if (list.size < 2) return list
        // Una prenotazione vale più degli orari trovati in rete.
        val hours = list.associateWith { if (it.id in r.must) null else hours(it, r.day) }; val late = r.end.toSecondOfDay() / 60
        fun cost(o: List<Place>): Double {
            var at = r.from; var t = r.start.toSecondOfDay() / 60; var pen = 0.0
            for ((n, p) in o.withIndex()) {
                t += Geo.estimateMinutes(at, p.pos)
                hours[p]?.let { iv ->
                    val slot = iv.firstOrNull { it.last > t + 20 }
                    if (slot == null) pen += 400 else if (slot.first > t) { pen += (slot.first - t) * 0.5; t = slot.first }
                }
                r.fixed[p.id]?.let { due -> if (t > due) pen += 600 + 2 * (t - due) else t = due }
                t += duration(p, r); at = p.pos
                // Dopo il volo di ritorno non c'è più niente; dopo un volo interno si è in un'altra città.
                r.hops[p.id]?.let { h -> if (h.to == null) pen += 5000.0 * (o.size - 1 - n) else { at = h.to; t = maxOf(t, r.minute(h.ready!!)) } }
                if (r.fixed.isNotEmpty() && p.id !in r.must && t > late) pen += 100 + 2 * (t - late)
            }
            r.back?.let { t += Geo.estimateMinutes(at, it) }
            return t + pen
        }
        if (list.size <= 7) {
            var best = list; var bc = Double.MAX_VALUE
            permute(list.toMutableList(), 0) { val c = cost(it); if (c < bc) { bc = c; best = it.toList() } }
            return best
        }
        val (due, left) = list.partition { it.id in r.fixed }.let { it.first.sortedBy { p -> r.fixed[p.id] } to it.second.toMutableList() }
        val out = mutableListOf<Place>(); var at = r.from
        while (left.isNotEmpty()) { val n = left.minBy { Geo.km(at, it.pos) }; left.remove(n); out += n; at = n.pos }
        var cur: List<Place> = out
        for (p in due) cur = (0..cur.size).map { cur.subList(0, it) + p + cur.subList(it, cur.size) }.minBy(::cost)
        var cc = cost(cur); var improved = true
        while (improved) {
            improved = false
            for (i in 0 until cur.size - 1) for (k in i + 1 until cur.size) {
                val n = cur.subList(0, i) + cur.subList(i, k + 1).reversed() + cur.subList(k + 1, cur.size)
                val c = cost(n)
                if (c < cc - 0.01) { cur = n; cc = c; improved = true }
            }
        }
        return cur
    }

    private fun <T> permute(l: MutableList<T>, k: Int, f: (List<T>) -> Unit) {
        if (k == l.size) { f(l); return }
        for (i in k until l.size) { l[k] = l[i].also { l[i] = l[k] }; permute(l, k + 1, f); l[k] = l[i].also { l[i] = l[k] } }
    }

    /** [auto] = tappe proposte dall'app: può scartare quelle che non stanno nei tempi. Quelle scelte a mano restano, con avviso. */
    suspend fun schedule(stops: List<Place>, r: DayRequest, auto: Boolean): DayPlan {
        val items = mutableListOf<DayItem>(); val notes = mutableListOf<String>(); val skipped = mutableListOf<String>()
        val zone = r.from.zone; fun Instant.hm() = hm(zone)
        fun at(min: Int): Instant = r.day.atTime(min / 60 % 24, min % 60).plusDays(min / 1440L).atZone(zone).toInstant()
        val dayEnd = r.day.atTime(r.end).atZone(zone).toInstant()
        var now = r.day.atTime(r.start).atZone(zone).toInstant()
        var here = r.from; var hereName = r.fromName
        var lunch = !r.lunch || r.start >= LocalTime.of(14, 0)
        /** Prima di una prenotazione si mangia solo se poi si arriva in tempo; se l'attesa è lunga il pranzo ci sta dentro. */
        fun maybeLunch(next: Place? = null) {
            val due = next?.let { r.fixed[it.id] }
            // Si va già in un ristorante a quest'ora: il pranzo è quello.
            if (!lunch && next?.cat == Cat.CIBO && (due?.let(::at) ?: now.plus(Geo.estimateMinutes(here, next.pos).toLong(), ChronoUnit.MINUTES)).let { it >= at(11 * 60) && it <= at(14 * 60 + 30) }) { lunch = true; return }
            val s = if (due != null && now < at(11 * 60 + 45)) at(12 * 60) else now
            val e = s.plus(60, ChronoUnit.MINUTES)
            if (lunch || s < at(11 * 60 + 45) || s > at(14 * 60 + 30)) return
            if (due != null && e.plus(Geo.estimateMinutes(here, next.pos) + 10L, ChronoUnit.MINUTES) > at(due)) return
            items += DayItem.Meal(s, e, hereName, here); now = e; lunch = true
        }
        /** In una giornata intera si resta lì finché non parte il mezzo: niente "tempo libero" fuori dal parco. */
        fun stay(until: Instant) { val v = items.lastOrNull() as? DayItem.Visit ?: return; if (r.whole && minutesBetween(v.start, v.end) >= 240 && until > v.end) items[items.lastIndex] = v.copy(end = until) }
        /** Mettendo questa tappa proposta non ci starebbero più quelle confermate che vengono dopo. */
        fun crowds(end: Instant, from: LatLon, rest: List<Place>): Boolean {
            var t = end; var pos = from
            for (x in rest) {
                if (x.id in r.fixed) return false
                if (x.id !in r.kept) continue
                t = t.plus(Geo.estimateMinutes(pos, x.pos).toLong(), ChronoUnit.MINUTES); pos = x.pos
                OpeningHours.intervals(x.hours, r.day)?.takeIf { it.isNotEmpty() }?.let { iv -> val s = iv.firstOrNull { at(it.last) >= t.plus(20, ChronoUnit.MINUTES) } ?: return true; t = maxOf(t, at(s.first)) }
                t = t.plus(duration(x, r).toLong(), ChronoUnit.MINUTES); if (t > dayEnd) return true
            }
            return false
        }
        var gone = false
        for ((n, p) in stops.withIndex()) {
            val hop = r.hops[p.id]; val free = auto && p.id !in r.must && p.id !in r.kept
            if (gone && free) { skipped += p.name; continue }
            maybeLunch(p)
            val due = r.fixed[p.id]?.let(::at)
            var trip = transit(here, p.pos, hereName, p.name, now)
            // La prima tappa ha un'ora fissa e partendo a inizio giornata si arriva tardi: con gli orari veri si esce ancora prima.
            if (due != null && trip.end > due && items.isEmpty() && !r.firm) {
                for (early in listOf(5L, 25L, 55L)) {
                    val leave = maxOf(at(DAWN), due.minus(trip.minutes + early, ChronoUnit.MINUTES)); if (leave >= now) continue
                    val sooner = transit(here, p.pos, hereName, p.name, leave)
                    if (sooner.end <= due) { trip = sooner; break }
                }
            }
            // C'è tempo prima della prenotazione: si parte più tardi, così resta libero dove si è già.
            else if (due != null && minutesBetween(trip.end, due) > 25) {
                // La sera i treni sono più radi: se così non si arriva in tempo si prova a uscire un po' prima.
                for (early in listOf(10L, 30L, 60L)) {
                    val leave = due.minus(trip.minutes + early, ChronoUnit.MINUTES); if (leave <= now) break
                    val later = transit(here, p.pos, hereName, p.name, leave)
                    if (later.end <= due) { trip = later; break }
                }
            }
            val warn = mutableListOf<String>()
            var begin = trip.end
            val dur = duration(p, r)
            var end = begin.plus(dur.toLong(), ChronoUnit.MINUTES)
            val iv = OpeningHours.intervals(p.hours, r.day)
            var closed = false
            if (p.id in r.must) {
                if (due != null) {
                    if (begin > due) warn += "Arrivi ${minutesBetween(due, begin)} min in ritardo sulla prenotazione delle ${due.hm()}: " + (if (items.any { it is DayItem.Visit }) "togli o accorcia una tappa prima" else "con i mezzi non si arriva prima") else begin = due
                    end = begin.plus(dur.toLong(), ChronoUnit.MINUTES)
                }
            } else if (iv != null) {
                val slot = iv.firstOrNull { at(it.last) >= begin.plus(20, ChronoUnit.MINUTES) }
                if (slot == null) { closed = true; warn += if (iv.isEmpty()) "Risulta chiuso in questo giorno" else "All'arrivo risulta chiuso (${iv.joinToString { OpeningHours.text(it) }})" }
                else {
                    if (at(slot.first) > begin) { warn += "Apre alle ${at(slot.first).hm()}: arrivi ${minutesBetween(begin, at(slot.first))} min prima"; begin = at(slot.first) }
                    end = begin.plus(dur.toLong(), ChronoUnit.MINUTES)
                    if (end > at(slot.last)) { end = at(slot.last); warn += "Chiude alle ${end.hm()}: visita accorciata" }
                    if (holiday(p, r.day)) closureHint(p, r.day)?.let { warn += it }
                }
            } else closureHint(p, r.day)?.let { warn += it }
            if (hop?.land != null && hop.land > end) end = hop.land
            if (gone) warn += "È dopo il volo: spostala prima, o toglila"
            // Con gli orari veri una tappa proposta può mettere a rischio la prenotazione successiva: meglio saltarla.
            val rush = stops.drop(n + 1).firstOrNull { it.id in r.fixed }?.let { x -> end.plus(Geo.estimateMinutes(p.pos, x.pos).toLong(), ChronoUnit.MINUTES) > at(r.fixed.getValue(x.id)) } == true
            // Di un negozio che non dice gli orari non si propone una visita al mattino presto o la sera.
            val doubt = free && iv == null && Niche.has(p) && hours(p, r.day).orEmpty().none { begin >= at(it.first) && begin <= at(it.last - 20) }
            if (free && (closed || doubt || end > dayEnd || rush || crowds(end, p.pos, stops.drop(n + 1)))) { skipped += p.name; continue }
            if (end > dayEnd && p.id !in r.must) warn += "Oltre l'orario di fine giornata"
            stay(trip.start)
            items += DayItem.Travel(hereName, here, p.name, p.pos, trip)
            items += DayItem.Visit(p, begin, end, warn)
            now = end; here = p.pos; hereName = p.name
            if (hop != null) { if (hop.to == null) { gone = true; lunch = true } else { now = maxOf(now, hop.ready!!); here = hop.to; hereName = hop.name } }
        }
        maybeLunch()
        // Senza tappe resta il solo trasferimento, per esempio dall'aeroporto all'hotel.
        if (gone && r.back != null) notes += "Dove atterri l'ora è diversa: il tragitto dall'aeroporto lo trovi in Trasporti."
        else if (r.back != null && (items.any { it is DayItem.Visit } || (stops.isEmpty() && Geo.km(r.from, r.back) > 2))) {
            val trip = transit(here, r.back, hereName, r.backName, now)
            stay(trip.start)
            items += DayItem.Travel(hereName, here, r.backName, r.back, trip)
            if (trip.end > at(23 * 60 + 30)) notes += "Rientro molto tardi: gli ultimi treni partono intorno a mezzanotte."
        }
        if (items.any { it is DayItem.Travel && it.trip.estimated && it.trip.legs.any { l -> !l.isWalk } }) {
            notes += "I tragitti segnati (stima) non hanno orari ufficiali aperti: prima di partire aprili con il pulsante Maps."
        }
        return DayPlan(items, notes, skipped, zone)
    }

    companion object {
        /** Prima delle 5 non si fa uscire nessuno. */
        private const val DAWN = 5 * 60
        /** La deviazione più lunga per un negozio, in minuti dalla tappa più vicina. */
        private const val NEARBY = 20
        /** Nelle feste i musei sono quasi tutti chiusi, in Giappone dal 29 dicembre al 3 gennaio, e gli orari trovati in rete quasi mai lo dicono. */
        fun holiday(p: Place, d: LocalDate): Boolean = p.cat == Cat.MUSEO && (d.dayOfYear == 1 ||
            if (Geo.inJapan(p.pos)) d.monthValue == 12 && d.dayOfMonth >= 29 || d.monthValue == 1 && d.dayOfMonth <= 3 else d.monthValue == 12 && d.dayOfMonth == 25)
        fun closureHint(p: Place, d: LocalDate): String? = when {
            Niche.has(p) -> "Orari non disponibili: controllali prima di andarci"
            p.fullDay -> "Guarda sul sito del parco giorni, orari e biglietti"
            d.monthValue == 12 && d.dayOfMonth == 25 && holiday(p, d) -> "Natale: molti musei chiudono, verifica sul sito"
            (d.monthValue == 12 && d.dayOfMonth >= 29) || (d.monthValue == 1 && d.dayOfMonth <= 3) ->
                if (p.cat == Cat.MUSEO || p.cat == Cat.FAMIGLIA) "Capodanno: molti musei chiudono, verifica sul sito" else null
            p.cat == Cat.MUSEO && d.dayOfWeek.value == 1 -> "Lunedì: molti musei chiudono, verifica sul sito"
            p.cat == Cat.MUSEO || p.cat == Cat.FAMIGLIA -> "Orari non disponibili: verifica sul sito"
            else -> null
        }
    }
}