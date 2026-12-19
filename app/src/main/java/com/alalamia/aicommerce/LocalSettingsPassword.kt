package com.alalamia.aicommerce

import android.content.SharedPreferences
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Local-only gate for the hidden operations settings page. Passwords are never stored as plaintext. */
class LocalSettingsPassword(private val preferences: SharedPreferences) {
    fun needsPasswordChange(): Boolean = preferences.getString(KEY_HASH, null) == null

    fun verify(username: String, password: CharArray): Boolean {
        if (username.trim() != USERNAME) return false
        val encodedSalt = preferences.getString(KEY_SALT, null) ?: return password.contentEquals(INITIAL_PASSWORD)
        val encodedHash = preferences.getString(KEY_HASH, null) ?: return false
        val salt = runCatching { Base64.getDecoder().decode(encodedSalt) }.getOrNull() ?: return false
        val expected = runCatching { Base64.getDecoder().decode(encodedHash) }.getOrNull() ?: return false
        val actual = derive(password, salt)
        return MessageDigest.isEqual(expected, actual)
    }

    fun change(currentPassword: CharArray, newPassword: CharArray): Boolean {
        if (!verify(USERNAME, currentPassword) || newPassword.size < MIN_PASSWORD_LENGTH) return false
        val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
        val hash = derive(newPassword, salt)
        preferences.edit()
            .putString(KEY_SALT, Base64.getEncoder().encodeToString(salt))
            .putString(KEY_HASH, Base64.getEncoder().encodeToString(hash))
            .apply()
        return true
    }

    companion object {
        const val USERNAME = "admin"
        const val MIN_PASSWORD_LENGTH = 8
        private const val KEY_SALT = "settings_admin_salt_v1"
        private const val KEY_HASH = "settings_admin_hash_v1"
        private const val ITERATIONS = 120_000
        private const val KEY_LENGTH_BITS = 256
        private const val SALT_BYTES = 16
        private val INITIAL_PASSWORD = "admin".toCharArray()

        internal fun derive(password: CharArray, salt: ByteArray): ByteArray {
            val spec = PBEKeySpec(password, salt, ITERATIONS, KEY_LENGTH_BITS)
            return try {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
        }
    }
}
