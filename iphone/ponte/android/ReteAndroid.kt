package android.net

import ponte.*

class Uri private constructor(private val text: String) {
    val scheme: String? get() = text.substringBefore(':', "").ifEmpty { null }
    val authority: String? get() = if ("://" !in text) null else text.substringAfter("://").takeWhile { it != '/' && it != '?' && it != '#' }.ifEmpty { null }
    val host: String? get() = authority?.substringAfterLast('@')?.let { if (it.startsWith("[")) it else it.substringBefore(':') }?.ifEmpty { null }
    val path: String? get() = decode(text.substringAfter("://", text.substringAfter(':')).let { if ("://" in text) it.dropWhile { c -> c != '/' } else it }.substringBefore('?').substringBefore('#'))
    val lastPathSegment: String? get() = path?.trimEnd('/')?.substringAfterLast('/')?.ifEmpty { null }
    /** Il file sul telefono a cui porta. */
    internal fun file(): String = if (scheme == "file") path!! else throw java.io.FileNotFoundException(text)
    override fun toString() = text
    override fun equals(other: Any?) = other is Uri && other.text == text
    override fun hashCode() = text.hashCode()
    companion object {
        fun parse(s: String) = Uri(s)
        internal fun of(path: String) = Uri("file://" + (if (path.startsWith("/")) "" else "/") + path.replace('\\', '/').split('/').joinToString("/") { encode(it) })
        fun encode(s: String?): String = buildString { for (b in s.orEmpty().toByteArray()) { val c = (b.toInt() and 255).toChar(); if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "_-!.~'()*") append(c) else append('%').append("0123456789ABCDEF"[c.code shr 4]).append("0123456789ABCDEF"[c.code and 15]) } }
        fun decode(s: String): String { val b = s.toByteArray(); val out = ByteArray(b.size); var n = 0; var i = 0; while (i < b.size) { val h = if (b[i] == '%'.code.toByte() && i + 2 < b.size) s0(b, i + 1).toIntOrNull(16) else null; if (h != null) { out[n++] = h.toByte(); i += 3 } else out[n++] = b[i++] }; return String(out, 0, n) }
        private fun s0(b: ByteArray, i: Int) = "${b[i].toInt().toChar()}${b[i + 1].toInt().toChar()}"
    }
}

class Network internal constructor(val networkHandle: Long)
class NetworkCapabilities internal constructor(private val up: Boolean) { fun hasCapability(c: Int) = up; companion object { const val NET_CAPABILITY_INTERNET = 12; const val NET_CAPABILITY_VALIDATED = 16 } }
/** C'è rete o non c'è: lo dice il sistema, all'inizio e a ogni cambio. */
class ConnectivityManager private constructor() {
    open class NetworkCallback { open fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) {}; open fun onLost(n: Network) {} }
    private val lock = Any(); private val all = ArrayList<NetworkCallback>(); private var net = Network(1); private var up = true
    init { rete { on -> val l = synchronized(lock) { if (on && !up) net = Network(net.networkHandle + 1); up = on; all.toList() }; l.forEach { tell(it) } } }
    private fun tell(c: NetworkCallback) { val (n, on) = synchronized(lock) { net to up }; if (on) c.onCapabilitiesChanged(n, NetworkCapabilities(true)) else c.onLost(n) }
    val activeNetwork: Network? get() = synchronized(lock) { net.takeIf { up } }
    fun getNetworkCapabilities(n: Network?): NetworkCapabilities? = if (n == null) null else NetworkCapabilities(true)
    fun registerDefaultNetworkCallback(c: NetworkCallback) { synchronized(lock) { all += c }; tell(c) }
    fun unregisterNetworkCallback(c: NetworkCallback) { synchronized(lock) { all -= c } }
    internal companion object { val one by lazy { ConnectivityManager() } }
}
