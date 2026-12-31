@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import me.rerere.rikkahub.shared.core.document.EpubDocumentTextParser
import me.rerere.rikkahub.shared.core.document.DocxDocumentTextParser
import me.rerere.rikkahub.shared.core.document.PptxDocumentTextParser
import me.rerere.rikkahub.shared.core.provider.LocalDocumentResolver
import me.rerere.rikkahub.shared.core.provider.ResolvedDocumentPayload
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask

private const val MAX_DOCUMENT_BYTES = 1024 * 1024

@Composable
actual fun rememberPlatformLocalDocumentResolver(): LocalDocumentResolver {
    val support = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true)
        .firstOrNull() as? String ?: error("Application Support directory is unavailable")
    val roots = listOf("$support/RikkaHub/Attachments", "$support/RikkaHub/CapsuleAttachments/files")
        .map {
            val rootUrl = NSURL.fileURLWithPath(it).URLByResolvingSymlinksInPath() ?: error("Invalid attachment root")
            rootUrl.path ?: error("Invalid attachment root")
        }
    return remember(roots) {
        LocalDocumentResolver { uri, expectedMediaType ->
            runCatching {
                val url = NSURL.URLWithString(uri) ?: error("Invalid document URI")
                require(url.isFileURL())
                val path = url.path ?: error("Invalid document path")
                val resolvedUrl = NSURL.fileURLWithPath(path).URLByResolvingSymlinksInPath() ?: error("Invalid document path")
                val resolvedPath = resolvedUrl.path ?: error("Invalid document path")
                require(roots.any { isStrictDescendantPath(resolvedPath, it) })
                val attributes = NSFileManager.defaultManager.attributesOfItemAtPath(resolvedPath, error = null)
                    ?: error("Document file is unavailable")
                val size = (attributes["NSFileSize"] as? NSNumber)?.longLongValue ?: error("Document size is unavailable")
                val maxBytes = maxDocumentBytes(expectedMediaType)
                require(size in 1..maxBytes.toLong())
                val bytes = readAttachmentFileBytes(resolvedPath) ?: error("Document file is unavailable")
                require(bytes.size.toLong() == size && bytes.size <= maxBytes)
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
