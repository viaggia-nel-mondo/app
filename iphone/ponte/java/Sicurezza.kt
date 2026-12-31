package java.security

import okio.ByteString.Companion.toByteString

open class GeneralSecurityException(message: String? = null) : Exception(message)
class NoSuchAlgorithmException(message: String? = null) : GeneralSecurityException(message)

class SecureRandom {
    fun nextBytes(b: ByteArray) { ponte.randomBytes(b.size).copyInto(b) }
    fun nextInt(n: Int): Int { val v = ponte.randomBytes(8); var l = 0L; for (x in v) l = l shl 8 or (x.toLong() and 255); return l.mod(n) }
}

class MessageDigest private constructor(private val how: (okio.ByteString) -> okio.ByteString) {
    private val kept = java.io.ByteArrayOutputStream()
    fun update(b: ByteArray) = kept.write(b)
    fun digest(): ByteArray = how(kept.toByteArray().toByteString()).toByteArray().also { kept.reset() }
    fun digest(b: ByteArray): ByteArray { update(b); return digest() }
    companion object {
        fun getInstance(name: String): MessageDigest = when (name.uppercase()) { "MD5" -> MessageDigest { it.md5() }; "SHA-1", "SHA1" -> MessageDigest { it.sha1() }; "SHA-256" -> MessageDigest { it.sha256() }; else -> throw NoSuchAlgorithmException("$name MessageDigest not available") }
    }
}
