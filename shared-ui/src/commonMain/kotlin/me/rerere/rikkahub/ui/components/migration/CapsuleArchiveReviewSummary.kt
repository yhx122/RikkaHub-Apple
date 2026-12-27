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

/** Safe attachment hints for archive review; document paths are reduced to display names. */
fun capsuleConversationAttachmentPreview(conversation: ChatConversation, maxDocumentNames: Int = 3): String? {
    require(maxDocumentNames > 0)
    val parts = conversation.nodes.flatMap { node -> node.alternatives.flatMap { it.parts } }
    val labels = mutableListOf<String>()
    val documentNames = parts.filterIsInstance<ChatPart.Document>()
        .map { part ->
            part.fileName.substringAfterLast('/').substringAfterLast('\\')
                .filter { it >= ' ' && it != '\u007f' }
                .trim()
                .take(64)
                .ifBlank { "未命名文档" }
        }
        .distinct()
    if (documentNames.isNotEmpty()) {
        val visibleNames = documentNames.take(maxDocumentNames).joinToString("、")
        val remainder = documentNames.size - maxDocumentNames
        labels += if (remainder > 0) "文档：$visibleNames 等 $remainder 个" else "文档：$visibleNames"
    }
    listOf(
        "图片" to parts.count { it is ChatPart.Image },
        "音频" to parts.count { it is ChatPart.Audio },
        "视频" to parts.count { it is ChatPart.Video },
    ).filter { (_, count) -> count > 0 }.forEach { (label, count) -> labels += "$label $count" }
    return labels.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/** Turns common incomplete-attachment failures into a concrete export-and-retry instruction. */
fun capsuleImportIssueMessage(issues: List<String>): String = issues.distinct().joinToString("；") { issue ->
    when (issue) {
        "capsule is missing referenced local attachments", "capsule attachment entry is missing" ->
            "归档中有消息引用附件，但 ZIP 缺少附件内容。请在 Android 原版重新导出完整会话归档后再试；此次未导入。"
        "attachment storage failed", "attachment store returned an incomplete URI mapping" ->
            "附件无法写入应用私有存储。请检查设备可用空间后重试；此次未导入。"
        "archive is not a supported ZIP file" -> "所选文件不是支持的 ZIP 归档，请选择 RikkaHub 会话 ZIP 或 Android 备份 ZIP。"
        "archive must contain exactly one manifest" -> "归档清单缺失或重复，无法安全预览。请重新导出归档后再试。"
        "archive contains duplicate entries" -> "ZIP 中有重复条目，无法安全导入。请重新导出归档后再试。"
        "archive contains an unsafe payload path", "attachment archivePath is unsafe", "archive contains an unsafe entry path" ->
            "归档包含不安全的附件路径，已阻止导入。请从原版重新导出归档。"
        "manifest is not valid UTF-8", "manifest is not valid capsule JSON", "manifest root is not a JSON object" ->
            "归档清单无法读取，请使用 RikkaHub 3.4.1 重新导出会话归档。"
        "unsupported conversation capsule format or version" -> "此归档格式或版本暂不支持，请使用 RikkaHub 3.4.1 导出的 ZIP。"
        "archive exceeds the supported size", "manifest exceeds the supported size", "attachment exceeds the supported size" ->
            "归档或附件超过支持的大小限制，请选择较小的归档。"
        "archive contains too many entries" -> "归档条目数量超过支持上限，请减少内容后重新导出。"
        "archive is invalid or exceeds the supported limits" -> "ZIP 无法读取或超过安全限制，请选择有效且较小的归档。"
        "capsule attachment entry is missing", "archive contains an unlisted entry" -> "归档附件清单与 ZIP 内容不一致，请重新导出归档。"
        "attachment sourceUrl is not a valid local file URL", "attachment fileName is empty or invalid" ->
            "归档包含无效附件信息，无法安全导入。请重新导出归档。"
        else -> "归档内容未通过验证：${issue.substringBefore(':')}。请检查文件或从原版重新导出。"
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
