package it.viaggio.giappone.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.core.*

/** Testo in un'altra lingua: con la sua etichetta, così caratteri e verso di lettura sono quelli giusti. */
@Composable
internal fun Foreign(text: String, l: Phrases.Lang, size: Int, bold: Boolean = true) =
    Text(text, Modifier.fillMaxWidth(), style = TextStyle(fontSize = size.sp, lineHeight = (size * 1.32f).sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, localeList = LocaleList(l.tag), textDirection = TextDirection.Content))

/** Un foglio bianco a tutto schermo da girare verso chi legge. */
@Composable
internal fun Sheet(close: () -> Unit, content: @Composable ColumnScope.() -> Unit) = WholeWindow(close, true) {
    Paper { Surface(Modifier.fillMaxSize(), color = Color.White, contentColor = Color(0xFF111111)) {
        Box(Modifier.safeDrawingPadding(), Alignment.Center) { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { content(); Button(close) { Text("Chiudi") } } }
    } }
}

private class Card(val lines: List<Pair<String, Boolean>>, val italian: List<String>)

/** Frasi da mostrare in grande, e la carta delle allergie. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WordsScreen(vm: AppViewModel, close: () -> Unit) {
    val bed = vm.tonightBed()
    // Prima la lingua di dove si è, poi quelle del viaggio.
    val codes = remember(vm.lodgings, vm.land, vm.active) { (listOf(vm.land.code) + vm.lodgings.map { Land.of(it.pos).code } + vm.active.dest).filter { it.isNotBlank() && it != "IT" }.distinct() }
    val near = remember(codes) { (codes.mapNotNull(Phrases::of) + Phrases.english).distinct().take(4) }
    var code by rememberSaveable { mutableStateOf(near.first().code) }; val l = Phrases.all.firstOrNull { it.code == code } ?: Phrases.english
    val missing = codes.firstOrNull()?.takeIf { Phrases.of(it) == null }
    var more by remember { mutableStateOf(false) }; var show by remember { mutableStateOf<Phrases.Key?>(null) }; var card by remember { mutableStateOf(false) }; var driver by remember { mutableStateOf(false) }
    val it = Phrases.italian; val bad = Phrases.Avoid.entries.filter { a -> a.name in vm.avoid }
    FullPage("Frasi da mostrare", "Tocca una frase: si apre in grande nella lingua del posto. Funziona senza internet.", close, { TextButton(close) { Text("Chiudi") } }) {
        item { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { (near + l).distinct().forEach { x -> GlassChip(x == l, { code = x.code }) { Text(x.name) } }; GlassAction({ more = true }, { Text("Altra lingua…") }) } }
        if (missing != null) item { InfoCard("Per ${Land.name(missing)} non ho la lingua del posto: uso l'inglese.") }
        item { GlassCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("La mia carta per il ristorante", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Allergie", fontWeight = FontWeight.Medium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Phrases.Avoid.entries.filter { a -> a.allergen }.forEach { a -> GlassChip(a in bad, { vm.chooseAvoid(a.name) }) { Text(it[a].substringBefore(" (")) } } }
            Text("Non mangio", fontWeight = FontWeight.Medium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Phrases.Avoid.entries.filter { a -> !a.allergen }.forEach { a -> GlassChip(a in bad, { vm.chooseAvoid(a.name) }) { Text(it[a]) } } }
            Button({ card = true }, enabled = bad.isNotEmpty()) { Text("Mostra al cameriere") }
            Text("Queste scelte restano solo su questo telefono.", style = MaterialTheme.typography.bodySmall)
        } } }
        item { ErrorCard("Traduzioni fatte con l'intelligenza artificiale e non controllate da un traduttore: possono contenere errori. Se hai un'allergia grave falle controllare prima di partire, e chiedi sempre conferma a voce.") }
        if (bed != null) item { GlassCard(onClick = { driver = true }) { Text("🚕 Al tassista: portami a ${bed.name}", Modifier.padding(14.dp), fontWeight = FontWeight.Medium) } }
        Phrases.Group.entries.forEach { g -> item(g.name) { GlassCard { Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(g.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
            Phrases.Key.entries.filter { k -> k.group == g }.forEach { k -> Text(it[k], Modifier.fillMaxWidth().clickable { show = k }.padding(vertical = 11.dp)) }
        } } } }
    }
    if (more) PickList("Lingua", Phrases.foreign.map { x -> x.code to "${x.name} · ${x.own}" }.sortedBy { x -> x.second }, { more = false }) { c -> code = c }
    show?.let { k -> Sheet({ show = null }) { Foreign(l[k], l, 38); Text(it[k], fontSize = 18.sp); if (k == Phrases.Key.TAXI && bed != null) { Foreign(bed.localName.ifBlank { bed.name }, l, 32); if (bed.taxiNote.isNotBlank()) Foreign(bed.taxiNote, l, 26, false) } } }
    if (card) Sheet({ card = false }) { AvoidCard(l, bad) }
    if (driver && bed != null) DriverCard(bed) { driver = false }
}

@Composable
private fun ColumnScope.AvoidCard(l: Phrases.Lang, bad: List<Phrases.Avoid>) {
    val all = bad.filter { it.allergen }; val no = bad.filter { !it.allergen }; val it = Phrases.italian; val en = Phrases.english; val both = l.code != "en"
    fun lines(k: Phrases.Key, x: List<Phrases.Avoid>, g: Phrases.Lang) = g[k] + " " + x.joinToString(", ") { a -> g[a] }
    @Composable fun list(k: Phrases.Key, x: List<Phrases.Avoid>) { Foreign(l[k], l, 26); x.forEach { a -> Foreign("✕ " + l[a], l, 28) } }
    if (all.isNotEmpty()) { list(Phrases.Key.ALLERGIA, all); Foreign(l[Phrases.Key.POCO], l, 22, false) }
    if (no.isNotEmpty()) list(Phrases.Key.NONMANGIO, no)
    Foreign(l[Phrases.Key.CONTIENE], l, 24); Foreign(l[Phrases.Key.CONSIGLIO], l, 22, false)
    Foreign(l[Phrases.Key.AVVISO], l, 16, false)
    HorizontalDivider()
    // L'inglese sotto: se una traduzione non è chiara, chi legge ha un secondo appiglio.
    for (g in listOfNotNull(en.takeIf { both }, it)) Text(listOfNotNull(if (all.isEmpty()) null else lines(Phrases.Key.ALLERGIA, all, g) + ". " + g[Phrases.Key.POCO], if (no.isEmpty()) null else lines(Phrases.Key.NONMANGIO, no, g) + ".", g[Phrases.Key.CONTIENE] + " " + g[Phrases.Key.CONSIGLIO], g[Phrases.Key.AVVISO]).joinToString("\n"), fontSize = 16.sp)
}
