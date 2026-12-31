// Apre l'app in una finestra invisibile grande come un iPhone, tocca i pulsanti e salva le fotografie. Serve solo a chi la costruisce.
@file:OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
package ponte

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.LocalPlatformWindowInsets
import androidx.compose.ui.platform.PlatformInsets
import androidx.compose.ui.platform.PlatformWindowInsets
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import it.viaggio.giappone.Radice
import java.io.File
import javax.swing.SwingUtilities
import javax.xml.parsers.DocumentBuilderFactory
import org.jetbrains.skia.EncodedImageFormat
import org.w3c.dom.Element

private class Vivo : LifecycleOwner { override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED } }
private class Margini(val d: Float, val up: Int, val down: Int, val sides: Int) : PlatformWindowInsets {
    private fun i(t: Int, b: Int, s: Int) = PlatformInsets((s * d).toInt(), (t * d).toInt(), (s * d).toInt(), (b * d).toInt())
    override val statusBars get() = i(up, 0, 0); override val navigationBars get() = i(0, down, 0); override val systemBars get() = i(up, down, sides); override val displayCutout get() = i(up, 0, sides)
}

/** Le misure di alcuni modelli: larghezza, altezza, margine sopra, margine sotto, ai lati. */
private val modelli = mapOf("iphone" to listOf(393, 852, 59, 34, 0), "se" to listOf(375, 667, 20, 0, 0), "max" to listOf(440, 956, 62, 34, 0), "sdraiato" to listOf(852, 393, 0, 21, 59), "ipad" to listOf(820, 1180, 24, 20, 0), "ipadsdraiato" to listOf(1180, 820, 24, 20, 0))

/** L'icona dell'app, dallo stesso disegno di Android: [side] è quanta parte dei suoi 108 punti si vede. Senza sfondo serve per la pagina di apertura. */
private fun icona(f: File, w: Int, side: Float, back: Boolean) {
    val scene = ImageComposeScene(w, w, Density(1f)) {
        androidx.compose.foundation.layout.Box(if (back) Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFFFFF7EC), Color(0xFFE3D8CC)))) else Modifier.fillMaxSize(), Alignment.Center) {
            androidx.compose.foundation.Image(it.viaggio.giappone.Risorse.drawing(it.viaggio.giappone.R.drawable.ic_window), null, Modifier.requiredSize((w * 108 / side).dp))
        }
    }
    scene.use { c -> f.writeBytes(c.render().encodeToData(EncodedImageFormat.PNG)!!.bytes) }
}

fun main(a: Array<String>) {
    val out = File(a[1]).apply { mkdirs() }; val density = (System.getProperty("densita") ?: "2").toFloat(); var m = modelli.getValue("iphone"); var scene: ImageComposeScene? = null; val from = System.nanoTime(); var last = ""
    fun <T> ui(f: () -> T): T { var r: Result<T>? = null; SwingUtilities.invokeAndWait { r = runCatching(f) }; return r!!.getOrThrow() }
    fun draw() = ui { scene!!.render(System.nanoTime() - from) }
    fun wait(ms: Long) { val end = System.currentTimeMillis() + ms; do { draw().close(); Thread.sleep(25) } while (System.currentTimeMillis() < end) }
    fun nodes(): List<SemanticsNode> = ui { val l = ArrayList<SemanticsNode>(); fun go(n: SemanticsNode) { l += n; n.children.forEach(::go) }; scene!!.semanticsOwners.forEach { go(it.rootSemanticsNode) }; l }
    fun text(n: SemanticsNode) = n.config.let { c -> (c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + listOfNotNull(c.getOrNull(SemanticsProperties.EditableText)?.text)).filter { it.isNotBlank() }.joinToString(" | ") }
    fun screen() = Rect(0f, 0f, m[0] * density, m[1] * density)
    fun tap(o: Offset, long: Boolean = false) { ui { scene!!.sendPointerEvent(PointerEventType.Press, o, type = PointerType.Touch) }; wait(if (long) 700 else 60); ui { scene!!.sendPointerEvent(PointerEventType.Release, o, type = PointerType.Touch) }; wait(350) }
    /** Un pezzo che contiene il testo: prima quelli uguali, poi quelli che si toccano, poi i più piccoli. */
    fun find(t: String): SemanticsNode? = nodes().filter { n -> val s = text(n); s.isNotEmpty() && s.contains(t, true) && ui { n.boundsInWindow }.let { it.width > 0 && it.overlaps(screen()) } }.minWithOrNull(compareBy({ n -> if (text(n).split(" | ").any { it.equals(t, true) }) 0 else 1 }, { if (SemanticsActions.OnClick in it.config) 0 else 1 }, { text(it).length }))
    for (raw in File(a[0]).readLines()) {
        val line = raw.trim(); if (line.isEmpty() || line.startsWith("#")) continue; val cmd = line.substringBefore(' '); val arg = line.substringAfter(' ', "").trim()
        try { when (cmd) {
            "modello" -> { m = modelli.getValue(arg); scene?.let { s -> ui { s.constraints = androidx.compose.ui.unit.Constraints.fixed((m[0] * density).toInt(), (m[1] * density).toInt()) } } }
            "dati" -> app.getSharedPreferences("viaggio", 0).edit().apply { val l = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(arg)).documentElement.childNodes; for (i in 0 until l.length) { val e = l.item(i) as? Element ?: continue; val k = e.getAttribute("name"); val v = e.getAttribute("value"); when (e.tagName) { "string" -> putString(k, e.textContent); "boolean" -> putBoolean(k, v == "true"); "int" -> putInt(k, v.toInt()); "long" -> putLong(k, v.toLong()); "float" -> putFloat(k, v.toFloat()) } } }.commit()
            // Il viaggio inventato che userà anche il finto iPhone del Mac: va dato prima di ogni altra scelta.
            "viaggio" -> File(File(Cartelle.files, "scelte").apply { mkdirs() }, "viaggio.json").writeText(it.viaggio.giappone.aOggi(File(arg).readText(), java.time.LocalDate.now()))
            "icona" -> { val (w, side, back) = arg.split(' '); icona(File(out, "icona-$w.png"), w.toInt(), side.toFloat(), back == "si"); println("FOTO icona-$w.png") }
            "scelta" -> app.getSharedPreferences("viaggio", 0).edit().apply { val (k, v) = arg.split(' ', limit = 2); if (v == "true" || v == "false") putBoolean(k, v == "true") else if (v == "-") remove(k) else putString(k, v) }.commit()
            "posto" -> Finto.place = arg.split(' ').let { it[0].toDouble() to it[1].toDouble() }
            "rete" -> Finto.up = arg == "si"
            "appunti" -> Finto.clip = arg.replace("\\n", "\n")
            "avvia" -> { val insets = Margini(density, m[2], m[3], m[4]); val alive = ui { Vivo() }; ui { scene = ImageComposeScene((m[0] * density).toInt(), (m[1] * density).toInt(), Density(density), kotlinx.coroutines.Dispatchers.Main) { CompositionLocalProvider(LocalPlatformWindowInsets provides insets, LocalLifecycleOwner provides alive) { Radice() } } }; wait(1500) }
            "aspetta" -> wait((arg.toDouble() * 1000).toLong())
            "tocca", "premi" -> { val n = find(arg); if (n == null) println("NON TROVO \"$arg\"") else { val b = ui { n.boundsInWindow }.intersect(screen()); tap(b.center, cmd == "premi") } }
            "chiudi" -> { val way = listOf("Indietro", "Torna indietro", "Fatto", "Chiudi", "Annulla", "Non ora").firstNotNullOfOrNull { w -> nodes().firstOrNull { n -> SemanticsActions.OnClick in n.config && text(n).split(" | ").any { it.equals(w, true) } && ui { n.boundsInWindow }.let { it.width > 0 && it.overlaps(screen()) } }?.let { w to it } }; if (way == null) println("SENZA USCITA dopo $last") else { println("uscita da $last: ${way.first}"); tap(ui { way.second.boundsInWindow }.center) } }
            "punto" -> arg.split(' ').let { tap(Offset(it[0].toFloat() * density, it[1].toFloat() * density)) }
            "scrivi" -> { val n = nodes().firstOrNull { SemanticsActions.SetText in it.config && it.config.getOrNull(SemanticsProperties.Focused) == true } ?: nodes().firstOrNull { SemanticsActions.SetText in it.config }; if (n == null) println("NESSUN CAMPO") else { ui { n.config[SemanticsActions.SetText].action?.invoke(androidx.compose.ui.text.AnnotatedString(arg)) }; wait(300) } }
            "scorri" -> { val o = Offset(m[0] * density / 2, m[1] * density * .6f); val all = arg.toFloat(); repeat(10) { ui { scene!!.sendPointerEvent(PointerEventType.Scroll, o, Offset(0f, all / 10)) }; wait(20) }; wait(300) }
            "scatta" -> { last = arg; draw().close(); val f = File(out, "$arg.png"); draw().use { f.writeBytes(it.encodeToData(EncodedImageFormat.PNG)!!.bytes) }; println("FOTO ${f.name}") }
            "testi" -> println(nodes().filter { ui { it.boundsInWindow }.overlaps(screen()) }.map(::text).filter { it.isNotEmpty() }.distinct().joinToString("\n   ", "TESTI\n   "))
            else -> println("COMANDO IGNOTO $line")
        } } catch (e: Throwable) { println("ERRORE in \"$line\": $e"); e.stackTrace.take(14).forEach { println("    $it") }; if (scene == null && cmd == "avvia") break }
    }
    System.out.flush(); Runtime.getRuntime().halt(0)
}
