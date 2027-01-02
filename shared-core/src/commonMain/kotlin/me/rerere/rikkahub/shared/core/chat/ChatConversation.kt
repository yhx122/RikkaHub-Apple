package me.rerere.rikkahub.shared.core.chat

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Portable message roles used by the shared chat and provider layers. */
@Serializable
enum class ChatRole {
    @SerialName("system")
    SYSTEM,

    @SerialName("user")
    USER,

    @SerialName("assistant")
    ASSISTANT,

    @SerialName("tool")
    TOOL,
}

/**
 * Typed parts keep reasoning, attachments and tool calls separate from visible prose.
 * This follows the role of the upstream UIMessagePart model so renderers and providers can use
 * one message tree without flattening richer responses into plain Markdown.
 */
@Serializable
sealed class ChatPart {
    @Serializable
    @SerialName("text")
    data class Text(val text: String) : ChatPart()

    @Serializable
    @SerialName("reasoning")
    data class Reasoning(val text: String, val finished: Boolean = false) : ChatPart()

    @Serializable
    @SerialName("image")
    data class Image(val uri: String, val mimeType: String? = null) : ChatPart()

    @Serializable
    @SerialName("document")
    data class Document(val uri: String, val fileName: String, val mimeType: String) : ChatPart()

    @Serializable
    @SerialName("tool")
    data class Tool(
        val callId: String,
        val name: String,
        val inputJson: String,
        val output: String? = null,
        val approval: ToolApproval = ToolApproval.PENDING,
    ) : ChatPart()

    @Serializable
    @SerialName("audio")
    data class Audio(val uri: String, val mimeType: String? = null) : ChatPart()

    @Serializable
    @SerialName("video")
    data class Video(val uri: String, val mimeType: String? = null) : ChatPart()
}

@Serializable
enum class ToolApproval {
    AUTO,
    PENDING,
    APPROVED,
    DENIED,
}

@Serializable
data class ChatUsage(
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val cachedTokens: Int = 0,
    val totalTokens: Int = promptTokens + completionTokens,
)

@OptIn(ExperimentalUuidApi::class)
@Serializable
data class ChatMessage(
    val id: String = Uuid.random().toString(),
    val role: ChatRole,
    val parts: List<ChatPart>,
    val createdAtEpochMillis: Long,
    val finishedAtEpochMillis: Long? = null,
    val providerId: String? = null,
    val modelId: String? = null,
    val modelNameSnapshot: String? = null,
    val toolCallId: String? = null,
    val usage: ChatUsage? = null,
    val generationTimeMillis: Long? = null,
    val isContextCheckpoint: Boolean = false,
) {
    fun textContent(): String = parts.filterIsInstance<ChatPart.Text>().joinToString("\n") { it.text }

    fun reasoningContent(): String = parts.filterIsInstance<ChatPart.Reasoning>().joinToString("\n") { it.text }

    fun appendText(delta: String): ChatMessage {
        if (delta.isEmpty()) return this
        val last = parts.lastOrNull()
        val nextParts = if (last is ChatPart.Text) {
            parts.dropLast(1) + last.copy(text = last.text + delta)
        } else {
            parts + ChatPart.Text(delta)
        }
        return copy(parts = nextParts)
    }

    fun appendReasoning(delta: String): ChatMessage {
        if (delta.isEmpty()) return this
        val index = parts.indexOfLast { it is ChatPart.Reasoning && !it.finished }
        val nextParts = if (index >= 0) {
            parts.toMutableList().also { current ->
                val part = current[index] as ChatPart.Reasoning
                current[index] = part.copy(text = part.text + delta)
            }
        } else {
            parts + ChatPart.Reasoning(delta)
        }
        return copy(parts = nextParts)
    }

    fun finish(nowEpochMillis: Long): ChatMessage = copy(
        parts = parts.map { if (it is ChatPart.Reasoning) it.copy(finished = true) else it },
        finishedAtEpochMillis = nowEpochMillis,
    )
}

/** A node contains alternative messages at one point in the conversation tree. */
@Serializable
data class MessageNode(
    val id: String,
    val alternatives: List<ChatMessage>,
    val selectedIndex: Int = 0,
    val isFavorite: Boolean = false,
) {
    val selected: ChatMessage?
        get() = alternatives.getOrNull(selectedIndex)

    fun select(index: Int): MessageNode {
        require(index in alternatives.indices) { "Branch index is out of range" }
        return if (selectedIndex == index) this else copy(selectedIndex = index)
    }

    fun setFavorite(favorite: Boolean): MessageNode =
        if (isFavorite == favorite) this else copy(isFavorite = favorite)

    fun toggleFavorite(): MessageNode = copy(isFavorite = !isFavorite)

    fun upsert(message: ChatMessage): MessageNode {
        val existingIndex = alternatives.indexOfFirst { it.id == message.id }
        return if (existingIndex < 0) {
            copy(alternatives = alternatives + message, selectedIndex = alternatives.size)
        } else {
            copy(alternatives = alternatives.toMutableList().also { it[existingIndex] = message })
        }
    }
}

@Serializable
data class ConversationConfig(
    val providerId: String? = null,
    val modelId: String? = null,
    val modelNameSnapshot: String? = null,
    /** Original Android Assistant.chatModelId reference; separate from a provider's model string. */
    val assistantChatModelId: String? = null,
    val temperature: Double? = null,
    val topP: Double? = null,
    val maxTokens: Int? = null,
    /** Assistant-level Android customBodies captured when the conversation is created. */
    val customBody: JsonObject = JsonObject(emptyMap()),
    val reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    /** Old Apple snapshots stored only this switch; false maps to OFF, true maps to AUTO. */
    val reasoningEnabled: Boolean? = null,
    /** Opts this conversation into the agent-oriented task instruction while using chat tools. */
    val agentModeEnabled: Boolean = false,
    val webSearchEnabled: Boolean = false,
    val builtInSearchEnabled: Boolean = false,
    val mcpServerIds: Set<String> = emptySet(),
    val workspaceId: String? = null,
    val enabledSkills: Set<String> = emptySet(),
    /** Android Assistant/Conversation references retained as IDs for prompt-injection lookup. */
    val modeInjectionIds: Set<String> = emptySet(),
    val lorebookIds: Set<String> = emptySet(),
) {
    val effectiveReasoningLevel: ReasoningLevel
        get() = when (reasoningEnabled) {
            false -> ReasoningLevel.OFF
            else -> reasoningLevel
        }
}

/**
 * Conversation state with upstream node-and-alternatives semantics. Mutations return a new
 * snapshot so persistence and streaming code can publish an atomic state update.
 */
@Serializable
data class ChatConversation(
    val id: String,
    val assistantId: String,
    val title: String = "",
    val nodes: List<MessageNode> = emptyList(),
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long = createdAtEpochMillis,
    val pinned: Boolean = false,
    val config: ConversationConfig? = null,
    val systemPrompt: String? = null,
    /** Per-conversation composer text; default keeps older snapshots readable. */
    val draftText: String = "",
    /** Original Android Room data kept alongside this UI projection for lossless export. */
    val androidRawPayload: AndroidConversationRawPayload? = null,
    /** Optional Apple-side conversation folder; default keeps older snapshots readable. */
    val folderId: String? = null,
    /** True only after an explicit Apple-side folder move; keeps imported raw IDs lossless otherwise. */
    val folderAssignmentModified: Boolean = false,
) {
    val selectedMessages: List<ChatMessage>
        get() = nodes.mapNotNull(MessageNode::selected)

    fun append(message: ChatMessage, nodeId: String, nowEpochMillis: Long): ChatConversation {
        require(nodes.none { it.id == nodeId }) { "Message node already exists" }
        val updated = nodes + MessageNode(id = nodeId, alternatives = listOf(message))
        val nextTitle = if (title.isBlank() && message.role == ChatRole.USER) {
            message.textContent().lineSequence().firstOrNull().orEmpty().take(80)
        } else {
            title
        }
        return copy(nodes = updated, title = nextTitle, updatedAtEpochMillis = nowEpochMillis)
    }

    fun upsert(nodeId: String, message: ChatMessage, nowEpochMillis: Long): ChatConversation {
        val index = nodes.indexOfLast { it.id == nodeId }
        val updatedNodes = if (index < 0) {
            nodes + MessageNode(id = nodeId, alternatives = listOf(message))
        } else {
            nodes.toMutableList().also { it[index] = it[index].upsert(message) }
        }
        return copy(nodes = updatedNodes, updatedAtEpochMillis = nowEpochMillis)
    }

    fun selectBranch(nodeId: String, index: Int, nowEpochMillis: Long): ChatConversation {
        val nodeIndex = nodes.indexOfFirst { it.id == nodeId }
        require(nodeIndex >= 0) { "Message node was not found" }
        val currentNode = nodes[nodeIndex]
        val selectedNode = currentNode.select(index)
        return if (selectedNode == currentNode) this else copy(
            nodes = nodes.toMutableList().also { it[nodeIndex] = selectedNode },
            updatedAtEpochMillis = nowEpochMillis,
        )
    }

    fun appendAssistantDelta(nodeId: String, messageId: String, delta: String, nowEpochMillis: Long): ChatConversation {
        val current = nodes.lastOrNull { it.id == nodeId }?.alternatives?.firstOrNull { it.id == messageId }
            ?: ChatMessage(
                id = messageId,
                role = ChatRole.ASSISTANT,
                parts = emptyList(),
                createdAtEpochMillis = nowEpochMillis,
            )
        return upsert(nodeId, current.appendText(delta), nowEpochMillis)
    }

    fun appendReasoningDelta(nodeId: String, messageId: String, delta: String, nowEpochMillis: Long): ChatConversation {
        val current = nodes.lastOrNull { it.id == nodeId }?.alternatives?.firstOrNull { it.id == messageId }
            ?: ChatMessage(
                id = messageId,
                role = ChatRole.ASSISTANT,
                parts = emptyList(),
                createdAtEpochMillis = nowEpochMillis,
            )
        return upsert(nodeId, current.appendReasoning(delta), nowEpochMillis)
    }
}
