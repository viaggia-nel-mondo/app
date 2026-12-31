package it.viaggio.giappone.core

import it.viaggio.giappone.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Comprime e cifra con una chiave di 32 byte, scritta in 64 cifre. Si accorge se il contenuto è stato alterato, o se è stato messo al posto di un altro: chi apre deve dare lo stesso [sign] di chi ha chiuso. */
class Vault(private val key: String) {
    private fun cipher(mode: Int, iv: ByteArray, sign: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(key.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), "AES"), GCMParameterSpec(128, iv)); updateAAD(sign) }

    fun close(data: ByteArray, sign: ByteArray): ByteArray {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val zip = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(data) } }.toByteArray()
        return iv + cipher(Cipher.ENCRYPT_MODE, iv, sign).doFinal(zip)
    }

    /** Nullo se è rovinato, alterato o chiuso con un'altra chiave. [from]: il byte da cui comincia. */
    fun open(b: ByteArray, sign: ByteArray, from: Int = 0): ByteArray? = if (b.size <= from + 28) null else try {
        val zip = cipher(Cipher.DECRYPT_MODE, b.copyOfRange(from, from + 12), sign).doFinal(b, from + 12, b.size - from - 12)
        GZIPInputStream(zip.inputStream()).use { s -> val out = ByteArrayOutputStream(); val p = ByteArray(65536); while (true) { val n = s.read(p); if (n < 0) break; out.write(p, 0, n); if (out.size() > LIMIT) return null }; out.toByteArray() }
    } catch (_: GeneralSecurityException) { null } catch (_: IOException) { null }

    private companion object { const val LIMIT = 200 * 1024 * 1024 }
}

/**
 * Il formato delle copie (.viaggio): compresso e cifrato, si apre solo con questa app e si accorge se è stato alterato.
 * La chiave è la stessa in ogni installazione, altrimenti la copia non si aprirebbe su un telefono nuovo: ferma i curiosi,
 * non chi installa l'app e ha il file in mano. Per questo i testi dell'app dicono comunque di non condividerlo.
 */
object Sealed {
    private val mark = "VIAGGIO1".toByteArray(Charsets.US_ASCII)
    private val vault = Vault(BuildConfig.SEAL)

    fun closed(b: ByteArray) = b.size > mark.size + 28 && mark.indices.all { b[it] == mark[it] }

    fun close(data: ByteArray): ByteArray = mark + vault.close(data, mark)

    /** Nullo se il file è rovinato o alterato. */
    fun open(b: ByteArray): ByteArray? = if (!closed(b)) null else vault.open(b, mark, mark.size)
}

/** Anche nell'account dell'utente i dati restano nel formato dell'app. */
class SealedCloud(private val to: Cloud) : Cloud by to {
    override fun read(id: String): ByteArray = Sealed.open(to.read(id)) ?: throw SyncException("I dati online sono rovinati: non cambio nulla su questo telefono.")
    override fun create(name: String, bytes: ByteArray) = to.create(name, Sealed.close(bytes))
    override fun update(id: String, bytes: ByteArray) = to.update(id, Sealed.close(bytes))
}
