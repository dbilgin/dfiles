package com.dbilgin.dfiles.data.storage

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract

private const val NEXTCLOUD_PACKAGE = "com.nextcloud.client"
private const val NEXTCLOUD_AUTHORITY = "org.nextcloud.documents"

// A hint to DocumentsUI, never a grant. Only the user's picker result can grant access.
internal fun folderPickerIntent(
    app: StorageApp?,
    currentPath: String,
    folders: List<ConnectedFolder>,
    visibleNextcloudAccounts: () -> List<String>
): Intent {
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
    if (app != null) intent.putExtra(DocumentsContract.EXTRA_PROMPT, "Choose a folder in ${app.label}")

    val initial = runCatching {
        initialLocation(app, currentPath, folders, visibleNextcloudAccounts)
    }.getOrNull()
    if (initial != null) intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initial)
    return intent
}

private fun initialLocation(
    app: StorageApp?,
    currentPath: String,
    folders: List<ConnectedFolder>,
    visibleNextcloudAccounts: () -> List<String>
): Uri? {
    val candidates = if (app == null) folders else folders.filter { it.uri.authority in app.authorities }
    // Preserve opaque provider IDs. A removed grant must not survive as a shortcut.
    if (candidates.any { it.root == currentPath.connectedRoot() }) return TreePath.document(currentPath)
    candidates.maxByOrNull { it.grantedAt }?.let { return TreePath.document(it.root) }

    // Nextcloud's RootCursor uses the Android account name as COLUMN_ROOT_ID.
    // Other providers use their own identifiers. Never guess a root from an app name.
    if (app?.packageName != NEXTCLOUD_PACKAGE || NEXTCLOUD_AUTHORITY !in app.authorities) return null
    val account = visibleNextcloudAccounts().singleOrNull()?.takeIf { it.isNotBlank() } ?: return null
    return DocumentsContract.buildRootUri(NEXTCLOUD_AUTHORITY, account)
}
