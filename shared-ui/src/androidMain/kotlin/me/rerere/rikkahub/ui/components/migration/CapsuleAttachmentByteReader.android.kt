package me.rerere.rikkahub.ui.components.migration

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
actual fun rememberPlatformCapsuleAttachmentByteReader(): CapsuleAttachmentByteReader {
    val context = LocalContext.current.applicationContext
    val roots = remember(context.filesDir.absolutePath) {
        listOf(
            File(context.filesDir, "attachments").canonicalFile,
            File(context.filesDir, "rikkahub/capsule-attachments/files").canonicalFile,
        )
    }
    return remember(roots) {
        CapsuleAttachmentByteReader { sourceUrl ->
            try {
                withContext(Dispatchers.IO) {
                    val uri = Uri.parse(sourceUrl)
                    if (uri.scheme != "file" || !uri.authority.isNullOrEmpty() || uri.encodedQuery != null ||
                        uri.encodedFragment != null
                    ) return@withContext null
                    val rawPath = uri.path ?: return@withContext null
                    if ('\u0000' in rawPath) return@withContext null
                    val file = File(rawPath).canonicalFile
                    if (roots.none { root -> file.path.startsWith(root.path.trimEnd(File.separatorChar) + File.separator) }) {
                        return@withContext null
                    }
                    if (!file.isFile || file.length() !in 1..MAX_CAPSULE_ATTACHMENT_READ_BYTES) return@withContext null

                    val output = ByteArrayOutputStream(file.length().toInt())
                    FileInputStream(file).use { input ->
                        val buffer = ByteArray(16 * 1024)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > MAX_CAPSULE_ATTACHMENT_READ_BYTES) return@withContext null
                            output.write(buffer, 0, count)
                        }
                    }
                    output.toByteArray().takeIf { it.isNotEmpty() && it.size.toLong() <= MAX_CAPSULE_ATTACHMENT_READ_BYTES }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
    }
}
