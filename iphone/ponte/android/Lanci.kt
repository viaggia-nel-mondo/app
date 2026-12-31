package androidx.activity.compose

import android.app.Activity
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi

val LocalActivity = staticCompositionLocalOf<Activity?> { ponte.finestra }

/** Il gesto per tornare indietro: su iPhone si striscia dal bordo dello schermo. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) = androidx.compose.ui.backhandler.BackHandler(enabled, onBack)

class ManagedActivityResultLauncher<I, O> internal constructor(private val contract: ActivityResultContract<I, O>, private val back: State<(O) -> Unit>) { fun launch(input: I) = contract.start(input) { back.value(it) } }
@Composable fun <I, O> rememberLauncherForActivityResult(contract: ActivityResultContract<I, O>, onResult: (O) -> Unit): ManagedActivityResultLauncher<I, O> { val now = rememberUpdatedState(onResult); return remember { ManagedActivityResultLauncher(contract, now) } }
