package androidx.core.content

import android.content.Context
import android.net.Uri
import java.io.File

object ContextCompat { fun checkSelfPermission(ctx: Context, p: String) = if (ponte.permesso(p)) 0 else -1; fun getMainExecutor(ctx: Context): Any = Unit }
object FileProvider { fun getUriForFile(ctx: Context, authority: String, f: File) = Uri.of(f.absolutePath) }
