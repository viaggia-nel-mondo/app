package it.viaggio.giappone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import dev.chrisbanes.haze.rememberHazeState

private val orlo = Brush.linearGradient(listOf(Color.White.copy(alpha = .95f), Color.White.copy(alpha = .25f), Color.White.copy(alpha = .6f)))

/**
 * Il vetro sopra la mappa di Apple, uguale a vedersi a quello di Glass.kt. Lì sotto non ci sono disegni dell'app da sfocare:
 * il riquadro dice alla mappa dove sta e ci pensa lei; qui restano il velo bianco, l'ombra e il bordo.
 */
@Composable
fun Modifier.glass(behind: Lastre, shape: Shape = PanelShape, veil: Float = .5f): Modifier {
    // I temi pieni non hanno vetro.
    if (LocalFlat.current != null) return glass(rememberHazeState(), shape, veil)
    val who = remember { Any() }; val d = LocalDensity.current
    DisposableEffect(behind) { onDispose { behind.put(who, null) } }
    return shadow(14.dp, shape, ambientColor = Indigo.copy(alpha = .25f), spotColor = Indigo.copy(alpha = .3f)).clip(shape)
        .onGloballyPositioned { c ->
            val at = c.positionInWindow(); val s = c.size.toSize(); val k = d.density.toDouble(); val b = shape as? CornerBasedShape
            behind.put(who, Lastra(at.x / k, at.y / k, s.width / k, s.height / k, (b?.topStart?.toPx(s, d) ?: 0f) / k, (b?.bottomStart?.toPx(s, d) ?: 0f) > 0f))
        }
        .background(Color.White.copy(alpha = veil)).border(1.dp, orlo, shape)
}
