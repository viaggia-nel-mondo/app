package it.viaggio.giappone.core

import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object Geo {
    fun km(a: LatLon, b: LatLon): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * 6371.0 * asin(sqrt(h))
    }

    /** Stima prudente dei minuti di spostamento, usata per ordinare le tappe e quando mancano gli orari. */
    fun estimateMinutes(a: LatLon, b: LatLon): Int {
        val d = km(a, b)
        val walk = d * 1.3 / 4.5 * 60
        val transit = 12 + when {
            d < 15 -> d * 1.3 / 25 * 60
            d < 80 -> 47 + (d - 15) * 1.2 / 55 * 60
            else -> 132 + (d - 80) * 1.15 / 180 * 60
        }
        return ceil(min(walk, transit)).toInt()
    }

    fun distanceText(km: Double) = if (km < 1) "${(km * 1000 / 10).toInt() * 10} m" else "%.1f km".format(java.util.Locale.ITALY, km)

    fun inJapan(p: LatLon) = p.lat in 24.0..46.0 && p.lon in 122.5..146.5 &&
        !(p.lon < 129.2 && p.lat > 34.8) // esclude la Corea

    fun decode(s: String, precision: Int): List<LatLon> {
        val f = 10.0.pow(precision)
        val out = ArrayList<LatLon>()
        var i = 0; var lat = 0L; var lon = 0L
        fun next(): Long {
            var shift = 0; var r = 0L
            while (i < s.length) {
                val b = s[i++].code - 63
                r = r or ((b and 0x1f).toLong() shl shift)
                shift += 5
                if (b < 0x20) break
            }
            return if (r and 1L != 0L) (r shr 1).inv() else r shr 1
        }
        while (i < s.length) { lat += next(); lon += next(); out += LatLon(lat / f, lon / f) }
        return out
    }
}