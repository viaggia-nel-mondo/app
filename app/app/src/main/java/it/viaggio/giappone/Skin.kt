package it.viaggio.giappone

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** Logo e apertura dell'app seguono il tema scelto. */
object Skin {
    /** Le porte d'ingresso dichiarate nel manifest: una sola è accesa, ognuna col suo logo. */
    private val doors = mapOf("glass" to "MainActivity", "minimal" to "IconMinimal", "nero" to "IconNero")

    /** Android ricorda la scelta e la usa dalla prossima apertura (da Android 12). */
    fun splash(a: Activity, look: String) {
        if (Build.VERSION.SDK_INT >= 31) a.splashScreen.setSplashScreenTheme(when (look) { "minimal" -> R.style.AppTheme_Minimal; "nero" -> R.style.AppTheme_Nero; else -> R.style.AppTheme })
    }

    /** Cambia il logo tra le app. Si chiama lasciando l'app: farlo mentre è aperta su alcuni telefoni la chiude. */
    fun icon(ctx: Context, look: String) {
        val pm = ctx.packageManager; val want = if (look in doors) look else "glass"
        fun name(id: String) = ComponentName(ctx.packageName, "it.viaggio.giappone.${doors[id]}")
        fun lit(id: String) = when (pm.getComponentEnabledSetting(name(id))) { PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true; PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> id == "glass"; else -> false }
        fun set(id: String, on: Boolean) { if (lit(id) != on) pm.setComponentEnabledSetting(name(id), if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP) }
        // Prima si accende la nuova: l'app non resta mai senza logo.
        set(want, true); doors.keys.forEach { if (it != want) set(it, false) }
    }
}
