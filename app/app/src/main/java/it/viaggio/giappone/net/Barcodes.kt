package it.viaggio.giappone.net

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.MultiFormatWriter
import com.google.zxing.NotFoundException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.WriterException
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.GenericMultipleBarcodeReader

/** Codici dei biglietti: lettura e ridisegno, tutto sul telefono. Non dipende da Android, così si prova nei test. */
object Barcodes {
    data class Code(val text: String, val format: String)
    private val formats = listOf(BarcodeFormat.QR_CODE, BarcodeFormat.AZTEC, BarcodeFormat.PDF_417, BarcodeFormat.DATA_MATRIX, BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.EAN_13, BarcodeFormat.ITF)
    private val hard = mapOf(DecodeHintType.POSSIBLE_FORMATS to formats, DecodeHintType.TRY_HARDER to true)
    private val quick = mapOf(DecodeHintType.POSSIBLE_FORMATS to formats)

    fun of(argb: IntArray, w: Int, h: Int): List<Code> = read(RGBLuminanceSource(w, h, argb), true)

    /** [careful] per le immagini ferme: più lento, ma trova anche codici piccoli, storti o più di uno. */
    fun read(src: LuminanceSource, careful: Boolean): List<Code> {
        val hints = if (careful) hard else quick
        for (b in listOf(HybridBinarizer(src), GlobalHistogramBinarizer(src))) {
            val reader = MultiFormatReader().apply { setHints(hints) }
            try {
                val l = if (careful) GenericMultipleBarcodeReader(reader).decodeMultiple(BinaryBitmap(b), hints).toList() else listOf(reader.decodeWithState(BinaryBitmap(b)))
                val out = l.filter { !it.text.isNullOrEmpty() }.map { Code(it.text, it.barcodeFormat.name) }.distinct()
                // Un codice a barre qualunque accanto a un QR è di solito pubblicità o il numero di prenotazione.
                if (out.isNotEmpty()) return out.sortedBy { c -> formats.indexOfFirst { it.name == c.format } }
            } catch (_: NotFoundException) { } catch (_: ReaderException) { } catch (_: RuntimeException) { /* immagini rovinate: ZXing può uscire dagli indici */ }
            if (!careful) break
        }
        return emptyList()
    }

    /** Il codice ridisegnato, più nitido dello screenshot. Nullo se rileggendolo non si ottiene lo stesso contenuto. */
    fun draw(text: String, format: String, size: Int = 720): BitMatrix? {
        // Con byte fuori dall'alfabeto semplice il ridisegno può cambiare la codifica: in quel caso vale solo l'immagine originale.
        if (text.isEmpty() || text.length > 2500 || text.any { it.code !in 32..126 }) return null
        val f = formats.firstOrNull { it.name == format } ?: return null
        val flat = f == BarcodeFormat.CODE_128 || f == BarcodeFormat.CODE_39 || f == BarcodeFormat.EAN_13 || f == BarcodeFormat.ITF; val wide = flat || f == BarcodeFormat.PDF_417
        return try {
            val m = MultiFormatWriter().encode(text, f, if (wide) size * 3 / 2 else size, if (flat) size / 3 else if (wide) size / 2 else size, mapOf(EncodeHintType.MARGIN to if (f == BarcodeFormat.PDF_417) 8 else 2))
            m.takeIf { back(it)?.text == text }
        } catch (_: WriterException) { null } catch (_: RuntimeException) { null }
    }
    private fun back(m: BitMatrix): Code? {
        // Un margine bianco intorno, come sullo schermo.
        val p = 40; val w = m.width + 2 * p; val h = m.height + 2 * p; val px = IntArray(w * h) { -1 }
        for (y in 0 until m.height) for (x in 0 until m.width) if (m[x, y]) px[(y + p) * w + x + p] = 0xFF000000.toInt()
        return read(RGBLuminanceSource(w, h, px), true).firstOrNull()
    }

    /** Un fotogramma della fotocamera. Uno sì e uno no si legge girato: i codici a barre valgono solo in orizzontale. */
    fun frame(raw: ByteArray, row: Int, w: Int, h: Int, turn: Boolean): Code? {
        val src = if (!turn) PlanarYUVLuminanceSource(raw, row, h, 0, 0, w, h, false) else {
            val r = ByteArray(w * h); for (y in 0 until h) for (x in 0 until w) r[x * h + h - 1 - y] = raw[y * row + x]
            PlanarYUVLuminanceSource(r, h, w, 0, 0, h, w, false)
        }
        return read(src, false).firstOrNull()
    }
}
