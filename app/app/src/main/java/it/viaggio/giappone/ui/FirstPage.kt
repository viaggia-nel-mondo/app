package it.viaggio.giappone.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.R

/** La prima cosa che si vede, una volta sola: che cosa usa l'app e perché. Sta prima della richiesta della posizione e di qualsiasi ricerca. Quello che dice deve restare vero: i dettagli sono in [PrivacyScreen]. */
@Composable
fun FirstPage(vm: AppViewModel) {
    var more by rememberSaveable { mutableStateOf(false) }; val scroll = rememberScrollState()
    Surface(Modifier.fillMaxSize()) {
        Aurora()
        Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxHeight().safeDrawingPadding()) {
                Column(Modifier.weight(1f).verticalScroll(scroll).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                    Text("Prima di partire", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("Ecco che cosa usa l'app, e perché. Niente pubblicità e niente statistiche.")
                    Spacer(Modifier.height(2.dp))
                    Point("📍", "La posizione, solo mentre usi l'app", "Per i luoghi intorno a te, i mezzi e il rientro. " +
                        if (vm.hasLocationPermission()) "L'hai già permessa: puoi toglierla quando vuoi nelle impostazioni del telefono." else "Più avanti il telefono te la chiede: puoi anche dire di no e scegliere tu la città.")
                    Point("🔎", "Quello che cerchi", "Luoghi, mezzi e meteo arrivano da servizi gratuiti. Ricevono solo ciò che serve per rispondere, come la zona, il punto di partenza o il nome di un hotel. Mai il tuo nome, i codici o le spese.")
                    Point("🧳", "Il viaggio resta sul telefono", "Date, alloggi, biglietti e spese. Se accedi con Google, una copia cifrata va nel tuo account e la ritrovi su un altro telefono. Se inviti chi viene con te, quel viaggio passa cifrato anche sul suo.")
                    Point("🔔", "Fotocamera e avvisi, solo se li accendi", "La fotocamera legge il codice di un biglietto o di un invito, gli avvisi ti dicono quando partire. Gli screenshot delle prenotazioni si leggono sul telefono.")
                }
                Edge(scroll.canScrollForward)
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton({ more = true }, Modifier.weight(1f)) { Text("Tutti i dettagli") }
                    Button({ vm.understood() }, Modifier.weight(1f)) { Text("Ho capito") }
                }
            }
        }
    }
    if (more) PrivacyScreen(vm, null) { more = false }
}

@Composable
private fun Point(icon: String, title: String, text: String) = GlassCard {
    Row(Modifier.padding(14.dp)) {
        Text(icon, Modifier.width(wide(34)), fontSize = 22.sp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
