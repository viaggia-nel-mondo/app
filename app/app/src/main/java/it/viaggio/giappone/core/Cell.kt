package it.viaggio.giappone.core

import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * I link dei luoghi di Google Maps contengono un identificativo, "0x47e66e2964e34e2d:0x…". La prima metà è una cella S2,
 * cioè un quadratino della superficie terrestre: da lì si ricava la zona senza chiedere nulla a nessuno.
 * Provato su luoghi noti: spesso è a pochi metri, a volte sbaglia di qualche chilometro. Vale come indizio, mai come posizione.
 */
object Cell {
    private val order = arrayOf(intArrayOf(0, 1, 3, 2), intArrayOf(0, 2, 3, 1), intArrayOf(3, 2, 0, 1), intArrayOf(3, 1, 0, 2))
    private val turn = intArrayOf(1, 0, 0, 3)

    fun of(hex: String): LatLon? {
        val id = hex.removePrefix("0x").toULongOrNull(16)?.toLong() ?: return null
        val face = (id ushr 61).toInt(); if (id == 0L || face > 5) return null
        val level = (30 - java.lang.Long.numberOfTrailingZeros(id) / 2).coerceIn(0, 30)
        // Celle più grandi di un paio di chilometri sono zone, non luoghi.
        if (level < 13) return null
        var way = face and 1; var i = 0L; var j = 0L
        for (k in 0 until level) { val p = ((id ushr (59 - 2 * k)) and 3).toInt(); val c = order[way][p]; i = i * 2 + (c shr 1); j = j * 2 + (c and 1); way = way xor turn[p] }
        val n = (1L shl level).toDouble(); val u = flat((i + .5) / n); val v = flat((j + .5) / n)
        val (x, y, z) = when (face) { 0 -> Triple(1.0, u, v); 1 -> Triple(-u, 1.0, v); 2 -> Triple(-u, -v, 1.0); 3 -> Triple(-1.0, -v, -u); 4 -> Triple(v, -1.0, -u); else -> Triple(v, u, -1.0) }
        return LatLon(Math.toDegrees(atan2(z, sqrt(x * x + y * y))), Math.toDegrees(atan2(y, x)))
    }
    private fun flat(s: Double) = if (s >= .5) (4 * s * s - 1) / 3 else (1 - 4 * (1 - s) * (1 - s)) / 3
}
