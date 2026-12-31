package it.viaggio.giappone

import android.content.res.Configuration
import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import it.viaggio.giappone.ui.AppTheme
import kotlinx.coroutines.launch
import ponte.*

/** Su Android è la pagina vera dell'app; qui resta solo il nome, che una schermata usa per non mandare un file a se stessa. */
class AppActivity

/** Ciò che arriva da fuori: un avviso toccato, un file aperto con l'app, un testo condiviso. Si tiene finché l'app non è pronta a leggerlo. */
internal object Arrivi { var asked by mutableStateOf<String?>(null); var files by mutableStateOf<List<Uri>>(emptyList()); var text by mutableStateOf<String?>(null) }

/** Tutta l'app: ciò che su Android fa AppActivity. */
@Composable internal fun Radice() {
    // Cancellando il viaggio si riparte da capo, come appena installata: nessun dato resta in memoria.
    var turn by remember { mutableIntStateOf(0) }
    key(turn) {
        val owner = remember { object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() } }
        DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
        val vm = viewModel(owner) { AppViewModel(app) }; val scope = rememberCoroutineScope()
        fun say(t: String) = avviso(t, true)
        LaunchedEffect(vm) { OfflineMaps.install(app); vm.erased()?.let { all -> say(if (all) "Dati del viaggio cancellati." else "Viaggio cancellato, ma qualche file è rimasto. Per toglierlo elimina l'app e installala di nuovo.") } }
        LifecycleStartEffect(vm) { vm.front = true; vm.sync(); vm.follow(); onStopOrDispose { vm.front = false; vm.autoCopy(); vm.sync(leaving = true); Skin.icon(app, vm.look); lasciata() } }
        LaunchedEffect(vm.sun) { finestra.window.attributes = finestra.window.attributes.apply { screenBrightness = if (vm.sun) 1f else -1f } }
        val dark = vm.look == "nero" && !vm.sun
        LaunchedEffect(dark) { barraScura(!dark) }
        LaunchedEffect(Arrivi.asked) { Arrivi.asked?.let { vm.asked = it; Arrivi.asked = null } }
        LaunchedEffect(Arrivi.text) { Arrivi.text?.let { t -> Arrivi.text = null; vm.readError = null; vm.showImport = true; vm.receive(t.take(200_000)) } }
        LaunchedEffect(Arrivi.files) { val l = Arrivi.files; if (l.isEmpty()) return@LaunchedEffect; Arrivi.files = emptyList(); vm.readError = null
            if (l.size > 1 || app.contentResolver.getType(l[0]).orEmpty().startsWith("image/")) { vm.showImport = false; vm.showAdd = true; vm.openTickets(l) } else { vm.showImport = true; vm.openFile(l[0]) } }
        val erase = { maps: Boolean, online: Boolean -> if (!vm.erasing && !vm.syncing) { scope.launch {
            // Prima la copia online: se non ci si riesce sul telefono non è ancora sparito niente, e si può decidere.
            if (online) vm.dropCloud()?.let { why -> say("$why Non ho cancellato nulla."); return@launch }
            vm.eraseTrip(maps); turn++
        } }; Unit }
        val restore = { val b = vm.pendingBackup; if (b != null && !vm.erasing) { scope.launch { val text = vm.restore(b); vm.pendingBackup = null; say(text) } }; Unit }
        val size = LocalWindowInfo.current.containerSize; val d = LocalDensity.current
        CompositionLocalProvider(LocalConfiguration provides Configuration((size.width / d.density).toInt(), (size.height / d.density).toInt(), d.fontScale)) {
            AppTheme(vm.sun, vm.look) { App(vm, erase, restore); Sopra() }
        }
    }
}
