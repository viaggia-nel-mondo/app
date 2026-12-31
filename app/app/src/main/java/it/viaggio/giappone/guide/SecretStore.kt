package it.viaggio.giappone.guide

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** La password della posta resta sul telefono, cifrata con una chiave dell'Android Keystore. */
class SecretStore(private val prefs: SharedPreferences, private val pref: String, private val alias: String) {
    companion object {
        /** Toglie dal telefono le chiavi di cifratura che non servono più. */
        fun forget(vararg old: String) { try { val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }; old.filter(ks::containsAlias).forEach(ks::deleteEntry) } catch (_: GeneralSecurityException) { } }
    }
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
            )
        }.generateKey()
    }

    fun save(value: String) {
        if (value.isBlank()) { prefs.edit().remove(pref).apply(); return }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = c.iv + c.doFinal(value.trim().toByteArray())
        prefs.edit().putString(pref, Base64.encodeToString(out, Base64.NO_WRAP)).apply()
    }

    fun load(): String? = try {
        prefs.getString(pref, null)?.let {
            val b = Base64.decode(it, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)) }
            String(c.doFinal(b, 12, b.size - 12))
        }
    } catch (_: GeneralSecurityException) { null } catch (_: IllegalArgumentException) { null }
}