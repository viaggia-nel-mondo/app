package it.viaggio.giappone.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import it.viaggio.giappone.Alerts
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.Spot
import it.viaggio.giappone.core.*
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.delay

/** L'ora che scorre: i conti alla rovescia si aggiornano da soli. */
@Composable
internal fun rememberNow(): Instant {
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = Instant.now() } }
    LifecycleResumeEffect(Unit) { now = Instant.now(); onPauseOrDispose {} }
    return now
}

/** Quello che serve adesso in una pagina sola: prossima tappa, rientro di stasera, cose da prenotare. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TodayScreen(vm: AppViewModel, openSettings: () -> Unit, openDay: () -> Unit, openReturn: () -> Unit, openTrip: () -> Unit, openHelp: () -> Unit, route: (Spot) -> Unit) {
    val now = rememberNow()
    val today = now.local().toLocalDate(); val trip = vm.trip
    val saved = remember(today, vm.active.id, vm.day, vm.plan, vm.planStale, vm.land, vm.stops.size) { vm.savedDay(today) }
    val steps = remember(saved, vm.wishes, vm.tickets, today, vm.land) { Today.steps(today, saved, vm.wishes, ZONE, vm.tickets) }
    val next = Today.next(steps, now); val current = Today.current(steps, now)
    val number = trip?.takeIf { today in it.start..it.end }?.let { "Giorno ${ChronoUnit.DAYS.between(it.start, today) + 1} di ${it.days}" }
    val before = trip != null && today < trip.start
    val goDay = { vm.chooseDay(today); openDay() }
    val tonight = Nights.current(ZonedDateTime.now(ZONE)); val bed = Nights.lodging(vm.rooms, tonight)?.takeIf { (!before || steps.isNotEmpty()) && (trip == null || tonight <= trip.end) }
    // Senza un viaggio in programma la pagina è del pilota: propone il prossimo, o di chiudere quello finito.
    val idle = trip == null || today > trip.end; val ended = remember(vm.boxes, vm.active, trip, vm.lodgings, today, vm.resting) { vm.ended() }
    val other = remember(vm.boxes, vm.active, trip, today) { vm.openBoxes.filter { it.id != vm.active.id && vm.ahead(it) }.minByOrNull { vm.boxDates(it)!!.start } }
    val todo = remember(vm.active, trip, vm.lodgings, vm.tickets, vm.memo, today, vm.making, vm.plan, vm.stops.size) { if (before) Pilot.todo(vm.facts(), today, vm.daysLeft().count { !vm.filled(it) }) else emptyList() }
    val ahead = remember(vm.tickets, today, before) { Journey.ahead(vm.tickets, today, before) }
    LaunchedEffect(now.epochSecond / 300) { vm.follow() }
    LaunchedEffect(bed?.id, bed?.pos, vm.here.pos, vm.online, now.epochSecond / 600) { if (bed != null) vm.tonightReturn() }
    Adaptive { _ -> Column(Modifier.fillMaxSize()) {
        Header("Oggi, ${today.format(dayFormat)}", listOfNotNull(number, vm.forecast?.text?.takeIf { vm.day == today }).joinToString("  ").ifBlank { "${vm.land.flag} ${vm.land.label}" }) {
            IconButton({ vm.showMedals = true }) { Icon(androidx.compose.ui.res.painterResource(it.viaggio.giappone.R.drawable.ic_medal), "Medaglie e posti visti") }
            SunButton(vm); IconButton(openSettings, Modifier.spot("impostazioni")) { Icon(Icons.Default.Settings, "Impostazioni") }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 12.dp + LocalBarSpace.current), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!vm.helpSeen && !idle) item { HelpOffer(openHelp) { vm.seeHelp() } }
            if (current != null) item { Text("📍 Adesso: ${current.title}, fino alle ${current.endText}", Modifier.padding(horizontal = 4.dp), fontWeight = FontWeight.Medium) }
            when {
                next != null -> item { NextCard(vm, next, now, route) }
                before -> { item { Countdown(vm.boxTitle(), trip!!, today, openTrip) }; if (todo.isNotEmpty()) item { TodoCard(vm, todo) } }
                steps.isNotEmpty() -> item { InfoCard("✓ Per oggi hai finito le tappe.") }
            }
            if (idle) {
                if (ended != null) item { EndedCard(vm, ended) }
                if (other != null) item { GlassCard(onClick = { vm.openBox(other) }) { Column(Modifier.padding(14.dp)) {
                    Text("🧳 ${vm.boxTitle(other)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(vm.boxDates(other)!!.let { t -> if (today < t.start) "Si parte il ${t.start.format(dayFormat)}. Tocca per aprirlo." else "È in corso. Tocca per aprirlo." }, style = MaterialTheme.typography.bodySmall)
                } } }
                // Un viaggio lasciato a metà si riprende da qui, anche se ce n'è un altro già in calendario.
                if (ended == null && (other == null || trip == null && vm.facts().started)) item { PilotCard(vm) }
                if (!vm.helpSeen) item { HelpOffer(openHelp) { vm.seeHelp() } }
            }
            item { SeekPill(vm) }
            item { FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((text, open) in listOf<Pair<String, () -> Unit>>("💶 Spese" to { vm.showSpend = true }, "💱 Cambio" to { vm.showRates = true }, "💬 Frasi" to { vm.showWords = true }, "🆘 Emergenze" to { vm.showRescue = true })) GlassAction(open, { Text(text) }, tight = true)
            } }
            if (saved?.stale == true && next != null) item { ErrorCard("Il programma è cambiato: gli orari qui sopra sono quelli di prima. Apri Programma e premi \"Calcola gli orari\".") }
            val later = if (next == null) emptyList() else steps.dropWhile { it !== next }.drop(1)
            if (later.isNotEmpty()) item {
                GlassCard(onClick = goDay) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Poi", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                        later.take(4).forEach { s -> Text("${s.startText}  ${mark(s, vm.land)} ${s.title}" + (s.leaveText?.let { " · parti alle $it" } ?: ""), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        if (later.size > 4) Text(if (later.size == 5) "e un'altra" else "e altre ${later.size - 4}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            val loose = vm.wishes.filter { it.fixed && it.date == today && it.time == null && steps.none { s -> s.place?.id == it.place?.id } }
            if (loose.isNotEmpty()) item { GlassCard { Column(Modifier.padding(14.dp)) { loose.forEach { Text("${it.kind.emoji} ${it.name}: oggi, senza orario", fontWeight = FontWeight.Medium) } } } }
            // I biglietti hanno la loro pagina: qui solo ciò che sta per servire e, prima di partire, l'andata e il ritorno.
            ahead.cards.forEach { e -> item("biglietto" + e.legs[0].id) { AheadCard(vm, e.legs, now, today) } }
            if (ahead.more > 0) item { TextButton({ vm.showTickets = true }) { Text(if (ahead.more == 1) "C'è un altro volo durante il viaggio" else "Ci sono altri ${ahead.more} voli durante il viaggio") } }
            if (saved?.plan == null && !before && !idle) item { Button(goDay, Modifier.fillMaxWidth()) { Text("Prepara il programma di oggi") } }
            if (bed != null) item { TonightCard(vm, bed, now, openReturn) }
            else if (trip != null && !before && today < trip.end) item { GlassCard(onClick = openTrip) { Text("🌙 Aggiungi dove dormi stanotte: ti dico l'ultimo mezzo per tornare", Modifier.padding(14.dp), fontWeight = FontWeight.Medium) } }
            item { AdvanceSummary(vm, now, true) }
            if (next?.leave != null && !vm.alerts) item { GlassCard { Box(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) { AlertSwitch(vm) } } }
        }
    } }
}

/** Un biglietto o un viaggio con i suoi scali. Vicino alla partenza si apre la tratta che serve, prima l'elenco con tutte. */
@Composable
private fun AheadCard(vm: AppViewModel, legs: List<Ticket>, now: Instant, today: java.time.LocalDate) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val t = Journey.current(legs, now, today)
    TicketCard(legs[0], legs) { if (legs.size > 1 && !t.soon(today)) vm.showTickets = true else vm.shownTicket = t.id }
    if (t.barcode.isBlank() && CheckIn.plan(t, vm.tickets)?.state(now) == CheckIn.State.APERTO) Button({ vm.shownTicket = t.id }, Modifier.fillMaxWidth()) { Text("Check-in online: è ora di farlo") }
    t.live()?.takeIf { t.soon(today) }?.let { l -> GlassButton({ vm.live = l }, Modifier.fillMaxWidth()) { Text("Segui il volo in diretta") } }
}

/** Una volta sola, a chi apre l'app per la prima volta o dopo che i pulsanti sono cambiati. */
@Composable
private fun HelpOffer(open: () -> Unit, skip: () -> Unit) = GlassCard {
    Column(Modifier.padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 6.dp)) {
        Text("👋 Ti mostro come si usa?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text("Una guida di un minuto ti porta da un pulsante all'altro.")
        Row { TextButton(open, contentPadding = PaddingValues(end = 16.dp)) { Text("Comincia") }; TextButton(skip) { Text("No, grazie") } }
    }
}
private fun mark(s: Step, l: Land) = s.ticket?.kind?.emoji ?: when (s.kind) { Step.Kind.PRANZO -> "🍜"; Step.Kind.RIENTRO -> "🏨"; else -> s.wish?.kind?.emoji ?: s.place?.icon(l) ?: "📌" }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NextCard(vm: AppViewModel, s: Step, now: Instant, route: (Spot) -> Unit) {
    val ctx = LocalContext.current; val t = s.travel
    var open by remember(s) { mutableStateOf(false) }
    GlassCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (s.kind == Step.Kind.RIENTRO) "Rientro in programma" else "Prossima tappa", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
            val leave = s.leave
            Text(when {
                leave == null -> if (s.wish?.kind == WishKind.PARTENZA) "In aeroporto entro le ${s.startText}" else "Alle ${s.startText}"
                leave > now -> "Parti alle ${s.leaveText}"
                else -> "Parti adesso"
            }, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            val wait = minutesBetween(now, leave ?: s.start)
            if (wait in 1..180) Text("tra ${durationText(wait)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val shot = s.place?.takeIf { s.kind != Step.Kind.RIENTRO }
                if (shot != null) { PlaceThumb(shot, 56.dp); Spacer(Modifier.width(12.dp)) }
                Text(if (shot != null) s.title else "${mark(s, Land.now)} ${s.title}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            if (t != null) {
                Text("${rideText(t.trip)} · ${durationText(t.trip.minutes)}", style = MaterialTheme.typography.bodyLarge)
                // Dopo l'ora di partenza l'arrivo previsto non è più vero: meglio cercare il percorso da dove si è.
                Text(if (leave!! < now.minusSeconds(300)) "L'orario previsto è passato: guarda i mezzi da dove sei." else "Arrivi alle ${t.trip.endText}" + if (t.trip.estimated) " (stima: controlla su Maps)" else "", style = MaterialTheme.typography.bodyMedium)
            }
            s.wish?.let { w ->
                Text("${w.kind.emoji} " + if (w.kind == WishKind.PARTENZA) w.note.ifBlank { "Volo" } else if (w.kind == WishKind.ARRIVO) "Atterri alle ${w.time}" else "Prenotato" + (w.time?.let { " alle $it" } ?: ""), color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.SemiBold)
                if (w.kind != WishKind.PARTENZA && w.note.isNotBlank()) Text(w.note, maxLines = if (open) 12 else 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            }
            if (open && t != null) { HorizontalDivider(Modifier.padding(vertical = 4.dp)); TripDetail(vm, t.trip) }
            s.ticket?.let { k -> if (k.brief.isNotBlank()) Text(k.brief, style = MaterialTheme.typography.bodyLarge); if (k.kind == TicketKind.VOLO) Text("Decolla a quest'ora: in aeroporto 2 o 3 ore prima.", style = MaterialTheme.typography.bodyMedium) }
            FlowRow {
                val pass = s.ticket ?: vm.tickets.firstOrNull { it.wishId == s.wish?.id }
                if (pass != null) TextButton({ vm.shownTicket = pass.id }) { Text("Mostra il biglietto") }
                if (t != null && t.trip.rides.isNotEmpty()) TextButton({ open = !open }) { Text(if (open) "Chiudi" else "Dettagli") }
                val to = s.place?.pos ?: t?.toPos
                if (to != null) { TextButton({ route(Spot(s.title, to)) }) { Text("Mezzi da qui") }; TextButton({ ctx.open(mapsTransit(null, to)) }) { Text("Maps") } }
            }
        }
    }
}

@Composable
private fun Countdown(title: String, t: Trip, today: java.time.LocalDate, onClick: () -> Unit) = GlassCard(onClick = onClick) {
    val n = ChronoUnit.DAYS.between(today, t.start)
    Column(Modifier.padding(16.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
        Text(if (n == 1L) "Si parte domani" else "Mancano $n giorni", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("${t.start.format(dayFormat)} → ${t.end.format(dayFormat)}")
    }
}

@Composable
private fun TonightCard(vm: AppViewModel, bed: Lodging, now: Instant, onClick: () -> Unit) = GlassCard(onClick = onClick) {
    val ctx = LocalContext.current; val from = vm.returnFrom ?: vm.here
    val r = vm.nightReturn; val b = r?.best
    Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(if (vm.returnBy == null) "🌙 Stasera, ultimo rientro comodo" else "🌙 In hotel entro le ${vm.returnBy}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
        when {
            !vm.sure(from) && vm.locating -> Text("Guardo dove sei…")
            Geo.km(from.pos, bed.pos) < 0.7 -> Text(if (vm.sure(from)) "Sei già vicino a ${bed.name}" else "L'ultima posizione conosciuta è vicino a ${bed.name}", fontWeight = FontWeight.SemiBold)
            r != null && b != null -> {
                val leave = leaveBy(r, b, from)
                Text(if (leave <= now) "Muoviti adesso" else "Muoviti entro le ${leave.hm(b.startZone)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Mezzo delle ${b.startText} → ${bed.name} alle ${b.endText}", style = MaterialTheme.typography.bodyMedium)
                Text("Partendo ${r.saved?.let { if (it.fromName.startsWith("Posizione")) "dalla ${it.fromName.replaceFirstChar(Char::lowercase)}" else "da ${it.fromName}" } ?: vm.leaving(from)}" + if (r.saved != null) ", orari salvati" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            r != null -> Text(if (r.missed) "Le corse di questa notte sono finite: serve un taxi" else "Nessuna corsa serale con orario: controlla in stazione", fontWeight = FontWeight.SemiBold)
            vm.returnLoading -> Text("Cerco le ultime corse per ${bed.name}…")
            else -> Text(vm.returnError ?: "Tocca per calcolare il rientro a ${bed.name}", style = MaterialTheme.typography.bodyMedium)
        }
        Row {
            if (r != null && b != null) leaveBy(r, b, from).let { l -> if (l > now && minutesBetween(now, l) < 24 * 60) TextButton({ ctx.alarm(l, "Rientro a ${bed.name}: ultimo mezzo ${b.startText}") }, contentPadding = PaddingValues(end = 12.dp)) { Text("⏰ Sveglia") } }
            TextButton(onClick, contentPadding = PaddingValues(end = 12.dp)) { Text("Taxi e altre corse") }
        }
    }
}

/** Interruttore degli avvisi: il permesso di Android si chiede solo quando si accende. */
@Composable
fun AlertSwitch(vm: AppViewModel) {
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(Alerts.allowed(ctx)) }
    LifecycleResumeEffect(Unit) { allowed = Alerts.allowed(ctx); onPauseOrDispose {} }
    val ask = rememberAlertPermission { ok -> allowed = ok; vm.chooseAlerts(ok) }
    val on = vm.alerts && allowed
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch) { if (it) ask() else vm.chooseAlerts(false) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("🔔 Avvisami quando è ora di muoversi", fontWeight = FontWeight.Medium)
            Text(if (vm.alerts && !allowed) "Gli avvisi sono spenti nelle impostazioni di Android: tocca per riaccenderli." else "${vm.alertLead} minuti prima di ogni partenza calcolata. Per l'ultimo mezzo usa \"Sveglia\".", style = MaterialTheme.typography.bodySmall)
        }
        Switch(on, null, Modifier.padding(start = 10.dp))
    }
}

/** Chiede il permesso. Un no resta un no: le impostazioni si aprono solo se Android non mostra più la domanda. */
@Composable
fun rememberAlertPermission(then: (Boolean) -> Unit): () -> Unit {
    val ctx = LocalContext.current; val act = androidx.activity.compose.LocalActivity.current
    var before by rememberSaveable { mutableStateOf(false) }
    fun refusedOnce() = Build.VERSION.SDK_INT >= 33 && act?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true
    fun settings() {
        android.widget.Toast.makeText(ctx, "Accendi qui le notifiche di Viaggia nel mondo, poi torna nell'app.", android.widget.Toast.LENGTH_LONG).show()
        try { ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)) } catch (_: ActivityNotFoundException) {}
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) then(true)
        else if (before || refusedOnce()) android.widget.Toast.makeText(ctx, "Va bene, niente avvisi. Puoi accenderli quando vuoi.", android.widget.Toast.LENGTH_LONG).show()
        else settings()
    }
    return { if (Alerts.allowed(ctx)) then(true) else if (Build.VERSION.SDK_INT >= 33) { before = refusedOnce(); launcher.launch(Manifest.permission.POST_NOTIFICATIONS) } else settings() }
}

// ---------------------------------------------------------------- da prenotare prima

private fun visible(l: List<Advance.Item>) = l.filter { it.near && !it.pick.hidden && it.booked == null }

@Composable
internal fun AdvanceSummary(vm: AppViewModel, now: Instant, brief: Boolean = false) {
    val list = remember(vm.trip, vm.lodgings, vm.wishes, vm.picks, vm.boxes, vm.active, now.epochSecond / 60) { vm.advance(now) }
    if (list.isEmpty()) return
    val open = visible(list); val soon = open.filter { it.state(now) == Advance.State.PRESTO }; val ready = open.size - soon.size
    if (brief && open.isEmpty()) return
    GlassCard(onClick = { vm.showAdvance = true }) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("🎟️ Da prenotare prima" + if (vm.japanBox?.id == vm.active.id) "" else " per il Giappone", fontWeight = FontWeight.SemiBold)
            soon.firstOrNull()?.let { i -> Text("Prossima apertura: ${i.a.name}, ${whenText(i)}", style = MaterialTheme.typography.bodyMedium) }
            Text(if (open.isEmpty()) "Niente in sospeso" else if (ready == 0) "Nessuna vendita già aperta" else if (ready == 1) "1 ingresso da guardare adesso" else "$ready ingressi da guardare adesso", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun whenText(i: Advance.Item): String {
    val o = i.opening ?: return ""
    return (if (i.a.rough) "verso " else "") + o.day.format(dayFormat) + (o.at?.let { " " + Advance.bothTimes(it, ZoneId.systemDefault()) } ?: "")
}

/** Ingressi che si esauriscono, con il giorno in cui apre la vendita per la data della visita. */
@Composable
fun AdvanceScreen(vm: AppViewModel, close: () -> Unit) {
    val now = rememberNow(); var all by remember { mutableStateOf(false) }
    var booking by remember { mutableStateOf<Wish?>(null) }
    val list = remember(vm.trip, vm.lodgings, vm.wishes, vm.picks, vm.boxes, vm.active, now.epochSecond / 60) { vm.advance(now) }
    val open = visible(list); val done = list.filter { it.booked != null }; val rest = list - open.toSet() - done.toSet()
    val ready = open.filter { it.state(now) != Advance.State.PRESTO }; val soon = open - ready.toSet()
    FullPage("Da prenotare prima", "Ingressi che si esauriscono. Tocca una voce per il sito, il giorno della visita e le regole.", close, { Button(close, Modifier.weight(1f)) { Text("Chiudi") } }) {
        fun section(title: String, l: List<Advance.Item>) {
            if (l.isEmpty()) return
            item(title) { Text(title, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            l.forEach { i -> item(i.a.id) { AdvanceCard(vm, i, now) { if (vm.toJapan()) booking = vm.bookedWish(i) } } }
        }
        if (list.isEmpty()) item { InfoCard("Per sapere quando aprono le vendite servono le date del viaggio in Giappone. Mettile da Impostazioni, alla voce \"Date e alloggi\": qui compariranno gli ingressi, ognuno con il pulsante \"Avvisami\".") }
        section("Aprono più avanti", soon)
        section("Da guardare adesso", ready)
        section("Già prenotati", done)
        if (rest.isNotEmpty()) item { TextButton({ all = !all }) { Text(if (all) "Nascondi gli altri" else "Mostra gli altri (${rest.size}): lontani da dove dormi o scartati") } }
        if (all) section("Gli altri", rest)
        item { InfoCard("Regole controllate il ${Advance.CHECKED.dayOfMonth}/${Advance.CHECKED.monthValue}/${Advance.CHECKED.year}, dove indicato sui siti ufficiali. Possono cambiare: prima di contarci apri il sito. L'app non compra nulla.") }
    }
    booking?.let { w -> WishDialog(vm, w, null) { booking = null } }
}

@Composable
private fun AdvanceCard(vm: AppViewModel, i: Advance.Item, now: Instant, book: () -> Unit) {
    var open by rememberSaveable(i.a.id) { mutableStateOf(false) }
    GlassCard(onClick = { open = !open }) { AdvanceContent(vm, i, now, open, book) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdvanceContent(vm: AppViewModel, i: Advance.Item, now: Instant, open: Boolean, book: () -> Unit) {
    val ctx = LocalContext.current; val s = i.state(now); val train = i.a.pos == null
    val ask = rememberAlertPermission { ok -> if (ok) vm.pick(i.a.id) { it.copy(date = if (train) null else i.date, remind = true) } }
    Column(Modifier.padding(start = 14.dp, top = 12.dp, end = 10.dp, bottom = if (open) 4.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("${i.a.emoji} ${i.a.name}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        val b = i.booked
        if (b != null) { Text("✓ ${b.date!!.format(dayFormat)}${b.time?.let { " alle $it" } ?: ""}", color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Medium); return@Column }
        Text(when (s) {
            Advance.State.PRESTO -> (if (i.opening?.until != null) "Sorteggio dal " else "Apre ") + whenText(i)
            Advance.State.APERTO -> if (i.a.rough) "Dovrebbe essere già in vendita" else "Già in vendita: prenota adesso"
            Advance.State.SORTEGGIO -> "Sorteggio aperto fino al ${i.opening!!.until!!.format(dayFormat)}"
            Advance.State.SCADUTO -> "Sorteggio chiuso: guarda i posti rimasti"
            Advance.State.LIBERO -> "Prenota appena hai deciso il giorno"
        }, color = if (s == Advance.State.PRESTO) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.Medium)
        i.a.warn(i.date)?.let { Text("⚠️ $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        val bell: @Composable () -> Unit = { if (s == Advance.State.PRESTO) GlassChip(i.pick.remind, { if (i.pick.remind) vm.pick(i.a.id) { it.copy(remind = false) } else ask() }) { Text(if (i.pick.remind) "🔔 Ti avviso" else "🔔 Avvisami") } }
        if (!open) { bell(); return@Column }
        Text(i.a.note + if (i.a.official) "" else " (Regola non confermata dal sito.)", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            if (train) Text("Viaggio ${i.date.format(dayFormat)}", style = MaterialTheme.typography.labelLarge)
            else GlassAction({ ctx.pickDate(i.date) { d -> vm.pick(i.a.id) { it.copy(date = d) } } }, { Text("📅 ${if (i.chosen) "Vai" else "Se vai"} ${i.date.format(dayFormat)}") })
            bell()
        }
        FlowRow {
            TextButton({ ctx.open(i.a.url) }) { Text("Apri il sito") }
            if (!train) TextButton(book) { Text("Ho prenotato") }
            TextButton({ vm.pick(i.a.id) { it.copy(hidden = !it.hidden) } }) { Text(if (i.pick.hidden) "Rimetti" else if (train) "Fatto" else "Non mi interessa") }
        }
    }
}