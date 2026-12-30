package com.dbilgin.dfiles.util

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.system.Os
import java.io.File

object PathUtils {
    /** Resolve an existing item on shared storage. A display name alone cannot identify a file. */
    fun browsingTarget(context: Context, uri: Uri): File? {
        val storage = context.getSystemService(StorageManager::class.java)
        fun mounted(path: String?): File? {
            if (path == null || !path.startsWith('/')) return null
            return runCatching {
                File(path).canonicalFile.takeIf {
                    storage.getStorageVolume(it) != null && it.canRead() && (it.isFile || it.isDirectory)
                }
            }.getOrNull()
        }

        if (uri.scheme == "file") return mounted(uri.path)
        if (uri.scheme != "content") return null
        val primary = Environment.getExternalStorageDirectory()
        when (uri.authority) {
            "${context.packageName}.provider" -> {
                val path = uri.path ?: return null
                return when {
                    path.startsWith("/external/") -> mounted(File(primary, path.removePrefix("/external/")).path)
                    path.startsWith("/root/") -> mounted(path.removePrefix("/root"))
                    else -> null
                }
            }
            "com.android.externalstorage.documents" -> {
                val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
                if (id != null && ':' in id) {
                    val volume = id.substringBefore(':')
                    val root = when {
                        volume.equals("primary", true) -> primary
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                            storage.storageVolumes.firstOrNull { it.uuid.equals(volume, true) }?.directory
                        else -> null
                    }
                    if (root != null) return mounted(File(root, id.substringAfter(':')).path)
                }
            }
            "com.android.providers.downloads.documents" -> {
                val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
                if (id != null && id.startsWith("raw:")) return mounted(id.removePrefix("raw:"))
            }
            "downloads", MediaStore.AUTHORITY -> {
                mounted(column(context, uri, MediaStore.MediaColumns.DATA))?.let { return it }
            }
        }

        // Some download providers expose only a read descriptor. Streams and private files
        // have no browsable path and must be opened through the original grant instead.
        return runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                val path = Os.readlink("/proc/self/fd/${descriptor.fd}")
                mounted(path)?.takeIf { file ->
                    val source = Os.fstat(descriptor.fileDescriptor)
                    val target = Os.stat(file.path)
                    source.st_dev == target.st_dev && source.st_ino == target.st_ino
                }
            }
        }.getOrNull()
    }

    fun displayName(context: Context, uri: Uri): String =
        column(context, uri, OpenableColumns.DISPLAY_NAME)?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Shared file"

    private fun column(context: Context, uri: Uri, name: String): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(name), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(cursor.getColumnIndexOrThrow(name)) else null
        }
    }.getOrNull()
}
