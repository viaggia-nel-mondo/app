package it.viaggio.giappone.core

import java.time.DateTimeException
import java.time.LocalDate

/** Una pagina stampata dal browser: in cima ci sono il giorno e l'ora della stampa, in fondo l'indirizzo del sito. Non fanno parte del viaggio. */
object Paper {
    private const val DAY = "^(\\d{1,4})[/.-](\\d{1,2})[/.-](\\d{2,4})"
    private const val HOUR = "\\d{1,2}\\s?[:.]\\s?\\d{2}(?::\\d{2})?(?:\\s?[AaPp]\\.?[Mm]\\.?)?(?=\\s|$)"
    private val stamp = Regex("$DAY(?:\\s?([,;.])\\s*|\\s+)$HOUR")
    /** Nelle foto l'ora può restare staccata dal giorno, in una scritta a sé. */
    private val day = Regex("$DAY\\s?([,;.]?)$"); private val hour = Regex("^$HOUR")
    private val link = Regex("(?i)^(?:https?|file):\\s?/")
    private val until = Regex("(?i)\\b(?:fino|ritorno|rientro|return)\\b")
    private val sheet = Regex("(?i)^\\d{1,2}\\s?(?:/|di|of|von|sur|de)\\s?\\d{1,2}$")

    /** Il giorno può essere scritto all'italiana, all'americana o alla giapponese. */
    private fun days(m: MatchResult): List<LocalDate> {
        val (a, b, c) = m.groupValues.subList(1, 4).map { it.toInt() }; fun year(n: Int) = if (n < 100) 2000 + n else n
        return (if (a > 31) listOf(Triple(a, b, c)) else listOf(Triple(year(c), b, a), Triple(year(c), a, b))).mapNotNull { (y, mo, d) -> try { LocalDate.of(y, mo, d) } catch (_: DateTimeException) { null } }
    }
    private fun rest(b: Bit, from: Int) = b.text.substring(from).trim().takeIf { it.isNotEmpty() }?.let { Bit(it, b.left, b.top, b.right, b.bottom) }

    fun clean(bits: List<Bit>, today: LocalDate): List<Bit> {
        if (bits.isEmpty()) return bits
        var row = 0; var head = bits[0]
        val rows = bits.map { b -> if (Math.abs(b.top + b.bottom - head.top - head.bottom) >= head.height) { row++; head = b }; row }
        val foot = bits.indices.filter { rows[it] >= row - 1 && link.containsMatchIn(bits[it].text) }.toSet()
        val printed = foot.isNotEmpty() || bits.indices.any { rows[it] >= row - 1 && sheet.matches(bits[it].text) }
        val told = bits.map { b -> Dates.days(b.text, today) }; var gone = -1
        return bits.mapIndexedNotNull { i, b ->
            // Del sito basta il nome: il resto dell'indirizzo sono lettere e numeri a caso.
            if (i in foot) return@mapIndexedNotNull Regex("(?i)^https?:\\s?/+[^/\\s]+").find(b.text)?.let { Bit(it.value, b.left, b.top, b.right, b.bottom) }
            if (gone == i - 1 && gone >= 0 && rows[gone] == rows[i]) hour.find(b.text)?.let { return@mapIndexedNotNull rest(b, it.range.last + 1) }
            val lone = bits.getOrNull(i + 1)?.takeIf { rows[i + 1] == rows[i] && hour.containsMatchIn(it.text) }?.let { day.find(b.text) }
            val m = lone ?: stamp.find(b.text) ?: return@mapIndexedNotNull b; val end = m.range.last + 1
            // Si stampa prima di partire: se sulla pagina c'è un giorno più avanti, il viaggio è quello.
            val at = days(m).filter { it <= today }.maxOrNull() ?: return@mapIndexedNotNull b
            fun later(ok: (Int, Dates.Day) -> Boolean) = bits.indices.any { k -> k != i && !TicketText.bought.containsMatchIn(bits[k].text) && told[k].any { it.date > at && ok(k, it) } }
            // Senza la virgola può essere un treno che parte oggi e arriva domani: conta solo un giorno da solo e scritto in un altro modo, con il mese a parole o senza l'ora.
            val edge = rows[i] < 4 || rows[i] > row - 3; val comma = m.groupValues[4].isNotEmpty()
            val other = end == b.text.length && later { k, d -> bits[k].text.removeRange(d.range).count(Char::isLetter) <= 10 && !until.containsMatchIn(bits[k].text) && (bits[k].text.substring(d.range).any(Char::isLetter) || edge && Dates.hours(bits[k].text).isEmpty() && !(k + 1 < bits.size && rows[k + 1] == rows[k] && hour.containsMatchIn(bits[k + 1].text))) }
            if (!(edge && (printed || comma && later { _, _ -> true })) && !other) return@mapIndexedNotNull b
            if (lone != null) gone = i
            rest(b, end)
        }
    }
}
/** I treni veloci giapponesi. Le loro stazioni sono un elenco chiuso: si riconoscono anche quando la freccia fra l'una e l'altra non si legge. */
object Shinkansen {
    const val TRAINS = "Nozomi|Hikari|Kodama|Mizuho|Sakura|Tsubame|Kamome|Hayabusa|Hayate|Yamabiko|Nasuno|Komachi|Tsubasa|Toki|Tanigawa|Kagayaki|Hakutaka|Asama|Tsurugi"
    private val train = Regex("(?i)^(?:$TRAINS|Shinkansen)\\b")
    fun named(number: String?) = number != null && train.containsMatchIn(number)

    private fun key(s: String) = Airport.plain(s).filter(Char::isLetter)
    private val names: Map<String, String> by lazy {
        ("Tokyo,Shinagawa,Shin-Yokohama,Odawara,Atami,Mishima,Shin-Fuji,Shizuoka,Kakegawa,Hamamatsu,Toyohashi,Mikawa-Anjo,Nagoya,Gifu-Hashima,Maibara,Kyoto,Shin-Osaka," +
            "Shin-Kobe,Nishi-Akashi,Himeji,Aioi,Okayama,Shin-Kurashiki,Fukuyama,Shin-Onomichi,Mihara,Higashi-Hiroshima,Hiroshima,Shin-Iwakuni,Tokuyama,Shin-Yamaguchi,Asa,Shin-Shimonoseki,Kokura,Hakata," +
            "Shin-Tosu,Kurume,Chikugo-Funagoya,Shin-Omuta,Shin-Tamana,Kumamoto,Shin-Yatsushiro,Shin-Minamata,Izumi,Kagoshima-Chuo,Takeo-Onsen,Ureshino-Onsen,Shin-Omura,Isahaya,Nagasaki," +
            "Ueno,Omiya,Oyama,Utsunomiya,Nasu-Shiobara,Shin-Shirakawa,Koriyama,Fukushima,Shiroishi-Zao,Sendai,Furukawa,Kurikoma-Kogen,Ichinoseki,Mizusawa-Esashi,Kitakami,Shin-Hanamaki,Morioka,Iwate-Numakunai,Ninohe,Hachinohe,Shichinohe-Towada,Shin-Aomori,Okutsugaru-Imabetsu,Kikonai,Shin-Hakodate-Hokuto," +
            "Shizukuishi,Tazawako,Kakunodate,Omagari,Akita,Yonezawa,Takahata,Akayu,Kaminoyama-Onsen,Yamagata,Tendo,Sakuranbo-Higashine,Murayama,Oishida,Shinjo," +
            "Kumagaya,Honjo-Waseda,Takasaki,Jomo-Kogen,Echigo-Yuzawa,Urasa,Nagaoka,Tsubame-Sanjo,Niigata," +
            "Annaka-Haruna,Karuizawa,Sakudaira,Ueda,Nagano,Iiyama,Joetsu-Myoko,Itoigawa,Kurobe-Unazukionsen,Toyama,Shin-Takaoka,Kanazawa,Komatsu,Kaga-Onsen,Awara-Onsen,Fukui,Echizen-Takefu,Tsuruga").split(',').associateBy(::key)
    }
    private val word = Regex("(?i)\\b(?:station|sta\\.|stazione(?: di)?)(?!\\p{L})")
    private val other = Regex("(?i)\\b(?:lines?|tokaido|sanyo|kyushu|reservation|service|company|railway)\\b")

    /** Il nome della stazione se la scritta è tutta lì. */
    fun station(s: String): String? = names[key(s.replace(word, " "))]
    private fun inside(s: String): List<String> {
        if (other.containsMatchIn(s)) return emptyList()
        val t = Regex("\\p{L}+").findAll(s).map { it.value }.toList(); val out = mutableListOf<String>(); var k = 0
        while (k < t.size) { val n = (minOf(3, t.size - k) downTo 1).firstOrNull { t[k][0].isUpperCase() && key(t.subList(k, k + it).joinToString("")) in names }; if (n == null) k++ else { out += names.getValue(key(t.subList(k, k + n).joinToString(""))); k += n } }
        return out.distinct()
    }
    /** Partenza e arrivo: due scritte che sono solo stazioni, oppure una riga che ne nomina due, oppure le sole due di tutta la pagina. */
    fun stops(lines: List<String>): Pair<String, String>? {
        lines.mapNotNull(::station).distinct().let { if (it.size >= 2) return it[0] to it[1] }
        val l = lines.map(::inside)
        return (l.firstOrNull { it.size == 2 } ?: l.flatten().distinct().takeIf { it.size == 2 })?.let { it[0] to it[1] }
    }
}