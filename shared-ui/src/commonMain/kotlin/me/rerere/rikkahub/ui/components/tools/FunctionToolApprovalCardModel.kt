package me.rerere.rikkahub.ui.components.tools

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

private fun prettyPrintJson(source: String): String = runCatching {
    val parsed = Json.parseToJsonElement(source)
    Json { prettyPrint = true; prettyPrintIndent = "  " }.encodeToString(JsonElement.serializer(), parsed)
}.getOrElse { source }
