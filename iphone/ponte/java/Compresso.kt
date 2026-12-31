// File compressi (gzip e zip), con la libreria zlib che ogni telefono ha già.
@file:OptIn(ExperimentalForeignApi::class)
package java.util.zip

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.cinterop.*
import platform.zlib.*

open class ZipException(message: String? = null) : IOException(message)

private const val CHUNK = 65_536

/** Tutto insieme alla chiusura: le copie dell'app stanno comunque già in memoria. */
class GZIPOutputStream(private val out: OutputStream) : OutputStream() {
    private val kept = ByteArrayOutputStream(CHUNK); private var done = false
    override fun write(c: Int) = kept.write(c)
    override fun write(b: ByteArray, off: Int, len: Int) = kept.write(b, off, len)
    fun finish() { if (!done) { done = true; squeeze(kept.toByteArray(), out) } }
    override fun close() { finish(); out.close() }
    private fun squeeze(data: ByteArray, to: OutputStream) = memScoped {
        val z = alloc<z_stream>(); z.zalloc = null; z.zfree = null; z.opaque = null
        if (deflateInit2_(z.ptr, Z_DEFAULT_COMPRESSION, Z_DEFLATED, 15 + 16, 8, Z_DEFAULT_STRATEGY, ZLIB_VERSION, sizeOf<z_stream>().toInt()) != Z_OK) throw ZipException("deflateInit")
        try {
            val part = ByteArray(CHUNK); val src = if (data.isEmpty()) ByteArray(1) else data
            src.usePinned { s -> part.usePinned { p ->
                z.next_in = s.addressOf(0).reinterpret(); z.avail_in = data.size.convert()
                do { z.next_out = p.addressOf(0).reinterpret(); z.avail_out = CHUNK.convert(); val r = deflate(z.ptr, Z_FINISH); if (r == Z_STREAM_ERROR) throw ZipException("deflate"); to.write(part, 0, CHUNK - z.avail_out.toInt()) } while (r != Z_STREAM_END)
            } }
        } finally { deflateEnd(z.ptr) }
    }
}

/** Apre i dati un pezzo per volta, così chi legge può fermarsi se il file è troppo grande. */
open class InflaterInputStream internal constructor(private val from: InputStream, private val bits: Int) : InputStream() {
    private val z = nativeHeap.alloc<z_stream>(); private val input = ByteArray(CHUNK); private var have = 0; private var at = 0; private var end = false; private var open = true; internal var tooFar = 0; private set
    init { z.zalloc = null; z.zfree = null; z.opaque = null; z.next_in = null; z.avail_in = 0u; if (inflateInit2_(z.ptr, bits, ZLIB_VERSION, sizeOf<z_stream>().toInt()) != Z_OK) { nativeHeap.free(z); throw ZipException("inflateInit") } }
    private val one = ByteArray(1)
    override fun read(): Int = if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (!open) throw IOException("Stream closed"); if (len == 0) return 0
        while (!end) {
            if (at >= have) { have = from.read(input, 0, CHUNK); at = 0; if (have < 0) { have = 0; throw EOFException("Unexpected end of ZLIB input stream") } }
            val n = b.usePinned { o -> input.usePinned { i ->
                z.next_in = i.addressOf(at.coerceAtMost(CHUNK - 1)).reinterpret(); z.avail_in = (have - at).convert(); z.next_out = o.addressOf(off).reinterpret(); z.avail_out = len.convert()
                val r = inflate(z.ptr, Z_NO_FLUSH); at = have - z.avail_in.toInt()
                if (r == Z_STREAM_END) { end = true; tooFar = have - at } else if (r != Z_OK && r != Z_BUF_ERROR) throw ZipException(z.msg?.toKString() ?: "inflate $r"); len - z.avail_out.toInt()
            } }
            if (n > 0) return n
        }
        return -1
    }
    override fun close() { if (open) { open = false; inflateEnd(z.ptr); nativeHeap.free(z); from.close() } }
}
class GZIPInputStream(from: InputStream) : InflaterInputStream(from, 15 + 16) {
    // Java legge l'intestazione subito: un file che non è compresso dà errore già qui.
    private val first = ByteArray(1); private var head = try { super.read(first, 0, 1) } catch (e: IOException) { close(); throw e }
    override fun read(b: ByteArray, off: Int, len: Int): Int { if (len == 0) return 0; if (head < 0) return -1; if (head == 1) { head = 0; b[off] = first[0]; return 1 }; return super.read(b, off, len) }
}

class ZipEntry(val name: String) { var size = -1L; internal set; internal var method = 0; internal var packed = 0L; internal var at = 0; val isDirectory get() = name.endsWith("/") }

/** Un archivio zip: si legge dall'indice in fondo, che è l'unica parte sempre completa. */
class ZipInputStream(from: InputStream) : InputStream() {
    private val b = from.use { it.readBytes() }; private val list = index(); private var next = 0; private var now: InputStream? = null
    private fun u2(i: Int) = if (i + 1 < b.size && i >= 0) (b[i].toInt() and 255) or (b[i + 1].toInt() and 255 shl 8) else throw ZipException("archivio incompleto")
    private fun u4(i: Int): Long = u2(i).toLong() or (u2(i + 2).toLong() shl 16)
    private fun index(): List<ZipEntry> {
        var e = b.size - 22; while (e >= 0 && u4(e) != 0x06054b50L) e--; if (e < 0) return emptyList()
        var p = u4(e + 16).toInt(); return List(u2(e + 10)) { if (u4(p) != 0x02014b50L) throw ZipException("indice"); val n = u2(p + 28); ZipEntry(b.decodeToString(p + 46, p + 46 + n)).also { z -> z.method = u2(p + 10); z.packed = u4(p + 20); z.size = u4(p + 24); z.at = u4(p + 42).toInt(); p += 46 + n + u2(p + 30) + u2(p + 32) } }
    }
    val nextEntry: ZipEntry? get() {
        val z = list.getOrNull(next++); now = z?.let { val from = it.at + 30 + u2(it.at + 26) + u2(it.at + 28); if (it.packed < 0 || from + it.packed > b.size) throw ZipException("archivio incompleto"); val raw = java.io.ByteArrayInputStream(b, from, it.packed.toInt()); if (it.method == 0) raw else if (it.method == 8) InflaterInputStream(raw, -15) else throw ZipException("compressione ${it.method}") }; return z
    }
    fun closeEntry() { now?.close(); now = null }
    override fun read(): Int = now?.read() ?: -1
    override fun read(b: ByteArray, off: Int, len: Int): Int = now?.read(b, off, len) ?: -1
    override fun close() = closeEntry()
}
