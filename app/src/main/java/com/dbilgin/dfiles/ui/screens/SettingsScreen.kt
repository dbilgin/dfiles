package com.dbilgin.dfiles.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.PackageInfoCompat
import com.dbilgin.dfiles.R
import com.dbilgin.dfiles.data.sftp.Server
import com.dbilgin.dfiles.data.storage.ConnectedFolder
import com.dbilgin.dfiles.data.storage.StorageApp
import com.dbilgin.dfiles.ui.components.DefaultAppSheet
import com.dbilgin.dfiles.ui.viewmodel.FileViewModel
import com.dbilgin.dfiles.util.FileAppDefaults

private const val GITHUB_URL = "https://github.com/dbilgin/dfiles"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    model: FileViewModel,
    edit: (Server?) -> Unit,
    connect: (StorageApp?) -> Unit,
    open: (ConnectedFolder) -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.settings)) },
            windowInsets = WindowInsets(0, 0, 0, 0)
        )
        Column(
            modifier = Modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .38f))
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            SettingsSection("Remote storage") { ServerList(model, settings = true, onSelect = edit) }
            ConnectedStorage(model, connect, manage = true, open = open)
            GallerySourcesCard(model)
            SettingsSection("Default apps") {
                FileDefaultRows()
                AndroidDefaultsRow()
            }
            SettingsSection("About") { AboutRows() }
        }
    }
}

@Composable
internal fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 8.dp).semantics { heading() }
        )
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
            Column(content = content)
        }
    }
}

@Composable
private fun AndroidDefaultsRow() {
    val context = LocalContext.current
    ListItem(
        headlineContent = { Text("Android default apps") },
        leadingContent = { Icon(Icons.Filled.Apps, null) },
        trailingContent = { Icon(Icons.Filled.OpenInNew, null) },
        modifier = Modifier.clickable {
            val defaults = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
            val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
            context.startActivity(if (defaults.resolveActivity(context.packageManager) != null) defaults else details)
        }
    )
}

@Composable
private fun AboutRows() {
    val context = LocalContext.current
    val version = remember(context) {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.versionName} (build ${PackageInfoCompat.getLongVersionCode(info)})"
        }.getOrDefault("—")
    }
    ListItem(
        headlineContent = { Text(stringResource(R.string.version)) },
        leadingContent = { Icon(Icons.Filled.Info, null) },
        trailingContent = { Text(version) }
    )
    ListItem(
        headlineContent = { Text("Package") },
        leadingContent = { Icon(Icons.Filled.Inventory2, null) },
        trailingContent = { Text(context.packageName) }
    )
    ListItem(
        headlineContent = { Text(stringResource(R.string.source_code)) },
        leadingContent = { Icon(Icons.Filled.Code, null) },
        trailingContent = { Icon(Icons.Filled.OpenInNew, "Open") },
        modifier = Modifier.clickable { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_URL))) }
    )
}

@Composable
private fun FileDefaultRows() {
    val context = LocalContext.current
    val defaults = remember(context) { FileAppDefaults(context) }
    var entries by remember(defaults) { mutableStateOf(defaults.entries()) }
    var editing by remember { mutableStateOf<String?>(null) }
    editing?.let { type ->
        DefaultAppSheet(
            typeKey = type,
            savedPackage = entries.getValue(type),
            onSave = { pkg ->
                defaults.set(type, pkg)
                entries = defaults.entries()
                editing = null
            },
            onDismiss = { editing = null }
        )
    }
    entries.forEach { (type, pkg) ->
        val label = remember(pkg) {
            runCatching {
                val pm = context.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(pkg)
        }
        ListItem(
            headlineContent = { Text(fileTypeLabel(type)) },
            leadingContent = { Icon(Icons.Filled.Description, null) },
            supportingContent = { Text(label) },
            trailingContent = {
                Row {
                    TextButton(onClick = { editing = type }) { Text("Change") }
                    TextButton(onClick = {
                        defaults.clear(type)
                        entries = entries - type
                    }) { Text("Clear") }
                }
            }
        )
    }
}

private fun fileTypeLabel(type: String): String = when (type) {
    "application/pdf" -> "PDF"
    "text/calendar" -> "Calendar (.ics)"
    "text/plain" -> "Plain text"
    else -> android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type)?.uppercase() ?: type
}
