package com.dbilgin.dfiles.data.storage

import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.ui.viewmodel.GalleryFolder
import org.junit.Assert.*
import org.junit.Test

class GalleryBatchesTest {
    private fun file(i: Int, video: Boolean = false): FileItem {
        val ext = if (video) "mp4" else "jpg"
        return FileItem("$i.$ext", "/album/$i.$ext", false, 1, i.toLong(), ext,
            if (video) "video/mp4" else "image/jpeg")
    }

    @Test fun twoVideosInFirstFortyDoNotBecomeATwoVideoPage() {
        val previews = mutableListOf<List<FileItem>>()
        val batches = GalleryBatches { previews.add(it) }
        repeat(40) { batches.accept(file(it, it < 2)) }
        assertTrue(previews.isEmpty())
        repeat(2) { batches.accept(file(40 + it)) }
        assertEquals(40, previews.single().size)
        assertTrue(previews.single().all { it.isImage })
        repeat(39) { batches.accept(file(42 + it, true)) }
        assertEquals(40, previews.last().count { it.isVideo })
        assertEquals(40, previews.last().count { it.isImage })
        val result = batches.finish()
        assertEquals(41, result.count { it.isVideo })
        assertEquals(81, result.size)
        assertEquals(previews.last(), result.take(80))
    }

    @Test fun totalsAreUnknownUntilCountedAndIndependentOfGridLimit() {
        val items = List(87) { file(it, true) }
        val pending = GalleryFolder("album", "/album", items.take(40), counting = true)
        assertNull(pending.total)
        val ready = pending.copy(items = items, counting = false)
        assertEquals(87, ready.total)
        assertEquals(40, ready.visibleItems.size)
        assertEquals(87, ready.copy(limit = 80).total)
        assertFalse(ready.copy(limit = 120).hasMore)
        assertNull(ready.copy(cached = true).total)
    }

    @Test fun finishingIncludesShortBatchesButSkipsNonMediaAndHiddenEntries() {
        val batch = GalleryBatches { fail("Unexpected partial preview") }
        batch.accept(file(1, true))
        batch.accept(file(2).copy(name = ".private.jpg"))
        batch.accept(file(3).copy(isDirectory = true))
        batch.accept(file(4).copy(mimeType = "text/plain"))
        assertEquals(listOf(file(1, true)), batch.finish())
    }
}
