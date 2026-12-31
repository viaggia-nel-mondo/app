@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
package it.viaggio.giappone.net

import java.io.IOException
import kotlinx.cinterop.*
import platform.CoreGraphics.*
import platform.CoreImage.*
import platform.Foundation.setValue
import platform.Vision.*
import ponte.*

/** I puntini di un codice: acceso o spento, dall'alto a sinistra. */
class BitMatrix(val width: Int, val height: Int, private val on: BooleanArray) { operator fun get(x: Int, y: Int) = on[y * width + x] }

/** Codici dei biglietti: lettura e ridisegno, tutto sul telefono. Su Android lo fa ZXing, qui Vision e Core Image; i nomi dei formati sono gli stessi, così una copia si apre da tutte e due le parti. */
object Barcodes {
    data class Code(val text: String, val format: String)
    private val kinds = listOf("QR_CODE" to VNBarcodeSymbologyQR, "AZTEC" to VNBarcodeSymbologyAztec, "PDF_417" to VNBarcodeSymbologyPDF417, "DATA_MATRIX" to VNBarcodeSymbologyDataMatrix, "CODE_128" to VNBarcodeSymbologyCode128, "CODE_39" to VNBarcodeSymbologyCode39, "EAN_13" to VNBarcodeSymbologyEAN13, "ITF" to VNBarcodeSymbologyITF14, "ITF" to VNBarcodeSymbologyI2of5)
    private val drawn = mapOf("QR_CODE" to "CIQRCodeGenerator", "AZTEC" to "CIAztecCodeGenerator", "PDF_417" to "CIPDF417BarcodeGenerator", "CODE_128" to "CICode128BarcodeGenerator")

    fun of(argb: IntArray, w: Int, h: Int): List<Code> { val b = ByteArray(w * h * 4); for (i in 0 until w * h) { val p = argb[i]; b[i * 4] = p.toByte(); b[i * 4 + 1] = (p shr 8).toByte(); b[i * 4 + 2] = (p shr 16).toByte(); b[i * 4 + 3] = -1 }; return read(b, w, h) }
    private fun read(b: ByteArray, w: Int, h: Int): List<Code> = try {
        // Il metodo più nuovo usa un modello che non parte su ogni dispositivo, e nel finto iPhone mai: se non trova niente si riprova con il più vecchio, che ne fa a meno.
        conImmagine(b, w, h) { i -> look(i, false).ifEmpty { look(i, true) } }
    } catch (_: IOException) { emptyList() }
    private fun look(i: CGImageRef, old: Boolean): List<Code> {
        val r = VNDetectBarcodesRequest(null); if (old) r.revision = VNDetectBarcodesRequest.supportedRevisions.firstIndex; r.symbologies = kinds.mapNotNull { it.second }
        if (!VNImageRequestHandler(i, emptyMap<Any?, Any>()).performRequests(listOf(r), null)) return emptyList()
        return r.results.orEmpty().mapNotNull { it as? VNBarcodeObservation }.mapNotNull { o -> val t = o.payloadStringValue; val f = kinds.firstOrNull { it.second == o.symbology }?.first; if (t.isNullOrEmpty() || f == null) null else Code(t, f) }.distinct().sortedBy { c -> kinds.indexOfFirst { it.first == c.format } }
    }

    /** Il codice ridisegnato, più nitido dello screenshot. Nullo se rileggendolo si ottiene un altro contenuto. Se non si riesce a rileggere niente vale lo stesso, ma solo per i codici che disegna Apple. */
    fun draw(text: String, format: String, size: Int = 720): BitMatrix? {
        if (text.isEmpty() || text.length > 2500 || text.any { it.code !in 32..126 }) return null
        val flat = format in Righe.formats || format == "CODE_128"; val one = (if (format in Righe.formats) Righe.of(text, format)?.let { BitMatrix(it.size, 1, it) } else drawn[format]?.let { points(text, it, format) }) ?: return null
        // Un puntino diventa un quadrato pieno di lato intero: così i bordi restano netti.
        val wide = flat || format == "PDF_417"; val edge = if (flat) 10 else 2; val k = ((if (wide) size * 3 / 2 else size) / (one.width + 2 * edge)).coerceAtLeast(1); val w = (one.width + 2 * edge) * k; val rows = if (flat) 1 else one.height; val tall = if (flat) size / 3 else rows * k; val h = tall + 2 * (if (flat) 0 else edge * k)
        val on = BooleanArray(w * h); for (y in 0 until tall) for (x in 0 until one.width * k) if (one[x / k, if (flat) 0 else y / k]) on[(y + (h - tall) / 2) * w + x + edge * k] = true
        val m = BitMatrix(w, h, on); val p = 40; val fw = w + 2 * p; val fh = h + 2 * p; val px = IntArray(fw * fh) { -1 }
        for (y in 0 until h) for (x in 0 until w) if (on[y * w + x]) px[(y + p) * fw + x + p] = 0xFF000000.toInt()
        val back = of(px, fw, fh); return m.takeIf { if (back.isEmpty()) format in drawn else back.any { it.text == text } }
    }
    /** Il disegno di Core Image, ritagliato del bianco intorno. */
    private fun points(text: String, filter: String, format: String): BitMatrix? {
        val f = CIFilter.filterWithName(filter) ?: return null; f.setValue(text.encodeToByteArray().toNSData(), "inputMessage")
        if (format == "QR_CODE") f.setValue("M", "inputCorrectionLevel")
        if (format == "CODE_128") f.setValue(0.0, "inputQuietSpace")
        val i = f.outputImage ?: return null; val (w, h) = i.extent.useContents { size.width.toInt() to size.height.toInt() }; if (w < 1 || h < 1) return null
        val cg = CIContext.contextWithOptions(null).createCGImage(i, i.extent) ?: return null
        val b = try { disegna(w, h) { c -> CGContextSetInterpolationQuality(c, kCGInterpolationNone); CGContextDrawImage(c, CGRectMake(0.0, 0.0, w.toDouble(), h.toDouble()), cg) } } finally { CGImageRelease(cg) }
        fun on(x: Int, y: Int) = (b[(y * w + x) * 4 + 1].toInt() and 255) < 128
        val xs = (0 until w).filter { x -> (0 until h).any { on(x, it) } }; val ys = (0 until h).filter { y -> (0 until w).any { on(it, y) } }; if (xs.isEmpty()) return null
        val a = xs.first(); val t = ys.first(); val ow = xs.last() - a + 1; val oh = ys.last() - t + 1
        return BitMatrix(ow, oh, BooleanArray(ow * oh) { on(a + it % ow, t + it / ow) })
    }
}
