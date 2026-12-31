package it.viaggio.giappone.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.core.*

/** Apre la tastiera del telefono con il numero già scritto. A chiamare è sempre l'utente. */
private fun Context.dial(n: String) = try { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(Rescue.dial(n))))) } catch (_: ActivityNotFoundException) { Toast.makeText(this, "Questo dispositivo non telefona. Numero: $n", Toast.LENGTH_LONG).show() }

@Composable private fun Call(label: String, n: String, big: Boolean = false) { val ctx = LocalContext.current; if (n.isNotBlank()) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Text(label, style = MaterialTheme.typography.bodySmall); Text(n, style = if (big) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge, fontFamily = androidx.compose.ui.text.font.FontFamily.SansSerif, fontWeight = FontWeight.Bold) }
    if (big) Button({ ctx.dial(n) }) { Text("📞 Chiama") } else GlassButton({ ctx.dial(n) }) { Text("📞 Chiama") }
} }

/** Tutto quello che serve quando qualcosa va storto. È dentro l'app: si legge anche senza rete. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RescueScreen(vm: AppViewModel, close: () -> Unit) {
    val ctx = LocalContext.current; val data = remember { Rescue.data }; val bed = vm.tonightBed()
    var land by rememberSaveable { mutableStateOf(vm.land.code) }; var more by remember { mutableStateOf(false) }; var driver by remember { mutableStateOf(false) }; var cover by remember { mutableStateOf(false) }
    val near = remember(vm.lodgings, vm.land) { (listOf(vm.land.code) + vm.lodgings.map { Land.of(it.pos).code } + vm.active.dest).filter { it.isNotBlank() }.distinct().take(5) }
    FullPage("Emergenze", "Vale anche senza internet. Toccando Chiama si apre la tastiera del telefono: la chiamata la fai partire tu.", close, { TextButton(close) { Text("Chiudi") } }) {
        item { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { (near + land).distinct().forEach { c -> GlassChip(c == land, { land = c }) { Text("${Land.flag(c)} ${Land.name(c)}") } }; GlassAction({ more = true }, { Text("Altro paese…") }) } }
        item { GlassCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val n = data.numbers(land)
            if (n == null || n.all.isEmpty()) { Text("Per ${Land.name(land)} non ho un numero sicuro.", fontWeight = FontWeight.SemiBold); Text("Da un cellulare prova il 112: spesso passa ai soccorsi. Altrimenti chiedi all'hotel."); Call("Prova con", "112", true) }
            else { Call("Emergenze, numero unico", n.general, true); Call("Ambulanza", n.ambulance, true); Call("Polizia", n.police, true); Call("Vigili del fuoco", n.fire, true) }
        } } }
        if (bed != null) item { GlassCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val l = Phrases.of(Land.of(bed.pos).code) ?: Phrases.english
            Text("Dove dormi stanotte", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
            Text(bed.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            listOf(bed.localName.takeIf { it != bed.name }.orEmpty(), bed.taxiNote).filter { it.isNotBlank() }.forEach { Foreign(it, l, 18, false) }
            if (bed.taxiNote.isBlank()) Text("Manca l'indirizzo: aggiungilo dall'alloggio, serve anche ai soccorsi.", style = MaterialTheme.typography.bodySmall)
            TextButton({ driver = true }, contentPadding = PaddingValues(0.dp)) { Text("Mostra in grande") }
        } } }
        item { GlassCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("La tua assicurazione", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
            val c = vm.cover
            if (c == null) Text("Scrivi qui compagnia, numero di polizza e telefono: li ritrovi subito quando servono.")
            else { if (c.company.isNotBlank()) Text(c.company, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); if (c.policy.isNotBlank()) Text("Polizza ${c.policy}"); Call("Assistenza", c.phone); if (c.note.isNotBlank()) Text(c.note, style = MaterialTheme.typography.bodyMedium) }
            TextButton({ cover = true }, contentPadding = PaddingValues(0.dp)) { Text(if (c == null) "Aggiungi" else "Modifica") }
        } } }
        if (land != "IT") {
            val own = data.offices(land); val other = data.covering(land)
            if (own.isEmpty()) item { InfoCard("In ${Land.name(land)} non mi risulta un'ambasciata italiana." + (if (other != null) " Se ne occupa quella in ${Land.name(other.first)}, qui sotto." else "") + " Chi è cittadino dell'Unione europea può chiedere aiuto anche all'ambasciata di un altro paese europeo.") }
            (own.ifEmpty { other?.second.orEmpty() }).forEach { o -> item(o.country + o.name) { GlassCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("🇮🇹 ${o.name}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (o.address.isNotBlank()) Text(o.address, style = MaterialTheme.typography.bodyMedium)
                Call("Emergenze fuori orario", o.urgent); Call("Centralino", o.phone)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (o.address.isNotBlank()) TextButton({ ctx.open("https://www.google.com/maps/search/?api=1&query=" + Uri.encode("${o.name} ${o.address}")) }, contentPadding = PaddingValues(0.dp)) { Text("Maps") }
                    if (o.site.isNotBlank()) TextButton({ ctx.open("https://${o.site}") }, contentPadding = PaddingValues(0.dp)) { Text("Sito ufficiale") }
                }
            } } } }
        }
        item { GlassCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Unità di Crisi della Farnesina", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); Text("Per gli italiani in difficoltà all'estero, a ogni ora."); Call("Dall'estero e dall'Italia", Rescue.CRISIS)
        } } }
        item { Text("Numeri e indirizzi controllati il ${data.checked.dayOfMonth}/${data.checked.monthValue}/${data.checked.year}: possono cambiare. Prima di partire dai un'occhiata ai siti ufficiali.", Modifier.padding(4.dp), style = MaterialTheme.typography.bodySmall) }
    }
    if (more) PickList("Paese", remember { data.countries.map { it to "${Land.flag(it)} ${Land.name(it)}" } }, { more = false }) { land = it }
    if (driver && bed != null) DriverCard(bed) { driver = false }
    if (cover) CoverDialog(vm) { cover = false }
}

@Composable
private fun CoverDialog(vm: AppViewModel, close: () -> Unit) {
    var c by remember { mutableStateOf(vm.cover ?: vm.newCover()) }
    WriteDialog(close, { TextButton({ vm.saveCover(c.copy(company = c.company.trim(), policy = c.policy.trim(), phone = c.phone.trim(), note = c.note.trim())); close() }) { Text("Salva") } }, dismissButton = { TextButton(close) { Text("Annulla") } }, containerColor = sheet(), shape = PanelShape, title = { Text("Assicurazione") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(c.company, { c = c.copy(company = it.take(80)) }, Modifier.fillMaxWidth(), label = { Text("Compagnia") }, singleLine = true)
            OutlinedTextField(c.policy, { c = c.copy(policy = it.take(80)) }, Modifier.fillMaxWidth(), label = { Text("Numero di polizza") }, singleLine = true)
            OutlinedTextField(c.phone, { c = c.copy(phone = it.take(40)) }, Modifier.fillMaxWidth(), label = { Text("Telefono dell'assistenza") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            OutlinedTextField(c.note, { c = c.copy(note = it.take(400)) }, Modifier.fillMaxWidth(), label = { Text("Note") }, maxLines = 4)
            Text("Resta con questo viaggio: va anche nelle copie e, se hai fatto l'accesso, sugli altri tuoi dispositivi.", style = MaterialTheme.typography.bodySmall)
        } })
}
