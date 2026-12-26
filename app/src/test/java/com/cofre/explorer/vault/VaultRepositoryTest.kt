package com.cofre.explorer.vault

import com.cofre.explorer.explorer.MimeTypes
import com.cofre.explorer.security.ChunkedVaultCrypto
import com.cofre.explorer.security.SoftwareKeyWrapper
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

private class RecordingMediaCleaner : MediaIndexCleaner {
    val purged = mutableListOf<String>()
    val reindexed = mutableListOf<String>()

    override fun purgeHiddenPaths(paths: List<String>) {
        purged += paths
    }

    override fun reindexRestoredPaths(paths: List<String>) {
        reindexed += paths
    }
}

class VaultRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun hideFolderEncryptsDeletesOriginalsPurgesMediaStoreAndRestoresCleanly() = runTest {
        val vaultDir = tempFolder.newFolder("private_vault")
        val sharedStorage = tempFolder.newFolder("shared_storage")
        val cleaner = RecordingMediaCleaner()
        val repo = VaultRepository(
            vaultRootDir = vaultDir,
            crypto = ChunkedVaultCrypto(SoftwareKeyWrapper(), chunkSize = 4096),
            mediaCleaner = cleaner
        )

        // Create nested folder with photos and docs
        val secretAlbum = File(sharedStorage, "FotosPessoais").apply { mkdirs() }
        val subFolder = File(secretAlbum, "Viagem").apply { mkdirs() }
        val photoBytes = ByteArray(12_345) { (it % 251).toByte() }
        val noteBytes = "Notas confidenciais".toByteArray()
        val photo1 = File(secretAlbum, "praia.jpg").apply { writeBytes(photoBytes) }
        val note1 = File(subFolder, "diario.txt").apply { writeBytes(noteBytes) }

        val hideResult = repo.hideSource(secretAlbum)

        assertEquals(2, hideResult.hiddenFiles)
        assertEquals(2, hideResult.hiddenFolders)

        // Originals must no longer exist in shared storage
        assertFalse(secretAlbum.exists())
        assertFalse(photo1.exists())
        assertFalse(note1.exists())

        // MediaStore cleaner must have been called for all original paths
        assertTrue(cleaner.purged.contains(photo1.absolutePath))
        assertTrue(cleaner.purged.contains(note1.absolutePath))

        // .nomedia guard files must exist inside vault
        assertTrue(File(vaultDir, ".nomedia").exists())
        assertTrue(File(vaultDir, "blobs/.nomedia").exists())

        // Encrypted manifest must NOT contain plaintext filenames
        val manifestBytes = File(vaultDir, "manifest.cfv").readBytes()
        val manifestAscii = manifestBytes.toString(Charsets.ISO_8859_1)
        assertFalse(manifestAscii.contains("FotosPessoais"))
        assertFalse(manifestAscii.contains("praia.jpg"))

        // Vault listing shows root folder and nested content
        val rootEntries = repo.listChildren(null)
        assertEquals(1, rootEntries.size)
        val hiddenAlbum = rootEntries.first()
        assertEquals("FotosPessoais", hiddenAlbum.name)

        val albumChildren = repo.listChildren(hiddenAlbum.id)
        assertEquals(2, albumChildren.size) // Viagem folder + praia.jpg
        val hiddenPhoto = albumChildren.first { !it.isDirectory }
        assertArrayEquals(photoBytes, repo.readBytesInMemory(hiddenPhoto))

        // decryptEntryToFile matches original bytes without removing entry from vault
        val stagedCopy = tempFolder.newFile("staged_copy.jpg")
        repo.decryptEntryToFile(hiddenPhoto, stagedCopy)
        assertArrayEquals(photoBytes, stagedCopy.readBytes())
        assertEquals(1, repo.listChildren(null).size)

        // Restore entire folder back to original path
        val restoreResult = repo.restoreEntry(hiddenAlbum.id, fallbackDirectory = sharedStorage)
        assertEquals(2, restoreResult.restoredFiles)
        assertEquals(2, restoreResult.restoredFolders)

        assertTrue(secretAlbum.exists())
        assertArrayEquals(photoBytes, photo1.readBytes())
        assertArrayEquals(noteBytes, note1.readBytes())
        assertTrue(cleaner.reindexed.contains(photo1.absolutePath))
        assertTrue(cleaner.reindexed.contains(note1.absolutePath))

        // Vault should now be empty
        assertEquals(0, repo.getAllEntries().size)
    }

    @Test
    fun deletePermanentlyRemovesBlobsAndManifestEntries() = runTest {
        val vaultDir = tempFolder.newFolder("private_vault_del")
        val sharedStorage = tempFolder.newFolder("shared_del")
        val repo = VaultRepository(
            vaultRootDir = vaultDir,
            crypto = ChunkedVaultCrypto(SoftwareKeyWrapper(), chunkSize = 4096),
            mediaCleaner = NoOpMediaIndexCleaner
        )

        val file = File(sharedStorage, "doc.txt").apply { writeText("apagar") }
        val hidden = repo.hideSource(file)
        val blobsBefore = File(vaultDir, "blobs").listFiles()?.filter { it.name.endsWith(".cfv") }.orEmpty()
        assertEquals(1, blobsBefore.size)

        val removed = repo.deletePermanently(hidden.rootEntryId)
        assertEquals(1, removed)
        assertEquals(0, repo.getAllEntries().size)
        val blobsAfter = File(vaultDir, "blobs").listFiles()?.filter { it.name.endsWith(".cfv") }.orEmpty()
        assertEquals(0, blobsAfter.size)
    }

    @Test
    fun mimeTypeHelpersRouteApkDocumentsAndMediaProperly() {
        assertTrue(MimeTypes.isApk(MimeTypes.OCTET_STREAM, "jogo.APK"))
        assertEquals(MimeTypes.APK, MimeTypes.resolveEffectiveMimeType("jogo.apk", MimeTypes.OCTET_STREAM))
        assertFalse(MimeTypes.supportsInAppPreview(MimeTypes.APK, "jogo.apk"))
        assertFalse(MimeTypes.supportsInAppPreview(MimeTypes.PDF, "manual.pdf"))
        assertTrue(MimeTypes.supportsInAppPreview("video/mp4", "clipe.mp4"))
        assertTrue(MimeTypes.supportsInAppPreview("image/jpeg", "foto.jpg"))
        assertTrue(MimeTypes.supportsInAppPreview("audio/mpeg", "audio.mp3"))
        assertTrue(MimeTypes.supportsInAppPreview("text/plain", "notas.txt"))
        assertFalse(MimeTypes.supportsInAppPreview("text/html", "pagina.html"))
        assertTrue(MimeTypes.isPdf(MimeTypes.OCTET_STREAM, "boleto.pdf"))
        assertTrue(MimeTypes.isArchive(MimeTypes.OCTET_STREAM, "backup.zip"))
    }
}
