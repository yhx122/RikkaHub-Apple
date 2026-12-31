package me.rerere.rikkahub.shared.core.tools

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.provider.OpenAiToolDefinition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertFailsWith

class FunctionToolRegistryTest {
    @Test
    fun dispatchesOnlyToMatchingRegisteredNameAndPreservesCallId() = runTest {
        val calls = mutableListOf<String>()
        val registry = FunctionToolRegistry(
            listOf(
                RegisteredFunctionTool(OpenAiToolDefinition("echo", "Echo input", "{\"type\":\"object\"}")) { args ->
                    calls += "echo"
                    JsonObject(mapOf("value" to args.getValue("value")))
                },
                RegisteredFunctionTool(OpenAiToolDefinition("count", "Count items", "{\"type\":\"object\"}")) { args ->
                    calls += "count"
                    JsonObject(mapOf("count" to args.getValue("items")))
                },
            ),
        )
        val result = registry.execute(ChatPart.Tool("call-1", "count", "{\"items\":3}"))

        assertEquals(listOf("count"), calls)
        val success = assertIs<ToolExecutionResult.Success>(result)
        assertEquals("call-1", success.callId)
        assertEquals("count", success.name)
        assertEquals("3", kotlinx.serialization.json.Json.parseToJsonElement(success.outputJson).jsonObject["count"]!!.jsonPrimitive.content)
    }

    @Test
    fun unknownNameInvalidArgumentsAndHandlerFailureReturnContentFreeRejections() = runTest {
        var calls = 0
        val registry = FunctionToolRegistry(
            listOf(RegisteredFunctionTool(OpenAiToolDefinition("safe", "Safe", "{\"type\":\"object\"}")) {
                calls++
                error("private handler error")
            }),
        )

        assertEquals(
            ToolExecutionResult.Rejected(ToolExecutionProblem.UNKNOWN_TOOL),
            registry.execute(ChatPart.Tool("call-x", "unknown", "{}")),
        )
        assertEquals(
            ToolExecutionResult.Rejected(ToolExecutionProblem.INVALID_ARGUMENTS),
            registry.execute(ChatPart.Tool("call-y", "safe", "not json")),
        )
        assertEquals(
            ToolExecutionResult.Rejected(ToolExecutionProblem.HANDLER_FAILED),
            registry.execute(ChatPart.Tool("call-z", "safe", "{}")),
        )
        assertEquals(1, calls)
    }

    @Test
    fun approvalRequiredToolDoesNotRunUntilApprovedAndDenialIsTerminal() = runTest {
        var calls = 0
        val registry = FunctionToolRegistry(
            listOf(
                RegisteredFunctionTool(
                    definition = OpenAiToolDefinition("write", "Write data", "{\"type\":\"object\"}"),
                    requiresApproval = { args -> args["confirm"]?.jsonPrimitive?.content == "true" },
                ) { calls++; JsonObject(emptyMap()) },
            ),
        )
        val plan = registry.prepare(ChatPart.Tool("call-approval", "write", "{\"confirm\":true}"))
        assertIs<ToolExecutionPlan.RequiresApproval>(plan)
        assertIs<ToolExecutionResult.AwaitingApproval>(registry.execute(plan))
        assertEquals(0, calls)

        assertEquals(ToolExecutionResult.Rejected(ToolExecutionProblem.USER_DENIED), registry.execute(plan, approved = false))
        assertEquals(0, calls)
        assertIs<ToolExecutionResult.Success>(registry.execute(plan, approved = true))
        assertEquals(1, calls)

        val automatic = registry.prepare(ChatPart.Tool("call-auto", "write", "{\"confirm\":false}"))
        assertIs<ToolExecutionPlan.Automatic>(automatic)
        assertIs<ToolExecutionResult.Success>(registry.execute(automatic))
        assertEquals(2, calls)
    }

    @Test
    fun handlerCancellationPropagates() = runTest {
        val registry = FunctionToolRegistry(
            listOf(
                RegisteredFunctionTool(OpenAiToolDefinition("cancel", "Cancel", "{\"type\":\"object\"}")) {
                    throw CancellationException("cancelled")
                },
            ),
        )
        assertFailsWith<CancellationException> {
            registry.execute(ChatPart.Tool("call-cancel", "cancel", "{}"))
        }
    }

    @Test
    fun oversizedSerializedResultBecomesBoundedJsonErrorAndRemainsCompleted() = runTest {
        val registry = FunctionToolRegistry(
            listOf(
                RegisteredFunctionTool(OpenAiToolDefinition("large", "Large result", "{\"type\":\"object\"}")) {
                    JsonObject(mapOf("value" to JsonPrimitive("x".repeat(MAX_TOOL_RESULT_CHARS))))
                },
            ),
        )

        val success = assertIs<ToolExecutionResult.Success>(
            registry.execute(ChatPart.Tool("call-large", "large", "{}")),
        )
        assertEquals("call-large", success.callId)
        assertEquals("large", success.name)
        assertEquals("{\"error\":\"tool_result_too_large\"}", success.outputJson)
        assertEquals(
            "tool_result_too_large",
            Json.parseToJsonElement(success.outputJson).jsonObject["error"]!!.jsonPrimitive.content,
        )
        assertEquals(true, success.outputJson.length <= MAX_TOOL_RESULT_CHARS)
    }
}
