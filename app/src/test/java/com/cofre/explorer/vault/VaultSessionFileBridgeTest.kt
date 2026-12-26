package com.cofre.explorer.vault

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class VaultSessionFileBridgeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun stagesFileWithNoMediaSanitizesNameReusesCacheAndClearsCleanly() = runTest {
        val sessionDir = File(tempFolder.root, "vault_open_session")
        val bridge = VaultSessionFileBridge(sessionDir)

        val payload = "PK\u0003\u0004fake-apk-content".toByteArray()
        val entry = VaultEntry(
            id = "entry-apk-1",
            name = "../pasta/Meu App Secreto.apk",
            isDirectory = false,
            originalPath = "/sdcard/Download/app.apk",
            blobFileName = "abc.cfv",
            sizeBytes = payload.size.toLong(),
            mimeType = "application/vnd.android.package-archive"
        )

        var decryptCalls = 0
        val staged1 = bridge.stageEntry(entry) { dest ->
            decryptCalls++
            dest.writeBytes(payload)
        }

        assertEquals(1, decryptCalls)
        assertTrue(staged1.exists())
        assertTrue(staged1.name.endsWith(".apk"))
        assertFalse(staged1.name.contains("/"))
        assertFalse(staged1.name.contains("\\"))
        assertTrue(File(sessionDir, ".nomedia").exists())
        assertArrayEquals(payload, staged1.readBytes())

        // Second call for the same entry & size reuses the already-staged file
        val staged2 = bridge.stageEntry(entry) { dest ->
            decryptCalls++
            dest.writeBytes(payload)
        }
        assertEquals(1, decryptCalls)
        assertEquals(staged1.absolutePath, staged2.absolutePath)

        // Clearing session wipes every staged file and subdirectory
        bridge.clearSession()
        assertFalse(staged1.exists())
        assertEquals(0, sessionDir.listFiles()?.size ?: 0)
    }

    @Test
    fun failedDecryptCleansUpPartialFile() = runTest {
        val sessionDir = File(tempFolder.root, "vault_open_session_err")
        val bridge = VaultSessionFileBridge(sessionDir)

        val entry = VaultEntry(
            id = "entry-pdf-err",
            name = "contrato.pdf",
            isDirectory = false,
            originalPath = "/sdcard/Download/contrato.pdf",
            blobFileName = "err.cfv",
            sizeBytes = 100L,
            mimeType = "application/pdf"
        )

        var threw = false
        try {
            bridge.stageEntry(entry) { dest ->
                dest.writeBytes(ByteArray(12))
                error("Corrupted chunk")
            }
        } catch (_: IllegalStateException) {
            threw = true
        }

        assertTrue(threw)
        val entryDir = File(sessionDir, "entry-pdf-err")
        assertEquals(0, entryDir.listFiles()?.size ?: 0)
    }
}
