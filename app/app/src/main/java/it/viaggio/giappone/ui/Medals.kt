package it.viaggio.giappone.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.core.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun count(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"
fun albumLine(a: Album) = "${count(a.places.size, "posto", "posti")} · ${count(a.regions.size, "regione", "regioni")} · ${count(a.countries.size, "paese", "paesi")}"
private val seenDay = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ITALIAN)

/** Quanto si è visto: paesi, medaglie e posti. */
@Composable
fun MedalsScreen(vm: AppViewModel, close: () -> Unit) {
    var country by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }; var all by rememberSaveable { mutableStateOf(false) }
    var asked by remember { mutableStateOf<SeenPlace?>(null) }
    val a = vm.album
    FullPage("Medaglie", a?.takeIf { it.regions.isNotEmpty() || it.places.isNotEmpty() }?.let(::albumLine) ?: "I posti che hai visto e quanto hai visto di ogni paese.", close, {
        GlassButton({ adding = true }, Modifier.weight(1f)) { Text("+ Posto visto") }
        Button(close, Modifier.weight(1f)) { Text("Chiudi") }
    }) {
        if (a == null) { item { Busy("Conto i posti…") }; return@FullPage }
        if (a.countries.isEmpty()) item { InfoCard("Un posto conta quando tocchi \"Segna come visto\" nella sua scheda, o da solo se apri l'app mentre sei lì. Per i viaggi già fatti usa \"+ Posto visto\": basta anche il nome di una città.") }
        items(a.countries, key = { "c" + it.cc }) { c -> CountryCard(c) { country = c.cc } }
        item { Title("Le tue medaglie", "${a.won} su ${a.medals.sumOf { it.steps.size }}") }
        items(a.medals.chunked(2), key = { "m" + it[0].name }) { row -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) { row.forEach { MedalCard(it, Modifier.weight(1f).fillMaxHeight()) }; if (row.size == 1) Spacer(Modifier.weight(1f)) } }
        if (a.places.isNotEmpty()) {
            item { Title("Posti visti", "${a.places.size}") }
            items(if (all) a.places else a.places.take(8), key = { "p" + it.id }) { s ->
                Row(Modifier.fillMaxWidth().clickable { asked = s }.padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(s.cat?.icon(Land(a.regionOf[s.id]?.cc ?: "", java.time.ZoneOffset.UTC)) ?: "📍", Modifier.width(wide(34)), fontSize = 20.sp)
                    Column(Modifier.weight(1f)) {
                        Text(s.name, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(a.regionOf[s.id]?.let { "${it.name}, ${Land.name(it.cc)}" }, s.day?.format(seenDay)).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (a.places.size > 8) item { TextButton({ all = !all }) { Text(if (all) "Mostra solo gli ultimi" else "Mostra tutti") } }
        }
        item {
            GlassCard { Row(Modifier.fillMaxWidth().toggleable(vm.seenAuto, role = Role.Switch, onValueChange = vm::chooseSeenAuto).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("Segna da solo i posti visti", fontWeight = FontWeight.Medium); Text("Quando apri l'app e sei fermo in un posto. Un messaggio te lo dice e puoi annullare.", style = MaterialTheme.typography.bodySmall) }
                Switch(vm.seenAuto, null, Modifier.padding(start = 10.dp))
            } }
        }
    }
    if (adding) SearchDialog(vm, "Dove sei già stato?", { vm.addSeen(it); adding = false }, { adding = false })
    asked?.let { s -> AlertDialog({ asked = null }, { TextButton({ asked = null }) { Text("Chiudi") } }, dismissButton = { TextButton({ vm.unsee(s); asked = null }) { Text("Togli dai posti visti") } }, title = { Text(s.name) }, containerColor = sheet(), shape = PanelShape,
        text = { Text(listOfNotNull(a?.regionOf?.get(s.id)?.let { "${Land.flag(it.cc)} ${it.name}, ${Land.name(it.cc)}" }, s.day?.let { "Visto il ${it.format(seenDay)}" }).joinToString("\n").ifBlank { "Fuori dalle regioni conosciute" }) }) }
    country?.let { cc -> CountryPage(vm, cc) { country = null } }
}

@Composable
private fun Title(text: String, side: String) = Row(Modifier.fillMaxWidth().padding(top = 10.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.Bottom) {
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); Text(side, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun CountryCard(c: Album.Country, open: () -> Unit) = GlassCard(onClick = open) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Land.flag(c.cc), fontSize = 26.sp); Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) { Text(c.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); Text(c.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text("${c.percent}%", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        }
        Bar(c.part)
    }
}
@Composable
private fun Bar(part: Float) = Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .12f))) { Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(MaterialTheme.colorScheme.secondary)) }

private val metals = listOf(Color(0xFFE3A06B) to Color(0xFF9C5A2C), Color(0xFFE9EDF2) to Color(0xFF8D98A6), Color(0xFFFFE08A) to Color(0xFFC98A12))
@Composable
private fun MedalCard(m: Medal, mod: Modifier) = GlassCard(mod) {
    Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val metal = metals.getOrNull(m.level - 1); val empty = MaterialTheme.colorScheme.onSurface.copy(alpha = .1f)
        Box(Modifier.size(64.dp).background(metal?.let { Brush.linearGradient(listOf(it.first, it.second)) } ?: Brush.linearGradient(listOf(empty, empty)), CircleShape), Alignment.Center) {
            if (metal != null) Canvas(Modifier.fillMaxSize()) { drawCircle(Color.White.copy(alpha = .65f), size.minDimension / 2 - 5.dp.toPx(), style = Stroke(1.5.dp.toPx())) }
            Text(m.emoji, Modifier.then(if (metal == null) Modifier.alpha(.45f) else Modifier), fontSize = 28.sp)
        }
        Text(m.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(m.rank ?: "Da vincere", style = MaterialTheme.typography.labelMedium, color = if (metal == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.secondary)
        Text(m.goal, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f)); Bar(m.progress)
    }
}



/** Un paese: la mappa con le regioni viste colorate e l'elenco per correggerle a mano. */
@Composable
private fun CountryPage(vm: AppViewModel, cc: String, close: () -> Unit) {
    val a = vm.album; val seen = a?.regions.orEmpty(); val c = a?.countries?.firstOrNull { it.cc == cc }
    val shape by produceState<Atlas.Shape?>(null, cc) { value = withContext(Dispatchers.Default) { Atlas.shape(cc) } }
    val list = remember(cc) { Atlas.of(cc).sortedWith(compareBy(java.text.Collator.getInstance(Locale.ITALIAN)) { it.name }) }
    var chosen by remember { mutableStateOf<Region?>(null) }
    FullPage("${Land.flag(cc)} ${Land.name(cc)}", c?.let { "${it.text}: hai visto ${percent(it.percent)}." } ?: "Ancora nessuna regione vista.", close, { Button(close, Modifier.weight(1f)) { Text("Indietro") } }) {
        item(key = "mappa") {
            GlassCard {
                shape?.let { s -> RegionMap(s, seen, chosen?.id) { chosen = it } } ?: Busy("Disegno la mappa…")
                chosen?.let { r -> Row(Modifier.padding(start = 16.dp, end = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) { Text(r.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold); TextButton({ vm.markRegion(r, r.id !in seen) }) { Text(if (r.id in seen) "Togli" else "Segna come vista") } } }
                    ?: Text("Tocca una regione sulla mappa per vedere il nome.", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        shape?.let { s -> s.regions.filter(s::off).map { it.name }.takeIf { it.isNotEmpty() }?.let { l -> item { Text("Lontane, non disegnate: ${l.joinToString()}.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } } }
        items(list, key = { it.id }) { r ->
            val n = a?.regionOf?.values?.count { it?.id == r.id } ?: 0
            Row(Modifier.fillMaxWidth().toggleable(r.id in seen, role = Role.Checkbox) { vm.markRegion(r, it) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(r.id in seen, null, Modifier.padding(12.dp)); Text(r.name, Modifier.weight(1f), fontWeight = if (r.id in seen) FontWeight.SemiBold else null)
                if (n > 0) Text(count(n, "posto", "posti"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item { Text("Confini di Natural Earth, semplificati: riforme molto recenti possono mancare.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun RegionMap(s: Atlas.Shape, seen: Set<String>, chosen: String?, pick: (Region?) -> Unit) {
    val squeeze = remember(s) { cos(Math.toRadians((s.view[1] + s.view[3]) / 2 / Atlas.SCALE)).coerceAtLeast(.2).toFloat() }
    val paths by produceState<List<Pair<Region, Path>>?>(null, s) {
        value = withContext(Dispatchers.Default) { s.regions.filterNot(s::off).map { r -> r to Path().apply { fillType = PathFillType.EvenOdd; r.rings.forEach { q -> for (i in q.indices step 2) { val x = (q[i] - s.view[0]) * squeeze; val y = (s.view[3] - q[i + 1]).toFloat(); if (i == 0) moveTo(x, y) else lineTo(x, y) }; close() } } } }
    }
    val w = ((s.view[2] - s.view[0]) * squeeze).coerceAtLeast(1f); val h = (s.view[3] - s.view[1]).toFloat().coerceAtLeast(1f)
    val on = MaterialTheme.colorScheme.secondary; val off = MaterialTheme.colorScheme.onSurface.copy(alpha = .13f); val edge = LocalFlat.current?.card ?: Color.White; val ring = MaterialTheme.colorScheme.onSurface
    val n = s.regions.count { it.id in seen }
    Canvas(Modifier.fillMaxWidth().aspectRatio((w / h).coerceIn(.72f, 2f)).padding(14.dp).clipToBounds().semantics { contentDescription = "Mappa: $n regioni viste su ${s.regions.size}" }.pointerInput(s) {
        detectTapGestures { p -> val k = minOf(size.width / w, size.height / h); val x = (p.x - (size.width - w * k) / 2) / k / squeeze + s.view[0]; val y = s.view[3] - (p.y - (size.height - h * k) / 2) / k; pick(s.regions.firstOrNull { it.contains(x.toDouble(), y.toDouble()) }) }
    }) {
        val k = minOf(size.width / w, size.height / h)
        withTransform({ translate((size.width - w * k) / 2, (size.height - h * k) / 2); scale(k, k, Offset.Zero) }) {
            paths?.forEach { (r, p) -> drawPath(p, if (r.id in seen) on else off); drawPath(p, edge, style = Stroke(1.dp.toPx() / k)) }
            paths?.firstOrNull { it.first.id == chosen }?.let { drawPath(it.second, ring, style = Stroke(2.dp.toPx() / k)) }
        }
    }
}
