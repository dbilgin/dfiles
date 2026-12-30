package com.dbilgin.dfiles.ui.viewmodel

import android.app.Application
import com.dbilgin.dfiles.data.storage.ConnectedFolders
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
    internal val sessions = SftpSessions(scope)
    internal suspend fun volume(path: String): Volume {
        if (path.startsWith("saf://")) return trees.volume(path)
        if (path.serverRoot() == null) return Device
        val profile = requireNotNull(store.server(path)) { "Server removed" }
        val auth = requireNotNull(store.credentials(profile)) { "Select this server again to sign in" }
        return sessions.open(profile, auth)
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
        val pending = clipboard.files.toMutableList()
        val move = clipboard.operation == ClipboardOperation.MOVE
        run(if (move) "Moving" else "Copying", {
            val transfer = transfers()
            volume(clipboard.files.first().path).use { from ->
                volume(destination).use { to ->
                    while (pending.isNotEmpty()) {
                        transfer.transfer(from, to, pending.first(), destination, move)
                        pending.removeAt(0)
                    }
                }
            }
        }) { done() }
    }

    fun cache(files: List<FileItem>, action: RemoteAction) {
        run("Downloading", {
            require(files.none { it.isDirectory }) { "Select files to share. Use Copy for folders." }
            val transfer = transfers()
            val folder = File(cache, UUID.randomUUID().toString())
            check(folder.mkdirs()) { "Could not create temporary folder" }
            try {
                volume(files.first().path).use { source ->
                    volume(folder.path).use { dest ->
                        files.mapIndexed { i, file ->
                            val sub = File(folder, i.toString())
                            check(sub.mkdir())
                            transfer.transfer(source, dest, file, sub.path, false)
                            FileItem.fromFile(File(sub, file.name)).copy(mimeType = file.mimeType)
                        }
                    }
                }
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
        val pending = files.toMutableList()
        run("Deleting", {
            val transfer = transfers()
            volume(files.first().path).use { volume ->
                while (pending.isNotEmpty()) {
                    transfer.delete(volume, pending.first())
                    pending.removeAt(0)
                }
            }
        }) { done() }
    }
}
