package androidx.exifinterface.media

import java.io.InputStream

/** Di quanto è girata una foto JPEG: è scritto all'inizio del file. */
class ExifInterface(s: InputStream) {
    val rotationDegrees: Int = try { when (turn(s.readBytes())) { 3, 4 -> 180; 5, 6 -> 90; 7, 8 -> 270; else -> 0 } } catch (_: IndexOutOfBoundsException) { 0 }
    private fun turn(b: ByteArray): Int {
        fun u(i: Int) = b[i].toInt() and 255
        if (b.size < 12 || u(0) != 0xFF || u(1) != 0xD8) return 1
        var i = 2
        while (i + 4 < b.size && u(i) == 0xFF) {
            val kind = u(i + 1); val n = u(i + 2) shl 8 or u(i + 3); if (kind == 0xDA) return 1
            if (kind == 0xE1 && u(i + 4) == 'E'.code && u(i + 5) == 'x'.code) {
                val t = i + 10; val little = u(t) == 'I'.code
                fun n2(k: Int) = if (little) u(k) or (u(k + 1) shl 8) else (u(k) shl 8) or u(k + 1)
                fun n4(k: Int) = if (little) n2(k) or (n2(k + 2) shl 16) else (n2(k) shl 16) or n2(k + 2)
                val dir = t + n4(t + 4); for (e in 0 until n2(dir)) { val k = dir + 2 + e * 12; if (n2(k) == 0x112) return n2(k + 8) }
                return 1
            }
            i += 2 + n
        }
        return 1
    }
}
