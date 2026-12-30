package com.dbilgin.dfiles.data.sftp

import org.junit.Assert.*
import org.junit.Test

class SftpPathTest {
    private val saved = Server(name = "Example", host = "example.org", port = 2022,
        username = "demo", directory = "/my space/", useKey = false, remember = false)

    @Test fun resolvesOnlyRelativeChildrenOfTheCorrectProfile() {
        assertNull("/storage/emulated/0".serverRoot())
        assertEquals(saved.root, (saved.root + "/folder/file").serverRoot())
        assertEquals("/my space", saved.remotePath(saved.root))
        assertEquals("/my space/ö/meeting.ics", saved.remotePath(saved.root + "/ö/meeting.ics"))
        assertEquals("/", saved.copy(directory = "/").remotePath(saved.root))
        assertThrows(IllegalArgumentException::class.java) { saved.remotePath("sftp://other/file") }
        for (suffix in listOf("/.", "/..", "/a/../b", "/a//b", "/a/")) {
            assertThrows(IllegalArgumentException::class.java) { saved.remotePath(saved.root + suffix) }
        }
    }

    @Test fun rejectsUnsafeNamesAndInvalidHosts() {
        for (value in listOf("", ".", "..", "a/b", "one\u0000two")) {
            assertThrows(IllegalArgumentException::class.java) { checkName(value) }
        }
        assertThrows(IllegalArgumentException::class.java) { saved.copy(port = 65536) }
        assertThrows(IllegalArgumentException::class.java) { saved.copy(host = "sftp://user@example.com") }
        assertThrows(IllegalArgumentException::class.java) { saved.copy(directory = "/../folder") }
    }

    @Test fun wildcardsAreLiteralNames() {
        assertEquals("/x\\*y\\?z\\\\", literal("/x*y?z\\"))
    }
}
