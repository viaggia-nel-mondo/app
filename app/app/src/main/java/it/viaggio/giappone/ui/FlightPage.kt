package it.viaggio.giappone.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.Spot
import it.viaggio.giappone.core.*
import java.time.Instant
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** Da dove, verso dove, a che ora e se è l'ora di arrivo: apre Trasporti già compilato. */
typealias GoThere = (Spot?, Spot, ZonedDateTime, Boolean) -> Unit

/** Il volo senza codice da mostrare: quanto manca, il check-in e la strada per l'aeroporto. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlightPage(vm: AppViewModel, t: Ticket, go: GoThere, foot: @Composable () -> Unit, edit: () -> Unit, close: () -> Unit) {

    FullPage("Il tuo volo", null, close, { Button(close, Modifier.weight(1f)) { Text("Chiudi") } }) {
        item { TicketCard(t, onClick = null) }
        item { FlightDetails(vm, t, go, edit) { vm.askCode(t) } }
        item { GlassButton({ vm.askCode(t) }, Modifier.fillMaxWidth()) { Text("Aggiungi il QR code") } }
        item { foot() }
    }

}

@Composable
fun FlightDetails(vm: AppViewModel, t: Ticket, go: GoThere, edit: () -> Unit, add: () -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val ctx = LocalContext.current; val now = rememberNow(); val times = remember(t) { Sky.times(t) }; val a = t.start; val b = t.end
    val plan = remember(t, vm.tickets) { CheckIn.plan(t, vm.tickets) }
    val chain = remember(t, vm.tickets) { Journey.chains(vm.tickets).firstOrNull { c -> c.any { it.id == t.id || it.ride(t) } } ?: listOf(t) }; val at = chain.indexOfFirst { it.id == t.id || it.ride(t) }
    if (times != null && a != null) GlassCard { Column(Modifier.padding(16.dp)) {
        val (dep, arr) = times
        Text(if (now < dep) "Manca alla partenza" else if (now < arr) "Manca all'arrivo" else "Volo concluso", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
        if (now < arr) Text(if (now < dep) CheckIn.left(now, dep, a.zone) else CheckIn.left(now, arr, b!!.zone), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Il volo dura ${durationText(minutesBetween(dep, arr))}" + if (t.arrTime == null) " circa" else "", style = MaterialTheme.typography.bodyMedium)
    } }
    if (times != null && now < times.second && plan != null) CheckInCard(vm, t, plan, now, edit, add)
    if (times != null && a != null && b != null && now < times.second) GlassCard { Column(Modifier.padding(vertical = 4.dp)) {
        val (dep, arr) = times
        if (now < dep) {
            val prev = chain.getOrNull(at - 1)
            if (prev == null) {
                val by = dep.atZone(a.zone).minusHours(CheckIn.early(a, b))
                Action("🧭", "Mezzi per l'aeroporto", "${a.name}: entro le ${by.toLocalTime()}${if (by.toLocalDate() != t.date) " di ${by.toLocalDate().format(dayFormat)}, la sera prima" else ""}, ${CheckIn.early(a, b)} ore prima del volo") {
                    // Da lontano non ha senso partire da qui: vale l'alloggio della notte prima.
                    val bed = Nights.lodging(vm.lodgings, by.toLocalDate().minusDays(1))?.takeIf { Geo.km(it.pos, a.pos) < FAR }
                    val from = if (Geo.km(vm.here.pos, a.pos) < FAR && (vm.here.gps || bed == null)) vm.here else bed?.let { Spot(it.name, it.pos) }
                    if (from == null) ctx.open(mapsTransit(null, a.pos)) else go(from, Spot(a.name, a.pos), by, true)
                }
            } else Sky.times(prev)?.second?.let { down -> val m = minutesBetween(down, dep); if (m >= 0) Action("🔁", "Coincidenza a ${prev.toText}", "Atterri con ${prev.number.ifBlank { "il volo prima" }} alle ${down.hm(a.zone)}: hai ${durationText(m)} per cambiare") { vm.shownTicket = vm.tickets.firstOrNull { it.id == prev.id }?.id ?: t.id } }
        }
        val next = chain.getOrNull(at + 1)
        if (next == null) Nights.lodging(vm.lodgings, arr.atZone(b.zone).toLocalDate())?.takeIf { Geo.km(it.pos, b.pos) < FAR }?.let { bed ->
            val out = arr.atZone(b.zone).plusMinutes(if (a.cc == b.cc) 30 else 60)
            Action("🏨", "Dall'aeroporto a ${bed.name}", "Mezzi dalle ${out.toLocalTime()}, contando l'uscita e i bagagli") { go(Spot(b.name, b.pos), Spot(bed.name, bed.pos), out, false) }
        } else Action("🔁", "Poi ${next.number.ifBlank { "il volo dopo" }} per ${next.toText}", "Parte " + (next.time?.let { "alle $it" } ?: "più tardi") + " da ${next.start?.name ?: next.fromText}") { vm.shownTicket = next.id }
        val live = t.live()
        if (live != null) Action("📡", "Segui il volo in diretta", "Posizione, quota e arrivo stimato quando è in aria") { vm.live = live }
        if (now < dep) Action("🗓️", "Aggiungi al calendario", "Si apre il tuo calendario già compilato") { ctx.calendar(t, dep, arr) }
        if (t.number.isNotBlank()) Action("🔎", "Ritardi e gate", "Cerca ${t.number} su Google") { ctx.open("https://www.google.com/search?q=" + android.net.Uri.encode("volo ${t.number}")) }
    } }
}
private const val FAR = 250.0

@Composable
private fun CheckInCard(vm: AppViewModel, t: Ticket, p: CheckIn.Plan, now: Instant, edit: () -> Unit, add: () -> Unit) {
    val ctx = LocalContext.current; val zone = p.first.start!!.zone; val s = p.state(now); val name = remember(p.rule.code) { Logos.all(ctx)[p.rule.code]?.name ?: p.rule.code }
    val ask = rememberAlertPermission { ok -> if (ok) vm.remindCheckIn(p.first, true) }
    if (t.barcode.isNotBlank()) return
    GlassCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val about = if (p.rule.sure) "" else "circa "
        Text("Check-in online", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
        Text(when (s) { CheckIn.State.PRESTO -> "Apre tra $about${CheckIn.left(now, p.open, zone)}"; CheckIn.State.APERTO -> if (p.rule.sure) "Aperto adesso" else "Dovrebbe essere aperto"; CheckIn.State.CHIUSO -> "Chiuso online" }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        fun hour(i: Instant) = i.atZone(zone).let { "${it.format(dayFormat)} alle ${i.hm(zone)}" }
        Text(when (s) {
            CheckIn.State.PRESTO -> "${hour(p.open).replaceFirstChar(Char::uppercase)}, ora di ${p.first.fromText}."
            CheckIn.State.APERTO -> if (p.rule.closes == null) "L'ora di chiusura dipende dall'aeroporto: fallo appena puoi." else "Di solito chiude tra ${CheckIn.left(now, p.close, zone)}, ${hour(p.close)}."
            CheckIn.State.CHIUSO -> "Vai al banco della compagnia in aeroporto."
        } + if (p.rule.sure) "" else " L'orario è indicativo: controlla sul sito.", style = MaterialTheme.typography.bodyMedium)
        if (p.legs.size > 1) Text("Se i voli sono in un'unica prenotazione, di solito si fa una volta per tutti: ${p.legs.joinToString(", ") { it.number }}.", style = MaterialTheme.typography.bodySmall)
        val site = { ctx.open(p.rule.url.ifBlank { "https://www.google.com/search?q=" + android.net.Uri.encode("check-in online $name") }) }
        if (s == CheckIn.State.APERTO) {
            Button(site, Modifier.fillMaxWidth()) { Text("Vai al check-in di $name") }
            GlassButton(add, Modifier.fillMaxWidth()) { Text("Aggiungi la carta d'imbarco") }
            Text("Dopo il check-in aggiungila qui: al controllo mostri il codice da questa pagina.", style = MaterialTheme.typography.bodySmall)
        } else if (s == CheckIn.State.PRESTO) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassChip(p.first.remind, { if (p.first.remind) vm.remindCheckIn(p.first, false) else ask() }) { Text(if (p.first.remind) "🔔 Ti avviso" else "🔔 Avvisami quando apre") }
            }
            GlassButton(site, Modifier.fillMaxWidth()) { Text("Pagina del check-in di $name") }
        }
        val code = t.code.ifBlank { p.legs.firstOrNull { it.code.isNotBlank() }?.code.orEmpty() }
        if (s != CheckIn.State.CHIUSO) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (code.isBlank()) "Ti servirà il codice di prenotazione." else "Codice di prenotazione: $code", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            if (code.isBlank()) TextButton(edit) { Text("Scrivilo") } else TextButton({ ctx.copy(code) }) { Text("Copia") }
        }
    } }
}

@Composable
private fun Action(icon: String, title: String, sub: String, click: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = click).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text("$icon $title", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text("›", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}


private fun Context.copy(code: String) {
    // Da Android 13 il codice copiato non si legge nell'anteprima degli appunti.
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Codice di prenotazione", code).apply {
        if (android.os.Build.VERSION.SDK_INT >= 33) description.extras = android.os.PersistableBundle().apply { putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true) }
    })
    if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(this, "Codice copiato", Toast.LENGTH_SHORT).show()
}
/** Il calendario spesso è condiviso, con la famiglia o con il lavoro: il codice di prenotazione resta fuori. */
private fun Context.calendar(t: Ticket, dep: Instant, arr: Instant) = try {
    startActivity(Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, dep.toEpochMilli()).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, arr.toEpochMilli())
        .putExtra(CalendarContract.Events.TITLE, t.title).putExtra(CalendarContract.Events.EVENT_LOCATION, t.start?.name.orEmpty()).putExtra(CalendarContract.Events.DESCRIPTION, t.copy(code = "").brief))
} catch (_: ActivityNotFoundException) { Toast.makeText(this, "Su questo telefono non c'è un'app calendario.", Toast.LENGTH_LONG).show() }
