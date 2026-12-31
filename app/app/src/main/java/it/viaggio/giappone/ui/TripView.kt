package it.viaggio.giappone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.core.*
import it.viaggio.giappone.net.Names
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private fun solid(rgb: Int) = Color(0xFF000000.toInt() or rgb)
private const val WHITE = 0xFFFFFF
private const val BLACK = 0x1B1B1D
/** Il giallo sul bianco e il blu sul nero si perdono: un bordo li stacca dal fondo. */
@Composable
private fun edgeOf(rgb: Int): Color? = if (LocalFlat.current?.dark == true) Color.White.copy(alpha = .6f).takeIf { Lines.contrast(rgb, BLACK) < 2.2 } else Ink.copy(alpha = .55f).takeIf { Lines.contrast(rgb, WHITE) < 1.9 }

/** La sigla di una linea com'è scritta sul mezzo e sui cartelli, nel suo colore: "M3" su giallo. */
@Composable
internal fun LineBadge(l: Leg) {
    val rgb = Lines.color(l); val shape = RoundedCornerShape(7.dp)
    Text(Lines.badge(l), Modifier.background(solid(rgb), shape).then(edgeOf(rgb)?.let { Modifier.border(1.dp, it, shape) } ?: Modifier).padding(horizontal = 8.dp, vertical = 2.dp),
        color = if (Lines.whiteInk(rgb)) Color.White else Color(0xFF111111), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
}

/** I mezzi di un tragitto in ordine, con icona, sigla e colore. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RideChain(t: Itinerary) = if (t.rides.isEmpty()) Text("🚶 A piedi", style = MaterialTheme.typography.bodyLarge) else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    t.rides.forEachIndexed { i, l ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (i > 0) Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (l.isEstimate) Text("${rideIcon(l.mode)} ${l.line.ifBlank { "Tragitto stimato" }}", style = MaterialTheme.typography.bodyMedium)
            else { Text(rideIcon(l.mode), style = MaterialTheme.typography.bodyLarge); LineBadge(l) }
        }
    }
}

/** Il tratto di linea accanto a una riga: il colore del mezzo, o puntini dove si cammina. */
private class Cord(val color: Color, val edge: Color? = null, val dots: Boolean = false)

/** Una riga del tragitto: l'ora a sinistra, al centro la linea con il suo pallino, a destra il testo. [up] e [down]: la linea sopra e sotto il pallino. */
@Composable
private fun Stretch(up: Cord?, down: Cord?, time: String = "", knob: Color? = null, big: Boolean = true, onClick: (() -> Unit)? = null, clickLabel: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val left = wide(42); val rail = 28.dp; val face = LocalFlat.current?.card ?: Color.White; val ink = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = clickLabel, onClick = onClick) else Modifier).drawBehind {
            val x = (left + rail / 2).toPx(); val y = 10.sp.toPx().coerceAtMost(size.height)
            fun draw(c: Cord, a: Float, b: Float) {
                if (b <= a) return
                if (c.dots) {
                    val n = ((b - a) / 7.dp.toPx()).roundToInt().coerceAtLeast(1); val step = (b - a) / n
                    drawPoints(List(n) { Offset(x, a + step * (it + .5f)) }, PointMode.Points, c.color, 3.5.dp.toPx(), StrokeCap.Round)
                } else {
                    c.edge?.let { drawLine(it, Offset(x, a), Offset(x, b), 8.dp.toPx()) }
                    drawLine(c.color, Offset(x, a), Offset(x, b), 5.5.dp.toPx())
                }
            }
            up?.let { draw(it, 0f, y) }; down?.let { draw(it, y, size.height) }
            knob?.let { c ->
                val r = if (big) 7.5.dp.toPx() else 4.dp.toPx(); if (big) drawCircle(ink, r + 1.dp.toPx(), Offset(x, y))
                drawCircle(c, r, Offset(x, y)); drawCircle(face, if (big) 3.5.dp.toPx() else 2.dp.toPx(), Offset(x, y))
            }
        }.semantics(mergeDescendants = true) {},
    ) {
        Text(time, Modifier.width(left), textAlign = TextAlign.End, fontWeight = if (big) FontWeight.SemiBold else null, maxLines = 1, softWrap = false, style = if (big) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall)
        Spacer(Modifier.width(rail)); Column(Modifier.weight(1f), content = content)
    }
}
@Composable
private fun StopName(s: Stop, below: androidx.compose.ui.unit.Dp) = Text(s.name, Modifier.padding(bottom = below), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)

/** Il tragitto passo per passo, come una linea sulla mappa: dove si sale e in che direzione, dove si scende e da quale uscita. [map]: con il pulsante che lo mostra sulla mappa. */
@Composable
fun TripDetail(vm: AppViewModel, t: Itinerary, map: Boolean = true) {
    val key = Rides.key(t); var whole by remember(key) { mutableStateOf(false) }; val pauses = t.pauses().associateBy { it.from }
    // Le uscite arrivano dopo: intanto il tragitto si legge già.
    val gates by produceState(emptyMap<Int, Gates.Choice>(), key) { value = emptyMap(); delay(500); value = vm.gates(t) }
    val walk = Cord(MaterialTheme.colorScheme.onSurfaceVariant, dots = true)
    Column(Modifier.fillMaxWidth()) {
        t.legs.forEachIndexed { i, l ->
            val before = t.legs.getOrNull(i - 1); val after = t.legs.getOrNull(i + 1)
            if (l.isWalk) {
                if (before == null) Stretch(null, walk, t.startText, walk.color) { StopName(l.from, 6.dp) }
                if (l.minutes > 0 || before == null || after == null) Stretch(walk, walk) { Column(Modifier.padding(bottom = 10.dp)) { Walk(before, l, after, gates[i]) } }
                if (after == null) Stretch(walk, null, t.endText, MaterialTheme.colorScheme.secondary) { StopName(l.to, 0.dp) }
            } else {
                val rgb = Lines.color(l); val cord = Cord(solid(rgb), edgeOf(rgb))
                Stretch(if (before == null) null else walk, cord, l.startText, cord.color) {
                    StopName(l.from, if (l.from.track == null) 6.dp else 0.dp)
                    l.from.track?.let { Text("Binario $it", Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodyMedium) }
                }
                Ride(l, cord)
                Stretch(cord, if (after == null) null else walk, l.endText, cord.color) { StopName(l.to, if (after == null) 0.dp else 8.dp) }
                pauses[l.end]?.let { p ->
                    Stretch(walk, walk) {
                        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                            Text("⏸ ${durationText(minutesBetween(p.from, p.until))} a ${p.name}, riparti alle ${p.until.hm(p.zone)}", Modifier.padding(8.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        if (map && t.rides.any { !it.isEstimate }) Box(Modifier.padding(top = 6.dp)) { GlassAction({ whole = true }, { Text("🗺️ Vedi sulla mappa") }) }
    }
    if (whole) WholeWindow({ whole = false }) { TripOnMap(t) { whole = false } }
}

/** Un pezzo a piedi: quanto, e da quale uscita passare. */
@Composable
private fun Walk(before: Leg?, l: Leg, after: Leg?, gate: Gates.Choice?) {
    val change = before != null && !before.isWalk && after != null && !after.isWalk
    val same = change && (before!!.to.name == after!!.from.name || Geo.km(before.to.pos, after.from.pos) < .2)
    val wait = if (change) minutesBetween(before!!.end, after!!.start) - l.minutes else 0
    Text("🚶 " + (if (same) "Cambio nella stessa stazione, ${l.minutes} min" else if (change) "Cambio, ${l.minutes} min a piedi" else "${l.minutes} min a piedi") + if (wait in 2..24) ", poi aspetti $wait min" else "", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (gate != null) Text("🚪 " + gateText(gate), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    if (change && Rides.tight(before!!, after!!)) Text("⚠️ Cambio stretto: in una stazione grande può non bastare. Guarda anche la partenza dopo.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}
/** "su Via Mazzini" è dove si sbuca uscendo; per entrare ci si arriva da lì. */
private fun gateText(g: Gates.Choice): String =
    if (g.out) "Uscita ${g.text}" + (if (g.sure) "" else ", la più vicina a dove vai")
    else "Ingresso " + (if (g.text.startsWith("su ")) "da " + g.text.drop(3) else g.text) + (if (g.sure) "" else ", il più vicino")

/** Una corsa: il mezzo, la direzione da leggere sul cartello, dopo quante fermate si scende. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Ride(l: Leg, cord: Cord) {
    var all by remember(l.line, l.from.name, l.planStart ?: l.start) { mutableStateOf(false) }
    if (l.isEstimate) return Stretch(cord, cord) { Text("${rideIcon(l.mode)} ${l.line} circa ${l.minutes} min, attesa compresa. Orari non disponibili: controlla con Google Maps.", Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.bodyMedium) }
    Stretch(cord, cord) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(rideIcon(l.mode), style = MaterialTheme.typography.bodyLarge); LineBadge(l)
            Text(Names.mode(l.mode) + (Lines.shade(l)?.let { ", linea $it" } ?: ""), Modifier.padding(top = 1.dp), style = MaterialTheme.typography.bodyMedium)
        }
        if (l.headsign.isNotBlank()) Text("Direzione ${l.headsign}", Modifier.padding(top = 3.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Rides.delay(l)?.let { d -> LiveLine(d + if ((l.late ?: 0) != 0) ", era alle ${l.planStart!!.hm(l.from.zone ?: l.from.pos.zone)}" else "", (l.late ?: 0) >= 3) }
        if (l.agency.isNotBlank()) Text(l.agency, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val n = l.stops.size + 1; val end = "Scendi alla ${if (n == 1) "prima" else "${n}ª"} fermata, dopo ${durationText(l.minutes)}"
    if (n == 1) Stretch(cord, cord) { Text(end, Modifier.padding(top = 4.dp, bottom = 10.dp), style = MaterialTheme.typography.bodyMedium) }
    else Stretch(cord, cord, onClick = { all = !all }, clickLabel = if (all) "Nascondi le fermate" else "Mostra le fermate") { Text("$end  ${if (all) "▴" else "▾"}", Modifier.padding(top = 6.dp, bottom = 10.dp), style = MaterialTheme.typography.bodyMedium) }
    if (all) l.stops.forEach { s -> Stretch(cord, cord, (s.dep ?: s.arr)?.hm(s.zone ?: s.pos.zone).orEmpty(), cord.color, false) { Text(s.name, Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodySmall) } }
}

/** Il tragitto a tutto schermo, per orientarsi: ogni linea nel suo colore, con la sigla dove si sale. */
@Composable
private fun TripOnMap(t: Itinerary, close: () -> Unit) = Box(Modifier.fillMaxSize()) {
    val low = LocalConfiguration.current.screenHeightDp < 480
    TripMap(Modifier.fillMaxSize(), t.legs.first().from.pos, t.legs.last().to.pos, t, top = 40.dp, bottom = if (low) 70.dp else 150.dp)
    Surface(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(12.dp).widthIn(max = 560.dp).fillMaxWidth(), shape = PanelShape, color = sheet(), shadowElevation = 6.dp) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!low) {
                Row {
                    Text((if (t.estimated) "circa " else "") + "${t.startText} → ${t.endText}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(durationText(t.minutes), style = MaterialTheme.typography.titleMedium)
                }
                RideChain(t)
            }
            Button(close, Modifier.fillMaxWidth()) { Text("Chiudi la mappa") }
        }
    }
}
