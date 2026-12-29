@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.skills

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.Foundation.NSData
import platform.Foundation.NSNumber
import platform.Foundation.NSFileManager
import platform.Foundation.dataWithContentsOfFile
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UniformTypeIdentifiers.UTTypePlainText
import platform.darwin.NSObject

private const val MAX_SKILL_FILE_BYTES = 1024 * 1024L

@Composable
actual fun SkillMarkdownPickerButton(
    onSkillFilePicked: (String) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
) {
    val pickedCallback by rememberUpdatedState(onSkillFilePicked)
    val errorCallback by rememberUpdatedState(onError)
    val scope = rememberCoroutineScope()
    var activeDelegate by remember { mutableStateOf<SkillPickerDelegate?>(null) }
    Button(
        onClick = {
            val presenter = topSkillPickerPresenter() ?: run {
                errorCallback("无法打开系统文件选择器")
                return@Button
            }
            val picker = UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypePlainText), asCopy = true)
            val delegate = SkillPickerDelegate(
                onPicked = { url ->
                    scope.launch {
                        try {
                            val content = withContext(Dispatchers.Default) { readSkillDocument(url) }
                            pickedCallback(content)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            errorCallback("无法安全读取 SKILL.md；请确认文件名并重试。")
                        }
                    }
                },
                clear = { activeDelegate = null },
            )
            activeDelegate = delegate
            picker.delegate = delegate
            presenter.presentViewController(picker, animated = true, completion = null)
        },
        enabled = enabled,
        modifier = modifier,
    ) { Text("导入 SKILL.md") }
}

private class SkillPickerDelegate(
    private val onPicked: (platform.Foundation.NSURL) -> Unit,
    private val clear: () -> Unit,
) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        (didPickDocumentsAtURLs.firstOrNull() as? platform.Foundation.NSURL)?.let(onPicked)
        clear()
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        clear()
    }
}

private fun readSkillDocument(url: platform.Foundation.NSURL): String {
    require(url.lastPathComponent?.equals("SKILL.md", ignoreCase = true) == true)
    val path = url.path ?: error("file path unavailable")
    val accessing = url.startAccessingSecurityScopedResource()
    try {
        val attrs = NSFileManager.defaultManager.attributesOfItemAtPath(path, error = null)
            ?: error("file unavailable")
        val size = (attrs["NSFileSize"] as? NSNumber)?.longLongValue ?: error("file size unavailable")
        require(size in 0..MAX_SKILL_FILE_BYTES)
        val data = NSData.dataWithContentsOfFile(path) ?: error("file unavailable")
        require(data.length.toLong() == size)
        val bytes = ByteArray(data.length.toInt())
        if (bytes.isNotEmpty()) bytes.usePinned { data.getBytes(it.addressOf(0), data.length) }
        return bytes.decodeToString(throwOnInvalidSequence = true)
    } finally {
        if (accessing) url.stopAccessingSecurityScopedResource()
    }
}

private fun topSkillPickerPresenter(): UIViewController? {
    var controller = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return null
    while (controller.presentedViewController != null) controller = controller.presentedViewController!!
    return controller
}
