package it.viaggio.giappone.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.core.*
import java.time.LocalDate

/** Il giro di un viaggio, giorno per giorno: da riguardare e da mandare agli amici. */
@Composable
fun TourPage(vm: AppViewModel, b: Box, close: () -> Unit) {
    val ctx = LocalContext.current; val dates = remember(b) { vm.boxDates(b) }
    var tour by remember { mutableStateOf<SharedTour?>(null) }; var ready by remember { mutableStateOf(false) }
    LaunchedEffect(b, vm.townRound) { tour = vm.tourOf(b); ready = true }
    var send by rememberSaveable { mutableStateOf(false) }; var name by rememberSaveable { mutableStateOf(vm.boxTitle(b)) }
    // Quello che resta fuori: giorno e posizione nell'elenco.
    var off by remember { mutableStateOf(emptySet<Pair<Int, Int>>()) }
    val t = tour; val seen = remember(vm.seen) { vm.seen.map { it.id }.toSet() }; val over = b.closed != null || dates != null && dates.end < LocalDate.now(ZONE)
    val list = rememberLazyListState(); LaunchedEffect(send) { list.scrollToItem(0) }
    fun mine() = t!!.rename(name).without(off)
    val some = t != null && t.places > off.size
    FullPage(if (send) "Manda il giro" else vm.boxTitle(b), if (send) null else dates?.let { "${it.start.format(dayFormat)} → ${it.end.format(dayFormat)}" }, { if (send) send = false else close() }, {
        if (send) {
            GlassButton({ ctx.sendText(mine().message(over)) }, Modifier.weight(1f), some) { Text("Messaggio") }
            Button({ ctx.sendTour(mine()) }, Modifier.weight(1.2f), some) { Text("A chi ha l'app") }
        } else { GlassButton(close, Modifier.weight(1f)) { Text("Chiudi") }; if (some) Button({ send = true }, Modifier.weight(1.4f)) { Text("Manda agli amici") } }
    }, list) {
        if (t == null) { item { if (!ready) Busy("Rimetto insieme il giro…") else InfoCard("Questo viaggio non ha le date, quindi non c'è un giro da mostrare.") }; return@FullPage }
        if (send) item { GlassCard { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it.take(SharedTour.NAME) }, Modifier.fillMaxWidth(), label = { Text("Titolo") }, singleLine = true)
            Text("\"A chi ha l'app\" manda un file: chi lo tocca vede il giro e può farlo diventare un suo viaggio. \"Messaggio\" va bene per tutti: è un testo con la mappa di ogni giorno.", style = MaterialTheme.typography.bodySmall)
            Text("🔒 Dentro ci sono solo città e luoghi. Date, alloggi, voli, biglietti, codici, note e spese restano tuoi. Togli la spunta a quello che non vuoi mandare.", style = MaterialTheme.typography.bodySmall)
        } } }
        else item { GlassCard { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(t.size, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (t.cities.isNotEmpty()) Text("📍 ${t.cities.joinToString(", ")}")
            vm.spentIn(b)?.let { Text("💶 $it spesi. Questo lo vedi solo tu.", style = MaterialTheme.typography.bodySmall) }
        } } }
        if (t.places == 0) item { InfoCard("Non ci sono luoghi salvati per questi giorni. Fino alla versione 2.7 i programmi dei giorni passati si cancellavano da soli.") }
        itemsIndexed(t.days, key = { i, _ -> i }) { i, d ->
            TourDay(i, d, dates?.start?.plusDays(i.toLong()), seen, off.filter { it.first == i }.map { it.second }.toSet().takeIf { send }) { k -> off = if (i to k in off) off - (i to k) else off + (i to k) }
        }
    }
}

/** Un giorno del giro. [off]: i luoghi tolti, quando si sceglie cosa mandare; altrimenti nullo. */
@Composable
private fun TourDay(i: Int, d: SharedTour.Day, date: LocalDate?, seen: Set<String>, off: Set<Int>?, toggle: (Int) -> Unit) = GlassCard {
    val ctx = LocalContext.current
    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(listOfNotNull("Giorno ${i + 1}", date?.takeIf { off == null }?.format(dayFormat)).joinToString(" · "), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
            if (off == null && d.items.isNotEmpty()) TextButton({ ctx.open(SharedTour.map(d.items.map { it.place })) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Mappa") }
        }
        d.city?.let { Text("📍 ${it.name}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        if (d.items.isEmpty()) Text("Giorno libero", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        d.items.forEachIndexed { k, x ->
            val on = off == null || k !in off; if (k > 0) Split(50.dp)
            Row(Modifier.fillMaxWidth().then(if (off != null) Modifier.toggleable(on, role = Role.Checkbox) { toggle(k) } else Modifier.clickable { ctx.open(mapsPlace(x.place)) }).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                PlaceThumb(x.place, 40.dp); Spacer(Modifier.width(10.dp))
                Text(x.place.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f))
                if (off != null) Checkbox(on, null, Modifier.padding(start = 10.dp, end = 4.dp))
                else if (x.place.id in seen) Text("✓ visto", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            }
        }
    }
}

/** Un giro ricevuto da un amico: prima si guarda, poi se piace diventa un viaggio. */
@Composable
fun GiftPage(vm: AppViewModel, t: SharedTour, close: () -> Unit) {
    val ctx = LocalContext.current; var ask by remember { mutableStateOf(false) }
    FullPage(t.title, "🎁 Ti hanno mandato un giro: ${t.size}." + if (t.cities.isEmpty()) "" else "\n📍 ${t.cities.joinToString(", ")}", close, {
        GlassButton(close, Modifier.weight(1f)) { Text("No, grazie") }
        Button({ ask = true }, Modifier.weight(1.4f)) { Text("Lo voglio fare") }
    }) { itemsIndexed(t.days, key = { i, _ -> i }) { i, d -> TourDay(i, d, null, emptySet(), null) { } } }
    if (ask) AlertDialog({ ask = false }, { Button({ ask = false; ctx.pickDate(LocalDate.now(ZONE).plusDays(30)) { vm.keepTour(t, it) } }) { Text("Scelgo la data") } }, dismissButton = { TextButton({ ask = false; vm.keepTour(t, null) }) { Text("Non lo so ancora") } }, containerColor = sheet(), shape = PanelShape,
        title = { Text("Quando arrivi?") }, text = { Text("Con la data metto le tappe nei giorni giusti, in un viaggio nuovo. Senza, i luoghi restano da parte tra i desideri. I tuoi altri viaggi non cambiano.") })
}
