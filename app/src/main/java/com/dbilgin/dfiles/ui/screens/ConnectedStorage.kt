package com.dbilgin.dfiles.ui.screens

import android.app.Activity
import android.provider.DocumentsContract
import androidx.compose.foundation.Image
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.graphics.drawable.toBitmap
import com.dbilgin.dfiles.data.storage.StorageApp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import com.dbilgin.dfiles.data.storage.ConnectedFolder
import com.dbilgin.dfiles.ui.viewmodel.FileViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun rememberFolderPicker(model: FileViewModel, onOpened: (ConnectedFolder) -> Unit): (StorageApp?) -> Unit {
    val scope = rememberCoroutineScope()
    val trees = model.remote.trees
    val owner = LocalLifecycleOwner.current
    var expected by rememberSaveable { mutableStateOf(emptyArray<String>()) }
    var requestedLabel by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    DisposableEffect(owner, trees) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch(Dispatchers.IO) {
                    trees.refresh()
                    trees.loadNames()
                }
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val authorities = expected
        expected = emptyArray()
        val data = result.data
        val uri = data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) {
            if (authorities.isNotEmpty() && uri.authority !in authorities) {
                error = "That folder belongs to a different app. Choose $requestedLabel in the picker menu, or use Add folder to choose any location."
                return@rememberLauncherForActivityResult
            }
            scope.launch {
                try {
                    val folder = withContext(Dispatchers.IO) { trees.connect(uri, data.flags) }
                    onOpened(folder)
                    withContext(Dispatchers.IO) { trees.loadNames() }
                } catch (_: Exception) {
                    error = "Could not keep access to this folder. Choose a folder that allows Android to save access."
                }
            }
        }
    }
    error?.let {
        AlertDialog(onDismissRequest = { error = null }, title = { Text("Couldn’t connect folder") },
            text = { Text(it) }, confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } })
    }
    return { app ->
        scope.launch {
            val intent = withContext(Dispatchers.IO) {
                trees.pickerIntent(app, model.fileListState.value.currentPath)
            }
            expected = app?.authorities?.toTypedArray() ?: emptyArray()
            requestedLabel = app?.label.orEmpty()
            try {
                try {
                    launcher.launch(intent)
                } catch (e: IllegalArgumentException) {
                    if (!intent.hasExtra(DocumentsContract.EXTRA_INITIAL_URI)) throw e
                    intent.removeExtra(DocumentsContract.EXTRA_INITIAL_URI)
                    launcher.launch(intent)
                }
            } catch (_: android.content.ActivityNotFoundException) {
                error = "The Android folder picker is unavailable on this device."
            } catch (_: IllegalArgumentException) {
                error = "Android couldn’t open the folder picker."
            }
        }
    }
}

@Composable
internal fun ConnectedStorage(model: FileViewModel, connect: (StorageApp?) -> Unit, manage: Boolean, open: (ConnectedFolder) -> Unit) {
    val trees = model.remote.trees
    val folders by trees.folders.collectAsState()
    val apps by trees.storageApps.collectAsState()
    val available = apps.filter { app -> folders.none { it.uri.authority in app.authorities } }
    val scope = rememberCoroutineScope()
    var removing by remember { mutableStateOf<ConnectedFolder?>(null) }
    val context = LocalContext.current
    val connected: @Composable () -> Unit = {
        folders.forEach { folder ->
            val app = apps.find { folder.uri.authority in it.authorities }
            ListItem(
                headlineContent = { Text(app?.label ?: folder.name.ifBlank { folder.provider }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    val detail = if (app == null) folder.provider else folder.name.ifBlank { "Connected" }
                    Text(detail + if (folder.writable) "" else " · Read only", maxLines = 2, overflow = TextOverflow.Ellipsis)
                },
                leadingContent = { StorageIcon(app) },
                trailingContent = {
                    if (manage) IconButton(onClick = { removing = folder }) {
                        Icon(Icons.Default.LinkOff, "Disconnect ${folder.title}")
                    }
                },
                modifier = Modifier.clickable { open(folder) }
            )
        }
    }
    val appsList: @Composable () -> Unit = {
        available.forEach { app ->
            ListItem(
                headlineContent = { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = if (manage) null else ({ Text("Choose a folder") }),
                leadingContent = { StorageIcon(app) },
                trailingContent = { Icon(Icons.Default.ChevronRight, null) },
                modifier = Modifier.clickable { connect(app) }
            )
        }
    }
    val addFolder: @Composable () -> Unit = {
        ListItem(headlineContent = { Text("Add folder") },
            leadingContent = { Icon(Icons.Default.Add, null) }, modifier = Modifier.clickable { connect(null) })
    }
    if (manage) {
        SettingsSection("Connected storage") {
            connected()
            addFolder()
        }
        if (available.isNotEmpty()) SettingsSection("Available apps") { appsList() }
    } else {
        Text(if (folders.isNotEmpty()) "Connected storage" else "Storage apps",
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        connected()
        if (available.isNotEmpty() && folders.isNotEmpty()) {
            Text("Available apps", Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        }
        appsList()
        addFolder()
    }

    removing?.let { folder ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Disconnect ${folder.title}?") },
            text = { Text("Release dfiles’ access to this folder. Your files and account will stay in place.") },
            confirmButton = { TextButton(onClick = {
                removing = null
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { trees.disconnect(folder) }
                        model.forgetRoot(folder.root)
                    } catch (_: Exception) {
                        android.widget.Toast.makeText(context, "Could not disconnect folder", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }) { Text("Disconnect") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } })
    }
}

@Composable
private fun StorageIcon(app: StorageApp?) {
    if (app != null) {
        val pm = LocalContext.current.packageManager
        val icon by produceState<ImageBitmap?>(null, app.packageName) {
            value = null
            value = withContext(Dispatchers.IO) {
                runCatching { pm.getApplicationIcon(app.packageName).toBitmap(96, 96).asImageBitmap() }.getOrNull()
            }
        }
        icon?.let {
            Image(it, null, Modifier.size(28.dp))
            return
        }
    }
    Icon(if (app == null) Icons.Default.FolderShared else Icons.Default.Cloud, null)
}
