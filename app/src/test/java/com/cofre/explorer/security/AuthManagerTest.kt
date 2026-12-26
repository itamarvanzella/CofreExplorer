package com.cofre.explorer.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryAuthStorage : AuthStorage {
    private val map = mutableMapOf<String, Any>()
    override fun getString(key: String): String? = map[key] as? String
    override fun putString(key: String, value: String) { map[key] = value }
    override fun getBoolean(key: String, default: Boolean): Boolean = (map[key] as? Boolean) ?: default
    override fun putBoolean(key: String, value: Boolean) { map[key] = value }
    override fun getInt(key: String, default: Int): Int = (map[key] as? Int) ?: default
    override fun putInt(key: String, value: Int) { map[key] = value }
    override fun getLong(key: String, default: Long): Long = (map[key] as? Long) ?: default
    override fun putLong(key: String, value: Long) { map[key] = value }
}

class AuthManagerTest {

    @Test
    fun setupVerifyLockoutAndChangePin() {
        var now = 10_000L
        val auth = AuthManager(InMemoryAuthStorage(), clockMs = { now })

        assertFalse(auth.isPinConfigured())
        auth.setupPin("2580")
        assertTrue(auth.isPinConfigured())

        assertEquals(PinVerificationResult.Success, auth.verifyPin("2580"))

        // 4 failed attempts decrement remaining count
        for (expectedRemaining in 4 downTo 1) {
            val res = auth.verifyPin("0000")
            assertEquals(PinVerificationResult.WrongPin(expectedRemaining), res)
        }

        // 5th failed attempt triggers 30s lockout
        val locked = auth.verifyPin("0000")
        assertTrue(locked is PinVerificationResult.LockedOut)
        assertEquals(30L, (locked as PinVerificationResult.LockedOut).remainingSeconds)

        // Even correct PIN is blocked during lockout
        assertTrue(auth.verifyPin("2580") is PinVerificationResult.LockedOut)

        // Advance clock past lockout window
        now += 31_000L
        assertEquals(PinVerificationResult.Success, auth.verifyPin("2580"))

        // Change PIN invalidates old PIN
        assertFalse(auth.changePin("wrong", "9999"))
        assertTrue(auth.changePin("2580", "9999"))
        assertTrue(auth.verifyPin("2580") is PinVerificationResult.WrongPin)
        assertEquals(PinVerificationResult.Success, auth.verifyPin("9999"))
    }
}
