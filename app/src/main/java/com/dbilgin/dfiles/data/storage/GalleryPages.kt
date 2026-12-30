package com.dbilgin.dfiles.data.storage

import android.content.ContentResolver
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns as Media
import com.dbilgin.dfiles.util.FileMimeTypes
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.data.sftp.Device
import com.dbilgin.dfiles.data.sftp.SftpVolume
import com.dbilgin.dfiles.data.sftp.Volume
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

internal const val GALLERY_PAGE_SIZE = 40

/** Publish a full first page for either tab without waiting for the other. Doubling the
 * preview interval keeps the cost of copying snapshots linear in the directory size. */
internal class GalleryBatches(private val preview: (List<FileItem>) -> Unit) {
    private val photos = mutableListOf<FileItem>()
    private val videos = mutableListOf<FileItem>()

    fun accept(file: FileItem) {
        if (file.isDirectory || file.name.startsWith('.')) return
        val entries = when {
            file.canPreviewImage -> photos
            file.canPreviewVideo -> videos
            else -> return
        }
        entries.add(file)
        if (entries.size % GALLERY_PAGE_SIZE != 0) return
        entries.takeLastPage().sortByDescending { it.lastModified }
        val pages = entries.size / GALLERY_PAGE_SIZE
        if (pages.countOneBits() == 1) preview(photos.fullPages() + videos.fullPages())
    }

    private fun MutableList<FileItem>.takeLastPage() = subList(size - GALLERY_PAGE_SIZE, size)
    private fun List<FileItem>.fullPages() = subList(0, size - size % GALLERY_PAGE_SIZE)

    fun finish(): List<FileItem> {
        for (items in listOf(photos, videos)) {
            items.subList(items.fullPages().size, items.size).sortByDescending { it.lastModified }
        }
        return photos + videos
    }
}

/** Directory metadata supplies both totals. Never open media
 * streams here. The lazy grid requests previews separately, only for visible tiles. */
internal suspend fun readGalleryListing(
    folder: String,
    volume: Volume,
    resolver: ContentResolver,
    preview: (List<FileItem>) -> Unit
): List<FileItem> {
    val job = currentCoroutineContext().job
    val batches = GalleryBatches(preview)
    fun accept(file: FileItem) {
        job.ensureActive()
        batches.accept(file)
    }
    when (volume) {
        Device -> readLocalMedia(resolver, folder, ::accept)
        is SftpVolume -> if (volume.stat("$folder/.nomedia") == null) volume.visitChildren(folder, ::accept)
        is DocumentVolume -> if (!volume.visitChildren(folder, directoriesOnly = false, visit = ::accept)) {
            return emptyList()
        }
        else -> error("Unsupported storage")
    }
    job.ensureActive()
    return batches.finish()
}

// MediaStore already knows the albums under DCIM, Pictures and the storage root.
// Keep the exact path boundary even when a folder name contains LIKE wildcards.
// Do not recurse into the filesystem or open any media while listing it.
private suspend fun readLocalMedia(
    resolver: ContentResolver,
    folder: String,
    accept: (FileItem) -> Unit
) {
    val directory = File(folder)
    if (File(directory, ".nomedia").exists()) return
    val job = currentCoroutineContext().job
    val prefix = directory.absolutePath + "/"
    val indexedHere = HashSet<String>()
    val columns = arrayOf(Media.DATA, Media.SIZE, Media.DATE_MODIFIED, Media.MIME_TYPE)
    val selection = "${Media.MEDIA_TYPE} IN (?, ?) AND ${Media.DATA} LIKE ?"
    val args = arrayOf(Media.MEDIA_TYPE_IMAGE.toString(), Media.MEDIA_TYPE_VIDEO.toString(), "$prefix%")
    val cursor = try {
        resolver.query(MediaStore.Files.getContentUri("external"), columns, selection, args,
            "${Media.DATE_MODIFIED} DESC")
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
    cursor?.use {
        while (it.moveToNext()) {
            job.ensureActive()
            val path = it.getString(0) ?: continue
            if (!path.startsWith(prefix) || path.contains("/.")) continue
            val name = path.substringAfterLast('/')
            val extension = name.substringAfterLast('.', "").lowercase()
            val type = FileMimeTypes.resolve(extension).takeUnless { mime -> mime == FileMimeTypes.BINARY }
                ?: it.getString(3) ?: continue
            if (path.lastIndexOf('/') == prefix.lastIndex) indexedHere.add(name)
            accept(FileItem(name, path, false, it.getLong(1), it.getLong(2) * 1000, extension, type))
        }
    }

    // Newly copied files can precede their index rows. Check only direct children
    // of the chosen directory and avoid stat calls for already indexed media.
    Files.newDirectoryStream(directory.toPath()).use { entries ->
        for (path in entries) {
            job.ensureActive()
            val name = path.fileName.toString()
            if (name.startsWith('.') || name in indexedHere) continue
            if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) accept(FileItem.fromFile(path.toFile()))
        }
    }
}
