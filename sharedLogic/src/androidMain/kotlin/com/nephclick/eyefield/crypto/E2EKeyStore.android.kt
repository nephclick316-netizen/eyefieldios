package com.nephclick.eyefield.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

actual object E2EKeyStore {
    private const val WRAP_KEY_ALIAS = "eyefield_e2e_wrap_key"
    private const val GCM_IV_BYTES = 12

    private val prefs by lazy {
        val ctx = try {
            Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as? Context
        } catch (_: Exception) { null }
        ctx?.getSharedPreferences("eyefield_e2e", Context.MODE_PRIVATE)
    }

    private fun wrapKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(WRAP_KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(WRAP_KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    actual fun save(alias: String, value: ByteArray) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, wrapKey())
        val sealed = cipher.iv + cipher.doFinal(value)
        prefs?.edit()?.putString(alias, Base64.encodeToString(sealed, Base64.NO_WRAP))?.commit()
    }

    actual fun load(alias: String): ByteArray? {
        val stored = prefs?.getString(alias, null) ?: return null
        return try {
            val sealed = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, wrapKey(), GCMParameterSpec(128, sealed, 0, GCM_IV_BYTES))
            cipher.doFinal(sealed, GCM_IV_BYTES, sealed.size - GCM_IV_BYTES)
        } catch (_: Exception) {
            null // e.g. restored from a backup on another phone: the Keystore key is not there
        }
    }

    actual fun delete(alias: String) {
        prefs?.edit()?.remove(alias)?.commit()
    }
}
