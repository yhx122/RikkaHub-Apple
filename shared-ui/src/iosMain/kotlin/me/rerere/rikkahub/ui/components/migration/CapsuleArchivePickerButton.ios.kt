@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.migration

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CancellationException
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import me.rerere.rikkahub.shared.core.migration.AppleConversationCapsuleFileStore
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleFileStore
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UniformTypeIdentifiers.UTTypeZipArchive
import platform.Foundation.dataWithContentsOfFile
import platform.darwin.NSObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun CapsuleArchivePickerButton(
    onArchivesPicked: (List<PickedCapsuleArchive>) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
) {
    val pickedCallback by rememberUpdatedState(onArchivesPicked)
    val errorCallback by rememberUpdatedState(onError)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var activeDelegate by remember { mutableStateOf<CapsulePickerDelegate?>(null) }
    Button(
        enabled = enabled,
        onClick = {
            val presenter = topPresenter() ?: run {
                errorCallback("无法打开系统文件选择器")
                return@Button
            }
            val picker = UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeZipArchive), asCopy = true)
            picker.allowsMultipleSelection = true
            val delegate = CapsulePickerDelegate(
                onPicked = { urls ->
                    scope.launch {
                        try {
                            pickedCallback(withContext(Dispatchers.Default) { readArchives(urls) })
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: CapsuleArchivePickerException) {
                            errorCallback(failure.message ?: "无法安全读取所选 ZIP 归档")
                        } catch (_: Exception) {
                            errorCallback("无法安全读取所选 ZIP 归档")
                        }
                    }
                },
                clear = { activeDelegate = null },
            )
            activeDelegate = delegate
            picker.delegate = delegate
            presenter.presentViewController(picker, animated = true, completion = null)
        },
        modifier = modifier,
    ) {
        Text("选择会话 ZIP")
    }
}

@Composable
actual fun rememberPlatformConversationCapsuleFileStore(): ConversationCapsuleFileStore =
    remember { AppleConversationCapsuleFileStore }

private class CapsulePickerDelegate(
    private val onPicked: (List<NSURL>) -> Unit,
    private val clear: () -> Unit,
) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        onPicked(didPickDocumentsAtURLs.mapNotNull { it as? NSURL })
        clear()
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        clear()
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun readArchives(urls: List<NSURL>): List<PickedCapsuleArchive> {
    val selectedSizes = mutableListOf<Long>()
    return urls.map { url ->
        val path = url.path ?: error("archive path unavailable")
        val accessing = url.startAccessingSecurityScopedResource()
        try {
            val attributes = NSFileManager.defaultManager.attributesOfItemAtPath(path, error = null)
                ?: error("archive unavailable")
            val size = (attributes["NSFileSize"] as? NSNumber)?.longLongValue ?: error("archive size unavailable")
            selectedSizes += size
            capsuleArchivePickerFailure(selectedSizes)?.let { throw CapsuleArchivePickerException(it) }
            val data = NSData.dataWithContentsOfFile(path) ?: error("archive unavailable")
            require(data.length.toLong() == size && data.length <= MAX_CAPSULE_ARCHIVE_BYTES.toULong())
            val bytes = ByteArray(data.length.toInt())
            if (bytes.isNotEmpty()) bytes.usePinned { data.getBytes(it.addressOf(0), data.length) }
            PickedCapsuleArchive(url.lastPathComponent?.take(160) ?: "conversation-capsule.zip", bytes)
        } finally {
            if (accessing) url.stopAccessingSecurityScopedResource()
        }
    }
}

private fun topPresenter(): UIViewController? {
    var controller = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return null
    while (controller.presentedViewController != null) controller = controller.presentedViewController!!
    return controller
}
