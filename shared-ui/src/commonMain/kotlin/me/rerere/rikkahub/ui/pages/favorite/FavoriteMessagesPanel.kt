package me.rerere.rikkahub.ui.components.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.rerere.rikkahub.shared.core.chat.ChatConversation

/** Reusable content surface for a Favorites route, sheet, or sidebar destination. */
@Composable
fun FavoriteMessagesPanel(
    conversations: List<ChatConversation>,
    onOpenMessage: (conversationId: String, nodeId: String) -> Unit,
    onRemoveFavorite: (conversationId: String, nodeId: String) -> Unit,
    onRestoreFavorite: (conversationId: String, nodeId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val favorites = remember(conversations) { favoriteMessages(conversations) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    Box(modifier = modifier.fillMaxSize()) {
        if (favorites.isEmpty()) {
            Text(
                text = "暂无收藏消息",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(favorites, key = { "${it.conversationId}:${it.nodeId}" }) { item ->
                Card(
                    onClick = { onOpenMessage(item.conversationId, item.nodeId) },
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentDescription = favoriteMessageCardAccessibilityLabel(item)
                        stateDescription = "已收藏"
                    },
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
                            text = favoriteMessageDateText(item.createdAtEpochMillis),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                        )
                        TextButton(
                            onClick = {
                                onRemoveFavorite(item.conversationId, item.nodeId)
                                scope.launch {
                                    val result = snackbarHostState.showSnackbar(
                                        message = favoriteRemovedSnackbarMessage(item),
                                        actionLabel = FAVORITE_UNDO_ACTION_LABEL,
                                        withDismissAction = true,
                                    )
                                    if (result == SnackbarResult.ActionPerformed) {
                                        onRestoreFavorite(item.conversationId, item.nodeId)
                                    }
                                }
                            },
                            modifier = Modifier.semantics {
                                contentDescription = removeFavoriteActionAccessibilityLabel(item)
                            },
                        ) {
                            Text("取消收藏")
                        }
                    }
                }
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}
