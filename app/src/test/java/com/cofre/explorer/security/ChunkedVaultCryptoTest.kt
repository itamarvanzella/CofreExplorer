package com.cofre.explorer.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.security.GeneralSecurityException
import kotlin.random.Random

class ChunkedVaultCryptoTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newCrypto(chunkSize: Int = 4096): ChunkedVaultCrypto {
        return ChunkedVaultCrypto(SoftwareKeyWrapper(), chunkSize = chunkSize)
    }

    @Test
    fun encryptAndDecryptEmptySmallBoundaryAndMultiChunkFiles() {
        val crypto = newCrypto(chunkSize = 4096)
        val sizes = listOf(0, 1, 137, 4096, 4097, 8192, 25_003)

        for (size in sizes) {
            val plain = Random(size).nextBytes(size)
            val src = tempFolder.newFile("plain_$size.bin").apply { writeBytes(plain) }
            val enc = tempFolder.newFile("enc_$size.cfv")
            val dec = tempFolder.newFile("dec_$size.bin")

            crypto.encryptFile(src, enc)
            if (size >= 32) {
                assertFalse("Ciphertext must not match plaintext", enc.readBytes().contentEquals(plain))
            }
            crypto.decryptFile(enc, dec)

            assertArrayEquals("Round-trip mismatch for size=$size", plain, dec.readBytes())
        }
    }

    @Test
    fun randomAccessSeekingAcrossChunkBoundariesMatchesPlaintext() {
        val crypto = newCrypto(chunkSize = 2048)
        val plain = Random(42).nextBytes(15_321)
        val src = tempFolder.newFile("video.bin").apply { writeBytes(plain) }
        val enc = tempFolder.newFile("video.cfv")

        crypto.encryptFile(src, enc)

        crypto.openRandomAccess(enc).use { reader ->
            assertEquals(plain.size.toLong(), reader.plaintextSize)

            // Read spanning across chunks 1 -> 2 -> 3
            val slice1 = ByteArray(5000)
            val read1 = reader.readAt(1900L, slice1, 0, slice1.size)
            assertEquals(5000, read1)
            assertArrayEquals(plain.copyOfRange(1900, 6900), slice1)

            // Jump backwards into chunk 0
            val slice2 = ByteArray(256)
            val read2 = reader.readAt(100L, slice2, 0, slice2.size)
            assertEquals(256, read2)
            assertArrayEquals(plain.copyOfRange(100, 356), slice2)

            // Read near EOF requesting more than remaining
            val slice3 = ByteArray(1000)
            val read3 = reader.readAt(plain.size - 120L, slice3, 0, slice3.size)
            assertEquals(120, read3)
            assertArrayEquals(plain.copyOfRange(plain.size - 120, plain.size), slice3.copyOf(read3))

            // Past EOF returns -1
            assertEquals(-1, reader.readAt(plain.size.toLong(), slice3, 0, 10))
        }
    }

    @Test
    fun tamperedCiphertextFailsAuthentication() {
        val crypto = newCrypto(chunkSize = 2048)
        val plain = "Segredo super confidencial do Cofre Explorer".repeat(200).toByteArray()
        val enc = tempFolder.newFile("tamper.cfv")
        crypto.encryptBytes(plain, enc)

        // Flip 1 bit near the end of the encrypted file
        RandomAccessFile(enc, "rw").use { raf ->
            val pos = raf.length() - 25
            raf.seek(pos)
            val original = raf.read()
            raf.seek(pos)
            raf.write(original xor 0x01)
        }

        try {
            crypto.decryptToBytes(enc)
            fail("Expected AEAD authentication failure on tampered ciphertext")
        } catch (_: GeneralSecurityException) {
            // Expected
        }
    }
}
