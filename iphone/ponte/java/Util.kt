package java.util

import okio.ByteString.Companion.toByteString
import kotlin.io.encoding.Base64 as K64

class Locale(val language: String, val country: String = "") {
    fun getDisplayCountry(l: Locale = getDefault()): String = (names[country.uppercase()] ?: return country.uppercase())[if (l.language == "it") 1 else 2]
    fun getDisplayCountry(): String = getDisplayCountry(getDefault())
    fun toLanguageTag() = if (country.isEmpty()) language.ifEmpty { "und" } else "$language-$country"
    override fun equals(other: Any?) = other is Locale && other.language == language && other.country == country
    override fun hashCode() = language.hashCode() * 31 + country.hashCode()
    override fun toString() = if (country.isEmpty()) language else "${language}_$country"
    companion object {
        private val names by lazy { PAESI.associateBy { it[0] } + ("XK" to listOf("XK", "Kosovo", "Kosovo")) }
        val ROOT = Locale(""); val ITALIAN = Locale("it"); val ITALY = Locale("it", "IT"); val ENGLISH = Locale("en"); val US = Locale("en", "US"); val UK = Locale("en", "GB"); val JAPAN = Locale("ja", "JP"); val JAPANESE = Locale("ja")
        fun getDefault(): Locale = ponte.phoneLocale().let { (l, c) -> Locale(l, c) }
        fun getISOCountries(): Array<String> = PAESI.map { it[0] }.toTypedArray()
    }
}

class Base64 private constructor() {
    class Encoder internal constructor(private val by: K64) { fun encodeToString(b: ByteArray): String = by.encode(b); fun encode(b: ByteArray): ByteArray = by.encode(b).encodeToByteArray(); fun withoutPadding() = Encoder(by.withPadding(K64.PaddingOption.ABSENT)) }
    class Decoder internal constructor(private val by: K64) { fun decode(s: String): ByteArray = by.withPadding(K64.PaddingOption.PRESENT_OPTIONAL).decode(s); fun decode(b: ByteArray): ByteArray = decode(b.decodeToString()) }
    companion object {
        fun getEncoder() = Encoder(K64.Default); fun getDecoder() = Decoder(K64.Default)
        fun getUrlEncoder() = Encoder(K64.UrlSafe); fun getUrlDecoder() = Decoder(K64.UrlSafe)
        fun getMimeDecoder() = Decoder(K64.Mime)
    }
}

class UUID private constructor(private val b: ByteArray) {
    override fun equals(other: Any?) = other is UUID && other.b.contentEquals(b)
    override fun hashCode() = b.contentHashCode()
    override fun toString(): String { val h = b.joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }; return "${h.take(8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20)}" }
    companion object {
        private fun of(b: ByteArray, version: Int): UUID { b[6] = (b[6].toInt() and 0x0F or (version shl 4)).toByte(); b[8] = (b[8].toInt() and 0x3F or 0x80).toByte(); return UUID(b) }
        fun randomUUID(): UUID = of(ponte.randomBytes(16), 4)
        fun nameUUIDFromBytes(b: ByteArray): UUID = of(b.toByteString().md5().toByteArray(), 3)
    }
}

object Collections {
    fun <T> synchronizedList(l: MutableList<T>): MutableList<T> = ponte.LockedList(l)
    fun <T> emptyList(): List<T> = kotlin.collections.emptyList()
}
