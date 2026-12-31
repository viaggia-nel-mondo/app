package it.viaggio.giappone

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import it.viaggio.giappone.core.Notice
import it.viaggio.giappone.core.World
import it.viaggio.giappone.net.SavedDays
import java.time.Instant
import java.time.ZoneId

/**
 * Avvisi calcolati sul telefono, senza server. C'è sempre una sola sveglia di sistema, quella del prossimo avviso:
 * cambiando o cancellando il viaggio basta ricalcolarla.
 */
object Alerts {
    const val MOVE = "muoviti"; const val SALE = "prenota"; const val OPEN = "apri"; const val CHECK = "checkin"

    /** [fire]: mostra anche gli avvisi arrivati all'ora giusta. L'app aperta si limita a rimettere la sveglia. */
    @Synchronized fun refresh(ctx: Context, fire: Boolean = false) {
        val prefs = ctx.getSharedPreferences("viaggio", Context.MODE_PRIVATE); val now = Instant.now()
        if (World.empty) World.load(prefs.getString("world", null))
        val all = SavedDays.notices(prefs.all, now, ZoneId.systemDefault())
        if (fire) {
            val last = Instant.ofEpochMilli(prefs.getLong("alerted", 0))
            all.filter { it.at > last && it.at <= now && it.until > now }.forEach { show(ctx, it) }
            prefs.edit().putLong("alerted", now.toEpochMilli()).apply()
        }
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(ctx, 1, Intent(ctx, AlertReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val next = all.firstOrNull { it.at > now }
        if (next == null) { am.cancel(pi); return }
        val at = next.at.toEpochMilli()
        if (punctual(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    /** Falso se manca il permesso o se gli avvisi dell'app sono spenti in Android. */
    fun allowed(ctx: Context) = NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    /** Falso se Android può ritardare gli avvisi di qualche minuto. Nella versione del Play Store il permesso lo dà l'utente. */
    fun punctual(ctx: Context) = Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    fun askPunctual(ctx: Context) { if (Build.VERSION.SDK_INT >= 31) try { ctx.startActivity(Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + ctx.packageName))) } catch (_: android.content.ActivityNotFoundException) {} }

    fun clear(ctx: Context) = NotificationManagerCompat.from(ctx).cancelAll()

    private const val TRIAL = "prova"
    fun hello(ctx: Context, lead: Int) = trial(ctx, "Avvisi attivi", "Ti scrivo $lead minuti prima di ogni partenza.")
    fun trial(ctx: Context, title: String = "Notifica di prova", text: String = "Se la leggi, gli avvisi funzionano.") = show(ctx, Notice(Instant.now(), Instant.now().plusSeconds(300), TRIAL, title, text))

    private fun channels(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
        NotificationChannel(MOVE, "È ora di muoversi", NotificationManager.IMPORTANCE_HIGH), NotificationChannel(SALE, "Prenotazioni che aprono", NotificationManager.IMPORTANCE_HIGH), NotificationChannel(CHECK, "Check-in dei voli", NotificationManager.IMPORTANCE_HIGH)))

    /** L'utente ha spento in Android solo questo tipo di avviso. */
    fun muted(ctx: Context, channel: String) = ctx.getSystemService(NotificationManager::class.java).getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE

    /** Suono, vibrazione e blocco schermo si scelgono nella pagina di Android, che elenca i tipi solo se esistono già. */
    fun settings(ctx: Context) {
        channels(ctx)
        try { ctx.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)) } catch (_: android.content.ActivityNotFoundException) {}
    }

    private fun show(ctx: Context, n: Notice) {
        if (!allowed(ctx) || Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        channels(ctx)
        val fly = n.ticket != null; val channel = if (fly) CHECK else if (n.sale) SALE else MOVE
        val open = PendingIntent.getActivity(ctx, if (fly) n.id.hashCode() else if (n.sale) 3 else 2, Intent(ctx, AppActivity::class.java).putExtra(OPEN, if (fly) "$CHECK/${n.ticket}" else channel), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun base() = NotificationCompat.Builder(ctx, channel).setSmallIcon(if (fly) R.drawable.ic_takeoff else if (n.sale) R.drawable.ic_day else R.drawable.ic_train).setColor(0xFFC8372D.toInt()).setCategory(NotificationCompat.CATEGORY_REMINDER)
        // Con il telefono bloccato, se l'utente nasconde i contenuti riservati, si vede solo la frase generica.
        val b = base().setContentTitle(n.title).setContentText(n.text).setStyle(NotificationCompat.BigTextStyle().bigText(n.text)).setContentIntent(open).setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(base().setContentTitle(if (n.id == TRIAL) n.title else if (fly) "Check-in aperto" else if (n.sale) "Una prenotazione sta per aprire" else "È ora di muoversi").build())
        if (!n.sale && !fly) b.setTimeoutAfter((n.until.toEpochMilli() - System.currentTimeMillis() + 900_000).coerceAtLeast(60_000))
        try { NotificationManagerCompat.from(ctx).notify(channel, if (n.sale || fly) n.id.hashCode() else if (n.id == TRIAL) 4 else 1, b.build()) } catch (_: SecurityException) {}
    }
}

/** All'ora dell'avviso, dopo un riavvio, un aggiornamento dell'app o un cambio d'ora. */
class AlertReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) = Alerts.refresh(ctx, fire = true)
}