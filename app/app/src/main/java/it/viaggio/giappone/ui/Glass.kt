package it.viaggio.giappone.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlin.math.roundToInt

/** Spazio occupato in basso dalla barra fluttuante: le liste scorrono sotto il vetro. */
val LocalBarSpace = compositionLocalOf { 0.dp }

val PanelShape = RoundedCornerShape(28.dp)
private val cardShape = RoundedCornerShape(22.dp)
private val edge = Brush.linearGradient(listOf(Color.White.copy(alpha = .95f), Color.White.copy(alpha = .25f), Color.White.copy(alpha = .6f)))
private val sheen = Brush.linearGradient(listOf(Color.White.copy(alpha = .62f), Color.White.copy(alpha = .38f)))

private fun Modifier.flatEdge(f: Flat, shape: Shape) = if (f.width > 0.dp) border(f.width, f.edge, shape) else if (f.dots) border(1.dp, f.frame, shape) else this
/** Vetro vero: sfoca ciò che sta dietro (Android 12+); sui telefoni più vecchi resta un velo opalescente. */
@Composable
fun Modifier.glass(behind: HazeState, shape: Shape = PanelShape, veil: Float = .5f): Modifier = LocalFlat.current?.let { f -> this.shadow(f.shadow, shape).clip(shape).background(f.card).flatEdge(f, shape) } ?: this
    .shadow(14.dp, shape, ambientColor = Indigo.copy(alpha = .25f), spotColor = Indigo.copy(alpha = .3f))
    .clip(shape)
    .hazeEffect(behind, HazeStyle(backgroundColor = Color.White, tints = listOf(HazeTint(Color.White.copy(alpha = veil))), blurRadius = 22.dp, noiseFactor = .03f, fallbackTint = HazeTint(Color.White.copy(alpha = .86f))))
    .border(1.dp, edge, shape)

/**
 * Pannello traslucido per le liste: lo sfondo è già sfumato, quindi non serve sfocarlo di nuovo.
 * [soft]: un consiglio o una pausa, non un luogo. Nei temi minimal resta grigio e senza cornice, così non si confonde con le tappe.
 */
@Composable
fun GlassCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, soft: Boolean = false, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().clip(cardShape).then(LocalFlat.current?.let { f -> if (soft && f.dots) Modifier.background(f.pill) else Modifier.background(f.card).flatEdge(f, cardShape) } ?: Modifier.background(sheen).border(1.dp, edge, cardShape))
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    content = content,
)

/** Vero nei due temi minimal: senza vetro a staccare le cose ci pensano cornici, numeri e puntini. */
@Composable internal fun isMinimal() = LocalFlat.current?.dots == true
/** Tra una riga e l'altra della stessa scheda; col vetro basta lo spazio. */
@Composable internal fun Split(start: Dp = 0.dp) { if (isMinimal()) HorizontalDivider(Modifier.padding(start = start)) }

/** Il confine tra una parte fissa e l'elenco che le scorre accanto: si vede solo quando c'è altro da scorrere. */
@Composable internal fun Edge(more: Boolean) { if (isMinimal()) HorizontalDivider(color = if (more) MaterialTheme.colorScheme.outlineVariant else Color.Transparent) }

/** Il numero di una tappa, lo stesso che ha sulla mappa. Cresce con i caratteri del telefono, ma non troppo. */
@Composable
internal fun StepMark(n: Int) = LocalFlat.current.let { f -> Box(Modifier.size(markSize()).background(f?.chosen ?: Vermilion, CircleShape), Alignment.Center) { Text("$n", color = f?.onChosen ?: Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1) } }
@Composable internal fun markSize() = with(LocalDensity.current) { 28.sp.toDp() }.coerceIn(24.dp, 40.dp)

/** Spazio tra le schede del programma nei temi minimal: la linea di puntini lo attraversa. */
internal val RailGap = 10.dp
/** Quello che sta tra una tappa e l'altra: rientra, e una linea di puntini unisce i numeri. [last]: dopo c'è la tappa. */
@Composable
internal fun Rail(last: Boolean, content: @Composable ColumnScope.() -> Unit) {
    if (!isMinimal()) return Column(content = content)
    val c = MaterialTheme.colorScheme.onSurfaceVariant; val mark = markSize()
    Column(Modifier.fillMaxWidth().drawBehind {
        val x = (12.dp + mark / 2).toPx(); val a = -RailGap.toPx(); val b = size.height + if (last) RailGap.toPx() else 0f
        // I puntini si distribuiscono sulla lunghezza: così la linea continua senza salti da una riga all'altra.
        val n = ((b - a) / 7.dp.toPx()).roundToInt().coerceAtLeast(1); val step = (b - a) / n
        drawPoints(List(n) { Offset(x, a + step * (it + .5f)) }, PointMode.Points, c, 2.5.dp.toPx(), StrokeCap.Round)
    }.padding(start = 12.dp + mark), content = content)
}

@Composable
fun GlassChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit) = Pill(if (selected) LocalFlat.current?.chosen ?: Vermilion.copy(alpha = .88f) else pale(), if (selected) LocalFlat.current?.onChosen ?: Color.White else MaterialTheme.colorScheme.onSurface, true, onClick, label)
@Composable private fun pale() = LocalFlat.current?.pill ?: if (LocalOnWhite.current) Indigo.copy(alpha = .09f) else Color.White.copy(alpha = .62f)
/** Il fondo di un campo da toccare, uguale a quello dei pulsanti. */
@Composable internal fun Modifier.pill(): Modifier = clip(CircleShape).background(pale()).then(line()?.let { Modifier.border(it, CircleShape) } ?: Modifier)
/** Dentro una finestra bianca il vetro bianco sparirebbe: lì i pulsanti prendono un velo di colore. */
val LocalOnWhite = compositionLocalOf { false }
/** Il pannello che sale dal basso. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhitePanel(close: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(close, containerColor = sheet(), shape = PanelShape) { CompositionLocalProvider(LocalOnWhite provides true) { content() } }
@Composable private fun line() = LocalFlat.current?.let { if (it.width == 0.dp) null else androidx.compose.foundation.BorderStroke(it.width, it.edge) } ?: if (LocalFlat.current != null) null else androidx.compose.foundation.BorderStroke(1.dp, edge)

/** [tight]: con i lati più stretti, quando devono starci in quattro su una riga. */
@Composable
fun GlassAction(onClick: () -> Unit, label: @Composable () -> Unit, enabled: Boolean = true, tight: Boolean = false) = Pill(pale(), MaterialTheme.colorScheme.onSurface, enabled, onClick, label, if (tight) 10.dp else 14.dp)

@Composable
fun GlassButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) = OutlinedButton(
    onClick, modifier, enabled, border = line(),
    colors = ButtonDefaults.outlinedButtonColors(containerColor = pale(), contentColor = MaterialTheme.colorScheme.primary, disabledContainerColor = pale().copy(alpha = .35f)), content = content,
)

@Composable
private fun Pill(fill: Color, ink: Color, enabled: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, side: androidx.compose.ui.unit.Dp = 14.dp) = Box(
    Modifier.padding(vertical = 5.dp).clip(CircleShape).background(fill).then(line()?.let { Modifier.border(it, CircleShape) } ?: Modifier)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 38.dp).padding(horizontal = side),
    Alignment.Center,
) {
    CompositionLocalProvider(LocalContentColor provides if (enabled) ink else ink.copy(alpha = .4f)) { ProvideTextStyle(MaterialTheme.typography.labelLarge, label) }
}

/** Fondale: sakura, indaco e luce calda del tramonto. Nei temi pieni un colore solo, nel Minimal con una griglia di punti. */
@Composable
fun Aurora(modifier: Modifier = Modifier) { val f = LocalFlat.current; if (f == null) Glow(modifier) else if (f.grid == null) Box(modifier.fillMaxSize().background(f.back)) else Canvas(modifier.fillMaxSize()) {
    drawRect(f.back); val step = 32.dp.toPx(); val r = 1.dp.toPx(); val l = ArrayList<Offset>()
    var y = step / 2; while (y < size.height) { var x = step / 2; while (x < size.width) { l += Offset(x, y); x += step }; y += step }
    drawPoints(l, PointMode.Points, f.grid, r * 2, StrokeCap.Round)
} }
@Composable
private fun Glow(modifier: Modifier) = Canvas(modifier.fillMaxSize()) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFFFCEBEF), Color(0xFFE6ECFA), Color(0xFFF9EEE4))))
    fun blob(c: Color, x: Float, y: Float, r: Float) {
        val at = Offset(size.width * x, size.height * y); val rad = size.width * r
        drawCircle(Brush.radialGradient(listOf(c, c.copy(alpha = 0f)), at, rad), rad, at)
    }
    blob(Color(0xCCF5A3B7), .05f, .08f, .75f)
    blob(Color(0xB38AA6E8), 1f, .30f, .85f)
    blob(Color(0xB3FFCF94), .1f, .62f, .75f)
    blob(Color(0x99E9857B), .95f, .88f, .7f)
}
/**
 * Colonna leggibile su ogni schermo: a tutta larghezza sul telefono, centrata sui display larghi,
 * affiancata a una mappa quando lo spazio basta e c'è qualcosa da mostrare.
 */
@Composable
fun Adaptive(map: (@Composable (Modifier) -> Unit)? = null, content: @Composable (twoPanes: Boolean) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val two = map != null && maxWidth >= 640.dp && maxWidth > maxHeight * .95f
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center) {
        Box(if (two) Modifier.weight(.48f).fillMaxHeight() else Modifier.widthIn(max = 720.dp).fillMaxWidth().fillMaxHeight()) { content(two) }
        if (two) map!!(Modifier.weight(.52f).fillMaxHeight().padding(start = 4.dp, end = 12.dp, top = 12.dp, bottom = LocalBarSpace.current + 4.dp).clip(PanelShape))
    }
}