package it.viaggio.giappone.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import it.viaggio.giappone.core.LatLon
import kotlin.math.ceil

/** Che cosa disegnare in un punto della mappa. Il disegno è uno solo, per l'iPhone e per la mappa finta di questo computer. */
internal sealed interface Aspetto {
    data class Punto(val color: String, val number: Int, val selected: Boolean, val label: String) : Aspetto
    data object Io : Aspetto
    data class Aereo(val color: String, val track: Double, val sure: Boolean) : Aspetto
}
/** [at]: in quale punto del disegno cade il luogo, in pixel. */
internal class Disegno(val image: ImageBitmap, val at: Offset)
/** Un segno sulla mappa. Quelli più avanti nell'elenco stanno sopra. */
internal class Segno(val id: String, val pos: LatLon, val look: Aspetto)

/** Le tappe scelte per ultime, così restano sopra le altre; poi dove si è, poi l'aereo. */
internal fun segni(pins: List<Pin>, me: LatLon?, plane: Flyer?, line: String): List<Segno> =
    pins.sortedBy { it.number + if (it.selected) 100 else 0 }.map { Segno("p/${it.id}", it.pos, Aspetto.Punto(it.color, it.number, it.selected, it.label)) } +
        listOfNotNull(me?.let { Segno("io", it, Aspetto.Io) }, plane?.let { Segno("aereo", it.pos, Aspetto.Aereo(line, it.track, it.sure)) })

internal fun disegna(a: Aspetto, d: Float, pen: TextMeasurer): Disegno {
    fun paint(w: Float, h: Float, at: Offset, draw: DrawScope.() -> Unit): Disegno {
        val i = ImageBitmap(ceil(w).toInt(), ceil(h).toInt()); CanvasDrawScope().draw(Density(d), LayoutDirection.Ltr, Canvas(i), Size(i.width.toFloat(), i.height.toFloat()), draw); return Disegno(i, at)
    }
    return when (a) {
        is Aspetto.Punto -> {
            val c = colore(a.color); val r = (if (a.selected) 14 else if (a.number > 0) 12 else if (a.label.isNotEmpty()) 5 else 7) * d; val o = Offset(r + 3 * d, r + 3 * d)
            val tag = a.label.takeIf { it.isNotEmpty() }?.let { pen.measure(it, TextStyle(Color(inchiostro(c)), 12.sp, FontWeight.Bold)) }
            val w = tag?.let { o.x + 5 * d + it.size.width + 14 * d } ?: (2 * o.x); val h = if (tag == null) 2 * o.y else o.y + 27 * d
            paint(maxOf(w, 2 * o.x), maxOf(h, 2 * o.y), o) {
                drawCircle(Color.White, r + 2 * d, o); drawCircle(Color(c), r, o)
                if (a.number > 0) pen.measure("${a.number}", TextStyle(Color.White, 13.sp, FontWeight.Bold)).let { drawText(it, topLeft = o - Offset(it.size.width / 2f, it.size.height / 2f)) }
                if (tag != null) { val z = Size(tag.size.width + 14 * d, 22 * d); val p = o + Offset(5 * d, 5 * d); drawRoundRect(Color.White, p, z, CornerRadius(6 * d)); drawRoundRect(Color(c), p + Offset(1.5f * d, 1.5f * d), Size(z.width - 3 * d, z.height - 3 * d), CornerRadius(5 * d)); drawText(tag, topLeft = p + Offset(7 * d, (z.height - tag.size.height) / 2)) }
            }
        }
        Aspetto.Io -> paint(24 * d, 24 * d, Offset(12 * d, 12 * d)) { drawCircle(Color.White, 11 * d); drawCircle(Color(0xFF1A73E8), 8 * d) }
        is Aspetto.Aereo -> paint(58 * d, 58 * d, Offset(29 * d, 29 * d)) {
            val k = 40 * d / 24; val body = PathParser().parsePathString(AEREO).toPath(); val alpha = if (a.sure) 1f else .4f
            withTransform({ translate(29 * d, 29 * d); rotate(a.track.toFloat(), Offset.Zero); scale(k, k, Offset.Zero); translate(-11.5f, -12f) }) { drawPath(body, Color.White, alpha, Stroke(2f, join = StrokeJoin.Round)); drawPath(body, Color(colore(a.color)), alpha) }
        }
    }
}

/** Una linea da tracciare: [border] sta sotto e la stacca dallo sfondo. */
internal class Tratto(val points: List<LatLon>, val color: Color, val width: Float, val dash: List<Float> = emptyList())
/** Prima i bordi, poi i percorsi sui mezzi, sopra quelli a piedi. */
internal fun tratti(tracks: List<Track>, line: String, dark: Boolean): List<Tratto> {
    val all = tracks.filter { it.points.size > 1 }; val rides = all.filter { !it.walk }; val own = Color(colore(line))
    // Il giallo di una linea su una mappa chiara e il blu su quella nera si perdono: un bordo li stacca.
    return rides.filter { it.color.isNotEmpty() }.map { Tratto(it.points, (if (dark) Color.White else Color(0xFF1D2433)).copy(alpha = .6f), 8f) } +
        rides.map { Tratto(it.points, if (it.color.isEmpty()) own.copy(alpha = .85f) else Color(colore(it.color)), 5f) } + all.filter { it.walk }.map { Tratto(it.points, own, 3f, listOf(3f, 4.5f)) }
}
