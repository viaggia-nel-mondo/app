package android.content.pm

import android.content.Intent

object PackageManager {
    const val PERMISSION_GRANTED = 0
    /** iPhone non dice quali altre app ci sono. */
    fun getLaunchIntentForPackage(p: String): Intent? = null
}
