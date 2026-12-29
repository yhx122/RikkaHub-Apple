package me.rerere.rikkahub.shared.core.tools

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.provider.OpenAiToolDefinition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class AgentTaskCoordinatorTest {
    private val definition = OpenAiToolDefinition("lookup", "Look up a value", "{\"type\":\"object\"}")

    @Test
    fun runsMultipleToolRoundsAndReturnsFinalAnswer() = runTest {
        val seenResults = mutableListOf<Int>()
        val coordinator = AgentTaskCoordinator(
            FunctionToolRegistry(listOf(RegisteredFunctionTool(definition) { args ->
                JsonObject(mapOf("value" to JsonPrimitive(args.getValue("value").content.toInt() + 1)))
            })),
            AgentStepProvider { _, _, results ->
                seenResults += results.size
                if (results.size < 2) AgentStep.CallTools(listOf(call("call-${results.size}", results.size)))
                else AgentStep.Complete("done")
            },
        )

        val result = assertIs<AgentTaskResult.Completed>(coordinator.run("compute"))
        assertEquals("done", result.answer)
        assertEquals(3, result.rounds)
        assertEquals(listOf(0, 1, 2), seenResults)
        assertEquals(2, result.toolResults.size)
    }

    @Test
    fun stopsWithoutExecutingToolWhenApprovalIsNotGranted() = runTest {
        var executions = 0
        val guarded = RegisteredFunctionTool(definition, requiresApproval = { true }) { executions++; JsonObject(emptyMap()) }
        val result = AgentTaskCoordinator(
            FunctionToolRegistry(listOf(guarded)),
            AgentStepProvider { _, _, _ -> AgentStep.CallTools(listOf(call("needs-approval", 0))) },
        ).run("write")

        assertIs<AgentTaskResult.AwaitingApproval>(result)
        assertEquals(0, executions)
        assertEquals("needs-approval", result.call.callId)
    }

    @Test
    fun explicitDenialIsReturnedToModelAndCanComplete() = runTest {
        val coordinator = AgentTaskCoordinator(
            FunctionToolRegistry(listOf(RegisteredFunctionTool(definition, requiresApproval = { true }) { error("must not execute") })),
            AgentStepProvider { _, _, results ->
                if (results.isEmpty()) AgentStep.CallTools(listOf(call("denied", 0))) else AgentStep.Complete("denied safely")
            },
            decideApproval = { false },
        )

        val result = assertIs<AgentTaskResult.Completed>(coordinator.run("write"))
        assertEquals(ToolExecutionResult.Rejected(ToolExecutionProblem.USER_DENIED), result.toolResults.single())
        assertEquals("denied safely", result.answer)
    }

    @Test
    fun stopsAtRoundLimitAndPropagatesCancellation() = runTest {
        val continuing = AgentTaskCoordinator(
            FunctionToolRegistry(listOf(RegisteredFunctionTool(definition) { JsonObject(emptyMap()) })),
            AgentStepProvider { _, _, _ -> AgentStep.CallTools(listOf(call("loop", 0))) },
            maxRounds = 2,
        )
        assertEquals(2, assertIs<AgentTaskResult.RoundLimitReached>(continuing.run("loop")).rounds)

        val cancelled = AgentTaskCoordinator(
            FunctionToolRegistry(emptyList()),
            AgentStepProvider { _, _, _ -> throw CancellationException("stop") },
        )
        assertFailsWith<CancellationException> { cancelled.run("stop") }
    }

    private fun call(id: String, value: Int) = ChatPart.Tool(id, "lookup", "{\"value\":$value}")
}
