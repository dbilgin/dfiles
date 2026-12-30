package com.dbilgin.dfiles.util

import android.content.Context

/** File associations local to dfiles. Never store file names, paths, or temporary URI grants. */
class FileAppDefaults(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("file_app_defaults", Context.MODE_PRIVATE)

    fun get(key: String?): String? = key?.let { prefs.getString(it, null) }

    fun set(key: String, packageName: String) {
        prefs.edit().putString(key, packageName).apply()
    }

    fun clear(key: String) {
        prefs.edit().remove(key).apply()
    }

    fun entries(): Map<String, String> = prefs.all.mapNotNull { (key, value) ->
        (value as? String)?.let { key to it }
    }.toMap().toSortedMap()

    companion object {
        fun key(name: String, mimeType: String): String? {
            val type = mimeType.substringBefore(';').trim().lowercase()
            val extension = name.substringAfterLast('.', "").lowercase()
                .takeIf { it.length in 1..24 && it.all(Char::isLetterOrDigit) }
            return when (type) {
                "application/x-pdf" -> "application/pdf"
                "application/ics", "application/ical", "text/x-vcalendar" -> "text/calendar"
                FileMimeTypes.BINARY, "*/*", "" -> extension?.let { ".$it" }
                else -> if (type.endsWith("/*")) extension?.let { ".$it" } else type
            }
        }
    }
}
