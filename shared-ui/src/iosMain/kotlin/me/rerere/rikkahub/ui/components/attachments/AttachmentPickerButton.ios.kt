@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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
import me.rerere.rikkahub.shared.core.attachments.attachmentFallbackMimeType
import me.rerere.rikkahub.shared.core.attachments.videoMimeTypeFromIsoBmffHeader
import platform.Foundation.NSData
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSItemProvider
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileHandle
import platform.Foundation.NSFileType
import platform.Foundation.NSFileTypeRegular
import platform.Foundation.NSFileTypeSymbolicLink
import platform.Foundation.NSNumber
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSURL
import platform.Foundation.dataWithBytes
import platform.Foundation.fileHandleForReadingAtPath
import platform.Foundation.readDataOfLength
import platform.Foundation.closeFile
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UniformTypeIdentifiers.UTTypeImage
import platform.UniformTypeIdentifiers.UTTypeMovie
import platform.UIKit.UIApplication
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerSourceType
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
    var pickerAnnouncement by remember { mutableStateOf("尚未添加附件") }

    Box(modifier) {
        Button(
            enabled = enabled,
            onClick = { showPickerOptions = true },
            modifier = Modifier.semantics {
                contentDescription = "添加附件；拍摄照片、从照片图库多选或浏览文件"
            },
        ) { Text("添加附件") }
        DropdownMenu(expanded = showPickerOptions, onDismissRequest = { showPickerOptions = false }) {
            DropdownMenuItem(
                text = { Text("拍摄照片") },
                modifier = Modifier.semantics { contentDescription = "拍摄一张照片并添加为聊天附件" },
                onClick = {
                    showPickerOptions = false
                    scope.launch {
                        val cameraSourceType = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera
                        if (!UIImagePickerController.isSourceTypeAvailable(cameraSourceType)) {
                            pickerAnnouncement = "此设备没有可用相机。"
                            errorCallback(pickerAnnouncement)
                            return@launch
                        }
                        val presenter = topPresenter() ?: run {
                            pickerAnnouncement = "相机暂不可用，请关闭其他弹窗后重试。"
                            errorCallback(pickerAnnouncement)
                            return@launch
                        }
                        val picker = UIImagePickerController()
                        picker.sourceType = cameraSourceType
                        picker.allowsEditing = false
                        val delegate = CameraPickerDelegate(
                            onPicked = { image ->
                                val data = UIImageJPEGRepresentation(image, 0.9)
                                val attachment = data?.let { copyPhotoDataIntoPrivateStorage(it, suggestedName = null) }
                                if (attachment == null) {
                                    pickerAnnouncement = "拍摄照片保存失败，未添加附件。"
                                    errorCallback("拍摄照片保存失败，请重试。")
                                } else {
                                    callback(attachment)
                                    pickerAnnouncement = "本次选择：已添加 1 张照片。"
                                }
                            },
                            onCancelled = {
                                pickerAnnouncement = "已取消拍摄，未添加照片。"
                            },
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
                modifier = Modifier.semantics { contentDescription = "从系统照片图库多选图片或视频附件" },
                onClick = {
                    showPickerOptions = false
                    val presenter = topPresenter() ?: run {
                        pickerAnnouncement = "照片选择器暂不可用，请关闭其他弹窗后重试。"
                        errorCallback(pickerAnnouncement)
                        return@DropdownMenuItem
                    }
                    val configuration = PHPickerConfiguration()
                    configuration.filter = PHPickerFilter.anyFilterMatchingSubfilters(
                        listOf(PHPickerFilter.imagesFilter, PHPickerFilter.videosFilter),
                    )
                    configuration.selectionLimit = 0
                    val picker = PHPickerViewController(configuration = configuration)
                    val delegate = PhotoPickerDelegate(
                        onPicked = { providers ->
                            scope.launch {
                                var copiedCount = 0
                                var failedCount = 0
                                val videoCount = providers.count(PhotoPickerSelection::video)
                                val photoCount = providers.size - videoCount
                                pickerAnnouncement = "本次选择了 $photoCount 张照片和 $videoCount 个视频，正在添加。"
                                providers.forEach { selection ->
                                    try {
                                        val attachment = if (selection.video) {
                                            selection.provider.loadVideoAttachment(selection.suggestedName)
                                        } else {
                                            val data = selection.provider.loadImageData()
                                            // Keep a selected item once its bytes are in our app-owned store.
                                            withContext(NonCancellable + Dispatchers.Default) {
                                                copyPhotoDataIntoPrivateStorage(data, selection.suggestedName)
                                            }
                                        }
                                        if (attachment == null) {
                                            failedCount++
                                        } else {
                                            copiedCount++
                                            callback(attachment)
                                        }
                                        pickerAnnouncement = "本次媒体选择：已添加 $copiedCount / ${providers.size} 个。"
                                        coroutineContext.ensureActive()
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        failedCount++
                                    }
                                }
                                pickerAnnouncement = if (failedCount > 0) {
                                    "本次媒体选择：已添加 $copiedCount 个，$failedCount 个失败。"
                                } else {
                                    "本次媒体选择：已添加 $copiedCount 个。"
                                }
                                if (failedCount > 0) errorCallback(attachmentPickerFailureMessage(copiedCount, failedCount))
                            }
                        },
                        onCancelled = {
                            pickerAnnouncement = "未选择照片，已取消添加。"
                        },
                        clear = { activePhotoDelegate = null },
                    )
                    activePhotoDelegate = delegate
                    picker.delegate = delegate
                    presenter.presentViewController(picker, animated = true, completion = null)
                },
            )
            DropdownMenuItem(
                text = { Text("浏览文件") },
                modifier = Modifier.semantics { contentDescription = "浏览文件并选择一个或多个附件" },
                onClick = {
                    showPickerOptions = false
                    val presenter = topPresenter() ?: run {
                        pickerAnnouncement = "文件选择器暂不可用，请关闭其他弹窗后重试。"
                        errorCallback(pickerAnnouncement)
                        return@DropdownMenuItem
                    }
                    val picker = UIDocumentPickerViewController(
                        forOpeningContentTypes = listOf(UTTypeItem),
                        asCopy = true,
                    )
                    picker.allowsMultipleSelection = true
                    val delegate = PickerDelegate(
                        onPicked = { urls ->
                            scope.launch {
                                var copiedCount = 0
                                var failedCount = 0
                                pickerAnnouncement = "本次选择了 ${urls.size} 个文件，正在添加。"
                                urls.forEach { url ->
                                    val copied = try {
                                        withContext(NonCancellable + Dispatchers.Default) { copyIntoPrivateStorage(url) }
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        null
                                    }
                                    if (copied == null) {
                                        failedCount++
                                    } else {
                                        copiedCount++
                                        callback(copied)
                                    }
                                    pickerAnnouncement = "本次文件选择：已添加 $copiedCount / ${urls.size} 个。"
                                }
                                pickerAnnouncement = if (failedCount > 0) {
                                    "本次文件选择：已添加 $copiedCount 个，$failedCount 个失败。"
                                } else {
                                    "本次文件选择：已添加 $copiedCount 个附件。"
                                }
                                if (failedCount > 0) errorCallback(attachmentPickerFailureMessage(copiedCount, failedCount))
                            }
                        },
                        onCancelled = {
                            pickerAnnouncement = "未选择文件，已取消添加。"
                        },
                        clear = { activeDelegate = null },
                    )
                    activeDelegate = delegate
                    picker.delegate = delegate
                    presenter.presentViewController(picker, animated = true, completion = null)
                },
            )
        }
        Spacer(
            Modifier.size(1.dp).semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = pickerAnnouncement
            },
        )
    }
}

/** Retained by Compose state while the picker is presented; the source URL is never persisted. */
private class PickerDelegate(
    private val onPicked: (List<NSURL>) -> Unit,
    private val onCancelled: () -> Unit,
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
        onCancelled()
        clear()
    }
}

private class PhotoPickerDelegate(
    private val onPicked: (List<PhotoPickerSelection>) -> Unit,
    private val onCancelled: () -> Unit,
    private val clear: () -> Unit,
) : NSObject(), PHPickerViewControllerDelegateProtocol {
    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, completion = null)
        val selections = didFinishPicking.mapNotNull { result ->
            val provider = (result as? PHPickerResult)?.itemProvider ?: return@mapNotNull null
            PhotoPickerSelection(
                provider = provider,
                suggestedName = provider.suggestedName,
                video = provider.isVideoPickerResult(),
            )
        }
        if (selections.isEmpty()) onCancelled() else onPicked(selections)
        clear()
    }
}

private data class PhotoPickerSelection(val provider: NSItemProvider, val suggestedName: String?, val video: Boolean)

private fun NSItemProvider.isVideoPickerResult(): Boolean {
    if (!hasItemConformingToTypeIdentifier(UTTypeMovie.identifier)) return false
    val extension = suggestedName.orEmpty().substringAfterLast('.', "").lowercase()
    if (extension in setOf("mp4", "mov", "m4v")) return true
    return !hasItemConformingToTypeIdentifier(UTTypeImage.identifier)
}

private class CameraPickerDelegate(
    private val onPicked: (UIImage) -> Unit,
    private val onCancelled: () -> Unit,
    private val clear: () -> Unit,
) : NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {
    override fun imagePickerController(
        picker: UIImagePickerController,
        didFinishPickingMediaWithInfo: Map<Any?, *>,
    ) {
        picker.dismissViewControllerAnimated(true, completion = null)
        val image = didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage
        image?.let(onPicked)
        clear()
    }

    override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
        picker.dismissViewControllerAnimated(true, completion = null)
        onCancelled()
        clear()
    }
}

private suspend fun NSItemProvider.loadImageData(): NSData = suspendCancellableCoroutine { continuation ->
    loadDataRepresentationForTypeIdentifier(UTTypeImage.identifier) { data, error ->
        if (continuation.isActive) {
            if (data != null) continuation.resumeWith(Result.success(data))
            else continuation.resumeWithException(IllegalStateException(error?.localizedDescription ?: "Photo data unavailable"))
        }
    }
}

/** Copies the provider's ephemeral video file before its completion handler returns. */
private suspend fun NSItemProvider.loadVideoAttachment(suggestedName: String?): PickedAttachment =
    suspendCancellableCoroutine { continuation ->
        val progress = loadFileRepresentationForTypeIdentifier(UTTypeMovie.identifier) { temporaryUrl, error ->
            if (continuation.isActive) {
                val attachment = temporaryUrl?.let { copyVideoIntoPrivateStorage(it, suggestedName) }
                if (attachment == null) {
                    continuation.resumeWithException(
                        IllegalStateException(error?.localizedDescription ?: "Selected video is unavailable or unsupported"),
                    )
                } else if (!continuation.isActive) {
                    deletePrivatePickedAttachment(attachment)
                } else {
                    continuation.resume(attachment) { _, cancelledAttachment, _ ->
                        deletePrivatePickedAttachment(cancelledAttachment)
                    }
                }
            }
        }
        continuation.invokeOnCancellation { progress?.cancel() }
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
        val sourceType = sourceAttributes[NSFileType] as? String
        require(sourceType != NSFileTypeSymbolicLink) { "Symbolic links cannot be imported as attachments" }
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
                val bytes = readAttachmentFileBytes(destination) ?: error("Copied image is unavailable")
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

/** The temporary URL supplied by NSItemProvider is valid only during its callback. */
private fun copyVideoIntoPrivateStorage(source: NSURL, suggestedName: String?): PickedAttachment? = runCatching {
    val sourcePath = source.path ?: error("Selected video has no filesystem path")
    require(!source.hasDirectoryPath)
    val sourceAttributes = NSFileManager.defaultManager.attributesOfItemAtPath(sourcePath, error = null)
        ?: error("Selected video is unavailable")
    require((sourceAttributes[NSFileType] as? String) != NSFileTypeSymbolicLink) {
        "Symbolic links cannot be imported as videos"
    }
    require((sourceAttributes[NSFileType] as? String) == "NSFileTypeRegular") {
        "Selected video is not a regular file"
    }
    val sourceSize = (sourceAttributes["NSFileSize"] as? NSNumber)?.longLongValue
        ?: error("Selected video size is unavailable")
    val sourceName = suggestedName?.takeIf(String::isNotBlank) ?: source.lastPathComponent.orEmpty()
    val mimeType = detectVideoMimeType(sourcePath)
        ?: error("Selected video content is invalid or unsupported")
    require(isValidPickedAttachmentSize(sourceSize, mimeType)) { "Selected video is empty or too large" }
    val extension = if (mimeType == "video/mp4") "mp4" else "mov"
    val supportPath = NSSearchPathForDirectoriesInDomains(
        NSApplicationSupportDirectory,
        NSUserDomainMask,
        true,
    ).firstOrNull() as? String ?: error("Application Support directory is unavailable")
    val folder = "$supportPath/RikkaHub/Attachments"
    val manager = NSFileManager.defaultManager
    check(manager.createDirectoryAtPath(folder, withIntermediateDirectories = true, attributes = null, error = null) ||
        manager.fileExistsAtPath(folder)) { "Could not create private attachment directory" }
    val destination = "$folder/Video-${NSUUID().UUIDString.lowercase()}.$extension"
    try {
        check(manager.copyItemAtPath(sourcePath, toPath = destination, error = null)) {
            "Could not copy selected video into app storage"
        }
        val destinationAttributes = manager.attributesOfItemAtPath(destination, error = null)
            ?: error("Copied video is unavailable")
        require((destinationAttributes[NSFileType] as? String) == "NSFileTypeRegular") {
            "Copied video is not a regular file"
        }
        val destinationSize = (destinationAttributes["NSFileSize"] as? NSNumber)?.longLongValue
            ?: error("Copied video size is unavailable")
        require(isValidPickedAttachmentSize(destinationSize, mimeType)) { "Copied video is empty or too large" }
        PickedAttachment(
            uri = NSURL.fileURLWithPath(destination).absoluteString.orEmpty(),
            fileName = safePhotoAttachmentFileName(sourceName, extension),
            mimeType = mimeType,
        )
    } catch (failure: Exception) {
        if (manager.fileExistsAtPath(destination)) manager.removeItemAtPath(destination, error = null)
        throw failure
    }
}.getOrNull()

private fun detectVideoMimeType(path: String): String? {
    val handle = NSFileHandle.fileHandleForReadingAtPath(path) ?: return null
    val data = try {
        handle.readDataOfLength(32uL)
    } finally {
        handle.closeFile()
    }
    val prefix = readAttachmentDataBytes(data) ?: return null
    return videoMimeTypeFromIsoBmffHeader(prefix)
}

/** Delete only a file URI created inside this app's private attachment directory. */
private fun deletePrivatePickedAttachment(attachment: PickedAttachment) {
    val path = NSURL.URLWithString(attachment.uri)?.path ?: return
    val supportPath = NSSearchPathForDirectoriesInDomains(
        NSApplicationSupportDirectory,
        NSUserDomainMask,
        true,
    ).firstOrNull() as? String ?: return
    val folder = "$supportPath/RikkaHub/Attachments/"
    if (!path.startsWith(folder)) return
    val manager = NSFileManager.defaultManager
    val attributes = manager.attributesOfItemAtPath(path, error = null) ?: return
    if ((attributes[NSFileType] as? String) == NSFileTypeRegular) {
        manager.removeItemAtPath(path, error = null)
    }
}

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
private fun copyPhotoDataIntoPrivateStorage(data: NSData, suggestedName: String?): PickedAttachment? = runCatching {
    require(data.length in 1uL..MAX_PICKED_IMAGE_BYTES.toULong())
    val bytes = readAttachmentDataBytes(data) ?: error("Selected photo is empty")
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
    val fileName = safePhotoAttachmentFileName(suggestedName, extension)
    val storedName = "Photo-${NSUUID().UUIDString.lowercase()}.$extension"
    val destination = "$folder/$storedName"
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
