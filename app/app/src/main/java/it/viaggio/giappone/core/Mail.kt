package it.viaggio.giappone.core

import java.nio.charset.Charset
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale

/** Una mail ridotta a ciò che serve per riconoscere una prenotazione. [text] è già ripulito, una informazione per riga. */
class Mail(val from: String, val subject: String, val date: LocalDate, val text: String, val html: String = "") {
    val lines by lazy { text.lines() }
    val domain get() = from.substringAfterLast('@').trimEnd('>', ' ').lowercase()
}

/** Lettura del formato delle mail: intestazioni, parti, codifiche. Un messaggio tagliato o malfatto dà quel che si riesce a leggere. */
object Mime {
    private val latin = Charsets.ISO_8859_1

    fun parse(raw: ByteArray, received: LocalDate? = null): Mail {
        val s = String(raw, latin)
        val (head, _) = split(s)
        val plain = StringBuilder(); val html = StringBuilder()
        part(s, 0, plain, html)
        // La versione HTML ha una riga per dato; quella testuale spesso è piena di link e parole a capo.
        val text = if (html.isNotEmpty()) HtmlText.of(html.toString()) else HtmlText.clean(HtmlText.entities(plain.toString()))
        return Mail(words(head["from"].orEmpty()), words(head["subject"].orEmpty()).trim(), date(head["date"].orEmpty()) ?: received ?: LocalDate.now(), text, html.toString())
    }

    fun headers(raw: ByteArray): Map<String, String> = split(String(raw, latin)).first.mapValues { words(it.value) }

    /** Un file .eml comincia con le intestazioni; un testo condiviso no. */
    fun looksRaw(s: String) = s.take(6000).let { t -> Regex("(?im)^(?:from|subject|date|received|mime-version|content-type|return-path):").findAll(t).map { it.value.lowercase() }.distinct().count() >= 4 }

    private fun split(s: String): Pair<Map<String, String>, Int> {
        if (s.startsWith("\r\n")) return emptyMap<String, String>() to 2
        if (s.startsWith("\n")) return emptyMap<String, String>() to 1
        val end = listOf(s.indexOf("\r\n\r\n") to 4, s.indexOf("\n\n") to 2).filter { it.first >= 0 }.minByOrNull { it.first }
        val block = if (end == null) s else s.substring(0, end.first)
        val map = HashMap<String, String>()
        block.replace(Regex("\r?\n[ \t]+"), " ").lines().forEach { l -> val i = l.indexOf(':'); if (i > 0) map.putIfAbsent(l.substring(0, i).trim().lowercase(), l.substring(i + 1).trim()) }
        return map to (end?.let { it.first + it.second } ?: s.length)
    }

    private fun param(h: String, name: String): String? = Regex("(?i)\\b$name\\s*=\\s*(?:\"([^\"]*)\"|([^;\\s]+))").find(h)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }

    private fun part(s: String, depth: Int, plain: StringBuilder, html: StringBuilder) {
        val (h, start) = split(s); val type = h["content-type"] ?: "text/plain"; val body = s.substring(start)
        if (type.startsWith("multipart/", true)) {
            val b = "--" + (param(type, "boundary") ?: return); if (depth > 8) return
            // "--parte1" non deve fermarsi su "--parte12".
            fun next(from: Int): Int { var k = body.indexOf(b, from); while (k >= 0 && body.getOrNull(k + b.length).let { it != null && it !in "\r\n -\t" }) k = body.indexOf(b, k + 1); return k }
            var i = next(0)
            while (i >= 0) {
                val from = i + b.length
                if (body.startsWith("--", from)) return
                val end = next(from)
                part(body.substring(from, if (end < 0) body.length else end).removePrefix("\r").removePrefix("\n"), depth + 1, plain, html)
                i = end
            }
            return
        }
        if (type.startsWith("message/rfc822", true)) { if (depth <= 8) part(body, depth + 1, plain, html); return }
        val isHtml = type.startsWith("text/html", true)
        if ((!isHtml && !type.startsWith("text/plain", true)) || h["content-disposition"].orEmpty().startsWith("attachment", true)) return
        val bytes = when (h["content-transfer-encoding"].orEmpty().lowercase().trim()) { "base64" -> base64(body); "quoted-printable" -> quoted(body, false); else -> body.toByteArray(latin) }
        (if (isHtml) html else plain).append(String(bytes, charset(param(type, "charset")))).append('\n')
    }

    private fun charset(name: String?): Charset = try { Charset.forName(name ?: "UTF-8") } catch (_: IllegalArgumentException) { Charsets.UTF_8 }

    private fun base64(s: String): ByteArray {
        val c = s.filter { it.isLetterOrDigit() || it == '+' || it == '/' }
        return try { Base64.getDecoder().decode(c.dropLast(if (c.length % 4 == 1) 1 else 0)) } catch (_: IllegalArgumentException) { ByteArray(0) }
    }

    private fun quoted(s: String, header: Boolean): ByteArray {
        val out = java.io.ByteArrayOutputStream(s.length); var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '=' && i + 1 < s.length) {
                if (s[i + 1] == '\n') { i += 2; continue }
                if (s[i + 1] == '\r') { i += 3; continue }
                val v = if (i + 2 < s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null
                if (v != null) { out.write(v); i += 3; continue }
            }
            out.write(if (header && c == '_') 32 else c.code and 0xff); i++
        }
        return out.toByteArray()
    }

    private val encoded = Regex("=\\?([^?]+)\\?([bBqQ])\\?([^?]*)\\?=")
    /** "=?utf-8?B?…?=" nelle intestazioni; tra due pezzi codificati lo spazio non conta. */
    private fun words(h: String): String {
        if ("=?" !in h) return String(h.toByteArray(latin), Charsets.UTF_8).let { if ('\uFFFD' in it) h else it }
        val out = StringBuilder(); var at = 0; var set = ""; var pending = java.io.ByteArrayOutputStream()
        fun flush() { if (pending.size() > 0) out.append(String(pending.toByteArray(), charset(set.substringBefore('*')))); pending = java.io.ByteArrayOutputStream() }
        for (m in encoded.findAll(h)) {
            val gap = h.substring(at, m.range.first)
            if (gap.isNotBlank() || !m.groupValues[1].equals(set, true)) { flush(); if (gap.isNotBlank() || at == 0) out.append(gap) }
            set = m.groupValues[1]
            pending.write(if (m.groupValues[2].equals("b", true)) base64(m.groupValues[3]) else quoted(m.groupValues[3], true))
            at = m.range.last + 1
        }
        flush(); return out.append(h.substring(at)).toString()
    }

    private fun date(s: String): LocalDate? = Regex("(\\d{1,2}) ([A-Za-z]{3}) (\\d{4})").find(s)?.let { try { LocalDate.parse(it.value, DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)) } catch (_: DateTimeException) { null } }
}

/** Da HTML a righe di testo. Le parti barrate (orari vecchi) si tolgono: resta solo il dato valido. */
object HtmlText {
    private val skip = setOf("style", "script", "title", "del", "s", "strike")
    private val block = setOf("br", "p", "div", "tr", "td", "th", "table", "li", "ul", "ol", "h1", "h2", "h3", "h4", "h5", "h6", "section", "article", "header", "footer", "hr", "dt", "dd", "pre")

    fun of(html: String): String {
        val out = StringBuilder(html.length / 4); var i = 0; val n = html.length
        while (i < n) {
            val c = html[i]
            if (c != '<') { if (!c.isWhitespace()) out.append(c) else if (out.isNotEmpty() && out.last() != ' ') out.append(' '); i++; continue }
            if (html.startsWith("<!--", i)) { val e = html.indexOf("-->", i + 2); i = if (e < 0) n else e + 3; continue }
            val e = html.indexOf('>', i); if (e < 0) break
            var k = i + 1; val closing = k < n && html[k] == '/'; if (closing) k++
            val from = k; while (k < e && html[k].isLetterOrDigit()) k++
            val tag = html.substring(from, k).lowercase()
            i = e + 1
            if (tag in block) out.append('\n')
            if (!closing && tag in skip && html[e - 1] != '/') {
                val end = Regex("</$tag\\s*>", RegexOption.IGNORE_CASE).find(html, i)
                if (end != null) i = end.range.last + 1
            }
        }
        return clean(entities(out.toString()))
    }

    private val named = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "euro" to "€", "yen" to "¥", "pound" to "£", "agrave" to "à", "egrave" to "è", "eacute" to "é", "igrave" to "ì", "ograve" to "ò", "ugrave" to "ù",
        "Agrave" to "À", "Egrave" to "È", "Eacute" to "É", "Igrave" to "Ì", "Ograve" to "Ò", "Ugrave" to "Ù", "rsquo" to "’", "lsquo" to "‘", "rdquo" to "”", "ldquo" to "“", "ndash" to "–", "mdash" to "—", "hellip" to "…", "bull" to "•", "middot" to "·", "deg" to "°", "times" to "×", "rarr" to "→", "ordm" to "º",
        "ouml" to "ö", "uuml" to "ü", "auml" to "ä", "ccedil" to "ç", "ntilde" to "ñ", "omacr" to "ō", "umacr" to "ū")
    fun entities(s: String): String = Regex("&(#x?[0-9A-Fa-f]{1,6}|[A-Za-z]{2,8});").replace(s) { m ->
        val e = m.groupValues[1]
        if (e[0] != '#') named[e] ?: if (e in setOf("zwnj", "zwj", "shy", "ensp", "emsp", "thinsp")) " " else m.value
        else (if (e[1] == 'x' || e[1] == 'X') e.drop(2).toIntOrNull(16) else e.drop(1).toIntOrNull())?.takeIf { Character.isValidCodePoint(it) && it >= 32 }?.let { String(Character.toChars(it)) } ?: " "
    }

    private val invisible = Regex("[\\u00a0\\u00ad\\u034f\\u180e\\u2000-\\u200f\\u2028-\\u202f\\u205f-\\u2064\\u3000\\ufeff\\t ]+")
    private val url = Regex("[(<\\[]?\\s*https?://\\S+\\s*[)>\\]]?")
    fun clean(s: String): String = s.lineSequence().map { invisible.replace(url.replace(invisible.replace(it, " "), " "), " ").trim('|', '*', ' ') }.filter { it.isNotEmpty() }.joinToString("\n")
}

/** Date e ore scritte da siti diversi, in italiano, inglese e giapponese. */
object Dates {
    class Day(val range: IntRange, val date: LocalDate)
    class Hour(val range: IntRange, val time: LocalTime, val plus: Int, val shown: String)

    private val months = listOf("gennaio gen january jan", "febbraio feb february", "marzo mar march", "aprile apr april", "maggio mag may", "giugno giu june jun", "luglio lug july jul", "agosto ago august aug", "settembre set sett september sep sept", "ottobre ott october oct", "novembre nov november", "dicembre dic december dec")
        .flatMapIndexed { i, l -> l.split(' ').map { it to i + 1 } }.toMap()
    private val word = months.keys.sortedByDescending { it.length }.joinToString("|")
    private val iso = Regex("(?<!\\d)(20\\d\\d)\\s?[-/.年]\\s?(\\d{1,2})\\s?[-/.月]\\s?(\\d{1,2})(?!\\d)")
    private val number = Regex("(?<![\\d/.-])(\\d{1,2})(?:/(\\d{1,2})/(20\\d\\d|\\d\\d)|[.-](\\d{1,2})[.-](20\\d\\d))(?![\\d/])")
    private val dayFirst = Regex("(?i)(?<!\\d)(\\d{1,2})(?:st|nd|rd|th|º|°)?[,.]?\\s+(?:de |di |of )?($word)\\b\\.?,?(?:\\s+(?:de |del )?(20\\d\\d))?")
    // Nelle foto punto e virgola si confondono e gli spazi spariscono: "Mar.3,2027", "Mar, 3. 2027".
    private val monthFirst = Regex("(?i)\\b($word)(?:\\.\\s*|\\s+|,\\s?(?=\\d{1,2}\\s?[,.]?\\s?20\\d\\d))(\\d{1,2})(?:st|nd|rd|th)?\\b(?!:)(?:(?:\\s?[,.]\\s*|\\s+)(20\\d\\d)(?!\\d))?")

    /** Senza anno vale la prima volta che quel giorno arriva dopo [after], di solito la data della mail. */
    fun days(s: String, after: LocalDate): List<Day> {
        val out = mutableListOf<Day>()
        fun add(m: MatchResult, y: String, mo: Int?, d: String) {
            if (mo == null || out.any { it.range.first <= m.range.last && m.range.first <= it.range.last }) return
            try {
                val date = if (y.isEmpty()) LocalDate.of(after.year, mo, d.toInt()).let { if (it < after.minusDays(1)) it.plusYears(1) else it } else LocalDate.of(if (y.length == 2) 2000 + y.toInt() else y.toInt(), mo, d.toInt())
                out += Day(m.range, date)
            } catch (_: DateTimeException) { }
        }
        iso.findAll(s).forEach { m -> add(m, m.groupValues[1], m.groupValues[2].toInt(), m.groupValues[3]) }
        number.findAll(s).forEach { m ->
            val g = m.groupValues; val b = g[2].ifEmpty { g[4] }.toInt(); val y = g[3].ifEmpty { g[5] }
            if (b > 12) add(m, y, g[1].toInt(), b.toString()) else add(m, y, b, g[1])
        }
        dayFirst.findAll(s).forEach { m -> add(m, m.groupValues[3], months[m.groupValues[2].lowercase()], m.groupValues[1]) }
        monthFirst.findAll(s).forEach { m -> add(m, m.groupValues[3], months[m.groupValues[1].lowercase()], m.groupValues[2]) }
        return out.sortedBy { it.range.first }
    }

    private val clock = Regex("(?i)(?<![\\d:])(\\d{1,2}):(\\d{2})(?::\\d{2})?(?!\\d)\\s*(am|pm|a\\.m\\.|p\\.m\\.)?(?:\\s*\\(?\\+\\s?(\\d)\\b)?|(?<![\\d:.,])(\\d{1,2})\\s*(am|pm|a\\.m\\.|p\\.m\\.)(?![a-z])|(?<!\\d)(\\d{1,2})時(?:(\\d{1,2})分)?|\\b(?:alle|ore)\\s+(\\d{1,2})\\.(\\d{2})(?!\\d)")
    fun hours(s: String): List<Hour> = clock.findAll(s).mapNotNull { m ->
        val g = m.groupValues
        var h = listOf(g[1], g[5], g[7], g[9]).first { it.isNotEmpty() }.toInt(); val min = listOf(g[2], g[8], g[10]).firstOrNull { it.isNotEmpty() }?.toInt() ?: 0
        val half = g[3].ifEmpty { g[6] }.lowercase()
        if (half.startsWith("p") && h < 12) h += 12 else if (half.startsWith("a") && h == 12) h = 0
        if (h > 24 || min > 59) null else Hour(m.range, LocalTime.of(h % 24, min), g[4].toIntOrNull() ?: 0, "%02d:%02d".format(java.util.Locale.ROOT, h, min))
    }.toList()
}
