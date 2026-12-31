@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import me.rerere.rikkahub.shared.core.document.DocxDocumentTextParser
import me.rerere.rikkahub.shared.core.document.EpubDocumentTextParser
import me.rerere.rikkahub.shared.core.document.PptxDocumentTextParser
import me.rerere.rikkahub.shared.core.document.StructuredDocumentParser
import me.rerere.rikkahub.shared.core.provider.LocalDocumentResolver
import me.rerere.rikkahub.shared.core.provider.ResolvedDocumentPayload
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataWithBytes
import platform.PDFKit.PDFDocument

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
                val mediaType = expectedMediaType?.substringBefore(';')?.trim()?.lowercase()
                ResolvedDocumentPayload(
                    bytes = bytes,
                    mediaType = expectedMediaType?.takeIf(String::isNotBlank) ?: "text/plain",
                    structuredParser = IosPdfDocumentTextParser.takeIf { mediaType == "application/pdf" },
                )
            }.getOrNull()
        }
    }
}

private fun maxDocumentBytes(expectedMediaType: String?): Int =
    when (expectedMediaType?.substringBefore(';')?.trim()?.lowercase()) {
        "application/pdf" -> MAX_PDF_BYTES
        "application/epub+zip" -> EpubDocumentTextParser.MAX_ARCHIVE_BYTES
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> DocxDocumentTextParser.MAX_ARCHIVE_BYTES
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> PptxDocumentTextParser.MAX_ARCHIVE_BYTES
        else -> MAX_DOCUMENT_BYTES
    }

/** Extracts text with Apple's PDFKit while keeping the original PDF bytes and page count bounded. */
private object IosPdfDocumentTextParser : StructuredDocumentParser {
    override fun extractText(bytes: ByteArray): String {
        require(bytes.isNotEmpty() && bytes.size <= MAX_PDF_BYTES) { "PDF exceeds the supported size" }
        val document = PDFDocument(data = bytes.toNSData()) ?: error("PDF is malformed")
        val pageCount = document.pageCount.toInt()
        require(pageCount in 1..MAX_PDF_PAGES) { "PDF has no pages or exceeds the supported page count" }
        val text = buildString {
            for (index in 0 until pageCount) {
                val pageText = document.pageAtIndex(index.toULong())?.string?.trim().orEmpty()
                if (pageText.isNotEmpty()) {
                    if (isNotEmpty()) append('\n')
                    val remaining = MAX_PDF_TEXT_CHARACTERS - length
                    if (pageText.length > remaining) {
                        append(pageText.take(remaining + 1))
                        break
                    }
                    append(pageText)
                }
            }
        }.trim()
        require(text.isNotBlank()) { "PDF contains no extractable text" }
        return text
    }
}

private fun ByteArray.toNSData(): NSData = usePinned { pinned ->
    NSData.dataWithBytes(bytes = pinned.addressOf(0), length = size.toULong())
}

private const val MAX_PDF_BYTES = 16 * 1024 * 1024
private const val MAX_PDF_PAGES = 2_000
private const val MAX_PDF_TEXT_CHARACTERS = 200_001
