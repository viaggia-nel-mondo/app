// Su questo computer la cifratura di Apple non c'è: per provare il resto dell'app l'AES è scritto qui, secondo lo standard FIPS 197. Nell'app per iPhone questo file non entra.
package ponte

/** AES a contatore: lo stesso calcolo cifra e decifra. [first]: il primo blocco del contatore. */
internal fun aesCounter(key: ByteArray, first: ByteArray, b: ByteArray, off: Int, len: Int): ByteArray {
    val a = Aes(key); val s = IntArray(4) { int(first, 4 * it) }; val k = ByteArray(16); val out = ByteArray(len); var i = 0
    while (i < len) { a.block(s, k); for (j in 0 until minOf(16, len - i)) out[i + j] = (b[off + i + j].toInt() xor k[j].toInt()).toByte(); s[3]++; i += 16 }
    return out
}

/** Il cifrario a blocchi, con le tabelle calcolate una volta sola. */
private class Aes(key: ByteArray) {
    private val rounds = key.size / 4 + 6; private val w = IntArray(4 * (rounds + 1))
    init {
        val nk = key.size / 4; for (i in 0 until nk) w[i] = int(key, 4 * i); var r = 1
        for (i in nk until w.size) { var t = w[i - 1]; if (i % nk == 0) { t = sub(t.rotateLeft(8)) xor (r shl 24); r = twice(r) } else if (nk > 6 && i % nk == 4) t = sub(t); w[i] = w[i - nk] xor t }
    }
    private fun sub(v: Int) = S[v ushr 24] shl 24 or (S[v ushr 16 and 255] shl 16) or (S[v ushr 8 and 255] shl 8) or S[v and 255]
    fun block(s: IntArray, out: ByteArray) {
        var a = s[0] xor w[0]; var b = s[1] xor w[1]; var c = s[2] xor w[2]; var d = s[3] xor w[3]; var k = 4
        repeat(rounds - 1) {
            val p = T[a ushr 24] xor T[b ushr 16 and 255].rotateRight(8) xor T[c ushr 8 and 255].rotateRight(16) xor T[d and 255].rotateRight(24) xor w[k]
            val q = T[b ushr 24] xor T[c ushr 16 and 255].rotateRight(8) xor T[d ushr 8 and 255].rotateRight(16) xor T[a and 255].rotateRight(24) xor w[k + 1]
            val r = T[c ushr 24] xor T[d ushr 16 and 255].rotateRight(8) xor T[a ushr 8 and 255].rotateRight(16) xor T[b and 255].rotateRight(24) xor w[k + 2]
            val t = T[d ushr 24] xor T[a ushr 16 and 255].rotateRight(8) xor T[b ushr 8 and 255].rotateRight(16) xor T[c and 255].rotateRight(24) xor w[k + 3]
            a = p; b = q; c = r; d = t; k += 4
        }
        put(out, 0, S[a ushr 24] shl 24 or (S[b ushr 16 and 255] shl 16) or (S[c ushr 8 and 255] shl 8) or S[d and 255] xor w[k]); put(out, 4, S[b ushr 24] shl 24 or (S[c ushr 16 and 255] shl 16) or (S[d ushr 8 and 255] shl 8) or S[a and 255] xor w[k + 1])
        put(out, 8, S[c ushr 24] shl 24 or (S[d ushr 16 and 255] shl 16) or (S[a ushr 8 and 255] shl 8) or S[b and 255] xor w[k + 2]); put(out, 12, S[d ushr 24] shl 24 or (S[a ushr 16 and 255] shl 16) or (S[b ushr 8 and 255] shl 8) or S[c and 255] xor w[k + 3])
    }
}

private fun int(b: ByteArray, i: Int) = b[i].toInt() shl 24 or (b[i + 1].toInt() and 255 shl 16) or (b[i + 2].toInt() and 255 shl 8) or (b[i + 3].toInt() and 255)
private fun put(b: ByteArray, i: Int, v: Int) { b[i] = (v ushr 24).toByte(); b[i + 1] = (v ushr 16).toByte(); b[i + 2] = (v ushr 8).toByte(); b[i + 3] = v.toByte() }
private fun twice(v: Int) = (v shl 1) xor if (v and 0x80 != 0) 0x11B else 0
private fun roll(q: Int, n: Int) = (q shl n or (q ushr (8 - n))) and 255
private val S = IntArray(256).also { s ->
    var p = 1; var q = 1
    do { p = p xor twice(p) and 255; q = q xor (q shl 1); q = q xor (q shl 2); q = q xor (q shl 4); q = q and 255; if (q and 0x80 != 0) q = q xor 0x09; s[p] = q xor roll(q, 1) xor roll(q, 2) xor roll(q, 3) xor roll(q, 4) xor 0x63 } while (p != 1)
    s[0] = 0x63
}
private val T = IntArray(256) { i -> val s = S[i]; val d = twice(s); d shl 24 or (s shl 16) or (s shl 8) or (d xor s) }