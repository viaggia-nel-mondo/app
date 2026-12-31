// Da qui l'iPhone fa partire l'app: sono le tre cose che chiama, passando da ingresso, il piccolo programma in Swift della cartella xcode.
@file:OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
package it.viaggio.giappone

import androidx.compose.ui.window.ComposeUIViewController
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.Platform
import kotlin.native.setUnhandledExceptionHook
import kotlin.native.terminateWithUnhandledException
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSURL
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIViewController
import ponte.*

/** All'avvio, prima della pagina: così anche un avviso toccato ad app chiusa apre la pagina giusta. */
fun avvio() {
    if (Platform.isDebugBinary) (NSProcessInfo.processInfo.environment["VIAGGIO_PROVA"] as? String)?.let(::prova)
    File(Cartelle.cache, "arrivi").deleteRecursively(); Cartelle.senzaBackup(); Avvisi.start(); ultimaPosizione(); val c = NSNotificationCenter.defaultCenter; val main = NSOperationQueue.mainQueue
    c.addObserverForName(UIApplicationWillResignActiveNotification, null, main) { _ -> esce() }
    c.addObserverForName(UIApplicationDidBecomeActiveNotification, null, main) { _ -> rientra(); Avvisi.look {} }
}
/** Solo nelle costruzioni di prova: si parte dal viaggio inventato della cartella [dir], dove restano scritti anche gli errori che chiudono l'app. */
private fun prova(dir: String) {
    setUnhandledExceptionHook { e -> try { File(dir, "errori.txt").appendText(e.stackTraceToString() + "\n\n") } catch (_: Throwable) { }; terminateWithUnhandledException(e) }
    // Le foto per l'App Store si fanno come se fosse mattina: di sera la giornata del viaggio inventato sarebbe già finita.
    (NSProcessInfo.processInfo.environment["VIAGGIO_ORA"] as? String)?.let { spostato = LocalDate.now().atTime(LocalTime.parse(it)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() - System.currentTimeMillis() }
    val from = File(dir, "viaggio.json"); if (from.exists()) File(File(Cartelle.files, "scelte").apply { mkdirs() }, "viaggio.json").writeText(aOggi(from.readText(), LocalDate.now()))
}
/** La pagina, a tutto schermo. */
fun pagina(): UIViewController = ComposeUIViewController { Radice() }
/** Un file aperto con l'app: da Mail, da File, da una chat. */
fun aperto(url: NSURL) { arrivato(url)?.let { Arrivi.files += it } }
