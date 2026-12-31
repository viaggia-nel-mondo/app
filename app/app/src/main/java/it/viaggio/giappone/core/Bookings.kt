package it.viaggio.giappone.core

import java.time.DateTimeException
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Riconosce le prenotazioni leggendo le mail di conferma, sul telefono e senza intelligenza artificiale.
 * Il contenuto delle mail è di chiunque le scriva: se ne ricavano solo nomi, date e codici, sempre da rivedere.
 */
object Bookings {
    private val prefectures = "Hokkaido|Aomori|Iwate|Miyagi|Akita|Yamagata|Fukushima|Ibaraki|Tochigi|Gunma|Saitama|Chiba|Tokyo|Kanagawa|Niigata|Toyama|Ishikawa|Fukui|Yamanashi|Nagano|Gifu|Shizuoka|Aichi|Mie|Shiga|Kyoto|Osaka|Hyogo|Nara|Wakayama|Tottori|Shimane|Okayama|Hiroshima|Yamaguchi|Tokushima|Kagawa|Ehime|Kochi|Fukuoka|Saga|Nagasaki|Kumamoto|Oita|Miyazaki|Kagoshima|Okinawa"
    private val land = Regex("(?i)\\b(?:Japan|Giappone|Japon|JPN?)\\b|日本|〒|\\b(?:$prefectures|Nagoya|Sapporo|Kobe|Yokohama|Kanazawa|Matsumoto|Takayama|Nikko|Hakone)\\b")
    private val postal = Regex("(?<![\\d-])\\d{3}-\\d{4}(?![\\d-])")
    private val kanjiAddress = Regex("(?:東京都|北海道|京都府|大阪府|.{2,3}県).{2,40}?\\d.*")
    /** "..., Francia", "..., Thailand": i nomi dei paesi in italiano e in inglese. */
    private val country by lazy {
        val names = java.util.Locale.getISOCountries().flatMap { c -> val l = java.util.Locale("", c); listOf(l.getDisplayCountry(java.util.Locale.ITALIAN), l.getDisplayCountry(java.util.Locale.ENGLISH)) } + listOf("UK", "USA", "U.S.A.", "United States of America", "England", "Scotland", "Inghilterra", "Scozia", "Olanda", "Holland", "The Netherlands", "Korea", "Corea", "Repubblica Ceca", "Czech Republic")
        Regex("(?i)[,.]?\\s(?:" + names.distinct().filter { it.length > 1 }.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) } + ")\\W*$")
    }
    private val street = Regex("(?i)\\b(?:via|viale|piazza|piazzale|corso|largo|vicolo|strada|rue|avenue|ave|quai|place|street|st|road|rd|lane|drive|square|boulevard|blvd|calle|carrer|plaza|plaça|paseo|passeig|avenida|av|rua|praça|platz|gasse|soi|jalan|jl|thanon)\\b|stra(?:ß|ss)e\\b|str\\.|straat\\b|gracht\\b|weg\\b")
    private val zip = Regex("\\b\\d{4,6}(?:-\\d{3,4})?\\b|\\b[A-Z]{1,2}\\d[A-Z\\d]? ?\\d[A-Z]{2}\\b")
    /** L'indirizzo del sito che scrive la mail, di solito in fondo, non è quello dell'hotel. */
    private val office = Regex("(?i)booking\\.com|expedia|agoda|airbnb|hotels\\.com|\\bB\\.V\\.|\\bInc\\b|\\bLtd\\b|\\bLLC\\b|S\\.p\\.A|S\\.r\\.l|GmbH|sede legale|registered|copyright|©|partita iva|privacy")
    internal fun isAddress(s: String, day: LocalDate) = s.length < 200 && !office.containsMatchIn(s) && s.any(Char::isDigit) && (postal.containsMatchIn(s) && land.containsMatchIn(s) || kanjiAddress.containsMatchIn(s) ||
        (',' in s && Dates.days(s, day).isEmpty() && (country.containsMatchIn(s) || street.containsMatchIn(s) && zip.containsMatchIn(s))))

    private val sites = listOf("expedia" to "Expedia", "hotels.com" to "Hotels.com", "booking.com" to "Booking.com", "agoda" to "Agoda", "airbnb" to "Airbnb", "revolut" to "Revolut", "trip.com" to "Trip.com", "rakuten" to "Rakuten Travel", "jalan" to "Jalan", "ikyu" to "Ikyu", "japanican" to "Japanican", "hostelworld" to "Hostelworld", "vrbo" to "Vrbo",
        "tabelog" to "Tabelog", "tablecheck" to "TableCheck", "opentable" to "OpenTable", "thefork" to "TheFork", "omakase" to "Omakase", "pocket-concierge" to "Pocket Concierge", "autoreserve" to "AutoReserve", "tokyodisneyresort" to "Tokyo Disney Resort",
        "klook" to "Klook", "getyourguide" to "GetYourGuide", "viator" to "Viator", "kkday" to "KKday", "civitatis" to "Civitatis", "headout" to "Headout", "tiqets" to "Tiqets", "ita-airways" to "ITA Airways", "qatarairways" to "Qatar Airways", "ana.co.jp" to "ANA", "jal.com" to "JAL", "jal.co.jp" to "JAL", "lufthansa" to "Lufthansa", "emirates" to "Emirates", "turkishairlines" to "Turkish Airlines")
    private val tables = setOf("Tabelog", "TableCheck", "OpenTable", "TheFork", "Omakase", "Pocket Concierge", "AutoReserve")
    private val tours = setOf("Klook", "GetYourGuide", "Viator", "KKday", "Civitatis", "Headout", "Tiqets")
    fun site(m: Mail): String = sites.firstOrNull { it.first in m.domain }?.second ?: m.domain.split('.').let { p -> if (p.size < 2) "" else p[p.size - 2].let { if (it.length <= 3 && p.size > 2) p[p.size - 3] else it } }.replaceFirstChar { it.uppercase() }
    private fun knownSite(from: String) = sites.any { it.first in from.substringAfterLast('@').lowercase() }

    private val about = Regex("(?i)conferm|prenot|itinerari|biglietto|ticket|voucher|\\bvolo\\b|flight|reserv|booking|confirm|soggiorno|\\bstay\\b|modific|cancell|cancelled|annull|予約")
    private val chat = Regex("(?i)^(?:re|r|i|fwd?|fw|accettato|accepted|rifiutato|declined|invito|invitation|aw)\\s*:")
    /** Da mittente e oggetto: vale la pena scaricare questa mail? */
    fun worth(from: String, subject: String) = !Regex("(?i)^(?:re|r|accettato|accepted|rifiutato|declined|aw)\\s*:").containsMatchIn(subject) && (knownSite(from) || about.containsMatchIn(subject)) &&
        !Regex("(?i)verification code|codice di verifica|one-time|\\bOTP\\b|newsletter|recensi|review your|com'è andat").containsMatchIn(subject)
    fun rank(from: String, subject: String) = (if (knownSite(from)) 2 else 0) + if (about.containsMatchIn(subject)) 1 else 0

    private class Bed(val hotel: Draft.Hotel, val mail: Mail, val codes: Set<String>)
    private class Thing(val item: Draft.Item, val mail: Mail, val codes: Set<String>)
    private class End { var air: Airport? = null; var other = ""; var date: LocalDate? = null; var time: LocalTime? = null; val empty get() = air == null && other.isEmpty(); fun at(): LocalDateTime? = date?.let { d -> time?.let { d.atTime(it) } } }
    private class Leg(var heading: LocalDate?) {
        val dep = End(); val arr = End(); var number = ""; var plus = 0; var sure = true; var mail: Mail? = null; var codes = emptySet<String>()
        fun key() = "${dep.air?.code}/${arr.air?.code}"
        fun time(): LocalDateTime? = dep.at() ?: arr.at()
    }

    private val cancelled = Regex("(?i)cancell?ed\\b|cancell?ation (?:confirm|complete|notice)|cancellata|annullat|cancellazione (?:conferm|complet|avvenut|della (?:tua )?prenot)|conferma (?:di|della) cancellazione|キャンセル(?:完了|のお知らせ)")

    /**
     * [own] è l'indirizzo dell'utente: le mail scritte da lui non sono conferme.
     * [home] è il paese da cui si parte, [dest] quelli del viaggio se si sanno: dicono quale volo è l'andata e quale il ritorno.
     */
    fun read(mails: List<Mail>, trip: Trip?, own: String = "", today: LocalDate = LocalDate.now(), home: String = "IT", dest: Set<String> = emptySet()): Draft {
        fun wanted(d: LocalDate) = if (trip != null) d in trip.start.minusDays(2)..trip.end.plusDays(2) else d >= today
        val beds = mutableListOf<Bed>(); val things = mutableListOf<Thing>(); val legs = mutableListOf<Leg>(); val problems = mutableListOf<String>()
        val gone = mutableListOf<Pair<Mail, Set<String>>>(); val unclear = mutableListOf<Pair<Mail, Set<String>>>(); val trains = mutableListOf<Triple<Ticket, Mail, Set<String>>>()
        // Una mail scritta male non deve fermare la lettura delle altre.
        for (m in mails.sortedBy { it.date }) try {
            if (own.isNotBlank() && m.from.contains(own, true)) continue
            // Nella ricerca le risposte e gli inviti contano meno delle conferme e possono confondere i nomi.
            if (mails.size > 1 && !worth(m.from, m.subject)) continue
            fun good(d: LocalDate) = d >= m.date.minusDays(1) && d <= m.date.plusDays(400)
            val codes = codes(m)
            if (cancelled.containsMatchIn(m.subject)) { gone += m to codes; continue }
            val b0 = beds.size; val t0 = things.size; val l0 = legs.size; val r0 = trains.size
            val data = structured(m)
            if (data != null) {
                if (data.second) { gone += m to codes; continue }
                data.first.forEach { x -> when (x) {
                    is Draft.Hotel -> if (x.checkIn?.let(::good) == true) beds += Bed(x, m, codes)
                    is Draft.Item -> if (x.date?.let(::good) == true) things += Thing(x, m, codes)
                    is Leg -> { x.mail = m; x.codes = codes; legs += x }
                } }
            }
            if (beds.size == b0 && things.size == t0 && legs.size == l0) {
                val f = flights(m).filter { it.time()?.toLocalDate()?.let(::good) == true }
                if (f.isNotEmpty()) f.forEach { it.mail = m; it.codes = codes; legs += it }
                else if (site(m) in tables || Regex("(?i)restaurant reservation|prenotazione (?:al|del) ristorante|tavolo").containsMatchIn(m.subject + m.text.take(600))) table(m, codes, ::good)?.let { things += Thing(it, m, codes) }
                else {
                    rides(m, today).filter { good(it.date!!) }.forEach { trains += Triple(it, m, codes) }
                    if (trains.size == r0) hotel(m, codes, ::good)?.let { beds += Bed(it, m, codes) }
                    if (beds.size == b0 && trains.size == r0) visits(m, codes, ::good).forEach { things += Thing(it, m, codes) }
                }
            }
            if (beds.size == b0 && things.size == t0 && legs.size == l0 && trains.size == r0 && !chat.containsMatchIn(m.subject) && worth(m.from, m.subject) && (trip != null || knownSite(m.from)) && Dates.days(m.subject + "\n" + m.text, m.date).any { good(it.date) && wanted(it.date) }) unclear += m to codes
        } catch (_: RuntimeException) { unclear += m to emptySet() }
        fun dead(m: Mail, codes: Set<String>, name: String) = gone.any { (g, c) -> g.date >= m.date && ((c intersect codes).isNotEmpty() || (c.isEmpty() && name.length > 5 && name in g.text)) }.also { if (it) problems += "$name: risulta cancellata, non la importo." }

        // Della stessa prenotazione vale la mail più recente; ciò che lì manca si prende dalle precedenti.
        val hotels = mutableListOf<Bed>()
        for (b in beds) {
            if (dead(b.mail, b.codes, b.hotel.name)) continue
            val k = hotels.indexOfFirst { o -> (o.codes intersect b.codes).isNotEmpty() && Match.score(o.hotel.name, b.hotel.name) >= .5 || (o.hotel.checkIn == b.hotel.checkIn && Match.score(o.hotel.name, b.hotel.name) >= .75) }
            if (k < 0) hotels += b else { val o = hotels[k].hotel; val n = b.hotel; hotels[k] = Bed(n.copy(address = n.address.ifBlank { o.address }, localAddress = n.localAddress.ifBlank { o.localAddress }, phone = n.phone.ifBlank { o.phone }, booking = if (n.booking.length >= o.booking.length) n.booking else o.booking), b.mail, b.codes + hotels[k].codes) }
        }
        val items = mutableListOf<Thing>()
        for (t in things) {
            if (dead(t.mail, t.codes, t.item.name)) continue
            val k = items.indexOfFirst { o -> Match.score(o.item.name, t.item.name) >= .8 && (o.item.date == t.item.date || (o.codes intersect t.codes).isNotEmpty()) }
            if (k < 0) items += t else { val o = items[k].item; val n = t.item; items[k] = Thing(n.copy(localName = n.localName.ifBlank { o.localName }, address = n.address.ifBlank { o.address }, time = n.time ?: o.time.takeIf { o.date == n.date }, note = if (n.note.length >= o.note.length) n.note else o.note), t.mail, t.codes + items[k].codes) }
        }
        val (flown, tickets) = journeys(legs.filter { !dead(it.mail!!, it.codes, "Volo ${it.number}".trim()) }, problems, home, dest)
        val every = (items.map { it.item } + flown).distinctBy { Triple(it.kind, it.name, it.date to it.time) }.sortedWith(compareBy({ it.date }, { it.time ?: LocalTime.MIN }))
        val all = every.filter { wanted(it.date!!) }; val (sorted, away) = hotels.map { it.hotel }.sortedBy { it.checkIn }.partition { wanted(it.checkIn!!) || wanted(it.checkOut!!) }
        // Fuori dalle date del viaggio non si importa, ma non si tace: forse sono le date a essere sbagliate.
        if (trip != null) (away.map { it.name to it.checkIn!! } + (every - all.toSet()).map { it.name to it.date!! }).filter { it.second >= today }.take(6).forEach { (n, d) -> problems += "$n, ${d.dayOfMonth}/${d.monthValue}/${d.year}: è fuori dalle date del tuo viaggio, non la importo." }
        sorted.zipWithNext { a, b -> if (b.checkIn!! < a.checkOut!!) problems += "${a.name} e ${b.name} hanno notti in comune: tieni solo quello giusto." }
        // Della stessa corsa vale la mail più recente.
        val rail = trains.filter { (t, m, c) -> !dead(m, c + t.code, t.title) }.map { it.first }.fold(emptyList<Ticket>()) { l, t -> val o = l.firstOrNull { it.same(t) }; if (o == null) l + t else l.map { if (it.id == o.id) t.merge(o) else it } }
        val used = (hotels.flatMap { it.codes } + items.flatMap { it.codes } + legs.flatMap { it.codes } + trains.flatMap { it.third } + gone.flatMap { it.second }).toSet()
        unclear.filter { (_, c) -> (c intersect used).isEmpty() }.distinctBy { it.first.subject }.takeLast(6).forEach { (m, _) -> problems += "Non ho capito la mail \"${m.subject.take(90)}\" (${site(m)}): se è una prenotazione, aggiungila a mano." }
        val start = all.firstOrNull { it.kind == WishKind.ARRIVO }?.date ?: sorted.firstOrNull()?.checkIn; val end = sorted.maxOfOrNull { it.checkOut!! }
        return Draft(if (trip == null && start != null && end != null && end > start && ChronoUnit.DAYS.between(start, end) <= 180) Trip(start, end) else null, sorted, all, problems.distinct(), tickets = (tickets + rail).filter { wanted(it.date!!) })
    }

    private val railway = Regex("(?i)trenitalia|italotreno|\\bitalo\\b|trenord|eurostar|sncf|renfe|\\bbahn\\b|öbb|oebb|\\bsbb\\b|trainline|omio|railjet|nightjet|amtrak|frecciarossa|frecciargento|frecciabianca|intercity|shinkansen")
    /** I treni comprati: diventano biglietti senza codice, che si aggiunge poi dal QR. */
    private fun rides(m: Mail, today: LocalDate): List<Ticket> {
        if (!railway.containsMatchIn(m.from + " " + m.subject + " " + m.text.take(3000))) return emptyList()
        var n = 0; val day = if (m.date < today) m.date else today
        return TicketText.read(Bit.lines(m.subject + "\n" + m.text), day, "IT") { "treno${n++}" }.filter { it.kind == TicketKind.TRENO && it.date != null && it.time != null && it.number.isNotBlank() && it.from.isNotBlank() && it.to.isNotBlank() }
            .map { t -> t.copy(id = "mail-${t.number.filter(Char::isLetterOrDigit)}-${t.date}".lowercase()) }
    }

    /** Testo di una mail condiviso da un'altra app: manca il mittente, si cerca il nome del sito. */
    fun text(text: String, trip: Trip?, today: LocalDate = LocalDate.now(), home: String = "IT", dest: Set<String> = emptySet()): Draft {
        val mail = if (Mime.looksRaw(text)) Mime.parse(text.toByteArray()) else {
            val site = sites.firstOrNull { Regex("\\b" + Regex.escape(it.second) + "\\b").containsMatchIn(text) }?.first.orEmpty()
            val clean = HtmlText.clean(text); Mail(if (site.isEmpty()) "" else "x@" + if ('.' in site) site else "$site.com", clean.lineSequence().firstOrNull().orEmpty().take(200), today, clean)
        }
        return read(listOf(mail), trip, today = today, home = home, dest = dest)
    }

    // ---------------------------------------------------------------- codici
    private val codeLabel = Regex("(?i)codice|numero|number|\\bcode\\b|\\bn[.°º]|\\bno\\.|conferma|confirmation|reservation|booking|itinerar|prenotazione|予約番号|\\bPNR\\b")
    private val codeTitle = Regex("(?i)codice|numero|number|\\bcode\\b|\\bn[.°º]|\\bno\\.|番号|itinerar")
    private val codeToken = Regex("(?<![\\w-])(?=[A-Z0-9_-]*\\d)[A-Z0-9][A-Z0-9_-]{5,19}(?![\\w-])")
    private val letters = Regex(":\\s*([A-Z0-9]{6})(?![\\w-])")
    private val grouped = Regex("(?<![\\d.])(\\d{4})\\.(\\d{3})\\.(\\d{3})(?![\\d.])")
    private fun usable(t: String) = !postal.matches(t) && !Regex("[\\d-]*-[\\d-]*").matches(t) && !Regex("20\\d{6}").matches(t)
    /** Il primo è quello da mostrare; gli altri servono a collegare fra loro le mail della stessa prenotazione. */
    private fun codes(m: Mail): Set<String> {
        val out = LinkedHashSet<String>(); val l = listOf(m.subject) + m.lines
        for ((i, x) in l.withIndex()) {
            // Booking.com scrive il numero a gruppi, 1234.567.890: vale tutto intero.
            val s = x.replace(grouped, "$1$2$3")
            if (s.length > 160 || (!codeLabel.containsMatchIn(s) && !(i == 0 && '[' in s)) || Regex("(?i)biglietto|ticket number|\\bfax\\b|\\btel\\b|telefon|partita iva|registr").containsMatchIn(s)) continue
            val found = codeToken.findAll(s).map { it.value }.filter(::usable).toList() + letters.findAll(s).map { it.groupValues[1] }
            out += found
            if (found.isEmpty() && i > 0 && s.length < 60) l.getOrNull(i + 1)?.replace(grouped, "$1$2$3")?.takeIf { usable(it) && (codeToken.matches(it) || codeTitle.containsMatchIn(s) && Regex("[A-Z0-9]{6}").matches(it) && it.any(Char::isLetter)) }?.let { out += it }
            if (out.size >= 8) break
        }
        return out
    }
    private fun ref(m: Mail, codes: Set<String>) = listOf(site(m), codes.firstOrNull().orEmpty()).filter { it.isNotBlank() }.joinToString(" ")

    // ---------------------------------------------------------------- alloggi
    private val stay = Regex("(?i)hotel|\\binn\\b|ryokan|hostel|guest ?house|resort|residence|apart|suites?|villa|lodge|minshuku|旅館|ホテル")
    private val generic = Regex("(?i)^(?:il tuo |la tua |your |dettagli|ottim|good news|great news|congrat|ciao|gentile|dear|grazie|thank|details|conferma|confirm|vai |view|gestisci|manage|indirizzo|address|adulti|adults|ospiti|guests|check|prenotazion|reservation|booking|itinerar|camera|room|mappa|map|posizione|location|telefono|phone|struttura|property|contatta)")
    private val into = Regex("(?i)check[- ]?in|\\barrivo\\b|\\barrival\\b|チェックイン"); private val outOf = Regex("(?i)check[- ]?out|\\bpartenza\\b|\\bdeparture\\b|チェックアウト")

    private fun hotel(m: Mail, codes: Set<String>, good: (LocalDate) -> Boolean): Draft.Hotel? {
        val l = m.lines
        fun pair(d: List<LocalDate>): Pair<LocalDate, LocalDate>? { val a = d.firstOrNull(good) ?: return null; val b = d.dropWhile { it != a }.firstOrNull { it > a } ?: return null; return (a to b).takeIf { ChronoUnit.DAYS.between(a, b) <= 60 && good(b) } }
        var at = -1; var dates: Pair<LocalDate, LocalDate>? = null
        for (i in l.indices) if (into.containsMatchIn(l[i])) {
            val w = l.subList(i, minOf(l.size, i + 9)); if (w.none { outOf.containsMatchIn(it) }) continue
            // "Cancellazione gratuita entro il…" non è una data del soggiorno.
            dates = pair(w.takeWhile { !Regex("(?i)cancel|annull").containsMatchIn(it) }.flatMap { Dates.days(it, m.date) }.map { it.date }); if (dates != null) { at = i; break }
        }
        if (dates == null && Regex("(?i)soggiorno|\\bstay\\b|nott[ei]|nights?\\b|hotel|宿泊").containsMatchIn(m.subject + m.text.take(3000))) for (i in l.indices) {
            val d = Dates.days(l[i], m.date); if (d.size == 2 && l[i].length < 120) { dates = pair(d.map { it.date }); if (dates != null) { at = i; break } }
        }
        val (a, b) = dates ?: return null
        val where = l.indices.filter { i -> isAddress(l[i], m.date) }.minByOrNull { Math.abs(it - at) }
        var address = where?.let { i -> l[i].let { s -> if (postal.replace(s, "").let { if (it == s) zip.replace(s, "") else it }.none(Char::isDigit) && i > 0 && l[i - 1].any(Char::isDigit) && Dates.days(l[i - 1], m.date).isEmpty()) "${l[i - 1]}, $s" else s } }.orEmpty()
        address = address.replace(Regex("(?i)^(?:indirizzo|address|住所)\\s*:?\\s*"), "")
        val name = hotelName(m, where) ?: return null
        if (address.isEmpty() && !land.containsMatchIn(name) && !stay.containsMatchIn(name) && !knownSite(m.from)) return null
        val around = l.subList(at, minOf(l.size, at + 10)).takeWhile { !Regex("(?i)cancel|annull").containsMatchIn(it) }.flatMap { Dates.hours(it) }.map { it.shown }
        val inTime = around.firstOrNull { it >= "11:00" }; val outTime = around.lastOrNull { it <= "13:00" && it != inTime }
        val until = l.firstNotNullOfOrNull { s -> if (!Regex("(?i)cancellazione gratuita|annullamento gratuito|cancellare gratuitamente|free cancell?ation|無料キャンセル").containsMatchIn(s)) null else Dates.days(s, m.date).firstOrNull()?.let { d -> "Cancellazione gratuita fino al ${d.date.dayOfMonth}/${d.date.monthValue}/${d.date.year}" + (Dates.hours(s).firstOrNull()?.let { " alle ${it.shown}" } ?: "") } }
        val fixed = if (until == null && l.any { it.length < 160 && Regex("(?i)(?:non|non è|non sono) rimborsabil[ei]|non-?refundable").containsMatchIn(it) }) "Non rimborsabile" else null
        val phone = l.firstNotNullOfOrNull { s -> Regex("(?i)(?:tel|phone|電話)[^+(\\d]{0,20}((?:\\(?\\+?[1-9]\\d{0,2}\\)?|0)[\\d ()-]{7,16}\\d)").find(s)?.groupValues?.get(1) }.orEmpty().replace(Regex("^\\(([1-9]\\d{0,2})\\)"), "+$1").replace(Regex("\\s+"), " ")
        val booking = listOfNotNull(ref(m, codes).ifEmpty { null }, inTime?.let { "check-in dalle $it" }, outTime?.let { "check-out entro le $it" }, until, fixed).joinToString(". ")
        val kanji = kanjiAddress.containsMatchIn(address)
        return Draft.Hotel(name, if (kanji) "" else address.take(200), if (kanji) address.take(200) else "", phone, a, b, booking.take(300), null)
    }

    internal fun tidy(s: String) = s.replace("\\", "").replace(Regex("\\([^)]*\\)?"), " ").replace(Regex("[^\\p{L}\\p{N}\\p{P} ]+"), " ").replace(Regex("\\s+"), " ").trim(' ', '.', ',', '-', '–', ':', '!', '"').take(120)
    private fun hotelName(m: Mail, address: Int?): String? {
        fun ok(s: String) = s.length in 3..110 && s.any(Char::isLetter) && !generic.containsMatchIn(s) && ':' !in s && Dates.days(s, m.date).isEmpty() && Dates.hours(s).isEmpty()
        val l = m.lines
        // Expedia e Hotels.com scrivono il nome subito sopra al numero di itinerario.
        for (i in 1 until l.size) if (Regex("(?i)^(?:itinerario|itinerary)\\b.*\\d{6,}|^expedia itinerary").containsMatchIn(l[i]) && ok(l[i - 1])) return tidy(l[i - 1])
        for (r in listOf("(?i)\\b(?:presso|at)\\s+(.+?)\\s+(?:è |is )?(?:confermat|confirmed)", "(?i)(?:confermat[ao]|confirmed|confirmation|conferma)\\s*(?:presso|at|for|per|:|-|–)\\s*(.+)$")) Regex(r).find(m.subject)?.groupValues?.get(1)?.let(::tidy)?.takeIf { ok(it) && codeToken.find(it) == null }?.let { return it }
        if (address == null) return null
        val above = (address - 1 downTo maxOf(0, address - 8)).map { l[it] }
        return (above.firstOrNull { ok(it) && stay.containsMatchIn(it) && it.length < 80 } ?: above.firstOrNull(::ok))?.let(::tidy)
    }

    // ---------------------------------------------------------------- voli
    private val leave = Regex("(?i)^(?:partenza|departure|departs?|departing|出発)\\b|^(?:da|from)\\s*:|\\b(?:data|ora|orario|aeroporto|terminal|date|time|airport)\\b.{0,16}\\b(?:partenza|departure)\\b|\\bdeparture (?:date|time|airport)")
    private val reach = Regex("(?i)^(?:arrivo|arrival|arrives?|arriving|到着)\\b|^(?:a|to)\\s*:|\\b(?:data|ora|orario|aeroporto|terminal|date|time|airport)\\b.{0,16}\\b(?:arrivo|arrival)\\b|\\barrival (?:date|time|airport)")
    private val flightNo = Regex("(?<![\\w-])([A-Z]{2}|[A-Z]\\d|\\d[A-Z])\\s{0,3}(\\d{2,4})(?![\\w-])"); private val airline = Regex("^((?:[\\p{L}]+ ){0,3}(?:Airways|Airlines?|Air|Lines))\\s+(\\d{2,4})\\b")
    private val foreign = Regex("\\(([A-Z]{3})\\b|^([A-Z]{3})$|\\bIATA\\b.*\\b([A-Z]{3})$")

    private fun flights(m: Mail): List<Leg> {
        if (!Regex("(?i)\\bvol[oi]\\b|flight|航空|便名").containsMatchIn(m.subject + "\n" + m.text) || m.lines.none { Airport.find(it) != null }) return emptyList()
        val out = mutableListOf<Leg>(); var leg: Leg? = null; var side = 0; var heading: LocalDate? = null; var number = ""; var label = -99
        for ((i, s) in m.lines.withIndex()) {
            if (s.length > 160) continue
            val now = if (leave.containsMatchIn(s)) 1 else if (reach.containsMatchIn(s)) 2 else 0
            if (now == 1 && (leg == null || leg.arr.time != null)) { leg = Leg(heading).also { it.number = number; number = ""; out += it } }
            if (now == 2 && leg == null) continue
            if (now != 0) { side = now; label = i } else if (i - label > 5) side = 0
            if (!Regex("(?i)airbus|boeing|embraer").containsMatchIn(s)) (flightNo.find(s)?.let { it.groupValues[1] + it.groupValues[2] } ?: airline.find(s)?.value)?.let { n -> val c = leg; if (c != null && c.arr.time != null && c.number.isEmpty()) c.number = n else if (c == null || c.arr.time != null) number = n else if (c.number.isEmpty()) c.number = n }
            val days = Dates.days(s, m.date); val hours = Dates.hours(s)
            val e = leg?.let { if (side == 1) it.dep else if (side == 2) it.arr else null }
            // Un titolo come "venerdì 19 febbraio alle 09:00" annuncia il volo dopo, non completa quello prima.
            if (e == null || (now == 0 && days.isNotEmpty() && hours.isNotEmpty() && e.time != null)) { days.firstOrNull()?.let { heading = it.date }; if (e == null) continue else continue }
            if (e.date == null) days.firstOrNull()?.let { e.date = it.date }
            if (e.time == null) hours.firstOrNull()?.let { e.time = it.time; if (side == 2) leg!!.plus = it.plus }
            if (e.empty) {
                e.air = Airport.find(s)
                if (e.air == null) e.other = foreign.find(s)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() } ?: if (now != 0 && Regex("(?i)aeroporto di|airport").containsMatchIn(s)) s.substringAfterLast("partenza ").substringAfterLast("arrivo ").take(40) else ""
            }
        }
        for (g in out) {
            if (g.dep.date == null) g.dep.date = g.heading
            val d = g.dep.date; val a = g.arr.time
            if (g.arr.date == null && d != null && a != null) {
                val from = g.dep.air; val to = g.arr.air; val t = g.dep.time
                g.arr.date = if (g.plus > 0) d.plusDays(g.plus.toLong()) else if (from != null && to != null && t != null) Ticket.arrival(from, to, d, t, a) else d.plusDays(if (t != null && a < t) 1 else 0)
                g.sure = g.plus > 0 || (g.dep.air != null && g.arr.air != null)
            }
        }
        return out.filter { (it.dep.air != null && it.dep.at() != null) || (it.arr.air != null && it.arr.at() != null) }
    }

    private fun near(a: LocalDateTime?, b: LocalDateTime?, h: Long) = a != null && b != null && Duration.between(a, b).abs().toHours() < h
    private fun hm(t: LocalDateTime?) = t?.toLocalTime()?.toString().orEmpty()

    /** Dalle tratte ai due momenti che contano: l'ultimo atterraggio dell'andata e il primo decollo del ritorno. Più i biglietti, uno per tratta. */
    private fun journeys(raw: List<Leg>, problems: MutableList<String>, home: String, dest: Set<String>): Pair<List<Draft.Item>, List<Ticket>> {
        val legs = mutableListOf<Leg>()
        for (g in raw) {
            // Un avviso di cambio orario sostituisce la stessa tratta della conferma.
            legs.removeAll { o -> o.key() == g.key() && near(o.time(), g.time(), 36) && ((o.codes intersect g.codes).isNotEmpty() || o.number == g.number) }
            legs += g
        }
        legs.removeAll { g -> !g.sure && legs.any { o -> o !== g && o.sure && o.arr.air != null && o.arr.air === g.arr.air && near(o.arr.at(), g.arr.at(), 36) } }
        legs.sortBy { it.time() }
        // Tratte con meno di un giorno di scalo sono un viaggio solo; tornare in una città già toccata ne apre un altro.
        val left = legs.toMutableList(); val chains = mutableListOf<List<Leg>>()
        while (left.isNotEmpty()) {
            val chain = mutableListOf(left.removeAt(0))
            while (true) {
                val at = chain.last().arr.at() ?: break; val air = chain.last().arr.air ?: break; val seen = chain.mapNotNull { it.dep.air?.city }
                val n = left.firstOrNull { n -> n.dep.air === air && n.arr.air?.city !in seen && n.dep.at()?.let { Duration.between(at, it).toMinutes() in 0..1440 } == true } ?: break
                left -= n; chain += n
            }
            chains += chain
        }
        fun ends(c: List<Leg>) = c.first().dep.air to c.last().arr.air
        fun way(c: List<Leg>): Way {
            val (a, b) = ends(c)
            return when {
                a == null -> if (b == null || b.cc == home) Way.INTERNO else Way.ANDATA
                b == null -> if (c.last().arr.other.isEmpty()) Way.INTERNO else Way.RITORNO
                a.cc != b.cc && a.cc == home -> Way.ANDATA
                a.cc != b.cc && b.cc == home -> Way.RITORNO
                a.cc !in dest && b.cc in dest -> Way.ANDATA
                a.cc in dest && b.cc !in dest -> Way.RITORNO
                // Vacanza nel proprio paese: due voli opposti sono andata e ritorno.
                a.cc == home && b.cc == home -> chains.indexOfFirst { o -> o !== c && ends(o).let { (x, y) -> x?.city == b.city && y?.city == a.city } }.let { k -> if (k < 0) Way.INTERNO else if (k > chains.indexOf(c)) Way.ANDATA else Way.RITORNO }
                else -> Way.INTERNO
            }
        }
        fun text(l: List<Leg>) = l.joinToString(", poi ") { g -> listOf(g.number.ifBlank { "volo" }, if (g.dep.air != null) "da ${g.dep.air!!.code} alle ${hm(g.dep.at())}" else "", if (g.arr.air != null) "a ${g.arr.air!!.code} alle ${hm(g.arr.at())}" else "").filter { it.isNotBlank() }.joinToString(" ") }
        fun item(k: WishKind, air: Airport, at: LocalDateTime, l: List<Leg>) = Draft.Item(k, air.name, air.local, "", air.area, Cat.SERVIZI, at.toLocalDate(), at.toLocalTime(), null, "${text(l)}. ${ref(l.last().mail!!, l.last().codes)}", "", air.pos)
        val out = mutableListOf<Draft.Item>(); val tickets = mutableListOf<Ticket>()
        for (c in chains) {
            val w = way(c); val (a, b) = ends(c)
            if (w == Way.ANDATA && b != null && c.last().arr.at() != null) {
                out += item(WishKind.ARRIVO, b, c.last().arr.at()!!, c)
                if (!c[0].sure) problems += "Volo ${c[0].number}: la mail non dice in che giorno atterri. Controlla la data di arrivo."
            } else if (w == Way.RITORNO && a != null && c.first().dep.at() != null) out += item(WishKind.PARTENZA, a, c.first().dep.at()!!, c)
            else if (w == Way.INTERNO) c.filter { it.dep.at() != null && it.dep.air != null && it.arr.air != null }.forEach { g ->
                val x = g.dep.air!!; val y = g.arr.air!!
                out += item(WishKind.PRENOTAZIONE, x, g.dep.at()!!, listOf(g)).copy(name = "Volo ${if (x.cc == y.cc) "interno " else ""}da ${x.area} a ${y.area}")
            }
            for (g in c) {
                val x = g.dep.air ?: continue; val y = g.arr.air ?: continue; val at = g.dep.at() ?: continue
                val code = g.codes.firstOrNull { it.length in 5..7 && it.any(Char::isLetter) } ?: g.codes.firstOrNull().orEmpty()
                tickets += Ticket("mail-${g.number.ifBlank { "volo" }}-${at.toLocalDate()}-${x.code}", TicketKind.VOLO, w, "", x.city, y.city, x.code, y.code, at.toLocalDate(), at.toLocalTime(), g.arr.date, g.arr.time, g.number, code)
            }
        }
        return out to tickets
    }
    // ---------------------------------------------------------------- ristoranti
    private fun value(l: List<String>, label: String): String? { val r = Regex("(?i)^(?:$label)\\s*(?::\\s*(.*))?$"); for (i in l.indices) { val g = r.find(l[i]) ?: continue; return g.groupValues[1].ifBlank { l.getOrNull(i + 1).orEmpty() }.takeIf { it.isNotBlank() } }; return null }

    private fun table(m: Mail, codes: Set<String>, good: (LocalDate) -> Boolean): Draft.Item? {
        val l = m.lines
        val hit = (listOf(value(l, "date and time|data e ora|date & time|来店日時|予約日時").orEmpty(), m.subject) + l).firstNotNullOfOrNull { s -> Dates.days(s, m.date).firstOrNull { good(it.date) }?.let { d -> Dates.hours(s).firstOrNull()?.let { d.date to it.time } } }
            ?: l.indices.firstNotNullOfOrNull { i -> Dates.days(l[i], m.date).firstOrNull { good(it.date) }?.let { d -> l.getOrNull(i + 1)?.let { Dates.hours(it).firstOrNull() }?.let { d.date to it.time } } } ?: return null
        val tail = Regex("\\(JST\\)\\s*(.+)$").find(m.subject)?.groupValues?.get(1)
        val name = (tail ?: value(l, "restaurant|ristorante|venue|shop|店名|店舗名") ?: Regex("(?i)\\b(?:presso|at|da)\\s+([^,|]+)").find(m.subject)?.groupValues?.get(1))?.let(::tidy)?.takeIf { it.length > 1 } ?: return null
        val local = l.firstNotNullOfOrNull { Regex("^\\[(.*[\\u3040-\\u9fff].*)]$").find(it)?.groupValues?.get(1) }.orEmpty()
        val address = l.firstNotNullOfOrNull { kanjiAddress.find(it)?.value } ?: l.firstOrNull { isAddress(it, m.date) }.orEmpty()
        val tel = l.firstNotNullOfOrNull { Regex("(?<![\\d-])0\\d{1,4}-\\d{1,4}-\\d{4}(?!\\d)").find(it)?.value }
        val guests = value(l, "number of guests|party size|guests|persone|numero di (?:persone|ospiti)|人数")?.let { Regex("\\d{1,2}").find(it)?.value }
        val price = Regex("(?:JPY|¥)\\s?([\\d,]{4,9})\\s*(?:/|per )\\s?person").find(m.text)?.groupValues?.get(1)?.replace(',', '.')
        val minutes = value(l, "seat occupancy time limit|time limit|durata")?.let { Regex("(\\d(?:\\.5)?)\\s*(?:hour|or[ae])").find(it)?.groupValues?.get(1)?.toDouble()?.times(60)?.toInt() }
        val note = listOfNotNull(ref(m, codes).ifEmpty { null }, guests?.let { "$it persone" }, tel?.let { "tel. $it" }, price?.let { "$it yen a persona" }, if (Regex("(?i)pay at the restaurant").containsMatchIn(m.text)) "si paga al ristorante" else null).joinToString(", ") + "."
        return Draft.Item(WishKind.PRENOTAZIONE, name, local.take(120), address.take(200), city(address + " " + m.text.take(4000)), Cat.CIBO, hit.first, hit.second, minutes, note, "", null)
    }

    private val cities = listOf("Tokyo" to "Tokyo|東京", "Osaka" to "Osaka|大阪", "Kyoto" to "Kyoto|京都", "Nagoya" to "Nagoya|名古屋", "Nara" to "Nara|奈良", "Hiroshima" to "Hiroshima|広島", "Kobe" to "Kobe|神戸", "Yokohama" to "Yokohama|横浜", "Sapporo" to "Sapporo|札幌", "Fukuoka" to "Fukuoka|福岡", "Kanazawa" to "Kanazawa|金沢", "Matsumoto" to "Matsumoto|松本", "Takayama" to "Takayama|高山", "Hakone" to "Hakone|箱根", "Nikko" to "Nikko|日光")
    private val everywhere by lazy { cities + (Curated.italy + Curated.world).map { it.first.substringBefore(',') }.filter { n -> cities.none { it.first == n } }.map { it to "\\b" + Regex.escape(it) + "\\b" } }
    private fun city(s: String) = everywhere.mapNotNull { (n, r) -> Regex(r).find(s)?.let { n to it.range.first } }.minByOrNull { it.second }?.first.orEmpty()

    // ---------------------------------------------------------------- biglietti e attività
    private class Spot(val find: String, val name: String, val local: String, val area: String, val cat: Cat, val minutes: Int)
    private val spots = listOf(
        Spot("Tokyo DisneySea|ディズニーシー", "Tokyo DisneySea", "東京ディズニーシー", "Tokyo", Cat.FAMIGLIA, 600), Spot("Tokyo Disneyland(?! Hotel)|東京ディズニーランド(?!ホテル)", "Tokyo Disneyland", "東京ディズニーランド", "Tokyo", Cat.FAMIGLIA, 600),
        Spot("Universal Studios Japan|ユニバーサル・スタジオ", "Universal Studios Japan", "ユニバーサル・スタジオ・ジャパン", "Osaka", Cat.FAMIGLIA, 600), Spot("Ghibli Park|ジブリパーク", "Ghibli Park", "ジブリパーク", "Nagoya", Cat.FAMIGLIA, 300),
        Spot("Ghibli Museum|三鷹の森ジブリ", "Museo Ghibli", "三鷹の森ジブリ美術館", "Tokyo", Cat.MUSEO, 150), Spot("teamLab Planets|チームラボプラネッツ", "teamLab Planets", "チームラボプラネッツ", "Tokyo", Cat.MUSEO, 120), Spot("teamLab Borderless|チームラボボーダレス", "teamLab Borderless", "チームラボボーダレス", "Tokyo", Cat.MUSEO, 150),
        Spot("Shibuya Sky|渋谷スカイ", "Shibuya Sky", "渋谷スカイ", "Tokyo", Cat.PANORAMA, 75), Spot("Tokyo Skytree|東京スカイツリー", "Tokyo Skytree", "東京スカイツリー", "Tokyo", Cat.PANORAMA, 90), Spot("Tokyo Tower|東京タワー", "Tokyo Tower", "東京タワー", "Tokyo", Cat.PANORAMA, 60),
        Spot("Umeda Sky|空中庭園", "Umeda Sky Building", "梅田スカイビル", "Osaka", Cat.PANORAMA, 60), Spot("Kaiyukan|海遊館", "Acquario Kaiyukan", "海遊館", "Osaka", Cat.FAMIGLIA, 150), Spot("Harry Potter.{0,30}Tokyo|Warner Bros.{0,20}Tokyo", "Warner Bros. Studio Tour Tokyo", "ワーナー ブラザース スタジオツアー東京", "Tokyo", Cat.FAMIGLIA, 240),
    )

    private fun visits(m: Mail, codes: Set<String>, good: (LocalDate) -> Boolean): List<Draft.Item> {
        val l = m.lines; val out = mutableListOf<Draft.Item>()
        if (codes.isEmpty() && !about.containsMatchIn(m.subject)) return out
        fun time(i: Int): LocalTime? = Dates.hours(l[i]).firstOrNull()?.time ?: l.getOrNull(i + 1)?.takeIf { Dates.days(it, m.date).isEmpty() && it.length < 60 }?.let { Dates.hours(it).firstOrNull()?.time }
        for (p in spots) for (i in l.indices) {
            if (l[i].length > 120 || !Regex(p.find, RegexOption.IGNORE_CASE).containsMatchIn(l[i])) continue
            val k = (0..4).flatMap { listOf(i - it, i + it) }.firstOrNull { j -> j in l.indices && Dates.days(l[j], m.date).any { good(it.date) } } ?: continue
            val d = Dates.days(l[k], m.date).first { good(it.date) }.date
            if (out.none { it.name == p.name && it.date == d }) out += Draft.Item(WishKind.PRENOTAZIONE, p.name, p.local, "", p.area, p.cat, d, time(k), p.minutes, ref(m, codes).let { if (it.isEmpty()) "Biglietto." else "Biglietto: $it." }, "", null)
        }
        if (out.isEmpty() && site(m) in tours) {
            val name = (value(l, "activity|attività|experience|esperienza|tour|package|product|prodotto") ?: Regex("(?i)(?:confermat[ao]|confirmed|confirmation|conferma|booking|prenotazione)\\s*(?:presso|at|for|per|di|:|-|–)\\s*(.+)$").find(m.subject)?.groupValues?.get(1))?.let(::tidy)?.takeIf { it.length > 3 }
            val i = l.indices.firstOrNull { j -> Dates.days(l[j], m.date).any { good(it.date) } }
            if (name != null && i != null) out += Draft.Item(WishKind.PRENOTAZIONE, name, "", "", city(m.text), Cat.ATTRAZIONE, Dates.days(l[i], m.date).first { good(it.date) }.date, time(i), null, ref(m, codes).let { if (it.isEmpty()) "" else "$it. " } + "Controlla giorno, ora e punto di ritrovo.", "", null)
        }
        return out
    }

    // ---------------------------------------------------------------- dati per i programmi (schema.org)
    private val script = Regex("(?is)<script[^>]*application/ld\\+json[^>]*>(.*?)</script>")
    /** Alcuni siti mettono nella mail una scheda leggibile dai programmi: è più sicura del testo. Il secondo valore dice se è cancellata. */
    private fun structured(m: Mail): Pair<List<Any>, Boolean>? {
        if ("ld+json" !in m.html) return null
        val all = script.findAll(m.html).flatMap { s ->
            val t = s.groupValues[1].trim()
            try { if (t.startsWith("[")) JSONArray(t).objects() else JSONObject(t).let { it.optJSONArray("@graph")?.objects() ?: listOf(it) } } catch (_: JSONException) { emptyList() }
        }.filter { it.optString("@type").endsWith("Reservation") }.toList()
        if (all.isEmpty()) return null
        if (all.all { "cancel" in it.optString("reservationStatus").lowercase() }) return emptyList<Any>() to true
        fun date(s: String) = try { LocalDate.parse(s.take(10)) } catch (_: DateTimeException) { null }
        fun time(s: String) = if (s.length < 16) null else try { LocalTime.parse(s.substring(11, 16)) } catch (_: DateTimeException) { null }
        fun address(o: JSONObject?): String { val a = o?.opt("address"); return HtmlText.clean(if (a is JSONObject) listOf("streetAddress", "addressLocality", "addressRegion", "postalCode", "addressCountry").mapNotNull { k -> (a.optJSONObject(k)?.optString("name") ?: a.optString(k)).takeIf { it.isNotBlank() } }.joinToString(", ") else a?.toString().orEmpty()).replace('\n', ' ').take(200) }
        fun text(o: JSONObject?, k: String) = HtmlText.clean(HtmlText.entities(o?.optString(k).orEmpty())).replace('\n', ' ').take(120)
        val out = mutableListOf<Any>()
        for (o in all) {
            val f = o.optJSONObject("reservationFor") ?: continue; val code = listOf(site(m), text(o, "reservationNumber")).filter { it.isNotBlank() }.joinToString(" ")
            when (o.optString("@type")) {
                "LodgingReservation" -> {
                    val i = o.optString("checkinTime").ifBlank { o.optString("checkinDate") }; val u = o.optString("checkoutTime").ifBlank { o.optString("checkoutDate") }; val a = address(f)
                    if (text(f, "name").isNotEmpty() && date(i) != null && date(u)?.let { it > date(i) } == true)
                        out += Draft.Hotel(text(f, "name"), a, "", text(f, "telephone").take(40), date(i), date(u), listOfNotNull(code, time(i)?.takeIf { it.hour > 0 }?.let { "check-in dalle $it" }, time(u)?.takeIf { it.hour > 0 }?.let { "check-out entro le $it" }).joinToString(". "), null)
                }
                "FlightReservation" -> Leg(null).let { g ->
                    fun end(e: End, side: String) { val p = f.optJSONObject("${side}Airport"); val c = p?.optString("iataCode").orEmpty(); e.air = Airport.of(c); e.other = if (e.air == null) c.ifBlank { text(p, "name") } else ""; val t = f.optString("${side}Time"); e.date = date(t); e.time = time(t) }
                    end(g.dep, "departure"); end(g.arr, "arrival"); g.number = text(f.optJSONObject("airline"), "iataCode") + text(f, "flightNumber").let { n -> n.removePrefix(text(f.optJSONObject("airline"), "iataCode")) }
                    if (g.dep.air != null || g.arr.air != null) out += g
                }
                "FoodEstablishmentReservation", "EventReservation" -> {
                    val food = o.optString("@type").startsWith("Food"); val s = o.optString("startTime").ifBlank { f.optString("startDate") }; val a = if (food) address(f) else address(f.optJSONObject("location"))
                    if (text(f, "name").isNotEmpty() && date(s) != null) out += Draft.Item(WishKind.PRENOTAZIONE, text(f, "name"), "", a, city(a), if (food) Cat.CIBO else Cat.ATTRAZIONE, date(s), time(s), null, "$code.", "", null)
                }
            }
        }
        return out to false
    }

    // ---------------------------------------------------------------- aggiornamenti
    private fun marks(s: String) = Regex("(?<![\\w-])(?=[A-Z0-9_-]*\\d)[A-Z0-9][A-Z0-9_-]{5,19}(?![\\w-])").findAll(s).map { it.value }.toSet()
    fun sameCode(a: String, b: String) = (marks(a) intersect marks(b)).isNotEmpty()
    /** La stessa prenotazione con giorno o ora cambiati: va sostituita, non aggiunta. */
    fun replaces(new: Wish, old: Wish): Boolean = new.kind == old.kind && new.date != null && old.date != null && when (new.kind) {
        WishKind.DESIDERIO -> false
        WishKind.ARRIVO, WishKind.PARTENZA -> Math.abs(ChronoUnit.DAYS.between(new.date, old.date)) <= 3
        WishKind.PRENOTAZIONE -> Match.score(new.name, old.name) >= .8 && (new.date == old.date || sameCode(new.note, old.note))
    }
}

/** Indirizzi in caratteri latini: il numero civico si riconosce, il quartiere si ricava dal codice postale. */
object Romaji {
    fun zip(a: String): String? = Regex("(?<![\\d-])(\\d{3})-?(\\d{4})(?![\\d-])").find(a)?.let { it.groupValues[1] + it.groupValues[2] }
    fun block(a: String): String? {
        // A Sapporo i numeri fanno parte del nome delle vie: meglio non indovinare.
        if (Regex("(?i)\\d+-?\\s?jo\\b").containsMatchIn(a)) return null
        val s = a.replace(Regex("(?<![\\d-])\\d{3}-?\\d{4}(?![\\d-])"), " ").replace(Regex("(?i)\\b(?:B?\\d+F|\\d+(?:st|nd|rd|th)?\\s*floor|room\\s*\\d+)\\b"), " ").replace(Regex("(?i)(\\d+)(?:st|nd|rd|th)?[- ]?ch[oō]u?me[-, ]*"), "$1-")
        return Regex("(?<![\\p{L}\\d])\\d{1,5}(?:-\\d{1,4}){0,3}").find(s)?.value
    }
}
