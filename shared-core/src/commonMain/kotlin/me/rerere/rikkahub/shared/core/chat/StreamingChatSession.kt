package me.rerere.rikkahub.shared.core.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import me.rerere.rikkahub.shared.core.provider.ChatStreamEvent
import me.rerere.rikkahub.shared.core.provider.ChatStreamTransport
import me.rerere.rikkahub.shared.core.provider.ProviderHttpException
import me.rerere.rikkahub.shared.core.provider.ProviderRequestException
import me.rerere.rikkahub.shared.core.tools.FunctionToolRegistry
import me.rerere.rikkahub.shared.core.tools.ToolExecutionResult
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

data class ChatSessionSnapshot(
    val conversation: ChatConversation,
    val isGenerating: Boolean = false,
    val errorMessage: String? = null,
    val wasStopped: Boolean = false,
)

/**
 * Owns one conversation's send, regenerate, stream update, cancellation, and error lifecycle.
 * Provider-specific request construction stays behind [ChatStreamTransport].
 */
@OptIn(ExperimentalUuidApi::class)
class StreamingChatSession(
    initialConversation: ChatConversation,
    private val scope: CoroutineScope,
    private val transport: ChatStreamTransport,
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val newId: () -> String = { Uuid.random().toString() },
    private val toolRegistry: FunctionToolRegistry? = null,
    private val maxToolRounds: Int = 4,
) {
    init { require(maxToolRounds > 0) { "Maximum tool rounds must be positive" } }

    private val mutableSnapshot = MutableStateFlow(ChatSessionSnapshot(initialConversation))
    private val generationMutex = Mutex()
    private var activeGeneration: Job? = null

    val snapshot: StateFlow<ChatSessionSnapshot> = mutableSnapshot.asStateFlow()

    /** Updates conversation settings without replacing the current message tree. */
    fun updateConfig(config: ConversationConfig?): Boolean {
        if (mutableSnapshot.value.isGenerating) return false
        mutableSnapshot.update { state ->
            if (state.isGenerating) state else state.copy(conversation = state.conversation.copy(config = config))
        }
        return !mutableSnapshot.value.isGenerating
    }

    /** Selects a message alternative while preserving the rest of the conversation tree. */
    fun selectBranch(nodeId: String, index: Int): Boolean {
        if (mutableSnapshot.value.isGenerating) return false
        return runCatching {
            mutableSnapshot.update { state ->
                if (state.isGenerating) state else state.copy(
                    conversation = state.conversation.selectBranch(nodeId, index, nowMillis()),
                )
            }
            !mutableSnapshot.value.isGenerating
        }.getOrDefault(false)
    }

    /** Returns null when the input is empty or another generation already owns the session. */
    fun send(parts: List<ChatPart>): Job? {
        if (parts.isEmpty() || mutableSnapshot.value.isGenerating || !generationMutex.tryLock()) return null
        return launchGeneration {
            val now = nowMillis()
            val current = mutableSnapshot.value.conversation
            val user = ChatMessage(role = ChatRole.USER, parts = parts, createdAtEpochMillis = now)
            val userNodeId = newId()
            val assistantNodeId = newId()
            val assistant = newAssistantMessage(current, now)
            val updated = current
                .append(user, userNodeId, now)
                .append(assistant, assistantNodeId, now)
            PreparedGeneration(updated, assistantNodeId, assistant, updated.selectedMessages.dropLast(1))
        }
    }

    /** Creates another answer alternative at the final assistant node. */
    fun regenerateLastAnswer(): Job? {
        if (mutableSnapshot.value.isGenerating || !generationMutex.tryLock()) return null
        return launchGeneration {
            val current = mutableSnapshot.value.conversation
            val node = current.nodes.lastOrNull() ?: return@launchGeneration null
            if (node.selected?.role != ChatRole.ASSISTANT) return@launchGeneration null
            val now = nowMillis()
            val assistant = newAssistantMessage(current, now)
            val updated = current.upsert(node.id, assistant, now)
            PreparedGeneration(updated, node.id, assistant, updated.selectedMessages.dropLast(1))
        }
    }

    /** Cancels the active request; the partial answer is kept in conversation history. */
    fun stop() {
        activeGeneration?.cancel()
    }

    private fun launchGeneration(prepare: () -> PreparedGeneration?): Job = scope.launch {
        activeGeneration = currentCoroutineContext()[Job]
        try {
            val prepared = prepare()
            if (prepared == null) {
                mutableSnapshot.update { it.copy(errorMessage = "There is no assistant answer to regenerate.") }
                return@launch
            }
            runGeneration(prepared)
        } finally {
            activeGeneration = null
            generationMutex.unlock()
        }
    }

    private suspend fun runGeneration(prepared: PreparedGeneration) {
        var conversation = prepared.conversation
        var assistant = prepared.assistant
        var nodeId = prepared.nodeId
        var contextMessages = prepared.contextMessages
        val startedAt = nowMillis()
        var usage: ChatUsage? = null
        var errorMessage: String? = null
        var stopped = false
        var toolRounds = 0
        mutableSnapshot.value = ChatSessionSnapshot(conversation, isGenerating = true)

        try {
            while (true) {
                val toolCalls = linkedMapOf<Int, ToolCallBuffer>()
                transport.stream(conversation, contextMessages).collect { event ->
                    val now = nowMillis()
                    when (event) {
                        is ChatStreamEvent.TextDelta -> assistant = assistant.appendText(event.text)
                        is ChatStreamEvent.ReasoningDelta -> assistant = assistant.appendReasoning(event.text)
                        is ChatStreamEvent.Usage -> {
                            usage = event.usage
                            assistant = assistant.copy(usage = usage)
                        }
                        is ChatStreamEvent.ToolCallDelta -> {
                            val previous = toolCalls[event.index] ?: ToolCallBuffer()
                            toolCalls[event.index] = previous.copy(
                                callId = event.callId ?: previous.callId,
                                name = previous.name + event.name.orEmpty(),
                                arguments = previous.arguments + event.arguments,
                            )
                        }
                        is ChatStreamEvent.Finished -> Unit
                    }
                    conversation = conversation.upsert(nodeId, assistant, now)
                    mutableSnapshot.value = ChatSessionSnapshot(conversation, isGenerating = true)
                }

                if (toolCalls.isEmpty()) break
                val pendingTools = toolCalls.toList().sortedBy { it.first }.map { (_, call) ->
                    ChatPart.Tool(
                        callId = call.callId.orEmpty(),
                        name = call.name,
                        inputJson = call.arguments,
                        approval = ToolApproval.PENDING,
                    )
                }
                val registeredTools = toolRegistry
                if (registeredTools == null) {
                    assistant = assistant.copy(parts = assistant.parts + pendingTools)
                    conversation = conversation.upsert(nodeId, assistant, nowMillis())
                    break
                }
                if (toolRounds >= maxToolRounds) {
                    errorMessage = "The tool execution limit was reached."
                    assistant = assistant.copy(parts = assistant.parts + pendingTools)
                    conversation = conversation.upsert(nodeId, assistant, nowMillis())
                    break
                }
                val completedTools = toolCalls.toList().sortedBy { it.first }.map { (_, call) ->
                    val pending = ChatPart.Tool(
                        callId = call.callId.orEmpty(),
                        name = call.name,
                        inputJson = call.arguments,
                        approval = ToolApproval.PENDING,
                    )
                    when (val execution = registeredTools.execute(pending)) {
                        is ToolExecutionResult.Success -> pending.copy(output = execution.outputJson, approval = ToolApproval.AUTO)
                        is ToolExecutionResult.Rejected -> pending.copy(
                            output = "{\"error\":\"tool_not_executed\"}",
                            approval = ToolApproval.DENIED,
                        )
                    }
                }
                assistant = assistant.copy(parts = assistant.parts + completedTools)
                conversation = conversation.upsert(nodeId, assistant, nowMillis())
                completedTools.forEach { tool ->
                    if (tool.callId.isBlank()) return@forEach
                    val toolMessage = ChatMessage(
                        role = ChatRole.TOOL,
                        parts = listOf(ChatPart.Text(tool.output.orEmpty())),
                        createdAtEpochMillis = nowMillis(),
                        toolCallId = tool.callId,
                    )
                    conversation = conversation.append(toolMessage, newId(), nowMillis())
                }
                assistant = newAssistantMessage(conversation, nowMillis())
                nodeId = newId()
                conversation = conversation.append(assistant, nodeId, nowMillis())
                contextMessages = conversation.selectedMessages.dropLast(1)
                mutableSnapshot.value = ChatSessionSnapshot(conversation, isGenerating = true)
                toolRounds++
            }
        } catch (cancelled: CancellationException) {
            stopped = true
            throw cancelled
        } catch (failure: ProviderHttpException) {
            errorMessage = "Provider request failed (HTTP ${failure.statusCode})."
        } catch (failure: ProviderRequestException) {
            errorMessage = failure.message ?: "Provider request could not be prepared."
        } catch (_: Exception) {
            // Keep network/library exception text out of persisted UI state; it may contain request data.
            errorMessage = "Provider request failed. Check the connection and provider settings."
        } finally {
            val finishedAt = nowMillis()
            val finishedAssistant = assistant.finish(finishedAt)
            val finalAssistant = finishedAssistant.copy(
                usage = usage,
                generationTimeMillis = (finishedAt - startedAt).coerceAtLeast(0),
            )
            conversation = conversation.upsert(nodeId, finalAssistant, finishedAt)
            mutableSnapshot.value = ChatSessionSnapshot(
                conversation = conversation,
                errorMessage = errorMessage,
                wasStopped = stopped,
            )
        }
    }

    private fun newAssistantMessage(conversation: ChatConversation, now: Long): ChatMessage = ChatMessage(
        id = newId(),
        role = ChatRole.ASSISTANT,
        parts = emptyList(),
        createdAtEpochMillis = now,
        providerId = conversation.config?.providerId,
        modelId = conversation.config?.modelId,
        modelNameSnapshot = conversation.config?.modelNameSnapshot,
    )

    private data class PreparedGeneration(
        val conversation: ChatConversation,
        val nodeId: String,
        val assistant: ChatMessage,
        val contextMessages: List<ChatMessage>,
    )

    private data class ToolCallBuffer(
        val callId: String? = null,
        val name: String = "",
        val arguments: String = "",
    )
}
