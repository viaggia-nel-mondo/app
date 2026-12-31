package android.app

import android.content.Context
import android.content.IntentSender
import android.view.Window
import ponte.*

class Application : Context()
/** L'unica finestra dell'app. */
class Activity : Context() {
    val window = Window()
    fun setRecentsScreenshotEnabled(on: Boolean) = nascondi(!on)
    fun shouldShowRequestPermissionRationale(p: String) = rifiutato(p)
    companion object { const val RESULT_OK = -1 }
}
class PendingIntent { val intentSender = IntentSender() }

class DatePicker { var minDate = Long.MIN_VALUE }
class DatePickerDialog(ctx: Context, style: Int, internal val back: (DatePicker?, Int, Int, Int) -> Unit, internal val year: Int, internal val month: Int, internal val day: Int) { val datePicker = DatePicker(); fun show() { Sopra.date = this } }
class TimePickerDialog(ctx: Context, style: Int, internal val back: (Any?, Int, Int) -> Unit, internal val hour: Int, internal val minute: Int, day24: Boolean) { fun show() { Sopra.time = this } }
