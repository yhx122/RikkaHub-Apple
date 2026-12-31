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
import platform.AVFoundation.AVPlayer
import platform.AVKit.AVPlayerViewController
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIModalPresentationFullScreen
import platform.UIKit.UIViewController

@Composable
actual fun MediaAttachmentAction(uri: String, mimeType: String?, isVideo: Boolean, modifier: Modifier) {
    var failed by remember(uri) { mutableStateOf(false) }
    val label = if (isVideo) "视频" else "音频"
    if (!isSupportedLocalMediaUri(uri)) {
        Text("${label}附件仅支持播放本地文件", modifier = modifier)
        return
    }
    TextButton(onClick = {
        failed = runCatching {
            val url = NSURL.URLWithString(uri) ?: error("Invalid media URI")
            require(url.isFileURL())
            val canonicalUrl = url.URLByResolvingSymlinksInPath() ?: error("Invalid media path")
            val path = canonicalUrl.path ?: error("Invalid media path")
            val support = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true)
                .firstOrNull() as? String ?: error("Application Support unavailable")
            val roots = listOf("$support/RikkaHub/Attachments", "$support/RikkaHub/CapsuleAttachments/files")
                .map {
                    val rootUrl = NSURL.fileURLWithPath(it).URLByResolvingSymlinksInPath() ?: error("Invalid media root")
                    rootUrl.path ?: error("Invalid media root")
                }
            require(roots.any { path.startsWith(it.trimEnd('/') + "/") })
            val attributes = NSFileManager.defaultManager.attributesOfItemAtPath(path, error = null)
                ?: error("Media attachment is unavailable")
            require((attributes["NSFileType"] as? String) == "NSFileTypeRegular") {
                "Media attachment is not a regular file"
            }
            val extension = path.substringAfterLast('.', "")
            require(localMediaPlaybackRoute(mimeType, extension, isVideo) == MediaPlaybackRoute.AVKitPlayer)
            val presenter = topPresenter() ?: error("No view controller available")
            val player = AVPlayer(uRL = NSURL.fileURLWithPath(path))
            val controller = AVPlayerViewController()
            controller.modalPresentationStyle = UIModalPresentationFullScreen
            controller.player = player
            presenter.presentViewController(controller, animated = true, completion = null)
        }.isFailure
    }, modifier = modifier.semantics { contentDescription = "播放${label}附件" }) { Text("播放${label}") }
    if (failed) AlertDialog(
        onDismissRequest = { failed = false },
        title = { Text("无法播放${label}附件") },
        text = { Text("附件不是可播放的普通文件、格式不匹配，或播放器无法启动。") },
        confirmButton = { TextButton(onClick = { failed = false }) { Text("关闭") } },
    )
}

private fun topPresenter(): UIViewController? {
    var controller = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return null
    while (controller.presentedViewController != null) controller = controller.presentedViewController!!
    return controller
}
