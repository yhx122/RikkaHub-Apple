package me.rerere.rikkahub.ui.components.attachments

import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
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
import java.io.File

@Composable
actual fun MediaAttachmentAction(uri: String, mimeType: String?, isVideo: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    var failed by remember(uri) { mutableStateOf(false) }
    val label = if (isVideo) "视频" else "音频"
    if (!isSupportedLocalMediaUri(uri)) {
        Text("${label}附件仅支持播放本地文件", modifier = modifier)
        return
    }
    TextButton(onClick = {
        failed = runCatching {
            val parsed = Uri.parse(uri)
            require(parsed.scheme == "file")
            val file = File(parsed.path ?: error("Invalid media path")).canonicalFile
            val roots = listOf(
                File(context.filesDir, "attachments").canonicalFile,
                File(context.filesDir, "rikkahub/capsule-attachments/files").canonicalFile,
            )
            require(roots.any { file.path.startsWith(it.path + File.separator) } && file.isFile)
            val suppliedMime = mimeType?.takeIf(String::isNotBlank)
            val extensionMime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
            val resolvedMime = resolveLocalMediaMimeType(suppliedMime ?: extensionMime, file.extension, isVideo)
                ?: error("Unsupported media type")
            val shared = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(shared, resolvedMime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(view, "播放${label}附件"))
        }.isFailure
    }, modifier = modifier.semantics { contentDescription = "播放${label}附件" }) { Text("播放$label") }
    if (failed) AlertDialog(
        onDismissRequest = { failed = false },
        title = { Text("无法播放${label}附件") },
        text = { Text("文件不存在、格式不匹配，或设备没有可用的播放器。") },
        confirmButton = { TextButton(onClick = { failed = false }) { Text("关闭") } },
    )
}
