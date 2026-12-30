package com.dbilgin.dfiles.ui.screens

import android.content.Intent
import com.dbilgin.dfiles.data.sftp.Server
import com.dbilgin.dfiles.data.storage.ConnectedFolder
import com.dbilgin.dfiles.data.storage.StorageApp
import com.dbilgin.dfiles.ui.viewmodel.FileViewModel
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.PackageInfoCompat
import com.dbilgin.dfiles.R
import com.dbilgin.dfiles.util.FileAppDefaults
import com.dbilgin.dfiles.ui.components.DefaultAppSheet

private const val GITHUB_URL = "https://github.com/dbilgin/dfiles"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(model: FileViewModel, edit: (Server?) -> Unit, connect: (StorageApp?) -> Unit, open: (ConnectedFolder) -> Unit) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val versionName = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    } catch (e: Exception) { "" }
    val versionCode = try {
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))
    } catch (e: Exception) { 0L }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.settings)) }
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp)
                .padding(top = 24.dp, bottom = 32.dp)
        ) {
            // App header card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                ),
                shape = CardDefaults.shape
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    AndroidView(
                        factory = { ctx ->
                            android.widget.ImageView(ctx).apply {
                                setImageDrawable(ctx.packageManager.getApplicationIcon(ctx.packageName))
                                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                            }
                        },
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            Card(Modifier.fillMaxWidth()) { ServerList(model, settings = true, onSelect = edit) }
            Spacer(modifier = Modifier.height(16.dp))
            Card(Modifier.fillMaxWidth()) { ConnectedStorage(model, connect, manage = true, open = open) }
            Spacer(modifier = Modifier.height(16.dp))
            GallerySourcesCard(model)
            FileDefaultsCard()
            Spacer(modifier = Modifier.height(16.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Files and Gallery", style = MaterialTheme.typography.titleMedium)
                    Text("Touch and hold the app icon to open Files or Gallery. Drag either shortcut to your home screen.")
                    Text("When Android asks how to open a file, choose dfiles and tap Always if available. Some apps use the system picker.")
                }
                ListItem(
                    headlineContent = { Text("Android default apps") },
                    trailingContent = { Icon(Icons.Filled.OpenInNew, null) },
                    modifier = Modifier.clickable {
                        val defaults = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                        context.startActivity(if (defaults.resolveActivity(context.packageManager) != null) defaults else details)
                    }
                )
            }
            Spacer(modifier = Modifier.height(28.dp))

            // About section
            Text(
                text = "About",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
            )
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(),
                shape = CardDefaults.shape
            ) {
                Column {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.version)) },
                        supportingContent = { Text("$versionName (build $versionCode)") }
                    )
                    HorizontalDivider()
                    ListItem(
                        headlineContent = { Text("Package") },
                        supportingContent = { Text(context.packageName) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            // Links section
            Text(
                text = "Links",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
            )
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_URL))
                        context.startActivity(intent)
                    },
                colors = CardDefaults.cardColors(),
                shape = CardDefaults.shape
            ) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.source_code)) },
                    supportingContent = { Text(GITHUB_URL) },
                    trailingContent = {
                        Icon(Icons.Filled.OpenInNew, contentDescription = "Open")
                    }
                )
            }
        }
    }
}

@Composable
private fun FileDefaultsCard() {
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
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Default apps for files", style = MaterialTheme.typography.titleMedium)
            Text(
                "Choose Always when opening a file. These choices apply only in dfiles."
            )
        }
        entries.forEach { (type, pkg) ->
            val label = remember(pkg) {
                runCatching {
                    val pm = context.packageManager
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                }.getOrDefault(pkg)
            }
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(fileTypeLabel(type)) },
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
}

private fun fileTypeLabel(type: String): String = when (type) {
    "application/pdf" -> "PDF"
    "text/calendar" -> "Calendar (.ics)"
    "text/plain" -> "Plain text"
    else -> android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type)?.uppercase() ?: type
}
