package java.nio.charset

/** Un modo di scrivere i caratteri. Quelli rari li legge il telefono; un nome sconosciuto dà errore, come in Java. */
abstract class Charset internal constructor(private val name: String) {
    fun name() = name
    abstract fun encode(s: String): ByteArray
    abstract fun decode(b: ByteArray, off: Int, n: Int): String
    /** Quanti byte in fondo appartengono a un carattere non ancora finito. */
    internal open fun tail(b: ByteArray, n: Int): Int = 0
    override fun equals(other: Any?) = other is Charset && other.name == name
    override fun hashCode() = name.hashCode()
    override fun toString() = name

    companion object {
        fun forName(n: String): Charset = when (n.trim().uppercase()) {
            "UTF-8", "UTF8" -> StandardCharsets.UTF_8
            "ISO-8859-1", "LATIN1", "ISO8859-1", "ISO_8859-1", "L1" -> StandardCharsets.ISO_8859_1
            "US-ASCII", "ASCII", "ANSI_X3.4-1968" -> StandardCharsets.US_ASCII
            "WINDOWS-1252", "CP1252" -> Windows1252
            else -> { if (n.isEmpty() || n.any { it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' && it !in "-_.:+" }) throw IllegalCharsetNameException(n); ponte.rareCharset(n)?.let { read -> object : Charset(n.uppercase()) { override fun encode(s: String) = s.encodeToByteArray(); override fun decode(b: ByteArray, off: Int, n: Int) = read(b.copyOfRange(off, off + n)) } } ?: throw UnsupportedCharsetException(n) }
        }
        fun isSupported(n: String) = try { forName(n); true } catch (_: IllegalArgumentException) { false }
        fun defaultCharset() = StandardCharsets.UTF_8
    }
}
class IllegalCharsetNameException(n: String) : IllegalArgumentException(n)
class UnsupportedCharsetException(n: String) : IllegalArgumentException(n)

private class OneByte(name: String, private val limit: Int, private val high: String = "") : Charset(name) {
    override fun encode(s: String) = ByteArray(s.length) { i -> val c = s[i]; val h = if (c.code in 0..127) -1 else high.indexOf(c); (if (h >= 0) 128 + h else if (c.code < limit) c.code else '?'.code).toByte() }
    override fun decode(b: ByteArray, off: Int, n: Int): String { val o = CharArray(n) { i -> val v = b[off + i].toInt() and 255; if (v in 128 until 128 + high.length) high[v - 128] else if (v < limit) v.toChar() else '\uFFFD' }; return o.concatToString() }
}
private val Windows1252: Charset = OneByte("windows-1252", 256, "\u20AC\uFFFD\u201A\u0192\u201E\u2026\u2020\u2021\u02C6\u2030\u0160\u2039\u0152\uFFFD\u017D\uFFFD\uFFFD\u2018\u2019\u201C\u201D\u2022\u2013\u2014\u02DC\u2122\u0161\u203A\u0153\uFFFD\u017E\u0178")

object StandardCharsets {
    val UTF_8: Charset = object : Charset("UTF-8") {
        override fun encode(s: String) = s.encodeToByteArray()
        override fun decode(b: ByteArray, off: Int, n: Int) = b.decodeToString(off, off + n)
        override fun tail(b: ByteArray, n: Int): Int {
            var i = n - 1; var back = 0; while (i >= 0 && back < 3 && b[i].toInt() and 0xC0 == 0x80) { i--; back++ }
            if (i < 0) return 0; val v = b[i].toInt() and 255; val need = if (v >= 0xF0) 4 else if (v >= 0xE0) 3 else if (v >= 0xC0) 2 else 1
            return if (back + 1 < need) back + 1 else 0
        }
    }
    val ISO_8859_1: Charset = OneByte("ISO-8859-1", 256)
    val US_ASCII: Charset = OneByte("US-ASCII", 128)
}
