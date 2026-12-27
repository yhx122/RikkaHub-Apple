package me.rerere.rikkahub.ui.components.attachments

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Composable
actual fun DocumentAttachmentAction(uri: String, fileName: String, modifier: Modifier) {
    val context = LocalContext.current
    var failed by remember(uri) { mutableStateOf(false) }
    TextButton(onClick = {
        failed = runCatching {
            val source = Uri.parse(uri)
            require(isLocalAttachmentFileUri(uri) && source.scheme == "file")
            val file = File(source.path ?: error("Invalid attachment path")).canonicalFile
            val roots = listOf(File(context.filesDir, "attachments").canonicalFile, File(context.filesDir, "rikkahub/capsule-attachments/files").canonicalFile)
            require(roots.any { file.path.startsWith(it.path + File.separator) } && file.isFile)
            val shared = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(shared, "*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isFailure
    }, modifier = modifier) { Text("打开：$fileName") }
    if (failed) AlertDialog(onDismissRequest = { failed = false }, title = { Text("无法打开附件") },
        text = { Text("附件不存在，或不在应用附件目录中。") }, confirmButton = {
            TextButton(onClick = { failed = false }) { Text("关闭") }
        })
}
