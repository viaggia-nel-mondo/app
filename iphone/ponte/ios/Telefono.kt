// La parte che cambia da un sistema all'altro: qui parla con iPhone.
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
package ponte

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import kotlinx.cinterop.*
import okhttp3.Cache
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.MediaType
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import platform.CoreFoundation.CFStringConvertEncodingToNSStringEncoding
import platform.CoreFoundation.CFStringConvertIANACharSetNameToEncoding
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.kCFStringEncodingInvalidId
import platform.Foundation.*
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.NSObject
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_time
import platform.posix.memcpy

internal fun pause(ms: Long) { if (ms > 0) NSThread.sleepForTimeInterval(ms / 1000.0) }
internal fun phoneLocale(): Pair<String, String> = NSLocale.currentLocale.let { it.languageCode to (it.countryCode ?: "") }
/** I file di dati stanno dentro l'app, in una cartella sola. */
internal val pacchetto: String by lazy { platform.posix.getenv("RISORSE")?.toKString() ?: (NSBundle.mainBundle.resourcePath + "/dati") }
internal fun resource(name: String): InputStream? = File(pacchetto, name).takeIf { it.isFile }?.inputStream()
internal fun normalized(s: String, f: java.text.Normalizer.Form): String = NSString.create(string = s).let { when (f) {
    java.text.Normalizer.Form.NFC -> it.precomposedStringWithCanonicalMapping; java.text.Normalizer.Form.NFD -> it.decomposedStringWithCanonicalMapping
    java.text.Normalizer.Form.NFKC -> it.precomposedStringWithCompatibilityMapping; java.text.Normalizer.Form.NFKD -> it.decomposedStringWithCompatibilityMapping
} }

@Suppress("UNCHECKED_CAST")
internal fun rareCharset(name: String): ((ByteArray) -> String)? {
    val ref = CFBridgingRetain(NSString.create(string = name)); val code = CFStringConvertIANACharSetNameToEncoding(ref as CFStringRef?); CFBridgingRelease(ref)
    if (code == kCFStringEncodingInvalidId) return null
    val as8 = CFStringConvertEncodingToNSStringEncoding(code); return { b -> NSString.create(b.toNSData(), as8)?.toString() ?: b.decodeToString() }
}

fun ByteArray.toNSData(): NSData = if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.convert()) }
fun NSData.toByteArray(): ByteArray { val n = length.toInt(); val out = ByteArray(n); if (n > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }; return out }

// ---------------- rete
internal fun asciiHost(h: String) = h
/** Chi segue un link corto vuole vedere il primo rimando, non arrivare in fondo. È una classe perché sul Mac il compilatore si blocca davanti a un object nato da un oggetto di iPhone. */
private class Stay : NSObject(), NSURLSessionTaskDelegateProtocol {
    override fun URLSession(session: NSURLSession, task: NSURLSessionTask, willPerformHTTPRedirection: NSHTTPURLResponse, newRequest: NSURLRequest, completionHandler: (NSURLRequest?) -> Unit) = completionHandler(null)
}
private fun plain() = NSURLSessionConfiguration.ephemeralSessionConfiguration.apply { URLCache = null; requestCachePolicy = NSURLRequestReloadIgnoringLocalCacheData; HTTPShouldSetCookies = false; HTTPCookieAcceptPolicy = NSHTTPCookieAcceptPolicy.NSHTTPCookieAcceptPolicyNever; timeoutIntervalForResource = 180.0 }
private val going by lazy { NSURLSession.sessionWithConfiguration(plain()) }
private val staying by lazy { NSURLSession.sessionWithConfiguration(plain(), Stay(), null) }
private var store: NSURLCache? = null
private var pictures: NSURLSession? = null
private val guard = Any()
private fun keeping(c: Cache): NSURLSession = synchronized(guard) {
    pictures ?: NSURLSession.sessionWithConfiguration(plain().apply { requestCachePolicy = NSURLRequestUseProtocolCachePolicy; URLCache = NSURLCache(4uL * 1024u * 1024u, c.maxSize.toULong(), NSURL.fileURLWithPath(c.directory.path)).also { store = it } }).also { pictures = it }
}
internal fun dropNetCache() { synchronized(guard) { store?.removeAllCachedResponses() } }

/** iPhone rifiuta gli indirizzi con parentesi, spazi, lettere accentate e altri segni scritti per intero. */
internal fun strict(s: String): String {
    val from = if ("://" !in s) 0 else s.indexOf('/', s.indexOf("://") + 3).let { if (it < 0) s.length else it }; val out = StringBuilder(s.substring(0, from)); var i = from
    fun hex(b: Int) { out.append('%').append("0123456789ABCDEF"[b shr 4]).append("0123456789ABCDEF"[b and 15]) }
    while (i < s.length) {
        val c = s[i]
        if (c.code > 126) { val n = if (c.isHighSurrogate() && i + 1 < s.length) 2 else 1; for (b in s.substring(i, i + n).encodeToByteArray()) hex(b.toInt() and 255); i += n; continue }
        if (c.code <= 32 || c in "{}|\\^`[]\"<>" || c == '%' && (i + 2 >= s.length || s[i + 1].digitToIntOrNull(16) == null || s[i + 2].digitToIntOrNull(16) == null)) hex(c.code) else out.append(c); i++
    }
    return out.toString()
}
/** Una richiesta alla volta su questo filo: si aspetta la risposta, come fa okhttp. [live] riceve il modo di interromperla. */
internal fun exchange(r: Request, idle: Long, all: Long, follow: Boolean, cache: Cache?, live: (() -> Unit) -> Unit): Response {
    val url = NSURL.URLWithString(strict(r.url.toString())) ?: throw IOException("Indirizzo non valido")
    val q = NSMutableURLRequest.requestWithURL(url); q.setTimeoutInterval(if (idle in 1..180_000) idle / 1000.0 else 60.0); q.setHTTPMethod(r.method)
    if (cache != null) q.setCachePolicy(NSURLRequestUseProtocolCachePolicy)
    for ((k, v) in r.headers.all) q.addValue(v, k)
    r.body?.let { b -> b.contentType()?.let { q.setValue(it.toString(), "Content-Type") }; q.setHTTPBody(b.bytes.toNSData()) }
    val done = dispatch_semaphore_create(0); var data: NSData? = null; var head: NSHTTPURLResponse? = null; var bad: NSError? = null
    val task = (if (!follow) staying else if (cache != null) keeping(cache) else going).dataTaskWithRequest(q) { d, h, e -> data = d; head = h as? NSHTTPURLResponse; bad = e; dispatch_semaphore_signal(done) }
    live { task.cancel() }; task.resume()
    if (dispatch_semaphore_wait(done, if (all > 0) dispatch_time(DISPATCH_TIME_NOW, all * 1_000_000) else DISPATCH_TIME_FOREVER) != 0L) { task.cancel(); throw InterruptedIOException("timeout") }
    bad?.let { e -> val why = e.localizedDescription; throw when (e.code) { NSURLErrorTimedOut -> java.net.SocketTimeoutException(why); NSURLErrorCancelled -> IOException("Canceled"); NSURLErrorCannotFindHost, NSURLErrorDNSLookupFailed, NSURLErrorNotConnectedToInternet -> java.net.UnknownHostException(why); NSURLErrorCannotConnectToHost, NSURLErrorNetworkConnectionLost -> java.net.ConnectException(why); else -> IOException(why) } }
    val h = head ?: throw IOException("Nessuna risposta")
    val headers = Headers(h.allHeaderFields.entries.map { "${it.key}" to "${it.value}" }); val type = with(MediaType) { headers["Content-Type"]?.toMediaTypeOrNull() }
    val last = h.URL?.absoluteString?.let { HttpUrl.of(it) } ?: r.url
    return Response(Request(last, r.method, r.headers, r.body), h.statusCode.toInt(), "", headers, ResponseBody(type, data?.toByteArray() ?: ByteArray(0)))
}

internal fun currencyName(c: String): String? = if (c in NSLocale.ISOCurrencyCodes()) NSLocale("it_IT").displayNameForKey(NSLocaleCurrencyCode, c) else null

/** iPhone conosce tutti i nomi dei fusi, anche quelli vecchi. */
internal fun timeZone(id: String) = kotlinx.datetime.TimeZone.of(id)
