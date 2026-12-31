package me.rerere.rikkahub.ui.components.attachments

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import me.rerere.rikkahub.shared.core.document.EpubDocumentTextParser
import me.rerere.rikkahub.shared.core.document.DocxDocumentTextParser
import me.rerere.rikkahub.shared.core.document.PptxDocumentTextParser
import me.rerere.rikkahub.shared.core.provider.LocalDocumentResolver
import me.rerere.rikkahub.shared.core.provider.ResolvedDocumentPayload
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream

private const val MAX_DOCUMENT_BYTES = 1024 * 1024

@Composable
actual fun rememberPlatformLocalDocumentResolver(): LocalDocumentResolver {
    val context = LocalContext.current.applicationContext
    val roots = listOf(
        File(context.filesDir, "attachments").canonicalFile,
        File(context.filesDir, "rikkahub/capsule-attachments/files").canonicalFile,
    )
    return remember(roots) {
        LocalDocumentResolver { uri, expectedMediaType ->
            runCatching {
                val parsed = Uri.parse(uri)
                require(parsed.scheme == "file")
                val file = File(parsed.path ?: error("Invalid file URI")).canonicalFile
                require(roots.any { isStrictDescendantPath(file.path, it.path) } && file.isFile)
                val maxBytes = maxDocumentBytes(expectedMediaType)
                require(file.length() in 1..maxBytes.toLong())
                val bytes = FileInputStream(file).use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= maxBytes)
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                ResolvedDocumentPayload(bytes, expectedMediaType?.takeIf(String::isNotBlank) ?: "text/plain")
            }.getOrNull()
        }
    }
}

private fun maxDocumentBytes(expectedMediaType: String?): Int =
    when (expectedMediaType?.substringBefore(';')?.trim()?.lowercase()) {
        "application/epub+zip" -> EpubDocumentTextParser.MAX_ARCHIVE_BYTES
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> DocxDocumentTextParser.MAX_ARCHIVE_BYTES
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> PptxDocumentTextParser.MAX_ARCHIVE_BYTES
        else -> MAX_DOCUMENT_BYTES
    }
