@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIViewController
import platform.CoreGraphics.CGRectMake

@Composable
actual fun DocumentAttachmentAction(uri: String, fileName: String, modifier: Modifier) {
    var failure by remember(uri) { mutableStateOf<DocumentAttachmentActionFailure?>(null) }
    TextButton(onClick = {
        var validatedAttachment = false
        failure = try {
            require(isLocalAttachmentFileUri(uri))
            val url = NSURL.URLWithString(uri) ?: error("Invalid attachment URI")
            require(url.isFileURL())
            val path = url.URLByResolvingSymlinksInPath().path ?: error("Invalid attachment path")
            val support = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true)
                .firstOrNull() as? String ?: error("Application Support unavailable")
            val roots = listOf("$support/RikkaHub/Attachments", "$support/RikkaHub/CapsuleAttachments/files")
            require(roots.any { path.startsWith("$it/") } && NSFileManager.defaultManager.fileExistsAtPath(path))
            validatedAttachment = true
            val presenter = topPresenter() ?: error("No view controller available")
            val activity = UIActivityViewController(activityItems = listOf(url), applicationActivities = null)
            activity.popoverPresentationController()?.let { popover ->
                popover.sourceView = presenter.view
                popover.sourceRect = CGRectMake(0.0, 0.0, 1.0, 1.0)
            }
            presenter.presentViewController(activity, animated = true, completion = null)
            null
        } catch (_: Exception) {
            if (validatedAttachment) DocumentAttachmentActionFailure.ShareInterfaceUnavailable
            else DocumentAttachmentActionFailure.FileUnavailable
        }
    }, modifier = modifier) { Text("分享：$fileName") }
    failure?.let { reason ->
        androidx.compose.material3.AlertDialog(onDismissRequest = { failure = null },
            title = { Text("无法分享附件") }, text = { Text(documentAttachmentActionFailureMessage(reason)) },
            confirmButton = { TextButton(onClick = { failure = null }) { Text("关闭") } })
    }
}

private fun topPresenter(): UIViewController? {
    var controller = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return null
    while (controller.presentedViewController != null) controller = controller.presentedViewController!!
    return controller
}
