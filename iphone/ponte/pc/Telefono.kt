// La parte che cambia da un sistema all'altro, per la finestra in cui si guardano le schermate su questo computer. Il telefono è finto.
package ponte

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.location.Location
import android.net.Uri
import com.google.mlkit.vision.text.Text
import it.viaggio.giappone.Segnale
import java.io.File
import java.io.InputStream
import java.io.OutputStream

typealias Type<T> = java.lang.Class<T>

/** Come si comporta il telefono finto: lo decide chi fa le fotografie. */
internal object Finto {
    val home = File(System.getProperty("telefono", "build/telefono")); val android = File(System.getProperty("android", "../../app/app/src/main"))
    var place: Pair<Double, Double>? = null; var allowed = true; var files: List<Uri> = emptyList(); var up = true; var clip: String? = null; val said = ArrayList<String>()
    fun log(s: String) { said += s; println("TELEFONO $s") }
}
internal val app = Application()
internal val finestra = Activity()
internal object Cartelle { val files = File(Finto.home, "file").apply { mkdirs() }; val cache = File(Finto.home, "cache").apply { mkdirs() } }
internal fun asset(name: String): InputStream? = File(Finto.android, "../../../../iphone/risorse/$name").takeIf { it.isFile }?.inputStream() ?: (if (name.startsWith("font/")) File(Finto.android, "res/$name") else File(Finto.android, "assets/$name")).takeIf { it.exists() }?.inputStream()

internal fun apri(i: Intent) { Finto.log("apre ${i.action} ${i.data ?: ""} ${(i.extras[Intent.EXTRA_INTENT] as? Intent)?.extras ?: i.extras}") }
internal fun copia(text: String, secret: Boolean) = Finto.log("copia \"$text\"")
internal fun permesso(p: String) = Finto.allowed
internal fun chiedi(l: List<String>, back: (Map<String, Boolean>) -> Unit) = back(l.associateWith { Finto.allowed })
internal fun rifiutato(p: String) = false
internal fun foto(max: Int, back: (List<Uri>) -> Unit) = back(Finto.files.take(max))
internal fun documenti(kinds: List<String>, many: Boolean, back: (List<Uri>) -> Unit) = back(if (many) Finto.files else Finto.files.take(1))
internal fun nuovoFile(name: String, back: (Uri?) -> Unit) = back(Uri.of(File(Cartelle.cache, name).absolutePath))
internal fun scrivi(u: Uri): OutputStream? = File(u.file()).outputStream()
internal fun ricorda(u: Uri, on: Boolean) {}
internal fun luce(v: Float) {}
internal fun sveglio(who: String, on: Boolean) {}
internal fun nascondi(on: Boolean) {}
private var ink = true
internal fun barraScura() = ink
internal fun barraScura(v: Boolean) { ink = v }
internal fun lasciata() {}
internal fun sinceBoot() = System.nanoTime()
internal fun movimento() = false
internal fun rete(f: (Boolean) -> Unit) = f(Finto.up)
internal fun ultimaPosizione(): Location? = Finto.place?.let { (a, b) -> Location(a, b, 12f, System.currentTimeMillis(), sinceBoot(), 0f) }
internal fun posizioneOra(back: (Location?) -> Unit) = back(ultimaPosizione())
internal fun leggi(b: Bitmap): List<Text.Line> = emptyList()
internal class Pdf : AutoCloseable { val count = 0; fun size(i: Int) = 1 to 1; fun draw(i: Int, b: Bitmap) {}; override fun close() {} }
internal fun pdf(f: File): Pdf? = null
internal fun programma(l: List<Segnale>) = Finto.log("avvisi in coda: ${l.size}" + (l.firstOrNull()?.let { ", il primo: ${it.title}" } ?: ""))
internal fun mostraAvviso(s: Segnale) = Finto.log("avviso: ${s.title}")
internal fun togliAvvisi() {}
/** Il biglietto originale va nel Wallet del telefono. */
internal fun wallet(b: ByteArray): Boolean { Finto.log("wallet ${b.size} byte"); return true }
internal val sistema = "iPhone, iOS"
