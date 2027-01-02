package it.viaggio.giappone.net

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import it.viaggio.giappone.core.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** I file dei biglietti, nella memoria privata dell'app: quelli per Google Wallet restano, le foto solo finché si controlla cosa c'è scritto. */
object TicketFiles {
    private val names = Regex("[a-z0-9-]{8,60}\\.(?:jpg|pkpass)")
    private fun dir(ctx: Context) = File(ctx.filesDir, "tickets").apply { mkdirs() }
    fun file(ctx: Context, name: String): File? = if (names.matches(name)) File(dir(ctx), name).takeIf { it.exists() } else null
    fun read(ctx: Context, name: String): ByteArray? = try { file(ctx, name)?.readBytes() } catch (_: IOException) { null }
    fun save(ctx: Context, bytes: ByteArray, ext: String): String? { val n = "${UUID.randomUUID()}.$ext"; return try { File(dir(ctx), n).replace(bytes); n } catch (_: IOException) { null } }
    fun write(ctx: Context, all: Map<String, ByteArray>) = all.forEach { (n, b) -> if (names.matches(n) && n.endsWith(".pkpass")) try { File(dir(ctx), n).replace(b) } catch (_: IOException) { } }
    fun remove(ctx: Context, l: List<String>) = l.forEach { file(ctx, it)?.delete() }
    /** Cancella ogni foto tranne quelle ancora da controllare. */
    fun dropPhotos(ctx: Context, keep: Set<String> = emptySet()) { dir(ctx).listFiles()?.forEach { if (it.name.endsWith(".jpg") && it.name !in keep) it.delete() } }
    fun erase(ctx: Context) = File(ctx.filesDir, "tickets").let { !it.exists() || it.deleteRecursively() }
}

/**
 * Riconosce i biglietti da foto, screenshot, PDF e file wallet, senza rete.
 * Il contenuto arriva da fuori: se ne ricavano solo campi di testo, sempre da controllare prima di salvare.
 */
class TicketReader(private val ctx: Context, private val home: String) {
    /** [sure] è falso quando non c'è né un codice né un treno o un volo riconoscibile: può essere un'immagine qualunque. */
    class Result(val tickets: List<Ticket>, val sure: Boolean, val beds: List<Draft.Hotel> = emptyList())
    private fun id() = UUID.randomUUID().toString()

    suspend fun read(uri: Uri): Result? = withContext(Dispatchers.Default) {
        // Il file arriva da fuori e può essere rovinato, o fatto apposta per confondere: allora non si apre, ma l'app resta in piedi.
        try {
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.capped() } ?: return@withContext null
            fun starts(s: String) = bytes.size > s.length && s.indices.all { bytes[it].toInt() == s[it].code }
            when {
                starts("PK") -> pass(bytes)
                starts("%PDF") -> pages(bytes)
                else -> bitmap(bytes)?.let { page(it) }
            }
        } catch (e: CancellationException) { throw e } catch (_: IOException) { null } catch (_: RuntimeException) { null } catch (_: org.json.JSONException) { null } catch (_: OutOfMemoryError) { null }
    }

    private fun java.io.InputStream.capped(limit: Int = 25 * 1024 * 1024): ByteArray? { val out = ByteArrayOutputStream(); val b = ByteArray(65536); while (true) { val n = read(b); if (n < 0) return out.toByteArray(); out.write(b, 0, n); if (out.size() > limit) return null } }

    /** Il file originale resta salvato: serve per aggiungerlo a Google Wallet così com'è. */
    private fun pass(bytes: ByteArray): Result? {
        val z = ZipInputStream(ByteArrayInputStream(bytes)); var json: String? = null
        while (true) { val e = z.nextEntry ?: break; if (e.name == "pass.json") { json = z.capped(1024 * 1024)?.toString(Charsets.UTF_8); break } }
        val l = WalletPass.read(json ?: return null, LocalDate.now(), home, ::id); if (l.isEmpty()) return null
        val f = TicketFiles.save(ctx, bytes, "pkpass")
        return Result(l.map { it.copy(files = listOfNotNull(f)) }, true)
    }

    private suspend fun pages(bytes: ByteArray): Result? {
        val tmp = File(ctx.cacheDir, "biglietto-${UUID.randomUUID()}.pdf")
        try {
            tmp.writeBytes(bytes); val out = mutableListOf<Ticket>(); var sure = false; val beds = mutableListOf<Draft.Hotel>()
            ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { pdf ->
                    for (i in 0 until minOf(pdf.pageCount, 12)) {
                        val b = pdf.openPage(i).use { p ->
                            val k = 1700f / maxOf(p.width, p.height); val bmp = Bitmap.createBitmap((p.width * k).toInt().coerceAtLeast(1), (p.height * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE); p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT); bmp
                        }
                        val r = page(b); beds += r.beds
                        // Condizioni di viaggio e pubblicità non sono biglietti; la prima pagina si tiene comunque.
                        if (r.beds.isEmpty() && (r.sure || (i == 0 && pdf.pageCount == 1))) { sure = sure || r.sure; r.tickets.forEach { t -> if (out.none { it.same(t) && it.barcode == t.barcode }) out += t } } else TicketFiles.remove(ctx, r.tickets.flatMap { it.files })
                    }
                }
            }
            return if (out.isEmpty() && beds.isEmpty()) null else Result(out, sure, StayText.join(beds))
        } catch (_: IOException) { return null } catch (_: SecurityException) { return null /* PDF protetto da password */ } finally { tmp.delete() }
    }

    private suspend fun page(b: Bitmap): Result {
        val today = LocalDate.now()
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        val codes = Barcodes.of(px, b.width, b.height).ifEmpty { shrink(b, 900)?.let { s -> val q = IntArray(s.width * s.height); s.getPixels(q, 0, s.width, 0, 0, s.width, s.height); Barcodes.of(q, s.width, s.height) }.orEmpty() }
        val bits = Paper.clean(text(b), today); val text = bits.joinToString("\n") { it.text }; val seen = TicketText.read(bits, today, home, ::id)
        // La conferma di un hotel può avere un codice suo; una carta d'imbarco o un treno invece non sono mai un hotel.
        if (codes.none { BoardingPass.looks(it.text) } && seen.none { it.kind == TicketKind.VOLO || it.kind == TicketKind.TRENO && it.number.isNotBlank() }) StayText.read(bits, today).takeIf { it.isNotEmpty() }?.let { return Result(emptyList(), true, it) }
        val image = TicketFiles.save(ctx, ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray(), "jpg")
        val files = listOfNotNull(image)
        val l = codes.flatMap { c -> of(c, seen, today, text) }.distinctBy { it.barcode to it.fromCode }.ifEmpty { seen.ifEmpty { listOf(Ticket(id(), doubt = setOf("foto"))) } }
        return Result(l.map { it.copy(files = files) }, codes.isNotEmpty() || seen.any { it.kind == TicketKind.VOLO || it.kind != TicketKind.EVENTO && it.date != null })
    }

    /** Un codice appena letto, con ciò che si è capito dal testo intorno. */
    fun of(c: Barcodes.Code, seen: List<Ticket> = emptyList(), today: LocalDate = LocalDate.now(), text: String = ""): List<Ticket> {
        val fly = BoardingPass.read(c.text, today, home, ::id)
        val format = if (Barcodes.draw(c.text, c.format, 400) != null) c.format else ""
        // L'ora non è nel codice: si prende dal testo solo se parla dello stesso volo e di quello soltanto.
        if (fly.isNotEmpty()) return fly.map { t -> val (a, b) = if (fly.size == 1) TicketText.times(text, t) else null to null; t.copy(format = format, time = a, arrTime = b) }
        // Un codice che non è una carta d'imbarco, accanto a più voli: vale per tutta la prenotazione.
        if (seen.size > 1) return seen.map { it.copy(id = id(), barcode = c.text.take(4000), format = format) }
        return listOf((seen.firstOrNull() ?: Ticket(id(), TicketKind.ALTRO, name = c.text.takeIf { it.startsWith("https://") }?.let { Uri.parse(it).host }.orEmpty())).copy(id = id(), barcode = c.text.take(4000), format = format))
    }

    /** Il testo con le posizioni. Gli screenshot lunghi si leggono a fette: interi il testo diventerebbe illeggibile. */
    private suspend fun text(b: Bitmap): List<Bit> {
        val found = mutableListOf<Bit>(); var y = 0
        while (true) {
            val h = if (b.height - y <= SLICE + 400) b.height - y else SLICE
            val part = if (y == 0 && h == b.height) b else Bitmap.createBitmap(b, 0, y, b.width, h)
            lines(part).forEach { r -> val m = Bit(r.text, r.left, r.top + y, r.right, r.bottom + y); if (found.none { it.text == m.text && Math.abs(it.top - m.top) < 12 && Math.abs(it.left - m.left) < 12 }) found += m }
            y += h; if (y >= b.height) break; y -= 160
        }
        // Le righe dall'alto in basso: il servizio le raggruppa per blocchi e separa l'ora dall'aeroporto accanto.
        val rows = mutableListOf<MutableList<Bit>>()
        for (x in found.sortedBy { it.top + it.bottom }) { val row = rows.lastOrNull(); if (row != null && Math.abs(row[0].top + row[0].bottom - x.top - x.bottom) / 2 < row[0].height * .5) row += x else rows += mutableListOf(x) }
        // L'orologio del telefono in cima allo screenshot non è l'ora del volo.
        val bar = if (b.height > b.width * 1.6) minOf(b.height, b.width * 5 / 2) * .045 else 0.0
        return rows.flatMap { r -> r.sortedBy { it.left } }.filterNot { it.bottom < bar && Dates.hours(it.text).isNotEmpty() && it.text.count(Char::isLetter) < 6 }.take(500)
    }
    private suspend fun lines(b: Bitmap): List<Bit> {
        val r = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            return suspendCancellableCoroutine { c ->
                r.process(InputImage.fromBitmap(b, 0)).addOnSuccessListener { t ->
                    if (c.isActive) c.resume(t.textBlocks.flatMap { it.lines }.mapNotNull { l -> l.boundingBox?.let { Bit(l.text.replace(Regex("\\s+"), " ").trim(), it.left, it.top, it.right, it.bottom) } }.filter { it.text.isNotEmpty() })
                }.addOnFailureListener { if (c.isActive) c.resume(emptyList()) }
            }
        } finally { r.close() }
    }


    private fun shrink(b: Bitmap, max: Int): Bitmap? = if (maxOf(b.width, b.height) <= max) null else (max.toFloat() / maxOf(b.width, b.height)).let { k -> Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true) }

    private fun bitmap(bytes: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0) return null
        // Uno screenshot lungo mantiene la larghezza: conta il lato corto.
        val long = maxOf(o.outWidth, o.outHeight); val short = minOf(o.outWidth, o.outHeight); val max = if (long > short * 2.6) minOf(12000L, long * 1200L / short).toInt() else 2400
        var s = 1; while (long / (s * 2) >= minOf(max, 2000)) if (max > 2400 && long / (s * 2) < max * 5 / 6) break else s *= 2
        val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        val turn = try { ExifInterface(ByteArrayInputStream(bytes)).rotationDegrees } catch (_: IOException) { 0 }
        val up = if (turn == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(turn.toFloat()) }, true)
        return shrink(up, max) ?: up
    }
    private companion object { const val SLICE = 2200 }
}