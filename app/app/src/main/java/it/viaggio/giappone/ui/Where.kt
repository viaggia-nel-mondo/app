package it.viaggio.giappone.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.core.*
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime

/** In grande la città dove si dorme quella notte, sotto l'alloggio. [big]: in cima al giorno; altrimenti nell'elenco dei giorni. */
@Composable
internal fun Whereabouts(vm: AppViewModel, d: LocalDate, big: Boolean, onMissing: (() -> Unit)? = null) {
    val trip = vm.trip ?: return; if (d !in trip.start..trip.end) return
    val bed = vm.bedOf(d); val last = if (d > trip.start) vm.bedOf(d.minusDays(1)) else null
    val names = remember(vm.townRound, bed, last) { bed?.let { Towns.of(it.pos) } to last?.let { Towns.of(it.pos) } }
    val town = names.first; val from = names.second
    val main = if (big) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium; val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().then(if (big) Modifier.padding(horizontal = 16.dp, vertical = 4.dp) else Modifier)) {
        when {
            bed != null -> {
                Text("📍 ${town ?: bed.name}", style = main, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val move = if (town != null && from != null && from != town) "Arrivi da $from" else null
                Text(listOfNotNull(move, "🏨 ${bed.name}".takeIf { town != null }).joinToString("  ·  ").ifEmpty { "Dormi qui" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = soft)
            }
            d == trip.end -> { Text("📍 " + (from ?: last?.name ?: vm.active.town?.name)?.let { "Riparti da $it" }.orEmpty().ifEmpty { "Ultimo giorno" }, style = main, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("Ultimo giorno", style = MaterialTheme.typography.bodySmall, color = soft) }
            else -> {
                // Senza alloggio la giornata parte dal centro della città scelta.
                vm.active.town?.let { Text("📍 ${it.name}", style = main, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Text("🏨 Nessun alloggio per questa notte" + if (onMissing != null) ": tocca per aggiungerlo" else "", Modifier.then(if (onMissing != null) Modifier.clickable(onClick = onMissing) else Modifier).padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = soft)
            }
        }
    }
}

/** Il giorno è già preso da un impegno come un parco a tema. */
@Composable
internal fun WholeCard(vm: AppViewModel, w: Whole.Day) = GlassCard { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    val more = remember(vm.stops.toList(), vm.day, vm.wishes, vm.tickets) { vm.extras(vm.day) }
    Text("🔒 Giornata intera: ${w.name}", fontWeight = FontWeight.SemiBold)
    Text(if (more.isEmpty()) "Questo giorno è bloccato: non ci metto altro, calcolo solo come andare e tornare." else "Nello stesso giorno ci sono anche: ${more.joinToString(", ") { it.name }}.", style = MaterialTheme.typography.bodySmall)
    if (more.isNotEmpty()) GlassButton({ vm.proposeDay(alone = true) }, enabled = !vm.planning && vm.making == null) { Text("Lascia solo ${w.name}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
} }

/** Svuota tutti i giorni dopo una conferma; dopo, il pulsante per ripensarci. */
@Composable
internal fun ResetDays(vm: AppViewModel) {
    var ask by remember { mutableStateOf(false) }; var too by remember(ask) { mutableStateOf(false) }; val firm = remember(ask) { if (ask) vm.lockedAhead() else 0 }
    val full = remember(vm.day, vm.stops.size, vm.plan, vm.making, vm.made, vm.wiped, vm.canUndoMake) { vm.daysAhead() }
    if (vm.wiped && vm.canUndoMake) GlassCard { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("✓ Giorni azzerati", fontWeight = FontWeight.SemiBold)
        Text("Alloggi, prenotazioni, biglietti e impostazioni sono rimasti. Puoi tornare indietro finché non chiudi l'app.", style = MaterialTheme.typography.bodySmall)
        GlassButton({ vm.undoMake() }) { Text("Rimetti i giorni di prima") }
    } }
    else if (full > 0 && vm.making == null) GlassButton({ ask = true }, Modifier.fillMaxWidth()) { Text("↺ Azzera i giorni") }
    if (ask) AlertDialog({ ask = false }, { TextButton({ val all = too; ask = false; vm.resetDays(all) }) { Text("Azzera") } }, dismissButton = { TextButton({ ask = false }) { Text("Annulla") } }, containerColor = sheet(), shape = PanelShape,
        title = { Text("Azzerare tutti i giorni?") }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Tolgo le tappe e gli orari da ${if (full == 1) "1 giorno" else "$full giorni"}, così posso proporti un itinerario nuovo.\n\nRestano: date, alloggi, prenotazioni, desideri, biglietti, gusti e impostazioni." + if (firm == 0 || too) "" else if (firm == 1) " Resta anche la tappa bloccata 🔒." else " Restano anche le $firm tappe bloccate 🔒.")
            if (firm > 0) Row(Modifier.fillMaxWidth().clickable { too = !too }, verticalAlignment = Alignment.CenterVertically) { Checkbox(too, null, Modifier.padding(end = 10.dp, top = 6.dp, bottom = 6.dp)); Text(if (firm == 1) "Togli anche la tappa bloccata" else "Togli anche le tappe bloccate") }
        } })
}

/** I ristoranti e i bar vicino a dove si è a quell'ora. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FoodSheet(vm: AppViewModel, at: LatLon, near: String, d: LocalDate, time: LocalTime, onOpen: (Place) -> Unit, add: ((Place) -> Unit)?, out: Place? = null, close: () -> Unit) {
    val ctx = LocalContext.current; var all by remember { mutableStateOf<List<Place>?>(null) }; var error by remember { mutableStateOf<String?>(null) }; var bar by remember { mutableStateOf(time.hour in 15..17 || time.hour >= 22) }; var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(at, round) { error = null; try { all = vm.foodNear(at, d, time) } catch (e: IOException) { error = e.message ?: "Non riesco a cercare i locali." } }
    WhitePanel(close) { Column(Modifier.padding(horizontal = 16.dp)) {
        Text(if (out != null) "Al posto di ${out.name}" else "Dove mangiare o bere", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text("A piedi da $near, verso le $time", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { GlassChip(!bar, { bar = false }) { Text("🍽️ Ristoranti") }; GlassChip(bar, { bar = true }) { Text("☕ Bar e caffè") } }
        // Un locale che è già nella giornata non serve proporlo.
        val l = all?.filter { (it.cat == Cat.BAR) == bar && vm.stops.none { s -> s.id == it.id } }
        LazyColumn(Modifier.fillMaxWidth().heightIn(min = 220.dp, max = 520.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
            item { Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Prima quelli aperti a quell'ora, poi i più vicini. Le mappe libere non hanno i voti: quelli sono su Google Maps.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                TextButton({ ctx.open("https://www.google.com/maps/search/" + (if (bar) "bar" else "ristoranti") + "/@%.5f,%.5f,16z".format(java.util.Locale.US, at.lat, at.lon)) }) { Text("Voti") }
            } }
            if (error != null) item { ErrorCard(error!!) { round++ } } else if (l == null) item { Busy("Cerco i locali…") } else if (l.isEmpty()) item { InfoCard("Qui vicino non ne trovo sulle mappe. Prova con Google Maps.") }
            else items(l, key = { it.id }) { p ->
                val open = remember(p) { Food.open(p, d, time) }
                Option(p, listOfNotNull(Geo.distanceText(Geo.km(at, p.pos)), open?.let { if (it) "aperto alle $time" else "chiuso alle $time" }, p.description), { onOpen(p) }, if (add != null) ({ add(p); close() }) else null)
            }
        }
    } }
}

/** Un luogo da scegliere in un elenco: un tocco sulla riga lo apre, "Scegli" lo prende. */
@Composable
private fun Option(p: Place, about: List<String>, onOpen: () -> Unit, pick: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        PlaceThumb(p, 40.dp); Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(about.joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (pick != null) TextButton(pick) { Text("Scegli") }
    }
    Split(50.dp)
}

/** Che cosa mettere al posto di una tappa che non piace: le altre del giorno restano come sono. [eat]: al suo posto si vuole mangiare. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SwapSheet(vm: AppViewModel, old: Place, onOpen: (Place) -> Unit, explore: () -> Unit, eat: () -> Unit, close: () -> Unit) {
    // Chi cambia un negozio particolare di solito ne vuole un altro. Il genere della tappa sta comunque per primo, senza scorrere la fila.
    val first = remember(old.id) { Want(niche = Niche.has(old)) }; val kinds = remember(old.id) { (Taste.choices.map { Want(it) } + Want(niche = true)).sortedByDescending { if (it == first) 2 else if (it.ok(old)) 1 else 0 } }
    var want by remember { mutableStateOf(first) }; var wide by remember { mutableStateOf(false) }; var round by remember { mutableIntStateOf(0) }
    var found by remember { mutableStateOf<AppViewModel.Others?>(null) }; val land = remember(old.id) { Land.of(old.pos) }
    LaunchedEffect(old.id, want, wide, round) { vm.instead(old, want, wide, found?.list.orEmpty()) { found = it } }
    fun pick(w: Want) { if (w != want) { want = w; wide = false; found = null } }
    WhitePanel(close) { Column(Modifier.padding(horizontal = 16.dp)) {
        Text("Al posto di ${old.name}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("Cambia solo questa tappa, le altre restano. Sono luoghi che stanno nella giornata e che non hai già in altri giorni.", style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassChip(want.any, { pick(Want()) }) { Text("Tutti") }
            kinds.forEach { w -> GlassChip(want == w, { pick(w) }) { Text(w.cat?.let { c -> "${c.icon(land)} ${c.title(land)}" } ?: "${Niche.EMOJI} ${Niche.LABEL}") } }
            GlassAction(eat, { Text("🍽️ Mangiare e bere") })
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(min = 220.dp, max = 520.dp), contentPadding = PaddingValues(top = 6.dp, bottom = 20.dp)) {
            val f = found; val l = f?.list.orEmpty()
            if (l.isEmpty()) item {
                if (f == null || f.busy) Busy(if (want.any) "Cerco altri luoghi qui vicino…" else "Cerco qui vicino…")
                else if (f.trouble != null) ErrorCard(f.trouble) { round++ }
                else InfoCard(if (want.any) "Qui vicino non trovo altro che ci stia in questa giornata." else "Qui vicino non ne trovo che ci stiano in questa giornata. Prova un altro genere.")
            }
            items(l, key = { it.id }) { p -> Option(p, listOfNotNull("⛔ chiuso quel giorno".takeIf { f != null && p.id in f.shut }, p.description ?: p.cat.title(land), "a ${Geo.distanceText(Geo.km(old.pos, p.pos))}"), { onOpen(p) }) { vm.swap(old, p); close() } }
            // I luoghi già noti si vedono e si scelgono subito: gli altri arrivano qui sotto, senza spostare quelli sopra.
            if (f != null && l.isNotEmpty()) item("altri") { if (f.busy) Busy("Ne cerco altri…") else if (f.trouble != null) ErrorCard(f.trouble) { round++ } else if (!wide) TextButton({ wide = true }) { Text("Cercane altri") } }
            item("azioni") { FlowRow { TextButton({ vm.removeAndRecompute(old); close() }) { Text("Toglila e basta") }; TextButton(explore) { Text("Cerco io sulla mappa") } } }
        }
    } }
}
/** Manda un luogo a chi viaggia con te: un file che si apre in quest'app, oppure un messaggio per chiunque. */
@Composable
internal fun SendPlace(p: Place, close: () -> Unit) {
    val ctx = LocalContext.current; var note by remember { mutableStateOf(if (p.cat.food) "Guarda, ho trovato questo locale!" else "Guarda che posto!") }
    WriteDialog(close, { Button({ ctx.sendTip(Tip(p, note.trim())); close() }) { Text("A chi ha quest'app") } }, dismissButton = { TextButton({ ctx.sendText("${note.trim()}\n${p.name}\n${mapsPlace(p)}".trim()); close() }) { Text("Messaggio con link") } }, containerColor = sheet(), shape = PanelShape,
        title = { Text("Manda ${p.name}") }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(note, { note = it.take(Tip.NOTE) }, Modifier.fillMaxWidth(), label = { Text("Due parole") }, maxLines = 4)
            Text("Scegli tu dove mandarlo, per esempio WhatsApp. \"A chi ha quest'app\" manda un file: chi lo tocca vede il luogo e può salvarlo nel suo viaggio. Dentro ci sono solo il luogo e quello che scrivi qui.", style = MaterialTheme.typography.bodySmall)
        } })
}
internal fun Context.sendText(s: String) = choose(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s))
private fun Context.sendTip(t: Tip) = sendFile(t.place.name, t.text().toByteArray(), listOf(t.note, t.place.name).filter { it.isNotBlank() }.joinToString("\n"))
/** L'invito a un viaggio condiviso: un file che legge solo quest'app e un messaggio con cui si entra lo stesso, se il file non si apre. */
internal fun Context.sendInvite(i: Invite) = sendFile("Invito ${i.title}", Sealed.close(i.text().toByteArray()), i.message())
internal fun Context.sendTour(t: SharedTour) = sendFile(t.title, t.text().toByteArray(), "🗺️ ${t.title}: ${t.size}. Si apre con l'app Viaggia nel mondo.")
/** Un file che si apre in quest'app, con due parole di accompagnamento. */
private fun Context.sendFile(name: String, data: ByteArray, words: String) {
    val uri = try {
        val dir = File(cacheDir, "luoghi").apply { deleteRecursively(); mkdirs() }
        val f = File(dir, name.map { if (it.isLetterOrDigit() || it == ' ') it else '-' }.joinToString("").trim().take(40).ifEmpty { "viaggio" } + ".viaggio"); f.writeBytes(data)
        FileProvider.getUriForFile(this, "$packageName.files", f)
    } catch (_: IOException) { Toast.makeText(this, "Non riesco a preparare il file", Toast.LENGTH_LONG).show(); return }
    choose(Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_TEXT, words).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(null, uri) })
}
private fun Context.choose(i: Intent) = try { startActivity(Intent.createChooser(i, "Manda con").putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, it.viaggio.giappone.AppActivity::class.java)))) } catch (_: ActivityNotFoundException) { Toast.makeText(this, "Nessuna app per mandare messaggi", Toast.LENGTH_LONG).show() }

/** Il luogo ricevuto da un compagno. */
@Composable
internal fun TipDialog(vm: AppViewModel, t: Tip) {
    val ctx = LocalContext.current; val near = remember(t) { vm.lodgings.minByOrNull { Geo.km(it.pos, t.place.pos) }?.let { "A ${Geo.distanceText(Geo.km(it.pos, t.place.pos))} da ${it.name}" } }
    AlertDialog({ vm.tip = null }, { TextButton({ vm.keepTip(t) }) { Text("💛 Salva nel viaggio") } }, dismissButton = { TextButton({ vm.tip = null }) { Text("Chiudi") } }, containerColor = sheet(), shape = PanelShape,
        title = { Text("Ti hanno mandato un luogo") }, text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (t.note.isNotBlank()) InfoCard("💬 ${t.note}")
            Text("${t.place.cat.icon(Land.of(t.place.pos))} ${t.place.name}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            listOfNotNull(t.place.description, near).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            TextButton({ ctx.open(mapsPlace(t.place)) }, contentPadding = PaddingValues(0.dp)) { Text("Guardalo su Google Maps") }
            if (vm.openBoxes.size > 1) Text("Va nel viaggio: ${vm.boxTitle()}.", style = MaterialTheme.typography.bodySmall)
        } })
}
