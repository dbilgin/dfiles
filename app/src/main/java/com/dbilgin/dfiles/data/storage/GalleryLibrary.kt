package com.dbilgin.dfiles.data.storage

import android.content.Context
import android.graphics.Bitmap
import android.util.AtomicFile
import android.util.Base64
import com.dbilgin.dfiles.data.model.FileItem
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

    // Only a completed metadata pass replaces the last good offline listing. Stream
    // individual rows so large folders don't require one giant JSON object in memory.
    private fun index(root: String, folder: String) = File(directory(root), mediaKey(folder) + ".listing")

    fun cached(root: String): List<FileItem> = runCatching {
        if (!isIncluded(root)) return emptyList()
        val folder = folder(root) ?: return emptyList()
        val file = index(root, folder)
        fun decode(row: JSONArray): FileItem {
            val name = row.getString(0)
            val path = row.getString(1)
            require(path.connectedRoot() == root && path.substringBeforeLast('/') == folder)
            return FileItem(name, path, false, row.getLong(2), row.getLong(3),
                name.substringAfterLast('.', "").lowercase(), row.getString(4),
                canCreate = false, canRename = false, canDelete = false, canMove = false)
        }
        if (file.isFile) file.useLines { lines -> lines.map { decode(JSONArray(it)) }.toList() }
        else buildList {
            // 2.7 may only have cached the pages the user visited.
            val prefix = mediaKey(folder)
            var page = 0
            while (true) {
                val legacy = File(directory(root), "$prefix-${page++}.json")
                if (!legacy.exists()) break
                val rows = JSONArray(AtomicFile(legacy).readFully().toString(Charsets.UTF_8))
                for (i in 0 until rows.length()) add(decode(rows.getJSONArray(i)))
                if (rows.length() < GALLERY_PAGE_SIZE) break
            }
        }
    }.getOrDefault(emptyList())

    suspend fun saveListing(root: String, folder: String, media: List<FileItem>) {
        if (!isIncluded(root) || this.folder(root) != folder) return
        val dir = directory(root)
        dir.mkdirs()
        val target = index(root, folder)
        val temp = File.createTempFile("listing", ".tmp", dir)
        val job = currentCoroutineContext().job
        try {
            temp.bufferedWriter().use { out ->
                for (item in media) {
                    job.ensureActive()
                    out.appendLine(JSONArray().put(item.name).put(item.path).put(item.size)
                        .put(item.lastModified).put(item.mimeType).toString())
                }
            }
            synchronized(this) {
                job.ensureActive()
                if (!isIncluded(root) || this.folder(root) != folder || !temp.renameTo(target)) return
                dir.listFiles()?.filter { it.extension == "json" || (it.extension == "listing" && it != target) }
                    ?.forEach { it.delete() }
                AtomicFile(File(dir, "index")).delete()
            }
        } finally { temp.delete() }
    }
}
