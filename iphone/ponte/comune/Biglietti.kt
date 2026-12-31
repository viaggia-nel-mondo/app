package it.viaggio.giappone.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.core.Ticket
import it.viaggio.giappone.net.Barcodes

/** La fotocamera che cerca un codice. L'immagine non viene salvata: resta solo il contenuto. */
@Composable
internal fun CodeCamera(found: (Barcodes.Code) -> Unit, words: String = "Inquadra il codice del biglietto", close: () -> Unit) {
    val done by rememberUpdatedState(found); var over by remember { mutableStateOf(false) }
    BackHandler(onBack = close)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        ponte.Fotocamera(Modifier.fillMaxSize()) { if (!over) { over = true; done(it) } }
        Box(Modifier.align(Alignment.Center).fillMaxWidth(.8f).aspectRatio(1.2f).border(3.dp, Color.White, RoundedCornerShape(24.dp)))
        Column(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(words, Modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = .6f)).padding(horizontal = 14.dp, vertical = 8.dp), color = Color.White)
            Button(close) { Text("Annulla") }
        }
    }
}

/** Apple Wallet prende solo i biglietti preparati da chi li vende, non un'immagine: qui non c'è niente da mostrare. */
@Composable internal fun WalletPicture(t: Ticket) {}
