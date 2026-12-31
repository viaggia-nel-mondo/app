package ponte

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.ui.GlassButton
import it.viaggio.giappone.ui.Text

/** Su Android una mail si condivide con l'app; su iPhone il testo si copia e si incolla qui. L'app guarda negli appunti solo quando si tocca. */
@Composable internal fun Incolla(vm: AppViewModel) {
    GlassButton({ val t = appunti(); if (t != null && t.isEmpty()) avviso("Per incollare tocca Consenti quando l'iPhone lo chiede", true) else if (t.isNullOrBlank()) avviso("Non c'è ancora niente da incollare: prima copia il testo della mail", true) else { vm.readError = null; vm.showImport = true; vm.receive(t.take(200_000)) } }, Modifier.fillMaxWidth(), enabled = vm.reading == null) { Text("📋 Incolla una mail o un link") }
    Text("Hai solo la mail? Aprila, seleziona tutto il testo e tocca Copia, poi torna qui. Vale anche per il link di un luogo di Google Maps.", style = MaterialTheme.typography.bodySmall)
}
