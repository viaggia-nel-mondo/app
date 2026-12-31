// Posizione, avvisi e fotocamera: l'iPhone chiede una volta sola, poi si cambia idea nelle Impostazioni.
@file:OptIn(ExperimentalForeignApi::class)
package ponte

import android.Manifest
import android.location.Location
import it.viaggio.giappone.Alerts
import it.viaggio.giappone.Arrivi
import it.viaggio.giappone.Segnale
import java.time.Instant
import kotlin.concurrent.Volatile
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.AVFoundation.*
import platform.CoreLocation.*
import platform.Foundation.*
import platform.UserNotifications.*
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.NSObject
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_time

// Classi e non object: davanti a un object nato da un oggetto di iPhone il compilatore, sul Mac, si blocca. Ce n'è comunque una sola per tipo.
internal val Bussola by lazy { ConBussola() }
internal val Avvisi by lazy { ConAvvisi() }

/** Dove si trova il telefono. Va creato sul filo principale: è lì che iPhone risponde. */
internal class ConBussola : NSObject(), CLLocationManagerDelegateProtocol {
    private val lm = CLLocationManager(); private val waiting = ArrayList<(Location?) -> Unit>(); private var asked: (() -> Unit)? = null
    init { lm.delegate = this; lm.desiredAccuracy = kCLLocationAccuracyNearestTenMeters }
    val status get() = lm.authorizationStatus
    val allowed get() = status == kCLAuthorizationStatusAuthorizedWhenInUse || status == kCLAuthorizationStatusAuthorizedAlways
    val exact get() = allowed && lm.accuracyAuthorization == CLAccuracyAuthorization.CLAccuracyAuthorizationFullAccuracy
    fun last(): Location? = if (allowed) lm.location?.let(::place) else null
    fun now(back: (Location?) -> Unit) = suMain { if (!allowed) back(null) else { waiting += back; if (waiting.size == 1) lm.requestLocation() } }
    fun ask(then: () -> Unit) { asked = then; lm.requestWhenInUseAuthorization() }
    private fun place(l: CLLocation): Location { val age = (-l.timestamp.timeIntervalSinceNow).coerceAtLeast(0.0); return l.coordinate.useContents { Location(latitude, longitude, l.horizontalAccuracy.toFloat().coerceAtLeast(0f), System.currentTimeMillis() - (age * 1000).toLong(), sinceBoot() - (age * 1e9).toLong(), l.speed.takeIf { it >= 0 }?.toFloat()) } }
    private fun tell(l: Location?) { val w = waiting.toList(); waiting.clear(); w.forEach { it(l) } }
    override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) = tell((didUpdateLocations.lastOrNull() as? CLLocation)?.let(::place))
    override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) = tell(last())
    override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) { if (status != kCLAuthorizationStatusNotDetermined) asked?.let { asked = null; it() } }
}
internal fun ultimaPosizione(): Location? = Bussola.last()
internal fun posizioneOra(back: (Location?) -> Unit) = Bussola.now(back)

private const val PLAN = "piano/"
/** Gli avvisi li tiene in coda l'iPhone e li dà all'ora giusta anche ad app chiusa. */
internal class ConAvvisi : NSObject(), UNUserNotificationCenterDelegateProtocol {
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()
    @Volatile private var state: Long? = null; private var turn = 0
    fun start() { center.delegate = this; center.setNotificationCategories(Alerts.hidden.map { (k, v) -> UNNotificationCategory.categoryWithIdentifier(k, emptyList<Any>(), emptyList<Any>(), v, 0u) }.toSet()); look {} }
    fun look(then: () -> Unit) = center.getNotificationSettingsWithCompletionHandler { s -> state = s?.authorizationStatus; then() }
    val status: Long get() = state ?: run { val done = dispatch_semaphore_create(0); look { dispatch_semaphore_signal(done) }; dispatch_semaphore_wait(done, dispatch_time(DISPATCH_TIME_NOW, 500_000_000L)); state ?: UNAuthorizationStatusNotDetermined }
    val allowed get() = status.let { it == UNAuthorizationStatusAuthorized || it == UNAuthorizationStatusProvisional || it == UNAuthorizationStatusEphemeral }
    fun ask(then: () -> Unit) = center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { _, _ -> look { suMain(then) } }

    private fun content(title: String, text: String, open: String, channel: String, until: Long?) = UNMutableNotificationContent().apply { setTitle(title); setBody(text); setSound(UNNotificationSound.defaultSound); setThreadIdentifier(channel); setCategoryIdentifier(channel); setUserInfo(mapOf<Any?, Any?>("apri" to open, "fino" to (until ?: Long.MAX_VALUE).toString())) }
    private fun add(id: String, c: UNMutableNotificationContent, t: UNNotificationTrigger?) = center.addNotificationRequest(UNNotificationRequest.requestWithIdentifier(id, c, t), null)
    private fun idOf(s: Segnale) = "$PLAN${s.id}/${s.at.epochSecond}"
    /** Rimpiazza quelli in coda; le sveglie chieste a mano restano. Quelli già scaduti spariscono anche dal centro notifiche. */
    fun plan(l: List<Segnale>) {
        val mine = ++turn
        center.getPendingNotificationRequestsWithCompletionHandler { all -> suMain {
            if (mine == turn) {
                val keep = l.map(::idOf).toSet(); center.removePendingNotificationRequestsWithIdentifiers(all.orEmpty().mapNotNull { (it as? UNNotificationRequest)?.identifier }.filter { it.startsWith(PLAN) && it !in keep })
                val now = Instant.now(); for (s in l) add(idOf(s), content(s.title, s.text, s.open, s.channel, s.until.epochSecond), UNTimeIntervalNotificationTrigger.triggerWithTimeInterval(((s.at.toEpochMilli() - now.toEpochMilli()) / 1000.0).coerceAtLeast(1.0), false))
            }
        } }
        center.getDeliveredNotificationsWithCompletionHandler { all -> val now = Instant.now().epochSecond; center.removeDeliveredNotificationsWithIdentifiers(all.orEmpty().mapNotNull { (it as? UNNotification)?.request }.filter { ((it.content.userInfo["fino"] as? String)?.toLongOrNull() ?: Long.MAX_VALUE) < now }.map { it.identifier }) }
    }
    fun show(s: Segnale) = add(s.id, content(s.title, s.text, s.open, s.channel, s.until.epochSecond), null)
    fun sveglia(hour: Int, minute: Int, text: String) = add("sveglia/$hour-$minute", content("⏰ È ora di muoversi", text, Alerts.MOVE, Alerts.MOVE, null), UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(NSDateComponents().apply { setHour(hour.toLong()); setMinute(minute.toLong()) }, false))
    fun clear() { turn++; center.removeAllPendingNotificationRequests(); center.removeAllDeliveredNotifications() }

    /** Con l'app aperta l'avviso compare lo stesso, in alto. */
    override fun userNotificationCenter(center: UNUserNotificationCenter, willPresentNotification: UNNotification, withCompletionHandler: (ULong) -> Unit) = withCompletionHandler(UNNotificationPresentationOptionBanner or UNNotificationPresentationOptionList or UNNotificationPresentationOptionSound)
    override fun userNotificationCenter(center: UNUserNotificationCenter, didReceiveNotificationResponse: UNNotificationResponse, withCompletionHandler: () -> Unit) { val open = didReceiveNotificationResponse.notification.request.content.userInfo["apri"] as? String; suMain { Arrivi.asked = open ?: Alerts.MOVE }; withCompletionHandler() }
}
internal fun programma(l: List<Segnale>) = suMain { Avvisi.plan(l) }
internal fun mostraAvviso(s: Segnale) { Avvisi.show(s) }
internal fun togliAvvisi() = suMain { Avvisi.clear() }

internal fun permesso(p: String): Boolean = when (p) {
    Manifest.permission.ACCESS_FINE_LOCATION -> Bussola.exact; Manifest.permission.ACCESS_COARSE_LOCATION -> Bussola.allowed
    Manifest.permission.CAMERA -> AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo) == AVAuthorizationStatusAuthorized
    Manifest.permission.POST_NOTIFICATIONS -> Avvisi.allowed; else -> true
}
private var refused = false
/** Vero solo mentre si risponde a chi ha appena detto no: la volta dopo l'iPhone non chiede più, e bisogna passare dalle Impostazioni. */
internal fun rifiutato(p: String) = refused
internal fun chiedi(l: List<String>, back: (Map<String, Boolean>) -> Unit) = suMain {
    var asked = false; val left = ArrayDeque(l)
    fun next() {
        val p = left.removeFirstOrNull(); if (p == null) { val r = l.associateWith(::permesso); refused = asked && r.values.none { it }; back(r); refused = false; return }
        when (p) {
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION -> if (Bussola.status == kCLAuthorizationStatusNotDetermined) { asked = true; Bussola.ask(::next) } else next()
            Manifest.permission.CAMERA -> if (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo) == AVAuthorizationStatusNotDetermined) { asked = true; AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { _ -> suMain(::next) } } else next()
            Manifest.permission.POST_NOTIFICATIONS -> if (Avvisi.status == UNAuthorizationStatusNotDetermined) { asked = true; Avvisi.ask(::next) } else next()
            else -> next()
        }
    }
    next()
}
