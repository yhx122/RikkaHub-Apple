@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.darwin.NSObject

@Composable
actual fun AttachmentPickerButton(
    onAttachmentPicked: (PickedAttachment) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
) {
    val callback by rememberUpdatedState(onAttachmentPicked)
    val errorCallback by rememberUpdatedState(onError)
    var activeDelegate by remember { mutableStateOf<PickerDelegate?>(null) }
    Button(
        enabled = enabled,
        onClick = {
            val presenter = topPresenter() ?: return@Button
            val picker = UIDocumentPickerViewController(
                forOpeningContentTypes = listOf(UTTypeItem),
                asCopy = true,
            )
            picker.allowsMultipleSelection = true
            val delegate = PickerDelegate(
                onPicked = { urls ->
                    var copiedCount = 0
                    var failedCount = 0
                    urls.forEach { url ->
                        val copied = copyIntoPrivateStorage(url)
                        if (copied == null) {
                            failedCount++
                        } else {
                            copiedCount++
                            callback(copied)
                        }
                    }
                    if (failedCount > 0) errorCallback(attachmentPickerFailureMessage(copiedCount, failedCount))
                },
                clear = { activeDelegate = null },
            )
            activeDelegate = delegate
            picker.delegate = delegate
            presenter.presentViewController(picker, animated = true, completion = null)
        },
        modifier = modifier,
    ) {
        Text("添加文件")
    }
}

/** Retained by Compose state while the picker is presented; the source URL is never persisted. */
private class PickerDelegate(
    private val onPicked: (List<NSURL>) -> Unit,
    private val clear: () -> Unit,
) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(
        controller: UIDocumentPickerViewController,
        didPickDocumentsAtURLs: List<*>,
    ) {
        onPicked(didPickDocumentsAtURLs.mapNotNull { it as? NSURL })
        clear()
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        clear()
    }
}

private fun topPresenter(): UIViewController? {
    var controller = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return null
    while (controller.presentedViewController != null) controller = controller.presentedViewController!!
    return controller
}

/** Copies user-selected security-scoped bytes into Application Support before returning a URI. */
private fun copyIntoPrivateStorage(source: NSURL): PickedAttachment? = runCatching {
    val sourcePath = source.path ?: error("Selected document has no filesystem path")
    val startedAccess = source.startAccessingSecurityScopedResource()
    try {
        val supportPath = NSSearchPathForDirectoriesInDomains(
            NSApplicationSupportDirectory,
            NSUserDomainMask,
            true,
        ).firstOrNull() as? String ?: error("Application Support directory is unavailable")
        val folder = "$supportPath/RikkaHub/Attachments"
        val manager = NSFileManager.defaultManager
        check(manager.createDirectoryAtPath(folder, withIntermediateDirectories = true, attributes = null, error = null) ||
            manager.fileExistsAtPath(folder)) { "Could not create private attachment directory" }
        val fileName = source.lastPathComponent?.takeIf { it.isNotBlank() } ?: "attachment"
        val extension = fileName.substringAfterLast('.', "")
            .takeIf { it.isNotBlank() && it.length <= 16 && it.all(Char::isLetterOrDigit) }
        val storedName = NSUUID().UUIDString.lowercase() + extension?.let { ".$it" }.orEmpty()
        val destination = "$folder/$storedName"
        try {
            check(manager.copyItemAtPath(sourcePath, toPath = destination, error = null)) {
                "Could not copy selected document into app storage"
            }
            PickedAttachment(
                uri = NSURL.fileURLWithPath(destination).absoluteString.orEmpty(),
                fileName = fileName,
                mimeType = mimeTypeForExtension(extension),
            )
        } catch (failure: Exception) {
            if (manager.fileExistsAtPath(destination)) manager.removeItemAtPath(destination, error = null)
            throw failure
        }
    } finally {
        if (startedAccess) source.stopAccessingSecurityScopedResource()
    }
}.getOrNull()

private fun mimeTypeForExtension(extension: String?): String = when (extension?.lowercase()) {
    "pdf" -> "application/pdf"
    "txt", "md", "csv" -> "text/plain"
    "json" -> "application/json"
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "gif" -> "image/gif"
    "webp" -> "image/webp"
    "heic" -> "image/heic"
    "heif" -> "image/heif"
    "avif" -> "image/avif"
    "mp3" -> "audio/mpeg"
    "wav" -> "audio/wav"
    "mp4" -> "video/mp4"
    "mov" -> "video/quicktime"
    "doc" -> "application/msword"
    "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    else -> "application/octet-stream"
}

private fun attachmentPickerFailureMessage(copiedCount: Int, failedCount: Int): String =
    if (copiedCount == 0) {
        "所选附件未能读取或复制到应用存储。请检查文件访问权限和设备空间后重试。"
    } else {
        "$failedCount 个附件未能读取或复制；已添加的附件已保留。请检查设备空间或重新选择失败文件。"
    }
