package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.shared.core.chat.ConversationConfig
import me.rerere.rikkahub.shared.core.chat.ReasoningLevel

internal fun ConversationConfig.withReasoningLevel(level: ReasoningLevel): ConversationConfig =
    copy(reasoningLevel = level, reasoningEnabled = null)

@Composable
internal fun ReasoningLevelPicker(
    level: ReasoningLevel,
    enabled: Boolean,
    onSelected: (ReasoningLevel) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("推理强度")
        androidx.compose.foundation.layout.Box {
            TextButton(enabled = enabled, onClick = { expanded = true }) {
                Text(level.label())
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                ReasoningLevel.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label()) },
                        enabled = enabled,
                        onClick = {
                            expanded = false
                            onSelected(option)
                        },
                    )
                }
            }
        }
    }
}

private fun ReasoningLevel.label(): String = when (this) {
    ReasoningLevel.OFF -> "关闭"
    ReasoningLevel.AUTO -> "自动"
    ReasoningLevel.LOW -> "低"
    ReasoningLevel.MEDIUM -> "中"
    ReasoningLevel.HIGH -> "高"
    ReasoningLevel.XHIGH -> "极高"
    ReasoningLevel.MAX -> "最大"
}
