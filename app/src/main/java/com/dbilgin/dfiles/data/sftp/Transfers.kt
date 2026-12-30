package com.dbilgin.dfiles.data.sftp

import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.util.FileMimeTypes
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.SftpATTRS
import com.jcraft.jsch.SftpException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import java.util.UUID
import java.security.MessageDigest
import com.dbilgin.dfiles.data.storage.connectedRoot
import com.dbilgin.dfiles.data.storage.DocumentVolume
import com.dbilgin.dfiles.data.storage.TreePath

/** Operations used by transfers. Remote identifiers never go through java.io.File. */
internal interface Volume : Closeable {
    fun child(parent: String, name: String) = "$parent/$name"
    fun move(item: FileItem, target: String): Boolean {
        rename(item.path, target)
        return true
    }
    fun children(path: String): List<FileItem>
    fun stat(path: String): FileItem?
    fun mkdir(path: String)
    fun rename(from: String, to: String)
    fun remove(item: FileItem)
    fun read(path: String): InputStream
    fun write(path: String): OutputStream
    fun requireFree(path: String) {
        check(stat(path) == null) { "Already exists: " + path.substringAfterLast('/') }
    }
}

internal class SftpVolume(
    private val connection: Connection,
    private val release: () -> Unit = connection::close
) : Volume {
    private val channel = connection.openChannel()
    private fun raw(path: String) = connection.server.remotePath(path)
    private fun escaped(path: String) = literal(raw(path))
    private fun entry(path: String, attrs: SftpATTRS): FileItem {
        check(attrs.isDir || attrs.isReg) { "Links and special files cannot be transferred" }
        val name = path.substringAfterLast('/')
        val ext = name.substringAfterLast('.', "").lowercase()
        return FileItem(name, path, attrs.isDir, if (attrs.isDir) 0 else attrs.size,
            attrs.mTime.toLong() * 1000, ext, FileMimeTypes.resolve(ext))
    }

    override fun children(path: String): List<FileItem> = buildList {
        visitChildren(path) { add(it) }
    }

    // JSch invokes this visitor as each SFTP READDIR reply arrives.
    internal fun visitChildren(path: String, visit: (FileItem) -> Unit) {
        check(stat(path)?.isDirectory == true) { "Folder unavailable" }
        channel.ls(escaped(path)) { item ->
            val name = item.filename
            if (name != "." && name != ".." && (item.attrs.isDir || item.attrs.isReg)) {
                checkName(name)
                visit(entry("$path/$name", item.attrs))
            }
            ChannelSftp.LsEntrySelector.CONTINUE
        }
    }

    override fun stat(path: String): FileItem? = try {
        entry(path, channel.lstat(escaped(path)))
    } catch (e: SftpException) {
        if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) null else throw e
    }

    override fun mkdir(path: String) = channel.mkdir(raw(path))
    override fun rename(from: String, to: String) {
        requireFree(to)
        channel.rename(escaped(from), escaped(to))
    }
    override fun remove(item: FileItem) {
        if (item.isDirectory) channel.rmdir(escaped(item.path)) else channel.rm(escaped(item.path))
    }
    override fun read(path: String): InputStream = channel.get(escaped(path))
    fun readFrom(path: String, offset: Long): InputStream = channel.get(escaped(path), null, offset)
    override fun write(path: String): OutputStream = channel.put(escaped(path))
    override fun close() {
        try { channel.disconnect() } finally { release() }
    }
}

internal object Device : Volume {
    override fun children(path: String) = checkNotNull(File(path).listFiles()) { "Cannot read folder" }.map {
        checkNotNull(stat(it.path))
    }
    override fun stat(path: String): FileItem? {
        val file = File(path)
        if (Files.notExists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return null
        check(!Files.isSymbolicLink(file.toPath()) && (file.isDirectory || file.isFile)) {
            "Cannot transfer a link or inaccessible file"
        }
        return FileItem.fromFile(file)
    }
    override fun mkdir(path: String) { Files.createDirectory(File(path).toPath()) }
    override fun rename(from: String, to: String) { Files.move(File(from).toPath(), File(to).toPath()) }
    override fun remove(item: FileItem) { Files.delete(File(item.path).toPath()) }
    override fun read(path: String) = File(path).inputStream()
    override fun write(path: String): OutputStream = Files.newOutputStream(File(path).toPath(), StandardOpenOption.CREATE_NEW)
    override fun close() = Unit
}

data class Progress(val name: String, val done: Long = 0, val size: Long = 0)

/** Stage files where possible. Only remove originals after completing the whole copy. */
internal class Transfers(private val job: Job, private val progress: (Progress) -> Unit) {
    fun delete(volume: Volume, item: FileItem) {
        job.ensureActive()
        if (item.isDirectory && volume !is DocumentVolume) volume.children(item.path).forEach { delete(volume, it) }
        job.ensureActive()
        volume.remove(item)
    }

    fun transfer(source: Volume, dest: Volume, item: FileItem, folder: String, move: Boolean) {
        job.ensureActive()
        checkName(item.name)
        val target = dest.child(folder, item.name)
        check(folder != item.path && !folder.startsWith(item.path + "/")) { "Choose a folder outside the source" }
        dest.requireFree(target)
        if (move && item.path.connectedRoot() == folder.connectedRoot() && source.move(item, target)) return
        // Two grants, or a local path and a grant, can lead to the same folder.
        // Discover the source tree before creating anything we could recurse into.
        val snapshot = mutableMapOf<String, List<FileItem>>()
        if (dest is DocumentVolume && item.isDirectory && (source is DocumentVolume || source === Device)) {
            val destination = TreePath.identity(folder)
            val ancestors = mutableSetOf<Pair<String?, String>>()
            fun visit(path: String) {
                job.ensureActive()
                val key = if (source is DocumentVolume) TreePath.identity(path) else null
                if (key != null) {
                    check(key != destination && ancestors.add(key)) { "Choose a folder outside the source" }
                }
                val children = source.children(path)
                snapshot[path] = children
                for (child in children) if (child.isDirectory) visit(child.path)
                if (key != null) ancestors.remove(key)
            }
            visit(item.path)
        }
        if (move) check(item.canDelete) { "Cannot remove the original. Use Copy instead." }
        val staged = if (dest is DocumentVolume) target else "$folder/.dfiles-${UUID.randomUUID()}.part"
        val copied = mutableListOf<FileItem>()
        val created = mutableListOf<FileItem>()
        try {
            copy(source, dest, item.path, staged, copied, created, move, snapshot)
            job.ensureActive()
            if (dest !is DocumentVolume) dest.rename(staged, target)
        } catch (e: Exception) {
            for (file in created.asReversed()) runCatching { dest.remove(file) }
            throw e
        }
        if (move) {
            // Only remove the exact entries we copied. A new child makes rmdir fail safely.
            for (original in copied) {
                job.ensureActive()
                val now = source.stat(original.path)
                check(if (original.isDirectory) now?.isDirectory == true else now == original) {
                    "Copied, but the original changed and was kept"
                }
                if (original.isDirectory && source is DocumentVolume) {
                    check(source.children(original.path).isEmpty()) { "New contents detected. Kept the original folder." }
                }
                source.remove(original)
            }
        }
    }

    private fun copy(source: Volume, dest: Volume, path: String, target: String,
                     copied: MutableList<FileItem>, created: MutableList<FileItem>, move: Boolean,
                     snapshot: Map<String, List<FileItem>>) {
        job.ensureActive()
        val item = checkNotNull(source.stat(path)) { "Source disappeared" }
        if (move) check(item.canDelete) { "Cannot remove the original. Use Copy instead." }
        val outputItem = item.copy(path = target)
        if (item.isDirectory) {
            val children = snapshot[path] ?: source.children(path)
            dest.mkdir(target)
            created.add(outputItem)
            for (child in children) {
                checkName(child.name)
                if (dest !is DocumentVolume) {
                    check(child.name != created.first().path.substringAfterLast('/')) { "Cannot copy a folder into itself" }
                }
                val next = dest.child(target, child.name)
                if (dest is DocumentVolume) dest.requireFree(next)
                copy(source, dest, child.path, next, copied, created, move, snapshot)
            }
        } else {
            // A provider can defer committing content after close. For moves, verify the
            // actual bytes by reading them back before deleting anything at the source.
            val verify = if (move && dest is DocumentVolume) MessageDigest.getInstance("SHA-256") else null
            var bytes = 0L
            progress(Progress(item.name, 0, item.size))
            source.read(path).use { input ->
                dest.write(target).use { output ->
                    created.add(outputItem)
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        job.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        verify?.update(buffer, 0, n)
                        bytes += n
                        progress(Progress(item.name, bytes, item.size))
                    }
                }
            }
            check(item.size < 0 || bytes == item.size) { "Transfer incomplete. Source kept." }
            if (dest !is DocumentVolume) {
                check(dest.stat(target)?.size == bytes) { "Transfer incomplete. Source kept." }
            } else if (verify != null) {
                val expected = verify.digest()
                dest.read(target).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        job.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        verify.update(buffer, 0, n)
                    }
                }
                check(expected.contentEquals(verify.digest())) { "Could not verify the new copy. Source kept." }
            }
        }
        copied.add(item)
    }
}
