package com.google.mlkit.vision.text

import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Chi legge le scritte in una foto: su iPhone è Vision, che sta nel telefono come ML Kit su Android. */
object TextRecognition { fun getClient(o: TextRecognizerOptions) = TextRecognizer() }
class TextRecognizer internal constructor() {
    fun process(i: InputImage): Task { val t = Task(); CoroutineScope(Dispatchers.Default).launch { try { t.done.complete(Text(listOf(Text.TextBlock(ponte.leggi(i.bitmap))))) } catch (e: Exception) { t.done.completeExceptionally(e) } }; return t }
    fun close() {}
}
class Task internal constructor() {
    internal val done = CompletableDeferred<Text>()
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class) fun addOnSuccessListener(f: (Text) -> Unit) = apply { done.invokeOnCompletion { if (it == null) f(done.getCompleted()) } }
    fun addOnFailureListener(f: (Throwable) -> Unit) = apply { done.invokeOnCompletion { if (it != null) f(it) } }
}
class Text internal constructor(val textBlocks: List<TextBlock>) { class TextBlock internal constructor(val lines: List<Line>); class Line internal constructor(val text: String, val boundingBox: Rect?) }
