package it.viaggio.giappone.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.core.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Finché la pagina è aperta e si vede, i cambi si tengono aggiornati: ogni cinque minuti si guarda se possono essercene di nuovi. */
@Composable
internal fun KeepRates(vm: AppViewModel) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(vm.online) { owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { vm.freshRates(); delay(5 * 60_000L) } } }
}

/** Quanto fa una cifra in un'altra moneta, con il cambio dal vivo. Senza internet vale l'ultimo letto. */
@Composable
fun RateScreen(vm: AppViewModel, close: () -> Unit) {
    KeepRates(vm)
    val scope = rememberCoroutineScope(); val r = vm.rates
    var from by rememberSaveable { mutableStateOf(vm.newCurrency().takeIf { it != "EUR" } ?: "USD") }; var to by rememberSaveable { mutableStateOf("EUR") }
    var amount by rememberSaveable { mutableStateOf("") }; var pick by rememberSaveable { mutableStateOf("") }; var note by remember { mutableStateOf<String?>(null) }
    var spend by remember { mutableStateOf<Expense?>(null) }
    val near = remember { (listOf(from) + vm.tripCodes().map(Money::of) + vm.spends.takeLast(20).map { it.cur } + listOf("USD", "GBP", "CHF", "JPY")).filter { it != "EUR" }.distinct().take(4) }
    val typed = Money.parse(amount, from); val example = Money.sample(from, r); val minor = if (amount.isBlank()) example else typed; val out = minor?.let { Money.turn(it, from, to, r) }
    FullPage("Cambio", "Scrivi quanto costa: ti dico quanto fa.", close, {
        if (vm.people.isNotEmpty()) Button({ spend = vm.newSpend().copy(minor = typed!!, cur = from, rate = if (from == "EUR") null else r?.of(from)) }, Modifier.weight(1f), enabled = typed != null) { Text("＋ Segna come spesa") }
        TextButton(close) { Text("Chiudi") }
    }) {
        item { GlassCard { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(amount, { amount = it.take(16) }, Modifier.weight(1f), label = { Text("Quanto") }, placeholder = { Text(Money.plain(example, from), style = MaterialTheme.typography.headlineSmall) }, singleLine = true, isError = amount.isNotBlank() && typed == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), textStyle = MaterialTheme.typography.headlineSmall)
                GlassAction({ pick = "from" }, { Text("$from ▾") })
            }
            if (amount.isNotBlank() && typed == null) Text("Non capisco l'importo.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (minor == null) "" else if (out == null) "Manca il cambio" else if (out == 0L) "meno di ${Money.text(1, to)}" else Money.text(out, to), Modifier.weight(1f), style = if (out == null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                GlassAction({ pick = "to" }, { Text("$to ▾") })
            }
            if (amount.isBlank() && out != null) Text("Un esempio: ${Money.text(example, from)}.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) { near.forEach { c -> val on = c == from || c == to; GlassChip(on, { if (!on) { if (from == "EUR") to = c else from = c } }) { Text(c) } } }
                GlassAction({ val x = from; from = to; to = x }, { Text("⇅ Inverti") })
            }
        } } }
        item { GlassCard { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // Verso l'euro si comincia dalla riga che si legge dappertutto: quanto vale un euro.
            val (a, b) = if (to == "EUR") Pair(to, from) else Pair(from, to); val one = r?.line(a, b); val told = r?.told(from, to, now = rememberNow()).orEmpty()
            if (from == to) Text("È la stessa moneta: scegline un'altra.")
            else if (one == null) Text(if (vm.rating) "Cerco il cambio…" else if (vm.online) "Il cambio non è ancora arrivato." else "Senza internet non ho un cambio per questa moneta: apri questa pagina una volta con la rete.")
            else {
                Text(one, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); r.line(b, a)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                Text("Cambio $told.", Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.Medium)
                val off = listOf(from, to).firstOrNull { r.rate(it)?.off == true }; val plain = listOf(from, to).any { it != "EUR" && r.rate(it)?.at == null }
                Text(if (off != null) "Per $off le fonti non sono d'accordo: uso il cambio ufficiale. Sul posto può essere diverso, chiedi prima di pagare."
                    else if (plain) "Lo pubblicano le banche centrali una volta al giorno (Frankfurter)." else "Si rinnova ogni ora (exchangerate.fun).", style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ scope.launch { note = null; note = vm.askRates() } }, enabled = !vm.rating, contentPadding = PaddingValues(0.dp)) { Text(if (vm.rating) "Aggiorno…" else "Aggiorna adesso") }
                note?.takeIf { !vm.rating }?.let { Text(it, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodySmall) }
            }
        } } }
        item { Text("La tua banca e gli uffici di cambio di solito ne applicano uno un po' meno conveniente, a volte con una commissione. L'app chiede solo i cambi: gli importi restano sul telefono.", Modifier.padding(4.dp), style = MaterialTheme.typography.bodySmall) }
    }
    if (pick.isNotEmpty()) PickList("Moneta", remember { currencies() }, { pick = "" }) { c -> if (pick == "from") { if (c == to) to = from; from = c } else { if (c == from) from = to; to = c } }
    spend?.let { s -> SpendDialog(vm, s) { if (vm.spends.any { it.id == s.id }) vm.message = "Segnata tra le spese."; spend = null } }
}
