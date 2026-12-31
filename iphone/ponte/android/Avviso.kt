package android.widget

import android.content.Context

class Toast private constructor(private val text: String, private val long: Boolean) {
    fun show() = ponte.avviso(text, long)
    companion object { const val LENGTH_SHORT = 0; const val LENGTH_LONG = 1; fun makeText(ctx: Context, text: CharSequence, length: Int) = Toast(text.toString(), length == LENGTH_LONG) }
}
