package java.text

/** Le forme dei caratteri con gli accenti: il lavoro lo fa il telefono. */
object Normalizer {
    enum class Form { NFD, NFC, NFKD, NFKC }
    fun normalize(s: CharSequence, f: Form): String { val t = s.toString(); return if (t.all { it.code < 128 }) t else ponte.normalized(t, f) }
    fun isNormalized(s: CharSequence, f: Form) = normalize(s, f) == s.toString()
}
