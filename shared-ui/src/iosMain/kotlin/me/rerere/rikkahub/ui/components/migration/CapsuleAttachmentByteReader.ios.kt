@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.migration

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import me.rerere.rikkahub.ui.components.attachments.readAttachmentFileBytes

@Composable
actual fun rememberPlatformCapsuleAttachmentByteReader(): CapsuleAttachmentByteReader {
    val supportPath = NSSearchPathForDirectoriesInDomains(
        NSApplicationSupportDirectory,
        NSUserDomainMask,
        true,
    ).firstOrNull() as? String ?: error("Application Support directory is unavailable")
    val roots = remember(supportPath) {
        listOf("$supportPath/RikkaHub/Attachments", "$supportPath/RikkaHub/CapsuleAttachments/files")
    }
    return remember(roots) {
        CapsuleAttachmentByteReader { sourceUrl ->
            try {
                withContext(Dispatchers.Default) { readAppPrivateAttachment(sourceUrl, roots) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun readAppPrivateAttachment(sourceUrl: String, roots: List<String>): ByteArray? {
    val url = NSURL.URLWithString(sourceUrl) ?: return null
    if (!url.isFileURL() || url.host != null || url.query != null || url.fragment != null) return null
    val path = url.path ?: return null
    val resolvedUrl = NSURL.fileURLWithPath(path).URLByResolvingSymlinksInPath() ?: return null
    val resolvedPath = resolvedUrl.path ?: return null
    val manager = NSFileManager.defaultManager
    val permitted = roots.any { root ->
        val canonicalRootUrl = NSURL.fileURLWithPath(root).URLByResolvingSymlinksInPath()
        val canonicalRoot = canonicalRootUrl?.path ?: root
        resolvedPath.startsWith(canonicalRoot.trimEnd('/') + "/")
    }
    if (!permitted) return null
    val attributes = manager.attributesOfItemAtPath(resolvedPath, error = null) ?: return null
    val size = (attributes["NSFileSize"] as? NSNumber)?.longLongValue ?: return null
    if (size !in 1..MAX_CAPSULE_ATTACHMENT_READ_BYTES) return null
    val bytes = readAttachmentFileBytes(resolvedPath) ?: return null
    if (bytes.size.toLong() != size || bytes.size > MAX_CAPSULE_ATTACHMENT_READ_BYTES) return null
    return bytes
}
