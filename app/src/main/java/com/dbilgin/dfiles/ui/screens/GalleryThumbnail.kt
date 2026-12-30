package com.dbilgin.dfiles.ui.screens

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Point
import androidx.exifinterface.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.os.Build
import android.provider.DocumentsContract
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.data.sftp.SftpMediaSource
import com.dbilgin.dfiles.data.sftp.SftpVolume
import com.dbilgin.dfiles.data.storage.TreePath
import com.dbilgin.dfiles.ui.viewmodel.RemoteFiles
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

// Decode a full four-column row concurrently, with bounded SFTP channels and video decoders.
private val previewSlots = Semaphore(4)

@Composable
internal fun ConnectedThumbnail(remote: RemoteFiles, item: FileItem, online: Boolean) {
    val resolver = LocalContext.current.contentResolver
    val image by produceState<Bitmap?>(null, item, online) {
        value = withContext(Dispatchers.IO) {
            previewSlots.withPermit {
                runCatching { galleryThumbnail(remote, resolver, item, online) }.getOrNull()
            }
        }
    }
    val bitmap = image
    if (bitmap == null) Box(Modifier.fillMaxSize()) {
        Text(item.name, Modifier.padding(4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall)
        if (!item.isVideo) Icon(Icons.Default.Image, null, Modifier.size(32.dp).align(Alignment.Center))
    } else Image(bitmap.asImageBitmap(), item.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}

internal suspend fun galleryThumbnail(
    remote: RemoteFiles, resolver: ContentResolver, item: FileItem, online: Boolean
): Bitmap? {
    val cached = remote.library.preview(item)
    if (cached.isFile) BitmapFactory.decodeFile(cached.path)?.let { return it }
    if (!online) return null
    val bitmap = when {
        item.path.startsWith("saf://") -> {
            if (!item.hasThumbnail) return null
            val uri = TreePath.document(item.path)
            if (Build.VERSION.SDK_INT >= 29) resolver.loadThumbnail(uri, Size(320, 320), null)
            else {
                @Suppress("DEPRECATION")
                DocumentsContract.getDocumentThumbnail(resolver, uri, Point(320, 320), null)
            }
        }
        item.isVideo -> {
            val volume = remote.volume(item.path, allowLogin = false) as SftpVolume
            SftpMediaSource(volume, item, remaining = 2L * 1024 * 1024).use { source ->
                val reader = MediaMetadataRetriever()
                try {
                    reader.setDataSource(source)
                    if (Build.VERSION.SDK_INT >= 27) reader.getScaledFrameAtTime(
                        0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 320)
                    else reader.frameAtTime
                } finally { reader.release() }
            }
        }
        else -> imagePreview(remote, item)
    } ?: return null
    currentCoroutineContext().ensureActive()
    val scale = 320f / maxOf(bitmap.width, bitmap.height)
    val small = if (scale >= 1f) bitmap else Bitmap.createScaledBitmap(bitmap,
        (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
    runCatching { remote.library.storePreview(item, small) }
    return small
}

// SFTP has no thumbnail endpoint. Read at most a small prefix for an embedded preview,
// or downsample a small file. Never fetch a large original just to populate the grid.
private suspend fun imagePreview(remote: RemoteFiles, item: FileItem): Bitmap? {
    val limit = 512 * 1024
    if (item.size <= 0) return null
    val bytes = ByteArray(minOf(limit.toLong(), item.size).toInt())
    remote.volume(item.path, allowLogin = false).use { volume ->
        volume.read(item.path).use { input ->
            var used = 0
            while (used < bytes.size) {
                currentCoroutineContext().ensureActive()
                val count = input.read(bytes, used, bytes.size - used)
                if (count <= 0) return null
                used += count
            }
        }
    }
    val data = if (item.size <= limit) bytes else ExifInterface(bytes.inputStream()).thumbnail ?: return null
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, options)
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 640) {
        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
    }
    options.inJustDecodeBounds = false
    return BitmapFactory.decodeByteArray(data, 0, data.size, options)
}
