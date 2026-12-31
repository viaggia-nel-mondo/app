// Ciò che l'app chiede all'iPhone: aprire un sito, mandare qualcosa, scegliere foto e file, tenere acceso lo schermo.
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
package ponte

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import it.viaggio.giappone.Alerts
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.cinterop.*
import platform.CoreGraphics.CGRectMake
import platform.EventKit.EKEntityType
import platform.EventKit.EKEvent
import platform.EventKit.EKEventStore
import platform.EventKitUI.EKEventEditViewController
import platform.EventKitUI.EKEventEditViewDelegateProtocol
import platform.Foundation.*
import platform.Network.*
import platform.PassKit.PKAddPassesViewController
import platform.PassKit.PKPass
import platform.PhotosUI.*
import platform.UIKit.*
import platform.UniformTypeIdentifiers.*
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_get_global_queue
import platform.posix.CLOCK_MONOTONIC
import platform.posix.clock_gettime_nsec_np

typealias Type<T> = ponte.Class<T>

internal val app = Application()
internal val finestra = Activity()
internal val sistema get() = UIDevice.currentDevice.let { "${it.model}, ${it.systemName} ${it.systemVersion}" }

internal fun suMain(f: () -> Unit) { if (NSThread.isMainThread) f() else dispatch_async(dispatch_get_main_queue()) { f() } }

/** Dove l'app tiene i suoi dati (entrano nel backup del telefono) e ciò che si può sempre riscaricare. */
internal object Cartelle {
    private fun dir(d: NSSearchPathDirectory) = NSFileManager.defaultManager.URLForDirectory(d, NSUserDomainMask, null, true, null)!!.path!!
    val files = File(dir(NSApplicationSupportDirectory)).apply { mkdirs() }
    val cache = File(dir(NSCachesDirectory)).apply { mkdirs() }
    /** Le risposte dei servizi servono senza rete, ma nel backup occuperebbero posto per niente. */
    fun senzaBackup() { for (n in listOf("http", "offline")) { val f = File(files, n).apply { mkdirs() }; NSURL.fileURLWithPath(f.absolutePath).setResourceValue(true, NSURLIsExcludedFromBackupKey, null) } }
}
internal fun asset(name: String): InputStream? = File(pacchetto, name).takeIf { it.isFile }?.inputStream()

// ---------------------------------------------------------------- finestre
internal fun quadro(): UIWindow? = UIApplication.sharedApplication.connectedScenes.mapNotNull { it as? UIWindowScene }.flatMap { s -> s.windows.mapNotNull { it as? UIWindow } }.let { l -> l.firstOrNull { it.isKeyWindow() } ?: l.firstOrNull() }
private fun cima(): UIViewController? { var v = quadro()?.rootViewController ?: return null; while (true) v = v.presentedViewController?.takeIf { !it.isBeingDismissed() } ?: return v }
/** Chi risponde a una finestra di sistema va tenuto in vita finché resta aperta. */
private val vivi = ArrayList<Any>()
private fun mostra(c: UIViewController, d: Any?) {
    val top = cima() ?: throw ActivityNotFoundException("Nessuna finestra"); d?.let { vivi += it }
    // Su iPad i fogli piccoli vogliono sapere da dove spuntano.
    c.popoverPresentationController?.let { p -> p.sourceView = top.view; top.view.bounds.useContents { p.sourceRect = CGRectMake(size.width / 2, size.height - 80, 1.0, 1.0) } }
    top.presentViewController(c, true, null)
}
private fun chiudi(c: UIViewController, d: Any) { c.dismissViewControllerAnimated(true, null); vivi.remove(d) }

private fun vai(url: String) {
    val u = NSURL.URLWithString(strict(url)) ?: throw ActivityNotFoundException(url); val web = u.scheme?.lowercase().let { it == "https" || it == "http" }
    if (!web && !UIApplication.sharedApplication.canOpenURL(u)) throw ActivityNotFoundException(url)
    UIApplication.sharedApplication.openURL(u, emptyMap<Any?, Any>(), null)
}

internal fun apri(i: Intent) {
    when (i.action) {
        Intent.ACTION_VIEW, Intent.ACTION_SENDTO, Intent.ACTION_DIAL -> vai(i.data?.toString() ?: throw ActivityNotFoundException())
        Intent.ACTION_CHOOSER -> { val w = i.extras[Intent.EXTRA_INTENT] as Intent; mostra(UIActivityViewController(listOfNotNull(w.getStringExtra(Intent.EXTRA_TEXT), (w.extras[Intent.EXTRA_STREAM] as? Uri)?.let { NSURL.fileURLWithPath(it.file()) }), null), null) }
        Intent.ACTION_INSERT -> evento(i)
        AlarmClock.ACTION_SET_ALARM -> sveglia(i.extras[AlarmClock.EXTRA_HOUR] as Int, i.extras[AlarmClock.EXTRA_MINUTES] as Int, i.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty())
        Settings.ACTION_APP_NOTIFICATION_SETTINGS -> vai(UIApplicationOpenNotificationSettingsURLString)
        Settings.ACTION_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS -> vai(UIApplicationOpenSettingsURLString)
        else -> throw ActivityNotFoundException(i.action)
    }
}

/** Il volo nel calendario: si apre la pagina del telefono già compilata, e salva solo l'utente. */
private fun evento(i: Intent) {
    val store = EKEventStore()
    fun date(k: String) = NSDate.dateWithTimeIntervalSince1970((i.extras[k] as Long) / 1000.0)
    fun open() {
        val e = EKEvent.eventWithEventStore(store); e.title = i.getStringExtra(CalendarContract.Events.TITLE); e.location = i.getStringExtra(CalendarContract.Events.EVENT_LOCATION); e.notes = i.getStringExtra(CalendarContract.Events.DESCRIPTION)
        e.startDate = date(CalendarContract.EXTRA_EVENT_BEGIN_TIME); e.endDate = date(CalendarContract.EXTRA_EVENT_END_TIME)
        val c = EKEventEditViewController(); val d = object : NSObject(), EKEventEditViewDelegateProtocol { override fun eventEditViewController(controller: EKEventEditViewController, didCompleteWithAction: Long) = chiudi(controller, this) }
        c.eventStore = store; c.event = e; c.editViewDelegate = d; mostra(c, d)
    }
    // Da iOS 17 quella pagina non ha bisogno di permessi; prima sì.
    if (NSProcessInfo.processInfo.operatingSystemVersion.useContents { majorVersion } >= 17) open()
    else store.requestAccessToEntityType(EKEntityType.EKEntityTypeEvent) { ok, _ -> suMain { if (ok) open() else avviso("Per aggiungere il volo serve il permesso del calendario, in Impostazioni.", true) } }
}
private fun sveglia(hour: Int, minute: Int, text: String) {
    if (!permesso(android.Manifest.permission.POST_NOTIFICATIONS)) throw ActivityNotFoundException()
    Avvisi.sveglia(hour, minute, text); avviso("Ti avviso alle ${"$hour".padStart(2, '0')}:${"$minute".padStart(2, '0')}", false)
}

// ---------------------------------------------------------------- appunti
internal fun copia(text: String, secret: Boolean) = suMain {
    // Un codice di prenotazione non passa agli altri dispositivi e dopo due minuti sparisce dagli appunti.
    if (secret) UIPasteboard.generalPasteboard.setItems(listOf(mapOf<Any?, Any?>("public.utf8-plain-text" to text)), mapOf<Any?, Any?>(UIPasteboardOptionLocalOnly to true, UIPasteboardOptionExpirationDate to NSDate.dateWithTimeIntervalSinceNow(120.0)))
    else UIPasteboard.generalPasteboard.string = text
}
/** Nullo se non c'è niente; vuoto se l'utente non ha voluto far leggere gli appunti. */
internal fun appunti(): String? = UIPasteboard.generalPasteboard.let { p -> if (!p.hasStrings && !p.hasURLs) null else p.string ?: p.URL?.absoluteString ?: "" }

// ---------------------------------------------------------------- foto e file
/** Una risposta sola, anche se la finestra viene chiusa trascinandola giù. */
private class Una<T>(private val back: (T) -> Unit) { private var done = false; fun volta(v: T) { if (!done) { done = true; back(v) } } }
private class ScegliFoto(back: (List<Uri>) -> Unit) : NSObject(), PHPickerViewControllerDelegateProtocol, UIAdaptivePresentationControllerDelegateProtocol {
    private val una = Una(back)
    private fun rispondi(l: List<Uri>) { vivi.remove(this); una.volta(l) }
    override fun presentationControllerDidDismiss(presentationController: UIPresentationController) = rispondi(emptyList())
    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, null); val all = didFinishPicking.mapNotNull { (it as? PHPickerResult)?.itemProvider }; if (all.isEmpty()) return rispondi(emptyList())
        val out = arrayOfNulls<Uri>(all.size); var left = all.size; val dir = File(Cartelle.cache, "scelte").apply { deleteRecursively(); mkdirs() }
        all.forEachIndexed { i, p -> p.loadFileRepresentationForTypeIdentifier(UTTypeImage.identifier) { url, _ ->
            // Il file che dà iPhone sparisce appena si esce da qui: se ne tiene una copia finché l'app non l'ha letto.
            val f = url?.path?.let { File(it) }?.let { from -> try { from.copyTo(File(dir, "$i.${from.name.substringAfterLast('.', "jpg")}"), true) } catch (_: IOException) { null } }
            suMain { out[i] = f?.let { Uri.of(it.absolutePath) }; if (--left == 0) rispondi(out.filterNotNull()) }
        } }
    }
}
internal fun foto(max: Int, back: (List<Uri>) -> Unit) = suMain {
    val conf = PHPickerConfiguration().apply { selectionLimit = max.toLong(); filter = PHPickerFilter.imagesFilter(); preferredAssetRepresentationMode = PHPickerConfigurationAssetRepresentationModeCompatible }
    val c = PHPickerViewController(conf); val d = ScegliFoto(back); c.delegate = d; mostra(c, d); c.presentationController?.delegate = d
}
private class ScegliFile(back: (List<NSURL>) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol, UIAdaptivePresentationControllerDelegateProtocol {
    private val una = Una(back)
    private fun rispondi(l: List<NSURL>) { vivi.remove(this); una.volta(l) }
    override fun presentationControllerDidDismiss(presentationController: UIPresentationController) = rispondi(emptyList())
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) = rispondi(didPickDocumentsAtURLs.filterIsInstance<NSURL>())
    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) = rispondi(emptyList())
}
private fun kind(mime: String): UTType? = when { mime == "*/*" -> UTTypeItem; mime == "application/octet-stream" -> UTTypeData; mime == "image/*" -> UTTypeImage; mime.startsWith("text/") -> UTTypeText; mime == "application/zip" || mime.endsWith("zip-compressed") -> UTTypeZIP; mime == "application/vnd.apple.pkpass" -> UTType.typeWithIdentifier("com.apple.pkpass"); else -> UTType.typeWithMIMEType(mime) }
internal fun documenti(kinds: List<String>, many: Boolean, back: (List<Uri>) -> Unit) = suMain {
    val c = UIDocumentPickerViewController(forOpeningContentTypes = kinds.mapNotNull(::kind).distinct().ifEmpty { listOf(UTTypeItem) }, asCopy = true)
    val d = ScegliFile { l -> back(l.mapNotNull { it.path?.let(Uri::of) }) }; c.allowsMultipleSelection = many; c.delegate = d; mostra(c, d); c.presentationController?.delegate = d
}
/** Un file nuovo dove vuole l'utente: prima si sceglie il posto, poi l'app ci scrive dentro. Il file va spostato e non copiato: di una copia iPhone non fa più scrivere niente. */
internal fun nuovoFile(name: String, back: (Uri?) -> Unit) = suMain {
    val f = File(File(Cartelle.cache, "nuovo").apply { deleteRecursively(); mkdirs() }, name).apply { writeText(" ") }
    val c = UIDocumentPickerViewController(forExportingURLs = listOf(NSURL.fileURLWithPath(f.absolutePath)), asCopy = false)
    val d = ScegliFile { l -> val u = l.firstOrNull(); back(u?.path?.let { p -> Fuori.open[p] = u; Uri.of(p) }) }; c.delegate = d; mostra(c, d); c.presentationController?.delegate = d
}

/** I file scelti fuori dall'app: iPhone dà un permesso che va conservato, altrimenti al prossimo avvio non ci si scrive più. */
private object Fuori {
    val open = HashMap<String, NSURL>()
    private fun mark(path: String) = File(File(Cartelle.files, "permessi").apply { mkdirs() }, path.hashCode().toUInt().toString(16) + path.length)
    fun keep(path: String, on: Boolean) {
        if (!on) { mark(path).delete(); open.remove(path); return }
        val u = url(path) ?: return; val held = u.startAccessingSecurityScopedResource()
        try { u.bookmarkDataWithOptions(0u, null, null, null)?.let { mark(path).writeBytes(it.toByteArray()) } } finally { if (held) u.stopAccessingSecurityScopedResource() }
    }
    fun url(path: String): NSURL? = open[path] ?: mark(path).takeIf { it.exists() }?.let { NSURL.URLByResolvingBookmarkData(it.readBytes().toNSData(), 0u, null, null, null) }?.also { open[path] = it }
    /** Si scrive dentro il file com'è: il permesso vale per lui, non per la cartella in cui sta. */
    fun write(path: String, b: ByteArray) {
        val u = url(path) ?: throw IOException("Il file non c'è più"); val held = u.startAccessingSecurityScopedResource(); var ok = false
        try { NSFileCoordinator(null).coordinateWritingItemAtURL(u, 0u, null) { to -> ok = to != null && b.toNSData().writeToURL(to, false) } } finally { if (held) u.stopAccessingSecurityScopedResource() }
        if (!ok) throw IOException("Non riesco a scrivere il file")
    }
}
internal fun scrivi(u: Uri): OutputStream? {
    val path = u.file(); if (path.startsWith(Cartelle.cache.absolutePath) || path.startsWith(Cartelle.files.absolutePath)) return File(path).outputStream()
    return object : ByteArrayOutputStream() { private var done = false; override fun close() { if (!done) { done = true; Fuori.write(path, toByteArray()) } } }
}
internal fun ricorda(u: Uri, on: Boolean) = Fuori.keep(u.file(), on)

/** Un file aperto con l'app: iPhone lo presta soltanto, quindi se ne tiene una copia, ognuno nella sua cartella, fino al prossimo avvio. */
internal fun arrivato(u: NSURL): Uri? {
    val held = u.startAccessingSecurityScopedResource(); var out: File? = null
    try { NSFileCoordinator(null).coordinateReadingItemAtURL(u, 0u, null) { from -> from?.path?.let { p -> out = try { File(p).copyTo(File(File(Cartelle.cache, "arrivi/${sinceBoot()}").apply { mkdirs() }, File(p).name), true) } catch (_: IOException) { null } } } } finally { if (held) u.stopAccessingSecurityScopedResource() }
    if (u.path?.contains("/Inbox/") == true) File(u.path!!).delete()
    return out?.let { Uri.of(it.absolutePath) }
}

/** Il biglietto originale va nel Wallet: conferma l'utente. */
internal fun wallet(b: ByteArray): Boolean {
    if (!PKAddPassesViewController.canAddPasses()) return false
    val pass = try { memScoped { val e = alloc<ObjCObjectVar<NSError?>>(); PKPass(b.toNSData(), e.ptr).takeIf { e.value == null } } } catch (_: RuntimeException) { null } ?: return false
    mostra(PKAddPassesViewController(pass), null); return true
}

// ---------------------------------------------------------------- schermo
private var before: Double? = null; private var wanted = -1f
/** La luce dello schermo vale per tutto il telefono: uscendo dall'app si rimette com'era. */
internal fun luce(v: Float) = suMain { wanted = v; accendi(v) }
private fun accendi(v: Float) { val s = UIScreen.mainScreen; if (v >= 0) { if (before == null) before = s.brightness; s.brightness = v.toDouble() } else { before?.let { s.brightness = it }; before = null } }
private val awake = HashSet<String>()
internal fun sveglio(who: String, on: Boolean) = suMain { if (on) awake += who else awake -= who; UIApplication.sharedApplication.idleTimerDisabled = awake.isNotEmpty() }
private var secret = false; private var cover: UIView? = null
/** Cambiando app iPhone fotografa la pagina: se mostra un biglietto si copre. */
internal fun nascondi(on: Boolean) { secret = on }
private var ink = true
internal fun barraScura() = ink
internal fun barraScura(v: Boolean) { ink = v; suMain { vesti() } }
/** Ora e batteria, tastiera e finestre di sistema seguono il tema dell'app, non quello del telefono. */
internal fun vesti() { quadro()?.overrideUserInterfaceStyle = if (ink) UIUserInterfaceStyle.UIUserInterfaceStyleLight else UIUserInterfaceStyle.UIUserInterfaceStyleDark }
internal fun movimento() = !UIAccessibilityIsReduceMotionEnabled()

/** Quando l'app perde e riprende lo schermo. */
internal fun esce() { accendi(-1f); if (secret) quadro()?.let { w -> cover = UIVisualEffectView(UIBlurEffect.effectWithStyle(UIBlurEffectStyle.UIBlurEffectStyleRegular)).apply { setFrame(w.bounds); w.addSubview(this) } } }
internal fun rientra() { cover?.removeFromSuperview(); cover = null; if (wanted >= 0) accendi(wanted); vesti() }
/** L'app è stata lasciata: si scrive ciò che aspettava e si chiede mezzo minuto per finire copia e iCloud. */
internal fun lasciata() {
    android.content.SharedPreferences.flush(); Cartelle.senzaBackup(); val a = UIApplication.sharedApplication; var id = UIBackgroundTaskInvalid
    fun end() { if (id != UIBackgroundTaskInvalid) { a.endBackgroundTask(id); id = UIBackgroundTaskInvalid } }
    id = a.beginBackgroundTaskWithExpirationHandler { end() }; platform.darwin.dispatch_after(platform.darwin.dispatch_time(platform.darwin.DISPATCH_TIME_NOW, 25_000_000_000L), dispatch_get_main_queue()) { end() }
}
internal fun sinceBoot(): Long = clock_gettime_nsec_np(CLOCK_MONOTONIC.convert()).toLong()

// ---------------------------------------------------------------- rete
private var watch: NSObject? = null
internal fun rete(f: (Boolean) -> Unit) { val m = nw_path_monitor_create(); watch = m; nw_path_monitor_set_update_handler(m) { p -> f(nw_path_get_status(p) == nw_path_status_satisfied) }; nw_path_monitor_set_queue(m, dispatch_get_main_queue()); nw_path_monitor_start(m) }
