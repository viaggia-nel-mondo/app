package it.viaggio.giappone.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.pow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Chi viaggia. Servono i nomi veri, non "io": gli stessi conti si leggono anche dal telefono dell'altro. */
data class Person(val id: String, val name: String) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("n", name)
    companion object {
        const val MAX = 6
        /** Lo stesso nome dà la stessa identità: se i due telefoni li scrivono ognuno per conto suo, si riconoscono. */
        fun idOf(name: String): String = "p" + java.util.UUID.nameUUIDFromBytes(name.trim().lowercase().toByteArray()).toString().replace("-", "").take(12)
        fun list(json: String?): List<Person> = json?.let { JSONArray(it).objects().map { o -> Person(o.getString("id"), o.getString("n").take(30)) } }.orEmpty()
        fun json(l: List<Person>): String = JSONArray(l.map { it.toJson() }).toString()
    }
}

enum class SpendKind(val label: String, val emoji: String) {
    CIBO("Mangiare", "🍽️"), MEZZI("Mezzi", "🚆"), LETTO("Alloggio", "🏨"), VISITE("Ingressi", "🎟️"), ACQUISTI("Acquisti", "🛍️"), ALTRO("Altro", "💶"),
    /** Soldi restituiti: non è una spesa, serve solo ai conti. */
    PAREGGIO("Restituzione", "🤝"),
}

/** Valute: quanti decimali, come si scrivono, quale si usa in un paese. */
object Money {
    private val whole = setOf("JPY", "KRW", "VND", "CLP", "ISK", "PYG", "UGX", "RWF", "XAF", "XOF", "XPF", "KMF", "DJF", "GNF", "BIF", "VUV", "IDR", "HUF", "LAK", "KHR", "MMK", "IRR", "LBP", "UZS", "COP")
    private val three = setOf("KWD", "BHD", "OMR", "JOD", "TND", "IQD", "LYD")
    private val signs = mapOf("EUR" to "€", "JPY" to "¥", "USD" to "$", "GBP" to "£", "KRW" to "₩", "VND" to "₫", "THB" to "฿", "INR" to "₹", "TRY" to "₺", "CHF" to "CHF")
    private val euro = setOf("IT", "FR", "DE", "ES", "PT", "NL", "BE", "LU", "IE", "AT", "FI", "GR", "MT", "CY", "SI", "SK", "EE", "LV", "LT", "HR", "BG", "MC", "SM", "VA", "AD", "ME", "XK", "GF", "GP", "MQ", "RE", "YT", "PM", "MF", "BL")
    private val local = ("AE AED,AF AFN,AL ALL,AM AMD,AO AOA,AR ARS,AU AUD,AW AWG,AZ AZN,BA BAM,BB BBD,BD BDT,BH BHD,BI BIF,BM BMD,BN BND,BO BOB,BR BRL,BS BSD,BT BTN,BW BWP,BY BYN,BZ BZD,CA CAD,CD CDF,CH CHF,CL CLP,CN CNY,CO COP,CR CRC,CU CUP,CV CVE,CZ CZK,DJ DJF,DK DKK,DO DOP,DZ DZD,EG EGP,ET ETB,FJ FJD,FO DKK,GB GBP,GE GEL,GH GHS,GI GIP,GL DKK,GM GMD,GN GNF,GT GTQ,GY GYD,HK HKD,HN HNL,HT HTG,HU HUF,ID IDR,IL ILS,IN INR,IQ IQD,IR IRR,IS ISK,JM JMD,JO JOD,JP JPY,KE KES,KG KGS,KH KHR,KM KMF,KR KRW,KW KWD,KY KYD,KZ KZT,LA LAK,LB LBP,LI CHF,LK LKR,LR LRD,LS LSL,LY LYD,MA MAD,MD MDL,MG MGA,MK MKD,MM MMK,MN MNT,MO MOP,MR MRU,MU MUR,MV MVR,MW MWK,MX MXN,MY MYR,MZ MZN,NA NAD,NC XPF,NG NGN,NI NIO,NO NOK,NP NPR,NZ NZD,OM OMR,PA USD,PE PEN,PF XPF,PG PGK,PH PHP,PK PKR,PL PLN,PR USD,PS ILS,PY PYG,QA QAR,RO RON,RS RSD,RU RUB,RW RWF,SA SAR,SB SBD,SC SCR,SD SDG,SE SEK,SG SGD,SL SLE,SO SOS,SR SRD,SV USD,SZ SZL,TH THB,TJ TJS,TM TMT,TN TND,TO TOP,TR TRY,TT TTD,TW TWD,TZ TZS,UA UAH,UG UGX,US USD,UY UYU,UZ UZS,VE VES,VN VND,VU VUV,WS WST,YE YER,ZA ZAR,ZM ZMW,ZW USD,EC USD,GU USD,VI USD,MP USD,AS USD,CM XAF,CF XAF,CG XAF,GA XAF,GQ XAF,TD XAF,SN XOF,CI XOF,ML XOF,BF XOF,BJ XOF,TG XOF,NE XOF,GW XOF,AG XCD,DM XCD,GD XCD,KN XCD,LC XCD,VC XCD,AI XCD,CW XCG,SX XCG")
        .split(',').associate { it.take(2) to it.takeLast(3) }
    fun of(country: String): String = if (country in euro) "EUR" else local[country] ?: "EUR"
    /** Tutte le valute che si possono scegliere: metalli e criptovalute no. */
    val all: List<String> by lazy { (common + local.values.sorted()).distinct() }
    /** Le più usate da chi viaggia: stanno in cima all'elenco. */
    val common = listOf("EUR", "USD", "GBP", "CHF", "JPY", "CNY", "KRW", "THB", "HKD", "SGD", "AUD", "CAD", "AED", "TRY", "EGP", "MAD", "SEK", "NOK", "DKK", "PLN", "CZK", "HUF")
    fun digits(cur: String) = if (cur in whole) 0 else if (cur in three) 3 else 2
    private fun unit(cur: String) = 10.0.pow(digits(cur))

    /** "12,50", "1.250", "1250.5": in Italia la virgola separa i decimali, ma sugli scontrini si trova di tutto. Nullo se non è un importo. */
    fun parse(s: String, cur: String): Long? {
        var t = s.trim().replace(" ", "").replace("\u00A0", "").trimStart('€', '¥', '$', '£'); if (t.isEmpty() || t.any { !it.isDigit() && it != ',' && it != '.' }) return null
        val at = maxOf(t.lastIndexOf(','), t.lastIndexOf('.')); val n = digits(cur)
        if (at >= 0) {
            val tail = t.length - at - 1; val both = ',' in t && '.' in t; val many = t.count { it == ',' || it == '.' } > 1
            // Tre cifre dopo l'unico segno sono migliaia, tranne nelle valute con tre decimali.
            val thousands = !both && tail == 3 && (many || n != 3)
            t = if (thousands || tail == 0) t.filter(Char::isDigit) else if (tail > maxOf(n, 2)) return null else t.take(at).filter(Char::isDigit) + "." + t.substring(at + 1)
        }
        val v = t.toDoubleOrNull() ?: return null
        return Math.round(v * unit(cur)).takeIf { it in 1..99_999_999_999L }
    }
    fun text(minor: Long, cur: String): String {
        val s = "%,.${digits(cur)}f".format(java.util.Locale.ITALY, abs(minor) / unit(cur)); val sign = if (minor < 0) "−" else ""
        return sign + (signs[cur]?.let { "$it $s" } ?: "$s $cur")
    }
    /** Senza simboli, da rimettere nel campo. */
    fun plain(minor: Long, cur: String): String = "%.${digits(cur)}f".format(java.util.Locale.ITALY, minor / unit(cur))
    /** In centesimi di euro. [rate]: quante unità della valuta fanno un euro. */
    fun toEuro(minor: Long, cur: String, rate: Double?): Long? = if (cur == "EUR") minor else if (rate == null || rate <= 0) null else Math.round(minor / unit(cur) / rate * 100)
    fun fromEuro(cents: Long, cur: String, rate: Double?): Long? = if (cur == "EUR") cents else if (rate == null || rate <= 0) null else Math.round(cents / 100.0 * rate * unit(cur))
    /** Da una moneta a un'altra, passando dall'euro. Nullo se manca un cambio. */
    fun turn(minor: Long, from: String, to: String, r: Rates?): Long? {
        if (from == to) return minor
        val a = if (from == "EUR") 1.0 else r?.of(from) ?: return null; val b = if (to == "EUR") 1.0 else r?.of(to) ?: return null
        return Math.round(minor / unit(from) / a * b * unit(to))
    }
    /** Una cifra tonda con cui fare un esempio: 1.000 yen, 10 dollari. */
    fun sample(cur: String, r: Rates?): Long = Math.round((if (cur == "EUR") 10.0 else r?.of(cur)?.let { 10.0.pow(ceil(log10(it))) } ?: 1.0).coerceAtLeast(1.0) * unit(cur))
}

/** Una spesa. [parts]: per chi è, in parti uguali. [rate]: il cambio del momento, così il conto non balla ogni giorno. */
data class Expense(
    val id: String, val date: LocalDate, val minor: Long, val cur: String, val what: String, val kind: SpendKind,
    val payer: String, val parts: Set<String>, val rate: Double? = null,
) {
    val euro: Long? get() = Money.toEuro(minor, cur, rate)
    fun toJson(): JSONObject = JSONObject().put("id", id).put("d", date.toString()).put("a", minor).put("c", cur).put("w", what).put("k", kind.name).put("p", payer)
        .put("f", JSONArray(parts.sorted())).putOpt("r", rate)
    companion object {
        private val code = Regex("[A-Z]{3}")
        /** Un codice che segue l'ordine in cui si scrivono: nello stesso giorno l'ultima spesa sta in cima, su ogni telefono. Quelli delle versioni fino alla 2.8 sono a caso e vengono prima. */
        fun newId(now: Long = System.currentTimeMillis()): String = now.toString(36).padStart(8, '0') + Sync.newUid().take(8)
        fun fromJson(o: JSONObject): Expense {
            val f = o.getJSONArray("f"); val e = Expense(o.getString("id"), LocalDate.parse(o.getString("d")), o.getLong("a"), o.getString("c"), o.optString("w").take(120),
                SpendKind.entries.firstOrNull { it.name == o.optString("k") } ?: SpendKind.ALTRO, o.getString("p"), (0 until f.length()).map(f::getString).toSet(), o.optDouble("r").takeIf { it > 0 && it.isFinite() })
            if (e.minor <= 0 || !code.matches(e.cur) || e.parts.isEmpty()) throw JSONException("spesa non valida")
            return e
        }
        fun list(json: String?): List<Expense> = json?.let { JSONArray(it).objects().map(::fromJson) }.orEmpty()
        fun json(l: List<Expense>): String = JSONArray(l.map { it.toJson() }).toString()
    }
}

/** I conti: quanto ha speso ognuno e chi deve dare a chi. Tutto in centesimi di euro, senza perderne nessuno. */
object Accounts {
    data class Debt(val from: String, val to: String, val cents: Long)
    /** [paid]: quanto ha tirato fuori ognuno; [share]: la sua parte; [left]: spese senza cambio, fuori dai conti. */
    class Sum(val total: Long, val paid: Map<String, Long>, val share: Map<String, Long>, val debts: List<Debt>, val left: List<Expense>)

    /** Parti uguali al centesimo. Quelli che avanzano vanno a persone diverse da una spesa all'altra. */
    fun split(e: Expense): Map<String, Long> {
        val all = e.euro ?: return emptyMap(); val who = e.parts.sorted(); val each = all / who.size; val rest = (all % who.size).toInt()
        val first = Math.floorMod(e.id.fold(7) { h, c -> h * 31 + c.code }, who.size)
        return who.mapIndexed { i, p -> p to each + if (Math.floorMod(i - first, who.size) < rest) 1 else 0 }.toMap()
    }

    fun of(l: List<Expense>): Sum {
        val paid = HashMap<String, Long>(); val share = HashMap<String, Long>(); val net = HashMap<String, Long>(); var total = 0L
        for (e in l) {
            val v = e.euro ?: continue; val back = e.kind == SpendKind.PAREGGIO
            net.merge(e.payer, v, Long::plus); if (!back) { paid.merge(e.payer, v, Long::plus); total += v }
            split(e).forEach { (p, x) -> net.merge(p, -x, Long::plus); if (!back) share.merge(p, x, Long::plus) }
        }
        return Sum(total, paid, share, settle(net), l.filter { it.euro == null })
    }

    /** Pochi passaggi di denaro: chi deve di più paga chi deve avere di più. */
    private fun settle(net: Map<String, Long>): List<Debt> {
        val owe = net.filterValues { it < 0 }.mapValues { -it.value }.toSortedMap().toMutableMap(); val get = net.filterValues { it > 0 }.toSortedMap().toMutableMap(); val out = mutableListOf<Debt>()
        while (owe.isNotEmpty() && get.isNotEmpty()) {
            // Se due conti si annullano fra loro si chiudono subito.
            val exact = owe.entries.firstNotNullOfOrNull { o -> get.entries.firstOrNull { it.value == o.value }?.let { o.key to it.key } }
            val a = exact?.first ?: owe.maxByOrNull { it.value }!!.key; val b = exact?.second ?: get.maxByOrNull { it.value }!!.key
            val x = minOf(owe.getValue(a), get.getValue(b)); out += Debt(a, b, x)
            if (owe.getValue(a) == x) owe.remove(a) else owe[a] = owe.getValue(a) - x
            if (get.getValue(b) == x) get.remove(b) else get[b] = get.getValue(b) - x
        }
        return out
    }
}

/**
 * I cambi dell'ultima volta che c'era rete: quante unità di ogni valuta fanno un euro.
 * [map]: quelli ufficiali del giorno [date], che pubblicano le banche centrali. [live]: quelli dal vivo, che il servizio rinnova ogni ora; [at] dice di quando sono.
 */
class Rates(val date: LocalDate, val map: Map<String, Double>, val live: Map<String, Double> = emptyMap(), val at: Instant? = null) {
    /** Un cambio e da dove viene. [at]: l'ora di quello dal vivo, nullo se vale l'ufficiale del giorno [day]. [off]: quello dal vivo c'è, ma è troppo lontano dall'ufficiale per fidarsi. */
    class Rate(val value: Double, val day: LocalDate, val at: Instant? = null, val off: Boolean = false)
    /** Vale quello dal vivo, a meno che l'ufficiale sia di un giorno più recente o che i due siano molto diversi: succede dove c'è un mercato parallelo, come a Cuba o in Iran. */
    fun rate(cur: String): Rate? {
        val m = map[cur]; val l = live[cur]; val t = at
        if (l == null || t == null) return m?.let { Rate(it, date) }
        val d = t.atZone(ZoneOffset.UTC).toLocalDate()
        return if (m == null) Rate(l, d, t) else if (d < date) Rate(m, date) else if (abs(l / m - 1) > FAR) Rate(m, date, off = true) else Rate(l, d, t)
    }
    fun of(cur: String): Double? = if (cur == "EUR") 1.0 else rate(cur)?.value
    /** Di quando è il cambio tra due monete: "dal vivo, delle 15:00", "letto lun 28 dic alle 15:00", "ufficiale di lun 28 dic". Vuoto se non c'è. */
    fun told(a: String, b: String = "EUR", zone: ZoneId = ZoneId.systemDefault(), now: Instant = Instant.now()): String {
        val l = setOf(a, b).filter { it != "EUR" }.map { rate(it) ?: return "" }; if (l.isEmpty()) return ""
        l.filter { it.at == null }.minByOrNull { it.day }?.let { return "ufficiale di ${DAY.format(it.day)}" }
        val t = l.minOf { it.at!! }; val z = t.atZone(zone); val hour = "%d:%02d".format(z.hour, z.minute)
        return if (now.epochSecond - t.epochSecond in -3600..LIVE_FOR) "dal vivo, delle $hour" else "letto ${DAY.format(z)} alle $hour"
    }
    /** "1.000 JPY = 5,7644 EUR": quante unità servono per avere una cifra che si legge bene. */
    fun line(a: String, b: String): String? {
        val x = (of(b) ?: return null) / (of(a) ?: return null); val n = if (x >= .05) 1.0 else 10.0.pow(ceil(-log10(x)))
        return "${"%,.0f".format(Locale.ITALY, n)} $a = ${text(n * x)} $b"
    }
    fun text(): String = JSONObject().put("d", date.toString()).put("r", JSONObject(map)).apply { if (at != null && live.isNotEmpty()) put("l", JSONObject(live)).put("t", at.epochSecond) }.toString()
    companion object {
        const val KEY = "rates"
        /** Ufficiali: Frankfurter raccoglie i cambi delle banche centrali, senza chiave e per qualsiasi uso (https://frankfurter.dev). */
        const val URL = "https://api.frankfurter.dev/v2/rates?base=EUR"
        /** Dal vivo: senza chiave, ogni ora, anche in un'app (https://www.exchangerate.fun/docs). Non dice da dove li prende: per questo si confrontano con gli ufficiali. */
        const val LIVE = "https://api.exchangerate.fun/latest?base=EUR"
        /** Oltre il 3% di distanza vale l'ufficiale: per le monete più usate sono meno dell'1%. */
        private const val FAR = .03
        /** Per quanti secondi si può ancora dire "dal vivo". */
        private const val LIVE_FOR = 2 * 3600L + 600
        private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ITALIAN)
        /** Con abbastanza cifre: 173,33 yen ma 0,8712 sterline. */
        fun text(r: Double): String = (if (r >= 20) "%,.2f" else "%.4f").format(Locale.ITALY, r)
        private fun numbers(r: JSONObject?): Map<String, Double> = r?.keys()?.asSequence()?.associateWith { r.optDouble(it) }?.filterValues { it > 0 && it.isFinite() }.orEmpty()
        fun of(s: String?): Rates? = try { s?.let { JSONObject(it) }?.let { o -> Rates(LocalDate.parse(o.getString("d")), numbers(o.getJSONObject("r")), numbers(o.optJSONObject("l")), o.optLong("t").takeIf { it > 0 }?.let(Instant::ofEpochSecond)) } } catch (_: JSONException) { null } catch (_: java.time.DateTimeException) { null }
        /** La risposta dal vivo. Se l'ora non ha senso, o è vecchia, non ci si fida. */
        fun live(json: String, now: Instant = Instant.now()): Pair<Instant, Map<String, Double>>? = try {
            val o = JSONObject(json); val t = Instant.ofEpochSecond(o.getLong("timestamp")); val m = numbers(o.getJSONObject("rates")).filterKeys { it != "EUR" && it in Money.all }
            if (o.optString("base") != "EUR" || m.isEmpty() || t.epochSecond - now.epochSecond !in -172_800..3600) null else t to m
        } catch (_: JSONException) { null } catch (_: java.time.DateTimeException) { null }
        /** Mette insieme ciò che è arrivato adesso con ciò che si sapeva. Nullo se non si sa ancora niente. */
        fun join(old: Rates?, day: Rates?, now: Pair<Instant, Map<String, Double>>?): Rates? {
            val d = day ?: old; val at = now?.first ?: old?.at; val live = now?.second ?: old?.live.orEmpty()
            return if (d != null) Rates(d.date, d.map, live, at) else at?.let { Rates(it.atZone(ZoneOffset.UTC).toLocalDate(), emptyMap(), live, it) }
        }
        /** La risposta di Frankfurter: una riga per valuta. Si tengono solo quelle che si possono scegliere. Qualche banca centrale pubblica già il cambio di domani: la data non va oltre [today], se no quello dal vivo sembrerebbe vecchio. */
        fun read(json: String, today: LocalDate = LocalDate.now(ZoneOffset.UTC)): Rates? = try {
            val l = JSONArray(json).objects().filter { it.optString("base") == "EUR" && it.optString("quote") in Money.all }
            val m = l.associate { it.getString("quote") to it.getDouble("rate") }.filterValues { it > 0 && it.isFinite() }
            if (m.isEmpty()) null else Rates(minOf(today, l.maxOf { LocalDate.parse(it.getString("date")) }), m)
        } catch (_: JSONException) { null } catch (_: java.time.DateTimeException) { null }
    }
}
