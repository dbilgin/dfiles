package com.dbilgin.dfiles.data.model

import com.dbilgin.dfiles.util.FileMimeTypes
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class FileItem(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    val extension: String,
    val mimeType: String,
    val canCreate: Boolean = true,
    val canRename: Boolean = true,
    val canDelete: Boolean = true,
    val canMove: Boolean = true,
    val hasThumbnail: Boolean = false
) {
    val isImage: Boolean
        get() = mimeType.startsWith("image/")
    
    val isVideo: Boolean
        get() = mimeType.startsWith("video/")
    
    // A type recognized by Android may still need a specialized external viewer.
    val canPreviewImage: Boolean
        get() = when (mimeType) {
            "image/jpeg", "image/png", "image/gif", "image/webp", "image/bmp",
            "image/heic", "image/heif", "image/avif" -> true
            else -> false
        }

    val canPreviewVideo: Boolean
        get() = when (mimeType) {
            "video/mp4", "video/webm", "video/3gpp", "video/x-matroska",
            "video/x-msvideo", "video/quicktime", "video/x-ms-wmv", "video/x-flv" -> true
            else -> false
        }

    val isAudio: Boolean
        get() = mimeType.startsWith("audio/")
    
    val isApk: Boolean
        get() = extension.equals("apk", ignoreCase = true)
    
    val isText: Boolean
        get() = mimeType.startsWith("text/") || 
                extension in listOf("txt", "md", "json", "xml", "html", "css", "js", "kt", "java", "py", "c", "cpp", "h")
    
    val isPdf: Boolean
        get() = mimeType == "application/pdf" || extension.equals("pdf", ignoreCase = true)
    
    val isArchive: Boolean
        get() = extension.lowercase() in listOf("zip", "rar", "7z", "tar", "gz", "bz2")

    val formattedSize: String
        get() = when {
            isDirectory -> ""
            size < 0 -> "Unknown size"
            size < 1024 -> "$size B"
            size < 1024 * 1024 -> "${size / 1024} KB"
            size < 1024 * 1024 * 1024 -> "${size / (1024 * 1024)} MB"
            else -> String.format("%.2f GB", size / (1024.0 * 1024.0 * 1024.0))
        }

    val formattedDate: String
        get() {
            if (lastModified <= 0) return ""
            val sdf = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
            return sdf.format(Date(lastModified))
        }

    companion object {
        fun fromFile(file: File): FileItem {
            val extension = file.extension.lowercase()
            return FileItem(
                name = file.name,
                path = file.absolutePath,
                isDirectory = file.isDirectory,
                size = if (file.isDirectory) 0 else file.length(),
                lastModified = file.lastModified(),
                extension = extension,
                mimeType = FileMimeTypes.resolve(extension)
            )
        }
    }
}

enum class SortType {
    NAME,
    DATE,
    SIZE,
    TYPE
}

enum class SortOrder {
    ASCENDING,
    DESCENDING
}
