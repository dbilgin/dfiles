package com.dbilgin.dfiles.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
fun OpenWithSheet(item: FileItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    OpenWithSheet(item.name, item.mimeType, { context.fileUri(item) }, onDismiss)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenWithSheet(name: String, mimeType: String, source: () -> Uri, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var search by remember(name) { mutableStateOf("") }
    val request by produceState<Pair<Uri, List<OpenTarget>>?>(null, name, mimeType) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val uri = source()
                uri to context.openTargets(uri, mimeType)
            }.getOrNull()
        }
        if (value == null) {
            Toast.makeText(context, "Cannot access this file", Toast.LENGTH_SHORT).show()
            onDismiss()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).imePadding()) {
            Text("Open with", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge)
            Text(name, Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search apps") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true,
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)
            )
            val apps = request?.second
            if (apps == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            val visible = apps.orEmpty().filter {
                it.label.contains(search.trim(), ignoreCase = true) ||
                    it.component.packageName.contains(search.trim(), ignoreCase = true)
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (apps != null && visible.isEmpty()) item { Text("No apps found", Modifier.padding(24.dp)) }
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
                        AppRow(app) {
                            try {
                                context.openIn(requireNotNull(request).first, app)
                                onDismiss()
                            } catch (e: Exception) {
                                Toast.makeText(context, "Could not open this file with ${app.label}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppRow(app: OpenTarget, onClick: () -> Unit) {
    val context = LocalContext.current
    val pkg = app.component.packageName
    val icon by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, pkg) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
        }
    }
    ListItem(
        headlineContent = { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(pkg, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingContent = {
            Box(Modifier.size(40.dp)) {
                icon?.let { Image(it, null, Modifier.fillMaxSize()) }
            }
        },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 8.dp)
    )
}
