package it.viaggio.giappone.ui

import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.luminance
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import it.viaggio.giappone.R
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.BuildConfig
import it.viaggio.giappone.Spot
import it.viaggio.giappone.core.*
import it.viaggio.giappone.net.Found
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
fun SunButton(vm: AppViewModel) = IconButton({ vm.toggleSun() }, colors = if (vm.sun) IconButtonDefaults.iconButtonColors(containerColor = Color(0xFFFFD54A), contentColor = Color.Black) else IconButtonDefaults.iconButtonColors()) {
    Icon(androidx.compose.ui.res.painterResource(it.viaggio.giappone.R.drawable.ic_sun), if (vm.sun) "Disattiva la modalità Sole" else "Attiva la modalità Sole")
}

val dayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ITALIAN)

@Composable
fun Header(title: String, subtitle: String? = null, onTitle: (() -> Unit)? = null, trailing: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).then(if (onTitle != null) Modifier.clickable(onClickLabel = "Cambia luogo", onClick = onTitle) else Modifier)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(androidx.compose.ui.unit.TextUnit(14f, androidx.compose.ui.unit.TextUnitType.Sp), MaterialTheme.typography.titleLarge.fontSize))
            subtitle?.let { Text(it, maxLines = 2, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        trailing()
    }

@Composable
fun ErrorCard(text: String, onRetry: (() -> Unit)? = null) = Surface(
    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (LocalFlat.current != null) 1f else .82f), shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
) {
    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        onRetry?.let { TextButton(it) { Text("Riprova") } }
    }
}

@Composable
fun InfoCard(text: String) = Surface(color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (LocalFlat.current != null) 1f else .7f), shape = MaterialTheme.shapes.large) {
    Text(text, Modifier.fillMaxWidth().padding(10.dp), style = MaterialTheme.typography.bodySmall)
}

@Composable
fun Busy(text: String) = Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(12.dp)); Text(text)
}

/** Finestra a tutto schermo: lo sfondo arriva fin sotto la barra di stato, come nelle altre pagine, senza la fascia scura in alto. */
@Composable
internal fun WholeWindow(close: () -> Unit, light: Boolean = MaterialTheme.colorScheme.surface.luminance() > .5f, content: @Composable () -> Unit) =
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                androidx.core.view.WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light }
            }
        }
        content()
    }

fun Context.open(url: String) {
    if (!url.startsWith("https://") && !url.startsWith("http://")) return
    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: ActivityNotFoundException) {}
}

/** Da dove arrivano gli orari e dove si legge il codice dell'app: Transitous li dà gratis alle app che citano le fonti e hanno il codice pubblico. */
@Composable
internal fun OpenLinks(more: @Composable () -> Unit = {}) = FlowRow {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    TextButton({ ctx.open("https://transitous.org/sources/") }) { Text("Fonti degli orari") }
    TextButton({ ctx.open("https://github.com/viaggia-nel-mondo/app") }) { Text("Codice dell'app") }
    more()
}

/** Un messaggio a chi fa l'app, dalla posta di chi scrive. Versione e telefono servono a capire un problema: si vedono in fondo al testo e si possono togliere. */
fun Context.writeUs() {
    val app = getString(R.string.app_name); val end = "\n\n\n—\n$app ${BuildConfig.VERSION_NAME}, Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
    try { startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${BuildConfig.CONTACT}?subject=${Uri.encode(app)}&body=${Uri.encode(end)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    catch (_: ActivityNotFoundException) {
        getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText(app, BuildConfig.CONTACT))
        android.widget.Toast.makeText(this, "Qui non c'è un'app di posta. Ho copiato l'indirizzo: ${BuildConfig.CONTACT}", android.widget.Toast.LENGTH_LONG).show()
    }
}

/** Link gratuito a Google Maps: nessuna chiave, si apre l'app se è installata. */
fun mapsTransit(from: LatLon?, to: LatLon) = "https://www.google.com/maps/dir/?api=1" + (from?.let { "&origin=${it.lat},${it.lon}" } ?: "") + "&destination=${to.lat},${to.lon}&travelmode=transit"
fun mapsPlace(p: Place) = "https://www.google.com/maps/search/?api=1&query=" + Uri.encode("${p.localName.ifBlank { if (p.cat == Cat.SERVIZI) "" else p.name }} ${p.pos.lat},${p.pos.lon}".trim())

/** I selettori di Android non passano da Compose: il tema lo leggono dalla scelta salvata. */
private fun Context.pickLook() = getSharedPreferences("viaggio", Context.MODE_PRIVATE).let { p ->
    when (if (p.getBoolean("sun", false)) "" else p.getString("theme", null)) { "nero" -> R.style.PickBlack; "minimal" -> R.style.PickMinimal; else -> R.style.PickGlass }
}

fun Context.pickDate(current: LocalDate, min: LocalDate? = LocalDate.now(ZONE), onPick: (LocalDate) -> Unit) =
    DatePickerDialog(this, pickLook(), { _, y, m, d -> onPick(LocalDate.of(y, m + 1, d)) }, current.year, current.monthValue - 1, current.dayOfMonth).apply {
        if (min != null) datePicker.minDate = min.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.show()

fun Context.pickTime(current: LocalTime, onPick: (LocalTime) -> Unit) =
    TimePickerDialog(this, pickLook(), { _, h, m -> onPick(LocalTime.of(h, m)) }, current.hour, current.minute, true).show()

/** Una finestra in cui si scrive: quando si apre la tastiera sale sopra di lei, altrimenti "Salva" resterebbe nascosto lì sotto. */
@Composable
internal fun WriteDialog(
    onDismissRequest: () -> Unit, confirmButton: @Composable () -> Unit, dismissButton: (@Composable () -> Unit)? = null, title: @Composable () -> Unit,
    containerColor: Color = sheet(), shape: androidx.compose.ui.graphics.Shape = PanelShape, scroll: Boolean = true, text: @Composable () -> Unit,
) = AlertDialog(
    onDismissRequest, confirmButton, Modifier.imePadding(), dismissButton, title = title, containerColor = containerColor, shape = shape, properties = DialogProperties(decorFitsSystemWindows = false),
    text = { CompositionLocalProvider(LocalOnWhite provides true) { if (scroll) Box(Modifier.verticalScroll(rememberScrollState())) { text() } else text() } },
)

@Composable
fun SearchDialog(vm: AppViewModel, title: String, onPick: (Spot) -> Unit, onDismiss: () -> Unit, extra: List<Spot> = emptyList(), hotels: Boolean = false, initial: String = "") {
    var q by remember { mutableStateOf(initial) }
    var results by remember { mutableStateOf<List<Found>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // Una ricerca non riuscita si ripete: da sola quando torna internet, oppure con "Riprova" e con il tasto della tastiera.
    var failed by remember { mutableStateOf(false) }; var again by remember { mutableIntStateOf(0) }
    val keys = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(vm.online) { if (vm.online && failed) again++ }
    LaunchedEffect(q, again) {
        results = emptyList(); error = null; busy = false; failed = false
        if (q.trim().length < 3) return@LaunchedEffect
        delay(600); busy = true
        try { results = vm.search(q.trim()); if (results.isEmpty()) error = "Nessun risultato. Aggiungi la città o prova col nome inglese o locale." }
        catch (e: IOException) { failed = true; error = if (vm.online) e.message else "Senza internet non posso cercare. Riprovo da solo appena torna la rete." }
        busy = false
    }
    WholeWindow(onDismiss) {
        Surface(Modifier.fillMaxSize()) {
            Aurora()
            Box(Modifier.fillMaxSize(), Alignment.TopCenter) { Column(Modifier.widthIn(max = 720.dp).safeDrawingPadding().padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge); TextButton(onDismiss) { Text("Chiudi") }
                }
                OutlinedTextField(
                    q, { q = it }, Modifier.fillMaxWidth(), placeholder = { Text("Città, via, stazione, museo, hotel…") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { if (failed) again++; keys?.hide() }),
                )
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { ErrorCard(it, if (failed && vm.online) ({ again++ }) else null) }
                if (hotels) Text("Scrivi il nome dell'hotel e la città, oppure via, numero e città. Se non lo trova, incolla le coordinate da Google Maps: tieni premuto sul punto e copiale." + if (vm.land.japan || "JP" in vm.tripCodes()) " In Giappone usa l'indirizzo in giapponese: quello in caratteri latini trova solo il quartiere." else "", Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.weight(1f)) {
                    if (q.trim().length < 3) {
                        items(extra) { s -> Entry(s.name, null) { onPick(s) } }
                        if (!hotels) item { Text("Alcune città: per le altre scrivi il nome", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge) }
                        if (!hotels) items(Curated.cities(vm.land).ifEmpty { Curated.world }) { (n, p) -> Entry(n, null) { onPick(Spot(n, p)) } }
                    } else items(results) { f -> Entry(f.name, f.detail) { onPick(Spot(f.name, f.pos)) } }
                }
            } }
        }
    }
}

@Composable
private fun Entry(name: String, detail: String?, onClick: () -> Unit) = Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp)) {
    Text(name, style = MaterialTheme.typography.bodyLarge)
    detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

fun rideIcon(mode: String) = when (mode) { "HIGHSPEED_RAIL" -> "🚄"; "SUBWAY" -> "🚇"; "BUS", "COACH", "BUS_EST" -> "🚌"; "TRAM" -> "🚋"; "FERRY", "FERRY_EST" -> "⛴️"; "ESTIMATE" -> "📏"; else -> "🚆" }
/** I mezzi in una riga: "🚇 Ginza Line + 🚆 Yamanote". */
fun rideText(t: Itinerary) = if (t.rides.isEmpty()) "🚶 A piedi" else if (t.rides.any { it.mode == "ESTIMATE" }) "📏 Tragitto stimato" else t.rides.joinToString(" + ") { "${rideIcon(it.mode)} ${it.line}" }

/** Ciò che arriva in diretta dalla compagnia: rosso solo se il ritardo conta. */
@Composable
fun LiveLine(text: String, bad: Boolean) = Text("● " + text.replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary)

fun Instant.dayAndTime(): String = local().format(DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ITALIAN))