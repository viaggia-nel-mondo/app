package it.viaggio.giappone.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Gli hotel letti dallo screenshot di una prenotazione, sul telefono. Ogni sito mette le date in colonna, in riga o come periodo:
 * contano le scritte "check-in" e "check-out" e ciò che sta loro vicino. Tutto va controllato prima di salvare.
 */
object StayText {
    private val into = Regex("(?i)check[- ]?in\\b|\\barrivo\\b|\\barrival\\b"); private val out = Regex("(?i)check[- ]?out\\b|\\bpartenza\\b|\\bdeparture\\b")
    private val stay = Regex("(?i)hotel|\\binn\\b|ryokan|hostel|ostello|guest ?house|resort|residence|\\bapart(?:amento|ament[io]|ments?|hotel)?\\b|appartament|suites\\b|\\bvilla\\b|lodge|minshuku|b&b|bed (?:and|&) breakfast|agriturismo|albergo|locanda|pensione|riad|pousada|palace")
    /** Ciò che fa pensare a un soggiorno anche senza le scritte di arrivo e partenza. */
    private val nights = Regex("(?i)\\b\\d{1,2}\\s*(?:nott[ei]|nights?|nuits?|noches?|n[äa]chte)\\b|soggiorno|\\byour stay\\b|struttura|alloggio|property|\\bcamer[ae]\\b|\\brooms?\\b|\\bhost\\b")
    private val sites = Regex("(?i)booking\\.com|airbnb|expedia|agoda|hotels\\.com|trip\\.com|hostelworld|vrbo|rakuten travel|jalan")
    private val room = Regex("(?i)\\b(?:camer[ae]|rooms?|letto|letti|beds?|king|queen|twin|matrimoniale|singola|doppia|tripla|superior|deluxe|standard|colazione|breakfast|fumatori|smoking)\\b")
    /** Scritte dell'app o del sito, mai il nome dell'hotel. */
    private val chrome = Regex("(?i)^(?:il tuo|la tua|le tue|i tuoi|your|my|mie|miei|dettagli|details|ottim|good news|great|congrat|ciao|gentile|dear|grazie|thank|conferma|confirm|vai|view|vedi|mostra|show|gestisci|manage|modifica|change|edit|indirizzo|address|adult|ospit|guest|check|prenotazion|reservation|booking|itinerar|mapp|map\\b|posizione|location|telefono|phone|chiama|call|struttura\\b|property\\b|contatt|contact|messagg|message|viaggi|trips?\\b|home\\b|cerca|search|salvat|saved|profilo|profile|indietro|back|condividi|share|totale|total|prezzo|price|paga|pay|cancell|annull|numero|number|codice|code|pin\\b|arrivo|arrival|partenza|departure|indicazion|direction|come arriv|regole|rules|politic|polic|servizi|includ|inclus|dal |al |from |to |tutt|all\\b|passat|past|prossim|upcoming|in programma|nott|night|soggiorno|stay\\b|vuoi|serve|need|help|aiuto|assistenza|scarica|download|aggiungi|add\\b|host\\b|ospitat|hosted|valut|review|recens|genius|sconto|offert|stato|status|completat|confermat)")
    /** "Backpackers Hostel" comincia come "back", ma è un nome; "Dettagli dell'hotel" no. */
    private val speech = Regex("(?i)prenotazion|conferm|dettagli|details|contatt|contact|\\byour\\b|\\btu[oa]\\b|booking|reservation|regole|polic|informazion|check|\\babout\\b|vedi|mostra|posizione|indirizzo|chiama|messagg|soggiorno|^\\S+$")
    private val calendar = Regex("(?i)^(?:$MONTHS)[a-zà]*\\.?(?:\\s+20\\d\\d)?$|^(?:lun|mar|mer|gio|ven|sab|dom|mon|tue|wed|thu|fri|sat|sun)[a-zì]*\\W*$")
    private fun label(s: String) = chrome.containsMatchIn(s) && !(stay.containsMatchIn(s) && !speech.containsMatchIn(s)) || calendar.matches(s)
    private val gone = Regex("(?i)(?:prenotazione|soggiorno|booking|reservation|stay)\\W{0,3}(?:è stat[ao]\\s+|has been\\s+|was\\s+)?(?:cancell|annull)|^(?:cancellata|annullata|cancell?ed)$")
    private val codeLabel = Regex("(?i)(?:numero|n[.°º]|codice|number|code|reference|ref\\.?|id)\\b.{0,24}(?:conferma|prenotazione|itinerario|confirmation|booking|reservation|itinerary)|(?:conferma|prenotazione|itinerario|confirmation|booking|reservation|itinerary)\\b.{0,24}(?:numero|n[.°º]|codice|number|code|reference|id|#)|^(?:conferma|confirmation|itinerario|itinerary|numero di riferimento)\\W*")
    private val token = Regex("(?<![\\w.-])(?=[A-Z0-9.-]*\\d)[A-Z0-9][A-Z0-9.-]{4,19}(?![\\w-])")
    private const val MONTHS = "gen|feb|mar|apr|mag|giu|lug|ago|set|ott|nov|dic|jan|may|jun|jul|aug|sep|oct|dec"
    /** "2 - 5 ott 2030": il mese è scritto una volta sola. */
    private val span = Regex("(?i)(?<![\\d/.:])(\\d{1,2})\\s*[-–—]\\s*(\\d{1,2})\\s+((?:$MONTHS)[a-z]*\\.?)(?:\\s+(20\\d\\d))?")
    private val spanEnglish = Regex("(?i)\\b((?:$MONTHS)[a-z]*\\.?)\\s+(\\d{1,2})\\s*[-–—]\\s*(\\d{1,2})(?!\\d)(?:,?\\s+(20\\d\\d))?")

    private class Stay(val at: Int, val a: LocalDate, val b: LocalDate, val from: String?, val until: String?)
    private fun ok(a: LocalDate, b: LocalDate, today: LocalDate) = b > a && ChronoUnit.DAYS.between(a, b) <= 60 && ChronoUnit.DAYS.between(today, a) in -400..700

    /** "Partenza" e "arrivo" sono anche parole dei voli: senza altro che parli di un alloggio non bastano. */
    fun looks(bits: List<Bit>): Boolean {
        val all = bits.joinToString("\n") { it.text }
        val pair = Regex("(?i)check[- ]?in\\b").containsMatchIn(all) && Regex("(?i)check[- ]?out\\b").containsMatchIn(all)
        return pair || listOf(stay, nights, sites).count { it.containsMatchIn(all) } >= 2 || stay.containsMatchIn(all) && (span.containsMatchIn(all) || spanEnglish.containsMatchIn(all))
    }

    fun read(bits: List<Bit>, today: LocalDate): List<Draft.Hotel> {
        if (bits.isEmpty() || !looks(bits)) return emptyList()
        val all = bits.joinToString("\n") { it.text }; val stays = stays(bits, today)
        val site = sites.find(all)?.value?.let { s -> listOf("Booking.com", "Airbnb", "Expedia", "Agoda", "Hotels.com", "Trip.com", "Hostelworld", "Vrbo", "Rakuten Travel", "Jalan").firstOrNull { it.equals(s, true) } }.orEmpty()
        if (stays.isEmpty()) {
            // Uno screenshot con solo nome e indirizzo completa quello con le date, oppure le date si scrivono a mano.
            val name = name(bits, 0, bits.size, today) ?: return emptyList(); val where = address(bits, 0, bits.size, today)
            if (!stay.containsMatchIn(name) && where.isEmpty()) return emptyList()
            return listOf(Draft.Hotel(name, where, "", phone(bits), null, null, notes(site, code(bits), null, null, all, today), null))
        }
        val single = stays.size == 1
        return stays.mapIndexedNotNull { n, s ->
            // Nell'elenco delle prenotazioni ogni scheda ha il nome sopra alle sue date.
            val start = if (n == 0) 0 else stays[n - 1].at + 1; val end = if (single) bits.size else stays.getOrNull(n + 1)?.at ?: bits.size
            val name = name(bits, start, s.at + 1, today) ?: name(bits, s.at, end, today) ?: if (single) "" else return@mapIndexedNotNull null
            val part = if (single) bits else bits.subList(start, s.at + 1)
            Draft.Hotel(name, address(bits, start, if (single) bits.size else s.at + 1, today), "", phone(part), s.a, s.b, notes(site, code(part), s.from, s.until, if (single) all else "", today), null)
        }.let(::join)
    }

    /** Lo stesso hotel in più screenshot è uno solo: ognuno porta ciò che manca agli altri. */
    fun join(l: List<Draft.Hotel>): List<Draft.Hotel> {
        val out = mutableListOf<Draft.Hotel>()
        fun number(h: Draft.Hotel) = Regex("n\\. ([A-Z0-9]{5,})").find(h.booking)?.groupValues?.get(1)
        for (h in l) {
            val k = out.indexOfFirst { o ->
                val dates = o.checkIn == null || h.checkIn == null || o.checkIn == h.checkIn && o.checkOut == h.checkOut
                val alike = o.name.isNotBlank() && h.name.isNotBlank() && maxOf(Match.score(o.name, h.name), Match.score(h.name, o.name)) >= .75
                dates && (alike || number(o) != null && number(o) == number(h) || (o.name.isBlank() || h.name.isBlank()) && o.checkIn != null && o.checkIn == h.checkIn)
            }
            if (k < 0) out += h else out[k] = out[k].let { o -> o.copy(name = o.name.ifBlank { h.name }, address = o.address.ifBlank { h.address }, phone = o.phone.ifBlank { h.phone }, checkIn = o.checkIn ?: h.checkIn, checkOut = o.checkOut ?: h.checkOut,
                booking = (o.booking.split(". ") + h.booking.split(". ")).filter { it.isNotBlank() }.distinct().joinToString(". ")) }
        }
        return out.sortedWith(compareBy(nullsLast()) { it.checkIn })
    }

    private fun stays(bits: List<Bit>, today: LocalDate): List<Stay> {
        val found = mutableListOf<Stay>()
        for ((i, a) in bits.withIndex()) if (into.containsMatchIn(a.text) && !out.containsMatchIn(a.text)) {
            val b = bits.drop(i + 1).take(14).firstOrNull { out.containsMatchIn(it.text) && !into.containsMatchIn(it.text) } ?: continue
            val side = b.top < a.bottom && b.left > a.left; val x = near(bits, a, if (side) b.left else Int.MAX_VALUE, if (side) Int.MAX_VALUE else b.top, 0); val y = near(bits, b, Int.MAX_VALUE, Int.MAX_VALUE, if (side) (a.left + b.left) / 2 else 0)
            val d = day(x, today); val e = d?.let { f -> day(y, f) ?: Dates.days(x, today).map { it.date }.firstOrNull { it > f } }
            if (d != null && e != null && ok(d, e, today)) {
                val h = Dates.hours(clean(x)).map { it.shown }; val k = Dates.hours(clean(y)).map { it.shown }
                found += Stay(i, d, e, h.firstOrNull { it >= "11:00" }, k.lastOrNull { it <= "14:00" })
            }
        }
        if (found.isNotEmpty()) return found.distinctBy { it.a to it.b }
        for ((i, b) in bits.withIndex()) {
            val s = b.text; if (s.length > 90 || deadline(s)) continue
            val it = span.find(s)?.groupValues; val en = spanEnglish.find(s)?.groupValues
            val (one, two) = if (it != null) "${it[1]} ${it[3]} ${it[4]}" to "${it[2]} ${it[3]} ${it[4]}" else if (en != null) "${en[1]} ${en[2]} ${en[4]}" to "${en[1]} ${en[3]} ${en[4]}" else null to null
            val l = if (one != null) listOfNotNull(day(one, today), day(two!!, today)) else Dates.days(s, today).map { it.date }.let { l -> if (l.size == 2) l else if (l.size == 1 && Regex("[-–—→>]\\s*$").containsMatchIn(s)) l + listOfNotNull(bits.getOrNull(i + 1)?.let { n -> day(n.text, l[0]) }) else emptyList() }
            // "30 dic - 2 gen" senza anno scavalca il capodanno.
            if (l.size == 2) { val e = if (l[1] < l[0] && !Regex("20\\d\\d").containsMatchIn(s)) l[1].plusYears(1) else l[1]; if (ok(l[0], e, today)) found += Stay(i, l[0], e, null, null) }
        }
        return found.distinctBy { it.a to it.b }
    }
    private val no = Regex("(?i)cancell|annull|rimbors|refund|entro|until|before|pagament|payment|addebit|charge")
    /** "Entro le 11:00" dice a che ora lasciare la camera, "entro il 5 gennaio" una scadenza: solo la seconda rende sospetta la data vicina. */
    private val byHour = Regex("(?i)\\b(?:entro|until|before|by)\\s+(?:le\\s+(?:ore\\s+)?|l'|the\\s+)?\\d{1,2}(?:[:.]\\d{2})?(?!\\d|\\s*(?:/|°|th\\b|(?:$MONTHS)))")
    private fun deadline(s: String) = no.containsMatchIn(byHour.replace(s, " "))
    private fun clean(s: String) = s.lineSequence().takeWhile { !deadline(it) }.joinToString("\n")

    /** Ciò che sta sulla riga di [a] e nella colonna sotto, fino a [right] e [low]. */
    private fun near(bits: List<Bit>, a: Bit, right: Int, low: Int, left: Int): String {
        val h = a.height.coerceAtLeast(8)
        val row = bits.filter { b -> b === a || b.left >= a.right - h && b.left < right && b.top < a.bottom && b.bottom > a.top }
        val under = bits.filter { b -> b.top >= a.bottom - h / 2 && b.top - a.bottom < h * 9 && b.top < low && b !in row && b.left < right - h / 2 && (left == 0 || b.left > left) && (right != Int.MAX_VALUE || left > 0 || b.left < a.right + h * 8) }
        return (row.sortedBy { it.left } + under.sortedBy { it.top }).joinToString("\n") { it.text }
    }
    /** Il giorno può essere spezzato su più righe: "2", "ottobre 2030". */
    private fun day(s: String, from: LocalDate): LocalDate? { val c = clean(s); return Dates.days(c, from).firstOrNull()?.date ?: Dates.days(c.replace('\n', ' '), from).firstOrNull()?.date }

    private fun name(bits: List<Bit>, start: Int, end: Int, today: LocalDate): String? {
        val l = bits.subList(start.coerceAtMost(end), end); if (l.isEmpty()) return null; val usual = bits.map { it.height }.sorted()[bits.size / 2].coerceAtLeast(1)
        fun ok(s: String) = s.length in 3..90 && s.count(Char::isLetter) >= 3 && !label(s) && ':' !in s && !sites.matches(s) && !Regex("(?i)€|\\bEUR\\b|\\bUSD\\b|https?|www\\.|@|\\?$").containsMatchIn(s) && Dates.days(s, today).isEmpty() && Dates.hours(s).isEmpty() && !Bookings.isAddress(s, today)
        val best = l.withIndex().filter { ok(it.value.text) }.map { (i, b) ->
            var p = minOf(b.height.toDouble() / usual, 2.5); val hotel = stay.containsMatchIn(b.text)
            if (hotel) p += 2.0; if (room.containsMatchIn(b.text) && !hotel) p -= 2.5; if (nights.containsMatchIn(b.text) && !hotel) p -= 1.5
            if (b.text.length > 55) p -= 1.0; if (b.text.trim().split(' ').size == 1 && !hotel) p -= .4
            i to p - i * .02
        }.maxByOrNull { it.second } ?: return null
        if (best.second < .55) return null
        // Un nome lungo va a capo con lo stesso carattere.
        val b = l[best.first]; val n = l.getOrNull(best.first + 1)?.takeIf { x -> b.height > usual * 1.25 && Math.abs(x.height - b.height) < b.height * .2 && x.top - b.bottom < b.height && Math.abs(x.left - b.left) < b.height && ok(x.text) }
        return Bookings.tidy(listOfNotNull(b.text, n?.text).joinToString(" ")).ifBlank { null }
    }

    /** L'indirizzo sta su una o più righe. */
    internal fun address(bits: List<Bit>, start: Int, end: Int, today: LocalDate): String {
        val l = bits.subList(start, end).map { it.text.replace(Regex("(?i)^(?:indirizzo|address|dove|luogo)\\s*[:.]?\\s+"), "") }
        for (n in 1..3) for (i in 0..l.size - n) {
            val p = l.subList(i, i + n); if (n > 1 && p.any { Dates.days(it, today).isNotEmpty() || Dates.hours(it).isNotEmpty() || into.containsMatchIn(it) || out.containsMatchIn(it) || codeLabel.containsMatchIn(it) || it.length < 3 }) continue
            val s = p.joinToString(" ") { it.trim() }; if (!Bookings.isAddress(s, today)) continue
            val before = l.getOrNull(i - 1)?.takeIf { it.trim().endsWith(',') && it.length < 80 }; val after = l.getOrNull(i + n)?.takeIf { s.endsWith(',') && it.length < 80 }
            return listOfNotNull(before, s, after).joinToString(" ").trim(' ', ',').take(200)
        }
        return ""
    }

    internal fun code(bits: List<Bit>): String {
        fun good(s: String) = s.replace(".", "").replace("-", "").let { t -> t.takeIf { it.length in 5..16 && it.any(Char::isDigit) && !Regex("20\\d{6}").matches(it) } }
        for ((i, b) in bits.withIndex()) {
            if (b.text.length > 90 || !codeLabel.containsMatchIn(b.text) || Regex("(?i)\\bpin\\b|telefon|phone").containsMatchIn(b.text)) continue
            token.findAll(b.text.uppercase()).mapNotNull { good(it.value) }.firstOrNull()?.let { return it }
            val h = b.height.coerceAtLeast(8)
            bits.drop(i + 1).take(8).filter { n -> n.top < b.bottom && n.left > b.left || n.left < b.right && b.left < n.right && n.top - b.bottom < h * 3 }.firstNotNullOfOrNull { n -> token.matchEntire(n.text.trim())?.let { good(it.value) } }?.let { return it }
        }
        return ""
    }
    private fun phone(bits: List<Bit>): String = bits.firstNotNullOfOrNull { b -> (Regex("(?i)(?:tel|phone|chiama|call)[^+(\\d]{0,20}((?:\\+|00)?[\\d(][\\d ()-]{7,17}\\d)").find(b.text) ?: Regex("^(\\+[\\d][\\d ()-]{7,17}\\d)$").find(b.text.trim()))?.groupValues?.get(1) }.orEmpty().replace(Regex("\\s+"), " ")

    private fun notes(site: String, code: String, from: String?, until: String?, all: String, today: LocalDate): String {
        val free = all.lineSequence().firstNotNullOfOrNull { s -> if (!Regex("(?i)cancellazione gratuita|annullamento gratuito|free cancell?ation").containsMatchIn(s)) null else Dates.days(s, today).firstOrNull()?.date?.let { "Cancellazione gratuita fino al ${it.dayOfMonth}/${it.monthValue}/${it.year}" } }
        val dead = if (all.lineSequence().any { gone.containsMatchIn(it.trim()) }) "Attenzione, sembra cancellata" else null
        return listOfNotNull(dead, listOf(site, if (code.isEmpty()) "" else "n. $code").filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { null }, from?.let { "check-in dalle $it" }, until?.let { "check-out entro le $it" }, free).joinToString(". ").take(300)
    }
}

/** Teatri, parchi, musei, stadi: il nome è la scritta più grande, il luogo quella che lo dice. */
object EventText {
    private val venue = Regex("(?i)\\b(?:teatro|theat(?:re|er)|muse[oiu]m?|parco|park|garden|giardin[io]|arena|stadio|stadium|auditorium|palazzo|palais|galleria|gallery|castello|castle|cinema|acquario|aquarium|zoo|opera|basilica|cattedrale|cathedral|torre|tower|centro congressi|fiera|hall|disneyland|disneysea|studios?|gardaland|mirabilandia|terme|onsen|planetario)\\b")
    private val chrome = Regex("(?i)^(?:il tuo|la tua|i tuoi|le tue|your|my\\b|dettagli|details|grazie|thank|conferma|confirm|vai\\b|view|vedi|mostra|show\\b|gestisci|e-?ticket|bigliett|tickets?\\b|ingress[oi]\\b|admission|entrance|entry|adult|bambin|child|ridott|reduced|intero|intera|full price|prezzo|price|totale|total|data\\b|date\\b|ora\\b|orario|time\\b|luogo|venue|posto|seat|fila|row\\b|settore|sector|ordine|order|prenotazion|booking|reservation|codice|code|numero|number|nome|name|intestat|acquist|purchas|valid|scansion|scan|aggiungi|add\\b|condividi|share|indietro|back\\b|home\\b|qr|non piegare|stampa|print|scarica|download|apertura|doors|gate\\b|cancello|ospit|guest|person|qt[aày]|quantit|inizio|start|dal\\b|from\\b|wallet)")
    private val sector = Regex("(?i)\\b(settore|sector|platea|galleria|palco|tribuna|balconata|loggione|parterre|stalls|circle|balcony|block|curva|anello)\\b\\s*[:.]?\\s*([A-Z0-9][\\wÀ-ÿ]{0,14})?")
    private val row = Regex("(?i)\\b(?:fila|row|rang|reihe)\\s*[:.]?\\s*([A-Z]{1,2}|\\d{1,3})\\b"); private val seat = Regex("(?i)\\b(?:post[oi]|seats?|sitz|place|poltron[ae])\\s*[:.]?\\s*((?:[A-Z]?\\d{1,3})(?:\\s?[,/-]\\s?[A-Z]?\\d{1,3})*)\\b")
    private val people = Regex("(?i)\\b(\\d{1,2})\\s*(?:x\\s*)?(?:adult[io]?|adults|person[ae]|people|bigliett[io]|tickets?|ingress[io]|ospiti|guests)\\b")
    private val begins = Regex("(?i)\\b(?:inizio|ore|alle|orario|start(?:s|ing)?|begins?|time|ingresso|entry|slot|fascia)\\b"); private val opens = Regex("(?i)apertura|doors|porte|open|chiusura|close")
    private val bought = Regex("(?i)acquist|emess|issued|purchas|pagat|paid|stampat|printed|ordine del|order date|scad|rimbors")

    fun read(bits: List<Bit>, today: LocalDate, base: Ticket): Ticket? {
        val good = bits.filterNot { bought.containsMatchIn(it.text) }; val all = bits.joinToString("\n") { it.text }
        val place = good.filter { it.text.length in 4..80 && venue.containsMatchIn(it.text) && !chrome.containsMatchIn(it.text) && !Regex("(?i)^galleria\\s+\\w{1,3}$").matches(it.text) }
        // Senza una data, un codice o una parola da biglietto può essere qualunque foto.
        val said = Regex("(?i)bigliett|ticket|ingress[oi]|admission|entrance|booking|prenotaz|settore|platea|\\bfila\\b|\\brow\\b").containsMatchIn(all)
        if (base.date == null && base.code.isEmpty() && !(said && place.isNotEmpty())) return null
        val usual = bits.map { it.height }.sorted()[bits.size / 2].coerceAtLeast(1)
        fun ok(s: String) = s.length in 4..80 && s.count(Char::isLetter) >= 3 && !chrome.containsMatchIn(s) && ':' !in s && !Regex("€|\\bEUR\\b|https?|www\\.|@").containsMatchIn(s) && Dates.days(s, today).isEmpty() && Dates.hours(s).isEmpty() && !Bookings.isAddress(s, today) && row.find(s) == null && seat.find(s) == null
        val name = good.withIndex().filter { ok(it.value.text) && (sector.find(it.value.text) == null || it.value in place) }.maxByOrNull { (i, b) -> minOf(b.height.toDouble() / usual, 3.0) + (if (b in place) .3 else 0.0) - i * .04 }?.value
        val where = place.firstOrNull { it !== name }?.text.orEmpty(); val address = StayText.address(bits, 0, bits.size, today)
        val hours = good.withIndex().flatMap { (i, b) -> Dates.hours(b.text).map { h -> Triple(h.time, b.text, good.getOrNull(i - 1)?.text.orEmpty()) } }
        val at = hours.firstOrNull { (_, s, p) -> begins.containsMatchIn(s) && !opens.containsMatchIn(s) || begins.containsMatchIn(p) && !opens.containsMatchIn(p) && p.length < 25 } ?: hours.firstOrNull { (_, s, p) -> !opens.containsMatchIn(s) && !opens.containsMatchIn(p) } ?: hours.firstOrNull()
        val s = sector.findAll(all).firstOrNull { it.groupValues[2].isNotEmpty() || !it.groupValues[1].equals("settore", true) && !it.groupValues[1].equals("sector", true) }
        val zone = s?.let { m -> val w = m.groupValues[1].replaceFirstChar(Char::uppercase); if (m.groupValues[2].isEmpty() || Regex("(?i)fila|row|posto|seat").matches(m.groupValues[2])) w else "$w ${m.groupValues[2]}" }
        fun below(label: String, value: Regex) = bits.firstOrNull { Regex("(?i)(?:$label)\\W*").matches(it.text) }?.let { a -> bits.filter { b -> b.top >= a.bottom - a.height / 2 && b.top - a.bottom < a.height * 3 && b.left < a.right && a.left < b.right }.minByOrNull { it.top }?.text?.trim()?.takeIf(value::matches) }
        val line = row.find(all)?.groupValues?.get(1) ?: below("fila|row", Regex("[A-Z]{1,2}|\\d{1,3}")); val chair = seat.find(all)?.groupValues?.get(1) ?: below("post[oi]|seats?", Regex("[A-Z]?\\d{1,3}"))
        val n = people.findAll(all).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull()
        return base.copy(kind = TicketKind.EVENTO, name = name?.text?.trim().orEmpty().ifEmpty { where }, from = where, time = at?.first, coach = "", seat = listOfNotNull(zone, line?.let { "fila $it" }, chair?.let { "posto $it" }).joinToString(", "),
            code = base.code.ifEmpty { StayText.code(bits) }, note = listOfNotNull(address.ifEmpty { null }, n?.takeIf { it > 1 }?.let { "$it persone" }).joinToString(". "))
    }
}
