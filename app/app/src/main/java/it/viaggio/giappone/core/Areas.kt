package it.viaggio.giappone.core

import kotlin.math.*

/** Riquadro di mappa da salvare. */
data class Area(val name: String, val south: Double, val west: Double, val north: Double, val east: Double) {
    val center get() = LatLon((south + north) / 2, (west + east) / 2)
    /** Tessere al massimo dettaglio (zoom 14): quasi tutto il peso di una zona sta qui. */
    val tiles get() = (abs(x(east) - x(west)) + 1) * (abs(y(south) - y(north)) + 1)
    operator fun contains(o: Area) = o.south >= south && o.north <= north && o.west >= west && o.east <= east
    fun plus(o: Area) = copy(south = min(south, o.south), west = min(west, o.west), north = max(north, o.north), east = max(east, o.east))

    private fun x(lon: Double) = floor((lon + 180) / 360 * SIDE).toInt()
    private fun y(lat: Double) = Math.toRadians(lat).let { floor((1 - ln(tan(it) + 1 / cos(it)) / PI) / 2 * SIDE).toInt() }

    companion object {
        private const val SIDE = 16384.0
        /** OpenFreeMap ammette 50 MB per scaricamento; nel centro di Tokyo una tessera pesa circa 400 KB. */
        const val MAX_TILES = 64
        fun around(name: String, p: LatLon, km: Double): Area {
            val dy = km / 111.2; val dx = dy / cos(Math.toRadians(p.lat))
            return Area(name, p.lat - dy, p.lon - dx, p.lat + dy, p.lon + dx)
        }

        /** Zone utili: le tappe del giorno raggruppate finché ci stanno, poi alloggi e luogo attuale se non sono già compresi. */
        fun useful(stops: List<Pair<String, LatLon>>, others: List<Pair<String, LatLon>>, saved: List<Area> = emptyList()): List<Area> {
            val out = mutableListOf<Area>()
            fun covered(p: LatLon) = (saved + out).any { around("", p, 1.0) in it }
            for ((n, p) in stops) {
                if (covered(p)) continue
                val a = around(n, p, 1.2)
                val i = out.indexOfFirst { it.plus(a).tiles <= MAX_TILES }
                if (i >= 0) out[i] = out[i].plus(a) else out += a
            }
            for ((n, p) in others) if (!covered(p)) out += around(n, p, 4.0)
            return out
        }
    }
}