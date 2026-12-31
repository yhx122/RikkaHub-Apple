package me.rerere.rikkahub.shared.core.tools

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.provider.OpenAiToolDefinition

/** Maximum serialized tool-result size, measured in Kotlin String characters. */
internal const val MAX_TOOL_RESULT_CHARS = 128 * 1024
private const val OVERSIZED_TOOL_RESULT_JSON = "{\"error\":\"tool_result_too_large\"}"

/** A named, explicitly registered function. Handler arguments are validated JSON objects. */
data class RegisteredFunctionTool(
    val definition: OpenAiToolDefinition,
    /** Returns true when this call must wait for a separate user decision. */
    val requiresApproval: (JsonObject) -> Boolean = { false },
    val execute: suspend (JsonObject) -> JsonObject,
)

enum class ToolExecutionProblem { INVALID_CALL_ID, UNKNOWN_TOOL, INVALID_ARGUMENTS, HANDLER_FAILED, USER_DENIED }

sealed interface ToolExecutionResult {
    data class Success(val callId: String, val name: String, val outputJson: String) : ToolExecutionResult
    data class AwaitingApproval(val callId: String, val name: String) : ToolExecutionResult
    data class Rejected(val problem: ToolExecutionProblem) : ToolExecutionResult
}

sealed interface ToolExecutionPlan {
    val call: ChatPart.Tool

    class Automatic internal constructor(
        override val call: ChatPart.Tool,
        internal val tool: RegisteredFunctionTool,
        internal val arguments: JsonObject,
    ) : ToolExecutionPlan

    class RequiresApproval internal constructor(
        override val call: ChatPart.Tool,
        internal val tool: RegisteredFunctionTool,
        internal val arguments: JsonObject,
    ) : ToolExecutionPlan

    class Rejected internal constructor(
        override val call: ChatPart.Tool,
        val problem: ToolExecutionProblem,
    ) : ToolExecutionPlan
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

    fun prepare(call: ChatPart.Tool): ToolExecutionPlan {
        if (call.callId.isBlank()) return ToolExecutionPlan.Rejected(call, ToolExecutionProblem.INVALID_CALL_ID)
        val tool = toolsByName[call.name] ?: return ToolExecutionPlan.Rejected(call, ToolExecutionProblem.UNKNOWN_TOOL)
        val arguments = runCatching { json.parseToJsonElement(call.inputJson).jsonObject }.getOrNull()
            ?: return ToolExecutionPlan.Rejected(call, ToolExecutionProblem.INVALID_ARGUMENTS)
        val plan = if (runCatching { tool.requiresApproval(arguments) }.getOrDefault(true)) {
            ToolExecutionPlan.RequiresApproval(call, tool, arguments)
        } else {
            ToolExecutionPlan.Automatic(call, tool, arguments)
        }
        return plan
    }

    suspend fun execute(call: ChatPart.Tool): ToolExecutionResult = execute(prepare(call))

    suspend fun execute(plan: ToolExecutionPlan, approved: Boolean? = null): ToolExecutionResult {
        if (plan is ToolExecutionPlan.Rejected) return ToolExecutionResult.Rejected(plan.problem)
        if (plan is ToolExecutionPlan.RequiresApproval) {
            when (approved) {
                null -> return ToolExecutionResult.AwaitingApproval(plan.call.callId, plan.call.name)
                false -> return ToolExecutionResult.Rejected(ToolExecutionProblem.USER_DENIED)
                true -> Unit
            }
        }
        val (call, tool, arguments) = when (plan) {
            is ToolExecutionPlan.Automatic -> Triple(plan.call, plan.tool, plan.arguments)
            is ToolExecutionPlan.RequiresApproval -> Triple(plan.call, plan.tool, plan.arguments)
            is ToolExecutionPlan.Rejected -> error("Rejected plan was handled above")
        }
        val output = try {
            tool.execute(arguments)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return ToolExecutionResult.Rejected(ToolExecutionProblem.HANDLER_FAILED)
        }
        val serializedOutput = json.encodeToString(JsonObject.serializer(), output)
        return ToolExecutionResult.Success(
            callId = call.callId,
            name = call.name,
            outputJson = if (serializedOutput.length <= MAX_TOOL_RESULT_CHARS) {
                serializedOutput
            } else {
                OVERSIZED_TOOL_RESULT_JSON
            },
        )
    }
}
