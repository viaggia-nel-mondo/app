package androidx.activity.result.contract

import android.content.Intent
import android.net.Uri
import androidx.activity.result.ActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import ponte.*

abstract class ActivityResultContract<I, O> { internal abstract fun start(input: I, back: (O) -> Unit) }
object ActivityResultContracts {
    class RequestPermission : ActivityResultContract<String, Boolean>() { override fun start(input: String, back: (Boolean) -> Unit) = chiedi(listOf(input)) { back(it[input] == true) } }
    class RequestMultiplePermissions : ActivityResultContract<Array<String>, Map<String, Boolean>>() { override fun start(input: Array<String>, back: (Map<String, Boolean>) -> Unit) = chiedi(input.toList(), back) }
    class PickVisualMedia : ActivityResultContract<PickVisualMediaRequest, Uri?>() { object ImageOnly; override fun start(input: PickVisualMediaRequest, back: (Uri?) -> Unit) = foto(1) { back(it.firstOrNull()) } }
    class PickMultipleVisualMedia(private val max: Int) : ActivityResultContract<PickVisualMediaRequest, List<Uri>>() { override fun start(input: PickVisualMediaRequest, back: (List<Uri>) -> Unit) = foto(max, back) }
    class OpenDocument : ActivityResultContract<Array<String>, Uri?>() { override fun start(input: Array<String>, back: (Uri?) -> Unit) = documenti(input.toList(), false) { back(it.firstOrNull()) } }
    class OpenMultipleDocuments : ActivityResultContract<Array<String>, List<Uri>>() { override fun start(input: Array<String>, back: (List<Uri>) -> Unit) = documenti(input.toList(), true, back) }
    class CreateDocument(private val mime: String) : ActivityResultContract<String, Uri?>() { override fun start(input: String, back: (Uri?) -> Unit) = nuovoFile(input, back) }
    class StartActivityForResult : ActivityResultContract<Intent, ActivityResult>() { override fun start(input: Intent, back: (ActivityResult) -> Unit) = apri(input) }
    class StartIntentSenderForResult : ActivityResultContract<IntentSenderRequest, ActivityResult>() { override fun start(input: IntentSenderRequest, back: (ActivityResult) -> Unit) = back(ActivityResult(0, null)) }
}
