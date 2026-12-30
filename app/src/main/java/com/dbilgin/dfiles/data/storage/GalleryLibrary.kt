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

internal data class GallerySource(val root: String, val title: String, val included: Boolean)

internal fun mediaKey(value: String): String = Base64.encodeToString(
    MessageDigest.getInstance("SHA-256").digest(value.toByteArray()),
    Base64.NO_WRAP or Base64.NO_PADDING or Base64.URL_SAFE
)

/** Only completed scans replace an index. Disk snapshots are read-only until revalidated. */
internal class GalleryLibrary(context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("gallery-sources", Context.MODE_PRIVATE)
    private val enabled = MutableStateFlow(prefs.getStringSet("included", emptySet()).orEmpty().toSet())
    val included = enabled.asStateFlow()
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

    private fun trim(dir: File, valid: Set<String>? = null) {
        var bytes = 0L
        dir.listFiles()?.filter { it.extension == "jpg" }?.sortedByDescending { it.lastModified() }
            ?.forEach {
                if (valid != null && it.name !in valid) it.delete()
                else {
                    bytes += it.length()
                    if (bytes > 64L * 1024 * 1024) it.delete()
                }
            }
    }

    @Synchronized fun cached(root: String): List<FileItem> = runCatching {
        if (!isIncluded(root)) return emptyList()
        val rows = JSONArray(AtomicFile(File(directory(root), "index")).readFully().toString(Charsets.UTF_8))
        List(rows.length()) { i ->
            val row = rows.getJSONArray(i)
            val name = row.getString(0)
            val path = row.getString(1)
            require(path.connectedRoot() == root)
            FileItem(name, path, false, row.getLong(2), row.getLong(3),
                name.substringAfterLast('.', "").lowercase(), row.getString(4),
                canCreate = false, canRename = false, canDelete = false, canMove = false)
        }
    }.getOrDefault(emptyList())

    suspend fun scan(root: String, volume: Volume): List<FileItem> {
        val queue = ArrayDeque<String>()
        val visited = mutableSetOf<String>()
        val media = mutableListOf<FileItem>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val path = queue.removeFirst()
            val id = if (path.startsWith("saf://")) TreePath.identity(path).second else path
            if (!visited.add(id)) continue
            val entries = volume.children(path)
            if (entries.any { it.name == ".nomedia" }) continue
            for (file in entries) {
                if (file.name.startsWith('.')) continue
                if (file.isDirectory) queue.add(file.path)
                else if (file.canPreviewImage || file.canPreviewVideo) media.add(file)
            }
        }
        currentCoroutineContext().ensureActive()
        if (isIncluded(root)) runCatching { save(root, media) }
        return media
    }

    @Synchronized private fun save(root: String, media: List<FileItem>) {
        if (!isIncluded(root)) return
        val dir = directory(root)
        dir.mkdirs()
        val rows = JSONArray()
        for (item in media) {
            rows.put(JSONArray().put(item.name).put(item.path).put(item.size).put(item.lastModified).put(item.mimeType))
        }
        val index = AtomicFile(File(dir, "index"))
        val out = index.startWrite()
        try {
            out.write(rows.toString().toByteArray())
            index.finishWrite(out)
        } catch (e: Exception) {
            index.failWrite(out)
            throw e
        }
        val valid = media.mapTo(hashSetOf()) { preview(it).name }
        trim(dir, valid)
    }
}
