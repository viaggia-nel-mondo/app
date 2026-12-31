package it.viaggio.giappone

import it.viaggio.giappone.net.Http
import ponte.Finti
import ponte.pause

/** Il servizio finto delle prove Android. [code] 0: accetta la chiamata e non risponde. */
internal class Fake(code: Int, wait: Long = 0) : AutoCloseable {
    val port = ++last; private val n = java.util.concurrent.atomic.AtomicInteger(); val calls get() = n.get(); private var shut = false
    init { Finti.put(port) { r -> n.incrementAndGet(); pause(wait); if (code == 0) throw java.io.EOFException("unexpected end of stream"); Finti.answer(r, code, emptyList(), "{}".encodeToByteArray()) } }
    override fun close() { Finti.drop(port) }
    companion object { private var last = 30_000; suspend fun silence(h: Http) = Fake(503).use { try { h.get("http://127.0.0.1:${it.port}/", "Photon", 0) } catch (_: java.io.IOException) {} } }
}