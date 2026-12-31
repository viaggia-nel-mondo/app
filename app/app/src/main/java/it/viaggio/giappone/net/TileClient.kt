package it.viaggio.giappone.net

import java.io.IOException
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * Rete delle mappe. OpenFreeMap ripubblica ogni settimana le tessere sotto un indirizzo con la data:
 * una mappa salvata non verrebbe più trovata dopo l'aggiornamento. Qui l'indirizzo visto da MapLibre
 * resta fisso ("current") e la data vera si aggiunge solo al momento della richiesta.
 */
class TileClient(userAgent: String, private val load: () -> String?, private val save: (String) -> Unit) {
    private val dispatcher = Dispatcher().apply { maxRequestsPerHost = BROWSING }

    val http: OkHttpClient = OkHttpClient.Builder().dispatcher(dispatcher).addInterceptor(Interceptor { chain ->
        val q = chain.request()
        if (q.url.host != HOST) return@Interceptor chain.proceed(q)
        val path = q.url.encodedPath
        val b = q.newBuilder().header("User-Agent", userAgent).url(q.url.newBuilder().query(null).build())
        when {
            path == "/planet" || path.startsWith("/styles/") -> {
                // Sempre la risposta intera: va riscritta, e un "non modificato" non porterebbe il testo.
                val r = chain.proceed(b.removeHeader("If-None-Match").removeHeader("If-Modified-Since").build())
                if (!r.isSuccessful) return@Interceptor r
                val type = r.body.contentType(); val text = r.body.string()
                val out = if (path == "/planet") { version(text)?.let(save); fixTiles(text) } else fixStyle(text)
                r.newBuilder().removeHeader("Content-Length").body(out.toResponseBody(type)).build()
            }
            path.startsWith("/planet/$FIXED/") -> {
                // Una data superata va bene: il server risponde comunque con le tessere attuali.
                val v = load() ?: refresh(chain, userAgent)
                chain.proceed(b.url("https://$HOST" + path.replace("/planet/$FIXED/", "/planet/$v/")).build())
            }
            else -> chain.proceed(b.build())
        }
    }).build()

    /** Durante un salvataggio OpenFreeMap chiede al massimo 4 richieste insieme. */
    fun saving(on: Boolean) { dispatcher.maxRequestsPerHost = if (on) 4 else BROWSING }

    private fun refresh(chain: Interceptor.Chain, ua: String): String {
        val text = chain.proceed(Request.Builder().url("https://$HOST/planet").header("User-Agent", ua).build()).use { r: Response -> if (r.isSuccessful) r.body.string() else throw IOException("Mappe: errore ${r.code}") }
        return version(text)?.also(save) ?: throw IOException("Mappe: risposta inattesa")
    }

    companion object {
        const val HOST = "tiles.openfreemap.org"
        const val STYLE = "https://$HOST/styles/liberty?fisso=1"
        /** Stesse tessere, disegno più sobrio: per i temi Minimal e Nero. */
        const val PLAIN = "https://$HOST/styles/positron?fisso=1"
        const val DARK = "https://$HOST/styles/dark?fisso=1"
        private const val FIXED = "current"
        private const val BROWSING = 20
        private val template = Regex("(\\\\?/planet\\\\?/)([^/\\\\{}\"]+)(\\\\?/\\{z\\})")
        fun version(planet: String): String? = template.find(planet)?.groupValues?.get(2)
        fun fixTiles(planet: String) = template.replace(planet) { it.groupValues[1] + FIXED + it.groupValues[3] }
        fun fixStyle(style: String) = style.replace(Regex("(tiles\\.openfreemap\\.org\\\\?/planet)\""), "$1?fisso=1\"")
    }
}