package it.viaggio.giappone.core

import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** [lead]: quanti minuti prima avvisare. */
enum class TicketKind(val label: String, val emoji: String, val lead: Long) { VOLO("Volo", "✈️", 180), TRENO("Treno", "🚆", 45), EVENTO("Ingresso", "🎟️", 60), ALTRO("Altro", "🎫", 60) }
enum class Way(val label: String) { ANDATA("Andata"), RITORNO("Ritorno"), INTERNO("Durante il viaggio") }

/**
 * Un biglietto. Gli orari sono quelli scritti sul biglietto, quindi del posto di partenza e di quello di arrivo.
 * [barcode] è il contenuto del codice, [files] i nomi delle immagini o del file originale salvati sul telefono.
 */
data class Ticket(
    val id: String, val kind: TicketKind = TicketKind.ALTRO, val way: Way = Way.INTERNO, val name: String = "",
    val from: String = "", val to: String = "", val fromCode: String = "", val toCode: String = "",
    val date: LocalDate? = null, val time: LocalTime? = null, val arrDate: LocalDate? = null, val arrTime: LocalTime? = null,
    val number: String = "", val code: String = "", val coach: String = "", val seat: String = "", val holder: String = "", val note: String = "",
    val barcode: String = "", val format: String = "", val files: List<String> = emptyList(), val tz: String = "",
    /** [hand]: la direzione l'ha scelta l'utente e non va più ricalcolata. */
    val hand: Boolean = false,
    /** Avvisare quando apre il check-in. */
    val remind: Boolean = false,
    /** Altri biglietti che sembravano doppioni di questo, ma l'utente li vuole tenere. */
    val apart: Set<String> = emptySet(),
    /** Solo mentre lo si controlla: i campi di cui la lettura non è sicura ("da", "a", "giorno", "ora"). Non si salva. */
    val doubt: Set<String> = emptySet(),
    /** Occupa tutta la giornata: nullo finché decide l'app dal nome. */
    val whole: Boolean? = null,
) {
    val start: Airport? get() = Airport.of(fromCode)
    val end: Airport? get() = Airport.of(toCode)
    private fun zone(s: String): ZoneId? = try { if (s.isBlank()) null else ZoneId.of(s) } catch (_: DateTimeException) { null }
    val zone: ZoneId? get() = start?.zone ?: zone(tz)
    val arrZone: ZoneId? get() = end?.zone ?: zone(tz)
    val fromText get() = start?.city ?: from.ifBlank { fromCode }
    val toText get() = end?.city ?: to.ifBlank { toCode }
    val route get() = listOf(fromText, toText).filter { it.isNotBlank() }.joinToString(" → ")
    val title get() = when (kind) {
        TicketKind.VOLO -> listOf("Volo", number, route).filter { it.isNotBlank() }.joinToString(" ")
        TicketKind.TRENO -> listOf(number.ifBlank { "Treno" }, route).filter { it.isNotBlank() }.joinToString(" ")
        else -> name.ifBlank { route.ifBlank { kind.label } }
    }
    val brief get() = listOfNotNull(coach.takeIf { it.isNotBlank() }?.let { "Carrozza $it" }, seat.takeIf { it.isNotBlank() }?.let { if (kind == TicketKind.EVENTO && !it[0].isDigit()) it else "posto $it" }, code.takeIf { it.isNotBlank() }?.let { "codice $it" }).joinToString(", ").replaceFirstChar { it.uppercase() }
    val wishId get() = (if (kind == TicketKind.EVENTO) ENTRY else "volo/") + id
    /** La voce che questo biglietto ha nella sua giornata. In due con lo stesso spettacolo ce n'è una sola. */
    fun booked(l: List<Wish>): Wish? = l.firstOrNull { it.id == wishId } ?: if (kind != TicketKind.EVENTO) null else l.firstOrNull { it.id.startsWith(ENTRY) && it.date == date && it.time == time && it.name.equals(title, true) }
    fun over(now: LocalDate) = (arrDate ?: date)?.let { it < now } == true

    /** Il momento del volo che conta per le giornate: l'atterraggio dell'andata, il decollo degli altri. */
    private fun wish(): Wish? {
        if (kind != TicketKind.VOLO) return null
        val ref = listOf(number, code).filter { it.isNotBlank() }.joinToString(", ")
        if (way == Way.INTERNO) {
            val a = start ?: return null; val at = date?.atTime(time ?: return null)?.minusHours(2) ?: return null
            return Wish(wishId, "Volo da $fromText a $toText", Place("wish/$wishId", a.name, a.local, Cat.SERVIZI, a.pos), WishKind.PRENOTAZIONE, at.toLocalDate(), at.toLocalTime(), 120, "Volo alle $time: in aeroporto 2 ore prima." + if (ref.isEmpty()) "" else " $ref")
        }
        val out = way == Way.ANDATA; val air = (if (out) end else start) ?: return null
        val d = (if (out) arrDate ?: date else date) ?: return null
        val i = Draft.Item(if (out) WishKind.ARRIVO else WishKind.PARTENZA, air.name, air.local, "", air.city, Cat.SERVIZI, d, if (out) arrTime else time, null, ref, "", air.pos)
        return Draft.wish(i, Place("wish/$wishId", air.name, air.local, Cat.SERVIZI, air.pos), wishId)
    }

    /** Un ingresso entra nella sua giornata come prenotazione. Ciò che occupa tutto il giorno, come un parco a tema, segue le regole di [Whole]. */
    private fun entry(): Wish? = if (kind != TicketKind.EVENTO || date == null || Whole.of(this) || name.isBlank() && from.isBlank()) null
        else Wish(wishId, title, null, WishKind.PRENOTAZIONE, date, time, if (whole == false) Whole.SHORT else if (evening) SHOW_MIN else null, listOf(from.takeIf { it != title }.orEmpty(), brief).filter { it.isNotBlank() }.joinToString(". "))
    /** Uno spettacolo o una partita: dura una serata, e il posto da cercare è il teatro, non il titolo. */
    val evening get() = show.containsMatchIn("$name $from")

    /** Che cosa succede alla giornata dopo questo volo. Se manca l'ora di arrivo la si stima dalla distanza. */
    fun hop(): Hop? {
        if (kind != TicketKind.VOLO || way == Way.ANDATA) return null
        if (way == Way.RITORNO) return Hop()
        val a = start ?: return null; val b = end ?: return null; val d = date ?: return null; val t = time ?: return null; val go = d.atTime(t).atZone(a.zone).toInstant()
        val told = arrTime?.let { (arrDate ?: arrival(a, b, d, t, it)).atTime(it).atZone(b.zone).toInstant() }?.takeIf { it > go && ChronoUnit.HOURS.between(go, it) < 24 }
        val land = told ?: go.plus((Geo.km(a.pos, b.pos) / 13 + 35).toLong(), ChronoUnit.MINUTES)
        return if (a.zone.rules.getOffset(land) != b.zone.rules.getOffset(land)) Hop() else Hop(b.pos, b.name, land)
    }

    /** Lo stesso biglietto letto due volte, per esempio dalla mail e dalla carta d'imbarco. */
    fun same(o: Ticket): Boolean = reread(o) || kind == o.kind && date != null && date == o.date && person(o) && if (kind == TicketKind.VOLO) fromCode == o.fromCode && toCode == o.toCode && fromCode.isNotBlank() && (number.isBlank() || o.number.isBlank() || number == o.number)
    else (barcode.isNotBlank() && barcode == o.barcode) || chair(o) && (if (kind == TicketKind.TRENO) line.isNotEmpty() && line == o.line && (code.isBlank() || o.code.isBlank() || code == o.code) else kind == TicketKind.EVENTO && (time == null || o.time == null || time == o.time) && (code.isNotBlank() && code == o.code || name.isNotBlank() && Match.score(name, o.name) >= .8 && (code.isBlank() || o.code.isBlank())))
    /** Lo stesso treno letto di nuovo ma con un altro giorno: una delle due letture era sbagliata, il biglietto è uno. Si riconosce dal codice; senza codice, dal numero di prenotazione insieme a carrozza e posto, o dal posto salvato prima della 3.0.2, quando negli Shinkansen la lettera si perdeva. */
    private fun reread(o: Ticket) = kind == TicketKind.TRENO && kind == o.kind && line.isNotEmpty() && line == o.line && (chair(o) || bench == o.bench) && if (barcode.isNotBlank() && o.barcode.isNotBlank()) barcode == o.barcode
        else code.isNotBlank() && code.equals(o.code, true) && coach.isNotBlank() && coach == o.coach && seat.isNotBlank() && o.seat.isNotBlank() && chair(o) || Shinkansen.named(number) && Shinkansen.named(o.number) && coach.isNotBlank() && coach == o.coach && bench.isNotEmpty() && bench == o.bench && seat.none(Char::isLetter) && o.seat.any(Char::isLetter) && (code.isBlank() || o.code.isBlank() || code == o.code)
    private val bench get() = Regex("\\d{1,3}").find(seat)?.value.orEmpty()
    /** Il numero del treno senza il nome: "FR 9617" e "Frecciarossa 9617" sono la stessa corsa. */
    private val line get() = Regex("\\d{1,5}").find(number)?.value.orEmpty()
    internal fun chair(o: Ticket) = seat.isBlank() || o.seat.isBlank() || seat.filter(Char::isLetterOrDigit).equals(o.seat.filter(Char::isLetterOrDigit), true) && (coach.isBlank() || o.coach.isBlank() || coach == o.coach)

    val pass get() = barcode.isNotBlank() || files.any(file::matches)
    /** Perché il codice di [o] sembra di un altro biglietto; nullo se va d'accordo con questo. */
    fun against(o: Ticket): String? = when {
        date != null && o.date != null && date != o.date -> "è di un altro giorno, ${o.date.dayOfMonth}/${o.date.monthValue}"
        kind == TicketKind.VOLO && o.kind == TicketKind.VOLO && fromCode.isNotBlank() && o.fromCode.isNotBlank() && (fromCode != o.fromCode || toCode.isNotBlank() && o.toCode.isNotBlank() && toCode != o.toCode) -> "è per ${o.fromText} → ${o.toText}"
        (kind == TicketKind.VOLO) == (o.kind == TicketKind.VOLO) && line.isNotEmpty() && o.line.isNotEmpty() && line.trimStart('0') != o.line.trimStart('0') -> "è per ${o.number}"
        holder.isNotBlank() && o.holder.isNotBlank() && !copy(barcode = "").person(o) -> "è intestato a ${o.holder}"
        else -> null
    }
    /** Il codice letto da [o] messo su questo biglietto: ciò che c'è già non cambia, ciò che manca si completa. */
    fun coded(o: Ticket) = copy(barcode = o.barcode, format = o.format, files = (files.filter { !file.matches(it) } + o.files.filter(file::matches)).distinct(), time = time ?: o.time, arrTime = arrTime ?: o.arrTime, arrDate = arrDate ?: o.arrDate.takeIf { arrTime == null },
        coach = coach.ifBlank { o.coach.takeIf { kind == o.kind }.orEmpty() }, seat = seat.ifBlank { o.seat }, code = code.ifBlank { o.code }, holder = holder.ifBlank { o.holder })

    /** In due sullo stesso volo si hanno due carte d'imbarco: nomi o codici diversi non si sovrappongono. */
    fun person(o: Ticket): Boolean {
        fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}]+")).filter { it.length > 2 }.toSet()
        val a = words(holder); val b = words(o.holder)
        return if (a.isNotEmpty() && b.isNotEmpty()) a.containsAll(b) || b.containsAll(a) else barcode.isBlank() || o.barcode.isBlank() || barcode == o.barcode
    }
    /** La stessa corsa, anche se di un'altra persona. */
    fun ride(o: Ticket) = kind == o.kind && date == o.date && time == o.time && number == o.number && fromText.equals(o.fromText, true) && toText.equals(o.toText, true) && (kind == TicketKind.VOLO || kind == TicketKind.TRENO)

    /** I dati nuovi vincono, quelli che mancano restano. */
    fun merge(old: Ticket) = copy(
        id = old.id, way = if (old.hand && !hand || way == Way.INTERNO) old.way else way, hand = hand || old.hand, remind = remind || old.remind, apart = apart + old.apart, name = name.ifBlank { old.name }, from = from.ifBlank { old.from }, to = to.ifBlank { old.to }, time = time ?: old.time, arrDate = arrDate ?: old.arrDate.takeIf { date == null || date == old.date }, arrTime = arrTime ?: old.arrTime,
        number = number.ifBlank { old.number }, code = code.ifBlank { old.code }, coach = coach.ifBlank { old.coach }, seat = seat.ifBlank { old.seat }, holder = holder.ifBlank { old.holder }, note = note.ifBlank { old.note },
        barcode = barcode.ifBlank { old.barcode }, format = if (barcode.isBlank()) old.format else format, files = files.ifEmpty { old.files }, tz = tz.ifBlank { old.tz }, whole = whole ?: old.whole,
    )

    /** Salvandolo, [old] cambia in qualcosa che si vede. */
    fun renews(old: Ticket): Boolean { val n = merge(old); return listOf(n.date, n.time, n.arrTime, n.fromText, n.toText, n.coach, n.seat, n.code) != listOf(old.date, old.time, old.arrTime, old.fromText, old.toText, old.coach, old.seat, old.code) }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("k", kind.name).put("w", way.name).put("n", name).put("f", from).put("t", to).put("fc", fromCode).put("tc", toCode)
        .putOpt("d", date?.toString()).putOpt("h", time?.toString()).putOpt("ad", arrDate?.toString()).putOpt("ah", arrTime?.toString())
        .put("nr", number).put("c", code).put("co", coach).put("s", seat).put("ho", holder).put("o", note).put("b", barcode).put("bf", format).put("fi", JSONArray(files.filter(file::matches))).put("tz", tz).put("m", hand).put("av", remind).put("ok", JSONArray(apart.toList())).putOpt("tg", whole)

    /** Senza le foto da cui è stato letto: servono solo mentre lo si controlla. Resta il file per Google Wallet. */
    fun bare() = if (files.all(file::matches)) this else copy(files = files.filter(file::matches))

    companion object {
        private val file = Regex("[a-z0-9-]{8,60}\\.pkpass")
        /** Fino alla 2.4 un biglietto salvato teneva anche la foto: il testo senza quelle, nullo se non c'è niente da togliere o non si legge. */
        fun dropPhotos(json: String?): String? = if (json == null || ".jpg" !in json) null else try { json(list(json)) } catch (_: org.json.JSONException) { null } catch (_: RuntimeException) { null }
        fun fromJson(o: JSONObject) = Ticket(
            o.getString("id"), TicketKind.valueOf(o.getString("k")), Way.valueOf(o.optString("w", "INTERNO")), o.optString("n"), o.optString("f"), o.optString("t"), o.optString("fc"), o.optString("tc"),
            o.str("d")?.let(LocalDate::parse), o.str("h")?.let(LocalTime::parse), o.str("ad")?.let(LocalDate::parse), o.str("ah")?.let(LocalTime::parse),
            o.optString("nr"), o.optString("c"), o.optString("co"), o.optString("s"), o.optString("ho"), o.optString("o"), o.optString("b"), o.optString("bf"),
            // Un nome di file viene riletto anche da una copia: niente percorsi.
            o.optJSONArray("fi")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { file.matches(it) } }.orEmpty(), o.optString("tz"), o.optBoolean("m"), o.optBoolean("av"), o.optJSONArray("ok")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }.orEmpty(), whole = if (o.has("tg")) o.optBoolean("tg") else null,
        )
        fun list(json: String?): List<Ticket> = json?.let { JSONArray(it).objects().map(::fromJson) }.orEmpty()
        fun json(l: List<Ticket>): String = JSONArray(l.map { it.toJson() }).toString()
        fun sort(l: List<Ticket>) = l.sortedWith(compareBy(nullsLast<LocalDate>()) { t: Ticket -> t.date }.thenBy(nullsLast()) { it.time })

        /** Con gli scali contano solo l'ultimo atterraggio dell'andata e il primo decollo del ritorno. */
        fun wishes(l: List<Ticket>): List<Wish> {
            // Un volo vale una volta sola, qualunque sia il numero di passeggeri.
            val fly = l.filter { it.kind == TicketKind.VOLO && it.date != null }.let { all -> all.filterIndexed { n, t -> all.take(n).none { it.ride(t) } } }
            return listOfNotNull(
                fly.filter { it.way == Way.ANDATA }.maxByOrNull { (it.arrDate ?: it.date!!).atTime(it.arrTime ?: it.time ?: LocalTime.MIN) }?.wish(),
                fly.filter { it.way == Way.RITORNO }.minByOrNull { it.date!!.atTime(it.time ?: LocalTime.MIN) }?.wish(),
            ) + fly.filter { it.way == Way.INTERNO }.mapNotNull { it.wish() }
        }
        const val ENTRY = "ingresso/"
        private const val SHOW_MIN = 150
        private val show = Regex("(?i)teatr|theat(re|er)|th[ée][âa]tre|\\bopera\\b|musical|concert|spettacol|ballett|ballet|cinema|\\bfilm\\b|partita|\\bmatch\\b|stadi(o|um)\\b|\\barena\\b|kabuki|\\bsumo\\b|歌舞伎|相撲|コンサート|劇場")
        /** Le voci che l'app mette da sola nelle giornate: seguono sempre il loro biglietto. */
        fun own(id: String) = id.startsWith("volo/") || id.startsWith(ENTRY)
        fun entries(l: List<Ticket>): List<Wish> = l.mapNotNull { it.entry() }.distinctBy { Triple(it.name.lowercase().trim(), it.date, it.time) }
        /** Le prenotazioni aggiornate con i biglietti: ognuno prende il posto della voce che c'era e ne tiene il luogo già trovato. */
        fun settle(wishes: List<Wish>, tickets: List<Ticket>): List<Wish> {
            val due = wishes(tickets) + entries(tickets); val ids = due.map { it.id }.toSet(); var list = wishes.filter { !own(it.id) || it.id in ids }
            for (n in due) {
                // Due spettacoli diversi lo stesso giorno hanno ognuno la sua voce: si sostituisce solo ciò che non viene da un biglietto.
                fun twin(w: Wish) = w.id !in ids && Bookings.replaces(n, w)
                val old = list.firstOrNull { it.id == n.id } ?: list.firstOrNull(::twin)
                val same = old != null && n.id.startsWith(ENTRY) && Match.score(n.name, old.name) >= .8
                val w = if (old == null) n else n.copy(note = n.note.ifBlank { old.note }, place = n.place ?: old.place?.takeIf { same }?.copy(id = "wish/${n.id}", name = n.name), minutes = n.minutes ?: old.minutes.takeIf { same }, link = old.link.takeIf { same }.orEmpty(), done = same && old.done)
                list = list.filter { it.id != n.id && !twin(it) } + w
            }
            return list
        }

        /** Le voci dei voli salvate prima della 2.8 stanno in mezzo alle piste, da dove non si trova nessun mezzo: qui il loro posto giusto, la stazione o il terminal. */
        fun docked(wishes: List<Wish>, tickets: List<Ticket>): Map<String, Place> {
            val fly = wishes(tickets).associateBy { it.id }
            return wishes.mapNotNull { w ->
                val old = w.place ?: return@mapNotNull null
                val at = fly[w.id]?.place ?: if (w.kind != WishKind.ARRIVO && w.kind != WishKind.PARTENZA || !airport.containsMatchIn(old.name)) return@mapNotNull null
                    else Airport.all.filter { it.main }.minByOrNull { Geo.km(it.pos, old.pos) }?.takeIf { Geo.km(it.pos, old.pos) < 6 }?.let { old.copy(pos = it.pos) } ?: return@mapNotNull null
                if (Geo.km(at.pos, old.pos) < .25) null else w.id to at
            }.toMap()
        }
        private val airport = Regex("(?i)\\b(?:aeroporto|airport)\\b|空港")

        /** Il giorno di atterraggio quando sul biglietto c'è solo l'ora: il primo in cui il volo dura abbastanza per la distanza. */
        fun arrival(a: Airport, b: Airport, d: LocalDate, t: LocalTime, at: LocalTime): LocalDate {
            val go = d.atTime(t).atZone(a.zone); val need = (Geo.km(a.pos, b.pos) / 1050 * 60).toLong()
            return (-1L..2L).map { d.plusDays(it) }.firstOrNull { ChronoUnit.MINUTES.between(go, it.atTime(at).atZone(b.zone)) >= need } ?: d
        }

        /** Andata, ritorno o in mezzo, dai paesi toccati: si parte da casa e a casa si torna. */
        /** [dest] sono i paesi del viaggio: servono quando si parte da un paese che non è quello di casa. */
        fun way(from: Airport?, to: Airport?, home: String, dest: Set<String> = emptySet()): Way = when {
            from == null || to == null || from.cc == to.cc -> Way.INTERNO
            from.cc == home -> Way.ANDATA; to.cc == home -> Way.RITORNO
            to.cc in dest && from.cc !in dest -> Way.ANDATA; from.cc in dest && to.cc !in dest -> Way.RITORNO
            else -> Way.INTERNO
        }
    }
}

/** Il codice delle carte d'imbarco (standard IATA "BCBP"). L'ora del volo lì dentro non c'è. */
object BoardingPass {
    fun looks(s: String) = s.length >= 58 && Regex("^M[1-9]").containsMatchIn(s) && s.substring(30, 36).all { it in 'A'..'Z' }

    fun read(s: String, today: LocalDate, home: String, id: () -> String): List<Ticket> {
        if (!looks(s)) return emptyList()
        val legs = s[1].digitToInt(); val who = s.substring(2, 22).trim().replace('/', ' ').split(' ').filter { it.isNotBlank() }.joinToString(" ") { w -> w.lowercase().replaceFirstChar { it.uppercase() } }
        val out = mutableListOf<Ticket>(); var at = 23
        repeat(legs) {
            if (at + 35 > s.length) return out
            fun f(a: Int, n: Int) = s.substring(at + a, at + a + n).trim()
            val from = f(7, 3); val to = f(10, 3); val day = f(21, 3).toIntOrNull()
            if (!Regex("[A-Z]{3}").matches(from) || !Regex("[A-Z]{3}").matches(to)) return out
            val number = f(13, 3) + f(16, 5).trimStart('0'); val seat = f(25, 4).trimStart('0')
            val a = Airport.of(from); val b = Airport.of(to)
            out += Ticket(id(), TicketKind.VOLO, Ticket.way(a, b, home), "", a?.city ?: from, b?.city ?: to, from, to, day?.let { day(it, today) }, number = number, code = f(0, 7), seat = seat, holder = who, barcode = s)
            at += 37 + (if (at + 37 <= s.length) s.substring(at + 35, at + 37).toIntOrNull(16) ?: 0 else 0)
        }
        // Più tratte sullo stesso codice sono un solo viaggio: la direzione la decidono il primo e l'ultimo aeroporto.
        if (out.size > 1) Ticket.way(out.first().start, out.last().end, home).let { w -> return out.map { it.copy(way = w) } }
        return out
    }
    /** C'è solo il giorno dell'anno: vale il più vicino a oggi, con preferenza per il futuro. */
    private fun day(n: Int, today: LocalDate): LocalDate? = (-1..1).mapNotNull { y -> try { LocalDate.ofYearDay(today.year + y, n) } catch (_: DateTimeException) { null } }.filter { ChronoUnit.DAYS.between(today, it) in -40..330 }.minByOrNull { Math.abs(ChronoUnit.DAYS.between(today, it)) }
}

/** Biglietti letti dal testo riconosciuto in uno screenshot, in un PDF o in una mail. Ogni campo si può correggere. */
object TicketText {
    /** "3-A", "3A" o "7-B, 7-C". */
    private const val CHAIRS = "\\d{1,3}(?: ?[-–]? ?[A-F])?(?: ?[,/] ?\\d{1,3}(?: ?[-–]? ?[A-F])?)*"
    private val train = Regex("(?i)\\b(Frecciarossa(?: 1000)?|Frecciargento|Frecciabianca|Intercity Notte|Intercity|Regionale Veloce|Regionale|Italo(?: treno)?|EuroCity|EuroNight|Nightjet|Eurostar|TGV(?: INOUI| Lyria)?|OUIGO|Intercités|TER|ICE|AVLO|AVE|Alvia|IRYO|Railjet|Thalys|Shinkansen|${Shinkansen.TRAINS}|Amtrak|KTX|Treno|Train|Zug|Tren)\\s*(?:n(?:r|o|um(?:ero)?)?[.°º]?\\s*)?(\\d{1,5})\\b(?!\\s?[:/]\\s?\\d)")
    private val short = Regex("\\b(FR|FA|FB|ICN|IC|RV|REG|EC|EN|NJ|RJX?|TGV|ICE|AVE)\\s?(\\d{2,5})\\b")
    private val names = mapOf("FR" to "Frecciarossa", "FA" to "Frecciargento", "FB" to "Frecciabianca", "ICN" to "Intercity Notte", "IC" to "Intercity", "RV" to "Regionale Veloce", "REG" to "Regionale", "EC" to "EuroCity", "EN" to "EuroNight", "NJ" to "Nightjet", "RJ" to "Railjet", "RJX" to "Railjet")
    private val rail = Regex("(?i)trenitalia|italotreno|italo\\b|trenord|eurostar|sncf|renfe|deutsche bahn|\\bDB\\b|öbb|\\bsbb\\b|binario|carrozza|coach|wagen|voiture|railway|\\bJR\\b|stazione|treno|\\btrain\\b|amtrak")
    private val coach = Regex("(?i)\\b(?:carrozza|carr\\.?|coach|car(?: no\\.?| number)?|wagen|voiture|coche|vagone)\\s*[:.]?\\s*(\\d{1,3}|[A-Z])\\b")
    private val seat = Regex("(?i)\\b(?:post[oi]|seats?(?: no\\.?| number)?|sitzplatz|platz|place assise|place|siège|asiento|plaza)[ ]*[:.]?\\s*($CHAIRS|[A-Z]\\d{1,3})\\b")
    private val code = Regex("(?i)\\b(?:PNR|CP|codice (?:di )?(?:biglietto|prenotazione|PNR)|booking (?:ref(?:erence)?|code|number|no\\b\\.?)|reservation (?:code|number|no\\b\\.?)|confirmation (?:code|number)|riferimento|référence|localizador|buchungscode|auftragsnummer)\\s*(?:\\(PNR\\)|PNR)?\\s*[:.#]?\\s*([A-Z0-9]{5,10})\\b")
    /** Le ferrovie giapponesi numerano le prenotazioni con quattro cifre. */
    private val few = Regex("(?i)\\b(?:(?:reservation|booking) (?:code|number|no\\b\\.?)|prenotazione(?: n\\.?)?)[ :.#]*(\\d{4})\\b(?![/.:-]?\\d)")
    private val label = Regex("(?i)^(?:da|a|from|to|partenza|arrivo|departure|arrival|depart|arrive|von|nach|ab|an|salida|llegada|départ|arrivée|stazione di (?:partenza|arrivo))\\b\\s*:?\\s*")
    private val noise = Regex("(?i)carrozza|coach|posto|seat|pnr|codice|biglietto|ticket|€|eur\\b|prezzo|price|adult|passegg|passeng|classe|class|offerta|tariffa|durata|duration|cambi|treno|train\\b|frecc|italo|regionale|intercity|data|date|acquist|emess|issued|gate|imbarco|boarding|conferma|servizio|nome|name|\\bore\\b|minut|^time\\b|^orari|reservation|^(?:${Shinkansen.TRAINS})\\b")
    internal val bought = Regex("(?i)acquist|emess|issued|purchas|pagat|paid|stampat|printed|valid|scad|rimbors|entro|until")

    // Il riconoscimento a volte spezza il codice: "XY 12ZW".
    private val split = Regex("\\bPNR\\s*[:.#]?\\s*([A-Z0-9]{1,5} [A-Z0-9]{1,5})\\b")
    private val holder = Regex("(?i)\\b(?:passegger[oi]|viaggiator[ei]|passenger(?: name)?|traveller|voyageur|reisender|pasajero)\\b(?: \\d{1,2})?\\s*[:.]?\\s*(\\p{L}[\\p{L}'\\u2019. -]{3,50})")
    private val leaves = Regex("(?i)\\b(?:departure|departs?|partenza|decollo|STD|abflug|départ|salida)\\b\\D{0,25}(\\d{1,2})[:.h](\\d{2})\\b")
    private val lands = Regex("(?i)\\b(?:arrival|arrives?|arrivo|atterraggio|STA|ankunft|arrivée|llegada)\\b\\D{0,25}(\\d{1,2})[:.h](\\d{2})\\b")

    /** Partenza e arrivo scritti accanto al codice di una carta d'imbarco. L'ora dell'imbarco non è quella del volo. */
    fun times(text: String, t: Ticket): Pair<LocalTime?, LocalTime?> {
        fun word(s: String) = Regex("\\b$s\\b").containsMatchIn(text)
        val number = t.number.replace(Regex("^(..)(\\d+)$"), "$1 ?0*$2")
        if (!(word(t.fromCode) && word(t.toCode)) && (number.isEmpty() || !word(number))) return null to null
        fun hour(r: Regex) = r.find(text)?.let { m -> val h = m.groupValues[1].toInt(); val n = m.groupValues[2].toInt(); if (h < 24 && n < 60) LocalTime.of(h, n) else null }
        return hour(leaves) to hour(lands)
    }

    fun read(text: String, today: LocalDate, home: String, id: String): Ticket? = read(Bit.lines(text), today, home) { id }.firstOrNull()

    /** Più voli nella stessa immagine sono più biglietti. */
    fun read(raw: List<Bit>, today: LocalDate, home: String, id: () -> String): List<Ticket> {
        val bits = raw.map { b -> tight(b.text).let { if (it == b.text) b else Bit(it, b.left, b.top, b.right, b.bottom) } }
        val lines = bits.map { it.text }; if (lines.isEmpty()) return emptyList()
        val all = lines.joinToString("\n")
        val number = number(all, rail.containsMatchIn(all))
        val good = lines.filterNot { bought.containsMatchIn(it) }
        val days = good.flatMap { Dates.days(it, today) }.map { it.date }.filter { ChronoUnit.DAYS.between(today, it) in -60..420 }
        val hours = good.flatMap { Dates.hours(it) }.map { it.time }
        val base = Ticket(id(), date = days.firstOrNull(), code = split.find(all)?.groupValues?.get(1)?.replace(" ", "")?.takeIf { it.length == 6 } ?: code.findAll(all).map { it.groupValues[1] }.firstOrNull { it == it.uppercase() }.orEmpty(), seat = seats(all), holder = holder.find(all)?.groupValues?.get(1)?.trim().orEmpty())
        // "TER 1" è un terminal, non un treno regionale: prima si guarda se è un volo.
        fun under(label: Regex, value: Regex) = bits.filter { label.matches(it.text) }.firstNotNullOfOrNull { a -> bits.filter { b -> b.top >= a.bottom - a.height * .4 && b.top - a.bottom < a.height * 2.5 && b.left < a.right && a.left < b.right }.minByOrNull { it.top }?.text?.trim()?.takeIf(value::matches) }
        val chair = under(Regex("(?i)(?:post[oi]|seats?|sitz|siège|asiento)\\W*"), Regex("\\d{1,2} ?[A-K]")) ?: Regex("(?i)\\b(?:posto|seat|sitz|siège|asiento)\\W{0,3}(\\d{1,2} ?[A-K])\\b").find(all)?.groupValues?.get(1)
        val pnr = base.code.ifEmpty { under(Regex("(?i)(?:PNR|codice (?:di )?prenotazione|booking (?:ref(?:erence)?|code)|confirmation (?:code|number))\\W*"), Regex("[A-Z0-9]{6}")).orEmpty() }
        // Il codice sotto al QR di uno Shinkansen può cominciare con la sigla di una compagnia aerea, "AF12 0C6E": il nome del treno basta.
        val fast = Shinkansen.named(number) && !flying.containsMatchIn(all)
        if (!fast && (number == null || !rail.containsMatchIn(all))) FlightText.read(bits, today, base.copy(seat = chair?.replace(" ", "").orEmpty(), code = pnr), id).takeIf { it.isNotEmpty() }?.let { return Journey.arrange(it, home) }
        if (number == null && !rail.containsMatchIn(all)) return listOfNotNull(EventText.read(bits, today, base))
        rides(bits, today, base, id)?.let { return it }
        // In colonna "Carrozza" e "Posto" stanno una accanto all'altra, e i loro numeri sotto.
        val one = ride(good, hours, base.copy(number = number.orEmpty()), all, today)
        return listOf(one.copy(seat = under(Regex("(?i)(?:post[oi]|seats?|sitz(?:platz)?|siège|asiento)\\W*"), Regex(CHAIRS))?.let(::chairs) ?: one.seat, coach = under(Regex("(?i)(?:carrozza|coach|car(?: no\\.?)?|wagen|voiture)\\W*"), Regex("\\d{1,3}")) ?: one.coach,
            code = one.code.ifEmpty { few.find(all)?.groupValues?.get(1).orEmpty() }))
    }

    private fun ride(good: List<String>, hours: List<LocalTime>, base: Ticket, all: String, today: LocalDate): Ticket {
        val (from, to) = stations(good, today, Shinkansen.named(base.number))
        // "08:05 → 09:32" sulla stessa riga vale più di ogni altra ora della pagina.
        val span = good.firstNotNullOfOrNull { s -> Dates.hours(s).takeIf { h -> h.size == 2 && (arrow.containsMatchIn(s.substring(h[0].range.last + 1, h[1].range.first)) || clock.containsMatchIn(s)) } }
        val dep = span?.get(0)?.time ?: hours.firstOrNull(); val arr = span?.get(1)?.time ?: hours.drop(1).firstOrNull { it != dep }
        return base.copy(kind = TicketKind.TRENO, from = from, to = to, time = dep, arrTime = arr, arrDate = base.date?.let { d -> if (dep != null && arr != null && arr < dep) d.plusDays(1) else null }, coach = coach.find(all)?.groupValues?.get(1).orEmpty())
    }

    /** Il treno con il suo nome vale più di "treno" e basta. [brief]: accettare anche le sigle, come "FR 9617". */
    private fun number(s: String, brief: Boolean = true): String? = train.findAll(s).toList().let { l -> l.firstOrNull { !plain.matches(it.groupValues[1]) } ?: l.firstOrNull() }?.let { m ->
        val n = m.groupValues[1]; (if (common.matches(n)) "Treno" else if (Shinkansen.named(n)) n.lowercase().replaceFirstChar { it.uppercase() } else n.replaceFirstChar { it.uppercase() }) + " " + m.groupValues[2] } ?: short.find(s)?.takeIf { brief }?.let { m -> (names[m.groupValues[1]] ?: m.groupValues[1]) + " " + m.groupValues[2] }
    private val common = Regex("(?i)treno|train|zug|tren"); private val plain = Regex("(?i)treno|train|zug|tren|shinkansen")
    private val arrow = Regex("[→➔➜➝➡⟶⇒»>]"); private val clock = Regex("(?i)^(?:time|orario)\\b\\s*:?\\s*\\d"); private val flying = Regex("(?i)\\bflight\\b|\\bvol[oi]\\b|boarding pass|carta d.imbarco")
    /** Nelle foto i due punti restano spesso staccati: "08 : 05". */
    private val loose = Regex("(?<![\\d:.,/])([01]?\\d|2[0-3])(?: :|: | : )([0-5]\\d)(?![\\d:])(?![.,]\\d)(?!\\s?\\p{L})")
    private fun tight(s: String) = if (':' in s) loose.replace(s) { it.groupValues[1] + ":" + it.groupValues[2] } else s
    private fun chairs(s: String) = s.replace(" ", "").replace(Regex("(?<=\\d)[-–](?=\\p{L})"), "").replace(",", ", ")
    private fun seats(s: String) = seat.find(s)?.groupValues?.get(1)?.let(::chairs).orEmpty()
    /** Andata e ritorno, o un cambio: più treni scritti insieme. Il numero può stare in testa o in coda alla sua corsa: vale il taglio che dà corse complete. */
    private fun rides(bits: List<Bit>, today: LocalDate, base: Ticket, id: () -> String): List<Ticket>? {
        val l = bits.map { it.text }; val at = l.indices.mapNotNull { i -> number(l[i])?.let { i to it } }.distinctBy { it.second.filter(Char::isDigit) }; if (at.size !in 2..8) return null
        fun part(from: Int, until: Int, n: String, day: LocalDate?): Ticket {
            val good = l.subList(from, until).filterNot { bought.containsMatchIn(it) }; val all = good.joinToString("\n")
            val d = good.flatMap { Dates.days(it, today) }.map { it.date }.firstOrNull { ChronoUnit.DAYS.between(today, it) in -60..420 } ?: day
            return ride(good, good.flatMap { Dates.hours(it) }.map { it.time }, base.copy(id = id(), number = n, date = d, seat = seats(all)), all, today)
        }
        fun whole(t: List<Ticket>) = t.all { it.date != null && it.time != null && it.arrTime != null && it.from.isNotBlank() && it.to.isNotBlank() && !it.from.equals(it.to, true) }
        fun chain(cut: (Int) -> Pair<Int, Int>): List<Ticket> { var day = base.date; return at.indices.map { k -> val (a, b) = cut(k); part(a, b, at[k].second, day).also { day = it.date ?: day } } }
        // La data sopra al numero del treno dopo appartiene a quello, non al treno prima.
        val lead = at.map { (i, _) -> if (i > 0 && Dates.days(l[i - 1], today).isNotEmpty()) i - 1 else i }
        return sequenceOf({ k: Int -> lead[k] to (lead.getOrNull(k + 1) ?: l.size) }, { k: Int -> (if (k == 0) 0 else at[k - 1].first + 1) to at[k].first + 1 }).map(::chain).firstOrNull(::whole)
    }

    private val edge = charArrayOf(' ', '-', '–', '·', ',', ':', '|', '(', ')', '.', '•', '>', '→', '➔', '➜', '➝', '➡', '⟶', '⇒', '»'); private val lone = Regex("[→➔➜➝➡⟶⇒»>↓▼▶]+")
    /** Solo i giorni della settimana: Venezia e Domodossola cominciano allo stesso modo ma sono stazioni. */
    private val weekday = Regex("(?i)(?:lun(?:ed[iì])?|mar(?:ted[iì])?|mer(?:coled[iì])?|gio(?:ved[iì])?|ven(?:erd[iì])?|sab(?:ato)?|dom(?:enica)?|mon(?:day)?|tue(?:s(?:day)?)?|wed(?:nesday)?|thu(?:r?s?(?:day)?)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?)\\.?")
    /** Le stazioni stanno accanto agli orari, sotto agli orari, dopo "da" e "a" oppure divise da una freccia. */
    private fun stations(l: List<String>, today: LocalDate, japan: Boolean): Pair<String, String> {
        fun clean(s: String): String { var t = s; Dates.days(s, today).map { it.range } .plus(Dates.hours(s).map { it.range }).sortedByDescending { it.first }.forEach { r -> if (r.last < t.length) t = t.removeRange(r) }; return t.replace(label, "").trim(*edge) }
        fun ok(s: String) = s.length in 3..40 && s.count(Char::isLetter) >= 3 && s.count(Char::isDigit) <= 2 && !noise.containsMatchIn(s) && !weekday.matches(s)
        if (japan) Shinkansen.stops(l.map(::clean))?.let { return it }
        // La freccia può essere una scritta a sé, oppure restare attaccata a uno solo dei due nomi.
        val joined = l.indices.mapNotNull { i -> val s = l[i]; val a = l.getOrNull(i - 1); val b = l.getOrNull(i + 1); if (lone.matches(s)) a?.let { b?.let { "$a → $b" } } else if (b != null && arrow.containsMatchIn(s.takeLast(1))) "$s $b" else if (a != null && arrow.containsMatchIn(s.take(1))) "$a $s" else null }
        for (s in l + joined) { val p = clean(s).split(Regex("\\s*(?:→|➔|➜|➝|➡|⇒|»|->|>|⟶)\\s*|\\s+[-–]\\s+")).map { it.trim(*edge) }; if (p.size == 2 && p.all(::ok)) return p[0] to p[1] }
        val named = l.indices.filter { label.containsMatchIn(l[it]) }.mapNotNull { i -> clean(l[i]).takeIf(::ok) ?: l.getOrNull(i + 1)?.let(::clean)?.takeIf(::ok) }.distinct()
        if (named.size >= 2) return named[0] to named[1]
        // Orari da soli su una riga: la stazione può stare sempre sopra oppure sempre sotto.
        val alone = l.indices.filter { Dates.hours(l[it]).isNotEmpty() && clean(l[it]).isEmpty() }
        fun side(n: Int) = alone.mapNotNull { i -> l.getOrNull(i + n)?.takeIf { Dates.hours(it).isEmpty() }?.let(::clean)?.takeIf(::ok) }.distinct()
        if (alone.size >= 2 && side(1).size < 2) side(-1).let { if (it.size >= 2) return it[0] to it[1] }
        val timed = l.indices.filter { Dates.hours(l[it]).isNotEmpty() }.mapNotNull { i -> clean(l[i]).takeIf(::ok) ?: l.getOrNull(i + 1)?.takeIf { Dates.hours(it).isEmpty() }?.let(::clean)?.takeIf(::ok) ?: l.getOrNull(i - 1)?.takeIf { Dates.hours(it).isEmpty() }?.let(::clean)?.takeIf(::ok) }.distinct()
        return timed.getOrElse(0) { "" } to timed.getOrElse(1) { "" }
    }
}

/** Un biglietto in formato wallet (.pkpass): dentro l'archivio c'è una scheda leggibile, pass.json. */
object WalletPass {
    fun read(json: String, today: LocalDate, home: String, id: () -> String): List<Ticket> {
        val o = try { JSONObject(json) } catch (_: JSONException) { return emptyList() }
        val style = listOf("boardingPass", "eventTicket", "generic", "storeCard", "coupon").firstOrNull { o.optJSONObject(it) != null } ?: return emptyList()
        val s = o.getJSONObject(style)
        class F(val key: String, val label: String, val value: String)
        fun fields(k: String) = s.optJSONArray(k).objects().map { F(it.optString("key"), it.optString("label"), it.optString("value").replace(Regex("\\s+"), " ").trim().take(120)) }
        val main = fields("primaryFields"); val all = fields("headerFields") + main + fields("secondaryFields") + fields("auxiliaryFields") + fields("backFields")
        fun find(r: String) = Regex("(?i)$r").let { x -> all.firstOrNull { x.containsMatchIn(it.label) && it.value.length <= 40 } ?: all.firstOrNull { x.containsMatchIn(it.key) && it.value.length <= 40 } }?.value.orEmpty()
        val bar = o.optJSONArray("barcodes").objects().firstOrNull() ?: o.optJSONObject("barcode"); val code = bar?.optString("message").orEmpty().take(4000)
        val format = when (bar?.optString("format")) { "PKBarcodeFormatQR" -> "QR_CODE"; "PKBarcodeFormatPDF417" -> "PDF_417"; "PKBarcodeFormatAztec" -> "AZTEC"; "PKBarcodeFormatCode128" -> "CODE_128"; else -> "" }
        // La data è scritta con il fuso: ora e giorno restano quelli del posto.
        val at = o.str("relevantDate")?.let { try { OffsetDateTime.parse(it) } catch (_: DateTimeException) { null } }
        val said = all.firstNotNullOfOrNull { f -> Dates.days(f.value, today).firstOrNull()?.date }; val hour = Dates.hours(find("depart|partenza|orario|\\btime\\b|\\bora\\b")).firstOrNull()?.time ?: all.firstNotNullOfOrNull { f -> Dates.hours(f.value).firstOrNull()?.time }
        val org = o.optString("organizationName").take(60)
        BoardingPass.read(code, today, home, id).takeIf { it.isNotEmpty() }?.let { l -> return l.mapIndexed { i, t -> if (i == 0) t.copy(time = at?.toLocalTime()?.takeIf { at.toLocalDate() == t.date } ?: hour, format = format, note = org) else t.copy(format = format, note = org) } }
        val base = Ticket(id(), date = at?.toLocalDate() ?: said, time = at?.toLocalTime() ?: hour, code = find("pnr|booking|prenotaz|conferm|confirm|reserv|codice"), seat = find("seat|posto|platz"), coach = find("coach|carrozza|wagen|voiture"), holder = find("passeng|passegg|name|nome|holder|intestat"), barcode = code, format = format, note = org)
        if (style == "boardingPass" && main.size >= 2) {
            val air = s.optString("transitType").endsWith("Air"); val a = Airport.of(main[0].value.takeIf { it.length == 3 } ?: ""); val b = Airport.of(main[1].value.takeIf { it.length == 3 } ?: "")
            fun place(f: F) = if (f.value.length == 3 && f.label.length > 3) f.label else f.value
            return listOf(base.copy(kind = if (air) TicketKind.VOLO else TicketKind.TRENO, way = Ticket.way(a, b, home), from = place(main[0]), to = place(main[1]), fromCode = a?.code.orEmpty(), toCode = b?.code.orEmpty(), number = find("flight|volo|train|treno|zug").replace(" ", if (air) "" else " ")))
        }
        return listOf(base.copy(kind = if (style == "eventTicket") TicketKind.EVENTO else TicketKind.ALTRO, name = main.firstOrNull()?.value?.ifBlank { null } ?: o.optString("description").take(80)))
    }
}

/** La città scelta come meta: finché manca l'alloggio le giornate partono dal suo centro. */
data class City(val name: String, val pos: LatLon) {
    fun toJson(): JSONObject = JSONObject().put("n", name).put("a", pos.lat).put("o", pos.lon)
    companion object {
        fun of(o: JSONObject?): City? = o?.let { val at = LatLon(it.optDouble("a"), it.optDouble("o")); val n = it.optString("n").filter { c -> c >= ' ' }.trim().take(60); if (n.isEmpty() || at.lat !in -90.0..90.0 || at.lon !in -180.0..180.0) null else City(n, at) }
    }
}

/**
 * Un viaggio con i suoi dati. [id] è anche il prefisso delle sue voci nelle preferenze; [dest] il paese, se è stato scelto.
 * [closed]: il giorno in cui è stato messo via; da allora non è più tra quelli attivi ma resta salvato.
 */
data class Box(val id: String, val name: String = "", val dest: String = "", val closed: LocalDate? = null, val town: City? = null) {
    fun japan(all: Map<String, *>): Boolean = dest == "JP" || try { Lodging.list(all["${id}lodgings"] as? String).any { Geo.inJapan(it.pos) } } catch (_: RuntimeException) { false } catch (_: JSONException) { false }
    /** Quello che si manda agli altri dispositivi: l'identificativo cambia da telefono a telefono. */
    fun save(): JSONObject = JSONObject().put("n", name).put("d", dest).putOpt("c", closed?.toString()).putOpt("t", town?.toJson())
    fun toJson(): JSONObject = save().put("id", id)

    companion object {
        val id = Regex("(?:|it/|v[a-z0-9]{6,12}/)")
        fun fresh() = Box("v" + Sync.newUid().take(8) + "/")
        fun of(id: String, o: JSONObject) = Box(id, o.optString("n").take(60), o.optString("d").take(2), o.str("c")?.let { try { LocalDate.parse(it) } catch (_: java.time.DateTimeException) { null } }, City.of(o.optJSONObject("t")))
        /** L'elenco con almeno un viaggio attivo, e quale aprire: quello chiesto, altrimenti il primo secondo [rank], altrimenti uno nuovo e vuoto. */
        fun opened(l: List<Box>, want: String?, rank: (Box) -> LocalDate = { LocalDate.MAX }): Pair<List<Box>, Box> {
            val live = l.filter { it.closed == null }
            val b = live.firstOrNull { it.id == want } ?: live.minByOrNull(rank) ?: return fresh().let { (l + it) to it }
            return l to b
        }
        /** Compagni di viaggio, spese e assicurazione: ci sono dalla 2.7.1; i luoghi scartati dalla 2.8. */
        val extra = listOf("people", "spend", "safe", Skip.KEY)
        private val mine = setOf("trip", "lodgings", "wishes", "dayplan", "setup", "hotel", "ingressi", Pilot.KEY) + extra
        /** Fino alla 1.8 c'erano due soli contenitori: il Giappone senza prefisso e l'Italia con "it/". */
        fun list(json: String?, keys: Set<String>): List<Box> {
            val saved = try { json?.let { JSONArray(it).objects().map { o -> of(o.getString("id"), o) }.filter { b -> id.matches(b.id) } } } catch (_: JSONException) { null }
            if (!saved.isNullOrEmpty()) return saved
            val old = keys.any { it in mine && it != Pilot.KEY || it.startsWith("plan/") }; val italy = keys.any { it.startsWith("it/") && it != "it/here" }
            return listOfNotNull(Box("", dest = if (old) "JP" else ""), if (italy) Box("it/", dest = "IT") else null)
        }
        /** Le voci di un viaggio, togliendo quelle degli altri che stanno nelle stesse preferenze. "setup" dice che il primo avvio è fatto: è del telefono, e non se ne va eliminando il primo viaggio. */
        fun keys(id: String, all: Set<String>): List<String> = all.filter { it.startsWith(id) && it.substring(id.length).let { k -> k in mine && k != "setup" || k == "tickets" || k.startsWith("plan/") } }
        fun json(l: List<Box>): String = JSONArray(l.map { it.toJson() }).toString()
        /** Il nome scelto, oppure i paesi degli alloggi. */
        fun title(b: Box, beds: List<Lodging>): String {
            if (b.name.isNotBlank()) return b.name
            if (b.town != null && beds.all { Geo.km(it.pos, b.town.pos) < 60 }) return b.town.name
            val l = (beds.sortedBy { it.checkIn }.map { Land.of(it.pos).code } + listOf(b.dest)).filter { it.isNotBlank() }.distinct()
            return if (l.isEmpty()) "Il mio viaggio" else l.take(2).joinToString(" e ") { Land.name(it) } + if (l.size > 2) " e altri" else ""
        }
    }
}
