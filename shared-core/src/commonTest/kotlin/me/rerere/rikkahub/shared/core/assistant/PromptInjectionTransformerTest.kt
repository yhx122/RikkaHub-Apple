package me.rerere.rikkahub.shared.core.assistant

import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.ConversationConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PromptInjectionTransformerTest {
    @Test
    fun linkedLorebookScansOnlyRecentNonSystemMessagesAndHonorsDepth() {
        val conversation = conversation(lorebooks = setOf("book"))
        val messages = listOf(
            message(ChatRole.SYSTEM, "system has trigger"),
            message(ChatRole.USER, "old trigger"),
            message(ChatRole.ASSISTANT, "reply"),
            message(ChatRole.USER, "latest without it"),
        )
        val entry = keyword(scanDepth = 1)
        val book = PromptLorebook("book", entries = listOf(entry))

        assertFalse(hasInjection(applyPromptInjections(conversation, messages, PromptInjectionCatalog(lorebooks = listOf(book)))))
        val twoMessages = book.copy(entries = listOf(entry.copy(scanDepth = 3)))
        val result = applyPromptInjections(conversation, messages, PromptInjectionCatalog(lorebooks = listOf(twoMessages)))
        assertTrue(hasInjection(result))
        assertEquals("latest without it", result.last().textContent())
    }

    @Test
    fun triggerRulesHonorDisabledBooksConstantActivationRegexAndScanBounds() {
        val conversation = conversation(lorebooks = setOf("book"))
        val messages = listOf(message(ChatRole.USER, "TRIGGER"))
        fun result(entry: PromptInjection.Keyword, enabled: Boolean = true) = applyPromptInjections(
            conversation,
            messages,
            PromptInjectionCatalog(lorebooks = listOf(PromptLorebook("book", enabled = enabled, entries = listOf(entry)))),
        )

        assertTrue(hasInjection(result(keyword(caseSensitive = false))))
        assertFalse(hasInjection(result(keyword(caseSensitive = true))))
        assertFalse(hasInjection(result(keyword(useRegex = true, keywords = listOf("[")))))
        assertTrue(hasInjection(result(keyword(keywords = emptyList(), constantActive = true))))
        assertFalse(hasInjection(result(keyword(scanDepth = 0))))
        assertFalse(hasInjection(result(keyword(), enabled = false)))
        assertTrue(hasInjection(result(keyword(), enabled = true)))
        assertFalse(hasInjection(applyPromptInjections(
            conversation.copy(config = conversation.config?.copy(lorebookIds = emptySet())),
            messages,
            PromptInjectionCatalog(lorebooks = listOf(PromptLorebook("book", entries = listOf(keyword())))),
        )))
    }

    @Test
    fun modeInjectionsRespectLinkedIdsAndPriorityAndApplySystemBoundaries() {
        val conversation = conversation(modes = setOf("before", "after"))
        val source = listOf(message(ChatRole.SYSTEM, "base"), message(ChatRole.USER, "hello"))
        val catalog = PromptInjectionCatalog(
            modeInjections = listOf(
                PromptInjection.Mode("before", priority = 1, position = PromptInjectionPosition.BEFORE_SYSTEM_PROMPT, content = "early"),
                PromptInjection.Mode("after", priority = 4, position = PromptInjectionPosition.AFTER_SYSTEM_PROMPT, content = "late"),
                PromptInjection.Mode("unlinked", position = PromptInjectionPosition.AFTER_SYSTEM_PROMPT, content = "hidden"),
            ),
        )

        val result = applyPromptInjections(conversation, source, catalog)
        assertEquals("early\nbase\nlate", result.first().textContent())
        assertFalse(result.first().textContent().contains("hidden"))
        assertEquals("base", source.first().textContent())
    }

    @Test
    fun topBottomAndClampedDepthInsertionsPreserveToolTurnAdjacency() {
        val conversation = conversation(modes = setOf("top", "bottom", "depth"))
        val user = message(ChatRole.USER, "question")
        val toolAssistant = ChatMessage(
            role = ChatRole.ASSISTANT,
            parts = listOf(ChatPart.Tool("call-1", "lookup", "{}", "result")),
            createdAtEpochMillis = 2,
        )
        val source = listOf(user, toolAssistant)
        val catalog = PromptInjectionCatalog(
            modeInjections = listOf(
                PromptInjection.Mode("top", position = PromptInjectionPosition.TOP_OF_CHAT, content = "top"),
                PromptInjection.Mode("bottom", position = PromptInjectionPosition.BOTTOM_OF_CHAT, content = "bottom"),
                PromptInjection.Mode("depth", position = PromptInjectionPosition.AT_DEPTH, injectDepth = 999, content = "depth"),
            ),
        )

        val result = applyPromptInjections(conversation, source, catalog)
        val toolIndex = result.indexOfFirst { it.parts.any { part -> part is ChatPart.Tool } }
        assertTrue(toolIndex >= 0)
        assertEquals(ChatRole.USER, result.getOrNull(toolIndex - 1)?.role)
        assertEquals("question", result.getOrNull(toolIndex - 1)?.textContent())
        assertTrue(result.any { it.textContent().contains("top") })
        assertTrue(result.any { it.textContent().contains("bottom") })
        assertTrue(result.any { it.textContent().contains("depth") })
    }

    @Test
    fun depthGroupsAreAppliedFromFarthestToNearestForStablePositions() {
        val conversation = conversation(modes = setOf("near", "far"))
        val source = listOf(
            message(ChatRole.USER, "first user"),
            message(ChatRole.ASSISTANT, "first answer"),
            message(ChatRole.USER, "second user"),
            message(ChatRole.ASSISTANT, "second answer"),
        )
        val result = applyPromptInjections(
            conversation,
            source,
            PromptInjectionCatalog(
                modeInjections = listOf(
                    PromptInjection.Mode("near", position = PromptInjectionPosition.AT_DEPTH, injectDepth = 1, content = "near"),
                    PromptInjection.Mode("far", position = PromptInjectionPosition.AT_DEPTH, injectDepth = 3, content = "far"),
                ),
            ),
        )

        assertEquals(
            listOf("first user", "far", "first answer", "second user", "near", "second answer"),
            result.map(ChatMessage::textContent),
        )
    }

    private fun conversation(
        modes: Set<String> = emptySet(),
        lorebooks: Set<String> = emptySet(),
    ) = ChatConversation(
        id = "conversation",
        assistantId = "assistant",
        createdAtEpochMillis = 1,
        config = ConversationConfig(modeInjectionIds = modes, lorebookIds = lorebooks),
    )

    private fun message(role: ChatRole, text: String) = ChatMessage(
        role = role,
        parts = listOf(ChatPart.Text(text)),
        createdAtEpochMillis = 1,
    )

    private fun keyword(
        scanDepth: Int = 4,
        caseSensitive: Boolean = false,
        useRegex: Boolean = false,
        keywords: List<String> = listOf("trigger"),
        constantActive: Boolean = false,
    ) = PromptInjection.Keyword(
        id = "entry",
        content = "lorebook entry",
        scanDepth = scanDepth,
        caseSensitive = caseSensitive,
        useRegex = useRegex,
        keywords = keywords,
        constantActive = constantActive,
    )

    private fun hasInjection(messages: List<ChatMessage>) = messages.any { it.textContent().contains("lorebook entry") }
}
