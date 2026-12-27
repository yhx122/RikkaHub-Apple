package me.rerere.rikkahub.ui.components.migration

import kotlinx.coroutines.CancellationException
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleStagedFiles

data class CapsuleConversationReviewCounts(
    val messageNodes: Int,
    /** Counts messages across every saved alternative, including unselected branches. */
    val messages: Int,
    val attachments: Int,
)

fun capsuleConversationReviewCounts(
    conversation: ChatConversation,
    stagedAttachmentCount: Int,
): CapsuleConversationReviewCounts {
    require(stagedAttachmentCount >= 0)
    return CapsuleConversationReviewCounts(
        messageNodes = conversation.nodes.size,
        messages = conversation.nodes.sumOf { it.alternatives.size },
        attachments = stagedAttachmentCount,
    )
}

/** Short content hint for deciding which selected capsule to import. Reads only the selected branch. */
fun capsuleConversationContentPreview(conversation: ChatConversation, maxCharacters: Int = 180): String? {
    require(maxCharacters > 0)
    val latestText = conversation.selectedMessages.asReversed().firstNotNullOfOrNull { message ->
        message.parts.filterIsInstance<ChatPart.Text>()
            .map { it.text.trim() }
            .filter(String::isNotEmpty)
            .joinToString(" ")
            .takeIf(String::isNotEmpty)
    } ?: return null
    return if (latestText.length <= maxCharacters) latestText else latestText.take(maxCharacters - 1).trimEnd() + "…"
}

/** Turns common incomplete-attachment failures into a concrete export-and-retry instruction. */
fun capsuleImportIssueMessage(issues: List<String>): String = issues.distinct().joinToString("；") { issue ->
    when (issue) {
        "capsule is missing referenced local attachments", "capsule attachment entry is missing" ->
            "归档中有消息引用附件，但 ZIP 缺少附件内容。请在 Android 原版重新导出完整会话归档后再试；此次未导入。"
        "attachment storage failed", "attachment store returned an incomplete URI mapping" ->
            "附件无法写入应用私有存储。请检查设备可用空间后重试；此次未导入。"
        else -> issue
    }
}

/** Rolls back every reviewed archive in reverse order and reports cleanup failures without skipping later files. */
suspend fun rollbackCapsuleReviewFiles(files: List<ConversationCapsuleStagedFiles>): Boolean {
    var failed = false
    files.asReversed().forEach { staged ->
        try {
            staged.rollback()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    return failed
}
