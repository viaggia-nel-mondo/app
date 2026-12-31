package it.viaggio.giappone.core

import org.json.JSONArray

/** Una versione dell'app con le sue novità (assets/versioni.json, dalla più recente). */
data class Release(val version: String, val date: String, val title: String, val added: List<String>, val fixed: List<String>) {
    companion object {
        fun list(json: String): List<Release> = JSONArray(json).objects().map { o ->
            fun strings(k: String) = o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) } }
            Release(o.getString("v"), o.getString("data"), o.getString("titolo"), strings("nuovo"), strings("corretto"))
        }
    }
}

/** Cosa resta quando si cancellano i dati del viaggio: le preferenze dell'app, non il viaggio. */
object Erase {
    // "td" e "tn" contano le richieste fatte oggi ai servizi gratuiti: azzerarle farebbe superare il loro limite.
    // "told" e "p_ask": ha già letto come si usano i dati e ha già risposto sulla posizione.
    private val keep = setOf("sun", "td", "tn", "p_here", "alerts", "theme", "seenauto", "al_lead", "al_check", "told", "p_ask")
    fun keys(all: Set<String>): Set<String> = all - keep
}