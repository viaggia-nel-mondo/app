package it.viaggio.giappone.net

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import it.viaggio.giappone.core.Cloud
import it.viaggio.giappone.core.SyncException
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import it.viaggio.giappone.core.Bookings
import it.viaggio.giappone.core.Mail
import it.viaggio.giappone.core.Mime
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject

/** Accesso con l'account Google del telefono. La password la vede solo Google; l'app riceve un permesso che vale un'ora. */
class GoogleLogin(private val ctx: Context) {
    /** [token] se il permesso c'è già, altrimenti la finestra di Google da mostrare. */
    class Answer(val token: String?, val ask: PendingIntent?)

    private val client = Identity.getAuthorizationClient(ctx)
    /** [user] nullo: è il primo accesso e si sceglie l'account. Dopo si usa sempre quello. */
    private fun request(user: String?, scope: String) = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(scope)))
        .apply { if (user == null) setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT) else if (user.isNotEmpty()) setAccount(android.accounts.Account(user, "com.google")) }.build()

    suspend fun enter(user: String?, scope: String = SCOPE): Answer = answer(wait(client.authorize(request(user, scope))), scope)
    /** La risposta della finestra di Google. */
    fun read(data: Intent?, scope: String = SCOPE): Answer = try { answer(client.getAuthorizationResultFromIntent(data ?: throw SyncException(CLOSED)), scope) } catch (e: ApiException) { throw explain(e) }
    suspend fun forget(token: String) { try { wait(client.clearToken(ClearTokenRequest.builder().setToken(token).build())) } catch (_: SyncException) { } }

    private fun answer(r: AuthorizationResult, scope: String): Answer {
        if (r.hasResolution()) return Answer(null, r.pendingIntent)
        if (scope !in r.grantedScopes) throw SyncException(if (scope == MAIL) "Per cercare le prenotazioni serve la spunta sul permesso di leggere Gmail. Riprova e lasciala attiva." else "Per salvare i viaggi serve la spunta sul permesso di Google Drive. Riprova e lasciala attiva.")
        return Answer(r.accessToken ?: throw SyncException("Google non ha dato l'accesso. Riprova."), null)
    }
    private suspend fun <T> wait(t: Task<T>): T = suspendCancellableCoroutine { c -> t.addOnCompleteListener { if (it.isSuccessful) c.resume(it.result) else c.resumeWithException(explain(it.exception)) } }
    private fun explain(e: Exception?): Exception = SyncException(when ((e as? ApiException)?.statusCode) {
        CommonStatusCodes.NETWORK_ERROR, CommonStatusCodes.TIMEOUT -> "Google non risponde. Controlla la connessione."
        CommonStatusCodes.CANCELED, 12501 -> CLOSED
        CommonStatusCodes.DEVELOPER_ERROR, CommonStatusCodes.INTERNAL_ERROR -> "L'accesso con Google non è ancora attivo per questa app."
        CommonStatusCodes.API_NOT_CONNECTED -> "Su questo telefono mancano i servizi di Google: puoi portare i viaggi con una copia."
        else -> "Google non ha completato l'accesso" + ((e as? ApiException)?.let { " (codice ${it.statusCode})" } ?: "") + ". Riprova."
    })

    companion object {
        // Solo la cartella riservata all'app: gli altri file del Drive restano invisibili.
        const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        // Sola lettura: con questo permesso Google rifiuta di inviare, spostare o cancellare. Si chiede solo quando si cercano le prenotazioni.
        const val MAIL = "https://www.googleapis.com/auth/gmail.readonly"
        private const val CLOSED = "Accesso annullato."
    }
}

/** Le mail di conferma nella posta di Google, con l'accesso già fatto. Solo lettura: qui non c'è nessuna richiesta che cambi la casella. */
class GmailBox(private val token: String, private val base: String = "https://gmail.googleapis.com") {
    private class Busy : IOException("occupato")

    private fun once(path: String): JSONObject = try {
        client.newCall(Request.Builder().url("$base/gmail/v1/users/me/$path").header("Authorization", "Bearer $token").header("User-Agent", "ViaggioApp").build()).execute().use { r ->
            val text = r.body.string()
            when {
                r.isSuccessful -> JSONObject(text)
                r.code == 401 || r.code == 403 && "insufficient" in text -> throw DriveDenied()
                "accessNotConfigured" in text || "SERVICE_DISABLED" in text -> throw MailException("La ricerca con Google non è ancora attiva per questa app. Intanto puoi usare una password dedicata.")
                r.code == 429 || r.code == 403 || r.code >= 500 -> throw Busy()
                else -> throw MailException("Gmail non risponde (errore ${r.code}). Riprova più tardi.")
            }
        }
    } catch (e: DriveDenied) { throw e } catch (e: MailException) { throw e } catch (e: Busy) { throw e } catch (_: JSONException) { throw MailException("Gmail ha dato una risposta che non capisco. Riprova più tardi.") } catch (_: IOException) { throw MailException("Gmail non raggiungibile. Controlla la connessione.") }

    /** Con molte mail Google può chiedere di rallentare: si aspetta e si riprova. */
    private suspend fun get(path: String): JSONObject {
        for (n in 1..3) try { return withContext(Dispatchers.IO) { once(path) } } catch (_: Busy) { delay(n * 2000L) }
        try { return withContext(Dispatchers.IO) { once(path) } } catch (_: Busy) { throw MailException("Gmail ha ricevuto troppe richieste. Riprova tra qualche minuto.") }
    }
    private suspend fun ids(q: String, max: Int): List<String> = get("messages?maxResults=$max&q=" + java.net.URLEncoder.encode(q, "UTF-8")).optJSONArray("messages")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } }.orEmpty()

    /** Prima solo mittente e oggetto; per intero si leggono le mail che da lì sembrano prenotazioni. */
    suspend fun bookings(since: LocalDate, places: List<String> = emptyList(), max: Int = 80, step: (Int, Int) -> Unit): List<Mail> = coroutineScope {
        class Head(val id: String, val day: LocalDate, val rank: Int)
        val found = (GmailWords.near(since, places)?.let { ids(it, 150) }.orEmpty() + ids(GmailWords.all(since), 250)).distinct().take(300)
        val heads = found.chunked(8).flatMap { c ->
            c.map { id -> async { get("messages/$id?format=metadata&metadataHeaders=From&metadataHeaders=Subject&fields=internalDate,sizeEstimate,payload(headers)") } }.awaitAll().mapIndexedNotNull { i, o ->
                val h = o.optJSONObject("payload")?.optJSONArray("headers"); fun of(n: String) = (0 until (h?.length() ?: 0)).map { h!!.getJSONObject(it) }.firstOrNull { it.optString("name").equals(n, true) }?.optString("value").orEmpty()
                val from = of("From"); val s = of("Subject")
                if (!Bookings.worth(from, s) || o.optLong("sizeEstimate") > 15_000_000) null else Head(c[i], o.optString("internalDate").toLongOrNull()?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() } ?: LocalDate.now(), Bookings.rank(from, s))
            }
        }
        val best = heads.sortedWith(compareByDescending<Head> { it.rank }.thenByDescending { it.day }).take(max)
        best.mapIndexedNotNull { i, h ->
            step(i + 1, best.size)
            val raw = try { Base64.getUrlDecoder().decode(get("messages/${h.id}?format=raw&fields=raw").optString("raw").trimEnd('=')) } catch (_: IllegalArgumentException) { null }
            withContext(Dispatchers.Default) { try { raw?.let { Mime.parse(if (it.size > MAX) it.copyOf(MAX) else it, h.day) } } catch (_: RuntimeException) { null } }
        }
    }
    private companion object { const val MAX = 1_500_000; val client: OkHttpClient by lazy { OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).callTimeout(90, TimeUnit.SECONDS).build() } }
}

/** Il permesso di un'ora è finito o è stato tolto. */
class DriveDenied : IOException("scaduto")

/** La cartella nascosta che Google Drive riserva a ogni app: non la vedono né l'utente né le altre app. */
class DriveCloud(private val token: String, private val base: String = "https://www.googleapis.com") : Cloud {
    private val json = "application/json; charset=utf-8".toMediaType(); private val raw = "application/octet-stream".toMediaType()

    private fun send(b: Request.Builder): ByteArray = try {
        client.newCall(b.header("Authorization", "Bearer $token").header("User-Agent", "ViaggioApp").build()).execute().use { r ->
            val body = r.body.bytes()
            if (r.isSuccessful) return body
            val text = String(body)
            throw when {
                r.code == 401 -> DriveDenied()
                "storageQuotaExceeded" in text -> SyncException("Lo spazio del tuo account Google è pieno: libera spazio e riprova.")
                "accessNotConfigured" in text || "SERVICE_DISABLED" in text -> SyncException("L'accesso con Google non è ancora attivo per questa app.")
                r.code == 403 && "insufficient" in text -> DriveDenied()
                r.code == 403 || r.code == 429 -> SyncException("Google ha ricevuto troppe richieste. Riprova tra qualche minuto.")
                else -> SyncException("Google Drive non risponde (errore ${r.code}). Riprova più tardi.")
            }
        }
    } catch (e: DriveDenied) { throw e } catch (_: IOException) { throw SyncException("Google Drive non raggiungibile. Controlla la connessione.") }

    private fun obj(b: ByteArray) = try { JSONObject(String(b)) } catch (_: JSONException) { throw SyncException("Google Drive ha dato una risposta che non capisco. Riprova più tardi.") }

    override fun list(): List<Cloud.Item> {
        val out = mutableListOf<Cloud.Item>(); var page: String? = null
        do {
            val o = obj(send(Request.Builder().url("$base/drive/v3/files?spaces=appDataFolder&pageSize=1000&fields=nextPageToken,files(id,name,modifiedTime)" + (page?.let { "&pageToken=" + java.net.URLEncoder.encode(it, "UTF-8") } ?: ""))))
            val l = o.optJSONArray("files"); for (i in 0 until (l?.length() ?: 0)) l!!.getJSONObject(i).let { f -> out += Cloud.Item(f.getString("id"), f.optString("name"), try { Instant.parse(f.optString("modifiedTime")).toEpochMilli() } catch (_: java.time.DateTimeException) { Long.MAX_VALUE }) }
            page = o.optString("nextPageToken").ifEmpty { null }
        } while (page != null)
        return out
    }
    override fun read(id: String) = send(Request.Builder().url("$base/drive/v3/files/$id?alt=media"))
    override fun create(name: String, bytes: ByteArray) {
        val meta = JSONObject().put("name", name).put("parents", org.json.JSONArray().put("appDataFolder")).toString()
        send(Request.Builder().url("$base/upload/drive/v3/files?uploadType=multipart&fields=id").post(MultipartBody.Builder().setType("multipart/related".toMediaType()).addPart(meta.toRequestBody(json)).addPart(bytes.toRequestBody(raw)).build()))
    }
    override fun update(id: String, bytes: ByteArray) { send(Request.Builder().url("$base/upload/drive/v3/files/$id?uploadType=media&fields=id").patch(bytes.toRequestBody(raw))) }
    override fun delete(id: String) { send(Request.Builder().url("$base/drive/v3/files/$id").delete()) }

    /** Con quale account si è entrati, per mostrarlo nelle impostazioni. */
    fun who(): String = try { obj(send(Request.Builder().url("$base/drive/v3/about?fields=user(emailAddress)"))).optJSONObject("user")?.optString("emailAddress").orEmpty() } catch (_: SyncException) { "" }

    private companion object { val client: OkHttpClient by lazy { OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).callTimeout(120, TimeUnit.SECONDS).build() } }
}
