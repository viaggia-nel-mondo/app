package javax.crypto.spec

class SecretKeySpec(override val encoded: ByteArray, val algorithm: String) : javax.crypto.SecretKey
class GCMParameterSpec(internal val tagBits: Int, internal val iv: ByteArray)
