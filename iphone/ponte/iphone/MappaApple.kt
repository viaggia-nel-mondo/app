@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class, ExperimentalComposeUiApi::class)
package it.viaggio.giappone.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitInteropSafeAreaInsetsPolicy
import androidx.compose.ui.viewinterop.UIKitView
import it.viaggio.giappone.core.LatLon
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.cinterop.*
import org.jetbrains.skia.Image
import platform.CoreGraphics.CGLineCap
import platform.CoreGraphics.CGLineJoin
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectEqualToRect
import platform.CoreGraphics.CGRectMake
import platform.CoreLocation.CLLocationCoordinate2D
import platform.Foundation.NSSelectorFromString
import platform.MapKit.*
import platform.QuartzCore.*
import platform.UIKit.*
import platform.darwin.NSObject
import ponte.toNSData

/** La mappa di Apple: è compresa nell'iPhone, non chiede chiavi e segue il tema chiaro o scuro dell'app. */
@Composable
internal fun Mappa(modifier: Modifier, me: LatLon?, pins: List<Pin>, tracks: List<Track>, fitKey: Any?, vista: Vista?, top: Dp, bottom: Dp, start: Dp, onPin: (String) -> Unit, onLongPress: (LatLon) -> Unit, dark: Boolean, plain: Boolean, line: String, plane: Flyer?, glass: Lastre?) {
    val d = LocalDensity.current.density; val pen = rememberTextMeasurer(); val hand = remember { Mano(dark, plain) }
    DisposableEffect(glass) { hand.glass = glass; glass?.moved = hand::panes; hand.panes(); onDispose { glass?.moved = {}; hand.glass = null } }
    UIKitView({ hand.map }, modifier, update = {
        hand.click = onPin; hand.hold = onLongPress; hand.pins = pins
        hand.edges(top.value.toDouble(), bottom.value.toDouble(), start.value.toDouble()); hand.lines(tracks, line, dark); hand.marks(segni(pins, me, plane, line), d, pen); hand.frame(fitKey, vista)
    }, onRelease = { hand.stop() }, properties = UIKitInteropProperties(UIKitInteropInteractionMode.NonCooperative, isNativeAccessibilityEnabled = true, safeAreaInsetsPolicy = UIKitInteropSafeAreaInsetsPolicy.Ignore))
}

/** Un segno sulla mappa; [z] dice chi sta sopra. Il segno di Apple resta il suo, senza aggiunte: la mappa lo sorveglia in un modo che non va d'accordo con le classi scritte in Kotlin. */
private class Spillo(val id: String, val note: MKPointAnnotation, var look: Aspetto, var draw: Disegno, var z: Int)
private class Carta : MKMapView(CGRectMake(0.0, 0.0, 0.0, 0.0)) { var laid: (() -> Unit)? = null; override fun layoutSubviews() { super.layoutSubviews(); laid?.invoke() } }

/** Tiene insieme la mappa e ciò che ci sta sopra, e risponde al dito. */
private class Mano(dark: Boolean, plain: Boolean) : NSObject(), MKMapViewDelegateProtocol, UIGestureRecognizerDelegateProtocol {
    private val sheet = Carta(); val map: MKMapView get() = sheet
    var click: (String) -> Unit = {}; var hold: (LatLon) -> Unit = {}; var pins: List<Pin> = emptyList()
    private val here = LinkedHashMap<String, Spillo>(); private val owner = HashMap<MKPointAnnotation, Spillo>(); private val drawn = HashMap<Aspetto, Disegno>(); private val images = HashMap<Aspetto, UIImage>(); private var density = 0f
    private var tracks: List<Track>? = null; private val pens = HashMap<String, Tratto>()
    private var top = -1.0; private var bottom = -1.0; private var start = -1.0
    private var key: Any? = this; private var todo: Vista? = null; private var tuned: Taratura? = null

    init {
        sheet.laid = ::laid; map.delegate = this; map.rotateEnabled = false; map.pitchEnabled = false; map.showsCompass = false; map.insetsLayoutMarginsFromSafeArea = false
        map.overrideUserInterfaceStyle = if (dark) UIUserInterfaceStyle.UIUserInterfaceStyleDark else UIUserInterfaceStyle.UIUserInterfaceStyleLight
        // Con i temi sobri la mappa fa un passo indietro: colori spenti e, dei luoghi, solo stazioni e aeroporti.
        map.preferredConfiguration = MKStandardMapConfiguration(MKMapElevationStyleFlat, if (plain || dark) MKStandardMapEmphasisStyleMuted else MKStandardMapEmphasisStyleDefault).apply { if (plain || dark) pointOfInterestFilter = MKPointOfInterestFilter(includingCategories = listOf(MKPointOfInterestCategoryPublicTransport, MKPointOfInterestCategoryAirport)) }
        // Due tocchi di fila ingrandiscono la mappa: il primo non deve aprire il luogo che sta lì sotto.
        val two = UITapGestureRecognizer(this, NSSelectorFromString("doppio:")).also { it.numberOfTapsRequired = 2u; it.delegate = this }; val one = UITapGestureRecognizer(this, NSSelectorFromString("tocco:")).also { it.delegate = this; it.requireGestureRecognizerToFail(two) }
        map.addGestureRecognizer(two); map.addGestureRecognizer(one); map.addGestureRecognizer(UILongPressGestureRecognizer(this, NSSelectorFromString("pressione:")).also { it.delegate = this })
    }
    fun stop() { sheet.laid = null; map.delegate = null; map.removeAnnotations(here.values.map { it.note }); map.removeOverlays(map.overlays()); here.clear(); owner.clear(); pens.clear(); blurs.values.forEach { it.removeFromSuperview() }; blurs.clear() }

    // ---------------------------------------------------------------- il vetro dei riquadri appoggiati sopra
    var glass: Lastre? = null; private val blurs = LinkedHashMap<Any, UIVisualEffectView>()
    /** Sotto ogni riquadro la mappa si sfoca, strade e segni compresi: altrimenti le sue scritte si mescolano con quelle dell'app. */
    fun panes() {
        if (!ready()) return
        val now = glass?.list.orEmpty(); (blurs.keys - now.keys).forEach { blurs.remove(it)?.removeFromSuperview() }
        now.forEach { (who, l) ->
            val v = blurs.getOrPut(who) { UIVisualEffectView(UIBlurEffect.effectWithStyle(UIBlurEffectStyle.UIBlurEffectStyleSystemUltraThinMaterialLight)).also { it.userInteractionEnabled = false; it.clipsToBounds = true; map.addSubview(it) } }
            val r = map.convertRect(CGRectMake(l.x, l.y, l.w, l.h), fromView = null); if (!CGRectEqualToRect(v.frame, r)) v.setFrame(r)
            if (v.layer.cornerRadius != l.round) v.layer.cornerRadius = l.round
            val corners = kCALayerMinXMinYCorner or kCALayerMaxXMinYCorner or if (l.low) kCALayerMinXMaxYCorner or kCALayerMaxXMaxYCorner else 0u; if (v.layer.maskedCorners != corners) v.layer.maskedCorners = corners
        }
        // I segni arrivano dopo: le lastre devono restare davanti anche a loro.
        val order = map.subviews; val first = order.indexOfFirst { it in blurs.values }; if (first >= 0 && order.drop(first).any { it !in blurs.values }) blurs.values.forEach { map.bringSubviewToFront(it) }
    }

    // ---------------------------------------------------------------- il dito
    @ObjCAction fun doppio(g: UITapGestureRecognizer) { }
    @ObjCAction fun tocco(g: UITapGestureRecognizer) {
        val (x, y) = g.locationInView(map).useContents { x to y }
        pins.map { it to point(it.pos).let { (a, b) -> hypot(a - x, b - y) } }.filter { it.second < 22 }.minByOrNull { it.second }?.let { click(it.first.id) }
    }
    @ObjCAction fun pressione(g: UILongPressGestureRecognizer) { if (g.state == UIGestureRecognizerStateBegan) map.convertPoint(g.locationInView(map), toCoordinateFromView = map).useContents { hold(LatLon(latitude, longitude)) } }
    /** Tocco e pressione convivono con lo spostamento e l'ingrandimento della mappa. */
    override fun gestureRecognizer(gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWithGestureRecognizer: UIGestureRecognizer) = true

    // ---------------------------------------------------------------- segni e linee
    fun marks(l: List<Segno>, d: Float, pen: TextMeasurer) {
        if (d != density) { density = d; drawn.clear(); images.clear() }
        val ids = l.map { it.id }.toSet(); val gone = here.values.filter { it.id !in ids }; if (gone.isNotEmpty()) { map.removeAnnotations(gone.map { it.note }); gone.forEach { here.remove(it.id); owner.remove(it.note) } }
        val new = ArrayList<MKPointAnnotation>()
        l.forEachIndexed { z, s ->
            val old = here[s.id]; val dr = drawn.getOrPut(s.look) { disegna(s.look, d, pen) }
            if (old == null) { val n = MKPointAnnotation().also { it.setCoordinate(s.pos.c()) }; val p = Spillo(s.id, n, s.look, dr, z); here[s.id] = p; owner[n] = p; new += n }
            else {
                if (old.note.coordinate.useContents { latitude != s.pos.lat || longitude != s.pos.lon }) old.note.setCoordinate(s.pos.c())
                if (old.look != s.look || old.z != z) { old.look = s.look; old.draw = dr; old.z = z; map.viewForAnnotation(old.note)?.let { dress(it, old) } }
            }
        }
        if (new.isNotEmpty()) map.addAnnotations(new)
    }
    private fun dress(v: MKAnnotationView, s: Spillo) {
        val i = images.getOrPut(s.look) { val im = Image.makeFromBitmap(s.draw.image.asSkiaBitmap()); val png = im.encodeToData()!!; UIImage(png.bytes.toNSData(), density.toDouble()).also { png.close(); im.close() } }
        v.image = i; v.centerOffset = CGPointMake((s.draw.image.width / 2f - s.draw.at.x) / density.toDouble(), (s.draw.image.height / 2f - s.draw.at.y) / density.toDouble()); v.zPriority = (100 + s.z).coerceAtMost(999).toFloat()
    }
    override fun mapView(mapView: MKMapView, viewForAnnotation: MKAnnotationProtocol): MKAnnotationView? {
        val s = (viewForAnnotation as? MKPointAnnotation)?.let { owner[it] } ?: return null
        // Il tocco lo guarda [tocco], che sceglie il punto più vicino al dito: qui la vista non deve intromettersi.
        return (mapView.dequeueReusableAnnotationViewWithIdentifier("segno") ?: MKAnnotationView(s.note, "segno")).apply { annotation = s.note; enabled = false; displayPriority = MKFeatureDisplayPriorityRequired; dress(this, s) }
    }
    fun lines(l: List<Track>, line: String, dark: Boolean) {
        if (l == tracks) return
        tracks = l; map.removeOverlays(map.overlays()); pens.clear()
        tratti(l, line, dark).forEachIndexed { i, t -> val p = memScoped { MKPolyline.polylineWithCoordinates(allocArray<CLLocationCoordinate2D>(t.points.size) { k -> latitude = t.points[k].lat; longitude = t.points[k].lon }, t.points.size.convert()) }; p.setTitle("$i"); pens["$i"] = t; map.addOverlay(p, MKOverlayLevelAboveRoads) }
    }
    override fun mapView(mapView: MKMapView, rendererForOverlay: MKOverlayProtocol): MKOverlayRenderer {
        val p = rendererForOverlay as? MKPolyline ?: return MKOverlayRenderer(rendererForOverlay); val t = pens[p.title] ?: return MKPolylineRenderer(p)
        return MKPolylineRenderer(p).apply { strokeColor = t.color.ui(); lineWidth = t.width.toDouble(); if (t.dash.isEmpty()) { lineCap = CGLineCap.kCGLineCapRound; lineJoin = CGLineJoin.kCGLineJoinRound } else { lineCap = CGLineCap.kCGLineCapButt; lineDashPattern = t.dash } }
    }

    // ---------------------------------------------------------------- inquadratura
    /** La scritta di Apple deve restare visibile sopra l'elenco. Aprire o ridurre l'elenco non sposta la mappa che si sta guardando. */
    fun edges(t: Double, b: Double, s: Double) {
        if (t == top && b == bottom && s == start) return
        top = t; bottom = b; start = s; val was = if (ready()) seen() else null
        map.layoutMargins = UIEdgeInsetsMake(t + 6, s + 8, b + 6, 8.0)
        if (was != null) seen().let { now -> if (abs(now.scale / was.scale - 1) > .001 || abs(now.x - was.x) * was.scale > 1 || abs(now.y - was.y) * was.scale > 1) place(was, false) }
    }
    fun frame(k: Any?, v: Vista?) { if (k != key) { key = k; todo = v }; laid() }
    /** La prima volta la mappa non ha ancora una misura: si inquadra appena ce l'ha. */
    private fun laid() { panes(); val v = todo ?: return; if (!ready()) return; todo = null; place(quadro(v, width, height, top, bottom, start), true) }
    private val width get() = map.bounds.useContents { size.width }
    private val height get() = map.bounds.useContents { size.height }
    private fun ready() = width > 1 && height > 1 && map.window != null
    /** Dove cade un luogo sullo schermo. */
    private fun point(p: LatLon) = map.convertCoordinate(p.c(), toPointToView = map).useContents { x to y }
    /** Che cosa si vede adesso, misurato su due punti vicini al centro. */
    private fun seen(): Quadro { val a = map.convertPoint(CGPointMake(width * .3, height * .3), toCoordinateFromView = map).useContents { LatLon(latitude, longitude) }; val b = map.convertPoint(CGPointMake(width * .7, height * .7), toCoordinateFromView = map).useContents { LatLon(latitude, longitude) }; val k = height * .4 / (Mondo.y(b) - Mondo.y(a)).coerceAtLeast(1e-12); return Quadro(Mondo.x(a) - width * .3 / k, Mondo.y(a) - height * .3 / k, k) }
    /** Quanto la mappa di Apple si scosta da ciò che le si chiede, perché tiene conto a modo suo dei bordi coperti. */
    private class Taratura(val key: List<Double>, val cx: Double, val cy: Double, val r: Double)
    private fun place(q: Quadro, glide: Boolean) {
        val w = width; val h = height; val k = q.scale; val now = listOf(w, h, top, bottom, start)
        fun show(x: Double, y: Double, r: Double, soft: Boolean) = map.setVisibleMapRect(cValue<MKMapRect> { origin.x = x * WORLD; origin.y = y * WORLD; size.width = w / k * r * WORLD; size.height = h / k * r * WORLD }, soft)
        fun again(t: Taratura, soft: Boolean) = show(q.x + (t.cx - w / 2 * t.r) / k, q.y + (t.cy - h / 2 * t.r) / k, t.r, soft)
        tuned?.takeIf { it.key == now }?.let { again(it, glide); return }
        show(q.x, q.y, 1.0, false); val s = seen(); val r = s.scale / k; val t = Taratura(now, (q.x + w / 2 / k - s.x) * s.scale, (q.y + h / 2 / k - s.y) * s.scale, r)
        // Tutto il mondo in una volta non ci sta: lì la differenza è un limite della mappa, non un suo modo di contare i bordi.
        if (k > 4000) { tuned = t; if (abs(r - 1) > .002 || abs(t.cx - w / 2) > .5 || abs(t.cy - h / 2) > .5) again(t, false) }
    }
}
/** Quanto è largo il mondo nelle misure di Apple. */
private const val WORLD = 268_435_456.0
private fun LatLon.c() = cValue<CLLocationCoordinate2D> { latitude = lat; longitude = lon }
private fun Color.ui() = UIColor(red = red.toDouble(), green = green.toDouble(), blue = blue.toDouble(), alpha = alpha.toDouble())
