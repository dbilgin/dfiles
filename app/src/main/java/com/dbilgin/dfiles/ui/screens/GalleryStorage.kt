package com.dbilgin.dfiles.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dbilgin.dfiles.data.storage.*
import com.dbilgin.dfiles.data.sftp.Server
import com.dbilgin.dfiles.ui.viewmodel.FileViewModel
import com.dbilgin.dfiles.ui.viewmodel.GalleryState

@Composable
internal fun GallerySourcesCard(model: FileViewModel) {
    val sources by model.gallerySources.collectAsState()
    if (sources.isEmpty()) return
    Card(Modifier.fillMaxWidth()) {
        Text("Include in Gallery", Modifier.padding(16.dp), style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary)
        Text("Choose which folders and servers appear in All storage. Turning a source off clears its gallery cache.",
            Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium)
        sources.forEach { source ->
            ListItem(
                headlineContent = { Text(source.title) },
                leadingContent = { Icon(Icons.Default.PhotoLibrary, null) },
                trailingContent = {
                    Switch(source.included, { model.includeInGallery(source.root, it) })
                },
                modifier = Modifier.clickable { model.includeInGallery(source.root, !source.included) }
            )
        }
    }
    Spacer(Modifier.height(16.dp))
}

@Composable
internal fun GalleryStorage(
    model: FileViewModel,
    state: GalleryState,
    sources: List<GallerySource>
) {
    var choosing by remember { mutableStateOf(false) }
    val options = listOf(
        GallerySource(LOCAL_STORAGE, "Internal Storage", true),
        GallerySource(ALL_STORAGE, "All storage", true)
    ) + sources
    val current = options.find { it.root == state.source } ?: options.first()
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { choosing = true }, modifier = Modifier.weight(1f), enabled = !state.isSelectionMode) {
            Icon(Icons.Default.Storage, "Select gallery storage")
            Spacer(Modifier.width(10.dp))
            Text(current.title, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Default.ArrowDropDown, null)
        }
        IconButton(onClick = model::loadGallery, enabled = !state.isSelectionMode && !state.isLoading) {
            Icon(Icons.Default.Refresh, "Refresh gallery")
        }
    }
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
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text("Gallery storage") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { option ->
                    val subtitle = when (option.root) {
                        LOCAL_STORAGE -> null
                        ALL_STORAGE -> "Phone and included sources"
                        else -> if (option.included) "Included in Gallery" else "Tap to include and browse"
                    }
                    ListItem(
                        headlineContent = { Text(option.title) },
                        supportingContent = subtitle?.let { { Text(it) } },
                        leadingContent = {
                            Icon(when (option.root) {
                                LOCAL_STORAGE -> Icons.Default.PhoneAndroid
                                ALL_STORAGE -> Icons.Default.Collections
                                else -> if (option.root.startsWith("sftp://")) Icons.Default.Dns else Icons.Default.FolderShared
                            }, null)
                        },
                        trailingContent = { if (option.root == current.root) Icon(Icons.Default.Check, "Selected") },
                        modifier = Modifier.clickable {
                            choosing = false
                            model.selectGallery(option.root)
                        }
                    )
                }
                Text(if (sources.isEmpty()) "Connect a folder or SFTP server in Settings."
                    else "Manage included sources in Settings → Include in Gallery.",
                    Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } }
    )
}
