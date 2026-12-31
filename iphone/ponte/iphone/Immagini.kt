// Leggere scritte, codici e PDF: lo fa l'iPhone da solo, senza mandare niente in rete.
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
package ponte

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.text.Text
import java.io.File
import java.io.IOException
import kotlinx.cinterop.*
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFURLRef
import platform.CoreGraphics.*
import platform.Foundation.*
import platform.Vision.*

private val order = kCGBitmapByteOrder32Little or CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst.value

/** Un'immagine dell'iPhone da punti in fila: blu, verde, rosso, trasparenza. */
internal fun <T> conImmagine(b: ByteArray, w: Int, h: Int, use: (CGImageRef) -> T): T {
    val data = CFBridgingRetain(b.toNSData()); val from = @Suppress("UNCHECKED_CAST") CGDataProviderCreateWithCFData(data as CFDataRef?); val space = CGColorSpaceCreateDeviceRGB()
    val i = CGImageCreate(w.convert(), h.convert(), 8u, 32u, (w * 4).convert(), space, order, from, null, false, CGColorRenderingIntent.kCGRenderingIntentDefault)
    CGColorSpaceRelease(space); CGDataProviderRelease(from); CFRelease(data)
    try { return use(i ?: throw IOException("Immagine non leggibile")) } finally { CGImageRelease(i) }
}
/** Un foglio bianco su cui l'iPhone disegna; torna i punti, dall'alto in basso. */
internal fun disegna(w: Int, h: Int, draw: (CGContextRef) -> Unit): ByteArray {
    val out = ByteArray(w * h * 4) { -1 }; val space = CGColorSpaceCreateDeviceRGB()
    out.usePinned { p -> val c = CGBitmapContextCreate(p.addressOf(0), w.convert(), h.convert(), 8u, (w * 4).convert(), space, order) ?: throw IOException("Memoria piena"); draw(c); CGContextRelease(c) }
    CGColorSpaceRelease(space); return out
}
private fun Bitmap.bytes() = skia.readPixels(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL), width * 4, 0, 0) ?: throw IOException("Immagine non leggibile")

internal fun leggi(b: Bitmap): List<Text.Line> = conImmagine(b.bytes(), b.width, b.height) { i ->
    val r = VNRecognizeTextRequest(null); r.recognitionLevel = VNRequestTextRecognitionLevelAccurate; r.recognitionLanguages = listOf("it-IT", "en-US")
    // Senza "correzione": un codice di prenotazione non è una parola sbagliata.
    r.usesLanguageCorrection = false
    if (!VNImageRequestHandler(i, emptyMap<Any?, Any>()).performRequests(listOf(r), null)) throw IOException("Lettura non riuscita")
    r.results.orEmpty().mapNotNull { it as? VNRecognizedTextObservation }.mapNotNull { o ->
        val t = (o.topCandidates(1u).firstOrNull() as? VNRecognizedText)?.string ?: return@mapNotNull null
        // Vision misura dal basso e in frazioni; il resto dell'app dall'alto e in punti.
        Text.Line(t, o.boundingBox.useContents { Rect((origin.x * b.width).toInt(), ((1 - origin.y - size.height) * b.height).toInt(), ((origin.x + size.width) * b.width).toInt(), ((1 - origin.y) * b.height).toInt()) })
    }.sortedWith(compareBy({ it.boundingBox!!.top }, { it.boundingBox!!.left }))
}

internal class Pdf(private val doc: CGPDFDocumentRef) : AutoCloseable {
    val count = CGPDFDocumentGetNumberOfPages(doc).toInt()
    private fun page(i: Int) = CGPDFDocumentGetPage(doc, (i + 1).convert()) ?: throw IOException("Pagina non leggibile")
    /** Larghezza e altezza come si vede, cioè già girata se la pagina è di traverso. */
    fun size(i: Int): Pair<Int, Int> = page(i).let { p -> val side = CGPDFPageGetRotationAngle(p) % 180 != 0; CGPDFPageGetBoxRect(p, kCGPDFCropBox).useContents { size.width.toInt().coerceAtLeast(1) to size.height.toInt().coerceAtLeast(1) }.let { (w, h) -> if (side) h to w else w to h } }
    fun draw(i: Int, b: Bitmap) {
        val p = page(i); val (w, h) = size(i)
        val px = disegna(b.width, b.height) { c -> CGContextScaleCTM(c, b.width.toDouble() / w, b.height.toDouble() / h); CGContextConcatCTM(c, CGPDFPageGetDrawingTransform(p, kCGPDFCropBox, CGRectMake(0.0, 0.0, w.toDouble(), h.toDouble()), 0, true)); CGContextDrawPDFPage(c, p) }
        b.skia.installPixels(ImageInfo(b.width, b.height, ColorType.BGRA_8888, ColorAlphaType.PREMUL), px, b.width * 4)
    }
    override fun close() { CGPDFDocumentRelease(doc) }
}
internal fun pdf(f: File): Pdf? {
    val url = CFBridgingRetain(NSURL.fileURLWithPath(f.absolutePath)); val doc = @Suppress("UNCHECKED_CAST") CGPDFDocumentCreateWithURL(url as CFURLRef?); CFRelease(url)
    if (doc == null) return null
    if (!CGPDFDocumentIsUnlocked(doc)) { CGPDFDocumentRelease(doc); return null }
    return Pdf(doc)
}
