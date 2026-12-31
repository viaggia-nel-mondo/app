package it.viaggio.giappone.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.viaggio.giappone.AppViewModel
import it.viaggio.giappone.R
import it.viaggio.giappone.core.*
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** I loghi stanno dentro l'app: si vedono anche senza rete. [dark]: disegno chiaro, da mettere su fondo scuro. */
class Logo(val code: String, val name: String, val dark: Boolean, val file: String, val licence: String, val author: String)
object Logos {
    private var list: Map<String, Logo>? = null
    private val images = ConcurrentHashMap<String, ImageBitmap>()
    @Synchronized fun all(ctx: Context): Map<String, Logo> = list ?: ctx.assets.open("loghi.txt").bufferedReader().useLines { l -> l.map { it.split('|') }.filter { it.size >= 6 }.associate { it[0] to Logo(it[0], it[1], it[2] == "1", it[3], it[4], it[5]) } }.also { list = it }
    fun ready(key: String) = images[key]
    fun load(ctx: Context, code: String, key: String, dark: Boolean, tint: Boolean): ImageBitmap? = images[key] ?: try {
        val b = ctx.assets.open("loghi/$code.png").use { BitmapFactory.decodeStream(it) } ?: return null
        val w = b.width; val h = b.height; val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        Bitmap.createBitmap(LogoInk.make(px, w, h, dark, tint), w, h, Bitmap.Config.ARGB_8888).asImageBitmap().also { images[key] = it }
    } catch (_: java.io.IOException) { null }
}

/** Il logo della compagnia dal numero del volo, senza riquadro; senza logo, la sigla. [tint]: su una scheda colorata. */
@Composable
fun AirlineLogo(number: String, height: Dp = 24.dp, tint: Boolean = false) {
    val ctx = LocalContext.current; val code = Sky.number(number).take(2); val ink = LocalContentColor.current; val dark = ink.luminance() > .5f
    val key = "$code$dark$tint"; val logo = remember(code) { Logos.all(ctx)[code] }
    val image by produceState(Logos.ready(key), key) { value = Logos.ready(key) ?: if (logo != null) withContext(Dispatchers.Default) { Logos.load(ctx, code, key, dark, tint) } else null }
    val b = image
    if (b != null) Image(b, logo?.name, Modifier.height(height).widthIn(max = height * 3.4f).clip(RoundedCornerShape(4.dp)), contentScale = ContentScale.Fit)
    else Box(Modifier.heightIn(min = height), Alignment.Center) { if (logo == null) Text(code.ifEmpty { "✈" }, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
}
/** Le tratte di un viaggio in una scheda sola, con gli scali in mezzo: come un biglietto con la parte che si strappa. */
@Composable
fun TripCard(vm: AppViewModel, legs: List<Ticket>, others: (Ticket) -> List<Ticket>, now: Instant, back: Color) {
    val f = LocalFlat.current; val shape = RoundedCornerShape(24.dp); val fill = f?.card ?: Color.White.copy(alpha = .86f)
    Column(Modifier.fillMaxWidth().clip(shape).background(fill).then(if (f != null && f.width > 0.dp) Modifier.border(f.width, f.edge, shape) else if (f?.dots == true) Modifier.drawBehind { drawRoundRect(f.frame, cornerRadius = CornerRadius(24.dp.toPx()), style = Stroke(2.dp.toPx())) } else Modifier)) {
        Row(Modifier.padding(start = 18.dp, end = 16.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${legs[0].fromText} → ${legs.last().toText}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(legs[0].way.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val dash = MaterialTheme.colorScheme.outline.copy(alpha = .5f)
        Canvas(Modifier.fillMaxWidth().height(16.dp)) {
            val r = size.height / 2
            // Nei temi minimal la cornice segue anche i due intagli.
            for (x in listOf(0f, size.width)) { drawCircle(back, r, Offset(x, r)); if (f?.dots == true) drawCircle(f.frame, r - .5.dp.toPx(), Offset(x, r), style = Stroke(1.dp.toPx())) }
            drawLine(dash, Offset(r * 2, r), Offset(size.width - r * 2, r), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
        }
        legs.forEachIndexed { i, t ->
            if (i > 0) Layover(legs[i - 1], t)
            Leg(vm, t, t.date != null && t.date != legs[0].date, others(t), now)
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun Leg(vm: AppViewModel, t: Ticket, day: Boolean, others: List<Ticket>, now: Instant) {
    val soft = MaterialTheme.colorScheme.onSurfaceVariant; val times = remember(t) { Sky.times(t) }; val live = remember(t) { t.live() }; val check = remember(t, vm.tickets) { CheckIn.plan(t, vm.tickets) }
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Apri il biglietto") { vm.shownTicket = t.id }.padding(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AirlineLogo(t.number)
            Text(t.number.ifBlank { "Volo" } + if (day) " · ${t.date!!.format(dayFormat)}" else "", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Lo stato viene solo dagli orari del biglietto: ritardi e gate l'app non li conosce e non li finge.
            when {
                live != null && times != null && now >= times.first.minusSeconds(3 * 3600) && now <= times.second.plusSeconds(3 * 3600) -> Tag("● SEGUI", true) { vm.live = live }
                times != null && now > times.second -> Tag("CONCLUSO", false)
                t.barcode.isBlank() && check?.state(now) == CheckIn.State.APERTO -> Tag("CHECK-IN", true)
                t.date != null -> Tag("PROGRAMMATO", false)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Side(t.time, "", t.fromCode, t.start?.cc, t.fromText, Alignment.Start)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(painterResource(R.drawable.ic_takeoff), null, Modifier.size(22.dp), tint = soft)
                times?.let { (a, b) -> Wait(a, b, now, t) }
            }
            val later = t.date?.let { d -> t.arrDate?.let { ChronoUnit.DAYS.between(d, it) } } ?: 0
            Side(t.arrTime, if (later > 0) "+$later" else if (later < 0) "$later" else "", t.toCode, t.end?.cc, t.toText, Alignment.End)
        }
        val seat = listOfNotNull(t.seat.takeIf { it.isNotBlank() }?.let { "Posto $it" }, t.code.takeIf { it.isNotBlank() }?.let { "codice $it" }).joinToString(" · ")
        if (seat.isNotEmpty()) Text(seat, style = MaterialTheme.typography.bodySmall, color = soft)
        // Le carte d'imbarco degli altri sullo stesso volo.
        others.forEach { o -> GlassAction({ vm.shownTicket = o.id }, { Text("Biglietto di " + o.holder.ifBlank { if (o.seat.isBlank()) "un altro passeggero" else "posto ${o.seat}" }) }) }
    }
}

@Composable
private fun RowScope.Side(time: LocalTime?, extra: String, code: String, cc: String?, city: String, side: Alignment.Horizontal) = Column(Modifier.weight(1f), horizontalAlignment = side) {
    Row { Text(time?.toString() ?: "--:--", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1); if (extra.isNotEmpty()) Text(extra, Modifier.padding(start = 2.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary) }
    val flag = cc?.let { Land.flag(it) }.orEmpty()
    // Le bandiere restano a colori: aiutano a riconoscere subito il paese.
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (side == Alignment.Start && flag.isNotEmpty()) androidx.compose.material3.Text(flag, fontSize = 15.sp)
        Text(code, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (side == Alignment.End && flag.isNotEmpty()) androidx.compose.material3.Text(flag, fontSize = 15.sp)
    }
    Text(city, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Quanto manca alla partenza; dopo, quanto dura il volo. */
@Composable
private fun Wait(dep: Instant, arr: Instant, now: Instant, t: Ticket) {
    val left = Duration.between(now, dep).toMinutes(); val days = ChronoUnit.DAYS.between(now.atZone(t.start!!.zone).toLocalDate(), t.date!!)
    val (n, u) = if (left < 0) return Text(durationText(minutesBetween(dep, arr)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else if (left < 60) "$left" to "min" else if (left < 36 * 60) "${left / 60}" to "h" else "$days" to "gg"
    Row { Text(n, Modifier.alignByBaseline(), style = MaterialTheme.typography.headlineSmall); Text(u, Modifier.alignByBaseline().padding(start = 1.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
private fun Tag(text: String, on: Boolean, click: (() -> Unit)? = null) {
    val c = MaterialTheme.colorScheme
    Text(text, Modifier.clip(RoundedCornerShape(10.dp)).background(if (on) c.secondary else c.onSurface.copy(alpha = .09f)).then(if (click != null) Modifier.clickable(onClickLabel = "Segui in diretta", onClick = click) else Modifier).padding(horizontal = 10.dp, vertical = if (on) 8.dp else 5.dp), color = if (on) c.onSecondary else c.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
}

/** Il tempo tra un volo e l'altro. Sotto l'ora e mezza si segnala: è poco se bisogna cambiare terminal o rifare i controlli. */
@Composable
private fun Layover(a: Ticket, b: Ticket) {
    val x = Sky.times(a)?.takeIf { a.arrTime != null }?.second; val y = Sky.times(b)?.first; val m = if (x != null && y != null) minutesBetween(x, y) else return
    if (m < 0) return
    val tight = m < 90; val move = a.toCode != b.fromCode; val c = if (tight || move) (if (LocalFlat.current?.dark == true) Color(0xFFFFB347) else Color(0xFF9A5200)) else MaterialTheme.colorScheme.tertiary
    Row(Modifier.padding(horizontal = 18.dp, vertical = 4.dp).fillMaxWidth().clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .07f)).padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(durationText(m), color = c, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        Text(if (move) "per andare da ${a.toCode} a ${b.fromCode}" else "a ${a.toCode}" + if (tight) ", poco margine" else "", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun Color.hex() = "#%06X".format(toArgb() and 0xFFFFFF)
/** Le rotte dei biglietti sulla mappa del mondo. */
@Composable
fun FlightMap(modifier: Modifier, trips: List<List<Ticket>>, top: Dp = 0.dp, bottom: Dp = 0.dp) {
    val accent = MaterialTheme.colorScheme.secondary.hex(); val ids = trips.flatten().map { it.id }
    val pins = remember(ids, accent) { trips.flatten().flatMap { listOfNotNull(it.start, it.end) }.distinctBy { it.code }.map { Pin(it.code, it.pos, accent, label = it.code) } }
    val tracks = remember(ids) { trips.flatten().mapNotNull { t -> val a = t.start; val b = t.end; if (a == null || b == null) null else Track(Sky.path(a.pos, b.pos), false) } }
    MapPanel(modifier, null, pins, tracks, fitKey = ids, fitAll = true, top = top, bottom = bottom, line = accent)
}