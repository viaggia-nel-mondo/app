package it.viaggio.giappone.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.core.*
import it.viaggio.giappone.net.SkyClient
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.delay

/** Il volo che si sta guardando: quello di un biglietto, o solo un numero. */
class Live(val number: String, val ticket: Ticket? = null)

/** Un biglietto che si può seguire: serve il numero di una compagnia conosciuta. */
fun Ticket.live(): Live? = if (kind != TicketKind.VOLO) null else Sky.number(number).takeIf { Sky.callsigns(it).isNotEmpty() }?.let { Live(it, this) }
/** Dal giorno prima al giorno dopo: quando seguirlo serve davvero. */
fun Ticket.soon(today: LocalDate) = date?.let { d -> ChronoUnit.DAYS.between(today, d) in -1..1 } == true

private const val EVERY = 30_000L

@Composable
fun LiveScreen(vm: AppViewModel, live: Live, close: () -> Unit) {
    val ctx = LocalContext.current; val owner = LocalLifecycleOwner.current; val t = live.ticket
    var found by remember { mutableStateOf<SkyClient.Found?>(null) }; var at by remember { mutableStateOf<Instant?>(null) }
    var error by remember { mutableStateOf<String?>(null) }; var asked by remember { mutableStateOf(false) }; var now by remember { mutableStateOf(Instant.now()) }
    val leg = found?.let { Sky.leg(it.route, it.plane) }
    val from = t?.start ?: leg?.first; val to = t?.end ?: leg?.second
    // Orari del biglietto, e gli stessi orari riportati a oggi se il volo è lontano.
    val real = remember(t) { t?.let(Sky::times) }
    val today = real?.let { (d, a) -> Sky.near(d, a, now) }; val mine = real == null || real.first == today?.first
    val flying = today != null && now >= today.first.minusSeconds(1800) && now <= today.second.plusSeconds(3 * 3600)
    val clock by rememberUpdatedState(today)

    LaunchedEffect(live) { owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
        while (true) {
            try {
                val last = found; val times = clock; val n = Instant.now()
                val part = times?.takeIf { n >= it.first.minusSeconds(1800) && n <= it.second.plusSeconds(3 * 3600) }?.let { Sky.part(it.first, it.second, n) }
                // Trovato una volta, basta richiedere quel nominativo.
                val f = last?.let { l -> vm.sky.byCallsign(l.plane.callsign).let { (p, s) -> p?.let { SkyClient.Found(it, l.sure, l.route, s) } } } ?: vm.sky.find(live.number, t?.start, t?.end, part)
                if (f != null) { found = f; at = Instant.now() }
                error = null
            } catch (e: IOException) { error = e.message }
            asked = true; delay(EVERY)
        }
    } }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = Instant.now() } }
    BackHandler(onBack = close)
    // Si apre anche sopra al biglietto, che è sempre bianco: ora e batteria devono restare leggibili, e tornare com'erano.
    val w = androidx.activity.compose.LocalActivity.current?.window; val dark = LocalFlat.current?.dark == true
    DisposableEffect(w, dark) {
        val c = w?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView) }; val bar = c?.isAppearanceLightStatusBars; val nav = c?.isAppearanceLightNavigationBars
        c?.isAppearanceLightStatusBars = !dark; c?.isAppearanceLightNavigationBars = !dark
        onDispose { if (bar != null) c.isAppearanceLightStatusBars = bar; if (nav != null) c.isAppearanceLightNavigationBars = nav }
    }

    val f = found; val age = f?.plane?.age?.plus(at?.let { Duration.between(it, now).toMillis() / 1000.0 } ?: 0.0) ?: 0.0
    // Dopo un quarto d'ora la posizione è vecchia: si dice, e non si finge che sia quella vera.
    val fresh = f != null && age < 900; val line = remember(from, to) { if (from == null || to == null) emptyList() else Sky.path(from.pos, to.pos) }
    val spot = f?.let { val p = Sky.move(it.plane, if (age < 120) age else 0.0); if (line.isEmpty()) p else LatLon(p.lat, Sky.beside(p.lon, line[line.size / 2].lon)) }
    val guess = if (!fresh && flying && line.isNotEmpty()) Sky.along(line, Sky.part(today!!.first, today.second, now)) else null
    val accent = MaterialTheme.colorScheme.secondary.hex()
    val pins = remember(line) { if (line.isEmpty()) emptyList() else listOf(Pin("da", line.first(), accent, label = from!!.code), Pin("a", line.last(), accent, label = to!!.code)) }
    // Piena la strada fatta, tratteggiata quella che manca.
    val half = spot?.takeIf { fresh && !f!!.plane.ground }?.let { LatLon(Math.round(it.lat * 20) / 20.0, Math.round(it.lon * 20) / 20.0) }
    val tracks = remember(line, half) { if (line.isEmpty()) emptyList() else if (half == null) listOf(Track(line, true)) else listOf(Track(Sky.path(line.first(), half), false), Track(Sky.path(half, LatLon(line.last().lat, Sky.beside(line.last().lon, half.lon))), true)) }
    val plane = if (fresh) Flyer(spot!!, f!!.plane.track ?: 0.0, true) else guess?.let { g -> Flyer(g, Sky.bearing(g, line.last()), false) }
    val map: @Composable (Modifier) -> Unit = { m -> MapPanel(m, null, pins, tracks, fitKey = line.isEmpty() to (spot != null), fitAll = true, top = 40.dp, bottom = 46.dp, line = accent, plane = plane) }
    val text: @Composable (Modifier) -> Unit = { m ->
        Column(m.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { AirlineLogo(live.number, 28.dp); Text(live.number, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
            if (from != null && to != null) Text("${from.city} → ${to.city}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (!mine) InfoCard("Il tuo volo parte ${t!!.date!!.format(dayFormat)}. Qui vedi lo stesso volo di oggi, per provare.")
            val p = f?.plane
            Text(when {
                fresh && p!!.ground -> "A terra" + (listOfNotNull(from, to).minByOrNull { Geo.km(it.pos, p.pos) }?.takeIf { Geo.km(it.pos, p.pos) < 12 }?.let { " a ${it.city}" } ?: "")
                fresh -> if (p!!.climb > 150) "In volo, sta salendo" else if (p.climb < -150) "In volo, sta scendendo" else "In volo"
                !asked -> "Cerco l'aereo…"
                today != null && now < today.first.minusSeconds(1800) -> "Non è ancora partito"
                today != null && now > today.second.plusSeconds(1800) -> "Dovrebbe essere già arrivato"
                f != null || flying -> "In questo momento non lo ricevo"
                else -> "Non è in volo adesso"
            }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            if (fresh && !p!!.ground) {
                if (from != null && to != null) {
                    val left = Geo.km(p.pos, to.pos); val done = Geo.km(from.pos, p.pos)
                    LinearProgressIndicator({ (done / (done + left)).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                    val eta = Sky.arrival(p, to.pos, now)
                    if (eta != null) Text("Arrivo stimato alle ${eta.hm(to.zone)}, ora di ${to.city}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (eta != null && today != null) Duration.between(today.second, eta).toMinutes().let { d -> Text("Da orario ${today.second.hm(to.zone)}" + if (d > 20) ", circa ${durationText(d.toInt())} dopo" else if (d < -20) ", circa ${durationText((-d).toInt())} prima" else ", più o meno puntuale", style = MaterialTheme.typography.bodyMedium) }
                }
                Row(Modifier.fillMaxWidth()) {
                    Fact("Quota", "%,d m".format(Locale.ITALY, p.altitude / 50 * 50)); Fact("Velocità", "${p.speed} km/h"); if (to != null) Fact("Mancano", "%,d km".format(Locale.ITALY, Geo.km(p.pos, to.pos).toInt()))
                }
                Text(listOf(p.model, "posizione di ${age.toInt()} secondi fa").filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (fresh && !f!!.sure) InfoCard("Riconosciuto dalla rotta: è di questa compagnia e fa questa tratta a quest'ora, ma trasmette ${f.plane.callsign} invece del numero del biglietto. Se la compagnia fa più voli vicini potrebbe essere quello accanto.")
            if (!fresh && asked) Text(when {
                guess != null -> "Succede per ore sopra gli oceani e le zone senza antenne. L'aereo chiaro sulla mappa è solo dove dovrebbe essere da orario."
                today != null && now < today.first.minusSeconds(1800) -> "Da orario parte tra ${durationText(minutesBetween(now, today.first))}. Lo vedi da quando accende il transponder, poco prima del decollo."
                else -> "Un volo si vede solo mentre è in aria e vicino a un'antenna. Se vola in codeshare prova con il numero della compagnia che lo opera."
            }, style = MaterialTheme.typography.bodyMedium)
            error?.let { ErrorCard(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton({ ctx.open("https://www.google.com/search?q=" + android.net.Uri.encode("volo ${live.number}")) }, Modifier.weight(1f)) { Text("Ritardi e gate") }
                Button(close, Modifier.weight(1f)) { Text("Chiudi") }
            }
            val src = f?.source ?: "adsb.lol"
            Text("Si aggiorna ogni 30 secondi. Ritardi, gate e cancellazioni non arrivano dagli aerei: valgono compagnia e aeroporto. Posizioni: $src" + if (src == "adsb.lol") ", licenza ODbL." else ".", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton({ ctx.open("https://$src/") }, contentPadding = PaddingValues(0.dp)) { Text("Apri $src") }
        }
    }
    Surface(Modifier.fillMaxSize()) { Aurora(); BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth > maxHeight) Row { map(Modifier.weight(1f).fillMaxHeight()); text(Modifier.weight(1f).fillMaxHeight().safeDrawingPadding()) }
        else { val h = maxHeight * .44f; map(Modifier.fillMaxWidth().height(h + 28.dp)); text(Modifier.padding(top = h).fillMaxSize().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(LocalFlat.current?.back ?: Color(0xFFFBF4F0)).navigationBarsPadding()) }
    } }
}
@Composable private fun RowScope.Fact(name: String, value: String) = Column(Modifier.weight(1f)) { Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1) }

/** Un volo qualunque, scritto a mano: per esempio quello di chi si va a prendere. */
@Composable
fun FlightDialog(go: (Live) -> Unit, close: () -> Unit) {
    var q by remember { mutableStateOf("") }; val n = Sky.number(q); val ok = Sky.callsigns(n).isNotEmpty()
    WriteDialog(close, { TextButton({ go(Live(n)) }, enabled = ok) { Text("Segui") } }, dismissButton = { TextButton(close) { Text("Annulla") } }, title = { Text("Quale volo?") }, containerColor = sheet(), shape = PanelShape, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(q, { q = it.take(8) }, Modifier.fillMaxWidth(), label = { Text("Numero del volo") }, placeholder = { Text("Per esempio AB123") }, singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Go), keyboardActions = KeyboardActions { if (ok) go(Live(n)) })
            Text(if (n.isNotEmpty() && !ok) "Non conosco questa compagnia." else "Lo vedi solo mentre è in volo. I voli brevi europei a volte trasmettono un codice diverso dal numero: quelli li trovo solo da un biglietto salvato.", style = MaterialTheme.typography.bodySmall)
        }
    })
}
