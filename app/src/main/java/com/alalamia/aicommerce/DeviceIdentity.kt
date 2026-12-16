package com.alalamia.aicommerce

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.provider.Settings
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * Device identity backed by Android's app-scoped ANDROID_ID and Android Keystore.
 *
 * The private key never leaves the keystore; the backend only stores the public key and uses it
 * to verify refresh challenges, so a stolen token cannot be replayed from another device.
 */
class DeviceIdentity(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = context.getSharedPreferences("device_identity", Context.MODE_PRIVATE)

    /**
     * ANDROID_ID is stable across uninstall/reinstall for the same app signing key and user on
     * Android 8+. The generated fallback is only for unusual devices that do not expose it.
     */
    fun installId(): String {
        preferences.getString(KEY_DEVICE_ID, null)?.takeIf { it.isNotBlank() }?.let { return it }
        val androidId = Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
            ?.trim()
            ?.takeIf { it.isNotBlank() && it != "9774d56d682e549c" }
        val stableId = androidId?.let { "android-$it" }
            ?: preferences.getString(KEY_FALLBACK_ID, null)?.takeIf { it.isNotBlank() }
            ?: java.util.UUID.randomUUID().toString().also {
                preferences.edit().putString(KEY_FALLBACK_ID, it).apply()
            }
        return stableId.also { preferences.edit().putString(KEY_DEVICE_ID, it).apply() }
    }

    fun publicKeyBase64(): String = Base64.encodeToString(keyPair().public.encoded, Base64.NO_WRAP)

    fun fingerprint(): String = MessageDigest.getInstance("SHA-256")
        .digest(keyPair().public.encoded)
        .joinToString("") { "%02x".format(it) }

    fun sign(message: String): String {
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initSign(privateKey())
        signature.update(message.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(signature.sign(), Base64.NO_WRAP)
    }

    private fun privateKey() = keyPair().private

    private fun keyPair(): KeyPair {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry)?.let { entry ->
            return KeyPair(entry.certificate.publicKey, entry.privateKey)
        }
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
        generator.initialize(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setUserAuthenticationRequired(false)
                .build()
        )
        return generator.generateKeyPair()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "alalamia_device_identity_v1"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_FALLBACK_ID = "fallback_install_id"
    }
}
