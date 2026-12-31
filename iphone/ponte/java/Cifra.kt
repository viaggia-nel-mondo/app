// AES in modo GCM, quello delle copie .viaggio e del viaggio in due. A cifrare è il telefono (ponte.aesCounter). Il sigillo iPhone lo offre solo a chi scrive in Swift: quello è calcolato qui, secondo lo standard NIST SP 800-38D.
package javax.crypto

import java.security.GeneralSecurityException
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class AEADBadTagException(message: String? = null) : GeneralSecurityException(message)
interface SecretKey { val encoded: ByteArray }

class Cipher private constructor() {
    private var mode = 0; private var key: ByteArray? = null; private var iv = ByteArray(0); private var tag = 16; private val aad = java.io.ByteArrayOutputStream()
    fun init(mode: Int, key: SecretKeySpec, spec: GCMParameterSpec) {
        val k = key.encoded; if (k.size != 16 && k.size != 24 && k.size != 32) throw GeneralSecurityException("Invalid AES key length: ${k.size} bytes")
        this.mode = mode; this.key = k.copyOf(); iv = spec.iv.copyOf(); tag = spec.tagBits / 8; aad.reset()
    }
    fun updateAAD(b: ByteArray) = aad.write(b)
    fun doFinal(b: ByteArray): ByteArray = doFinal(b, 0, b.size)
    fun doFinal(b: ByteArray, off: Int, len: Int): ByteArray {
        val k = key ?: throw IllegalStateException("Cipher not initialized"); if (iv.size != 12) throw GeneralSecurityException("IV"); val extra = aad.toByteArray()
        // Il contatore parte da 1 per il sigillo e da 2 per il testo.
        fun from(n: Int) = iv.copyOf(16).also { it[15] = n.toByte() }
        fun seal(d: ByteArray, at: Int, n: Int): ByteArray { val zero = ByteArray(16); val s = Seal(ponte.aesCounter(k, zero, zero, 0, 16)).of(extra, d, at, n); return ponte.aesCounter(k, from(1), s, 0, 16) }
        if (mode == ENCRYPT_MODE) { val c = ponte.aesCounter(k, from(2), b, off, len); val out = c.copyOf(len + tag); seal(c, 0, len).copyInto(out, len, 0, tag); return out }
        if (len < tag) throw AEADBadTagException("Input data too short to contain an expected tag length of $tag bytes")
        val n = len - tag; val want = seal(b, off, n); var diff = 0; for (i in 0 until tag) diff = diff or (want[i].toInt() xor b[off + n + i].toInt())
        if (diff != 0) throw AEADBadTagException("Tag mismatch"); return ponte.aesCounter(k, from(2), b, off, n)
    }
    companion object {
        const val ENCRYPT_MODE = 1; const val DECRYPT_MODE = 2
        fun getInstance(s: String): Cipher = if (s == "AES/GCM/NoPadding") Cipher() else throw java.security.NoSuchAlgorithmException("Cannot find any provider supporting $s")
    }
}

/** Il sigillo che scopre ogni modifica: non nasconde niente, controlla soltanto. [h]: la chiave di controllo. */
private class Seal(h: ByteArray) {
    private val hi = LongArray(16); private val lo = LongArray(16)
    init {
        // Le sedici combinazioni della chiave di controllo, per moltiplicare quattro bit alla volta.
        var a = long(h, 0); var b = long(h, 8); hi[8] = a; lo[8] = b
        var i = 4; while (i > 0) { val c = b and 1; b = b ushr 1 or (a shl 63); a = a ushr 1 xor if (c != 0L) -0x1f00000000000000L else 0; hi[i] = a; lo[i] = b; i = i shr 1 }
        i = 2; while (i < 16) { for (j in 1 until i) { hi[i + j] = hi[i] xor hi[j]; lo[i + j] = lo[i] xor lo[j] }; i *= 2 }
    }
    fun of(aad: ByteArray, b: ByteArray, off: Int, len: Int): ByteArray {
        var x = 0L; var y = 0L; val last = ByteArray(16)
        fun mix(p: Long, q: Long) {
            val u = x xor p; val v = y xor q; var a = 0L; var c = 0L
            for (i in 0 until 32) {
                val n = (if (i < 16) v ushr 4 * i else u ushr 4 * (i - 16)).toInt() and 15
                if (i > 0) { val r = (c and 15).toInt(); c = c ushr 4 or (a shl 60); a = a ushr 4 xor (REST[r].toLong() shl 48) }
                a = a xor hi[n]; c = c xor lo[n]
            }
            x = a; y = c
        }
        fun all(d: ByteArray, from: Int, n: Int) { var i = 0; while (i + 16 <= n) { mix(long(d, from + i), long(d, from + i + 8)); i += 16 }; if (i < n) { last.fill(0); d.copyInto(last, 0, from + i, from + n); mix(long(last, 0), long(last, 8)) } }
        all(aad, 0, aad.size); all(b, off, len); mix(aad.size * 8L, len * 8L)
        return ByteArray(16) { i -> (if (i < 8) x ushr 56 - 8 * i else y ushr 120 - 8 * i).toByte() }
    }
    companion object {
        private fun int(b: ByteArray, i: Int) = b[i].toInt() shl 24 or (b[i + 1].toInt() and 255 shl 16) or (b[i + 2].toInt() and 255 shl 8) or (b[i + 3].toInt() and 255)
        private fun long(b: ByteArray, i: Int) = int(b, i).toLong() shl 32 or (int(b, i + 4).toLong() and 0xFFFFFFFFL)
        private val REST = intArrayOf(0x0000, 0x1C20, 0x3840, 0x2460, 0x7080, 0x6CA0, 0x48C0, 0x54E0, 0xE100, 0xFD20, 0xD940, 0xC560, 0x9180, 0x8DA0, 0xA9C0, 0xB5E0)
    }
}