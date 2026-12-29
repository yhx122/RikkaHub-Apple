package me.rerere.rikkahub.ui.components.attachments

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.content.FileProvider
import me.rerere.rikkahub.shared.core.attachments.attachmentFallbackMimeType
import java.io.File

@Composable
actual fun DocumentAttachmentAction(uri: String, fileName: String, modifier: Modifier) {
    val context = LocalContext.current
    var failure by remember(uri) { mutableStateOf<DocumentAttachmentActionFailure?>(null) }
    TextButton(onClick = {
        failure = try {
            val source = Uri.parse(uri)
            require(isLocalAttachmentFileUri(uri) && source.scheme == "file")
            val file = File(source.path ?: error("Invalid attachment path")).canonicalFile
            val roots = listOf(File(context.filesDir, "attachments").canonicalFile, File(context.filesDir, "rikkahub/capsule-attachments/files").canonicalFile)
            require(roots.any { file.path.startsWith(it.path + File.separator) } && file.isFile)
            val shared = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val mimeType = attachmentFallbackMimeType(fileName).takeUnless { it == "application/octet-stream" } ?: "*/*"
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(shared, mimeType)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            null
        } catch (_: ActivityNotFoundException) {
            DocumentAttachmentActionFailure.NoCompatibleViewer
        } catch (_: Exception) {
            DocumentAttachmentActionFailure.FileUnavailable
        }
    }, modifier = modifier.semantics {
        contentDescription = documentAttachmentAccessibilityLabel(fileName, "打开")
    }) { Text("打开：$fileName") }
    failure?.let { reason ->
        AlertDialog(
            onDismissRequest = { failure = null },
            title = { Text("无法打开附件") },
            text = { Text(documentAttachmentActionFailureMessage(reason)) }, confirmButton = {
                TextButton(onClick = { failure = null }) { Text("关闭") }
            },
        )
    }
}
