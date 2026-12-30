package com.dbilgin.dfiles

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PickerTypesTest {
    @Test fun exactImageTypeDoesNotAllowUnrelatedImages() {
        val types = PickerTypes("Image/PNG")
        assertTrue(types.mediaOnly && types.images && !types.videos)
        assertTrue(types.accepts("image/png"))
        assertFalse(types.accepts("image/jpeg"))
    }

    @Test fun extraTypesCanRequestBothMediaTabs() {
        val types = PickerTypes("*/*", listOf("image/jpeg", "video/*"))
        assertTrue(types.mediaOnly && types.images && types.videos)
        assertTrue(types.accepts("video/mp4"))
        assertFalse(types.accepts("image/gif"))
    }

    @Test fun documentAndGenericPicksStartInFiles() {
        val pdf = PickerTypes("application/pdf")
        assertFalse(pdf.mediaOnly || pdf.images || pdf.videos)
        assertTrue(pdf.accepts("application/pdf"))
        assertFalse(pdf.accepts("text/plain"))
        val all = PickerTypes(null)
        assertTrue(all.images && all.videos && !all.mediaOnly)
        assertTrue(all.accepts("application/zip"))
    }

    @Test fun narrowerBaseTypeWinsOverBroadExtras() {
        val types = PickerTypes("video/mp4", listOf("video/*", "image/png"))
        assertTrue(types.accepts("video/mp4"))
        assertFalse(types.accepts("video/webm"))
        assertFalse(types.images)
    }

    @Test fun mediaStoreCollectionMapsToMatchingTab() {
        val types = PickerTypes("vnd.android.cursor.dir/video")
        assertTrue(types.mediaOnly && types.videos && !types.images)
        assertTrue(types.accepts("video/webm"))
    }
}
