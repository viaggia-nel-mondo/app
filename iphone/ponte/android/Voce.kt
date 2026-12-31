package android.speech

/** Su iPhone si detta dalla tastiera: il microfono nella pagina non compare. */
object RecognizerIntent { const val ACTION_RECOGNIZE_SPEECH = "ascolta"; const val EXTRA_LANGUAGE_MODEL = "modello"; const val LANGUAGE_MODEL_FREE_FORM = "libero"; const val EXTRA_LANGUAGE = "lingua"; const val EXTRA_PROMPT = "domanda"; const val EXTRA_RESULTS = "sentito" }
