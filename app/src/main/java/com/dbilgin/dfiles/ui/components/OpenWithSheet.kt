package com.dbilgin.dfiles.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.dbilgin.dfiles.data.model.FileItem
import com.dbilgin.dfiles.util.FileAppDefaults
import com.dbilgin.dfiles.util.FileMimeTypes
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

@Composable
private fun AppChooser(
    name: String,
    mimeType: String,
    source: () -> Uri,
    startWithAllApps: Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val defaults = remember(context) { FileAppDefaults(context) }
    val typeKey = remember(name, mimeType) { FileAppDefaults.key(name, mimeType) }
    var savedPackage by remember(typeKey) { mutableStateOf(defaults.get(typeKey)) }
    val uri by produceState<Uri?>(null, name, mimeType) {
        value = withContext(Dispatchers.IO) { runCatching { source() }.getOrNull() }
        if (value == null) {
            Toast.makeText(context, "Cannot access this file", Toast.LENGTH_SHORT).show()
            onDismiss()
        }
    }
    val fileUri = uri ?: return
    // Only normal Open honors the saved association. Never flash the sheet before a direct launch.
    var ready by remember(fileUri, typeKey) { mutableStateOf(startWithAllApps || savedPackage == null) }
    if (!ready) {
        LaunchedEffect(fileUri, typeKey) {
            val pkg = savedPackage
            val target = if (pkg == null) null else withContext(Dispatchers.IO) {
                runCatching {
                    context.openTargets(fileUri, mimeType, includeAllApps = true, onlyPackage = pkg)
                        .firstOrNull { it.component.packageName == pkg }
                }.getOrNull()
            }
            if (target != null && runCatching { context.openIn(fileUri, target) }.isSuccess) {
                onDismiss()
                return@LaunchedEffect
            }
            // The chosen app may have been removed or disabled since the last open.
            if (typeKey != null) defaults.clear(typeKey)
            savedPackage = null
            ready = true
        }
        return
    }

    AppChoiceSheet(
        name = name,
        mimeType = mimeType,
        fileUri = fileUri,
        typeKey = typeKey,
        savedPackage = savedPackage,
        startWithAllApps = startWithAllApps,
        onDismiss = onDismiss
    ) { app, always ->
        try {
            context.openIn(fileUri, app)
            if (always && typeKey != null) defaults.set(typeKey, app.component.packageName)
            onDismiss()
        } catch (e: Exception) {
            Toast.makeText(context, "Could not open this file with ${app.label}", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun DefaultAppSheet(
    typeKey: String,
    savedPackage: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    // PackageManager can match a content URI and MIME type without reading or sharing any file.
    val queryUri = remember(context) {
        Uri.Builder().scheme("content").authority("${context.packageName}.provider").build()
    }
    AppChoiceSheet(
        name = null,
        mimeType = if (typeKey.startsWith('.')) FileMimeTypes.BINARY else typeKey,
        fileUri = queryUri,
        typeKey = typeKey,
        savedPackage = savedPackage,
        startWithAllApps = true,
        onDismiss = onDismiss
    ) { app, _ -> onSave(app.component.packageName) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppChoiceSheet(
    name: String?,
    mimeType: String,
    fileUri: Uri,
    typeKey: String?,
    savedPackage: String?,
    startWithAllApps: Boolean,
    onDismiss: () -> Unit,
    onChoose: (OpenTarget, Boolean) -> Unit
) {
    val context = LocalContext.current
    val editing = name == null
    var allApps by rememberSaveable(name, mimeType) { mutableStateOf(startWithAllApps) }
    var search by rememberSaveable(name, mimeType) { mutableStateOf("") }
    val showAll = allApps
    val apps by key(fileUri, mimeType, showAll) {
        produceState<List<OpenTarget>?>(null) {
            value = withContext(Dispatchers.IO) {
                runCatching { context.openTargets(fileUri, mimeType, includeAllApps = showAll) }
                    .getOrDefault(emptyList())
            }
        }
    }

    var selectedPackage by rememberSaveable(fileUri, allApps, search) { mutableStateOf<String?>(null) }
    val visible = if (!allApps) apps.orEmpty() else apps.orEmpty().filter {
        it.label.contains(search.trim(), ignoreCase = true) ||
            it.component.packageName.contains(search.trim(), ignoreCase = true)
    }
    val selected = visible.firstOrNull { it.component.packageName == selectedPackage }
        ?: if (!allApps) visible.singleOrNull() else null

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
                val title = when {
                    editing -> "Choose default app"
                    allApps -> "Open with"
                    else -> "Suggested apps"
                }
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            Column(Modifier.padding(horizontal = 24.dp, vertical = 10.dp)) {
                if (name != null) Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                val extension = (name ?: typeKey.orEmpty()).substringAfterLast('.', "").uppercase().takeIf {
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
                        AppRow(app, selected == app, showPackage = false, isDefault = false) {
                            selectedPackage = app.component.packageName
                        }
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
                            AppRow(app, selected == app, showPackage = true,
                                isDefault = app.component.packageName == savedPackage) {
                                selectedPackage = app.component.packageName
                            }
                        }
                    }
                }
            }
            if (!allApps) {
                TextButton(
                    onClick = { allApps = true },
                    modifier = Modifier.padding(horizontal = 16.dp)
                ) {
                    Icon(Icons.Filled.Apps, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Open with")
                }
            }
            if (visible.isNotEmpty()) {
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { if (editing) onDismiss() else selected?.let { onChoose(it, false) } },
                        enabled = editing || selected != null,
                        modifier = Modifier.weight(1f)
                    ) { Text(if (editing) "Cancel" else "Just once") }
                    if (typeKey != null) {
                        Button(
                            onClick = { selected?.let { onChoose(it, true) } },
                            enabled = selected != null,
                            modifier = Modifier.weight(1f)
                        ) { Text(if (editing) "Save" else "Always") }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppRow(
    app: OpenTarget,
    selected: Boolean,
    showPackage: Boolean,
    isDefault: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val pkg = app.component.packageName
    val icon by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, pkg) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
        }
    }
    ListItem(
        headlineContent = { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (showPackage) {
            { Text(if (isDefault) "Default in dfiles" else pkg, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        } else null,
        trailingContent = { RadioButton(selected = selected, onClick = null) },
        leadingContent = {
            Box(Modifier.size(40.dp)) {
                icon?.let { Image(it, null, Modifier.fillMaxSize()) }
            }
        },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 8.dp)
    )
}
