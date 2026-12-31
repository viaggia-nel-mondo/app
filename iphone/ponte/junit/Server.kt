// Un piccolo server finto per le prove: risponde alle chiamate senza passare da internet, con gli stessi nomi di quello usato dalle prove Android.
package com.sun.net.httpserver

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.URI

class HttpExchange internal constructor(private val r: okhttp3.Request) {
    val requestURI = URI(r.url.toString()); val requestMethod get() = r.method; val requestHeaders = Lines(r.headers.let { h -> { k: String -> h[k] } }); val responseHeaders = Lines(null)
    val requestBody get() = ByteArrayInputStream(r.body?.bytes ?: ByteArray(0)); val responseBody = ByteArrayOutputStream(); internal var code = 0
    fun sendResponseHeaders(c: Int, size: Long) { code = c }
    fun close() {}
    class Lines(private val from: ((String) -> String?)?) { internal val all = ArrayList<Pair<String, String>>(); fun add(k: String, v: String) { all += k to v }; fun set(k: String, v: String) { all.removeAll { it.first.equals(k, true) }; add(k, v) }; fun getFirst(k: String): String? = from?.invoke(k) }
}
class HttpServer private constructor(val address: InetSocketAddress) {
    var executor: Any? = null; private var handler: (HttpExchange) -> Unit = {}
    fun createContext(path: String, h: (HttpExchange) -> Unit) { handler = h }
    fun start() { ponte.Finti.put(address.port) { r -> val x = HttpExchange(r); handler(x); ponte.Finti.answer(r, x.code, x.responseHeaders.all, x.responseBody.toByteArray()) } }
    fun stop(wait: Int) { ponte.Finti.drop(address.port) }
    companion object { private var last = 40_000; fun create(a: InetSocketAddress, n: Int) = HttpServer(InetSocketAddress(a.host, ++last)) }
}