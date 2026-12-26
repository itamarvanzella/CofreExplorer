package com.cofre.explorer.vault

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.MediaStore
import java.io.File

/**
 * Keeps Android's MediaStore (which powers Google Photos, Gallery, and media pickers)
 * strictly synchronized when files are moved into or restored from the encrypted vault.
 */
interface MediaIndexCleaner {
    fun purgeHiddenPaths(paths: List<String>)
    fun reindexRestoredPaths(paths: List<String>)
}

class AndroidMediaIndexCleaner(private val context: Context) : MediaIndexCleaner {

    override fun purgeHiddenPaths(paths: List<String>) {
        if (paths.isEmpty()) return

        val resolver = context.contentResolver
        val uris = listOf(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Files.getContentUri("external")
        )

        // Batch deletions to stay safely under SQLite's bind parameter limit (999)
        paths.chunked(BATCH_SIZE).forEach { batch ->
            val placeholders = batch.joinToString(",") { "?" }
            val selection = "${MediaStore.MediaColumns.DATA} IN ($placeholders)"
            val args = batch.toTypedArray()

            uris.forEach { uri: Uri ->
                runCatching {
                    resolver.delete(uri, selection, args)
                }
            }
        }

        // Also ask MediaScanner to scan both deleted paths and their parent directories so
        // cached thumbnails/albums in Google Photos and system galleries are evicted immediately.
        val parentDirs = paths.mapNotNull { File(it).parent }.distinct()
        val scanTargets = (paths + parentDirs).distinct().toTypedArray()
        if (scanTargets.isNotEmpty()) {
            runCatching {
                MediaScannerConnection.scanFile(context, scanTargets, null, null)
            }
        }
    }

    override fun reindexRestoredPaths(paths: List<String>) {
        if (paths.isEmpty()) return
        runCatching {
            MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null)
        }
    }

    companion object {
        private const val BATCH_SIZE = 200
    }
}

object NoOpMediaIndexCleaner : MediaIndexCleaner {
    override fun purgeHiddenPaths(paths: List<String>) = Unit
    override fun reindexRestoredPaths(paths: List<String>) = Unit
}
