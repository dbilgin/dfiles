package com.dbilgin.dfiles.data.storage

import android.content.Context
import android.graphics.Bitmap
import android.util.AtomicFile
import android.util.Base64
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.data.sftp.Volume
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import java.io.File
import java.security.MessageDigest

internal const val ALL_STORAGE = "*"
internal const val LOCAL_STORAGE = ""

internal data class GallerySource(val root: String, val title: String, val included: Boolean, val folder: String? = null)

internal fun mediaKey(value: String): String = Base64.encodeToString(
    MessageDigest.getInstance("SHA-256").digest(value.toByteArray()),
    Base64.NO_WRAP or Base64.NO_PADDING or Base64.URL_SAFE
)

/** Persist a folder for each location. Cached pages are read-only until revalidated. */
internal class GalleryLibrary(context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("gallery-sources", Context.MODE_PRIVATE)
    private val enabled = MutableStateFlow(prefs.getStringSet("included", emptySet()).orEmpty().toSet())
    val included = enabled.asStateFlow()
    private val selected = MutableStateFlow(prefs.all.mapNotNull { (key, value) ->
        if (key.startsWith("folder-") && value is String) key.removePrefix("folder-") to value else null
    }.toMap())
    val folders = selected.asStateFlow()

    fun folder(root: String) = selected.value[mediaKey(root)]

    fun choose(root: String, path: String?) {
        val key = mediaKey(root)
        if (path == folder(root)) return
        prefs.edit().putString("folder-$key", path).apply()
        selected.value = if (path == null) selected.value - key else selected.value + (key to path)
    }

    private val cache = File(context.cacheDir, "gallery-v1")

    private val writes = mutableMapOf<String, Int>()

    fun isIncluded(root: String) = mediaKey(root) in enabled.value

    fun include(root: String, value: Boolean) {
        val key = mediaKey(root)
        enabled.value = if (value) enabled.value + key else enabled.value - key
        prefs.edit().putStringSet("included", enabled.value).apply()
        if (!value) scope.launch(Dispatchers.IO) {
            synchronized(this@GalleryLibrary) {
                if (!isIncluded(root)) {
                    writes.remove(key)
                    File(cache, key).deleteRecursively()
                }
            }
        }
    }

    private fun directory(root: String) = File(cache, mediaKey(root))
    fun preview(item: FileItem): File {
        val folder = directory(requireNotNull(item.path.connectedRoot()))
        return File(folder, mediaKey("${item.path}|${item.lastModified}|${item.size}") + ".jpg")
    }

    // Compress outside the lock. Serialize the final rename with pruning and opt-out.
    fun storePreview(item: FileItem, bitmap: Bitmap) {
        val root = requireNotNull(item.path.connectedRoot())
        if (!isIncluded(root)) return
        val target = preview(item)
        val dir = requireNotNull(target.parentFile)
        dir.mkdirs()
        val tmp = File.createTempFile("thumb", ".tmp", dir)
        try {
            tmp.outputStream().use { out -> check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)) }
            synchronized(this) {
                if (!isIncluded(root) || !tmp.renameTo(target)) return
                val count = (writes[dir.name] ?: 0) + 1
                writes[dir.name] = count
                if (count % 64 == 0) trim(dir)
            }
        } finally { tmp.delete() }
    }

    private fun trim(dir: File) {
        var bytes = 0L
        dir.listFiles()?.filter { it.extension == "jpg" }?.sortedByDescending { it.lastModified() }
            ?.forEach {
                bytes += it.length()
                if (bytes > 64L * 1024 * 1024) it.delete()
            }
    }

    // Each directory owns its own index, so a failed refresh can never show another folder.
    private fun pageFile(root: String, folder: String, page: Int) =
        AtomicFile(File(directory(root), mediaKey(folder) + "-$page.json"))

    @Synchronized fun cached(root: String, page: Int = 0): List<FileItem> = runCatching {
        if (!isIncluded(root)) return emptyList()
        val folder = folder(root) ?: return emptyList()
        val rows = JSONArray(pageFile(root, folder, page).readFully().toString(Charsets.UTF_8))
        List(rows.length()) { i ->
            val row = rows.getJSONArray(i)
            val name = row.getString(0)
            val path = row.getString(1)
            require(path.connectedRoot() == root && path.substringBeforeLast('/') == folder)
            FileItem(name, path, false, row.getLong(2), row.getLong(3),
                name.substringAfterLast('.', "").lowercase(), row.getString(4),
                canCreate = false, canRename = false, canDelete = false, canMove = false)
        }
    }.getOrDefault(emptyList())

    @Synchronized fun savePage(root: String, folder: String, page: Int, media: List<FileItem>, last: Boolean) {
        if (!isIncluded(root) || this.folder(root) != folder) return
        val dir = directory(root)
        dir.mkdirs()
        val rows = JSONArray()
        for (item in media) {
            rows.put(JSONArray().put(item.name).put(item.path).put(item.size).put(item.lastModified).put(item.mimeType))
        }
        val index = pageFile(root, folder, page)
        val out = index.startWrite()
        try {
            out.write(rows.toString().toByteArray())
            index.finishWrite(out)
        } catch (e: Exception) {
            index.failWrite(out)
            throw e
        }
        if (last) {
            // Only a completed listing can retire pages past the end of the folder.
            val prefix = mediaKey(folder) + "-"
            dir.listFiles()?.filter { it.extension == "json" }?.forEach {
                val n = it.nameWithoutExtension.removePrefix(prefix).toIntOrNull()
                if (n == null || n > page) it.delete()
            }
            AtomicFile(File(dir, "index")).delete() // 2.6 recursive index
        }
    }
}
