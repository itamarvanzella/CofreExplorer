package com.cofre.explorer.vault

import com.cofre.explorer.explorer.FileTimestamps
import com.cofre.explorer.explorer.MimeTypes
import com.cofre.explorer.explorer.SortDirection
import com.cofre.explorer.explorer.SortField
import com.cofre.explorer.explorer.SortOption
import com.cofre.explorer.security.ChunkedVaultCrypto
import com.cofre.explorer.security.VaultRandomAccessReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Manages the private encrypted vault stored inside the app's internal storage (`filesDir`).
 *
 * Security guarantees:
 * 1. Every hidden file is encrypted with per-file AES-256-GCM (CFV2) under an Android Keystore KEK.
 * 2. Filenames and folder trees live only inside an encrypted manifest (`manifest.cfv`).
 * 3. Blobs use opaque UUID names inside private storage with `.nomedia` guards.
 * 4. Original files and folders are removed from shared storage only after encrypted writes are
 *    synced and verified, then immediately purged from Android MediaStore (Google Photos/Gallery).
 */
class VaultRepository(
    private val vaultRootDir: File,
    private val crypto: ChunkedVaultCrypto,
    private val mediaCleaner: MediaIndexCleaner
) {
    private val blobsDir: File = File(vaultRootDir, "blobs")
    private val manifestFile: File = File(vaultRootDir, "manifest.cfv")
    private val manifestTmpFile: File = File(vaultRootDir, "manifest.cfv.tmp")
    private val mutex = Mutex()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    init {
        ensureVaultStructure()
    }

    private fun ensureVaultStructure() {
        vaultRootDir.mkdirs()
        blobsDir.mkdirs()
        // Defense in depth: guarantee Android media scanners never index this directory.
        File(vaultRootDir, ".nomedia").apply { if (!exists()) createNewFile() }
        File(blobsDir, ".nomedia").apply { if (!exists()) createNewFile() }
    }

    private fun readManifestLocked(): VaultManifest {
        ensureVaultStructure()
        if (!manifestFile.exists()) return VaultManifest()
        val plaintext = crypto.decryptToBytes(manifestFile)
        return json.decodeFromString<VaultManifest>(plaintext.toString(Charsets.UTF_8))
    }

    private fun writeManifestLocked(manifest: VaultManifest) {
        ensureVaultStructure()
        val serialized = json.encodeToString(manifest).toByteArray(Charsets.UTF_8)
        crypto.encryptBytes(serialized, manifestTmpFile)
        if (manifestFile.exists() && !manifestFile.delete()) {
            // Fall back to overwrite if rename-replace is restricted
            manifestTmpFile.copyTo(manifestFile, overwrite = true)
            manifestTmpFile.delete()
        } else if (!manifestTmpFile.renameTo(manifestFile)) {
            manifestTmpFile.copyTo(manifestFile, overwrite = true)
            manifestTmpFile.delete()
        }
    }

    suspend fun getAllEntries(): List<VaultEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            readManifestLocked().entries
        }
    }

    suspend fun listChildren(
        parentId: String?,
        sortOption: SortOption = SortOption()
    ): List<VaultEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val filtered = readManifestLocked().entries.filter { it.parentId == parentId }
            sortEntries(filtered, sortOption)
        }
    }

    fun sortEntries(entries: List<VaultEntry>, sortOption: SortOption): List<VaultEntry> {
        val base = compareByDescending<VaultEntry> { it.isDirectory }
        val comparator: Comparator<VaultEntry> = when (sortOption.field) {
            SortField.NAME -> if (sortOption.direction == SortDirection.ASCENDING) {
                base.thenBy { it.name.lowercase() }
            } else {
                base.thenByDescending { it.name.lowercase() }
            }
            SortField.CREATED_DATE -> if (sortOption.direction == SortDirection.ASCENDING) {
                base.thenBy { it.effectiveCreatedAt }.thenBy { it.name.lowercase() }
            } else {
                base.thenByDescending { it.effectiveCreatedAt }.thenBy { it.name.lowercase() }
            }
            SortField.SIZE -> if (sortOption.direction == SortDirection.ASCENDING) {
                base.thenBy { it.sizeBytes }.thenBy { it.name.lowercase() }
            } else {
                base.thenByDescending { it.sizeBytes }.thenBy { it.name.lowercase() }
            }
        }
        return entries.sortedWith(comparator)
    }

    suspend fun getEntry(entryId: String): VaultEntry? = withContext(Dispatchers.IO) {
        mutex.withLock {
            readManifestLocked().entries.firstOrNull { it.id == entryId }
        }
    }

    suspend fun getStats(): VaultStats = withContext(Dispatchers.IO) {
        mutex.withLock {
            val entries = readManifestLocked().entries
            val folders = entries.count { it.isDirectory }
            val files = entries.filterNot { it.isDirectory }
            VaultStats(
                folderCount = folders,
                fileCount = files.size,
                totalBytes = files.sumOf { it.sizeBytes }
            )
        }
    }

    suspend fun getDirectChildCountMap(): Map<String, Int> = withContext(Dispatchers.IO) {
        mutex.withLock {
            readManifestLocked().entries
                .mapNotNull { it.parentId }
                .groupingBy { it }
                .eachCount()
        }
    }

    suspend fun createVaultFolder(name: String, parentId: String?): VaultEntry = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty() && !cleanName.contains('/')) { "Nome de pasta inválido" }

        mutex.withLock {
            val manifest = readManifestLocked()
            val now = System.currentTimeMillis()
            val entry = VaultEntry(
                id = UUID.randomUUID().toString(),
                name = cleanName,
                isDirectory = true,
                parentId = parentId,
                originalPath = "",
                blobFileName = null,
                sizeBytes = 0L,
                mimeType = "inode/directory",
                lastModified = now,
                createdAt = now
            )
            writeManifestLocked(manifest.copy(entries = manifest.entries + entry))
            entry
        }
    }

    suspend fun renameEntry(entryId: String, newName: String): Boolean = withContext(Dispatchers.IO) {
        val cleanName = newName.trim()
        if (cleanName.isEmpty() || cleanName.contains('/')) return@withContext false

        mutex.withLock {
            val manifest = readManifestLocked()
            val exists = manifest.entries.any { it.id == entryId }
            if (!exists) return@withContext false
            val updated = manifest.entries.map { entry ->
                if (entry.id == entryId) entry.copy(name = cleanName) else entry
            }
            writeManifestLocked(manifest.copy(entries = updated))
            true
        }
    }

    /**
     * Encrypts and moves a folder (recursively) or single file into the private vault,
     * deletes originals from shared storage, and purges them from Android MediaStore.
     */
    suspend fun hideSource(
        source: File,
        targetVaultParentId: String? = null,
        onProgress: (VaultOperationProgress) -> Unit = {}
    ): HideResult = withContext(Dispatchers.IO) {
        require(source.exists()) { "Arquivo ou pasta não encontrado: ${source.absolutePath}" }
        require(!source.canonicalPath.startsWith(vaultRootDir.canonicalPath)) {
            "Não é possível ocultar a pasta interna do cofre"
        }

        val allFilesToEncrypt = collectFilesRecursively(source)
        val totalFiles = allFilesToEncrypt.size.coerceAtLeast(1)
        var processedFiles = 0

        val newEntries = mutableListOf<VaultEntry>()
        val createdBlobs = mutableListOf<File>()
        val originalFilePaths = mutableListOf<String>()
        val originalDirectoriesPostOrder = mutableListOf<File>()
        var hiddenFoldersCount = 0
        var hiddenFilesCount = 0

        try {
            fun traverseAndEncrypt(current: File, parentVaultId: String?): String {
                val entryId = UUID.randomUUID().toString()
                if (current.isDirectory) {
                    hiddenFoldersCount++
                    newEntries += VaultEntry(
                        id = entryId,
                        name = current.name,
                        isDirectory = true,
                        parentId = parentVaultId,
                        originalPath = current.absolutePath,
                        blobFileName = null,
                        sizeBytes = 0L,
                        mimeType = "inode/directory",
                        lastModified = current.lastModified(),
                        createdAt = FileTimestamps.creationTimeMillis(current)
                    )
                    val children = current.listFiles()?.sortedBy { it.name.lowercase() }.orEmpty()
                    children.forEach { child ->
                        // Skip stale .nomedia markers inside hidden folder if desired? Better keep user files intact.
                        traverseAndEncrypt(child, entryId)
                    }
                    originalDirectoriesPostOrder += current
                } else {
                    onProgress(VaultOperationProgress(processedFiles, totalFiles, current.name))
                    val blobName = "${UUID.randomUUID()}.cfv"
                    val blobFile = File(blobsDir, blobName)
                    crypto.encryptFile(current, blobFile)
                    require(blobFile.exists() && blobFile.length() > 0L) {
                        "Falha ao gravar arquivo criptografado para ${current.name}"
                    }
                    createdBlobs += blobFile
                    originalFilePaths += current.absolutePath
                    hiddenFilesCount++
                    processedFiles++
                    onProgress(VaultOperationProgress(processedFiles, totalFiles, current.name))

                    newEntries += VaultEntry(
                        id = entryId,
                        name = current.name,
                        isDirectory = false,
                        parentId = parentVaultId,
                        originalPath = current.absolutePath,
                        blobFileName = blobName,
                        sizeBytes = current.length(),
                        mimeType = MimeTypes.fromFileName(current.name),
                        lastModified = current.lastModified(),
                        createdAt = FileTimestamps.creationTimeMillis(current)
                    )
                }
                return entryId
            }

            ensureVaultStructure()
            val rootEntryId = traverseAndEncrypt(source, targetVaultParentId)

            // Commit encrypted manifest BEFORE deleting originals so power loss never loses data.
            mutex.withLock {
                val currentManifest = readManifestLocked()
                writeManifestLocked(currentManifest.copy(entries = currentManifest.entries + newEntries))
            }

            // Now safely remove original files and empty folders from shared storage.
            val pathsToPurge = mutableListOf<String>()
            originalFilePaths.forEach { path ->
                val f = File(path)
                if (f.exists() && f.delete()) {
                    pathsToPurge += path
                } else if (!f.exists()) {
                    pathsToPurge += path
                }
            }
            originalDirectoriesPostOrder.forEach { dir ->
                if (dir.exists()) {
                    dir.delete()
                    pathsToPurge += dir.absolutePath
                }
            }

            // Immediately evict from Android MediaStore / Google Photos / Gallery.
            mediaCleaner.purgeHiddenPaths(pathsToPurge)

            HideResult(
                hiddenFiles = hiddenFilesCount,
                hiddenFolders = hiddenFoldersCount,
                rootEntryId = rootEntryId
            )
        } catch (t: Throwable) {
            // Roll back any unreferenced encrypted blobs created before failure; originals remain untouched.
            createdBlobs.forEach { runCatching { it.delete() } }
            throw t
        }
    }

    /**
     * Decrypts and restores a hidden folder (with all subfolders) or file back to its original path
     * (or `fallbackDirectory` if the entry was created directly inside the vault).
     */
    suspend fun restoreEntry(
        entryId: String,
        fallbackDirectory: File,
        onProgress: (VaultOperationProgress) -> Unit = {}
    ): RestoreResult = withContext(Dispatchers.IO) {
        val manifestSnapshot = mutex.withLock { readManifestLocked() }
        val rootEntry = manifestSnapshot.entries.firstOrNull { it.id == entryId }
            ?: throw IllegalArgumentException("Item não encontrado no cofre")

        val childrenByParent = manifestSnapshot.entries.groupBy { it.parentId }
        val subtreeEntries = collectSubtree(rootEntry, childrenByParent)
        val totalFiles = subtreeEntries.count { !it.isDirectory }.coerceAtLeast(1)
        var processedFiles = 0
        var restoredFolders = 0
        var restoredFiles = 0

        val restoredPaths = mutableListOf<String>()
        val blobsToDelete = mutableListOf<File>()

        val desiredRootTarget = if (rootEntry.originalPath.isNotBlank()) {
            File(rootEntry.originalPath)
        } else {
            File(fallbackDirectory, rootEntry.name)
        }
        val rootTarget = resolveSafeTarget(desiredRootTarget, rootEntry.isDirectory)

        fun restoreRecursive(entry: VaultEntry, target: File) {
            if (entry.isDirectory) {
                if (!target.exists()) {
                    target.mkdirs()
                }
                restoredFolders++
                val children = childrenByParent[entry.id].orEmpty()
                children.forEach { child ->
                    restoreRecursive(child, File(target, child.name))
                }
            } else {
                onProgress(VaultOperationProgress(processedFiles, totalFiles, entry.name))
                val blobName = entry.blobFileName
                    ?: throw IllegalStateException("Blob ausente para ${entry.name}")
                val blobFile = File(blobsDir, blobName)
                require(blobFile.exists()) { "Arquivo criptografado ausente: ${entry.name}" }

                target.parentFile?.mkdirs()
                val safeFileTarget = resolveSafeTarget(target, isDirectory = false)
                crypto.decryptFile(blobFile, safeFileTarget)
                if (entry.lastModified > 0L) {
                    safeFileTarget.setLastModified(entry.lastModified)
                }

                restoredPaths += safeFileTarget.absolutePath
                blobsToDelete += blobFile
                restoredFiles++
                processedFiles++
                onProgress(VaultOperationProgress(processedFiles, totalFiles, entry.name))
            }
        }

        restoreRecursive(rootEntry, rootTarget)

        val idsToRemove = subtreeEntries.map { it.id }.toSet()
        mutex.withLock {
            val latest = readManifestLocked()
            writeManifestLocked(latest.copy(entries = latest.entries.filterNot { it.id in idsToRemove }))
        }

        blobsToDelete.forEach { runCatching { it.delete() } }
        mediaCleaner.reindexRestoredPaths(restoredPaths)

        RestoreResult(
            restoredFiles = restoredFiles,
            restoredFolders = restoredFolders,
            destinationPath = rootTarget.absolutePath
        )
    }

    suspend fun deletePermanently(entryId: String): Int = withContext(Dispatchers.IO) {
        val blobsToDelete = mutableListOf<File>()
        val removedCount = mutex.withLock {
            val manifest = readManifestLocked()
            val root = manifest.entries.firstOrNull { it.id == entryId } ?: return@withLock 0
            val childrenByParent = manifest.entries.groupBy { it.parentId }
            val subtree = collectSubtree(root, childrenByParent)
            val idsToRemove = subtree.map { it.id }.toSet()

            subtree.mapNotNull { it.blobFileName }.forEach { blobName ->
                blobsToDelete += File(blobsDir, blobName)
            }

            writeManifestLocked(manifest.copy(entries = manifest.entries.filterNot { it.id in idsToRemove }))
            subtree.size
        }

        blobsToDelete.forEach { runCatching { it.delete() } }
        removedCount
    }

    fun openRandomAccess(entry: VaultEntry): VaultRandomAccessReader {
        val blobName = requireNotNull(entry.blobFileName) { "Diretórios não possuem conteúdo binário" }
        val blobFile = File(blobsDir, blobName)
        return crypto.openRandomAccess(blobFile)
    }

    suspend fun decryptEntryToFile(entry: VaultEntry, destFile: File) = withContext(Dispatchers.IO) {
        val blobName = requireNotNull(entry.blobFileName) { "Diretórios não possuem conteúdo binário" }
        val blobFile = File(blobsDir, blobName)
        require(blobFile.exists()) { "Arquivo criptografado ausente: ${entry.name}" }
        destFile.parentFile?.mkdirs()
        crypto.decryptFile(blobFile, destFile)
    }

    suspend fun readBytesInMemory(entry: VaultEntry, maxBytes: Long = MAX_IN_MEMORY_BYTES): ByteArray =
        withContext(Dispatchers.IO) {
            val blobName = requireNotNull(entry.blobFileName) { "Diretórios não possuem conteúdo binário" }
            val blobFile = File(blobsDir, blobName)
            crypto.decryptToBytes(blobFile, maxBytes = maxBytes)
        }

    private fun collectFilesRecursively(root: File): List<File> {
        if (!root.isDirectory) return listOf(root)
        val result = mutableListOf<File>()
        val stack = ArrayDeque<File>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            val dir = stack.removeFirst()
            dir.listFiles()?.forEach { child ->
                if (child.isDirectory) stack.add(child) else result += child
            }
        }
        return result
    }

    private fun collectSubtree(
        root: VaultEntry,
        childrenByParent: Map<String?, List<VaultEntry>>
    ): List<VaultEntry> {
        val result = mutableListOf<VaultEntry>()
        val queue = ArrayDeque<VaultEntry>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            result += current
            childrenByParent[current.id]?.forEach { queue.add(it) }
        }
        return result
    }

    private fun resolveSafeTarget(desired: File, isDirectory: Boolean): File {
        if (!desired.exists()) return desired
        if (isDirectory && desired.isDirectory) return desired

        val parent = desired.parentFile ?: return desired
        val name = desired.name
        val dotIndex = if (isDirectory) -1 else name.lastIndexOf('.')
        val base = if (dotIndex > 0) name.substring(0, dotIndex) else name
        val ext = if (dotIndex > 0) name.substring(dotIndex) else ""

        var counter = 1
        while (true) {
            val candidate = File(parent, "$base ($counter)$ext")
            if (!candidate.exists()) return candidate
            counter++
        }
    }

    companion object {
        const val MAX_IN_MEMORY_BYTES = 50L * 1024L * 1024L // 50 MB for direct RAM preview
    }
}
