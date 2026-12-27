@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.migration

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataWithContentsOfFile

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
    val resolvedPath = NSURL.fileURLWithPath(path).URLByResolvingSymlinksInPath().path ?: return null
    val manager = NSFileManager.defaultManager
    val permitted = roots.any { root ->
        val canonicalRoot = NSURL.fileURLWithPath(root).URLByResolvingSymlinksInPath().path ?: root
        resolvedPath.startsWith(canonicalRoot.trimEnd('/') + "/")
    }
    if (!permitted) return null
    val attributes = manager.attributesOfItemAtPath(resolvedPath, error = null) ?: return null
    val size = (attributes["NSFileSize"] as? NSNumber)?.longLongValue ?: return null
    if (size !in 1..MAX_CAPSULE_ATTACHMENT_READ_BYTES) return null
    val data = NSData.dataWithContentsOfFile(resolvedPath) ?: return null
    if (data.length.toLong() != size || data.length > MAX_CAPSULE_ATTACHMENT_READ_BYTES.toULong()) return null
    val bytes = ByteArray(data.length.toInt())
    bytes.usePinned { data.getBytes(it.addressOf(0), data.length) }
    return if (bytes.isEmpty()) null else bytes
}
