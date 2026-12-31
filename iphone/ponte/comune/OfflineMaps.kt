package it.viaggio.giappone

import android.content.Context
import it.viaggio.giappone.core.Area

/** Le mappe di Apple non si possono salvare da un'altra app: di ciò che Android tiene qui resta solo la forma. */
class OfflineMaps(ctx: Context) {
    class Region(val id: Long)
    class Saved(val region: Region, val area: Area, val bytes: Long, val done: Boolean)
    val saved = emptyList<Saved>(); val running: Pair<String, Int>? = null; val error: String? = null
    fun save(a: Area) {}
    fun resume(s: Saved) {}
    fun cancel() {}
    fun delete(r: Region) {}
    suspend fun eraseAll() = true
    companion object { fun install(ctx: Context) {} }
}
