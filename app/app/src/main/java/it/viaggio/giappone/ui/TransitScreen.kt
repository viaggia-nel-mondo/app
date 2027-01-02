package it.viaggio.giappone.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.repeatOnLifecycle
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.Spot
import it.viaggio.giappone.StopIdea
import it.viaggio.giappone.core.*
import java.time.Instant
import java.time.ZonedDateTime

@Composable
fun TransitScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    var pick by remember { mutableStateOf<String?>(null) }
    // Una scheda per strada, giorno per giorno. Vuoto è la prima dell'elenco, nullo è tutto chiuso: aggiornando i ritardi resta aperta quella che si guardava, con la partenza scelta.
    var open by remember(vm.tripRound) { mutableStateOf<String?>("") }; val picked = remember(vm.tripRound) { mutableStateMapOf<String, String>() }
    val from = vm.tFrom ?: vm.here
    val whenAt = vm.tWhen
    val days = remember(vm.trips) { Rides.byDay(vm.trips).map { (d, l) -> d to Rides.ways(l, vm.tArrive).map { w -> "$d ${Rides.way(w[0])}" to w } } }
    fun chosen(k: String, w: List<Itinerary>) = w.firstOrNull { Rides.key(it) == picked[k] } ?: w[0]
    val all = days.flatMap { it.second }; val seen = all.firstOrNull { it.first == open } ?: all.firstOrNull(); val opened = if (open == null) null else seen?.first
    val shown = seen?.let { chosen(it.first, it.second) }; val goalSpot = vm.tTo
    val now = rememberNow(); val today = now.atZone(from.pos.zone).toLocalDate(); val wanted = whenAt?.toLocalDate() ?: today
    // Con la pagina aperta su "Adesso" i ritardi si rileggono da soli, ma non all'infinito: il servizio è gratuito.
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(vm.tripRound, whenAt == null) { if (whenAt == null) owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { repeat(6) { kotlinx.coroutines.delay(300_000); vm.refreshTrip() } } }
    Adaptive(if (shown == null || goalSpot == null) null else { m -> TripMap(m, from.pos, goalSpot.pos, shown) }) { two -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 12.dp + LocalBarSpace.current), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Trasporti", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Row(Modifier.padding(top = 10.dp, bottom = 8.dp).spot("tratta"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    End("Da", from.name, false) { pick = "from" }
                    End("A", vm.tTo?.name, true) { pick = "to" }
                }
                if (vm.tTo != null) Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).clickable(role = Role.Button, onClickLabel = "Inverti partenza e destinazione") { vm.swap() }, Alignment.Center) {
                    Text("⇅", color = MaterialTheme.colorScheme.onPrimary, fontSize = 22.sp)
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val z = whenAt ?: ZonedDateTime.now(ZONE)
                GlassChip(whenAt == null, { vm.chooseWhen(null, false) }, { Text("Adesso") })
                GlassAction({ ctx.pickDate(z.toLocalDate()) { vm.chooseWhen(z.with(it), vm.tArrive) } }, { Text(if (whenAt == null) "📅 Altro giorno" else "📅 ${z.format(dayFormat)}") })
                GlassAction({ ctx.pickTime(z.toLocalTime()) { vm.chooseWhen(z.with(it), vm.tArrive) } }, { Text(if (whenAt == null) "🕘 Altra ora" else "🕘 %02d:%02d".format(java.util.Locale.ROOT, z.hour, z.minute)) })
                if (whenAt != null) GlassChip(vm.tArrive, { vm.chooseWhen(whenAt, !vm.tArrive) }, { Text("Arrivare entro") })
            }
            vm.vias.forEach { v ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("⏸ Sosta a ${v.name}, almeno ${durationText(v.minutes)}", Modifier.weight(1f), fontWeight = FontWeight.Medium)
                    TextButton({ vm.removeVia(v) }) { Text("Togli") }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ vm.searchTrip() }, Modifier.weight(1f), enabled = vm.tTo != null && !vm.tripLoading) { Text("Cerca mezzi") }
                vm.tTo?.let { to -> GlassButton({ ctx.open(mapsTransit(from.pos, to.pos)) }) { Text("Google Maps") } }
            }
        }
        if (vm.tripLoading) item { Busy("Cerco gli orari…") }
        vm.tripError?.let { e -> item { ErrorCard(e) { vm.searchTrip() } } }
        if (!vm.tripLoading && vm.trips.isNotEmpty()) vm.tripAt?.let { at -> item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Orari letti alle ${at.hm(java.time.ZoneId.systemDefault())}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton({ vm.refreshTrip() }, enabled = !vm.tripUpdating) { Text(if (vm.tripUpdating) "Aggiorno…" else "Aggiorna") }
            }
        } }
        if (vm.tripSearched && !vm.tripLoading && vm.trips.isEmpty() && vm.tripError == null) item {
            ErrorCard("Gli orari aperti non coprono questo tragitto (capita con alcuni traghetti e bus locali) o la sosta è troppo lunga. " + if (vm.land.code == "CN") "In Cina prova con Amap o Baidu Maps: Google Maps spesso non si apre." else "Prova con Google Maps.")
        }
        if (!vm.tripLoading) {
            Rides.missing(vm.trips, wanted, today)?.let { item { ErrorCard(it) } }
            Gaps.notice(vm.trips, wanted, today)?.let { item { InfoCard(it) } }
            vm.noBuses?.let { p -> item { InfoCard("🚌 Vicino $p non conosco nessuna fermata di pullman: la compagnia locale non pubblica gli orari per le app come questa. Per quelli tocca Google Maps qui sopra.") } }
            if (vm.trips.any { it.usesShinkansen }) item { ShinkansenNote(vm) }
            // Avviso solo se serve davvero: molta strada a piedi, o un bus stimato, dentro una zona a bus.
            vm.tTo?.let { to -> Zones.touching(from.pos, to.pos)?.takeIf { z ->
                fun long(l: Leg?) = l != null && l.isWalk && l.minutes >= 12
                vm.trips.any { t -> t.legs.any { it.mode == "BUS_EST" } || (from.pos in z && long(t.legs.firstOrNull())) || (to.pos in z && long(t.legs.lastOrNull())) }
            }?.let { z -> item { InfoCard("🚌 ${z.hint} Confronta con Google Maps.") } } }
            days.forEach { (d, list) ->
                item { Text(Rides.title(d, today, list.flatMap { it.second }), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = if (d == wanted) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error) }
                items(list) { (k, w) -> WayCard(vm, w, chosen(k, w), opened == k, !two, now, { open = if (opened == k) null else k }) { picked[k] = Rides.key(it) } }
            }
        }
        val goal = vm.tTo
        if (goal != null && vm.tripSearched && !vm.tripLoading && Geo.km(from.pos, goal.pos) in 0.7..40.0) item { TaxiCard(from, goal, vm.lodgings.firstOrNull { it.pos == goal.pos }, whenAt?.toInstant() ?: Instant.now()) }
        if (vm.ideasLoading) item { Busy("Guardo dove vale la pena scendere…") }
        val ideas = vm.ideas.filter { i -> vm.vias.none { Geo.km(it.pos, i.stop.pos) < 1.0 } }
        if (ideas.isNotEmpty() && !vm.tripLoading) {
            item {
                Text("Fermate da sfruttare lungo il viaggio", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Scegli quanto fermarti e ricalcolo le coincidenze. Massimo due soste.", style = MaterialTheme.typography.bodySmall)
            }
            items(ideas) { IdeaCard(vm, it) }
        }
        if (vm.vias.size < 2 && vm.tTo != null) item { GlassButton({ pick = "via" }) { Text("+ Sosta in un'altra stazione") } }
        item { Text("Orari da Transitous, uscite delle stazioni da OpenStreetMap. Il pallino ● indica una corsa seguita in diretta: ritardo e binario arrivano dalla compagnia. Le altre hanno solo l'orario previsto. Alcune compagnie di pullman non pubblicano gli orari: se ne manca uno, o prima di un treno importante, controlla con Google Maps.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { OpenLinks() }
    } }
    val extra = (listOf(vm.here) + vm.lodgings.map { Spot(it.name, it.pos) }).distinctBy { it.pos }
    when (pick) {
        "from" -> SearchDialog(vm, "Da dove parti?", { vm.setFrom(it); pick = null }, { pick = null }, extra)
        "to" -> SearchDialog(vm, "Dove vuoi andare?", { vm.setTo(it); vm.searchTrip(); pick = null }, { pick = null }, extra)
        "via" -> ViaDialog(vm) { pick = null }
    }
}

/** Una delle due caselle, da dove e per dove: fondo pieno e cornice, perché si veda che si tocca. */
@Composable
private fun End(label: String, value: String?, goal: Boolean, onClick: () -> Unit) {
    val f = LocalFlat.current; val shape = RoundedCornerShape(18.dp); val accent = if (goal) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary; val back = if (f == null) Color.White.copy(alpha = .95f) else if (f.dark) f.pill else f.card
    Row(
        Modifier.fillMaxWidth().clip(shape).background(back).border(if (value == null) 2.dp else 1.5.dp, if (value == null) accent else if (f == null) Indigo.copy(alpha = .5f) else if (f.dots) f.frame else f.edge, shape)
            .clickable(role = Role.Button, onClickLabel = if (goal) "Scegli la destinazione" else "Cambia la partenza", onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Un anello per la partenza, un bersaglio per l'arrivo.
        Canvas(Modifier.size(16.dp)) { if (goal) { drawCircle(accent); drawCircle(back, size.minDimension * .18f) } else drawCircle(accent, size.minDimension * .36f, style = Stroke(size.minDimension * .24f)) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(label, color = accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
            Text(value ?: "Scegli la destinazione", color = if (value == null) accent else MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        }
        Text("▾", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Una strada con le sue partenze: chiusa si vede quanto dura e con quali linee, aperta il tragitto passo per passo. */
@Composable
private fun WayCard(vm: AppViewModel, w: List<Itinerary>, t: Itinerary, open: Boolean, map: Boolean, now: Instant, toggle: () -> Unit, choose: (Itinerary) -> Unit) = GlassCard(onClick = toggle) {
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text((if (t.estimated) "circa " else "") + "${t.startText} → ${t.endText}", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
            Text(durationText(t.minutes), style = MaterialTheme.typography.titleMedium); Text(if (open) "  ▴" else "  ▾", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        RideChain(t)
        val changes = if (t.rides.isEmpty()) null else if (t.transfers == 0) "diretto" else if (t.transfers == 1) "1 cambio" else "${t.transfers} cambi"
        Text(listOfNotNull(Rides.leaves(t, now), changes, "a piedi ${t.walkMinutes} min").joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        val d = vm.direct
        if (vm.vias.isNotEmpty() && d != null) {
            val more = t.minutes - d.minutes
            if (more > 0) Text("${durationText(more)} in più del viaggio diretto, sosta compresa", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        }
        val times = w.sortedBy { it.start }
        if (!open) {
            t.rides.firstOrNull()?.takeIf { !it.isEstimate }?.let { l ->
                Text("Da ${l.from.name}" + if (l.headsign.isBlank()) "" else ", direzione ${l.headsign}", maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                Rides.delay(l)?.let { s -> LiveLine(s + (l.from.track?.let { ", binario $it" } ?: ""), (l.late ?: 0) >= 3) }
            }
            if (times.size > 1) Text("Anche alle ${times.filter { it !== t }.joinToString(" · ") { it.startText }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            if (times.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Parti alle", style = MaterialTheme.typography.bodyMedium); times.forEach { i -> GlassChip(i === t, { choose(i) }, { Text(i.startText) }) }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp)); TripDetail(vm, t, map)
        }
    }
}

@Composable
private fun ShinkansenNote(vm: AppViewModel) = Surface(color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = .7f), shape = MaterialTheme.shapes.large) {
    Column(Modifier.fillMaxWidth().padding(10.dp)) {
        val style = MaterialTheme.typography.bodySmall
        if (vm.vias.isNotEmpty()) Text("🎫 Per scendere a metà strada compra due biglietti separati: uscendo dai tornelli il supplemento Shinkansen di norma si perde. Con il Japan Rail Pass puoi salire e scendere.", style = style)
        if (vm.trips.any { it.usesNozomi }) Text("🎫 Nozomi e Mizuho richiedono un supplemento con il Japan Rail Pass; Hikari, Kodama e Sakura no.", style = style)
        if (vm.vias.isEmpty() && vm.trips.none { it.usesNozomi }) Text("🎫 Lo Shinkansen richiede il supplemento express oltre al biglietto base.", style = style)
    }
}

@Composable
private fun IdeaCard(vm: AppViewModel, i: StopIdea) = GlassCard {
    Column(Modifier.padding(12.dp)) {
        Text(i.stop.name, fontWeight = FontWeight.SemiBold)
        i.curated?.let { Text(it.why, style = MaterialTheme.typography.bodyMedium) }
        if (i.sights.isNotEmpty()) Text("Vicino: " + i.sights.joinToString { it.name }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(60, i.minutes, i.minutes + 60).distinct().sorted().forEach { m -> GlassAction({ vm.addVia(i.stop, m) }, { Text(durationText(m)) }) }
        }
    }
}

@Composable
private fun ViaDialog(vm: AppViewModel, close: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var min by remember { mutableIntStateOf(90) }
    var res by remember { mutableStateOf<List<it.viaggio.giappone.net.Found>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }; var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(vm.online) { if (vm.online && error != null) again++ }
    LaunchedEffect(q, again) {
        res = emptyList(); error = null
        if (q.trim().length < 3) return@LaunchedEffect
        kotlinx.coroutines.delay(600)
        try { res = vm.searchStops(q.trim()); if (res.isEmpty()) error = "Nessuna stazione con questo nome." } catch (e: java.io.IOException) { error = if (vm.online) e.message else "Senza internet non posso cercare. Riprovo da solo appena torna la rete." }
    }
    WriteDialog(close, { TextButton(close) { Text("Chiudi") } }, title = { Text("Aggiungi una sosta") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(60, 90, 120, 180, 240).forEach { m -> GlassChip(min == m, { min = m }, { Text(durationText(m)) }) }
            }
            OutlinedTextField(q, { q = it }, label = { Text("Stazione") }, singleLine = true)
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            res.take(5).forEach { f -> TextButton({ vm.addVia(f, min); close() }) { Text("${f.name} · ${f.detail}", maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        }
    })
}

/** Il tragitto scelto sulla mappa: partenza in blu, arrivo in rosso, ogni linea nel suo colore con la sigla dove si sale. */
@Composable
fun TripMap(m: Modifier, from: LatLon, to: LatLon, t: Itinerary, top: Dp = 0.dp, bottom: Dp = 0.dp) {
    val pins = remember(t, to) {
        t.rides.filter { !it.isEstimate }.mapIndexed { i, l -> Pin("salita$i", l.from.pos, Lines.hex(l), label = Lines.badge(l).let { s -> if (s.length > 14) s.take(13) + "…" else s }) } + Pin("arrivo", to, "#C8372D", selected = true)
    }
    val tracks = remember(t) { t.legs.map { Track(it.path(), it.isWalk, if (it.isWalk || it.isEstimate) "" else Lines.hex(it)) } }
    MapPanel(m, from, pins, tracks, fitKey = Rides.key(t), fitAll = true, top = top, bottom = bottom)
}
