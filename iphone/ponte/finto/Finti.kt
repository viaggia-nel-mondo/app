// Il server finto delle prove quando girano dentro il finto iPhone: lì è un server vero su 127.0.0.1, così si prova anche la rete di iPhone.
@file:OptIn(ExperimentalForeignApi::class, DelicateCoroutinesApi::class)
package ponte

import kotlinx.cinterop.*
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import platform.posix.*

internal object Finti {
    private val open = HashMap<Int, Int>(); private val lock = Any()
    fun answer(r: Request, code: Int, head: List<Pair<String, String>>, b: ByteArray) = Response(r, code, "", Headers(head), ResponseBody(null, b))

    fun put(port: Int, f: (Request) -> Response) {
        val door = socket(AF_INET, SOCK_STREAM, 0); check(door >= 0) { "socket: $errno" }; flag(door, SO_REUSEADDR)
        memScoped {
            val a = alloc<sockaddr_in>(); a.sin_len = sizeOf<sockaddr_in>().convert(); a.sin_family = AF_INET.convert(); a.sin_port = ((port and 255 shl 8) or (port shr 8)).toUShort(); a.sin_addr.s_addr = 0x0100007Fu
            check(bind(door, a.ptr.reinterpret(), sizeOf<sockaddr_in>().convert()) == 0) { "bind $port: $errno" }; check(listen(door, 32) == 0) { "listen $port: $errno" }
        }
        synchronized(lock) { open[port] = door }
        GlobalScope.launch(Dispatchers.IO) {
            while (synchronized(lock) { open[port] == door }) {
                val c = memScoped { val p = alloc<pollfd>(); p.fd = door; p.events = POLLIN.convert(); p.revents = 0; if (poll(p.ptr, 1u, 50) > 0 && p.revents.toInt() and POLLIN != 0) accept(door, null, null) else -1 }
                if (c >= 0) launch { try { serve(c, port, f) } finally { close(c) } }
            }
        }
    }
    /** Da qui in poi la porta è chiusa: chi chiama trova la linea rifiutata. */
    fun drop(port: Int) { synchronized(lock) { open.remove(port) }?.let { close(it) } }

    private fun flag(s: Int, name: Int) { memScoped { val on = alloc<IntVar>(); on.value = 1; setsockopt(s, SOL_SOCKET, name, on.ptr, sizeOf<IntVar>().convert()) } }

    private fun serve(c: Int, port: Int, f: (Request) -> Response) {
        // Se chi chiama se n'è andato, scrivere dà un errore invece di chiudere tutto il programma.
        flag(c, SO_NOSIGPIPE); val piece = ByteArray(16_384); var all = ByteArray(0)
        fun more(): Boolean { val n = piece.usePinned { recv(c, it.addressOf(0), piece.size.convert(), 0) }.toInt(); if (n <= 0) return false; all += piece.copyOf(n); return true }
        fun cut() = (0..all.size - 4).firstOrNull { all[it] == 13.toByte() && all[it + 1] == 10.toByte() && all[it + 2] == 13.toByte() && all[it + 3] == 10.toByte() }
        while (cut() == null) if (!more()) return
        val at = cut()!!; val lines = all.decodeToString(0, at).split("\r\n"); val first = lines[0].split(' '); val head = lines.drop(1).map { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
        val size = head.firstOrNull { it.first.equals("Content-Length", true) }?.second?.toIntOrNull() ?: 0
        while (all.size < at + 4 + size) if (!more()) return
        val q = Request(HttpUrl.of("http://127.0.0.1:$port${first[1]}")!!, first[0], Headers(head), if (size > 0) RequestBody(null, all.copyOfRange(at + 4, at + 4 + size)) else null)
        val a = try { f(q) } catch (_: Throwable) { return } // chi lancia un errore chiude la linea senza rispondere
        val body = a.body.bytes(); val top = "HTTP/1.1 ${a.code} Prova\r\n" + a.headers.all.filter { !it.first.equals("Content-Length", true) }.joinToString("") { "${it.first}: ${it.second}\r\n" } + "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        for (b in listOf(top.encodeToByteArray(), body)) { var i = 0; while (i < b.size) { val n = b.usePinned { send(c, it.addressOf(i), (b.size - i).convert(), 0) }.toInt(); if (n <= 0) return; i += n } }
    }
}
