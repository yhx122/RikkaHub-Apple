package me.rerere.rikkahub.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.ui.components.richtext.copyTextForClipboard
import me.rerere.rikkahub.ui.components.richtext.copyableTextParts
import me.rerere.rikkahub.ui.components.richtext.usageSummaryText
import me.rerere.rikkahub.shared.core.provider.OpenAiCompatibleModelDiscovery
import me.rerere.rikkahub.shared.core.provider.OpenAiCompatibleProfile
import me.rerere.rikkahub.shared.core.security.CredentialVault

@Composable
internal fun StreamingMessageText(text: String, latexRenderingEnabled: Boolean = true) {
    SelectionContainer {
        ChatMarkdown(content = text, enableLatexRendering = latexRenderingEnabled)
    }
}

/** Copies the visible message text verbatim, preserving Markdown source and excluding reasoning. */
@Composable
internal fun ChatMessageCopyAction(message: ChatMessage) {
    val clipboard = LocalClipboardManager.current
    val messageText = message.copyTextForClipboard()
    var showSheet by remember { mutableStateOf(false) }
    TextButton(onClick = { showSheet = true }) { Text("选择并复制") }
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
                                showSheet = false
                            },
                        ) { Text("复制全部") }
                        TextButton(onClick = { showSheet = false }) { Text("关闭") }
                    }
                }
                val textParts = message.copyableTextParts()
                if (textParts.isEmpty()) {
                    Text(
                        "没有可复制的文本内容",
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                } else {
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
}

/** Shows only usage reported by the provider and duration recorded by the generation session. */
@Composable
internal fun ChatMessageUsageSummary(message: ChatMessage) {
    val summary = message.usageSummaryText() ?: return
    Text(summary, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun ModelPicker(
    client: HttpClient,
    vault: CredentialVault,
    profile: OpenAiCompatibleProfile,
    enabled: Boolean,
    onSelected: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var notice by remember { mutableStateOf<String?>(null) }
    TextButton(enabled = enabled && !loading, onClick = {
        loading = true
        models = emptyList()
        notice = null
        scope.launch {
            try {
                models = OpenAiCompatibleModelDiscovery(client, vault).discover(profile).map { it.id }.distinct()
                if (models.isEmpty()) notice = "未返回模型，可手动填写模型 ID。"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notice = "无法获取模型，请检查已保存的地址和密钥，或手动填写模型 ID。"
            } finally {
                loading = false
            }
        }
    }) { Text(if (loading) "正在获取模型…" else "获取可用模型") }
    notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    if (models.isNotEmpty()) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 200.dp)) {
            items(models, key = { it }) { id ->
                TextButton(enabled = enabled, onClick = {
                    onSelected(id)
                    models = emptyList()
                }) { Text(id) }
            }
        }
    }
}
