package it.viaggio.giappone.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val gray = Paint().apply { colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) }
private fun emoji(s: String): Boolean { var i = 0; while (i < s.length) { val c = s.codePointAt(i); if (c in 0x1F000..0x1FAFF || c in 0x2600..0x27BF || c in 0x2B00..0x2BFF || c == 0xFE0F) return true; i += Character.charCount(c) }; return false }
private fun Color.vivid() = maxOf(red, green, blue) - minOf(red, green, blue) > .2f

/**
 * Il testo di tutta l'app. Nel tema Minimal le icone colorate dentro le scritte diventano grigie: resta un solo accento, il rosso.
 * Le scritte già rosse o verdi restano com'erano.
 */
@Composable
fun Text(
    text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, fontSize: TextUnit = TextUnit.Unspecified, fontWeight: FontWeight? = null, fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified, textAlign: TextAlign? = null, lineHeight: TextUnit = TextUnit.Unspecified, overflow: TextOverflow = TextOverflow.Clip, softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE, minLines: Int = 1, style: TextStyle = LocalTextStyle.current,
) {
    val plain = LocalFlat.current?.dots == true && emoji(text) && !color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } }.vivid()
    val m = if (!plain) modifier else modifier.drawWithContent { drawIntoCanvas { it.saveLayer(Rect(-8f, -8f, size.width + 8f, size.height + 8f), gray); drawContent(); it.restore() } }
    M3Text(text, m, color, fontSize = fontSize, fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing, textAlign = textAlign, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines, style = style)
}

/** Una riga sola che si stringe finché ci sta: con i caratteri grandi nessun nome resta tagliato. Con lo stesso [fit] più nomi vicini restano della stessa misura. */
@Composable
fun FitText(text: String, style: TextStyle = LocalTextStyle.current, fontWeight: FontWeight? = null, fit: MutableFloatState = remember(text, LocalConfiguration.current) { mutableFloatStateOf(1f) }) {
    val k = fit.floatValue
    M3Text(text, fontWeight = fontWeight, maxLines = 1, softWrap = false, style = if (k < 1f) style.copy(fontSize = style.fontSize * k, letterSpacing = 0.sp) else style,
        onTextLayout = { if (it.didOverflowWidth && fit.floatValue > .6f) fit.floatValue *= .95f })
}

/** Lo spazio di un'emoji davanti a una riga: cresce con i caratteri del telefono, così non finisce sopra il testo. */
@Composable internal fun wide(n: Int): Dp = with(LocalDensity.current) { n.sp.toDp() }.coerceAtLeast(n.dp)
