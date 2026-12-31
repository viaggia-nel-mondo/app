package it.viaggio.giappone.ui

import android.graphics.RectF
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import it.viaggio.giappone.core.Cat
import it.viaggio.giappone.core.Geo
import it.viaggio.giappone.core.LatLon
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory as P
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import it.viaggio.giappone.net.TileClient

/** [number] > 0 = tappa numerata; 0 = luogo semplice. */
data class Pin(val id: String, val pos: LatLon, val color: String, val number: Int = 0, val selected: Boolean = false, val label: String = "")
/** Un aereo sulla mappa, girato verso dove va. Non [sure]: è solo dove dovrebbe essere. */
data class Flyer(val pos: LatLon, val track: Double, val sure: Boolean)
/** [color]: quello ufficiale della linea; se manca vale quello della mappa. */
data class Track(val points: List<LatLon>, val walk: Boolean, val color: String = "")

val Cat.color get() = when (this) {
    Cat.TEMPIO -> "#C8372D"; Cat.MUSEO -> "#6A3FA0"; Cat.PARCO -> "#2E7D4F"; Cat.PANORAMA -> "#D9822B"; Cat.ATTRAZIONE -> "#B8860B"
    Cat.FAMIGLIA -> "#1E88A8"; Cat.SHOPPING -> "#AD3C74"; Cat.ONSEN -> "#4A7FB5"; Cat.CIBO -> "#8A5A2B"; Cat.BAR -> "#7A4E9B"; Cat.SERVIZI -> "#5B6670"
}

@Composable
fun MapPanel(modifier: Modifier, me: LatLon?, pins: List<Pin>, tracks: List<Track> = emptyList(), fitKey: Any?, fitAll: Boolean, top: Dp = 0.dp, bottom: Dp = 0.dp, start: Dp = 0.dp, onPin: (String) -> Unit = {}, onLongPress: (LatLon) -> Unit = {}, line: String? = null, plane: Flyer? = null, fit: List<LatLon> = emptyList()) {
    val f = LocalFlat.current
    // Cambiando tema la mappa si ridisegna da capo.
    key(f?.dots, f?.dark) { Drawn(modifier, me, pins, tracks, fitKey, fitAll, top, bottom, start, onPin, onLongPress, if (f?.dark == true) TileClient.DARK else if (f?.dots == true) TileClient.PLAIN else TileClient.STYLE, line ?: if (f?.dark == true) "#FFFFFF" else if (f?.dots == true) "#111111" else "#26467A", plane, line != null, fit) }
}

@Composable
private fun Drawn(modifier: Modifier, me: LatLon?, pins: List<Pin>, tracks: List<Track>, fitKey: Any?, fitAll: Boolean, top: Dp, bottom: Dp, start: Dp, onPin: (String) -> Unit, onLongPress: (LatLon) -> Unit, look: String, line: String, plane: Flyer?, sky: Boolean, fit: List<LatLon>) {
    val ctx = LocalContext.current
    val view = remember { MapView(ctx, MapLibreMapOptions.createFromAttributes(ctx).textureMode(true)).apply { onCreate(null) } }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val pinClick by rememberUpdatedState(onPin)
    val longClick by rememberUpdatedState(onLongPress)
    val owner = LocalLifecycleOwner.current

    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> view.onStart(); Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause(); Lifecycle.Event.ON_STOP -> view.onStop(); else -> {}
            }
        }
        owner.lifecycle.addObserver(obs)
        view.getMapAsync { m ->
            m.uiSettings.isRotateGesturesEnabled = false
            m.uiSettings.isTiltGesturesEnabled = false
            m.uiSettings.isLogoEnabled = false
            m.uiSettings.isAttributionEnabled = false
            m.cameraPosition = CameraPosition.Builder().target(me?.ll() ?: LatLng(35.68, 139.76)).zoom(13.0).build()
            fun draw(url: String) = m.setStyle(Style.Builder().fromUri(url)) { s ->
                // Lo stile nero di partenza è bello ma quasi illeggibile per strada: scritte e vie più chiare.
                if (url == TileClient.DARK) s.layers.forEach { l ->
                    if (l is SymbolLayer) l.setProperties(P.textColor("#D0D0CC"), P.textHaloColor("#000000"), P.textHaloWidth(1.2f))
                    else if (l is LineLayer && ("highway" in l.id || "road" in l.id)) l.setProperties(P.lineColor(if ("casing" in l.id) "#111113" else if ("motorway" in l.id || "major" in l.id) "#6A6A70" else "#46464B"))
                    else if (l is LineLayer && "rail" in l.id) l.setProperties(P.lineColor("#55555B"))
                }
                s.addSource(GeoJsonSource("tracks")); s.addSource(GeoJsonSource("pins")); s.addSource(GeoJsonSource("me"))
                // Il giallo di una linea su una mappa chiara e il blu su quella nera si perdono: un bordo li stacca.
                s.addLayer(LineLayer("edges", "tracks").withProperties(P.lineColor(if (look == TileClient.DARK) "#FFFFFF" else "#1D2433"), P.lineWidth(8f), P.lineOpacity(.6f), P.lineCap("round"), P.lineJoin("round")).withFilter(Expression.has("color")))
                s.addLayer(LineLayer("rides", "tracks").withProperties(P.lineColor(Expression.switchCase(Expression.has("color"), Expression.toColor(Expression.get("color")), Expression.color(android.graphics.Color.parseColor(line)))), P.lineWidth(5f), P.lineOpacity(Expression.switchCase(Expression.has("color"), Expression.literal(1f), Expression.literal(.85f))), P.lineCap("round"), P.lineJoin("round")).withFilter(Expression.eq(Expression.get("walk"), false)))
                s.addLayer(LineLayer("walks", "tracks").withProperties(P.lineColor(line), P.lineWidth(3f), P.lineDasharray(arrayOf(1f, 1.5f))).withFilter(Expression.eq(Expression.get("walk"), true)))
                s.addLayer(CircleLayer("pins", "pins").withProperties(P.circleColor(Expression.toColor(Expression.get("color"))), P.circleRadius(Expression.get("r")), P.circleStrokeColor("#FFFFFF"), P.circleStrokeWidth(2f)))
                s.addLayer(SymbolLayer("numbers", "pins").withProperties(P.textField(Expression.get("n")), P.textSize(13f), P.textColor("#FFFFFF"), P.textFont(arrayOf("Noto Sans Bold")), P.textAllowOverlap(true), P.textIgnorePlacement(true)))
                s.addLayer(CircleLayer("me", "me").withProperties(P.circleColor("#1A73E8"), P.circleRadius(8f), P.circleStrokeColor("#FFFFFF"), P.circleStrokeWidth(3f)))
                s.addSource(GeoJsonSource("plane")); s.addImage("plane", planeImage(ctx.resources.displayMetrics.density, line))
                s.addLayer(SymbolLayer("labels", "pins").withProperties(P.iconImage(Expression.get("label")), P.iconAnchor("top-left"), P.iconOffset(arrayOf(5f, 5f)), P.iconAllowOverlap(false)).withFilter(Expression.has("label")))
                s.addLayer(SymbolLayer("plane", "plane").withProperties(P.iconImage("plane"), P.iconRotate(Expression.get("track")), P.iconRotationAlignment("map"), P.iconAllowOverlap(true), P.iconIgnorePlacement(true), P.iconOpacity(Expression.get("o"))))
                style = s
            }
            // Senza internet può mancare lo stile sobrio: quello di base è compreso nelle mappe scaricate.
            var spare = look != TileClient.STYLE
            fun plan() { if (spare && style == null && map != null) { spare = false; draw(TileClient.STYLE) } }
            view.addOnDidFailLoadingMapListener { view.post(::plan) }
            draw(look)
            // Del tutto senza rete MapLibre non dà errore, aspetta: uno stile già visto compare subito, quindi poco dopo si cambia.
            val offline = ctx.getSystemService(android.net.ConnectivityManager::class.java)?.activeNetwork == null
            if (offline) view.postDelayed(::plan, 1500)
            m.addOnMapClickListener { at ->
                val c = m.projection.toScreenLocation(at); val r = 22 * ctx.resources.displayMetrics.density
                val hit = m.queryRenderedFeatures(RectF(c.x - r, c.y - r, c.x + r, c.y + r), "pins").minByOrNull { f ->
                    (f.geometry() as? Point)?.let { p -> Geo.km(LatLon(at.latitude, at.longitude), LatLon(p.latitude(), p.longitude())) } ?: 1e9
                }
                hit?.getStringProperty("id")?.let(pinClick); hit != null
            }
            m.addOnMapLongClickListener { longClick(LatLon(it.latitude, it.longitude)); true }
            map = m
        }
        onDispose {
            owner.lifecycle.removeObserver(obs)
            style = null; map = null
            view.onPause(); view.onStop(); view.onDestroy()
        }
    }
    Box(modifier) {
        AndroidView({ view }, Modifier.fillMaxSize())
        // Chi dà le mappe chiede solo questo: che il suo nome si legga. L'iconcina di MapLibre finiva sotto l'elenco.
        M3Text("© OpenStreetMap · OpenMapTiles · OpenFreeMap", Modifier.align(Alignment.BottomStart).padding(start = start + 8.dp, bottom = bottom + 5.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surface.copy(alpha = .72f))
            .clickable(onClickLabel = "Chi fa le mappe") { ctx.open("https://www.openstreetmap.org/copyright") }.padding(horizontal = 5.dp, vertical = 1.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .8f), fontSize = 9.sp, lineHeight = 12.sp, maxLines = 1)
    }

    LaunchedEffect(style, pins) {
        val s = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        pins.filter { it.label.isNotEmpty() }.forEach { p -> val n = "sigla-" + p.label + p.color; if (s.getImage(n) == null) s.addImage(n, labelImage(ctx.resources.displayMetrics.density, p.label, p.color)) }
        // Le tappe scelte per ultime, così restano sopra le altre.
        s.getSourceAs<GeoJsonSource>("pins")?.setGeoJson(FeatureCollection.fromFeatures(pins.sortedBy { it.number + if (it.selected) 100 else 0 }.map { p ->
            Feature.fromGeometry(p.pos.pt()).apply {
                addStringProperty("id", p.id); addStringProperty("color", p.color); addStringProperty("n", if (p.number > 0) "${p.number}" else "")
                addNumberProperty("r", if (p.selected) 14 else if (p.number > 0) 12 else if (p.label.isNotEmpty()) 5 else 7); if (p.label.isNotEmpty()) addStringProperty("label", "sigla-" + p.label + p.color)
            }
        }))
    }
    LaunchedEffect(style, tracks) {
        style?.takeIf { it.isFullyLoaded }?.getSourceAs<GeoJsonSource>("tracks")?.setGeoJson(FeatureCollection.fromFeatures(tracks.filter { it.points.size > 1 }.map { t ->
            Feature.fromGeometry(LineString.fromLngLats(t.points.map { it.pt() })).apply { addBooleanProperty("walk", t.walk); if (t.color.isNotEmpty()) addStringProperty("color", t.color) }
        }))
    }
    LaunchedEffect(style, me) {
        style?.takeIf { it.isFullyLoaded }?.getSourceAs<GeoJsonSource>("me")?.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(me).map { Feature.fromGeometry(it.pt()) }))
    }
    LaunchedEffect(style, plane) {
        style?.takeIf { it.isFullyLoaded }?.getSourceAs<GeoJsonSource>("plane")?.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(plane).map { Feature.fromGeometry(it.pos.pt()).apply { addNumberProperty("track", it.track); addNumberProperty("o", if (it.sure) 1.0 else .4) } }))
    }
    fun pad(m: MapLibreMap) { val d = ctx.resources.displayMetrics.density; m.setPadding((start.value * d).toInt(), (top.value * d).toInt(), 0, (bottom.value * d).toInt()) }
    /** Inquadra dei punti nella parte di mappa che si vede: da sola MapLibre ne metterebbe alcuni sotto la testata o sotto l'elenco. */
    fun frame(m: MapLibreMap, b: LatLngBounds, l: Int, t: Int, r: Int, d: Int) {
        val k = ctx.resources.displayMetrics.density; val x = (start.value * k).toInt(); val up = (top.value * k).toInt(); val down = (bottom.value * k).toInt()
        // Su uno schermo molto basso i margini si riducono, altrimenti non resterebbe posto per i punti.
        val f = minOf(1f, (view.width - x) / 2f / (l + r).coerceAtLeast(1), (view.height - up - down) / 2f / (t + d).coerceAtLeast(1)).coerceAtLeast(0f)
        m.easeCamera(CameraUpdateFactory.newLatLngBounds(b, x + (l * f).toInt(), up + (t * f).toInt(), (r * f).toInt(), down + (d * f).toInt()))
    }
    // Aprire o ridurre l'elenco non deve spostare la mappa che si sta guardando.
    LaunchedEffect(map, top, bottom, start) { map?.let(::pad) }
    LaunchedEffect(map, style, fitKey) {
        val m = map ?: return@LaunchedEffect
        pad(m)
        if (style == null) return@LaunchedEffect
        // I primi risultati di una ricerca: si inquadrano quelli, senza avvicinarsi troppo se sono tutti lì.
        if (fit.isNotEmpty()) {
            val l = fit + listOfNotNull(me); val n = l.maxOf { it.lat }; val s = l.minOf { it.lat }; val e = l.maxOf { it.lon }; val w = l.minOf { it.lon }
            val up = maxOf(0.0, .003 - (n - s)) / 2; val side = maxOf(0.0, .003 - (e - w)) / 2; val p = (28 * ctx.resources.displayMetrics.density).toInt()
            frame(m, LatLngBounds.Builder().include(LatLng(n + up, e + side)).include(LatLng(s - up, w - side)).build(), p, p, p, p)
            return@LaunchedEffect
        }
        val pts = if (fitAll) pins.map { it.pos } + tracks.flatMap { it.points } + listOfNotNull(me) else emptyList()
        if (pts.distinct().size > 1) {
            val pad = (36 * ctx.resources.displayMetrics.density).toInt(); val tag = if (pins.any { it.label.isNotEmpty() }) pad / 2 else 0
            frame(m, LatLngBounds.Builder().includes(pts.map { it.ll() }).build(), pad - tag, pad - tag, pad + tag, pad)
        } else (me ?: pts.firstOrNull())?.let { m.easeCamera(CameraUpdateFactory.newLatLngZoom(it.ll(), 14.0)) }
            // Un aereo di cui non si sa la rotta: lo si mostra da lontano. Senza nemmeno quello, il mondo e non una città a caso.
            ?: if (sky) m.easeCamera(CameraUpdateFactory.newLatLngZoom(plane?.pos?.ll() ?: LatLng(30.0, 20.0), if (plane == null) 1.0 else 5.0)) else Unit
    }
}

private fun LatLon.ll() = LatLng(lat, lon)
private fun LatLon.pt(): Point = Point.fromLngLat(lon, lat)
private fun paint(c: Int) = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = c }
/** La targhetta con la sigla di un aeroporto o di una linea. */
private fun labelImage(d: Float, text: String, color: String): android.graphics.Bitmap {
    val back = android.graphics.Color.parseColor(color); val ink = if (androidx.core.graphics.ColorUtils.calculateContrast(android.graphics.Color.WHITE, back) >= 3.0) android.graphics.Color.WHITE else 0xFF111111.toInt()
    val p = paint(ink).apply { textSize = 12 * d; typeface = android.graphics.Typeface.DEFAULT_BOLD }; val w = p.measureText(text) + 14 * d; val h = 22 * d
    return android.graphics.Bitmap.createBitmap(w.toInt(), h.toInt(), android.graphics.Bitmap.Config.ARGB_8888).also { b -> val c = android.graphics.Canvas(b); c.drawRoundRect(0f, 0f, w, h, 6 * d, 6 * d, paint(android.graphics.Color.WHITE)); c.drawRoundRect(1.5f * d, 1.5f * d, w - 1.5f * d, h - 1.5f * d, 5 * d, 5 * d, paint(back)); c.drawText(text, 7 * d, h / 2 - (p.ascent() + p.descent()) / 2, p) }
}
/** Un aereo visto dall'alto, con la punta a nord. */
private fun planeImage(d: Float, color: String): android.graphics.Bitmap {
    val s = 40 * d; val b = android.graphics.Bitmap.createBitmap(s.toInt(), s.toInt(), android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b); c.scale(s / 24, s / 24)
    val p = androidx.core.graphics.PathParser.createPathFromPathData("M21,16v-2l-8,-5V3.5C13,2.67 12.33,2 11.5,2S10,2.67 10,3.5V9l-8,5v2l8,-2.5V19l-2,1.5V22l3.5,-1 3.5,1v-1.5L13,19v-5.5L21,16z")
    c.translate(.5f, 0f); c.drawPath(p, paint(android.graphics.Color.WHITE).apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = 2f; strokeJoin = android.graphics.Paint.Join.ROUND }); c.drawPath(p, paint(android.graphics.Color.parseColor(color)))
    return b
}