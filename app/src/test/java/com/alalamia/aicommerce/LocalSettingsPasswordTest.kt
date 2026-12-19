package com.alalamia.aicommerce

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSettingsPasswordTest {
    @Test
    fun derivationIsStableForTheSamePasswordAndSalt() {
        val password = "correct horse battery staple".toCharArray()
        val salt = ByteArray(16) { it.toByte() }
        assertArrayEquals(LocalSettingsPassword.derive(password, salt), LocalSettingsPassword.derive(password, salt))
    }

    @Test
    fun differentSaltsProduceDifferentStoredHashes() {
        val password = "correct horse battery staple".toCharArray()
        val first = LocalSettingsPassword.derive(password, ByteArray(16) { 1 })
        val second = LocalSettingsPassword.derive(password, ByteArray(16) { 2 })
        assertFalse(first.contentEquals(second))
    }

    @Test
    fun defaultUsernameAndMinimumLengthAreExplicit() {
        assertTrue(LocalSettingsPassword.USERNAME == "admin")
        assertNotEquals(0, LocalSettingsPassword.MIN_PASSWORD_LENGTH)
    }
}
