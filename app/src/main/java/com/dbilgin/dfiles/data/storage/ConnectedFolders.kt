package com.dbilgin.dfiles.data.storage

import android.accounts.AccountManager
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ConnectedFolder(
    val uri: Uri,
    val provider: String,
    val name: String,
    val writable: Boolean,
    val grantedAt: Long
) {
    val root = TreePath.root(uri.toString())
    val title get() = if (name.isBlank() || name == provider) provider else "$provider · $name"
}

/** Android's persisted grants are the source of truth. No account credentials are requested. */
class ConnectedFolders(private val context: Context) {
    private val resolver: ContentResolver = context.contentResolver
    private val entries = MutableStateFlow<List<ConnectedFolder>>(emptyList())
    val folders = entries.asStateFlow()
    private val apps = MutableStateFlow<List<StorageApp>>(emptyList())
    val storageApps = apps.asStateFlow()

    fun find(path: String) = entries.value.find { it.root == path.connectedRoot() }

    @Synchronized fun refresh() {
        val pm = context.packageManager
        apps.value = runCatching { pm.storageApps() }.getOrDefault(emptyList())
        entries.value = resolver.persistedUriPermissions.filter {
            it.isReadPermission && DocumentsContract.isTreeUri(it.uri)
        }.map { grant ->
            val uri = grant.uri
            val label = uri.authority?.let { pm.resolveContentProvider(it, 0)?.applicationInfo?.loadLabel(pm)?.toString() }
                ?: uri.authority.orEmpty()
            val name = entries.value.firstOrNull { it.uri == uri }?.name.orEmpty()
            ConnectedFolder(uri, label, name, grant.isWritePermission, grant.persistedTime)
        }
    }

    fun loadNames() {
        for (folder in entries.value.filter { it.name.isBlank() }) {
            val name = runCatching { DocumentVolume(resolver, folder).stat(folder.root)?.name }.getOrNull() ?: continue
            synchronized(this) {
                entries.value = entries.value.map { if (it.uri == folder.uri) it.copy(name = name) else it }
            }
        }
    }

    internal fun pickerIntent(app: StorageApp?, currentPath: String) =
        folderPickerIntent(app, currentPath, entries.value) {
            AccountManager.get(context).getAccountsByType("nextcloud").map { it.name }
        }

    fun connect(uri: Uri, flags: Int): ConnectedFolder {
        require(uri.scheme == "content" && DocumentsContract.isTreeUri(uri)) { "Select a folder in the Android picker" }
        val allowed = flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        require(allowed and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0) { "Folder access was not granted" }
        resolver.takePersistableUriPermission(uri, allowed)
        refresh()
        return checkNotNull(entries.value.find { it.uri == uri }) { "This provider did not save folder access" }
    }

    fun disconnect(folder: ConnectedFolder) {
        val grant = resolver.persistedUriPermissions.firstOrNull { it.uri == folder.uri }
        if (grant != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                (if (grant.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
            resolver.releasePersistableUriPermission(folder.uri, flags)
        }
        refresh()
    }

    internal fun volume(path: String): DocumentVolume {
        val folder = checkNotNull(find(path)) { "Access lost. Connect the folder again in Settings." }
        return DocumentVolume(resolver, folder)
    }
}
