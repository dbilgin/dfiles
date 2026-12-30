package com.dbilgin.dfiles.ui.viewmodel

import android.app.Application
import com.dbilgin.dfiles.data.storage.ConnectedFolders
import com.dbilgin.dfiles.data.storage.GalleryLibrary
import com.dbilgin.dfiles.data.storage.DocumentVolume
import java.nio.file.Files
import java.nio.file.LinkOption
import com.dbilgin.dfiles.data.storage.connectedRoot
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.data.sftp.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.UUID

enum class RemoteAction { OPEN, CHOOSE_APP, SHARE }
data class CachedFiles(val action: RemoteAction, val files: List<FileItem>)

class RemoteFiles(application: Application, private val scope: CoroutineScope) {
    val store = ServerStore(application)
    val trees = ConnectedFolders(application)
    internal val library = GalleryLibrary(application, scope)
    internal val sessions = SftpSessions(scope)
    internal suspend fun volume(path: String, allowLogin: Boolean = true): Volume {
        if (path.startsWith("saf://")) return trees.volume(path)
        if (path.serverRoot() == null) return Device
        val profile = requireNotNull(store.server(path)) { "Server removed" }
        val auth = requireNotNull(store.credentials(profile)) { "Select this server again to sign in" }
        return sessions.open(profile, auth, allowLogin)
    }

    // The chooser only retains directories from the current level. A user can select a
    // child directly without opening it and paying for a second listing of a large folder.
    internal suspend fun galleryDirectories(path: String): List<FileItem> = withContext(Dispatchers.IO) {
        val folders = mutableListOf<FileItem>()
        fun add(item: FileItem) {
            ensureActive()
            if (item.isDirectory && !item.name.startsWith('.')) folders.add(item)
        }
        volume(path).use { storage ->
            when (storage) {
                Device -> Files.newDirectoryStream(File(path).toPath()).use { entries ->
                    for (entry in entries) {
                        ensureActive()
                        if (entry.fileName.toString() != "Android" &&
                            Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
                            add(FileItem.fromFile(entry.toFile()))
                        }
                    }
                }
                is SftpVolume -> storage.visitChildren(path, ::add)
                is DocumentVolume -> storage.visitChildren(path, directoriesOnly = true, visit = ::add)
                else -> error("Unsupported storage")
            }
        }
        folders.sortedBy { it.name.lowercase() }
    }

    internal fun discardTest(id: String, credentials: Credentials) {
        scope.launch(Dispatchers.IO) { sessions.forget(id, credentials) }
    }

    val progress = MutableStateFlow<Progress?>(null)
    val error = MutableStateFlow<String?>(null)
    val ready = MutableStateFlow<CachedFiles?>(null)
    private var running: Job? = null
    private var retryAction: (() -> Unit)? = null
    private val cache = File(application.cacheDir, "sftp")

    init {
        scope.launch(Dispatchers.IO) {
            trees.refresh()
            store.load()
            cache.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000L }
                ?.forEach { it.deleteRecursively() }
        }
    }

    fun cancel() { running?.cancel() }
    fun dismiss() {
        error.value = null
        retryAction = null
    }
    fun retry() = retryAction?.invoke()

    private fun <T> run(label: String, work: suspend () -> T, done: (T) -> Unit) {
        if (running?.isCompleted == false) return
        dismiss()
        progress.value = Progress(label)
        running = scope.launch {
            try {
                done(withContext(Dispatchers.IO) { work() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error.value = e.sftpMessage()
                retryAction = { run(label, work, done) }
            } finally {
                progress.value = null
            }
        }
    }

    private suspend fun transfers() = Transfers(currentCoroutineContext().job) { progress.value = it }

    fun paste(clipboard: ClipboardState, destination: String, done: () -> Unit) {
        // A retry resumes at the first uncompleted top-level item.
        val pending = ArrayDeque(clipboard.files)
        val move = clipboard.operation == ClipboardOperation.MOVE
        run(if (move) "Moving" else "Copying", {
            val transfer = transfers()
            volume(destination).use { to ->
                processSources(pending) { from, item -> transfer.transfer(from, to, item, destination, move) }
            }
        }) { done() }
    }

    // All storage can contain local paths, multiple document trees and different SSH servers.
    private suspend fun processSources(pending: ArrayDeque<FileItem>, action: (Volume, FileItem) -> Unit) {
        while (pending.isNotEmpty()) {
            val first = pending.first()
            val root = first.path.connectedRoot()
            volume(first.path).use { source ->
                while (pending.isNotEmpty() && pending.first().path.connectedRoot() == root) {
                    action(source, pending.first())
                    pending.removeFirst()
                }
            }
        }
    }

    internal suspend fun previewImage(file: FileItem, folder: File): String {
        check(folder.mkdirs()) { "Could not create temporary folder" }
        val copy = Transfers(currentCoroutineContext().job) {}
        volume(file.path).use { copy.transfer(it, Device, file, folder.path, false) }
        return File(folder, file.name).absolutePath
    }

    fun cache(files: List<FileItem>, action: RemoteAction) {
        run("Downloading", {
            require(files.none { it.isDirectory }) { "Select files to share. Use Copy for folders." }
            val transfer = transfers()
            val folder = File(cache, UUID.randomUUID().toString())
            check(folder.mkdirs()) { "Could not create temporary folder" }
            try {
                val results = mutableListOf<FileItem>()
                processSources(ArrayDeque(files)) { source, file ->
                    if (source === Device) results.add(file)
                    else {
                        val sub = File(folder, results.size.toString())
                        check(sub.mkdir())
                        transfer.transfer(source, Device, file, sub.path, false)
                        results.add(FileItem.fromFile(File(sub, file.name)).copy(mimeType = file.mimeType))
                    }
                }
                results.toList()
            } catch (e: Exception) {
                folder.deleteRecursively()
                throw e
            }
        }) { ready.value = CachedFiles(action, it) }
    }

    fun create(folder: String, name: String, directory: Boolean, done: () -> Unit) {
        run("Creating $name", {
            checkName(name)
            volume(folder).use { volume ->
                val path = volume.child(folder, name)
                volume.requireFree(path)
                if (directory) volume.mkdir(path) else volume.write(path).close()
            }
        }) { done() }
    }

    fun rename(file: FileItem, name: String, done: () -> Unit) {
        run("Renaming ${file.name}", {
            checkName(name)
            volume(file.path).use { it.rename(file.path, it.child(file.path.substringBeforeLast('/'), name)) }
        }) { done() }
    }

    fun delete(files: List<FileItem>, done: () -> Unit) {
        val pending = ArrayDeque(files)
        run("Deleting", {
            val transfer = transfers()
            processSources(pending) { volume, item -> transfer.delete(volume, item) }
        }) { done() }
    }
}
