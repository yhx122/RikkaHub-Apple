package me.rerere.rikkahub.ui.components.attachments

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.io.File

@Composable
actual fun rememberStagedAttachmentCleaner(): (String) -> Boolean {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        { uri ->
            runCatching {
                val parsed = Uri.parse(uri)
                require(parsed.scheme == "file")
                val path = parsed.path ?: error("Invalid attachment path")
                val root = File(context.filesDir, "attachments").canonicalFile
                val file = File(path).canonicalFile
                require(file.path.startsWith(root.path + File.separator))
                file.isFile && file.delete()
            }.getOrDefault(false)
        }
    }
}
