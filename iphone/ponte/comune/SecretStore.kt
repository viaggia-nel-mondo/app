package it.viaggio.giappone.guide

import android.content.SharedPreferences

/** Serve solo alla ricerca nella posta con una password, che nella versione degli store non c'è: qui non si salva nessuna password. */
class SecretStore(prefs: SharedPreferences, pref: String, alias: String) {
    fun save(value: String) {}
    fun load(): String? = null
    companion object { fun forget(vararg old: String) {} }
}
