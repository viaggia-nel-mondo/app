// Le finestrelle che su Android mostra il sistema: giorno, ora e avvisi di passaggio. Stanno sopra a ogni pagina.
package ponte

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import it.viaggio.giappone.ui.PanelShape
import it.viaggio.giappone.ui.sheet
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.delay

/** Un avviso di passaggio: resta pochi secondi, sopra a tutto, e non ferma niente. */
internal class Nota(val text: String, val long: Boolean)
internal object Sopra { var date by mutableStateOf<DatePickerDialog?>(null); var time by mutableStateOf<TimePickerDialog?>(null); var note by mutableStateOf<Nota?>(null) }
internal fun avviso(text: String, long: Boolean) { Sopra.note = Nota(text, long) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun Sopra() {
    // Con il telefono sdraiato lo spazio in altezza non basta: via il titolo, e il mese si restringe quanto serve per stare tutto nello schermo.
    val finestra = LocalWindowInfo.current.containerSize; val sdraiato = finestra.width > finestra.height
    val densita = LocalDensity.current; val alta = with(densita) { finestra.height.toDp() }; val basso = alta < 560.dp
    val mese = if (basso) Density(densita.density * ((alta - 77.dp) / 392.dp).coerceIn(.7f, 1f), densita.fontScale) else densita
    Sopra.date?.let { d -> key(d) {
        val min = d.datePicker.minDate.takeIf { it != Long.MIN_VALUE }?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay() * DAY }
        // Il mese ha un fondo suo sopra a quello della finestra: pieni tutti e due, se no si vede lo stacco.
        val colori = DatePickerDefaults.colors(containerColor = sheet().copy(alpha = 1f))
        val state = rememberDatePickerState(LocalDate.of(d.year, d.month + 1, d.day).toEpochDay() * DAY, yearRange = 1950..2100, selectableDates = object : SelectableDates { override fun isSelectableDate(utcTimeMillis: Long) = min == null || utcTimeMillis >= min })
        DatePickerDialog({ Sopra.date = null }, { TextButton({ val at = state.selectedDateMillis; Sopra.date = null; if (at != null) Instant.ofEpochMilli(at).atZone(ZoneOffset.UTC).toLocalDate().let { d.back(null, it.year, it.monthValue - 1, it.dayOfMonth) } }) { Text("OK") } }, dismissButton = { TextButton({ Sopra.date = null }) { Text("Annulla") } }, shape = PanelShape, colors = colori) {
            CompositionLocalProvider(LocalDensity provides mese) { DatePicker(state, Modifier.verticalScroll(rememberScrollState()), title = if (basso) null else ({ Spacer(Modifier.height(20.dp)) }), headline = if (basso) null else ({ DatePickerDefaults.DatePickerHeadline(state.selectedDateMillis, state.displayMode, remember { DatePickerDefaults.dateFormatter() }, Modifier.padding(start = 24.dp, end = 12.dp, bottom = 12.dp)) }), showModeToggle = false, colors = colori) }
        }
    } }
    Sopra.time?.let { d -> key(d) {
        val state = rememberTimePickerState(d.hour, d.minute, true)
        AlertDialog({ Sopra.time = null }, { TextButton({ Sopra.time = null; d.back(null, state.hour, state.minute) }) { Text("OK") } }, dismissButton = { TextButton({ Sopra.time = null }) { Text("Annulla") } }, shape = PanelShape, containerColor = sheet(), text = { Box(Modifier.fillMaxWidth(), Alignment.Center) { TimePicker(state) } }, properties = DialogProperties(usePlatformDefaultWidth = !sdraiato))
    } }
    Sopra.note?.let { n -> key(n) {
        LaunchedEffect(n) { delay(if (n.long) 3800 else 2200); if (Sopra.note === n) Sopra.note = null }
        Popup(Alignment.BottomCenter, properties = PopupProperties(focusable = false)) {
            Text(n.text, Modifier.padding(start = 28.dp, end = 28.dp, bottom = 112.dp).widthIn(max = 460.dp).background(Color(0xF0232327), RoundedCornerShape(20.dp)).padding(horizontal = 18.dp, vertical = 11.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = Color.White, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center)
        }
    } }
}
private const val DAY = 86_400_000L

/** Un tocco fuori dalle caselle chiude la tastiera: quella dei numeri, su iPhone, non ha un tasto per farlo. */
@Composable internal fun fuoriChiude(m: Modifier): Modifier { val focus = LocalFocusManager.current; return m.pointerInput(focus) { detectTapGestures { focus.clearFocus() } } }

/** Dove stanno gli avvisi con "Annulla": sopra ai pulsanti in basso. Con il telefono sdraiato lì sarebbe il centro della pagina: si mettono in alto, come le notifiche. */
@Composable internal fun PostoAvviso(avviso: @Composable () -> Unit) {
    val finestra = LocalWindowInfo.current.containerSize; val alto = finestra.width > finestra.height && with(LocalDensity.current) { finestra.height.toDp() } < 560.dp
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(top = if (alto) 10.dp else 0.dp, bottom = if (alto) 0.dp else 76.dp), if (alto) Alignment.TopCenter else Alignment.BottomCenter) { avviso() }
}
