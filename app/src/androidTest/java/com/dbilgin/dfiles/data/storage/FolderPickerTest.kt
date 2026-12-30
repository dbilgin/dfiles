package com.dbilgin.dfiles.data.storage

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import org.junit.Assert.*
import org.junit.Test

class FolderPickerTest {
    private val nextcloud = StorageApp("com.nextcloud.client", "Nextcloud", listOf("org.nextcloud.documents"))
    private val other = StorageApp("example.storage", "Example", listOf("example.documents"))

    @Suppress("DEPRECATION")
    private fun Intent.initial(): Uri? = getParcelableExtra(DocumentsContract.EXTRA_INITIAL_URI)

    private fun folder(id: String, time: Long) = ConnectedFolder(
        DocumentsContract.buildTreeDocumentUri("example.documents", id), "Example", id, true, time
    )

    @Test fun oneVisibleAccountUsesNextcloudRoot() {
        val account = "test+one@cloud.example.test:8443/path"
        val intent = folderPickerIntent(nextcloud, "", listOf(folder("local", 9))) { listOf(account) }
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, intent.action)
        assertEquals("org.nextcloud.documents", intent.initial()?.authority)
        assertEquals(listOf("root", account), intent.initial()?.pathSegments)
        assertTrue(intent.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0)
    }

    @Test fun hiddenOrAmbiguousAccountsKeepStandardPicker() {
        for (names in listOf(emptyList(), listOf(""), listOf("a", "b"))) {
            assertNull(folderPickerIntent(nextcloud, "", emptyList()) { names }.initial())
        }
        assertNull(folderPickerIntent(nextcloud, "", emptyList()) { throw SecurityException() }.initial())
    }

    @Test fun unrelatedAppsNeverQueryNextcloudAccounts() {
        var queried = false
        for (app in listOf(other, nextcloud.copy(packageName = "other"), nextcloud.copy(authorities = other.authorities), null)) {
            val intent = folderPickerIntent(app, "", emptyList()) {
                queried = true
                listOf("test")
            }
            assertNull(intent.initial())
        }
        assertFalse(queried)
    }

    @Test fun currentFolderThenLatestGrantAndNoStaleHints() {
        val older = folder("a", 10)
        val newer = folder("b", 20)
        val current = TreePath.child(older.root, "opaque/child:%", "Trips")
        fun initial(path: String, vararg saved: ConnectedFolder) =
            folderPickerIntent(null, path, saved.toList()) { emptyList() }.initial()
        assertEquals(TreePath.document(current), initial(current, newer, older))
        assertEquals(TreePath.document(newer.root), initial("/storage", newer, older))
        assertEquals(TreePath.document(newer.root), initial(current, newer))
        assertNull(initial(current))
    }
}
