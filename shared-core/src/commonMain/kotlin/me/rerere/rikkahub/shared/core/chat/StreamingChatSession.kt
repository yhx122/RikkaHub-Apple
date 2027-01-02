package me.rerere.rikkahub.shared.core.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
import me.rerere.rikkahub.shared.core.search.SearchFunctionTools
import me.rerere.rikkahub.shared.core.skills.SkillRepositoryUnavailableException
import me.rerere.rikkahub.shared.core.tools.FunctionToolRegistry
import me.rerere.rikkahub.shared.core.tools.ToolExecutionPlan
import me.rerere.rikkahub.shared.core.tools.ToolExecutionProblem
import me.rerere.rikkahub.shared.core.tools.ToolExecutionResult
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

data class ChatSessionSnapshot(
    val conversation: ChatConversation,
    val isGenerating: Boolean = false,
    val errorMessage: String? = null,
    val wasStopped: Boolean = false,
    val pendingToolCallIds: Set<String> = emptySet(),
    /** Calls persisted in the transcript whose tools are temporarily absent from the registry. */
    val unavailableToolCallIds: Set<String> = emptySet(),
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
    toolRegistry: FunctionToolRegistry? = null,
    private val maxToolRounds: Int? = null,
) {
    init { require(maxToolRounds == null || maxToolRounds > 0) { "Maximum tool rounds must be positive" } }

    private val mutableSnapshot = MutableStateFlow(ChatSessionSnapshot(initialConversation))
    private val generationMutex = Mutex()
    private var activeGeneration: Job? = null
    private var pendingToolBatch: PendingToolBatch? = null
    private var toolRegistry: FunctionToolRegistry? = toolRegistry

    init {
        restorePendingToolBatch(this.toolRegistry ?: FunctionToolRegistry(emptyList()))
    }

    /** Rebinds tools when assistant settings or service credentials change between turns. */
    fun updateToolRegistry(registry: FunctionToolRegistry?): Boolean {
        if (mutableSnapshot.value.isGenerating) return false
        if (pendingToolBatch?.let(::unavailableToolCallIds)?.isEmpty() == true) return false
        toolRegistry = registry
        restorePendingToolBatch(registry ?: FunctionToolRegistry(emptyList()))
        return true
    }

    /** Rebuilds an interrupted tool batch from the persisted assistant message after process death. */
    private fun restorePendingToolBatch(registry: FunctionToolRegistry) {
        val conversation = mutableSnapshot.value.conversation
        val candidate = conversation.nodes.indices.reversed().firstNotNullOfOrNull { nodeIndex ->
            val node = conversation.nodes[nodeIndex]
            val assistant = node.selected?.takeIf { it.role == ChatRole.ASSISTANT } ?: return@firstNotNullOfOrNull null
            val indexedTools = assistant.parts.withIndex().filter { it.value is ChatPart.Tool }
            if (indexedTools.isEmpty()) return@firstNotNullOfOrNull null
            val hasIncompleteExecution = indexedTools.any { (_, part) ->
                    val output = (part as ChatPart.Tool).output
                    output == null || output == TOOL_EXECUTION_INTERRUPTED_JSON
                }
            // Persisting the assistant result and appending its TOOL transcript entry are two
            // separate conversation updates. If the process dies between them, the final node
            // has a completed call but no result message; repair that boundary on restoration.
            val hasMissingTerminalResult = nodeIndex == conversation.nodes.lastIndex && indexedTools.any { (_, part) ->
                val tool = part as ChatPart.Tool
                tool.output != null && tool.callId.isNotBlank() && conversation.nodes.drop(nodeIndex + 1).none { next ->
                    next.selected?.let { it.role == ChatRole.TOOL && it.toolCallId == tool.callId } == true
                }
            }
            if (!hasIncompleteExecution && !hasMissingTerminalResult) {
                return@firstNotNullOfOrNull null
            }
            val plans = indexedTools.map { (_, part) ->
                val tool = part as ChatPart.Tool
                val plan = registry.prepare(tool)
                if (tool.approval == ToolApproval.PENDING && plan is ToolExecutionPlan.Automatic) {
                    ToolExecutionPlan.RequiresApproval(tool, plan.tool, plan.arguments)
                } else {
                    plan
                }
            }
            Triple(node.id, assistant, indexedTools.map { it.index } to plans)
        } ?: run {
            // If every result was persisted but the app died before creating the next assistant
            // node/provider request, the TOOL messages form the transcript tail. Resume only
            // that complete terminal batch; completedPlanIndices prevents executing its tools.
            val trailingToolNodes = conversation.nodes.asReversed().takeWhile { it.selected?.role == ChatRole.TOOL }
            if (trailingToolNodes.isEmpty()) return
            val assistantIndex = conversation.nodes.lastIndex - trailingToolNodes.size
            val node = conversation.nodes.getOrNull(assistantIndex) ?: return
            val assistant = node.selected?.takeIf { it.role == ChatRole.ASSISTANT } ?: return
            val indexedTools = assistant.parts.withIndex().filter { it.value is ChatPart.Tool }
            if (indexedTools.isEmpty() || indexedTools.any { (_, part) ->
                    val tool = part as ChatPart.Tool
                    tool.output == null || tool.callId.isBlank() ||
                        trailingToolNodes.none { it.selected?.toolCallId == tool.callId }
                }
            ) return
            val expectedIds = indexedTools.map { (_, part) -> (part as ChatPart.Tool).callId }.toSet()
            val resultIds = trailingToolNodes.mapNotNull { it.selected?.toolCallId }
            if (resultIds.size != indexedTools.size || resultIds.toSet() != expectedIds) return
            val plans = indexedTools.map { (_, part) ->
                val tool = part as ChatPart.Tool
                val plan = registry.prepare(tool)
                if (tool.approval == ToolApproval.PENDING && plan is ToolExecutionPlan.Automatic) {
                    ToolExecutionPlan.RequiresApproval(tool, plan.tool, plan.arguments)
                } else {
                    plan
                }
            }
            Triple(node.id, assistant, indexedTools.map { it.index } to plans)
        }

        val (nodeId, assistant, indexedPlans) = candidate
        val (toolPartIndices, plans) = indexedPlans
        val decisions = plans.mapNotNull { plan ->
            val tool = plan.call
            when (tool.approval) {
                ToolApproval.APPROVED -> tool.callId to true
                ToolApproval.DENIED -> tool.callId to false
                else -> null
            }
        }.toMap()
        val completedPlanIndices = plans.indices.filterTo(mutableSetOf()) { index ->
            val tool = assistant.parts[toolPartIndices[index]] as ChatPart.Tool
            tool.output != null
        }
        val restoredToolRounds = conversation.nodes.takeWhile { it.id != nodeId }.count { node ->
            node.selected?.parts?.any { it is ChatPart.Tool } == true
        } + 1 // The persisted assistant batch being restored already consumed one round.
        val batch = PendingToolBatch(
            nodeId = nodeId,
            assistant = assistant,
            plans = plans,
            toolPartIndices = toolPartIndices,
            toolRounds = restoredToolRounds,
            decisions = decisions,
            completedPlanIndices = completedPlanIndices,
        )
        pendingToolBatch = batch
        val pendingIds = plans.filterIsInstance<ToolExecutionPlan.RequiresApproval>()
            .map { it.call.callId }
            .filterNot(decisions::containsKey)
            .toSet()
        mutableSnapshot.value = mutableSnapshot.value.copy(
            pendingToolCallIds = pendingIds,
            unavailableToolCallIds = unavailableToolCallIds(batch),
        )
        if (pendingIds.isEmpty() && unavailableToolCallIds(batch).isEmpty()) launchPendingToolBatch(batch)
    }

    val snapshot: StateFlow<ChatSessionSnapshot> = mutableSnapshot.asStateFlow()

    /** True while a registered tool batch is waiting for one or more explicit user decisions. */
    val isAwaitingToolApproval: Boolean
        get() = pendingToolBatch?.let { batch ->
            batch.plans.filterIsInstance<ToolExecutionPlan.RequiresApproval>().any { it.call.callId !in batch.decisions }
        } == true

    /** True when a stopped tool batch has enough persisted approval decisions to continue safely. */
    val canResumeApprovedToolCalls: Boolean
        get() = pendingToolBatch?.let { batch ->
            !mutableSnapshot.value.isGenerating && unavailableToolCallIds(batch).isEmpty() &&
                batch.plans.filterIsInstance<ToolExecutionPlan.RequiresApproval>()
                .all { it.call.callId in batch.decisions }
        } == true

    /** Associates the recovery action with the one assistant message that owns the pending batch. */
    fun canResumeApprovedToolCalls(messageId: String): Boolean =
        pendingToolBatch?.nodeId == messageId && canResumeApprovedToolCalls

    /** Updates conversation settings without replacing the current message tree. */
    fun updateConfig(config: ConversationConfig?): Boolean {
        if (mutableSnapshot.value.isGenerating || pendingToolBatch != null) return false
        mutableSnapshot.update { state ->
            if (state.isGenerating) state else state.copy(conversation = state.conversation.copy(config = config))
        }
        return !mutableSnapshot.value.isGenerating
    }

    /** Selects a message alternative while preserving the rest of the conversation tree. */
    fun selectBranch(nodeId: String, index: Int): Boolean {
        if (mutableSnapshot.value.isGenerating || pendingToolBatch != null) return false
        return runCatching {
            mutableSnapshot.update { state ->
                if (state.isGenerating) state else state.copy(
                    conversation = state.conversation.selectBranch(nodeId, index, nowMillis()),
                )
            }
            !mutableSnapshot.value.isGenerating
        }.getOrDefault(false)
    }

    /** Updates one node's local favorite projection while preserving the session as source of truth. */
    fun setNodeFavorite(nodeId: String, favorite: Boolean): ChatConversation? {
        if (nodeId.isBlank() || mutableSnapshot.value.isGenerating || pendingToolBatch != null) return null
        val current = mutableSnapshot.value.conversation
        val nodeIndex = current.nodes.indexOfFirst { it.id == nodeId }
        if (nodeIndex < 0) return null
        val node = current.nodes[nodeIndex]
        val updatedNode = node.setFavorite(favorite)
        if (updatedNode === node) return current
        mutableSnapshot.update { state ->
            if (state.isGenerating) state else state.copy(
                conversation = state.conversation.copy(
                    nodes = state.conversation.nodes.toMutableList().also { it[nodeIndex] = updatedNode },
                ),
            )
        }
        return mutableSnapshot.value.conversation.takeIf { it.nodes.getOrNull(nodeIndex)?.id == nodeId }
    }

    /** Replaces a context checkpoint summary in place, preserving its message identity and marker. */
    fun editContextCheckpoint(messageId: String, parts: List<ChatPart>): Boolean {
        if (parts.isEmpty() || mutableSnapshot.value.isGenerating || pendingToolBatch != null) return false
        val conversation = mutableSnapshot.value.conversation
        val nodeIndex = conversation.nodes.indexOfFirst { node ->
            node.alternatives.any { it.id == messageId && it.isContextCheckpoint }
        }
        if (nodeIndex < 0) return false
        val node = conversation.nodes[nodeIndex]
        val messageIndex = node.alternatives.indexOfFirst { it.id == messageId && it.isContextCheckpoint }
        if (messageIndex < 0) return false
        val alternatives = node.alternatives.toMutableList().also { messages ->
            messages[messageIndex] = messages[messageIndex].copy(parts = parts)
        }
        mutableSnapshot.update { state ->
            if (state.isGenerating) state else state.copy(
                conversation = state.conversation.copy(
                    nodes = state.conversation.nodes.toMutableList().also { nodes ->
                        nodes[nodeIndex] = node.copy(alternatives = alternatives)
                    },
                    updatedAtEpochMillis = nowMillis(),
                ),
            )
        }
        return !mutableSnapshot.value.isGenerating
    }

    /** Creates a selected alternative for an existing user message without generating a reply. */
    fun editUserMessageAlternative(messageId: String, parts: List<ChatPart>): Boolean {
        if (parts.isEmpty() || mutableSnapshot.value.isGenerating || pendingToolBatch != null) return false
        val conversation = mutableSnapshot.value.conversation
        val node = conversation.nodes.firstOrNull { candidate -> candidate.alternatives.any { it.id == messageId } }
            ?: return false
        val original = node.alternatives.firstOrNull { it.id == messageId } ?: return false
        if (original.role != ChatRole.USER || original.isContextCheckpoint) return false
        val now = nowMillis()
        val edited = original.copy(
            id = newId(),
            parts = parts,
            createdAtEpochMillis = now,
            finishedAtEpochMillis = null,
            toolCallId = null,
            usage = null,
            generationTimeMillis = null,
        )
        mutableSnapshot.update { state ->
            if (state.isGenerating) state else state.copy(
                conversation = state.conversation.upsert(node.id, edited, now),
            )
        }
        return !mutableSnapshot.value.isGenerating
    }

    /** Removes one message alternative; an empty node is removed and sibling selection is clamped. */
    fun deleteMessage(messageId: String): Boolean {
        if (messageId.isBlank() || mutableSnapshot.value.isGenerating || pendingToolBatch != null) return false
        val conversation = mutableSnapshot.value.conversation
        val nodeIndex = conversation.nodes.indexOfFirst { node -> node.alternatives.any { it.id == messageId } }
        if (nodeIndex < 0) return false
        mutableSnapshot.update { state ->
            if (state.isGenerating) state else {
                val nodes = state.conversation.nodes.toMutableList()
                val node = nodes[nodeIndex]
                val remaining = node.alternatives.filterNot { it.id == messageId }
                if (remaining.isEmpty()) nodes.removeAt(nodeIndex)
                else nodes[nodeIndex] = node.copy(
                    alternatives = remaining,
                    selectedIndex = node.selectedIndex.coerceAtMost(remaining.lastIndex),
                )
                state.copy(
                    conversation = state.conversation.copy(nodes = nodes, updatedAtEpochMillis = nowMillis()),
                )
            }
        }
        return !mutableSnapshot.value.isGenerating
    }

    /** Returns null when the input is empty or another generation already owns the session. */
    fun send(parts: List<ChatPart>): Job? {
        if (parts.isEmpty() || mutableSnapshot.value.isGenerating || pendingToolBatch != null || !generationMutex.tryLock()) return null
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
            PreparedGeneration(
                updated,
                assistantNodeId,
                assistant,
                withSystemPrompt(updated, updated.selectedMessages.dropLast(1), now),
            )
        }
    }

    /** Creates another answer alternative at the final assistant node. */
    fun regenerateLastAnswer(): Job? {
        if (mutableSnapshot.value.isGenerating || pendingToolBatch != null || !generationMutex.tryLock()) return null
        return launchGeneration {
            val current = mutableSnapshot.value.conversation
            val node = current.nodes.lastOrNull() ?: return@launchGeneration null
            if (node.selected?.role != ChatRole.ASSISTANT) return@launchGeneration null
            val now = nowMillis()
            val assistant = newAssistantMessage(current, now)
            val updated = current.upsert(node.id, assistant, now)
            PreparedGeneration(
                updated,
                node.id,
                assistant,
                withSystemPrompt(updated, updated.selectedMessages.dropLast(1), now),
            )
        }
    }

    /**
     * Regenerates from one visible history message. Re-running a user message drops later nodes;
     * re-running an assistant message adds a new alternative at that node and keeps later history.
     */
    fun regenerateAtMessage(messageId: String): Job? {
        if (messageId.isBlank() || mutableSnapshot.value.isGenerating || pendingToolBatch != null || !generationMutex.tryLock()) {
            return null
        }
        return launchGeneration {
            val current = mutableSnapshot.value.conversation
            val nodeIndex = current.nodes.indexOfFirst { node -> node.alternatives.any { it.id == messageId } }
            if (nodeIndex < 0) return@launchGeneration null
            val node = current.nodes[nodeIndex]
            val alternativeIndex = node.alternatives.indexOfFirst { it.id == messageId }
            if (alternativeIndex < 0) return@launchGeneration null
            val target = node.alternatives[alternativeIndex]
            val now = nowMillis()
            val selected = current.selectBranch(node.id, alternativeIndex, now)
            when (target.role) {
                ChatRole.USER -> {
                    val prefix = selected.copy(
                        nodes = selected.nodes.take(nodeIndex + 1),
                        updatedAtEpochMillis = now,
                    )
                    val assistant = newAssistantMessage(prefix, now)
                    val assistantNodeId = newId()
                    val updated = prefix.append(assistant, assistantNodeId, now)
                    PreparedGeneration(
                        conversation = updated,
                        nodeId = assistantNodeId,
                        assistant = assistant,
                        contextMessages = withSystemPrompt(updated, updated.selectedMessages.dropLast(1), now),
                    )
                }
                ChatRole.ASSISTANT -> {
                    val assistant = newAssistantMessage(selected, now)
                    val updated = selected.upsert(node.id, assistant, now)
                    val contextMessages = selected.nodes.take(nodeIndex).mapNotNull(MessageNode::selected)
                    PreparedGeneration(
                        conversation = updated,
                        nodeId = node.id,
                        assistant = assistant,
                        contextMessages = withSystemPrompt(selected, contextMessages, now),
                    )
                }
                ChatRole.SYSTEM, ChatRole.TOOL -> null
            }
        }
    }

    /**
     * Edits the selected final user message as a new alternative and streams a new answer at the
     * existing following assistant node. Earlier nodes and both prior alternatives remain intact.
     */
    fun editLastUserMessage(parts: List<ChatPart>): Job? {
        if (parts.isEmpty() || mutableSnapshot.value.isGenerating || pendingToolBatch != null) return null
        val current = mutableSnapshot.value.conversation
        if (current.nodes.size < 2) return null
        val userNode = current.nodes[current.nodes.lastIndex - 1]
        val answerNode = current.nodes.last()
        if (userNode.selected?.role != ChatRole.USER || answerNode.selected?.role != ChatRole.ASSISTANT) return null
        if (!generationMutex.tryLock()) return null
        return launchGeneration {
            val now = nowMillis()
            val editedUser = ChatMessage(role = ChatRole.USER, parts = parts, createdAtEpochMillis = now)
            val updatedUser = current.upsert(userNode.id, editedUser, now)
            val assistant = newAssistantMessage(updatedUser, now)
            val updated = updatedUser.upsert(answerNode.id, assistant, now)
            PreparedGeneration(
                updated,
                answerNode.id,
                assistant,
                withSystemPrompt(updated, updated.selectedMessages.dropLast(1), now),
            )
        }
    }

    /** Cancels the active request; the partial answer is kept in conversation history. */
    fun stop() {
        activeGeneration?.cancel()
    }

    /** Records one user decision; execution starts only after every pending call has a decision. */
    fun resolveToolApproval(callId: String, approved: Boolean): Boolean {
        if (callId.isBlank() || mutableSnapshot.value.isGenerating) return false
        val batch = pendingToolBatch ?: return false
        val plan = batch.plans.filterIsInstance<ToolExecutionPlan.RequiresApproval>()
            .singleOrNull { it.call.callId == callId } ?: return false
        if (callId in batch.decisions) return false

        val decisions = batch.decisions + (callId to approved)
        val currentAssistant = mutableSnapshot.value.conversation.nodes
            .lastOrNull { it.id == batch.nodeId }?.selected ?: batch.assistant
        val assistant = currentAssistant.copy(parts = currentAssistant.parts.map { part ->
            if (part is ChatPart.Tool && part.callId == callId) {
                part.copy(
                    approval = if (approved) ToolApproval.APPROVED else ToolApproval.DENIED,
                    output = if (approved) null else TOOL_NOT_EXECUTED_JSON,
                )
            } else part
        })
        val conversation = mutableSnapshot.value.conversation.upsert(batch.nodeId, assistant, nowMillis())
        val updatedBatch = batch.copy(assistant = assistant, decisions = decisions)
        pendingToolBatch = updatedBatch
        val pendingIds = updatedBatch.plans.filterIsInstance<ToolExecutionPlan.RequiresApproval>()
            .map { it.call.callId }.filterNot(decisions::containsKey).toSet()
        mutableSnapshot.value = mutableSnapshot.value.copy(
            conversation = conversation,
            pendingToolCallIds = pendingIds,
        )
        if (pendingIds.isEmpty() && unavailableToolCallIds(updatedBatch).isEmpty()) launchPendingToolBatch(updatedBatch)
        return true
    }

    /** Resumes a decided batch after a stop interrupted tool execution. */
    fun resumeApprovedToolCalls(): Boolean {
        val batch = pendingToolBatch ?: return false
        if (!canResumeApprovedToolCalls) return false
        launchPendingToolBatch(batch)
        return true
    }

    private fun launchPendingToolBatch(batch: PendingToolBatch) {
        mutableSnapshot.value = mutableSnapshot.value.copy(
            isGenerating = true,
            pendingToolCallIds = emptySet(),
            unavailableToolCallIds = unavailableToolCallIds(batch),
        )
        val job = scope.launch(start = CoroutineStart.LAZY) {
            generationMutex.lock()
            activeGeneration = currentCoroutineContext()[Job]
            try {
                runGeneration(completePendingToolBatch(batch), initialToolRounds = batch.toolRounds)
            } catch (cancelled: CancellationException) {
                mutableSnapshot.value = mutableSnapshot.value.copy(isGenerating = false, wasStopped = true)
                throw cancelled
            } catch (_: Exception) {
                mutableSnapshot.value = mutableSnapshot.value.copy(
                    isGenerating = false,
                    errorMessage = "Tool execution failed.",
                )
            } finally {
                activeGeneration = null
                generationMutex.unlock()
            }
        }
        activeGeneration = job
        // A lazy job can be cancelled after this method publishes isGenerating=true but before
        // its body starts. In that case no coroutine catch/finally block runs to clear the state.
        job.invokeOnCompletion { cause ->
            if (cause is CancellationException && activeGeneration === job) {
                activeGeneration = null
                mutableSnapshot.update { state ->
                    if (state.isGenerating) state.copy(isGenerating = false, wasStopped = true) else state
                }
            }
        }
        job.start()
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

    private suspend fun runGeneration(prepared: PreparedGeneration, initialToolRounds: Int = 0) {
        var conversation = prepared.conversation
        var assistant = prepared.assistant
        var nodeId = prepared.nodeId
        var contextMessages = prepared.contextMessages
        val startedAt = nowMillis()
        var usage: ChatUsage? = null
        var errorMessage: String? = null
        var stopped = false
        var toolRounds = initialToolRounds
        val roundLimit = maxToolRounds ?: if (conversation.config?.agentModeEnabled == true) {
            MAX_AGENT_TOOL_ROUNDS
        } else {
            DEFAULT_TOOL_ROUNDS
        }
        mutableSnapshot.value = ChatSessionSnapshot(conversation, isGenerating = true)

        try {
            while (true) {
                val toolCalls = linkedMapOf<Int, ToolCallBuffer>()
                var tooManyToolCalls = false
                var transientRetryUsed = false
                var requestUsage: ChatUsage? = null
                while (true) {
                    var receivedEvent = false
                    try {
                        transport.stream(conversation, contextMessages).collect { event ->
                            receivedEvent = true
                            val now = nowMillis()
                            when (event) {
                                is ChatStreamEvent.TextDelta -> assistant = assistant.appendText(event.text)
                                is ChatStreamEvent.ReasoningDelta -> assistant = assistant.appendReasoning(event.text)
                                is ChatStreamEvent.Usage -> {
                                    requestUsage = event.usage
                                }
                                is ChatStreamEvent.ToolCallDelta -> {
                                    val previous = toolCalls[event.index] ?: run {
                                        if (toolCalls.size >= MAX_TOOL_CALLS_PER_ROUND) {
                                            tooManyToolCalls = true
                                            return@collect
                                        }
                                        ToolCallBuffer()
                                    }
                                    val callIdTooLarge = previous.callIdTooLarge ||
                                        (event.callId != null && event.callId.length > MAX_TOOL_CALL_ID_CHARS)
                                    val nameTooLarge = previous.nameTooLarge ||
                                        event.name.orEmpty().length > MAX_TOOL_NAME_CHARS - previous.name.length
                                    val argumentsTooLarge = previous.argumentsTooLarge ||
                                        event.arguments.length > MAX_TOOL_ARGUMENT_CHARS - previous.arguments.length
                                    val callIdConflicted = previous.callIdConflicted ||
                                        (previous.callId != null && event.callId != null && previous.callId != event.callId)
                                    toolCalls[event.index] = previous.copy(
                                        callId = when {
                                            callIdTooLarge -> null
                                            previous.callId != null -> previous.callId
                                            else -> event.callId
                                        },
                                        name = if (nameTooLarge) previous.name else previous.name + event.name.orEmpty(),
                                        arguments = if (argumentsTooLarge) previous.arguments else previous.arguments + event.arguments,
                                        callIdTooLarge = callIdTooLarge,
                                        nameTooLarge = nameTooLarge,
                                        argumentsTooLarge = argumentsTooLarge,
                                        callIdConflicted = callIdConflicted,
                                    )
                                }
                                is ChatStreamEvent.Finished -> Unit
                            }
                            conversation = conversation.upsert(nodeId, assistant, now)
                            mutableSnapshot.value = ChatSessionSnapshot(conversation, isGenerating = true)
                        }
                        break
                    } catch (failure: ProviderHttpException) {
                        if (receivedEvent || transientRetryUsed || failure.statusCode !in RETRYABLE_HTTP_STATUSES) throw failure
                        transientRetryUsed = true
                        delay(TRANSIENT_RETRY_DELAY_MILLIS)
                    }
                }

                requestUsage?.let { currentRequestUsage ->
                    usage = usage?.let { aggregateUsage(it, currentRequestUsage) } ?: currentRequestUsage
                    assistant = assistant.copy(usage = usage)
                    conversation = conversation.upsert(nodeId, assistant, nowMillis())
                }

                if (toolCalls.isEmpty()) break
                if (tooManyToolCalls) {
                    errorMessage = "The tool call limit was reached."
                    val rejectedTools = toolCalls.toList().sortedBy { it.first }.map { (_, call) ->
                        ChatPart.Tool(
                            callId = call.callId.orEmpty(),
                            name = call.name,
                            inputJson = call.arguments,
                            output = TOOL_NOT_EXECUTED_JSON,
                            approval = ToolApproval.DENIED,
                        )
                    }
                    assistant = assistant.copy(parts = assistant.parts + rejectedTools)
                    conversation = conversation.upsert(nodeId, assistant, nowMillis())
                    conversation = appendToolResultMessages(conversation, rejectedTools, nodeId)
                    break
                }
                val pendingTools = toolCalls.toList().sortedBy { it.first }.map { (_, call) ->
                    ChatPart.Tool(
                        callId = call.callId.orEmpty(),
                        name = call.name,
                        inputJson = call.arguments,
                        approval = ToolApproval.PENDING,
                    )
                }
                val registeredTools = toolRegistry
                if (toolRounds >= roundLimit) {
                    errorMessage = "The tool execution limit was reached."
                    val rejectedTools = pendingTools.map { tool ->
                        tool.copy(output = TOOL_NOT_EXECUTED_JSON, approval = ToolApproval.DENIED)
                    }
                    assistant = assistant.copy(parts = assistant.parts + rejectedTools)
                    conversation = conversation.upsert(nodeId, assistant, nowMillis())
                    conversation = appendToolResultMessages(conversation, rejectedTools, nodeId)
                    break
                }
                if (registeredTools == null) {
                    val rejectedTools = pendingTools.map { tool ->
                        tool.copy(output = TOOL_NOT_EXECUTED_JSON, approval = ToolApproval.DENIED)
                    }
                    assistant = assistant.copy(parts = assistant.parts + rejectedTools)
                    conversation = conversation.upsert(nodeId, assistant, nowMillis())
                    conversation = appendToolResultMessages(conversation, rejectedTools, nodeId)
                    assistant = newAssistantMessage(conversation, nowMillis())
                    nodeId = newId()
                    conversation = conversation.append(assistant, nodeId, nowMillis())
                    contextMessages = conversation.selectedMessages.dropLast(1)
                    mutableSnapshot.value = ChatSessionSnapshot(conversation, isGenerating = true)
                    toolRounds++
                    continue
                }
                val bufferedCalls = toolCalls.toList().sortedBy { it.first }.map { (_, buffered) ->
                    val call = ChatPart.Tool(
                        callId = buffered.callId.orEmpty(),
                        name = buffered.name,
                        inputJson = buffered.arguments,
                    )
                    call to buffered
                }
                val duplicateIds = bufferedCalls.map { it.first }.groupingBy { it.callId }.eachCount()
                    .filter { (id, count) -> id.isNotBlank() && count > 1 }.keys
                val plans = bufferedCalls.mapIndexed { index, (call, buffered) ->
                    when {
                        buffered.callIdTooLarge -> ToolExecutionPlan.Rejected(call.copy(callId = ""), ToolExecutionProblem.INVALID_CALL_ID)
                        buffered.nameTooLarge -> ToolExecutionPlan.Rejected(call, ToolExecutionProblem.INVALID_ARGUMENTS)
                        buffered.callIdConflicted -> ToolExecutionPlan.Rejected(call, ToolExecutionProblem.INVALID_CALL_ID)
                        buffered.argumentsTooLarge -> ToolExecutionPlan.Rejected(call, ToolExecutionProblem.INVALID_ARGUMENTS)
                        call.callId in duplicateIds -> ToolExecutionPlan.Rejected(
                            call.copy(callId = duplicateRejectedCallId(index, call.callId)),
                            ToolExecutionProblem.INVALID_CALL_ID,
                        )
                        conversation.config?.webSearchEnabled != true &&
                            call.name in setOf(SearchFunctionTools.SEARCH_WEB, SearchFunctionTools.SCRAPE_WEB) ->
                            ToolExecutionPlan.Rejected(call, ToolExecutionProblem.UNKNOWN_TOOL)
                        else -> registeredTools.prepare(call)
                    }
                }
                val awaitingApproval = plans.filterIsInstance<ToolExecutionPlan.RequiresApproval>()
                val toolPartStartIndex = assistant.parts.size
                val stagedTools = plans.map { plan ->
                    when (plan) {
                        is ToolExecutionPlan.Automatic -> plan.call.copy(approval = ToolApproval.AUTO)
                        is ToolExecutionPlan.RequiresApproval -> plan.call.copy(approval = ToolApproval.PENDING)
                        is ToolExecutionPlan.Rejected -> plan.call.copy(
                            output = TOOL_NOT_EXECUTED_JSON,
                            approval = ToolApproval.DENIED,
                        )
                    }
                }
                assistant = assistant.copy(parts = assistant.parts + stagedTools)
                conversation = conversation.upsert(nodeId, assistant, nowMillis())
                val batch = PendingToolBatch(
                    nodeId = nodeId,
                    assistant = assistant,
                    plans = plans,
                    toolPartIndices = plans.indices.map { toolPartStartIndex + it },
                    toolRounds = toolRounds + 1,
                )
                pendingToolBatch = batch
                if (awaitingApproval.isNotEmpty()) {
                    mutableSnapshot.value = ChatSessionSnapshot(
                        conversation = conversation,
                        isGenerating = true,
                        pendingToolCallIds = awaitingApproval.map { it.call.callId }.toSet(),
                    )
                    break
                }
                val next = completePendingToolBatch(batch)
                conversation = next.conversation
                assistant = next.assistant
                nodeId = next.nodeId
                contextMessages = next.contextMessages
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
        } catch (_: SkillRepositoryUnavailableException) {
            errorMessage = "Selected Skills are unavailable. Check Skill storage and try again."
        } catch (_: Exception) {
            // Keep network/library exception text out of persisted UI state; it may contain request data.
            errorMessage = "Provider request failed. Check the connection and provider settings."
        } finally {
            // Tool execution updates the snapshot incrementally so cancellation can be recovered.
            // Keep those staged results instead of replacing them with this loop's older local copy.
            val interruptedBatch = pendingToolBatch?.takeIf { it.nodeId == nodeId }
            if (interruptedBatch != null) {
                conversation = mutableSnapshot.value.conversation
                assistant = interruptedBatch.assistant
            }
            val finishedAt = nowMillis()
            val finishedAssistant = assistant.finish(finishedAt)
            val finalAssistant = finishedAssistant.copy(
                usage = usage,
                generationTimeMillis = (finishedAt - startedAt).coerceAtLeast(0),
            )
            conversation = conversation.upsert(nodeId, finalAssistant, finishedAt)
            if (interruptedBatch != null) {
                pendingToolBatch = interruptedBatch.copy(assistant = finalAssistant)
            }
            mutableSnapshot.value = ChatSessionSnapshot(
                conversation = conversation,
                errorMessage = errorMessage,
                wasStopped = stopped,
                pendingToolCallIds = pendingToolBatch?.plans
                    ?.filterIsInstance<ToolExecutionPlan.RequiresApproval>()
                    ?.map { it.call.callId }
                    ?.filterNot { it in pendingToolBatch?.decisions.orEmpty() }
                    ?.toSet()
                    .orEmpty(),
                unavailableToolCallIds = pendingToolBatch?.let(::unavailableToolCallIds).orEmpty(),
            )
        }
    }

    private suspend fun completePendingToolBatch(batch: PendingToolBatch): PreparedGeneration {
        val registeredTools = checkNotNull(toolRegistry)
        var conversation = mutableSnapshot.value.conversation
        var assistant = batch.assistant
        var currentBatch = batch
        batch.plans.forEachIndexed { index, plan ->
            if (index in currentBatch.completedPlanIndices) return@forEachIndexed
            val approved = (plan as? ToolExecutionPlan.RequiresApproval)?.let { currentBatch.decisions[it.call.callId] }
            val isStartingExecution = plan is ToolExecutionPlan.Automatic ||
                (plan is ToolExecutionPlan.RequiresApproval && approved == true)
            if (isStartingExecution) {
                // Persist an ambiguous terminal result before a side effect starts. If the
                // process is cancelled or dies while the handler is running, restoration must
                // not execute a possibly-completed external action a second time.
                val toolPartIndex = batch.toolPartIndices[index]
                val interrupted = plan.call.copy(
                    output = TOOL_EXECUTION_INTERRUPTED_JSON,
                    approval = if (plan is ToolExecutionPlan.RequiresApproval) ToolApproval.APPROVED else ToolApproval.AUTO,
                )
                if (toolPartIndex in assistant.parts.indices) {
                    assistant = assistant.copy(parts = assistant.parts.toMutableList().also { it[toolPartIndex] = interrupted })
                }
                conversation = conversation.upsert(batch.nodeId, assistant, nowMillis())
                currentBatch = currentBatch.copy(
                    assistant = assistant,
                    completedPlanIndices = currentBatch.completedPlanIndices + index,
                )
                pendingToolBatch = currentBatch
                mutableSnapshot.value = mutableSnapshot.value.copy(conversation = conversation, isGenerating = true)
            }
            val completed = executeToolPlan(registeredTools, plan, approved)
            val toolPartIndex = batch.toolPartIndices[index]
            if (toolPartIndex in assistant.parts.indices) {
                assistant = assistant.copy(parts = assistant.parts.toMutableList().also { it[toolPartIndex] = completed })
            }
            conversation = conversation.upsert(batch.nodeId, assistant, nowMillis())
            conversation = appendToolResultMessages(conversation, listOf(completed), batch.nodeId)
            currentBatch = currentBatch.copy(
                assistant = assistant,
                completedPlanIndices = currentBatch.completedPlanIndices + index,
            )
            pendingToolBatch = currentBatch
            mutableSnapshot.value = mutableSnapshot.value.copy(conversation = conversation, isGenerating = true)
        }

        conversation = appendToolResultMessages(
            conversation,
            assistant.parts.filterIsInstance<ChatPart.Tool>(),
            batch.nodeId,
        )

        val nextAssistant = newAssistantMessage(conversation, nowMillis())
        val nextNodeId = newId()
        conversation = conversation.append(nextAssistant, nextNodeId, nowMillis())
        pendingToolBatch = null
        return PreparedGeneration(
            conversation = conversation,
            nodeId = nextNodeId,
            assistant = nextAssistant,
            contextMessages = conversation.selectedMessages.dropLast(1),
        )
    }

    private fun unavailableToolCallIds(batch: PendingToolBatch): Set<String> = batch.plans
        .filterIsInstance<ToolExecutionPlan.Rejected>()
        .filter { it.problem == ToolExecutionProblem.UNKNOWN_TOOL }
        .filter { it.call.output == null }
        .mapTo(mutableSetOf()) { it.call.callId }

    /** Invalid duplicate provider IDs still need distinct transcript result IDs for recovery. */
    private fun duplicateRejectedCallId(index: Int, originalId: String): String =
        "invalid-call-$index-${originalId.hashCode().toString(16)}"

    private suspend fun executeToolPlan(
        registry: FunctionToolRegistry,
        plan: ToolExecutionPlan,
        approved: Boolean? = null,
    ): ChatPart.Tool = when (val execution = registry.execute(plan, approved)) {
        is ToolExecutionResult.Success -> plan.call.copy(
            output = execution.outputJson,
            approval = if (plan is ToolExecutionPlan.RequiresApproval) ToolApproval.APPROVED else ToolApproval.AUTO,
        )
        is ToolExecutionResult.AwaitingApproval -> plan.call.copy(approval = ToolApproval.PENDING)
        is ToolExecutionResult.Rejected -> plan.call.copy(
            output = if (execution.problem == ToolExecutionProblem.HANDLER_FAILED) {
                TOOL_EXECUTION_FAILED_JSON
            } else {
                TOOL_NOT_EXECUTED_JSON
            },
            approval = ToolApproval.DENIED,
        )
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

    private fun appendToolResultMessages(
        conversation: ChatConversation,
        tools: List<ChatPart.Tool>,
        afterNodeId: String,
    ): ChatConversation = tools.fold(conversation) { current, tool ->
        val afterNodeIndex = current.nodes.indexOfFirst { it.id == afterNodeId }
        val alreadyAppended = afterNodeIndex >= 0 && current.nodes.drop(afterNodeIndex + 1).any { node ->
            node.selected?.let { it.role == ChatRole.TOOL && it.toolCallId == tool.callId } == true
        }
        if (tool.callId.isBlank() || alreadyAppended
        ) current else current.append(
            ChatMessage(
                role = ChatRole.TOOL,
                parts = listOf(ChatPart.Text(tool.output.orEmpty())),
                createdAtEpochMillis = nowMillis(),
                toolCallId = tool.callId,
            ),
            newId(),
            nowMillis(),
        )
    }

    private fun withSystemPrompt(
        conversation: ChatConversation,
        messages: List<ChatMessage>,
        now: Long,
    ): List<ChatMessage> {
        val prompt = conversation.systemPrompt?.takeIf(String::isNotBlank) ?: return messages
        return listOf(ChatMessage(role = ChatRole.SYSTEM, parts = listOf(ChatPart.Text(prompt)), createdAtEpochMillis = now)) +
            messages.filterNot { it.role == ChatRole.SYSTEM }
    }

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
        val callIdTooLarge: Boolean = false,
        val nameTooLarge: Boolean = false,
        val argumentsTooLarge: Boolean = false,
        val callIdConflicted: Boolean = false,
    )

    private data class PendingToolBatch(
        val nodeId: String,
        val assistant: ChatMessage,
        val plans: List<ToolExecutionPlan>,
        val toolPartIndices: List<Int>,
        val toolRounds: Int,
        val decisions: Map<String, Boolean> = emptyMap(),
        val completedPlanIndices: Set<Int> = emptySet(),
    )

    private companion object {
        const val DEFAULT_TOOL_ROUNDS = 4
        const val MAX_AGENT_TOOL_ROUNDS = 12
        const val MAX_TOOL_CALLS_PER_ROUND = 32
        const val MAX_TOOL_CALL_ID_CHARS = 1024
        const val MAX_TOOL_NAME_CHARS = 1024
        const val MAX_TOOL_ARGUMENT_CHARS = 128 * 1024
        const val TRANSIENT_RETRY_DELAY_MILLIS = 250L
        val RETRYABLE_HTTP_STATUSES = setOf(408, 425, 429, 500, 502, 503, 504)
        const val TOOL_NOT_EXECUTED_JSON = "{\"error\":\"tool_not_executed\"}"
        const val TOOL_EXECUTION_FAILED_JSON = "{\"error\":\"tool_execution_failed\"}"
        const val TOOL_EXECUTION_INTERRUPTED_JSON = "{\"error\":\"tool_execution_interrupted\",\"message\":\"The tool may have completed. It was not automatically repeated.\"}"

        fun aggregateUsage(previous: ChatUsage, current: ChatUsage): ChatUsage = ChatUsage(
            promptTokens = (previous.promptTokens.toLong() + current.promptTokens).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            completionTokens = (previous.completionTokens.toLong() + current.completionTokens).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            cachedTokens = (previous.cachedTokens.toLong() + current.cachedTokens).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            totalTokens = (previous.totalTokens.toLong() + current.totalTokens).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
        )
    }
}
