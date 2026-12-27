package me.rerere.rikkahub.ui.components.attachments

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import me.rerere.rikkahub.shared.core.document.StagedImageAttachment
import me.rerere.rikkahub.shared.core.provider.LocalImageResolver
import me.rerere.rikkahub.shared.core.provider.ResolvedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream

private const val MAX_IMAGE_BYTES = 24 * 1024 * 1024

@Composable
actual fun rememberPlatformLocalImageResolver(): LocalImageResolver {
    val context = LocalContext.current.applicationContext
    val roots = listOf(
        File(context.filesDir, "attachments").canonicalFile,
        File(context.filesDir, "rikkahub/capsule-attachments/files").canonicalFile,
    )
    return remember(roots) {
        LocalImageResolver { uri, expectedMimeType ->
            runCatching {
                val parsed = Uri.parse(uri)
                require(parsed.scheme == "file")
                val file = File(parsed.path ?: error("Invalid file URI")).canonicalFile
                require(roots.any { isStrictDescendantPath(file.path, it.path) } && file.isFile)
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
                val sniffed = StagedImageAttachment.sniffMediaType(bytes) ?: error("Unsupported image format")
                require(expectedMimeType == null || expectedMimeType == sniffed)
                ResolvedImage(bytes, expectedMimeType ?: sniffed)
            }.getOrNull()
        }
    }
}
