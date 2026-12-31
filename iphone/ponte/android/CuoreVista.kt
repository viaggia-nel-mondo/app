package androidx.core.view

import android.view.View
import android.view.Window

/** Ora e batteria in cima allo schermo: scure su una pagina chiara, chiare su una scura. */
class WindowInsetsControllerCompat { var isAppearanceLightStatusBars: Boolean get() = ponte.barraScura(); set(v) = ponte.barraScura(v); var isAppearanceLightNavigationBars = true }
object WindowCompat { private val one = WindowInsetsControllerCompat(); fun getInsetsController(w: Window, v: View) = one }
