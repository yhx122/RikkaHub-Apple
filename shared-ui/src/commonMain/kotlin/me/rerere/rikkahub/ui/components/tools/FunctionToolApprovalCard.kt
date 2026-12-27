package me.rerere.rikkahub.ui.components.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.SelectionContainer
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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ToolApproval

data class FunctionToolApprovalCardModel(
    val callId: String,
    val toolName: String,
    val readableInput: String,
    val statusLabel: String,
    val showDecisionButtons: Boolean,
    val decisionButtonsEnabled: Boolean,
) {
    companion object {
        fun from(tool: ChatPart.Tool, isGenerating: Boolean): FunctionToolApprovalCardModel {
            val status = when (tool.approval) {
                ToolApproval.PENDING -> "等待审批"
                ToolApproval.APPROVED -> "已批准"
                ToolApproval.DENIED -> "已拒绝"
                ToolApproval.AUTO -> "自动执行"
            }
            val pending = tool.approval == ToolApproval.PENDING
            return FunctionToolApprovalCardModel(
                callId = tool.callId,
                toolName = tool.name,
                readableInput = prettyPrintJson(tool.inputJson),
                statusLabel = status,
                showDecisionButtons = pending,
                decisionButtonsEnabled = pending && !isGenerating,
            )
        }
    }
}

@Composable
fun FunctionToolApprovalCard(
    tool: ChatPart.Tool,
    isGenerating: Boolean,
    onDecision: (callId: String, approved: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val model = FunctionToolApprovalCardModel.from(tool, isGenerating)
    Card(modifier = modifier.fillMaxWidth().semantics { stateDescription = model.statusLabel }) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("工具调用：${model.toolName}", style = MaterialTheme.typography.titleSmall)
            Text("输入参数", style = MaterialTheme.typography.labelMedium)
            SelectionContainer {
                Text(model.readableInput, style = MaterialTheme.typography.bodySmall)
            }
            Text(model.statusLabel, style = MaterialTheme.typography.labelMedium)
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

private fun prettyPrintJson(source: String): String = runCatching {
    val parsed = Json.parseToJsonElement(source)
    Json { prettyPrint = true; prettyPrintIndent = "  " }.encodeToString(JsonElement.serializer(), parsed)
}.getOrElse { source }
