package it.viaggio.giappone.ui

import android.animation.ValueAnimator
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import it.viaggio.giappone.core.Pilot
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

// Capitan Nuvola sull'aereo e Sbuffo sul treno. Sono disegnati a forme: restano nitidi a ogni misura e prendono i colori del tema.

private class Inks(
    ink: Long, cloud: Long, cheek: Long, blue: Long, visor: Long, gold: Long, red: Long, red2: Long, cream: Long, green: Long, smoke: Long, edge: Long, dark: Long, glass: Long, line: Long,
) {
    val ink = Color(ink); val cloud = Color(cloud); val cheek = Color(cheek); val blue = Color(blue); val visor = Color(visor); val gold = Color(gold); val red = Color(red); val red2 = Color(red2)
    val cream = Color(cream); val green = Color(green); val smoke = Color(smoke); val edge = Color(edge); val dark = Color(dark); val glass = Color(glass); val line = Color(line)
}
private val lively = Inks(0xFF1B2340, 0xFFFFFFFF, 0xFFFF9DB0, 0xFF2746A6, 0xFF141A33, 0xFFFFC64A, 0xFFEF4B4B, 0xFFC93640, 0xFFFFF3DD, 0xFF2F8F6F, 0xFFFFFFFF, 0xFF1B2340, 0xFF1B2340, 0xFF24325F, 0xFFA9BBEA)
private val plain = Inks(0xFF111111, 0xFFFFFFFF, 0xFFF3B3B3, 0xFF111111, 0xFF111111, 0xFFFFFFFF, 0xFFD71921, 0xFFA8121A, 0xFFFFFFFF, 0xFFCFCFCA, 0xFFFFFFFF, 0xFF111111, 0xFF111111, 0xFF2B2B2B, 0xFFC4C4BE)
private val night = Inks(0xFF0A0A0A, 0xFFFFFFFF, 0xFFF3B3B3, 0xFFD71921, 0xFF2A2A2A, 0xFFFFFFFF, 0xFFD71921, 0xFFA8121A, 0xFFF4F4F4, 0xFF8A8A8A, 0xFFE8E8E8, 0xFF0A0A0A, 0xFF565656, 0xFF242424, 0xFF4A4A4A)

private enum class Part { FERMO, TESTA, RUOTE, ELICA }
/** Un pezzo del disegno, in un riquadro di 240 per 200. */
private class Bit(d: String, val fill: ((Inks) -> Color)? = null, val edge: ((Inks) -> Color)? = null, val width: Float = 0f, val part: Part = Part.FERMO) {
    val path = if (d.isEmpty()) Path() else PathParser().parsePathString(d).toPath()
}
private val plane by lazy { listOf(
    Bit("M46 112 L22 66 Q18 58 28 58 L46 58 Q52 58 56 64 L82 104 Z", Inks::red2, Inks::edge, 4f),
    Bit("M24 116 Q26 96 52 98 L168 98 Q206 100 212 124 Q214 150 176 154 L92 156 Q40 152 24 116 Z", Inks::red, Inks::edge, 4f),
    Bit("M40 132 Q60 150 96 152 L176 150 Q204 147 208 130 Q150 142 40 132 Z", Inks::red2),
    Bit("M172 100 Q206 101 211 124 Q213 149 180 153 Q190 126 172 100 Z", Inks::cream, Inks::edge, 4f),
    Bit("", part = Part.TESTA),
    Bit("M80 98 Q84 112 120 112 Q156 112 160 98 L166 98 Q168 122 120 122 Q74 122 74 98 Z", Inks::dark, Inks::edge, 3f),
    Bit("M70 134 Q72 126 84 126 L150 128 Q162 130 156 140 L128 172 Q122 180 112 178 L74 174 Q62 172 66 160 Z", Inks::cream, Inks::edge, 4f),
    Bit("M72 156 L132 164 L122 176 Q118 179 112 178 L74 174 Q63 172 66 160 Z", Inks::red),
    Bit("M212 84 Q222 86 220 104 L217 124 L209 124 L206 104 Q204 86 212 84 Z M212 164 Q222 162 220 144 L217 124 L209 124 L206 144 Q204 162 212 164 Z", Inks::dark, part = Part.ELICA),
    Bit("M206 114 Q224 114 226 124 Q224 134 206 134 Z", Inks::gold, Inks::edge, 4f),
) }
private val train by lazy { listOf(
    Bit("", part = Part.RUOTE),
    Bit("M22 38 L104 38 L104 150 L22 150 Z", Inks::green, Inks::edge, 4f),
    Bit("M33 46 L93 46 L93 118 L33 118 Z", Inks::glass, Inks::edge, 3f),
    Bit("", part = Part.TESTA),
    Bit("M22 112 L104 112 L104 150 L22 150 Z", Inks::green, Inks::edge, 4f),
    Bit("M12 34 Q12 24 24 24 L102 24 Q114 24 114 34 L114 41 L12 41 Z", Inks::cream, Inks::edge, 4f),
    Bit("M104 94 L186 94 Q204 94 204 112 L204 150 L104 150 Z", Inks::green, Inks::edge, 4f),
    Bit("M104 134 L204 134 L204 150 L104 150 Z", Inks::red, Inks::edge, 4f),
    Bit("M124 94 L124 134 M150 94 L150 134", null, Inks::gold, 5f),
    Bit("M168 94 L172 68 L163 61 L163 53 L199 53 L199 61 L190 68 L194 94 Z", Inks::dark, Inks::edge, 4f),
    Bit("M130 94 Q130 80 141 80 Q152 80 152 94 Z", Inks::gold, Inks::edge, 4f),
    Bit("M204 104 L212 104 L212 122 L204 122 Z", Inks::gold, Inks::edge, 3f),
    Bit("M200 150 L222 150 L230 172 L196 172 Z", Inks::red, Inks::edge, 4f),
) }
private fun shape(d: String) = PathParser().parsePathString(d).toPath()
private val smile by lazy { shape("M-5.5 11.5 Q0 17.5 5.5 11.5") }
private val capTrain by lazy { shape("M-22 0 L-22 -14 Q0 -21 22 -14 L22 0 Z") }
private val capPlane by lazy { shape("M-20 0 L-28 -13 Q-26 -23 0 -24 Q26 -23 28 -13 L20 0 Z") }
private val band by lazy { shape("M-22 -3 Q0 -9 22 -3 L22 4 Q0 -2 -22 4 Z") }
private val peak by lazy { shape("M-21 3 Q0 -4 21 3 Q18 13 0 11 Q-18 13 -21 3 Z") }
private val badge by lazy { shape("M-5 -11 L5 -11 M-5 -11 L-7.5 -13 M5 -11 L7.5 -13") }
private val wings by lazy { shape("M-3 -14 Q-14 -18 -16 -12 Q-10 -9 -3 -11 Z M3 -14 Q14 -18 16 -12 Q10 -9 3 -11 Z") }
private val puffs = arrayOf(floatArrayOf(0f, -2f, 25f), floatArrayOf(-24f, 12f, 17f), floatArrayOf(25f, 12f, 18f), floatArrayOf(-10f, -10f, 18f), floatArrayOf(12f, -14f, 21f), floatArrayOf(0f, 16f, 20f))
/** Le scie d'aria: altezza, velocità, lunghezza, spessore. */
private val wind = arrayOf(floatArrayOf(40f, 70f, 26f, 5f), floatArrayOf(150f, 95f, 34f, 5f), floatArrayOf(186f, 60f, 20f, 5f), floatArrayOf(22f, 52f, 14f, 4f))
private val wheels = arrayOf(floatArrayOf(46f, 164f, 19f), floatArrayOf(96f, 168f, 15f), floatArrayOf(136f, 168f, 15f), floatArrayOf(176f, 168f, 15f))
private const val DEG = (180 / PI).toFloat()

private fun DrawScope.dot(x: Float, y: Float, r: Float, c: Color) = drawCircle(c, r, Offset(x, y))
private fun DrawScope.oval(x: Float, y: Float, a: Float, b: Float, c: Color, alpha: Float = 1f) = drawOval(c, Offset(x - a, y - b), Size(a * 2, b * 2), alpha)
private fun DrawScope.piece(p: Path, fill: Color?, edge: Color?, w: Float, alpha: Float = 1f) {
    if (fill != null) drawPath(p, fill, alpha)
    if (edge != null) drawPath(p, edge, alpha, Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.head(t: Float, c: Inks, talk: Boolean, rail: Boolean) {
    for (p in puffs) dot(p[0], p[1], p[2] + 3.4f, c.edge)
    for (p in puffs) dot(p[0], p[1], p[2], c.cloud)
    val open = t % 3.4f <= 3.25f
    for (s in floatArrayOf(-11f, 11f)) { oval(s, 2f, 3.6f, if (open) 5.2f else .7f, c.ink); if (open) dot(s + 1.2f, .2f, 1.3f, Color.White); oval(s * 20 / 11, 11f, 4.6f, 2.8f, c.cheek, .75f) }
    val mouth = if (talk) abs(sin(t * 11)) else 0f
    if (mouth > .25f) oval(0f, 13f, 4.2f, 1.5f + 3.4f * mouth, c.ink) else piece(smile, null, c.ink, 2.6f)
    withTransform({ translate(1f, -22f); rotate(-.08f * DEG, Offset.Zero) }) {
        piece(if (rail) capTrain else capPlane, if (rail) c.red else c.blue, c.ink, 3f)
        piece(band, if (rail) c.gold else c.ink, c.ink, 2f)
        piece(peak, c.visor, c.ink, 2.4f)
        if (rail) piece(badge, null, c.gold, 2.6f) else { piece(wings, c.gold, null, 0f); dot(0f, -12.5f, 4f, c.gold) }
    }
}
private fun DrawScope.wave(t: Float, c: Inks, rail: Boolean) = withTransform({ translate(if (rail) 37f else 39f, if (rail) 14f else 18f); rotate((-.25f + sin(t * 6) * .35f) * DEG, Offset.Zero) }) {
    val a = Offset(-2f, 2f); val b = Offset(15f, -17f)
    drawLine(c.edge, a, b, 11f, StrokeCap.Round); drawLine(c.cloud, a, b, 5f, StrokeCap.Round)
    dot(17f, -20f, 11.4f, c.edge); dot(8f, -23f, 5.6f, c.edge); dot(17f, -20f, 8.2f, c.cloud); dot(8.6f, -22.6f, 2.8f, c.cloud)
}
private fun DrawScope.wheel(w: FloatArray, t: Float, c: Inks) = withTransform({ translate(w[0], w[1]); rotate(t * 4 * DEG % 360, Offset.Zero) }) {
    val r = w[2]; dot(0f, 0f, r, c.red); drawCircle(c.ink, r, Offset.Zero, style = Stroke(5f))
    for (k in 0 until 3) { val q = (k * PI / 3).toFloat(); drawLine(c.ink, Offset(-cos(q) * r, -sin(q) * r), Offset(cos(q) * r, sin(q) * r), 3f) }
    dot(0f, 0f, 4f, c.gold)
}

private fun DrawScope.pilot(rail: Boolean, t: Float, c: Inks, talk: Boolean) {
    // Quello che scorre: scie d'aria per l'aereo, traversine per il treno.
    if (rail) {
        drawLine(c.line, Offset(4f, 188f), Offset(236f, 188f), 4f, StrokeCap.Round)
        for (i in 0 until 9) { val a = 236 - (t * 52 + i * 26) % 234; drawLine(c.line, Offset(a, 193f), Offset(a - 9, 193f), 5f, StrokeCap.Round) }
    } else for (w in wind) { val a = (t * w[1] + w[0] * 5) % 300; drawLine(c.line, Offset(250 - a, w[0]), Offset(250 - a + w[2], w[0]), w[3], StrokeCap.Round, alpha = minOf(1f, a / 40, (300 - a) / 40).coerceAtLeast(0f)) }
    withTransform({
        translate(0f, if (rail) -abs(sin(t * 7)) * 1.2f else sin(t * 2.1f) * 5)
        if (!rail) rotate(sin(t * 2.1f + 1) * .03f * DEG, Offset(120f, 110f))
    }) {
        if (rail) for (i in 0 until 3) { val k = (t * .45f + i / 3f) % 1; val at = Offset(181 - k * 46, 46 - k * 34); drawCircle(c.smoke, 6 + k * 13, at, (1 - k) * .95f); drawCircle(c.edge, 6 + k * 13, at, (1 - k) * .95f, Stroke(2.6f)) }
        for (b in if (rail) train else plane) when (b.part) {
            Part.TESTA -> withTransform({ translate(if (rail) 63f else 118f, if (rail) 92f else 74f); if (rail) scale(.86f, .86f, Offset.Zero); translate(0f, sin(t * 2.1f + .6f) * 1.2f) }) { wave(t, c, rail); head(t, c, talk, rail) }
            Part.RUOTE -> { drawRect(c.ink, Offset(18f, 150f), Size(200f, 8f)); for (w in wheels) wheel(w, t, c) }
            Part.ELICA -> withTransform({ scale(1f, cos(t * 23), Offset(212f, 124f)) }) { piece(b.path, b.fill?.invoke(c), null, 0f, .9f) }
            Part.FERMO -> piece(b.path, b.fill?.invoke(c), b.edge?.invoke(c), b.width)
        }
    }
}

/** Falso se nelle impostazioni di Android le animazioni sono spente. */
internal fun moving() = ValueAnimator.areAnimatorsEnabled()

/** Il personaggio. L'orologio si legge solo mentre si disegna, trenta volte al secondo: il resto della pagina non si ridisegna. */
@Composable
internal fun PilotArt(who: Pilot.Who, modifier: Modifier, talk: Boolean = false) {
    val f = LocalFlat.current; val c = if (f?.dots != true) lively else if (f.dark) night else plain
    val t = remember { mutableFloatStateOf(.6f) }; val speaking by rememberUpdatedState(talk)
    LaunchedEffect(Unit) {
        if (!moving()) return@LaunchedEffect
        var first = 0L; var last = 0L
        while (true) withFrameNanos { if (first == 0L) first = it; if (it - last > 30_000_000) { last = it; t.floatValue = .6f + (it - first) / 1e9f } }
    }
    Canvas(modifier.clearAndSetSemantics { }) {
        val k = minOf(size.width / 240f, size.height / 200f)
        withTransform({ translate((size.width - 240 * k) / 2, (size.height - 200 * k) / 2); scale(k, k, Offset.Zero) }) { pilot(who == Pilot.Who.SBUFFO, t.floatValue, c, speaking) }
    }
}

/** Un fumetto: la punta a sinistra indica chi parla. */
private object Balloon : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val tip = 10.dp.toPx(); val y = size.height * .62f; val h = 9.dp.toPx()
        val body = Path().apply { addRoundRect(RoundRect(Rect(tip, 0f, size.width, size.height), CornerRadius(minOf(20.dp.toPx(), size.height / 2)))) }
        val tail = Path().apply { moveTo(tip + 2, y - h); lineTo(0f, y + h * .5f); lineTo(tip + 2, y + h); close() }
        Outline.Generic(Path.combine(PathOperation.Union, body, tail))
    }
}

/** Il pilota e quello che dice, una lettera dopo l'altra. Lo spazio è già quello del testo intero, così niente si sposta. [inside]: dentro una scheda. */
@Composable
internal fun PilotSays(who: Pilot.Who, text: String, size: Dp = 118.dp, inside: Boolean = false, style: TextStyle = MaterialTheme.typography.bodyLarge) {
    var n by remember(text) { mutableIntStateOf(if (moving()) 0 else text.length) }
    LaunchedEffect(text) { while (n < text.length) { delay(18); n++ } }
    val flat = LocalFlat.current; val fill = if (flat == null) Color.White.copy(alpha = if (inside) .8f else .9f) else if (inside) flat.pill else flat.card
    Row(verticalAlignment = Alignment.CenterVertically) {
        PilotArt(who, Modifier.size(size, size * .84f), n < text.length)
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f).background(fill, Balloon).clickable(remember { MutableInteractionSource() }, null) { n = text.length }
            .clearAndSetSemantics { contentDescription = "${who.label}: $text"; liveRegion = LiveRegionMode.Polite }.padding(start = 24.dp, top = 12.dp, end = 14.dp, bottom = 12.dp)) {
            Text(who.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.SemiBold)
            M3Text(buildAnnotatedString { append(text.take(n)); withStyle(SpanStyle(color = Color.Transparent)) { append(text.drop(n)) } }, style = style)
        }
    }
}
