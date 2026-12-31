package it.viaggio.giappone.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.NightReturn
import it.viaggio.giappone.Spot
import it.viaggio.giappone.core.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@Composable
fun ReturnScreen(vm: AppViewModel, locate: () -> Unit, openTrip: () -> Unit, back: () -> Unit, route: (Spot) -> Unit) {
    val ctx = LocalContext.current
    var pickFrom by remember { mutableStateOf(false) }
    val night = vm.returnNight()
    val tonight = night == Nights.current(ZonedDateTime.now(ZONE))
    val bed = vm.returnLodging()
    val from = vm.returnFrom ?: vm.here
    LaunchedEffect(rememberNow().epochSecond / 300) { vm.follow() }
    LaunchedEffect(bed?.id, bed?.pos, from.pos) { vm.computeReturn() }
    val best = vm.nightReturn?.best
    Adaptive(if (bed == null || best == null) null else { m -> TripMap(m, vm.nightReturn?.saved?.from ?: from.pos, bed.pos, best) }) { _ -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 12.dp + LocalBarSpace.current), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Rientro in hotel", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                TextButton(back) { Text("‹ Oggi") }
            }
            Text(if (vm.rooms.isEmpty()) "Aggiungi dove dormi per sapere quando rientrare" else if (bed == null) (if (tonight) "Stanotte" else "Notte di ${night.format(dayFormat)}") + ": nessun alloggio inserito" else (if (tonight) "Stanotte" else "Notte di ${night.format(dayFormat)}") + ": ${bed.name}", style = MaterialTheme.typography.bodyMedium)
        }
        if (vm.rooms.isNotEmpty()) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassAction({ pickFrom = true }, { Text("Da: ${from.name}") })
                    GlassAction({ vm.chooseReturnFrom(null); locate() }, { Text(if (vm.locating) "Cerco…" else "📍 GPS") }, enabled = !vm.locating)
                    if (vm.plan?.visits?.isNotEmpty() == true) GlassAction({ vm.returnFromPlan() }, { Text("Dall'ultima tappa") })
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassChip(tonight, { vm.chooseNight(Nights.current(ZonedDateTime.now(ZONE))) }) { Text("Stanotte") }
                    GlassAction({ ctx.pickDate(night) { vm.chooseNight(it) } }, { Text(if (tonight) "📅 Altra notte" else "📅 ${night.format(dayFormat)}") })
                    GlassChip(vm.returnBy == null, { vm.chooseReturnBy(null) }) { Text("Ultimo mezzo") }
                    GlassChip(vm.returnBy != null, { ctx.pickTime(vm.returnBy ?: LocalTime.of(22, 0)) { vm.chooseReturnBy(it) } }) { Text(vm.returnBy?.let { "In hotel entro le $it" } ?: "In hotel entro…") }
                }
            }
        }
        if (bed != null) {
            if (vm.returnLoading) item { Busy("Cerco le ultime corse…") }
            vm.returnError?.let { e -> item { ErrorCard(e) { vm.computeReturn() } } }
            if (Geo.km(from.pos, bed.pos) < 0.7) item { InfoCard("Sei già vicino: circa ${it.viaggio.giappone.net.Transit.walkMinutes(from.pos, bed.pos)} minuti a piedi.") }
            vm.nightReturn?.saved?.let { s ->
                val far = Geo.km(s.from, from.pos)
                val text = "📥 Orari salvati il ${s.at.atZone(ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("d/M 'alle' HH:mm"))}. Punto di partenza: ${s.fromName}."
                item { if (far > 0.4) ErrorCard("$text Tu sei a ${Geo.distanceText(far)} da lì: l'ora qui sotto conta anche ${it.viaggio.giappone.net.Transit.walkMinutes(from.pos, s.from)} min a piedi per arrivarci.") else InfoCard(text) }
            }
            vm.nightReturn?.let { r -> item { LastRide(vm, r, bed, from, tonight) } }
            Zones.touching(from.pos, bed.pos)?.let { z -> item { InfoCard("🚌 ${z.hint} Gli ultimi bus passano di solito prima delle ultime metro: qui sotto vedi solo treni e metro con orario vero.") } }
            if (tonight && Geo.km(from.pos, bed.pos) >= 0.7) item { GlassButton({ route(Spot(bed.name, bed.pos)) }, Modifier.fillMaxWidth()) { Text("Torno adesso: mostra i mezzi") } }
            item { TaxiCard(from, Spot(bed.name, bed.pos), bed, vm.nightReturn?.best?.start?.takeIf { !tonight } ?: Instant.now()) }
        }
        // Gli alloggi si scrivono in un posto solo, insieme alle date.
        item { if (bed == null) Button(openTrip, Modifier.fillMaxWidth()) { Text("Aggiungi dove dormi") } else TextButton(openTrip) { Text("Cambia date e alloggi") } }
        item { Text("Orari programmati, senza ritardi in tempo reale. Per l'ultima corsa tieni sempre un margine e controlla in stazione.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    } }
    if (pickFrom) SearchDialog(vm, "Da dove rientri?", { vm.chooseReturnFrom(it); pickFrom = false }, { pickFrom = false }, listOf(vm.here))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LastRide(vm: AppViewModel, r: NightReturn, bed: Lodging, from: Spot, tonight: Boolean) {
    val ctx = LocalContext.current
    var open by remember(r) { mutableStateOf(false) }
    val b = r.best
    if (b == null) {
        ErrorCard(when {
            r.saved != null -> "Le corse salvate per questa notte sono finite. Controlla in stazione o prendi un taxi."
            r.missed && vm.returnBy == null -> "Le corse di questa notte sono finite." + (r.morning?.let { " La prima del mattino parte alle ${it.startText} e arriva alle ${it.endText}." } ?: "") + " Ti serve un taxi."
            r.missed -> "Con i mezzi non arrivi più entro le ${vm.returnBy}. Prova \"Ultimo mezzo\" o un taxi."
            else -> "Non trovo corse serali con orario per questo tragitto. Controlla con Google Maps o in stazione."
        })
        return
    }
    val leave = leaveBy(r, b, from)
    GlassCard(onClick = { open = !open }) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (vm.returnBy == null) "🌙 Ultimo rientro comodo" else "🌙 Per essere in hotel entro le ${vm.returnBy}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
            Text(if (leave <= Instant.now()) "Muoviti adesso" else "Muoviti entro le ${leave.hm(b.startZone)}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Partenza ${b.startText} → in hotel ${b.endText} · ${durationText(b.minutes)} · " + (if (b.transfers == 0) "diretto" else if (b.transfers == 1) "1 cambio" else "${b.transfers} cambi") + " · a piedi ${b.walkMinutes} min", style = MaterialTheme.typography.bodyMedium)
            b.tightestChange?.takeIf { it < Nights.SAFE_CHANGE }?.let { Text("⚠️ Cambio stretto: $it min di margine. Se puoi, parti con una corsa prima.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            val last = r.rides.first()
            if (last.start > b.start) Text("Ultimissima possibilità: ${last.startText}, con ${last.walkMinutes} min a piedi" + (last.tightestChange?.let { " e $it min di margine nel cambio" } ?: "") + ".", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            if (vm.returnNight().let { it.monthValue == 12 && it.dayOfMonth == 31 }) Text("La notte di Capodanno molte linee girano più a lungo o tutta la notte: verifica in stazione.", style = MaterialTheme.typography.bodySmall)
            if (Land.of(bed.pos).code != "JP" && b.start.local(b.startZone).hour in 1..4) Text("A quest'ora girano solo i bus notturni: più tardi possono passarne altri.", style = MaterialTheme.typography.bodySmall)
            if (open) { HorizontalDivider(Modifier.padding(vertical = 4.dp)); TripDetail(vm, b) }
            FlowRow {
                TextButton({ open = !open }) { Text(if (open) "Chiudi" else "Dettagli") }
                if (leave > Instant.now() && minutesBetween(Instant.now(), leave) < 24 * 60) TextButton({ ctx.alarm(leave, "Rientro a ${bed.name}: ultimo mezzo ${b.startText}") }) { Text("⏰ Sveglia") }
                TextButton({ ctx.open(mapsTransit(from.pos, bed.pos)) }) { Text("Maps") }
            }
        }
    }
}

/** Quando muoversi: con orari salvati da un altro punto si toglie anche la strada per arrivarci. */
internal fun leaveBy(r: NightReturn, b: Itinerary, from: Spot): Instant {
    val reach = r.saved?.takeIf { Geo.km(it.from, from.pos) > 0.4 }?.let { s -> it.viaggio.giappone.net.Transit.walkMinutes(from.pos, s.from) } ?: 0
    return Nights.leave(b).minusSeconds(reach * 60L)
}

/** Taxi: stima, app di prenotazione e indirizzo da mostrare. */
@Composable
fun TaxiCard(from: Spot, to: Spot, bed: Lodging? = null, at: Instant = Instant.now()) {
    val ctx = LocalContext.current
    var show by remember { mutableStateOf(false) }
    val land = Land.of(from.pos); val italy = land.italy; val km = Geo.km(from.pos, to.pos) * 1.35
    val others = taxiApps(land.code)
    val t = remember(from.pos, to.pos, at.epochSecond / 1800) { TaxiEstimate.of(from.pos, to.pos, at) }
    GlassCard {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("🚕 In taxi", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
            if (km > 60) Text("Troppo lontano per un taxi: circa ${km.toInt()} km.", style = MaterialTheme.typography.bodyMedium)
            else {
                if (t == null) {
                    Text("circa ${Geo.distanceText(km)} · ${durationText(TaxiEstimate.minutes(km))}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Le tariffe di ${land.label} non le conosco: il prezzo lo vedi nell'app prima di confermare.", style = MaterialTheme.typography.bodySmall)
                } else Text("circa ${if (italy) "€ " else "¥"}%,d–%,d · %s".format(java.util.Locale.ITALY, t.low, t.high, durationText(t.minutes)), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (t != null) Text("Stima su circa ${Geo.distanceText(t.km)} con le tariffe di ${if (italy) "Milano" else "Tokyo"}" + (if (t.night) ", supplemento notturno compreso" else "") + ". Chiamata via app e pedaggi esclusi.", style = MaterialTheme.typography.bodySmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassChip(true, { ctx.uber(from, to) }) { Text("Uber") }
                    others.forEach { (name, pkg) -> GlassAction({ ctx.taxiApp(pkg, to, bed) }, { Text(name) }) }
                    if (bed != null && !italy) GlassAction({ show = true }, { Text("🪧 Mostra al tassista") })
                }
                Text("Uber si apre con la destinazione già scritta" + (if (land.japan || italy) ". " else ", dove il servizio c'è. ") + (if (others.isEmpty()) "" else "Per ${others.joinToString(" e ") { it.first }} copio la destinazione: incollala nella ricerca. ") + "La corsa la confermi tu nell'app.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (show && bed != null) DriverCard(bed) { show = false }
}

/** Le app di taxi più usate nel paese, oltre a Uber. */
private fun taxiApps(code: String): List<Pair<String, String>> = when (code) {
    "JP" -> listOf("GO" to "com.dena.automotive.taxibell", "DiDi" to "com.didiglobal.passenger")
    "IT", "DE", "ES", "IE", "GR", "AT", "GB" -> listOf("Freenow" to "taxi.android.client")
    "TH", "ID", "MY", "SG", "VN", "PH", "KH", "MM" -> listOf("Grab" to "com.grabtaxi.passenger")
    "FR", "PT", "PL", "CZ", "HU", "HR", "SK", "SI", "RO", "EE", "LV", "LT", "FI", "SE", "MT", "CY", "ZA", "KE", "GH", "NG", "TN" -> listOf("Bolt" to "ee.mtakso.client")
    else -> emptyList()
}

/** Cartello a tutto schermo per il tassista. */
@Composable
internal fun DriverCard(l: Lodging, close: () -> Unit) = WholeWindow(close, true) {
    Paper { Surface(Modifier.fillMaxSize(), color = Color.White) {
        Column(Modifier.safeDrawingPadding().padding(24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            val japan = Land.of(l.pos).japan; val lang = Phrases.of(Land.of(l.pos).code) ?: if (Land.of(l.pos).italy) Phrases.italian else Phrases.english
            Foreign(if (japan) "ここまでお願いします。" else lang[Phrases.Key.TAXI], lang, 30)
            Text(l.localName.ifBlank { l.name }, fontSize = 36.sp, lineHeight = 46.sp, fontWeight = FontWeight.Bold)
            if (l.localName.isNotBlank() && l.localName != l.name) Text(l.name, fontSize = 22.sp)
            if (l.taxiNote.isNotBlank()) Text(l.taxiNote, fontSize = 28.sp, lineHeight = 38.sp)
            if (japan && l.localArea.isNotBlank()) Text("${l.localArea} 付近", fontSize = 26.sp, lineHeight = 36.sp)
            Text("(\"Mi porti qui, per favore.\")" + if (l.taxiNote.isBlank()) " Per essere sicuro aggiungi indirizzo o telefono dell'hotel: aiuta il tassista a trovarlo." else "", style = MaterialTheme.typography.bodySmall)
            Button(close) { Text("Chiudi") }
        }
    } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LodgingDialog(vm: AppViewModel, start: Lodging, close: () -> Unit) {
    val ctx = LocalContext.current
    var l by remember { mutableStateOf(start) }
    var move by remember { mutableStateOf(false) }
    val saved = vm.lodgings.any { it.id == l.id }
    val wrong = l.checkIn != null && l.checkOut != null && l.checkOut!! <= l.checkIn!!
    val half = (l.checkIn == null) != (l.checkOut == null)
    val clash = l.takeIf { it.dated }?.let { a -> vm.rooms.firstOrNull { b -> b.id != a.id && b.dated && a.checkIn!! < b.checkOut!! && b.checkIn!! < a.checkOut!! } }
    if (move) SearchDialog(vm, "Dove dormi?", { s -> l = l.copy(name = s.bed, pos = s.pos, localName = "", localArea = ""); move = false }, { move = false }, listOf(vm.here), hotels = true)
    WriteDialog(
        onDismissRequest = close, title = { Text("Alloggio") }, containerColor = sheet(), shape = PanelShape,
        confirmButton = { TextButton({ vm.saveLodging(l.copy(name = l.name.trim())); close() }, enabled = l.name.isNotBlank() && !wrong && !half) { Text("Salva") } },
        dismissButton = { Row { if (saved) TextButton({ vm.removeLodging(l); close() }) { Text("Elimina") }; TextButton(close) { Text("Annulla") } } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(l.name, { l = l.copy(name = it) }, Modifier.fillMaxWidth(), label = { Text("Nome") }, singleLine = true)
                FlowRow { TextButton({ move = true }) { Text("Cambia posizione") }; TextButton({ ctx.open("https://www.google.com/maps/search/?api=1&query=${l.pos.lat},${l.pos.lon}") }) { Text("Verifica su Maps") } }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassButton({ ctx.pickDate(l.checkIn ?: LocalDate.now(ZONE), null) { d -> l = l.copy(checkIn = d, checkOut = l.checkOut?.takeIf { it > d } ?: d.plusDays(1)) } }) { Text(l.checkIn?.let { "Dal ${it.format(dayFormat)}" } ?: "Check-in") }
                    GlassButton({ ctx.pickDate(l.checkOut ?: (l.checkIn ?: LocalDate.now(ZONE)).plusDays(1), null) { l = l.copy(checkOut = it) } }) { Text(l.checkOut?.let { "Al ${it.format(dayFormat)}" } ?: "Check-out") }
                }
                if (l.checkIn != null || l.checkOut != null) TextButton({ l = l.copy(checkIn = null, checkOut = null) }) { Text("Togli le date") }
                if (wrong) Text("Il check-out deve essere dopo il check-in.", color = MaterialTheme.colorScheme.error)
                if (half) Text("Scegli sia il check-in sia il check-out.", color = MaterialTheme.colorScheme.error)
                clash?.let { Text("Le date si sovrappongono a ${it.name}: nelle notti in comune vale quello con il check-in più recente.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassChip(l.booked, { l = l.copy(booked = true) }) { Text("Prenotato") }
                    GlassChip(!l.booked, { l = l.copy(booked = false) }) { Text("Da prenotare") }
                }
                OutlinedTextField(l.booking, { l = l.copy(booking = it) }, Modifier.fillMaxWidth(), label = { Text("Note prenotazione") }, placeholder = { Text("Sito, codice, pagato o no, orario check-in") }, maxLines = 4)
                OutlinedTextField(l.taxiNote, { l = l.copy(taxiNote = it) }, Modifier.fillMaxWidth(), label = { Text(if (Land.of(l.pos).japan) "Indirizzo giapponese o telefono" else "Indirizzo nella lingua del posto o telefono") }, maxLines = 3)
                Text("Copialo dalla prenotazione: serve al tassista.", style = MaterialTheme.typography.bodySmall)
            }
        },
    )
}

internal fun Context.alarm(at: Instant, label: String) {
    // La sveglia usa l'ora del telefono, che potrebbe non essere quella del posto.
    val z = at.atZone(ZoneId.systemDefault())
    try {
        startActivity(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, z.hour).putExtra(AlarmClock.EXTRA_MINUTES, z.minute).putExtra(AlarmClock.EXTRA_MESSAGE, label))
    } catch (_: ActivityNotFoundException) { Toast.makeText(this, "Nessuna app orologio trovata", Toast.LENGTH_SHORT).show() }
}

fun uberLink(from: Spot, to: Spot): String {
    val start = if (from.gps) "pickup=my_location" else "pickup[latitude]=${from.pos.lat}&pickup[longitude]=${from.pos.lon}&pickup[nickname]=${Uri.encode(from.name)}"
    return "uber://?action=setPickup&$start&dropoff[latitude]=${to.pos.lat}&dropoff[longitude]=${to.pos.lon}&dropoff[nickname]=${Uri.encode(to.name)}"
}

private fun Context.uber(from: Spot, to: Spot) {
    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uberLink(from, to))).setPackage("com.ubercab").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    catch (_: ActivityNotFoundException) {
        Toast.makeText(this, "App Uber non installata: apro la pagina per scaricarla", Toast.LENGTH_LONG).show()
        open("https://play.google.com/store/apps/details?id=com.ubercab")
    }
}

/** Le altre app non hanno un link pubblico con destinazione: si apre l'app con l'indirizzo negli appunti. */
private fun Context.taxiApp(pkg: String, to: Spot, bed: Lodging?) {
    val text = bed?.let { b -> b.taxiNote.ifBlank { b.localName.ifBlank { b.name } } } ?: to.name
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Destinazione", text))
    val i = packageManager.getLaunchIntentForPackage(pkg)
    if (i != null) { startActivity(i); Toast.makeText(this, "Destinazione copiata: incollala nella ricerca", Toast.LENGTH_LONG).show() }
    else { Toast.makeText(this, "App non installata: apro la pagina per scaricarla", Toast.LENGTH_LONG).show(); open("https://play.google.com/store/apps/details?id=$pkg") }
}