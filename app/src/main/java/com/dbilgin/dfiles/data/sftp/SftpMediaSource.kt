package com.dbilgin.dfiles.data.sftp

import android.media.MediaDataSource
import com.dbilgin.dfiles.data.model.FileItem
import java.io.IOException
import java.io.InputStream

/** Random access for Android's decoder. A seek reopens at the requested byte offset. */
internal class SftpMediaSource(
    private val volume: SftpVolume,
    private val file: FileItem,
    private var remaining: Long = Long.MAX_VALUE
) : MediaDataSource() {
    private var stream: InputStream? = null
    private var next = -1L
    private var closed = false

    override fun getSize() = file.size

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        if (closed || position < 0 || remaining <= 0 || position >= file.size) return -1
        try {
            if (position != next) {
                stream?.close()
                stream = volume.readFrom(file.path, position).buffered(64 * 1024)
                next = position
            }
            val count = stream!!.read(buffer, offset, minOf(size.toLong(), file.size - position, remaining).toInt())
            if (count > 0) {
                next += count
                remaining -= count
            }
            return count
        } catch (e: Exception) {
            throw IOException("Could not read the remote video", e)
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        try { stream?.close() } finally { volume.close() }
    }
}
