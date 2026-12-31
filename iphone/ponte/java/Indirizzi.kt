package java.net

import java.io.IOException
import java.io.InterruptedIOException

open class SocketException(message: String? = null) : IOException(message)
open class ConnectException(message: String? = null) : SocketException(message)
open class UnknownHostException(message: String? = null) : IOException(message)
open class SocketTimeoutException(message: String? = null) : InterruptedIOException(message)
class URISyntaxException(val input: String, reason: String) : Exception("$reason: $input")

private const val HEX = "0123456789ABCDEF"

object URLEncoder {
    fun encode(s: String, charset: String = "UTF-8"): String {
        val out = StringBuilder()
        for (b in s.encodeToByteArray()) { val v = b.toInt() and 255; val c = v.toChar(); if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in ".-*_") out.append(c) else if (c == ' ') out.append('+') else out.append('%').append(HEX[v shr 4]).append(HEX[v and 15]) }
        return out.toString()
    }
    fun encode(s: String, c: java.nio.charset.Charset): String = encode(s)
}

object URLDecoder {
    fun decode(s: String, charset: String = "UTF-8"): String {
        val out = StringBuilder(); var i = 0
        while (i < s.length) when (val c = s[i]) {
            '+' -> { out.append(' '); i++ }
            '%' -> {
                val b = ArrayList<Byte>()
                while (i < s.length && s[i] == '%') { if (i + 2 >= s.length) throw IllegalArgumentException("URLDecoder: Incomplete trailing escape (%) pattern"); val h = s.substring(i + 1, i + 3); if (h[0] !in HEX && h[0] !in "abcdef" || h[1] !in HEX && h[1] !in "abcdef") throw IllegalArgumentException("URLDecoder: Illegal hex characters in escape (%) pattern - $h"); b += h.toInt(16).toByte(); i += 3 }
                out.append(b.toByteArray().decodeToString())
            }
            else -> { out.append(c); i++ }
        }
        return out.toString()
    }
    fun decode(s: String, c: java.nio.charset.Charset): String = decode(s)
}

/** Un indirizzo spezzato nelle sue parti. Con caratteri che in un indirizzo non possono stare dà errore, come Java. */
class URI(private val s: String) {
    val scheme: String?; val rawAuthority: String?; val host: String?; val port: Int; val rawPath: String; val rawQuery: String?; val rawFragment: String?; val rawUserInfo: String?
    init {
        s.forEachIndexed { i, c -> if (c.code < 128 && (c <= ' ' || c in "\"<>\\^`{|}" || c.code == 127) || c.isWhitespace() || c.isISOControl()) throw URISyntaxException(s, "Illegal character at index $i"); if (c == '%' && (i + 2 >= s.length || s[i + 1].digitToIntOrNull(16) == null || s[i + 2].digitToIntOrNull(16) == null)) throw URISyntaxException(s, "Malformed escape pair at index $i") }
        val m = shape.matchEntire(s) ?: throw URISyntaxException(s, "Malformed")
        fun part(whole: Int, n: Int) = if (m.groups[whole] == null) null else m.groups[n]?.value ?: ""
        scheme = part(1, 2); rawAuthority = part(3, 4); rawPath = m.groupValues[5]; rawQuery = part(6, 7); rawFragment = part(8, 9)
        if (scheme != null && !name.matches(scheme)) throw URISyntaxException(s, "Illegal character in scheme name")
        val a = rawAuthority; val at = a?.lastIndexOf('@') ?: -1; rawUserInfo = if (at >= 0) a!!.substring(0, at) else null
        val hp = a?.substring(at + 1); val p = hp?.let { server.matchEntire(it) }
        host = p?.groupValues?.get(1)?.ifEmpty { null }; port = p?.groupValues?.get(2)?.toIntOrNull() ?: -1
    }
    val path: String get() = plain(rawPath)
    val query: String? get() = rawQuery?.let(::plain)
    val fragment: String? get() = rawFragment?.let(::plain)
    val authority: String? get() = rawAuthority
    private fun plain(t: String) = if ('%' in t) URLDecoder.decode(t.replace("+", "%2B")) else t
    override fun toString() = s
    override fun equals(other: Any?) = other is URI && other.s == s
    override fun hashCode() = s.hashCode()
    companion object {
        private val shape = Regex("(([^:/?#]+):)?(//([^/?#]*))?([^?#]*)(\\?([^#]*))?(#(.*))?")
        private val name = Regex("[A-Za-z][A-Za-z0-9+.-]*")
        private val server = Regex("((?:[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?\\.)*[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?\\.?|\\[[0-9A-Fa-f:.]+\\])(?::(\\d*))?")
        fun create(s: String): URI = try { URI(s) } catch (e: URISyntaxException) { throw IllegalArgumentException(e.message, e) }
    }
}
