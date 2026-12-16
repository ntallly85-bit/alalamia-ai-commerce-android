package com.alalamia.aicommerce

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class CredentialStore(context: Context) {
    private val preferences = context.getSharedPreferences("device_credential", Context.MODE_PRIVATE)
    private val alias = "alalamia_device_credential_v1"

    fun save(credential: String) {
        saveSlot("credential", credential)
    }

    /** Returns true only after the encrypted value is committed to disk (synchronous commit). */
    fun saveSlot(slot: String, value: String): Boolean {
        require(value.isNotBlank())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
        return preferences.edit()
            .putString("${slot}_ciphertext", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString("${slot}_iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .commit()
    }

    fun read(): String? {
        return readSlot("credential")
    }

    fun readSlot(slot: String): String? {
        val ciphertext = preferences.getString("${slot}_ciphertext", null) ?: return null
        val iv = preferences.getString("${slot}_iv", null) ?: return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(),
                GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP))
            )
            String(cipher.doFinal(Base64.decode(ciphertext, Base64.NO_WRAP)), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    fun clear(): Boolean {
        return preferences.edit().clear().commit()
    }

    fun clearSlot(slot: String): Boolean {
        return preferences.edit().remove("${slot}_ciphertext").remove("${slot}_iv").commit()
    }

    private fun key(): SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setUserAuthenticationRequired(false)
                    .build()
            )
            generateKey()
        }
    }
}
