package com.cofre.explorer.security

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.min

/**
 * Authenticated, streaming, random-access AES-256-GCM file encryption engine (format CFV2).
 *
 * File layout:
 * - [4B]  Magic ("CFV2")
 * - [1B]  Version (2)
 * - [4B]  Chunk size in bytes (default 64 KiB)
 * - [8B]  Total plaintext length in bytes
 * - [12B] Base 96-bit nonce
 * - [4B]  Wrapped DEK length (N)
 * - [NB]  DEK wrapped by KeyWrapper (Android Keystore master KEK)
 * - [Chunks 0..K-1]: Each chunk k is encrypted with AES-256-GCM using
 *     nonce = baseNonce XOR bigEndian64(k) (in bytes 4..11)
 *     AAD   = fullHeaderBytes || bigEndian32(k)
 *   Because plaintext chunk sizes are fixed (except the final chunk), chunk k starts at
 *   exact byte offset `headerSize + k * (chunkSize + 16)`, enabling O(1) random-access
 *   decryption of encrypted videos directly in RAM without writing unencrypted temp files.
 */
class ChunkedVaultCrypto(
    private val keyWrapper: KeyWrapper,
    private val chunkSize: Int = DEFAULT_CHUNK_SIZE
) {
    private val secureRandom = SecureRandom()

    init {
        require(chunkSize >= 1024) { "Chunk size must be at least 1024 bytes" }
    }

    fun encryptFile(sourceFile: File, destFile: File) {
        val totalSize = sourceFile.length()
        FileInputStream(sourceFile).use { input ->
            FileOutputStream(destFile).use { output ->
                encryptStream(input, output, totalSize)
                output.fd.sync()
            }
        }
    }

    fun encryptBytes(plaintext: ByteArray, destFile: File) {
        FileOutputStream(destFile).use { output ->
            encryptStream(plaintext.inputStream(), output, plaintext.size.toLong())
            output.fd.sync()
        }
    }

    fun encryptStream(input: InputStream, output: OutputStream, totalPlaintextSize: Long) {
        require(totalPlaintextSize >= 0L) { "Plaintext size cannot be negative" }

        val rawDek = ByteArray(DEK_SIZE_BYTES).also { secureRandom.nextBytes(it) }
        val dekKey: SecretKey = SecretKeySpec(rawDek, "AES")
        val wrappedDek = keyWrapper.wrapKey(rawDek)
        rawDek.fill(0)

        val baseNonce = ByteArray(NONCE_SIZE_BYTES).also { secureRandom.nextBytes(it) }
        val headerBytes = buildHeader(chunkSize, totalPlaintextSize, baseNonce, wrappedDek)
        output.write(headerBytes)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        val buffer = ByteArray(chunkSize)

        if (totalPlaintextSize == 0L) {
            val encryptedEmpty = encryptChunk(cipher, dekKey, baseNonce, headerBytes, 0, ByteArray(0), 0)
            output.write(encryptedEmpty)
            output.flush()
            return
        }

        var remaining = totalPlaintextSize
        var chunkIndex = 0
        while (remaining > 0L) {
            val toRead = min(chunkSize.toLong(), remaining).toInt()
            val bytesRead = readFully(input, buffer, toRead)
            if (bytesRead != toRead) {
                throw IllegalStateException("Unexpected EOF while encrypting (expected $toRead bytes, got $bytesRead)")
            }
            val encryptedChunk = encryptChunk(cipher, dekKey, baseNonce, headerBytes, chunkIndex, buffer, bytesRead)
            output.write(encryptedChunk)
            remaining -= bytesRead
            chunkIndex++
        }
        output.flush()
    }

    fun decryptFile(encryptedFile: File, destFile: File) {
        openRandomAccess(encryptedFile).use { reader ->
            FileOutputStream(destFile).use { output ->
                val buffer = ByteArray(reader.chunkSize)
                var offset = 0L
                val total = reader.plaintextSize
                while (offset < total) {
                    val read = reader.readAt(offset, buffer, 0, buffer.size)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    offset += read
                }
                output.flush()
                output.fd.sync()
            }
        }
    }

    fun decryptToBytes(encryptedFile: File, maxBytes: Long = Long.MAX_VALUE): ByteArray {
        openRandomAccess(encryptedFile).use { reader ->
            require(reader.plaintextSize <= maxBytes) {
                "File size ${reader.plaintextSize} exceeds limit $maxBytes"
            }
            val out = ByteArrayOutputStream(reader.plaintextSize.toInt())
            val buffer = ByteArray(reader.chunkSize)
            var offset = 0L
            while (offset < reader.plaintextSize) {
                val read = reader.readAt(offset, buffer, 0, buffer.size)
                if (read <= 0) break
                out.write(buffer, 0, read)
                offset += read
            }
            return out.toByteArray()
        }
    }

    fun openRandomAccess(encryptedFile: File): VaultRandomAccessReader {
        val raf = RandomAccessFile(encryptedFile, "r")
        try {
            val fixedHeader = ByteArray(FIXED_HEADER_SIZE)
            raf.readFully(fixedHeader)

            val buf = ByteBuffer.wrap(fixedHeader)
            val magic = ByteArray(4).also { buf.get(it) }
            require(magic.contentEquals(MAGIC)) { "Invalid vault file format" }

            val version = buf.get()
            require(version == FORMAT_VERSION) { "Unsupported vault version: $version" }

            val fileChunkSize = buf.int
            val totalPlaintextSize = buf.long
            val baseNonce = ByteArray(NONCE_SIZE_BYTES).also { buf.get(it) }
            val wrappedDekLen = buf.int
            require(wrappedDekLen in 16..4096) { "Invalid wrapped key length: $wrappedDekLen" }

            val wrappedDek = ByteArray(wrappedDekLen)
            raf.readFully(wrappedDek)

            val headerBytes = ByteArray(FIXED_HEADER_SIZE + wrappedDekLen)
            System.arraycopy(fixedHeader, 0, headerBytes, 0, FIXED_HEADER_SIZE)
            System.arraycopy(wrappedDek, 0, headerBytes, FIXED_HEADER_SIZE, wrappedDekLen)

            val rawDek = keyWrapper.unwrapKey(wrappedDek)
            val dekKey: SecretKey = SecretKeySpec(rawDek, "AES")
            rawDek.fill(0)

            val reader = VaultRandomAccessReader(
                raf = raf,
                dekKey = dekKey,
                baseNonce = baseNonce,
                headerBytes = headerBytes,
                chunkSize = fileChunkSize,
                plaintextSize = totalPlaintextSize
            )
            // Authenticate empty files immediately so header tampering is always caught.
            if (totalPlaintextSize == 0L) {
                reader.verifyEmptyFile()
            }
            return reader
        } catch (t: Throwable) {
            raf.close()
            throw t
        }
    }

    private fun buildHeader(
        chunkSize: Int,
        totalPlaintextSize: Long,
        baseNonce: ByteArray,
        wrappedDek: ByteArray
    ): ByteArray {
        return ByteBuffer.allocate(FIXED_HEADER_SIZE + wrappedDek.size)
            .put(MAGIC)
            .put(FORMAT_VERSION)
            .putInt(chunkSize)
            .putLong(totalPlaintextSize)
            .put(baseNonce)
            .putInt(wrappedDek.size)
            .put(wrappedDek)
            .array()
    }

    private fun encryptChunk(
        cipher: Cipher,
        dekKey: SecretKey,
        baseNonce: ByteArray,
        headerBytes: ByteArray,
        chunkIndex: Int,
        plaintext: ByteArray,
        length: Int
    ): ByteArray {
        val nonce = deriveChunkNonce(baseNonce, chunkIndex)
        val aad = buildChunkAad(headerBytes, chunkIndex)
        cipher.init(Cipher.ENCRYPT_MODE, dekKey, GCMParameterSpec(GCM_TAG_BITS, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(plaintext, 0, length)
    }

    private fun readFully(input: InputStream, buffer: ByteArray, targetLen: Int): Int {
        var total = 0
        while (total < targetLen) {
            val n = input.read(buffer, total, targetLen - total)
            if (n == -1) break
            total += n
        }
        return total
    }

    companion object {
        const val DEFAULT_CHUNK_SIZE = 64 * 1024 // 64 KiB
        const val GCM_TAG_BYTES = 16
        const val GCM_TAG_BITS = 128
        private const val DEK_SIZE_BYTES = 32
        private const val NONCE_SIZE_BYTES = 12
        private const val FORMAT_VERSION: Byte = 2
        private val MAGIC = byteArrayOf('C'.code.toByte(), 'F'.code.toByte(), 'V'.code.toByte(), '2'.code.toByte())
        private const val FIXED_HEADER_SIZE = 4 + 1 + 4 + 8 + 12 + 4 // 33 bytes
        internal const val TRANSFORMATION = "AES/GCM/NoPadding"

        internal fun deriveChunkNonce(baseNonce: ByteArray, chunkIndex: Int): ByteArray {
            val nonce = baseNonce.copyOf()
            val idx = chunkIndex.toLong()
            for (i in 0 until 8) {
                val shift = (7 - i) * 8
                nonce[4 + i] = (nonce[4 + i].toInt() xor ((idx ushr shift) and 0xFF).toInt()).toByte()
            }
            return nonce
        }

        internal fun buildChunkAad(headerBytes: ByteArray, chunkIndex: Int): ByteArray {
            return ByteBuffer.allocate(headerBytes.size + 4)
                .put(headerBytes)
                .putInt(chunkIndex)
                .array()
        }
    }
}

/**
 * Thread-safe O(1) random-access reader for CFV2 encrypted files with single-chunk cache.
 */
class VaultRandomAccessReader internal constructor(
    private val raf: RandomAccessFile,
    private val dekKey: SecretKey,
    private val baseNonce: ByteArray,
    private val headerBytes: ByteArray,
    val chunkSize: Int,
    val plaintextSize: Long
) : Closeable {

    private val lock = Any()
    private val cipher = Cipher.getInstance(ChunkedVaultCrypto.TRANSFORMATION)
    private var cachedChunkIndex: Int = -1
    private var cachedPlaintext: ByteArray = ByteArray(0)
    private var closed = false

    internal fun verifyEmptyFile() {
        synchronized(lock) {
            val encryptedChunk = ByteArray(ChunkedVaultCrypto.GCM_TAG_BYTES)
            raf.seek(headerBytes.size.toLong())
            raf.readFully(encryptedChunk)
            val nonce = ChunkedVaultCrypto.deriveChunkNonce(baseNonce, 0)
            val aad = ChunkedVaultCrypto.buildChunkAad(headerBytes, 0)
            cipher.init(Cipher.DECRYPT_MODE, dekKey, GCMParameterSpec(ChunkedVaultCrypto.GCM_TAG_BITS, nonce))
            cipher.updateAAD(aad)
            cipher.doFinal(encryptedChunk)
        }
    }

    fun readAt(position: Long, dest: ByteArray, offset: Int, size: Int): Int {
        if (size <= 0) return 0
        if (position < 0L || position >= plaintextSize) return -1

        synchronized(lock) {
            check(!closed) { "VaultRandomAccessReader is closed" }
            val maxReadable = min(size.toLong(), plaintextSize - position).toInt()
            var copied = 0
            var currentPos = position

            while (copied < maxReadable) {
                val chunkIndex = (currentPos / chunkSize).toInt()
                val offsetInChunk = (currentPos % chunkSize).toInt()
                val chunkData = loadChunkLocked(chunkIndex)
                val availableInChunk = chunkData.size - offsetInChunk
                val toCopy = min(maxReadable - copied, availableInChunk)
                System.arraycopy(chunkData, offsetInChunk, dest, offset + copied, toCopy)
                copied += toCopy
                currentPos += toCopy
            }
            return copied
        }
    }

    private fun loadChunkLocked(chunkIndex: Int): ByteArray {
        if (chunkIndex == cachedChunkIndex) {
            return cachedPlaintext
        }
        val chunkStartPlaintext = chunkIndex.toLong() * chunkSize.toLong()
        val expectedPlainLen = min(chunkSize.toLong(), plaintextSize - chunkStartPlaintext).toInt()
        val encryptedLen = expectedPlainLen + ChunkedVaultCrypto.GCM_TAG_BYTES
        val fileOffset = headerBytes.size.toLong() +
            chunkIndex.toLong() * (chunkSize.toLong() + ChunkedVaultCrypto.GCM_TAG_BYTES)

        val encryptedChunk = ByteArray(encryptedLen)
        raf.seek(fileOffset)
        raf.readFully(encryptedChunk)

        val nonce = ChunkedVaultCrypto.deriveChunkNonce(baseNonce, chunkIndex)
        val aad = ChunkedVaultCrypto.buildChunkAad(headerBytes, chunkIndex)
        cipher.init(Cipher.DECRYPT_MODE, dekKey, GCMParameterSpec(ChunkedVaultCrypto.GCM_TAG_BITS, nonce))
        cipher.updateAAD(aad)
        val decrypted = cipher.doFinal(encryptedChunk)

        cachedChunkIndex = chunkIndex
        cachedPlaintext = decrypted
        return decrypted
    }

    override fun close() {
        synchronized(lock) {
            if (!closed) {
                closed = true
                cachedPlaintext.fill(0)
                cachedPlaintext = ByteArray(0)
                cachedChunkIndex = -1
                raf.close()
            }
        }
    }
}
