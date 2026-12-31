package it.viaggio.giappone.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.core.*
import java.time.LocalDate

/** Quante tappe ci sono nelle giornate, quanti desideri aspettano un giorno e quante prenotazioni. */
fun wishCount(vm: AppViewModel): String {
    val booked = vm.wishes.filter { it.fixed }; val had = booked.mapNotNull { it.place?.id }.toSet()
    val stops = vm.outline.values.sumOf { l -> l.count { it.cat != Cat.SERVIZI && !it.id.startsWith("tutto/") && it.id !in had } }; val w = vm.wishes.count { it.kind == WishKind.DESIDERIO }
    fun say(n: Int, one: String, more: String) = if (n == 0) null else if (n == 1) "1 $one" else "$n $more"
    return listOfNotNull(say(stops, "tappa", "tappe"), say(w, "desiderio", "desideri"), say(booked.size, "prenotazione", "prenotazioni")).joinToString(" · ").ifBlank { "Aggiungi prenotazioni e cose da vedere" }
}

/** Tutto il viaggio: prenotazioni fisse e desideri distribuiti vicino a dove si dorme. */
@Composable
fun JourneyScreen(vm: AppViewModel, openSetup: () -> Unit, openDay: () -> Unit, close: () -> Unit) {
    val ctx = LocalContext.current
    var edit by remember { mutableStateOf<Wish?>(null) }
    var place by remember { mutableStateOf<Wish?>(null) }
    var all by remember { mutableStateOf(vm.trip == null) }
    val s = remember(vm.trip, vm.lodgings, vm.wishes, vm.pace, vm.tickets) { vm.spread() }
    val unknown = vm.wishes.filter { it.place == null }
    val today = LocalDate.now(ZONE)
    LaunchedEffect(vm.trip, vm.plan, vm.stops.size, vm.making) { vm.readOutline() }
    LaunchedEffect(vm.lodgings, vm.online) { vm.findTowns() }
    FullPage("Tutti i giorni", wishCount(vm) + if (vm.trip == null) "." else ". Tocca un giorno per aprirlo in Programma.", close, {
        GlassButton({ vm.showAdd = true }, Modifier.weight(1f)) { Text("Aggiungi") }
        Button(close, Modifier.weight(1f)) { Text("Chiudi") }
    }) {
        if (vm.trip == null) item { GlassCard(onClick = openSetup) { Text("🗓️ Metti le date e gli alloggi: così distribuisco tutto sui giorni giusti.", Modifier.padding(14.dp), fontWeight = FontWeight.Medium) } }
        if (vm.trip != null) item { MakeCard(vm) }
        if (vm.company()) item { InviteCard(vm) }
        if (vm.trip != null && (vm.daysAhead() > 0 || vm.wiped)) item { ResetDays(vm) }
        item { AdvanceSummary(vm, java.time.Instant.now()) }
        if (unknown.isNotEmpty()) {
            item { Text("Da riconoscere (${unknown.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            items(unknown, key = { "u" + it.id }) { w ->
                GlassCard {
                    Column(Modifier.padding(start = 14.dp, top = 10.dp, end = 8.dp)) {
                        Text("❔ ${w.name}", fontWeight = FontWeight.SemiBold)
                        if (w.note.isNotBlank()) Text(w.note, maxLines = 4, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        Row {
                            TextButton({ place = w }) { Text("Indica il luogo") }
                            if (w.link.isNotBlank()) TextButton({ ctx.open(w.link) }) { Text(if ("instagram" in w.link) "Apri il post" else "Apri il link") }
                            TextButton({ vm.removeWish(w) }) { Text("Togli") }
                        }
                    }
                }
            }
        }
        s?.days?.filter { it.date >= today || vm.trip!!.end < today }?.let { days ->
            items(days, key = { "d" + it.date }) { d ->
                GlassCard(onClick = { vm.openDay(d); openDay() }) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) { if (isMinimal() && vm.trip != null) { StepMark(java.time.temporal.ChronoUnit.DAYS.between(vm.trip!!.start, d.date).toInt() + 1); Spacer(Modifier.width(10.dp)) }; Text(d.date.format(dayFormat).replaceFirstChar { it.uppercase() }, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, style = if (isMinimal()) MaterialTheme.typography.titleMedium else LocalTextStyle.current); if (vm.planned(d.date)) Text("✓ calcolato", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary) }
                        Whereabouts(vm, d.date, false)
                        vm.whole(d.date)?.let { w -> Text("🔒 Giornata intera: ${w.name}", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.tertiary) }
                        d.fixed.forEach { w -> BookedLine(vm, w, false) }
                        val rides = vm.ridesOf(d.date); rides.forEach { t -> Text(rideLine(t), fontWeight = FontWeight.Medium) }
                        val stops = vm.outline[d.date].orEmpty().filter { p -> p.cat != Cat.SERVIZI && !p.id.startsWith("tutto/") && d.fixed.none { it.place?.id == p.id } }
                        d.wishes.filter { w -> stops.none { it.id == w.place?.id } }.forEach { w -> w.place?.let { StopLine(it, "💛 ${w.name}") } ?: Text("💛 ${w.name}") }
                        val firm = vm.locks[d.date].orEmpty(); stops.forEachIndexed { k, p -> if (k > 0) Split(46.dp); StopLine(p, p.name, p.id in firm) }
                        if (d.fixed.isEmpty() && d.wishes.isEmpty() && rides.isEmpty() && stops.isEmpty()) Text("Giorno libero", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        s?.left?.takeIf { it.isNotEmpty() }?.let { l ->
            item { Text("Senza un giorno (${l.size})", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); Text("Più di ${Spread.NEAR_KM.toInt()} km da dove dormi, chiusi nei giorni possibili o giorni già pieni.", style = MaterialTheme.typography.bodySmall) }
            items(l, key = { "l" + it.id }) { w -> WishRow(w, near(vm, w)) { edit = w } }
        }
        if (vm.wishes.any { it.place != null }) {
            item { TextButton({ all = !all }) { Text(if (all) "Nascondi l'elenco completo" else "Mostra l'elenco completo") } }
            if (all) items(vm.wishes.filter { it.place != null }.sortedWith(compareBy(nullsLast()) { it.date }), key = { "a" + it.id }) { w -> WishRow(w, if (w.fixed) w.date!!.format(dayFormat) + (w.time?.let { " alle $it" } ?: "") else near(vm, w)) { edit = w } }
        }
        item { InfoCard("Per aggiungere altro: \"Salva tra i desideri\" nella scheda di un luogo in Esplora, oppure Condividi da Google Maps.") }
    }
    place?.let { w -> SearchDialog(vm, "Che luogo è?", { vm.placeWish(w, it); place = null }, { place = null }) }
    edit?.let { w -> WishDialog(vm, w, { edit = null; place = w }) { edit = null } }
}

@Composable
private fun StopLine(p: Place, text: String, firm: Boolean = false) = Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    PlaceThumb(p, 36.dp); Spacer(Modifier.width(10.dp)); Text(text, Modifier.weight(1f).padding(vertical = if (isMinimal()) 6.dp else 0.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
    if (firm) Text("🔒", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodySmall)
}

/** Il pulsante che riempie tutto il viaggio, o a che punto è. */
@Composable
internal fun MakeCard(vm: AppViewModel) = GlassCard(onClick = { vm.showMake = true }) {
    val b = vm.making; val times = remember(vm.trip, vm.lodgings, vm.day, vm.plan, vm.planStale, vm.stops.size, vm.making) { vm.untimed() }
    if (b != null) Busy("Preparo il giorno ${b.done + 1} di ${b.total}…")
    else Column(Modifier.padding(14.dp)) {
        Text(if (times) "⏱️ Calcola gli orari di tutti i giorni" else "✨ Crea l'itinerario di tutto il viaggio", fontWeight = FontWeight.SemiBold)
        Text(if (times) "I luoghi restano questi: aggiungo orari e mezzi." else "Luoghi sempre diversi, secondo i vostri gusti e quanti siete.", style = MaterialTheme.typography.bodySmall)
    }
}

private fun near(vm: AppViewModel, w: Wish): String = vm.lodgings.minByOrNull { Geo.km(it.pos, w.place!!.pos) }?.let { "a ${Geo.distanceText(Geo.km(it.pos, w.place!!.pos))} da ${it.name}" } ?: ""

@Composable
private fun WishRow(w: Wish, detail: String, onClick: () -> Unit) = Column {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 4.dp)) {
        Text("${if (w.fixed) w.kind.emoji else w.place?.let { p -> remember(p.id) { p.icon(Land.of(p.pos)) } } ?: "❔"} ${w.name}" + if (w.done) "  ✓ visto" else "", fontWeight = FontWeight.Medium)
        if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Split()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WishDialog(vm: AppViewModel, start: Wish, move: (() -> Unit)?, close: () -> Unit) {
    val ctx = LocalContext.current
    var w by remember { mutableStateOf(start) }
    WriteDialog(
        onDismissRequest = close, title = { Text(if (w.fixed) "Prenotazione" else "Da vedere") }, containerColor = sheet(), shape = PanelShape,
        confirmButton = { TextButton({ vm.saveWish(w.copy(name = w.name.trim())); close() }, enabled = w.name.isNotBlank()) { Text("Salva") } },
        dismissButton = { Row { if (vm.wishes.any { it.id == start.id }) TextButton({ vm.removeWish(start); close() }) { Text("Elimina") }; TextButton(close) { Text("Annulla") } } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(w.name, { w = w.copy(name = it) }, Modifier.fillMaxWidth(), label = { Text("Nome") }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassButton({ ctx.pickDate(w.date ?: vm.trip?.start ?: LocalDate.now(ZONE), null) { d -> w = w.copy(date = d, kind = if (w.kind == WishKind.DESIDERIO) WishKind.PRENOTAZIONE else w.kind) } }) { Text(w.date?.format(dayFormat) ?: "Fissa un giorno") }
                    if (w.fixed) GlassButton({ ctx.pickTime(w.time ?: java.time.LocalTime.NOON) { w = w.copy(time = it) } }) { Text(w.time?.let { "Alle $it" } ?: "Ora") }
                }
                if (w.kind == WishKind.PRENOTAZIONE) TextButton({ w = w.copy(kind = WishKind.DESIDERIO, date = null, time = null) }) { Text("Togli il giorno: scegli tu quando") }
                // Un parco a tema lo riconosce da sola; per tutto il resto, come una gita organizzata, lo dice l'utente.
                if (w.kind == WishKind.PRENOTAZIONE && w.date != null) { val on = Whole.of(w); Row(Modifier.fillMaxWidth().clickable { w = w.copy(minutes = if (on) Whole.SHORT else Whole.ALL) }, verticalAlignment = Alignment.CenterVertically) { Checkbox(on, null, Modifier.padding(end = 10.dp, top = 6.dp, bottom = 6.dp)); Text("Occupa tutta la giornata") } }
                OutlinedTextField(w.note, { w = w.copy(note = it) }, Modifier.fillMaxWidth(), label = { Text(if (w.fixed) "Note e codice" else "Note") }, maxLines = 5)
                if (!w.fixed) Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(w.done, { w = w.copy(done = it) }); Text("Già visto") }
                FlowRow {
                    if (move != null) TextButton(move) { Text("Cambia luogo") }
                    w.place?.let { p -> TextButton({ ctx.open(mapsPlace(p)) }) { Text("Maps") } }
                    if (w.link.isNotBlank()) TextButton({ ctx.open(w.link) }) { Text(if ("instagram" in w.link) "Apri il post" else "Apri il link") }
                }
            }
        },
    )
}

/** Una prenotazione del giorno. Se è di un biglietto ne ha il simbolo, e con [open] un tocco lo mostra. */
@Composable
internal fun BookedLine(vm: AppViewModel, w: Wish, open: Boolean) {
    val t = vm.ticketOf(w)
    Text("${t?.kind?.takeIf { it == TicketKind.EVENTO }?.emoji ?: w.kind.emoji} ${w.time?.let { "$it " } ?: ""}${w.name}", if (open && t != null) Modifier.fillMaxWidth().clickable { vm.shownTicket = t.id } else Modifier, fontWeight = FontWeight.Medium)
}
/** Treni, teatri e ingressi stanno nel loro giorno accanto alle altre prenotazioni; i voli ci sono già. */
internal fun rideLine(t: Ticket) = "${t.kind.emoji} ${t.time?.let { "$it " } ?: ""}${t.title}"
