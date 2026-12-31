// Ciò che di Android usano le schermate, rifatto sopra poche funzioni che cambiano da un sistema all'altro: stanno in ponte/iphone e in ponte/pc.
package android.content

import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.database.Cursor
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Uri
import android.telephony.TelephonyManager
import it.viaggio.giappone.Risorse
import it.viaggio.giappone.net.replace
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import ponte.*

open class ActivityNotFoundException(message: String? = null) : RuntimeException(message)

open class Context {
    val packageName: String get() = "it.viaggianelmondo.app"
    val filesDir: File get() = Cartelle.files
    val cacheDir: File get() = Cartelle.cache
    val assets get() = AssetManager
    val packageManager get() = PackageManager
    val contentResolver get() = ContentResolver
    val applicationContext: Context get() = this
    fun getString(id: Int): String = Risorse.text(id)
    fun getSharedPreferences(name: String, mode: Int): SharedPreferences = SharedPreferences.of(name)
    fun startActivity(i: Intent) = apri(i)
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getSystemService(c: Type<T>): T = when (c.kotlin) {
        ClipboardManager::class -> ClipboardManager; ConnectivityManager::class -> ConnectivityManager.one; LocationManager::class -> LocationManager.one; TelephonyManager::class -> TelephonyManager.one
        else -> error("Servizio non previsto: ${c.simpleName}")
    } as T
    companion object { const val MODE_PRIVATE = 0 }
}

class Intent(var action: String? = null, var data: Uri? = null) {
    constructor(o: Intent) : this(o.action, o.data) { type = o.type; `package` = o.`package`; flags = o.flags; clipData = o.clipData; extras.putAll(o.extras) }
    var type: String? = null; var `package`: String? = null; var flags = 0; var clipData: ClipData? = null
    internal val extras = LinkedHashMap<String, Any?>()
    fun setType(t: String) = apply { type = t }
    fun setPackage(p: String) = apply { `package` = p }
    fun addFlags(f: Int) = apply { flags = flags or f }
    fun setDataAndType(u: Uri, t: String) = apply { data = u; type = t }
    fun putExtra(k: String, v: Any?) = apply { extras[k] = v }
    fun getStringExtra(k: String) = extras[k] as? String
    fun getStringArrayListExtra(k: String): List<String>? = (extras[k] as? List<*>)?.filterIsInstance<String>()
    fun resolveActivity(pm: PackageManager): ComponentName? = null
    companion object {
        const val ACTION_VIEW = "vedi"; const val ACTION_SEND = "manda"; const val ACTION_SENDTO = "scrivi"; const val ACTION_DIAL = "chiama"; const val ACTION_INSERT = "calendario"; const val ACTION_CHOOSER = "scelta"
        const val EXTRA_TEXT = "testo"; const val EXTRA_STREAM = "file"; const val EXTRA_EXCLUDE_COMPONENTS = "senza"; const val EXTRA_INTENT = "cosa"
        const val FLAG_ACTIVITY_NEW_TASK = 1; const val FLAG_GRANT_READ_URI_PERMISSION = 2; const val FLAG_GRANT_WRITE_URI_PERMISSION = 4
        fun createChooser(i: Intent, title: String?) = Intent(ACTION_CHOOSER).putExtra(EXTRA_INTENT, i)
    }
}
class ComponentName(ctx: Context, c: Type<*>)
class IntentSender

object ClipboardManager { fun setPrimaryClip(c: ClipData) = copia(c.text, c.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true) }
class ClipDescription { var extras: android.os.PersistableBundle? = null; companion object { const val EXTRA_IS_SENSITIVE = "riservato" } }
class ClipData private constructor(internal val text: String, internal val uri: Uri?) {
    val description = ClipDescription()
    companion object { fun newPlainText(label: String?, text: CharSequence) = ClipData(text.toString(), null); fun newRawUri(label: String?, uri: Uri) = ClipData("", uri) }
}

object ContentResolver {
    fun openInputStream(u: Uri): InputStream? = File(u.file()).inputStream()
    fun openOutputStream(u: Uri, mode: String = "w"): OutputStream? = scrivi(u)
    fun takePersistableUriPermission(u: Uri, flags: Int) = ricorda(u, true)
    fun releasePersistableUriPermission(u: Uri, flags: Int) = ricorda(u, false)
    fun getType(u: Uri): String? = when (u.file().substringAfterLast('.', "").lowercase()) { "pdf" -> "application/pdf"; "pkpass" -> "application/vnd.apple.pkpass"; "jpg", "jpeg", "png", "heic", "webp", "gif" -> "image/*"; "zip" -> "application/zip"; "txt", "csv", "json", "eml" -> "text/plain"; else -> null }
    fun query(u: Uri, what: Array<String>, a: Any?, b: Any?, c: Any?): Cursor? = Cursor(listOf(u.lastPathSegment))
}

/** Le scelte e i dati dell'app: un file per nome, scritto tutto o niente. Con apply si scrive poco dopo, uno alla volta e nell'ordine giusto. */
class SharedPreferences private constructor(private val file: File) {
    private val lock = Any(); private val disk = Any(); private val map = LinkedHashMap<String, Any>(); private var waiting = false
    init {
        try { if (file.exists()) JSONObject(file.readText()).let { o -> for (k in o.keys()) o.get(k).let { v -> if (v is JSONArray) map[k] = (0 until v.length()).map(v::getString).toSet() else (v as String).let { s -> map[k] = s.substring(1).let { t -> when (s[0]) { 'i' -> t.toInt(); 'l' -> t.toLong(); 'b' -> t == "1"; 'f' -> t.toFloat(); else -> t } } } } } } catch (_: JSONException) { map.clear() } catch (_: IOException) { }
    }
    val all: Map<String, *> get() = synchronized(lock) { HashMap(map) }
    private fun of(k: String): Any? = synchronized(lock) { map[k] }
    fun contains(k: String) = of(k) != null
    fun getString(k: String, d: String?): String? = of(k) as? String ?: d
    fun getBoolean(k: String, d: Boolean) = of(k) as? Boolean ?: d
    fun getInt(k: String, d: Int) = of(k) as? Int ?: d
    fun getLong(k: String, d: Long) = of(k) as? Long ?: d
    fun getFloat(k: String, d: Float) = of(k) as? Float ?: d
    fun getStringSet(k: String, d: Set<String>?): Set<String>? = (of(k) as? Set<*>)?.filterIsInstance<String>()?.toSet() ?: d
    fun edit() = Editor()

    private fun write(): Boolean = synchronized(disk) {
        val o = JSONObject()
        synchronized(lock) { waiting = false; map.forEach { (k, v) -> o.put(k, when (v) { is Set<*> -> JSONArray().also { a -> v.forEach { a.put(it as String) } }; is Int -> "i$v"; is Long -> "l$v"; is Boolean -> if (v) "b1" else "b0"; is Float -> "f$v"; else -> "s$v" }) } }
        try { file.parentFile?.mkdirs(); file.replace(o.toString().toByteArray()); true } catch (_: IOException) { false }
    }
    private fun later() { if (synchronized(lock) { !waiting.also { waiting = true } }) writer.launch { if (synchronized(lock) { waiting }) write() } }

    inner class Editor {
        private val put = LinkedHashMap<String, Any?>(); private var clean = false
        private fun set(k: String, v: Any?) = apply { put.remove(k); put[k] = v }
        fun putString(k: String, v: String?) = set(k, v)
        fun putBoolean(k: String, v: Boolean) = set(k, v)
        fun putInt(k: String, v: Int) = set(k, v)
        fun putLong(k: String, v: Long) = set(k, v)
        fun putFloat(k: String, v: Float) = set(k, v)
        fun putStringSet(k: String, v: Set<String>?) = set(k, v?.toSet())
        fun remove(k: String) = set(k, null)
        fun clear() = apply { clean = true }
        private fun done() = synchronized(lock) { if (clean) map.clear(); put.forEach { (k, v) -> if (v == null) map.remove(k) else map[k] = v } }
        fun apply() { done(); later() }
        fun commit(): Boolean { done(); return write() }
    }

    internal companion object {
        private val open = HashMap<String, SharedPreferences>(); private val gate = Any()
        private val writer = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
        fun of(name: String) = synchronized(gate) { open.getOrPut(name) { SharedPreferences(File(Cartelle.files, "scelte/$name.json")) } }
        /** Prima che il sistema fermi l'app: ciò che aspettava si scrive subito. */
        fun flush() = synchronized(gate) { open.values.toList() }.forEach { p -> if (synchronized(p.lock) { p.waiting }) p.write() }
    }
}
