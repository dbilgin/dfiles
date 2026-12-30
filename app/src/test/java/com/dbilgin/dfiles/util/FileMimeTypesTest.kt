package com.dbilgin.dfiles.util

import com.dbilgin.dfiles.data.model.FileItem
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class FileMimeTypesTest {
    @Test fun recognizesCalendarAndContactFilesRegardlessOfCaseOrDots() {
        for (name in listOf("invite.ics", "Meeting.v2.ICS", "Event.iCal", "mail.com/demo.icalendar")) {
            assertEquals(name, "text/calendar", FileItem.fromFile(File(name)).mimeType)
        }
        assertEquals("text/x-vcard", FileMimeTypes.resolve("VCF"))
        assertEquals("message/rfc822", FileMimeTypes.resolve("eml"))
    }

    @Test fun documentsUseSpecificTypesEvenIfPlatformMappingsDiffer() {
        val formats = mapOf(
            "PDF" to "application/pdf",
            "doc" to "application/msword",
            "Docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "xlsm" to "application/vnd.ms-excel.sheet.macroenabled.12",
            "odt" to "application/vnd.oasis.opendocument.text",
            "ods" to "application/vnd.oasis.opendocument.spreadsheet",
            "odp" to "application/vnd.oasis.opendocument.presentation",
            "csv" to "text/csv",
            "rtf" to "application/rtf",
            "epub" to "application/epub+zip",
            "bz2" to "application/x-bzip2"
        )
        for ((extension, type) in formats) {
            assertEquals(extension, type, FileMimeTypes.resolve(extension) { "application/octet-stream" })
        }
    }

    @Test fun usesNormalizedDeviceLookupBeforeBinaryFallback() {
        assertEquals("example/custom", FileMimeTypes.resolve(" Custom ") {
            assertEquals("custom", it)
            "example/custom"
        })
        assertEquals(FileMimeTypes.BINARY, FileMimeTypes.resolve("nonesuch") { null })
        assertEquals(FileMimeTypes.BINARY, FileItem.fromFile(File("README")).mimeType)
    }

    @Test fun specialistFormatsUseTheExternalChooser() {
        for (name in listOf("scan.tiff", "book.djvu", "layers.psd", "notes.docx")) {
            val item = FileItem.fromFile(File(name))
            assertFalse(item.canPreviewImage || item.canPreviewVideo || item.isApk)
        }
        assertTrue(FileItem.fromFile(File("photo.jpg")).canPreviewImage)
        assertTrue(FileItem.fromFile(File("video.MP4")).canPreviewVideo)
        assertTrue(FileItem.fromFile(File("installer.apk")).isApk)
    }

    @Test fun sharingMultipleFilesUsesTheMostSpecificCommonType() {
        assertEquals("application/pdf", FileMimeTypes.common(listOf("application/pdf", "application/pdf")))
        assertEquals("image/*", FileMimeTypes.common(listOf("image/png", "image/jpeg")))
        assertEquals("*/*", FileMimeTypes.common(listOf("text/plain", "image/jpeg")))
        assertEquals("*/*", FileMimeTypes.common(listOf("application/pdf", "application/msword")))
    }
}
