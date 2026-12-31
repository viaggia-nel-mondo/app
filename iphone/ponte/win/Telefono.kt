// La parte che cambia da un sistema all'altro, per le prove che girano su questo computer.
@file:OptIn(ExperimentalForeignApi::class)
package ponte

import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.cinterop.*
import kotlinx.coroutines.*
import platform.posix.getenv
import platform.windows.GetProcAddress
import platform.windows.LoadLibraryW
import platform.windows.MultiByteToWideChar
import platform.windows.Sleep

internal fun pause(ms: Long) { if (ms > 0) Sleep(ms.toUInt()) }
/** Le prove Android girano in italiano: qui lo stesso. */
internal fun phoneLocale(): Pair<String, String> = "it" to "IT"
internal fun resource(name: String): InputStream? = File((getenv("RISORSE")?.toKString() ?: error("Manca RISORSE")) + "/" + name).takeIf { it.exists() }?.inputStream()

private val shape by lazy { GetProcAddress(LoadLibraryW("Normaliz.dll"), "NormalizeString")!!.reinterpret<CFunction<(Int, CPointer<UShortVar>?, Int, CPointer<UShortVar>?, Int) -> Int>>() }
internal fun normalized(s: String, f: java.text.Normalizer.Form): String = memScoped {
    val form = when (f) { java.text.Normalizer.Form.NFC -> 1; java.text.Normalizer.Form.NFD -> 2; java.text.Normalizer.Form.NFKC -> 5; java.text.Normalizer.Form.NFKD -> 6 }
    val room = s.length * 6 + 32; val src = allocArray<UShortVar>(s.length + 1); s.forEachIndexed { i, c -> src[i] = c.code.toUShort() }; val out = allocArray<UShortVar>(room)
    val n = shape(form, src, s.length, out, room); if (n <= 0) s else CharArray(n) { out[it].toInt().toChar() }.concatToString()
}

internal fun rareCharset(name: String): ((ByteArray) -> String)? {
    val n = name.uppercase().replace("_", "-"); val page = when { n == "SHIFT-JIS" || n == "SJIS" || n == "WINDOWS-31J" -> 932; n == "EUC-JP" -> 20932; n == "ISO-2022-JP" -> 50220; n == "GB2312" || n == "GBK" -> 936; n == "BIG5" -> 950; n == "KOI8-R" -> 20866
        n == "UTF-16LE" || n == "UTF-16" -> 1200; n.startsWith("WINDOWS-125") -> n.removePrefix("WINDOWS-").toIntOrNull(); n.startsWith("ISO-8859-") -> n.removePrefix("ISO-8859-").toIntOrNull()?.let { 28590 + it }; else -> null } ?: return null
    return { b -> if (b.isEmpty()) "" else if (page == 1200) CharArray(b.size / 2) { ((b[2 * it].toInt() and 255) or (b[2 * it + 1].toInt() and 255 shl 8)).toChar() }.concatToString() else memScoped { b.usePinned { p -> val out = allocArray<UShortVar>(b.size + 1); val k = MultiByteToWideChar(page.toUInt(), 0u, p.addressOf(0), b.size, out, b.size); CharArray(k) { out[it].toInt().toChar() }.concatToString() } } }
}
internal fun asciiHost(h: String) = h
internal fun dropNetCache() {}

/** I server finti delle prove: a ogni porta la sua risposta. */
internal object Finti {
    private val all = HashMap<Int, (okhttp3.Request) -> okhttp3.Response>(); private val lock = Any()
    fun put(port: Int, f: (okhttp3.Request) -> okhttp3.Response) { synchronized(lock) { all[port] = f } }
    fun drop(port: Int) { synchronized(lock) { all.remove(port) } }
    fun of(port: Int) = synchronized(lock) { all[port] }
    fun answer(r: okhttp3.Request, code: Int, head: List<Pair<String, String>>, b: ByteArray) = okhttp3.Response(r, code, "", okhttp3.Headers(head), okhttp3.ResponseBody(null, b))
}
/** Le prove che girano qui non usano internet: rispondono solo i server finti, con le stesse attese e gli stessi errori di una rete vera. */
@OptIn(DelicateCoroutinesApi::class)
internal fun exchange(r: okhttp3.Request, idle: Long, all: Long, follow: Boolean, cache: okhttp3.Cache?, live: (() -> Unit) -> Unit): okhttp3.Response {
    if (r.url.host != "127.0.0.1") throw java.net.UnknownHostException("rete spenta nelle prove")
    val f = Finti.of(r.url.port) ?: throw java.net.ConnectException("Connection refused"); val done = CompletableDeferred<okhttp3.Response>()
    live { done.completeExceptionally(IOException("Canceled")) }
    GlobalScope.launch(Dispatchers.IO) { try { pause(20); done.complete(f(r)) } catch (e: Throwable) { done.completeExceptionally(e) } }
    return runBlocking { withTimeoutOrNull(if (all > 0) minOf(idle, all) else idle) { done.await() } } ?: throw if (all in 1..idle) java.io.InterruptedIOException("timeout") else java.net.SocketTimeoutException("timeout")
}
/** Windows conosce un nome solo per ogni fuso: gli altri si cercano tra quelli con le stesse ore. */
internal fun timeZone(id: String): kotlinx.datetime.TimeZone = try { kotlinx.datetime.TimeZone.of(id) } catch (e: Exception) {
    twins[id]?.firstNotNullOfOrNull { try { kotlinx.datetime.TimeZone.of(it) } catch (_: Exception) { null } } ?: throw e
}
private val twins by lazy { HashMap<String, List<String>>().also { m -> File(getenv("FUSI")!!.toKString()).readLines().forEach { l -> val g = l.split(' '); g.forEach { m[it] = g } } } }
internal fun currencyName(c: String): String? = c.takeIf { it.length == 3 }
