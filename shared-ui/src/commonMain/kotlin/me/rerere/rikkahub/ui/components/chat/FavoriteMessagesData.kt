package me.rerere.rikkahub.ui.components.chat

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import kotlin.time.Instant

/** A favorite message projected from the Apple conversation snapshots. */
data class FavoriteMessageListItem(
    val conversationId: String,
    val nodeId: String,
    val conversationTitle: String,
    val preview: String,
    val roleLabel: String,
    val createdAtEpochMillis: Long,
)

internal fun favoriteMessageCardAccessibilityLabel(item: FavoriteMessageListItem): String =
    "会话：${item.conversationTitle}；${item.roleLabel}；消息：${item.preview}"

internal fun removeFavoriteActionAccessibilityLabel(item: FavoriteMessageListItem): String =
    "取消收藏：${item.conversationTitle}中的${item.roleLabel}"

internal fun favoriteRemovedSnackbarMessage(item: FavoriteMessageListItem): String =
    "已取消收藏：${item.conversationTitle}中的${item.roleLabel}"

internal const val FAVORITE_UNDO_ACTION_LABEL = "撤销"

/** Builds the favorite list from persisted node flags; no Android FavoriteEntity is implied. */
fun favoriteMessages(conversations: List<ChatConversation>): List<FavoriteMessageListItem> =
    conversations.flatMap { conversation ->
        conversation.nodes.mapNotNull { node ->
            if (!node.isFavorite) return@mapNotNull null
            val message = node.selected ?: return@mapNotNull null
            FavoriteMessageListItem(
                conversationId = conversation.id,
                nodeId = node.id,
                conversationTitle = conversation.title.ifBlank { "未命名会话" },
                preview = favoriteMessagePreview(message),
                roleLabel = favoriteMessageRoleLabel(message.role),
                createdAtEpochMillis = message.createdAtEpochMillis,
            )
        }
    }.sortedByDescending(FavoriteMessageListItem::createdAtEpochMillis)

fun favoriteMessageDateText(epochMillis: Long): String {
    val date = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.currentSystemDefault()).date
    return "${date.year}年${date.month.ordinal + 1}月${date.day}日"
}

private fun favoriteMessagePreview(message: ChatMessage): String {
    val text = message.parts.filterIsInstance<ChatPart.Text>()
        .joinToString(" ") { it.text.trim() }
        .trim()
    if (text.isNotEmpty()) return text.take(160)
    return when {
        message.parts.any { it is ChatPart.Image } -> "图片消息"
        message.parts.any { it is ChatPart.Document } -> "文档消息"
        message.parts.any { it is ChatPart.Audio } -> "音频消息"
        message.parts.any { it is ChatPart.Video } -> "视频消息"
        message.parts.any { it is ChatPart.Tool } -> "工具消息"
        else -> "无文本内容"
    }
}

private fun favoriteMessageRoleLabel(role: ChatRole): String = when (role) {
    ChatRole.USER -> "用户消息"
    ChatRole.ASSISTANT -> "助手消息"
    ChatRole.SYSTEM -> "系统消息"
    ChatRole.TOOL -> "工具消息"
}
