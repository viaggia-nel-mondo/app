package android.os

import java.io.File

object Build {
    /** Le schermate si comportano come su un Android recente. */
    object VERSION { const val SDK_INT = 35 }
}
object SystemClock { fun elapsedRealtimeNanos() = ponte.sinceBoot() }
class PersistableBundle { private val m = HashMap<String, Boolean>(); fun putBoolean(k: String, v: Boolean) { m[k] = v }; fun getBoolean(k: String) = m[k] == true }
class CancellationSignal
class ParcelFileDescriptor private constructor(internal val file: File) : AutoCloseable { override fun close() {}; companion object { const val MODE_READ_ONLY = 1; fun open(f: File, mode: Int) = ParcelFileDescriptor(f) } }
