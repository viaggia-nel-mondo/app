// La stessa rete di Android (okhttp3) sopra quella di iPhone: solo ciò che l'app usa. La richiesta vera la fa ponte.exchange.
package okhttp3

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit
import kotlin.concurrent.Volatile
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch

class Headers internal constructor(internal val all: List<Pair<String, String>>) {
    operator fun get(name: String): String? = all.lastOrNull { it.first.equals(name, true) }?.second
    fun values(name: String): List<String> = all.filter { it.first.equals(name, true) }.map { it.second }
}

/** Un indirizzo http o https, con i caratteri particolari già scritti nella forma che i server capiscono. */
class HttpUrl private constructor(val scheme: String, val host: String, val port: Int, val encodedPath: String, val encodedQuery: String?, private val fragment: String?) {
    val isHttps get() = scheme == "https"
    val query: String? get() = encodedQuery?.let { plain(it) }
    fun queryParameter(name: String): String? = encodedQuery?.split('&')?.firstOrNull { plain(it.substringBefore('=')) == name }?.let { if ('=' in it) plain(it.substringAfter('=')) else null }
    private fun plain(s: String) = java.net.URLDecoder.decode(s)
    fun newBuilder() = Builder(this)
    fun resolve(link: String): HttpUrl? {
        val l = link.trim(); val root = scheme + "://" + host + (if (port == usual(scheme)) "" else ":$port")
        return when {
            Regex("[A-Za-z][A-Za-z0-9+.-]*:.*").matches(l) -> of(l); l.startsWith("//") -> of("$scheme:$l"); l.startsWith("/") -> of(root + l)
            l.isEmpty() || l.startsWith("#") -> this; l.startsWith("?") -> of(root + encodedPath + l); else -> of(root + encodedPath.substringBeforeLast('/') + "/" + l)
        }
    }
    override fun toString() = scheme + "://" + (if (':' in host) "[$host]" else host) + (if (port == usual(scheme)) "" else ":$port") + encodedPath + (encodedQuery?.let { "?$it" } ?: "") + (fragment?.let { "#$it" } ?: "")
    override fun equals(other: Any?) = other is HttpUrl && other.toString() == toString()
    override fun hashCode() = toString().hashCode()

    class Builder internal constructor(private val u: HttpUrl) {
        private var q = u.encodedQuery
        fun query(s: String?) = apply { q = s?.let { safe(it, QUERY) } }
        fun build() = HttpUrl(u.scheme, u.host, u.port, u.encodedPath, q, u.fragment)
    }
    companion object {
        private const val PATH = " \"<>^`{}|\\?#"; private const val QUERY = " \"'<>#"
        private fun usual(scheme: String) = if (scheme == "https") 443 else 80
        private fun safe(s: String, no: String): String {
            if (s.all { it.code in 33..126 && it !in no }) return s; val out = StringBuilder()
            for (b in s.encodeToByteArray()) { val v = b.toInt() and 255; if (v in 33..126 && v.toChar() !in no) out.append(v.toChar()) else out.append('%').append(v.toString(16).uppercase().padStart(2, '0')) }
            return out.toString()
        }
        /** Toglie i "." e i ".." dal percorso. */
        private fun tidy(p: String): String { val out = ArrayList<String>(); val l = p.split('/').drop(1); l.forEachIndexed { i, s -> val last = i == l.lastIndex; if (s == ".") { if (last) out += "" } else if (s == "..") { if (out.isNotEmpty()) out.removeAt(out.lastIndex); if (last) out += "" } else out += s }; return "/" + out.joinToString("/") }
        internal fun of(text: String): HttpUrl? {
            val s = text.trim(); val scheme = s.substringBefore("://", "").lowercase(); if (scheme != "http" && scheme != "https") return null
            val rest = s.substring(scheme.length + 3); val e = rest.indexOfAny(charArrayOf('/', '\\', '?', '#')).let { if (it < 0) rest.length else it }
            val a = rest.substring(0, e).substringAfterLast('@'); val v6 = a.startsWith("["); val host = (if (v6) a.substring(1).substringBefore(']') else a.substringBefore(':')).lowercase(); val port = (if (v6) a.substringAfter(']') else a.substring(a.indexOf(':').let { if (it < 0) a.length else it })).removePrefix(":")
            if (host.isEmpty() || host.any { it <= ' ' || it in "\"<>#%/\\?@[]^`{|}" }) return null
            val n = if (port.isEmpty()) usual(scheme) else port.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            val tail = rest.substring(e); val hash = tail.indexOf('#'); val body = if (hash < 0) tail else tail.substring(0, hash); val ask = body.indexOf('?')
            val path = (if (ask < 0) body else body.substring(0, ask)).replace('\\', '/').ifEmpty { "/" }
            return HttpUrl(scheme, ponte.asciiHost(host), n, tidy(safe(path, PATH)), if (ask < 0) null else safe(body.substring(ask + 1), QUERY), if (hash < 0) null else safe(tail.substring(hash + 1), ""))
        }
        fun String.toHttpUrlOrNull(): HttpUrl? = of(this)
        fun String.toHttpUrl(): HttpUrl = of(this) ?: throw IllegalArgumentException("Expected URL scheme 'http' or 'https'")
    }
}

class MediaType private constructor(private val text: String) {
    val type get() = text.substringBefore('/').trim().lowercase()
    val subtype get() = text.substringAfter('/').substringBefore(';').trim().lowercase()
    fun charset(or: Charset? = null): Charset? = Regex("charset=\"?([^\";\\s]+)", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.let { try { Charset.forName(it) } catch (_: IllegalArgumentException) { null } } ?: or
    override fun toString() = text
    companion object {
        fun String.toMediaType(): MediaType = toMediaTypeOrNull() ?: throw IllegalArgumentException("No subtype found for: \"$this\"")
        fun String.toMediaTypeOrNull(): MediaType? = if (Regex("[^\\s/;]+/[^\\s/;]+.*").matches(trim())) MediaType(trim()) else null
    }
}

open class RequestBody internal constructor(internal val type: MediaType?, internal val bytes: ByteArray) {
    fun contentType() = type
    fun contentLength() = bytes.size.toLong()
    companion object {
        fun String.toRequestBody(type: MediaType? = null) = RequestBody(type, encodeToByteArray())
        fun ByteArray.toRequestBody(type: MediaType? = null) = RequestBody(type, this)
    }
}
class FormBody private constructor(text: String) : RequestBody(with(MediaType) { "application/x-www-form-urlencoded".toMediaType() }, text.encodeToByteArray()) {
    class Builder {
        private val l = ArrayList<String>()
        private fun code(s: String) = java.net.URLEncoder.encode(s).replace("+", "%20")
        fun add(k: String, v: String) = apply { l += code(k) + "=" + code(v) }
        fun build() = FormBody(l.joinToString("&"))
    }
}

class Request internal constructor(val url: HttpUrl, val method: String, val headers: Headers, val body: RequestBody?) {
    fun header(name: String): String? = headers[name]
    fun newBuilder() = Builder().also { b -> b.url = url; b.method = method; b.body = body; b.list += headers.all }
    class Builder {
        internal var url: HttpUrl? = null; internal var method = "GET"; internal var body: RequestBody? = null; internal val list = ArrayList<Pair<String, String>>()
        fun url(s: String) = url(with(HttpUrl) { s.toHttpUrl() })
        fun url(u: HttpUrl) = apply { url = u }
        fun header(k: String, v: String) = apply { check(k, v); removeHeader(k); list += k to v }
        fun addHeader(k: String, v: String) = apply { check(k, v); list += k to v }
        fun removeHeader(k: String) = apply { list.removeAll { it.first.equals(k, true) } }
        fun cacheControl(c: CacheControl) = header("Cache-Control", c.toString())
        fun get() = apply { method = "GET"; body = null }
        fun head() = apply { method = "HEAD"; body = null }
        fun post(b: RequestBody) = apply { method = "POST"; body = b }
        fun patch(b: RequestBody) = apply { method = "PATCH"; body = b }
        fun put(b: RequestBody) = apply { method = "PUT"; body = b }
        fun delete() = apply { method = "DELETE"; body = null }
        fun build() = Request(url ?: throw IllegalStateException("url == null"), method, Headers(list.toList()), body)
        private fun check(k: String, v: String) { v.forEachIndexed { i, c -> require(c == '\t' || c in ' '..'~') { "Unexpected char 0x${c.code.toString(16)} at $i in $k value" } } }
    }
}
class CacheControl private constructor(private val text: String) {
    override fun toString() = text
    class Builder { private val l = ArrayList<String>(); fun maxAge(n: Int, u: TimeUnit) = apply { l += "max-age=${u.toSeconds(n.toLong())}" }; fun maxStale(n: Int, u: TimeUnit) = apply { l += "max-stale=${u.toSeconds(n.toLong())}" }; fun noCache() = apply { l += "no-cache" }; fun noStore() = apply { l += "no-store" }; fun build() = CacheControl(l.joinToString(", ")) }
}

open class ResponseBody internal constructor(private val type: MediaType?, private val b: ByteArray) : Closeable {
    fun contentType() = type
    fun contentLength() = b.size.toLong()
    fun bytes(): ByteArray = b
    fun byteStream(): InputStream = java.io.ByteArrayInputStream(b)
    fun string(): String = (type?.charset() ?: java.nio.charset.StandardCharsets.UTF_8).decode(b, 0, b.size).removePrefix("\uFEFF")
    override fun close() {}
    companion object {
        fun String.toResponseBody(type: MediaType? = null) = ResponseBody(type, encodeToByteArray())
        fun ByteArray.toResponseBody(type: MediaType? = null) = ResponseBody(type, this)
    }
}
class Response internal constructor(val request: Request, val code: Int, val message: String, val headers: Headers, val body: ResponseBody) : Closeable {
    val isSuccessful get() = code in 200..299
    fun header(name: String, or: String? = null): String? = headers[name] ?: or
    fun newBuilder() = Builder(this)
    override fun close() = body.close()
    class Builder internal constructor(private val r: Response) {
        private var body = r.body; private val list = ArrayList(r.headers.all)
        fun removeHeader(k: String) = apply { list.removeAll { it.first.equals(k, true) } }
        fun header(k: String, v: String) = apply { removeHeader(k); list += k to v }
        fun body(b: ResponseBody) = apply { body = b }
        fun build() = Response(r.request, r.code, r.message, Headers(list.toList()), body)
    }
}

fun interface Interceptor {
    fun intercept(chain: Chain): Response
    interface Chain { fun request(): Request; fun proceed(request: Request): Response }
}
interface Callback { fun onFailure(call: Call, e: IOException); fun onResponse(call: Call, response: Response) }
class Dispatcher { var maxRequestsPerHost = 5; var maxRequests = 64 }
/** Il deposito su disco è quello di iPhone: qui restano la cartella, la misura e lo svuotamento. */
class Cache(val directory: File, val maxSize: Long) { fun evictAll() = ponte.dropNetCache(); fun delete() = evictAll() }

class Timeout internal constructor(internal var ms: Long) { fun timeout(n: Long, u: TimeUnit) = apply { ms = u.toMillis(n) } }

class Call internal constructor(private val client: OkHttpClient, private val r: Request) {
    private val limit = Timeout(client.o.call); @Volatile private var stop: (() -> Unit)? = null; @Volatile private var canceled = false
    fun request() = r
    fun timeout() = limit
    fun isCanceled() = canceled
    fun cancel() { canceled = true; stop?.invoke() }
    fun execute(): Response {
        if (canceled) throw IOException("Canceled")
        fun step(i: Int, q: Request): Response = client.o.interceptors.getOrNull(i)?.intercept(object : Interceptor.Chain { override fun request() = q; override fun proceed(request: Request) = step(i + 1, request) })
            ?: ponte.exchange(q, minOf(client.o.read, limit.ms.takeIf { it > 0 } ?: Long.MAX_VALUE), limit.ms, client.o.follow, client.o.cache) { stop = it; if (canceled) it() }
        try { return step(0, r) } catch (e: IOException) { throw if (canceled) IOException("Canceled", e) else e } finally { stop = null }
    }
    @OptIn(DelicateCoroutinesApi::class)
    fun enqueue(c: Callback) { GlobalScope.launch(Dispatchers.IO) { val a = try { execute() } catch (e: IOException) { c.onFailure(this@Call, e); return@launch }; c.onResponse(this@Call, a) } }
}

class OkHttpClient internal constructor(internal val o: Options) {
    constructor() : this(Options())
    internal data class Options(val connect: Long = 10_000, val read: Long = 10_000, val write: Long = 10_000, val call: Long = 0, val follow: Boolean = true, val cache: Cache? = null, val interceptors: List<Interceptor> = emptyList())
    val cache: Cache? get() = o.cache
    fun newBuilder() = Builder(o)
    fun newCall(r: Request) = Call(this, r)
    class Builder internal constructor(private var o: Options) {
        constructor() : this(Options())
        fun connectTimeout(n: Long, u: TimeUnit) = apply { o = o.copy(connect = u.toMillis(n)) }
        fun readTimeout(n: Long, u: TimeUnit) = apply { o = o.copy(read = u.toMillis(n)) }
        fun writeTimeout(n: Long, u: TimeUnit) = apply { o = o.copy(write = u.toMillis(n)) }
        fun callTimeout(n: Long, u: TimeUnit) = apply { o = o.copy(call = u.toMillis(n)) }
        fun followRedirects(yes: Boolean) = apply { o = o.copy(follow = yes) }
        fun followSslRedirects(yes: Boolean) = this
        fun cache(c: Cache?) = apply { o = o.copy(cache = c) }
        fun dispatcher(d: Dispatcher) = this
        fun addInterceptor(i: Interceptor) = apply { o = o.copy(interceptors = o.interceptors + i) }
        fun addNetworkInterceptor(i: Interceptor) = addInterceptor(i)
        fun build() = OkHttpClient(o)
    }
}
