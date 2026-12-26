package com.cofre.explorer.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import com.cofre.explorer.explorer.LocalFileItem
import com.cofre.explorer.explorer.MimeTypes
import com.cofre.explorer.security.VaultRandomAccessReader
import com.cofre.explorer.vault.VaultEntry
import com.cofre.explorer.vault.VaultRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.math.roundToInt

/**
 * Generates and caches thumbnails for both regular Explorer files and encrypted Vault files.
 *
 * Security:
 * - Vault image and video thumbnails are decoded 100% in memory (AES-256-GCM chunks via RAM or
 *   random-access MediaDataSource) and NEVER written to disk.
 * - [clearVaultCache] evicts all decrypted vault thumbnails immediately when the Vault locks.
 */
class ThumbnailLoader(
    private val context: Context,
    private val vaultRepo: VaultRepository
) {
    private val decodeSemaphore = Semaphore(permits = 3)

    private val explorerCache = object : LruCache<String, Bitmap>(EXPLORER_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
    }

    private val vaultCache = object : LruCache<String, Bitmap>(VAULT_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
    }

    fun getCachedExplorerThumbnail(item: LocalFileItem): Bitmap? {
        return explorerCache.get(explorerCacheKey(item))
    }

    fun getCachedVaultThumbnail(entry: VaultEntry): Bitmap? {
        return vaultCache.get(vaultCacheKey(entry))
    }

    suspend fun loadExplorerThumbnail(item: LocalFileItem): Bitmap? {
        if (item.isDirectory) return null
        val key = explorerCacheKey(item)
        explorerCache.get(key)?.let { return it }

        val effectiveMime = MimeTypes.resolveEffectiveMimeType(item.name, item.mimeType)
        if (!supportsExplorerThumbnail(effectiveMime, item.name)) return null

        return withContext(Dispatchers.IO) {
            decodeSemaphore.withPermit {
                explorerCache.get(key)?.let { return@withPermit it }
                val bmp = runCatching {
                    when {
                        MimeTypes.isImage(effectiveMime) -> decodeLocalImageThumbnail(item.file)
                        MimeTypes.isVideo(effectiveMime) -> decodeLocalVideoThumbnail(item.file)
                        MimeTypes.isPdf(effectiveMime, item.name) -> decodeLocalPdfThumbnail(item.file)
                        MimeTypes.isApk(effectiveMime, item.name) -> decodeLocalApkIcon(item.file)
                        else -> null
                    }
                }.getOrNull()
                if (bmp != null) {
                    explorerCache.put(key, bmp)
                }
                bmp
            }
        }
    }

    suspend fun loadVaultThumbnail(entry: VaultEntry): Bitmap? {
        if (entry.isDirectory || entry.blobFileName == null) return null
        val key = vaultCacheKey(entry)
        vaultCache.get(key)?.let { return it }

        val effectiveMime = MimeTypes.resolveEffectiveMimeType(entry.name, entry.mimeType)
        if (!MimeTypes.isImage(effectiveMime) && !MimeTypes.isVideo(effectiveMime)) return null

        return withContext(Dispatchers.IO) {
            decodeSemaphore.withPermit {
                vaultCache.get(key)?.let { return@withPermit it }
                val bmp = runCatching {
                    when {
                        MimeTypes.isImage(effectiveMime) -> decodeVaultImageThumbnail(entry)
                        MimeTypes.isVideo(effectiveMime) -> decodeVaultVideoThumbnail(entry)
                        else -> null
                    }
                }.getOrNull()
                if (bmp != null) {
                    vaultCache.put(key, bmp)
                }
                bmp
            }
        }
    }

    fun clearVaultCache() {
        vaultCache.evictAll()
    }

    fun clearAllCaches() {
        explorerCache.evictAll()
        vaultCache.evictAll()
    }

    private fun supportsExplorerThumbnail(effectiveMime: String, name: String): Boolean {
        return MimeTypes.isImage(effectiveMime) ||
            MimeTypes.isVideo(effectiveMime) ||
            MimeTypes.isPdf(effectiveMime, name) ||
            MimeTypes.isApk(effectiveMime, name)
    }

    private fun explorerCacheKey(item: LocalFileItem): String =
        "${item.path}:${item.lastModified}:${item.sizeBytes}"

    private fun vaultCacheKey(entry: VaultEntry): String =
        "${entry.id}:${entry.blobFileName}:${entry.sizeBytes}"

    private fun decodeLocalImageThumbnail(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, TARGET_THUMB_PX)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        val orientation = runCatching {
            ExifInterface(file.absolutePath)
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        return applyExifAndScale(raw, orientation, TARGET_THUMB_PX)
    }

    private suspend fun decodeVaultImageThumbnail(entry: VaultEntry): Bitmap? {
        if (entry.sizeBytes > MAX_VAULT_IMAGE_THUMB_SOURCE_BYTES) return null
        val bytes = vaultRepo.readBytesInMemory(entry, maxBytes = MAX_VAULT_IMAGE_THUMB_SOURCE_BYTES)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, TARGET_THUMB_PX)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(bytes))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        return applyExifAndScale(raw, orientation, TARGET_THUMB_PX)
    }

    private fun decodeLocalVideoThumbnail(file: File): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            extractVideoFrame(retriever)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decodeVaultVideoThumbnail(entry: VaultEntry): Bitmap? {
        val reader = vaultRepo.openRandomAccess(entry)
        val retriever = MediaMetadataRetriever()
        val dataSource = ReaderMediaDataSource(reader)
        return try {
            retriever.setDataSource(dataSource)
            extractVideoFrame(retriever)
        } finally {
            runCatching { retriever.release() }
            runCatching { dataSource.close() }
        }
    }

    private fun extractVideoFrame(retriever: MediaMetadataRetriever): Bitmap? {
        val candidateTimesUs = longArrayOf(1_000_000L, 0L)
        for (timeUs in candidateTimesUs) {
            val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                runCatching {
                    retriever.getScaledFrameAtTime(
                        timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        TARGET_THUMB_PX,
                        TARGET_THUMB_PX
                    )
                }.getOrNull()
            } else {
                runCatching {
                    retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull()?.let { scaleDownIfNeeded(it, TARGET_THUMB_PX) }
            }
            if (frame != null) return frame
        }
        return null
    }

    private fun decodeLocalPdfThumbnail(file: File): Bitmap? {
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return try {
            PdfRenderer(pfd).use { renderer ->
                if (renderer.pageCount <= 0) return null
                renderer.openPage(0).use { page ->
                    val ratio = page.width.toFloat() / page.height.toFloat().coerceAtLeast(1f)
                    val width = if (ratio >= 1f) TARGET_THUMB_PX else (TARGET_THUMB_PX * ratio).roundToInt().coerceAtLeast(1)
                    val height = if (ratio >= 1f) (TARGET_THUMB_PX / ratio).roundToInt().coerceAtLeast(1) else TARGET_THUMB_PX
                    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    canvas.drawColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        } finally {
            runCatching { pfd.close() }
        }
    }

    private fun decodeLocalApkIcon(file: File): Bitmap? {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val pkgInfo = pm.getPackageArchiveInfo(file.absolutePath, 0) ?: return null
        val appInfo = pkgInfo.applicationInfo ?: return null
        appInfo.sourceDir = file.absolutePath
        appInfo.publicSourceDir = file.absolutePath
        val drawable = appInfo.loadIcon(pm) ?: return null
        val size = 128
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        return bmp
    }

    private fun computeInSampleSize(width: Int, height: Int, targetPx: Int): Int {
        var sample = 1
        val maxDim = maxOf(width, height)
        while (maxDim / (sample * 2) >= targetPx) {
            sample *= 2
        }
        return sample
    }

    private fun applyExifAndScale(raw: Bitmap, orientation: Int, maxDim: Int): Bitmap {
        val matrix = Matrix()
        var needsTransform = false
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> { matrix.postRotate(90f); needsTransform = true }
            ExifInterface.ORIENTATION_ROTATE_180 -> { matrix.postRotate(180f); needsTransform = true }
            ExifInterface.ORIENTATION_ROTATE_270 -> { matrix.postRotate(270f); needsTransform = true }
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> { matrix.postScale(-1f, 1f); needsTransform = true }
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> { matrix.postScale(1f, -1f); needsTransform = true }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
                needsTransform = true
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
                needsTransform = true
            }
        }
        val rotated = if (needsTransform) {
            runCatching {
                val t = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
                if (t !== raw) raw.recycle()
                t
            }.getOrDefault(raw)
        } else {
            raw
        }
        return scaleDownIfNeeded(rotated, maxDim)
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxDim) return bitmap
        val scale = maxDim.toFloat() / longest.toFloat()
        val newW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val newH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, newW, newH, true)
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    private class ReaderMediaDataSource(
        private val reader: VaultRandomAccessReader
    ) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= reader.plaintextSize) return -1
            return reader.readAt(position, buffer, offset, size)
        }

        override fun getSize(): Long = reader.plaintextSize

        override fun close() {
            reader.close()
        }
    }

    companion object {
        private const val TARGET_THUMB_PX = 240
        private const val EXPLORER_CACHE_BYTES = 16 * 1024 * 1024 // 16 MB
        private const val VAULT_CACHE_BYTES = 24 * 1024 * 1024 // 24 MB
        private const val MAX_VAULT_IMAGE_THUMB_SOURCE_BYTES = 35L * 1024L * 1024L
    }
}
