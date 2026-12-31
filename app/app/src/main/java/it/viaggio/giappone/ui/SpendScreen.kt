package it.viaggio.giappone.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.core.*
import java.time.LocalDate

private fun coin(c: String) = try { java.util.Currency.getInstance(c).getDisplayName(java.util.Locale.ITALIAN).replaceFirstChar { it.uppercase() } } catch (_: IllegalArgumentException) { c }
/** Il cambio da rimettere nel campo, senza punti: 173,33 yen ma 0,8712 sterline. */
private fun rateText(r: Double) = (if (r >= 20) "%.2f" else "%.4f").format(java.util.Locale.ITALY, r)
/** Le monete da scegliere: prima le più usate, poi in ordine di nome. */
internal fun currencies(): List<Pair<String, String>> = Money.all.map { it to "${coin(it)} ($it)" }.sortedWith(compareBy({ Money.common.indexOf(it.first).let { i -> if (i < 0) 99 else i } }, { it.second }))
private fun AppViewModel.who(id: String) = people.firstOrNull { it.id == id }?.name ?: "Qualcuno"

/** Una riga con la scelta da un elenco lungo: valute, paesi, lingue. */
@Composable
internal fun PickList(title: String, items: List<Pair<String, String>>, close: () -> Unit, onPick: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    val shown = remember(q, items) { items.filter { q.isBlank() || it.second.contains(q.trim(), true) || it.first.equals(q.trim(), true) } }
    WriteDialog(close, { TextButton(close) { Text("Chiudi") } }, containerColor = sheet(), shape = PanelShape, title = { Text(title) }, scroll = false, text = { Column {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text("Cerca") }, singleLine = true)
        LazyColumn(Modifier.weight(1f, false).heightIn(max = 360.dp)) { items(shown, { it.first }) { (k, l) -> Text(l, Modifier.fillMaxWidth().clickable { onPick(k); close() }.padding(vertical = 12.dp)) } }
        if (shown.isEmpty()) Text("Non lo trovo.", Modifier.padding(top = 8.dp))
    } })
}

/** Quanto si è speso, chi ha pagato e chi deve quanto a chi. */
@Composable
fun SpendScreen(vm: AppViewModel, close: () -> Unit) {
    val ctx = LocalContext.current; var edit by remember { mutableStateOf<Expense?>(null) }; var team by remember { mutableStateOf(false) }; var pay by remember { mutableStateOf<Accounts.Debt?>(null) }
    KeepRates(vm)
    val sum = remember(vm.spends) { Accounts.of(vm.spends) }; val far = vm.newCurrency(); val rate = vm.rates?.of(far); val shown = if (far == "EUR") "USD" else far
    FullPage("Spese", if (vm.people.isEmpty()) null else "Segna chi ha pagato: i conti li fa l'app.", close, {
        if (vm.people.isNotEmpty()) Button({ edit = vm.newSpend() }, Modifier.weight(1f)) { Text("＋ Aggiungi una spesa") }
        TextButton(close) { Text("Chiudi") }
    }) {
        if (vm.people.isEmpty()) { item { FirstNames(vm) }; item { RateCard(vm, shown) } }
        else {
            item { GlassCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Speso finora", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                Text(Money.text(sum.total, "EUR"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                if (vm.people.size > 1) vm.people.forEach { p -> Text("${p.name}: ha pagato ${Money.text(sum.paid[p.id] ?: 0, "EUR")}, la sua parte è ${Money.text(sum.share[p.id] ?: 0, "EUR")}", style = MaterialTheme.typography.bodyMedium) }
                val kinds = vm.spends.filter { it.kind != SpendKind.PAREGGIO && it.euro != null }.groupBy { it.kind }.mapValues { (_, l) -> l.sumOf { it.euro!! } }.entries.sortedByDescending { it.value }
                if (kinds.size > 1) Text(kinds.joinToString("   ") { "${it.key.emoji} ${Money.text(it.value, "EUR")}" }, style = MaterialTheme.typography.bodySmall)
                TextButton({ team = true }, contentPadding = PaddingValues(0.dp)) { Text("Chi viaggia: ${vm.people.joinToString(", ") { it.name }}") }
            } } }
            item { RateCard(vm, shown) }
            if (vm.people.size > 1 && vm.spends.isNotEmpty()) item { GlassCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("I conti", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                if (sum.debts.isEmpty()) Text("✓ Siete pari", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                sum.debts.forEach { d ->
                    Text("${vm.who(d.from)} deve dare ${Money.text(d.cents, "EUR")} ${vm.toWhom(d.to)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (far != "EUR") Money.fromEuro(d.cents, far, rate)?.let { Text("circa ${Money.text(it, far)}", style = MaterialTheme.typography.bodySmall) }
                    TextButton({ pay = d }, contentPadding = PaddingValues(0.dp)) { Text("Segna come restituiti") }
                }
                TextButton({ ctx.sendText(vm.accountsText(sum)) }, contentPadding = PaddingValues(0.dp)) { Text("📤 Manda i conti") }
            } } }
            if (sum.left.isNotEmpty()) item { ErrorCard("${if (sum.left.size == 1) "Una spesa è fuori" else "${sum.left.size} spese sono fuori"} dai conti: manca il cambio. Arriva da solo con internet, oppure tocca la spesa e scrivilo tu.") }
            if (vm.spends.isEmpty()) item { InfoCard("Ancora nessuna spesa. Puoi scriverle in euro o nella moneta del posto, anche senza internet.") }
            vm.spends.groupBy { it.date }.toSortedMap(reverseOrder()).forEach { (d, l) ->
                item("d$d") { Text(d.format(dayFormat) + l.filter { it.kind != SpendKind.PAREGGIO }.sumOf { it.euro ?: 0 }.let { if (it > 0) "  ·  ${Money.text(it, "EUR")}" else "" }, Modifier.padding(start = 4.dp, top = 6.dp), fontWeight = FontWeight.SemiBold) }
                items(l.reversed(), { it.id }) { e -> SpendRow(vm, e) { edit = e } }
            }
            if (vm.spends.isNotEmpty()) item { Text("Hai sbagliato? Tocca la spesa per correggerla, o il cestino per cancellarla. Ogni spesa tiene il cambio del momento in cui la scrivi: la tua banca può applicarne uno un po' diverso.", Modifier.padding(4.dp), style = MaterialTheme.typography.bodySmall) }
        }
    }
    edit?.let { SpendDialog(vm, it) { edit = null } }
    if (team) TeamDialog(vm) { team = false }
    pay?.let { d -> AlertDialog({ pay = null }, { TextButton({ vm.settle(d); pay = null }) { Text("Sì, segna") } }, dismissButton = { TextButton({ pay = null }) { Text("Annulla") } }, containerColor = sheet(), shape = PanelShape, title = { Text("Soldi restituiti?") },
        text = { Text("${vm.who(d.from)} ha dato ${Money.text(d.cents, "EUR")} ${vm.toWhom(d.to)}. L'app lo segna soltanto: non sposta soldi.") }) }
}

/** "a Bruno", "ad Anna". */
private fun AppViewModel.toWhom(id: String) = who(id).let { (if (it.firstOrNull()?.lowercaseChar()?.let { c -> c in "aàáâä" } == true) "ad " else "a ") + it }

private fun AppViewModel.accountsText(s: Accounts.Sum) = buildString {
    append("Spese di ${boxTitle()}: ${Money.text(s.total, "EUR")}\n"); people.forEach { append("${it.name}: ha pagato ${Money.text(s.paid[it.id] ?: 0, "EUR")}, la sua parte è ${Money.text(s.share[it.id] ?: 0, "EUR")}\n") }
    append(if (s.debts.isEmpty()) "Siamo pari." else s.debts.joinToString("\n") { "${who(it.from)} deve dare ${Money.text(it.cents, "EUR")} ${toWhom(it.to)}" })
    if (s.left.isNotEmpty()) append("\n(${s.left.size} spese senza cambio non sono contate)")
}

/** Il cambio di adesso, da toccare per fare un conto. */
@Composable
private fun RateCard(vm: AppViewModel, cur: String) = GlassCard(onClick = { vm.showRates = true }) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("💱", style = MaterialTheme.typography.titleLarge); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(vm.rates?.line("EUR", cur) ?: "Cambio", fontWeight = FontWeight.Medium)
            Text(vm.rates?.told(cur, now = rememberNow()).orEmpty().let { if (it.isNotEmpty()) "Cambio $it" else if (vm.rating) "Lo cerco…" else "Arriva appena c'è internet" }, style = MaterialTheme.typography.bodySmall)
        }
        Text("Converti", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
    }
}

@Composable
private fun SpendRow(vm: AppViewModel, e: Expense, onClick: () -> Unit) = GlassCard(onClick = onClick) {
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 2.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(e.kind.emoji, style = MaterialTheme.typography.titleLarge); Spacer(Modifier.width(12.dp))
        val all = e.parts.size == vm.people.size && vm.people.size > 1
        Column(Modifier.weight(1f)) {
            if (e.kind == SpendKind.PAREGGIO) { Text("${vm.who(e.payer)} ha restituito ${vm.toWhom(e.parts.first())}", fontWeight = FontWeight.Medium) }
            else {
                Text(e.what.ifBlank { e.kind.label }, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (vm.people.size > 1) Text("Ha pagato ${vm.who(e.payer)}, " + if (all) "per tutti" else "per ${e.parts.joinToString(" e ") { vm.who(it) }}", style = MaterialTheme.typography.bodySmall)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(Money.text(e.minor, e.cur), fontWeight = FontWeight.SemiBold)
            if (e.cur != "EUR") Text(e.euro?.let { Money.text(it, "EUR") } ?: "senza cambio", style = MaterialTheme.typography.bodySmall)
        }
        IconButton({ vm.dropSpend(e) }) { Icon(Icons.Outlined.Delete, "Cancella ${e.what.ifBlank { e.kind.label }}, ${Money.text(e.minor, e.cur)}", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun FirstNames(vm: AppViewModel) = GlassCard {
    var a by rememberSaveable { mutableStateOf("") }; var b by rememberSaveable { mutableStateOf("") }; val same = a.isNotBlank() && a.trim().equals(b.trim(), true)
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Chi viaggia?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text("Così l'app sa chi ha pagato e chi deve quanto a chi. Scrivi i nomi, non \"io\": valgono anche sul telefono dell'altro.")
        Name(a, "Il tuo nome") { a = it }; Name(b, "Chi viaggia con te (se c'è)") { b = it }
        if (same) Text("I due nomi sono uguali: cambiane uno.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        Button({ vm.addPerson(a); vm.addPerson(b) }, enabled = a.isNotBlank() && !same) { Text("Comincia") }
    }
}
@Composable private fun Name(v: String, label: String, on: (String) -> Unit) = OutlinedTextField(v, { on(it.take(30)) }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))

@Composable
private fun TeamDialog(vm: AppViewModel, close: () -> Unit) {
    var new by remember { mutableStateOf("") }; val names = remember { mutableStateMapOf<String, String>().apply { vm.people.forEach { put(it.id, it.name) } } }
    val taken = vm.people.any { (names[it.id] ?: it.name).trim().equals(new.trim(), true) }
    WriteDialog(close, { TextButton({ vm.people.forEach { p -> names[p.id]?.takeIf { it.isNotBlank() && it.trim() != p.name }?.let { vm.savePerson(p.copy(name = it)) } }; if (new.isNotBlank() && !taken) vm.addPerson(new); close() }, enabled = new.isBlank() || !taken) { Text("Salva") } }, dismissButton = { TextButton(close) { Text("Annulla") } }, containerColor = sheet(), shape = PanelShape,
        title = { Text("Chi viaggia") }, text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            vm.people.forEach { p -> Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Name(names[p.id] ?: p.name, "Nome") { names[p.id] = it } }; if (vm.people.size > 1 && vm.canDrop(p)) TextButton({ vm.dropPerson(p) }) { Text("Togli") } } }
            if (vm.people.size < Person.MAX) Name(new, "Aggiungi una persona") { new = it }
            if (taken && new.isNotBlank()) Text("Questo nome c'è già.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Text("Chi compare in una spesa non si può togliere, altrimenti i conti cambierebbero. Una persona aggiunta adesso non entra nelle spese già scritte.", style = MaterialTheme.typography.bodySmall)
        } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpendDialog(vm: AppViewModel, start: Expense, close: () -> Unit) {
    val ctx = LocalContext.current; val old = vm.spends.any { it.id == start.id }; val back = start.kind == SpendKind.PAREGGIO
    var e by remember { mutableStateOf(start) }; var amount by remember { mutableStateOf(if (start.minor > 0) Money.plain(start.minor, start.cur) else "") }
    var rate by remember { mutableStateOf(start.rate?.takeIf { start.cur != "EUR" }?.let(::rateText).orEmpty()) }; var own by remember { mutableStateOf(false) }; var more by remember { mutableStateOf(false) }
    // Il cambio toccato a mano vince; altrimenti si tiene quello intero, non quello arrotondato che si legge.
    val r = if (e.cur == "EUR") null else if (own) rate.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } else e.rate
    val minor = Money.parse(amount, e.cur); val euro = minor?.let { Money.toEuro(it, e.cur, r) }
    val near = remember { (listOf(start.cur, "EUR") + vm.tripCodes().map(Money::of) + vm.spends.takeLast(20).map { it.cur }).distinct().take(5) }
    fun currency(c: String) { val x = if (c == start.cur && start.rate != null) start.rate else vm.rates?.of(c); own = false; e = e.copy(cur = c, rate = x); rate = x?.takeIf { c != "EUR" }?.let(::rateText).orEmpty() }
    if (more) PickList("Moneta", remember { currencies() }, { more = false }, ::currency)
    WriteDialog(close, { TextButton({ vm.saveSpend(e.copy(minor = minor!!, rate = r, what = e.what.trim())); if (!back) vm.usedCurrency(e.cur); close() }, enabled = minor != null && e.payer.isNotBlank() && e.parts.isNotEmpty()) { Text("Salva") } }, containerColor = sheet(), shape = PanelShape,
        dismissButton = { if (old) TextButton({ vm.dropSpend(start); close() }) { Text("Elimina") }; TextButton(close) { Text("Annulla") } }, title = { Text(if (back) "Soldi restituiti" else if (old) "Spesa" else "Nuova spesa") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(amount, { amount = it.take(16) }, Modifier.fillMaxWidth(), label = { Text("Quanto (${e.cur})") }, singleLine = true, isError = amount.isNotBlank() && minor == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), textStyle = MaterialTheme.typography.headlineSmall,
                supportingText = if (amount.isNotBlank() && minor == null) ({ Text("Non capisco l'importo.") }) else if (e.cur != "EUR" && euro != null) ({ Text("circa ${Money.text(euro, "EUR")}") }) else null)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { (near + e.cur).distinct().forEach { c -> GlassChip(e.cur == c, { currency(c) }) { Text(c) } }; GlassAction({ more = true }, { Text("Altra…") }) }
            if (e.cur != "EUR") OutlinedTextField(rate, { rate = it.take(14); own = true }, Modifier.fillMaxWidth(), label = { Text("Quanti ${e.cur} per 1 €") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), supportingText = if (r == null) ({ Text("Il cambio arriva da solo con internet, oppure scrivilo tu.") }) else if (own) null else ({ Text(if (r == vm.rates?.of(e.cur)) "Cambio ${vm.rates!!.told(e.cur)}" else "Il cambio di quando l'hai scritta") }))
            if (!back) {
                OutlinedTextField(e.what, { e = e.copy(what = it.take(120)) }, Modifier.fillMaxWidth(), label = { Text("Cosa (facoltativo)") }, singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { SpendKind.entries.filter { it != SpendKind.PAREGGIO }.forEach { k -> GlassChip(e.kind == k, { e = e.copy(kind = k) }) { Text("${k.emoji} ${k.label}") } } }
            }
            if (vm.people.size > 1) {
                Text(if (back) "Chi li ha dati" else "Chi ha pagato", fontWeight = FontWeight.Medium); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { vm.people.forEach { p -> GlassChip(e.payer == p.id, { e = e.copy(payer = p.id) }) { Text(p.name) } } }
                Text(if (back) "A chi" else "Per chi, in parti uguali", fontWeight = FontWeight.Medium); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { vm.people.forEach { p -> GlassChip(p.id in e.parts, { e = e.copy(parts = if (back) setOf(p.id) else if (p.id in e.parts) e.parts - p.id else e.parts + p.id) }) { Text(p.name) } } }
                if (e.parts.isEmpty()) Text("Scegli almeno una persona.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            TextButton({ ctx.pickDate(e.date, null) { e = e.copy(date = it) } }, contentPadding = PaddingValues(0.dp)) { Text("📅 ${if (e.date == LocalDate.now(ZONE)) "Oggi" else e.date.format(dayFormat)}") }
        } })
}
