package it.viaggio.giappone.ui

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.provider.MediaStore
import android.text.TextPaint
import android.text.TextUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.BuildConfig
import it.viaggio.giappone.core.*
import it.viaggio.giappone.net.Barcodes
import java.io.IOException
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Il punto di raccolta: si aggiunge tutto da qui, e sotto si vede già in ordine. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddScreen(vm: AppViewModel, close: () -> Unit) {
    val a = adders(vm); val today = LocalDate.now(ZONE); var search by remember { mutableStateOf(false) }; var bed by remember { mutableStateOf<Lodging?>(null) }
    val list = rememberLazyListState(); LaunchedEffect(vm.ticketReading, vm.ticketError) { if (vm.codeFor == null && (vm.ticketReading || vm.ticketError != null)) list.animateScrollToItem(0) }
    val board = remember(vm.tickets.toList(), today) { Journey.board(vm.tickets, today) }; val all = board.next + board.gone
    FullPage("Prenotazioni", "Hotel, voli, treni e ingressi in un posto solo." + if (vm.openBoxes.size > 1) " Viaggio aperto: ${vm.boxTitle()}." else "", close, { Button(close, Modifier.weight(1f)) { Text("Chiudi") } }, list) {
        if (vm.ticketReading) item { Busy("Leggo gli screenshot…") }
        vm.ticketError?.let { e -> item { ErrorCard(e) } }
        item("screenshot") { GlassCard { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Aggiungi", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Button(a.images, Modifier.fillMaxWidth(), enabled = !vm.ticketReading) { Text("🖼️ Dagli screenshot") }
            Text("Scegline quanti vuoi insieme, anche di cose diverse: capisco da solo se è un hotel, un volo, un treno o un ingresso. Prima di salvare controlli tutto.", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(a.camera, Modifier.weight(1f)) { Text("📷 Inquadra") }
                GlassButton(a.files, Modifier.weight(1f), enabled = !vm.ticketReading) { Text("📄 PDF o file") }
            }
            if (BuildConfig.PLAY) Text("📧 Hai solo la mail? Aprila, seleziona il testo, tocca Condividi e scegli Viaggia nel mondo.", style = MaterialTheme.typography.bodySmall)
            else GlassButton({ vm.showImport = true }, Modifier.fillMaxWidth()) { Text("📧 Cerca nella posta") }
            Text("Oppure scrivi a mano", Modifier.padding(top = 4.dp), fontWeight = FontWeight.Medium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassChip(false, { search = true }) { Text("🏨 Hotel") }
                listOf(TicketKind.VOLO, TicketKind.TRENO, TicketKind.EVENTO).forEach { k -> GlassChip(false, { vm.ticketEdit = vm.newTicket(k) }) { Text("${k.emoji} ${k.label}") } }
            }
            Text("Gli screenshot si leggono sul telefono e l'app non li conserva. Nella galleria restano.", style = MaterialTheme.typography.bodySmall)
        } } }

        val fly = all.filter { it.legs[0].kind == TicketKind.VOLO }.sortedBy { it.legs[0].date }
        for (w in listOf(Way.ANDATA, Way.INTERNO, Way.RITORNO)) {
            val l = fly.filter { it.legs[0].way == w }; if (l.isEmpty()) continue
            title(when (w) { Way.ANDATA -> "✈️ Andata"; Way.RITORNO -> "✈️ Ritorno"; else -> "✈️ Voli durante il viaggio" })
            l.forEach { e -> items(e.legs + e.legs.flatMap { e.others[it.id].orEmpty() }, key = { "t" + it.id }) { t -> TicketCard(t) { vm.shownTicket = t.id } } }
        }
        if (vm.rooms.isNotEmpty()) {
            val nights = vm.rooms.filter { it.dated }.sumOf { ChronoUnit.DAYS.between(it.checkIn, it.checkOut) }
            title("🏨 Dove dormi" + if (nights > 0) " · ${if (nights == 1L) "1 notte" else "$nights notti"}" else "")
            items(vm.rooms, key = { "h" + it.id }) { l -> LodgingCard(l, null) { bed = l } }
            vm.trip?.missing(vm.rooms)?.forEach { g -> item("buco" + g.first) { InfoCard("Manca un alloggio dal ${g.first.format(dayFormat)} al ${g.second.format(dayFormat)}.") } }
        }
        for ((k, name) in listOf(TicketKind.TRENO to "🚆 Treni", TicketKind.EVENTO to "🎟️ Teatri, parchi e ingressi", TicketKind.ALTRO to "🎫 Altri biglietti")) {
            val l = all.map { it.legs[0] }.filter { it.kind == k }.sortedWith(compareBy(nullsLast()) { it.date }); if (l.isEmpty()) continue
            title(name); items(l, key = { "t" + it.id }) { t -> TicketCard(t) { vm.shownTicket = t.id } }
        }

        val lacking = vm.lacking(null)
        if (lacking.isNotEmpty()) {
            title("Aspettano il QR code")
            items(lacking, key = { "qr" + it.id }) { t -> GlassCard { Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 6.dp)) {
                Text(t.title, fontWeight = FontWeight.SemiBold); Text(listOfNotNull(t.date?.format(dayFormat), t.time?.toString()).joinToString(" alle "), style = MaterialTheme.typography.bodySmall)
                TextButton({ vm.askCode(t) }, contentPadding = PaddingValues(0.dp)) { Text("Aggiungi il QR code") }
            } } }
        }
    }
    if (search) SearchDialog(vm, "Dove dormi?", { s -> search = false; bed = vm.draftLodging(s) }, { search = false }, listOf(vm.here), hotels = true)
    bed?.let { l -> key(l.id) { LodgingDialog(vm, l) { bed = null } } }
}
private fun LazyListScope.title(s: String) = item("titolo$s") { Text(s, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }

/** Il codice arrivato dopo: si mette sul biglietto che c'è già. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodeSheet(vm: AppViewModel) {
    val images = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> val t = vm.codeFor; if (u != null && t != null) vm.attach(t, u) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> val t = vm.codeFor; if (u != null && t != null) vm.attach(t, u) }
    val scan = adders(vm).camera
    vm.codeFor?.takeIf { !vm.ticketScan && vm.clash == null }?.let { t ->
        WhitePanel({ vm.closeCode() }) { Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Aggiungi il QR code", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(t.title + (t.date?.let { ", ${it.format(dayFormat)}" } ?: ""))
            if (vm.ticketReading) Busy("Cerco il codice…")
            vm.codeError?.let { ErrorCard(it) }
            Button({ images.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.fillMaxWidth(), enabled = !vm.ticketReading) { Text("🖼️ Da uno screenshot") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(scan, Modifier.weight(1f), enabled = !vm.ticketReading) { Text("📷 Inquadra") }
                GlassButton({ files.launch(arrayOf("application/pdf", "application/vnd.apple.pkpass", "application/octet-stream", "application/zip", "image/*")) }, Modifier.weight(1f), enabled = !vm.ticketReading) { Text("📄 PDF o file") }
            }
            Text("Il codice si aggiunge a questo biglietto, senza crearne un altro. Lo screenshot non resta nell'app.", style = MaterialTheme.typography.bodySmall)
        } }
    }
    vm.clash?.let { c -> AlertDialog({ vm.dropClash() }, { TextButton({ vm.putCode(c.ticket, c.found) }) { Text("Aggiungi lo stesso") } }, dismissButton = { TextButton({ vm.dropClash() }) { Text("Annulla") } }, title = { Text("È il codice giusto?") }, text = { Text("Il codice che hai scelto ${c.why}, mentre il biglietto è ${c.ticket.title}${c.ticket.date?.let { ", ${it.format(dayFormat)}" } ?: ""}.") }, containerColor = sheet()) }
}

/** Un codice di cui non si sa il biglietto: si sceglie fra quelli salvati che ne aspettano uno. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WhoseCode(vm: AppViewModel, t: Ticket) {
    if (!t.pass || vm.savedAs(t) != null || vm.ready(t) && t.date != null && (t.kind == TicketKind.VOLO || t.kind == TicketKind.TRENO)) return
    val l = vm.lacking(t).take(5); if (l.isEmpty()) return
    GlassCard { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("È il codice di un biglietto che hai già?", fontWeight = FontWeight.Medium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { l.forEach { o -> GlassChip(false, { vm.putCode(o, t) }) { Text(o.title + (o.date?.let { ", ${it.format(dayFormat)}" } ?: "")) } } }
    } }
}

/** Senza il file originale del venditore, Google Wallet accetta un'immagine: la prepara l'app, la sceglie l'utente. */
@Composable
internal fun WalletPicture(t: Ticket) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); var ask by remember { mutableStateOf(false) }; var busy by remember { mutableStateOf(false) }
    if (Build.VERSION.SDK_INT < 29) return
    GlassButton({ ask = true }, Modifier.fillMaxWidth(), enabled = !busy) { Text("Metti in Google Wallet") }
    if (ask) AlertDialog({ ask = false }, { TextButton({ ask = false; busy = true; scope.launch {
        val ok = withContext(Dispatchers.Default) { ctx.keepPicture(t) }; busy = false
        val open = ctx.packageManager.getLaunchIntentForPackage(WALLET)
        Toast.makeText(ctx, if (!ok) "Non riesco a salvare l'immagine" else if (open == null) "Immagine salvata nella galleria. Google Wallet non è installato su questo telefono." else "Immagine salvata: in Wallet scegli Aggiungi, poi la foto", Toast.LENGTH_LONG).show()
        if (ok && open != null) try { ctx.startActivity(open) } catch (_: ActivityNotFoundException) { }
    } }) { Text("Continua") } }, dismissButton = { TextButton({ ask = false }) { Text("Annulla") } }, title = { Text("Metti in Google Wallet") }, containerColor = sheet(),
        text = { Text("1. Salvo nella galleria un'immagine con il codice e i dati del biglietto.\n2. Si apre Google Wallet: aggiungi un biglietto da una foto e scegli quell'immagine.\n\nL'ultimo passaggio lo fai tu perché Google lascia inserire i biglietti da sole soltanto alle aziende registrate. Su alcuni telefoni o in alcuni paesi Wallet può non accettare la foto: il codice resta comunque qui.") })
}
internal const val WALLET = "com.google.android.apps.walletnfcrel"

private fun Context.keepPicture(t: Ticket): Boolean {
    if (Build.VERSION.SDK_INT < 29) return false
    val m = Barcodes.draw(t.barcode, t.format, 720) ?: return false; val px = IntArray(m.width * m.height) { if (m[it % m.width, it / m.width]) 0xFF000000.toInt() else -1 }
    val lines = listOf(t.title, listOfNotNull(t.date?.format(dayFormat), t.time?.toString()).joinToString(" alle "), if (t.kind == TicketKind.EVENTO && t.from != t.name) t.from else "", t.brief, t.holder).filter { it.isNotBlank() }
    val w = 1080; val k = minOf(1f, 960f / m.width); val cw = (m.width * k).toInt(); val ch = (m.height * k).toInt(); val out = Bitmap.createBitmap(w, 120 + lines.size * 64 + ch + 120, Bitmap.Config.ARGB_8888); val c = Canvas(out); c.drawColor(-1)
    val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt(); textAlign = Paint.Align.CENTER }; var y = 90f
    lines.forEachIndexed { i, s -> p.textSize = if (i == 0) 50f else 40f; p.typeface = if (i == 0) Typeface.DEFAULT_BOLD else Typeface.DEFAULT; c.drawText(TextUtils.ellipsize(s, p, w - 80f, TextUtils.TruncateAt.END).toString(), w / 2f, y, p); y += 64f }
    val x = (w - cw) / 2; c.drawBitmap(Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888), null, Rect(x, y.toInt(), x + cw, y.toInt() + ch), null)
    val v = ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME, "biglietto-${System.currentTimeMillis()}.png"); put(MediaStore.Images.Media.MIME_TYPE, "image/png"); put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Viaggia nel mondo") }
    return try { val u = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return false; contentResolver.openOutputStream(u)?.use { out.compress(Bitmap.CompressFormat.PNG, 100, it) } == true } catch (_: IOException) { false } catch (_: SecurityException) { false }
}
