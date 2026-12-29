@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import me.rerere.rikkahub.shared.core.document.StagedImageAttachment
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.Foundation.NSData
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSItemProvider
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSURL
import platform.Foundation.dataWithBytes
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UniformTypeIdentifiers.UTTypeImage
import platform.UIKit.UIApplication
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerSourceTypeCamera
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UINavigationControllerDelegateProtocol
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
    val scope = rememberCoroutineScope()
    var activeDelegate by remember { mutableStateOf<PickerDelegate?>(null) }
    var activePhotoDelegate by remember { mutableStateOf<PhotoPickerDelegate?>(null) }
    var activeCameraDelegate by remember { mutableStateOf<CameraPickerDelegate?>(null) }
    var showPickerOptions by remember { mutableStateOf(false) }
    var showCameraSettingsDialog by remember { mutableStateOf(false) }

    Box(modifier) {
        Button(enabled = enabled, onClick = { showPickerOptions = true }) { Text("添加附件") }
        DropdownMenu(expanded = showPickerOptions, onDismissRequest = { showPickerOptions = false }) {
            DropdownMenuItem(
                text = { Text("拍摄照片") },
                onClick = {
                    showPickerOptions = false
                    scope.launch {
                        if (!UIImagePickerController.isSourceTypeAvailable(UIImagePickerControllerSourceTypeCamera)) {
                            errorCallback("此设备没有可用相机。")
                            return@launch
                        }
                        if (!requestCameraAuthorization()) {
                            showCameraSettingsDialog = true
                            return@launch
                        }
                        val presenter = topPresenter() ?: run {
                            errorCallback("相机暂不可用，请关闭其他弹窗后重试。")
                            return@launch
                        }
                        val picker = UIImagePickerController()
                        picker.sourceType = UIImagePickerControllerSourceTypeCamera
                        picker.allowsEditing = false
                        val delegate = CameraPickerDelegate(
                            onPicked = { image ->
                                val data = UIImageJPEGRepresentation(image, 0.9)
                                val attachment = data?.let(::copyPhotoDataIntoPrivateStorage)
                                if (attachment == null) errorCallback("拍摄照片保存失败，请重试。")
                                else callback(attachment)
                            },
                            onCancelled = { errorCallback("已取消拍摄，未添加照片。") },
                            clear = { activeCameraDelegate = null },
                        )
                        activeCameraDelegate = delegate
                        picker.delegate = delegate
                        presenter.presentViewController(picker, animated = true, completion = null)
                    }
                },
            )
            DropdownMenuItem(
                text = { Text("从照片选择") },
                onClick = {
                    showPickerOptions = false
                    val presenter = topPresenter() ?: run {
                        errorCallback("照片选择器暂不可用，请关闭其他弹窗后重试。")
                        return@DropdownMenuItem
                    }
                    val configuration = PHPickerConfiguration()
                    configuration.filter = PHPickerFilter.imagesFilter
                    configuration.selectionLimit = 0
                    val picker = PHPickerViewController(configuration = configuration)
                    val delegate = PhotoPickerDelegate(
                        onPicked = { providers ->
                            scope.launch {
                                var copiedCount = 0
                                var failedCount = 0
                                providers.forEach { provider ->
                                    try {
                                        val data = provider.loadImageData()
                                        // Do not let cancellation discard the result after bytes
                                        // have been copied; callback immediately transfers ownership.
                                        val attachment = withContext(NonCancellable + Dispatchers.Default) {
                                            copyPhotoDataIntoPrivateStorage(data)
                                        }
                                        if (attachment == null) {
                                            failedCount++
                                        } else {
                                            copiedCount++
                                            callback(attachment)
                                        }
                                        coroutineContext.ensureActive()
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        failedCount++
                                    }
                                }
                                if (failedCount > 0) errorCallback(attachmentPickerFailureMessage(copiedCount, failedCount))
                            }
                        },
                        onCancelled = { errorCallback("未选择照片，已取消添加。") },
                        clear = { activePhotoDelegate = null },
                    )
                    activePhotoDelegate = delegate
                    picker.delegate = delegate
                    presenter.presentViewController(picker, animated = true, completion = null)
                },
            )
            DropdownMenuItem(
                text = { Text("浏览文件") },
                onClick = {
                    showPickerOptions = false
                    val presenter = topPresenter() ?: run {
                        errorCallback("文件选择器暂不可用，请关闭其他弹窗后重试。")
                        return@DropdownMenuItem
                    }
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
            )
        }
        if (showCameraSettingsDialog) {
            AlertDialog(
                onDismissRequest = { showCameraSettingsDialog = false },
                title = { Text("相机权限未开启") },
                text = { Text("请在系统设置中允许 RikkaHub 使用相机，然后返回重试。") },
                confirmButton = {
                    TextButton(onClick = {
                        showCameraSettingsDialog = false
                        NSURL.URLWithString(UIApplicationOpenSettingsURLString)?.let { settingsUrl ->
                            UIApplication.sharedApplication.openURL(settingsUrl)
                        }
                    }) { Text("打开设置") }
                },
                dismissButton = {
                    TextButton(onClick = { showCameraSettingsDialog = false }) { Text("取消") }
                },
            )
        }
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

private class PhotoPickerDelegate(
    private val onPicked: (List<NSItemProvider>) -> Unit,
    private val onCancelled: () -> Unit,
    private val clear: () -> Unit,
) : NSObject(), PHPickerViewControllerDelegateProtocol {
    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, completion = null)
        val providers = didFinishPicking.mapNotNull { (it as? PHPickerResult)?.itemProvider }
        if (providers.isEmpty()) onCancelled() else onPicked(providers)
        clear()
    }
}

private class CameraPickerDelegate(
    private val onPicked: (UIImage) -> Unit,
    private val onCancelled: () -> Unit,
    private val clear: () -> Unit,
) : NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {
    override fun imagePickerController(
        picker: UIImagePickerController,
        didFinishPickingMediaWithInfo: Map<Any?, *>?,
    ) {
        picker.dismissViewControllerAnimated(true, completion = null)
        val image = didFinishPickingMediaWithInfo?.get(UIImagePickerControllerOriginalImage) as? UIImage
        if (image != null) onPicked(image)
        clear()
    }

    override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
        picker.dismissViewControllerAnimated(true, completion = null)
        onCancelled()
        clear()
    }
}

private suspend fun requestCameraAuthorization(): Boolean = when (
    AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)
) {
    AVAuthorizationStatusAuthorized -> true
    AVAuthorizationStatusNotDetermined -> suspendCancellableCoroutine { continuation ->
        AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
            if (continuation.isActive) continuation.resume(granted)
        }
    }
    else -> false
}

private suspend fun NSItemProvider.loadImageData(): NSData = suspendCancellableCoroutine { continuation ->
    loadDataRepresentationForTypeIdentifier(UTTypeImage.identifier) { data, error ->
        if (continuation.isActive) {
            if (data != null) continuation.resumeWith(Result.success(data))
            else continuation.resumeWithException(IllegalStateException(error?.localizedDescription ?: "Photo data unavailable"))
        }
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
        require(!source.hasDirectoryPath)
        val fileName = source.lastPathComponent?.takeIf { it.isNotBlank() } ?: "attachment"
        var mimeType = attachmentFallbackMimeType(fileName).substringBefore(';').trim().lowercase()
        val sourceAttributes = NSFileManager.defaultManager.attributesOfItemAtPath(sourcePath, error = null)
            ?: error("Selected document is unavailable")
        val sourceSize = (sourceAttributes["NSFileSize"] as? NSNumber)?.longLongValue
            ?: error("Selected document size is unavailable")
        require(isValidPickedAttachmentSize(sourceSize, mimeType)) { "Selected attachment is empty or too large" }
        val supportPath = NSSearchPathForDirectoriesInDomains(
            NSApplicationSupportDirectory,
            NSUserDomainMask,
            true,
        ).firstOrNull() as? String ?: error("Application Support directory is unavailable")
        val folder = "$supportPath/RikkaHub/Attachments"
        val manager = NSFileManager.defaultManager
        check(manager.createDirectoryAtPath(folder, withIntermediateDirectories = true, attributes = null, error = null) ||
            manager.fileExistsAtPath(folder)) { "Could not create private attachment directory" }
        val extension = fileName.substringAfterLast('.', "")
            .takeIf { it.isNotBlank() && it.length <= 16 && it.all(Char::isLetterOrDigit) }
        val storedName = NSUUID().UUIDString.lowercase() + extension?.let { ".$it" }.orEmpty()
        val destination = "$folder/$storedName"
        try {
            check(manager.copyItemAtPath(sourcePath, toPath = destination, error = null)) {
                "Could not copy selected document into app storage"
            }
            val destinationAttributes = manager.attributesOfItemAtPath(destination, error = null)
                ?: error("Copied attachment is unavailable")
            val destinationSize = (destinationAttributes["NSFileSize"] as? NSNumber)?.longLongValue
                ?: error("Copied attachment size is unavailable")
            require(isValidPickedAttachmentSize(destinationSize, mimeType)) { "Copied attachment is empty or too large" }
            if (mimeType.startsWith("image/", ignoreCase = true)) {
                val data = NSData.dataWithContentsOfFile(destination) ?: error("Copied image is unavailable")
                val bytes = ByteArray(data.length.toInt())
                if (bytes.isNotEmpty()) bytes.usePinned { data.getBytes(it.addressOf(0), data.length) }
                val detectedMimeType = StagedImageAttachment.sniffMediaType(bytes)
                    ?: error("Selected image has invalid or unsupported content")
                mimeType = detectedMimeType
            }
            PickedAttachment(
                uri = NSURL.fileURLWithPath(destination).absoluteString.orEmpty(),
                fileName = fileName,
                mimeType = mimeType,
            )
        } catch (failure: Exception) {
            if (manager.fileExistsAtPath(destination)) manager.removeItemAtPath(destination, error = null)
            throw failure
        }
    } finally {
        if (startedAccess) source.stopAccessingSecurityScopedResource()
    }
}.getOrNull()

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
private fun copyPhotoDataIntoPrivateStorage(data: NSData): PickedAttachment? = runCatching {
    require(data.length in 1uL..MAX_PICKED_IMAGE_BYTES.toULong())
    val bytes = ByteArray(data.length.toInt())
    if (bytes.isNotEmpty()) bytes.usePinned { data.getBytes(it.addressOf(0), data.length) }
    val mimeType = StagedImageAttachment.sniffMediaType(bytes) ?: error("Unsupported photo format")
    val extension = when (mimeType) {
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/gif" -> "gif"
        "image/webp" -> "webp"
        "image/heic" -> "heic"
        "image/heif" -> "heif"
        "image/avif" -> "avif"
        else -> error("Unsupported photo format")
    }
    val supportPath = NSSearchPathForDirectoriesInDomains(
        NSApplicationSupportDirectory,
        NSUserDomainMask,
        true,
    ).firstOrNull() as? String ?: error("Application Support directory is unavailable")
    val folder = "$supportPath/RikkaHub/Attachments"
    val manager = NSFileManager.defaultManager
    check(manager.createDirectoryAtPath(folder, withIntermediateDirectories = true, attributes = null, error = null) ||
        manager.fileExistsAtPath(folder)) { "Could not create private attachment directory" }
    val fileName = "Photo-${NSUUID().UUIDString.lowercase()}.$extension"
    val destination = "$folder/$fileName"
    try {
        val imageData = bytes.toNSData()
        check(manager.createFileAtPath(destination, contents = imageData, attributes = null)) {
            "Could not copy selected photo into app storage"
        }
        PickedAttachment(
            uri = NSURL.fileURLWithPath(destination).absoluteString.orEmpty(),
            fileName = fileName,
            mimeType = mimeType,
        )
    } catch (failure: Exception) {
        if (manager.fileExistsAtPath(destination)) manager.removeItemAtPath(destination, error = null)
        throw failure
    }
}.getOrNull()

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
private fun ByteArray.toNSData(): NSData = if (isEmpty()) {
    NSData.dataWithBytes(bytes = null, length = 0uL)
} else {
    usePinned { pinned -> NSData.dataWithBytes(bytes = pinned.addressOf(0), length = size.toULong()) }
}
