package me.rerere.rikkahub.ui.components.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.shared.core.chat.ChatPart

@Composable
fun FunctionToolApprovalCard(
    tool: ChatPart.Tool,
    isGenerating: Boolean,
    isToolAvailable: Boolean = true,
    onDecision: (callId: String, approved: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val model = FunctionToolApprovalCardModel.from(tool, isGenerating, isToolAvailable)
    Card(modifier = modifier.fillMaxWidth().semantics { stateDescription = model.statusLabel }) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("工具调用：${model.toolName}", style = MaterialTheme.typography.titleSmall)
            Text("输入参数", style = MaterialTheme.typography.labelMedium)
            SelectionContainer {
                Text(model.readableInput, style = MaterialTheme.typography.bodySmall)
            }
            Text(model.statusLabel, style = MaterialTheme.typography.labelMedium)
            model.readableOutput?.let { output ->
                Text(model.outputLabel ?: "工具结果", style = MaterialTheme.typography.labelMedium)
                SelectionContainer {
                    Text(output, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (model.showDecisionButtons) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        enabled = model.decisionButtonsEnabled,
                        onClick = { onDecision(model.callId, true) },
                    ) { Text("批准") }
                    OutlinedButton(
                        enabled = model.decisionButtonsEnabled,
                        onClick = { onDecision(model.callId, false) },
                    ) { Text("拒绝") }
                }
            }
        }
    }
}
