package com.dbilgin.dfiles.util

import org.junit.Assert.*
import org.junit.Test

class FileAppDefaultsTest {
    @Test fun equivalentTypesReuseTheSameAppRegardlessOfName() {
        val pdf = FileAppDefaults.key("one.PDF", "application/pdf")
        assertEquals(pdf, FileAppDefaults.key("two.pdf", "Application/X-PDF"))
        assertEquals(pdf, FileAppDefaults.key("attachment", "application/pdf"))
        val event = FileAppDefaults.key("event.ics", "text/calendar; charset=utf-8")
        assertEquals(event, FileAppDefaults.key("next.ICS", "application/ics"))
        assertNotEquals(pdf, event)
    }

    @Test fun unknownFormatsNeverShareOneCatchAllDefault() {
        assertEquals(".abc", FileAppDefaults.key("photo.ABC", FileMimeTypes.BINARY))
        assertEquals(".abc", FileAppDefaults.key("other.abc", "*/*"))
        assertNotEquals(FileAppDefaults.key("a.abc", FileMimeTypes.BINARY),
            FileAppDefaults.key("a.xyz", FileMimeTypes.BINARY))
        assertNull(FileAppDefaults.key("README", FileMimeTypes.BINARY))
        assertNull(FileAppDefaults.key("file", "*/*"))
    }
}
