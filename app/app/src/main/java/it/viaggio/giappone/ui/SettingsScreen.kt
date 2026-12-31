package it.viaggio.giappone.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.viaggio.giappone.Alerts
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.BuildConfig
import it.viaggio.giappone.core.Notices
import it.viaggio.giappone.core.TicketKind
import java.time.LocalDate

private fun LazyListScope.group(title: String, content: @Composable ColumnScope.() -> Unit) = item(title) {
    if (LocalFlat.current?.dots == true) Row(Modifier.padding(start = 6.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).background(MaterialTheme.colorScheme.secondary, CircleShape)); Spacer(Modifier.width(8.dp))
        Text(title.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else Text(title, Modifier.padding(start = 6.dp, top = 10.dp, bottom = 6.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.SemiBold)
    GlassCard { Column(Modifier.padding(vertical = 4.dp), content = content) }
}
@Composable private fun Rule() = HorizontalDivider(Modifier.padding(horizontal = 14.dp))

/** Una riga che apre qualcosa. */
@Composable
private fun Line(icon: String, title: String, text: String?, danger: Boolean = false, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(icon, Modifier.width(wide(34)), fontSize = 20.sp)
    Column(Modifier.weight(1f)) {
        Text(title, fontWeight = FontWeight.Medium, color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified)
        text?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    Text("›", Modifier.padding(start = 8.dp), fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
@Composable
private fun Toggle(icon: String, title: String, text: String, on: Boolean, change: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = change).heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(icon, Modifier.width(wide(34)), fontSize = 20.sp)
    Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.Medium); Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    Switch(on, null, Modifier.padding(start = 10.dp))
}

/** Anteprima di un tema: si sceglie guardando, non leggendo. */
@Composable
private fun RowScope.Look(name: String, id: String, vm: AppViewModel) { val chosen = vm.look == id; val black = id == "nero"; val minimal = id != "glass"; val ink = if (black) Color(0xFFF2F2F0) else if (minimal) Color(0xFF111111) else Ink; val choose = { vm.chooseTheme(id) }
    Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).selectable(chosen, role = Role.RadioButton, onClick = choose).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    val back = if (minimal) Modifier.background(if (black) Color.Black else Color(0xFFEBEBE8)) else Modifier.background(Brush.linearGradient(listOf(Color(0xFFF7B5C4), Color(0xFFB9C9F2), Color(0xFFFFD9AC))))
    Column(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(16.dp)).then(back).border(if (chosen) 2.5.dp else 1.dp, if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = .4f), RoundedCornerShape(16.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val size = with(androidx.compose.ui.platform.LocalDensity.current) { 24.dp.toSp() }
        Text("18:45", fontSize = size, lineHeight = size * 1.08f, fontFamily = if (minimal) Dots else null, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, softWrap = false)
        val card = if (minimal) Modifier.background(if (black) Color(0xFF303033) else Color.White) else Modifier.background(Color.White.copy(alpha = .6f))
        Row(Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(8.dp)).then(card).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).background(if (minimal) Color(0xFFCB161E) else Vermilion, CircleShape)); Spacer(Modifier.width(6.dp)); Box(Modifier.weight(1f).height(5.dp).background(ink.copy(alpha = .3f), CircleShape))
        }
    }
    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(chosen, null, Modifier.padding(4.dp)); FitText(name, MaterialTheme.typography.bodyMedium, FontWeight.Medium) }
} }

@Composable
fun SettingsScreen(vm: AppViewModel, openOffline: () -> Unit, openReleases: () -> Unit, openPrivacy: () -> Unit, openErase: () -> Unit, openTrip: () -> Unit, openHelp: () -> Unit, close: () -> Unit) {
    val ctx = LocalContext.current; val save = rememberBackupSaver(vm); val restore = rememberBackupReader(vm)
    val auto = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { it?.let(vm::keepCopy) }
    var mail by rememberSaveable { mutableStateOf(false) }; var more by rememberSaveable { mutableStateOf(false) }
    FullPage("Impostazioni", null, close, { Button(close, Modifier.weight(1f)) { Text("Fatto") } }) {
        group("Aspetto") {
            Row(Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Look("Glass", "glass", vm); Look("Minimal", "minimal", vm); Look("Nero", "nero", vm)
            }
            Text("Uscendo cambia anche il logo dell'app. Se sparisce dalla schermata Home lo ritrovi nell'elenco delle app: trascinalo di nuovo lì.", Modifier.padding(horizontal = 14.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Rule()
            Toggle("☀️", "Modalità Sole", "Testi più marcati e schermo alla massima luminosità, per leggere all'aperto. Copre il tema scelto e consuma più batteria.", vm.sun) { vm.toggleSun() }
        }
        group("I tuoi viaggi") {
            TripsList(vm, openTrip)
            Rule()
            if (vm.canShare) { Line("👥", "Ho ricevuto un invito", "Entra nel viaggio di chi ti ha invitato: resta uguale su tutti e due i telefoni") { vm.showJoin = true }; Rule() }
            Line("🏅", "Medaglie e posti visti", vm.album?.takeIf { it.regions.isNotEmpty() || it.places.isNotEmpty() }?.let(::albumLine) ?: "Quanto hai visto di ogni paese") { vm.showMedals = true }
        }
        group("Notifiche") { NoticeSettings(vm) { close(); vm.showAdvance = true } }
        group("Il tuo account") { Account(vm) }
        group("Collegamenti") {
            Line("🧳", "Aggiungi le prenotazioni", "Hotel, voli, treni e ingressi, dagli screenshot o a mano") { close(); vm.showAdd = true }
            if (!BuildConfig.PLAY) {
                Rule()
                Line("📧", "Cerca le prenotazioni nella posta", mailNames(vm).ifEmpty { null }?.let { "Hotel, voli e biglietti in ${it.joinToString(" e ")}" } ?: "Trova hotel, voli e biglietti nelle mail di conferma, con l'account qui sopra") { mail = !mail }
            }
            if (mail) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                vm.reading?.let { Busy(it); TextButton({ vm.stopReading() }) { Text("Annulla") } }
                vm.readError?.let { ErrorCard(it) }
                MailSearch(vm, false)
            }
            Rule()
            Line("📍", "Liste di Google Maps", "Porta qui i luoghi che hai già salvato") { close(); vm.importMaps = true; vm.showImport = true }
        }
        group("I tuoi dati") {
            Toggle("🔄", "Copia sempre aggiornata", when {
                vm.copyUri == null -> "Scegli un file, anche su Google Drive: lasciando l'app si aggiorna da solo con viaggi e biglietti."
                vm.copyFailed -> "L'ultimo aggiornamento non è riuscito. Spegni e riaccendi per scegliere di nuovo il file."
                else -> vm.lastBackup?.let { "Ultimo aggiornamento: $it. Segue ciò che c'è nell'app: se cancelli un viaggio sparisce anche da qui." } ?: "Accesa"
            }, vm.copyUri != null) { on -> if (!on) vm.keepCopy(null) else try { auto.launch("copia-automatica.viaggio") } catch (_: android.content.ActivityNotFoundException) { Toast.makeText(ctx, "Manca l'app File di Android", Toast.LENGTH_LONG).show() } }
            Rule()
            Line("💾", "Salva una copia adesso", if (!vm.somethingToSave) "Non c'è ancora nulla da salvare" else vm.lastBackup?.let { "Ultima copia: $it" } ?: "Non hai ancora una copia") { if (vm.somethingToSave) save() }
            Rule()
            Line("📂", "Ripristina da una copia", "I viaggi della copia si aggiungono a quelli che hai") { restore() }
            Rule()
            Line("📥", "Uso senza internet", "Mappe, luoghi e ultimi rientri salvati sul telefono") { openOffline() }
            Rule()
            Line("🔒", "Privacy", "Cosa resta sul telefono, cosa esce e verso chi") { openPrivacy() }
            Rule()
            Line("🗑️", "Cancella i dati dei viaggi", "Prima vedi cosa sparisce e devi confermare", danger = true) { openErase() }
        }
        group("App") {
            Line("👋", "Come funziona", "Cosa fa ogni pulsante e da dove cominciare") { openHelp() }
            Rule()
            Line("📋", "Versioni e novità", "Hai la ${BuildConfig.VERSION_NAME}") { openReleases() }
            Rule()
            if (BuildConfig.CONTACT.isNotEmpty()) { Line("✉️", "Scrivici", "Un problema, un'idea o una domanda. Si apre la tua app di posta") { ctx.writeUs() }; Rule() }
            Line("📚", "Fonti e licenze", "Da dove vengono mappe, orari e loghi") { more = !more }
            if (more) Sources()
        }
    }
}

/** Un interruttore per ogni tipo di avviso. Il permesso di Android si chiede quando se ne accende uno. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoticeSettings(vm: AppViewModel, openAdvance: () -> Unit) {
    val ctx = LocalContext.current
    // Tornando dalle impostazioni di Android si rilegge tutto.
    var look by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { look++; onPauseOrDispose {} }
    val allowed = remember(look) { Alerts.allowed(ctx) }
    fun muted(c: String) = allowed && Alerts.muted(ctx, c)
    val blocked = "Spento nelle impostazioni di Android: riaccendilo da \"Suono e vibrazione\"."
    val askMove = rememberAlertPermission { look++; vm.chooseAlerts(true) }; val askCheck = rememberAlertPermission { look++; vm.chooseCheckIn(true) }; val askOnly = rememberAlertPermission { look++ }; val askTrial = rememberAlertPermission { look++; Alerts.trial(ctx) }
    val flights = vm.tickets.count { it.kind == TicketKind.VOLO && it.remind }; val sales = vm.picks.values.count { it.remind && !it.hidden }
    if (!allowed && (vm.alerts || vm.checkAll || flights > 0 || sales > 0)) { Line("⚠️", "Android blocca le notifiche", "Tocca per riaccenderle: finché sono bloccate non arriva nessun avviso.", danger = true) { askOnly() }; Rule() }
    if (allowed && (vm.alerts || vm.checkAll || flights > 0 || sales > 0) && !Alerts.punctual(ctx)) { Line("⏱️", "Avvisi puntuali", "Android può ritardarli di qualche minuto. Tocca e consenti le sveglie a quest'app.") { Alerts.askPunctual(ctx) }; Rule() }
    Toggle("🚆", "È ora di muoversi", if (look > 0 && vm.alerts && muted(Alerts.MOVE)) blocked else "Prima di ogni partenza calcolata. Per treni, voli e ingressi con biglietto l'avviso arriva sempre almeno 45 minuti prima.", vm.alerts && allowed) { if (it) askMove() else vm.chooseAlerts(false) }
    if (vm.alerts && allowed) FlowRow(Modifier.padding(start = 48.dp, end = 14.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Minuti di anticipo", Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Notices.leads.forEach { n -> GlassChip(vm.alertLead == n, { vm.chooseLead(n) }) { Text("$n") } }
    }
    Rule()
    Toggle("🛫", "Check-in dei voli", when {
        look > 0 && vm.checkAll && muted(Alerts.CHECK) -> blocked
        vm.checkAll -> "Quando apre il check-in di ogni volo, anche di quelli che aggiungerai."
        flights > 0 -> if (flights == 1) "Acceso solo per un volo. Accendi qui per averlo su tutti." else "Acceso solo per $flights voli. Accendi qui per averlo su tutti."
        else -> "Ti avviso quando apre il check-in di ogni volo."
    }, vm.checkAll && allowed) { if (it) askCheck() else vm.chooseCheckIn(false) }
    if (vm.japanBox != null) {
        Rule()
        Line("🎟️", "Prenotazioni che aprono", if (sales > 0) "Attivi: $sales. Tocca per cambiarli." else "Musei e parchi che vanno a ruba: scegli per quali essere avvisato.") { openAdvance() }
    }
    Rule()
    Line("🔊", "Suono e vibrazione", "Si scelgono nelle impostazioni di Android, tipo per tipo") { Alerts.settings(ctx) }
    Rule()
    val next by produceState<String?>(null, look, vm.alerts, vm.alertLead, vm.checkAll, vm.tickets, vm.picks) {
        value = vm.nextNotice()?.let { n -> val t = n.at.atZone(java.time.ZoneId.systemDefault()); val d = t.toLocalDate(); val today = LocalDate.now()
            "Prossimo avviso ${if (d == today) "oggi" else if (d == today.plusDays(1)) "domani" else d.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", java.util.Locale.ITALIAN))} alle ${t.toLocalTime().toString().take(5)}: ${n.title}" } ?: "Per ora non c'è nessun avviso in arrivo."
    }
    Line("📨", "Manda una notifica di prova", next) { askTrial() }
}

@Composable
private fun Sources() = Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val ctx = LocalContext.current
    Text("Fonti: © OpenStreetMap (licenza ODbL, anche per l'elenco dei luoghi famosi), OpenMapTiles, OpenFreeMap, Transitous, Photon, Wikidata, OurAirports, Wikimedia Commons, Open-Meteo, adsb.lol (licenza ODbL) e adsb.fi, 国土地理院 (GSI). Regole dei check-in dai siti delle compagnie, controllate il ${it.viaggio.giappone.core.CheckIn.CHECKED}. Cambi da exchangerate.fun (dal vivo) e da Frankfurter, frankfurter.dev (ufficiali). Numeri di emergenza da Wikidata, libphonenumber e fonti ufficiali; ambasciate e consolati dai siti del Ministero degli Esteri, controllati il 28/12/2026. Loghi delle compagnie da Wikimedia Commons: i marchi restano dei loro proprietari. Confini delle regioni da Natural Earth (pubblico dominio). Carattere Doto con licenza OFL. Anche i marchi di Google, Microsoft e Apple sono dei loro proprietari e indicano solo con quale account si entra. L'app non è collegata a Google, Microsoft, Apple, Nothing o alle compagnie dei biglietti.", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall)
    var logos by remember { mutableStateOf(false) }
    Row { TextButton({ ctx.open("https://transitous.org/sources/") }) { Text("Fonti degli orari") }; TextButton({ logos = true }) { Text("Autori dei loghi") } }
    if (logos) AlertDialog({ logos = false }, { TextButton({ logos = false }) { Text("Chiudi") } }, title = { Text("Loghi delle compagnie") }, containerColor = sheet(), text = {
        val l = remember { Logos.all(ctx).values.sortedBy { it.name } }
        LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("Da Wikimedia Commons, solo rimpiccioliti e ritagliati. Servono a riconoscere la compagnia: l'app non è collegata a nessuna di loro.", style = MaterialTheme.typography.bodySmall) }
            items(l.size) { i -> val x = l[i]; Column(Modifier.clickable { ctx.open("https://commons.wikimedia.org/wiki/File:" + android.net.Uri.encode(x.file)) }) { Text("${x.code} · ${x.name}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium); Text(listOf(x.licence, x.author).filter { it.isNotBlank() }.joinToString(", "), style = MaterialTheme.typography.bodySmall) } }
        }
    })
}
