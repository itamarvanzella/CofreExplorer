package com.cofre.explorer.explorer

import android.os.Environment
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.text.DecimalFormat
import kotlin.math.log10
import kotlin.math.pow

data class LocalFileItem(
    val file: File,
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val createdAt: Long,
    val childCount: Int,
    val mimeType: String
)

enum class SortField(val label: String) {
    NAME("Nome"),
    CREATED_DATE("Data de criação"),
    SIZE("Tamanho")
}

enum class SortDirection {
    ASCENDING,
    DESCENDING
}

data class SortOption(
    val field: SortField = SortField.NAME,
    val direction: SortDirection = SortDirection.ASCENDING
) {
    fun selectField(target: SortField): SortOption {
        return if (field == target) {
            copy(
                direction = if (direction == SortDirection.ASCENDING) {
                    SortDirection.DESCENDING
                } else {
                    SortDirection.ASCENDING
                }
            )
        } else {
            SortOption(
                field = target,
                direction = when (target) {
                    SortField.NAME -> SortDirection.ASCENDING
                    SortField.CREATED_DATE -> SortDirection.DESCENDING
                    SortField.SIZE -> SortDirection.DESCENDING
                }
            )
        }
    }
}

object FileTimestamps {
    fun creationTimeMillis(file: File): Long {
        val attrTime = runCatching {
            val attrs = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
            attrs.creationTime()?.toMillis() ?: 0L
        }.getOrDefault(0L)
        return if (attrTime > 0L) attrTime else file.lastModified()
    }
}

data class QuickShortcut(
    val label: String,
    val path: String,
    val iconKey: String
)

object MimeTypes {
    const val APK = "application/vnd.android.package-archive"
    const val PDF = "application/pdf"
    const val OCTET_STREAM = "application/octet-stream"

    fun fromFileName(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        val mapped = when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "heic", "heif" -> "image/heic"
            "bmp" -> "image/bmp"
            "svg" -> "image/svg+xml"
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "avi" -> "video/x-msvideo"
            "3gp" -> "video/3gpp"
            "ts" -> "video/mp2t"
            "flv" -> "video/x-flv"
            "wmv" -> "video/x-ms-wmv"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "m4a", "aac" -> "audio/mp4"
            "ogg", "opus" -> "audio/ogg"
            "flac" -> "audio/flac"
            "pdf" -> PDF
            "txt", "md", "log", "csv", "json", "xml", "kt", "java", "py", "js", "ini", "conf" -> "text/plain"
            "html", "htm" -> "text/html"
            "epub" -> "application/epub+zip"
            "zip" -> "application/zip"
            "rar" -> "application/vnd.rar"
            "7z" -> "application/x-7z-compressed"
            "tar" -> "application/x-tar"
            "gz", "tgz" -> "application/gzip"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xls" -> "application/vnd.ms-excel"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "ppt" -> "application/vnd.ms-powerpoint"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            "apk" -> APK
            "vcf" -> "text/vcard"
            "ics" -> "text/calendar"
            else -> null
        }
        if (mapped != null) return mapped
        if (ext.isEmpty()) return OCTET_STREAM
        return runCatching {
            android.webkit.MimeTypeMap.getSingleton()?.getMimeTypeFromExtension(ext)
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: OCTET_STREAM
    }

    fun resolveEffectiveMimeType(fileName: String, storedMimeType: String): String {
        val byExtension = fromFileName(fileName)
        return when {
            byExtension != OCTET_STREAM -> byExtension
            storedMimeType.isNotBlank() -> storedMimeType
            else -> OCTET_STREAM
        }
    }

    fun isImage(mimeType: String): Boolean = mimeType.startsWith("image/") && mimeType != "image/svg+xml"
    fun isVideo(mimeType: String): Boolean = mimeType.startsWith("video/")
    fun isAudio(mimeType: String): Boolean = mimeType.startsWith("audio/")
    fun isText(mimeType: String): Boolean =
        mimeType == "text/plain" || mimeType == "text/csv" || mimeType == "application/json"

    fun isApk(mimeType: String, fileName: String = ""): Boolean =
        mimeType == APK || fileName.lowercase().endsWith(".apk")

    fun isPdf(mimeType: String, fileName: String = ""): Boolean =
        mimeType == PDF || fileName.lowercase().endsWith(".pdf")

    fun isArchive(mimeType: String, fileName: String = ""): Boolean {
        val lower = fileName.lowercase()
        return mimeType in setOf(
            "application/zip",
            "application/vnd.rar",
            "application/x-7z-compressed",
            "application/x-tar",
            "application/gzip"
        ) || lower.endsWith(".zip") || lower.endsWith(".rar") || lower.endsWith(".7z") ||
            lower.endsWith(".tar") || lower.endsWith(".gz") || lower.endsWith(".tgz")
    }

    fun supportsInAppPreview(mimeType: String, fileName: String = ""): Boolean {
        val effective = resolveEffectiveMimeType(fileName, mimeType)
        return isImage(effective) || isVideo(effective) || isAudio(effective) || isText(effective)
    }
}

object Formatters {
    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
        val value = bytes / 1024.0.pow(digitGroups.toDouble())
        return "${DecimalFormat("#,##0.#").format(value)} ${units[digitGroups]}"
    }
}

class FileExplorerRepository {

    fun getStorageRoot(): File {
        return Environment.getExternalStorageDirectory()
    }

    fun getQuickShortcuts(): List<QuickShortcut> {
        val root = getStorageRoot()
        val candidates = listOf(
            QuickShortcut("Armazenamento", root.absolutePath, "storage"),
            QuickShortcut("Câmera", File(root, "DCIM/Camera").absolutePath, "camera"),
            QuickShortcut("DCIM", File(root, "DCIM").absolutePath, "photos"),
            QuickShortcut("Imagens", File(root, "Pictures").absolutePath, "pictures"),
            QuickShortcut("Downloads", File(root, "Download").absolutePath, "download"),
            QuickShortcut("Vídeos", File(root, "Movies").absolutePath, "video"),
            QuickShortcut("Documentos", File(root, "Documents").absolutePath, "docs"),
            QuickShortcut(
                "WhatsApp",
                File(root, "Android/media/com.whatsapp/WhatsApp/Media").absolutePath,
                "chat"
            )
        )
        return candidates.filter { it.iconKey == "storage" || File(it.path).exists() }
    }

    fun listDirectory(
        directory: File,
        sortOption: SortOption = SortOption(),
        showDotFiles: Boolean = false
    ): List<LocalFileItem> {
        val files = directory.listFiles() ?: return emptyList()
        val items = files
            .filter { showDotFiles || !it.name.startsWith(".") }
            .map { file ->
                val isDir = file.isDirectory
                LocalFileItem(
                    file = file,
                    name = file.name,
                    path = file.absolutePath,
                    isDirectory = isDir,
                    sizeBytes = if (isDir) 0L else file.length(),
                    lastModified = file.lastModified(),
                    createdAt = FileTimestamps.creationTimeMillis(file),
                    childCount = if (isDir) (file.list()?.size ?: 0) else 0,
                    mimeType = if (isDir) "inode/directory" else MimeTypes.fromFileName(file.name)
                )
            }
        return sortItems(items, sortOption)
    }

    fun sortItems(items: List<LocalFileItem>, sortOption: SortOption): List<LocalFileItem> {
        val base = compareByDescending<LocalFileItem> { it.isDirectory }
        val comparator: Comparator<LocalFileItem> = when (sortOption.field) {
            SortField.NAME -> if (sortOption.direction == SortDirection.ASCENDING) {
                base.thenBy { it.name.lowercase() }
            } else {
                base.thenByDescending { it.name.lowercase() }
            }
            SortField.CREATED_DATE -> if (sortOption.direction == SortDirection.ASCENDING) {
                base.thenBy { it.createdAt }.thenBy { it.name.lowercase() }
            } else {
                base.thenByDescending { it.createdAt }.thenBy { it.name.lowercase() }
            }
            SortField.SIZE -> if (sortOption.direction == SortDirection.ASCENDING) {
                base.thenBy { it.sizeBytes }.thenBy { it.name.lowercase() }
            } else {
                base.thenByDescending { it.sizeBytes }.thenBy { it.name.lowercase() }
            }
        }
        return items.sortedWith(comparator)
    }

    fun createFolder(parent: File, name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty() || clean.contains('/')) return false
        val target = File(parent, clean)
        return !target.exists() && target.mkdirs()
    }

    fun rename(file: File, newName: String): Boolean {
        val clean = newName.trim()
        if (clean.isEmpty() || clean.contains('/')) return false
        val target = File(file.parentFile ?: return false, clean)
        if (target.exists()) return false
        return file.renameTo(target)
    }

    fun deleteRecursively(file: File): Boolean {
        return file.deleteRecursively()
    }

    fun copyItem(source: File, destDir: File): File {
        require(source.exists()) { "Item não encontrado: ${source.name}" }
        if (!destDir.exists()) destDir.mkdirs()
        require(destDir.isDirectory) { "Pasta de destino inválida" }

        if (source.isDirectory && isSameOrDescendant(source, destDir)) {
            throw IllegalArgumentException("Não é possível copiar \"${source.name}\" para dentro dela mesma.")
        }

        val target = resolveUniqueTarget(destDir, source.name, source.isDirectory)
        copyRecursivelyPreservingMeta(source, target)
        return target
    }

    fun moveItem(source: File, destDir: File): File {
        require(source.exists()) { "Item não encontrado: ${source.name}" }
        if (!destDir.exists()) destDir.mkdirs()
        require(destDir.isDirectory) { "Pasta de destino inválida" }

        if (source.parentFile?.canonicalPath == destDir.canonicalPath) {
            return source
        }
        if (source.isDirectory && isSameOrDescendant(source, destDir)) {
            throw IllegalArgumentException("Não é possível mover \"${source.name}\" para dentro dela mesma.")
        }

        val target = resolveUniqueTarget(destDir, source.name, source.isDirectory)
        if (source.renameTo(target)) {
            return target
        }

        // Cross-filesystem fallback: copy recursively, verify, then delete original
        copyRecursivelyPreservingMeta(source, target)
        require(target.exists()) { "Falha ao transferir \"${source.name}\"" }
        source.deleteRecursively()
        return target
    }

    private fun isSameOrDescendant(ancestorDir: File, candidateDir: File): Boolean {
        val ancestorPath = ancestorDir.canonicalPath
        val candidatePath = candidateDir.canonicalPath
        return candidatePath == ancestorPath || candidatePath.startsWith("$ancestorPath${File.separator}")
    }

    private fun copyRecursivelyPreservingMeta(source: File, target: File) {
        if (source.isDirectory) {
            if (!target.exists()) target.mkdirs()
            source.listFiles()?.forEach { child ->
                copyRecursivelyPreservingMeta(child, File(target, child.name))
            }
            runCatching { target.setLastModified(source.lastModified()) }
        } else {
            target.parentFile?.mkdirs()
            source.copyTo(target, overwrite = false)
            runCatching { target.setLastModified(source.lastModified()) }
        }
    }

    private fun resolveUniqueTarget(destDir: File, name: String, isDirectory: Boolean): File {
        val initial = File(destDir, name)
        if (!initial.exists()) return initial

        val dotIndex = if (isDirectory) -1 else name.lastIndexOf('.')
        val base = if (dotIndex > 0) name.substring(0, dotIndex) else name
        val ext = if (dotIndex > 0) name.substring(dotIndex) else ""

        var counter = 1
        while (true) {
            val candidate = File(destDir, "$base ($counter)$ext")
            if (!candidate.exists()) return candidate
            counter++
        }
    }
}
