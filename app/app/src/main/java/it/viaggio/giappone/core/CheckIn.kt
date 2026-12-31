package it.viaggio.giappone.core

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Quando apre il check-in online di un volo e dove si fa. L'app porta al sito: dati e carta d'imbarco li gestisce la compagnia. */
object CheckIn {
    /** [opens] ore e [closes] minuti prima della partenza; [sure] se la regola viene dal sito della compagnia. */
    class Rule(val code: String, val url: String, val opens: Long, val closes: Long?, val sure: Boolean)
    enum class State { PRESTO, APERTO, CHIUSO }

    const val CHECKED = "27/12/2026"
    // Sigla|pagina del check-in|ore prima|minuti prima|1 se confermato dalla compagnia. "?" dove la chiusura dipende dall'aeroporto: vale un'ora, senza scriverla.
    private const val TABLE = """
AZ|https://www.ita-airways.com/it/it/manage-my-bookings/manage/check-in|48|60|1
QR|https://cki.qatarairways.com/cki/|48|90|1
FR|https://www.ryanair.com/gb/en/check-in|72|120|1
U2|https://www.easyjet.com/en/help/booking-and-check-in/check-in|720|120|1
W6|https://www.wizzair.com/en-gb/help-centre/check-in-and-boarding/check-in/check-in-process|24|180|1
VY|https://tickets.vueling.com/checkin|24|70|1
V7|https://www.volotea.com/en/your-booking/check-in-online/|96|150|0
NO|https://www.neosair.com/en/information/web-check-in|48|180|1
EN|https://www.lufthansa.com/it/en/online-check-in|30|?|1
LH|https://www.lufthansa.com/it/en/online-check-in|30|?|1
LX|https://www.swiss.com/xx/en/fly/check-in/online-check-in|24|60|1
OS|https://www.austrian.com/us/en/online-check-in|47|?|1
SN|https://www.brusselsairlines.com/us/en/check-in-options-and-info/online-check-in-options|24|60|0
EW|https://www.eurowings.com/en/my-trip/checkin.html|72|180|1
AF|https://wwws.airfrance.fr/en/check-in|30|?|1
KL|https://www.klm.com/check-in|30|?|1
BA|https://www.britishairways.com/travel/olcilandingpageauthreq/public/en_gb|24|90|1
IB|https://www.iberia.com/gb/checkin-information/|24|90|1
TP|https://www.flytap.com/en-us/check-in-information|36|?|1
A3|https://en.aegeanair.com/plan/check-in/|48|60|1
TK|https://www.turkishairlines.com/en-int/flights/manage-booking/|24|90|1
PC|https://www.flypgs.com/check-in|24|60|0
EK|https://www.emirates.com/us/english/manage-booking/online-check-in/|48|90|1
EY|https://www.etihad.com/en-us/manage/check-in|30|60|1
JL|https://www.jal.co.jp/jp/en/inter/boarding/online-checkin/|24|60|1
NH|https://www.ana.co.jp/en/us/travel-information/online-check-in/|24|75|1
CX|https://www.cathaypacific.com/mb/|24|75|1
SQ|https://www.singaporeair.com/en_UK/ca/travel-info/check-in/online-mobile-checkin/|48|90|1
TG|https://www.thaiairways.com/en-th/content/check-in/|24|60|1
KE|https://www.koreanair.com/sg/en/airport/check-in/pre-check-in/online-check-in|48|60|1
CA|https://www.airchina.us/US/GB/info/online-check-in/faq.html|36|180|0
UA|https://www.united.com/en/us/checkin|24|60|1
AA|https://www.aa.com/reservation/flightCheckInViewReservationsAccess.do|24|90|1
AC|https://www.aircanada.com/ca/en/aco/home/fly/check-in.html|24|60|1
AY|https://www.finnair.com/en/check-in|36|60|1
SK|https://www.flysas.com/en/checkin|30|60|1
LO|https://www.lot.com/us/en/check-in|36|120|1
QF|https://www.qantas.com/en-us/manage-booking/check-in|24|90|1
"""
    private val rules: Map<String, Rule> = TABLE.lines().map { it.trim().split('|') }.filter { it.size == 5 }.associate { (c, u, o, x, s) -> c to Rule(c, u, o.toLongOrNull() ?: 24, x.toLongOrNull(), s == "1" && o.toLongOrNull() != null) }
    val all: Collection<Rule> get() = rules.values
    fun rule(number: String): Rule = Sky.number(number).take(2).let { c -> rules[c] ?: Rule(c, "", 24, null, false) }

    /** [first]: il volo da cui si conta. Con la stessa compagnia per più tratte il check-in si fa una volta, prima della prima. */
    class Plan(val rule: Rule, val first: Ticket, val legs: List<Ticket>, val dep: Instant) {
        // Da e per gli Stati Uniti nessuna compagnia apre più di 24 ore prima.
        private val hours = if (legs.any { it.start?.cc == "US" || it.end?.cc == "US" }) minOf(rule.opens, 24) else rule.opens
        val open: Instant = dep.minusSeconds(hours * 3600); val close: Instant = dep.minusSeconds((rule.closes ?: 60) * 60)
        fun state(now: Instant) = if (now < open) State.PRESTO else if (now < close) State.APERTO else State.CHIUSO
    }

    fun plan(t: Ticket, all: List<Ticket>): Plan? {
        val code = Sky.number(t.number).take(2); if (t.kind != TicketKind.VOLO || code.isEmpty() || Sky.times(t) == null) return null
        val c = Journey.chains(all).firstOrNull { c -> c.any { it.id == t.id || it.ride(t) } } ?: listOf(t); val i = c.indexOfFirst { it.id == t.id || it.ride(t) }
        fun own(x: Ticket) = Sky.number(x.number).take(2) == code
        var a = i; while (a > 0 && own(c[a - 1])) a--
        var b = i; while (b < c.lastIndex && own(c[b + 1])) b++
        return Plan(rule(t.number), c[a], c.subList(a, b + 1), Sky.times(c[a])?.first ?: return null)
    }

    /** "23 giorni", "14 h 20 min". I giorni si contano sul calendario del posto di partenza, come nell'elenco dei voli. */
    fun left(now: Instant, at: Instant, zone: ZoneId): String {
        val m = minutesBetween(now, at).coerceAtLeast(0); if (m < 1) return "meno di un minuto"; if (m < 48 * 60) return durationText(m)
        return "${ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), at.atZone(zone).toLocalDate())} giorni"
    }

    private val near = "IT FR DE ES PT AT CH BE NL LU DK SE NO FI IS PL CZ SK HU SI HR GR MT EE LV LT LI BG RO".split(' ').toSet()
    /** Quante ore prima essere in aeroporto: due se non c'è il controllo passaporti, altrimenti tre. */
    fun early(a: Airport, b: Airport): Long = if (a.cc == b.cc || a.cc in near && b.cc in near) 2 else 3

    /** Con l'avviso acceso per tutti i voli, quelli aggiunti dopo ([old]: quelli che c'erano già) lo prendono da soli. */
    fun remindNew(l: List<Ticket>, old: Set<String>, on: Boolean) = if (!on) l else l.map { if (it.kind == TicketKind.VOLO && it.id !in old) it.copy(remind = true) else it }
    fun remindAll(l: List<Ticket>, on: Boolean) = l.map { if (it.kind == TicketKind.VOLO && it.remind != on) it.copy(remind = on) else it }

    /** L'avviso di apertura. Di notte aspetta le 8, se nel frattempo il check-in non chiude. */
    fun notice(t: Ticket, all: List<Ticket>, phone: ZoneId): Notice? {
        if (!t.remind || t.barcode.isNotBlank()) return null; val p = plan(t, all) ?: return null; val z = p.open.atZone(phone); val h = z.hour
        val day = if (h >= 22) z.toLocalDate().plusDays(1) else z.toLocalDate()
        val at = if (h >= 22 || h < 8) day.atTime(LocalTime.of(8, 0)).atZone(phone).toInstant().takeIf { it < p.close.minusSeconds(3600) } ?: p.open else p.open
        val x = p.first
        return Notice(at, p.close, "checkin/${x.id}", (if (p.rule.sure) "Check-in aperto: " else "Il check-in dovrebbe essere aperto: ") + "volo ${x.number}", "${x.fromText} → ${p.legs.last().toText}, parte alle ${p.dep.hm(x.zone!!)}. Tocca per andare al sito della compagnia.", ticket = x.id)
    }
}
