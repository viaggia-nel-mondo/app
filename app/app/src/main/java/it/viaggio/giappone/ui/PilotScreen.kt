package it.viaggio.giappone.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.core.*
import it.viaggio.giappone.net.Found
import java.io.IOException
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.delay

/**
 * Il pilota fa una domanda per volta e salva subito ogni risposta: si smette quando si vuole e si riprende da lì.
 * [done]: vero se deve anche preparare l'itinerario.
 */
@Composable
fun PilotScreen(vm: AppViewModel, done: (make: Boolean) -> Unit) {
    val fresh = rememberSaveable { !vm.setupDone }
    val f = remember(vm.active, vm.trip, vm.lodgings, vm.tickets, vm.memo) { vm.facts() }; val who = vm.guide
    var at by rememberSaveable { mutableStateOf(vm.pilotAsk ?: Pilot.next(vm.facts())) }
    // Le domande già viste, per tornare indietro. Vuota: si è alla prima.
    var past by rememberSaveable { mutableStateOf(emptyList<Pilot.Ask>()) }
    var idea by rememberSaveable { mutableIntStateOf(if (vm.surprise) 0 else -1) }; val order = rememberSaveable { ArrayList(Pilot.ideas.indices.shuffled()) }
    val dream = if (at == Pilot.Ask.META && idea >= 0) Pilot.ideas[order[idea % order.size]] else null
    // Le prenotazioni lette mentre chiede la meta rispondono da sole: va avanti dicendo che cosa ha capito.
    var heard by rememberSaveable { mutableStateOf(false) }; val had = rememberSaveable { vm.tickets.size + vm.rooms.size }
    fun go(to: Pilot.Ask?) { at?.let { past = ArrayList(past + it) }; at = to; idea = -1; heard = false }
    fun ahead() { val a = at ?: return; if (!vm.facts().knows(a)) vm.saveMemo(vm.memo.copy(later = vm.memo.later + a)); go(Pilot.next(vm.facts(), a)) }
    fun back() { if (idea >= 0) idea = -1 else if (past.isEmpty()) vm.closePilot() else { at = past.last(); past = ArrayList(past.dropLast(1)) } }
    // Su un telefono nuovo i viaggi tornano con Google o da una copia: non serve chiedere altro.
    val found = fresh && past.isEmpty() && vm.setupDone && !vm.syncing && vm.openBoxes.any { vm.boxDates(it) != null || vm.boxCount(it) != null }
    val text = when {
        found -> "Bentornato a bordo! I tuoi viaggi sono già qui."
        dream != null -> "Che ne dici di ${dream.city.name}? ${dream.why}"
        at == null -> Pilot.done(f, who)
        heard -> Pilot.heard(f, vm.boxTitle()) + " " + Pilot.question(at!!, f, who, true)
        at == Pilot.Ask.META && fresh && past.isEmpty() -> "Ciao, sono ${who.label}! Poche domande veloci e il viaggio prende forma. Dove si va?"
        else -> Pilot.question(at!!, f, who)
    }
    if (at == Pilot.Ask.META) LaunchedEffect(vm.lodgings, vm.tickets, vm.townRound) { if (f.beds.size + f.tickets.size > had) vm.readGoal() }
    val free = !vm.showAdd && !vm.showImport && vm.ticketEdit == null && vm.shownTicket == null
    LaunchedEffect(free, at) { if (free && at == Pilot.Ask.META && past.isEmpty() && vm.tickets.size + vm.rooms.size > had && vm.facts().knows(Pilot.Ask.META)) { ahead(); heard = true } }
    val small = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val scroll = rememberScrollState(); LaunchedEffect(at, idea) { scroll.scrollTo(0) }
    BackHandler { back() }
    Surface(Modifier.fillMaxSize()) {
        Aurora()
        Box(Modifier.fillMaxSize(), Alignment.TopCenter) { Column(Modifier.widthIn(max = 720.dp).fillMaxHeight().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Stages(f, at, Modifier.weight(1f)); TextButton({ vm.closePilot() }) { Text(if (fresh && !f.started) "Salta per ora" else "Chiudi") }
            }
            Column(Modifier.weight(1f).verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PilotSays(who, text, if (small) 72.dp else if (dream != null) 160.dp else 132.dp)
                if (found) vm.openBoxes.forEach { b -> GlassCard { Column(Modifier.padding(14.dp)) { Text("${flagOf(b)} ${vm.boxTitle(b)}", fontWeight = FontWeight.SemiBold); vm.boxDates(b)?.let { Text(span(it), style = MaterialTheme.typography.bodySmall) } } } }
                else when (at) {
                    Pilot.Ask.META -> if (dream != null) Dream(dream) else Goal(vm, f, fresh && past.isEmpty(), { idea = 0 }) { ahead() }
                    Pilot.Ask.DATE -> Dates(vm, f.lands)
                    Pilot.Ask.CHI -> Crew(vm) { ahead() }
                    Pilot.Ask.MEZZO -> Way(vm, f) { ahead() }
                    Pilot.Ask.LETTO -> Beds(vm, f)
                    Pilot.Ask.GUSTI -> Likes(vm)
                    null -> Recap(vm, f) { go(it) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!found && (past.isNotEmpty() || idea >= 0)) GlassButton({ back() }, Modifier.weight(1f)) { Text("Indietro") }
                val wide = Modifier.weight(1.5f)
                when {
                    found -> Button({ done(false) }, wide) { Text("Vai ai tuoi viaggi") }
                    dream != null -> { GlassButton({ idea++ }, Modifier.weight(1f)) { Text("Un'altra") }; Button({ vm.chooseGoal(dream.cc, dream.city); ahead() }, Modifier.weight(1f)) { Text("Ci sto!") } }
                    at == null -> if (f.trip != null && vm.beds.isNotEmpty() && vm.daysLeft().isNotEmpty()) Button({ done(true) }, wide) { Text("✨ Crea l'itinerario") } else Button({ done(false) }, wide) { Text("Ho finito") }
                    f.knows(at!!) -> Button({ ahead() }, wide) { Text("Avanti") }
                    else -> GlassButton({ ahead() }, wide) { Text(when (at) { Pilot.Ask.META, Pilot.Ask.DATE -> "Non lo so ancora"; Pilot.Ask.MEZZO, Pilot.Ask.LETTO -> "Lo aggiungo dopo"; Pilot.Ask.GUSTI -> "Un po' di tutto"; else -> "Salta" }) }
                }
            }
        } }
    }
}

private fun flagOf(b: Box) = b.dest.takeIf { it.isNotBlank() }?.let(Land::flag) ?: "🧳"
private fun span(t: Trip) = "${t.start.format(dayFormat)} → ${t.end.format(dayFormat)} · ${t.days} giorni"

/** A che punto si è: un trattino per domanda, pieno se la risposta c'è già. */
@Composable
private fun Stages(f: Pilot.Facts, at: Pilot.Ask?, modifier: Modifier) {
    val n = Pilot.Ask.entries.count(f::knows); val on = MaterialTheme.colorScheme.secondary; val ink = MaterialTheme.colorScheme.onSurface
    Row(modifier.clearAndSetSemantics { contentDescription = (if (n == 1) "1 risposta" else "$n risposte") + " su ${Pilot.Ask.entries.size}" }, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Pilot.Ask.entries.forEach { a -> Box(Modifier.weight(1f).height(if (a == at) 8.dp else 5.dp).background(if (f.knows(a)) on else ink.copy(alpha = if (a == at) .5f else .16f), CircleShape)) }
    }
}

@Composable private fun Panel(content: @Composable ColumnScope.() -> Unit) = GlassCard { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content) }
@Composable private fun Head(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
@Composable private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Dream(i: Pilot.Idea) = Panel {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(Land.flag(i.cc), fontSize = 44.sp); Spacer(Modifier.width(14.dp))
        Column { Text(i.city.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold); if (Land.name(i.cc) != i.city.name) Text(Land.name(i.cc)) }
    }
}

// ---------------------------------------------------------------- dove

internal val countries by lazy { java.util.Locale.getISOCountries().map { it to Land.name(it) }.sortedBy { it.second } }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Goal(vm: AppViewModel, f: Pilot.Facts, first: Boolean, surprise: () -> Unit, next: () -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }; var far by remember { mutableStateOf<List<Found>>(emptyList()) }; var busy by remember { mutableStateOf(false) }; var error by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current; val box = vm.active; val t = q.trim()
    fun pick(cc: String, c: City?) { vm.chooseGoal(cc, c); q = ""; focus.clearFocus(); if (c != null) next() }
    var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(vm.online) { if (vm.online && error != null) again++ }
    LaunchedEffect(t, again) {
        far = emptyList(); error = null; busy = false; if (t.length < 3) return@LaunchedEffect
        delay(600); busy = true
        try { far = vm.searchTowns(t) } catch (e: IOException) { error = if (vm.online) e.message else "Senza internet conosco solo le mete più note. Cerco le altre appena torna la rete." }
        busy = false
    }
    Panel {
        OutlinedTextField(q, { q = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Città o paese") }, singleLine = true, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Search))
        if (t.length >= 2) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val lands = countries.filter { it.second.contains(t, true) }.sortedBy { !it.second.startsWith(t, true) }.take(3)
            val near = remember(t) { Pilot.known(t) }; val zones = far.filter { it.wide }; val zone = zones.firstOrNull { Seek.plain(it.name) == Seek.plain(t) }
            // La Sicilia è una regione e un'isola: dal suo centro le giornate partirebbero male.
            val more = far.filter { x -> !x.wide && zones.none { it.name == x.name && x.detail.startsWith("Isola") } && near.none { Geo.km(it.pos, x.pos) < if (it.name.equals(x.name, true)) 40 else 6 } }.take(6)
            lands.forEach { (c, n) -> Pick(Land.flag(c), n, "Tutto il paese") { pick(c, null) } }
            if (zone != null) Hint("${zone.name} è una regione: scrivi una sua città, così le giornate partono da lì.")
            near.forEach { c -> Land.of(c.pos).code.let { cc -> Pick(Land.flag(cc), c.name, Land.name(cc)) { pick(cc, c) } } }
            more.forEach { x -> Land.of(x.pos).code.let { cc -> val name = x.name.trimEnd { !it.isLetterOrDigit() && it != ')' }
                Pick(Land.flag(cc), name, (listOf(Land.name(cc)) + x.detail.split(" · ").drop(1)).filter { it.isNotBlank() && it != name }.distinct().take(3).joinToString(" · ")) { pick(cc, City(name, x.pos)) } } }
            if (error != null) Hint(error!!)
            else if (zone == null && !busy && t.length >= 3 && lands.isEmpty() && near.isEmpty() && more.isEmpty()) Hint("Non trovo una città con questo nome. Prova con quella più vicina, o scrivilo in un altro modo.")
        }
    }
    if (t.length >= 2) return
    if (f.knows(Pilot.Ask.META)) Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(flagOf(box), fontSize = 30.sp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text(vm.boxTitle(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); if (box.town != null && box.dest.isNotBlank() && vm.boxTitle() != Land.name(box.dest)) Text(Land.name(box.dest)) }
        }
        val l = remember(box.dest) { if (box.dest.isBlank()) emptyList() else Pilot.cities(box.dest) }
        if (box.town == null && vm.lodgings.isEmpty()) {
            Hint(if (l.isEmpty()) "Se sai già la prima città scrivila qui sopra: le giornate partono da lì." else "Da quale città si comincia? Le giornate partono da lì.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { l.take(8).forEach { c -> GlassChip(false, { pick(box.dest, c) }) { Text(c.name) } } }
        }
    } else Panel {
        Head("Non hai ancora un'idea?")
        val l = remember { Pilot.ideas.shuffled(kotlin.random.Random(vm.opening)).take(6) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassChip(true, surprise) { Text("🎲 Sorprendimi") }
            l.forEach { i -> GlassChip(false, { pick(i.cc, i.city) }) { Text("${Land.flag(i.cc)} ${i.city.name}") } }
        }
    }
    if (!f.knows(Pilot.Ask.META) || vm.tickets.isEmpty() && vm.lodgings.isEmpty()) GlassCard(onClick = { vm.showAdd = true }) { Column(Modifier.padding(14.dp)) {
        Text("🎫 Hai già il volo o l'hotel?", fontWeight = FontWeight.SemiBold); Text("Scegli gli screenshot delle prenotazioni: meta e date le leggo da lì.", style = MaterialTheme.typography.bodySmall)
    } }
    if (first) {
        val restore = rememberBackupReader(vm)
        GlassCard { Account(vm, true) }
        TextButton(restore) { Text("📂 Riprendi i viaggi da una copia") }
        if (vm.canShare) TextButton({ vm.showJoin = true }) { Text("👥 Ho ricevuto un invito") }
    }
}

@Composable
private fun Pick(icon: String, name: String, detail: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(icon, Modifier.width(wide(38)), fontSize = 22.sp)
    Column(Modifier.weight(1f)) { Text(name, fontWeight = FontWeight.Medium); if (detail.isNotBlank()) Hint(detail) }
}

// ---------------------------------------------------------------- quando

private val lengths = listOf("3 giorni" to 3, "5 giorni" to 5, "Una settimana" to 7, "10 giorni" to 10, "Due settimane" to 14)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Dates(vm: AppViewModel, lands: LocalDate?) {
    val ctx = LocalContext.current; val today = LocalDate.now(ZONE); val t = vm.trip
    var start by remember(vm.active.id, t, lands) { mutableStateOf(t?.start ?: lands) }; var n by remember(vm.active.id) { mutableStateOf(t?.days) }
    fun set(s: LocalDate?, days: Int?) { start = s; n = days; if (s != null && days != null) vm.saveTrip(Trip(s, s.plusDays(days - 1L))) }
    Panel {
        Head("Quando arrivate?")
        GlassButton({ ctx.pickDate(start ?: today.plusDays(30)) { set(it, n) } }) { Text(start?.let { "📅 ${it.format(dayFormat)}" } ?: "📅 Scegli il giorno") }
        Head("Quanto restate?")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            lengths.forEach { (name, d) -> GlassChip(n == d, { set(start, d) }) { Text(name) } }
            val own = n != null && lengths.none { it.second == n }
            GlassChip(own, { (start ?: today.plusDays(30)).let { s -> ctx.pickDate(s.plusDays((n ?: 7) - 1L), s.plusDays(1)) { e -> set(s, ChronoUnit.DAYS.between(s, e).toInt() + 1) } } }) { Text(if (own) "$n giorni" else "Scelgo l'ultimo giorno") }
        }
        Hint("Contano il giorno di arrivo e quello di partenza.")
    }
    if (t != null) InfoCard("✓ ${span(t)}")
}

// ---------------------------------------------------------------- chi e che cosa piace

@Composable
private fun Crew(vm: AppViewModel, next: () -> Unit) {
    val icons = mapOf(Party.UNO to "🙂", Party.DUE to "👫", Party.GRUPPO to "👨‍👩‍👧", Party.BAMBINI to "🧸")
    Party.entries.forEach { p -> Option(icons.getValue(p), p.label, p.hint, vm.taste.party == p) { vm.saveTaste(vm.taste.copy(party = p)); next() } }
}

@Composable
private fun Option(icon: String, title: String, text: String?, chosen: Boolean = false, onClick: () -> Unit) = GlassCard(onClick = onClick) {
    Row(Modifier.heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(icon, Modifier.width(wide(44)), fontSize = 26.sp)
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); text?.let { Hint(it) } }
        if (chosen) Text("✓", Modifier.semantics { contentDescription = "Scelto" }, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.tertiary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Likes(vm: AppViewModel) {
    val at = vm.lodgings.firstOrNull()?.pos ?: vm.active.town?.pos ?: Curated.cities.first().second.takeIf { vm.active.dest == "JP" }
    val land = remember(at, vm.land) { at?.let(Land::of) ?: vm.land }; val t = vm.taste
    Panel {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Taste.choices.forEach { c -> GlassChip(c in t.likes, { vm.saveTaste(t.copy(likes = if (c in t.likes) t.likes - c else t.likes + c)) }) { Text("${c.icon(land)} ${c.title(land)}") } }
            GlassChip(t.niche, { vm.saveTaste(t.copy(niche = !t.niche)) }) { Text("${Niche.EMOJI} ${Niche.LABEL}") }
        }
        Hint("Scegline quanti vuoi: metto questi per primi, ma vario durante la giornata." + if (Cat.FAMIGLIA in t.likes) " Un parco divertimenti occupa un giorno intero." else "")
    }
}

// ---------------------------------------------------------------- come si arriva e dove si dorme

@Composable
private fun Way(vm: AppViewModel, f: Pilot.Facts, next: () -> Unit) {
    val ctx = LocalContext.current; val a = adders(vm); val ride = vm.memo.ride; val to = vm.active.town?.name ?: vm.boxTitle(); val goal = "per " + (vm.active.town?.name ?: "il tuo viaggio")
    fun choose(r: Pilot.Ride) { vm.saveMemo(vm.memo.copy(ride = r)); if (r == Pilot.Ride.ALTRO) next() }
    f.rides.forEach { t -> TicketCard(t) { vm.shownTicket = t.id } }
    if (ride == null && f.rides.isEmpty() || ride == Pilot.Ride.ALTRO) Pilot.Ride.entries.forEach { r -> Option(r.emoji, r.label, null, ride == r) { choose(r) } }
    else {
        val train = ride == Pilot.Ride.TRENO || ride == null && f.rides.all { it.kind == TicketKind.TRENO }; val some = f.rides.isNotEmpty()
        if (vm.ticketReading) Busy("Leggo gli screenshot…")
        vm.ticketError?.let { ErrorCard(it) }
        Option("🖼️", if (some) "Aggiungi un altro biglietto" else "Sì, ho lo screenshot", "Leggo da solo tratta, giorno, orari e codice. Prima di salvare controlli tutto.") { a.images() }
        Option("✍️", if (some) "Aggiungine uno a mano" else "Sì, lo scrivo a mano", null) { vm.ticketEdit = vm.newTicket(if (train) TicketKind.TRENO else TicketKind.VOLO) }
        if (!some) Option("🔎", "Non ancora: fammi vedere", if (train) "Si apre la ricerca di Google con i treni $goal." else "Si apre Google Voli" + (if (f.trip != null) " con le tue date." else " con i voli $goal.")) { ctx.open(if (train) Pilot.trains(to) else Pilot.flights(to, f.trip)) }
        if (!some) TextButton({ vm.saveMemo(vm.memo.copy(ride = null)) }) { Text("Cambia mezzo") }
    }
}

@Composable
private fun Beds(vm: AppViewModel, f: Pilot.Facts) {
    val ctx = LocalContext.current; val a = adders(vm); val to = vm.active.town?.name ?: vm.boxTitle()
    var search by remember { mutableStateOf(false) }; var edit by remember { mutableStateOf<Lodging?>(null) }
    f.beds.forEach { l -> LodgingCard(l, null) { edit = l } }
    if (f.beds.isNotEmpty()) {
        if (f.trip != null && f.nights.isEmpty()) InfoCard("✓ Tutte le notti hanno un alloggio.")
        f.nights.forEach { g -> InfoCard("Manca un alloggio dal ${g.first.format(dayFormat)} al ${g.second.format(dayFormat)}.") }
    }
    if (vm.ticketReading) Busy("Leggo gli screenshot…")
    vm.ticketError?.let { ErrorCard(it) }
    Option("🏨", if (f.beds.isEmpty()) "Sì, cerco l'hotel per nome" else "Aggiungi un altro alloggio", null) { search = true }
    Option("🖼️", if (f.beds.isEmpty()) "Sì, ho lo screenshot" else "Aggiungilo dallo screenshot", "Leggo da solo nome, indirizzo e date.") { a.images() }
    if (f.beds.isEmpty()) Option("🔎", "Non ancora: fammi vedere", "Si apre la ricerca di Google con gli hotel ${vm.active.town?.let { "a ${it.name}" } ?: "per il tuo viaggio"}.") { ctx.open(Pilot.hotels(to)) }
    if (f.beds.isEmpty()) vm.active.town?.let { Hint("Se non lo sai ancora va bene lo stesso: preparo le giornate partendo dal centro di ${it.name}.") }
    if (search) SearchDialog(vm, "Dove dormi?", { s -> search = false; edit = vm.draftLodging(s) }, { search = false }, hotels = true)
    edit?.let { l -> key(l.id) { LodgingDialog(vm, l) { edit = null } } }
}

// ---------------------------------------------------------------- com'è venuto

@Composable
private fun Recap(vm: AppViewModel, f: Pilot.Facts, go: (Pilot.Ask) -> Unit) {
    val nights = f.nights.sumOf { ChronoUnit.DAYS.between(it.first, it.second) }
    val rows = listOf(
        Triple(Pilot.Ask.META, "Dove", if (f.knows(Pilot.Ask.META)) "${flagOf(vm.active)} ${vm.boxTitle()}" else "Da scegliere"),
        Triple(Pilot.Ask.DATE, "Quando", f.trip?.let(::span) ?: "Date da decidere"),
        Triple(Pilot.Ask.CHI, "Quanti siete", f.taste.party?.label ?: "Non indicato"),
        Triple(Pilot.Ask.MEZZO, "Come ci arrivate", f.rides.firstOrNull()?.let { "${it.kind.emoji} ${it.title}" } ?: vm.memo.ride?.let { "${it.emoji} ${it.label}" + if (it == Pilot.Ride.ALTRO) "" else ", biglietto da aggiungere" } ?: "Da decidere"),
        Triple(Pilot.Ask.LETTO, "Dove dormite", if (f.beds.isEmpty()) "Da scegliere" else (if (f.beds.size == 1) f.beds[0].name else "${f.beds.size} alloggi") + if (nights > 0) ", ${if (nights == 1L) "manca 1 notte" else "mancano $nights notti"}" else ""),
        Triple(Pilot.Ask.GUSTI, "Che cosa vi piace", (f.taste.likes.map { it.title(vm.land) } + listOfNotNull(Niche.LABEL.takeIf { f.taste.niche })).joinToString(", ").ifEmpty { "Un po' di tutto" }),
    )
    GlassCard { rows.forEachIndexed { i, (a, title, value) ->
        if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 14.dp))
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Cambia") { go(a) }.heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Hint(title); Text(value, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Text(if (f.knows(a)) "✓" else "+", Modifier.padding(start = 10.dp).clearAndSetSemantics { }, style = MaterialTheme.typography.titleLarge, color = if (f.knows(a)) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary)
        }
    } }
    if (f.trip == null || vm.beds.isEmpty()) InfoCard("Per preparare l'itinerario mi servono " + listOfNotNull("le date".takeIf { f.trip == null }, "una città o un alloggio".takeIf { vm.beds.isEmpty() }).joinToString(" e ") + ". Tocca una riga per aggiungerlo, anche un altro giorno.")
    else Hint("Tocca una riga per cambiarla. Per l'itinerario bastano pochi minuti: ogni giorno luoghi diversi, con orari e mezzi.")
    if (f.trip != null && vm.company()) InviteCard(vm)
}

// ---------------------------------------------------------------- in Oggi

/** Quando non c'è un viaggio in programma il pilota chiede dove andare, ogni volta con parole diverse. */
@Composable
internal fun PilotCard(vm: AppViewModel) = GlassCard {
    val f = remember(vm.active, vm.trip, vm.lodgings, vm.tickets, vm.memo) { vm.facts() }; val going = f.trip == null && f.started
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PilotSays(vm.guide, if (going) Pilot.resume(f, vm.boxTitle()) else Pilot.greeting(vm.guide, vm.opening / 2), 120.dp, true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ if (going) vm.openPilot() else vm.newTrip() }, Modifier.weight(1f)) { Text(if (going) "Continua" else "Organizziamo!") }
            if (going) GlassButton({ vm.newTrip() }, Modifier.weight(1f)) { Text("Un altro") } else GlassButton({ vm.newTrip(true) }, Modifier.weight(1f)) { Text("🎲 Sorprendimi") }
        }
    }
}

/** Il viaggio è finito: si mette via, senza perderlo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EndedCard(vm: AppViewModel, b: Box) = GlassCard {
    Column(Modifier.padding(start = 14.dp, top = 14.dp, end = 14.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PilotSays(vm.guide, "Bentornati a casa! \"${vm.boxTitle(b)}\" è finito" + (vm.boxDates(b)?.let { if (it.days == 1) "" else ": ${it.days} giorni" } ?: "") + ". Lo chiudiamo? Resta salvato, e il giro lo puoi mandare agli amici.", 120.dp, true)
        Button({ vm.closeBox(b) }, Modifier.fillMaxWidth()) { Text("Chiudi il viaggio") }
        Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton({ vm.shownTour = b }, Modifier.weight(1f)) { Text("Guarda il giro") }
            GlassButton({ vm.rest(b) }, Modifier.weight(1f)) { Text("Non ancora") }
        }
    }
}

/** Prima di partire: quello che manca. Ogni riga porta alla domanda giusta. */
@Composable
internal fun TodoCard(vm: AppViewModel, l: List<Pilot.Todo>) = GlassCard {
    Column(Modifier.padding(top = 12.dp, bottom = 4.dp)) {
        Text("Ti manca ancora", Modifier.padding(horizontal = 14.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
        l.forEach { t -> Row(Modifier.fillMaxWidth().clickable { if (t.ask == null) vm.showMake = true else vm.openPilot(t.ask) }.heightIn(min = 46.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(t.emoji, Modifier.width(wide(32))); Text(t.text, Modifier.weight(1f)); Text("›", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
        TextButton({ vm.saveMemo(vm.memo.copy(quiet = true)) }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Non serve") }
    }
}
