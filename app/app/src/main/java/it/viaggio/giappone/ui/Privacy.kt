package it.viaggio.giappone.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.BuildConfig
import it.viaggio.giappone.core.Backup
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Il selettore di Android mostra anche Google Drive: la copia va dove sceglie l'utente, senza dare accessi all'app. */
@Composable
fun rememberBackupSaver(vm: AppViewModel): () -> Unit {
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { it?.let(vm::saveBackup) }
    return { try { pick.launch("copia-${LocalDate.now()}.viaggio") } catch (_: android.content.ActivityNotFoundException) { Toast.makeText(ctx, "Manca l'app File di Android", Toast.LENGTH_LONG).show() } }
}

@Composable
fun rememberBackupReader(vm: AppViewModel, then: () -> Unit = {}): () -> Unit {
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) { vm.readBackup(it); then() } }
    return { try { pick.launch(arrayOf("*/*")) } catch (_: android.content.ActivityNotFoundException) { Toast.makeText(ctx, "Manca l'app File di Android", Toast.LENGTH_LONG).show() } }
}

@Composable
fun RestoreDialog(vm: AppViewModel, b: Backup, restore: () -> Unit) {
    val made = b.made?.atZone(ZoneId.systemDefault())?.format(DateTimeFormatter.ofPattern("d MMMM yyyy 'alle' HH:mm", Locale.ITALIAN))
    AlertDialog(
        onDismissRequest = { if (!vm.erasing) vm.pendingBackup = null }, title = { Text("Ripristinare questa copia?") }, containerColor = sheet(), shape = PanelShape,
        confirmButton = { Button(restore, enabled = !vm.erasing) { Text(if (vm.erasing) "Ripristino…" else "Ripristina") } },
        dismissButton = { TextButton({ vm.pendingBackup = null }, enabled = !vm.erasing) { Text("Annulla") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                made?.let { Text("Copia del $it") }
                b.trips.forEach { c -> Text("🧳 " + c.name.ifBlank { c.dest.takeIf { it.isNotBlank() }?.let(it.viaggio.giappone.core.Land::name) ?: "Viaggio" } + (c.trip?.let { t -> ", ${t.start.format(dayFormat)} → ${t.end.format(dayFormat)}" } ?: "")) }
                Text("• alloggi: ${b.lodgings}"); Text("• prenotazioni e desideri: ${b.wishes}"); Text("• biglietti: ${b.tickets}"); Text("• giornate programmate: ${b.days}"); b.trips.sumOf { it.spends }.let { if (it > 0) Text("• spese: $it") }; if (b.seen.isNotEmpty() || b.regions.isNotEmpty()) Text("• posti visti: ${b.seen.size}")
                if (vm.somethingToSave) Text("Si aggiunge a quello che hai già: non sostituisce nulla.", Modifier.padding(top = 6.dp), fontWeight = FontWeight.Medium)
            }
        },
    )
}

@Composable
private fun Block(title: String, content: @Composable ColumnScope.() -> Unit) = GlassCard {
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); content() }
}
@Composable private fun Line(who: String, what: String) = Column { Text(who, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium); Text(what, style = MaterialTheme.typography.bodySmall) }
@Composable private fun Choice(title: String, text: String, on: Boolean, change: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = change), verticalAlignment = Alignment.CenterVertically) {
        Line2(title, text, Modifier.weight(1f)); Switch(on, null, Modifier.padding(start = 10.dp))
    }
@Composable private fun Line2(title: String, text: String, m: Modifier) = Column(m) { Text(title, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium); Text(text, style = MaterialTheme.typography.bodySmall) }

/** L'informativa pubblica, che gli store vogliono raggiungibile anche dall'app. Dice le stesse cose di questa pagina: vanno aggiornate insieme. */
private const val POLICY = "https://viaggia-nel-mondo.lovable.app/privacy"

/** Cosa resta sul telefono, cosa ne esce e verso chi. Va aggiornata insieme ai servizi usati dal codice, e in breve la dice anche [FirstPage]. [erase] nullo: la si legge dalla prima pagina, quando non c'è ancora niente da spostare o cancellare. */
@Composable
fun PrivacyScreen(vm: AppViewModel, erase: (() -> Unit)?, close: () -> Unit) {
    val save = rememberBackupSaver(vm); val restore = rememberBackupReader(vm); val ctx = LocalContext.current
    FullPage("Privacy e dati", "Niente pubblicità o statistiche. Il viaggio resta sul telefono e, se accedi, nel tuo account Google." + if (vm.canShare) " Passa da uno spazio online nostro solo se lo condividi con chi viene con te, e chiuso con una chiave che noi non abbiamo." else "", close, { Button(close, Modifier.weight(1f)) { Text("Chiudi") } }) {
        item {
            Block("Le tue scelte") {
                Choice("Ricorda l'ultima posizione", "Se la spegni, l'app riparte ogni volta da una città predefinita e fra i rientri salvati non resta dove sei. I programmi dei giorni contengono comunque il loro punto di partenza.", vm.keepPosition, vm::chooseKeepPosition)
                Choice("Segna da solo i posti visti", "Quando apri l'app e sei fermo in un posto o in una regione nuova, li aggiunge a quelli visti. Il conto si fa sul telefono.", vm.seenAuto, vm::chooseSeenAuto)
            }
        }
        item {
            Block("Cosa resta sul telefono") {
                Line("Il tuo viaggio", "Date, alloggi con indirizzi e codici, prenotazioni, desideri e programmi. Android non li mette nel suo backup online; passando a un telefono nuovo, però, può copiarli da uno all'altro.")
                Line("Posti visti e medaglie", "I posti e le regioni dove sei stato. Il telefono li riconosce da solo, senza internet, quando apri l'app: non segue i tuoi spostamenti mentre è chiusa. Entrano nelle copie e, se accedi, nel tuo account Google, cifrati.")
                Line("Biglietti", "Dati, codici e i file per Google Wallet. Foto e PDF si leggono sul telefono, senza mandarli in rete, e l'app non li conserva: salvato o scartato il biglietto, la sua copia sparisce. Gli originali nella galleria restano, e così l'immagine che chiedi per Google Wallet.")
                Line("Spese e assicurazione", "I nomi che scrivi, gli importi e la polizza stanno con il viaggio: entrano nelle copie e, se accedi, nel tuo account Google, cifrati.")
                Line("Allergie e cibi da evitare", "Restano solo su questo telefono: non entrano nelle copie né nel tuo account. Si tolgono toccandoli di nuovo.")
                Line("Avvisi", "Li calcola il telefono, senza server. Nella notifica compaiono nome e orario della tappa e, per un treno o uno spettacolo, il posto. I codici di prenotazione no.")
                Line("Il paese della SIM e l'account Google", "Il primo serve a capire da dove parti, il secondo a ritrovare i viaggi. L'app se li segna qui e non li manda a nessuno.")
                if (!BuildConfig.PLAY) Line("Accesso alla posta", vm.mailUser?.let { "Collegata: $it. La password è cifrata e non entra nelle copie del viaggio." } ?: "Nessuna casella collegata. La password si salva, cifrata, solo se lo scegli tu.")
                if (vm.mailUser != null) TextButton({ vm.forgetMail() }) { Text("Scollega la posta") }
                Line("Ricerche e luoghi salvati", "I tragitti che cerchi in Trasporti non si scrivono. Luoghi, indirizzi e fermate restano per non richiederli ogni volta: quelli più vecchi di 60 giorni spariscono quando apri l'app. Le ultime cinque di \"Cercami\" le togli con \"Svuota\". I programmi dei giorni di un viaggio restano, per riguardare il giro; quelli fuori dalle sue date si cancellano da soli. I luoghi e le mappe salvati restano finché non li togli.")
            }
        }
        item {
            Block("Cosa esce dal telefono") {
                Text("Questi servizi ricevono solo quanto indicato e, come ogni sito, vedono l'indirizzo IP. Con la richiesta va il nome dell'app con il suo indirizzo di posta, non il tuo. Non ricevono il tuo nome né i codici di prenotazione.", style = MaterialTheme.typography.bodySmall)
                if (!BuildConfig.PLAY) Line("Il tuo fornitore di posta", "Solo quando cerchi le prenotazioni: indirizzo e password, su un collegamento cifrato. Le mail si leggono sul telefono e poi si scartano: resta solo ciò che salvi.")
                Line("Transitous (orari)", "Da dove parti e dove vai, hotel compresi, con una decina di metri di precisione. Se hai permesso la posizione, il rientro verso l'hotel si aggiorna da solo mentre usi l'app. Riceve anche i nomi e gli indirizzi che cerchi, o che arrivano dalle tue prenotazioni.")
                Line("OpenStreetMap e Wikidata (luoghi)", "La zona in cui cerchi e che cosa cerchi, per esempio \"ramen\" o \"senza glutine\", e le stazioni di un tragitto per dirti le uscite. Per OpenStreetMap rispondono gli archivi di private.coffee e dresel.systems.")
                TextButton({ ctx.open("https://private.coffee/privacy.html") }) { Text("Informativa di private.coffee") }
                Line("Il microfono di \"Cercami\"", "Solo quando lo tocchi: la voce la trascrive il servizio del telefono, di solito quello di Google. L'app riceve il testo e non registra nulla.")
                Line("OpenFreeMap (mappe)", "Le parti di mappa che guardi o scarichi.")
                Line("GSI, ente cartografico giapponese", "Gli indirizzi in giapponese che cerchi o che sono nelle tue prenotazioni.")
                Line("Photon (komoot)", "Le vie, gli hotel e i nomi dei luoghi che cerchi o che arrivano dalle tue prenotazioni, con la zona in cui sei. Anche la posizione degli alloggi arrotondata, per sapere la città.")
                Line("Wikipedia", "Il nome del luogo che cerchi, o dell'hotel o dello spettacolo di una prenotazione, quando serve a capire dov'è.")
                Line("exchangerate.fun e Frankfurter (cambi)", "Solo la richiesta dei cambi: importi e spese non escono, i conti li fa il telefono.")
                Line("Un luogo o un giro mandato a un amico", "Solo città, luoghi e le parole che scrivi, con l'app di messaggi che scegli tu. Date, alloggi, voli, biglietti, codici e spese non ci sono.")
                if (vm.canShare) Line("L'invito a un viaggio", "Dentro ci sono il nome del viaggio e la chiave per aprirlo. Chi lo riceve vede tutto quel viaggio e lo può cambiare: mandalo solo a chi viene con te.")
                Line("Google, se tocchi una sua ricerca", "Dal pilota la meta e le date del viaggio, dalla pagina di un volo il suo numero: si apre la sua pagina nel browser.")
                Line("Calendario e sveglia del telefono", "Il volo, oppure l'ora di partire e il nome dell'hotel, solo quando lo chiedi. I codici di prenotazione no.")
                Line("zipcloud (codici postali giapponesi)", "Il codice postale degli alloggi e dei ristoranti importati.")
                Line("adsb.lol e adsb.fi (voli in diretta)", "Solo mentre guardi un volo: il suo codice o la zona di cielo in cui cercarlo. Mai il tuo nome o il codice della prenotazione.")
                Line("Open-Meteo (meteo)", "La posizione arrotondata a circa 1 km.")
                Line("Wikimedia Commons (foto)", "Le foto dei luoghi che ti mostro.")
                if (vm.canShare) Line("Il viaggio in due, se inviti qualcuno", (if (vm.shares.none { it.on }) "Non condividi nessun viaggio: non esce nulla. " else "") + "Di un viaggio condiviso passano date, alloggi, biglietti con i loro codici, giornate, luoghi e spese. Stanno cifrati in uno spazio di Google Firebase, a Milano, che gestiamo noi: la chiave è solo nell'invito, quindi né noi né Google possiamo leggerli. Il punto in cui ti trovi, l'assicurazione, le allergie, i posti visti e gli altri viaggi non ci vanno. Quando chiudete la condivisione, o ne siete usciti tutti, da lì il viaggio sparisce. Succede anche da solo, riaprendo l'app due mesi dopo la fine.")
                Line("Google Drive, se accedi", vm.cloudUser.let { if (it == null) "Non hai fatto l'accesso: non riceve nulla." else "Viaggi, alloggi, biglietti, spese, assicurazione, posti visti, tema e notifiche, cifrati, in uno spazio che vede solo quest'app. Gli altri file del tuo Drive restano invisibili all'app. Di un viaggio eliminato resta lì il nome, cifrato, per circa un anno: serve a toglierlo anche dagli altri telefoni." })
                if (!BuildConfig.PLAY) Line("Gmail, se cerchi con Google", "Solo quando tocchi Cerca: un permesso di sola lettura per trovare le mail di conferma. Si leggono sul telefono e poi si scartano: resta solo ciò che salvi.")
                Line("Google Wallet", "Un biglietto solo quando tocchi \"Aggiungi a Google Wallet\": da lì in poi valgono le regole di Google.")
                Line("Link di Google Maps", "Se ne condividi uno, l'app chiede a Google dove porta. Le liste scaricate si leggono solo sul telefono.")
                Line("La copia automatica", vm.copyUri?.let { "Accesa: il file che hai scelto si aggiorna quando esci dall'app." } ?: "Spenta. Se la accendi, il file va dove scegli tu, per esempio Google Drive.")
                Line("Google Maps, Uber e le altre app di taxi", "Partenza e destinazione, solo quando tocchi i loro pulsanti.")
                Line("Siti delle compagnie aeree", "Si aprono nel browser quando tocchi il check-in. Codice e cognome li scrivi tu lì.")
                Line("Siti delle biglietterie", "Si aprono nel browser quando tocchi \"Apri il sito\". L'app non manda loro nulla.")
                if (BuildConfig.CONTACT.isNotEmpty()) Line("\"Scrivici\"", "Si apre la tua app di posta con la versione dell'app e il modello del telefono già scritti: li vedi, e puoi toglierli prima di inviare.")
            }
        }
        item { TextButton({ ctx.open(POLICY) }) { Text("Leggi l'informativa completa sul sito") } }
        if (erase != null) item {
            Block("Prendere, spostare o cancellare i dati") {
                Text("La copia è un file cifrato che si apre solo con questa app. Chi avesse il file e l'app potrebbe però vedere codici e biglietti: tienila in un posto tuo. " + (if (BuildConfig.PLAY) "Le mappe non ci sono." else "La password della posta e le mappe non ci sono."), style = MaterialTheme.typography.bodySmall)
                Text(vm.lastBackup?.let { "Ultima copia: $it." } ?: "Non hai ancora una copia.", style = MaterialTheme.typography.bodySmall)
                GlassButton(save, Modifier.fillMaxWidth(), enabled = vm.somethingToSave) { Text("💾 Salva una copia") }
                GlassButton(restore, Modifier.fillMaxWidth()) { Text("📂 Ripristina una copia") }
                OutlinedButton(erase, Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error), border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error)) { Text("Cancella i dati del viaggio") }
                if (BuildConfig.CONTACT.isNotEmpty()) Text("Per una domanda sui tuoi dati scrivi a ${BuildConfig.CONTACT}.", style = MaterialTheme.typography.bodySmall)
                Text("La cancellazione vale per questo telefono" + (if (vm.cloudUser != null) " e, se metti la spunta, anche per i viaggi nel tuo account Google" else "") + ". Non raggiunge le copie che hai salvato né ciò che hai già mandato ad altre app. Il permesso dato a Google si toglie dal tuo account Google, fra le app collegate.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}