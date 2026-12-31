package me.rerere.rikkahub.ui.components.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIActivityViewController
import platform.UIKit.popoverPresentationController

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun rememberPlatformMessageShareLauncher(): MessageShareLauncher = remember {
    MessageShareLauncher { text, attachmentUris ->
        val shareText = shareableMessageText(text) ?: return@MessageShareLauncher false
        var presenter = UIApplication.sharedApplication.keyWindow?.rootViewController
            ?: return@MessageShareLauncher false
        while (presenter.presentedViewController != null) {
            presenter = presenter.presentedViewController!!
        }
        val activityItems = buildList<Any> {
            add(shareText)
            addAll(validatedShareAttachmentUrls(attachmentUris))
        }
        val activity = UIActivityViewController(activityItems, null)
        val anchor = presenter.view
        activity.popoverPresentationController?.apply {
            sourceView = anchor
            sourceRect = anchor.bounds
        }
        presenter.presentViewController(activity, animated = true, completion = null)
        true
    }
}

/** Only returns canonical files below RikkaHub's two app-owned attachment roots. */
@OptIn(ExperimentalForeignApi::class)
private fun validatedShareAttachmentUrls(uris: List<String>): List<NSURL> {
    val supportPath = NSSearchPathForDirectoriesInDomains(
        NSApplicationSupportDirectory,
        NSUserDomainMask,
        true,
    ).firstOrNull() as? String ?: return emptyList()
    val roots = listOf("$supportPath/RikkaHub/Attachments", "$supportPath/RikkaHub/CapsuleAttachments/files")
        .mapNotNull { root ->
            val rootUrl = NSURL.fileURLWithPath(root).URLByResolvingSymlinksInPath()
                ?: return@mapNotNull null
            rootUrl.path?.takeIf(String::isNotBlank)
        }
    val manager = NSFileManager.defaultManager
    return uris.distinct().mapNotNull { uri ->
        runCatching {
            require(uri.startsWith("file:///") && '?' !in uri && '#' !in uri && '\\' !in uri)
            require(uri.none { it.code < 0x20 || it.code == 0x7f })
            val source: NSURL = NSURL.URLWithString(uri) ?: error("Invalid attachment URL")
            require(source.isFileURL() && source.host == null)
            val sourcePath = source.path ?: error("Attachment path is unavailable")
            val resolvedUrl: NSURL = NSURL.fileURLWithPath(sourcePath).URLByResolvingSymlinksInPath()
                ?: error("Unable to resolve attachment URL")
            val resolvedPath = resolvedUrl.path ?: error("Resolved attachment path is unavailable")
            require(roots.any { root -> resolvedPath.startsWith(root.trimEnd('/') + "/") })
            val attributes = manager.attributesOfItemAtPath(resolvedPath, error = null)
                ?: error("Attachment is unavailable")
            require((attributes["NSFileType"] as? String) == "NSFileTypeRegular")
            NSURL.fileURLWithPath(resolvedPath)
        }.getOrNull()
    }.distinctBy { it.absoluteString }
}
