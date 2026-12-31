package it.viaggio.giappone.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Una cosa della giornata, in ordine di orario. Con [travel] si sa anche quando muoversi. */
data class Step(val kind: Kind, val title: String, val start: Instant, val end: Instant, val place: Place? = null, val travel: DayItem.Travel? = null, val wish: Wish? = null, val zone: ZoneId = ZONE, val ticket: Ticket? = null, val endZone: ZoneId = zone) {
    enum class Kind { TAPPA, PRANZO, RIENTRO, PRENOTAZIONE, BIGLIETTO }
    val startText get() = start.hm(zone)
    val endText get() = end.hm(endZone)
    val leaveText get() = leave?.hm(travel!!.trip.startZone.takeIf { travel.trip.legs.any { l -> l.from.zone != null } } ?: zone)
    val leave: Instant? get() = travel?.trip?.start
}

/** Programma di un giorno riletto dal telefono. [stops] sono le tappe ancora scelte: il programma può essere rimasto indietro. */
data class SavedDay(val plan: DayPlan?, val stops: Set<String>, val stale: Boolean)

object Today {
    /** Programma del giorno più le prenotazioni e i biglietti che non ci sono finiti dentro. Ognuno ha l'ora del suo posto. */
    fun steps(day: LocalDate, saved: SavedDay?, wishes: List<Wish>, zone: ZoneId, tickets: List<Ticket> = emptyList()): List<Step> {
        val z = saved?.plan?.zone ?: zone
        val out = mutableListOf<Step>(); var way: DayItem.Travel? = null; var skipped = false
        val booked = wishes.filter { it.fixed && it.date == day }; val passes = tickets.filter { it.date == day }
        for (i in saved?.plan?.items.orEmpty()) when (i) {
            is DayItem.Travel -> way = i
            is DayItem.Meal -> out += Step(Step.Kind.PRANZO, "Pausa pranzo vicino a ${i.near}", i.start, i.end, zone = z)
            is DayItem.Visit -> {
                // Una tappa tolta e non ancora ricalcolata non va annunciata; il tragitto dopo parte dal posto sbagliato.
                if (i.place.id in saved!!.stops) { out += Step(Step.Kind.TAPPA, i.place.name, i.start, i.end, i.place, way.takeIf { !skipped }, booked.firstOrNull { it.place?.id == i.place.id }, z, passes.firstOrNull { t -> i.place.id == "tutto/${t.id}" || Whole.of(t) && booked.any { it.place?.id == i.place.id && Whole.of(it) } }); skipped = false } else skipped = true
                way = null
            }
        }
        way?.let { if (!skipped) out += Step(Step.Kind.RIENTRO, it.to, it.trip.end, it.trip.end, travel = it, zone = z) }
        val inside = out.mapNotNull { it.place?.id }.toSet(); val shown = out.mapNotNull { it.ticket?.id }.toSet()
        booked.filter { it.time != null && it.place?.id !in inside }.forEach { w ->
            val wz = w.place?.pos?.zone ?: zone; val at = day.atTime(w.time).atZone(wz).toInstant()
            out += Step(Step.Kind.PRENOTAZIONE, w.name, at, at.plusSeconds(60L * (w.minutes ?: w.place?.cat?.visitMin ?: 60)), w.place, null, w, wz)
        }
        // Il volo di ritorno è già tra le prenotazioni come "partenza": qui entrano gli altri biglietti.
        val rides = tickets.filter { it.date == day && it.time != null }.let { all -> all.filterIndexed { n, t -> all.take(n).none { it.ride(t) } } }
        rides.filter { t -> t.id !in shown && t.booked(wishes)?.let { it.kind != WishKind.ARRIVO && it.date == day } != true }.forEach { t ->
            val tz = t.zone ?: zone; val at = day.atTime(t.time).atZone(tz).toInstant()
            val end = t.arrTime?.let { a -> (t.arrDate ?: day).atTime(a).atZone(t.arrZone ?: tz).toInstant() }?.takeIf { it > at } ?: at.plusSeconds(3600)
            out += Step(Step.Kind.BIGLIETTO, t.title, at, end, zone = tz, ticket = t, endZone = t.arrZone?.takeIf { t.arrTime != null } ?: tz)
        }
        return out.sortedBy { it.start }
    }

    /** La parte di oggi già vissuta: ciò che è cominciato resta com'è, si ricalcola solo il seguito. [stops]: le tappe che valgono ancora; quelle tolte, o a cui non si è andati, non contano. */
    fun past(plan: DayPlan?, stops: Set<String>, now: Instant): List<DayItem> {
        val l = plan?.items.orEmpty(); val n = l.indexOfLast { it is DayItem.Visit && it.start <= now && it.place.id in stops || it is DayItem.Meal && it.start <= now }
        val out = mutableListOf<DayItem>()
        for (i in l.take(n + 1)) if (i is DayItem.Visit && i.place.id !in stops) { if (out.lastOrNull() is DayItem.Travel) out.removeAt(out.lastIndex) } else out += i
        return if (out.any { it is DayItem.Visit }) out else emptyList()
    }

    /** Dove si dovrebbe essere adesso. */
    fun current(steps: List<Step>, now: Instant) = steps.lastOrNull { it.start <= now && now < it.end }
    fun next(steps: List<Step>, now: Instant) = steps.firstOrNull { it.start > now }
}

/** Un avviso da mostrare all'ora [at]; dopo [until] non serve più. */
data class Notice(val at: Instant, val until: Instant, val id: String, val title: String, val text: String, val sale: Boolean = false, val ticket: String? = null)

object Notices {
    const val LEAD_MIN = 10
    /** Oltre la mezz'ora l'avviso di una tappa cancellerebbe quello della tappa prima. */
    val leads = listOf(5, LEAD_MIN, 15, 30)
    fun lead(saved: Any?): Int = (saved as? Int)?.takeIf { it in leads } ?: LEAD_MIN

    /** [lead] minuti prima di ogni partenza. Biglietti e prenotazioni senza tragitto si annunciano con più anticipo. */
    fun of(day: LocalDate, steps: List<Step>, zone: ZoneId, lead: Int = LEAD_MIN): List<Notice> = steps.mapNotNull { s ->
        fun t(i: Instant) = i.hm(s.zone)
        val w = s.wish; val leave = s.leave
        when {
            // Una notifica la legge chiunque passi: posto e carrozza sì, il codice di prenotazione resta nell'app.
            s.ticket != null && s.kind == Step.Kind.BIGLIETTO -> { val b = s.ticket.kind.lead; Notice(s.start.minusSeconds(b * 60), s.start, "$day/${s.ticket.id}", "${s.ticket.kind.emoji} Alle ${t(s.start)}: ${s.title}", s.ticket.copy(code = "").brief.ifBlank { "Il biglietto è nell'app." }) }
            s.kind == Step.Kind.PRANZO || s.kind == Step.Kind.RIENTRO || w?.kind == WishKind.ARRIVO -> null
            leave != null -> {
                val rides = s.travel!!.trip.rides
                val how = if (rides.isEmpty()) "A piedi, ${durationText(s.travel.trip.minutes)}" else if (rides.any { it.mode == "ESTIMATE" }) "Tragitto stimato, circa ${durationText(s.travel.trip.minutes)}: controlla i mezzi" else rides.joinToString(" + ") { it.line } + ", ${durationText(s.travel.trip.minutes)}"
                Notice(leave.minusSeconds(lead * 60L), s.start, "$day/${s.place?.id}", "Parti alle ${t(leave)} per ${s.title}", "$how. " + (w?.time?.let { if (w.kind == WishKind.PARTENZA) "In aeroporto entro le $it." else "Prenotato alle $it." } ?: "Arrivi alle ${t(s.travel.trip.end)}."))
            }
            else -> {
                val before = if (w?.kind == WishKind.PARTENZA) 180L else 60L
                Notice(s.start.minusSeconds(before * 60), s.start, "$day/${w?.id ?: s.place?.id}", (if (w?.kind == WishKind.PARTENZA) "In aeroporto entro le " else "Alle ") + "${t(s.start)}: ${s.title}", "Questa ${if (w == null) "tappa" else "prenotazione"} non ha un tragitto calcolato: apri l'app e controlla i mezzi.")
            }
        }
    }
}