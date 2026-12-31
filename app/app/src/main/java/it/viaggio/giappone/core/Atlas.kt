package it.viaggio.giappone.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/** Una regione di un paese. [rings]: i contorni, come coppie x,y in cinquecentesimi di grado. */
class Region(val id: String, val name: String, val cc: String, val rings: Array<IntArray>) {
    val box: IntArray = intArrayOf(Int.MAX_VALUE, Int.MAX_VALUE, Int.MIN_VALUE, Int.MIN_VALUE).also { b -> rings.forEach { r -> grow(b, r) } }
    fun contains(x: Double, y: Double): Boolean {
        if (x < box[0] || y < box[1] || x > box[2] || y > box[3]) return false
        // Pari o dispari: i buchi e le isole si contano da soli.
        var inside = false
        for (r in rings) { var j = r.size - 2; for (i in r.indices step 2) { val yi = r[i + 1]; val yj = r[j + 1]; if ((yi > y) != (yj > y) && x < (r[j] - r[i]).toDouble() * (y - yi) / (yj - yi) + r[i]) inside = !inside; j = i } }
        return inside
    }
    /** Distanza dal contorno, in gradi di latitudine. */
    fun distance(x: Double, y: Double, squeeze: Double): Double {
        var best = Double.MAX_VALUE
        for (r in rings) for (i in 0 until r.size - 2 step 2) {
            val bx = (r[i + 2] - r[i]) * squeeze; val by = (r[i + 3] - r[i + 1]).toDouble(); val px = (x - r[i]) * squeeze; val py = y - r[i + 1]
            val l = bx * bx + by * by; val t = if (l == 0.0) 0.0 else ((px * bx + py * by) / l).coerceIn(0.0, 1.0)
            best = minOf(best, hypot(px - t * bx, py - t * by))
        }
        return best / Atlas.SCALE
    }
    companion object { internal fun grow(b: IntArray, r: IntArray) { for (i in r.indices step 2) { b[0] = minOf(b[0], r[i]); b[1] = minOf(b[1], r[i + 1]); b[2] = maxOf(b[2], r[i]); b[3] = maxOf(b[3], r[i + 1]) } } }
}

/**
 * Le regioni del mondo, dentro l'app: funzionano senza internet. Confini di Natural Earth (pubblico dominio),
 * semplificati da tools\confini\Prepara.java: vicino a un confine l'errore può arrivare a un paio di chilometri.
 */
object Atlas {
    const val SCALE = 500.0
    /** Chi sta su un molo o su un'isoletta non disegnata è comunque nella regione accanto. */
    private const val SHORE_KM = 12.0
    val all: List<Region> by lazy { Atlas::class.java.getResourceAsStream("/regioni.bin")!!.use { read(it.readBytes()) } }
    private val byCountry by lazy { all.groupBy { it.cc } }
    private val byId by lazy { all.associateBy { it.id } }
    fun of(cc: String): List<Region> = byCountry[cc].orEmpty()
    fun find(id: String): Region? = byId[id]
    /** Di un posto visitato: è per forza a terra, quindi anche un'isola non disegnata va con la costa più vicina. */
    fun land(p: LatLon): Region? = at(p) ?: at(p, 80.0)

    fun at(p: LatLon, shore: Double = SHORE_KM): Region? {
        val x = p.lon * SCALE; val y = p.lat * SCALE
        // Il Vaticano sta dentro il Lazio: tra due regioni che lo contengono vale la più piccola.
        all.filter { it.contains(x, y) }.minByOrNull { (it.box[2] - it.box[0]).toDouble() * (it.box[3] - it.box[1]) }?.let { return it }
        val squeeze = cos(Math.toRadians(p.lat)).coerceAtLeast(.05); val deg = shore / 111.2; val dy = deg * SCALE; val dx = dy / squeeze
        return all.filter { x > it.box[0] - dx && x < it.box[2] + dx && y > it.box[1] - dy && y < it.box[3] + dy }.map { it to it.distance(x, y, squeeze) }.filter { it.second <= deg }.minByOrNull { it.second }?.first
    }

    internal fun read(b: ByteArray): List<Region> {
        var at = 4; require(String(b, 0, 4) == "REG1")
        fun int(): Int { var v = 0; var s = 0; while (true) { val x = b[at++].toInt(); v = v or ((x and 127) shl s); if (x >= 0) return v; s += 7 } }
        fun signed(): Int { val v = int(); return (v ushr 1) xor -(v and 1) }
        fun text(): String { val n = int(); return String(b, at, n, Charsets.UTF_8).also { at += n } }
        val arcs = Array(int()) { val n = int(); var x = 0; var y = 0; val a = IntArray(n * 2); for (i in 0 until n) { x += signed(); y += signed(); a[i * 2] = x; a[i * 2 + 1] = y }; a }
        return List(int()) {
            val id = text(); val name = text(); val cc = String(b, at, 2); at += 2
            Region(id, name, cc, Array(int()) {
                val refs = IntArray(int()) { signed() }; val out = IntArray(refs.sumOf { arcs[if (it < 0) it.inv() else it].size }); var n = 0
                for (r in refs) if (r >= 0) { val a = arcs[r]; a.copyInto(out, n); n += a.size } else { val a = arcs[r.inv()]; var i = a.size - 2; while (i >= 0) { out[n++] = a[i]; out[n++] = a[i + 1]; i -= 2 } }
                out
            })
        }
    }

    /** Un paese da disegnare: i contorni già spostati per non spezzarsi a metà del Pacifico, e il riquadro da inquadrare. */
    class Shape(val regions: List<Region>, val view: IntArray) {
        fun off(r: Region) = r.box[2] < view[0] || r.box[0] > view[2] || r.box[3] < view[1] || r.box[1] > view[3]
    }
    fun shape(cc: String): Shape? {
        val turn = (360 * SCALE).toInt()
        fun move(r: IntArray): IntArray { val d = if (cc in setOf("RU", "FJ", "NZ", "KI", "TV") && r[0] < 0) turn else if (cc == "US" && r[0] > 0) -turn else return r; return IntArray(r.size) { if (it % 2 == 0) r[it] + d else r[it] } }
        val l = of(cc).map { r -> Region(r.id, r.name, r.cc, Array(r.rings.size) { move(r.rings[it]) }) }; if (l.isEmpty()) return null
        // Le isole lontane (Hawaii, Canarie, dipartimenti d'oltremare) rimpicciolirebbero tutto: si inquadra il gruppo con più regioni.
        class Bit(val region: Int, val box: IntArray)
        val bits = l.flatMapIndexed { i, r -> r.rings.map { q -> Bit(i, intArrayOf(Int.MAX_VALUE, Int.MAX_VALUE, Int.MIN_VALUE, Int.MIN_VALUE).also { Region.grow(it, q) }) } }
        // Gli scogli non decidono l'inquadratura.
        fun size(b: IntArray) = (b[2] - b[0]).toDouble() * (b[3] - b[1])
        val large = bits.maxOf { size(it.box) }
        val left = bits.filter { size(it.box) >= large / 2000 }.toMutableList(); var best: List<Bit> = emptyList(); val gap = 1.5 * SCALE
        while (left.isNotEmpty()) {
            val group = mutableListOf(left.removeAt(left.lastIndex)); var i = 0
            while (i < group.size) { val g = group[i++].box; val (near, far) = left.partition { o -> o.box[0] - g[2] < gap && g[0] - o.box[2] < gap && o.box[1] - g[3] < gap && g[1] - o.box[3] < gap }; group += near; left.clear(); left += far }
            fun weight(b: List<Bit>) = b.map { it.region }.distinct().size * 1e12 + b.sumOf { size(it.box) }
            if (weight(group) > weight(best)) best = group
        }
        val v = best[0].box.copyOf(); best.forEach { b -> v[0] = minOf(v[0], b.box[0]); v[1] = minOf(v[1], b.box[1]); v[2] = maxOf(v[2], b.box[2]); v[3] = maxOf(v[3], b.box[3]) }
        return Shape(l, v)
    }

    private val words = mapOf("JP" to ("prefettura" to "prefetture"), "CH" to ("cantone" to "cantoni"), "HR" to ("contea" to "contee"), "NO" to ("contea" to "contee"), "SE" to ("contea" to "contee")) +
        listOf("US", "IN", "BR", "MX", "AU", "MY", "NG", "VE", "DE", "AT").associateWith { "stato" to "stati" } + listOf("CA", "CN", "NL", "BE", "TH", "TR", "VN", "ID", "KR", "AR", "ZA", "KH", "LA", "NP", "CU", "EC", "PA", "CR", "DO", "FI").associateWith { "provincia" to "province" }
    /** "1 prefettura", "4 prefetture": ogni paese chiama le sue a modo suo. */
    fun word(cc: String, n: Int): String = (words[cc] ?: ("regione" to "regioni")).let { if (n == 1) it.first else it.second }
}
