package me.rerere.rikkahub.shared.core.memory

import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MemoryConsolidationTest {
    private fun user(time: Long, text: String = "user $time") = message(ChatRole.USER, time, ChatPart.Text(text))
    private fun assistant(time: Long, vararg parts: ChatPart = arrayOf(ChatPart.Text("reply $time"))) =
        message(ChatRole.ASSISTANT, time, *parts)
    private fun message(role: ChatRole, time: Long, vararg parts: ChatPart, checkpoint: Boolean = false) = ChatMessage(
        role = role,
        parts = parts.toList(),
        createdAtEpochMillis = time,
        isContextCheckpoint = checkpoint,
    )

    @Test
    fun onlyUserTurnsAfterTheCheckpointArePendingAndRegenerationDoesNotRepeatThem() {
        val messages = listOf(user(10), assistant(11), user(20), assistant(21), user(30), assistant(40))
        val pending = pendingMemoryTurns(messages, updatedAt = 50, consolidatedAt = 11)
        assertEquals(listOf(20L, 30L), pending.turns.map { it.userMessage.createdAtEpochMillis })
        assertEquals(listOf("user 20", "reply 21"), pending.turns.first().messages.map { it.value.textContent() })
        assertEquals(50L, pending.consolidatedThrough)

        val regenerated = pendingMemoryTurns(listOf(user(10), assistant(40)), updatedAt = 50, consolidatedAt = 20)
        assertTrue(regenerated.turns.isEmpty())
        assertEquals(50L, regenerated.consolidatedThrough)
    }

    @Test
    fun unfinishedLastTurnWaitsAndDoesNotHoldBackEarlierCompletedTurn() {
        val waiting = assistant(60, ChatPart.Tool("tool-1", "search_web", "{}", output = null))
        val messages = listOf(user(10), assistant(11), user(20), assistant(21), user(30), waiting)
        val result = pendingMemoryTurns(messages, updatedAt = 70, consolidatedAt = 11)
        assertEquals(listOf(20L), result.turns.map { it.userMessage.createdAtEpochMillis })
        assertEquals(29L, result.consolidatedThrough)

        val onlyUnfinished = pendingMemoryTurns(listOf(user(30), assistant(40, ChatPart.Tool("t", "mcp", "{}"))), 50, 29)
        assertTrue(onlyUnfinished.turns.isEmpty())
        assertNull(onlyUnfinished.consolidatedThrough)
    }

    @Test
    fun checkpointsAndMessagesWithoutUserTextAreSkipped() {
        val messages = listOf(
            message(ChatRole.USER, 1, ChatPart.Image("file:///private/image.png")),
            assistant(2),
            message(ChatRole.USER, 3, ChatPart.Text("old summary"), checkpoint = true),
            user(4, "keep this"),
            assistant(5),
        )
        val pending = pendingMemoryTurns(messages, updatedAt = 6, consolidatedAt = 0)
        assertEquals(listOf(3), pending.turns.map { it.position })
        assertEquals(listOf("keep this", "reply 5"), pending.turns.single().messages.map { it.value.textContent() })
        assertEquals(3L, initialMemoryProgress(messages, maxTurns = 12))
    }

    @Test
    fun backlogIsOldestFirstAndEqualTimestampsStillAdvance() {
        val longChat = (1..15).flatMap { turn -> listOf(user((turn * 2 - 1).toLong()), assistant((turn * 2).toLong())) }
        val first = pendingMemoryTurns(longChat, updatedAt = 31, consolidatedAt = 0)
        assertEquals(15, first.totalTurns)
        assertEquals((1..12).map { (it * 2 - 1).toLong() }, first.turns.map { it.userMessage.createdAtEpochMillis })
        assertEquals(24L, first.consolidatedThrough)
        val second = pendingMemoryTurns(longChat, updatedAt = 31, consolidatedAt = first.consolidatedThrough!!)
        assertEquals(listOf(25L, 27L, 29L), second.turns.map { it.userMessage.createdAtEpochMillis })
        assertEquals(31L, second.consolidatedThrough)
        assertEquals(6L, initialMemoryProgress(longChat))

        val imported = (1..14).flatMap { listOf(user(5, "question $it"), assistant(5)) }
        val initial = initialMemoryProgress(imported)
        val importedFirst = pendingMemoryTurns(imported, updatedAt = 5, consolidatedAt = initial)
        assertEquals(12, importedFirst.turns.size)
        assertEquals(5L, importedFirst.consolidatedThrough)
        assertTrue(pendingMemoryTurns(imported, updatedAt = 5, consolidatedAt = 5).turns.isEmpty())
        assertEquals(0L, initialMemoryProgress(emptyList()))
    }

    @Test
    fun scansPastCandidatesWithoutPendingTurnsUntilTheConfirmedLimitIsFilled() = runTest {
        val checked = mutableListOf<Int>()
        val found = collectPendingMemoryConversations((1..20).toList(), limit = 2) { candidate ->
            checked += candidate
            if (candidate > 8) PendingMemoryConversationCandidate("c$candidate", "memory", candidate) else null
        }
        assertEquals(listOf(9, 10), found.map { it.turns })
        assertEquals((1..10).toList(), checked)
    }

    @Test
    fun transcriptLimitsTurnsAndOnlyMarksSuccessfulMemoryWrites() {
        val messages = listOf(
            user(1, "I moved to Hangzhou and want to remember it"),
            assistant(
                2,
                ChatPart.Tool("good", "memory_append", "{}", """{"path":"/areas/move.md","version":"v1"}"""),
                ChatPart.Tool("bad", "memory_write", "{}", """{"error":"Version conflict"}"""),
                ChatPart.Tool("search", "search_web", "{}", """{"path":"/ignored.md"}"""),
                ChatPart.Text("Noted, and this answer is longer than the bound"),
            ),
        )
        val transcript = pendingMemoryTurns(messages, updatedAt = 2, consolidatedAt = 0).turns
            .flatMap(MemoryTurn::messages)
            .toMemoryTranscript(userLength = 19, assistantLength = 10)
        assertEquals(
            "[USER #0]: I moved to Hangzhou...\n\n" +
                "[ASSISTANT #1]: Noted, and...\n\n" +
                "[assistant updated memory: memory_append /areas/move.md]",
            transcript,
        )
    }

    @Test
    fun conversationInputKeepsOnlySixRecentContextMessagesAndBudgetRetainsTheFirstConversation() {
        val messages = buildList {
            add(user(1, "old user"))
            add(assistant(2, ChatPart.Text("first")))
            repeat(8) { index -> add(assistant((3 + index).toLong(), ChatPart.Text("context $index"))) }
            add(user(20, "new user"))
            add(assistant(21, ChatPart.Text("new reply")))
        }
        val pending = pendingMemoryTurns(messages, updatedAt = 22, consolidatedAt = 10)
        val conversation = buildMemoryConsolidationConversation("c1", "Move", messages, pending)
        assertTrue(conversation.recentContext.contains("context 7"))
        assertTrue(conversation.recentContext.contains("context 2"))
        assertTrue(!conversation.recentContext.contains("old user"))
        assertTrue(conversation.newTurns.contains("new user"))

        val candidates = listOf(
            conversation.copy(newTurns = "x".repeat(MAX_MEMORY_TRANSCRIPT_LENGTH + 1)),
            conversation.copy(id = "c2", newTurns = "small"),
        )
        assertEquals(listOf("c1"), withinMemoryTranscriptBudget(candidates).map { it.id })
        assertTrue(withinMemoryTranscriptBudget(candidates, transcriptLimit = 0).isNotEmpty())
    }
}
