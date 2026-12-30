package com.dbilgin.dfiles.data.storage

import android.content.Intent
import android.content.pm.PackageManager
import android.provider.DocumentsContract

data class StorageApp(val packageName: String, val label: String, val authorities: List<String>)

// These are the system picker's local volumes, file categories and diagnostic tools.
// Filter by authority rather than excluding system apps, since Drive can be preinstalled.
private val systemSources = setOf(
    "com.android.externalstorage.documents", "com.android.providers.downloads.documents",
    "com.android.providers.media.documents", "com.android.documentsui.archives",
    "com.android.mtp.documents", "com.android.shell.documents", "com.android.traceur.documents"
)

// Only discover registered apps. The system picker owns account and root discovery.
internal fun PackageManager.storageApps(): List<StorageApp> =
    queryIntentContentProviders(Intent(DocumentsContract.PROVIDER_INTERFACE), 0)
        .mapNotNull { it.providerInfo }
        .filter { it.exported && it.grantUriPermissions && it.enabled && it.applicationInfo.enabled }
        .groupBy { it.packageName }
        .mapNotNull { (pkg, providers) ->
            val authorities = providers.flatMap { it.authority.orEmpty().split(';') }
                .filter { it.isNotBlank() }.distinct()
            if (authorities.isEmpty() || authorities.any { it in systemSources }) return@mapNotNull null
            val label = providers.first().applicationInfo.loadLabel(this).toString().trim()
            StorageApp(pkg, label.ifBlank { pkg }, authorities)
        }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
