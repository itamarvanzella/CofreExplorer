package com.cofre.explorer.vault

import kotlinx.serialization.Serializable

@Serializable
data class VaultManifest(
    val version: Int = 1,
    val entries: List<VaultEntry> = emptyList()
)

@Serializable
data class VaultEntry(
    val id: String,
    val name: String,
    val isDirectory: Boolean,
    val parentId: String? = null,
    val originalPath: String,
    val blobFileName: String? = null,
    val sizeBytes: Long = 0L,
    val mimeType: String = "application/octet-stream",
    val lastModified: Long = 0L,
    val createdAt: Long = 0L,
    val hiddenAt: Long = System.currentTimeMillis()
) {
    val effectiveCreatedAt: Long
        get() = when {
            createdAt > 0L -> createdAt
            lastModified > 0L -> lastModified
            else -> hiddenAt
        }
}

data class VaultStats(
    val folderCount: Int,
    val fileCount: Int,
    val totalBytes: Long
)

data class VaultOperationProgress(
    val processedFiles: Int,
    val totalFiles: Int,
    val currentName: String
)

data class HideResult(
    val hiddenFiles: Int,
    val hiddenFolders: Int,
    val rootEntryId: String
)

data class RestoreResult(
    val restoredFiles: Int,
    val restoredFolders: Int,
    val destinationPath: String
)
