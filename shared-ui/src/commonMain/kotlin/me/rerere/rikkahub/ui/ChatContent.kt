package me.rerere.rikkahub.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.ui.components.richtext.copyTextForClipboard
import me.rerere.rikkahub.ui.components.richtext.copyableTextParts
import me.rerere.rikkahub.ui.components.richtext.usageSummaryText
import me.rerere.rikkahub.ui.components.chat.editedUserMessageParts
import me.rerere.rikkahub.ui.components.chat.messageFavoriteActionModel
import me.rerere.rikkahub.ui.components.chat.messageForkActionModel
import me.rerere.rikkahub.ui.components.chat.messageCopyFeedback
import me.rerere.rikkahub.ui.components.chat.supportsMessageFork
import me.rerere.rikkahub.ui.components.chat.rememberPlatformMessageShareLauncher
import me.rerere.rikkahub.ui.components.chat.shareableAttachmentUris
import me.rerere.rikkahub.ui.components.chat.shareableMessageText
import me.rerere.rikkahub.ui.components.chat.supportsMessageFavorite
import me.rerere.rikkahub.ui.components.chat.shouldShowInitialAssistantLoading

@Composable
internal fun StreamingMessageText(text: String, latexRenderingEnabled: Boolean = true) {
    SelectionContainer {
        ChatMarkdown(content = text, enableLatexRendering = latexRenderingEnabled)
    }
}

@Composable
internal fun ChatMessageInitialLoading(message: ChatMessage, isGenerating: Boolean) {
    if (!shouldShowInitialAssistantLoading(message.role, isGenerating, message.parts.size)) return
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        modifier = Modifier.semantics {
            contentDescription = "正在等待助手回复"
            liveRegion = LiveRegionMode.Polite
        },
    ) {
        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
        Text("等待助手回复…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Keeps assistant reasoning available without pushing the answer below a long expanded block. */
@Composable
internal fun ChatMessageReasoningDisclosure(text: String) {
    if (text.isBlank()) return
    var expanded by remember(text) { mutableStateOf(false) }
    TextButton(
        onClick = { expanded = !expanded },
        modifier = Modifier.semantics {
            contentDescription = if (expanded) "收起推理内容" else "查看推理内容"
            stateDescription = if (expanded) "推理内容已展开" else "推理内容已折叠"
        },
    ) { Text(if (expanded) "收起推理内容" else "查看推理内容") }
    if (expanded) {
        SelectionContainer {
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Copies the visible message text verbatim, preserving Markdown source and excluding reasoning. */
@Composable
internal fun ChatMessageCopyAction(message: ChatMessage) {
    val textParts = remember(message) { message.copyableTextParts() }
    if (textParts.isEmpty()) return
    val clipboard = LocalClipboardManager.current
    val messageText = message.copyTextForClipboard()
    var showSheet by remember { mutableStateOf(false) }
    var copied by remember(message) { mutableStateOf(false) }
    val feedback = messageCopyFeedback(copied)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(
            onClick = {
                clipboard.setText(AnnotatedString(messageText))
                copied = true
            },
            modifier = Modifier.semantics {
                contentDescription = feedback.contentDescription
                if (copied) {
                    stateDescription = feedback.stateDescription
                    liveRegion = LiveRegionMode.Polite
                }
            },
        ) { Text(feedback.buttonLabel) }
        TextButton(onClick = { showSheet = true }) { Text("选择并复制") }
    }
    if (showSheet) {
        ModalBottomSheet(onDismissRequest = { showSheet = false }) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    Text("选择并复制", style = MaterialTheme.typography.titleLarge)
                    Row {
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(messageText))
                                copied = true
                                showSheet = false
                            },
                        ) { Text("复制全部") }
                        TextButton(onClick = { showSheet = false }) { Text("关闭") }
                    }
                }
                SelectionContainer {
                    Column(
                        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        textParts.forEach { part -> Text(part, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ChatMessageShareAction(message: ChatMessage) {
    val share = rememberPlatformMessageShareLauncher()
    val text = shareableMessageText(message) ?: return
    val attachmentUris = shareableAttachmentUris(message)
    TextButton(onClick = { share.share(text, attachmentUris) }) { Text("分享消息") }
}

/** Exposes the upstream message-fork operation through a host-owned conversation callback. */
@Composable
internal fun ChatMessageForkAction(
    message: ChatMessage,
    enabled: Boolean,
    onFork: (ChatMessage) -> Unit,
) {
    if (!supportsMessageFork(message)) return
    val action = messageForkActionModel(enabled)
    TextButton(
        enabled = enabled,
        onClick = { onFork(message) },
        modifier = Modifier.semantics {
            contentDescription = action.contentDescription
            stateDescription = action.stateDescription
        },
    ) { Text(action.label) }
}

@Composable
internal fun ChatMessageFavoriteAction(
    message: ChatMessage,
    isFavorite: Boolean,
    enabled: Boolean,
    onSetFavorite: (Boolean) -> Unit,
) {
    if (!supportsMessageFavorite(message)) return
    val action = messageFavoriteActionModel(isFavorite)
    TextButton(
        enabled = enabled,
        onClick = { onSetFavorite(!isFavorite) },
        modifier = Modifier.semantics {
            contentDescription = action.contentDescription
            stateDescription = action.stateDescription
        },
    ) { Text(action.label) }
}

/** Lets users edit the latest prompt while retaining its supported media attachments. */
@Composable
internal fun ChatMessageEditAction(
    message: ChatMessage,
    enabled: Boolean,
    onRegenerate: (List<me.rerere.rikkahub.shared.core.chat.ChatPart>) -> Unit,
) {
    val text = remember(message) { message.textContent() }
    if (editedUserMessageParts(message, text) == null) return
    var showEditor by remember(message.id) { mutableStateOf(false) }
    var confirmRegenerate by remember(message.id) { mutableStateOf(false) }
    var editedText by remember(message.id) { mutableStateOf(text) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = enabled, onClick = { confirmRegenerate = true }) { Text("重新生成") }
        TextButton(enabled = enabled, onClick = { editedText = text; showEditor = true }) {
            Text("编辑并重新生成")
        }
    }
    if (confirmRegenerate) {
        AlertDialog(
            onDismissRequest = { confirmRegenerate = false },
            title = { Text("重新生成回答？") },
            text = { Text("将基于当前用户消息重新生成回答，并保留现有回答分支。") },
            confirmButton = {
                TextButton(
                    enabled = enabled,
                    onClick = {
                        confirmRegenerate = false
                        editedUserMessageParts(message, text)?.let(onRegenerate)
                    },
                ) { Text("重新生成") }
            },
            dismissButton = { TextButton(onClick = { confirmRegenerate = false }) { Text("取消") } },
        )
    }
    if (showEditor) {
        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = { Text("编辑用户消息") },
            text = {
                OutlinedTextField(
                    value = editedText,
                    onValueChange = { editedText = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 10,
                    label = { Text("消息") },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = editedUserMessageParts(message, editedText) != null,
                    onClick = {
                        editedUserMessageParts(message, editedText)?.let { parts ->
                            showEditor = false
                            onRegenerate(parts)
                        }
                    },
                ) { Text("重新生成") }
            },
            dismissButton = { TextButton(onClick = { showEditor = false }) { Text("取消") } },
        )
    }
}

/** Android parity for editing an earlier user turn as a new selected message alternative. */
@Composable
internal fun ChatMessageEditAlternativeAction(
    message: ChatMessage,
    enabled: Boolean,
    onEdit: (List<me.rerere.rikkahub.shared.core.chat.ChatPart>) -> Unit,
) {
    if (message.role != ChatRole.USER || editedUserMessageParts(message, message.textContent()) == null) return
    var editing by remember(message.id) { mutableStateOf(false) }
    var editedText by remember(message.id) { mutableStateOf(message.textContent()) }
    TextButton(enabled = enabled, onClick = { editedText = message.textContent(); editing = true }) {
        Text("编辑消息")
    }
    if (editing) {
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("编辑用户消息") },
            text = {
                OutlinedTextField(
                    value = editedText,
                    onValueChange = { editedText = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 10,
                    label = { Text("消息") },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = enabled && editedUserMessageParts(message, editedText) != null,
                    onClick = {
                        editedUserMessageParts(message, editedText)?.let(onEdit)
                        editing = false
                    },
                ) { Text("保存为新分支") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("取消") } },
        )
    }
}

/** Adds a regenerate action for an assistant message and forwards that exact branch's message ID. */
@Composable
internal fun ChatMessageRegenerateAction(
    message: ChatMessage,
    enabled: Boolean,
    onRegenerate: (String) -> Unit,
) {
    val targetMessageId = regenerationTargetMessageId(message) ?: return
    var confirming by remember(message.id) { mutableStateOf(false) }
    TextButton(enabled = enabled, onClick = { confirming = true }) { Text("重新生成回答") }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("重新生成回答？") },
            text = { Text("现有回答会保留为一个分支。") },
            confirmButton = {
                TextButton(
                    enabled = enabled,
                    onClick = {
                        confirming = false
                        onRegenerate(targetMessageId)
                    },
                ) { Text("重新生成") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("取消") } },
        )
    }
}

/** A regenerate action targets an assistant branch only; blank IDs cannot address a real node. */
internal fun regenerationTargetMessageId(message: ChatMessage): String? =
    message.id.takeIf { message.role == ChatRole.ASSISTANT && it.isNotBlank() }

/** Shows only usage reported by the provider and duration recorded by the generation session. */
@Composable
internal fun ChatMessageUsageSummary(message: ChatMessage) {
    val summary = message.usageSummaryText() ?: return
    Text(summary, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Android parity for the compressed-context checkpoint: reveal the saved summary on demand. */
@Composable
internal fun ChatMessageCheckpointDisclosure(
    message: ChatMessage,
    enabled: Boolean,
    onEdit: (List<me.rerere.rikkahub.shared.core.chat.ChatPart>) -> Unit,
    onDelete: () -> Unit,
) {
    var expanded by remember(message.id) { mutableStateOf(false) }
    var editing by remember(message.id) { mutableStateOf(false) }
    var editedText by remember(message.id) { mutableStateOf(message.textContent()) }
    Column(Modifier.fillMaxWidth()) {
        TextButton(
            enabled = enabled,
            onClick = { expanded = !expanded },
            modifier = Modifier.semantics {
                contentDescription = "上下文压缩检查点"
                stateDescription = if (expanded) "摘要已展开" else "摘要已折叠"
            },
        ) { Text(if (expanded) "收起上下文摘要" else "展开上下文摘要") }
        if (expanded) {
            SelectionContainer { StreamingMessageText(message.textContent()) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = enabled, onClick = { editedText = message.textContent(); editing = true }) {
                    Text("编辑摘要")
                }
                TextButton(enabled = enabled, onClick = onDelete) { Text("删除检查点") }
            }
        }
    }
    if (editing) {
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("编辑上下文摘要") },
            text = {
                OutlinedTextField(
                    value = editedText,
                    onValueChange = { editedText = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 10,
                    label = { Text("摘要") },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = enabled && editedText.isNotBlank(),
                    onClick = {
                        onEdit(listOf(me.rerere.rikkahub.shared.core.chat.ChatPart.Text(editedText)))
                        editing = false
                    },
                ) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("取消") } },
        )
    }
}

/** Removes the selected message from the conversation tree after an explicit confirmation. */
@Composable
internal fun ChatMessageDeleteAction(
    enabled: Boolean,
    onDelete: () -> Unit,
) {
    var confirming by remember { mutableStateOf(false) }
    TextButton(enabled = enabled, onClick = { confirming = true }) { Text("删除消息") }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("删除这条消息？") },
            text = { Text("这条消息会从当前会话中移除。") },
            confirmButton = {
                TextButton(
                    enabled = enabled,
                    onClick = {
                        confirming = false
                        onDelete()
                    },
                ) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("取消") } },
        )
    }
}
