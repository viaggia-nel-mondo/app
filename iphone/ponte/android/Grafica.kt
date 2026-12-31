package android.graphics

import java.io.InputStream
import java.io.OutputStream
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect as Area
import ponte.*

object Color { const val WHITE = -1; const val BLACK = -0x1000000 }
class Rect(val left: Int, val top: Int, val right: Int, val bottom: Int)
/** Serve solo a raddrizzare le foto: basta la rotazione. */
class Matrix { internal var turn = 0; fun postRotate(d: Float): Boolean { turn = (turn + d.toInt()).mod(360); return true } }

/** Un'immagine in memoria, sopra la grafica che usa anche Compose. */
class Bitmap internal constructor(internal val skia: org.jetbrains.skia.Bitmap) {
    enum class Config { ARGB_8888, RGB_565 }
    enum class CompressFormat { JPEG, PNG }
    val width get() = skia.width; val height get() = skia.height
    fun getPixels(px: IntArray, off: Int, row: Int, x: Int, y: Int, w: Int, h: Int) {
        val b = skia.readPixels(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL), w * 4, x, y) ?: return
        for (j in 0 until h) for (i in 0 until w) { val k = (j * w + i) * 4; px[off + j * row + i] = (b[k].toInt() and 255) or ((b[k + 1].toInt() and 255) shl 8) or ((b[k + 2].toInt() and 255) shl 16) or (b[k + 3].toInt() shl 24) }
    }
    fun eraseColor(c: Int) { skia.erase(c) }
    fun compress(f: CompressFormat, quality: Int, out: OutputStream): Boolean {
        val i = Image.makeFromBitmap(skia); val d = i.encodeToData(if (f == CompressFormat.PNG) EncodedImageFormat.PNG else EncodedImageFormat.JPEG, quality) ?: return false
        out.write(d.bytes); d.close(); i.close(); return true
    }
    companion object {
        private val smooth = FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR)
        fun createBitmap(w: Int, h: Int, c: Config): Bitmap = Bitmap(org.jetbrains.skia.Bitmap().apply { allocPixels(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.PREMUL)); erase(0) })
        fun createBitmap(px: IntArray, w: Int, h: Int, c: Config): Bitmap {
            val b = ByteArray(w * h * 4)
            for (i in 0 until w * h) { val p = px[i]; val a = p ushr 24; for (c in 0..2) b[i * 4 + c] = ((((p shr (c * 8)) and 255) * a + 127) / 255).toByte(); b[i * 4 + 3] = a.toByte() }
            return Bitmap(org.jetbrains.skia.Bitmap().apply { installPixels(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.PREMUL), b, w * 4) })
        }
        private fun paint(w: Int, h: Int, draw: Canvas.() -> Unit) = createBitmap(w, h, Config.ARGB_8888).also { b -> Canvas(b.skia).apply { draw(); close() } }
        fun createBitmap(b: Bitmap, x: Int, y: Int, w: Int, h: Int): Bitmap { val i = Image.makeFromBitmap(b.skia); return paint(w, h) { drawImage(i, -x.toFloat(), -y.toFloat()) }.also { i.close() } }
        fun createBitmap(b: Bitmap, x: Int, y: Int, w: Int, h: Int, m: Matrix, filter: Boolean): Bitmap {
            val i = Image.makeFromBitmap(b.skia); val side = m.turn % 180 != 0
            return paint(if (side) h else w, if (side) w else h) { when (m.turn) { 90 -> translate(h.toFloat(), 0f); 180 -> translate(w.toFloat(), h.toFloat()); 270 -> translate(0f, w.toFloat()) }; rotate(m.turn.toFloat()); drawImage(i, -x.toFloat(), -y.toFloat()) }.also { i.close() }
        }
        fun createScaledBitmap(b: Bitmap, w: Int, h: Int, filter: Boolean): Bitmap { val i = Image.makeFromBitmap(b.skia); return paint(w, h) { drawImageRect(i, Area.makeWH(b.width.toFloat(), b.height.toFloat()), Area.makeWH(w.toFloat(), h.toFloat()), smooth, null, true) }.also { i.close() } }
    }
}

object BitmapFactory {
    class Options { var inJustDecodeBounds = false; var inSampleSize = 1; var outWidth = -1; var outHeight = -1; var inPreferredConfig: Bitmap.Config? = null }
    fun decodeByteArray(b: ByteArray, off: Int, n: Int, o: Options? = null): Bitmap? = try {
        val all = if (off == 0 && n == b.size) b else b.copyOfRange(off, off + n); val c = Codec.makeFromData(Data.makeFromBytes(all)); val k = o?.inSampleSize ?: 1
        if (o != null) { o.outWidth = c.width; o.outHeight = c.height }
        if (o?.inJustDecodeBounds == true) null else Bitmap(c.readPixels()).let { if (k <= 1) it else Bitmap.createScaledBitmap(it, (it.width / k).coerceAtLeast(1), (it.height / k).coerceAtLeast(1), true) }
    } catch (_: RuntimeException) { null }
    fun decodeStream(s: InputStream): Bitmap? = s.readBytes().let { decodeByteArray(it, 0, it.size) }
    fun decodeFile(p: String, o: Options? = null): Bitmap? = try { java.io.File(p).readBytes().let { decodeByteArray(it, 0, it.size, o) } } catch (_: java.io.IOException) { null }
}
