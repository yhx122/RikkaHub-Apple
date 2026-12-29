package me.rerere.rikkahub.shared.core.tools

import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.provider.OpenAiToolDefinition

/** A model decision for one step of an agent task. */
sealed interface AgentStep {
    data class CallTools(val calls: List<ChatPart.Tool>) : AgentStep {
        init { require(calls.isNotEmpty()) { "An agent tool step must contain at least one call" } }
    }

    data class Complete(val answer: String) : AgentStep
}

/** Supplies the next model decision from the task and results of previous tool calls. */
fun interface AgentStepProvider {
    suspend fun nextStep(task: String, toolDefinitions: List<OpenAiToolDefinition>, results: List<ToolExecutionResult>): AgentStep
}

sealed interface AgentTaskResult {
    data class Completed(val answer: String, val toolResults: List<ToolExecutionResult>, val rounds: Int) : AgentTaskResult
    data class AwaitingApproval(
        val call: ChatPart.Tool,
        val completedToolResults: List<ToolExecutionResult>,
        val rounds: Int,
    ) : AgentTaskResult
    data class RoundLimitReached(val toolResults: List<ToolExecutionResult>, val rounds: Int) : AgentTaskResult
}

/**
 * Runs model/tool/model cycles for an autonomous task. Tool names remain allowlisted by
 * [FunctionToolRegistry], and approval-required calls stop unless an explicit decision callback
 * approves or denies them. Coroutine cancellation is allowed to propagate through the loop.
 */
class AgentTaskCoordinator(
    private val registry: FunctionToolRegistry,
    private val stepProvider: AgentStepProvider,
    private val maxRounds: Int = 8,
    private val decideApproval: suspend (ToolExecutionPlan.RequiresApproval) -> Boolean? = { null },
) {
    init { require(maxRounds > 0) { "Maximum agent rounds must be positive" } }

    suspend fun run(task: String): AgentTaskResult {
        require(task.isNotBlank()) { "Agent task must not be blank" }
        val results = mutableListOf<ToolExecutionResult>()
        var rounds = 0
        while (rounds < maxRounds) {
            val step = stepProvider.nextStep(task, registry.definitions, results.toList())
            rounds++
            when (step) {
                is AgentStep.Complete -> return AgentTaskResult.Completed(step.answer, results.toList(), rounds)
                is AgentStep.CallTools -> {
                    for (call in step.calls) {
                        val plan = registry.prepare(call)
                        val outcome = if (plan is ToolExecutionPlan.RequiresApproval) {
                            val approved = decideApproval(plan)
                                ?: return AgentTaskResult.AwaitingApproval(call, results.toList(), rounds)
                            registry.execute(plan, approved)
                        } else {
                            registry.execute(plan)
                        }
                        results += outcome
                    }
                }
            }
        }
        return AgentTaskResult.RoundLimitReached(results.toList(), rounds)
    }
}
