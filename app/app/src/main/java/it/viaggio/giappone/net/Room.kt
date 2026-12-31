package it.viaggio.giappone.net

import it.viaggio.giappone.core.Shelf
import it.viaggio.giappone.core.SyncException
import java.io.IOException
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject

/**
 * Lo spazio comune dei viaggi condivisi: un archivio di Google (Firestore) senza account né chiavi. Le sue regole danno un foglio solo a chi ne conosce il nome esatto, e mai un elenco.
 * Qui passano solo dati già chiusi con la chiave dell'invito.
 */
class Room(project: String, base: String = "https://firestore.googleapis.com") : Shelf {
    private val root = "$base/v1/projects/$project/databases/(default)/documents/viaggi"

    // Chiedendo un campo che non esiste arriva la versione e nient'altro.
    override fun stamp(room: String): String? = send(Request.Builder().url("$root/$room?mask.fieldPaths=n"))?.let { version(it) }
    override fun read(room: String): Shelf.Page? = send(Request.Builder().url("$root/$room"))?.let { b -> Shelf.Page(version(b), data(b)) }
    override fun write(room: String, bytes: ByteArray, stamp: String?): String? =
        send(Request.Builder().url("$root/$room?currentDocument." + (if (stamp == null) "exists=false" else "updateTime=" + URLEncoder.encode(stamp, "UTF-8")) + "&mask.fieldPaths=n").patch(body(bytes)))?.let { version(it) }
    override fun drop(room: String) { send(Request.Builder().url("$root/$room").delete()) }
    override fun piece(room: String, name: String): ByteArray? = send(Request.Builder().url("$root/$room/file/$name"))?.let { data(it) }
    override fun keep(room: String, name: String, bytes: ByteArray) { send(Request.Builder().url("$root/$room/file/$name?mask.fieldPaths=n").patch(body(bytes))) }
    override fun forget(room: String, name: String) { send(Request.Builder().url("$root/$room/file/$name").delete()) }

    private fun body(b: ByteArray) = "{\"fields\":{\"d\":{\"bytesValue\":\"${Base64.getEncoder().encodeToString(b)}\"}}}".toRequestBody(json)
    /** La versione è un'ora, ma si rimanda lettera per lettera com'è arrivata. */
    private fun version(b: ByteArray) = field(b) { getString("updateTime") }
    private fun data(b: ByteArray) = field(b) { Base64.getDecoder().decode(getJSONObject("fields").getJSONObject("d").getString("bytesValue")) }
    private fun <T> field(b: ByteArray, f: JSONObject.() -> T): T = try { JSONObject(String(b)).f() } catch (_: JSONException) { throw SyncException(ODD) } catch (_: IllegalArgumentException) { throw SyncException(ODD) }

    /** Nullo se non c'è, o se intanto l'ha cambiato un altro. */
    private fun send(b: Request.Builder): ByteArray? = try {
        client.newCall(b.header("User-Agent", "ViaggioApp").build()).execute().use { r ->
            val body = r.body.bytes(); if (r.isSuccessful) return body
            val text = String(body)
            when {
                r.code == 404 || r.code == 409 || r.code == 400 && "FAILED_PRECONDITION" in text -> null
                r.code == 429 || "RESOURCE_EXHAUSTED" in text -> throw SyncException("Per oggi lo spazio comune è pieno. Le modifiche restano su questo telefono e partono da sole domani.")
                r.code == 403 -> throw SyncException("Lo spazio comune ha rifiutato la richiesta. Controlla di avere l'ultima versione dell'app.")
                else -> throw SyncException("Lo spazio comune non risponde (errore ${r.code}). Riprovo più tardi.")
            }
        }
    } catch (_: IOException) { throw SyncException("Lo spazio comune non è raggiungibile. Controlla la connessione.") }

    private companion object {
        const val ODD = "Lo spazio comune ha dato una risposta che non capisco. Riprovo più tardi."
        val json = "application/json; charset=utf-8".toMediaType()
        val client: OkHttpClient by lazy { OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).writeTimeout(45, TimeUnit.SECONDS).callTimeout(90, TimeUnit.SECONDS).build() }
    }
}
