package it.viaggio.giappone.ui

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.viaggio.giappone.R

val Vermilion = Color(0xFFC8372D)
val Indigo = Color(0xFF26467A)
val Ink = Color(0xFF1D2433)
private val colors = lightColorScheme(
    primary = Indigo, onPrimary = Color.White, primaryContainer = Color(0xFFDCE6F7), onPrimaryContainer = Color(0xFF10264A),
    secondary = Vermilion, onSecondary = Color.White, secondaryContainer = Color(0xFFFBE0DC), onSecondaryContainer = Color(0xFF5A130D),
    tertiary = Color(0xFF3F6B4F), onSurface = Ink, onBackground = Ink, onSurfaceVariant = Color(0xFF454D5E), outline = Color(0xFF7C8496), outlineVariant = Color(0x33455070), background = Color(0xFFFFFBF7), surface = Color(0xFFFFFBF7), surfaceVariant = Color(0xFFF1EBE4),
    surfaceContainer = Color(0xFFF6F0E9), surfaceContainerLow = Color(0xFFFAF5EF), surfaceContainerHigh = Color(0xFFF1EBE4), surfaceContainerHighest = Color(0xFFF1EBE4), error = Color(0xFFB3261E),
)

/** Superfici piene al posto del vetro. Nullo nel tema Glass. */
class Flat(val edge: Color, val width: Dp, val shadow: Dp, val back: Color, val chosen: Color, val onChosen: Color = Color.White, val card: Color = Color.White, val pill: Color = Color.White, val grid: Color? = null, val dark: Boolean = false, val frame: Color = Color.Transparent) { val dots get() = grid != null }
val LocalFlat = staticCompositionLocalOf<Flat?> { null }

/** Modalità Sole: sfondi pieni, testi quasi neri, bordi netti. */
private val sunFlat = Flat(Color(0xFF3A4252), 1.5.dp, 6.dp, Color.White, Color(0xFF8E1B12))
private val sunColors = colors.copy(
    primary = Color(0xFF0E2A5C), secondary = Color(0xFF8E1B12), tertiary = Color(0xFF1E4A2E), error = Color(0xFF8C1D18), onSurface = Color(0xFF0B0F18), onBackground = Color(0xFF0B0F18),
    onSurfaceVariant = Color(0xFF232A38), outline = Color(0xFF3A4252), outlineVariant = Color(0x99232A38), background = Color.White, surface = Color.White, surfaceVariant = Color.White,
)

/** Minimal: bianco, nero e un solo accento rosso, senza ombre. Una cornice sottile stacca le schede dal fondo. Ispirato a Nothing OS, senza usarne marchi, icone o caratteri. */
private val minimalFlat = Flat(Color.Transparent, 0.dp, 0.dp, Color(0xFFEBEBE8), Color(0xFF111111), pill = Color(0xFFDEDEDA), grid = Color(0xFFC2C2BD), frame = Color(0xFFB4B4AE))
private val blackFlat = Flat(Color.Transparent, 0.dp, 0.dp, Color.Black, Color(0xFFF2F2F0), Color(0xFF111111), Color(0xFF1B1B1D), Color(0xFF303033), Color(0xFF3A3A3D), true, Color(0xFF5A5A5F))
private val blackColors = darkColorScheme(
    primary = Color(0xFFF2F2F0), onPrimary = Color(0xFF111111), primaryContainer = Color(0xFF303033), onPrimaryContainer = Color(0xFFF2F2F0),
    secondary = Color(0xFFFF4D52), onSecondary = Color(0xFF111111), secondaryContainer = Color(0xFF3B1214), onSecondaryContainer = Color(0xFFFFDAD8),
    tertiary = Color(0xFF8FD3A5), onTertiary = Color(0xFF111111), tertiaryContainer = Color(0xFF1D3325), onTertiaryContainer = Color(0xFFC9F0D5),
    error = Color(0xFFFF6B66), onError = Color(0xFF111111), errorContainer = Color(0xFF3B1214), onErrorContainer = Color(0xFFFFDAD8),
    background = Color.Black, onBackground = Color(0xFFF2F2F0), surface = Color.Black, onSurface = Color(0xFFF2F2F0), surfaceVariant = Color(0xFF242426), onSurfaceVariant = Color(0xFFB4B4B0),
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF161618), surfaceContainer = Color(0xFF1B1B1D), surfaceContainerHigh = Color(0xFF242426), surfaceContainerHighest = Color(0xFF303033),
    outline = Color(0xFF8A8A86), outlineVariant = Color(0xFF4C4C51), inverseSurface = Color(0xFFF2F2F0), inverseOnSurface = Color(0xFF111111), surfaceTint = Color.Transparent,
)
private val minimalColors = colors.copy(
    primary = Color(0xFF111111), onPrimary = Color.White, primaryContainer = Color(0xFFE6E6E1), onPrimaryContainer = Color(0xFF111111),
    secondary = Color(0xFFCB161E), onSecondary = Color.White, secondaryContainer = Color(0xFFFBE4E3), onSecondaryContainer = Color(0xFF4A0709),
    tertiary = Color(0xFF2F5D3C), onSurface = Color(0xFF111111), onBackground = Color(0xFF111111), onSurfaceVariant = Color(0xFF55554F), outline = Color(0xFF7D7D76), outlineVariant = Color(0xFFC6C6C0),
    background = Color(0xFFEBEBE8), surface = Color(0xFFEBEBE8), surfaceVariant = Color(0xFFE9E9E4), surfaceContainer = Color.White, surfaceContainerLow = Color.White, surfaceContainerHigh = Color(0xFFECECE7), surfaceContainerHighest = Color(0xFFE6E6E1), error = Color(0xFFB3161B),
)
/** Carattere a punti (Doto, licenza OFL). Si legge solo da grande: titoli e orari, mai i testi. */
@OptIn(ExperimentalTextApi::class)
private fun dot(w: FontWeight, real: Int) = Font(R.font.doto, w, variationSettings = FontVariation.Settings(FontVariation.weight(real), FontVariation.Setting("ROND", 100f)))
val Dots = FontFamily(dot(FontWeight.Normal, 900), dot(FontWeight.SemiBold, 900), dot(FontWeight.Bold, 900))

/** Fondo di finestre e schede che si aprono sopra. */
@Composable fun sheet() = LocalFlat.current?.card ?: Color.White.copy(alpha = .97f)
/** Pagine sempre bianche, come il biglietto da far leggere: nel tema Nero si torna ai colori chiari. */
@Composable fun Paper(content: @Composable () -> Unit) {
    val dark = LocalFlat.current?.dark == true
    if (!dark) return content()
    val w = androidx.activity.compose.LocalActivity.current?.window
    androidx.compose.runtime.DisposableEffect(w) {
        val c = w?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView) }
        c?.isAppearanceLightStatusBars = true; c?.isAppearanceLightNavigationBars = true
        onDispose { c?.isAppearanceLightStatusBars = false; c?.isAppearanceLightNavigationBars = false }
    }
    AppTheme(look = "minimal", content = content)
}

@Composable fun AppTheme(sun: Boolean = false, look: String = "glass", content: @Composable () -> Unit) {
    val black = look == "nero"; val minimal = black || look == "minimal"
    val t = MaterialTheme.typography
    // Etichette e pulsanti a spaziatura fissa, col carattere già presente nel telefono.
    fun TextStyle.mono(size: Float) = copy(fontFamily = FontFamily.Monospace, fontSize = size.sp, letterSpacing = 0.sp)
    fun TextStyle.dots() = copy(fontFamily = Dots, letterSpacing = 0.sp)
    val type = when {
        // Al sole i testi piccoli e sottili sono i primi a sparire.
        sun -> t.copy(
            bodySmall = t.bodySmall.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium), bodyMedium = t.bodyMedium.copy(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium),
            bodyLarge = t.bodyLarge.copy(fontWeight = FontWeight.Medium), labelSmall = t.labelSmall.copy(fontWeight = FontWeight.Bold), labelLarge = t.labelLarge.copy(fontWeight = FontWeight.Bold),
        )
        minimal -> t.copy(displaySmall = t.displaySmall.dots(), headlineLarge = t.headlineLarge.dots(), headlineMedium = t.headlineMedium.dots(), headlineSmall = t.headlineSmall.dots(), titleLarge = t.titleLarge.dots(),
            labelLarge = t.labelLarge.mono(13f), labelMedium = t.labelMedium.mono(12f), labelSmall = t.labelSmall.mono(10.5f))
        else -> t
    }
    val scheme = if (sun) sunColors else if (black) blackColors else if (minimal) minimalColors else colors
    MaterialTheme(colorScheme = scheme, typography = type) { CompositionLocalProvider(LocalContentColor provides scheme.onSurface, LocalFlat provides if (sun) sunFlat else if (black) blackFlat else if (minimal) minimalFlat else null, content = content) }
}
