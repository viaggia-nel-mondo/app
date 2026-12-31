package it.viaggio.giappone.core

import kotlin.math.cos
import kotlin.math.hypot

/** Un'uscita di stazione com'è nelle mappe libere. [road]: la via su cui si sbuca, utile dove le uscite non hanno un numero. */
data class Gate(val pos: LatLon, val ref: String = "", val name: String = "", val latin: String = "", val lift: Boolean = false, val road: String = "")

/** Da quale uscita conviene passare. */
object Gates {
    /** [sure]: il percorso ci passa proprio. Altrimenti è quella più comoda per dove si va. */
    class Choice(val gate: Gate, val text: String, val sure: Boolean, val out: Boolean)
    /** Un punto del tragitto in cui si entra in una stazione o se ne esce: [leg] è il pezzo a piedi, [goal] dove si va o da dove si viene. */
    class Door(val leg: Int, val station: Stop, val out: Boolean, val goal: LatLon, val path: List<LatLon>, val inside: Boolean)

    private fun rail(l: Leg?) = l != null && (l.mode == "SUBWAY" || l.mode == "SUBURBAN" || l.mode.endsWith("_RAIL"))
    /** Dove, lungo un tragitto, serve sapere l'uscita. Un cambio dentro la stessa stazione non ne ha bisogno. */
    fun doors(t: Itinerary): List<Door> = t.legs.indices.filter { t.legs[it].isWalk && t.legs[it].minutes > 0 }.flatMap { i ->
        val l = t.legs[i]; val a = t.legs.getOrNull(i - 1)?.takeIf { !it.isWalk }; val b = t.legs.getOrNull(i + 1)?.takeIf { !it.isWalk }; val path = l.path()
        when {
            rail(a) && rail(b) -> if (Geo.km(a!!.to.pos, b!!.from.pos) < .15) emptyList() else listOf(Door(i, a.to, true, b.from.pos, path, true))
            rail(a) -> listOf(Door(i, a!!.to, true, b?.from?.pos ?: l.to.pos, path, false))
            rail(b) -> listOf(Door(i, b!!.from, false, a?.to?.pos ?: l.from.pos, path, false))
            else -> emptyList()
        }
    }

    /** Metri tra un punto e un percorso, e a quanti metri dall'inizio. */
    internal fun along(path: List<LatLon>, p: LatLon): Pair<Double, Double> {
        val kx = 111_320 * cos(Math.toRadians(p.lat)); val ky = 110_540.0
        fun x(q: LatLon) = (q.lon - p.lon) * kx
        fun y(q: LatLon) = (q.lat - p.lat) * ky
        if (path.size == 1) return hypot(x(path[0]), y(path[0])) to 0.0
        var best = Double.MAX_VALUE; var at = 0.0; var gone = 0.0
        for (i in 0 until path.size - 1) {
            val ax = x(path[i]); val ay = y(path[i]); val dx = x(path[i + 1]) - ax; val dy = y(path[i + 1]) - ay; val len = hypot(dx, dy)
            val k = if (len == 0.0) 0.0 else ((-ax * dx - ay * dy) / (len * len)).coerceIn(0.0, 1.0); val d = hypot(ax + k * dx, ay + k * dy)
            if (d < best - 1e-9) { best = d; at = gone + k * len }; gone += len
        }
        return best to at
    }

    /**
     * L'uscita giusta. Dove la stazione è disegnata anche dentro, il percorso a piedi passa esattamente sull'uscita: fuori poi può sfiorarne altre, quindi uscendo conta la prima ed entrando l'ultima.
     * Dove non lo è si sceglie, tra quelle di questa stazione, la più vicina alla meta senza allungare: si cammina al coperto fin lì.
     */
    fun pick(d: Door, all: List<Gate>): Choice? {
        val near = all.filter { Geo.km(it.pos, d.station.pos) < .4 }
        val hits = near.map { it to along(d.path, it.pos) }.filter { it.second.first <= 3 }.let { l -> l.filter { it.second.first <= 1.5 }.ifEmpty { l } }.sortedBy { it.second.second }
        (if (d.out) hits.firstOrNull() else hits.lastOrNull())?.let { (g, _) -> return label(g, d.station.name).takeIf { it.isNotEmpty() }?.let { Choice(g, it, true, d.out) } }
        val direct = Geo.km(d.station.pos, d.goal); if (d.inside || direct < .06) return null
        return near.filter { !it.lift && Geo.km(it.pos, d.station.pos) < .25 && own(it, d.station.name, near) && label(it, d.station.name).isNotEmpty() }
            .map { it to Geo.km(d.station.pos, it.pos) to Geo.km(it.pos, d.goal) }.filter { (a, far) -> a.second + far <= direct + .06 }.minByOrNull { (a, far) -> .9 * a.second + far }
            ?.let { (a, _) -> Choice(a.first, label(a.first, d.station.name), false, d.out) }
    }
    /** Se le uscite lì intorno portano il nome della loro stazione, si guardano solo quelle giuste. */
    private fun own(g: Gate, station: String, near: List<Gate>): Boolean {
        val s = plain(station)
        fun mine(x: Gate) = plain(x.name).let { it.isNotEmpty() && (it in s || s in it) }
        return mine(g) || near.none(::mine)
    }
    private val extra = Regex("\\b(?:fs|m\\d|metro|stazione|station)\\b")
    private fun plain(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").replace(extra, " ").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private val sides = listOf("中央東" to "centrale est", "中央西" to "centrale ovest", "中央南" to "centrale sud", "中央北" to "centrale nord", "新南" to "nuova sud", "新北" to "nuova nord", "東南" to "sud-est", "南東" to "sud-est", "西南" to "sud-ovest", "南西" to "sud-ovest", "東北" to "nord-est", "北東" to "nord-est", "西北" to "nord-ovest", "北西" to "nord-ovest",
        "中央" to "centrale", "正面" to "principale", "東" to "est", "西" to "ovest", "南" to "sud", "北" to "nord").associate { "${it.first}口" to it.second }
    private val numbered = Regex("([A-Za-z]{0,2}-?\\d{1,3}[a-z]?)\\s*(?:番)?\\s*(?:出入口|出入り口|出口|口)")
    private val cjk = Regex("[\\u3040-\\u30ff\\u4e00-\\u9fff]")
    /** Come si legge sui cartelli, da mettere dopo "Uscita" o "Ingresso": "A1", "ovest · 西口", "2 · Rue Custine", "su Via Mazzini". Vuoto se non c'è niente da leggere. */
    fun label(g: Gate, station: String): String {
        val n = java.text.Normalizer.normalize(g.name, java.text.Normalizer.Form.NFKC).substringAfter('駅').trim(); val own = plain(g.name).let { it.isEmpty() || it in plain(station) || plain(station) in it }
        val ref = g.ref.split(';').map { it.trim() }.filter { it.length in 1..6 }.joinToString("/").ifEmpty { numbered.find(n)?.groupValues?.get(1).orEmpty() }
        val sign = if (n.isEmpty()) "" else sides[n]?.let { "$it · $n" } ?: if (cjk.containsMatchIn(n)) latin(g.latin).let { if (it.isEmpty()) n else "$it · $n" } else if (own) "" else n
        val text = when {
            ref.isNotEmpty() -> if (sign.isEmpty() || numbered.containsMatchIn(n) || ref in sign) ref else "$ref · $sign"
            sign.isNotEmpty() -> sign
            g.road.isNotEmpty() -> "su ${g.road}"
            else -> ""
        }
        return if (g.lift && text.isNotEmpty()) "$text, ascensore" else text
    }
    private fun latin(s: String) = s.replace(Regex("(?i)\\b(?:exit|entrance|gate|station)\\b"), "").replace(Regex("\\s+"), " ").trim(' ', '-', ',')

    /** Dà a ogni uscita la via più vicina, se è a pochi passi. */
    fun named(gates: List<Gate>, roads: List<Pair<String, List<LatLon>>>): List<Gate> = if (roads.isEmpty()) gates else gates.map { g ->
        roads.map { (n, l) -> n to along(l, g.pos).first }.filter { it.second <= 35 }.minByOrNull { it.second }?.let { g.copy(road = it.first) } ?: g
    }
}