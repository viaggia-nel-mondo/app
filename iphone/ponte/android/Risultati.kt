package androidx.activity.result

import android.content.Intent
import android.content.IntentSender
import androidx.activity.result.contract.ActivityResultContracts

class ActivityResult(val resultCode: Int, val data: Intent?)
class PickVisualMediaRequest(val kind: ActivityResultContracts.PickVisualMedia.ImageOnly)
class IntentSenderRequest private constructor() { class Builder(s: IntentSender) { fun build() = IntentSenderRequest() } }
