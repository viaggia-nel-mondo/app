package java.time.format

import java.time.*
import java.time.temporal.TemporalAccessor
import java.util.Locale

class DateTimeParseException(message: String, val parsedString: String, val errorIndex: Int) : DateTimeException(message)

enum class TextStyle { FULL, SHORT, NARROW }

/** Giorni e mesi nelle due lingue che l'app usa. */
internal object Names {
    private val itDays = "lunedì martedì mercoledì giovedì venerdì sabato domenica".split(' ')
    private val enDays = "Monday Tuesday Wednesday Thursday Friday Saturday Sunday".split(' ')
    private val itMonths = "gennaio febbraio marzo aprile maggio giugno luglio agosto settembre ottobre novembre dicembre".split(' ')
    private val enMonths = "January February March April May June July August September October November December".split(' ')
    private fun italian(l: Locale) = l.language == "it"
    fun day(d: DayOfWeek, short: Boolean, l: Locale) = (if (italian(l)) itDays else enDays)[d.ordinal].let { if (short) it.take(3) else it }
    fun month(m: Month, short: Boolean, l: Locale) = (if (italian(l)) itMonths else enMonths)[m.ordinal].let { if (short) it.take(3) else it }
}

/** I formati scritti con le lettere, come "EEE d MMM": solo quelle che l'app usa. */
class DateTimeFormatter private constructor(private val pieces: List<Piece>, private val locale: Locale, private val zone: ZoneId?) {
    private class Piece(val letter: Char, val n: Int, val text: String = "")
    internal class Fields(val date: LocalDate?, val time: LocalTime?)

    fun withZone(z: ZoneId) = DateTimeFormatter(pieces, locale, z)
    fun withLocale(l: Locale) = DateTimeFormatter(pieces, l, zone)

    fun format(t: TemporalAccessor): String {
        val at = if (t.asDate == null && t.asTime == null) t.asInstant?.let { i -> zone?.let(i::atZone) } else null
        fun date() = (at ?: t).asDate ?: throw DateTimeException("Unsupported field: date")
        fun time() = (at ?: t).asTime ?: throw DateTimeException("Unsupported field: time")
        val out = StringBuilder()
        for (p in pieces) when (p.letter) {
            TEXT -> out.append(p.text)
            'd' -> out.pad(date().dayOfMonth, p.n)
            'M', 'L' -> date().let { if (p.n >= 3) out.append(Names.month(it.month, p.n == 3, locale)) else out.pad(it.monthValue, p.n) }
            'y', 'u' -> date().let { if (p.n == 2) out.pad(it.year.mod(100), 2) else out.pad(it.year, p.n) }
            'E' -> out.append(Names.day(date().dayOfWeek, p.n < 4, locale))
            'H' -> out.pad(time().hour, p.n)
            'h' -> out.pad((time().hour + 11) % 12 + 1, p.n)
            'm' -> out.pad(time().minute, p.n)
            's' -> out.pad(time().second, p.n)
            'S' -> out.append(time().nano.toString().padStart(9, '0').take(p.n))
        }
        return out.toString()
    }
    private fun StringBuilder.pad(v: Int, n: Int) = append(v.toString().padStart(n, '0'))

    /** Legge tutto il testo, senza lasciare niente in fondo. */
    internal fun read(s: String): Fields {
        var i = 0; var y: Int? = null; var mo: Int? = null; var d: Int? = null; var h: Int? = null; var mi = 0; var se = 0; var na = 0
        fun bad(): Nothing = throw DateTimeParseException("Text '$s' could not be parsed at index $i", s, i)
        pieces.forEachIndexed { k, p ->
            fun number(): Int {
                // Due campi attaccati, come "yyyyMMdd", hanno la larghezza scritta nel formato.
                val stuck = pieces.getOrNull(k + 1)?.letter?.let { it != TEXT } == true; val most = if (p.n >= 2 || stuck) (if (p.letter == 'y' || p.letter == 'u') maxOf(p.n, if (stuck || p.n == 2) p.n else 9) else p.n) else 19
                var e = i; while (e < s.length && e - i < most && s[e] in '0'..'9') e++
                if (e - i < p.n) bad(); return (s.substring(i, e).toIntOrNull() ?: bad()).also { i = e }
            }
            fun <T> word(all: List<T>, name: (T) -> String): Int = all.indexOfFirst { s.startsWith(name(it), i) }.also { if (it < 0) bad(); i += name(all[it]).length } + 1
            when (p.letter) {
                TEXT -> { if (!s.startsWith(p.text, i)) bad(); i += p.text.length }
                'd' -> d = number(); 'y', 'u' -> y = number().let { if (p.n == 2) 2000 + it else it }
                'M', 'L' -> mo = if (p.n >= 3) word(Month.entries) { Names.month(it, p.n == 3, locale) } else number()
                'E' -> word(DayOfWeek.entries) { Names.day(it, p.n < 4, locale) }
                'H' -> h = number(); 'm' -> mi = number(); 's' -> se = number()
                'S' -> { val t = s.substring(i, minOf(s.length, i + p.n)); if (t.length < p.n || t.any { it !in '0'..'9' }) bad(); na = t.padEnd(9, '0').toInt(); i += p.n }
                else -> bad()
            }
        }
        if (i < s.length) bad()
        return try { Fields(if (y != null && mo != null && d != null) LocalDate.of(y!!, mo!!, d!!) else null, h?.let { LocalTime.of(it, mi, se, na) }) } catch (e: DateTimeException) { throw DateTimeParseException("Text '$s' could not be parsed: ${e.message}", s, 0) }
    }

    companion object {
        private const val TEXT = '\''
        fun ofPattern(p: String): DateTimeFormatter = ofPattern(p, Locale.getDefault())
        fun ofPattern(p: String, l: Locale): DateTimeFormatter {
            val out = mutableListOf<Piece>(); var i = 0
            fun text(t: String) { val last = out.lastOrNull(); if (last?.letter == TEXT) { out.removeAt(out.size - 1); out += Piece(TEXT, 0, last.text + t) } else out += Piece(TEXT, 0, t) }
            while (i < p.length) {
                val c = p[i]
                if (c == '\'') {
                    val b = StringBuilder(); i++
                    while (true) { if (i >= p.length) throw IllegalArgumentException("Pattern ends with an incomplete string literal: $p"); if (p[i] == '\'') { if (i + 1 < p.length && p[i + 1] == '\'') { b.append('\''); i += 2; continue }; i++; break }; b.append(p[i++]) }
                    text(if (b.isEmpty()) "'" else b.toString())
                } else if (c in 'a'..'z' || c in 'A'..'Z') {
                    if (c !in "dMLyuEHhmsS") throw IllegalArgumentException("Unknown pattern letter: $c")
                    val from = i; while (i < p.length && p[i] == c) i++; out += Piece(c, i - from)
                } else { text(c.toString()); i++ }
            }
            return DateTimeFormatter(out, l, null)
        }
        val ISO_LOCAL_DATE = ofPattern("yyyy-MM-dd", Locale.ROOT)
        val ISO_DATE = ISO_LOCAL_DATE
        val BASIC_ISO_DATE = ofPattern("yyyyMMdd", Locale.ROOT)
        val ISO_LOCAL_TIME = ofPattern("HH:mm:ss", Locale.ROOT)
    }
}
