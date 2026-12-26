package com.cofre.explorer.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Envelopes per-file AES-256 Data Encryption Keys (DEKs) using a master Key Encryption Key (KEK).
 * Using envelope encryption keeps the hardware-backed Android Keystore KEK in strict
 * randomized-IV mode while allowing high-speed chunked streaming and random-access decryption.
 */
interface KeyWrapper {
    fun wrapKey(rawKeyBytes: ByteArray): ByteArray
    fun unwrapKey(wrappedPayload: ByteArray): ByteArray
}

class AndroidKeystoreKeyWrapper(
    private val keyAlias: String = "cofre_explorer_master_kek_v1"
) : KeyWrapper {

    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply {
        load(null)
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    override fun wrapKey(rawKeyBytes: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(rawKeyBytes)

        return ByteBuffer.allocate(4 + iv.size + ciphertext.size)
            .putInt(iv.size)
            .put(iv)
            .put(ciphertext)
            .array()
    }

    override fun unwrapKey(wrappedPayload: ByteArray): ByteArray {
        val buffer = ByteBuffer.wrap(wrappedPayload)
        val ivLen = buffer.int
        require(ivLen in 12..16 && ivLen < wrappedPayload.size - 4) { "Invalid wrapped key IV length" }
        val iv = ByteArray(ivLen)
        buffer.get(iv)
        val ciphertext = ByteArray(buffer.remaining())
        buffer.get(ciphertext)

        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}

/**
 * Software KEK wrapper primarily intended for deterministic JVM unit tests.
 */
class SoftwareKeyWrapper(
    masterKeyBytes: ByteArray = ByteArray(32).also { SecureRandom().nextBytes(it) }
) : KeyWrapper {

    private val masterKey: SecretKey = SecretKeySpec(masterKeyBytes, "AES")
    private val secureRandom = SecureRandom()

    override fun wrapKey(rawKeyBytes: ByteArray): ByteArray {
        val iv = ByteArray(12).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, masterKey, GCMParameterSpec(128, iv))
        val ciphertext = cipher.doFinal(rawKeyBytes)
        return ByteBuffer.allocate(4 + iv.size + ciphertext.size)
            .putInt(iv.size)
            .put(iv)
            .put(ciphertext)
            .array()
    }

    override fun unwrapKey(wrappedPayload: ByteArray): ByteArray {
        val buffer = ByteBuffer.wrap(wrappedPayload)
        val ivLen = buffer.int
        val iv = ByteArray(ivLen)
        buffer.get(iv)
        val ciphertext = ByteArray(buffer.remaining())
        buffer.get(ciphertext)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }
}
