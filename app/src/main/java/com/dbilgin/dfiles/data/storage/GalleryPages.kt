package com.dbilgin.dfiles.data.storage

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

/** A single metadata pass over direct children supplies both totals. Never open media
 * streams here. The lazy grid requests previews separately, only for visible tiles. */
internal suspend fun readGalleryListing(
    folder: String,
    volume: Volume,
    preview: (List<FileItem>) -> Unit
): List<FileItem> {
    val job = currentCoroutineContext().job
    val batches = GalleryBatches(preview)
    fun accept(file: FileItem) {
        job.ensureActive()
        batches.accept(file)
    }
    when (volume) {
        Device -> {
            val dir = File(folder)
            if (!File(dir, ".nomedia").exists()) Files.newDirectoryStream(dir.toPath()).use { entries ->
                for (path in entries) {
                    job.ensureActive()
                    if (!path.fileName.toString().startsWith('.') &&
                        Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) accept(FileItem.fromFile(path.toFile()))
                }
            }
        }
        is SftpVolume -> if (volume.stat("$folder/.nomedia") == null) volume.visitChildren(folder, ::accept)
        is DocumentVolume -> if (!volume.visitChildren(folder, directoriesOnly = false, visit = ::accept)) {
            return emptyList()
        }
        else -> error("Unsupported storage")
    }
    job.ensureActive()
    return batches.finish()
}
