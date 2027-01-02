package me.rerere.rikkahub.ui.components.attachments

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.shared.core.document.StagedImageAttachment
import me.rerere.rikkahub.shared.core.attachments.attachmentFallbackMimeType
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
        importSelectedUris(context, scope, uris, requireVideo = false, pickedCallback, errorCallback)
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris: List<Uri> ->
        importSelectedUris(context, scope, uris, requireVideo = true, pickedCallback, errorCallback)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier) {
        Button(enabled = enabled, onClick = { picker.launch(arrayOf("*/*")) }) { Text("添加文件") }
        Button(enabled = enabled, onClick = { videoPicker.launch("video/*") }) { Text("添加视频") }
    }
}

private fun importSelectedUris(
    context: Context,
    scope: kotlinx.coroutines.CoroutineScope,
    uris: List<Uri>,
    requireVideo: Boolean,
    pickedCallback: (PickedAttachment) -> Unit,
    errorCallback: (String) -> Unit,
) {
    if (uris.isEmpty()) return
    scope.launch {
        // Keep the chooser's order so users see their selected files in that order in the composer.
        var copiedCount = 0
        var failedCount = 0
        uris.forEach { uri ->
            val copied = withContext(Dispatchers.IO) { copyIntoPrivateStorage(context, uri, requireVideo) }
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

private fun copyIntoPrivateStorage(
    context: Context,
    source: Uri,
    requireVideo: Boolean = false,
): PickedAttachment? = runCatching {
    val resolver = context.contentResolver
    val originalName = resolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }?.takeIf { it.isNotBlank() } ?: "attachment"
    var mimeType = resolver.getType(source)
        ?.takeIf { it.isNotBlank() && !it.equals("application/octet-stream", ignoreCase = true) }
        ?.substringBefore(';')?.trim()?.lowercase()
        ?: attachmentFallbackMimeType(originalName)
    if (requireVideo && !mimeType.startsWith("video/", ignoreCase = true)) {
        mimeType = attachmentFallbackMimeType(originalName)
    }
    require(!requireVideo || mimeType.startsWith("video/", ignoreCase = true)) {
        "Selected file is not a supported video"
    }
    val maximumBytes = if (mimeType.startsWith("image/", ignoreCase = true)) {
        MAX_PICKED_IMAGE_BYTES
    } else {
        MAX_PICKED_DOCUMENT_BYTES
    }
    val extension = originalName.substringAfterLast('.', "")
        .takeIf { it.isNotBlank() && it.length <= 16 && it.all(Char::isLetterOrDigit) }
    val folder = File(context.filesDir, "attachments").apply { mkdirs() }
    val target = File(folder, UUID.randomUUID().toString() + extension?.let { ".$it" }.orEmpty())
    try {
        resolver.openInputStream(source)?.use { input ->
            target.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var copiedBytes = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    copiedBytes += count
                    require(copiedBytes <= maximumBytes.toLong()) { "Selected attachment is too large" }
                    output.write(buffer, 0, count)
                }
                require(isValidPickedAttachmentSize(copiedBytes, mimeType)) { "Selected attachment is empty or too large" }
            }
        } ?: error("Selected document could not be opened")
        if (mimeType.startsWith("image/", ignoreCase = true)) {
            val detectedMimeType = target.inputStream().use { input ->
                StagedImageAttachment.sniffMediaType(input.readBytes())
            } ?: error("Selected image has invalid or unsupported content")
            mimeType = detectedMimeType
        }
        PickedAttachment(
            uri = Uri.fromFile(target).toString(),
            fileName = originalName,
            mimeType = mimeType,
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
