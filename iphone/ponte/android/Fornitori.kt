package android.provider

import android.net.Uri

object Settings { const val ACTION_WIRELESS_SETTINGS = "impostazioni/rete"; const val ACTION_SETTINGS = "impostazioni"; const val ACTION_APP_NOTIFICATION_SETTINGS = "impostazioni/avvisi"; const val EXTRA_APP_PACKAGE = "app" }
object AlarmClock { const val ACTION_SET_ALARM = "sveglia"; const val EXTRA_HOUR = "ora"; const val EXTRA_MINUTES = "minuti"; const val EXTRA_MESSAGE = "testo" }
object CalendarContract { const val EXTRA_EVENT_BEGIN_TIME = "da"; const val EXTRA_EVENT_END_TIME = "a"; object Events { val CONTENT_URI = Uri.parse("calendario:"); const val TITLE = "titolo"; const val EVENT_LOCATION = "dove"; const val DESCRIPTION = "note" } }
object OpenableColumns { const val DISPLAY_NAME = "nome" }
