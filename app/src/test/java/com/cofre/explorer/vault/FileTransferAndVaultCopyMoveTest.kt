package com.cofre.explorer.vault

import com.cofre.explorer.explorer.FileExplorerRepository
import com.cofre.explorer.security.ChunkedVaultCrypto
import com.cofre.explorer.security.SoftwareKeyWrapper
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileTransferAndVaultCopyMoveTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun explorerCopyAndMoveHandleRecursionCollisionsAndCycleProtection() {
        val repo = FileExplorerRepository()
        val dirA = tempFolder.newFolder("dirA")
        val dirB = tempFolder.newFolder("dirB")

        val sub = File(dirA, "Album").apply { mkdirs() }
        val photo = File(sub, "foto.jpg").apply { writeBytes("img-data".toByteArray()) }

        // Copy folder to dirB
        val copied = repo.copyItem(sub, dirB)
        assertTrue(copied.isDirectory)
        assertEquals("Album", copied.name)
        assertArrayEquals("img-data".toByteArray(), File(copied, "foto.jpg").readBytes())
        assertTrue(sub.exists()) // original remains

        // Second copy to same dirB resolves collision without overwriting
        val copied2 = repo.copyItem(sub, dirB)
        assertEquals("Album (1)", copied2.name)
        assertArrayEquals("img-data".toByteArray(), File(copied2, "foto.jpg").readBytes())

        // Copying folder into its own descendant must throw
        val nestedDest = File(sub, "inside").apply { mkdirs() }
        try {
            repo.copyItem(sub, nestedDest)
            fail("Expected cycle exception on copying folder into itself")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        // Move single file from sub to dirB
        val movedPhoto = repo.moveItem(photo, dirB)
        assertEquals(File(dirB, "foto.jpg").absolutePath, movedPhoto.absolutePath)
        assertFalse(photo.exists())
        assertArrayEquals("img-data".toByteArray(), movedPhoto.readBytes())
    }

    @Test
    fun vaultMoveAndCopyEntriesPreserveEncryptionAvoidCyclesAndCloneBlobs() = runTest {
        val vaultDir = tempFolder.newFolder("vault_ops")
        val sharedDir = tempFolder.newFolder("shared_ops")
        val repo = VaultRepository(
            vaultRootDir = vaultDir,
            crypto = ChunkedVaultCrypto(SoftwareKeyWrapper(), chunkSize = 4096),
            mediaCleaner = NoOpMediaIndexCleaner
        )

        val folder1 = repo.createVaultFolder("Pasta1", null)
        val folder2 = repo.createVaultFolder("Pasta2", null)
        val subOf1 = repo.createVaultFolder("Sub1", folder1.id)

        val srcFile = File(sharedDir, "segredo.txt").apply { writeText("conteudo secreto") }
        val hidden = repo.hideSource(srcFile, targetVaultParentId = subOf1.id)

        // Moving Pasta1 into its own child Sub1 must fail
        try {
            repo.moveEntries(listOf(folder1.id), subOf1.id)
            fail("Expected cycle exception on moving Vault folder into descendant")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        // Copy Pasta1 (with Sub1 and segredo.txt) into Pasta2
        val copiedRoots = repo.copyEntries(listOf(folder1.id), folder2.id)
        assertEquals(1, copiedRoots)

        val pasta2Children = repo.listChildren(folder2.id)
        assertEquals(1, pasta2Children.size)
        val copiedPasta1 = pasta2Children.first()
        assertEquals("Pasta1", copiedPasta1.name)
        val copiedSub1 = repo.listChildren(copiedPasta1.id).first()
        val copiedSecret = repo.listChildren(copiedSub1.id).first()
        val originalSecret = repo.getEntry(hidden.rootEntryId)!!

        // Must have distinct blob files so deleting one doesn't break the other
        assertNotEquals(originalSecret.blobFileName, copiedSecret.blobFileName)
        assertEquals("conteudo secreto", repo.readBytesInMemory(copiedSecret).toString(Charsets.UTF_8))

        // Delete original and confirm cloned copy still decrypts intact
        repo.deletePermanently(folder1.id)
        assertEquals("conteudo secreto", repo.readBytesInMemory(copiedSecret).toString(Charsets.UTF_8))

        // Move copiedSecret straight to Vault root
        val moved = repo.moveEntries(listOf(copiedSecret.id), null)
        assertEquals(1, moved)
        assertTrue(repo.listChildren(null).any { it.id == copiedSecret.id })
    }

    @Test
    fun crossBoundaryCopyAndCutBetweenExplorerAndVaultWorkCleanly() = runTest {
        val vaultDir = tempFolder.newFolder("vault_cross")
        val explorerA = tempFolder.newFolder("explorerA")
        val explorerB = tempFolder.newFolder("explorerB")
        val repo = VaultRepository(
            vaultRootDir = vaultDir,
            crypto = ChunkedVaultCrypto(SoftwareKeyWrapper(), chunkSize = 4096),
            mediaCleaner = NoOpMediaIndexCleaner
        )

        // Copy from Explorer -> Vault (keepOriginal = true)
        val doc = File(explorerA, "relatorio.pdf").apply { writeText("PDF-DATA") }
        val vaultFolder = repo.createVaultFolder("Docs", null)
        val copiedIntoVault = repo.hideSource(doc, targetVaultParentId = vaultFolder.id, keepOriginal = true)

        assertTrue("Original must remain when copying into Vault", doc.exists())
        assertEquals(1, repo.listChildren(vaultFolder.id).size)

        // Copy from Vault -> Explorer (keepInVault = true)
        val copyOut = repo.exportOrRestoreEntryToDirectory(
            entryId = copiedIntoVault.rootEntryId,
            targetDirectory = explorerB,
            keepInVault = true
        )
        assertEquals(1, copyOut.restoredFiles)
        assertEquals("PDF-DATA", File(copyOut.destinationPath).readText())
        assertEquals(1, repo.listChildren(vaultFolder.id).size) // still in vault

        // Cut/Move from Vault -> Explorer (keepInVault = false)
        val moveOut = repo.exportOrRestoreEntryToDirectory(
            entryId = copiedIntoVault.rootEntryId,
            targetDirectory = explorerB,
            keepInVault = false
        )
        assertTrue(File(moveOut.destinationPath).name == "relatorio (1).pdf")
        assertEquals("PDF-DATA", File(moveOut.destinationPath).readText())
        assertEquals(0, repo.listChildren(vaultFolder.id).size) // removed from vault
    }
}
