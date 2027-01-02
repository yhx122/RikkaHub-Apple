package me.rerere.rikkahub.shared.core.attachments

/** Classifies supported ISO-BMFF video brands from a file prefix without platform APIs. */
fun videoMimeTypeFromIsoBmffHeader(header: ByteArray): String? {
    if (header.size < 16 || header.ascii(4, 8) != "ftyp") return null

    fun mimeFor(brand: String): String? = when (brand) {
        "qt  " -> "video/quicktime"
        "mp4 ", "mp41", "mp42", "isom", "iso2", "iso3", "iso4", "iso5", "iso6", "iso7", "iso8", "avc1", "dash", "M4V " -> "video/mp4"
        else -> null
    }

    mimeFor(header.ascii(8, 12))?.let { return it }
    // ftyp stores a four-byte minor version at 12..15, followed by compatible brands.
    var offset = 16
    while (offset + 4 <= header.size) {
        mimeFor(header.ascii(offset, offset + 4))?.let { return it }
        offset += 4
    }
    return null
}

private fun ByteArray.ascii(start: Int, end: Int): String =
    copyOfRange(start, end).decodeToString()

/** MIME fallback for Android imports and platform viewers when a document provider omitted metadata. */
fun attachmentFallbackMimeType(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
    "txt", "md", "csv", "log" -> "text/plain"
    "html", "htm" -> "text/html"
    "json" -> "application/json"
    "xml" -> "application/xml"
    "yaml", "yml" -> "application/yaml"
    "pdf" -> "application/pdf"
    "doc" -> "application/msword"
    "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    "ppt" -> "application/vnd.ms-powerpoint"
    "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    "xls" -> "application/vnd.ms-excel"
    "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    "odt" -> "application/vnd.oasis.opendocument.text"
    "ods" -> "application/vnd.oasis.opendocument.spreadsheet"
    "odp" -> "application/vnd.oasis.opendocument.presentation"
    "rtf" -> "application/rtf"
    "epub" -> "application/epub+zip"
    "zip" -> "application/zip"
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "gif" -> "image/gif"
    "webp" -> "image/webp"
    "heic" -> "image/heic"
    "heif" -> "image/heif"
    "avif" -> "image/avif"
    "mp3" -> "audio/mpeg"
    "m4a", "mp4a" -> "audio/mp4"
    "aac" -> "audio/aac"
    "wav" -> "audio/wav"
    "ogg", "oga", "opus" -> "audio/ogg"
    "flac" -> "audio/flac"
    "mp4" -> "video/mp4"
    "m4v" -> "video/mp4"
    "mov" -> "video/quicktime"
    "webm" -> "video/webm"
    "mkv" -> "video/x-matroska"
    "avi" -> "video/x-msvideo"
    "mpg", "mpeg" -> "video/mpeg"
    else -> "application/octet-stream"
}
