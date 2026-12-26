package com.cofre.explorer.explorer

import com.cofre.explorer.security.ChunkedVaultCrypto
import com.cofre.explorer.security.SoftwareKeyWrapper
import com.cofre.explorer.ui.screens.VideoSwipeSeekMath
import com.cofre.explorer.vault.NoOpMediaIndexCleaner
import com.cofre.explorer.vault.VaultEntry
import com.cofre.explorer.vault.VaultRepository
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SortingAndSwipeSeekTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun sortOptionTogglesDirectionAndUsesSmartDefaults() {
        val initial = SortOption()
        assertEquals(SortField.NAME, initial.field)
        assertEquals(SortDirection.ASCENDING, initial.direction)

        // Tapping active NAME flips to DESCENDING
        val nameDesc = initial.selectField(SortField.NAME)
        assertEquals(SortField.NAME, nameDesc.field)
        assertEquals(SortDirection.DESCENDING, nameDesc.direction)

        // Switching to CREATED_DATE defaults to DESCENDING (newest first), then toggles to ASCENDING
        val dateDesc = nameDesc.selectField(SortField.CREATED_DATE)
        assertEquals(SortField.CREATED_DATE, dateDesc.field)
        assertEquals(SortDirection.DESCENDING, dateDesc.direction)
        assertEquals(SortDirection.ASCENDING, dateDesc.selectField(SortField.CREATED_DATE).direction)

        // Switching to SIZE defaults to DESCENDING (largest first), then toggles to ASCENDING
        val sizeDesc = dateDesc.selectField(SortField.SIZE)
        assertEquals(SortField.SIZE, sizeDesc.field)
        assertEquals(SortDirection.DESCENDING, sizeDesc.direction)
        assertEquals(SortDirection.ASCENDING, sizeDesc.selectField(SortField.SIZE).direction)
    }

    @Test
    fun explorerSortKeepsFoldersFirstAndSortsByNameCreatedDateAndSize() {
        val repo = FileExplorerRepository()
        val items = listOf(
            LocalFileItem(File("/a"), "zebra.jpg", "/a", false, 500L, 100L, 3000L, 0, "image/jpeg"),
            LocalFileItem(File("/b"), "alpha.mp4", "/b", false, 2000L, 100L, 1000L, 0, "video/mp4"),
            LocalFileItem(File("/c"), "PastaB", "/c", true, 0L, 100L, 2000L, 2, "inode/directory"),
            LocalFileItem(File("/d"), "PastaA", "/d", true, 0L, 100L, 5000L, 1, "inode/directory")
        )

        // Name ascending: PastaA, PastaB, alpha.mp4, zebra.jpg
        val byNameAsc = repo.sortItems(items, SortOption(SortField.NAME, SortDirection.ASCENDING))
        assertEquals(listOf("PastaA", "PastaB", "alpha.mp4", "zebra.jpg"), byNameAsc.map { it.name })

        // Created date descending: PastaA(5000), PastaB(2000), zebra(3000), alpha(1000)
        val byDateDesc = repo.sortItems(items, SortOption(SortField.CREATED_DATE, SortDirection.DESCENDING))
        assertEquals(listOf("PastaA", "PastaB", "zebra.jpg", "alpha.mp4"), byDateDesc.map { it.name })

        // Size ascending: folders first, then zebra(500), alpha(2000)
        val bySizeAsc = repo.sortItems(items, SortOption(SortField.SIZE, SortDirection.ASCENDING))
        assertEquals(listOf("PastaA", "PastaB", "zebra.jpg", "alpha.mp4"), bySizeAsc.map { it.name })

        // Size descending: folders first, then alpha(2000), zebra(500)
        val bySizeDesc = repo.sortItems(items, SortOption(SortField.SIZE, SortDirection.DESCENDING))
        assertEquals(listOf("PastaA", "PastaB", "alpha.mp4", "zebra.jpg"), bySizeDesc.map { it.name })
    }

    @Test
    fun vaultSortUsesEffectiveCreatedAtAndRespectsSizeAndName() {
        val repo = VaultRepository(
            vaultRootDir = tempFolder.newFolder("vault_sort"),
            crypto = ChunkedVaultCrypto(SoftwareKeyWrapper(), chunkSize = 4096),
            mediaCleaner = NoOpMediaIndexCleaner
        )
        val entries = listOf(
            VaultEntry("1", "foto.jpg", false, null, "/f1", "b1.cfv", 100L, "image/jpeg", lastModified = 500L, createdAt = 0L, hiddenAt = 999L),
            VaultEntry("2", "video.mp4", false, null, "/f2", "b2.cfv", 5000L, "video/mp4", lastModified = 900L, createdAt = 2000L, hiddenAt = 999L),
            VaultEntry("3", "Album", true, null, "/d1", null, 0L, "inode/directory", lastModified = 100L, createdAt = 100L, hiddenAt = 999L)
        )

        val byDateDesc = repo.sortEntries(entries, SortOption(SortField.CREATED_DATE, SortDirection.DESCENDING))
        assertEquals(listOf("Album", "video.mp4", "foto.jpg"), byDateDesc.map { it.name })

        val byDateAsc = repo.sortEntries(entries, SortOption(SortField.CREATED_DATE, SortDirection.ASCENDING))
        assertEquals(listOf("Album", "foto.jpg", "video.mp4"), byDateAsc.map { it.name })

        val bySizeDesc = repo.sortEntries(entries, SortOption(SortField.SIZE, SortDirection.DESCENDING))
        assertEquals(listOf("Album", "video.mp4", "foto.jpg"), bySizeDesc.map { it.name })
    }

    @Test
    fun videoSwipeSeekMathComputesAndClampsTargetsAccurately() {
        // Short 40s clip: dragging +25% of 1000px viewport seeks +10s
        assertEquals(
            20_000L,
            VideoSwipeSeekMath.computeTargetPositionMs(
                startPositionMs = 10_000L,
                durationMs = 40_000L,
                dragDeltaPx = 250f,
                viewportWidthPx = 1000f
            )
        )

        // Long 1-hour video: full width capped at 120s, so dragging -50% seeks -60s
        assertEquals(
            240_000L,
            VideoSwipeSeekMath.computeTargetPositionMs(
                startPositionMs = 300_000L,
                durationMs = 3_600_000L,
                dragDeltaPx = -500f,
                viewportWidthPx = 1000f
            )
        )

        // Clamps to [0, duration]
        assertEquals(
            0L,
            VideoSwipeSeekMath.computeTargetPositionMs(5_000L, 60_000L, -500f, 1000f)
        )
        assertEquals(
            60_000L,
            VideoSwipeSeekMath.computeTargetPositionMs(50_000L, 60_000L, 500f, 1000f)
        )

        // Formatting helpers
        assertEquals("01:05", VideoSwipeSeekMath.formatTimeMs(65_000L))
        assertEquals("1:02:03", VideoSwipeSeekMath.formatTimeMs(3_723_000L))
        assertEquals("+00:15", VideoSwipeSeekMath.formatSignedDeltaMs(15_000L))
        assertEquals("-00:08", VideoSwipeSeekMath.formatSignedDeltaMs(-8_000L))

        // Zero duration or zero viewport safely clamps without dividing by zero
        assertEquals(12_000L, VideoSwipeSeekMath.computeTargetPositionMs(12_000L, 0L, 300f, 1000f))
        assertEquals(0L, VideoSwipeSeekMath.computeTargetPositionMs(-5_000L, 0L, 300f, 1000f))
        assertEquals(5_000L, VideoSwipeSeekMath.computeTargetPositionMs(5_000L, 60_000L, 300f, 0f))

        // Small drag seeks smoothly by proportional milliseconds
        assertEquals(
            10_600L,
            VideoSwipeSeekMath.computeTargetPositionMs(10_000L, 60_000L, 10f, 1000f)
        )
    }

    @Test
    fun previewSiblingsFilterSkipsDirectoriesApksAndExternalDocs() {
        val entries = listOf(
            VaultEntry("1", "pasta", true, null, "/p", null, 0L, "inode/directory"),
            VaultEntry("2", "video1.mp4", false, null, "/v1", "b1.cfv", 1000L, "video/mp4"),
            VaultEntry("3", "app.apk", false, null, "/a", "b2.cfv", 1000L, MimeTypes.APK),
            VaultEntry("4", "doc.pdf", false, null, "/d", "b3.cfv", 1000L, MimeTypes.PDF),
            VaultEntry("5", "foto.jpg", false, null, "/f", "b4.cfv", 1000L, "image/jpeg"),
            VaultEntry("6", "video2.mkv", false, null, "/v2", "b5.cfv", 1000L, MimeTypes.OCTET_STREAM)
        )

        val previewable = entries.filter { item ->
            !item.isDirectory && MimeTypes.supportsInAppPreview(
                MimeTypes.resolveEffectiveMimeType(item.name, item.mimeType),
                item.name
            )
        }

        assertEquals(listOf("video1.mp4", "foto.jpg", "video2.mkv"), previewable.map { it.name })
    }
}
