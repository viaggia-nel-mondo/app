package it.viaggio.giappone.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.BuildConfig
import it.viaggio.giappone.R
import it.viaggio.giappone.net.MailProvider

/** La finestra di Google si apre da qualunque pagina, sia per i viaggi sia per la posta. */
@Composable
fun GoogleDoor(vm: AppViewModel) {
    val door = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { vm.googleAnswer(it.data) }
    LaunchedEffect(vm.googleAsk) { vm.googleAsk?.let { vm.googleAsk = null; door.launch(IntentSenderRequest.Builder(it.intentSender).build()) } }
}

/** Un solo riquadro per entrare: serve a ritrovare i viaggi su ogni dispositivo e a cercare le prenotazioni nella posta. [first]: solo Google, mentre si prepara il viaggio. */
@Composable
fun ColumnScope.Account(vm: AppViewModel, first: Boolean = false) {
    val small = MaterialTheme.typography.bodySmall
    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (first) Text("I tuoi viaggi su ogni dispositivo", fontWeight = FontWeight.Medium)
        if (first) Text("Hai già usato l'app su un altro telefono? Entra e ritrovi i viaggi.", style = small)
        else if (vm.cloudUser == null && vm.mailUser == null) Text("Si entra una volta sola: l'accesso vale per tutta l'app.", style = small)
        Accounts(vm, true, first)
        Text("🔒 L'app non vede la tua password né i file del tuo Drive. I viaggi stanno cifrati in uno spazio tutto loro.", style = small)
    }
}

/** I pulsanti di accesso. [say]: mostra qui come va la ricerca, se la pagina non lo fa già. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.Accounts(vm: AppViewModel, say: Boolean, first: Boolean = false) {
    var open by rememberSaveable { mutableStateOf("") }; var clear by remember { mutableStateOf(false) }; var tell by remember { mutableStateOf(false) }
    val small = MaterialTheme.typography.bodySmall; val user = vm.cloudUser; val mail = vm.mailUser; val kind = mail?.let { MailProvider.of(it)?.name }
    if (user == null) Enter(R.drawable.ic_google, if (vm.syncing) "Un attimo…" else "Accedi con Google", if (first || BuildConfig.PLAY) "I viaggi restano uguali ovunque" else "Viaggi su ogni dispositivo e prenotazioni da Gmail", !vm.syncing) { tell = true }
    else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Logo(R.drawable.ic_google); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("✓ " + user.ifEmpty { "Accesso fatto" }, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (vm.syncing) "Aggiorno i viaggi…" else vm.syncedAt?.let { "Viaggi aggiornati $it. Succede da solo quando apri e chiudi l'app." } ?: "Viaggi non ancora aggiornati.", style = small)
            }
        }
        FlowRow { TextButton({ vm.sync(true) }, enabled = !vm.syncing) { Text("Aggiorna ora") }; TextButton({ vm.leaveGoogle() }, enabled = !vm.syncing) { Text("Esci") }; TextButton({ clear = true }, enabled = !vm.syncing) { Text("Cancella online", color = MaterialTheme.colorScheme.error) } }
    }
    vm.syncError?.let { Text(it, style = small, color = MaterialTheme.colorScheme.error) }
    if (!first && !BuildConfig.PLAY) {
        if (mail != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            when (kind) { "iCloud" -> Logo(R.drawable.ic_apple); "Gmail" -> Logo(R.drawable.ic_google); else -> Text("✉️", Modifier.width(wide(24))) }; Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text("✓ $mail", fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("Posta collegata, per cercare le prenotazioni.", style = small) }
            TextButton({ vm.forgetMail() }) { Text("Scollega") }
        }
        val pick = { n: String -> open = if (open == n) "" else n }
        Enter(R.drawable.ic_microsoft, "Microsoft", "Prenotazioni da Outlook e Hotmail") { pick("Outlook") }
        if (open == "Outlook") MailForm(vm, "Outlook")
        // Si ricorda una casella con password per volta: per un'altra prima si scollega quella.
        if (mail == null) {
            Enter(R.drawable.ic_apple, "Apple", "Prenotazioni da iCloud") { pick("iCloud") }
            if (open == "iCloud") Form(vm, "iCloud", say)
            TextButton({ pick("altro") }) { Text(if (open == "altro") "Nascondi" else "Un'altra casella di posta") }
            if (open == "altro") Form(vm, "altro", say)
        }
    }
    // La pagina di Google parla di "Google Drive" e può spaventare: prima si dice con parole semplici che cosa vuol dire.
    if (tell) AlertDialog({ tell = false }, { Button({ tell = false; vm.connectGoogle() }) { Text("Ho capito, continua") } }, dismissButton = { TextButton({ tell = false }) { Text("Annulla") } }, title = { Text("Cosa ti chiederà Google") }, containerColor = sheet(), shape = PanelShape,
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Google dirà che l'app può gestire \"i propri dati di configurazione\" nel tuo Drive. Vuol dire solo i viaggi che salvi qui.")
            Text("✓ Usa uno spazio nascosto, tutto suo\n✗ Non vede le tue foto, i documenti e gli altri file\n✗ Non vede la tua password")
            Text("Puoi uscire e cancellare tutto quando vuoi, da queste impostazioni.")
        } })
    if (clear) AlertDialog({ clear = false }, { Button({ clear = false; vm.clearCloud() }) { Text("Cancella online") } }, dismissButton = { TextButton({ clear = false }) { Text("Annulla") } }, title = { Text("Cancellare i viaggi online?") }, containerColor = sheet(), shape = PanelShape,
        text = { Text("Spariscono dal tuo account Google e questo telefono esce dall'account. Qui i viaggi restano. Se un altro dispositivo è ancora collegato li caricherà di nuovo: esci prima anche da lì.") })
}

@Composable
private fun ColumnScope.Form(vm: AppViewModel, from: String, say: Boolean) {
    if (say) { vm.reading?.let { Busy(it); TextButton({ vm.stopReading() }) { Text("Annulla") } }; vm.readError?.let { ErrorCard(it) } }
    MailForm(vm, from)
}

/** I marchi restano dei loro proprietari: qui servono solo a riconoscere con quale account si entra. */
@Composable
private fun Logo(id: Int) = Image(painterResource(id), null, Modifier.size(24.dp), colorFilter = if (id == R.drawable.ic_apple) ColorFilter.tint(MaterialTheme.colorScheme.onSurface) else null)

@Composable
private fun Enter(logo: Int, title: String, sub: String, enabled: Boolean = true, click: () -> Unit) = GlassButton(click, Modifier.fillMaxWidth(), enabled) {
    Logo(logo); Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f).padding(vertical = 2.dp)) { Text(title, fontWeight = FontWeight.SemiBold); Text(sub, style = MaterialTheme.typography.bodySmall) }
}
