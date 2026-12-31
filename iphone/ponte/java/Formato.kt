// String.format come in Java: solo le forme che l'app usa (%d %s %f %x %c %% con riempimento, segno e migliaia).
package ponte

import java.util.Locale

private val commaLands = "it es fr de pt nl da sv nb no nn fi pl cs sk sl hr sr hu ro bg ru uk el tr id vi ca eu lt lv et is".split(' ').toSet()
private val spaceLands = "fr pl cs sk ru uk bg hu fi sv nb no nn lt lv et".split(' ').toSet()
internal fun decimalMark(l: Locale) = if (l.language in commaLands) ',' else '.'
internal fun thousandsMark(l: Locale) = if (l.language in spaceLands) '\u00A0' else if (l.language in commaLands) '.' else ','

fun String.format(vararg args: Any?): String = formatted(Locale.getDefault(), this, args)
fun String.format(l: Locale?, vararg args: Any?): String = formatted(l ?: Locale.ROOT, this, args)
fun String.Companion.format(s: String, vararg args: Any?): String = formatted(Locale.getDefault(), s, args)
fun String.Companion.format(l: Locale?, s: String, vararg args: Any?): String = formatted(l ?: Locale.ROOT, s, args)

private fun formatted(l: Locale, p: String, args: Array<out Any?>): String {
    val out = StringBuilder(p.length + 16); var i = 0; var next = 0
    while (i < p.length) {
        val c = p[i++]; if (c != '%') { out.append(c); continue }
        val from = i; while (i < p.length && p[i] in '0'..'9') i++
        var at = -1; if (i < p.length && p[i] == '$' && i > from) { at = p.substring(from, i).toInt() - 1; i++ } else i = from
        var left = false; var zero = false; var group = false; var plus = false; var space = false
        flags@ while (i < p.length) { when (p[i]) { '-' -> left = true; '0' -> zero = true; ',' -> group = true; '+' -> plus = true; ' ' -> space = true; else -> break@flags }; i++ }
        var width = 0; while (i < p.length && p[i] in '0'..'9') width = width * 10 + (p[i++] - '0')
        var prec = -1; if (i < p.length && p[i] == '.') { i++; prec = 0; while (i < p.length && p[i] in '0'..'9') prec = prec * 10 + (p[i++] - '0') }
        val k = p.getOrNull(i++) ?: throw IllegalArgumentException("Conversion = '%'")
        if (k == '%') { out.append(fit("%", width, left)); continue }
        if (k == 'n') { out.append('\n'); continue }
        val a = (if (at >= 0) at else next++).let { if (it >= args.size) throw IllegalArgumentException("Format specifier '%$k'") else args[it] }
        fun wrong(): Nothing = throw IllegalArgumentException("$k != ${a?.let { it::class.simpleName }}")
        /** Il segno sta davanti agli zeri di riempimento. */
        fun signed(neg: Boolean, body: String): String { val s = if (neg) "-" else if (plus) "+" else if (space) " " else ""; return if (zero) s + body.padStart(width - s.length, '0') else fit(s + body, width, left) }
        out.append(when (k) {
            's', 'S' -> fit((a?.toString() ?: "null").let { if (prec >= 0) it.take(prec) else it }.let { if (k == 'S') it.uppercase() else it }, width, left)
            'c' -> fit(if (a is Char) a.toString() else if (a is Int) Character.toChars(a).concatToString() else if (a == null) "null" else wrong(), width, left)
            'b' -> fit((a as? Boolean ?: (a != null)).toString(), width, left)
            'd' -> when (a) { null -> fit("null", width, left); is Int, is Long, is Short, is Byte -> (a as Number).toLong().let { n -> signed(n < 0, n.toString().removePrefix("-").let { if (group) grouped(it, l) else it }) }; else -> wrong() }
            'x', 'X' -> { val h = when (a) { is Byte -> a.toUByte().toString(16); is Short -> a.toUShort().toString(16); is Int -> a.toUInt().toString(16); is Long -> a.toULong().toString(16); null -> "null"; else -> wrong() }; (if (zero) h.padStart(width, '0') else fit(h, width, left)).let { if (k == 'X') it.uppercase() else it } }
            'f' -> when (a) {
                null -> fit("null", width, left)
                is Double, is Float -> {
                    // Float: Java parte dalle cifre che il numero mostra, non da quelle nascoste.
                    val d = (a as Number).toDouble(); val shown = if (a is Float) a.toString() else d.toString()
                    if (d.isNaN()) fit("NaN", width, left) else if (d.isInfinite()) fit(if (d < 0) "-Infinity" else if (plus) "+Infinity" else "Infinity", width, left)
                    else { val (whole, rest) = rounded(shown.removePrefix("-"), if (prec < 0) 6 else prec); signed(shown.startsWith("-"), (if (group) grouped(whole, l) else whole) + if (rest.isEmpty()) "" else decimalMark(l) + rest) }
                }
                else -> wrong()
            }
            else -> throw IllegalArgumentException("Conversion = '$k'")
        })
    }
    return out.toString()
}
private fun fit(s: String, width: Int, left: Boolean) = if (left) s.padEnd(width) else s.padStart(width)
private fun grouped(s: String, l: Locale): String { val m = thousandsMark(l); val b = StringBuilder(); s.forEachIndexed { i, c -> if (i > 0 && (s.length - i) % 3 == 0) b.append(m); b.append(c) }; return b.toString() }

/** Arrotonda le cifre scritte di un numero positivo, la metà verso l'alto. */
internal fun rounded(shown: String, digits: Int): Pair<String, String> {
    val e = shown.indexOfAny(charArrayOf('E', 'e')); val exp = if (e < 0) 0 else shown.substring(e + 1).toInt(); val m = if (e < 0) shown else shown.substring(0, e)
    val dot = m.indexOf('.'); val all = m.replace(".", ""); var point = (if (dot < 0) m.length else dot) + exp
    val d = StringBuilder(all); while (point < 0) { d.insert(0, '0'); point++ }; if (point == 0) { d.insert(0, '0'); point = 1 }
    while (d.length < point + digits) d.append('0')
    val up = d.length > point + digits && d[point + digits] >= '5'; d.setLength(point + digits)
    if (up) { var i = d.length - 1; while (i >= 0 && d[i] == '9') d[i--] = '0'; if (i >= 0) d[i] = d[i] + 1 else { d.insert(0, '1'); point++ } }
    return d.substring(0, point).trimStart('0').ifEmpty { "0" } to d.substring(point)
}
