package it.viaggio.giappone.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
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
import it.viaggio.giappone.BuildConfig
import it.viaggio.giappone.core.Land
import it.viaggio.giappone.core.Release

/** Novità di ogni versione, leggibili anche senza rete. */
@Composable
fun ReleasesScreen(close: () -> Unit) {
    val ctx = LocalContext.current
    val all = remember { ctx.assets.open("versioni.json").bufferedReader().use { Release.list(it.readText()) } }
    FullPage("Versioni e novità", "Hai la versione ${BuildConfig.VERSION_NAME}.", close, {
        Button(close, Modifier.weight(1f)) { Text("Chiudi") }
    }) {
        items(all, { it.version }) { r ->
            GlassCard {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${r.version} · ${r.title}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(r.date + if (r.version == BuildConfig.VERSION_NAME) " · installata" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    r.added.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                    if (r.fixed.isNotEmpty()) Text("Corretto", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                    r.fixed.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
    }
}

private fun count(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"

/** Dice esattamente cosa sparirà e cosa no, prima di cancellare. */
@Composable
fun EraseDialog(vm: AppViewModel, erase: (maps: Boolean, online: Boolean) -> Unit, dismiss: () -> Unit) {
    var maps by remember { mutableStateOf(true) }; var cloud by remember { mutableStateOf(false) }; val busy = vm.erasing || vm.syncing
    val save = rememberBackupSaver(vm)
    val saved = vm.maps.saved; val fixed = vm.wishes.count { it.fixed }; val days = remember { vm.savedDays() }
    val going = listOfNotNull(
        "TUTTI i viaggi, non solo quello aperto: ${vm.boxes.joinToString { vm.boxTitle(it) }}".takeIf { vm.boxes.size > 1 },
        vm.trip?.let { "date del viaggio, ${it.start.format(dayFormat)} → ${it.end.format(dayFormat)}" },
        vm.lodgings.size.takeIf { it > 0 }?.let { count(it, "alloggio", "alloggi") + " con indirizzi e codici" },
        fixed.takeIf { it > 0 }?.let { count(it, "prenotazione", "prenotazioni") + " a orario fisso" },
        (vm.wishes.size - fixed).takeIf { it > 0 }?.let { count(it, "desiderio", "desideri") },
        vm.tickets.size.takeIf { it > 0 }?.let { count(it, "biglietto", "biglietti") + " con i loro codici" },
        days.takeIf { it > 0 }?.let { count(it, "giornata programmata", "giornate programmate") },
        "${count(vm.seen.size, "posto visto", "posti visti")}, regioni e medaglie".takeIf { vm.seen.isNotEmpty() || vm.seenRegions.isNotEmpty() },
        vm.spends.size.takeIf { it > 0 }?.let { count(it, "spesa", "spese") + ", con i conti fra voi" },
        "i dati dell'assicurazione".takeIf { vm.cover != null },
        "allergie e cibi da evitare".takeIf { vm.avoid.isNotEmpty() },
        "avvisi e promemoria in attesa".takeIf { vm.alerts || vm.picks.values.any { it.remind } },
        "luoghi, orari e rientri salvati per l'uso senza internet",
        "ultima posizione",
    )
    AlertDialog(
        onDismissRequest = { if (!vm.erasing) dismiss() }, title = { Text(if (vm.boxes.size > 1) "Cancellare tutti i viaggi?" else "Cancellare i dati del viaggio?") }, containerColor = sheet(), shape = PanelShape,
        confirmButton = {
            Button({ erase(maps, cloud && vm.cloudUser != null) }, enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text(if (vm.erasing) "Cancello…" else "Cancella tutto") }
        },
        dismissButton = { TextButton(dismiss, enabled = !vm.erasing) { Text("Annulla") } },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Text("Non si può annullare. Da questo telefono spariscono:"); going.forEach { Text("• $it") } }
                item {
                    Row(Modifier.fillMaxWidth().toggleable(maps, !vm.erasing, Role.Checkbox) { maps = it }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(maps, null, Modifier.padding(end = 10.dp, top = 8.dp, bottom = 8.dp))
                        Text("Cancella anche le mappe scaricate" + if (saved.isEmpty()) " (nessuna)" else " (${count(saved.size, "zona", "zone")}, ${saved.sumOf { it.bytes } / 1_000_000} MB)")
                    }
                }
                if (vm.cloudUser != null) item {
                    Row(Modifier.fillMaxWidth().toggleable(cloud, !busy, Role.Checkbox) { cloud = it }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(cloud, null, Modifier.padding(end = 10.dp, top = 8.dp, bottom = 8.dp))
                        Column { Text("Cancella anche i viaggi nel mio account Google"); Text(if (cloud) "Spariscono anche da lì. Se un altro telefono è collegato, esci prima da quello: altrimenti li ricarica." else "Senza questa spunta restano nell'account: rientrando li ritrovi.", style = MaterialTheme.typography.bodySmall) }
                    }
                }
                if (vm.somethingToSave) item { GlassButton(save, Modifier.fillMaxWidth(), enabled = !vm.erasing) { Text("💾 Salva prima una copia") } }
                if (vm.shares.any { it.on }) item { Text("👥 Un viaggio condiviso resta sul telefono di chi viaggia con te. Da qui esci dalla condivisione.", style = MaterialTheme.typography.bodySmall) }
                item { Text("Restano il tema e le scelte su avvisi e privacy. " + (if (BuildConfig.PLAY) "Viene tolto l'aggiornamento" else "Vengono tolti il collegamento alla posta e l'aggiornamento") + " della copia automatica: il suo file resta com'è. Le prenotazioni vere con hotel e biglietterie non vengono annullate. Restano anche le sveglie messe nell'orologio del telefono e i file che hai scaricato, come quello delle prenotazioni o le copie.", style = MaterialTheme.typography.bodySmall) }
            }
        },
    )
}