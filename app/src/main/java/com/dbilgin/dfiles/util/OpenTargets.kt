package com.dbilgin.dfiles.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import androidx.core.content.FileProvider
import com.dbilgin.dfiles.data.model.FileItem
import java.io.File

/** Keep ContentResolver.getType in sync with the type sent in the intent. */
class DfilesProvider : FileProvider() {
    override fun getType(uri: Uri): String {
        super.getType(uri) // Validate the URI against the configured provider roots.
        val extension = uri.lastPathSegment?.substringAfterLast('.', "").orEmpty()
        return FileMimeTypes.resolve(extension)
    }
}

data class OpenTarget(
    val label: String,
    val component: ComponentName,
    val type: String,
    val suggested: Boolean
)

private fun viewIntent(uri: Uri, type: String) = Intent(Intent.ACTION_VIEW)
    .setDataAndType(uri, type)
    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

internal fun Context.fileUri(item: FileItem): Uri {
    val file = File(item.path)
    require(file.isFile)
    return FileProvider.getUriForFile(this, "$packageName.provider", file)
}

private fun aliases(type: String): List<String> = when (type) {
    "text/calendar" -> listOf("application/ics", "application/ical", "text/x-vcalendar")
    "application/ics", "application/ical", "text/x-vcalendar" -> listOf("text/calendar")
    "application/pdf" -> listOf("application/x-pdf")
    "application/x-pdf" -> listOf("application/pdf")
    "text/x-vcard" -> listOf("text/vcard")
    "application/rtf" -> listOf("text/rtf")
    "text/csv" -> listOf("text/comma-separated-values", "application/csv")
    "text/xml" -> listOf("application/xml")
    "application/x-rar-compressed" -> listOf("application/vnd.rar")
    "application/zip" -> listOf("application/x-zip-compressed")
    else -> emptyList()
}

/** One row per app. Prefer its exact file handler over aliases and generic activities. */
fun Context.openTargets(
    uri: Uri,
    mimeType: String,
    includeAllApps: Boolean,
    onlyPackage: String? = null
): List<OpenTarget> {
    val pm = packageManager
    val targets = linkedMapOf<String, OpenTarget>()

    fun add(info: ResolveInfo, type: String, suggested: Boolean) {
        val activity = info.activityInfo
        val pkg = activity.packageName
        if (!activity.exported || pkg == packageName || pkg in targets) return
        if (activity.permission != null && checkSelfPermission(activity.permission) != PackageManager.PERMISSION_GRANTED) return
        val label = activity.applicationInfo.loadLabel(pm).toString()
        targets[pkg] = OpenTarget(label, ComponentName(pkg, activity.name), type, suggested)
    }

    val flags = PackageManager.MATCH_DEFAULT_ONLY or PackageManager.GET_RESOLVED_FILTER
    val types = listOf(mimeType) + aliases(mimeType)
    // An ACTION_VIEW match can also be a catch-all file manager. Only suggest
    // declared handlers for this format, then allow media and plain-text viewers.
    val matches = types.flatMap { type ->
        pm.queryIntentActivities(viewIntent(uri, type).setPackage(onlyPackage), flags).map { it to type }
    }
    for ((info, type) in matches) {
        if (type != FileMimeTypes.BINARY && type != "*/*" &&
            info.filter?.typesIterator()?.asSequence()?.any { it.equals(type, ignoreCase = true) } == true
        ) add(info, type, true)
    }
    val family = mimeType.substringBefore('/')
    if (family in setOf("image", "audio", "video") || mimeType == "text/plain") {
        for ((info, type) in matches) {
            val filters = info.filter?.typesIterator()?.asSequence().orEmpty()
            if (filters.any { it == family || it == "$family/*" }) add(info, type, true)
        }
    }
    if (!includeAllApps) return targets.values.sortedBy { it.label.lowercase() }

    for ((info, type) in matches) add(info, type, false)
    if (onlyPackage != null && onlyPackage in targets) return targets.values.toList()
    // Query without restricting the extension. Ignore Android database row handlers.
    pm.queryIntentActivities(viewIntent(uri, "*/*").setPackage(onlyPackage), flags).forEach { info ->
        val filters = info.filter?.typesIterator()?.asSequence().orEmpty()
        if (filters.any { !it.startsWith("vnd.android.cursor") }) add(info, "*/*", false)
    }
    // Apps without declared file associations can still be tried explicitly.
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(onlyPackage)
    pm.queryIntentActivities(launcher, 0).forEach { add(it, mimeType, false) }
    return targets.values.sortedWith(compareByDescending<OpenTarget> { it.suggested }
        .thenBy { it.label.lowercase() })
}

fun Context.openIn(uri: Uri, target: OpenTarget) {
    // Always deliver a file view request, never just launch the app's home screen.
    startActivity(viewIntent(uri, target.type).setComponent(target.component))
}
