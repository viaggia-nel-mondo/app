package it.viaggio.giappone.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.core.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private fun nights(n: Int) = if (n == 1) "1 notte" else "$n notti"
private fun hotels(n: Int) = if (n == 1) "1 alloggio" else "$n alloggi"

private fun booked(vm: AppViewModel): String {
    val n = vm.rooms.size; val ok = vm.rooms.count { it.booked }
    return hotels(n) + if (n == 0) "" else if (ok == n) (if (n == 1) ", prenotato" else ", tutti prenotati") else ", ${n - ok} da prenotare"
}

@Composable
fun LodgingCard(l: Lodging, badge: String?, onClick: () -> Unit) = GlassCard(onClick = onClick) {
    Column(Modifier.padding(12.dp)) {
        Text("🏨 ${l.name}", fontWeight = FontWeight.SemiBold)
        Text(if (l.dated) "${l.checkIn!!.format(dayFormat)} → ${l.checkOut!!.format(dayFormat)} · ${nights(ChronoUnit.DAYS.between(l.checkIn, l.checkOut).toInt())}" else "Senza date: vale per le notti non coperte da altri", style = MaterialTheme.typography.bodySmall)
        Text((if (l.booked) "✓ Prenotato" else "⏳ Da prenotare") + (if (l.booking.isNotBlank()) " · ${l.booking}" else ""), style = MaterialTheme.typography.bodySmall, maxLines = 2, color = if (l.booked) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error)
        badge?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary) }
    }
}

/** Date e alloggi di un viaggio, tutti in una pagina: per uno nuovo le domande le fa il pilota. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TripSetup(vm: AppViewModel, close: () -> Unit) {
    val ctx = LocalContext.current; val restore = rememberBackupReader(vm)
    var start by remember(vm.active.id) { mutableStateOf(vm.trip?.start) }
    var end by remember(vm.active.id) { mutableStateOf(vm.trip?.end) }
    var naming by remember { mutableStateOf(false) }
    var gap by remember { mutableStateOf<Pair<LocalDate, LocalDate>?>(null) }
    var adding by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<Lodging?>(null) }
    fun dates(s: LocalDate?, e: LocalDate?) { start = s; end = e; if (s != null && e != null && e > s) vm.saveTrip(Trip(s, e)) else vm.saveTrip(null) }
    LaunchedEffect(vm.trip) { vm.trip?.let { start = it.start; end = it.end } }
    val today = LocalDate.now(ZONE)
    BackHandler(onBack = close)
    Box(Modifier.fillMaxSize()) {
        Surface(Modifier.fillMaxSize()) {
            Aurora()
            Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 720.dp).fillMaxHeight().safeDrawingPadding()) {
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item {
                            Text("Date e alloggi", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                            Text("Con le date e gli alloggi l'app sa da dove parti ogni mattina e quando devi rientrare la sera.")
                        }
                        item { TripChooser(vm) { naming = true } }
                        item {
                            GlassCard {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("1. Quanto dura?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        GlassButton({ ctx.pickDate(start ?: today, null) { d -> dates(d, end?.takeIf { it > d }) } }) { Text(start?.let { "Arrivo ${it.format(dayFormat)}" } ?: "Giorno di arrivo") }
                                        GlassButton({ ctx.pickDate(end ?: (start ?: today).plusDays(14), start?.plusDays(1)) { dates(start, it) } }, enabled = start != null) { Text(end?.let { "Partenza ${it.format(dayFormat)}" } ?: "Giorno di partenza") }
                                    }
                                    vm.trip?.let { Text("${it.days} giorni, ${nights(it.nights)}", color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.Medium) }
                                }
                            }
                        }
                        item {
                            Text("2. Dove dormi?", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            if (vm.rooms.isEmpty()) Text("Aggiungi gli alloggi già prenotati: dove, da quando a quando e le note della prenotazione.", style = MaterialTheme.typography.bodyMedium)
                            else Text("${booked(vm)}", style = MaterialTheme.typography.bodyMedium)
                        }
                        items(vm.rooms, key = { it.id }) { l -> LodgingCard(l, null) { edit = l } }
                        // In un giro ricevuto si sa già in quale città si dorme: resta da scegliere l'hotel.
                        val open = vm.lodgings.filter { it.guess && it.dated }; val missing = vm.trip?.missing(vm.lodgings).orEmpty()
                        items(open, key = { it.id }) { l -> GlassCard(onClick = { gap = l.checkIn!! to l.checkOut!!; adding = true }) { Column(Modifier.padding(12.dp)) {
                            Text("🏨 ${l.name}", fontWeight = FontWeight.SemiBold)
                            Text("${l.checkIn!!.format(dayFormat)} → ${l.checkOut!!.format(dayFormat)} · ${nights(ChronoUnit.DAYS.between(l.checkIn, l.checkOut).toInt())}. Tocca per cercarlo.", style = MaterialTheme.typography.bodySmall)
                        } } }
                        if (vm.lodgings.isNotEmpty()) items(missing) { g ->
                            Surface(onClick = { gap = g; adding = true }, color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .82f), shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                                Text("⚠️ Manca un alloggio dal ${g.first.format(dayFormat)} al ${g.second.format(dayFormat)} (${nights(ChronoUnit.DAYS.between(g.first, g.second).toInt())}). Tocca per aggiungerlo.", Modifier.padding(12.dp))
                            }
                        }
                        if (vm.trip != null && vm.lodgings.isNotEmpty() && open.isEmpty() && missing.isEmpty()) item { InfoCard("✓ Tutte le notti hanno un alloggio.") }
                        item { GlassButton({ gap = null; adding = true }, Modifier.fillMaxWidth()) { Text("+ Aggiungi un alloggio") } }
                        if (vm.trip != null && vm.beds.isNotEmpty()) item { MakeCard(vm) }
                        item { Button({ vm.showAdd = true }, Modifier.fillMaxWidth()) { Text("🖼️ Carica gli screenshot delle prenotazioni") } }
                        item { Text("Hotel, voli, treni e ingressi tutti insieme" + if (vm.tickets.isEmpty()) "." else ". Biglietti salvati: ${vm.tickets.size}.", style = MaterialTheme.typography.bodySmall) }
                        if (vm.trip == null && vm.lodgings.isEmpty()) item { GlassButton(restore, Modifier.fillMaxWidth()) { Text("📂 Ripristina una copia") } }
                        item { Text((if (vm.cloudUser == null) "Date, alloggi e note restano solo su questo telefono." else "Date, alloggi e note stanno sui tuoi dispositivi e, cifrati, nel tuo account Google.") + " Per trovare gli hotel l'app invia ai servizi di mappe il nome cercato e la posizione.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(close, Modifier.weight(1f)) { Text("Fatto") }
                    }
                }
            }
        }
        if (adding) SearchDialog(vm, "Dove dormi?", { s -> adding = false; edit = vm.draftLodging(s, gap) }, { adding = false }, listOf(vm.here), hotels = true)
        edit?.let { l -> LodgingDialog(vm, l) { edit = null } }
        if (naming) TripDialog(vm, vm.active) { naming = false }
    }
}

/** Il viaggio aperto e gli altri: ognuno ha le sue date, i suoi alloggi e i suoi biglietti. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TripChooser(vm: AppViewModel, rename: () -> Unit) = GlassCard {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text((vm.active.dest.takeIf { it.isNotBlank() }?.let { Land.flag(it) } ?: "🧳") + " " + vm.boxTitle(), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            TextButton(rename) { Text("Modifica") }
        }
        if (vm.active.dest.isBlank()) Text("Indica dove vai: aiuta a trovare hotel, luoghi e voli giusti.", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            vm.openBoxes.filter { it.id != vm.active.id }.forEach { b -> GlassAction({ vm.openBox(b) }, { Text("Apri ${vm.boxTitle(b)}" + (vm.boxDates(b)?.let { ", ${it.start.format(dayFormat)}" } ?: "")) }) }
            GlassAction({ vm.newTrip() }, { Text("+ Nuovo viaggio") })
            if (vm.canShare && !vm.bare(vm.active)) GlassAction({ vm.shownShare = vm.active }, { Text("👥 " + (vm.shareOf(vm.active)?.let(::state) ?: "Invita chi viene con te")) })
        }
    }
}

/** I viaggi nelle Impostazioni: si aprono, si cambiano, si aggiungono e si eliminano da qui. Sotto, quelli conclusi. */
@Composable
fun ColumnScope.TripsList(vm: AppViewModel, openTrip: () -> Unit) {
    var edit by remember { mutableStateOf<Box?>(null) }; var gone by remember { mutableStateOf<Box?>(null) }
    val today = LocalDate.now(ZONE); val drop = MaterialTheme.colorScheme.error
    // Un viaggio in cui non c'è ancora niente non si mostra: basta il pulsante per aggiungerlo.
    val live = remember(vm.boxes, vm.active, vm.trip, vm.lodgings, vm.tickets) { vm.openBoxes.filterNot(vm::bare).sortedBy { vm.boxDates(it)?.start ?: LocalDate.MAX } }
    if (live.isEmpty()) Text("Nessun viaggio in programma.", Modifier.padding(start = 14.dp, top = 12.dp, end = 14.dp), style = MaterialTheme.typography.bodyMedium)
    live.forEach { b ->
        val here = b.id == vm.active.id; val t = vm.boxDates(b)
        TripRow(vm, b, "Aperto adesso".takeIf { here && live.size > 1 }) {
            if (here) TextButton(openTrip) { Text("Date e alloggi") } else TextButton({ vm.openBox(b) }) { Text("Apri") }
            if (vm.canShare) TextButton({ vm.shownShare = b }) { Text(if (vm.shareOf(b) != null) "In due" else "Invita") }
            if (t != null) TextButton({ vm.shownTour = b }) { Text("Giro") }
            if (t != null && t.end < today) TextButton({ vm.closeBox(b) }) { Text("Chiudi") }
            TextButton({ edit = b }) { Text("Modifica") }
            TextButton({ gone = b }) { Text("Elimina", color = drop) }
        }
    }
    TextButton({ vm.newTrip() }, Modifier.fillMaxWidth().padding(horizontal = 8.dp)) { Text("+ Aggiungi un viaggio") }
    val old = vm.closedBoxes.sortedByDescending { vm.boxDates(it)?.start ?: LocalDate.MIN }
    if (old.isNotEmpty()) {
        HorizontalDivider(Modifier.padding(horizontal = 14.dp))
        Text("Viaggi conclusi", Modifier.padding(start = 14.dp, top = 12.dp, end = 14.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
        old.forEach { b -> TripRow(vm, b, null) {
            TextButton({ vm.shownTour = b }) { Text("Guarda e manda") }
            TextButton({ vm.reopenBox(b) }) { Text("Riapri") }
            TextButton({ gone = b }) { Text("Elimina", color = drop) }
        } }
    }
    edit?.let { b -> TripDialog(vm, b) { edit = null } }
    gone?.let { b -> AlertDialog({ gone = null }, { TextButton({ gone = null; vm.removeBox(b) }) { Text("Elimina", color = drop) } }, dismissButton = { TextButton({ gone = null }) { Text("Annulla") } }, title = { Text("Eliminare ${vm.boxTitle(b)}?") },
        text = { Text("Spariscono date, alloggi, prenotazioni, biglietti e giornate di questo viaggio" + (vm.boxCount(b)?.let { " ($it)" } ?: "") + ". Non si può annullare. Le prenotazioni vere restano valide." + (if (vm.copyUri != null) " Sparisce anche dalla copia automatica." else "") + (if (vm.cloudUser != null) " Sparisce anche dagli altri tuoi dispositivi." else "") + (if (vm.shareOf(b) != null) " Chi viaggia con te tiene il suo." else "")) }, containerColor = sheet(), shape = PanelShape) }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TripRow(vm: AppViewModel, b: Box, mark: String?, buttons: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(b.dest.takeIf { it.isNotBlank() }?.let { Land.flag(it) } ?: "🧳", Modifier.width(wide(34)), fontSize = 20.sp)
            Column(Modifier.weight(1f)) {
                Text(vm.boxTitle(b), fontWeight = FontWeight.Medium)
                Text(listOfNotNull(mark, vm.shareOf(b)?.let { "👥 " + state(it) }, vm.boxDates(b)?.let { "${it.start.format(dayFormat)} → ${it.end.format(dayFormat)}" } ?: "Senza date", vm.boxCount(b)).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        FlowRow(Modifier.padding(start = 22.dp)) { buttons() }
    }
    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
}

/** Paese, città e nome di un viaggio che c'è già. */
@Composable
private fun TripDialog(vm: AppViewModel, b: Box, close: () -> Unit) {
    var name by remember { mutableStateOf(b.name) }; var dest by remember { mutableStateOf(b.dest) }; var town by remember { mutableStateOf(b.town) }; var q by remember { mutableStateOf(b.dest.takeIf { it.isNotBlank() }?.let { Land.name(it) }.orEmpty()) }; var sure by remember { mutableStateOf(false) }
    // Cambiando paese la città di prima non vale più.
    fun land(c: String) { dest = c; if (c.isNotBlank()) town = b.town?.takeIf { Land.of(it.pos).code == c } }
    WriteDialog(
        onDismissRequest = close, title = { Text("Il viaggio") }, containerColor = sheet(), shape = PanelShape,
        confirmButton = { TextButton({ vm.changeBox(b.copy(name = name.trim().take(60), dest = dest, town = town)); close() }) { Text("Salva") } },
        dismissButton = { TextButton(close) { Text("Annulla") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(q, { v -> q = v.take(40); land(countries.firstOrNull { c -> c.second.equals(v.trim(), true) }?.first.orEmpty()) }, Modifier.fillMaxWidth(), label = { Text("Paese principale") }, singleLine = true, leadingIcon = if (dest.isBlank()) null else ({ Text(Land.flag(dest)) }))
                if (dest.isBlank() && q.trim().length >= 2) countries.filter { it.second.contains(q.trim(), true) }.sortedBy { !it.second.startsWith(q.trim(), true) }.take(4).forEach { (c, n) -> TextButton({ land(c); q = n }) { Text("${Land.flag(c)} $n") } }
                town?.let { c -> Row(verticalAlignment = Alignment.CenterVertically) { Text("📍 ${c.name}: da qui partono i giorni senza alloggio.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall); TextButton({ town = null }) { Text("Togli") } } }
                OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Nome (facoltativo)") }, placeholder = { Text("Viaggio di nozze") }, singleLine = true)
                if (!sure) TextButton({ sure = true }) { Text("Elimina questo viaggio", color = MaterialTheme.colorScheme.error) }
                else {
                    Text("Spariscono date, alloggi, prenotazioni, biglietti e giornate di questo viaggio. Non si può annullare." + if (vm.shareOf(b) != null) " Chi viaggia con te tiene il suo." else "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    Button({ vm.removeBox(b); close() }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text("Elimina ${vm.boxTitle(b)}") }
                }
            }
        },
    )
}
