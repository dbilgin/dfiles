package com.dbilgin.dfiles

/** The caller's base MIME type and any narrower alternatives must both match. */
class PickerTypes(type: String?, extras: List<String> = emptyList()) {
    private val base = when (val mime = type?.normalized()) {
        null, "", "*/*" -> "*/*"
        "vnd.android.cursor.dir/image" -> "image/*"
        "vnd.android.cursor.dir/video" -> "video/*"
        else -> mime
    }
    private val alternatives = extras.map { it.normalized() }.filter { it.isNotBlank() }
    private val types = if (alternatives.isEmpty()) listOf(base) else alternatives.mapNotNull {
        when {
            matches(base, it) -> it
            matches(it, base) -> base
            else -> null
        }
    }

    val images = types.any { it == "*/*" || it.startsWith("image/") }
    val videos = types.any { it == "*/*" || it.startsWith("video/") }
    val mediaOnly = types.isNotEmpty() && types.all { it.startsWith("image/") || it.startsWith("video/") }

    fun accepts(mime: String): Boolean {
        val actual = mime.normalized()
        return types.any { matches(it, actual) }
    }

    private fun String.normalized() = substringBefore(';').trim().lowercase()

    private fun matches(filter: String, actual: String) = filter == "*/*" || filter == actual ||
        (filter.endsWith("/*") && actual.startsWith(filter.dropLast(1)))
}

class Picker(
    val types: PickerTypes,
    val select: (path: String, mime: String) -> Unit,
    val cancel: () -> Unit
)
