package android.view

import ponte.*

class View { var keepScreenOn = false; set(v) { field = v; sveglio("vista", v) }; val parent: Any? get() = null }
class Window {
    val decorView = View()
    /** Luce dello schermo: da 0 a 1, oppure -1 per quella scelta nel telefono. */
    var attributes = WindowManager.LayoutParams(); set(v) { field = v; luce(v.screenBrightness) }
    fun addFlags(f: Int) { if (f and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0) sveglio("finestra", true) }
    fun clearFlags(f: Int) { if (f and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0) sveglio("finestra", false) }
}
object WindowManager { class LayoutParams { var screenBrightness = -1f; companion object { const val FLAG_DIM_BEHIND = 2; const val FLAG_KEEP_SCREEN_ON = 128 } } }
