package me.rerere.rikkahub.shared.core.memory

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole

const val MAX_MEMORY_CONSOLIDATION_STEPS = 32
const val MAX_MEMORY_CONVERSATIONS_PER_RUN = 8
const val MAX_MEMORY_SCANNED_CONVERSATIONS = 50
const val MAX_MEMORY_TURNS_PER_CONVERSATION = 12
const val MAX_MEMORY_TRANSCRIPT_LENGTH = 60_000
const val MEMORY_RECENT_CONTEXT_MESSAGES = 6
const val MEMORY_RECENT_CONTEXT_MESSAGE_LENGTH = 500
const val MEMORY_USER_MESSAGE_LENGTH = 8_000
const val MEMORY_ASSISTANT_MESSAGE_LENGTH = 2_000
const val MEMORY_PENDING_WINDOW_MILLIS = 7L * 24 * 60 * 60 * 1000

data class MemoryTurn(val messages: List<IndexedValue<ChatMessage>>) {
    val position: Int get() = messages.first().index
    val userMessage: ChatMessage get() = messages.first().value

    /** An assistant turn is complete after every tool call has a returned result. */
    val isFinished: Boolean
        get() = messages.last().value.let { last ->
            last.role == ChatRole.ASSISTANT && last.parts.filterIsInstance<ChatPart.Tool>().all { it.output != null }
        }
}

data class PendingMemoryTurns(
    val turns: List<MemoryTurn>,
    val totalTurns: Int,
    val consolidatedThrough: Long?,
)

data class MemoryConsolidationConversation(
    val id: String,
    val title: String,
    val recentContext: String,
    val newTurns: String,
)

/** First tracking only replays the newest batch of user-text turns, not an imported full history. */
fun initialMemoryProgress(
    messages: List<ChatMessage>,
    maxTurns: Int = MAX_MEMORY_TURNS_PER_CONVERSATION,
): Long {
    val first = memoryTurnsOf(messages).filter(MemoryTurn::hasUserText).takeLast(maxTurns).firstOrNull()
        ?: return 0L
    return first.userMessage.createdAtEpochMillis - 1
}

/** Selects complete, new turns while retaining unfinished turns and old backlogs for later runs. */
fun pendingMemoryTurns(
    messages: List<ChatMessage>,
    updatedAt: Long,
    consolidatedAt: Long,
    maxTurns: Int = MAX_MEMORY_TURNS_PER_CONVERSATION,
): PendingMemoryTurns {
    val turns = memoryTurnsOf(messages)
    var pending = turns.filter { it.userMessage.createdAtEpochMillis > consolidatedAt }
    var consolidatedThrough = maxOf(updatedAt, turns.lastOrNull()?.messages?.last()?.value?.createdAtEpochMillis ?: 0L)
    val last = turns.lastOrNull()
    if (last != null && !last.isFinished) {
        pending = pending.filterNot { it === last }
        consolidatedThrough = last.userMessage.createdAtEpochMillis - 1
    }
    pending = pending.filter(MemoryTurn::hasUserText)
    val batch = pending.take(maxTurns)
    if (batch.isNotEmpty()) {
        val batchEnd = batch.last().userMessage.createdAtEpochMillis
        pending.drop(batch.size).firstOrNull { it.userMessage.createdAtEpochMillis > batchEnd }?.let { next ->
            consolidatedThrough = next.userMessage.createdAtEpochMillis - 1
        }
        consolidatedThrough = maxOf(consolidatedThrough, batchEnd)
    }
    return PendingMemoryTurns(batch, pending.size, consolidatedThrough.takeIf { it > consolidatedAt })
}

private fun memoryTurnsOf(messages: List<ChatMessage>): List<MemoryTurn> {
    val indexed = messages.withIndex().filterNot { it.value.isContextCheckpoint }
    val starts = indexed.indices.filter { indexed[it].value.role == ChatRole.USER }
    return starts.mapIndexed { turnIndex, start ->
        MemoryTurn(indexed.subList(start, starts.getOrElse(turnIndex + 1) { indexed.size }))
    }
}

private val MemoryTurn.hasUserText: Boolean get() = userMessage.textContent().isNotBlank()

/** Builds the bounded per-conversation input used by the model, including a short pre-turn context. */
fun buildMemoryConsolidationConversation(
    id: String,
    title: String,
    messages: List<ChatMessage>,
    pending: PendingMemoryTurns,
): MemoryConsolidationConversation {
    if (pending.turns.isEmpty()) return MemoryConsolidationConversation(id, title, "", "")
    val nonCheckpoints = messages.withIndex().filterNot { it.value.isContextCheckpoint }
    val firstPosition = pending.turns.first().position
    val recentContext = nonCheckpoints
        .filter { it.index < firstPosition }
        .takeLast(MEMORY_RECENT_CONTEXT_MESSAGES)
        .toMemoryTranscript(MEMORY_RECENT_CONTEXT_MESSAGE_LENGTH, MEMORY_RECENT_CONTEXT_MESSAGE_LENGTH)
    val newTurns = pending.turns.flatMap(MemoryTurn::messages)
        .toMemoryTranscript(MEMORY_USER_MESSAGE_LENGTH, MEMORY_ASSISTANT_MESSAGE_LENGTH)
    return MemoryConsolidationConversation(id, title, recentContext, newTurns)
}

/** Selects oldest batches within the original count and transcript bounds; at least the first is retained. */
fun withinMemoryTranscriptBudget(
    conversations: List<MemoryConsolidationConversation>,
    conversationLimit: Int = MAX_MEMORY_CONVERSATIONS_PER_RUN,
    transcriptLimit: Int = MAX_MEMORY_TRANSCRIPT_LENGTH,
): List<MemoryConsolidationConversation> {
    var length = 0
    return conversations.take(conversationLimit).filterIndexed { index, conversation ->
        length += conversation.newTurns.length
        index == 0 || length <= transcriptLimit
    }
}

/** Checks candidates until [limit] actual pending conversations are found, without wasting quota on stale ones. */
suspend fun <T> collectPendingMemoryConversations(
    candidates: List<T>,
    limit: Int = MAX_MEMORY_CONVERSATIONS_PER_RUN,
    check: suspend (T) -> PendingMemoryConversationCandidate?,
): List<PendingMemoryConversationCandidate> {
    val found = mutableListOf<PendingMemoryConversationCandidate>()
    for (candidate in candidates) {
        if (found.size >= limit) break
        check(candidate)?.let(found::add)
    }
    return found
}

data class PendingMemoryConversationCandidate(
    val conversationId: String,
    val memoryId: String,
    val turns: Int,
    val automatic: Boolean = true,
)

/** Transcript includes stable source positions and successful explicit memory edits. */
fun List<IndexedValue<ChatMessage>>.toMemoryTranscript(userLength: Int, assistantLength: Int): String =
    flatMap { (position, message) ->
        val maxLength = if (message.role == ChatRole.USER) userLength else assistantLength
        val text = message.textContent().trim().let { if (it.length > maxLength) it.take(maxLength) + "..." else it }
        val memoryWrites = message.parts.filterIsInstance<ChatPart.Tool>().mapNotNull { it.memoryWritePath() }
        listOfNotNull("[${message.role.name} #$position]: $text".takeIf { text.isNotEmpty() }) + memoryWrites
    }.joinToString("\n\n")

private fun ChatPart.Tool.memoryWritePath(): String? {
    if (name !in MemoryFunctionToolNames.WRITES) return null
    val rawOutput = output ?: return null
    val result = runCatching { Json.parseToJsonElement(rawOutput).jsonObject }.getOrNull() ?: return null
    if ("error" in result) return null
    val path = (result["path"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull ?: return null
    return "[assistant updated memory: $name $path]"
}
