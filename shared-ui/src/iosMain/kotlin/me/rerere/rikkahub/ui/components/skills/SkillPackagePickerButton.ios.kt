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
import kotlinx.cinterop.readBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.shared.core.skills.SkillPackage
import me.rerere.rikkahub.shared.core.skills.SkillPackageValidator
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSFileType
import platform.Foundation.NSFileTypeDirectory
import platform.Foundation.NSFileTypeRegular
import platform.Foundation.NSNumber
import platform.Foundation.dataWithContentsOfFile
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UniformTypeIdentifiers.UTTypeFolder
import platform.darwin.NSObject

@Composable
actual fun SkillPackagePickerButton(
    onSkillPackagePicked: (SkillPackage) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
) {
    val picked by rememberUpdatedState(onSkillPackagePicked)
    val error by rememberUpdatedState(onError)
    val scope = rememberCoroutineScope()
    var activeDelegate by remember { mutableStateOf<SkillPackagePickerDelegate?>(null) }
    Button(
        onClick = {
            val presenter = topSkillPickerPresenter() ?: run {
                error("无法打开系统文件选择器")
                return@Button
            }
            val picker = UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeFolder), asCopy = false)
            val delegate = SkillPackagePickerDelegate(
                onPicked = { url ->
                    scope.launch {
                        try {
                            val skillPackage = withContext(Dispatchers.Default) { readSkillDirectory(url) }
                            picked(skillPackage)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            error("无法安全导入技能目录；请确认目录中包含有效的 SKILL.md 后重试。")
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
    ) { Text("导入技能目录") }
}

private class SkillPackagePickerDelegate(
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

private fun readSkillDirectory(url: platform.Foundation.NSURL): SkillPackage {
    val rootPath = url.path ?: error("directory path unavailable")
    val accessing = url.startAccessingSecurityScopedResource()
    try {
        val manager = NSFileManager.defaultManager
        var fileCount = 0
        var totalBytes = 0
        var rootMarkdown: String? = null
        val resources = linkedMapOf<String, String>()
        var visitedDirectories = mutableSetOf<String>()

        fun readDirectory(directoryPath: String, prefix: String, depth: Int = 0) {
            require(depth <= 32 && visitedDirectories.add(directoryPath))
            val names = manager.contentsOfDirectoryAtPath(directoryPath, error = null) as? List<*>
                ?: error("Could not list imported skill directory")
            names.forEach { item ->
                val name = item as? String ?: error("Invalid directory entry")
                require(name != "." && name != ".." && '/' !in name && '\\' !in name)
                val relativePath = if (prefix.isEmpty()) name else "$prefix/$name"
                require(SkillPackageValidator.isSafeRelativePath(relativePath))
                val filePath = "$directoryPath/$name"
                val attributes = manager.attributesOfItemAtPath(filePath, error = null)
                    ?: error("Could not read imported skill entry")
                when (attributes[NSFileType] as? String) {
                    NSFileTypeDirectory -> readDirectory(filePath, relativePath, depth + 1)
                    NSFileTypeRegular -> {
                        fileCount++
                        require(fileCount <= SkillPackageValidator.MAX_FILE_COUNT)
                        val size = (attributes[NSFileSize] as? NSNumber)?.longLongValue
                            ?: error("Could not read imported skill file size")
                        require(size in 0..SkillPackageValidator.MAX_FILE_BYTES.toLong())
                        totalBytes += size.toInt()
                        require(totalBytes <= SkillPackageValidator.MAX_PACKAGE_BYTES)
                        val data = NSData.dataWithContentsOfFile(filePath) ?: error("Could not read imported skill file")
                        require(data.length.toLong() == size)
                        val bytes = data.bytes?.readBytes(data.length.toInt()) ?: error("Could not read imported skill data")
                        val content = bytes.decodeToString(throwOnInvalidSequence = true)
                        if (relativePath == "SKILL.md") {
                            require(rootMarkdown == null)
                            rootMarkdown = content
                        } else {
                            resources[relativePath] = content
                        }
                    }
                    else -> error("Unsupported item in skill directory")
                }
            }
        }

        readDirectory(rootPath, "")
        return SkillPackage(rootMarkdown ?: error("The selected directory must contain SKILL.md"), resources)
    } finally {
        if (accessing) url.stopAccessingSecurityScopedResource()
    }
}

private fun topSkillPickerPresenter(): UIViewController? {
    var controller = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return null
    while (controller.presentedViewController != null) controller = controller.presentedViewController!!
    return controller
}
