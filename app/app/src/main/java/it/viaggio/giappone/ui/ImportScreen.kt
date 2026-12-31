package it.viaggio.giappone.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.BuildConfig
import it.viaggio.giappone.core.*
import it.viaggio.giappone.net.Finder
import it.viaggio.giappone.net.MailProvider

/** Pagina a tutto schermo con titolo, elenco e pulsanti in fondo. */
@Composable
fun FullPage(title: String, intro: String?, close: () -> Unit, buttons: @Composable RowScope.() -> Unit, state: LazyListState = rememberLazyListState(), list: LazyListScope.() -> Unit) {
    BackHandler(onBack = close)
    Surface(Modifier.fillMaxSize()) {
        Aurora()
        Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxHeight().safeDrawingPadding()) {
                LazyColumn(Modifier.weight(1f), state, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item { Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold); intro?.let { Text(it) } }
                    list()
                }
                Edge(state.canScrollForward)
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = buttons)
            }
        }
    }
}

@Composable
private fun Step(title: String, content: @Composable ColumnScope.() -> Unit) = GlassCard {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); content() }
}
@Composable private fun Small(text: String) = Text(text, style = MaterialTheme.typography.bodySmall)

/** Porta nell'app le prenotazioni dalla posta e i luoghi salvati su Google Maps. */
@Composable
fun ImportScreen(vm: AppViewModel, close: () -> Unit) {
    val ctx = LocalContext.current
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::openFile) }
    // Aperta dalle impostazioni sulle liste di Maps, quel passo sta per primo.
    val mapsFirst = remember { vm.importMaps }; DisposableEffect(Unit) { onDispose { vm.importMaps = false } }
    // Ciò che arriva compare in cima: si torna su, altrimenti sembra che non sia successo nulla.
    val list = rememberLazyListState(); val news = listOf(vm.reading != null, vm.readError, vm.mapLists.keys)
    LaunchedEffect(news) { if (news != listOf(false, null, emptySet<String>())) list.animateScrollToItem(0) }
    val mapsStep: LazyListScope.() -> Unit = {
        item {
            Step("📍 Liste di Google Maps") {
                Small("Google non fa leggere le liste alle altre app, ma te le fa scaricare. Si fa una volta: nella pagina deseleziona tutto, scegli solo \"Salvati\", crea l'esportazione e apri qui il file .zip che arriva per mail.")
                GlassButton({ ctx.open("https://takeout.google.com/") }, Modifier.fillMaxWidth()) { Text("1. Scarica le liste da Google") }
                GlassButton({ file.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), enabled = vm.reading == null) { Text("2. Apri il file scaricato") }
                Small("Un luogo solo? In Google Maps tocca Condividi, poi Viaggia nel mondo.")
            }
        }
    }
    FullPage("Importa", (if (BuildConfig.PLAY) "I luoghi salvati su Google Maps e quello che condividi dalle altre app." else "Prenotazioni dalla posta e luoghi salvati su Google Maps.") + " Prima di salvare controlli sempre tutto." + if (vm.openBoxes.size > 1) " Tutto va nel viaggio aperto: ${vm.boxTitle()}." else "", close, { Button(close, Modifier.weight(1f)) { Text("Chiudi") } }, list) {
        vm.reading?.let { item { Busy(it); TextButton({ vm.stopReading() }) { Text("Annulla") } } }
        vm.readError?.let { item { ErrorCard(it) } }
        if (vm.mapLists.isNotEmpty()) item {
            Step("Le tue liste di Google Maps") {
                vm.mapLists.forEach { (name, l) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("$name · ${if (l.size == 1) "1 luogo" else "${l.size} luoghi"}", Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        TextButton({ vm.importList(l) }) { Text("Importa") }
                    }
                }
                TextButton({ vm.mapLists = emptyMap() }) { Text("Annulla") }
            }
        }
        if (mapsFirst || BuildConfig.PLAY) mapsStep()
        // Con una chiave fissa i campi già scritti restano quando sopra compare un avviso.
        item(key = "posta") {
            if (BuildConfig.PLAY) Step("📧 Una mail di conferma") {
                Small("1. Apri la mail.\n2. Seleziona tutto il testo e tocca Condividi. Se c'è un PDF allegato, condividi quello.\n3. Scegli Viaggia nel mondo: l'app lo legge e ti fa controllare.")
            } else Step("📧 Prenotazioni dalla posta") {
                MailSearch(vm, true)
            }
        }
        if (!mapsFirst && !BuildConfig.PLAY) mapsStep()
    }
}

/** Le caselle già collegate in cui si può cercare. */
internal fun mailNames(vm: AppViewModel): List<String> = listOfNotNull(vm.mailUser, vm.cloudUser?.takeIf { !it.equals(vm.mailUser, true) }?.ifEmpty { "Gmail" })

/** Cerca le prenotazioni con gli account già collegati. [pick]: se non ce n'è nessuno si sceglie qui, altrimenti si rimanda al riquadro dell'account. */
@Composable
internal fun ColumnScope.MailSearch(vm: AppViewModel, pick: Boolean) {
    val busy = vm.reading != null; val names = mailNames(vm); var own by rememberSaveable { mutableStateOf(false) }
    if (names.isEmpty()) {
        Small("L'app cerca hotel, voli, ristoranti e biglietti e li legge qui sul telefono. Apre la posta in sola lettura: non invia, non sposta e non cancella nulla.")
        if (pick) Accounts(vm, false) else Text("Prima entra con il tuo account, nel riquadro qui sopra.", fontWeight = FontWeight.Medium)
        return
    }
    names.forEach { n ->
        val google = n != vm.mailUser
        Button({ if (google) vm.searchGoogleMail() else vm.searchSavedMail() }, Modifier.fillMaxWidth(), enabled = !busy) { Text(if (names.size == 1) "Cerca le prenotazioni" else "Cerca in $n", maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (google) Small("La prima volta Google ti chiede il permesso di leggere la posta di ${n}: con quello l'app non può inviare, spostare o cancellare nulla.")
    }
    Small("Le mail si leggono sul telefono. Vedi cosa è nuovo o cambiato prima di salvare.")
    if (vm.mailUser == null) {
        TextButton({ own = !own }) { Text(if (own) "Nascondi" else "Non funziona? Usa una password dedicata") }
        if (own) MailForm(vm, "Gmail")
    }
}

/** Collegamento alla casella: indirizzo, password dedicata e, se il fornitore non è noto, il server. */
@Composable
internal fun ColumnScope.MailForm(vm: AppViewModel, from: String) {
    val ctx = LocalContext.current; val busy = vm.reading != null
    var user by rememberSaveable(from) { mutableStateOf("") }; var pass by remember(from) { mutableStateOf("") }; var show by remember { mutableStateOf(false) }
    var server by rememberSaveable { mutableStateOf("") }; var keep by rememberSaveable { mutableStateOf(true) }
    val known = MailProvider.named(from); val mail = user.trim(); val whole = Regex("[^@\\s]+@[^@\\s]+\\.[A-Za-z]{2,}").matches(mail)
    // Una casella di lavoro con un indirizzo proprio può essere comunque di Google.
    val p = MailProvider.of(mail) ?: known
    if (from == "Outlook") {
        Small("Microsoft non lascia più entrare le altre app con una password. Le prenotazioni si portano qui in un altro modo, una mail alla volta:")
        Small("1. Apri la mail della conferma.\n2. Seleziona tutto il testo e tocca Condividi. Se c'è un PDF allegato, condividi quello.\n3. Scegli Viaggia nel mondo: l'app lo legge e ti fa controllare.")
        ctx.packageManager.getLaunchIntentForPackage("com.microsoft.office.outlook")?.let { i -> GlassButton({ ctx.startActivity(i) }, Modifier.fillMaxWidth()) { Text("Apri Outlook") } }
        Small("Ne hai tante? In Outlook puoi inoltrarle in automatico a una casella Gmail o iCloud e collegare quella.")
        return
    }
    Small("L'app apre la posta in sola lettura: non invia, non sposta e non cancella nulla.")
    known?.page?.let { page ->
        Small(if (from == "Gmail") "1. Crea una password solo per questa app: Google mostra 16 lettere. Deve essere attiva la verifica in due passaggi." else "1. Nel tuo account Apple, alla voce Accesso e sicurezza, crea una password specifica per l'app.")
        GlassButton({ ctx.open(page) }, Modifier.fillMaxWidth()) { Text(if (from == "Gmail") "Crea la password su Google" else "Crea la password su Apple") }
        Small("2. Torna qui e scrivi il tuo indirizzo e quella password, non quella del tuo account.")
    }
    OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text("Indirizzo email") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false))
    if (whole && p !== known) Small(p?.let { "${it.name}. ${it.help}" } ?: "")
    if (whole && p == null) Small("Non conosco questo fornitore: scrivi il suo server IMAP. Se la casella è gestita da Google è imap.gmail.com.")
    p?.page?.takeIf { p !== known }?.let { page -> GlassButton({ ctx.open(page) }, Modifier.fillMaxWidth()) { Text("Crea la password") } }
    if (p?.works == false) return
    if (whole && p == null) OutlinedTextField(server, { server = it }, Modifier.fillMaxWidth(), label = { Text("Server IMAP") }, placeholder = { Text("imap.esempio.it") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
    OutlinedTextField(pass, { pass = it }, Modifier.fillMaxWidth(), label = { Text(if (p?.page != null) "Password per l'app" else "Password") }, singleLine = true, visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(), trailingIcon = { TextButton({ show = !show }) { Text(if (show) "Nascondi" else "Mostra") } }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
    Row(Modifier.fillMaxWidth().toggleable(keep, role = Role.Checkbox, onValueChange = { keep = it }), verticalAlignment = Alignment.CenterVertically) { Checkbox(keep, null, Modifier.padding(end = 8.dp, top = 6.dp, bottom = 6.dp)); Small("Ricorda la casella su questo telefono (password cifrata)") }
    val host = (p?.host ?: server.trim().lowercase()).takeIf { Regex("[a-z0-9.-]+\\.[a-z]{2,}").matches(it) }
    Button({ host?.let { vm.searchMail(mail, pass, it, keep) } }, Modifier.fillMaxWidth(), enabled = !busy && whole && pass.isNotBlank() && host != null) { Text("Cerca le prenotazioni") }
    Small(if (p?.page != null) "Quella password apre tutta la casella: non darla ad altri. Puoi toglierla quando vuoi dalla stessa pagina in cui l'hai creata." else "Puoi scollegare la casella quando vuoi.")
}


@Composable
fun ReviewScreen(vm: AppViewModel, r: AppViewModel.Review) {
    var move by remember { mutableStateOf<Pair<Boolean, Int>?>(null) }; var fix by remember { mutableStateOf<Int?>(null) }
    val on = r.hotels.count { it.on && it.hit != null && it.item.name.isNotBlank() } + r.items.count { it.on }
    FullPage("Controlla e salva", "Togli la spunta a ciò che non vuoi. Dove la posizione è incerta, verificala.", { vm.cancelReview() }, {
        GlassButton({ vm.cancelReview() }, Modifier.weight(1f)) { Text("Annulla") }
        Button({ vm.confirmReview() }, Modifier.weight(1f), enabled = !r.busy && (on > 0 || r.useTrip)) { Text(if (r.busy) "Cerco i luoghi…" else "Salva") }
    }) {
        if (vm.openBoxes.size > 1) item { InfoCard("Vanno nel viaggio: ${vm.boxTitle()}") }
        if (r.busy) item { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { LinearProgressIndicator(Modifier.fillMaxWidth()); Small("Cerco dove sono: ai servizi di mappe vanno i nomi e gli indirizzi, non i codici di prenotazione.") } }
        vm.ticketDrafts.size.takeIf { it > 0 }?.let { item { InfoCard(if (it == 1) "Dopo controlli anche un biglietto." else "Dopo controlli anche $it biglietti.") } }
        r.draft.problems.forEach { item { ErrorCard(it) } }
        r.draft.trip?.let { t ->
            item { GlassCard { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Checkbox(r.useTrip, { vm.changeReview(r.copy(useTrip = it)) }); Column { Text("🗓️ Date del viaggio", fontWeight = FontWeight.SemiBold); Small("${t.start.format(dayFormat)} → ${t.end.format(dayFormat)} · ${t.days} giorni") } } } }
        }
        if (r.hotels.isNotEmpty()) item { Text("Alloggi", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
        itemsIndexed(r.hotels) { n, x ->
            val h = x.item
            Found(x.on, { b -> vm.changeReview(r.copy(hotels = r.hotels.mapIndexed { k, y -> if (k == n) y.copy(on = b) else y })) }, "🏨 ${h.name.ifBlank { "Scrivi il nome dell'hotel" }}",
                listOf(if (h.checkIn != null && h.checkOut != null) "${h.checkIn.format(dayFormat)} → ${h.checkOut.format(dayFormat)} · ${java.time.temporal.ChronoUnit.DAYS.between(h.checkIn, h.checkOut).let { if (it == 1L) "1 notte" else "$it notti" }}" else "⚠️ Mancano le date", h.address, h.booking, if (vm.knownBed(h) != null) "✓ Già nel viaggio" else ""), x.hit, r.busy, "Senza posizione non si può salvare", { fix = n }) { move = true to n }
        }
        if (r.items.isNotEmpty()) item { Text("Prenotazioni e luoghi", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
        itemsIndexed(r.items) { n, x ->
            val i = x.item
            Found(x.on, { b -> vm.changeReview(r.copy(items = r.items.mapIndexed { k, y -> if (k == n) y.copy(on = b) else y })) }, "${if (i.kind == WishKind.DESIDERIO) (x.hit?.pos ?: i.pos)?.let { i.cat.icon(Land.of(it)) } ?: i.cat.emoji else i.kind.emoji} ${i.name}",
                listOf(listOfNotNull(i.date?.format(dayFormat), i.time?.toString()).joinToString(" alle "), i.area, i.note, if (vm.alreadySaved(i)) "✓ Già nel viaggio" else vm.replacedBy(i)?.let { w -> "🔄 Sostituisce quello salvato: " + listOfNotNull(w.date?.format(dayFormat), w.time?.toString()).joinToString(" alle ") + if (w.kind == WishKind.PARTENZA) " in aeroporto" else "" }.orEmpty()), x.hit, r.busy, "Lo salvo tra quelli da riconoscere") { move = false to n }
        }
    }
    fix?.let { n -> r.hotels.getOrNull(n)?.let { x -> BedDialog(x.item, { h -> fix = null; vm.changeBed(n, h) }) { fix = null } } }
    move?.let { (hotel, n) ->
        val name = if (hotel) r.hotels[n].item.name else r.items[n].item.name
        SearchDialog(vm, "Dove si trova?", { s ->
            val hit = Finder.Hit(s.pos, s.name, true)
            vm.review?.let { c -> vm.changeReview(if (hotel) c.copy(hotels = c.hotels.mapIndexed { k, y -> if (k == n) y.copy(hit = hit) else y }) else c.copy(items = c.items.mapIndexed { k, y -> if (k == n) y.copy(hit = hit) else y })) }
            move = null
        }, { move = null }, hotels = hotel, initial = name)
    }
}

/** Un hotel letto male si corregge qui, prima di salvarlo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BedDialog(start: Draft.Hotel, save: (Draft.Hotel) -> Unit, close: () -> Unit) {
    val ctx = LocalContext.current; var h by remember { mutableStateOf(start) }; val a = h.checkIn; val b = h.checkOut; val wrong = (a == null) != (b == null) || a != null && b != null && b <= a
    WriteDialog(close, { TextButton({ save(h.copy(name = h.name.trim(), address = h.address.trim())) }, enabled = h.name.isNotBlank() && !wrong) { Text("Fatto") } }, dismissButton = { TextButton(close) { Text("Annulla") } }, title = { Text("Correggi l'hotel") }, containerColor = sheet(), shape = PanelShape, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(h.name, { h = h.copy(name = it.take(120)) }, Modifier.fillMaxWidth(), label = { Text("Nome") }, singleLine = true)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassButton({ ctx.pickDate(a ?: java.time.LocalDate.now(ZONE), null) { d -> h = h.copy(checkIn = d, checkOut = h.checkOut?.takeIf { it > d } ?: d.plusDays(1)) } }) { Text(a?.let { "Dal ${it.format(dayFormat)}" } ?: "Check-in") }
                GlassButton({ ctx.pickDate(b ?: (a ?: java.time.LocalDate.now(ZONE)).plusDays(1), null) { h = h.copy(checkOut = it) } }) { Text(b?.let { "Al ${it.format(dayFormat)}" } ?: "Check-out") }
            }
            if (wrong) Text("Il check-out deve essere dopo il check-in.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(h.address, { h = h.copy(address = it.take(200)) }, Modifier.fillMaxWidth(), label = { Text("Indirizzo o città") }, maxLines = 3)
            OutlinedTextField(h.booking, { h = h.copy(booking = it.take(300)) }, Modifier.fillMaxWidth(), label = { Text("Codice e note") }, maxLines = 4)
        }
    })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Found(on: Boolean, check: (Boolean) -> Unit, title: String, lines: List<String>, hit: Finder.Hit?, busy: Boolean, missing: String, edit: (() -> Unit)? = null, change: () -> Unit) = GlassCard {
    val ctx = LocalContext.current
    Row(Modifier.padding(start = 2.dp, end = 12.dp, top = 6.dp, bottom = 4.dp)) {
        Checkbox(on, check)
        Column(Modifier.weight(1f).padding(top = 8.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            lines.filter { it.isNotBlank() }.forEach { Small(it) }
            when {
                hit == null && busy -> Small("Cerco la posizione…")
                hit == null -> Text("⚠️ Posizione non trovata. $missing.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                !hit.sure -> Text("⚠️ Forse è ${hit.label}: controlla.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                else -> Text("📍 " + hit.label.ifBlank { "Posizione nota" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
            FlowRow {
                edit?.let { TextButton(it, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Correggi") } }
                TextButton(change, contentPadding = PaddingValues(horizontal = 6.dp)) { Text(if (hit == null) "Scegli la posizione" else "Cambia posizione") }
                hit?.let { h -> TextButton({ ctx.open("https://www.google.com/maps/search/?api=1&query=${h.pos.lat},${h.pos.lon}") }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Verifica su Maps") } }
            }
        }
    }
}