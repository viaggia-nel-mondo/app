package it.viaggio.giappone.net

import it.viaggio.giappone.core.Bookings
import it.viaggio.giappone.core.Mail
import it.viaggio.giappone.core.Mime
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.DateTimeException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

class MailException(message: String, val refused: Boolean = false) : IOException(message)

/** Come ci si collega a ogni fornitore. [page] è dove si crea la password dedicata, se serve. */
class MailProvider(val name: String, val host: String, val page: String?, val help: String, val works: Boolean = true) {
    companion object {
        private const val OWN = "Usa la password della tua casella."
        private val list = listOf(
            listOf("gmail.com", "googlemail.com") to MailProvider("Gmail", "imap.gmail.com", "https://myaccount.google.com/apppasswords", "Serve una password per le app: 16 lettere create da Google solo per questa app. Quella normale non funziona. Per crearla deve essere attiva la verifica in due passaggi."),
            listOf("icloud.com", "me.com", "mac.com") to MailProvider("iCloud", "imap.mail.me.com", "https://account.apple.com/account/manage", "Serve una password specifica per l'app, da creare nel tuo account Apple alla voce Accesso e sicurezza."),
            listOf("yahoo.it", "yahoo.com", "ymail.com") to MailProvider("Yahoo", "imap.mail.yahoo.com", "https://login.yahoo.com/account/security", "Serve una password per l'app, da creare in Sicurezza account."),
            listOf("libero.it", "inwind.it", "iol.it", "blu.it", "giallo.it") to MailProvider("Libero", "imapmail.libero.it", null, OWN),
            listOf("virgilio.it") to MailProvider("Virgilio", "in.virgilio.it", null, OWN),
            listOf("tiscali.it") to MailProvider("Tiscali", "imap.tiscali.it", null, OWN),
            listOf("aruba.it") to MailProvider("Aruba", "imaps.aruba.it", null, OWN),
            listOf("gmx.com", "gmx.net") to MailProvider("GMX", "imap.gmx.com", null, OWN),
            listOf("outlook.com", "outlook.it", "hotmail.com", "hotmail.it", "live.com", "live.it", "msn.com") to MailProvider("Outlook", "outlook.office365.com", null, "Microsoft non accetta più le password nelle app esterne. Apri la mail della prenotazione, seleziona tutto il testo, tocca Condividi e scegli Viaggia nel mondo. Oppure inoltra le conferme a una casella Gmail e collega quella.", false),
        )
        fun named(name: String): MailProvider? = list.firstOrNull { it.second.name == name }?.second
        fun of(email: String): MailProvider? { val d = email.substringAfter('@', "").trim().lowercase(); return list.firstOrNull { d in it.first }?.second }
    }
}

/** Come si cercano le conferme in Gmail, sia con l'accesso Google sia con la password dedicata. */
object GmailWords {
    const val WORDS = "{conferma confermata confermato prenotazione itinerario volo biglietto booking reservation confirmed confirmation flight ticket cancelled}"
    fun names(places: List<String>) = places.filter { p -> p.length > 2 && p.all { it.isLetterOrDigit() && it.code < 128 || it == ' ' || it == '-' } }.take(12)
    private fun q(since: LocalDate, s: String) = "after:${since.year}/${since.monthValue}/${since.dayOfMonth} $s -in:sent -in:chats"
    fun all(since: LocalDate) = q(since, "subject:$WORDS")
    /** Le mail che nominano i luoghi del viaggio; nullo se non se ne conoscono. */
    fun near(since: LocalDate, places: List<String>) = names(places).takeIf { it.isNotEmpty() }?.let { l -> q(since, "{${l.joinToString(" ") { it.replace(' ', '-') }}} $WORDS") }
}

/**
 * Lettura di una casella con il protocollo IMAP, sempre cifrato. La cartella si apre con EXAMINE e i messaggi con PEEK:
 * il server non può segnarli come letti, spostarli o cancellarli per conto nostro.
 */
class Imap(private val socket: Socket) : Closeable {
    class Line(val text: String, val data: List<ByteArray>)
    private class Refused(message: String) : IOException(message)
    private val input = BufferedInputStream(socket.getInputStream(), 65536)
    private var n = 0
    private var gmail = false

    init { if (!line().text.startsWith("* OK")) throw MailException("Il server di posta non accetta il collegamento.") }

    private fun line(): Line {
        val text = StringBuilder(); val data = mutableListOf<ByteArray>()
        while (true) {
            val b = ByteArrayOutputStream()
            while (true) { val c = input.read(); if (c < 0) throw IOException("chiuso"); if (c == 10) break; b.write(c); if (b.size() > MAX_LINE) throw IOException("riga troppo lunga") }
            val s = b.toString("ISO-8859-1").trimEnd('\r'); text.append(s)
            val size = Regex("\\{(\\d+)\\}$").find(s)?.groupValues?.get(1)?.toLongOrNull() ?: return Line(text.toString(), data)
            if (size > MAX_MAIL + 1024) throw IOException("messaggio troppo grande")
            val d = ByteArray(size.toInt()); var k = 0
            while (k < d.size) { val r = input.read(d, k, d.size - k); if (r < 0) throw IOException("chiuso"); k += r }
            data += d
        }
    }

    private fun send(s: String) { socket.getOutputStream().apply { write((s + "\r\n").toByteArray(Charsets.ISO_8859_1)); flush() } }
    private fun run(command: String): List<Line> {
        val tag = "v${++n}"; send("$tag $command"); val out = mutableListOf<Line>()
        while (true) {
            val l = line()
            if (!l.text.startsWith("$tag ")) { out += l; continue }
            if (l.text.startsWith("$tag OK", true)) return out
            throw Refused(l.text.substringAfter(' '))
        }
    }
    private fun quote(s: String): String { require(s.all { it.code in 32..255 }); return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"" }

    fun login(user: String, password: String) {
        try {
            if ("AUTH=PLAIN" in run("CAPABILITY").joinToString(" ") { it.text.uppercase() }) {
                val tag = "v${++n}"; send("$tag AUTHENTICATE PLAIN")
                // Le credenziali partono solo quando il server le chiede.
                if (!line().text.startsWith("+")) throw Refused("")
                send(Base64.getEncoder().encodeToString("\u0000$user\u0000$password".toByteArray()))
                while (true) { val l = line(); if (l.text.startsWith("$tag OK", true)) break; if (l.text.startsWith("$tag ")) throw Refused(l.text); if (l.text.startsWith("+")) send("") }
            } else run("LOGIN ${quote(user)} ${quote(password)}")
        } catch (_: Refused) { throw MailException("Accesso rifiutato: controlla indirizzo e password.", true) } catch (_: IllegalArgumentException) { throw MailException("La password contiene caratteri che il server non accetta.") }
        gmail = "X-GM-EXT-1" in run("CAPABILITY").joinToString(" ") { it.text.uppercase() }
    }

    /** Su Gmail la cartella con tutta la posta, altrove quella in arrivo e le cartelle personali. */
    private fun folders(): List<String> {
        val all = run("LIST \"\" \"*\"").mapNotNull { l ->
            val m = Regex("^\\* LIST \\(([^)]*)\\) (?:\"[^\"]*\"|NIL) (.+)$").find(l.text) ?: return@mapNotNull null
            val name = if (l.data.isNotEmpty()) String(l.data.last(), Charsets.ISO_8859_1) else m.groupValues[2].trim().let { if (it.startsWith("\"")) it.trim('"').replace("\\\"", "\"").replace("\\\\", "\\") else it }
            m.groupValues[1].lowercase() to name
        }.filter { "\\noselect" !in it.first }
        all.firstOrNull { "\\all" in it.first }?.let { return listOf(it.second) }
        val no = Regex("(?i)trash|junk|spam|sent|draft|cestino|bozz|inviat|indesiderat|eliminat|deleted|posta inviata")
        return (listOf("INBOX") + all.filter { (f, name) -> !name.equals("INBOX", true) && !no.containsMatchIn("$f $name") }.map { it.second }).take(12)
    }

    private val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    /** Prima le mail che nominano i luoghi del viaggio, poi tutte quelle che da come sono scritte sembrano conferme. */
    private fun search(since: LocalDate, places: List<String>): List<Long> {
        val names = GmailWords.names(places)
        val day = "SINCE ${since.dayOfMonth}-${months[since.monthValue - 1]}-${since.year} "
        fun any(k: String, l: List<String>) = l.dropLast(1).fold("$k \"${l.last()}\"") { q, p -> "OR $k \"$p\" $q" }
        val all = if (gmail) "X-GM-RAW \"${GmailWords.all(since)}\"" else day + any("SUBJECT", listOf("conferma", "prenotazione", "biglietto", "volo", "itinerar", "booking", "reservation", "confirm", "flight", "ticket", "cancel"))
        val near = if (names.isEmpty()) emptyList() else find(if (gmail) "X-GM-RAW \"${GmailWords.near(since, places)}\"" else day + any("TEXT", names))
        return (near.take(400) + find(all).take(500)).distinct()
    }
    private fun find(q: String): List<Long> {
        return run("UID SEARCH $q").filter { it.text.startsWith("* SEARCH") }.flatMap { l -> l.text.removePrefix("* SEARCH").trim().split(' ').mapNotNull { it.toLongOrNull() } }.sortedDescending()
    }

    private fun fetch(ids: List<Long>, what: String) = run("UID FETCH ${ids.joinToString(",")} ($what)").mapNotNull { l ->
        val id = Regex("\\bUID (\\d+)").find(l.text)?.groupValues?.get(1)?.toLong() ?: return@mapNotNull null
        val day = Regex("INTERNALDATE \"\\s?(\\d{1,2}-[A-Za-z]{3}-\\d{4})").find(l.text)?.let { try { LocalDate.parse(it.groupValues[1], DateTimeFormatter.ofPattern("d-MMM-yyyy", Locale.ENGLISH)) } catch (_: DateTimeException) { null } }
        l.data.lastOrNull()?.let { Triple(id, day, it) }
    }

    /** Scarica solo le mail che da mittente e oggetto sembrano prenotazioni, al massimo [max]. */
    fun bookings(since: LocalDate, places: List<String> = emptyList(), max: Int = 80, step: (Int, Int) -> Unit): List<Mail> {
        class Head(val folder: String, val id: Long, val day: LocalDate, val rank: Int)
        val heads = mutableListOf<Head>(); val names = folders()
        for (f in names) {
            try { run("EXAMINE ${quote(f)}") } catch (e: Refused) { if (names.size == 1) throw MailException("Non riesco ad aprire la posta.") else continue }
            search(since, places).take(900).chunked(100).forEach { c ->
                fetch(c, "UID INTERNALDATE BODY.PEEK[HEADER.FIELDS (FROM SUBJECT)]").forEach { (id, day, h) ->
                    val m = Mime.headers(h); val from = m["from"].orEmpty(); val s = m["subject"].orEmpty()
                    if (Bookings.worth(from, s)) heads += Head(f, id, day ?: LocalDate.now(), Bookings.rank(from, s))
                }
            }
        }
        val best = heads.sortedWith(compareByDescending<Head> { it.rank }.thenByDescending { it.day }).take(max)
        val out = mutableListOf<Mail>(); var done = 0
        for ((f, l) in best.groupBy { it.folder }) {
            run("EXAMINE ${quote(f)}")
            for (h in l) { step(++done, best.size); fetch(listOf(h.id), "UID BODY.PEEK[]<0.$MAX_MAIL>").firstOrNull()?.let { try { out += Mime.parse(it.third, h.day) } catch (_: RuntimeException) { } } }
        }
        return out
    }

    override fun close() { try { socket.close() } catch (_: IOException) { } }

    companion object {
        private const val MAX_MAIL = 1_500_000; private const val MAX_LINE = 2_000_000

        fun open(host: String): Imap {
            val plain = Socket()
            try {
                plain.connect(InetSocketAddress(host, 993), 15_000); plain.soTimeout = 90_000
                val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(plain, host, 993, true) as SSLSocket
                // Senza questa riga il certificato di un altro sito verrebbe accettato e la password potrebbe finire a chi sta in mezzo.
                s.sslParameters = s.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                s.startHandshake()
                return Imap(s)
            } catch (e: IOException) { plain.close(); throw explain(e, host) }
        }
        fun explain(e: IOException, host: String): MailException = when (e) {
            is MailException -> e
            is UnknownHostException -> MailException("Non trovo il server $host. Controlla la connessione e il nome del server.")
            is SSLException -> MailException("Il collegamento con $host non è sicuro: non ho inviato la password.")
            is SocketTimeoutException -> MailException("$host non risponde. Riprova con una rete migliore.")
            else -> MailException("Il collegamento con $host si è interrotto. Riprova.")
        }
    }
}
