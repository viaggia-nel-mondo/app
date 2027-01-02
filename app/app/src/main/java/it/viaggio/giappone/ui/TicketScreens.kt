package it.viaggio.giappone.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Size
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.core.*
import it.viaggio.giappone.net.Barcodes
import it.viaggio.giappone.net.TicketFiles
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.material.icons.filled.Add
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import java.time.Instant
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext


private fun colours(k: TicketKind) = when (k) {
    TicketKind.VOLO -> listOf(Color(0xFF1F4E8C), Color(0xFF16305C)); TicketKind.TRENO -> listOf(Color(0xFFB03028), Color(0xFF7A1B1B))
    TicketKind.EVENTO -> listOf(Color(0xFF6A3F8F), Color(0xFF43265F)); TicketKind.ALTRO -> listOf(Color(0xFF35614A), Color(0xFF1F3F2F))
}

/** Un biglietto come nel portafoglio: la tratta grande, sotto ciò che si cerca con il treno in arrivo. [legs]: un viaggio con scali in una scheda sola, dalla prima partenza all'ultimo arrivo. */
@Composable
fun TicketCard(t: Ticket, legs: List<Ticket> = listOf(t), onClick: (() -> Unit)?) {
    val flat = LocalFlat.current; val shape = RoundedCornerShape(20.dp); val last = legs.last()
    // Nel Minimal nero pieno, al sole tinte piene: niente sfumature.
    val back = if (flat == null) Modifier.background(Brush.linearGradient(colours(t.kind))) else Modifier.background(if (flat.dots) flat.chosen else colours(t.kind)[1])
    CompositionLocalProvider(LocalContentColor provides if (flat?.dots == true) flat.onChosen else Color.White) {
        Column(Modifier.fillMaxWidth().clip(shape).then(back).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (t.kind == TicketKind.VOLO) AirlineLogo(t.number, tint = flat?.dots != true)
                Text((if (t.kind == TicketKind.VOLO) "" else "${t.kind.emoji} ") + listOf(if (t.kind == TicketKind.VOLO || t.kind == TicketKind.TRENO) t.number.ifBlank { t.kind.label } else t.kind.label, if (t.kind == TicketKind.VOLO && t.way != Way.INTERNO) t.way.label else "").filter { it.isNotBlank() }.joinToString(" · "), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t.date?.format(dayFormat) ?: "Senza data", style = MaterialTheme.typography.labelLarge)
            }
            if (t.kind == TicketKind.VOLO || t.kind == TicketKind.TRENO) Row(verticalAlignment = Alignment.Top) {
                End(t.fromCode.takeIf { t.kind == TicketKind.VOLO }, t.fromText, t.time, "", Alignment.Start)
                Text(if (t.kind == TicketKind.VOLO) "✈" else "→", Modifier.padding(horizontal = 8.dp, vertical = 4.dp), fontSize = 20.sp)
                val later = t.date?.let { d -> last.arrDate?.let { ChronoUnit.DAYS.between(d, it) } } ?: 0
                End(last.toCode.takeIf { t.kind == TicketKind.VOLO }, last.toText, last.arrTime, if (later > 0) " +$later" else if (later < 0) " $later" else "", Alignment.End)
            } else {
                Text(t.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (t.from.isNotBlank() && !t.from.equals(t.name, true)) Text(t.from, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                t.time?.let { Text("Alle $it", style = MaterialTheme.typography.titleMedium) }
            }
            val foot = if (legs.size > 1) (if (legs.size == 2) "1 scalo: " else "${legs.size - 1} scali: ") + legs.dropLast(1).joinToString(", ") { it.toText } else listOf(t.brief, t.holder).filter { it.isNotBlank() }.joinToString("  ·  ")
            if (foot.isNotEmpty()) Text(foot, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
@Composable
private fun RowScope.End(code: String?, name: String, time: LocalTime?, extra: String, side: Alignment.Horizontal) = Column(Modifier.weight(1f), horizontalAlignment = side) {
    val a = if (side == Alignment.End) TextAlign.End else TextAlign.Start
    if (!code.isNullOrBlank()) Text(code, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    Text(name.ifBlank { "?" }, style = if (code.isNullOrBlank()) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall, fontWeight = if (code.isNullOrBlank()) FontWeight.SemiBold else null, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = a)
    time?.let { Text("$it$extra", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
}

/**
 * La pagina dei biglietti nella barra in basso: in alto le rotte sulla mappa, sotto una scheda che si trascina con i viaggi.
 * Senza voli, o senza rete, la mappa non serve e resta solo l'elenco.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TicketsTab(vm: AppViewModel, openSettings: () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val board = board(vm); var old by rememberSaveable { mutableStateOf(false) }; if (old && board.gone.isEmpty()) old = false
    val shown = (if (old) board.gone else board.next).mapNotNull { it.legs.takeIf { l -> l.size > 1 || l[0].start != null && l[0].end != null } }
    val back = LocalFlat.current?.back ?: Color(0xFFFBF4F0); 
    val some = board.next.isNotEmpty() || board.gone.isNotEmpty(); val two = maxWidth >= 640.dp && maxWidth > maxHeight * .95f
    val page: @Composable (Modifier) -> Unit = { m ->
        Box(m) {
            Column(Modifier.fillMaxSize()) {
                Header("Biglietti", if (!vm.online) "📴 Senza internet: i biglietti ci sono tutti" else if (vm.openBoxes.size > 1) vm.boxTitle() else null) {
                    if (some) FilledIconButton({ vm.showAdd = true }, Modifier.spot("aggiungi"), colors = IconButtonDefaults.filledIconButtonColors(MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.onSecondary)) { Icon(Icons.Default.Add, "Aggiungi una prenotazione") }
                    IconButton(openSettings) { Icon(Icons.Default.Settings, "Impostazioni") } }
                val list = ticketList(vm, board, old, { old = it }, !some, back)
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 12.dp + LocalBarSpace.current), verticalArrangement = Arrangement.spacedBy(10.dp)) { list() }
            }
        }
    }
    if (shown.isEmpty() || !vm.online) Box(Modifier.fillMaxSize().statusBarsPadding(), Alignment.TopCenter) { page(Modifier.widthIn(max = 720.dp).fillMaxSize()) }
    else if (two) Row(Modifier.fillMaxSize().statusBarsPadding()) {
        page(Modifier.weight(.48f).fillMaxHeight())
        FlightMap(Modifier.weight(.52f).fillMaxHeight().padding(start = 4.dp, end = 12.dp, top = 12.dp, bottom = LocalBarSpace.current + 4.dp).clip(PanelShape), shown)
    } else {
        val dp = LocalDensity.current; val bar = WindowInsets.statusBars.getTop(dp); val low = constraints.maxHeight * .36f; val high = bar + with(dp) { 10.dp.toPx() }
        var top by rememberSaveable { mutableFloatStateOf(-1f) }; val at = if (top < 0) low else top.coerceIn(high, maxOf(high, low)); val now by rememberUpdatedState(at)
        // Scorrendo l'elenco la scheda prima sale fino in cima, e tornando all'inizio riscende e scopre la mappa.
        val link = remember(low, high) { object : NestedScrollConnection {
            fun move(y: Float): Float { val n = (now + y).coerceIn(high, maxOf(high, low)); val d = n - now; top = n; return d }
            override fun onPreScroll(available: Offset, source: NestedScrollSource) = if (available.y < 0 && now > high) Offset(0f, move(available.y)) else Offset.Zero
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = if (available.y > 0 && now < low) Offset(0f, move(available.y)) else Offset.Zero
        } }
        val over = 28.dp
        FlightMap(Modifier.fillMaxWidth().height(with(dp) { low.toDp() } + over), shown, with(dp) { bar.toDp() } + 6.dp, over)
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(back.copy(alpha = .6f)))
        Column(Modifier.layout { m, c -> val h = (c.maxHeight - at.toInt()).coerceAtLeast(0); val p = m.measure(c.copy(minHeight = h, maxHeight = h)); layout(p.width, c.maxHeight) { p.place(0, at.toInt()) } }
            .shadow(12.dp, RoundedCornerShape(topStart = over, topEnd = over)).clip(RoundedCornerShape(topStart = over, topEnd = over)).background(back).nestedScroll(link)) {
            val pull = rememberDraggableState { link.move(it) }
            Box(Modifier.fillMaxWidth().draggable(pull, Orientation.Vertical).clickable(onClickLabel = if (at > high + 1) "Alza l'elenco" else "Mostra la mappa") { top = if (at > high + 1) high else low }.height(24.dp), Alignment.Center) { Box(Modifier.size(40.dp, 4.dp).background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp))) }
            page(Modifier.weight(1f).fillMaxWidth())
        }
    }

}

/** Gli stessi biglietti, aperti durante la preparazione del viaggio. */
@Composable
fun TicketsPage(vm: AppViewModel, close: () -> Unit) {
    val board = board(vm); var old by rememberSaveable { mutableStateOf(false) }; val list = ticketList(vm, board, old && board.gone.isNotEmpty(), { old = it }, true, LocalFlat.current?.back ?: Color(0xFFFBF4F0))
    FullPage("Biglietti", if (vm.openBoxes.size > 1) "Viaggio aperto: ${vm.boxTitle()}" else null, close, { Button(close, Modifier.weight(1f)) { Text("Chiudi") } }) { list() }
}

/** Ciò che si apre sopra ai biglietti: fotocamera, controllo dopo la lettura, biglietto scritto a mano. */
@Composable
fun TicketSheets(vm: AppViewModel) {
    val draft = vm.ticketDrafts.firstOrNull(); val e = vm.ticketEdit
    when {

        draft != null -> if (vm.ticketDrafts.size > 1) TicketsReview(vm) else key(draft.id) { TicketEditor(vm, draft, "Controlla il biglietto", true) { vm.dropDraft(draft) } }
        e != null -> TicketEditor(vm, e, "Nuovo biglietto", false) { vm.ticketEdit = null }
    }
}

@Composable private fun board(vm: AppViewModel): Board { val today = LocalDate.now(ZONE); return remember(vm.tickets.toList(), today) { Journey.board(vm.tickets, today) } }

internal class Adders(val images: () -> Unit, val files: () -> Unit, val camera: () -> Unit)
@Composable
internal fun adders(vm: AppViewModel): Adders {
    val ctx = LocalContext.current
    val images = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { if (it.isNotEmpty()) vm.openTickets(it) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) vm.openTickets(it) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) vm.ticketScan = true else Toast.makeText(ctx, "Senza fotocamera puoi scegliere una foto o uno screenshot", Toast.LENGTH_LONG).show() }
    return Adders({ images.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, { files.launch(arrayOf("application/pdf", "application/vnd.apple.pkpass", "application/octet-stream", "application/zip", "image/*")) },
        { if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) vm.ticketScan = true else camera.launch(Manifest.permission.CAMERA) })
}
@Composable
internal fun AddCard(vm: AppViewModel) = GlassCard { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Button({ vm.showAdd = true }, Modifier.fillMaxWidth()) { Text("+ Aggiungi le prenotazioni") }
    Text("Voli, treni, teatri, parchi e hotel: scegli gli screenshot tutti insieme, oppure scrivi a mano.", style = MaterialTheme.typography.bodySmall)
} }

@Composable
private fun ticketList(vm: AppViewModel, board: Board, old: Boolean, showOld: (Boolean) -> Unit, inline: Boolean, back: Color): LazyListScope.() -> Unit {
    var search by rememberSaveable { mutableStateOf(false) }; val now by produceState(Instant.now()) { while (true) { delay(60_000); value = Instant.now() } }
    val doubles = remember(vm.tickets.toList()) { val today = LocalDate.now(ZONE); Journey.doubles(vm.tickets.filter { !it.over(today) }) }
    if (search) FlightDialog({ search = false; vm.live = it }) { search = false }
    return {
        if (vm.ticketReading) item { Busy("Leggo il biglietto…") }
        vm.ticketError?.let { e -> item { ErrorCard(e) } }
        if (board.gone.isNotEmpty()) item("filtro") { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { GlassChip(!old, { showOld(false) }) { Text("Attivi ${board.next.size}") }; GlassChip(old, { showOld(true) }) { Text("Conclusi ${board.gone.size}") } } }
        if (!old) doubles.take(1).forEach { (a, b) -> item("doppio" + a.id + b.id) { DoubleCard(vm, a, b) } }
        (if (old) board.gone else board.next).forEach { e ->
            val t = e.legs[0]
            if (t.kind == TicketKind.VOLO && t.start != null && t.end != null) item("viaggio" + t.id) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text((t.date?.format(longDay) ?: "Senza data") + if (e.legs.size > 1) " · ${e.legs.size} voli" else "", Modifier.padding(start = 6.dp, top = 6.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    TripCard(vm, e.legs, { e.others[it.id].orEmpty() }, now, back)
                }
            } else item(t.id) { TicketCard(t) { vm.shownTicket = t.id } }
        }
        if (inline) item("aggiungi") { Box(Modifier.spot("aggiungi")) { AddCard(vm) } }
        if (!old) item("cerca") { TextButton({ search = true }) { Text("Segui un altro volo in diretta") } }
    }
}
private val longDay = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM yyyy", java.util.Locale.ITALIAN)
/** Più biglietti letti insieme: i voli in fila come un viaggio, ognuno con la foto da cui viene. */
@Composable
private fun TicketsReview(vm: AppViewModel) {
    var edit by remember { mutableStateOf<String?>(null) }; var quit by remember { mutableStateOf(false) }; val l = vm.ticketDrafts
    l.firstOrNull { it.id == edit }?.let { t -> return key(t.id) { TicketEditor(vm, t, "Correggi il biglietto", false, { vm.changeDraft(it) }) { edit = null } } }
    val good = l.filter(vm::ready); val chains = Journey.chains(good); val rest = good.filter { t -> chains.none { c -> t in c } }; val bad = l - good.toSet()
    FullPage("Controlla i biglietti", "Tocca un biglietto per correggerlo. Non salvo niente finché non confermi.", { quit = true }, {
        GlassButton({ quit = true }, Modifier.weight(1f)) { Text("Scarta") }
        val new = good.count { vm.savedAs(it) == null }
        Button({ vm.saveDrafts() }, Modifier.weight(1f), enabled = good.isNotEmpty()) { Text(if (new == 0 && good.isNotEmpty()) "Aggiorna" else if (new == good.size) "Salva $new" else if (new == 1) "Salva 1 nuovo" else "Salva $new nuovi") }
    }) {
        if (vm.openBoxes.size > 1) item { InfoCard("Vanno nel viaggio: ${vm.boxTitle()}. Per cambiarlo apri l'altro viaggio da Impostazioni.") }
        twice(vm)?.let { item("doppi") { InfoCard(it) } }
        if (good.isNotEmpty() && good.all { vm.savedAs(it) != null }) item("salvati") { InfoCard("Li avevi già salvati tutti: aggiorno quelli, senza aggiungere doppioni.") }
        val gone = Journey.outdated(vm.tickets, good)
        if (gone.isNotEmpty()) item("sostituiti") { InfoCard("Salvando tolgo ${if (gone.size == 1) "il biglietto letto" else "i biglietti letti"} male prima: " + gone.joinToString("; ") { "${it.number} ${it.fromCode} → ${it.toCode}" + (it.date?.let { d -> " di ${d.format(dayFormat)}" } ?: "") } + ".") }
        chains.forEach { c ->
            item("titolo" + c[0].id) {
                Text((if (c[0].way == Way.INTERNO) "Durante il viaggio" else c[0].way.label) + ": " + Journey.title(c), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            c.forEach { t -> item(t.id) { Draft(vm, t) { edit = t.id } } }
        }
        rest.forEach { t -> item(t.id) { Draft(vm, t) { edit = t.id } } }
        if (bad.isNotEmpty()) item("altre") { Text("Da completare", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); Text("Un codice senza dati lo abbini dopo aver salvato gli altri. Il resto rimane fuori, se non lo compili tu.", style = MaterialTheme.typography.bodySmall) }
        bad.forEach { t -> item(t.id) { Draft(vm, t) { edit = t.id } } }
    }
    if (quit) AlertDialog({ quit = false }, { TextButton({ quit = false; vm.dropDrafts() }) { Text("Scarta", color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton({ quit = false }) { Text("Continua") } }, title = { Text("Scartare tutto?") }, text = { Text("I biglietti appena letti non vengono salvati. Le foto nella galleria restano.") })
}

@Composable
private fun Draft(vm: AppViewModel, t: Ticket, open: () -> Unit) {
    var big by remember { mutableStateOf(false) }; val photo = picture(t.files.firstOrNull { it.endsWith(".jpg") })
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (vm.ready(t)) TicketCard(t, onClick = open)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            photo?.let { Image(it, "Foto da cui viene", Modifier.size(52.dp, 64.dp).clip(RoundedCornerShape(10.dp)).clickable { big = !big }, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter) }
            val ask = doubts(t); val old = vm.savedAs(t); Text(listOfNotNull(old?.let { if (t.renews(it)) "✓ Già salvato: lo aggiorno con questi dati." else "✓ Già salvato, non lo duplico." }, ask).joinToString(" ").ifEmpty { null } ?: if (vm.ready(t)) "✓ Letto tutto" else if (t.pass) "Ho letto il codice, ma non di quale biglietto è" else "Non sembra un biglietto", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = if (ask != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(open) { Text(if (vm.ready(t)) "Correggi" else "Compila") }; TextButton({ vm.dropDraft(t) }) { Text("Togli") }
        }
        if (t.barcode.isNotBlank() && t.format.isBlank()) Text("⚠️ Questo codice non si può ridisegnare: al controllo mostra il biglietto originale.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        WhoseCode(vm, t)
        if (big && photo != null) Image(photo, "Foto intera", Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { big = false }, contentScale = ContentScale.FillWidth)
    }
}

private fun twice(vm: AppViewModel): String? = vm.ticketTwice.takeIf { it.isNotEmpty() }?.let { l -> if (l.size == 1) "${l.first()} era in più foto: lo tengo una volta sola." else "${l.joinToString(", ")} erano in più foto: li tengo una volta sola." }

/** Due voli salvati che non possono stare insieme: si sceglie quale tenere. */
@Composable
private fun DoubleCard(vm: AppViewModel, a: Ticket, b: Ticket) = GlassCard {
    var sure by remember { mutableStateOf<Ticket?>(null) }
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("⚠️ Possibile doppione", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text("Questi due voli sembrano lo stesso o si sovrappongono. Togli quello sbagliato.", style = MaterialTheme.typography.bodySmall)
        listOf(a, b).forEach { t -> Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable { vm.shownTicket = t.id }) {
                Text("${t.number.ifBlank { "Volo" }} ${t.fromCode} → ${t.toCode}", fontWeight = FontWeight.Medium)
                Text(listOfNotNull(t.date?.format(dayFormat) ?: "senza giorno", t.time?.let { "$it" + (t.arrTime?.let { x -> " → $x" } ?: "") }).joinToString(", "), style = MaterialTheme.typography.bodySmall)
            }
            TextButton({ sure = t }) { Text("Togli") }
        } }
        TextButton({ vm.keepBoth(a, b) }) { Text("Vanno bene entrambi") }
    }
    sure?.let { t -> AlertDialog({ sure = null }, { TextButton({ sure = null; vm.removeTicket(t) }) { Text("Togli", color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton({ sure = null }) { Text("Annulla") } }, title = { Text("Togliere questo biglietto?") }, text = { Text("${t.title}${t.date?.let { d -> ", ${d.format(dayFormat)}" } ?: ""} sparisce dall'app. Il biglietto vero non viene annullato.") }, containerColor = sheet()) }
}

/** Ciò che la lettura ha indovinato, detto chiaramente. */
private fun doubts(t: Ticket): String? = listOfNotNull("l'aeroporto di partenza".takeIf { "da" in t.doubt }, "l'aeroporto di arrivo".takeIf { "a" in t.doubt }, "il giorno".takeIf { "giorno" in t.doubt }, "gli orari".takeIf { "ora" in t.doubt }).takeIf { it.isNotEmpty() }
    ?.let { l -> "Controlla " + (if (l.size == 1) l[0] else l.dropLast(1).joinToString(", ") + " e " + l.last()) + "." }

/** La fotocamera che cerca un codice. L'immagine non viene salvata: resta solo il contenuto. */
@Composable
internal fun CodeCamera(found: (Barcodes.Code) -> Unit, words: String = "Inquadra il codice del biglietto", close: () -> Unit) {
    val ctx = LocalContext.current; val owner = LocalLifecycleOwner.current; val done by rememberUpdatedState(found)
    val worker = remember { Executors.newSingleThreadExecutor() }
    val controller = remember {
        LifecycleCameraController(ctx).apply {
            setEnabledUseCases(CameraController.IMAGE_ANALYSIS); imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
            // I codici lunghi delle carte d'imbarco hanno barre molto fini.
            imageAnalysisResolutionSelector = ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(1600, 1200), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build()
        }
    }
    DisposableEffect(owner) {
        var turn = false; var over = false; val main = ContextCompat.getMainExecutor(ctx)
        controller.setImageAnalysisAnalyzer(worker) { img ->
            val c = img.use { if (over) null else code(it, turn) }; turn = !turn
            if (c != null) main.execute { if (!over) { over = true; done(c) } }
        }
        controller.bindToLifecycle(owner)
        onDispose { over = true; controller.clearImageAnalysisAnalyzer(); controller.unbind(); worker.shutdown() }
    }
    BackHandler(onBack = close)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ PreviewView(it).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; this.controller = controller } }, Modifier.fillMaxSize())
        Box(Modifier.align(Alignment.Center).fillMaxWidth(.8f).aspectRatio(1.2f).border(3.dp, Color.White, RoundedCornerShape(24.dp)))
        Column(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(words, Modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = .6f)).padding(horizontal = 14.dp, vertical = 8.dp), color = Color.White)
            Button(close) { Text("Annulla") }
        }
    }
}
private fun code(img: ImageProxy, turn: Boolean): Barcodes.Code? {
    val p = img.planes[0]; val w = img.width; val h = img.height; val row = p.rowStride; val b = p.buffer; b.rewind(); val raw = ByteArray(maxOf(row * h, b.remaining())); b.get(raw, 0, b.remaining())
    return Barcodes.frame(raw, row, w, h, turn)
}

@Composable private fun picture(name: String?): ImageBitmap? { val ctx = LocalContext.current; return produceState<ImageBitmap?>(null, name) { value = name?.let { n -> withContext(Dispatchers.IO) { TicketFiles.read(ctx, n)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap() } } }.value }

/** Un codice ridisegnato, nero su bianco. */
internal suspend fun codeImage(text: String, format: String): ImageBitmap? = withContext(Dispatchers.Default) { Barcodes.draw(text, format)?.let { m -> val px = IntArray(m.width * m.height) { if (m[it % m.width, it / m.width]) 0xFF000000.toInt() else -1 }; Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888).asImageBitmap() } }

/** A tutto schermo, fondo bianco e luminosità massima: è la pagina da mostrare al controllo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TicketView(vm: AppViewModel, t: Ticket, go: GoThere, close: () -> Unit) {
    val ctx = LocalContext.current; val act = LocalActivity.current
    // Fra le app aperte di recente Android mostra l'ultima schermata: un biglietto aperto lì non si deve vedere.
    if (Build.VERSION.SDK_INT >= 33) DisposableEffect(act) { act?.setRecentsScreenshotEnabled(false); onDispose { act?.setRecentsScreenshotEnabled(true) } }
    var edit by remember { mutableStateOf(false) }; var sure by remember { mutableStateOf(false) }
    if (edit) return TicketEditor(vm, t, "Modifica il biglietto", false) { edit = false }
    val foot: @Composable () -> Unit = { FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton({ edit = true }) { Text("Modifica") }

        TextButton({ sure = true }) { Text("Elimina") }
    } }
    if (sure) AlertDialog({ sure = false }, { TextButton({ sure = false; close(); vm.removeTicket(t) }) { Text("Elimina", color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton({ sure = false }) { Text("Annulla") } }, title = { Text("Eliminare questo biglietto?") }, text = { Text("${t.title} sparisce dall'app. Il biglietto vero non viene annullato.") }, containerColor = sheet())
    // Senza un codice da far leggere non serve la pagina bianca al massimo della luce.
    if (t.kind == TicketKind.VOLO && t.barcode.isBlank() && t.files.none { it.endsWith(".pkpass") }) return FlightPage(vm, t, go, foot, { edit = true }, close)
    DisposableEffect(Unit) {
        val w = act?.window; val sun = vm.sun
        w?.let { it.attributes = it.attributes.apply { screenBrightness = 1f }; it.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        onDispose { w?.let { it.attributes = it.attributes.apply { screenBrightness = if (sun) 1f else -1f }; it.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } }
    }
    BackHandler(onBack = close)
    val code by produceState<ImageBitmap?>(null, t.barcode, t.format) { value = if (t.format.isBlank()) null else codeImage(t.barcode, t.format) }
    Paper { Surface(Modifier.fillMaxSize(), color = Color.White) {
        Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxHeight().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                TicketCard(t, onClick = null)
                val c = code
                if (c != null) {
                    Image(c, "Codice del biglietto", Modifier.fillMaxWidth(if (t.format == "PDF_417" || t.format.startsWith("CODE") || t.format == "ITF" || t.format.startsWith("EAN")) 1f else .8f), contentScale = ContentScale.FillWidth, filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
                    Text("Se il lettore non lo accetta, mostra il biglietto originale: quello della mail o dell'app che te l'ha venduto.", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                } else if (t.barcode.isBlank()) {
                    Text("Questo biglietto non ha ancora un codice. Quando arriva aggiungilo qui: prima, al controllo, mostra l'originale.", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    Button({ vm.askCode(t) }, Modifier.fillMaxWidth()) { Text("Aggiungi il QR code") }
                }
                else if (t.format.isBlank()) Text("Questo codice non si può ridisegnare: al controllo mostra il biglietto originale.", color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                if (t.note.isNotBlank()) Text(t.note, style = MaterialTheme.typography.bodyMedium)
                if (t.files.any { it.endsWith(".pkpass") }) {
                    Button({ ctx.wallet(t) }, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color.Black, contentColor = Color.White)) { Text("Aggiungi a Google Wallet") }
                    Text("Si apre Google Wallet con il biglietto originale: confermi tu.", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                }
                else if (c != null) WalletPicture(t)
                if (t.kind == TicketKind.VOLO) FlightDetails(vm, t, go, { edit = true }) {}
                foot()
                Button(close, Modifier.fillMaxWidth()) { Text("Chiudi") }
            }
        }
    } }
}

/** Il file originale del biglietto. A Google arriva solo ciò che si apre da qui. */
private fun Context.wallet(t: Ticket) {
    val f = TicketFiles.file(this, t.files.firstOrNull { it.endsWith(".pkpass") } ?: return) ?: return
    val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.apple.pkpass").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(null, uri) }
    try { startActivity(Intent(i).setPackage(WALLET)) } catch (_: ActivityNotFoundException) {
        val here = packageManager.getLaunchIntentForPackage(WALLET) != null
        Toast.makeText(this, if (here) "Questa versione di Google Wallet non accetta il file da un'altra app. In Wallet tocca + e scegli la foto." else "Google Wallet non è installato su questo telefono.", Toast.LENGTH_LONG).show()
        if (here) startActivity(packageManager.getLaunchIntentForPackage(WALLET))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TicketEditor(vm: AppViewModel, first: Ticket, title: String, draft: Boolean, save: (Ticket) -> Unit = { vm.saveTicket(it) }, close: () -> Unit) {
    val ctx = LocalContext.current; val today = LocalDate.now(ZONE)
    var t by remember { mutableStateOf(first) }; var chosen by remember { mutableStateOf(vm.tickets.any { it.id == first.id }) }
    val fly = t.kind == TicketKind.VOLO; val ride = fly || t.kind == TicketKind.TRENO
    fun change(n: Ticket) {
        // La direzione segue gli aeroporti finché non la si sceglie a mano; il giorno di arrivo segue gli orari.
        val a = n.start; val b = n.end
        var x = if (!chosen && n.kind == TicketKind.VOLO && a != null && b != null) n.copy(way = Ticket.way(a, b, vm.home, vm.tripCodes()).let { w -> if (w == Way.INTERNO && a.cc != b.cc) first.way else w }) else n
        if (x.kind == TicketKind.VOLO && a != null && b != null && x.date != null && x.time != null && x.arrTime != null && (n.date != t.date || n.time != t.time || n.arrTime != t.arrTime || n.fromCode != t.fromCode || n.toCode != t.toCode)) x = x.copy(arrDate = Ticket.arrival(a, b, x.date!!, x.time!!, x.arrTime!!))
        t = x
    }
    LaunchedEffect(Unit) { if (first.arrDate == null) { val a = first.start; val b = first.end; if (a != null && b != null && first.date != null && first.time != null && first.arrTime != null) t = first.copy(arrDate = Ticket.arrival(a, b, first.date, first.time, first.arrTime)) } }
    val image = picture(t.files.firstOrNull { it.endsWith(".jpg") })
    FullPage(title, if (draft) "Correggi ciò che non torna: la lettura automatica può sbagliare." else null, close, {
        GlassButton(close, Modifier.weight(1f)) { Text(if (draft) "Scarta" else "Annulla") }
        Button({ save(t.copy(name = t.name.trim(), number = t.number.trim().uppercase().takeIf { fly } ?: t.number.trim(), from = t.from.trim(), to = t.to.trim())); if (!draft) close() }, Modifier.weight(1f), enabled = vm.ready(t)) { Text("Salva") }
    }) {
        if (vm.openBoxes.size > 1) item { InfoCard("Va nel viaggio: ${vm.boxTitle()}. Per cambiarlo apri l'altro viaggio da Impostazioni.") }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { TicketKind.entries.forEach { k -> GlassChip(t.kind == k, { change(t.copy(kind = k)) }) { Text("${k.emoji} ${k.label}") } } }
            if (t.barcode.isNotBlank()) Text("✓ Codice letto", color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Medium)
            doubts(first)?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (draft) WhoseCode(vm, first)
            if (draft) listOfNotNull(twice(vm), if (vm.savedAs(first) != null) "Questo biglietto c'è già: salvando lo aggiorno, senza duplicarlo." else null).forEach { InfoCard(it) }
        if (draft && fly && t.barcode.isNotBlank() && t.time == null) Text("L'ora non è scritta nel codice della carta d'imbarco: aggiungila tu.", style = MaterialTheme.typography.bodySmall)
        }
        if (fly) {
            item { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Way.entries.forEach { w -> GlassChip(t.way == w, { chosen = true; t = t.copy(way = w, hand = true) }) { Text(w.label) } } } }
            item { AirportField("Da", t.fromCode, t.from) { a, s -> change(t.copy(fromCode = a?.code.orEmpty(), from = a?.city ?: s)) } }
            item { AirportField("A", t.toCode, t.to) { a, s -> change(t.copy(toCode = a?.code.orEmpty(), to = a?.city ?: s)) } }
        } else if (ride) {
            item { Field("Da", t.from) { change(t.copy(from = it, fromCode = "")) } }
            item { Field("A", t.to) { change(t.copy(to = it, toCode = "")) } }
        } else {
            item { Field(if (t.kind == TicketKind.EVENTO) "Nome, per esempio lo spettacolo o il parco" else "Nome", t.name) { change(t.copy(name = it)) } }
            item { Field("Dove", t.from) { change(t.copy(from = it, fromCode = "")) } }
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton({ ctx.pickDate(t.date ?: vm.trip?.start ?: today, null) { change(t.copy(date = it, arrDate = null)) } }) { Text(t.date?.let { "📅 ${it.format(dayFormat)}" } ?: "📅 Giorno") }
                GlassButton({ ctx.pickTime(t.time ?: LocalTime.of(10, 0)) { change(t.copy(time = it)) } }) { Text((if (ride) "Parte " else "Ora ") + (t.time ?: "…")) }
                if (ride) GlassButton({ ctx.pickTime(t.arrTime ?: LocalTime.of(12, 0)) { change(t.copy(arrTime = it)) } }) { Text("Arriva ${t.arrTime ?: "…"}") }
                if (ride && t.arrTime != null && t.date != null) GlassButton({ ctx.pickDate(t.arrDate ?: t.date!!, null) { t = t.copy(arrDate = it) } }) { Text("il ${(t.arrDate ?: t.date!!).format(dayFormat)}") }
            }
            Text(if (t.date == null) "Senza giorno resta qui, ma non entra nelle giornate." else if (ride) "Orari locali: quelli scritti sul biglietto." else "", style = MaterialTheme.typography.bodySmall)
        }
        if (!ride && t.date != null) item { val on = Whole.of(t); Row(Modifier.fillMaxWidth().clickable { t = t.copy(whole = !on) }, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { Checkbox(on, null, Modifier.padding(end = 10.dp, top = 6.dp, bottom = 6.dp)); Column { Text("Occupa tutta la giornata"); Text("Quel giorno l'itinerario non mette altro.", style = MaterialTheme.typography.bodySmall) } } }
        if (ride) item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Field(if (fly) "Numero del volo" else "Treno", t.number, Modifier.weight(1f), !fly) { t = t.copy(number = it) }; if (!fly) Field("Carrozza", t.coach, Modifier.weight(.6f), false) { t = t.copy(coach = it) } } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Field("Posto", t.seat, Modifier.weight(.7f), false) { t = t.copy(seat = it) }; Field("Codice prenotazione", t.code, Modifier.weight(1f), false) { t = t.copy(code = it) } } }
        item { Field("Intestato a", t.holder) { t = t.copy(holder = it) } }
        item { Field("Note", t.note) { t = t.copy(note = it.take(600)) } }
        image?.let { b -> item { Image(b, "Biglietto", Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.FillWidth) } }
    }
}
@Composable private fun Field(label: String, value: String, m: Modifier = Modifier.fillMaxWidth(), words: Boolean = true, change: (String) -> Unit) =
    OutlinedTextField(value, { change(it.take(200)) }, m, label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = label != "Note", keyboardOptions = KeyboardOptions(capitalization = if (words) KeyboardCapitalization.Words else KeyboardCapitalization.Characters))

/** Sigla o città: gli aeroporti sono dentro l'app, si cercano anche senza rete. */
@Composable
private fun AirportField(label: String, code: String, text: String, pick: (Airport?, String) -> Unit) = Column {
    val a = Airport.of(code); var q by remember(code) { mutableStateOf(a?.let { "${it.code} · ${it.city}" } ?: text) }; val typing = a == null || q != "${a.code} · ${a.city}"
    OutlinedTextField(q, { q = it.take(60); pick(null, it.trim()) }, Modifier.fillMaxWidth(), label = { Text(label) }, placeholder = { Text("Città o sigla, per esempio MXP") }, singleLine = true, supportingText = a?.takeIf { !typing }?.let { { Text("${it.name}, ${Land.name(it.cc)}") } })
    if (typing && q.trim().length >= 2) { val l = remember(q) { Airport.search(q.trim(), 5) }; l.forEach { x -> Text("${Land.flag(x.cc)} ${x.code} · ${x.city}, ${x.name}", Modifier.fillMaxWidth().clickable { pick(x, x.city) }.padding(horizontal = 12.dp, vertical = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis) } }
}
