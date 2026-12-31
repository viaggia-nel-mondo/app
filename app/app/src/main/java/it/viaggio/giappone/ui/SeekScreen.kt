package it.viaggio.giappone.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.Spot
import it.viaggio.giappone.R
import it.viaggio.giappone.core.*
import it.viaggio.giappone.net.Transit
import java.time.ZonedDateTime

/** "Cercami…": la riga che apre la ricerca a parole. Con una ricerca in corso dice quale, e la chiude. */
@Composable
internal fun SeekPill(vm: AppViewModel, modifier: Modifier = Modifier, h: AppViewModel.Hunt? = null) {
    Row(
        modifier.fillMaxWidth().spot("cercami").pill()
            .clickable(onClickLabel = "Cerca un posto", role = Role.Button) { vm.showSeek = true }.heightIn(min = 44.dp).padding(start = 16.dp, end = if (h == null) 16.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (h == null) {
            Text("🔎 Cercami…", fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text("ramen, farmacia, negozi curiosi", Modifier.padding(start = 8.dp).weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            Text("${h.ask.emoji} ${Seek.brief(h.ask.copy(open = false), vm.around(h.at))}", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton({ vm.endHunt() }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("✕ Chiudi") }
        }
    }
}

private fun speech() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT").putExtra(RecognizerIntent.EXTRA_PROMPT, "Che cosa ti cerco?")

/** Si scrive o si dice che cosa si cerca. Mentre si scrive l'app ripete che cosa ha capito. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SeekDialog(vm: AppViewModel, close: () -> Unit, done: () -> Unit) {
    val ctx = LocalContext.current; val old = vm.hunt?.ask?.text.orEmpty()
    var q by remember { mutableStateOf(TextFieldValue(old, TextRange(0, old.length))) }
    val ask = remember(q.text) { Seek.read(q.text) }; val keys = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current; val focus = remember { FocusRequester() }
    fun go(a: Seek.Ask) { keys?.hide(); vm.seek(a); done() }
    fun say(t: String) { q = TextFieldValue(t, TextRange(t.length)); Seek.read(t)?.let(::go) }
    val hear = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> if (r.resultCode == Activity.RESULT_OK) r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull { it.isNotBlank() }?.let(::say) }
    val voice = remember { speech().resolveActivity(ctx.packageManager) != null }
    val land = Land.of(vm.here.pos); val hour = ZonedDateTime.now(vm.here.pos.zone).hour
    val tips = remember(land, hour) { Seek.tips(land, hour).map { t -> t.title to t.words.mapNotNull { w -> Seek.read(w)?.let { w to it } } } }
    LaunchedEffect(Unit) { try { focus.requestFocus() } catch (_: IllegalStateException) {} }
    WholeWindow(close) {
        Surface(Modifier.fillMaxSize()) {
            Aurora()
            Box(Modifier.fillMaxSize(), Alignment.TopCenter) { Column(Modifier.widthIn(max = 720.dp).safeDrawingPadding().padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Cercami…", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge); TextButton(close) { Text("Annulla") } }
                OutlinedTextField(
                    q, { q = it }, Modifier.fillMaxWidth().focusRequester(focus), placeholder = { Text("ramen qui vicino") }, singleLine = true,
                    trailingIcon = if (voice) ({ IconButton({ try { hear.launch(speech()) } catch (_: ActivityNotFoundException) { vm.message = "Su questo telefono non trovo chi trascrive la voce: scrivi qui." } }) { Icon(painterResource(R.drawable.ic_mic), "Dillo a voce") } }) else null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { ask?.let(::go) }),
                )
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 10.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (q.text.isNotBlank()) item {
                        if (ask == null) Text("Dimmi che cosa ti serve: un piatto, un negozio, un servizio o il nome di un posto.", style = MaterialTheme.typography.bodyMedium)
                        else Button({ go(ask) }, Modifier.fillMaxWidth()) { Text("Cerca ${ask.emoji.takeIf { it != "🔎" }?.plus(" ").orEmpty()}${Seek.brief(ask, null)}", maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    }
                    // Mentre si scrive le proposte lasciano il posto: contano le parole di chi cerca.
                    if (q.text.isBlank() || q.text == old) items(tips, key = { it.first }) { (title, l) -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { l.forEach { (w, a) -> GlassAction({ go(a) }, { Text("${a.emoji} $w") }) } }
                    } }
                    if (vm.hunted.isNotEmpty()) item {
                        Row(verticalAlignment = Alignment.CenterVertically) { Text("Cercati da poco", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge); TextButton({ vm.forgetHunted() }) { Text("Svuota") } }
                    }
                    items(vm.hunted) { t -> Row(Modifier.fillMaxWidth().clickable { say(t) }.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) { Text("🕘 $t", maxLines = 1, overflow = TextOverflow.Ellipsis) } }
                    item { InfoCard("Puoi chiederlo come lo diresti a un amico:\n• ramen vicino all'hotel\n• farmacia aperta adesso\n• gelato vicino alla stazione di Kyoto\n• un bagno entro 500 metri\n• negozi particolari a Shibuya\n• Pokémon Center") }
                }
            } }
        }
    }
}

/** Quanto è lontano a piedi; oltre l'ora i minuti non aiutano. */
private fun far(from: LatLon, p: Place): String { val km = Geo.km(from, p.pos); return Geo.distanceText(km) + if (km < 4) " · ${Transit.walkMinutes(from, p.pos)} min a piedi" else "" }
internal fun count(h: AppViewModel.Hunt): String = when {
    h.busy -> if (h.list.isEmpty()) "Cerco…" else if (h.list.size == 1) "1 finora, cerco ancora…" else "${h.list.size} finora, cerco ancora…"
    h.error != null -> "Ricerca non riuscita"
    h.list.isEmpty() -> "Nessun posto trovato"
    else -> (if (h.list.size == 1) "1 posto" else "${h.list.size} posti") + if (h.named || h.reach == 0) "" else " entro ${Geo.distanceText(h.reach / 1000.0)}"
}

/** Le scelte sopra ai risultati: chi è aperto, intorno a quale punto, più lontano. */
@Composable
internal fun SeekChips(vm: AppViewModel, h: AppViewModel.Hunt) = Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    val w = h.ask.where; val me = w == Seek.Where.QUI || w == Seek.Where.MAPPA && vm.here.mine
    if (w == Seek.Where.LUOGO && h.at.name != Spot.HERE) GlassChip(true, {}) { Text("📌 ${h.at.name.take(28)}") }
    if (h.ask.open || h.all.any { it.hours != null }) GlassChip(h.ask.open, { vm.huntOpen() }) { Text("🕘 Aperti ora") }
    GlassChip(me, { if (!me) vm.huntAt(Seek.Where.QUI) }) { Text("📍 Intorno a me") }
    if (!vm.here.mine) GlassChip(w == Seek.Where.MAPPA, { if (w != Seek.Where.MAPPA) vm.huntAt(Seek.Where.MAPPA) }) { Text("🗺️ ${vm.here.name.take(28)}") }
    if (vm.rooms.isNotEmpty()) GlassChip(w == Seek.Where.ALLOGGIO, { if (w != Seek.Where.ALLOGGIO) vm.huntAt(Seek.Where.ALLOGGIO) }) { Text("🏨 Vicino all'alloggio") }
}

private val aid = setOf("Ambasciata d'Italia", "Ambasciate e consolati", "Ospedali e pronto soccorso", "Medici", "Polizia", "Defibrillatori")
internal fun LazyListScope.hunted(vm: AppViewModel, h: AppViewModel.Hunt, open: (Place) -> Unit) {
    h.note?.let { n -> item { Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        InfoCard(n)
        if (h.at.name == Spot.LAST || h.ask.where == Seek.Where.QUI && !h.at.mine) GlassAction({ vm.huntHere() }, { Text("📍 Riprova a leggere la posizione") })
    } } }
    if (h.saved) item { Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) { InfoCard("📥 Senza internet cerco tra i luoghi già salvati: ce ne possono essere altri.") } }
    if (h.ask.things.any { it.label in aid }) item { Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        InfoCard(if (h.ask.things.any { it.label.startsWith("Ambasciat") }) "Telefoni e indirizzi delle sedi italiane sono già nell'app: si leggono anche senza internet." else "I numeri di soccorso del paese sono già nell'app: si leggono anche senza internet.")
        GlassAction({ vm.showRescue = true }, { Text("🆘 Emergenze") })
    } }
    h.error?.let { e -> item { Box(Modifier.padding(horizontal = 12.dp)) { ErrorCard(e, if (vm.online) ({ vm.huntAgain() }) else null) } } }
    if (!h.busy && h.error == null && h.list.isEmpty()) item { Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        InfoCard(if (h.all.isNotEmpty()) "Adesso risultano tutti chiusi. Togli \"Aperti ora\" per vederli." else if (h.named) "Sulle mappe non trovo \u201C${h.ask.name}\u201D. Prova con il nome scritto sull'insegna, oppure con che cosa vende." else "Sulle mappe non ne trovo entro ${Geo.distanceText(h.reach / 1000.0)}.")
    } }
    items(h.list, key = { it.id }) { p ->
        Row(Modifier.fillMaxWidth().clickable { open(p) }.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            PlaceThumb(p, 48.dp, vm.land, Niche.kind(p)?.emoji ?: h.ask.things.singleOrNull()?.emoji); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(p.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // Del ramen che si è appena cercato non serve leggere "ramen".
                val about = p.description?.takeIf { d -> h.ask.things.none { it.label.equals(d, true) || it.one.equals(d, true) } }
                Text(listOfNotNull(far(h.at.pos, p), openNow(p) ?: "orari non indicati".takeIf { h.ask.open }, about).joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (p.cat != Cat.SERVIZI) TextButton({ vm.toggleStop(p) }) { Text(if (vm.isStop(p)) "✓ In lista" else "+ Aggiungi") }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
    }
    if (h.more) item { GlassButton({ vm.huntFurther() }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) { Text("Cerca più lontano") } }
    if (!h.busy) item {
        val ctx = LocalContext.current
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (h.error != null) "Intanto puoi cercarlo su Google Maps." else if (h.ask.things.any { it.label == Niche.LABEL }) "Le mappe libere dicono che cosa vende un negozio, non se è bello: voti e foto sono su Google Maps." else "Le mappe libere non hanno voti e prezzi, e a volte nemmeno gli orari.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            TextButton({ ctx.sameOnMaps(h) }) { Text("Google Maps") }
        }
    }
}
/** La stessa ricerca su Google Maps, intorno allo stesso punto. */
private fun Context.sameOnMaps(h: AppViewModel.Hunt) = open("https://www.google.com/maps/search/" + Uri.encode((if (h.ask.name.isNotEmpty()) h.ask.name else h.ask.things.joinToString(" ") { it.label }) + h.ask.diet.joinToString("") { " " + it.label }) + "/@%.5f,%.5f,15z".format(java.util.Locale.US, h.at.pos.lat, h.at.pos.lon))