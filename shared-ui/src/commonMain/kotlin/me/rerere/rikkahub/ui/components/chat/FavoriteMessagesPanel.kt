package me.rerere.rikkahub.ui.components.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.MessageNode

/** A favorite message projected from the Apple conversation snapshots. */
data class FavoriteMessageListItem(
    val conversationId: String,
    val nodeId: String,
    val conversationTitle: String,
    val preview: String,
    val roleLabel: String,
    val createdAtEpochMillis: Long,
)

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

/** Reusable content surface for a Favorites route, sheet, or sidebar destination. */
@Composable
fun FavoriteMessagesPanel(
    conversations: List<ChatConversation>,
    onOpenMessage: (conversationId: String, nodeId: String) -> Unit,
    onRemoveFavorite: (conversationId: String, nodeId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val favorites = remember(conversations) { favoriteMessages(conversations) }
    if (favorites.isEmpty()) {
        Text(
            text = "暂无收藏消息",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier.padding(24.dp),
        )
        return
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(favorites, key = { "${it.conversationId}:${it.nodeId}" }) { item ->
            Card(
                onClick = { onOpenMessage(item.conversationId, item.nodeId) },
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = item.conversationTitle,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${item.roleLabel} · ${item.preview}",
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = favoriteDateText(item.createdAtEpochMillis),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                    TextButton(
                        onClick = { onRemoveFavorite(item.conversationId, item.nodeId) },
                    ) {
                        Text("取消收藏")
                    }
                }
            }
        }
    }
}

private fun favoriteDateText(epochMillis: Long): String {
    val date = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.currentSystemDefault()).date
    return "${date.year}年${date.monthNumber}月${date.dayOfMonth}日"
}
