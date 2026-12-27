package me.rerere.rikkahub.ui.components.attachments

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import me.rerere.rikkahub.shared.core.provider.LocalImageResolver
import me.rerere.rikkahub.shared.core.provider.ResolvedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream

private const val MAX_IMAGE_BYTES = 24 * 1024 * 1024

@Composable
actual fun rememberPlatformLocalImageResolver(): LocalImageResolver {
    val context = LocalContext.current.applicationContext
    val root = File(context.filesDir, "attachments").canonicalFile
    return remember(root) {
        LocalImageResolver { uri, expectedMimeType ->
            runCatching {
                val parsed = Uri.parse(uri)
                require(parsed.scheme == "file")
                val file = File(parsed.path ?: error("Invalid file URI")).canonicalFile
                require(file.path.startsWith(root.path + File.separator) && file.isFile)
                require(file.length() in 1..MAX_IMAGE_BYTES.toLong())
                val bytes = FileInputStream(file).use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_IMAGE_BYTES)
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                val sniffed = sniffImageMime(bytes) ?: error("Unsupported image format")
                require(expectedMimeType == null || expectedMimeType == sniffed ||
                    (expectedMimeType in setOf("image/heic", "image/heif") && sniffed == "image/heif"))
                ResolvedImage(bytes, expectedMimeType ?: sniffed)
            }.getOrNull()
        }
    }
}

internal fun sniffImageMime(bytes: ByteArray): String? {
    if (bytes.size >= 8 && bytes.take(8).map { it.toInt() and 0xff } == listOf(137, 80, 78, 71, 13, 10, 26, 10)) return "image/png"
    if (bytes.size >= 3 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte()) return "image/jpeg"
    if (bytes.size >= 6 && bytes.decodeToString(0, 6).startsWith("GIF8")) return "image/gif"
    if (bytes.size >= 12 && bytes.decodeToString(0, 4) == "RIFF" && bytes.decodeToString(8, 12) == "WEBP") return "image/webp"
    if (bytes.size >= 12 && bytes.decodeToString(4, 8) == "ftyp") {
        val brand = bytes.decodeToString(8, 12)
        if (brand == "avif" || brand == "avis") return "image/avif"
        if (brand.startsWith("hei") || brand == "mif1" || brand == "msf1") return "image/heif"
    }
    return null
}
