package it.viaggio.giappone.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.R

/** Cosa fa ogni pulsante, in una pagina sola. */
@Composable
fun HelpScreen(tour: () -> Unit, close: () -> Unit) = FullPage("Come funziona", "Cinque pulsanti in basso, ognuno fa una cosa sola.", close, { Button(close, Modifier.weight(1f)) { Text("Ho capito") } }) {
    item { Button(tour, Modifier.fillMaxWidth()) { Text("Avvia la guida passo passo") } }
    item { Piece(R.drawable.ic_today, "Oggi", "Cosa fai adesso: la prossima tappa, a che ora partire e l'ultimo mezzo per tornare in hotel.") }
    item { Piece(R.drawable.ic_day, "Programma", "Le tappe di un giorno in ordine, con orari e mezzi. In alto scegli il giorno; \"Tutti i giorni\" mostra il viaggio intero.") }
    item { Piece(R.drawable.ic_map, "Esplora", "La mappa di cosa c'è intorno: da vedere, da mangiare, negozi curiosi e parchi divertimento. Con \"+ Aggiungi\" un luogo entra nel Programma.") }
    item { Piece(R.drawable.ic_train, "Trasporti", "Come andare da un punto a un altro, con gli orari di treni, metro e bus.") }
    item { Piece(R.drawable.ic_ticket, "Biglietti", "Voli, treni e ingressi, pronti da mostrare. Scegli la foto o lo screenshot: l'app legge tratta, giorno e orari. I voli si seguono in diretta sulla mappa.") }
    item { GlassCard { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Sempre a portata di mano, in Oggi", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text("💶 Spese: chi ha pagato e chi deve quanto a chi. Quelle sbagliate si cancellano con il cestino.\n💱 Cambio: quanto fa nella tua moneta, con il cambio aggiornato ogni ora.\n💬 Frasi: da mostrare in grande a camerieri e tassisti, allergie comprese.\n🆘 Emergenze: numeri, ambasciata, hotel e assicurazione, anche senza internet.", style = MaterialTheme.typography.bodyMedium)
    } } }
    item { Piece(R.drawable.ic_medal, "Medaglie", "In alto in Oggi: i posti che hai visto e quanto hai visto di ogni paese. Un posto si segna dalla sua scheda, oppure da solo quando sei lì con l'app aperta.") }
    item {
        GlassCard { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Per cominciare", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("1. Rispondi al pilota: dove andate, quando, in quanti. Se non sai ancora una cosa la salti e la aggiungi dopo.")
            Text("2. In Biglietti tocca + e carica gli screenshot di hotel, voli, treni e ingressi.")
            Text("3. In Programma tocca \"Crea l'itinerario di tutto il viaggio\", oppure scegli un giorno e premi \"Proponi un programma\".")
            Text("4. Viaggi con qualcuno? In \"Tutti i giorni\" tocca \"Invita chi viene con te\": il viaggio resta uguale su tutti e due i telefoni.")
            Text("5. Quando sei in viaggio guarda Oggi: ti dice quando muoverti.")
            Text("6. Al ritorno chiudi il viaggio: resta salvato in Impostazioni e il giro lo puoi mandare agli amici.")
        } }
    }
    item { InfoCard("Questa pagina resta in Impostazioni, alla voce \"Come funziona\".") }
}

@Composable
private fun Piece(icon: Int, title: String, text: String) = GlassCard {
    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(painterResource(icon), null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.secondary)
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); Text(text, style = MaterialTheme.typography.bodyMedium) }
    }
}
