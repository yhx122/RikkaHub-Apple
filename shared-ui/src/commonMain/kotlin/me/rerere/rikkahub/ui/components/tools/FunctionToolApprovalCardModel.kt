package me.rerere.rikkahub.ui.components.tools

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ToolApproval

private val prettyPrintFormat = Json { prettyPrint = true; prettyPrintIndent = "  " }

data class FunctionToolApprovalCardModel(
    val callId: String,
    val toolName: String,
    val readableInput: String,
    val outputLabel: String?,
    val readableOutput: String?,
    val statusLabel: String,
    val showDecisionButtons: Boolean,
    val decisionButtonsEnabled: Boolean,
) {
    companion object {
        fun from(
            tool: ChatPart.Tool,
            isGenerating: Boolean,
            isToolAvailable: Boolean = true,
        ): FunctionToolApprovalCardModel {
            val status = when (tool.approval) {
                ToolApproval.PENDING -> if (isToolAvailable) "等待审批" else "等待工具可用"
                ToolApproval.APPROVED -> when {
                    !isToolAvailable && tool.output == null -> "已批准 · 等待工具可用"
                    tool.output.isInterruptedToolResult() -> "执行中断 · 结果不确定"
                    tool.output != null -> "已批准 · 已完成"
                    isGenerating -> "已批准 · 执行中"
                    else -> "已批准 · 未返回结果"
                }
                ToolApproval.DENIED -> if (tool.output.isToolExecutionFailed()) "执行失败" else "已拒绝"
                ToolApproval.AUTO -> when {
                    !isToolAvailable && tool.output == null -> "等待工具可用"
                    tool.output.isInterruptedToolResult() -> "执行中断 · 结果不确定"
                    tool.output != null -> "自动执行 · 已完成"
                    isGenerating -> "自动执行 · 执行中"
                    else -> "自动执行 · 未返回结果"
                }
            }
            val pending = tool.approval == ToolApproval.PENDING
            return FunctionToolApprovalCardModel(
                callId = tool.callId,
                toolName = tool.name,
                readableInput = prettyPrintJson(tool.inputJson),
                outputLabel = tool.output?.let {
                    when {
                        it.isInterruptedToolResult() -> "恢复状态"
                        it.isToolExecutionFailed() -> "执行状态"
                        else -> "工具结果"
                    }
                },
                readableOutput = tool.output?.let {
                    when {
                        it.isInterruptedToolResult() ->
                            "执行期间任务被中断。操作可能已经完成；为避免重复副作用，应用没有自动重试。"
                        it.isToolExecutionFailed() -> "工具执行失败。模型可以根据此结果调整后续操作。"
                        it.isEmpty() -> "（工具返回了空结果）"
                        else -> it
                    }
                },
                statusLabel = status,
                showDecisionButtons = pending,
                decisionButtonsEnabled = pending && !isGenerating && isToolAvailable,
            )
        }
    }
}

private fun String?.isInterruptedToolResult(): Boolean = this?.let { output ->
    runCatching {
        (Json.parseToJsonElement(output) as? JsonObject)?.get("error")?.jsonPrimitive?.content ==
            "tool_execution_interrupted"
    }.getOrDefault(false)
} == true

private fun String?.isToolExecutionFailed(): Boolean = this?.let { output ->
    runCatching {
        (Json.parseToJsonElement(output) as? JsonObject)?.get("error")?.jsonPrimitive?.content ==
            "tool_execution_failed"
    }.getOrDefault(false)
} == true

private fun prettyPrintJson(source: String): String = runCatching {
    val parsed = Json.parseToJsonElement(source)
    prettyPrintFormat.encodeToString(JsonElement.serializer(), parsed)
}.getOrElse { source }
