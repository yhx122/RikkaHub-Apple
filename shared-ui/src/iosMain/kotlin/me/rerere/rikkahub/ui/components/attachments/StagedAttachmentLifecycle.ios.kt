@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSUserDomainMask

@Composable
actual fun rememberStagedAttachmentCleaner(): (String) -> Boolean = remember {
    val support = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true)
        .firstOrNull() as? String ?: return@remember { false }
    val rootUrl = NSURL.fileURLWithPath("$support/RikkaHub/Attachments")
        .URLByResolvingSymlinksInPath() ?: return@remember { false }
    val root = rootUrl.path ?: return@remember { false }
    val rootPrefix = root.trimEnd('/') + "/"
    val manager = NSFileManager.defaultManager
    val cleaner: (String) -> Boolean = { uri ->
        runCatching {
            val url = NSURL.URLWithString(uri) ?: error("Invalid attachment URI")
            require(url.isFileURL())
            val path = url.path ?: error("Invalid attachment path")
            val canonicalUrl = NSURL.fileURLWithPath(path).URLByResolvingSymlinksInPath()
                ?: error("Invalid attachment path")
            val canonicalPath = canonicalUrl.path ?: error("Invalid attachment path")
            require(canonicalPath.startsWith(rootPrefix))
            manager.removeItemAtPath(canonicalPath, error = null)
        }.getOrDefault(false)
    }
    cleaner
}
