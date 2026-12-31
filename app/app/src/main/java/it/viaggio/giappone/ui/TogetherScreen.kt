package it.viaggio.giappone.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.core.*

@Composable
private fun Part(title: String, content: @Composable ColumnScope.() -> Unit) = GlassCard {
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); content() }
}
@Composable private fun Small(text: String) = Text(text, style = MaterialTheme.typography.bodySmall)

/** Vero se ha senso parlare di viaggio in compagnia: è già condiviso, oppure non si è detto di partire da soli. */
internal fun AppViewModel.company() = canShare && !bare(active) && (shareOf(active) != null || taste.party != Party.UNO)
/** A che punto è la condivisione, in poche parole. */
internal fun state(s: Share) = if (s.mates == 0) "Aspetto chi hai invitato" else if (s.mates == 1) "Siete collegati" else "Siete collegati in ${s.mates + 1}"

/** Invita chi viene con te al viaggio aperto o, se è già condiviso, dice com'è messo. */
@Composable
internal fun InviteCard(vm: AppViewModel) = GlassCard(onClick = { vm.shownShare = vm.active }) {
    val s = vm.shareOf(vm.active)
    Column(Modifier.padding(14.dp)) {
        Text(if (s == null) "👥 Viaggi in compagnia? Invita chi viene con te" else "👥 ${state(s)}", fontWeight = FontWeight.SemiBold)
        Small(if (s == null) "Giornate, biglietti e spese restano uguali su tutti e due i telefoni." else if (s.heard > 0 && s.mates > 0) "Ultima novità dall'altro telefono ${Sync.time(s.heard)}." else "Tocca per l'invito e per i dettagli.")
    }
}

/** Il viaggio in due: si prepara l'invito, si vede se l'altro telefono è entrato e si smette. */
@Composable
fun SharePage(vm: AppViewModel, b: Box, close: () -> Unit) {
    val ctx = LocalContext.current; val title = vm.boxTitle(vm.boxes.firstOrNull { it.id == b.id } ?: b); val s = vm.shareOf(b)
    var stop by remember { mutableStateOf(false) }; var more by rememberSaveable { mutableStateOf(false) }
    val invite = s?.let { Invite(it.key, title) }; val show = s != null && (s.mates == 0 || more)
    // Aprendo la pagina si guarda subito se c'è qualcosa di nuovo.
    LaunchedEffect(b.id) { vm.shareError = null; if (vm.shareOf(b) != null) vm.meet(asked = true) }
    FullPage(title, if (s == null) "👥 Invita chi viene con te: da quel momento il viaggio è lo stesso su tutti e due i telefoni, Android o iPhone." else null, close, {
        GlassButton(close, Modifier.weight(1f)) { Text("Chiudi") }
        if (invite == null) Button({ vm.openRoom(b) }, Modifier.weight(1.4f), enabled = !vm.joining) { Text("Crea l'invito") }
        else if (show) Button({ ctx.sendInvite(invite) }, Modifier.weight(1.4f)) { Text("Manda l'invito") }
    }) {
        if (vm.joining) item("attesa") { Busy("Preparo l'invito…") }
        vm.shareError?.let { e -> item("errore") { ErrorCard(e) { if (s == null) vm.openRoom(b) else vm.meet(asked = true) } } }
        if (s == null || invite == null) {
            item("come") { Part("Come si fa") {
                Text("1. Tocca «Crea l'invito».\n2. Mandalo, per esempio con WhatsApp. Se siete vicini fai inquadrare il codice.\n3. Chi lo apre trova questo viaggio nella sua app.")
                Small("Tutti e due i telefoni devono avere la versione 3.0, o una più nuova.")
            } }
            item("cosa") { Part("Cosa avete in comune") {
                Text("Date, alloggi, biglietti, giornate, luoghi e spese. Quello che cambia uno lo vede anche l'altro.")
                Small("Restano solo tuoi gli altri viaggi, l'assicurazione, le allergie, i posti visti e le impostazioni. Agli altri telefoni non arriva nemmeno il punto in cui ti trovi.")
            } }
            item("chiave") { Secret() }
            return@FullPage
        }
        item("stato") { Part((if (s.mates == 0) "⏳ " else "✅ ") + state(s)) {
            Text(if (s.mates == 0) "Manda l'invito, oppure fai inquadrare il codice qui sotto." else "Quello che cambia uno arriva anche all'altro: in pochi secondi se ha l'app aperta, altrimenti quando la apre.")
            if (s.heard > 0 && s.mates > 0) Small("Ultima novità dall'altro telefono ${Sync.time(s.heard)}.")
            if (vm.meeting) LinearProgressIndicator(Modifier.fillMaxWidth()) else if (s.at > 0) Small("Controllato ${Sync.time(s.at)}.")
        } }
        if (show) {
            item("codice") { Part("Il codice dell'invito") {
                Small("Per chi è vicino a te: nella sua app, in Impostazioni, tocca «Ho ricevuto un invito» e inquadra questo codice.")
                Code(invite.line)
                TextButton({ ctx.sendText(invite.message(file = false)) }, Modifier.align(Alignment.CenterHorizontally)) { Text("Manda solo il messaggio, senza file") }
            } }
            item("chiave") { Secret() }
        } else item("altri") { TextButton({ more = true }) { Text("Invita anche qualcun altro") } }
        item("fine") { TextButton({ stop = true }) { Text("Smetti di condividere", color = MaterialTheme.colorScheme.error) } }
    }
    if (stop && s != null) {
        // In due basta un pulsante: se esce uno la stanza non serve più a nessuno.
        val two = s.mates < 2
        AlertDialog({ stop = false }, { TextButton({ stop = false; vm.unshare(b, two) }) { Text(if (two) "Smetti" else "Esco solo io", color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton({ stop = false }) { Text("Annulla") } }, containerColor = sheet(), shape = PanelShape,
            title = { Text("Smettere di condividere?") }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Il viaggio resta su tutti i telefoni, ma da adesso ognuno ha il suo: quello che cambi non lo vede più nessun altro." + if (two) " L'invito che hai mandato non vale più." else "")
                if (!two) TextButton({ stop = false; vm.unshare(b, true) }) { Text("Chiudi per tutti") }
            } })
    }
}

/** Che cosa vede chi ha l'invito, e che cosa vede chi fa l'app. */
@Composable
private fun Secret() = Part("🔒 Chi può vederlo") {
    Text("Chi ha l'invito vede tutto il viaggio, codici di prenotazione compresi, e può cambiarlo. Mandalo solo a chi viene con te.")
    Small("Il viaggio passa da uno spazio online chiuso con una chiave che sta solo nell'invito: nemmeno chi fa l'app lo può leggere. Quando smettete di condividere, da lì sparisce.")
}

/** Il codice da inquadrare: su fondo bianco in ogni tema, o una fotocamera non lo legge. Entra tutto anche con il telefono sdraiato. */
@Composable
private fun ColumnScope.Code(text: String) {
    val code by produceState<ImageBitmap?>(null, text) { value = codeImage(text, "QR_CODE") }
    Surface(Modifier.widthIn(max = 260.dp).fillMaxWidth().aspectRatio(1f).align(Alignment.CenterHorizontally), color = Color.White, shape = MaterialTheme.shapes.large) {
        Box(Modifier.fillMaxSize().padding(8.dp), Alignment.Center) { code?.let { Image(it, "Codice dell'invito", Modifier.fillMaxSize(), contentScale = ContentScale.Fit, filterQuality = FilterQuality.None) } }
    }
}

/** I modi di aprire un invito ricevuto. */
@Composable
fun JoinPage(vm: AppViewModel, close: () -> Unit) {
    val ctx = LocalContext.current; val focus = LocalFocusManager.current; var text by remember { mutableStateOf("") }
    // La tastiera non deve coprire l'invito che si apre, né la risposta.
    fun read() { focus.clearFocus(); vm.readInvite(text) }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::openFile) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) vm.inviteScan = true else Toast.makeText(ctx, "Senza fotocamera puoi aprire il file o incollare il messaggio", Toast.LENGTH_LONG).show() }
    LaunchedEffect(Unit) { vm.readError = null }
    FullPage("Ho ricevuto un invito", "Scegli il modo più comodo per entrare nel viaggio.", close, { Button(close, Modifier.weight(1f)) { Text("Chiudi") } }) {
        vm.reading?.let { item("leggo") { Busy(it) } }
        vm.readError?.let { item("errore") { ErrorCard(it) } }
        item("file") { Part("📄 Ti è arrivato un file") {
            Small("Toccalo nella chat e aprilo con Viaggia nel mondo. Se l'hai già salvato, sceglilo da qui.")
            GlassButton({ try { file.launch(arrayOf("*/*")) } catch (_: ActivityNotFoundException) { Toast.makeText(ctx, "Non riesco ad aprire i file del telefono", Toast.LENGTH_LONG).show() } }, Modifier.fillMaxWidth(), enabled = vm.reading == null) { Text("Scegli il file") }
        } }
        item("codice") { Part("📷 Siete vicini") {
            Small("Sull'altro telefono apri il viaggio e tocca «Invita»: compare un codice. Inquadralo da qui.")
            GlassButton({ if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) vm.inviteScan = true else camera.launch(Manifest.permission.CAMERA) }, Modifier.fillMaxWidth()) { Text("Inquadra il codice") }
        } }
        item("testo") { Part("💬 Il file non si apre") {
            Small("Copia tutto il messaggio che ti è arrivato e incollalo qui sotto.")
            // Appena il messaggio è completo si va avanti da soli.
            OutlinedTextField(text, { text = it.take(20_000); if (Invite.read(text) != null) { read(); text = "" } }, Modifier.fillMaxWidth(), label = { Text("Messaggio ricevuto") }, maxLines = 4)
            GlassButton(::read, Modifier.fillMaxWidth(), enabled = text.isNotBlank()) { Text("Continua") }
        } }
    }
}

/** Un invito aperto: prima si vede di che viaggio si tratta, poi si entra. */
@Composable
fun InvitePage(vm: AppViewModel, i: Invite, close: () -> Unit) {
    var look by remember(i) { mutableStateOf<Together.Look?>(null) }; var gone by remember(i) { mutableStateOf(false) }; var error by remember(i) { mutableStateOf<String?>(null) }; var turn by remember { mutableIntStateOf(0) }
    val here = vm.invited(i); val l = look
    LaunchedEffect(i, turn, vm.online) {
        vm.shareError = null; error = null
        if (!vm.online) error = "Per entrare serve internet: riprovo appena torna la rete."
        else try { look = vm.look(i); gone = look == null } catch (e: SyncException) { error = e.message }
    }
    FullPage(l?.title ?: i.title.ifBlank { "Un viaggio insieme" }, "👥 Ti hanno invitato a organizzare insieme questo viaggio.", { if (!vm.joining) close() }, {
        GlassButton(close, Modifier.weight(1f), enabled = !vm.joining) { Text(if (here != null || gone) "Chiudi" else "No, grazie") }
        if (here != null) Button({ vm.join(i) }, Modifier.weight(1.4f)) { Text("Aprilo") }
        else if (!gone) Button({ vm.join(i) }, Modifier.weight(1.4f), enabled = l != null && !vm.joining) { Text("Entra nel viaggio") }
    }) {
        if (vm.joining) item("attesa") { Busy("Entro nel viaggio…") }
        (vm.shareError ?: error)?.let { e -> item("errore") { ErrorCard(e, if (l == null) ({ turn++ }) else null) } }
        if (here != null) { item("qui") { InfoCard("Questo viaggio è già su questo telefono, uguale a quello di chi ti ha invitato.") }; return@FullPage }
        if (gone) { item("finito") { InfoCard("Questo viaggio non è più condiviso. Se vi serve ancora, fatti mandare un invito nuovo.") }; return@FullPage }
        if (l == null) { if (error == null) item("cerco") { Busy("Guardo che viaggio è…") } }
        else item("viaggio") { Part(l.trip?.let { "🗓️ ${it.start.format(dayFormat)} → ${it.end.format(dayFormat)}" } ?: "🗓️ Date da decidere") {
            Text(if (l.phones == 1) "C'è già il telefono di chi ti ha invitato." else "Ci sono già ${l.phones} telefoni.")
        } }
        item("cosa") { Part("Se entri") {
            Text("Il viaggio compare tra i tuoi, con date, alloggi, biglietti, giornate, luoghi e spese. Quello che cambi tu lo vede anche chi ti ha invitato, e il contrario.")
            Small("Se ce l'hai già, per esempio da una copia, i due diventano uno. Puoi uscire quando vuoi: il viaggio ti resta.")
        } }
        item("mio") { Part("🔒 Resta solo tuo") {
            Text("Gli altri tuoi viaggi, l'assicurazione, le allergie, i posti visti e le impostazioni non li vede nessuno. Agli altri telefoni non arriva nemmeno il punto in cui ti trovi.")
            Small("Il viaggio passa da uno spazio online chiuso con la chiave di questo invito: nemmeno chi fa l'app lo può leggere.")
        } }
    }
}
