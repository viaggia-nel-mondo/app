// File e flussi di dati, sopra okio.
package java.io

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import okio.BufferedSink
import okio.BufferedSource
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.SYSTEM
import okio.buffer

open class IOException(message: String? = null, cause: Throwable? = null) : Exception(message, cause) { constructor(cause: Throwable) : this(cause.message, cause) }
open class FileNotFoundException(message: String? = null) : IOException(message)
open class EOFException(message: String? = null) : IOException(message)
open class InterruptedIOException(message: String? = null) : IOException(message)
open class UnsupportedEncodingException(message: String? = null) : IOException(message)

/** okio ha la sua eccezione: fuori da qui l'app conosce solo quella di Java. */
internal inline fun <T> disk(block: () -> T): T = try { block() } catch (e: okio.FileNotFoundException) { throw FileNotFoundException(e.message) } catch (e: okio.IOException) { throw IOException(e.message, e) }

interface Closeable : AutoCloseable
interface Flushable { fun flush() }

abstract class InputStream : Closeable {
    abstract fun read(): Int
    fun read(b: ByteArray): Int = read(b, 0, b.size)
    open fun read(b: ByteArray, off: Int, len: Int): Int { if (len == 0) return 0; var n = 0; while (n < len) { val c = read(); if (c < 0) break; b[off + n++] = c.toByte() }; return if (n == 0) -1 else n }
    open fun available(): Int = 0
    open fun skip(n: Long): Long { var left = n; val b = ByteArray(minOf(n, 8192L).toInt().coerceAtLeast(1)); while (left > 0) { val r = read(b, 0, minOf(left, b.size.toLong()).toInt()); if (r < 0) break; left -= r }; return n - left }
    override fun close() {}
    fun readAllBytes(): ByteArray = readBytes()
    fun readBytes(): ByteArray { val out = ByteArrayOutputStream(maxOf(8192, available())); copyTo(out); return out.toByteArray() }
    fun copyTo(out: OutputStream, size: Int = 8192): Long { val b = ByteArray(size); var all = 0L; while (true) { val n = read(b, 0, b.size); if (n < 0) return all; out.write(b, 0, n); all += n } }
    fun buffered(size: Int = 8192): BufferedInputStream = this as? BufferedInputStream ?: BufferedInputStream(this, size)
    fun reader(c: Charset = StandardCharsets.UTF_8) = InputStreamReader(this, c)
    fun bufferedReader(c: Charset = StandardCharsets.UTF_8) = BufferedReader(reader(c))
}

open class ByteArrayInputStream(private val b: ByteArray, private var at: Int = 0, n: Int = b.size) : InputStream() {
    private val end = minOf(b.size, at + n); private var mark = at
    override fun read(): Int = if (at < end) b[at++].toInt() and 255 else -1
    override fun read(b: ByteArray, off: Int, len: Int): Int { if (len == 0) return 0; if (at >= end) return -1; val n = minOf(len, end - at); this.b.copyInto(b, off, at, at + n); at += n; return n }
    override fun available() = end - at
    fun mark(limit: Int) { mark = at }
    fun reset() { at = mark }
}

open class BufferedInputStream(private val from: InputStream, size: Int = 8192) : InputStream() {
    private var b = ByteArray(size); private var at = 0; private var end = 0; private var mark = -1
    private fun fill(): Boolean { if (at < end) return true; val n = from.read(b, 0, b.size); if (n <= 0) return false; mark = -1; at = 0; end = n; return true }
    /** Prende subito i byte che si potranno rileggere. */
    fun mark(limit: Int) {
        b.copyInto(b, 0, at, end); end -= at; at = 0; if (limit > b.size) b = b.copyOf(limit)
        while (end < limit) { val n = from.read(b, end, b.size - end); if (n <= 0) break; end += n }
        mark = 0
    }
    fun reset() { if (mark < 0) throw IOException("Resetting to invalid mark"); at = mark }
    override fun read(): Int = if (fill()) b[at++].toInt() and 255 else -1
    override fun read(b: ByteArray, off: Int, len: Int): Int { if (len == 0) return 0; if (at >= end && len >= this.b.size) return from.read(b, off, len); if (!fill()) return -1; val n = minOf(len, end - at); this.b.copyInto(b, off, at, at + n); at += n; return n }
    override fun available() = end - at + from.available()
    override fun close() = from.close()
}

/** Un file grande scritto dentro l'app, letto un pezzo per volta. */
internal class SourceInputStream(private val s: BufferedSource) : InputStream() {
    override fun read(): Int = disk { if (s.exhausted()) -1 else s.readByte().toInt() and 255 }
    override fun read(b: ByteArray, off: Int, len: Int): Int = if (len == 0) 0 else disk { s.read(b, off, len) }
    override fun close() = disk { s.close() }
}

abstract class OutputStream : Closeable, Flushable {
    abstract fun write(c: Int)
    fun write(b: ByteArray) = write(b, 0, b.size)
    open fun write(b: ByteArray, off: Int, len: Int) { for (i in off until off + len) write(b[i].toInt()) }
    override fun flush() {}
    override fun close() {}
    fun buffered(size: Int = 8192): OutputStream = this
    fun writer(c: Charset = StandardCharsets.UTF_8) = OutputStreamWriter(this, c)
    fun bufferedWriter(c: Charset = StandardCharsets.UTF_8) = writer(c)
}

open class ByteArrayOutputStream(size: Int = 32) : OutputStream() {
    private var b = ByteArray(size.coerceAtLeast(16)); private var n = 0
    private fun room(more: Int) { if (n + more > b.size) b = b.copyOf(maxOf(b.size * 2, n + more)) }
    override fun write(c: Int) { room(1); b[n++] = c.toByte() }
    override fun write(b: ByteArray, off: Int, len: Int) { room(len); b.copyInto(this.b, n, off, off + len); n += len }
    fun size() = n
    fun reset() { n = 0 }
    fun toByteArray(): ByteArray = b.copyOf(n)
    fun writeTo(o: OutputStream) = o.write(b, 0, n)
    fun toString(c: Charset): String = c.decode(b, 0, n)
    fun toString(name: String): String = toString(Charset.forName(name))
    override fun toString(): String = toString(StandardCharsets.UTF_8)
}

class FileDescriptor internal constructor(private val out: BufferedSink) { fun sync() = disk { out.flush() } }
class FileOutputStream(f: File, append: Boolean = false) : OutputStream() {
    private val out: BufferedSink = disk { (if (append) FileSystem.SYSTEM.appendingSink(f.at) else FileSystem.SYSTEM.sink(f.at)).buffer() }
    private var closed = false
    val fd = FileDescriptor(out)
    override fun write(c: Int) { disk { out.writeByte(c) } }
    override fun write(b: ByteArray, off: Int, len: Int) { disk { out.write(b, off, len) } }
    override fun flush() = disk { out.flush() }
    override fun close() { if (!closed) { closed = true; disk { out.close() } } }
}
class FileInputStream(f: File) : InputStream() {
    private val s = SourceInputStream(disk { FileSystem.SYSTEM.source(f.at).buffer() })
    override fun read() = s.read()
    override fun read(b: ByteArray, off: Int, len: Int) = s.read(b, off, len)
    override fun close() = s.close()
}

class OutputStreamWriter(private val out: OutputStream, private val c: Charset = StandardCharsets.UTF_8) : Closeable, Flushable {
    fun write(s: String) = out.write(c.encode(s)); fun append(s: CharSequence) = apply { write(s.toString()) }; fun newLine() = write("\n")
    override fun flush() = out.flush(); override fun close() = out.close()
}

abstract class Reader : Closeable {
    abstract fun read(b: CharArray, off: Int, len: Int): Int
    fun read(b: CharArray): Int = read(b, 0, b.size)
    open fun read(): Int { val b = CharArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].code }
    override fun close() {}
    fun readText(): String { val out = StringBuilder(); val b = CharArray(8192); while (true) { val n = read(b, 0, b.size); if (n < 0) return out.toString(); out.appendRange(b, 0, n) } }
}
class StringReader(private val s: String) : Reader() { private var at = 0; override fun read(b: CharArray, off: Int, len: Int): Int { if (at >= s.length) return -1; val n = minOf(len, s.length - at); for (i in 0 until n) b[off + i] = s[at + i]; at += n; return n } }

/** Legge a pezzi senza spezzare i caratteri lunghi più di un byte. */
class InputStreamReader(private val from: InputStream, private val c: Charset = StandardCharsets.UTF_8) : Reader() {
    private val b = ByteArray(16_384); private var kept = 0; private var text = ""; private var at = 0; private var end = false
    private fun fill(): Boolean {
        while (at >= text.length && !end) {
            val n = from.read(b, kept, b.size - kept); if (n < 0) { end = true; if (kept == 0) return false }
            val all = kept + n.coerceAtLeast(0); val whole = if (end) all else all - c.tail(b, all)
            text = c.decode(b, 0, whole); at = 0; b.copyInto(b, 0, whole, all); kept = all - whole
        }
        return at < text.length
    }
    override fun read(b: CharArray, off: Int, len: Int): Int { if (len == 0) return 0; if (!fill()) return -1; val n = minOf(len, text.length - at); for (i in 0 until n) b[off + i] = text[at + i]; at += n; return n }
    /** Fino alla fine della riga; nullo quando non c'è più niente. */
    internal fun line(): String? {
        var out: StringBuilder? = null
        while (true) {
            if (!fill()) return out?.toString()
            val from = at; while (at < text.length && text[at] != '\n' && text[at] != '\r') at++
            if (at < text.length) {
                val piece = text.substring(from, at); val cr = text[at++] == '\r'; if (cr && fill() && text[at] == '\n') at++
                return out?.append(piece)?.toString() ?: piece
            }
            out = (out ?: StringBuilder()).append(text, from, at)
        }
    }
    override fun close() = from.close()
}
class BufferedReader(private val from: Reader, size: Int = 8192) : Reader() {
    private val r = from as? InputStreamReader ?: InputStreamReader(ByteArrayInputStream(from.readText().encodeToByteArray()))
    override fun read(b: CharArray, off: Int, len: Int) = r.read(b, off, len)
    fun readLine(): String? = r.line()
    fun lineSequence(): Sequence<String> = generateSequence { r.line() }.constrainOnce()
    fun readLines(): List<String> = use { lineSequence().toList() }
    inline fun <T> useLines(block: (Sequence<String>) -> T): T = use { block(it.lineSequence()) }
    inline fun forEachLine(action: (String) -> Unit) = useLines { it.forEach(action) }
    override fun close() = r.close()
}

class File private constructor(internal val at: Path) : Comparable<File> {
    constructor(path: String) : this(path.toPath(normalize = false))
    constructor(dir: File, name: String) : this(dir.at / name)
    constructor(dir: String?, name: String) : this(if (dir == null) name.toPath() else dir.toPath() / name)
    private val meta get() = try { FileSystem.SYSTEM.metadataOrNull(at) } catch (_: okio.IOException) { null }
    val path: String get() = at.toString()
    val absolutePath: String get() = path
    val name: String get() = at.name
    val extension: String get() = name.substringAfterLast('.', "")
    val nameWithoutExtension: String get() = name.substringBeforeLast('.')
    val parentFile: File? get() = at.parent?.let { File(it) }
    val parent: String? get() = at.parent?.toString()
    val isFile get() = meta?.isRegularFile == true
    val isDirectory get() = meta?.isDirectory == true
    fun exists() = meta != null
    fun length(): Long = meta?.size ?: 0
    fun lastModified(): Long = meta?.lastModifiedAtMillis ?: 0
    fun mkdirs(): Boolean = !exists() && try { FileSystem.SYSTEM.createDirectories(at); true } catch (_: okio.IOException) { false }
    fun mkdir(): Boolean = mkdirs()
    fun delete(): Boolean = exists() && try { FileSystem.SYSTEM.delete(at); true } catch (_: okio.IOException) { false }
    fun deleteRecursively(): Boolean = try { FileSystem.SYSTEM.deleteRecursively(at); !exists() } catch (_: okio.IOException) { false }
    fun renameTo(to: File): Boolean = try { FileSystem.SYSTEM.atomicMove(at, to.at); true } catch (_: okio.IOException) { false }
    fun listFiles(): Array<File>? = FileSystem.SYSTEM.listOrNull(at)?.map { File(it) }?.toTypedArray()
    fun list(): Array<String>? = listFiles()?.map { it.name }?.toTypedArray()
    fun resolve(name: String) = File(this, name)
    fun inputStream() = FileInputStream(this)
    fun outputStream() = FileOutputStream(this)
    fun bufferedReader(c: Charset = StandardCharsets.UTF_8) = inputStream().bufferedReader(c)
    fun readBytes(): ByteArray = disk { FileSystem.SYSTEM.read(at) { readByteArray() } }
    fun readText(c: Charset = StandardCharsets.UTF_8): String = readBytes().let { c.decode(it, 0, it.size) }
    fun readLines(c: Charset = StandardCharsets.UTF_8): List<String> = bufferedReader(c).readLines()
    fun <T> useLines(c: Charset = StandardCharsets.UTF_8, block: (Sequence<String>) -> T): T = bufferedReader(c).useLines(block)
    fun writeBytes(b: ByteArray) { disk { FileSystem.SYSTEM.write(at) { write(b) } } }
    fun writeText(s: String, c: Charset = StandardCharsets.UTF_8) = writeBytes(c.encode(s))
    fun appendBytes(b: ByteArray) { disk { val s = FileSystem.SYSTEM.appendingSink(at).buffer(); try { s.write(b) } finally { s.close() } } }
    fun appendText(s: String, c: Charset = StandardCharsets.UTF_8) = appendBytes(c.encode(s))
    fun copyTo(to: File, overwrite: Boolean = false): File { if (!overwrite && to.exists()) throw IOException("The destination file already exists."); disk { FileSystem.SYSTEM.copy(at, to.at) }; return to }
    override fun compareTo(other: File) = path.compareTo(other.path)
    override fun equals(other: Any?) = other is File && other.at == at
    override fun hashCode() = at.hashCode()
    override fun toString() = path
}
