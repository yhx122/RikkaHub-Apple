package me.rerere.rikkahub.shared.core.tools

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.provider.OpenAiToolDefinition

/** A named, explicitly registered function. Handler arguments are validated JSON objects. */
data class RegisteredFunctionTool(
    val definition: OpenAiToolDefinition,
    val execute: suspend (JsonObject) -> JsonObject,
)

enum class ToolExecutionProblem { INVALID_CALL_ID, UNKNOWN_TOOL, INVALID_ARGUMENTS, HANDLER_FAILED }

sealed interface ToolExecutionResult {
    data class Success(val callId: String, val name: String, val outputJson: String) : ToolExecutionResult
    data class Rejected(val problem: ToolExecutionProblem) : ToolExecutionResult
}

/** Deterministic allowlist router. It never evaluates names as code or runs arbitrary commands. */
class FunctionToolRegistry(
    tools: List<RegisteredFunctionTool>,
    private val json: Json = Json,
) {
    private val toolsByName = tools.associateBy { it.definition.name }

    init {
        require(tools.all { it.definition.name.isNotBlank() }) { "Registered tool names must not be blank" }
        require(toolsByName.size == tools.size) { "Registered tool names must be unique" }
    }

    val definitions: List<OpenAiToolDefinition>
        get() = toolsByName.values.map { it.definition }

    suspend fun execute(call: ChatPart.Tool): ToolExecutionResult {
        if (call.callId.isBlank()) return ToolExecutionResult.Rejected(ToolExecutionProblem.INVALID_CALL_ID)
        val tool = toolsByName[call.name] ?: return ToolExecutionResult.Rejected(ToolExecutionProblem.UNKNOWN_TOOL)
        val arguments = runCatching { json.parseToJsonElement(call.inputJson).jsonObject }.getOrNull()
            ?: return ToolExecutionResult.Rejected(ToolExecutionProblem.INVALID_ARGUMENTS)
        val output = try {
            tool.execute(arguments)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return ToolExecutionResult.Rejected(ToolExecutionProblem.HANDLER_FAILED)
        }
        return ToolExecutionResult.Success(
            callId = call.callId,
            name = call.name,
            outputJson = json.encodeToString(JsonObject.serializer(), output),
        )
    }
}
