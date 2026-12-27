package me.rerere.rikkahub.ui.components.migration

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.shared.core.migration.AndroidConversationCapsuleFileStore
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleFileStore

@Composable
actual fun CapsuleArchivePickerButton(
    onArchivesPicked: (List<PickedCapsuleArchive>) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                try {
                    onArchivesPicked(withContext(Dispatchers.IO) { readArchives(context, uris) })
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: CapsuleArchivePickerException) {
                    onError(failure.message ?: "无法安全读取所选 ZIP 归档")
                } catch (_: Exception) {
                    onError("无法安全读取所选 ZIP 归档")
                }
            }
        }
    }
    Button(
        enabled = enabled,
        onClick = { picker.launch(arrayOf("application/zip", "application/x-zip-compressed")) },
        modifier = modifier,
    ) {
        Text("选择会话 ZIP")
    }
}

@Composable
actual fun rememberPlatformConversationCapsuleFileStore(): ConversationCapsuleFileStore {
    val appContext = LocalContext.current.applicationContext
    return remember(appContext.filesDir.absolutePath) { AndroidConversationCapsuleFileStore(appContext.filesDir) }
}

private fun readArchives(context: Context, uris: List<Uri>): List<PickedCapsuleArchive> {
    val result = mutableListOf<PickedCapsuleArchive>()
    var selectedBytes = 0L
    uris.forEach { uri ->
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            ?.takeIf(String::isNotBlank)
            ?.take(160)
            ?: "conversation-capsule.zip"
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > MAX_CAPSULE_ARCHIVE_BYTES) throw CapsuleArchivePickerException(CapsuleArchivePickerFailure.ArchiveTooLarge)
                selectedBytes += count
                if (selectedBytes > MAX_CAPSULE_SELECTION_BYTES) throw CapsuleArchivePickerException(CapsuleArchivePickerFailure.SelectionTooLarge)
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } ?: error("archive read failed")
        capsuleArchivePickerFailure(result.map { it.bytes.size.toLong() } + bytes.size.toLong())?.let {
            throw CapsuleArchivePickerException(it)
        }
        result += PickedCapsuleArchive(name, bytes)
    }
    return result
}
