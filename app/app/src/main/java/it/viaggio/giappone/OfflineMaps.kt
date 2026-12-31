package it.viaggio.giappone

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import it.viaggio.giappone.core.Area
import it.viaggio.giappone.net.TileClient
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition

/** Mappe salvate sul telefono, una zona alla volta e solo quando lo chiede l'utente (condizioni di OpenFreeMap). */
class OfflineMaps(private val ctx: Context) {
    class Saved(val region: OfflineRegion, val area: Area, val bytes: Long, val done: Boolean)

    var saved by mutableStateOf<List<Saved>>(emptyList()); private set
    /** Nome della zona in corso e percentuale. */
    var running by mutableStateOf<Pair<String, Int>?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    private val manager = OfflineManager.getInstance(ctx)
    private var current: OfflineRegion? = null

    init { refresh() }

    /** Con [end] chiude anche il download in corso: solo a lista aggiornata, così "Salva" non ricompare per una zona già salvata. */
    private fun refresh(end: Boolean = false) = manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
        override fun onList(offlineRegions: Array<OfflineRegion>?) {
            val all = offlineRegions.orEmpty().toList()
            val out = mutableListOf<Saved>(); var left = all.size
            fun show() { saved = out.sortedBy { it.region.id }; if (end) running = null }
            if (all.isEmpty()) show()
            all.forEach { r ->
                r.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
                    override fun onStatus(status: OfflineRegionStatus?) {
                        val a = area(r)
                        if (status != null && a != null) out += Saved(r, a, status.completedResourceSize, status.isComplete)
                        if (--left == 0) show()
                    }
                    override fun onError(error: String?) { if (--left == 0) show() }
                })
            }
        }
        override fun onError(error: String) { if (end) running = null; this@OfflineMaps.error = "Non riesco a leggere le mappe salvate." }
    })

    fun save(a: Area) {
        if (running != null || saved.any { it.area == a }) return
        error = null; running = a.name to 0
        val def = OfflineTilePyramidRegionDefinition(TileClient.STYLE, LatLngBounds.from(a.north, a.east, a.south, a.west), 0.0, 14.0, ctx.resources.displayMetrics.density, false)
        val meta = JSONObject().put("n", a.name).put("s", a.south).put("w", a.west).put("no", a.north).put("e", a.east).toString().toByteArray()
        manager.createOfflineRegion(def, meta, object : OfflineManager.CreateOfflineRegionCallback {
            override fun onCreate(offlineRegion: OfflineRegion) = start(offlineRegion, a.name)
            override fun onError(error: String) { running = null; this@OfflineMaps.error = "Mappa non salvata: controlla lo spazio libero." }
        })
    }
    fun resume(s: Saved) { if (running == null) { error = null; running = s.area.name to 0; start(s.region, s.area.name) } }

    private fun start(r: OfflineRegion, name: String) {
        current = r; tiles.saving(true)
        r.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                if (current !== r) return
                if (status.isComplete) return stop(r)
                if (status.completedResourceSize > MAX_BYTES) { stop(r); this@OfflineMaps.error = "La zona \"$name\" supera i 50 MB ammessi: l'ho tolta."; delete(r); return }
                val need = status.requiredResourceCount
                running = name to if (status.isRequiredResourceCountPrecise && need > 0) (status.completedResourceCount * 100 / need).toInt().coerceAtMost(99) else 0
                if (this@OfflineMaps.error != null) this@OfflineMaps.error = null
            }
            override fun onError(error: OfflineRegionError) { if (current === r) this@OfflineMaps.error = "Connessione instabile: continuo a riprovare. Puoi anche annullare." }
            override fun mapboxTileCountLimitExceeded(limit: Long) {}
        })
        r.setDownloadState(OfflineRegion.STATE_ACTIVE)
    }

    private fun stop(r: OfflineRegion) {
        r.setDownloadState(OfflineRegion.STATE_INACTIVE); r.setObserver(null)
        current = null; error = null; tiles.saving(false); refresh(end = true)
    }
    /** Interrompe e toglie la zona lasciata a metà. */
    fun cancel() { val r = current ?: return; stop(r); delete(r) }
    fun delete(r: OfflineRegion) = r.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
        override fun onDelete() { refresh() }
        override fun onError(error: String) { this@OfflineMaps.error = "Non riesco a eliminare la mappa." }
    })

    /** Toglie tutte le zone e le parti di mappa viste di recente. Falso se qualcosa è rimasto. */
    suspend fun eraseAll(): Boolean {
        current?.let { it.setDownloadState(OfflineRegion.STATE_INACTIVE); it.setObserver(null) }; current = null; tiles.saving(false)
        val all = withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine<List<OfflineRegion>?> { c ->
                manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
                    override fun onList(offlineRegions: Array<OfflineRegion>?) { if (c.isActive) c.resume(offlineRegions.orEmpty().toList()) }
                    override fun onError(error: String) { if (c.isActive) c.resume(null) }
                })
            }
        } ?: return false
        var ok = true
        for (r in all) ok = withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine<Boolean> { c ->
                r.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                    override fun onDelete() { if (c.isActive) c.resume(true) }
                    override fun onError(error: String) { if (c.isActive) c.resume(false) }
                })
            }
        } == true && ok
        return withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine<Boolean> { c ->
                manager.clearAmbientCache(object : OfflineManager.FileSourceCallback {
                    override fun onSuccess() { if (c.isActive) c.resume(true) }
                    override fun onError(message: String) { if (c.isActive) c.resume(false) }
                })
            }
        } == true && ok
    }

    private fun area(r: OfflineRegion): Area? = try {
        JSONObject(String(r.metadata)).let { Area(it.getString("n"), it.getDouble("s"), it.getDouble("w"), it.getDouble("no"), it.getDouble("e")) }
    } catch (_: JSONException) { null }

    companion object {
        private const val MAX_BYTES = 49L * 1024 * 1024
        private lateinit var tiles: TileClient
        /** Va chiamato prima di mostrare qualsiasi mappa. */
        fun install(ctx: Context) {
            if (::tiles.isInitialized) return
            val prefs = ctx.applicationContext.getSharedPreferences("mappe", Context.MODE_PRIVATE)
            tiles = TileClient("ViaggioGiappone/${BuildConfig.VERSION_NAME} (Android)", { prefs.getString("versione", null) }, { prefs.edit().putString("versione", it).apply() })
            MapLibre.getInstance(ctx.applicationContext)
            HttpRequestUtil.setOkHttpClient(tiles.http)
        }
    }
}