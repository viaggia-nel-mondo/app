package it.viaggio.giappone.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.core.Area 

private fun mb(b: Long) = "%.0f MB".format(java.util.Locale.ITALY, maxOf(1.0, b / 1048576.0))

/** Avviso che manca la rete. Toccandolo spiega cosa guardare con una eSIM. */
@Composable
fun OfflineLine() {
    var help by remember { mutableStateOf(false) }; val ctx = LocalContext.current
    Text("📴 Senza internet. Cosa controllo?", Modifier.fillMaxWidth().clickable { help = true }.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
    if (help) AlertDialog({ help = false }, {
        TextButton({
            help = false
            // La pagina cambia da un telefono all'altro: si apre la prima che c'è.
            for (a in listOf(Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_SETTINGS))
                try { ctx.startActivity(Intent(a)); break } catch (_: ActivityNotFoundException) { } catch (_: SecurityException) { }
        }) { Text("Impostazioni di rete") }
    }, dismissButton = { TextButton({ help = false }) { Text("Chiudi") } }, title = { Text("Usi una eSIM da viaggio?") }, text = {
        Text("1. Controlla che la eSIM sia attiva e scelta per i dati.\n2. Accendi Dati in roaming per la eSIM: quasi sempre serve. Sulla SIM di casa lascialo spento, se non hai un piano per l'estero.\n3. Spegni e riaccendi la modalità aereo.\n4. Se non va ancora, controlla l'APN nelle istruzioni della eSIM.")
    }, containerColor = sheet())
}

/** Cosa resta sul telefono quando manca la rete, e i pulsanti per salvarlo. */
@Composable
fun OfflineScreen(vm: AppViewModel, close: () -> Unit) {
    val maps = vm.maps
    val areas = remember(vm.plan, vm.lodgings, vm.here, maps.saved) { vm.usefulAreas(maps.saved.map { it.area }) }
    BackHandler(onBack = close)
    Surface(Modifier.fillMaxSize()) {
        Aurora()
        Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxHeight().safeDrawingPadding()) {
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Text("Uso senza internet", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text("Prepara il programma la sera prima, con il Wi-Fi dell'hotel.")
                    }
                    if (!vm.online) item { ErrorCard("Adesso sei senza internet: per salvare serve la connessione.") }
                    item {
                        GlassCard {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("1. Programma, luoghi e rientri", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(if (vm.plan == null) "Non hai ancora un programma: crealo in Programma, si salva da solo." else "✓ Il programma di ${vm.day.format(dayFormat)} è già sul telefono, con gli orari dei mezzi.", style = MaterialTheme.typography.bodyMedium)
                                Text("Il pulsante aggiunge i luoghi vicini${if (vm.land.japan) ", gli indirizzi in giapponese" else ""} e l'ultimo rientro da ogni tappa del giorno.", style = MaterialTheme.typography.bodySmall)
                                vm.savedNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Medium) }
                                val s = vm.saving
                                if (s != null) Busy(s) else Button({ vm.prepareOffline() }, Modifier.fillMaxWidth(), enabled = vm.online) { Text("Salva luoghi e rientri") }
                            }
                        }
                    }
                    item {
                        Text("2. Mappe", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("Ogni zona pesa fino a 50 MB, il massimo ammesso dal servizio gratuito. Salvane una alla volta e tieni aperta l'app.", style = MaterialTheme.typography.bodySmall)
                    }
                    maps.error?.let { e -> item { ErrorCard(e) } }
                    maps.running?.let { (n, pc) ->
                        item {
                            GlassCard {
                                Column(Modifier.padding(14.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) { Text("$n · $pc%", Modifier.weight(1f), fontWeight = FontWeight.SemiBold); TextButton({ maps.cancel() }) { Text("Annulla") } }
                                    LinearProgressIndicator({ pc / 100f }, Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                    items(maps.saved.filter { it.area.name != maps.running?.first }, key = { "s${it.region.id}" }) { s ->
                        MapRow(s.area.name, if (s.done) "✓ Salvata, ${mb(s.bytes)}" else "Incompleta") {
                            if (!s.done) TextButton({ maps.resume(s) }, enabled = vm.online && maps.running == null) { Text("Riprendi") }
                            TextButton({ maps.delete(s.region) }, enabled = maps.running == null) { Text("Elimina") }
                        }
                    }
                    items(areas.filter { a -> maps.running?.first != a.name }, key = { "a${it.name}${it.center}" }) { a: Area ->
                        MapRow("${a.name} e dintorni", "Da salvare") { TextButton({ maps.save(a) }, enabled = vm.online && maps.running == null) { Text("Salva") } }
                    }
                    item { InfoCard("Senza internet non funzionano: nuovi percorsi in Trasporti, ricalcolo del programma, ricerca di luoghi nuovi, risposte alle foto, ritardi e meteo aggiornato. Il GPS invece funziona.") }
                }
                Button(close, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) { Text("Fatto") }
            }
        }
    }
}

@Composable
private fun MapRow(name: String, state: String, actions: @Composable RowScope.() -> Unit) = GlassCard {
    Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text("🗺️ $name", fontWeight = FontWeight.SemiBold); Text(state, style = MaterialTheme.typography.bodySmall) }
        actions()
    }
}