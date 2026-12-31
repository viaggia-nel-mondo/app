package it.viaggio.giappone.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.core.*
import java.time.LocalDate

/** L'itinerario di tutto il viaggio: chi parte, cosa piace, e un pulsante solo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MakeScreen(vm: AppViewModel, openSetup: () -> Unit, close: () -> Unit) {
    val ctx = LocalContext.current; val trip = vm.trip; val taste = trip?.taste ?: Taste()
    val homes = vm.beds; val land = remember(homes) { homes.firstOrNull()?.let { Land.of(it.pos) } } ?: vm.land
    var redo by rememberSaveable { mutableStateOf(false) }
    val left = remember(trip, vm.day, vm.making, vm.made, vm.plan) { vm.daysLeft() }
    val ready = remember(left, vm.making, vm.made, vm.plan, vm.planStale) { left.count(vm::timed) }
    // Un giro ricevuto da un amico: i luoghi ci sono già, mancano gli orari.
    val bare = remember(left, vm.making, vm.made, vm.plan, vm.planStale) { left.count { vm.filled(it) && !vm.timed(it) } }; val times = bare > 0 && ready + bare == left.size && !redo
    val outings = remember(trip, vm.lodgings, vm.wishes, vm.tickets) { vm.outings() }
    val can = trip != null && homes.isNotEmpty() && left.isNotEmpty(); val busy = vm.making
    // Con lo schermo spento Android toglie la rete e il lavoro si fermerebbe.
    val view = LocalView.current
    DisposableEffect(busy != null) { view.keepScreenOn = busy != null; onDispose { view.keepScreenOn = false } }
    // L'avanzamento e il risultato stanno in cima.
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(busy != null, vm.made) { if (busy != null || vm.made != null) list.scrollToItem(0) }
    FullPage("Itinerario del viaggio", "Riempio ogni giorno con luoghi diversi vicino a dove dormi, con orari e mezzi. Prenotazioni e desideri restano al loro posto.", close, {
        if (busy != null) GlassButton({ vm.stopMaking() }, Modifier.weight(1f)) { Text("Interrompi") }
        GlassButton(close, Modifier.weight(1f)) { Text("Chiudi") }
        if (busy == null && can) Button({ vm.makeTrip(redo) }, Modifier.weight(1.4f)) { Text(if (times) "Calcola gli orari" else "Crea l'itinerario") }
    }, list) {
        busy?.let { b -> item { GlassCard { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Giorno ${b.done + 1} di ${b.total}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(b.text.replaceFirstChar { it.uppercase() })
            LinearProgressIndicator({ b.done.toFloat() / b.total }, Modifier.fillMaxWidth())
            Text("Per un viaggio lungo servono alcuni minuti. Tieni l'app aperta: se esci mi fermo e riprendo quando torni.", style = MaterialTheme.typography.bodySmall)
        } } } }
        vm.made?.let { m -> item { Outcome(vm, m, close) } }
        if (trip == null || homes.isEmpty()) item { GlassCard(onClick = openSetup) { Text(if (trip == null) "🗓️ Prima servono le date del viaggio. Tocca per metterle." else "🏨 Prima aggiungi dove dormi, o almeno la città: parto da lì per ogni giorno. Tocca per farlo.", Modifier.padding(14.dp), fontWeight = FontWeight.Medium) } }
        else if (left.isEmpty()) item { InfoCard("Questo viaggio è già finito.") }
        if (trip != null && busy == null) {
            if (can) vm.active.town?.takeIf { trip.missing(vm.lodgings).isNotEmpty() }?.let { c -> item { InfoCard("Nelle notti senza alloggio parto dal centro di ${c.name}. Quando aggiungi l'hotel torna qui: i luoghi restano, ricalcolo solo gli orari.") } }
            if (bare > 0) item { InfoCard(if (times && ready == 0) "I luoghi ci sono già in tutti i giorni: aggiungo solo orari e mezzi." else if (bare == 1) "In 1 giorno i luoghi ci sono già: lì aggiungo solo orari e mezzi." else "In $bare giorni i luoghi ci sono già: lì aggiungo solo orari e mezzi.") }
            item { Choice("Quanti siete?") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Party.entries.forEach { p -> GlassChip(taste.party == p, { vm.saveTaste(taste.copy(party = if (taste.party == p) null else p)) }) { Text(p.label) } } }
                Note(taste.party?.hint ?: "Cambia la durata delle visite e che cosa propongo.")
            } }
            item { Choice("Che cosa vi piace?") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Taste.choices.forEach { c -> GlassChip(c in taste.likes, { vm.saveTaste(taste.copy(likes = if (c in taste.likes) taste.likes - c else taste.likes + c)) }) { Text("${c.icon(land)} ${c.title(land)}") } }
                    GlassChip(taste.niche, { vm.saveTaste(taste.copy(niche = !taste.niche)) }) { Text("${Niche.EMOJI} ${Niche.LABEL}") }
                }
                Note(if (taste.likes.isEmpty()) "Se non scegli niente faccio un misto." else "Do la precedenza a questi, ma vario durante la giornata.")
                if (Cat.FAMIGLIA in taste.likes) Note("🎢 Un parco divertimenti occupa un giorno intero: ne metto al massimo uno ogni cinque giorni liberi, tra quelli entro ${PARK_KM.toInt()} km. Prima di comprare il biglietto guarda sul sito se quel giorno è aperto.")
                if (taste.niche) Note("${Niche.EMOJI} Ogni giorno aggiungo un negozio curioso, se ce n'è uno di strada: fumetti, dischi, ceramiche, antiquariato… Le mappe dicono che cosa vende, non se è bello.")
            } }
            item { Choice("Ritmo e orari") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pace.entries.forEach { p -> GlassChip(vm.pace == p, { vm.choosePace(p) }) { Text(p.label) } }
                    GlassAction({ ctx.pickTime(vm.dayStart) { vm.chooseHours(it, vm.dayEnd) } }, { Text("Dalle ${vm.dayStart}") })
                    GlassAction({ ctx.pickTime(vm.dayEnd) { vm.chooseHours(vm.dayStart, it) } }, { Text("Alle ${vm.dayEnd}") })
                }
                Note("Se avanza tempo allungo le visite, non ripeto i luoghi.")
            } }
            if (outings.isNotEmpty()) item { Choice("Gite in giornata") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassChip(taste.outings, { vm.saveTaste(taste.copy(outings = true)) }) { Text("Sì") }
                    GlassChip(!taste.outings, { vm.saveTaste(taste.copy(outings = false)) }) { Text("No, resto in città") }
                }
                Note(outings.entries.joinToString(", ") { (d, s) -> "${s.name} (${d.format(dayFormat)})" })
            } }
            if (ready == 0 && vm.wiped && vm.canUndoMake) item { ResetDays(vm) }
            if (vm.skips.isNotEmpty()) item { Choice(if (vm.skips.size == 1) "🚫 1 luogo scartato" else "🚫 ${vm.skips.size} luoghi scartati") { Note(vm.skips.takeLast(6).joinToString(", ") { it.name } + (if (vm.skips.size > 6) " e altri ${vm.skips.size - 6}" else "") + (if (vm.skips.size == 1) ". L'hai tolto o cambiato con un altro: in questo viaggio non lo propongo più." else ". Li hai tolti o cambiati con altri: in questo viaggio non li propongo più.")); GlassButton({ vm.forgetSkips() }) { Text(if (vm.skips.size == 1) "Riproponilo" else "Riproponili") } } }
            val taken = left.mapNotNull { d -> vm.whole(d)?.let { d to it.name } }
            if (taken.isNotEmpty()) item { Choice("🔒 Giornate già occupate") { taken.forEach { (d, n) -> Text("${d.format(dayFormat)}: $n", fontWeight = FontWeight.Medium) }; Note("In questi giorni non metto altro: calcolo solo come andare e tornare.") } }
            if (ready > 0) item { Choice("Giorni già pronti: $ready su ${left.size}") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassChip(!redo, { redo = false }) { Text("Tienili") }
                    GlassChip(redo, { redo = true }) { Text("Rifai tutti") }
                }
                if (!redo) ResetDays(vm)
                Note(if (redo) "Le tappe scelte finora vengono sostituite, tranne quelle bloccate con il lucchetto. Dopo puoi tornare indietro." else "Riempio solo i giorni vuoti, con luoghi che non hai già in programma.")
            } }
        }
    }
}

@Composable
private fun Choice(title: String, content: @Composable ColumnScope.() -> Unit) = GlassCard {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); content() }
}
@Composable private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

private fun list(l: List<LocalDate>) = l.take(6).joinToString(", ") { it.format(dayFormat) } + if (l.size > 6) " e altri ${l.size - 6}" else ""

@Composable
private fun Outcome(vm: AppViewModel, m: AppViewModel.MadeTrip, close: () -> Unit) = GlassCard {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (m.stopped != null) "Mi sono fermato prima della fine" else if (m.days == 0) "Non ho trovato nulla da aggiungere" else "✓ Itinerario pronto", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (m.days > 0) Text(if (m.days == 1) "1 giorno, ${m.places} luoghi." else "${m.days} giorni, ${m.places} luoghi, tutti diversi.")
        m.stopped?.let { Text("$it " + if (m.redo) "I giorni già rifatti restano, gli altri sono rimasti com'erano." else "I giorni preparati restano: premi di nuovo \"Crea l'itinerario\" per continuare.") }
        m.parks?.let { l -> Text(if (l.isEmpty()) "🎢 Nessun parco divertimenti: in quei giorni non ne ho trovati di aperti qui intorno, oppure i giorni liberi sono pochi." else "🎢 ${l.joinToString(", ") { (d, n) -> "$n (${d.format(dayFormat)})" }}. Prima di comprare il biglietto controlla sul sito che sia aperto.") }
        m.shops?.let { n -> Text(if (n == 0) "${Niche.EMOJI} Nessun negozio particolare: vicino alle tappe non ne ho trovati." else if (n == 1) "${Niche.EMOJI} 1 negozio particolare lungo la strada." else "${Niche.EMOJI} $n negozi particolari lungo la strada.") }
        if (m.whole.isNotEmpty()) Text("🔒 Giornate intere, lasciate solo a quello: ${m.whole.joinToString(", ") { (d, n) -> "$n (${d.format(dayFormat)})" }}.")
        if (m.free.isNotEmpty()) Text("Restano liberi: ${list(m.free)}. Lì non ho trovato altri luoghi nuovi, oppure non c'è abbastanza tempo.")
        if (m.homeless.isNotEmpty()) Text("Senza alloggio, quindi vuoti: ${list(m.homeless)}.")
        if (m.guessed) Text("Alcuni orari sono stimati: apri il giorno e ricalcola più avanti.")
        FlowRowOf {
            if (m.days > 0) Button({ vm.showJourney = true; close() }) { Text("Vedi i giorni") }
            if (vm.canUndoMake && m.days > 0) GlassButton({ vm.undoMake() }) { Text("Rimetti com'era") }
        }
    }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun FlowRowOf(content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
