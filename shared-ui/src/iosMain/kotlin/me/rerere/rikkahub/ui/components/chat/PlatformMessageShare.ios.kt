package me.rerere.rikkahub.ui.components.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSURL
import platform.CoreGraphics.CGRectGetMidX
import platform.CoreGraphics.CGRectGetMidY
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIApplication
import platform.UIKit.UIActivityViewController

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
        activity.popoverPresentationController()?.let { popover ->
            popover.sourceView = presenter.view
            val bounds = presenter.view.bounds
            popover.sourceRect = CGRectMake(
                CGRectGetMidX(bounds),
                CGRectGetMidY(bounds),
                1.0,
                1.0,
            )
        }
        presenter.presentViewController(activity, animated = true, completion = null)
        true
    }
}

/** Only returns canonical files below RikkaHub's two app-owned attachment roots. */
private fun validatedShareAttachmentUrls(uris: List<String>): List<NSURL> {
    val supportPath = NSSearchPathForDirectoriesInDomains(
        NSApplicationSupportDirectory,
        NSUserDomainMask,
        true,
    ).firstOrNull() as? String ?: return emptyList()
    val roots = listOf("$supportPath/RikkaHub/Attachments", "$supportPath/RikkaHub/CapsuleAttachments/files")
        .mapNotNull { NSURL.fileURLWithPath(it).URLByResolvingSymlinksInPath().path }
    val manager = NSFileManager.defaultManager
    return uris.distinct().mapNotNull { uri ->
        runCatching {
            require(uri.startsWith("file:///") && '?' !in uri && '#' !in uri && '\\' !in uri)
            require(uri.none { it.code < 0x20 || it.code == 0x7f })
            val source = NSURL.URLWithString(uri) ?: error("Invalid attachment URL")
            require(source.isFileURL() && source.host == null)
            val sourcePath = source.path ?: error("Attachment path is unavailable")
            val resolvedPath = NSURL.fileURLWithPath(sourcePath).URLByResolvingSymlinksInPath().path
                ?: error("Attachment path is unavailable")
            require(roots.any { root -> resolvedPath.startsWith(root.trimEnd('/') + "/") })
            val attributes = manager.attributesOfItemAtPath(resolvedPath, error = null)
                ?: error("Attachment is unavailable")
            require((attributes["NSFileType"] as? String) == "NSFileTypeRegular")
            NSURL.fileURLWithPath(resolvedPath)
        }.getOrNull()
    }.distinctBy { it.absoluteString }
}
