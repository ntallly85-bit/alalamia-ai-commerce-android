package com.alalamia.aicommerce

import android.content.Context
import android.media.MediaDrm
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
import java.util.UUID

/**
 * Device identity backed by a hardware-scoped device id and Android Keystore.
 *
 * The private key never leaves the keystore; the backend only stores the public key and uses it
 * to verify refresh challenges, so a stolen token cannot be replayed from another device.
 *
 * The install id must identify the physical phone, not one installation:
 * - ANDROID_ID is scoped to the app signing key, so every APK signed with a new debug key (or any
 *   re-signed build) produces a new id and the dashboard shows the same phone as a new device.
 * - A value cached in SharedPreferences is copied by phone-transfer tools (Smart Switch, backups),
 *   which makes two physical phones share one id and disconnect each other.
 * The Widevine DRM unique id is assigned by the device and survives app updates, reinstalls and
 * signing-key changes, so it is used first and is never cached in preferences.
 */
class DeviceIdentity(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = context.getSharedPreferences("device_identity", Context.MODE_PRIVATE)

    /**
     * Order: identity forced after a server-reported id conflict, hardware id, ANDROID_ID, random
     * value persisted only when nothing else exists.
     */
    fun installId(): String {
        forcedId()?.let { return it }
        hardwareId()?.let { return it }
        androidId()?.let { return "android-$it" }
        return preferences.getString(KEY_FALLBACK_ID, null)?.takeIf { it.isNotBlank() }
            ?: newRandomId().also { preferences.edit().putString(KEY_FALLBACK_ID, it).commit() }
    }

    /**
     * Called when the backend reports that another phone already uses this install id. The phone
     * switches to a private random identity so both phones can stay connected at the same time.
     */
    fun rotateAfterConflict(): String {
        val id = newRandomId()
        preferences.edit()
            .putString(KEY_FORCED_ID, id)
            .remove(KEY_DEVICE_ID)
            .remove(KEY_FALLBACK_ID)
            .commit()
        return id
    }

    /** A cached ANDROID_ID from older builds is never trusted because phone-transfer tools copy it. */
    private fun forcedId(): String? {
        if (preferences.contains(KEY_DEVICE_ID)) preferences.edit().remove(KEY_DEVICE_ID).apply()
        return preferences.getString(KEY_FORCED_ID, null)?.takeIf { it.isNotBlank() }
    }

    private fun hardwareId(): String? = widevineId()?.let { "android-$it" }

    private fun androidId(): String? = Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
        ?.trim()
        ?.takeIf { it.isNotBlank() && it != "9774d56d682e549c" }

    private fun newRandomId(): String = "android-" + UUID.randomUUID().toString().replace("-", "")

    private fun widevineId(): String? = WidevineDeviceId.get()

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
        private const val KEY_FORCED_ID = "forced_install_id"
    }
}

/** Reads the Widevine DRM device id (no permission required) and hashes it to a stable hex id. */
internal object WidevineDeviceId {
    private val widevineUuid: UUID = UUID.fromString("edef8ba9-79d6-4ace-a3c8-27dcd51d21ed")
    @Volatile private var cached: String? = null
    @Volatile private var attempted = false

    fun get(): String? {
        if (cached != null) return cached
        if (attempted) return cached
        attempted = true
        var drm: MediaDrm? = null
        cached = runCatching {
            if (!MediaDrm.isCryptoSchemeSupported(widevineUuid)) return null
            drm = MediaDrm(widevineUuid)
            val bytes = drm?.getPropertyByteArray(MediaDrm.PROPERTY_DEVICE_UNIQUE_ID)
            if (bytes == null || bytes.isEmpty()) null
            else MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }.take(40)
        }.getOrNull()
        runCatching { drm?.release() }
        return cached
    }
}
