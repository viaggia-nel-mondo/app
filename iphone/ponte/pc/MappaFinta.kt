package it.viaggio.giappone.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*
import it.viaggio.giappone.core.LatLon

/** Una mappa finta per guardare le schermate su questo computer: niente strade, ma punti, percorsi e inquadratura sono dove staranno. Sull'iPhone c'è quella di Apple. */
@Composable
internal fun Mappa(modifier: Modifier, me: LatLon?, pins: List<Pin>, tracks: List<Track>, fitKey: Any?, vista: Vista?, top: Dp, bottom: Dp, start: Dp, onPin: (String) -> Unit, onLongPress: (LatLon) -> Unit, dark: Boolean, plain: Boolean, line: String, plane: Flyer?, glass: Lastre?) {
    var size by remember { mutableStateOf(IntSize.Zero) }; val d = LocalDensity.current.density; val pen = rememberTextMeasurer()
    var at by remember { mutableStateOf(Quadro(.4999, .4999, 1e6)) }
    LaunchedEffect(fitKey, size, top, bottom, start) { if (size != IntSize.Zero && vista != null) at = quadro(vista, size.width / d.toDouble(), size.height / d.toDouble(), top.value.toDouble(), bottom.value.toDouble(), start.value.toDouble()) }
    fun px(p: LatLon) = Offset(((Mondo.x(p) - at.x) * at.scale * d).toFloat(), ((Mondo.y(p) - at.y) * at.scale * d).toFloat())
    val marks = segni(pins, me, plane, line); val click by rememberUpdatedState(onPin); val hold by rememberUpdatedState(onLongPress); val now by rememberUpdatedState(pins)
    Box(modifier.clipToBounds().background(if (dark) Color(0xFF1B1C1F) else if (plain) Color(0xFFF1F1EE) else Color(0xFFE9EEF0)).onSizeChanged { size = it }
        .pointerInput(Unit) { detectTapGestures(onLongPress = { o -> hold(Mondo.at(at.x + o.x / d / at.scale, at.y + o.y / d / at.scale)) }) { o -> now.minByOrNull { (px(it.pos) - o).getDistance() }?.takeIf { (px(it.pos) - o).getDistance() < 22 * d }?.let { click(it.id) } } }
        .pointerInput(Unit) { detectDragGestures { _, m -> at = Quadro(at.x - m.x / d / at.scale, at.y - m.y / d / at.scale, at.scale) } }) {
        Canvas(Modifier.fillMaxSize()) {
            val road = if (dark) Color(0xFF2C2D32) else Color.White; val step = 74 * d; val ox = ((-at.x * at.scale * d) % step).toFloat(); val oy = ((-at.y * at.scale * d) % step).toFloat()
            var i = ox - step; while (i < size.width + step) { drawLine(road, Offset(i, 0f), Offset(i + 40 * d, size.height.toFloat()), 5 * d); i += step }
            i = oy - step; while (i < size.height + step) { drawLine(road, Offset(0f, i), Offset(size.width.toFloat(), i - 30 * d), 5 * d); i += step }
            for (t in tratti(tracks, line, dark)) drawPath(Path().apply { t.points.forEachIndexed { k, p -> px(p).let { if (k == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } } }, t.color, style = if (t.dash.isEmpty()) Stroke(t.width * d, cap = StrokeCap.Round, join = StrokeJoin.Round) else Stroke(t.width * d, pathEffect = PathEffect.dashPathEffect(FloatArray(t.dash.size) { t.dash[it] * d })))
            for (m in marks) disegna(m.look, d, pen).let { drawImage(it.image, px(m.pos) - it.at) }
        }
        M3Text("Mappe di Apple · Note legali", Modifier.align(Alignment.BottomStart).padding(start = start + 10.dp, bottom = bottom + 6.dp), color = (if (dark) Color.White else Color.Black).copy(alpha = .45f), fontSize = 9.sp)
    }
}
