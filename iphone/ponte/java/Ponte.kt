// Ciò che su Android si usa senza dichiararlo (System, Math, String.format, synchronized…). Il progetto iPhone aggiunge "import ponte.*" a ogni file dell'app quando lo copia.
@file:OptIn(ExperimentalNativeApi::class, ExperimentalForeignApi::class, ExperimentalUuidApi::class)
package ponte

import java.io.InputStream
import java.nio.charset.Charset
import java.util.Locale
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.cinterop.ExperimentalForeignApi
import kotlin.experimental.ExperimentalNativeApi
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.pow as power
import kotlin.native.identityHashCode
import kotlin.reflect.KClass
import kotlin.time.Clock
import kotlin.time.TimeSource
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.atomicfu.locks.synchronized as held

typealias Volatile = kotlin.concurrent.Volatile
typealias Charsets = java.nio.charset.StandardCharsets

/** Di quanti millisecondi è spostato l'orologio dell'app: sempre zero, tranne quando una costruzione di prova fotografa le pagine come se fosse mattina. */
internal var spostato = 0L

object System {
    private val start = TimeSource.Monotonic.markNow()
    fun currentTimeMillis(): Long = Clock.System.now().toEpochMilliseconds() + spostato
    fun nanoTime(): Long = start.elapsedNow().inWholeNanoseconds
    fun getProperty(name: String): String? = if (name == "java.io.tmpdir") "build/tmp" else null
}

object Math {
    fun toRadians(d: Double) = d / 180.0 * PI
    fun toDegrees(r: Double) = r * 180.0 / PI
    fun abs(d: Double) = kotlin.math.abs(d)
    fun abs(n: Int) = kotlin.math.abs(n)
    fun abs(n: Long) = kotlin.math.abs(n)
    fun max(a: Int, b: Int) = maxOf(a, b)
    fun min(a: Int, b: Int) = minOf(a, b)
    fun max(a: Double, b: Double) = kotlin.math.max(a, b)
    fun min(a: Double, b: Double) = kotlin.math.min(a, b)
    /** Come in Java: la metà va sempre verso l'alto. */
    fun round(d: Double): Long = if (d.isNaN()) 0 else floor(d + .5).let { if (it - d > .5) it - 1 else it }.toLong()
    fun round(f: Float): Int = if (f.isNaN()) 0 else floor(f.toDouble() + .5).toInt()
    fun floorMod(a: Int, b: Int) = a.mod(b)
    fun floorMod(a: Long, b: Long) = a.mod(b)
    fun floorMod(a: Long, b: Int): Int = a.mod(b)
    fun floorDiv(a: Int, b: Int) = a.floorDiv(b)
    fun floorDiv(a: Long, b: Long) = a.floorDiv(b)
    fun pow(a: Double, b: Double) = a.power(b)
    fun sqrt(d: Double) = kotlin.math.sqrt(d)
    fun sin(d: Double) = kotlin.math.sin(d)
    fun cos(d: Double) = kotlin.math.cos(d)
    fun tan(d: Double) = kotlin.math.tan(d)
    fun atan2(y: Double, x: Double) = kotlin.math.atan2(y, x)
    fun hypot(x: Double, y: Double) = kotlin.math.hypot(x, y)
    fun ceil(d: Double) = kotlin.math.ceil(d)
    fun floor(d: Double) = kotlin.math.floor(d)
    const val PI = kotlin.math.PI
}

object Integer {
    const val MAX_VALUE = Int.MAX_VALUE
    fun signum(n: Int) = if (n > 0) 1 else if (n < 0) -1 else 0
    fun parseInt(s: String) = s.toInt()
    fun toHexString(n: Int) = n.toUInt().toString(16)
}

object Character {
    fun isValidCodePoint(c: Int) = c in 0..0x10FFFF
    fun toChars(c: Int): CharArray = if (c < 0x10000) charArrayOf(c.toChar()) else charArrayOf(Char(0xD800 + ((c - 0x10000) shr 10)), Char(0xDC00 + ((c - 0x10000) and 0x3FF)))
    fun charCount(c: Int) = if (c >= 0x10000) 2 else 1
}
fun String.codePointAt(i: Int): Int = this[i].let { h -> if (h.isHighSurrogate() && i + 1 < length && this[i + 1].isLowSurrogate()) 0x10000 + ((h.code - 0xD800) shl 10) + (this[i + 1].code - 0xDC00) else h.code }

object Thread { fun sleep(ms: Long) = pause(ms) }
open class SecurityException(message: String? = null) : RuntimeException(message)

// ---------------- un lavoro per volta, come "synchronized" di Android: ogni oggetto ha la sua serratura, e chi ce l'ha già può riprenderla
private val registry = SynchronizedObject()
private val locks = HashMap<Int, MutableList<Pair<Any, SynchronizedObject>>>()
/** Le serrature non si buttano: gli oggetti usati così sono una decina e vivono quanto l'app. */
@PublishedApi internal fun lockOf(o: Any): SynchronizedObject = o as? SynchronizedObject ?: held(registry) { val l = locks.getOrPut(o.identityHashCode()) { mutableListOf() }; l.firstOrNull { it.first === o }?.second ?: SynchronizedObject().also { l += o to it } }
inline fun <T> synchronized(o: Any, block: () -> T): T = held(lockOf(o), block)

internal class LockedList<T>(private val by: MutableList<T>) : AbstractMutableList<T>() {
    private val lock = SynchronizedObject()
    override val size get() = held(lock) { by.size }
    override fun get(index: Int): T = held(lock) { by[index] }
    override fun add(index: Int, element: T) = held(lock) { by.add(index, element) }
    override fun removeAt(index: Int): T = held(lock) { by.removeAt(index) }
    override fun set(index: Int, element: T): T = held(lock) { by.set(index, element) }
    override fun clear() = held(lock) { by.clear() }
}

/** Numeri presi da chi genera i codici unici, che usa la sorgente sicura del telefono: si scartano i due byte con dentro bit fissi. */
internal fun randomBytes(n: Int): ByteArray { val out = ByteArray(n); var i = 0; while (i < n) for ((k, b) in Uuid.random().toByteArray().withIndex()) if (k != 6 && k != 8 && i < n) out[i++] = b; return out }

// ---------------- file dentro l'app
class Class<T : Any>(private val of: KClass<T>) {
    val simpleName: String get() = of.simpleName ?: ""
    val kotlin: KClass<T> get() = of
    fun getResourceAsStream(name: String): InputStream? = resource(name.removePrefix("/"))
}
val <T : Any> KClass<T>.java: Class<T> get() = Class(this)

// ---------------- testi
fun String.toByteArray(c: Charset = Charsets.UTF_8): ByteArray = c.encode(this)
fun String(b: ByteArray, c: Charset = Charsets.UTF_8): String = c.decode(b, 0, b.size)
fun String(b: ByteArray, off: Int, n: Int, c: Charset = Charsets.UTF_8): String = c.decode(b, off, n)
fun String(b: CharArray, off: Int, n: Int): String = b.concatToString(off, off + n)
fun String(b: CharArray): String = b.concatToString()
fun ByteArray.toString(c: Charset): String = c.decode(this, 0, size)
fun String.lowercase(l: Locale): String = lowercase()
fun String.uppercase(l: Locale): String = uppercase()
fun Char.lowercase(l: Locale): String = lowercase()
fun Char.uppercase(l: Locale): String = uppercase()
fun Char.titlecase(l: Locale): String = titlecase()
fun ByteArray.inputStream(): java.io.ByteArrayInputStream = java.io.ByteArrayInputStream(this)
fun ByteArray.inputStream(off: Int, n: Int): java.io.ByteArrayInputStream = java.io.ByteArrayInputStream(this, off, n)
fun String.byteInputStream(c: Charset = Charsets.UTF_8) = toByteArray(c).inputStream()

