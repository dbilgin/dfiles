package com.dbilgin.dfiles.util

import android.webkit.MimeTypeMap

/** Stable document types across Android versions, plus the device's full registry. */
object FileMimeTypes {
    const val BINARY = "application/octet-stream"

    fun resolve(extension: String): String = resolve(extension) {
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(it)
    }

    fun common(types: List<String>): String {
        val first = types.firstOrNull() ?: return "*/*"
        if (types.all { it == first }) return first
        val group = first.substringBefore('/')
        return if (group != "application" && types.all { it.startsWith("$group/") }) "$group/*" else "*/*"
    }

    internal fun resolve(extension: String, lookup: (String) -> String?): String =
        when (val ext = extension.trim().lowercase()) {
            "" -> BINARY
            // Images
            "jpg", "jpeg", "jpe", "jfif" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "svg" -> "image/svg+xml"
            "ico" -> "image/x-icon"
            "avif" -> "image/avif"
            "heic" -> "image/heic"
            "heif" -> "image/heif"
            "tif", "tiff" -> "image/tiff"
            "psd" -> "image/vnd.adobe.photoshop"
            "dng" -> "image/x-adobe-dng"

            // Videos
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "avi" -> "video/x-msvideo"
            "mov" -> "video/quicktime"
            "wmv" -> "video/x-ms-wmv"
            "flv" -> "video/x-flv"
            "webm" -> "video/webm"
            "3gp", "3gpp" -> "video/3gpp"
            "mpg", "mpeg" -> "video/mpeg"
            "ogv" -> "video/ogg"
            "srt" -> "application/x-subrip"
            "vtt" -> "text/vtt"

            // Audio
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg", "oga", "opus" -> "audio/ogg"
            "flac" -> "audio/flac"
            "aac" -> "audio/aac"
            "m4a" -> "audio/mp4"
            "wma" -> "audio/x-ms-wma"
            "m4b" -> "audio/mp4"
            "mid", "midi" -> "audio/midi"
            "m3u" -> "audio/x-mpegurl"
            "m3u8" -> "application/vnd.apple.mpegurl"

            // Documents
            "pdf" -> "application/pdf"
            "doc", "dot" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xls", "xlt", "xla" -> "application/vnd.ms-excel"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "ppt", "pps", "pot" -> "application/vnd.ms-powerpoint"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            "dotx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.template"
            "xltx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.template"
            "potx" -> "application/vnd.openxmlformats-officedocument.presentationml.template"
            "ppsx" -> "application/vnd.openxmlformats-officedocument.presentationml.slideshow"
            "docm" -> "application/vnd.ms-word.document.macroenabled.12"
            "dotm" -> "application/vnd.ms-word.template.macroenabled.12"
            "xlsm" -> "application/vnd.ms-excel.sheet.macroenabled.12"
            "xlsb" -> "application/vnd.ms-excel.sheet.binary.macroenabled.12"
            "xltm" -> "application/vnd.ms-excel.template.macroenabled.12"
            "pptm" -> "application/vnd.ms-powerpoint.presentation.macroenabled.12"
            "ppsm" -> "application/vnd.ms-powerpoint.slideshow.macroenabled.12"
            "potm" -> "application/vnd.ms-powerpoint.template.macroenabled.12"
            "rtf" -> "application/rtf"
            "xps" -> "application/vnd.ms-xpsdocument"
            "oxps" -> "application/oxps"
            "vsd", "vst" -> "application/vnd.visio"
            "vsdx" -> "application/vnd.ms-visio.drawing"
            "one" -> "application/onenote"
            "ps", "eps" -> "application/postscript"
            "pages" -> "application/vnd.apple.pages"
            "numbers" -> "application/vnd.apple.numbers"
            "keynote" -> "application/vnd.apple.keynote"
            "wpd" -> "application/vnd.wordperfect"
            "odt" -> "application/vnd.oasis.opendocument.text"
            "ods" -> "application/vnd.oasis.opendocument.spreadsheet"
            "odp" -> "application/vnd.oasis.opendocument.presentation"
            "odg" -> "application/vnd.oasis.opendocument.graphics"
            "odf" -> "application/vnd.oasis.opendocument.formula"
            "odb" -> "application/vnd.oasis.opendocument.database"
            "ott" -> "application/vnd.oasis.opendocument.text-template"
            "ots" -> "application/vnd.oasis.opendocument.spreadsheet-template"
            "otp" -> "application/vnd.oasis.opendocument.presentation-template"

            // Calendar, contacts, messages and maps
            "ics", "ical", "icalendar", "ifb" -> "text/calendar"
            "vcs" -> "text/x-vcalendar"
            "vcf", "vcard" -> "text/x-vcard"
            "eml" -> "message/rfc822"
            "msg" -> "application/vnd.ms-outlook"
            "gpx" -> "application/gpx+xml"
            "kml" -> "application/vnd.google-earth.kml+xml"
            "kmz" -> "application/vnd.google-earth.kmz"
            "geojson" -> "application/geo+json"

            // Books and comics
            "epub" -> "application/epub+zip"
            "mobi", "prc" -> "application/x-mobipocket-ebook"
            "azw", "azw3" -> "application/vnd.amazon.ebook"
            "fb2" -> "application/x-fictionbook+xml"
            "cbz" -> "application/vnd.comicbook+zip"
            "cbr" -> "application/vnd.comicbook-rar"
            "djvu", "djv" -> "image/vnd.djvu"

            // Text
            "txt", "log", "ini", "cfg", "conf", "properties", "nfo", "rst", "toml" -> "text/plain"
            "html", "htm" -> "text/html"
            "css" -> "text/css"
            "js" -> "text/javascript"
            "json" -> "application/json"
            "xml" -> "text/xml"
            "md", "markdown" -> "text/markdown"
            "csv" -> "text/csv"
            "tsv" -> "text/tab-separated-values"
            "yml", "yaml" -> "application/yaml"
            "xhtml" -> "application/xhtml+xml"
            "mht", "mhtml" -> "multipart/related"

            // Code
            "kt", "kts" -> "text/x-kotlin"
            "java" -> "text/x-java"
            "py" -> "text/x-python"
            "c", "cpp", "h" -> "text/x-c"
            "go", "rs", "rb", "php", "swift", "dart", "gradle", "lua", "sql", "jsx", "tsx" -> "text/plain"
            "sh" -> "application/x-sh"

            // Archives
            "zip" -> "application/zip"
            "rar" -> "application/x-rar-compressed"
            "7z" -> "application/x-7z-compressed"
            "tar" -> "application/x-tar"
            "gz", "tgz" -> "application/gzip"
            "bz2", "tbz2" -> "application/x-bzip2"
            "xz", "txz" -> "application/x-xz"
            "zst" -> "application/zstd"
            "jar" -> "application/java-archive"
            "xapk", "apks", "aab" -> "application/zip"
            "iso" -> "application/x-iso9660-image"

            // Certificates and fonts
            "p12", "pfx" -> "application/x-pkcs12"
            "cer", "crt" -> "application/x-x509-ca-cert"
            "pem" -> "application/x-pem-file"
            "ttf" -> "font/ttf"
            "otf" -> "font/otf"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"

            // Android
            "apk" -> "application/vnd.android.package-archive"

            else -> lookup(ext) ?: BINARY
        }
}
