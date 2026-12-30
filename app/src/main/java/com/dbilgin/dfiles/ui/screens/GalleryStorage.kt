package com.dbilgin.dfiles.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.data.storage.*
import com.dbilgin.dfiles.data.sftp.Server
import com.dbilgin.dfiles.ui.viewmodel.FileViewModel
import com.dbilgin.dfiles.ui.viewmodel.GalleryState
import kotlinx.coroutines.*

private fun folderLabel(root: String, path: String, model: FileViewModel): String = when {
    root == LOCAL_STORAGE -> path.removePrefix(model.getInternalStoragePath())
    root.startsWith("saf://") -> TreePath.display(path)
    else -> path.removePrefix(root)
}.ifEmpty { "/" }

@Composable
internal fun GallerySourcesCard(model: FileViewModel) {
    val all by model.gallerySources.collectAsState()
    val sources = all.filter { it.root != LOCAL_STORAGE }
    if (sources.isEmpty()) return
    var picking by remember { mutableStateOf<GallerySource?>(null) }
    picking?.let { source ->
        GalleryFolderPicker(source, model, { picking = null }) { path ->
            model.chooseGalleryFolder(source.root, path, open = false)
            picking = null
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Text("Include in Gallery", Modifier.padding(16.dp), style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary)
        Text("All storage shows your chosen folders. Turning a source off clears cached media and keeps your folder choice.",
            Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium)
        sources.forEach { source ->
            val enabled = source.included && source.folder != null
            ListItem(
                headlineContent = { Text(source.title) },
                supportingContent = { Text(source.folder?.let { folderLabel(source.root, it, model) }
                    ?: "Choose folder", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingContent = { Icon(Icons.Default.Folder, null) },
                trailingContent = {
                    Switch(enabled, { on ->
                        if (on && source.folder == null) picking = source
                        else model.includeInGallery(source.root, on)
                    })
                },
                modifier = Modifier.clickable { picking = source }
            )
        }
    }
    Spacer(Modifier.height(16.dp))
}

@Composable
internal fun GalleryStorageDialog(
    model: FileViewModel,
    sources: List<GallerySource>,
    selected: String,
    localOnly: Boolean,
    close: () -> Unit
) {
    var picking by rememberSaveable { mutableStateOf<String?>(if (localOnly) LOCAL_STORAGE else null) }
    val current = sources.find { it.root == picking }
    if (current != null) {
        GalleryFolderPicker(current, model, { if (localOnly) close() else picking = null }) {
            model.chooseGalleryFolder(current.root, it)
            close()
        }
        return
    }
    val options = sources + if (sources.any { it.included && it.folder != null })
        listOf(GallerySource(ALL_STORAGE, "All storage", true)) else emptyList()
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Gallery storage") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { option ->
                    val all = option.root == ALL_STORAGE
                    val subtitle = if (all) "Included folders only" else
                        option.folder?.let { folderLabel(option.root, it, model) } ?: "Choose folder"
                    ListItem(
                        headlineContent = { Text(option.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(subtitle, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        leadingContent = {
                            Icon(when {
                                selected == option.root && (all || option.folder != null) -> Icons.Default.Check
                                all -> Icons.Default.Collections
                                option.root == LOCAL_STORAGE -> Icons.Default.PhoneAndroid
                                option.root.startsWith("sftp://") -> Icons.Default.Dns
                                else -> Icons.Default.FolderShared
                            }, null)
                        },
                        trailingContent = {
                            if (option.folder != null) IconButton(onClick = { picking = option.root }) {
                                Icon(Icons.Default.FolderOpen, "Change folder for ${option.title}")
                            }
                        },
                        modifier = Modifier.clickable {
                            if (all || option.folder != null) {
                                model.selectGallery(option.root)
                                close()
                            } else picking = option.root
                        }
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Cancel") } }
    )
}

@Composable
private fun GalleryFolderPicker(
    source: GallerySource,
    model: FileViewModel,
    dismiss: () -> Unit,
    choose: (String) -> Unit
) {
    val root = source.root
    val base = if (root == LOCAL_STORAGE) model.getInternalStoragePath() else root
    var path by rememberSaveable(root) { mutableStateOf(source.folder ?: base) }
    var attempt by remember { mutableIntStateOf(0) }
    var children by remember(path, attempt) { mutableStateOf<List<FileItem>?>(null) }
    var failed by remember(path, attempt) { mutableStateOf(false) }
    var login by remember { mutableStateOf<Server?>(null) }
    val profile = model.remote.store.server(root)
    val needsLogin = profile != null && model.remote.store.credentials(profile) == null
    login?.let { server ->
        ServerEditor(server, model, { login = null }) {
            login = null
            path = base
            attempt++
        }
    }
    fun up() {
        if (path == base) dismiss() else path = path.substringBeforeLast('/')
    }
    LaunchedEffect(path, attempt, needsLogin) {
        if (needsLogin) return@LaunchedEffect
        val directory = path
        try {
            children = model.remote.galleryDirectories(directory)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            failed = true
        }
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Choose folder") },
        text = {
            BackHandler { up() }
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ::up) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Up one folder") }
                    Column(Modifier.weight(1f)) {
                        Text(source.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(folderLabel(root, path, model), maxLines = 3, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider()
                when {
                    needsLogin -> Button(onClick = { login = profile }) { Text("Sign in") }
                    failed -> {
                        Text("Folder unavailable", Modifier.padding(top = 12.dp))
                        TextButton(onClick = { attempt++ }) { Text("Retry") }
                    }
                    children == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    children.isNullOrEmpty() -> Text("No subfolders", Modifier.padding(16.dp))
                    else -> key(path) {
                        LazyColumn(Modifier.heightIn(max = 320.dp).weight(1f, fill = false)) {
                            items(children.orEmpty(), key = { it.path }) { folder ->
                                ListItem(
                                    leadingContent = { Icon(Icons.Default.Folder, null) },
                                    headlineContent = { Text(folder.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                    trailingContent = {
                                        IconButton(onClick = { choose(folder.path) }) {
                                            Icon(Icons.Default.CheckCircleOutline, "Use folder ${folder.name}")
                                        }
                                    },
                                    modifier = Modifier.clickable { path = folder.path }
                                )
                            }
                        }
                    }
                }
                Text("Only photos and videos directly in this folder will appear.",
                    Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = { choose(path) }, enabled = !failed && !needsLogin) { Text("Use this folder") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } }
    )
}

@Composable
internal fun GalleryOffline(model: FileViewModel, state: GalleryState) {
    var signingIn by remember { mutableStateOf<Server?>(null) }
    signingIn?.let { profile ->
        ServerEditor(profile, model, { signingIn = null }) {
            signingIn = null
            model.loadGallery()
        }
    }
    if (state.offline.isNotEmpty()) {
        Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
            Column(Modifier.heightIn(max = 144.dp).verticalScroll(rememberScrollState())) {
                state.offline.forEach { (root, message) ->
                    val login = model.remote.store.server(root)?.takeIf { model.remote.store.credentials(it) == null }
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CloudOff, null)
                        Spacer(Modifier.width(10.dp))
                        Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        if (login != null) TextButton(onClick = { signingIn = login }) { Text("Sign in") }
                        else TextButton(onClick = model::loadGallery, enabled = !state.isLoading) { Text("Retry") }
                    }
                }
            }
        }
    }
}
