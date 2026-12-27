package me.rerere.rikkahub.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.rerere.rikkahub.shared.core.provider.OpenAiCompatibleModelDiscovery
import me.rerere.rikkahub.shared.core.provider.OpenAiCompatibleProfile
import me.rerere.rikkahub.shared.core.security.CredentialVault
import me.rerere.rikkahub.ui.components.richtext.MarkdownStreamSegment
import me.rerere.rikkahub.ui.components.richtext.segmentStreamingMarkdownCode

@Composable
internal fun StreamingMessageText(text: String) {
    val segments = remember(text) { segmentStreamingMarkdownCode(text) }
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            segments.forEach { segment ->
                when (segment) {
                    is MarkdownStreamSegment.Text -> Text(segment.content)
                    is MarkdownStreamSegment.Code -> Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(segment.language ?: "代码", style = MaterialTheme.typography.labelSmall)
                            Text(segment.content, modifier = Modifier.horizontalScroll(rememberScrollState()),
                                fontFamily = FontFamily.Monospace, softWrap = false)
                        }
                    }
                }
            }
        }
    }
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
