package me.rerere.rikkahub.shared.core.provider

data class ResolvedImage(val bytes: ByteArray, val mimeType: String)

/** Platform boundary for reading an app-owned local image URI into provider-ready bytes. */
fun interface LocalImageResolver {
    fun resolve(uri: String, expectedMimeType: String?): ResolvedImage?
}

internal fun resolveImageDataUrl(uri: String, expectedMimeType: String?, resolver: LocalImageResolver?): String {
    if (uri.startsWith("https://") || uri.startsWith("http://") || uri.startsWith("data:")) return uri
    val image = resolver?.resolve(uri, expectedMimeType) ?: throw ProviderRequestException(ProviderRequestProblem.INVALID_IMAGE_URI)
    require(image.bytes.isNotEmpty() && image.mimeType.isNotBlank() && ';' !in image.mimeType && ',' !in image.mimeType) {
        "Resolved image payload is invalid"
    }
    return "data:${image.mimeType};base64,${base64(image.bytes)}"
}

private fun base64(bytes: ByteArray): String {
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    val result = StringBuilder(((bytes.size + 2) / 3) * 4)
    var index = 0
    while (index < bytes.size) {
        val first = bytes[index++].toInt() and 0xff
        val hasSecond = index < bytes.size
        val second = if (hasSecond) bytes[index++].toInt() and 0xff else 0
        val hasThird = index < bytes.size
        val third = if (hasThird) bytes[index++].toInt() and 0xff else 0
        result.append(alphabet[first ushr 2])
        result.append(alphabet[((first and 3) shl 4) or (second ushr 4)])
        result.append(if (hasSecond) alphabet[((second and 15) shl 2) or (third ushr 6)] else '=')
        result.append(if (hasThird) alphabet[third and 63] else '=')
    }
    return result.toString()
}
