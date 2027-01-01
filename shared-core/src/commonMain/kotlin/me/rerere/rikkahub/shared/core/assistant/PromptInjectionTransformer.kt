package me.rerere.rikkahub.shared.core.assistant

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole

/** Insertion positions mirror Android's InjectionPosition wire semantics. */
@Serializable
enum class PromptInjectionPosition {
    @SerialName("before_system_prompt")
    BEFORE_SYSTEM_PROMPT,
    @SerialName("after_system_prompt")
    AFTER_SYSTEM_PROMPT,
    @SerialName("top_of_chat")
    TOP_OF_CHAT,
    @SerialName("bottom_of_chat")
    BOTTOM_OF_CHAT,
    @SerialName("at_depth")
    AT_DEPTH,
}

@Serializable
enum class PromptInjectionRole {
    @SerialName("user") USER,
    @SerialName("assistant") ASSISTANT,
}

@Serializable
sealed interface PromptInjection {
    val id: String
    val name: String
    val enabled: Boolean
    val priority: Int
    val position: PromptInjectionPosition
    val content: String
    val injectDepth: Int
    val role: PromptInjectionRole

    @Serializable
    @SerialName("mode")
    data class Mode(
        override val id: String,
        override val name: String = "",
        override val enabled: Boolean = true,
        override val priority: Int = 0,
        override val position: PromptInjectionPosition = PromptInjectionPosition.AFTER_SYSTEM_PROMPT,
        override val content: String = "",
        override val injectDepth: Int = 4,
        override val role: PromptInjectionRole = PromptInjectionRole.USER,
    ) : PromptInjection

    @Serializable
    @SerialName("regex")
    data class Keyword(
        override val id: String,
        override val name: String = "",
        override val enabled: Boolean = true,
        override val priority: Int = 0,
        override val position: PromptInjectionPosition = PromptInjectionPosition.AFTER_SYSTEM_PROMPT,
        override val content: String = "",
        override val injectDepth: Int = 4,
        override val role: PromptInjectionRole = PromptInjectionRole.USER,
        val keywords: List<String> = emptyList(),
        val useRegex: Boolean = false,
        val caseSensitive: Boolean = false,
        val scanDepth: Int = 4,
        val constantActive: Boolean = false,
    ) : PromptInjection
}

@Serializable
data class PromptLorebook(
    val id: String,
    val name: String = "",
    val description: String = "",
    val enabled: Boolean = true,
    val entries: List<PromptInjection.Keyword> = emptyList(),
)

@Serializable
data class PromptInjectionCatalog(
    val modeInjections: List<PromptInjection.Mode> = emptyList(),
    val lorebooks: List<PromptLorebook> = emptyList(),
)

/** Applies linked mode and triggered Lorebook entries to request messages only. */
fun applyPromptInjections(
    conversation: ChatConversation,
    messages: List<ChatMessage>,
    catalog: PromptInjectionCatalog,
): List<ChatMessage> {
    val config = conversation.config ?: return messages
    if (config.modeInjectionIds.isEmpty() && config.lorebookIds.isEmpty()) return messages

    val injections = buildList {
        catalog.modeInjections
            .asSequence()
            .filter { it.enabled && it.id in config.modeInjectionIds }
            .forEach { add(it) }

        val nonSystemMessages = messages.filter { it.role != ChatRole.SYSTEM }
        catalog.lorebooks.asSequence()
            .filter { it.enabled && it.id in config.lorebookIds }
            .flatMap { it.entries.asSequence() }
            .filter { entry -> entry.enabled && entry.isTriggered(nonSystemMessages) }
            .forEach { add(it) }
    }
        .filter { it.content.isNotBlank() }
        .sortedByDescending { it.priority }
        .take(MAX_ACTIVE_INJECTIONS)
        .groupBy { it.position }

    if (injections.isEmpty()) return messages
    return applyAtPositions(conversation, messages, injections)
}

private fun PromptInjection.Keyword.isTriggered(messages: List<ChatMessage>): Boolean {
    if (constantActive) return true
    if (keywords.isEmpty()) return false
    val depth = scanDepth.coerceIn(0, MAX_SCAN_DEPTH)
    if (depth == 0) return false
    val context = messages.takeLast(depth)
        .joinToString("\n") { it.textContent() }
        .takeLast(MAX_SCAN_CONTEXT_CHARS)
    return keywords.asSequence()
        .filter(String::isNotEmpty)
        .take(MAX_KEYWORDS_PER_ENTRY)
        .any { keyword ->
            if (useRegex) {
                if (keyword.length > MAX_REGEX_PATTERN_CHARS) false
                else runCatching {
                    Regex(keyword, if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE))
                        .containsMatchIn(context)
                }.getOrDefault(false)
            } else if (caseSensitive) {
                context.contains(keyword)
            } else {
                context.contains(keyword, ignoreCase = true)
            }
        }
}

private fun applyAtPositions(
    conversation: ChatConversation,
    messages: List<ChatMessage>,
    byPosition: Map<PromptInjectionPosition, List<PromptInjection>>,
): List<ChatMessage> {
    val result = messages.toMutableList()
    val systemInjections = byPosition[PromptInjectionPosition.BEFORE_SYSTEM_PROMPT].orEmpty() +
        byPosition[PromptInjectionPosition.AFTER_SYSTEM_PROMPT].orEmpty()
    if (systemInjections.isNotEmpty()) {
        val before = byPosition[PromptInjectionPosition.BEFORE_SYSTEM_PROMPT].orEmpty()
        val after = byPosition[PromptInjectionPosition.AFTER_SYSTEM_PROMPT].orEmpty()
        val systemIndex = result.indexOfFirst { it.role == ChatRole.SYSTEM }
        if (systemIndex >= 0) {
            val current = result[systemIndex]
            val originalText = current.parts.filterIsInstance<ChatPart.Text>().joinToString("") { it.text }
            val updatedText = buildString {
                if (before.isNotEmpty()) append(before.joinToString("\n") { it.content }).append('\n')
                append(originalText)
                if (after.isNotEmpty()) append('\n').append(after.joinToString("\n") { it.content })
            }
            result[systemIndex] = current.copy(parts = listOf(ChatPart.Text(updatedText)) + current.parts.filterNot { it is ChatPart.Text })
        } else {
            val text = (before + after).joinToString("\n") { it.content }
            if (text.isNotEmpty()) result.add(0, syntheticMessage(conversation, messages, ChatRole.SYSTEM, text))
        }
    }

    byPosition[PromptInjectionPosition.TOP_OF_CHAT]?.let { top ->
        if (top.isEmpty()) return@let
        var index = result.indexOfFirst { it.role == ChatRole.USER }.takeIf { it >= 0 } ?: result.size
        index = findSafePromptInsertIndex(result, index)
        val synthetic = mergeByRole(conversation, messages, top)
        result.addAll(index, synthetic)
    }
    byPosition[PromptInjectionPosition.BOTTOM_OF_CHAT]?.let { bottom ->
        if (bottom.isEmpty()) return@let
        val index = findSafePromptInsertIndex(result, (result.size - 1).coerceAtLeast(0))
        result.addAll(index, mergeByRole(conversation, messages, bottom))
    }
    byPosition[PromptInjectionPosition.AT_DEPTH]?.let { atDepth ->
        atDepth.groupBy { it.injectDepth.coerceIn(1, MAX_INJECTION_DEPTH) }
            .entries
            .sortedByDescending { it.key }
            .forEach { groupedEntries ->
                val depth = groupedEntries.key
                val entries = groupedEntries.value
                val rawIndex = (result.size - depth).coerceIn(0, result.size)
                result.addAll(findSafePromptInsertIndex(result, rawIndex), mergeByRole(conversation, messages, entries))
            }
    }
    return result
}

private fun mergeByRole(
    conversation: ChatConversation,
    sourceMessages: List<ChatMessage>,
    injections: List<PromptInjection>,
): List<ChatMessage> {
    val time = sourceMessages.lastOrNull()?.createdAtEpochMillis ?: conversation.createdAtEpochMillis
    return injections.groupBy { it.role }.map { (role, entries) ->
        ChatMessage(
            role = if (role == PromptInjectionRole.ASSISTANT) ChatRole.ASSISTANT else ChatRole.USER,
            parts = listOf(ChatPart.Text(entries.joinToString("\n") { it.content })),
            createdAtEpochMillis = time,
        )
    }
}

private fun syntheticMessage(
    conversation: ChatConversation,
    sourceMessages: List<ChatMessage>,
    role: ChatRole,
    text: String,
): ChatMessage = ChatMessage(
    role = role,
    parts = listOf(ChatPart.Text(text)),
    createdAtEpochMillis = sourceMessages.lastOrNull()?.createdAtEpochMillis ?: conversation.createdAtEpochMillis,
)

/** Keeps tool-call assistant turns adjacent to their user/tool context. */
fun findSafePromptInsertIndex(messages: List<ChatMessage>, targetIndex: Int): Int {
    var index = targetIndex.coerceIn(0, messages.size)
    while (index > 0) {
        val previous = messages.getOrNull(index - 1)
        val current = messages.getOrNull(index)
        if (previous?.role == ChatRole.USER && current?.role == ChatRole.ASSISTANT && current.parts.any { it is ChatPart.Tool }) {
            index--
        } else break
    }
    return index
}

private const val MAX_ACTIVE_INJECTIONS = 64
private const val MAX_SCAN_DEPTH = 32
private const val MAX_INJECTION_DEPTH = 64
private const val MAX_SCAN_CONTEXT_CHARS = 24_000
private const val MAX_KEYWORDS_PER_ENTRY = 64
private const val MAX_REGEX_PATTERN_CHARS = 256
