package com.dbilgin.dfiles.data.storage

import android.content.ContentResolver
import android.database.Cursor
import android.database.ContentObserver
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import android.net.Uri
import android.provider.DocumentsContract as Documents
import android.provider.DocumentsContract.Document as Doc
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.data.sftp.Volume
import com.dbilgin.dfiles.data.sftp.checkName
import com.dbilgin.dfiles.util.FileMimeTypes
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream

internal class DocumentVolume(
    private val resolver: ContentResolver,
    private val folder: ConnectedFolder
) : Volume {
    // Only new destinations lack an ID. Keep the provider's actual URI for each created item.
    private val created = mutableMapOf<String, Uri>()
    private fun uri(path: String) = created[path] ?: TreePath.document(path)

    override fun child(parent: String, name: String): String {
        checkName(name)
        return TreePath.child(parent, "", name)
    }

    private fun Cursor.item(parent: String?, path: String? = null): FileItem {
        fun number(column: String): Long? {
            val index = getColumnIndex(column)
            return if (index < 0 || isNull(index)) null else getLong(index)
        }
        val id = checkNotNull(getString(getColumnIndexOrThrow(Doc.COLUMN_DOCUMENT_ID)))
        val name = getString(getColumnIndexOrThrow(Doc.COLUMN_DISPLAY_NAME)) ?: "Untitled"
        val type = getString(getColumnIndexOrThrow(Doc.COLUMN_MIME_TYPE))
        val dir = type == Doc.MIME_TYPE_DIR
        val ext = name.substringAfterLast('.', "").lowercase()
        val flags = number(Doc.COLUMN_FLAGS)?.toInt() ?: 0
        fun supports(flag: Int) = flags and flag != 0
        if (path != null && supports(Doc.FLAG_PARTIAL)) error("This file is still being prepared by the provider.")
        return FileItem(
            name = name, path = path ?: TreePath.child(requireNotNull(parent), id, name),
            isDirectory = dir, size = number(Doc.COLUMN_SIZE) ?: -1,
            lastModified = number(Doc.COLUMN_LAST_MODIFIED) ?: 0, extension = ext,
            mimeType = type?.takeUnless { it.isBlank() || it == FileMimeTypes.BINARY } ?: FileMimeTypes.resolve(ext),
            canCreate = folder.writable && supports(Doc.FLAG_DIR_SUPPORTS_CREATE),
            canRename = folder.writable && supports(Doc.FLAG_SUPPORTS_RENAME),
            canDelete = folder.writable && supports(Doc.FLAG_SUPPORTS_DELETE),
            canMove = folder.writable && supports(Doc.FLAG_SUPPORTS_MOVE),
            hasThumbnail = supports(Doc.FLAG_SUPPORTS_THUMBNAIL)
        )
    }

    private fun <T> readRows(uri: Uri, read: (Cursor) -> T): T {
        val columns = arrayOf(Doc.COLUMN_DOCUMENT_ID, Doc.COLUMN_DISPLAY_NAME, Doc.COLUMN_MIME_TYPE,
            Doc.COLUMN_SIZE, Doc.COLUMN_LAST_MODIFIED, Doc.COLUMN_FLAGS)
        return readProviderCursor({
            checkNotNull(resolver.query(uri, columns, null, null, null)) {
                "Storage provider unavailable. Check your account and try again."
            }
        }, read)
    }

    private fun query(uri: Uri, parent: String?, path: String? = null): List<FileItem> =
        readRows(uri) { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.item(parent, path)) }
        }

    internal fun visitChildren(path: String, directoriesOnly: Boolean, visit: (FileItem) -> Unit): Boolean {
        val id = Documents.getDocumentId(uri(path))
        return readRows(Documents.buildChildDocumentsUriUsingTree(folder.uri, id)) { cursor ->
            val type = cursor.getColumnIndexOrThrow(Doc.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                if (directoriesOnly && cursor.getString(type) != Doc.MIME_TYPE_DIR) continue
                val entry = cursor.item(path)
                if (!directoriesOnly && entry.name == ".nomedia") return@readRows false
                visit(entry)
            }
            true
        }
    }

    override fun children(path: String): List<FileItem> {
        val id = Documents.getDocumentId(uri(path))
        return query(Documents.buildChildDocumentsUriUsingTree(folder.uri, id), path)
    }

    override fun stat(path: String): FileItem? {
        return try {
            query(uri(path), null, path).firstOrNull()
        } catch (_: FileNotFoundException) {
            null
        }
    }

    override fun requireFree(path: String) {
        // A provider can change IDs on rename or move. Check the current parent by name.
        val name = TreePath.name(path)
        check(children(path.substringBeforeLast('/')).none { it.name == name }) { "Already exists: $name" }
    }

    private fun create(path: String, mime: String): Uri {
        check(folder.writable) { "Folder is read-only" }
        val parent = path.substringBeforeLast('/')
        val name = TreePath.name(path)
        checkName(name)
        val document = checkNotNull(Documents.createDocument(resolver, uri(parent), mime, name)) {
            "The provider could not create $name"
        }
        created[path] = document
        return document
    }

    override fun mkdir(path: String) { create(path, Doc.MIME_TYPE_DIR) }

    override fun read(path: String): InputStream = checkNotNull(resolver.openInputStream(uri(path))) {
        "Could not open this document"
    }

    override fun write(path: String): OutputStream {
        val ext = TreePath.name(path).substringAfterLast('.', "").lowercase()
        val document = create(path, FileMimeTypes.resolve(ext))
        return try {
            checkNotNull(resolver.openOutputStream(document, "w")) { "Could not write this document" }
        } catch (e: Exception) {
            runCatching { Documents.deleteDocument(resolver, document) }
            throw e
        }
    }

    override fun rename(from: String, to: String) {
        check(folder.writable && stat(from)?.canRename == true) { "This provider does not allow renaming" }
        requireFree(to)
        checkNotNull(Documents.renameDocument(resolver, uri(from), TreePath.name(to))) { "Rename failed" }
    }

    override fun move(item: FileItem, target: String): Boolean {
        if (!item.canMove) return false
        checkNotNull(Documents.moveDocument(resolver, uri(item.path), uri(item.path.substringBeforeLast('/')),
            uri(target.substringBeforeLast('/')))) { "Move failed" }
        return true
    }

    override fun remove(item: FileItem) {
        check(folder.writable && (item.path in created || item.canDelete)) { "This provider does not allow deletion" }
        check(Documents.deleteDocument(resolver, uri(item.path))) { "Delete failed" }
    }

    override fun close() = Unit
}

// Some cloud providers cancel their refresh when the loading cursor closes. Keep it
// alive until notified, then query again. Never copy or move from a partial listing.
internal fun <T> readProviderCursor(query: () -> Cursor, read: (Cursor) -> T): T {
    repeat(3) { attempt ->
        query().use { cursor ->
            val extras = cursor.extras
            check(extras.getString(Documents.EXTRA_ERROR).isNullOrEmpty()) { "Provider could not load this folder" }
            if (!extras.getBoolean(Documents.EXTRA_LOADING)) return read(cursor)
            if (attempt < 2) {
                val changed = CountDownLatch(1)
                val observer = object : ContentObserver(null) {
                    override fun onChange(selfChange: Boolean) = changed.countDown()
                }
                cursor.registerContentObserver(observer)
                try {
                    // A missed notification or a provider without notifications still gets a retry.
                    changed.await(if (attempt == 0) 3L else 15L, TimeUnit.SECONDS)
                } finally {
                    cursor.unregisterContentObserver(observer)
                }
            }
        }
    }
    error("The provider is still loading. Try again.")
}
