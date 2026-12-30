package com.dbilgin.dfiles.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.util.OpenTarget
import com.dbilgin.dfiles.util.fileUri
import com.dbilgin.dfiles.util.openIn
import com.dbilgin.dfiles.util.openTargets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SuggestedAppsSheet(item: FileItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AppChooser(item.name, item.mimeType, { context.fileUri(item) }, startWithAllApps = false, onDismiss)
}

@Composable
fun SuggestedAppsSheet(name: String, mimeType: String, uri: Uri, onDismiss: () -> Unit) {
    AppChooser(name, mimeType, { uri }, startWithAllApps = false, onDismiss)
}

@Composable
fun OpenWithSheet(item: FileItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AppChooser(item.name, item.mimeType, { context.fileUri(item) }, startWithAllApps = true, onDismiss)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppChooser(
    name: String,
    mimeType: String,
    source: () -> Uri,
    startWithAllApps: Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var allApps by rememberSaveable(name, mimeType) { mutableStateOf(startWithAllApps) }
    var search by rememberSaveable(name, mimeType) { mutableStateOf("") }
    val uri by produceState<Uri?>(null, name, mimeType) {
        value = withContext(Dispatchers.IO) { runCatching { source() }.getOrNull() }
        if (value == null) {
            Toast.makeText(context, "Cannot access this file", Toast.LENGTH_SHORT).show()
            onDismiss()
        }
    }
    val fileUri = uri ?: return
    val showAll = allApps
    val apps by key(fileUri, mimeType, showAll) {
        produceState<List<OpenTarget>?>(null) {
            value = withContext(Dispatchers.IO) {
                runCatching { context.openTargets(fileUri, mimeType, includeAllApps = showAll) }
                    .getOrDefault(emptyList())
            }
        }
    }

    fun launch(app: OpenTarget) {
        try {
            context.openIn(fileUri, app)
            onDismiss()
        } catch (e: Exception) {
            Toast.makeText(context, "Could not open this file with ${app.label}", Toast.LENGTH_SHORT).show()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier.fillMaxWidth()
                .then(if (allApps) Modifier.fillMaxHeight(0.85f) else Modifier)
                .imePadding()
        ) {
            Row(
                Modifier.padding(start = if (allApps && !startWithAllApps) 8.dp else 24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (allApps && !startWithAllApps) {
                    IconButton(onClick = { allApps = false }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to suggested apps")
                    }
                }
                Text(if (allApps) "Open with" else "Suggested apps", style = MaterialTheme.typography.titleLarge)
            }
            Column(Modifier.padding(horizontal = 24.dp, vertical = 10.dp)) {
                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                val extension = name.substringAfterLast('.', "").uppercase().takeIf {
                    it.length in 1..12 && it.all(Char::isLetterOrDigit)
                }
                Text(
                    "File type  ·  " + listOfNotNull(extension, mimeType).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (allApps) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search apps") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }
            if (apps == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            val visible = if (!allApps) apps.orEmpty() else apps.orEmpty().filter {
                it.label.contains(search.trim(), ignoreCase = true) ||
                    it.component.packageName.contains(search.trim(), ignoreCase = true)
            }
            LazyColumn(
                modifier = Modifier.weight(1f, fill = allApps),
                contentPadding = PaddingValues(bottom = if (allApps) 24.dp else 0.dp)
            ) {
                if (apps != null && visible.isEmpty()) item {
                    Text(
                        if (allApps) "No apps found" else "No suggested apps for this file type.",
                        Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                    )
                }
                if (!allApps) {
                    items(visible, key = { it.component.packageName }) { app ->
                        AppRow(app, showPackage = false) { launch(app) }
                    }
                } else {
                    for (suggested in listOf(true, false)) {
                        val group = visible.filter { it.suggested == suggested }
                        if (group.isEmpty()) continue
                        item {
                            Text(if (suggested) "Suggested" else "Other apps",
                                Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                            if (!suggested) Text("These apps may not support this file.",
                                Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        items(group, key = { it.component.packageName }) { app ->
                            AppRow(app, showPackage = true) { launch(app) }
                        }
                    }
                }
            }
            if (!allApps) {
                OutlinedButton(
                    onClick = { allApps = true },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    Icon(Icons.Filled.Apps, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Open with")
                }
            }
        }
    }
}

@Composable
private fun AppRow(app: OpenTarget, showPackage: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val pkg = app.component.packageName
    val icon by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, pkg) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
        }
    }
    ListItem(
        headlineContent = { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (showPackage) { { Text(pkg, maxLines = 1, overflow = TextOverflow.Ellipsis) } } else null,
        leadingContent = {
            Box(Modifier.size(40.dp)) {
                icon?.let { Image(it, null, Modifier.fillMaxSize()) }
            }
        },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 8.dp)
    )
}
