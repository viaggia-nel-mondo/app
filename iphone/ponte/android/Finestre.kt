package androidx.compose.ui.window

import android.view.Window
import androidx.compose.ui.graphics.Color

interface DialogWindowProvider { val window: Window }
/** [decorFitsSystemWindows] falso: la finestra arriva fino ai bordi dello schermo e gli spazi per la tacca e per la tastiera li decide la pagina. */
fun DialogProperties(usePlatformDefaultWidth: Boolean = true, decorFitsSystemWindows: Boolean): DialogProperties =
    if (usePlatformDefaultWidth) DialogProperties(dismissOnClickOutside = true, usePlatformDefaultWidth = true, useSoftwareKeyboardInset = decorFitsSystemWindows)
    else DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, usePlatformInsets = decorFitsSystemWindows, useSoftwareKeyboardInset = decorFitsSystemWindows, scrimColor = Color.Transparent)
