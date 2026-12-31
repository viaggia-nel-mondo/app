package it.viaggio.giappone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.provider.Settings
import it.viaggio.giappone.core.Notice
import it.viaggio.giappone.core.World
import it.viaggio.giappone.net.SavedDays
import java.time.Instant
import java.time.ZoneId
import ponte.*

/** Un avviso pronto per il sistema. [open] dice quale pagina aprire toccandolo; [hidden] è ciò che si legge a telefono bloccato, se l'utente nasconde i contenuti. */
internal class Segnale(val id: String, val at: Instant, val until: Instant, val title: String, val text: String, val open: String, val channel: String)

/**
 * Avvisi calcolati sul telefono, senza server. A differenza di Android l'app chiusa non può rifare i conti: ogni volta che la si usa
 * si consegnano al sistema tutti quelli dei giorni a venire, e si buttano i vecchi.
 */
object Alerts {
    const val MOVE = "muoviti"; const val SALE = "prenota"; const val OPEN = "apri"; const val CHECK = "checkin"
    /** Ne può tenere in coda 64: qualcuno resta libero per le sveglie. */
    private const val MOST = 56
    private const val TRIAL = "prova"; private val lock = Any()
    val hidden = mapOf(MOVE to "È ora di muoversi", SALE to "Una prenotazione sta per aprire", CHECK to "Check-in aperto")

    fun refresh(ctx: Context, fire: Boolean = false): Unit = synchronized(lock) {
        val prefs = ctx.getSharedPreferences("viaggio", Context.MODE_PRIVATE); val now = Instant.now(); val all = prefs.all; val zone = ZoneId.systemDefault()
        if (World.empty) World.load(prefs.getString("world", null))
        // Il calcolo guarda quattro giorni per volta: si ripete più avanti, così gli avvisi arrivano anche a chi non apre l'app per un mese.
        val later = if (all["alerts"] != true) emptyList() else (1..7).flatMap { k -> SavedDays.notices(all, now.plusSeconds(k * 4 * 86_400L), zone).filter { !it.sale && it.ticket == null } }
        programma((SavedDays.notices(all, now, zone) + later).filter { it.at > now }.distinctBy { it.id to it.at }.sortedBy { it.at }.take(MOST).map(::signal))
    }
    private fun signal(n: Notice): Segnale { val c = if (n.ticket != null) CHECK else if (n.sale) SALE else MOVE; return Segnale(n.id, n.at, n.until, n.title, n.text, if (n.ticket != null) "$CHECK/${n.ticket}" else c, c) }

    fun allowed(ctx: Context) = permesso(Manifest.permission.POST_NOTIFICATIONS)
    /** iPhone li dà sempre all'ora giusta. */
    fun punctual(ctx: Context) = true
    fun askPunctual(ctx: Context) {}
    fun clear(ctx: Context) = togliAvvisi()
    fun hello(ctx: Context, lead: Int) = trial(ctx, "Avvisi attivi", "Ti scrivo $lead minuti prima di ogni partenza.")
    fun trial(ctx: Context, title: String = "Notifica di prova", text: String = "Se la leggi, gli avvisi funzionano.") { if (allowed(ctx)) mostraAvviso(Segnale(TRIAL, Instant.now(), Instant.now().plusSeconds(300), title, text, MOVE, MOVE)) }
    /** Su iPhone si spengono tutti insieme, non tipo per tipo. */
    fun muted(ctx: Context, channel: String) = false
    fun settings(ctx: Context) = ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS))
}
