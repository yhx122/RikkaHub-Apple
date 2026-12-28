package me.rerere.rikkahub.ui.components.migration

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.migration.AndroidConversationCapsuleExportBridge
import me.rerere.rikkahub.shared.core.migration.OriginalConversationCapsuleZipExportResult

/**
 * Creates a lossless capsule for [conversation] and hands it to the platform save/share callback.
 * The callback owns presenting a document picker/share sheet and persisting the supplied bytes.
 */
@Composable
fun ConversationCapsuleExportDialog(
    conversation: ChatConversation,
    enabled: Boolean,
    readAttachment: suspend (sourceUrl: String) -> ByteArray?,
    onSaveArchive: suspend (conversation: ChatConversation, suggestedFileName: String, archiveBytes: ByteArray) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var exporting by remember(conversation.id) { mutableStateOf(false) }
    var status by remember(conversation.id) { mutableStateOf<String?>(null) }
    var statusIsError by remember(conversation.id) { mutableStateOf(false) }

    fun startExport() {
        if (!enabled || exporting) return
        exporting = true
        status = null
        statusIsError = false
        scope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    AndroidConversationCapsuleExportBridge.export(conversation, readAttachment)
                }
                when (result) {
                    is OriginalConversationCapsuleZipExportResult.Invalid -> {
                        status = capsuleExportFailureMessage(result.issues)
                        statusIsError = true
                    }
                    is OriginalConversationCapsuleZipExportResult.Valid -> {
                        val archive = result.archive
                        val issue = capsuleExportArchiveIssue(archive.archiveBytes.size.toLong())
                        if (issue != null) {
                            status = issue
                            statusIsError = true
                        } else {
                            onSaveArchive(
                                conversation,
                                "rikkahub_conversation_${conversation.id}.zip",
                                archive.archiveBytes,
                            )
                            status = "会话归档已交给系统保存或分享。"
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (isCapsuleArchiveSaveCancelled(failure)) {
                    status = "已取消保存。"
                } else {
                    status = "会话归档生成或保存失败。"
                    statusIsError = true
                }
            } finally {
                exporting = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!exporting) onDismiss() },
        title = { Text("导出会话") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(conversation.title.ifBlank { "新对话" }, style = MaterialTheme.typography.titleSmall)
                Text("归档会保留消息分支、原始 Android 字段和附件。生成后可由系统文件选择器保存或分享。")
                if (exporting) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator()
                        Text("正在收集附件并生成归档…")
                    }
                }
                status?.let { message ->
                    Text(
                        message,
                        color = if (statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !exporting, onClick = onDismiss) { Text("关闭") }
        },
        confirmButton = {
            TextButton(enabled = enabled && !exporting, onClick = ::startExport) {
                Text(if (exporting) "正在导出…" else "生成并保存 ZIP")
            }
        },
    )
}
