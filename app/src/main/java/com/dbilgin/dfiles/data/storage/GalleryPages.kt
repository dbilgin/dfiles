package com.dbilgin.dfiles.data.storage

import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.data.sftp.Device
import com.dbilgin.dfiles.data.sftp.SftpVolume
import com.dbilgin.dfiles.data.sftp.Volume
import kotlinx.coroutines.*
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

internal const val GALLERY_PAGE_SIZE = 40

/** Only enumerate direct children. Blocking providers pause at a page boundary on an IO worker.
 * Cancelling the Gallery effect interrupts the wait and closes the stream, cursor or SSH channel. */
internal suspend fun readGalleryPages(
    folder: String,
    volume: Volume,
    emit: suspend (List<FileItem>, Boolean) -> Unit
) {
    val job = currentCoroutineContext().job
    val batch = mutableListOf<FileItem>()
    fun accept(file: FileItem) {
        job.ensureActive()
        if (file.isDirectory || file.name.startsWith('.') || !(file.canPreviewImage || file.canPreviewVideo)) return
        // One lookahead item distinguishes a full last page from a page with more to come.
        if (batch.size == GALLERY_PAGE_SIZE) {
            val page = batch.sortedByDescending { it.lastModified }
            batch.clear()
            runBlocking(job) { emit(page, true) }
        }
        batch.add(file)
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
        is SftpVolume -> {
            if (volume.stat("$folder/.nomedia") == null) volume.visitChildren(folder) {
                job.ensureActive()
                accept(it)
            }
        }
        is DocumentVolume -> if (!volume.visitChildren(folder, directoriesOnly = false, visit = ::accept)) {
            emit(emptyList(), false)
            return
        }
        else -> error("Unsupported storage")
    }
    job.ensureActive()
    emit(batch.sortedByDescending { it.lastModified }, false)
}
