@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import me.rerere.rikkahub.shared.core.document.StagedImageAttachment
import me.rerere.rikkahub.shared.core.provider.LocalImageResolver
import me.rerere.rikkahub.shared.core.provider.ResolvedImage
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataWithContentsOfFile

private const val MAX_IMAGE_BYTES = 24 * 1024 * 1024

@Composable
actual fun rememberPlatformLocalImageResolver(): LocalImageResolver {
    val support = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory,NSUserDomainMask,true)
        .firstOrNull() as? String ?: error("Application Support directory is unavailable")
    val roots = listOf("$support/RikkaHub/Attachments", "$support/RikkaHub/CapsuleAttachments/files")
        .map { NSURL.fileURLWithPath(it).URLByResolvingSymlinksInPath().path ?: error("Invalid attachment root") }
    return remember(roots) {
        LocalImageResolver { uri, expectedMimeType ->
            runCatching {
                val url = NSURL.URLWithString(uri) ?: error("Invalid image URI")
                require(url.isFileURL())
                val path = url.path ?: error("Invalid image path")
                val resolvedPath = NSURL.fileURLWithPath(path).URLByResolvingSymlinksInPath().path ?: error("Invalid image path")
                require(roots.any { isStrictDescendantPath(resolvedPath, it) })
                val attributes = NSFileManager.defaultManager.attributesOfItemAtPath(resolvedPath, error = null)
                    ?: error("Image file is unavailable")
                val size = (attributes["NSFileSize"] as? NSNumber)?.longLongValue ?: error("Image size is unavailable")
                require(size in 1..MAX_IMAGE_BYTES.toLong())
                val data = NSData.dataWithContentsOfFile(resolvedPath) ?: error("Image file is unavailable")
                require(data.length.toLong() == size && data.length <= MAX_IMAGE_BYTES.toULong())
                val bytes = ByteArray(data.length.toInt())
                bytes.usePinned { data.getBytes(it.addressOf(0), data.length) }
                val sniffed = StagedImageAttachment.sniffMediaType(bytes) ?: error("Unsupported image format")
                require(expectedMimeType == null || expectedMimeType == sniffed)
                ResolvedImage(bytes, expectedMimeType ?: sniffed)
            }.getOrNull()
        }
    }
}
