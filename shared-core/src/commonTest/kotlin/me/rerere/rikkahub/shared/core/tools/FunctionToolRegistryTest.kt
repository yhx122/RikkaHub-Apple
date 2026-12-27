package me.rerere.rikkahub.shared.core.tools

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.provider.OpenAiToolDefinition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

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
}
