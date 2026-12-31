package it.viaggio.giappone.net

import it.viaggio.giappone.core.Mail
import java.io.Closeable
import java.io.IOException
import java.time.LocalDate

// Nelle versioni degli store la posta non si collega: restano solo i nomi, per il codice che li cita e che qui non parte mai.
class MailException(message: String, val refused: Boolean = false) : IOException(message)
class MailProvider(val name: String, val host: String, val page: String?, val help: String, val works: Boolean = true) { companion object { fun named(name: String): MailProvider? = null; fun of(email: String): MailProvider? = null } }
class Imap private constructor() : Closeable {
    fun login(user: String, password: String) {}
    fun bookings(since: LocalDate, places: List<String> = emptyList(), max: Int = 80, step: (Int, Int) -> Unit): List<Mail> = emptyList()
    override fun close() {}
    companion object { fun open(host: String): Imap = throw IOException("Posta non disponibile"); fun explain(e: IOException, host: String) = MailException("Su iPhone la posta non si collega.") }
}
