package me.rerere.rikkahub.ui.components.attachments

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@Composable
actual fun AttachmentPickerButton(
    onAttachmentPicked: (PickedAttachment) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pickedCallback by rememberUpdatedState(onAttachmentPicked)
    val errorCallback by rememberUpdatedState(onError)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            scope.launch {
                // Keep the chooser's order so users see their selected files in that order in the composer.
                var copiedCount = 0
                var failedCount = 0
                uris.forEach { uri ->
                    val copied = withContext(Dispatchers.IO) { copyIntoPrivateStorage(context, uri) }
                    if (copied == null) {
                        failedCount++
                    } else {
                        copiedCount++
                        pickedCallback(copied)
                    }
                }
                if (failedCount > 0) {
                    errorCallback(attachmentPickerFailureMessage(copiedCount, failedCount))
                }
            }
        }
    }
    Button(enabled = enabled, onClick = { picker.launch(arrayOf("*/*")) }, modifier = modifier) { Text("添加文件") }
}

private fun copyIntoPrivateStorage(context: Context, source: Uri): PickedAttachment? = runCatching {
    val resolver = context.contentResolver
    val originalName = resolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }?.takeIf { it.isNotBlank() } ?: "attachment"
    val extension = originalName.substringAfterLast('.', "")
        .takeIf { it.isNotBlank() && it.length <= 16 && it.all(Char::isLetterOrDigit) }
    val folder = File(context.filesDir, "attachments").apply { mkdirs() }
    val target = File(folder, UUID.randomUUID().toString() + extension?.let { ".$it" }.orEmpty())
    try {
        resolver.openInputStream(source)?.use { input -> target.outputStream().use { output -> input.copyTo(output) } }
            ?: error("Selected document could not be opened")
        val fallbackMime = when (extension?.lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "heic" -> "image/heic"
            "heif" -> "image/heif"
            "avif" -> "image/avif"
            else -> "application/octet-stream"
        }
        PickedAttachment(
            uri = Uri.fromFile(target).toString(),
            fileName = originalName,
            mimeType = resolver.getType(source)?.takeIf { it.isNotBlank() } ?: fallbackMime,
        )
    } catch (failure: Exception) {
        target.delete()
        throw failure
    }
}.getOrNull()

private fun attachmentPickerFailureMessage(copiedCount: Int, failedCount: Int): String =
    if (copiedCount == 0) {
        "所选附件未能读取或复制到应用存储。请检查文件访问权限和设备空间后重试。"
    } else {
        "$failedCount 个附件未能读取或复制；已添加的附件已保留。请检查设备空间或重新选择失败文件。"
    }
