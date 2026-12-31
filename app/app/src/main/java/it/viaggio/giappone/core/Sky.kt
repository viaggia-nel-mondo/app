package it.viaggio.giappone.core

import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.*
import org.json.JSONObject

/** Un aereo come lo sentono le antenne adesso. Quota in metri, velocità in km/h, [age] in secondi. */
data class Plane(val callsign: String, val pos: LatLon, val altitude: Int, val speed: Int, val track: Double?, val climb: Int, val ground: Boolean, val age: Double, val model: String)

/** Dal numero scritto sul biglietto all'aereo nel cielo. */
object Sky {
    /** Il nominativo radio comincia con la sigla di tre lettere della compagnia; qualcuna ne usa più di una. */
    private val airlines = ("AZ=ITY LH=DLH,CLH LX=SWR OS=AUA SN=BEL EN=DLA EW=EWG 4Y=OCN DE=CFG X3=TUI AF=AFR KL=KLM BA=BAW,CFE,SHT IB=IBE,IBS VY=VLG UX=AEA U2=EZY,EJU,EZS FR=RYR,RUK,MAY " +
        "W6=WZZ,WMT,WUK W4=WMT,WZZ TP=TAP SK=SAS AY=FIN LO=LOT OK=CSA A3=AEE RO=ROT JU=ASL OU=CTN BT=BTI FI=ICE DY=NOZ,NAX D8=NSZ WF=WIF EI=EIN VS=VIR LS=EXS BY=TOM TO=TVF HV=TRA TB=JAF XQ=SXS PC=PGT NO=NOS XK=CCM V7=VOE KM=KMM LG=LGL FB=LZB " +
        "TK=THY EK=UAE QR=QTR EY=ETD FZ=FDB G9=ABY GF=GFA WY=OMA KU=KAC RJ=RJA ME=MEA SV=SVA MS=MSR ET=ETH LY=ELY AT=RAM TU=TAR SA=SAA KQ=KQA J2=AHY HY=UZB KC=KZR " +
        "NH=ANA JL=JAL MM=APJ GK=JJP BC=SKY 7G=SFJ HD=ADO 6J=SNJ NU=JTA ZG=TZP IJ=SJO KE=KAL OZ=AAR 7C=JJA LJ=JNA TW=TWB BX=ABL RS=ASV CX=CPA UO=HKE HX=CRK CI=CAL BR=EVA JX=SJX " +
        "CA=CCA MU=CES CZ=CSN HU=CHH FM=CSH HO=DKH MF=CXA ZH=CSZ 3U=CSC 9C=CQH SQ=SIA TR=TGW 3K=JSA TG=THA FD=AIQ VN=HVN VJ=VJC MH=MAS AK=AXM D7=XAX GA=GIA JT=LNI QZ=AWQ PR=PAL 5J=CEB AI=AIC 6E=IGO IX=AXB UL=ALK BG=BBC PK=PIA " +
        "QF=QFA,QLK JQ=JST VA=VOZ NZ=ANZ FJ=FJI AA=AAL DL=DAL UA=UAL AC=ACA WS=WJA B6=JBU AS=ASA HA=HAL WN=SWA F9=FFT NK=NKS LA=LAN,TAM,LPE AV=AVA CM=CMP AM=AMX G3=GLO AD=AZU AR=ARG")
        .split(' ').associate { it.substringBefore('=') to it.substringAfter('=').split(',') }
    private val shape = Regex("([A-Z]{2}|[A-Z]\\d|\\d[A-Z])\\s*0*(\\d{1,4})")

    /** "AB 0123" scritto sempre allo stesso modo; vuoto se non sembra un volo. */
    fun number(s: String): String = shape.matchEntire(s.trim().uppercase())?.let { it.groupValues[1] + it.groupValues[2] }.orEmpty()
    fun prefixes(number: String): List<String> = airlines[number.take(2)].orEmpty()
    fun callsigns(number: String): List<String> = shape.matchEntire(number)?.let { m -> prefixes(number).map { it + m.groupValues[2] } }.orEmpty()

    /** La risposta comune ad adsb.lol e adsb.fi. Chi non dà una posizione si salta. */
    fun planes(json: String): List<Plane> {
        val l = JSONObject(json).let { it.optJSONArray("ac") ?: it.optJSONArray("aircraft") } ?: return emptyList()
        return (0 until l.length()).mapNotNull { i ->
            val o = l.optJSONObject(i) ?: return@mapNotNull null; val at = if (o.has("lat") && o.has("lon")) o else o.optJSONObject("lastPosition") ?: return@mapNotNull null
            val lat = at.optDouble("lat"); val lon = at.optDouble("lon"); if (lat.isNaN() || lon.isNaN() || abs(lat) > 90 || abs(lon) > 180) return@mapNotNull null
            val ground = o.opt("alt_baro") == "ground"; val feet = (o.opt("alt_baro") as? Number ?: o.opt("alt_geom") as? Number)?.toDouble() ?: 0.0
            Plane(o.optString("flight").trim(), LatLon(lat, lon), if (ground) 0 else (feet * .3048).roundToInt().coerceAtLeast(0), (o.optDouble("gs", 0.0) * 1.852).roundToInt(), o.optDouble("track").takeIf { !it.isNaN() },
                (o.optDouble("baro_rate", 0.0) * .3048).roundToInt(), ground, at.optDouble("seen_pos", 0.0), o.optString("desc").ifBlank { o.optString("t") }.take(40))
        }
    }

    /** La via più corta sul globo, in [n] tratti. Le longitudini restano continue anche oltre il Pacifico. */
    fun path(a: LatLon, b: LatLon, n: Int = 72): List<LatLon> {
        fun v(p: LatLon): DoubleArray { val f = Math.toRadians(p.lat); val l = Math.toRadians(p.lon); return doubleArrayOf(cos(f) * cos(l), cos(f) * sin(l), sin(f)) }
        val x = v(a); val y = v(b); val w = acos((x[0] * y[0] + x[1] * y[1] + x[2] * y[2]).coerceIn(-1.0, 1.0)); if (w < 1e-6 || PI - w < 1e-6) return listOf(a, b)
        var lon = a.lon
        return (0..n).map { i ->
            val t = i / n.toDouble(); val p = sin((1 - t) * w) / sin(w); val q = sin(t * w) / sin(w); val c = DoubleArray(3) { p * x[it] + q * y[it] }
            lon = beside(Math.toDegrees(atan2(c[1], c[0])), lon); LatLon(Math.toDegrees(asin(c[2].coerceIn(-1.0, 1.0))), lon)
        }
    }
    /** La stessa longitudine, ma nel giro di mondo più vicino a [near]. */
    fun beside(lon: Double, near: Double): Double { var l = lon; while (l - near > 180) l -= 360; while (near - l > 180) l += 360; return l }

    /** Vero se un aereo in [p] può stare volando da [a] a [b]: le rotte vere deviano, ma non troppo. */
    fun fits(p: LatLon, a: LatLon, b: LatLon) = Geo.km(a, p) + Geo.km(p, b) <= Geo.km(a, b) * 1.25 + 160

    /** Quando parte e quando arriva davvero, dai fusi dei due aeroporti. Senza ora di arrivo si stima dalla distanza. */
    fun times(t: Ticket): Pair<Instant, Instant>? {
        val a = t.start ?: return null; val b = t.end ?: return null; val d = t.date ?: return null; val h = t.time ?: return null; val dep = d.atTime(h).atZone(a.zone).toInstant()
        val arr = t.arrTime?.let { x -> (t.arrDate ?: Ticket.arrival(a, b, d, h, x)).atTime(x).atZone(b.zone).toInstant() }?.takeIf { it > dep } ?: dep.plusSeconds((Geo.km(a.pos, b.pos) / 820 * 3600).toLong() + 40 * 60)
        return dep to arr
    }

    /** Partenza e arrivo di questo volo più vicini ad adesso: per un biglietto lontano vale lo stesso volo di oggi. */
    fun near(dep: Instant, arr: Instant, now: Instant): Pair<Instant, Instant> {
        val long = Duration.between(dep, arr); val days = Math.floorDiv(Duration.between(dep, now).toMinutes() + 90, 24 * 60L)
        val d = dep.plus(days, ChronoUnit.DAYS); return d to d.plus(long)
    }
    /** Da 0 a 1, quanta strada dovrebbe aver fatto secondo l'orario. */
    fun part(dep: Instant, arr: Instant, now: Instant): Double {
        val all = Duration.between(dep, arr).toMinutes() - 25.0; return if (all <= 0) .5 else ((Duration.between(dep, now).toMinutes() - 15) / all).coerceIn(0.0, 1.0)
    }
    fun along(line: List<LatLon>, part: Double) = line[(part * line.lastIndex).roundToInt().coerceIn(0, line.lastIndex)]

    /** Arrivo stimato da distanza e velocità di adesso. Nulla in salita, a terra o se i dati non bastano. */
    fun arrival(p: Plane, to: LatLon, now: Instant): Instant? {
        if (p.ground || p.speed < 350 || p.altitude < 2500 || p.age > 600 || p.climb > 250) return null
        return now.plusSeconds((Geo.km(p.pos, to) * 1.03 / p.speed * 3600).toLong() + 10 * 60)
    }
    /** Dove sarà arrivato dopo [seconds]: tra una lettura e l'altra l'aereo sulla mappa continua a muoversi. */
    fun move(p: Plane, seconds: Double): LatLon {
        val t = p.track ?: return p.pos; if (p.ground) return p.pos
        val d = p.speed / 3600.0 * seconds.coerceIn(0.0, 120.0) / 6371; val f = Math.toRadians(p.pos.lat); val a = Math.toRadians(t)
        val lat = asin(sin(f) * cos(d) + cos(f) * sin(d) * cos(a)); val lon = Math.toRadians(p.pos.lon) + atan2(sin(a) * sin(d) * cos(f), cos(d) - sin(f) * sin(lat))
        return LatLon(Math.toDegrees(lat), Math.toDegrees(lon))
    }
    fun bearing(a: LatLon, b: LatLon): Double { val f = Math.toRadians(a.lat); val g = Math.toRadians(b.lat); val l = Math.toRadians(b.lon - a.lon); return (Math.toDegrees(atan2(sin(l) * cos(g), cos(f) * sin(g) - sin(f) * cos(g) * cos(l))) + 360) % 360 }
    /**
     * La tratta che sta volando adesso. Una rotta con soste, "IST-ALG-MXP-IST", dice tutte le tappe ma non quale: la decidono posizione e direzione.
     * Nulla se l'aereo non è su nessuna: meglio non dire una destinazione che dirla sbagliata.
     */
    fun leg(route: String, p: Plane): Pair<Airport, Airport>? {
        val all = route.split('-').zipWithNext().mapNotNull { (a, b) -> val x = Airport.of(a); val y = Airport.of(b); if (x != null && y != null && x != y) x to y else null }.filter { (a, b) -> fits(p.pos, a.pos, b.pos) }
        if (all.size < 2 && route.count { it == '-' } < 2) return all.firstOrNull()
        return all.map { l ->
            val (a, b) = l; val far = Geo.km(p.pos, b.pos); val off = p.track?.let { t -> val d = abs(bearing(p.pos, b.pos) - t) % 360; minOf(d, 360 - d) } ?: 45.0
            val turn = if (far < 60) minOf(off, 40.0) else off
            Triple(l, turn, turn / 60 + (Geo.km(a.pos, p.pos) + far - Geo.km(a.pos, b.pos)) / 200)
        }.filter { it.second < 80 }.minByOrNull { it.third }?.first
    }

    /** "GVA-MUC" oppure una rotta con soste: vero se la nostra tratta è una di quelle. */
    fun serves(route: String, from: String, to: String) = route.split('-').zipWithNext().any { it.first == from && it.second == to }
}
