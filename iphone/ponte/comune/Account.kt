package it.viaggio.giappone.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.AppViewModel

/** Su Android apre la finestra di Google; con iCloud non c'è niente da aprire. */
@Composable fun GoogleDoor(vm: AppViewModel) {}

/** Il riquadro per ritrovare i viaggi sugli altri dispositivi Apple. [first]: mentre si prepara il viaggio, con due parole in più. */
@Composable
fun ColumnScope.Account(vm: AppViewModel, first: Boolean = false) {
    val small = MaterialTheme.typography.bodySmall
    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (first) { Text("I tuoi viaggi su ogni dispositivo", fontWeight = FontWeight.Medium); Text("Hai già usato l'app su un altro iPhone o iPad? Attiva iCloud e ritrovi i viaggi.", style = small) }
        else if (vm.cloudUser == null) Text("Vale l'account Apple già scelto nel telefono: non devi scrivere nessuna password.", style = small)
        Accounts(vm, true, first)
        Text("🔒 L'app non vede la tua password né i file del tuo iCloud Drive. I viaggi stanno cifrati in uno spazio tutto loro.", style = small)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.Accounts(vm: AppViewModel, say: Boolean, first: Boolean = false) {
    var clear by remember { mutableStateOf(false) }; val small = MaterialTheme.typography.bodySmall
    if (vm.cloudUser == null) GlassButton({ vm.connectGoogle() }, Modifier.fillMaxWidth(), !vm.syncing) {
        Icon(nube, null, Modifier.padding(end = 10.dp).size(24.dp))
        Column(Modifier.weight(1f).padding(vertical = 2.dp)) { Text(if (vm.syncing) "Un attimo…" else "Attiva iCloud", fontWeight = FontWeight.SemiBold); Text("I viaggi restano uguali su iPhone e iPad", style = small) }
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(nube, null, Modifier.padding(end = 12.dp).size(24.dp), tint = MaterialTheme.colorScheme.secondary)
            Column(Modifier.weight(1f)) {
                Text("✓ iCloud attivo", fontWeight = FontWeight.Medium)
                Text(if (vm.syncing) "Aggiorno i viaggi…" else vm.syncedAt?.let { "Viaggi aggiornati $it. Succede da solo quando apri e chiudi l'app." } ?: "Viaggi non ancora aggiornati.", style = small)
            }
        }
        FlowRow { TextButton({ vm.sync(true) }, enabled = !vm.syncing) { Text("Aggiorna ora") }; TextButton({ vm.leaveGoogle() }, enabled = !vm.syncing) { Text("Esci") }; TextButton({ clear = true }, enabled = !vm.syncing) { Text("Cancella online", color = MaterialTheme.colorScheme.error) } }
    }
    vm.syncError?.let { Text(it, style = small, color = MaterialTheme.colorScheme.error) }
    if (clear) AlertDialog({ clear = false }, { Button({ clear = false; vm.clearCloud() }) { Text("Cancella online") } }, dismissButton = { TextButton({ clear = false }) { Text("Annulla") } }, title = { Text("Cancellare i viaggi da iCloud?") }, containerColor = sheet(), shape = PanelShape,
        text = { Text("Spariscono da iCloud e questo telefono smette di aggiornarli. Qui i viaggi restano. Se un altro dispositivo è ancora collegato li caricherà di nuovo: esci prima anche da lì.") })
}

private val nube by lazy { ImageVector.Builder("nube", 24.dp, 24.dp, 24f, 24f).addPath(PathParser().parsePathString("M19.35,10.04C18.67,6.59 15.64,4 12,4C9.11,4 6.6,5.64 5.35,8.04C2.34,8.36 0,10.91 0,14c0,3.31 2.69,6 6,6h13c2.76,0 5,-2.24 5,-5C24,12.36 21.95,10.22 19.35,10.04z").toNodes(), fill = SolidColor(Color.Black)).build() }
