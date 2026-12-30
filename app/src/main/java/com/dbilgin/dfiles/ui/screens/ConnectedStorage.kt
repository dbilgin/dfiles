package com.dbilgin.dfiles.ui.screens

import android.app.Activity
import android.content.Intent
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
internal fun rememberFolderPicker(model: FileViewModel, onOpened: (ConnectedFolder) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val trees = model.remote.trees
    val owner = LocalLifecycleOwner.current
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
        val data = result.data
        val uri = data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) {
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
    return {
        try {
            launcher.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION))
        } catch (_: android.content.ActivityNotFoundException) {
            error = "The Android folder picker is unavailable on this device."
        }
    }
}

@Composable
internal fun ConnectedStorage(model: FileViewModel, connect: () -> Unit, manage: Boolean, open: (ConnectedFolder) -> Unit) {
    val trees = model.remote.trees
    val folders by trees.folders.collectAsState()
    val scope = rememberCoroutineScope()
    var removing by remember { mutableStateOf<ConnectedFolder?>(null) }
    val context = LocalContext.current
    Text("Connected storage", Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    if (manage) Text("Choose a folder from Nextcloud or another app in the Android folder picker.",
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium)
    folders.forEach { folder ->
        ListItem(
            headlineContent = { Text(folder.name.ifBlank { folder.provider }) },
            supportingContent = { Text(folder.provider + if (folder.writable) "" else " · Read only") },
            leadingContent = { Icon(Icons.Default.FolderShared, null) },
            trailingContent = {
                if (manage) IconButton(onClick = { removing = folder }) {
                    Icon(Icons.Default.LinkOff, "Disconnect ${folder.title}")
                }
            },
            modifier = Modifier.clickable { open(folder) }
        )
    }
    ListItem(headlineContent = { Text("Connect storage provider") },
        leadingContent = { Icon(Icons.Default.Add, null) }, modifier = Modifier.clickable(onClick = connect))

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
