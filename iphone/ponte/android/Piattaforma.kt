package androidx.compose.ui.platform

import android.content.Context
import android.content.res.Configuration
import android.view.View
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf

val LocalContext = staticCompositionLocalOf<Context> { ponte.app }
val LocalView = staticCompositionLocalOf { ponte.finestra.window.decorView }
val LocalConfiguration = compositionLocalOf { Configuration(393, 852, 1f) }
