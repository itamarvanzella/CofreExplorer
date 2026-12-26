package com.cofre.explorer.security

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

interface AuthStorage {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun getBoolean(key: String, default: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
    fun getInt(key: String, default: Int): Int
    fun putInt(key: String, value: Int)
    fun getLong(key: String, default: Long): Long
    fun putLong(key: String, value: Long)
}

class SharedPrefsAuthStorage(context: Context) : AuthStorage {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("cofre_auth_prefs", Context.MODE_PRIVATE)

    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun getBoolean(key: String, default: Boolean): Boolean = prefs.getBoolean(key, default)
    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    override fun getInt(key: String, default: Int): Int = prefs.getInt(key, default)
    override fun putInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
    }

    override fun getLong(key: String, default: Long): Long = prefs.getLong(key, default)
    override fun putLong(key: String, value: Long) {
        prefs.edit().putLong(key, value).apply()
    }
}

sealed class PinVerificationResult {
    data object Success : PinVerificationResult()
    data class WrongPin(val attemptsRemaining: Int) : PinVerificationResult()
    data class LockedOut(val remainingSeconds: Long) : PinVerificationResult()
}

/**
 * Manages vault PIN/password hashing (PBKDF2WithHmacSHA256), biometric toggle,
 * auto-lock preference, and brute-force lockout protection.
 */
class AuthManager(
    private val storage: AuthStorage,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val secureRandom = SecureRandom()

    fun isPinConfigured(): Boolean {
        return !storage.getString(KEY_HASH).isNullOrEmpty() && !storage.getString(KEY_SALT).isNullOrEmpty()
    }

    fun isBiometricEnabled(): Boolean = storage.getBoolean(KEY_BIOMETRIC_ENABLED, true)

    fun setBiometricEnabled(enabled: Boolean) {
        storage.putBoolean(KEY_BIOMETRIC_ENABLED, enabled)
    }

    fun isAutoLockOnBackground(): Boolean = storage.getBoolean(KEY_AUTO_LOCK, true)

    fun setAutoLockOnBackground(enabled: Boolean) {
        storage.putBoolean(KEY_AUTO_LOCK, enabled)
    }

    fun setupPin(pinOrPassword: String) {
        require(pinOrPassword.length >= MIN_SECRET_LENGTH) {
            "A senha ou PIN deve ter pelo menos $MIN_SECRET_LENGTH caracteres"
        }
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val hash = pbkdf2(pinOrPassword, salt)
        storage.putString(KEY_SALT, Base64.getEncoder().encodeToString(salt))
        storage.putString(KEY_HASH, Base64.getEncoder().encodeToString(hash))
        resetLockout()
    }

    fun changePin(currentPin: String, newPin: String): Boolean {
        val verification = verifyPin(currentPin)
        if (verification !is PinVerificationResult.Success) return false
        setupPin(newPin)
        return true
    }

    fun getLockoutRemainingSeconds(): Long {
        val until = storage.getLong(KEY_LOCKOUT_UNTIL, 0L)
        val now = clockMs()
        return if (until > now) ((until - now) + 999L) / 1000L else 0L
    }

    fun verifyPin(candidate: String): PinVerificationResult {
        val remainingLock = getLockoutRemainingSeconds()
        if (remainingLock > 0L) {
            return PinVerificationResult.LockedOut(remainingLock)
        }

        val saltB64 = storage.getString(KEY_SALT) ?: return PinVerificationResult.WrongPin(MAX_FAILED_ATTEMPTS)
        val hashB64 = storage.getString(KEY_HASH) ?: return PinVerificationResult.WrongPin(MAX_FAILED_ATTEMPTS)

        val salt = Base64.getDecoder().decode(saltB64)
        val expectedHash = Base64.getDecoder().decode(hashB64)
        val actualHash = pbkdf2(candidate, salt)

        return if (MessageDigest.isEqual(expectedHash, actualHash)) {
            resetLockout()
            PinVerificationResult.Success
        } else {
            val fails = storage.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
            if (fails >= MAX_FAILED_ATTEMPTS) {
                storage.putInt(KEY_FAILED_ATTEMPTS, 0)
                storage.putLong(KEY_LOCKOUT_UNTIL, clockMs() + LOCKOUT_DURATION_MS)
                PinVerificationResult.LockedOut(LOCKOUT_DURATION_MS / 1000L)
            } else {
                storage.putInt(KEY_FAILED_ATTEMPTS, fails)
                PinVerificationResult.WrongPin(MAX_FAILED_ATTEMPTS - fails)
            }
        }
    }

    private fun resetLockout() {
        storage.putInt(KEY_FAILED_ATTEMPTS, 0)
        storage.putLong(KEY_LOCKOUT_UNTIL, 0L)
    }

    private fun pbkdf2(secret: String, salt: ByteArray): ByteArray {
        val chars = secret.toCharArray()
        return try {
            val spec = PBEKeySpec(chars, salt, PBKDF2_ITERATIONS, HASH_BITS)
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            chars.fill('\u0000')
        }
    }

    companion object {
        const val MIN_SECRET_LENGTH = 4
        const val MAX_FAILED_ATTEMPTS = 5
        const val LOCKOUT_DURATION_MS = 30_000L

        private const val SALT_BYTES = 16
        private const val PBKDF2_ITERATIONS = 120_000
        private const val HASH_BITS = 256

        private const val KEY_SALT = "pin_salt"
        private const val KEY_HASH = "pin_hash"
        private const val KEY_BIOMETRIC_ENABLED = "biometric_enabled"
        private const val KEY_AUTO_LOCK = "auto_lock_bg"
        private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        private const val KEY_LOCKOUT_UNTIL = "lockout_until"
    }
}
