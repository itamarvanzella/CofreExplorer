package com.cofre.explorer.vault

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Stages decrypted vault files into a private, ephemeral cache directory (`cacheDir/vault_open_session`)
 * guarded by `.nomedia` so external viewers and Android's PackageInstaller can open/install them
 * without restoring them to shared storage (invisible to Google Photos, Gallery, and other explorers).
 *
 * All staged files are wiped immediately when the Vault locks, the ViewModel clears, or the app starts.
 */
class VaultSessionFileBridge(
    private val sessionRootDir: File
) {
    private val mutex = Mutex()

    fun ensureSessionDir(): File {
        if (!sessionRootDir.exists()) {
            sessionRootDir.mkdirs()
        }
        val noMedia = File(sessionRootDir, ".nomedia")
        if (!noMedia.exists()) {
            runCatching { noMedia.createNewFile() }
        }
        return sessionRootDir
    }

    suspend fun stageEntry(
        entry: VaultEntry,
        decryptTo: suspend (File) -> Unit
    ): File = withContext(Dispatchers.IO) {
        mutex.withLock {
            val root = ensureSessionDir()
            val entryDir = File(root, sanitizeDirectorySegment(entry.id)).apply {
                if (!exists()) mkdirs()
            }
            val safeFileName = sanitizeFileName(entry.name)
            val targetFile = File(entryDir, safeFileName)
            val partFile = File(entryDir, "$safeFileName.part")

            if (targetFile.exists() && targetFile.length() == entry.sizeBytes && entry.sizeBytes >= 0L) {
                return@withLock targetFile
            }

            if (partFile.exists()) {
                partFile.delete()
            }

            try {
                decryptTo(partFile)
                if (targetFile.exists() && !targetFile.delete()) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                } else if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }
                if (entry.lastModified > 0L) {
                    runCatching { targetFile.setLastModified(entry.lastModified) }
                }
                targetFile
            } catch (t: Throwable) {
                runCatching { partFile.delete() }
                runCatching {
                    if (targetFile.exists()) targetFile.delete()
                }
                throw t
            }
        }
    }

    suspend fun clearSession() = withContext(Dispatchers.IO) {
        mutex.withLock {
            clearSessionInternal()
        }
    }

    fun clearSessionBlocking() {
        clearSessionInternal()
    }

    private fun clearSessionInternal() {
        if (!sessionRootDir.exists()) return
        sessionRootDir.listFiles()?.forEach { child ->
            runCatching { child.deleteRecursively() }
        }
    }

    internal fun sanitizeFileName(rawName: String): String {
        val cleaned = rawName
            .replace('/', '_')
            .replace('\\', '_')
            .replace('\u0000', '_')
            .trim()
        if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") {
            return "arquivo"
        }
        // Preserve extension while keeping filename safe across filesystems
        val maxLen = 120
        if (cleaned.length <= maxLen) return cleaned
        val dotIndex = cleaned.lastIndexOf('.')
        return if (dotIndex in 1 until cleaned.lastIndex) {
            val ext = cleaned.substring(dotIndex).take(20)
            val base = cleaned.substring(0, (maxLen - ext.length).coerceAtLeast(1))
            "$base$ext"
        } else {
            cleaned.take(maxLen)
        }
    }

    private fun sanitizeDirectorySegment(rawId: String): String {
        val cleaned = rawId.replace(Regex("[^a-zA-Z0-9._-]"), "_").trim('.')
        return cleaned.ifEmpty { "entry" }
    }
}
