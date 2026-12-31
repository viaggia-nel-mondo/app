package ponte

/** I codici a barre che Core Image non sa disegnare: vero dove la riga è nera, un valore per ogni striscia sottile. */
internal object Righe {
    val formats = setOf("CODE_39", "EAN_13", "ITF")
    fun of(text: String, format: String): BooleanArray? = when (format) { "CODE_39" -> code39(text); "EAN_13" -> ean13(text); "ITF" -> itf(text); else -> null }

    private const val A39 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ-. \$/+%*"
    /** Nove strisce a carattere, tre larghe: 1 vuol dire larga. */
    private val c39 = intArrayOf(0x034, 0x121, 0x061, 0x160, 0x031, 0x130, 0x070, 0x025, 0x124, 0x064, 0x109, 0x049, 0x148, 0x019, 0x118, 0x058, 0x00D, 0x10C, 0x04C, 0x01C, 0x103, 0x043, 0x142, 0x013, 0x112, 0x052, 0x007, 0x106, 0x046, 0x016, 0x181, 0x0C1, 0x1C0, 0x091, 0x190, 0x0D0, 0x085, 0x184, 0x0C4, 0x0A8, 0x0A2, 0x08A, 0x02A, 0x094)
    private fun code39(t: String): BooleanArray? {
        if (t.length > 80 || t.any { it !in A39 || it == '*' }) return null
        val out = ArrayList<Boolean>(); for ((k, c) in "*$t*".withIndex()) { if (k > 0) out += false; val v = c39[A39.indexOf(c)]; for (i in 8 downTo 0) repeat(if (v shr i and 1 == 1) 2 else 1) { out += i % 2 == 0 } }
        return out.toBooleanArray()
    }

    private val l = arrayOf("0001101", "0011001", "0010011", "0111101", "0100011", "0110001", "0101111", "0111011", "0110111", "0001011")
    private val first = arrayOf("LLLLLL", "LLGLGG", "LLGGLG", "LLGGGL", "LGLLGG", "LGGLLG", "LGGGLL", "LGLGLG", "LGLGGL", "LGGLGL")
    private fun ean13(t: String): BooleanArray? {
        if (t.length != 13 || t.any { it !in '0'..'9' }) return null
        val d = t.map { it - '0' }; if ((10 - d.take(12).withIndex().sumOf { (i, n) -> if (i % 2 == 0) n else n * 3 } % 10) % 10 != d[12]) return null
        fun flip(s: String) = s.map { if (it == '0') '1' else '0' }.joinToString("")
        val left = (1..6).joinToString("") { i -> l[d[i]].let { if (first[d[0]][i - 1] == 'L') it else flip(it).reversed() } }; val right = (7..12).joinToString("") { flip(l[d[it]]) }
        return "101${left}01010${right}101".map { it == '1' }.toBooleanArray()
    }

    private val two = arrayOf("nnwwn", "wnnnw", "nwnnw", "wwnnn", "nnwnw", "wnwnn", "nwwnn", "nnnww", "wnnwn", "nwnwn")
    private fun itf(t: String): BooleanArray? {
        if (t.length % 2 != 0 || t.length !in 6..80 || t.any { it !in '0'..'9' }) return null
        val out = ArrayList<Boolean>(); fun bar(on: Boolean, n: Int) = repeat(n) { out += on }
        repeat(2) { bar(true, 1); bar(false, 1) }
        for (i in t.indices step 2) for (k in 0..4) { bar(true, if (two[t[i] - '0'][k] == 'w') 3 else 1); bar(false, if (two[t[i + 1] - '0'][k] == 'w') 3 else 1) }
        bar(true, 3); bar(false, 1); bar(true, 1); return out.toBooleanArray()
    }
}
