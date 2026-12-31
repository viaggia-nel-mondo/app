package it.viaggio.giappone.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.BuildConfig
import it.viaggio.giappone.core.Land
import it.viaggio.giappone.core.Place
import it.viaggio.giappone.core.icon
import it.viaggio.giappone.net.Photos
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request

private var client: OkHttpClient? = null
private val clientLock = Any()
/** Una sola cache per cartella, anche quando più foto partono insieme. */
private fun client(dir: File) = synchronized(clientLock) { client ?: OkHttpClient.Builder().cache(Cache(File(dir, "img"), 40L * 1024 * 1024)).callTimeout(25, TimeUnit.SECONDS).build().also { client = it } }

private fun request(file: String, width: Int) = Request.Builder().url("https://commons.wikimedia.org/wiki/Special:FilePath/${Uri.encode(file)}?width=$width")
    .header("User-Agent", "ViaggioApp/${BuildConfig.VERSION_NAME}" + (if (BuildConfig.CONTACT.isEmpty()) "" else " (${BuildConfig.CONTACT})") + " okhttp/${okhttp3.OkHttp.VERSION}")

/** Le miniature già viste restano sul telefono: in viaggio si vedono anche senza internet. */
private object Thumbs {
    private val memory = LruCache<String, Bitmap>(120)
    @Volatile private var photos: Photos<Bitmap>? = null
    private fun photos(cache: File) = photos ?: synchronized(this) { photos ?: Photos(::read) { file ->
        client(cache).newCall(request(file, 250).cacheControl(CacheControl.Builder().noStore().build()).build()).execute().use { r -> Photos.Got(r.code, if (r.isSuccessful) r.body.bytes() else null) }
    }.also { photos = it } }

    fun dir(cache: File) = File(cache, "img-s")
    fun ready(file: String): Bitmap? = memory.get(file)
    fun erase(cache: File): Boolean { memory.evictAll(); photos?.forget(); return dir(cache).deleteRecursively() }

    suspend fun load(cache: File, file: String): Bitmap? = memory.get(file) ?: withContext(Dispatchers.IO) { photos(cache).load(dir(cache), file)?.also { memory.put(file, it) } }

    private fun read(f: File): Bitmap? = if (!f.exists()) null else BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 })
}

/** Dimentica le foto dei luoghi già visti. */
fun eraseImages(cacheDir: File) = try { val small = Thumbs.erase(cacheDir); synchronized(clientLock) { client?.cache?.evictAll() ?: File(cacheDir, "img").deleteRecursively() }; small } catch (_: IOException) { false }

/** Una fotina del luogo per riconoscerlo. Finché non arriva, o se non esiste, resta il disegno della categoria; se la rete ha inciampato si riprova da soli. */
@Composable
fun PlaceThumb(p: Place, size: Dp, land: Land? = null, icon: String? = null) = key(p.id, p.image) {
    val dir = LocalContext.current.cacheDir
    val bmp by produceState(p.image?.let(Thumbs::ready)) { p.image?.let { f -> for (w in Photos.WAITS) { if (value != null) break; delay(w); value = Thumbs.load(dir, f) } } }
    Box(Modifier.size(size).clip(RoundedCornerShape(size / 5)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .07f)), Alignment.Center) {
        val b = bmp
        if (b != null) Image(remember(b) { b.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(icon ?: remember(land) { p.icon(land ?: Land.of(p.pos)) }, style = if (size < 44.dp) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleLarge)
    }
}

/** Foto da Wikimedia Commons, tenuta in cache. */
@Composable
fun RemoteImage(file: String) {
    val ctx = LocalContext.current; val dir = ctx.cacheDir
    val bmp by produceState<Bitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            try {
                client(dir).newCall(request(file, 800).cacheControl(CacheControl.Builder().maxStale(30, TimeUnit.DAYS).build()).build())
                    .execute().use { r -> if (r.isSuccessful) r.body.bytes().let { BitmapFactory.decodeByteArray(it, 0, it.size) } else null }
            } catch (_: IOException) { null }
        } ?: Thumbs.load(dir, file) // senza internet basta la miniatura già salvata
    }
    bmp?.let {
        Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().height(180.dp).clip(MaterialTheme.shapes.medium), contentScale = ContentScale.Crop)
        Text("Foto: Wikimedia Commons, autore e licenza", Modifier.clickable { ctx.open("https://commons.wikimedia.org/wiki/File:" + Uri.encode(file)) }.padding(vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}