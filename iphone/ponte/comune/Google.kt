package it.viaggio.giappone.net

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import it.viaggio.giappone.core.Cloud
import it.viaggio.giappone.core.Mail
import it.viaggio.giappone.core.SyncException
import java.io.IOException
import java.time.LocalDate

/**
 * Su iPhone non si entra con un account dell'app: vale quello Apple già scelto nel telefono, e i viaggi stanno in iCloud.
 * I nomi sono quelli che il resto dell'app usa con Google, così il codice che aggiorna i viaggi è lo stesso.
 */
class GoogleLogin(ctx: Context) {
    class Answer(val token: String?, val ask: PendingIntent?)
    /** [user] è chi era entrato l'ultima volta: se nel telefono è cambiato l'account Apple ci si ferma, perché i viaggi di uno non finiscano nell'altro. */
    suspend fun enter(user: String?, scope: String = SCOPE): Answer {
        val me = ponte.chiSono(user.isNullOrEmpty())
        if (!user.isNullOrEmpty() && user != me) throw SyncException("Su questo iPhone è cambiato l'account Apple. Tocca Esci e poi attiva di nuovo iCloud.")
        return Answer(me, null)
    }
    fun read(data: Intent?, scope: String = SCOPE): Answer = throw SyncException("iCloud non ha risposto. Riprova.")
    suspend fun forget(token: String) {}
    companion object { const val SCOPE = "icloud"; const val MAIL = "posta" }
}

class DriveDenied : IOException("scaduto")

/** Lo spazio di iCloud riservato a quest'app: è dell'utente, e chi fa l'app non lo può leggere. */
class DriveCloud(private val token: String, base: String = "") : Cloud by ponte.nuvola { fun who() = token }

/** Nella versione degli store la posta non si legge. */
class GmailBox(token: String, base: String = "") { suspend fun bookings(since: LocalDate, places: List<String> = emptyList(), max: Int = 80, step: (Int, Int) -> Unit): List<Mail> = emptyList() }
