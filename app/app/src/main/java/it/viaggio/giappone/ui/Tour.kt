package it.viaggio.giappone.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Una tappa della guida: la pagina da aprire e il pezzo da ingrandire. */
class TourStep(val tab: Int, val spot: String?, val title: String, val text: String)

val tourSteps = listOf(
    TourStep(0, null, "Un giro veloce", "Ti mostro i cinque pulsanti in basso e cosa farci. Dura un minuto e puoi uscire quando vuoi."),
    TourStep(0, "tab0", "Oggi", "La pagina da guardare in viaggio: la prossima tappa, a che ora partire e l'ultimo mezzo per tornare in hotel."),
    TourStep(0, "impostazioni", "I tuoi viaggi", "Da qui li aggiungi, cambi date e alloggi e ritrovi quelli conclusi. Per uno nuovo le domande te le fa il pilota."),
    TourStep(4, "tab4", "Biglietti", "Voli, treni e ingressi, pronti da mostrare al controllo."),
    TourStep(4, "aggiungi", "Carica le prenotazioni", "Hotel, voli, treni, teatri e parchi: scegli tutti gli screenshot insieme. L'app li mette in ordine e tu controlli prima di salvare."),
    TourStep(1, "tab1", "Programma", "Le tappe di un giorno in ordine, con gli orari e i mezzi per arrivarci."),
    TourStep(1, "giorni", "Scegli il giorno", "Con le date del viaggio qui trovi tutti i giorni in fila. Un tocco e cambi giorno."),
    TourStep(1, "proponi", "Fallo fare all'app", "Riempie il giorno con i luoghi più belli vicino a dove dormi: blocchi quelli che piacciono e cambi gli altri. \"Crea l'itinerario\" lo fa per tutto il viaggio."),
    TourStep(2, "tab2", "Esplora", "La mappa di cosa c'è intorno: musei, parchi, templi, posti dove mangiare."),
    TourStep(2, "cercami", "Cercami…", "Scrivi o dici che cosa ti serve, per esempio \"ramen qui vicino\" o \"bancomat\": te lo mostro sulla mappa."),
    TourStep(2, "elenco", "Elenco e filtri", "Apri l'elenco e tocca \"+ Aggiungi\": il luogo finisce nel Programma."),
    TourStep(3, "tab3", "Trasporti", "Per andare da un punto a un altro senza passare dal programma."),
    TourStep(3, "tratta", "Da dove a dove", "Parti da dove sei. Scegli la destinazione e vedi treni, metro e bus con gli orari."),
    TourStep(0, null, "Tutto qui", "Adesso prepariamo il viaggio. Questa guida resta in Impostazioni, alla voce \"Come funziona\"."),
)

/** Dove stanno sullo schermo i pezzi da mostrare. Le posizioni si leggono solo mentre la guida è aperta. */
class Tour {
    var step by mutableIntStateOf(-1)
    val on get() = step in tourSteps.indices
    internal val places = HashMap<String, LayoutCoordinates>()
    internal var root: LayoutCoordinates? = null
    internal var spot by mutableStateOf<Rect?>(null)
    companion object { val Saver = androidx.compose.runtime.saveable.Saver<Tour, Int>({ it.step }, { s -> Tour().apply { step = s } }) }
    internal fun find(id: String?): Rect? { val r = root?.takeIf { it.isAttached } ?: return null; return places[id]?.takeIf { it.isAttached }?.let { r.localBoundingBoxOf(it, false) }?.takeIf { it.width > 0 && it.height > 0 } }
}
val LocalTour = staticCompositionLocalOf<Tour?> { null }

/** Segna un pezzo dell'app che la guida può ingrandire. */
@Composable
fun Modifier.spot(id: String): Modifier {
    val t = LocalTour.current ?: return this
    DisposableEffect(id) { onDispose { t.places.remove(id) } }
    return onGloballyPositioned { t.places[id] = it }
}

/** Quanto ingrandire e quanto spostare la pagina per portare avanti [r] senza scoprire i bordi. */
internal fun zoomOn(r: Rect?, w: Float, h: Float): Triple<Float, Float, Float> {
    if (r == null || w <= 0 || h <= 0) return Triple(1f, 0f, 0f)
    val s = minOf(1.6f, w * .94f / r.width, h * .4f / r.height).coerceAtLeast(1f)
    return Triple(s, (w / 2 - s * r.center.x).coerceIn(w - s * w, 0f), (h / 2 - s * r.center.y).coerceIn(h - s * h, 0f))
}

/** La pagina sotto alla guida: si ingrandisce sul pezzo di cui si parla. */
@Composable
fun Zoomed(tour: Tour, content: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat(); val z = zoomOn(tour.spot.takeIf { tour.on }, w, h)
    val s by animateFloatAsState(z.first, tween(450), label = "zoom"); val x by animateFloatAsState(z.second, tween(450), label = "x"); val y by animateFloatAsState(z.third, tween(450), label = "y")
    Box(Modifier.fillMaxSize().graphicsLayer { scaleX = s; scaleY = s; translationX = x; translationY = y; transformOrigin = TransformOrigin(0f, 0f) }.onGloballyPositioned { tour.root = it }) { content() }
}

/** Il velo con il foro, il testo e i pulsanti per andare avanti. */
@Composable
fun TourLayer(tour: Tour, go: (Int) -> Unit, done: (setup: Boolean) -> Unit) {
    if (!tour.on) return
    val i = tour.step; val step = tourSteps[i]; val last = i == tourSteps.lastIndex; val dp = LocalDensity.current
    fun next() { if (last) done(false) else tour.step = i + 1 }
    BackHandler { if (i > 0) tour.step = i - 1 else done(false) }
    LaunchedEffect(i) {
        go(step.tab)
        if (step.spot == null) { tour.spot = null; return@LaunchedEffect }
        // La pagina appena aperta può metterci un attimo a disegnarsi, o cambiare quando arrivano i dati.
        repeat(30) { n -> val r = tour.find(step.spot); if (r != null || n > 6) tour.spot = r; delay(if (n < 10) 80 else 400) }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val z = zoomOn(tour.spot, w, h); val gap = with(dp) { 6.dp.toPx() }; val r = tour.spot
        val to = if (r == null) Rect(w / 2, h / 2, w / 2, h / 2) else Rect(r.left * z.first + z.second - gap, r.top * z.first + z.third - gap, r.right * z.first + z.second + gap, r.bottom * z.first + z.third + gap)
        val a by animateFloatAsState(to.left, tween(450), label = "a"); val b by animateFloatAsState(to.top, tween(450), label = "b"); val c by animateFloatAsState(to.right, tween(450), label = "c"); val d by animateFloatAsState(to.bottom, tween(450), label = "d")
        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.pointerInput(i, to) { detectTapGestures { if (r != null && to.contains(it)) next() } }) {
            drawRect(Color(0xFF0B1020).copy(alpha = .66f))
            if (c - a > 2 * gap + 2) {
                val at = Offset(a, b); val size = Size(c - a, d - b); val round = CornerRadius(minOf(22.dp.toPx(), size.minDimension / 2))
                drawRoundRect(Color.Black, at, size, round, blendMode = BlendMode.Clear)
                drawRoundRect(Color.White, at, size, round, style = Stroke(2.5.dp.toPx()))
            }
        }
        // Il testo sta sotto al pezzo, o sopra quando il pezzo è in basso.
        val top = WindowInsets.safeDrawing.getTop(dp); val bottom = WindowInsets.safeDrawing.getBottom(dp); val space = with(dp) { 16.dp.roundToPx() }
        Surface(Modifier.align(Alignment.TopCenter).layout { m, limits ->
            val p = m.measure(limits.copy(minWidth = 0, minHeight = 0, maxHeight = (limits.maxHeight - top - bottom - 2 * space).coerceAtLeast(0)))
            val y = if (r == null) (h.toInt() - p.height) / 2 else if (to.center.y > h / 2) to.top.toInt() - space - p.height else to.bottom.toInt() + space
            layout(p.width, limits.maxHeight) { p.place(0, y.coerceIn(top + space, maxOf(top + space, h.toInt() - bottom - space - p.height))) }
        }.padding(horizontal = 16.dp).widthIn(max = 480.dp).fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = sheet(), shadowElevation = 12.dp) {
            Column(Modifier.padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(step.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(step.text, style = MaterialTheme.typography.bodyLarge)
                }
                LinearProgressIndicator({ i / tourSteps.lastIndex.toFloat() }, Modifier.fillMaxWidth().padding(top = 6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (last) TextButton({ done(false) }) { Text("Chiudi") } else TextButton({ done(false) }) { Text("Esci") }
                    Spacer(Modifier.weight(1f))
                    if (i > 0) TextButton({ tour.step = i - 1 }) { Text("Indietro") }
                    if (last) Button({ done(true) }) { Text("Prepara il viaggio") } else Button(::next) { Text(if (i == 0) "Comincia" else "Avanti") }
                }
            }
        }
    }
}
