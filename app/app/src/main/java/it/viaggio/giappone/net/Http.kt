package it.viaggio.giappone.net

import it.viaggio.giappone.core.MapsList
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.security.MessageDigest
import java.time.DateTimeException
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException

class ServiceException(message: String) : IOException(message)

/** HTTP con cache su disco: meno richieste ai servizi gratuiti e dati ancora leggibili senza rete. */
class Http(private val cacheDir: File, private val userAgent: () -> String) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).build()

    /** Per Photon, che ha una riserva: se in sei secondi non si collega è meglio passare a quella. */
    private val brisk = client.newBuilder().connectTimeout(6, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()

    init { cacheDir.mkdirs() }
    private val lock = Any()
    private var closed = false

    /** Svuota la memoria su disco. Le richieste ancora in volo non ci scrivono più nulla. */
    fun erase(): Boolean { synchronized(briefs) { briefs.clear() }; return synchronized(lock) { closed = true; cacheDir.deleteRecursively() } }

    /** Un archivio di righe accanto alle risposte: si cancella insieme a loro. */
    fun lines(name: String): List<String> = synchronized(lock) { val f = File(cacheDir, name); if (closed || !f.exists()) emptyList() else try { f.readLines() } catch (_: IOException) { emptyList() } }
    fun keep(name: String, lines: Collection<String>, all: Boolean) = synchronized(lock) {
        if (!closed) try { val f = File(cacheDir, name); val t = lines.joinToString("") { "$it\n" }; if (all) f.writeText(t) else f.appendText(t) } catch (_: IOException) {}
    }

    /** Dove porta un link corto di Google Maps. Si leggono solo gli indirizzi di Google, mai le pagine, e senza dati dell'utente. */
    suspend fun follow(url: String): String = withContext(Dispatchers.IO) {
        val c = client.newBuilder().followRedirects(false).followSslRedirects(false).callTimeout(15, TimeUnit.SECONDS).build(); var u = url
        repeat(6) {
            u = MapsList.target(u); if (!MapsList.follow(u)) return@withContext u
            val next = try { c.newCall(Request.Builder().url(u).header("User-Agent", "ViaggioApp").build()).execute().use { r -> r.header("Location")?.let { l -> r.request.url.resolve(l)?.toString() } } }
                catch (e: IOException) { throw ServiceException("Google Maps non risponde. Controlla internet e riprova.") } catch (_: IllegalArgumentException) { null }
            u = next?.replace("http://", "https://") ?: return@withContext u
        }
        u
    }

    /** Vero se almeno uno dei servizi dell'app risponde. Con HTTPS la pagina di accesso di un Wi-Fi non può fingersi il servizio. */
    suspend fun reachable(): Boolean = withContext(Dispatchers.IO) {
        val c = client.newBuilder().connectTimeout(6, TimeUnit.SECONDS).callTimeout(8, TimeUnit.SECONDS).followRedirects(false).build()
        listOf("https://api.open-meteo.com/", "https://api.transitous.org/", "https://photon.komoot.io/").any { u ->
            try { c.newCall(Request.Builder().url(u).head().header("User-Agent", "ViaggioApp").build()).execute().use { true } } catch (_: IOException) { false }
        }
    }

    suspend fun get(url: String, service: String, ttlMinutes: Long, counter: DailyLimit? = null) =
        cached(url, ttlMinutes) { counter?.use(); call(Request.Builder().url(url), service) }

    /** Sempre una risposta nuova, senza memoria e senza il contatto scritto dall'utente. */
    suspend fun fresh(url: String, service: String) = withContext(Dispatchers.IO) { send(Request.Builder().url(url), service, "ViaggioApp") }
    /** Come [get], ma senza il contatto dell'utente. */
    suspend fun plain(url: String, service: String, ttlMinutes: Long) = cached(url, ttlMinutes) { send(Request.Builder().url(url), service, "ViaggioApp") }

    suspend fun post(url: String, form: Map<String, String>, service: String, ttlMinutes: Long, accept: String = "application/json") =
        cached(url.substringAfter("//").substringAfter('/') + form, ttlMinutes) {
            val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
            call(Request.Builder().url(url).header("Accept", accept).post(body), service)
        }

    /**
     * La stessa domanda a più archivi: si comincia dal primo, il successivo si aggiunge se quello rifiuta o dopo [wait] millisecondi senza risposta. Vale la prima risposta [good].
     * Se nessuna lo è vale quella già in memoria, altrimenti quella che c'è: ma non si conserva, così la prossima volta si richiede. [patience]: quanto si può aspettare un archivio che riposa; [limit]: quanto si aspetta una risposta.
     * [wanted]: se qualcuno aspetta ancora. Quando non aspetta più nessuno si lascia finire il primo archivio, che lavorerebbe comunque, ma non si disturba l'altro.
     */
    suspend fun race(urls: List<String>, form: Map<String, String>, service: String, ttlMinutes: Long, wait: Long, patience: Long = 8000, limit: Long = 60_000, wanted: () -> Boolean = { true }, good: (url: String, text: String) -> Boolean): String = try { cached("api/interpreter$form", ttlMinutes) {
        class Answer(val url: String, val text: String?, val error: ServiceException?, val again: Boolean = false)
        val rest = urls.minOf(::tired); if (rest > patience) throw ServiceException("${named(service)} è molto richiesta in questo momento. Riprova tra ${if (rest < 60_000) "un minuto" else if (rest < 120_000) "due minuti" else "${rest / 60_000 + 1} minuti"}.") else if (rest > 0) delay(rest)
        val ready = urls.filter { tired(it) == 0L }.ifEmpty { listOf(urls.minBy(::tired)) }
        val answers = Channel<Answer>(Channel.UNLIMITED); val calls = ArrayList<Call>(); var last: ServiceException? = null; var spare: String? = null; var open = 0; var next = 0; val end = System.currentTimeMillis() + limit
        fun ask(u: String, most: Long) {
            open++
            val c = client.newCall(Request.Builder().url(u).header("Accept", "application/json").header("User-Agent", userAgent()).post(FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()).build()); c.timeout().timeout(most, TimeUnit.MILLISECONDS); calls += c
            c.enqueue(object : Callback {
                private fun lost(e: IOException) = Answer(u, null, silent(e, service))
                override fun onFailure(call: Call, e: IOException) { answers.trySend(lost(e)) }
                override fun onResponse(call: Call, response: Response) { heard(); answers.trySend(try { response.use { r ->
                    val t = r.body.string(); if (r.code == 429 || r.code in 502..504) tire(u, r.header("Retry-After")?.trim()?.toLongOrNull()) else if (r.isSuccessful) rested(u)
                    val same = "duplicate_query" in t
                    if (r.isSuccessful && whole(t)) Answer(u, t, null, same) else Answer(u, null, if (same) slow(service) else if (r.isSuccessful) odd(service) else refused(r.code, service, t), same)
                } } catch (e: IOException) { lost(e) }) }
            })
        }
        try {
            ask(ready[next++], limit)
            while (true) {
                val r = (if (next < ready.size) withTimeoutOrNull(wait) { answers.receive() } else answers.receive()) ?: run { if (wanted()) ask(ready[next++], limit); null } ?: continue
                open--; if (r.text == null) last = r.error else if (good(r.url, r.text)) return@cached r.text else spare = r.text
                if (next < ready.size && wanted()) ask(ready[next++], limit)
                // L'archivio sta ancora lavorando alla stessa domanda, fatta poco fa e lasciata a metà: finché non ha finito rifiuta di rifarla.
                val left = end - System.currentTimeMillis(); if (r.again && left > 5000 && wanted()) { delay(3000); ask(r.url, left - 3000) }
                if (open == 0) throw spare?.let(::Weak) ?: last!!
            }
            @Suppress("UNREACHABLE_CODE") ""
        } finally { calls.forEach { it.cancel() } }
    } } catch (w: Weak) { w.text }
    private class Weak(val text: String) : IOException()

    /**
     * Un archivio che si dice occupato va lasciato riposare per il tempo che chiede, o per due minuti che raddoppiano ogni volta. Chi insiste viene bloccato: successo il 28/12/2026 con private.coffee, sette minuti.
     * Il riposo resta scritto sul telefono: chiudere e riaprire l'app non è un modo di insistere.
     */
    private class Rest(val until: Long, val times: Int)
    private val rests by lazy { val now = System.currentTimeMillis(); HashMap<String, Rest>().apply { lines(RESTS).forEach { l -> val f = l.split('\t'); val u = f.getOrNull(1)?.toLongOrNull() ?: return@forEach; if (u - now < REST_MAX) put(f[0], Rest(u, f.getOrNull(2)?.toIntOrNull() ?: 1)) } } }
    /** Quanti millisecondi deve ancora riposare. */
    internal fun tired(url: String): Long = synchronized(rests) { rests[url]?.let { (it.until - System.currentTimeMillis()).coerceAtLeast(0) } ?: 0 }
    private fun tire(url: String, seconds: Long?) = synchronized(rests) {
        val now = System.currentTimeMillis(); val n = rests[url]?.takeIf { now - it.until < REST_MAX }?.times ?: 0
        rests[url] = Rest(now + (seconds?.let { (it + 2) * 1000 } ?: (120_000L shl n.coerceAtMost(4))).coerceIn(1000, REST_MAX), n + 1); saveRests()
    }
    private fun rested(url: String) = synchronized(rests) { if (rests.remove(url) != null) saveRests() }
    private fun saveRests() = keep(RESTS, rests.map { (u, r) -> "$u\t${r.until}\t${r.times}" }, all = true)
    internal companion object {
        private const val RESTS = "riposi.txt"; private const val REST_MAX = 3_600_000L; private const val MUTE = 180_000L; private const val BRIEFS = 6_000_000
        /** Tutti i servizi rispondono in JSON: ciò che si apre con una parentesi si chiude con la sua. Una pagina di avviso, una risposta interrotta a metà o un file rimasto vuoto non valgono. */
        fun whole(t: String): Boolean { val s = t.trim(); return s.length > 1 && (s[0] == '{' && s.last() == '}' || s[0] == '[' && s.last() == ']') }
    }
    private fun file(key: String) = File(cacheDir, MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) })
    /** Se a [race] non servirebbe la rete: la risposta è già sul telefono. */
    internal fun has(form: Map<String, String>, ttlMinutes: Long) = file("api/interpreter$form").let { it.exists() && System.currentTimeMillis() - it.lastModified() < ttlMinutes * 60_000 }
    /** Le risposte che valgono meno di un'ora sono orari e ritardi, con dentro da dove si parte: restano in memoria finché l'app è aperta e non si scrivono sul telefono, dove diventerebbero l'elenco dei posti in cui si è stati. */
    private class Brief(val at: Long, val text: String)
    private val briefs = LinkedHashMap<String, Brief>()
    private fun brief(key: String, ttl: Long) = synchronized(briefs) { briefs[key]?.takeIf { System.currentTimeMillis() - it.at < ttl * 60_000 }?.text }
    private fun hold(key: String, text: String) = synchronized(briefs) {
        briefs.remove(key); briefs[key] = Brief(System.currentTimeMillis(), text)
        var room = briefs.values.sumOf { it.text.length }; val i = briefs.entries.iterator()
        while (room > BRIEFS && briefs.size > 1 && i.hasNext()) { room -= i.next().value.text.length; i.remove() }
    }
    private suspend fun cached(key: String, ttl: Long, load: suspend () -> String): String = withContext(Dispatchers.IO) {
        // Senza rete vale anche qui l'ultima risposta, finché l'app è aperta.
        if (ttl < 60) return@withContext brief(key, ttl) ?: try { load().also { hold(key, it) } } catch (e: IOException) { brief(key, 60 * 24) ?: throw e }
        val f = file(key)
        val age = if (f.exists()) System.currentTimeMillis() - f.lastModified() else Long.MAX_VALUE
        if (age < ttl * 60_000) kept(f)?.let { return@withContext it }
        try {
            // Con la memoria piena la risposta vale lo stesso, solo che non resta.
            load().also { text -> synchronized(lock) { if (!closed) try { f.replace(text.toByteArray()) } catch (_: IOException) {} } }
        } catch (e: IOException) {
            // Senza rete meglio un dato vecchio che niente.
            kept(f) ?: throw e
        }
    }
    /** La risposta conservata, se è intera: un telefono che si spegne di colpo può lasciarne una vuota, e l'app non deve inciamparci ogni volta che la rilegge. */
    private fun kept(f: File): String? = try { if (f.exists()) f.readText().takeIf(::whole) else null } catch (_: IOException) { null }

    /** Una risposta scritta in un modo che l'app non conosce vale come un servizio che non risponde: chi chiama sa già che cosa fare, e l'app non si chiude. */
    internal inline fun <T> legible(service: String, read: () -> T): T = try { read() } catch (_: JSONException) { throw odd(service) } catch (_: DateTimeException) { throw odd(service) }
    internal fun odd(service: String) = ServiceException("${named(service)} ha dato una risposta che non capisco. Riprova più tardi.")

    /**
     * Wikipedia e Wikidata chiedono alle app una richiesta per volta, meno di cinque al secondo, e di fermarsi quando rifiutano.
     * https://wikitech.wikimedia.org/wiki/Robot_policy
     */
    private val wiki = Any(); private var wikiNext = 0L; @Volatile private var wikiStop = 0L
    /** Quanto manca, in millisecondi, prima che accettino altre richieste. */
    val rest: Long get() = (wikiStop - System.currentTimeMillis()).coerceAtLeast(0)
    /**
     * Se Photon tace o rifiuta mentre gli altri servizi rispondono, per tre minuti non lo si cerca più: ogni tentativo farebbe aspettare, e senza si va avanti lo stesso.
     * Se non risponde nessuno manca internet: allora si riprova ogni volta, così appena torna funziona subito.
     */
    @Volatile private var mute = 0L; @Volatile private var quiet = 0L; @Volatile private var others = 0L
    private fun heard() { val now = System.currentTimeMillis(); others = now; if (now - quiet in 0..5_000) mute = quiet + MUTE }
    private fun call(b: Request.Builder, service: String): String {
        val host = b.build().url.host
        if (service == "Photon" && mute - System.currentTimeMillis() in 1..MUTE) throw ServiceException("${named(service)} non risponde. Riprova tra qualche minuto.")
        if (!host.endsWith(".wikipedia.org") && !host.endsWith(".wikidata.org") && !host.endsWith(".wikimedia.org")) return send(b, service)
        synchronized(wiki) {
            val now = System.currentTimeMillis()
            if (now < wikiStop) throw ServiceException("${named(service)}: troppe richieste, riprova tra qualche minuto.")
            if (now < wikiNext) Thread.sleep((wikiNext - now).coerceAtMost(1000))
            return try { send(b, service) } finally { wikiNext = System.currentTimeMillis() + 300 }
        }
    }

    /** Il nome del servizio non dice nulla a chi viaggia: si dice a cosa serve. */
    private fun named(service: String) = when (service) {
        "OpenStreetMap", "Photon", "Wikidata", "Wikipedia" -> "La ricerca dei luoghi"
        "Transitous" -> "Il servizio degli orari dei mezzi"
        "Open-Meteo" -> "Il servizio del meteo"
        "Codici postali", "Indirizzi GSI" -> "La ricerca degli indirizzi"
        else -> service
    }

    /** Tempo scaduto: la rete può essere debole, ma spesso è il servizio che ha troppo da fare. Negli altri casi manca il collegamento. */
    private fun silent(e: IOException, service: String) = if (e is InterruptedIOException) slow(service) else ServiceException("${named(service)} non risponde. Controlla internet e riprova.")
    internal fun slow(service: String) = ServiceException("${named(service)} ci mette troppo a rispondere. Riprova tra poco.")
    private fun refused(code: Int, service: String, text: String) = ServiceException(when (code) {
        429 -> "${named(service)}: troppe richieste, riprova tra qualche minuto."
        in 500..599 -> "${named(service)} non risponde (errore $code). Riprova più tardi."
        400 -> if (service == "Transitous" && "timetable window" in text) "Gli orari dei mezzi per questa data non sono ancora usciti: arrivano fino a due o tre mesi prima. Riprova più avanti." else "${named(service)}: richiesta non riuscita (errore 400)."
        else -> "${named(service)}: richiesta non riuscita (errore $code)."
    })

    private fun send(b: Request.Builder, service: String, agent: String = userAgent()): String {
        val from = System.currentTimeMillis(); val photon = service == "Photon"
        try {
            (if (photon) brisk else client).newCall(b.header("User-Agent", agent).build()).execute().use { r ->
                if (!photon) heard() else if (r.code == 403 || r.code == 429 || r.code >= 500) mute = System.currentTimeMillis() + MUTE
                val text = r.body.string()
                if (r.isSuccessful) return if (whole(text)) text else throw odd(service)
                if (r.code == 403 || r.code == 429) { val h = r.request.url.host; if ("wiki" in h) wikiStop = System.currentTimeMillis() + (r.header("Retry-After")?.toLongOrNull() ?: 600).coerceIn(30, 3600) * 1000 }
                throw refused(r.code, service, text)
            }
        } catch (e: ServiceException) {
            throw e
        } catch (e: IOException) {
            // Senza rete l'errore è immediato e riprovare non costa nulla.
            val now = System.currentTimeMillis(); if (photon && now - from >= 1000) { quiet = now; if (others >= from) mute = now + MUTE }
            throw silent(e, service)
        }
    }

    fun trim(maxAgeDays: Long = 60, maxBytes: Long = 60L * 1024 * 1024) {
        val limit = System.currentTimeMillis() - maxAgeDays * 86_400_000
        var total = 0L
        cacheDir.listFiles()?.sortedByDescending { it.lastModified() }?.forEach { total += it.length(); if (it.lastModified() < limit || total > maxBytes) it.delete() }
    }
    /** Fino alla 2.9 anche i tragitti cercati restavano scritti sul telefono, con il punto di partenza: via una volta per tutte. */
    fun dropTrips() {
        cacheDir.listFiles()?.forEach { f ->
            val head = try { f.bufferedReader().use { r -> CharArray(2000).let { b -> r.read(b).let { n -> if (n <= 0) "" else String(b, 0, n) } } } } catch (_: IOException) { "" }
            if ("\"requestParameters\"" in head || "\"itineraries\"" in head || "\"stopTimes\"" in head) f.delete()
        }
    }
}

/** Transitous chiede di restare sotto 720 richieste al giorno: ci fermiamo prima. */
class DailyLimit(private val max: Int, private val load: () -> Pair<String, Int>, private val save: (String, Int) -> Unit) {
    @Synchronized fun use() {
        val today = LocalDate.now().toString()
        val (d, n) = load()
        val count = if (d == today) n else 0
        if (count >= max) throw ServiceException("Raggiunto il limite giornaliero di ricerche sui trasporti. Usa Google Maps fino a domani.")
        save(today, count + 1)
    }
}