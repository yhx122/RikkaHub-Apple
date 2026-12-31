@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import me.rerere.rikkahub.shared.core.document.StagedImageAttachment
import me.rerere.rikkahub.shared.core.provider.LocalImageResolver
import me.rerere.rikkahub.shared.core.provider.ResolvedImage
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSUserDomainMask

@Composable
actual fun rememberPlatformLocalImageResolver(): LocalImageResolver {
    val support = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory,NSUserDomainMask,true)
        .firstOrNull() as? String ?: error("Application Support directory is unavailable")
    val roots = listOf("$support/RikkaHub/Attachments", "$support/RikkaHub/CapsuleAttachments/files")
        .map {
            val rootUrl = NSURL.fileURLWithPath(it).URLByResolvingSymlinksInPath() ?: error("Invalid attachment root")
            rootUrl.path ?: error("Invalid attachment root")
        }
    return remember(roots) {
        LocalImageResolver { uri, expectedMimeType ->
            runCatching {
                val url = NSURL.URLWithString(uri) ?: error("Invalid image URI")
                require(url.isFileURL())
                val path = url.path ?: error("Invalid image path")
                val resolvedUrl = NSURL.fileURLWithPath(path).URLByResolvingSymlinksInPath() ?: error("Invalid image path")
                val resolvedPath = resolvedUrl.path ?: error("Invalid image path")
                require(roots.any { isStrictDescendantPath(resolvedPath, it) })
                val attributes = NSFileManager.defaultManager.attributesOfItemAtPath(resolvedPath, error = null)
                    ?: error("Image file is unavailable")
                val size = (attributes["NSFileSize"] as? NSNumber)?.longLongValue ?: error("Image size is unavailable")
                require(isValidPickedImageSize(size))
                val bytes = readAttachmentFileBytes(resolvedPath) ?: error("Image file is unavailable")
                require(bytes.size.toLong() == size && isValidPickedImageSize(bytes.size.toLong()))
                val sniffed = StagedImageAttachment.sniffMediaType(bytes) ?: error("Unsupported image format")
                require(expectedMimeType == null || expectedMimeType == sniffed)
                ResolvedImage(bytes, expectedMimeType ?: sniffed)
            }.getOrNull()
        }
    }
}
