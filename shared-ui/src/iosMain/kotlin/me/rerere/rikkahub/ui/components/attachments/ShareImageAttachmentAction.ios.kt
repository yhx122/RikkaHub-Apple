@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import me.rerere.rikkahub.shared.core.document.StagedImageAttachment
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController

@Composable
actual fun ShareImageAttachmentAction(uri: String, modifier: Modifier) {
    if (!isLocalAttachmentFileUri(uri)) return
    var failed by remember(uri) { mutableStateOf(false) }
    TextButton(
        onClick = {
            failed = runCatching {
                val url = NSURL.URLWithString(uri) ?: error("Invalid image URI")
                require(url.isFileURL())
                val canonicalUrl = url.URLByResolvingSymlinksInPath() ?: error("Invalid image path")
                val path = canonicalUrl.path ?: error("Invalid image path")
                val support = NSSearchPathForDirectoriesInDomains(
                    NSApplicationSupportDirectory,
                    NSUserDomainMask,
                    true,
                ).firstOrNull() as? String ?: error("Application Support unavailable")
                val roots = listOf("$support/RikkaHub/Attachments", "$support/RikkaHub/CapsuleAttachments/files")
                    .map { root ->
                        val rootUrl = NSURL.fileURLWithPath(root).URLByResolvingSymlinksInPath()
                            ?: error("Invalid image root")
                        rootUrl.path ?: error("Invalid image root")
                    }
                require(roots.any { isStrictDescendantPath(path, it) })
                val attributes = NSFileManager.defaultManager.attributesOfItemAtPath(path, error = null)
                    ?: error("Image attachment is unavailable")
                require((attributes["NSFileType"] as? String) == "NSFileTypeRegular")
                val size = (attributes["NSFileSize"] as? NSNumber)?.longLongValue
                    ?: error("Image size is unavailable")
                require(isValidPickedImageSize(size))
                val bytes = readAttachmentFileBytes(path) ?: error("Image attachment is unavailable")
                require(bytes.size.toLong() == size && isValidPickedImageSize(bytes.size.toLong()))
                require(StagedImageAttachment.sniffMediaType(bytes) != null) { "Attachment is not a supported image" }

                val presenter = topImageSharePresenter() ?: error("No view controller available")
                val activity = UIActivityViewController(
                    activityItems = listOf(NSURL.fileURLWithPath(path)),
                    applicationActivities = null,
                )
                activity.popoverPresentationController?.apply {
                    sourceView = presenter.view
                    sourceRect = CGRectMake(0.0, 0.0, 1.0, 1.0)
                }
                presenter.presentViewController(activity, animated = true, completion = null)
            }.isFailure
        },
        modifier = modifier.semantics { contentDescription = "分享或保存图片附件" },
    ) {
        Text("分享图片")
    }
    if (failed) {
        AlertDialog(
            onDismissRequest = { failed = false },
            title = { Text("无法分享图片") },
            text = { Text("附件文件不可用或系统分享面板暂不可用，请重新添加图片后重试。") },
            confirmButton = { TextButton(onClick = { failed = false }) { Text("关闭") } },
        )
    }
}

private fun topImageSharePresenter(): UIViewController? {
    var controller = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return null
    while (controller.presentedViewController != null) controller = controller.presentedViewController!!
    return controller
}
