package it.viaggio.giappone.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.core.LatLon
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan

/** Che cosa inquadrare: dei punti con un margine attorno, oppure un centro da una certa distanza (zoom come nelle mappe del web). */
internal sealed interface Vista {
    class Punti(val list: List<LatLon>, val left: Dp, val top: Dp, val right: Dp, val bottom: Dp) : Vista
    class Centro(val at: LatLon, val zoom: Double) : Vista
}

/** Le stesse scelte della mappa Android. */
private fun vista(me: LatLon?, pins: List<Pin>, tracks: List<Track>, fitAll: Boolean, plane: Flyer?, sky: Boolean, fit: List<LatLon>): Vista? {
    // I primi risultati di una ricerca: si inquadrano quelli, senza avvicinarsi troppo se sono tutti lì.
    if (fit.isNotEmpty()) {
        val l = fit + listOfNotNull(me); val n = l.maxOf { it.lat }; val s = l.minOf { it.lat }; val e = l.maxOf { it.lon }; val w = l.minOf { it.lon }
        val up = maxOf(0.0, .003 - (n - s)) / 2; val side = maxOf(0.0, .003 - (e - w)) / 2
        return Vista.Punti(listOf(LatLon(n + up, e + side), LatLon(s - up, w - side)), 28.dp, 28.dp, 28.dp, 28.dp)
    }
    val pts = if (fitAll) pins.map { it.pos } + tracks.flatMap { it.points } + listOfNotNull(me) else emptyList()
    if (pts.distinct().size > 1) { val tag = if (pins.any { it.label.isNotEmpty() }) 18.dp else 0.dp; return Vista.Punti(pts, 36.dp - tag, 36.dp - tag, 36.dp + tag, 36.dp) }
    (me ?: pts.firstOrNull())?.let { return Vista.Centro(it, 14.0) }
    // Un aereo di cui non si sa la rotta: lo si mostra da lontano. Senza nemmeno quello, il mondo e non una città a caso.
    return if (!sky) null else if (plane == null) Vista.Centro(LatLon(30.0, 20.0), 1.0) else Vista.Centro(plane.pos, 5.0)
}

@Composable
fun MapPanel(modifier: Modifier, me: LatLon?, pins: List<Pin>, tracks: List<Track> = emptyList(), fitKey: Any?, fitAll: Boolean, top: Dp = 0.dp, bottom: Dp = 0.dp, start: Dp = 0.dp, onPin: (String) -> Unit = {}, onLongPress: (LatLon) -> Unit = {}, line: String? = null, plane: Flyer? = null, fit: List<LatLon> = emptyList(), glass: Lastre? = null) {
    val f = LocalFlat.current; val dark = f?.dark == true; val plain = f?.dots == true
    // Cambiando tema la mappa si ridisegna da capo.
    key(plain, dark) { Mappa(modifier, me, pins, tracks, fitKey, vista(me, pins, tracks, fitAll, plane, line != null, fit), top, bottom, start, onPin, onLongPress, dark, plain, line ?: if (dark) "#FFFFFF" else if (plain) "#111111" else "#26467A", plane, glass) }
}

/** Una lastra di vetro appoggiata sulla mappa: dove sta sullo schermo e quanto sono tondi gli angoli, in dp. [low]: tondi anche quelli in basso. */
data class Lastra(val x: Double, val y: Double, val w: Double, val h: Double, val round: Double, val low: Boolean)
/** Le lastre sopra una mappa. Quella di Apple non si lascia sfocare da fuori: sa da qui dove sono, e si sfoca da sola lì sotto. */
class Lastre {
    private val all = LinkedHashMap<Any, Lastra>(); val list: Map<Any, Lastra> get() = all
    /** Chiamato quando una lastra compare, si sposta o sparisce. */
    var moved: () -> Unit = {}
    fun put(who: Any, l: Lastra?) { if (if (l == null) all.remove(who) != null else all.put(who, l) != l) moved() }
}

/** Il mondo steso su un quadrato di lato 1, come in tutte le mappe del web. */
internal object Mondo {
    fun x(p: LatLon) = p.lon / 360 + .5
    fun y(p: LatLon) = .5 - ln(tan(PI / 4 + p.lat.coerceIn(-85.0, 85.0) * PI / 360)) / (2 * PI)
    fun at(x: Double, y: Double) = LatLon(atan(exp((.5 - y) * 2 * PI)) * 360 / PI - 90, (x - .5) * 360)
}
/** Che cosa si vede: l'angolo in alto a sinistra dello schermo, e quanti dp è largo tutto il mondo. */
internal class Quadro(val x: Double, val y: Double, val scale: Double)
/** L'inquadratura nella parte di mappa che si vede: [top], [bottom] e [start] sono coperti da testata, elenco e colonna. */
internal fun quadro(v: Vista, w: Double, h: Double, top: Double, bottom: Double, start: Double): Quadro {
    val iw = (w - start).coerceAtLeast(1.0); val ih = (h - top - bottom).coerceAtLeast(1.0)
    return when (v) {
        is Vista.Centro -> { val k = 512 * 2.0.pow(v.zoom); Quadro(Mondo.x(v.at) - (start + iw / 2) / k, Mondo.y(v.at) - (top + ih / 2) / k, k) }
        is Vista.Punti -> {
            // Su uno schermo molto basso i margini si riducono, altrimenti non resterebbe posto per i punti.
            val f = minOf(1.0, iw / 2 / (v.left + v.right).value.coerceAtLeast(1f), ih / 2 / (v.top + v.bottom).value.coerceAtLeast(1f)); val l = start + v.left.value * f; val t = top + v.top.value * f; val pw = iw - (v.left + v.right).value * f; val ph = ih - (v.top + v.bottom).value * f
            val a = v.list.minOf(Mondo::x); val b = v.list.maxOf(Mondo::x); val c = v.list.minOf(Mondo::y); val e = v.list.maxOf(Mondo::y)
            val k = minOf(pw / (b - a).coerceAtLeast(1e-9), ph / (e - c).coerceAtLeast(1e-9), 512 * 2.0.pow(17)); Quadro((a + b) / 2 - (l + pw / 2) / k, (c + e) / 2 - (t + ph / 2) / k, k)
        }
    }
}

/** "#26467A" come numero, senza trasparenza. */
internal fun colore(hex: String): Int = 0xFF000000.toInt() or (hex.removePrefix("#").toIntOrNull(16) ?: 0)
/** Bianco o quasi nero, secondo che cosa si legge meglio sopra un colore. */
internal fun inchiostro(c: Int): Int {
    fun k(s: Int) = (((c shr s) and 255) / 255.0).let { if (it <= .03928) it / 12.92 else ((it + .055) / 1.055).pow(2.4) }
    return if (1.05 / (.2126 * k(16) + .7152 * k(8) + .0722 * k(0) + .05) >= 3.0) -1 else 0xFF111111.toInt()
}
/** Un aereo visto dall'alto, con la punta a nord, in un quadrato di 24. */
internal const val AEREO = "M21,16v-2l-8,-5V3.5C13,2.67 12.33,2 11.5,2S10,2.67 10,3.5V9l-8,5v2l8,-2.5V19l-2,1.5V22l3.5,-1 3.5,1v-1.5L13,19v-5.5L21,16z"
