package java.util

/** La stessa sequenza di numeri di Java, partendo dallo stesso seme. */
class Random(seed: Long) {
    constructor(n: Int) : this(n.toLong())
    private var s = (seed xor 0x5DEECE66DL) and ((1L shl 48) - 1)
    private fun next(bits: Int): Int { s = (s * 0x5DEECE66DL + 0xBL) and ((1L shl 48) - 1); return (s shr (48 - bits)).toInt() }
    fun nextInt() = next(32)
    fun nextInt(n: Int): Int { if (n and -n == n) return ((n * next(31).toLong()) shr 31).toInt(); while (true) { val b = next(31); val v = b % n; if (b - v + (n - 1) >= 0) return v } }
    fun nextInt(a: Int, b: Int) = a + nextInt(b - a)
    fun nextLong() = (next(32).toLong() shl 32) + next(32)
    fun nextBoolean() = next(1) != 0
    fun nextDouble() = ((next(26).toLong() shl 27) + next(27)) / (1L shl 53).toDouble()
}