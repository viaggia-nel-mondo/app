package it.viaggio.giappone.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.Spot
import it.viaggio.giappone.core.*
import kotlin.math.abs
import java.time.ZonedDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreScreen(vm: AppViewModel, locate: () -> Unit, openSettings: () -> Unit, route: (Spot) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Place?>(null) }
    // 0 = solo la riga in basso e mappa libera, 1 = metà schermo, 2 = elenco grande.
    var level by rememberSaveable { mutableIntStateOf(0) }
    var sideOpen by rememberSaveable { mutableStateOf(true) }
    val list = rememberLazyListState()
    // Una nuova ricerca si legge dall'inizio: senza questo i luoghi arrivati in cima resterebbero nascosti sopra. Chi sta già scorrendo un elenco che cresce, invece, resta dov'è.
    var read by remember { mutableStateOf(vm.found) }; var moved by remember { mutableStateOf(false) }
    LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress }.collect { if (!it) moved = list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0 } }
    LaunchedEffect(vm.looks) { moved = false }
    LaunchedEffect(vm.found) { if (read !== vm.found) { read = vm.found; if (!moved && !list.isScrollInProgress) list.scrollToItem(0) } }
    val hunt = vm.hunt
    // I risultati si guardano sulla mappa e in elenco insieme.
    LaunchedEffect(hunt?.ask, hunt?.at, hunt?.reach) { if (hunt != null) { if (level == 0) level = 1; sideOpen = true; list.scrollToItem(0) } }
    val haze = rememberHazeState()
    val head: @Composable () -> Unit = { Column {
        Header("${vm.land.flag} ${if (vm.lost && vm.here.mine) Spot.LAST else vm.here.name} ▾", if (!vm.online) "📴 Senza internet: dati salvati" else vm.forecast?.let { "${vm.day.format(dayFormat)}  ${it.text}" }, onTitle = { picking = true }) {
            IconButton(locate, enabled = !vm.locating) { if (vm.locating) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(androidx.compose.ui.res.painterResource(it.viaggio.giappone.R.drawable.ic_gps), "Usa la mia posizione") }
            SunButton(vm)
            IconButton(openSettings) { Icon(Icons.Default.Settings, "Impostazioni") }
        }
        SeekPill(vm, Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 10.dp), hunt)
    } }
    val chips: @Composable (Dp) -> Unit = { side ->
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = side, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Cat.shown.forEach { c -> GlassChip(c in vm.cats, { vm.toggle(c) }) { Text("${c.icon(vm.land)} ${c.title(vm.land)}") } }
        }
    }
    val radius: @Composable () -> Unit = {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Raggio", style = MaterialTheme.typography.labelLarge)
            listOf(1000, 3000, 5000, 10000).forEach { r -> GlassChip(vm.radius == r, { vm.chooseRadius(r) }) { Text("${r / 1000} km") } }
        }
    }
    fun LazyListScope.results() {
        if (hunt != null) return hunted(vm, hunt) { detail = it }
        if (vm.exploreSaved) item { Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) { InfoCard("📥 Luoghi salvati sul telefono: l'elenco può essere incompleto.") } }
        vm.exploreError?.let { e -> item { Box(Modifier.padding(horizontal = 12.dp)) { ErrorCard(e) { vm.explore() } } } }
        if (vm.parks.isNotEmpty()) item(key = "parchi") { FarParks(vm) { detail = it } }
        val mine = nearWishes(vm)
        items(mine, key = { it.id }) { w ->
            val p = w.place!!
            Row(Modifier.fillMaxWidth().clickable { detail = p }.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                PlaceThumb(p, 48.dp, vm.land); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("${if (w.fixed) w.kind.emoji else "💛"} ${w.name}", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(Geo.distanceText(Geo.km(vm.here.pos, p.pos)), w.date?.format(dayFormat), openNow(p), p.description).joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton({ vm.toggleStop(p) }) { Text(if (vm.isStop(p)) "✓ In lista" else "+ Aggiungi") }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        }
        items(vm.found.filter { p -> mine.none { it.place!!.id == p.id || Match.same(it.place, p) } }, key = { it.id }) { p -> FoundRow(vm, p) { detail = p } }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Schermo più largo che alto: elenco di lato e mappa intera. Altrimenti elenco in basso.
        val side = maxWidth >= 560.dp && maxWidth > maxHeight
        val rest = 58.dp + LocalBarSpace.current
        val heights = listOf(rest, maxOf(maxHeight * .5f, rest + 120.dp), maxOf(maxHeight - 130.dp, rest + 160.dp))
        var drag by remember { mutableStateOf<Dp?>(null) }
        val settled by animateDpAsState(heights[level], label = "elenco")
        val panel = drag ?: settled
        val dp = LocalDensity.current
        val sideWidth = (maxWidth * .42f).coerceIn(300.dp, 440.dp)
        val pins = remember(vm.found, vm.stops.toList(), vm.wishes, hunt?.list) {
            if (hunt != null) return@remember hunt.list.take(150).map { p -> Pin(p.id, p.pos, p.cat.color, vm.stops.indexOfFirst { it.id == p.id } + 1) }
            val mine = vm.wishes.filter { !it.done }.mapNotNull { it.place }; val known = mine.map { it.id }.toSet()
            val extra = vm.stops.filter { s -> s.id !in known && vm.found.none { it.id == s.id } }
            mine.map { p -> val n = vm.stops.indexOfFirst { it.id == p.id } + 1; Pin(p.id, p.pos, "#D6248A", n, n == 0) } + (vm.found.filter { p -> p.id !in known && mine.none { Match.same(it, p) } } + extra).map { p -> Pin(p.id, p.pos, p.cat.color, vm.stops.indexOfFirst { it.id == p.id } + 1) }
        }
        var headHeight by remember { mutableStateOf(110.dp) }; val clock = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        MapPanel(Modifier.fillMaxSize().hazeSource(haze), (hunt?.at ?: vm.here).pos, pins, fitKey = if (hunt == null) vm.here else Triple(hunt.at.pos, hunt.busy, hunt.list.map { it.id }.toSet()), fitAll = false, fit = hunt?.list?.take(10)?.map { it.pos }.orEmpty(),
            top = if (side) 0.dp else clock + headHeight + 12.dp, bottom = if (side) LocalBarSpace.current else heights[minOf(level, 1)], start = if (side && sideOpen) sideWidth + 12.dp else 0.dp,
            onPin = { id -> detail = hunt?.list?.firstOrNull { it.id == id } ?: vm.found.firstOrNull { it.id == id } ?: vm.stops.firstOrNull { it.id == id } ?: vm.wishes.firstOrNull { it.place?.id == id }?.place },
            onLongPress = { vm.lookAt(Spot(Spot.PICKED, it)) })
        // Velo sotto l'ora e la batteria, che altrimenti si confondono con le scritte della mappa.
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background((LocalFlat.current?.back ?: Color.White).let { Brush.verticalGradient(listOf(it.copy(alpha = .85f), it.copy(alpha = .45f))) }))
        if (side) Column(Modifier.statusBarsPadding().padding(start = 12.dp, top = 6.dp, bottom = LocalBarSpace.current).width(sideWidth).then(if (sideOpen) Modifier.fillMaxHeight() else Modifier).glass(haze, veil = .62f)) {
            head()
            Row(Modifier.fillMaxWidth().spot("elenco").clickable(onClickLabel = if (sideOpen) "Riduci l'elenco" else "Apri l'elenco") { sideOpen = !sideOpen }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (hunt != null) count(hunt) else count(vm), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                Text(if (sideOpen) "Riduci ▴" else "Elenco e filtri ▾", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
            }
            if (hunt?.busy ?: vm.exploring) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (sideOpen) LazyColumn(Modifier.fillMaxWidth().weight(1f), list, contentPadding = PaddingValues(bottom = 12.dp)) {
                item { if (hunt != null) SeekChips(vm, hunt) else { chips(12.dp); radius() } }
                results()
            }
        } else {
            BackHandler(level > 0) { level = 0 }
            Box(Modifier.statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 6.dp).glass(haze).onSizeChanged { headHeight = with(dp) { it.height.toDp() } }) { head() }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(panel).glass(haze, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), .58f)) {
                val pull = rememberDraggableState { px -> drag = ((drag ?: settled) - with(dp) { px.toDp() }).coerceIn(heights[0], heights[2]) }
                Column(Modifier.fillMaxWidth().spot("elenco").draggable(pull, Orientation.Vertical, onDragStopped = { v ->
                    val at = drag ?: heights[level]
                    // Un colpo deciso passa allo stato vicino, altrimenti si ferma sul più prossimo.
                    level = when { v < -900f -> heights.indexOfFirst { it > at }.takeIf { it >= 0 } ?: 2; v > 900f -> heights.indexOfLast { it < at }.coerceAtLeast(0); else -> heights.indices.minBy { abs((heights[it] - at).value) } }
                    drag = null
                }).clickable(onClickLabel = if (level == 0) "Apri l'elenco" else "Riduci l'elenco") { level = if (level == 0) 1 else 0 }.padding(horizontal = 16.dp).height(50.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.padding(top = 7.dp, bottom = 5.dp).size(40.dp, 4.dp).background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp)))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (hunt != null) count(hunt) else count(vm), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (level > 0) "Riduci ▾" else if (hunt != null) "Elenco ▴" else "Elenco e filtri ▴", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                    }
                }
                if (hunt?.busy ?: vm.exploring) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (panel > rest + 30.dp) { if (hunt != null) SeekChips(vm, hunt) else { chips(12.dp); radius() } }
                if (panel > rest + 30.dp) LazyColumn(Modifier.fillMaxWidth().weight(1f), list, contentPadding = PaddingValues(top = 4.dp, bottom = LocalBarSpace.current + 8.dp)) { results() }
            }
        }
    }
    BackHandler(hunt != null) { vm.endHunt() }
    if (picking) SearchDialog(vm, "Dove sei o dove vuoi andare?", { vm.lookAt(it); picking = false }, { picking = false }, vm.lodgings.map { Spot(it.name, it.pos) })
    detail?.let { p -> WhitePanel({ detail = null }) { PlaceDetail(vm, p) { detail = null; route(Spot(p.name, p.pos)) } } }
}

@Composable
private fun FoundRow(vm: AppViewModel, p: Place, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        PlaceThumb(p, 48.dp, vm.land); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(Geo.distanceText(Geo.km(vm.here.pos, p.pos)), openNow(p), p.description).joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (p.cat != Cat.SERVIZI) TextButton({ vm.toggleStop(p) }) { Text(if (vm.isStop(p)) "✓ In lista" else "+ Aggiungi") }
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
}

/** I parchi divertimento fuori dal raggio scelto: una riga sola, che si apre se interessa. */
@Composable
private fun FarParks(vm: AppViewModel, open: (Place) -> Unit) {
    var all by rememberSaveable { mutableStateOf(false) }; val l = vm.parks
    Column {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (all) "Chiudi l'elenco dei parchi" else "Vedi i parchi") { all = !all }.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Text("🎢", style = MaterialTheme.typography.headlineSmall) }; Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (l.size == 1) "Un parco divertimenti" else "${l.size} parchi divertimento", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("In giornata: " + l.take(3).joinToString(", ") { "${it.name} (${Geo.distanceText(Geo.km(vm.here.pos, it.pos))})" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(if (all) "Chiudi ▴" else "Vedi ▾", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        if (all) l.forEach { p -> key(p.id) { FoundRow(vm, p) { open(p) } } }
    }
}

private fun count(vm: AppViewModel): String = when {
    vm.exploring -> "Cerco i luoghi…"
    vm.found.isEmpty() -> if (vm.exploreError != null) "Nessun luogo" else "Scegli cosa vedere"
    else -> (if (vm.found.size == 1) "1 luogo" else "${vm.found.size} luoghi") + if (vm.stops.isEmpty()) "" else " · ${vm.stops.size} in lista"
}

/** Desideri e prenotazioni nel raggio scelto, i più vicini prima. */
private fun nearWishes(vm: AppViewModel) = vm.wishes.filter { it.place != null && !it.done && Geo.km(vm.here.pos, it.place.pos) * 1000 <= vm.radius }.sortedBy { Geo.km(vm.here.pos, it.place!!.pos) }

internal fun openNow(p: Place): String? {
    val now = ZonedDateTime.now(p.pos.zone)
    return Food.open(p, now.toLocalDate(), now.toLocalTime())?.let { if (it) "aperto ora" else "ora chiuso" }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaceDetail(vm: AppViewModel, p: Place, onRoute: () -> Unit) {
    val ctx = LocalContext.current; var send by remember { mutableStateOf(false) }; if (send) SendPlace(p) { send = false }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        p.image?.let { RemoteImage(it) }
        Text("${remember(p.id) { p.icon(Land.of(p.pos)) }} ${p.name}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
            // Il carattere a punti non ha lettere come la "ō": un nome che le usa va tutto nel carattere normale.
            fontFamily = if (p.name.any { it.code > 0xFF }) androidx.compose.ui.text.font.FontFamily.Default else null)
        if (p.localName.isNotBlank() && p.localName != p.name) Text(p.localName, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        p.description?.let { Text(it.replaceFirstChar { c -> c.uppercase() }) }
        val wish = vm.wishOf(p)
        wish?.let { w -> if (w.fixed) Text("${w.kind.emoji} ${w.date!!.format(dayFormat)}${w.time?.let { " alle $it" } ?: ""}", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.tertiary); if (w.note.isNotBlank()) InfoCard(w.note) }
        val iv = OpeningHours.intervals(p.hours, vm.day)
        if (p.hours != null || !Seek.timeless(p.description)) Text(
            "🕘 " + when {
                p.hours == null -> "Orari non disponibili: verifica sul posto o sul sito"
                iv == null -> OpeningHours.readable(p.hours)
                iv.isEmpty() -> "Chiuso ${vm.day.format(dayFormat)}"
                else -> "${vm.day.format(dayFormat)}: ${iv.joinToString { OpeningHours.text(it) }}"
            },
        )
        when (p.fee) { null -> {}; "no" -> Text("🎟️ Ingresso gratuito"); "yes" -> Text("🎟️ A pagamento"); else -> Text("🎟️ ${p.fee}") }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onRoute) { Text("Come arrivo") }
            if (p.cat != Cat.SERVIZI) GlassButton({ vm.toggleStop(p) }) { Text(if (vm.isStop(p)) "Togli dal programma" else "Aggiungi al programma") }
            if (p.cat != Cat.SERVIZI) GlassButton({ vm.toggleSeen(p) }) { Text(if (vm.seenOf(p) != null) "✓ Visto" else "Segna come visto") }
            if (p.cat != Cat.SERVIZI && wish?.fixed != true) GlassButton({ vm.toggleWish(p) }) { Text(if (wish != null) "💛 Togli dai desideri" else "💛 Salva tra i desideri") }
        }
        FlowRow {
            if (p.cat != Cat.SERVIZI) TextButton({ send = true }) { Text("📤 Manda a un compagno") }
            TextButton({ ctx.open(mapsPlace(p)) }) { Text("Google Maps") }
            wish?.link?.takeIf { it.startsWith("https://") }?.let { l -> TextButton({ ctx.open(l) }) { Text("Post") } }
            p.website?.takeIf { it.startsWith("http") }?.let { w -> TextButton({ ctx.open(w) }) { Text("Sito") } }
            p.wikidata?.let { w -> TextButton({ ctx.open("https://www.wikidata.org/wiki/Special:GoToLinkedPage/itwiki,enwiki/$w") }) { Text("Wikipedia") } }
        }
    }
}