package me.rerere.rikkahub.ui.components.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIApplication
import platform.UIKit.UIActivityViewController

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun rememberPlatformMessageShareLauncher(): MessageShareLauncher = remember {
    MessageShareLauncher { text ->
        val shareText = shareableMessageText(text) ?: return@MessageShareLauncher false
        var presenter = UIApplication.sharedApplication.keyWindow?.rootViewController
            ?: return@MessageShareLauncher false
        while (presenter.presentedViewController != null) {
            presenter = presenter.presentedViewController!!
        }
        val activity = UIActivityViewController(listOf(shareText), null)
        activity.popoverPresentationController?.let { popover ->
            popover.sourceView = presenter.view
            val bounds = presenter.view.bounds
            popover.sourceRect = CGRectMake(
                bounds.origin.x + bounds.size.width / 2.0,
                bounds.origin.y + bounds.size.height / 2.0,
                1.0,
                1.0,
            )
        }
        presenter.presentViewController(activity, animated = true, completion = null)
        true
    }
}
