package it.viaggio.giappone.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.Spot
import it.viaggio.giappone.core.*
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Il programma di un giorno alla volta: in alto si sceglie il giorno, sotto ci sono le tappe in ordine. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayScreen(vm: AppViewModel, openSettings: () -> Unit, goExplore: () -> Unit, goReturn: () -> Unit, openTrip: () -> Unit, route: (Spot) -> Unit) {
    var detail by remember { mutableStateOf<Place?>(null) }
    var showMap by remember { mutableStateOf(false) }
    var eat by remember { mutableStateOf<Eat?>(null) }; var swap by remember { mutableStateOf<Place?>(null) }; val whole = remember(vm.day, vm.wishes, vm.tickets) { vm.whole(vm.day) }
    val plan = vm.plan; val trip = vm.trip; val list = rememberLazyListState(); val gap = if (isMinimal()) RailGap else 8.dp
    val today = remember(trip, vm.lodgings, vm.wishes, vm.pace, vm.day, vm.tickets) { vm.spread()?.days?.firstOrNull { it.date == vm.day } }
    val ready = today != null && (today.fixed + today.wishes).any { it.place != null }
    val map: (@Composable (Modifier) -> Unit)? = if (plan == null) null else { m ->
        val pins = remember(plan) { plan.visits.mapIndexed { i, v -> Pin(v.place.id, v.place.pos, v.place.cat.color, i + 1) } }
        val tracks = remember(plan) { plan.items.filterIsInstance<DayItem.Travel>().flatMap { it.trip.legs }.map { Track(it.path(), it.isWalk) } }
        MapPanel(m, null, pins, tracks, fitKey = plan, fitAll = true, onPin = { id -> detail = plan.visits.firstOrNull { it.place.id == id }?.place })
    }
    Adaptive(map) { two -> Column(Modifier.fillMaxSize()) {
        LaunchedEffect(vm.day, vm.lodgings.size, vm.wishes.size) { vm.dayWeather() }
        LaunchedEffect(vm.day, vm.plan, vm.stops.size, vm.making) { vm.readOutline() }
        LaunchedEffect(vm.lodgings, vm.online) { vm.findTowns() }
        // L'avviso sta in cima: chi ha toccato una tappa più in basso, o guarda la mappa, altrimenti non capirebbe perché non è cambiato niente.
        LaunchedEffect(vm.planning, vm.planError) { if (!vm.planning && vm.planError != null) { showMap = false; if (list.firstVisibleItemIndex > 0) list.animateScrollToItem(0) } }
        val empty = remember(trip, vm.lodgings, vm.day, vm.plan, vm.planStale, vm.stops.size, vm.making) { vm.untimed() || vm.daysLeft().any { !vm.filled(it) } }
        Header("Programma", listOfNotNull(trip?.takeIf { vm.day in it.start..it.end }?.let { "Giorno ${ChronoUnit.DAYS.between(it.start, vm.day) + 1} di ${it.days}" }, vm.dayPlace.takeIf { trip == null || vm.active.town == null && vm.bedOf(vm.day) == null && vm.bedOf(vm.day.minusDays(1)) == null }, vm.dayForecast?.text).joinToString("  ").ifBlank { "Le tappe di un giorno, con orari e mezzi" }) {
            if (plan != null && !two) TextButton({ showMap = !showMap }) { Text(if (showMap) "Elenco" else "Mappa") }
            IconButton(openSettings) { Icon(Icons.Default.Settings, "Impostazioni") }
        }
        DayStrip(vm)
        Whereabouts(vm, vm.day, true, openTrip)
        if (map == null || !showMap || two) Edge(list.canScrollBackward)
        if (map != null && showMap && !two) {
            map(Modifier.fillMaxWidth().weight(1f).padding(12.dp).clip(PanelShape))
        } else LazyColumn(Modifier.weight(1f), list, contentPadding = PaddingValues(12.dp, 6.dp, 12.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(gap)) {
            item { Hours(vm) }
            whole?.let { w -> item { WholeCard(vm, w) } }
            if (vm.making != null || trip != null && vm.beds.isNotEmpty() && empty) item { MakeCard(vm) }
            vm.planError?.let { e -> item { ErrorCard(e) } }
            if (vm.planStale && !vm.planning) item { ErrorCard("Qualcosa è cambiato: premi \"Calcola gli orari\" per aggiornarli.") }
            when {
                plan != null -> {
                    val gone = vm.pastIds()
                    items(plan.items) { i ->
                        val since = when (val b = plan.items.getOrNull(plan.items.indexOf(i) - 1)) { is DayItem.Visit -> b.end; is DayItem.Meal -> b.end; else -> null }
                        val until = when (i) { is DayItem.Travel -> i.trip.start; is DayItem.Meal -> i.start; else -> null }
                        val landed = (plan.items.getOrNull(plan.items.indexOf(i) - 1) as? DayItem.Visit)?.place?.flight == true
                        val free = since != null && until != null && minutesBetween(since, until) >= 20
                        if (i is DayItem.Visit) VisitCard(vm, i, plan.visits.indexOf(i) + 1, i.place.id in gone, { swap = i.place }) { detail = i.place }
                        else Rail(plan.items.getOrNull(plan.items.indexOf(i) + 1).let { it is DayItem.Visit }) {
                        if (free) Text(if (landed) "🛬 Atterri alle ${since.hm(plan.zone)}: hai fino alle ${until.hm(plan.zone)} per uscire e ritirare la valigia" else "☕ Tempo libero dalle ${since.hm(plan.zone)} alle ${until.hm(plan.zone)} vicino a ${if (i is DayItem.Travel) i.from else (i as DayItem.Meal).near}", Modifier.padding(start = if (isMinimal()) 10.dp else 0.dp, top = 6.dp, bottom = if (i is DayItem.Meal) 6.dp + gap else 6.dp), fontWeight = FontWeight.Medium)
                        when (i) {
                            is DayItem.Travel -> TravelRow(vm, i)
                            is DayItem.Meal -> GlassCard(onClick = { eat = Eat(i.pos, i.near, i.start.local(plan.zone).toLocalTime(), plan.items.take(plan.items.indexOf(i)).filterIsInstance<DayItem.Visit>().lastOrNull()?.place?.id, true) }, soft = true) { Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Text("🍽️ ${i.start.hm(plan.zone)}–${i.end.hm(plan.zone)}  Pausa pranzo vicino a ${i.near}", fontWeight = FontWeight.Medium)
                                Text("Tocca per scegliere un ristorante o un bar", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } }
                            is DayItem.Visit -> {}
                        }
                        }
                    }
                    plan.visits.lastOrNull()?.takeIf { v -> v.place.cat != Cat.SERVIZI && !v.place.cat.food && whole == null }?.let { v -> item {
                        val t = v.end.local(plan.zone).toLocalTime().let { if (it < java.time.LocalTime.of(19, 0)) java.time.LocalTime.of(19, 0) else it.withMinute(it.minute / 15 * 15) }
                        GlassCard(onClick = { eat = Eat(v.place.pos, v.place.name, t, v.place.id, true) }, soft = true) { Text("🍸 Dove cenare o bere qualcosa vicino a ${v.place.name}", Modifier.padding(14.dp), fontWeight = FontWeight.Medium) }
                    } }
                    // La sera del volo non si torna in hotel.
                    if (plan.visits.isNotEmpty() && vm.wishes.none { it.kind == WishKind.PARTENZA && it.date == vm.day }) item {
                        GlassCard(onClick = { if (vm.hotel == null) openTrip() else { vm.returnFromPlan(); goReturn() } }, soft = true) {
                            Text(if (vm.hotel == null) "🌙 Aggiungi dove dormi per calcolare il rientro" else "🌙 Fino a che ora posso restare? Ultimo mezzo per ${vm.hotel?.name}", Modifier.padding(14.dp), fontWeight = FontWeight.Medium)
                        }
                    }
                    items(plan.notes) { Text("ℹ️ $it", style = MaterialTheme.typography.bodySmall) }
                    if (plan.skipped.isNotEmpty()) item { Text("Non ci stava: ${plan.skipped.joinToString()}", style = MaterialTheme.typography.bodySmall) }
                    if (whole == null && vm.loose() == null && plan.visits.count { it.place.id !in gone && !vm.booked(it.place) } > 1) item { Text("Una tappa non piace a tutti? Tocca \"Cambia\" su quella. Oppure blocca quelle che vanno bene, e con il pulsante qui sotto cambio solo le altre.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    item { TextButton({ vm.emptyDay() }) { Text("Svuota questo giorno") } }
                }
                vm.stops.isNotEmpty() -> {
                    item { Text("Tappe scelte", style = MaterialTheme.typography.titleMedium) }
                    items(vm.stops.toList(), key = { it.id }) { p ->
                        Row(verticalAlignment = Alignment.CenterVertically) { PlaceThumb(p, 40.dp); Spacer(Modifier.width(10.dp)); Text(p.name, Modifier.weight(1f)); if (!vm.booked(p)) LockButton(vm, p, !vm.planning); TextButton({ vm.toggleStop(p) }) { Text("Togli") } }
                        Split()
                    }
                }
                !vm.planning -> {
                    val d = today
                    vm.ridesOf(vm.day).takeIf { it.isNotEmpty() }?.let { l -> item { GlassCard { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { l.forEach { t -> Text(rideLine(t), Modifier.fillMaxWidth().clickable { vm.shownTicket = t.id }, fontWeight = FontWeight.Medium) } } } } }
                    if (d != null && (d.fixed.isNotEmpty() || d.wishes.isNotEmpty())) item {
                        GlassCard { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            d.fixed.forEach { w -> BookedLine(vm, w, true) }
                            d.wishes.forEach { w -> Text("💛 ${w.name}") }
                            
                        } }
                    }
                    else vm.wishes.filter { it.fixed && it.date == vm.day }.takeIf { it.isNotEmpty() }?.let { l -> item { GlassCard { Column(Modifier.padding(14.dp)) { l.forEach { w -> BookedLine(vm, w, true) } } } } }
                    item {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val near = (vm.hotel?.name ?: vm.dayPlace)?.let { "a $it" } ?: if (vm.here.mine) "a te" else if (vm.here.name == Spot.PICKED) "al punto che hai scelto" else "a ${vm.here.name}"
                            Text(if (whole != null) "Premi \"Proponi un programma\" per vedere come andare e tornare." else if (ready) "Calcolo io l'ordine, gli orari e i mezzi per andarci." else "Questo giorno è vuoto. Lo riempio io con le tappe migliori intorno $near, oppure scegli tu i luoghi sulla mappa.")
                            GlassButton(goExplore) { Text(if (ready) "Aggiungi altri luoghi" else "Scelgo io sulla mappa") }
                        }
                    }
                }
            }
        }
        if (map == null || !showMap || two) Edge(list.canScrollForward)
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = LocalBarSpace.current + 4.dp).spot("proponi"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val on = !vm.planning && vm.making == null
            // Con qualche tappa bloccata il pulsante cambia soltanto le altre.
            val n = if (whole == null) vm.loose() else null; val again = when (n) { null -> if (plan != null) "Proponi altro" else "Proponi tu"; 0 -> "Aggiungi altre tappe"; 1 -> "Cambia l'altra tappa"; else -> "Cambia le altre $n" }
            when {
                // Il lavoro in corso si vede dove si è toccato, a qualunque punto della pagina.
                vm.planning -> Box(Modifier.weight(1f)) { Busy("Calcolo i tragitti con gli orari reali…") }
                // Gli orari già calcolati si rifanno solo se qualcosa è cambiato, o oggi per ripartire da adesso.
                plan != null && !vm.planStale && vm.day != java.time.LocalDate.now(ZONE) -> GlassButton({ vm.proposeDay() }, Modifier.weight(1f), enabled = on) { Text(if (whole != null) "Ricalcola i mezzi" else if (n == null) "Proponi un altro programma" else again) }
                vm.stops.isNotEmpty() -> { Button({ vm.computeDay(reorder = true) }, Modifier.weight(1f), enabled = on) { Text(if (plan != null && !vm.planStale) "Ricalcola ora" else "Calcola gli orari") }; GlassButton({ vm.proposeDay() }, Modifier.weight(1f), enabled = on) { Text(again) } }
                ready -> { Button({ vm.openDay(today!!) }, Modifier.weight(1f), enabled = on) { Text("Calcola gli orari") }; GlassButton({ vm.proposeDay() }, Modifier.weight(1f), enabled = on) { Text("Proponi tu") } }
                else -> Button({ vm.proposeDay() }, Modifier.weight(1f), enabled = on) { Text("Proponi un programma") }
            }
        }
    } }
    eat?.let { e -> FoodSheet(vm, e.at, e.near, vm.day, e.time, { detail = it }, if (e.add && !vm.planning) { p -> vm.eatAt(p, e.after) } else null) { eat = null } }
    swap?.let { p ->
        // Al posto di un ristorante si cerca un altro locale, non un museo. Al posto di un museo si può anche voler mangiare.
        var eating by remember(p.id) { mutableStateOf(p.cat.food) }
        if (eating) FoodSheet(vm, p.pos, p.name, vm.day, plan?.visits?.firstOrNull { it.place.id == p.id }?.start?.local(plan.zone)?.toLocalTime() ?: java.time.LocalTime.NOON, { detail = it }, { vm.swap(p, it) }, p) { swap = null }
        else SwapSheet(vm, p, { detail = it }, { swap = null; goExplore() }, { eating = true }) { swap = null }
    }
    detail?.let { p -> WhitePanel({ detail = null }) { PlaceDetail(vm, p) { detail = null; route(Spot(p.name, p.pos)) } } }
}

/** Da dove e a che ora cercare un locale, e dopo quale tappa metterlo. */
private class Eat(val at: LatLon, val near: String, val time: java.time.LocalTime, val after: String?, val add: Boolean)

private val shortDay: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d", Locale.ITALIAN)

/** I giorni del viaggio in fila: un tocco cambia giorno. Senza date del viaggio resta il calendario. */
@Composable
private fun DayStrip(vm: AppViewModel) {
    val ctx = LocalContext.current; val trip = vm.trip; val row = rememberLazyListState()
    val days = remember(trip) { trip?.let { t -> (0 until t.days).map { t.start.plusDays(it.toLong()) } }.orEmpty() }
    val at = days.indexOf(vm.day)
    LaunchedEffect(at, days.size) { if (at >= 0) row.animateScrollToItem(maxOf(at - 1, 0)) }
    LazyRow(Modifier.spot("giorni"), state = row, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (at < 0) item("scelto") { GlassChip(true, { ctx.pickDate(vm.day) { vm.chooseDay(it) } }) { Text("📅 ${vm.day.format(dayFormat)}") } }
        items(days, key = { it.toString() }) { d -> GlassChip(d == vm.day, { vm.chooseDay(d) }) { Text(d.format(shortDay) + if (vm.planned(d)) " ✓" else "") } }
        if (at >= 0) item("altro") { GlassAction({ ctx.pickDate(vm.day) { vm.chooseDay(it) } }, { Text("📅 Altra data") }) }
    }
}

/** Orari e ritmo in una riga: si aprono solo per cambiarli. */
@Composable
private fun Hours(vm: AppViewModel) {
    val ctx = LocalContext.current; var open by rememberSaveable { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
        Text("⏱ Dalle ${vm.dayStart} alle ${vm.dayEnd}, ${vm.pace.label.lowercase()}  ${if (open) "▴" else "▾"}", Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Cambia orari e ritmo") { open = !open }.padding(horizontal = 6.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton({ vm.showJourney = true }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(if (vm.trip == null) "Tutto il viaggio" else "Tutti i giorni") }
        }
        if (open) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassAction({ ctx.pickTime(vm.dayStart) { vm.chooseHours(it, vm.dayEnd) } }, { Text("Dalle ${vm.dayStart}") })
            GlassAction({ ctx.pickTime(vm.dayEnd) { vm.chooseHours(vm.dayStart, it) } }, { Text("Alle ${vm.dayEnd}") })
            Pace.entries.forEach { p -> GlassChip(vm.pace == p, { vm.choosePace(p) }, { Text(p.label) }) }
        }
    }
}

@Composable
private fun TravelRow(vm: AppViewModel, t: DayItem.Travel) {
    val ctx = LocalContext.current
    var open by remember(t) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClickLabel = if (open) "Chiudi il tragitto" else "Apri il tragitto") { open = !open }.padding(start = if (isMinimal()) 10.dp else 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${t.trip.startText}  ${rideText(t.trip)}", style = MaterialTheme.typography.bodyMedium)
                Text("${durationText(t.trip.minutes)} fino a ${t.to}" + if (t.trip.estimated) " (stima)" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(if (open) "▴" else "▾", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open) {
            if (t.trip.rides.any { !it.isEstimate }) Box(Modifier.padding(top = 8.dp)) { TripDetail(vm, t.trip) }
            TextButton({ ctx.open(mapsTransit(t.fromPos, t.toPos)) }) { Text("Apri in Google Maps") }
        }
    }
}

/** Il lucchetto di una tappa: quelle bloccate restano quando si fanno cambiare le altre. */
@Composable
private fun LockButton(vm: AppViewModel, p: Place, on: Boolean) { val firm = p.id in vm.kept; TextButton({ vm.toggleLock(p) }, enabled = on, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(if (firm) "🔒 Bloccata" else "🔓 Blocca", fontWeight = if (firm) FontWeight.Bold else null) } }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VisitCard(vm: AppViewModel, v: DayItem.Visit, n: Int, gone: Boolean, onSwap: () -> Unit, onOpen: () -> Unit) = GlassCard(onClick = onOpen) {
    var edit by rememberSaveable(v.place.id) { mutableStateOf(false) }; val minimal = isMinimal()
    Column(Modifier.padding(start = 12.dp, top = if (minimal) 2.dp else 10.dp, end = 4.dp, bottom = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (minimal) { StepMark(n); Spacer(Modifier.width(10.dp)) }
            val z = vm.plan?.zone ?: ZONE; Text("${v.start.hm(z)}–${v.end.hm(z)}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge.let { if (minimal) it.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold) else it }, color = MaterialTheme.colorScheme.secondary)
            TextButton({ edit = !edit }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(if (edit) "Fatto" else "Modifica") }
        }
        if (minimal) HorizontalDivider(Modifier.padding(end = 8.dp, bottom = 10.dp))
        Row(Modifier.padding(end = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PlaceThumb(v.place, 64.dp)
        Column(Modifier.weight(1f)) {
        Text(if (minimal) v.place.name else "$n. ${v.place.name}", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
        vm.wishOf(v.place)?.let { w -> if (w.fixed) Text("${if (v.place.flight) "✈️" else w.kind.emoji} " + (if (w.kind == WishKind.PARTENZA || v.place.flight) w.note else "Prenotato" + (w.time?.let { " alle $it" } ?: "")), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary) else Text("💛 Tra i tuoi desideri", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary) }
        v.place.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        } }
        vm.alsoOn(v.place)?.let { d -> Text("🔁 Ci vai anche ${d.format(dayFormat)}: toglilo da uno dei due giorni.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        v.warnings.forEach { Text("⚠️ $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        if (!edit) vm.wishOf(v.place)?.let(vm::ticketOf)?.let { t -> TextButton({ vm.shownTicket = t.id }, contentPadding = PaddingValues(end = 12.dp)) { Text("${t.kind.emoji} Mostra il biglietto") } }
        val on = !vm.planning && vm.making == null; val now = java.time.LocalDate.now(ZONE); val mine = !gone && vm.day >= now && !vm.booked(v.place)
        if (!edit && !mine && vm.day > now) Spacer(Modifier.height(8.dp))
        else if (!edit) FlowRow {
            if (mine) { LockButton(vm, v.place, on); TextButton(onSwap, enabled = on, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("🔄 Cambia") } }
            // Solo dal giorno della visita: prima non c'è nulla da segnare.
            if (vm.day <= now) TextButton({ vm.toggleSeen(v.place) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(if (vm.seenOf(v.place) != null) "✓ Visto" else "Segna come visto") }
            if (gone) TextButton({ vm.stillToDo(v.place) }, enabled = on, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Devo ancora andarci") }
        }
        else Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ vm.changeMinutes(v.place, -15) }, enabled = on, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("−15 min") }
            TextButton({ vm.changeMinutes(v.place, 15) }, enabled = on, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("+15 min") }
            Spacer(Modifier.weight(1f))
            IconButton({ vm.move(v.place, -1) }, enabled = on && n > 1) { Icon(Icons.Default.KeyboardArrowUp, "Anticipa") }
            IconButton({ vm.move(v.place, 1) }, enabled = on && n < vm.stops.size) { Icon(Icons.Default.KeyboardArrowDown, "Posticipa") }
            TextButton({ vm.removeAndRecompute(v.place) }, enabled = on, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Togli") }
        }
    }
}
