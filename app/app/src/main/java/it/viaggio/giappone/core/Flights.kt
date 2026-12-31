package it.viaggio.giappone.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** Un pezzo di testo riconosciuto in un'immagine, con il suo posto. */
class Bit(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val height get() = bottom - top
    companion object {
        /** Senza posizioni ogni riga sta sotto alla precedente. */
        fun lines(text: String) = text.lines().map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }.take(400).mapIndexed { i, s -> Bit(s, 0, i * 20, 1000, i * 20 + 16) }
    }
}

/**
 * Le tratte scritte in uno screenshot. Le app delle compagnie mettono il viaggio intero in cima e la tratta sotto, usano sigle
 * oppure nomi, in colonna o affiancati: decide la coppia di aeroporti che va d'accordo con gli orari scritti.
 */
object FlightText {
    private val special = names("LIN=Linate;MXP=Malpensa;BGY=Bergamo,Orio al Serio;FCO=Fiumicino,Leonardo da Vinci;CIA=Ciampino;TSF=Treviso;VCE=Marco Polo;LHR=Heathrow;LGW=Gatwick;STN=Stansted;LTN=Luton;LCY=London City;CDG=Charles de Gaulle,Roissy;ORY=Orly;BVA=Beauvais;JFK=John F Kennedy;EWR=Newark;LGA=LaGuardia,La Guardia;HND=Haneda;NRT=Narita;KIX=Kansai;ITM=Itami;NGO=Centrair,Chubu;CTS=Chitose;ICN=Incheon;GMP=Gimpo;PVG=Pudong;SHA=Hongqiao;PKX=Daxing;BKK=Suvarnabhumi;DMK=Don Mueang,Don Muang;SAW=Sabiha Gokcen,Sabiha;ORD=O'Hare;MDW=Midway;IAD=Dulles;SVO=Sheremetyevo;TPE=Taoyuan;TSA=Songshan;ARN=Arlanda;AMS=Schiphol;MAD=Barajas;BCN=El Prat;ZRH=Kloten;BRU=Zaventem;CRL=Charleroi;OSL=Gardermoen;HEL=Vantaa;DOH=Hamad;KUL=KLIA")
    private val alias = names("MXP=Milan;FCO=Rome,Rom;VCE=Venice,Venedig;NAP=Naples,Neapel;TRN=Turin;GOA=Genoa;FLR=Florence;LHR=London,Londres;CDG=Paris;FRA=Frankfurt,Francoforte,Frankfurt am Main;MUC=Munich,München,Muenchen,Monaco,Monaco di Baviera;ZRH=Zurich,Zürich,Zurigo;GVA=Geneva,Genève,Genf;VIE=Vienna,Wien;BRU=Brussels,Bruxelles;CPH=Copenhagen,København,Kopenhagen;WAW=Warsaw,Warszawa,Warschau;PRG=Prague,Praha,Prag;LIS=Lisbon,Lisboa;ATH=Athens,Athen;BER=Berlin,Berlino;DUS=Düsseldorf;CGN=Cologne,Köln;PEK=Beijing;ICN=Seoul,Seul,Seoul Incheon;SIN=Singapore,Singapur;CAI=Cairo;HKG=Hongkong,Hong Kong;TPE=Taipei;AUH=Abu Dhabi;BUD=Budapest;ARN=Stockholm;AMS=Amsterdam;OKA=Naha")
    /** Città che nel testo di un biglietto sono quasi sempre un'altra parola. */
    private val words = setOf("split", "nice", "male", "tours", "mobile", "orange", "reading", "bar", "deal", "long", "san", "santa", "air", "economy", "of", "victoria", "best", "man", "este", "data", "flores", "pau", "paro", "gan", "the bottom", "central")
    private val notCodes = setOf("GEN", "FEB", "MAR", "APR", "MAG", "GIU", "LUG", "AGO", "SET", "OTT", "NOV", "DIC", "JAN", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "DEC", "LUN", "MER", "GIO", "VEN", "SAB", "DOM", "MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN", "PNR", "ETA", "ETD", "STA", "STD", "DEP", "ARR", "SEQ", "SEC", "ECO", "BUS", "BIZ", "VIA", "THE", "AIR", "AND", "FOR", "YOU", "NEW", "ALL", "ANA", "JAL", "KLM", "SAS", "TAP", "ITA", "LOT", "EUR", "USD", "GMT", "UTC", "CET", "JST", "QRC", "PDF", "APP", "MAP", "ADT", "MRS", "MISS", "ZON", "CAT", "GRP", "GTE", "TER", "MIN", "ORE", "PER", "DAL", "DEL", "CON", "NON", "TUO", "VOL", "BAG", "PCS", "WEB", "SMS", "TSA", "WIN", "ROW", "NOW", "OFF", "END", "ADD", "BON", "BOY", "CIT", "CNN", "DAY", "DUE", "DUR", "EXT", "FAR", "FUN", "GPS", "HER", "INC", "IND", "INN", "KGS", "LBS", "LEI", "LET", "LTD", "MAN", "MED", "NAT", "NUM", "ORG", "OTP", "PEN", "PET", "POS", "PRM", "RES", "RUN", "SEA", "SHE", "SNC", "SON", "SUB", "SUI", "TOY", "TRA", "TRE", "YTH")
    private val airlines = ("AZ LH NH JL AF KL BA IB LX OS SN TP SK AY LO OK A3 TK EK QR EY SV GF MS ET RJ LY SQ TG MH GA PR VN CX CA MU CZ HU KE OZ BR CI JX QF NZ VA AA DL UA AC WS B6 AS HA WN NK F9 LA AR AM AV CM G3 AD FR W6 W4 U2 VY EW 4Y DE X3 HV TO PC VF XQ FZ G9 WY AI UK 6E IX UL BG PK KC HY J2 B2 SU S7 U6 FB OU JU RO BT DY D8 WF FI OG EI EN DLA 4U V7 NO BV IG FA MM GK BC 7G HD 6J NU ZG TR 3K AK D7 FD VJ 5J Z2 HX UO HO MF 3U SC ZH FM KN TW LJ 7C BX ZE RS SM 8L 9C AT TU AH KQ SA WB KM DS EO NE WK SS TX BF QS QU").split(' ').toSet()
    private val number = Regex("(?<![\\w-])([A-Z]{2}|[A-Z]\\d|\\d[A-Z])\\s{0,2}0{0,2}(\\d{1,4})(?![\\w]|[.:/]\\d|\\s?(?:€|EUR|kg|km|cm))")
    private val plane = Regex("(?i)airbus|boeing|embraer|bombardier|\\bATR\\b|^(?:A[23]\\d\\d|B7\\d\\d|E1\\d\\d)\\b")
    private val other = Regex("(?i)operat|effettuato da|gestito|code ?share")
    private val away = Regex("(?i)operat|gestito|hotel|www\\.|https?:|@|©|assicura|offert|noleggio|parchegg|lounge|sala vip|sede legale")
    private val wait = Regex("(?i)imbarco|boarding(?! pass)|check.?in|chiu[sd]|clos(?:es|ing)|durata|duration|scalo|layover|attesa|sosta|aggiornat|updated|transfer|coincidenza|entro|presentar|apertura|ultimo")
    private val leave = Regex("(?i)\\b(?:partenza|parte|decollo|departure|departs?|departing|abflug|salida|départ|STD|ETD)\\b|^(?:da|from|von|origine|origin)\\b")
    private val reach = Regex("(?i)\\b(?:arrivo|arriva|atterraggio|arrival|arrives?|arriving|ankunft|llegada|arrivée|STA|ETA)\\b|^(?:a|to|nach|destinazione|destination)\\b")
    private val bought = Regex("(?i)acquist|emess|issued|purchas|pagat|paid|stampat|printed|valid|scad|rimbors|until|nascita|birth|passaporto|passport")

    private fun plain(s: String) = Airport.plain(s).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    private fun names(s: String): Map<String, String> = s.split(';').flatMap { e -> val (c, l) = e.split('='); l.split(',').map { plain(it) to c } }.toMap()
    private class Name(val air: Airport?, val near: List<Airport>)
    private val index: Map<String, Name> by lazy {
        val m = HashMap<String, Name>(); val top = Airport.all.filter { it.main }.take(900); fun with(a: Airport) = Name(null, listOf(a) + top.filter { it.city == a.city && it !== a })
        fun put(s: String, n: Name) = plain(s).let { k -> if (k.length > 2 && k !in words && k !in m) m[k] = n }
        top.groupBy { it.city }.forEach { (c, l) -> put(c, Name(null, l)) }
        top.forEach { put(it.also, with(it)) }
        alias.forEach { (k, c) -> Airport.of(c)?.let { m[k] = with(it) } }
        special.forEach { (k, c) -> Airport.of(c)?.let { m[k] = Name(it, listOf(it)) } }
        m
    }

    private fun close(a: Airport, b: Airport) = a === b || (a.city == b.city && a.cc == b.cc) || Geo.km(a.pos, b.pos) < 90
    private class Hit(val air: Airport, val sure: Boolean, val rank: Int, val bit: Int, val col: Int, val side: Int, val near: List<Airport>)
    private class Hour(val time: LocalTime, val plus: Int, val bit: Int, val side: Int)
    private class Leg(val a: Hit, val b: Hit, val x: Hour?, val y: Hour?, val score: Double, val guess: Boolean = false) { val at get() = listOfNotNull(a.bit, b.bit, x?.bit, y?.bit).average(); val first get() = x?.bit ?: (a.bit + 1) }

    /** Cosa c'è scritto accanto o subito sopra: partenza (1), arrivo (2), un orario che non è di volo (-1). */
    private fun side(bits: List<Bit>, i: Int, own: String, alone: Boolean = false): Int {
        fun of(s: String) = if (wait.containsMatchIn(s)) -1 else { val d = leave.containsMatchIn(s); val a = reach.containsMatchIn(s); if (d == a) 0 else if (d) 1 else 2 }
        if (own.count(Char::isLetter) > 0) of(own).let { if (it != 0 || alone) return it }
        val b = bits[i]; val up = bits.filter { o -> o !== b && o.bottom <= b.top + b.height * .4 && b.top - o.bottom < maxOf(o.height, b.height) * 1.8 && o.left < b.right && b.left < o.right }.maxByOrNull { it.bottom } ?: return 0
        return if (up.text.length <= 32 && up.text.none(Char::isDigit)) of(up.text) else 0
    }

    private fun places(bits: List<Bit>): List<Hit> {
        val out = mutableListOf<Hit>(); val page by lazy { Airport.plain(bits.joinToString("\n") { it.text }) }
        for ((i, b) in bits.withIndex()) {
            val s = b.text; if (s.length > 140 || away.containsMatchIn(s)) continue
            class Raw(val air: Airport, val sure: Boolean, val rank: Int, val col: Int, val near: List<Airport>, val maybe: Boolean = false)
            val raw = mutableListOf<Raw>()
            val tokens = Regex("[\\p{L}\\p{N}'’]+").findAll(s).toList(); var k = 0
            while (k < tokens.size) {
                val n = (minOf(4, tokens.size - k) downTo 1).firstOrNull { n -> tokens[k].value[0].isUpperCase() && index.containsKey(plain((k until k + n).joinToString(" ") { tokens[it].value })) }
                if (n == null) { k++; continue }
                val x = index.getValue(plain((k until k + n).joinToString(" ") { tokens[it].value })); raw += Raw(x.air ?: x.near[0], x.air != null, if (x.air != null) 1 else 0, tokens[k].range.first, x.near); k += n
            }
            val codes = Regex("(?<![\\p{L}\\p{N}])[A-Z]{3}(?![\\p{L}\\p{N}])").findAll(s).mapNotNull { m -> Airport.of(m.value)?.let { m to it } }.toList()
            // Una sigla vale se è sola, tra parentesi, vicina al suo nome o insieme ad altre sigle: tre lettere in una frase possono essere qualunque cosa.
            val rest = codes.fold(s) { t, (m, _) -> t.replace(m.value, " ") }.let { t -> Dates.hours(t).map { it.range }.sortedByDescending { it.first }.fold(t) { u, r -> u.removeRange(r) } }.replace(Regex("(?i)\\b(?:da|a|from|to|partenza|arrivo|departure|arrival|terminal|t)\\b"), " ").count { it.isLetterOrDigit() }
            for ((m, a) in codes) {
                val inside = m.range.first > 0 && s[m.range.first - 1] == '('; val named = raw.any { close(it.air, a) || it.near.any { n -> close(n, a) } }
                // Le sigle che sono anche parole, e quelle dei campi di volo, hanno bisogno della città scritta da qualche parte nella pagina.
                val sure = if (a.main) inside || rest <= 2 && (m.value !in notCodes || a.told(page)) else (inside || rest <= 2) && a.told(page) || rest <= 2 && m.value !in notCodes && codes.any { (_, o) -> o !== a && o.main }
                if (named || sure) raw += Raw(a, true, 2, m.range.first, listOf(a))
            }
            val merged = mutableListOf<Raw>()
            for (r in raw.sortedBy { it.col }) { val p = merged.lastOrNull(); if (p != null && (p.air === r.air || !(p.sure && r.sure) && (close(p.air, r.air) || p.near.any { close(it, r.air) }))) { if (r.rank > p.rank) merged[merged.size - 1] = Raw(r.air, r.sure, r.rank, p.col, r.near) } else merged += r }
            merged.forEachIndexed { n, r -> out += Hit(r.air, r.sure, r.rank, i, r.col, if (merged.size > 1) 0 else side(bits, i, s).coerceAtLeast(0), r.near) }
        }
        // "Osaka" da sola diventa l'aeroporto di Osaka scritto altrove nella stessa pagina; altrimenti il più usato, da controllare.
        val sure = out.filter { it.sure }
        return out.map { h -> if (h.sure) h else sure.filter { o -> h.near.any { it === o.air } || close(h.air, o.air) }.minByOrNull { Math.abs(it.bit - h.bit) }?.let { Hit(it.air, true, 0, h.bit, h.col, h.side, h.near) } ?: h }
    }

    /**
     * "Tokyo → Milano" sopra alle tratte è il titolo del viaggio, non un volo: si toglie quando le sigle sono scritte sotto una per una.
     * La città scritta sotto alla sua sigla è la stessa fermata, anche se in mezzo c'è l'altra colonna.
     */
    private fun body(bits: List<Bit>, l: List<Hit>): List<Hit> {
        val per = l.groupBy { it.bit }; val codes = l.filter { it.rank == 2 && per.getValue(it.bit).size == 1 }
        return l.filterNot { h ->
            val mates = per.getValue(h.bit); val b = bits[h.bit]
            if (mates.size == 2 && Dates.hours(b.text).isEmpty()) mates.all { m -> codes.any { it.bit != h.bit && close(it.air, m.air) } }
            else h.rank < 2 && h.side == 0 && codes.any { c -> val o = bits[c.bit]; close(c.air, h.air) && b.top >= o.top + o.height * .5 && b.top - o.bottom < o.height * 1.6 && b.left < o.right && o.left < b.right }
        }
    }
    private fun beside(a: Bit, b: Bit) = a === b || Math.abs(a.top + a.bottom - b.top - b.bottom) < minOf(a.height, b.height)

    /** I minuti di volo se gli orari vanno d'accordo con la distanza. */
    private fun fits(a: Airport, b: Airport, x: LocalTime, y: LocalTime, plus: Int, d: LocalDate, slack: Double = 1.0): Boolean {
        val km = Geo.km(a.pos, b.pos); val go = d.atTime(x).atZone(a.zone); val min = km / 1050 * 60 + 8; val max = (km / 650 * 60 + 100) * slack
        return (if (plus > 0) listOf(plus.toLong()) else listOf(-1L, 0L, 1L, 2L)).any { n -> ChronoUnit.MINUTES.between(go, d.plusDays(n).atTime(y).atZone(b.zone)).let { it >= min && it <= max } }
    }

    /** Con partenza e arrivo affiancati, ogni ora sta nella stessa colonna del suo aeroporto. */
    private fun columns(bits: List<Bit>, all: List<Hit>, a: Hit, b: Hit, x: Hour, y: Hour): Double {
        val l = bits[x.bit]; val r = bits[y.bit]; if (x.bit == y.bit || !beside(l, r) || l.right > r.left) return 0.0
        fun fit(t: Bit, h: Hit) = if (all.any { o -> val c = bits[o.bit]; o.air === h.air && c.left < t.right && t.left < c.right && maxOf(c.top - t.bottom, t.top - c.bottom) < t.height * 3 }) .7 else -.7
        return fit(l, a) + fit(r, b)
    }

    private fun legs(bits: List<Bit>, all: List<Hit>, p: List<Hit>, h: List<Hour>, d: LocalDate): List<Leg> {
        val memo = HashMap<Int, Pair<Double, List<Leg>>>(); val seen = p.map { it.air.code }; val pairs = p.zipWithNext { a, b -> a.air.code to b.air.code }.groupingBy { it }.eachCount()
        // Partenza e arrivo scritti vicini valgono più di due nomi che si susseguono da un riquadro all'altro.
        val gap = p.zipWithNext().groupBy({ (a, b) -> a.air.code to b.air.code }, { (a, b) -> b.bit - a.bit }).mapValues { it.value.min() }
        fun best(m: Int, n: Int): Pair<Double, List<Leg>> = if (m >= p.size - 1) 0.0 to emptyList() else memo.getOrPut(m * 1000 + n) {
            var top = best(m + 1, n); val a = p[m]; val b = p[m + 1]; val km = Geo.km(a.air.pos, b.air.pos)
            if (km in 90.0..17500.0) for (i in n until minOf(h.size, n + 6)) for (j in i + 1 until minOf(h.size, i + 4)) {
                val x = h[i]; val y = h[j]; if (x.side == 2 || y.side == 1 || !fits(a.air, b.air, x.time, y.time, y.plus, d)) continue
                var s = 4.0 - .15 * (i - n) - .3 * (j - i - 1) - minOf(1.0, .03 * (Math.abs(x.bit - a.bit) + Math.abs(y.bit - b.bit)))
                val there = gap[a.air.code to b.air.code] ?: 99; val back = gap[b.air.code to a.air.code] ?: 99
                if (there < back) s += .6 else if (there == back && seen.indexOf(a.air.code) < seen.indexOf(b.air.code)) s += .3
                s += columns(bits, all, a, b, x, y) + tag(a, 1) + tag(b, 2) + .6 * Integer.signum((pairs[a.air.code to b.air.code] ?: 0) - (pairs[b.air.code to a.air.code] ?: 0))
                val r = best(m + 1, j + 1); if (r.first + s > top.first) top = r.first + s to listOf(Leg(a, b, x, y, s)) + r.second
            }
            top
        }
        return best(0, 0).second
    }
    private fun tag(h: Hit, side: Int) = if (h.side == 0) 0.0 else if (h.side == side) 1.0 else -4.0

    /** Un biglietto per ogni tratta, oppure niente se questo non sembra un volo. */
    fun read(bits: List<Bit>, today: LocalDate, base: Ticket, id: () -> String): List<Ticket> {
        val all = bits.joinToString("\n") { it.text }
        val nums = bits.flatMapIndexed { i, b -> if (plane.containsMatchIn(b.text) || Regex("(?i)\\bPNR\\b|prenotazione|booking").containsMatchIn(b.text)) emptyList() else number.findAll(b.text).filter { m -> val n = m.groupValues[2]; m.value.replace(" ", "") != base.code && !(m.groupValues[1] !in airlines && n.length < 2) }.map { Triple(it.groupValues[1] + it.groupValues[2], i, other.containsMatchIn(b.text.substring(0, it.range.first))) }.toList() }
            .let { l -> l.filter { it.first.take(2) in airlines }.ifEmpty { l } }.let { l -> l.filter { !it.third }.ifEmpty { l } }.distinctBy { it.first }
        val said = Regex("(?i)\\bvol[oi]\\b|flight|boarding|imbarco|\\bgate\\b|航空|便名|\\bflug\\b|\\bvol\\b|vuelo").containsMatchIn(all)
        if (!said && nums.none { it.first.take(2) in airlines }) return emptyList()
        val raw = body(bits, places(bits)).sortedWith(compareBy({ it.bit }, { it.col })); val p = mutableListOf<Hit>()
        // La stessa città scritta sotto alla sigla è una sola fermata.
        for (h in raw) { val l = p.lastOrNull(); if (l != null && (l.air === h.air || !(l.sure && h.sure) && close(l.air, h.air))) { if (h.rank > l.rank && !l.sure || h.side != 0 && l.side == 0) p[p.size - 1] = Hit(if (h.rank > l.rank) h.air else l.air, l.sure || h.sure, maxOf(h.rank, l.rank), l.bit, l.col, if (l.side != 0) l.side else h.side, l.near) } else p += h }
        if (p.map { it.air.code }.distinct().size < 2) return emptyList()
        val hours = bits.flatMapIndexed { i, b ->
            val s = b.text.replace(Regex("^(\\d{1,2})[.,;](\\d{2})$"), "$1:$2"); val l = Dates.hours(s); if (l.isEmpty()) return@flatMapIndexed emptyList()
            val own = l.map { it.range }.sortedByDescending { it.first }.fold(s) { t, r -> t.removeRange(r.first, minOf(r.last + 1, t.length)) }; val k = side(bits, i, own, true)
            if (k < 0) emptyList() else l.map { Hour(it.time, it.plus.takeIf { n -> n in 1..2 } ?: if (Regex("^\\s*\\+\\s?1\\b").containsMatchIn(bits.getOrNull(i + 1)?.text.orEmpty())) 1 else 0, i, if (l.size > 1) 0 else k) }
        }
        val days = bits.flatMapIndexed { i, b -> if (bought.containsMatchIn(b.text)) emptyList() else Dates.days(b.text, today).map { it.date }.filter { ChronoUnit.DAYS.between(today, it) in -60..420 }.map { i to it } }
            // "5 apr - 20 apr" è il periodo del viaggio: conta solo se non c'è altro.
            .let { l -> l.filter { d -> l.count { it.first == d.first } == 1 }.ifEmpty { l } }
        val day = days.firstOrNull()?.second ?: today
        var out = legs(bits, raw, p, hours, day)
        // Il viaggio intero scritto in cima non è un volo in più.
        out = out.filter { l -> out.none { x -> x !== l && x.a.air === l.a.air && x.x!!.time == l.x!!.time && x.b.air !== l.b.air && out.any { y -> y !== l && y.b.air === l.b.air && y.y!!.time == l.y!!.time } } }
        out = out.filterIndexed { n, l -> out.take(n).none { it.a.air === l.a.air && it.b.air === l.b.air && it.x!!.time == l.x!!.time } }
        if (nums.isNotEmpty() && out.size > nums.size) out = out.filter { l -> out.none { o -> o.a.air === l.b.air && o.b.air === l.a.air && o.score > l.score } }
        if (out.isEmpty()) out = guess(p, hours, nums.size, day)
        if (out.isEmpty()) return emptyList()
        // Solo nomi di città e nessuna compagnia nota: può essere un articolo o una pubblicità.
        if (nums.isEmpty() && out.none { it.a.sure && it.b.sure } && !(said && out.all { it.x != null })) return emptyList()

        val free = nums.toMutableList(); var last: LocalDateTime? = null; var from: Leg? = null; val tickets = mutableListOf<Ticket>()
        // C'è chi scrive il giorno sopra alla tratta e chi sotto.
        val number = out.mapIndexed { n, l -> (if (nums.size == out.size) nums[n] else free.minByOrNull { Math.abs(it.second - l.at) })?.also { free -= it } }
        // Il giorno accanto al numero del volo è di quel volo e basta: allora una data più sotto è già di un altro viaggio.
        val own = number.map { x -> x?.let { days.firstOrNull { d -> beside(bits[d.first], bits[x.second]) }?.second } }; val strict = own.any { it != null }
        val below = !strict && days.isNotEmpty() && days.none { it.first <= out[0].first }
        for ((n, l) in out.withIndex()) {
            val num = number[n]
            val a = l.a.air; val b = l.b.air; val go = l.x?.time; val prev = from; val end = last
            // L'ultimo giorno scritto prima della tratta.
            val near = if (below) days.firstOrNull { it.first > l.first && it.first < (out.getOrNull(n + 1)?.first ?: Int.MAX_VALUE) }?.second
            else days.filter { it.first <= l.first && (prev == null || it.first > prev.first) }.groupBy { it.first }.maxByOrNull { it.key }?.value?.first()?.second
            val next = if (end != null && go != null) end.toLocalDate().let { d -> if (d.atTime(go) >= end) d else d.plusDays(1) } else null
            val date = own[n] ?: if (prev == null) near ?: days.firstOrNull()?.second.takeIf { !strict } else if (near != null && (end == null || near >= end.toLocalDate())) near else if (next != null && close(prev.b.air, a)) next else days.map { it.second }.firstOrNull { !strict && (end == null || it > end.toLocalDate()) } ?: next
            val arr = l.y?.let { y -> if (date == null || go == null) null else if (y.plus > 0) date.plusDays(y.plus.toLong()) else Ticket.arrival(a, b, date, go, y.time) }
            last = if (arr != null) arr.atTime(l.y!!.time) else null; from = l
            val doubt = setOfNotNull("da".takeIf { !l.a.sure }, "a".takeIf { !l.b.sure }, "giorno".takeIf { date == null }, "ora".takeIf { go == null || l.guess })
            tickets += base.copy(id = id(), kind = TicketKind.VOLO, name = "", from = a.city, to = b.city, fromCode = a.code, toCode = b.code, date = date, time = go, arrDate = arr, arrTime = l.y?.time, number = num?.first.orEmpty(), seat = if (out.size == 1) base.seat else "", doubt = doubt)
        }
        // Il giorno di una tratta rimasta senza si ricava dalla coincidenza: deve atterrare prima che parta il volo dopo.
        for (i in tickets.lastIndex - 1 downTo 0) {
            val t = tickets[i]; val n = tickets[i + 1]; val a = t.start; val b = t.end; val go = t.time; val down = t.arrTime; val dep = n.date?.let { d -> n.time?.let { d.atTime(it) } }
            if (t.date != null || a == null || b == null || go == null || down == null || dep == null || n.start?.let { close(b, it) } != true) continue
            val d = (0L..2L).map { n.date!!.minusDays(it) }.firstOrNull { d -> Ticket.arrival(a, b, d, go, down).atTime(down) <= dep } ?: continue
            tickets[i] = t.copy(date = d, arrDate = Ticket.arrival(a, b, d, go, down), doubt = t.doubt + "giorno")
        }
        return tickets
    }

    /** Senza due orari che tornano: gli aeroporti nell'ordine in cui sono scritti, e l'orario solo se ce n'è uno. */
    private fun guess(p: List<Hit>, h: List<Hour>, nums: Int, d: LocalDate): List<Leg> {
        val n = nums.coerceIn(1, 6)
        if (n > 1) for (s in 0..p.size - n - 1) { val w = p.subList(s, s + n + 1); if (w.map { it.air.city }.distinct().size == w.size) return w.zipWithNext { a, b -> Leg(a, b, null, null, 0.0) } }
        val (a, b) = p.zipWithNext().flatMapIndexed { i, (a, b) -> listOf(Triple(a, b, tag(a, 1) + tag(b, 2) - i * .1), Triple(b, a, tag(b, 1) + tag(a, 2) - i * .1 - .5)) }.filter { !close(it.first.air, it.second.air) }.maxByOrNull { it.third } ?: return emptyList()
        val x = h.firstOrNull { it.side == 1 }; val y = h.firstOrNull { it.side == 2 }; val loose = h.filter { it.side == 0 }
        if (x != null || y != null) return listOf(Leg(a, b, x ?: loose.firstOrNull(), y ?: loose.firstOrNull { x != null && it.bit > x.bit && fits(a.air, b.air, x.time, it.time, it.plus, d, 2.5) }, 0.0, x == null))
        for (i in loose.indices) for (j in i + 1 until loose.size) if (fits(a.air, b.air, loose[i].time, loose[j].time, loose[j].plus, d, 2.5)) return listOf(Leg(a, b, loose[i], loose[j], 0.0, true))
        return listOf(Leg(a, b, loose.singleOrNull(), null, 0.0, loose.size != 1))
    }
}

/** I voli messi in fila: più tratte con uno scalo sono un viaggio solo, e la direzione la decidono la prima partenza e l'ultimo arrivo. */
object Journey {
    /** Letture sbagliate da sostituire: stesso volo e stessa persona, dalla stessa foto oppure con il giorno accanto. */
    fun outdated(saved: List<Ticket>, fresh: List<Ticket>): List<Ticket> = saved.filter { o -> fresh.none { it.id == o.id || it.same(o) } && fresh.any { renews(it, o) } }
    fun renews(n: Ticket, o: Ticket): Boolean = n.kind == o.kind && n.number.isNotBlank() && n.number == o.number && n.person(o) && (n.kind == TicketKind.VOLO || n.chair(o) && (n.date == o.date || n.files.any { it in o.files })) &&
        (n.files.any { it in o.files } || n.date != null && o.date != null && Math.abs(java.time.temporal.ChronoUnit.DAYS.between(n.date, o.date)) <= 1 || n.date != null && o.date == null && n.fromCode == o.fromCode && n.toCode == o.toCode)

    /** Voli salvati che sembrano lo stesso o che la stessa persona non può prendere entrambi, perché si sovrappongono. Decide l'utente quale togliere. */
    fun doubles(l: List<Ticket>): List<Pair<Ticket, Ticket>> {
        val fly = l.filter { it.kind == TicketKind.VOLO }
        return fly.flatMapIndexed { i, a -> fly.drop(i + 1).filter { b -> b.id !in a.apart && a.id !in b.apart && a.person(b) && twins(a, b) }.map { a to it } }
    }
    private fun twins(a: Ticket, b: Ticket): Boolean {
        val route = a.fromCode.isNotBlank() && a.fromCode == b.fromCode && a.toCode == b.toCode; val number = a.number.isNotBlank() && a.number == b.number
        val d = a.date; val e = b.date; if (d == null || e == null) return route && (number || a.number.isBlank() || b.number.isBlank())
        if (number && Math.abs(ChronoUnit.DAYS.between(d, e)) <= 1) return true
        if (route && d == e && (a.number.isBlank() || b.number.isBlank() || a.time == null || b.time == null)) return true
        if (a.arrTime == null || b.arrTime == null) return false
        val x = Sky.times(a) ?: return false; val y = Sky.times(b) ?: return false
        return x.first < y.second && y.first < x.second
    }

    /** I voli letti prendono da quelli che sostituiscono ciò che nella foto non c'è: posto, codice, note, file. */
    fun renew(n: Ticket, gone: List<Ticket>): Ticket = gone.filter { renews(n, it) }.fold(n) { x, o -> x.merge(o).copy(id = x.id, files = (x.files + o.files).distinct()) }

    // I viaggi si costruiscono dagli aeroporti e dagli orari, mai dall'ordine in cui si caricano le foto.
    private fun close(a: Airport?, b: Airport?) = a != null && b != null && (a === b || a.city == b.city && a.cc == b.cc || Geo.km(a.pos, b.pos) < 90)
    private fun go(t: Ticket) = t.date?.let { d -> t.time?.let { d.atTime(it) } }
    private fun land(t: Ticket): LocalDateTime? { val a = t.start; val b = t.end; val h = t.arrTime ?: return null; val d = t.date; return (t.arrDate ?: if (d != null && t.time != null && a != null && b != null) Ticket.arrival(a, b, d, t.time, h) else return null).atTime(h) }
    private const val STOP_MIN = 24 * 60L

    /** [b] è la coincidenza di [a]: riparte da dove si atterra, entro un giorno. */
    private fun follows(a: Ticket, b: Ticket): Boolean {
        if (!close(a.end, b.start)) return false
        val x = land(a); val y = go(b); if (x != null && y != null) return ChronoUnit.MINUTES.between(x, y) in 0..STOP_MIN
        val d = a.date; val e = b.date; if (d == null || e == null) return true
        return ChronoUnit.DAYS.between(a.arrDate ?: d, e) in 0..(if (a.arrDate == null) 2L else 1L)
    }

    fun chains(l: List<Ticket>): List<List<Ticket>> {
        val fly = Ticket.sort(l.filter { it.kind == TicketKind.VOLO && it.start != null && it.end != null }); val left = mutableListOf<Ticket>()
        fly.forEach { t -> if (left.none { same(it, t) }) left += t }
        val out = mutableListOf<List<Ticket>>()
        while (left.isNotEmpty()) {
            val first = left.firstOrNull { t -> left.none { it !== t && follows(it, t) && !close(it.start, t.end) } } ?: left[0]; left -= first
            val c = mutableListOf(first)
            while (true) { val n = left.firstOrNull { n -> follows(c.last(), n) && c.none { close(it.start, n.end) } } ?: break; left -= n; c += n }
            out += c
        }
        return out.sortedWith(compareBy(nullsLast<LocalDate>()) { it.first().date })
    }
    /** I biglietti come si mostrano: i voli di un viaggio insieme, il resto da solo, in ordine di data. Un viaggio è concluso quando lo è l'ultima tratta. */
    fun board(l: List<Ticket>, today: LocalDate): Board {
        val c = chains(l); val legs = c.flatten(); val left = l - legs.toSet()
        val twins = left.filter { it.kind == TicketKind.VOLO && it.start != null && it.end != null }.groupBy { t -> legs.firstOrNull { same(it, t) }?.id }
        val all = c.map { Board.Entry(it, it.associate { t -> t.id to twins[t.id].orEmpty() }) } + (left - twins.filterKeys { it != null }.values.flatten().toSet()).map { Board.Entry(listOf(it), emptyMap()) }
        val (gone, next) = all.partition { e -> e.legs.all { it.over(today) } }; val order = compareBy<Board.Entry, LocalDate?>(nullsLast()) { it.legs[0].date }.thenBy(nullsLast()) { it.legs[0].time }
        return Board(next.sortedWith(order), gone.sortedWith(order).reversed())
    }
    /**
     * Ciò che "Oggi" mostra dei biglietti, sempre in ordine di data: su un telefono nuovo tornano da Google in ordine sparso, e il primo dell'elenco può essere il ritorno.
     * Prima di partire ([before]) i voli si vedono tutti insieme, andata e ritorno; durante il viaggio basta ciò che parte entro due giorni. [Ahead.more]: i voli interni che non ci stanno.
     */
    fun ahead(l: List<Ticket>, today: LocalDate, before: Boolean): Ahead {
        val next = board(l, today).next.filter { it.legs[0].date != null }; val first = next.firstOrNull() ?: return Ahead(emptyList(), 0)
        if (!before) return Ahead(listOf(first).filter { it.legs[0].date!! <= today.plusDays(2) }, 0)
        val fly = next.filter { it.legs[0].kind == TicketKind.VOLO }
        val main = if (fly.size <= 3) fly else fly.filter { it.legs[0].way != Way.INTERNO }.ifEmpty { fly.take(2) }
        return Ahead((if (first in fly) emptyList() else listOf(first)) + main, fly.size - main.size)
    }
    /** La tratta che conta adesso: la prima non ancora atterrata. */
    fun current(c: List<Ticket>, now: Instant, today: LocalDate): Ticket = c.firstOrNull { t -> Sky.times(t)?.let { it.second > now } ?: !t.over(today) } ?: c.last()

    /** Lo stesso volo, anche di un altro passeggero. */
    private fun same(a: Ticket, b: Ticket) = a.fromCode == b.fromCode && a.toCode == b.toCode && a.date == b.date && (a.time == null || b.time == null || a.time == b.time) && (a.number.isBlank() || b.number.isBlank() || a.number == b.number)

    fun way(c: List<Ticket>, all: List<List<Ticket>>, home: String, dest: Set<String>): Way {
        val a = c.first().start; val b = c.last().end; val w = Ticket.way(a, b, home, dest)
        // Vacanza nel proprio paese: due viaggi opposti sono andata e ritorno.
        if (w != Way.INTERNO || a == null || b == null) return w
        if (a.cc != b.cc) {
            // Nessuno dei due è il paese di casa: il primo viaggio è l'andata, chi torna da dove si era partiti è il ritorno.
            val far = all.filter { it.first().start!!.cc != it.last().end!!.cc && it.first().date != null }; val base = far.firstOrNull()?.first()?.start?.cc
            return if (far.size > 1 && a.cc == base && c === far.first()) Way.ANDATA else if (far.size > 1 && b.cc == base) Way.RITORNO else if (a.cc == "IT") Way.ANDATA else if (b.cc == "IT") Way.RITORNO else w
        }
        if (a.cc != home) return w
        val k = all.indexOfFirst { o -> o !== c && close(o.first().start, b) && close(o.last().end, a) }
        return if (k < 0) Way.INTERNO else if (k > all.indexOf(c)) Way.ANDATA else Way.RITORNO
    }

    /**
     * Assegna andata e ritorno guardando tutti i voli insieme. Le scelte fatte a mano restano; un volo già salvato ([keep])
     * cambia solo se si scopre che fa parte di un viaggio con scali.
     */
    fun arrange(l: List<Ticket>, home: String, dest: Set<String> = emptySet(), keep: Set<String> = emptySet()): List<Ticket> {
        val all = chains(l); val new = HashMap<String, Ticket>()
        for (c in all) {
            val w = way(c, all, home, dest)
            for ((i, t) in c.withIndex()) {
                var x = t
                if (x.date == null && x.time != null && i > 0) land(new[c[i - 1].id] ?: c[i - 1])?.let { e -> val d = e.toLocalDate().let { d -> if (d.atTime(x.time) >= e) d else d.plusDays(1) }; x = x.copy(date = d, arrDate = x.arrTime?.let { h -> Ticket.arrival(x.start!!, x.end!!, d, x.time!!, h) }) }
                // Di "Tokyo" e basta non si sa quale aeroporto: lo dice la coincidenza.
                c.getOrNull(i - 1)?.takeIf { "da" in t.doubt && "a" !in it.doubt }?.let { p -> x = x.copy(fromCode = p.toCode, from = p.to, doubt = x.doubt - "da") }
                c.getOrNull(i + 1)?.takeIf { "a" in t.doubt && "da" !in it.doubt }?.let { n -> x = x.copy(toCode = n.fromCode, to = n.from, doubt = x.doubt - "a") }
                if (!t.hand && (t.id !in keep || c.size > 1)) x = x.copy(way = w)
                new[t.id] = x
            }
        }
        return l.map { t -> new[t.id] ?: if (t.kind != TicketKind.VOLO || t.hand) t else all.firstNotNullOfOrNull { c -> c.firstOrNull { same(it, t) } }?.let { s -> t.copy(way = new.getValue(s.id).way) } ?: t }
    }

    /** "Milano → Osaka, 2 scali". */
    fun title(c: List<Ticket>): String = "${c.first().fromText} → ${c.last().toText}" + when (c.size) { 1 -> ""; 2 -> ", 1 scalo"; else -> ", ${c.size - 1} scali" }
}

/** [Entry.others]: i biglietti degli altri passeggeri, per ogni tratta. */
class Board(val next: List<Entry>, val gone: List<Entry>) { class Entry(val legs: List<Ticket>, val others: Map<String, List<Ticket>>) }
class Ahead(val cards: List<Board.Entry>, val more: Int)
