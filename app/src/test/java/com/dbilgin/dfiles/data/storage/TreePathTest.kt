package com.dbilgin.dfiles.data.storage

import org.junit.Assert.*
import org.junit.Test

class TreePathTest {
    @Test fun identitiesAndLabelsAreSeparate() {
        val root = TreePath.root("content://example/tree/primary%3ADocuments%2FCloud")
        val id = "11/A:B+%?!#€"
        val name = "Trip: itinerary 100% #1"
        val first = TreePath.child(root, id, name)
        val second = TreePath.child(root, "other", name)
        assertNotEquals(first, second)
        assertEquals(root, first.connectedRoot())
        assertEquals(id, TreePath.id(first.substringAfterLast('/')))
        assertEquals("/$name/一", TreePath.display(TreePath.child(first, "123", "一")))
        assertEquals("sftp://server", "sftp://server/folder/file".connectedRoot())
        assertNull("/storage/emulated/0".connectedRoot())
    }
}
