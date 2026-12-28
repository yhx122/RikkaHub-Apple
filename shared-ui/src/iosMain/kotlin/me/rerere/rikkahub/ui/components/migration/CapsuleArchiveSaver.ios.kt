@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.migration

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSUUID
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.dataWithBytes
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.darwin.NSObject

@Composable
actual fun rememberPlatformCapsuleArchiveSaver(): PlatformCapsuleArchiveSaver {
    var activeDelegate by remember { mutableStateOf<CapsuleArchiveSaveDelegate?>(null) }
    var activePicker by remember { mutableStateOf<UIDocumentPickerViewController?>(null) }
    val manager = NSFileManager.defaultManager
    return remember(manager) {
        PlatformCapsuleArchiveSaver { suggestedFileName, archiveBytes ->
            val issue = capsuleExportArchiveIssue(archiveBytes.size.toLong())
            require(issue == null) { issue ?: "Archive is invalid" }
            val safeName = capsuleArchiveSuggestedFileName(suggestedFileName)
            // Once creation succeeds the caller must receive the path so picker completion or
            // cancellation can remove it. A cancellable dispatcher handoff could orphan it.
            val tempPath = withContext(NonCancellable + Dispatchers.Default) {
                val directory = NSTemporaryDirectory().trimEnd('/')
                val path = "$directory/${NSUUID().UUIDString.lowercase()}-$safeName"
                val data = archiveBytes.toNSData()
                check(manager.createFileAtPath(path, contents = data, attributes = null)) {
                    "Could not prepare capsule ZIP for export"
                }
                path
            }

            suspendCancellableCoroutine { continuation ->
                val presenter = topPresenter()
                if (presenter == null) {
                    removeTemporaryFile(manager, tempPath)
                    continuation.resumeWith(Result.failure(IllegalStateException("System save picker is unavailable")))
                    return@suspendCancellableCoroutine
                }
                val sourceUrl = NSURL.fileURLWithPath(tempPath)
                val picker = UIDocumentPickerViewController(forExportingURLs = listOf(sourceUrl), asCopy = true)
                val delegate = CapsuleArchiveSaveDelegate(
                    onFinished = { result ->
                        removeTemporaryFile(manager, tempPath)
                        if (continuation.isActive) continuation.resumeWith(result)
                        activePicker = null
                        activeDelegate = null
                    },
                )
                activeDelegate = delegate
                activePicker = picker
                picker.delegate = delegate
                continuation.invokeOnCancellation {
                    activePicker?.dismissViewControllerAnimated(false, completion = null)
                    removeTemporaryFile(manager, tempPath)
                    activePicker = null
                    activeDelegate = null
                }
                try {
                    presenter.presentViewController(picker, animated = true, completion = null)
                } catch (failure: Exception) {
                    removeTemporaryFile(manager, tempPath)
                    activePicker = null
                    activeDelegate = null
                    if (continuation.isActive) continuation.resumeWith(Result.failure(failure))
                }
            }
        }
    }
}

private class CapsuleArchiveSaveDelegate(
    private val onFinished: (Result<Unit>) -> Unit,
) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        val result = if (didPickDocumentsAtURLs.isEmpty()) {
            Result.failure(CapsuleArchiveSaveCancelledException())
        } else {
            Result.success(Unit)
        }
        onFinished(result)
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        onFinished(Result.failure(CapsuleArchiveSaveCancelledException()))
    }
}

private fun topPresenter(): UIViewController? {
    var controller = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return null
    while (controller.presentedViewController != null) controller = controller.presentedViewController!!
    return controller
}

@OptIn(ExperimentalForeignApi::class)
private fun ByteArray.toNSData(): NSData = if (isEmpty()) {
    NSData.dataWithBytes(bytes = null, length = 0uL)
} else {
    usePinned { pinned -> NSData.dataWithBytes(bytes = pinned.addressOf(0), length = size.toULong()) }
}

private fun removeTemporaryFile(manager: NSFileManager, path: String) {
    if (manager.fileExistsAtPath(path)) manager.removeItemAtPath(path, error = null)
}
