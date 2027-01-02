package me.rerere.rikkahub.shared.core.chat

import kotlinx.coroutines.awaitCancellation
import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.shared.core.provider.ChatStreamEvent
import me.rerere.rikkahub.shared.core.provider.ChatStreamTransport
import me.rerere.rikkahub.shared.core.provider.OpenAiToolDefinition
import me.rerere.rikkahub.shared.core.provider.ProviderHttpException
import me.rerere.rikkahub.shared.core.skills.SkillRepositoryResult
import me.rerere.rikkahub.shared.core.skills.SkillRepositoryUnavailableException
import me.rerere.rikkahub.shared.core.tools.FunctionToolRegistry
import me.rerere.rikkahub.shared.core.tools.RegisteredFunctionTool
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class StreamingChatSessionTest {
    @Test
    fun sequentialToolCallsReturnEachResultBeforeFinalAssistantAnswer() = runTest {
        val receivedResults = mutableListOf<Pair<String, String?>>()
        var request = 0
        val registry = FunctionToolRegistry(
            listOf(
                RegisteredFunctionTool(OpenAiToolDefinition("first_step", "First step", "{}")) {
                    JsonObject(mapOf("value" to kotlinx.serialization.json.JsonPrimitive("alpha")))
                },
                RegisteredFunctionTool(OpenAiToolDefinition("second_step", "Second step", "{}")) {
                    JsonObject(mapOf("value" to kotlinx.serialization.json.JsonPrimitive("beta")))
                },
            ),
        )
        val session = StreamingChatSession(
            initialConversation = ChatConversation("multi-step", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                request++
                receivedResults += request.toString() to messages.lastOrNull { it.role == ChatRole.TOOL }?.textContent()
                flow {
                    when (request) {
                        1 -> emit(ChatStreamEvent.ToolCallDelta(0, "first-call", "first_step", "{}"))
                        2 -> emit(ChatStreamEvent.ToolCallDelta(0, "second-call", "second_step", "{}"))
                        else -> emit(ChatStreamEvent.TextDelta("Both steps completed."))
                    }
                }
            },
            toolRegistry = registry,
        )

        session.send(listOf(ChatPart.Text("Run two steps")))!!.join()

        assertEquals(3, request)
        assertEquals(
            listOf("1" to null, "2" to "{\"value\":\"alpha\"}", "3" to "{\"value\":\"beta\"}"),
            receivedResults,
        )
        assertEquals("Both steps completed.", session.snapshot.value.conversation.selectedMessages.last().textContent())
        assertEquals(2, session.snapshot.value.conversation.selectedMessages.count { it.role == ChatRole.TOOL })
        assertFalse(session.snapshot.value.isGenerating)
    }

    @Test
    fun completedToolResultIsPersistedBeforeLaterToolCancellation() = runTest {
        val executions = mutableListOf<String>()
        val registry = FunctionToolRegistry(
            listOf(
                RegisteredFunctionTool(OpenAiToolDefinition("first", "First", "{}")) {
                    executions += "first"
                    JsonObject(mapOf("ok" to kotlinx.serialization.json.JsonPrimitive(true)))
                },
                RegisteredFunctionTool(OpenAiToolDefinition("second", "Second", "{}")) {
                    executions += "second"
                    throw kotlinx.coroutines.CancellationException("cancelled")
                },
            ),
        )
        val session = StreamingChatSession(
            initialConversation = ChatConversation("tool-cancel", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ ->
                flow {
                    emit(ChatStreamEvent.ToolCallDelta(0, "first-call", "first", "{}"))
                    emit(ChatStreamEvent.ToolCallDelta(1, "second-call", "second", "{}"))
                }
            },
            toolRegistry = registry,
        )

        session.send(listOf(ChatPart.Text("run both tools")))!!.join()

        val snapshot = session.snapshot.value
        val tools = snapshot.conversation.selectedMessages.flatMap(ChatMessage::parts).filterIsInstance<ChatPart.Tool>()
        assertEquals(listOf("first", "second"), executions)
        assertTrue(snapshot.wasStopped)
        assertEquals(2, tools.size)
        assertEquals("{\"ok\":true}", tools.single { it.callId == "first-call" }.output)
        assertTrue(tools.single { it.callId == "second-call" }.output.orEmpty().contains("tool_execution_interrupted"))
        assertTrue(snapshot.conversation.selectedMessages.any { it.role == ChatRole.TOOL && it.toolCallId == "first-call" })
    }

    @Test
    fun selectedSkillStorageFailureIsActionableAndDoesNotExposeRepositoryDetails() = runTest {
        val session = StreamingChatSession(
            initialConversation = ChatConversation("skill-storage-failure", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ ->
                throw SkillRepositoryUnavailableException(SkillRepositoryResult.Reason.PERSISTENCE_FAILED)
            },
        )

        session.send(listOf(ChatPart.Text("Use the selected skill")))!!.join()

        assertEquals(
            "Selected Skills are unavailable. Check Skill storage and try again.",
            session.snapshot.value.errorMessage,
        )
        assertFalse(session.snapshot.value.errorMessage.orEmpty().contains("persistence_failed"))
    }

    @Test
    fun persistedApprovedToolCallResumesAfterSessionRestore() = runTest {
        var executions = 0
        var sentToolResult: String? = null
        val tool = ChatPart.Tool("restored-call", "write", "{}", approval = ToolApproval.APPROVED)
        val conversation = ChatConversation(
            id = "restored",
            assistantId = "assistant",
            nodes = listOf(
                MessageNode("user-node", listOf(ChatMessage("user", ChatRole.USER, listOf(ChatPart.Text("write")), 1))),
                MessageNode("assistant-node", listOf(ChatMessage("assistant", ChatRole.ASSISTANT, listOf(tool), 2))),
            ),
            createdAtEpochMillis = 1,
        )
        val registry = FunctionToolRegistry(
            listOf(RegisteredFunctionTool(
                definition = OpenAiToolDefinition("write", "Write", "{}"),
                requiresApproval = { true },
            ) { executions++; JsonObject(mapOf("ok" to kotlinx.serialization.json.JsonPrimitive(true))) }),
        )
        val session = StreamingChatSession(
            initialConversation = conversation,
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                flow {
                    sentToolResult = messages.lastOrNull { it.role == ChatRole.TOOL }?.textContent()
                    emit(ChatStreamEvent.TextDelta("restored"))
                }
            },
        )

        assertTrue(session.updateToolRegistry(registry))
        runCurrent()

        assertEquals(1, executions)
        assertEquals("{\"ok\":true}", sentToolResult)
        assertEquals("restored", session.snapshot.value.conversation.selectedMessages.last().textContent())
        assertFalse(session.isAwaitingToolApproval)
    }

    @Test
    fun restoredApprovedBatchSkipsPersistedSuccessAndExecutesRemainingTool() = runTest {
        var firstExecutions = 0
        var secondExecutions = 0
        var sentResults: Set<String> = emptySet()
        val conversation = ChatConversation(
            id = "restored-partial-batch",
            assistantId = "assistant",
            nodes = listOf(
                MessageNode("user-node", listOf(ChatMessage("user", ChatRole.USER, listOf(ChatPart.Text("finish steps")), 1))),
                MessageNode("assistant-node", listOf(ChatMessage(
                    "assistant",
                    ChatRole.ASSISTANT,
                    listOf(
                        ChatPart.Tool("first-call", "first", "{}", output = "{\"step\":\"already-done\"}", approval = ToolApproval.APPROVED),
                        ChatPart.Tool("second-call", "second", "{}", approval = ToolApproval.APPROVED),
                    ),
                    2,
                ))),
            ),
            createdAtEpochMillis = 1,
        )
        val registry = FunctionToolRegistry(
            listOf(
                RegisteredFunctionTool(OpenAiToolDefinition("first", "First step", "{}"), requiresApproval = { true }) {
                    firstExecutions++
                    JsonObject(emptyMap())
                },
                RegisteredFunctionTool(OpenAiToolDefinition("second", "Second step", "{}"), requiresApproval = { true }) {
                    secondExecutions++
                    JsonObject(mapOf("step" to kotlinx.serialization.json.JsonPrimitive("finished")))
                },
            ),
        )
        val session = StreamingChatSession(
            initialConversation = conversation,
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                sentResults = messages.filter { it.role == ChatRole.TOOL }.mapNotNull { it.toolCallId }.toSet()
                flow { emit(ChatStreamEvent.TextDelta("recovered")) }
            },
            toolRegistry = registry,
        )

        runCurrent()

        assertEquals(0, firstExecutions)
        assertEquals(1, secondExecutions)
        assertEquals(setOf("first-call", "second-call"), sentResults)
        assertTrue(session.snapshot.value.conversation.selectedMessages.last().textContent().contains("recovered"))
    }

    @Test
    fun restoredToolBatchCountsTowardConfiguredRoundLimit() = runTest {
        var followupToolExecutions = 0
        var providerTurns = 0
        val conversation = ChatConversation(
            id = "restored-round-limit",
            assistantId = "assistant",
            nodes = listOf(
                MessageNode("previous-round", listOf(ChatMessage(
                    "previous-assistant",
                    ChatRole.ASSISTANT,
                    listOf(ChatPart.Tool("previous-call", "previous", "{}", output = "{}", approval = ToolApproval.AUTO)),
                    1,
                ))),
                MessageNode("interrupted-round", listOf(ChatMessage(
                    "interrupted-assistant",
                    ChatRole.ASSISTANT,
                    listOf(ChatPart.Tool(
                        "interrupted-call",
                        "interrupted",
                        "{}",
                        output = "{\"error\":\"tool_execution_interrupted\",\"message\":\"The tool may have completed. It was not automatically repeated.\"}",
                        approval = ToolApproval.APPROVED,
                    )),
                    2,
                ))),
            ),
            createdAtEpochMillis = 1,
        )
        val registry = FunctionToolRegistry(
            listOf(
                RegisteredFunctionTool(OpenAiToolDefinition("interrupted", "Interrupted", "{}")) {
                    error("An uncertain side effect must not run again")
                },
                RegisteredFunctionTool(OpenAiToolDefinition("followup", "Follow up", "{}")) {
                    followupToolExecutions++
                    JsonObject(emptyMap())
                },
            ),
        )
        val session = StreamingChatSession(
            initialConversation = conversation,
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ ->
                providerTurns++
                flow { emit(ChatStreamEvent.ToolCallDelta(0, "followup-call", "followup", "{}")) }
            },
            toolRegistry = registry,
            maxToolRounds = 2,
        )

        runCurrent()

        assertEquals(1, providerTurns)
        assertEquals(0, followupToolExecutions)
        assertEquals("The tool execution limit was reached.", session.snapshot.value.errorMessage)
    }

    @Test
    fun persistedPendingToolCallKeepsApprovalEvenWhenCurrentRegistryWouldAutoExecute() = runTest {
        var executions = 0
        val conversation = ChatConversation(
            id = "restored-pending",
            assistantId = "assistant",
            nodes = listOf(MessageNode("assistant-node", listOf(ChatMessage(
                "assistant", ChatRole.ASSISTANT,
                listOf(ChatPart.Tool("pending-call", "write", "{}", approval = ToolApproval.PENDING)),
                2,
            )))),
            createdAtEpochMillis = 1,
        )
        val registry = FunctionToolRegistry(
            listOf(RegisteredFunctionTool(
                definition = OpenAiToolDefinition("write", "Write", "{}"),
                requiresApproval = { false },
            ) { executions++; JsonObject(emptyMap()) }),
        )
        val session = StreamingChatSession(
            initialConversation = conversation,
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ -> flow { emit(ChatStreamEvent.TextDelta("done")) } },
            toolRegistry = registry,
        )

        assertEquals(setOf("pending-call"), session.snapshot.value.pendingToolCallIds)
        assertTrue(session.isAwaitingToolApproval)
        assertEquals(0, executions)
        assertTrue(session.resolveToolApproval("pending-call", approved = true))
        runCurrent()
        assertEquals(1, executions)
        assertFalse(session.isAwaitingToolApproval)
    }

    @Test
    fun restoredMcpApprovalWaitsOfflineAndBecomesActionableAfterRegistryReconnect() = runTest {
        var executions = 0
        val conversation = ChatConversation(
            id = "restored-offline-mcp-pending",
            assistantId = "assistant",
            nodes = listOf(MessageNode("assistant-node", listOf(ChatMessage(
                "assistant", ChatRole.ASSISTANT,
                listOf(ChatPart.Tool("mcp-call", "mcp_0", "{}", approval = ToolApproval.PENDING)),
                2,
            )))),
            createdAtEpochMillis = 1,
        )
        val session = StreamingChatSession(
            initialConversation = conversation,
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ -> flow { emit(ChatStreamEvent.TextDelta("done")) } },
            toolRegistry = FunctionToolRegistry(emptyList()),
        )

        assertEquals(setOf("mcp-call"), session.snapshot.value.unavailableToolCallIds)
        assertTrue(session.snapshot.value.pendingToolCallIds.isEmpty())
        assertFalse(session.resolveToolApproval("mcp-call", approved = true))

        val registry = FunctionToolRegistry(listOf(RegisteredFunctionTool(
            OpenAiToolDefinition("mcp_0", "Remote MCP tool", "{}"),
            requiresApproval = { true },
        ) { executions++; JsonObject(emptyMap()) }))
        assertTrue(session.updateToolRegistry(registry))
        assertEquals(setOf("mcp-call"), session.snapshot.value.pendingToolCallIds)
        assertTrue(session.snapshot.value.unavailableToolCallIds.isEmpty())
        assertEquals(0, executions)

        assertTrue(session.resolveToolApproval("mcp-call", approved = true))
        runCurrent()
        assertEquals(1, executions)
        assertEquals(
            ToolApproval.APPROVED,
            session.snapshot.value.conversation.selectedMessages
                .flatMap(ChatMessage::parts).filterIsInstance<ChatPart.Tool>().single().approval,
        )
    }

    @Test
    fun restoredApprovedMcpCallWaitsOfflineAndRunsOnceAfterRegistryReconnect() = runTest {
        var executions = 0
        val conversation = ChatConversation(
            id = "restored-offline-mcp-approved",
            assistantId = "assistant",
            nodes = listOf(MessageNode("assistant-node", listOf(ChatMessage(
                "assistant", ChatRole.ASSISTANT,
                listOf(ChatPart.Tool("mcp-approved", "mcp_0", "{}", approval = ToolApproval.APPROVED)),
                2,
            )))),
            createdAtEpochMillis = 1,
        )
        val session = StreamingChatSession(
            initialConversation = conversation,
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ -> flow { emit(ChatStreamEvent.TextDelta("resumed")) } },
            toolRegistry = FunctionToolRegistry(emptyList()),
        )

        assertEquals(setOf("mcp-approved"), session.snapshot.value.unavailableToolCallIds)
        assertEquals(ToolApproval.APPROVED, session.snapshot.value.conversation.selectedMessages
            .flatMap(ChatMessage::parts).filterIsInstance<ChatPart.Tool>().single().approval)
        assertEquals(0, executions)

        assertTrue(session.updateToolRegistry(FunctionToolRegistry(listOf(RegisteredFunctionTool(
            OpenAiToolDefinition("mcp_0", "Remote MCP tool", "{}"),
            requiresApproval = { true },
        ) { executions++; JsonObject(emptyMap()) }))))
        runCurrent()
        assertEquals(1, executions)
        assertTrue(session.snapshot.value.unavailableToolCallIds.isEmpty())
        assertTrue(session.snapshot.value.conversation.selectedMessages
            .flatMap(ChatMessage::parts).filterIsInstance<ChatPart.Tool>().single().output != null)
    }

    @Test
    fun toolRegistryCanBeReboundBetweenTurns() = runTest {
        val session = StreamingChatSession(
            initialConversation = ChatConversation("conversation", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ -> flow { } },
        )
        val registry = FunctionToolRegistry(
            listOf(RegisteredFunctionTool(OpenAiToolDefinition("search_web", "search", "{\"type\":\"object\"}")) { JsonObject(emptyMap()) }),
        )

        assertTrue(session.updateToolRegistry(registry))
        assertTrue(session.updateToolRegistry(null))
    }

    @Test
    fun conversationSystemPromptIsPrependedToProviderContextWithoutChangingHistory() = runTest {
        var sent: List<ChatMessage>? = null
        val session = StreamingChatSession(
            initialConversation = ChatConversation(
                id = "conversation",
                assistantId = "assistant",
                createdAtEpochMillis = 1,
                systemPrompt = "Answer as a concise tutor.",
            ),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                sent = messages
                flow { emit(ChatStreamEvent.Finished("stop")) }
            },
        )

        session.send(listOf(ChatPart.Text("question")))!!.join()

        assertEquals(listOf(ChatRole.SYSTEM, ChatRole.USER), sent?.map(ChatMessage::role))
        assertEquals("Answer as a concise tutor.", sent?.first()?.textContent())
        assertEquals(listOf(ChatRole.USER, ChatRole.ASSISTANT), session.snapshot.value.conversation.selectedMessages.map(ChatMessage::role))
    }

    @Test
    fun updateConfigKeepsExistingMessages() = runTest {
        val user = ChatMessage("user", ChatRole.USER, listOf(ChatPart.Text("kept")), 1)
        val conversation = ChatConversation(
            id = "conversation",
            assistantId = "assistant",
            nodes = listOf(MessageNode("user-node", listOf(user))),
            createdAtEpochMillis = 1,
        )
        val session = StreamingChatSession(
            initialConversation = conversation,
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ -> flow { } },
        )

        assertTrue(session.updateConfig(ConversationConfig(providerId = "profile", modelId = "model")))
        assertEquals(listOf(user), session.snapshot.value.conversation.selectedMessages)
        assertEquals("profile", session.snapshot.value.conversation.config?.providerId)
    }

    @Test
    fun selectBranchChangesOnlyTheSelectedAlternative() = runTest {
        val first = ChatMessage("first", ChatRole.ASSISTANT, listOf(ChatPart.Text("first")), 1)
        val second = ChatMessage("second", ChatRole.ASSISTANT, listOf(ChatPart.Text("second")), 2)
        val conversation = ChatConversation(
            id = "conversation",
            assistantId = "assistant",
            nodes = listOf(MessageNode("answer-node", listOf(first, second), selectedIndex = 0)),
            createdAtEpochMillis = 1,
        )
        val session = StreamingChatSession(
            initialConversation = conversation,
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ -> flow { } },
        )

        assertTrue(session.selectBranch("answer-node", 1))
        assertEquals("second", session.snapshot.value.conversation.selectedMessages.single().textContent())
        assertEquals(2, session.snapshot.value.conversation.nodes.single().alternatives.size)
    }

    @Test
    fun nodeFavoriteUpdatesSessionSnapshotByNodeIdAndIsIdempotent() = runTest {
        val node = MessageNode(
            "answer-node",
            listOf(ChatMessage("answer", ChatRole.ASSISTANT, listOf(ChatPart.Text("answer")), 1)),
        )
        val session = StreamingChatSession(
            initialConversation = ChatConversation("conversation", "assistant", nodes = listOf(node), createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ -> flow { } },
        )

        val updated = session.setNodeFavorite("answer-node", true)

        assertTrue(updated?.nodes?.single()?.isFavorite == true)
        assertTrue(session.snapshot.value.conversation.nodes.single().isFavorite)
        assertSame(updated, session.setNodeFavorite("answer-node", true))
        assertNull(session.setNodeFavorite("missing", true))
    }

    @Test
    fun sendPersistsStreamedTextReasoningAndUsageWithUserContext() = runTest {
        var contextSeen: List<ChatMessage>? = null
        val transport = ChatStreamTransport { _, messages ->
            contextSeen = messages
            flow {
                emit(ChatStreamEvent.ReasoningDelta("thinking"))
                emit(ChatStreamEvent.TextDelta("answer"))
                emit(ChatStreamEvent.Usage(ChatUsage(promptTokens = 4, completionTokens = 2, totalTokens = 6)))
                emit(ChatStreamEvent.Finished("stop"))
            }
        }
        var nextId = 0
        var now = 100L
        val session = StreamingChatSession(
            initialConversation = ChatConversation("conversation", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = transport,
            nowMillis = { now++ },
            newId = { "id-${nextId++}" },
        )

        session.send(listOf(ChatPart.Text("question")))!!.join()

        val snapshot = session.snapshot.value
        assertFalse(snapshot.isGenerating)
        assertNull(snapshot.errorMessage)
        assertEquals(listOf(ChatRole.USER, ChatRole.ASSISTANT), snapshot.conversation.selectedMessages.map { it.role })
        assertEquals("question", contextSeen?.single()?.textContent())
        assertEquals("answer", snapshot.conversation.selectedMessages.last().textContent())
        assertEquals("thinking", snapshot.conversation.selectedMessages.last().reasoningContent())
        assertEquals(6, snapshot.conversation.selectedMessages.last().usage?.totalTokens)
        assertNotNull(snapshot.conversation.selectedMessages.last().finishedAtEpochMillis)
    }

    @Test
    fun regenerateAddsAndSelectsAnAlternativeAtTheExistingAssistantNode() = runTest {
        val originalUser = ChatMessage(
            id = "user-message",
            role = ChatRole.USER,
            parts = listOf(ChatPart.Text("question")),
            createdAtEpochMillis = 1,
        )
        val originalAnswer = ChatMessage(
            id = "old-answer",
            role = ChatRole.ASSISTANT,
            parts = listOf(ChatPart.Text("old")),
            createdAtEpochMillis = 2,
        )
        val conversation = ChatConversation(
            id = "conversation",
            assistantId = "assistant",
            nodes = listOf(
                MessageNode("user-node", listOf(originalUser)),
                MessageNode("answer-node", listOf(originalAnswer)),
            ),
            createdAtEpochMillis = 1,
        )
        val transport = ChatStreamTransport { _, messages ->
            assertEquals("question", messages.single().textContent())
            flow { emit(ChatStreamEvent.TextDelta("new")) }
        }
        val session = StreamingChatSession(
            initialConversation = conversation,
            scope = backgroundScope,
            transport = transport,
            nowMillis = { 10 },
            newId = { "new-answer" },
        )

        session.regenerateLastAnswer()!!.join()

        val answerNode = session.snapshot.value.conversation.nodes.last()
        assertEquals(2, answerNode.alternatives.size)
        assertEquals(1, answerNode.selectedIndex)
        assertEquals("new", answerNode.selected?.textContent())
        assertEquals("old", answerNode.alternatives.first().textContent())
    }

    @Test
    fun regenerateAtEarlierAssistantKeepsLaterHistoryAndUsesOnlyEarlierContext() = runTest {
        val firstUser = ChatMessage("user-one", ChatRole.USER, listOf(ChatPart.Text("first question")), 1)
        val oldAnswer = ChatMessage("answer-old", ChatRole.ASSISTANT, listOf(ChatPart.Text("old answer")), 2)
        val otherAnswer = ChatMessage("answer-other", ChatRole.ASSISTANT, listOf(ChatPart.Text("other branch")), 3)
        val laterUser = ChatMessage("user-two", ChatRole.USER, listOf(ChatPart.Text("later question")), 4)
        val laterAnswer = ChatMessage("answer-two", ChatRole.ASSISTANT, listOf(ChatPart.Text("later answer")), 5)
        val conversation = ChatConversation(
            id = "conversation",
            assistantId = "assistant",
            nodes = listOf(
                MessageNode("user-one-node", listOf(firstUser)),
                MessageNode("answer-one-node", listOf(oldAnswer, otherAnswer), selectedIndex = 1),
                MessageNode("user-two-node", listOf(laterUser)),
                MessageNode("answer-two-node", listOf(laterAnswer)),
            ),
            createdAtEpochMillis = 1,
        )
        var contextSeen: List<ChatMessage>? = null
        val session = StreamingChatSession(
            initialConversation = conversation,
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                contextSeen = messages
                flow { emit(ChatStreamEvent.TextDelta("new answer")) }
            },
            nowMillis = { 10 },
            newId = { "answer-new" },
        )

        session.regenerateAtMessage("answer-old")!!.join()

        val updated = session.snapshot.value.conversation
        assertEquals(listOf("first question"), contextSeen?.map(ChatMessage::textContent))
        assertEquals(listOf("user-one-node", "answer-one-node", "user-two-node", "answer-two-node"), updated.nodes.map(MessageNode::id))
        assertEquals("new answer", updated.nodes[1].selected?.textContent())
        assertEquals(3, updated.nodes[1].alternatives.size)
        assertEquals("old answer", updated.nodes[1].alternatives.first().textContent())
        assertEquals("other branch", updated.nodes[1].alternatives[1].textContent())
        assertEquals("later answer", updated.nodes.last().selected?.textContent())
    }

    @Test
    fun regenerateAtEarlierUserDropsLaterNodesAndRepliesToSelectedUserBranch() = runTest {
        val firstUser = ChatMessage("user-one", ChatRole.USER, listOf(ChatPart.Text("first question")), 1)
        val alternativeUser = ChatMessage("user-one-alt", ChatRole.USER, listOf(ChatPart.Text("alternate question")), 2)
        val oldAnswer = ChatMessage("answer-old", ChatRole.ASSISTANT, listOf(ChatPart.Text("old answer")), 3)
        val laterUser = ChatMessage("user-two", ChatRole.USER, listOf(ChatPart.Text("later question")), 4)
        val conversation = ChatConversation(
            id = "conversation",
            assistantId = "assistant",
            nodes = listOf(
                MessageNode("user-one-node", listOf(firstUser, alternativeUser), selectedIndex = 1),
                MessageNode("answer-one-node", listOf(oldAnswer)),
                MessageNode("user-two-node", listOf(laterUser)),
            ),
            createdAtEpochMillis = 1,
        )
        var contextSeen: List<ChatMessage>? = null
        val session = StreamingChatSession(
            initialConversation = conversation,
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                contextSeen = messages
                flow { emit(ChatStreamEvent.TextDelta("new answer")) }
            },
            nowMillis = { 10 },
            newId = { "answer-new" },
        )

        session.regenerateAtMessage("user-one")!!.join()

        val updated = session.snapshot.value.conversation
        assertEquals(listOf("first question"), contextSeen?.map(ChatMessage::textContent))
        assertEquals(listOf("user-one-node", "answer-new"), updated.nodes.map(MessageNode::id))
        assertEquals("user-one", updated.nodes.first().selected?.id)
        assertEquals("new answer", updated.nodes.last().selected?.textContent())
    }

    @Test
    fun failedAnswerCanBeRetriedAsAnotherSelectedAlternative() = runTest {
        var requestCount = 0
        var nextId = 0
        val session = StreamingChatSession(
            initialConversation = ChatConversation("conversation", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ ->
                requestCount++
                if (requestCount == 1) flow { throw IllegalStateException("offline") }
                else flow { emit(ChatStreamEvent.TextDelta("retried")) }
            },
            nowMillis = { 10 },
            newId = { "retry-${nextId++}" },
        )

        session.send(listOf(ChatPart.Text("question")))!!.join()
        assertNotNull(session.snapshot.value.errorMessage)
        session.regenerateLastAnswer()!!.join()

        val answerNode = session.snapshot.value.conversation.nodes.last()
        assertNull(session.snapshot.value.errorMessage)
        assertEquals(2, answerNode.alternatives.size)
        assertEquals("retried", answerNode.selected?.textContent())
    }

    @Test
    fun retriesOneTransientHttpFailureBeforeAnyStreamEvent() = runTest {
        var requests = 0
        val session = StreamingChatSession(
            initialConversation = ChatConversation("transient-http-retry", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ ->
                requests++
                if (requests == 1) throw ProviderHttpException(503)
                flow { emit(ChatStreamEvent.TextDelta("recovered")) }
            },
        )

        session.send(listOf(ChatPart.Text("try this")))!!.join()

        assertEquals(2, requests)
        assertEquals("recovered", session.snapshot.value.conversation.selectedMessages.last().textContent())
        assertNull(session.snapshot.value.errorMessage)
    }

    @Test
    fun doesNotRetryTransientHttpFailureAfterPartialOutput() = runTest {
        var requests = 0
        val session = StreamingChatSession(
            initialConversation = ChatConversation("partial-http-no-retry", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ ->
                requests++
                flow {
                    emit(ChatStreamEvent.TextDelta("partial"))
                    throw ProviderHttpException(503)
                }
            },
        )

        session.send(listOf(ChatPart.Text("try this")))!!.join()

        assertEquals(1, requests)
        assertEquals("partial", session.snapshot.value.conversation.selectedMessages.last().textContent())
        assertEquals("Provider request failed (HTTP 503).", session.snapshot.value.errorMessage)
    }

    @Test
    fun doesNotRetryNonTransientProviderHttpStatus() = runTest {
        var requests = 0
        val session = StreamingChatSession(
            initialConversation = ChatConversation("non-transient-http", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ ->
                requests++
                throw ProviderHttpException(400)
            },
        )

        session.send(listOf(ChatPart.Text("try this")))!!.join()

        assertEquals(1, requests)
        assertEquals("Provider request failed (HTTP 400).", session.snapshot.value.errorMessage)
    }

    @Test
    fun editLastUserMessagePreservesBranchesAndStreamsWithEditedContext() = runTest {
        val contextReply = ChatMessage("context", ChatRole.ASSISTANT, listOf(ChatPart.Text("earlier context")), 1)
        val oldUser = ChatMessage("old-user", ChatRole.USER, listOf(ChatPart.Text("old question")), 2)
        val userAlternative = ChatMessage("other-user", ChatRole.USER, listOf(ChatPart.Text("other question")), 3)
        val oldAnswer = ChatMessage("old-answer", ChatRole.ASSISTANT, listOf(ChatPart.Text("old answer")), 4)
        val answerAlternative = ChatMessage("other-answer", ChatRole.ASSISTANT, listOf(ChatPart.Text("other answer")), 5)
        val conversation = ChatConversation(
            id = "conversation",
            assistantId = "assistant",
            nodes = listOf(
                MessageNode("context-node", listOf(contextReply)),
                MessageNode("user-node", listOf(oldUser, userAlternative), selectedIndex = 0),
                MessageNode("answer-node", listOf(oldAnswer, answerAlternative), selectedIndex = 0),
            ),
            createdAtEpochMillis = 1,
        )
        var contextSeen: List<ChatMessage>? = null
        var nextId = 0
        val session = StreamingChatSession(
            initialConversation = conversation,
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                contextSeen = messages
                flow { emit(ChatStreamEvent.TextDelta("new answer")) }
            },
            nowMillis = { 10 },
            newId = { "edited-${nextId++}" },
        )

        session.editLastUserMessage(listOf(ChatPart.Text("edited prompt")))!!.join()

        val updated = session.snapshot.value.conversation
        val userNode = updated.nodes[1]
        val answerNode = updated.nodes[2]
        assertEquals(listOf("earlier context", "edited prompt"), contextSeen?.map(ChatMessage::textContent))
        assertEquals(3, updated.nodes.size)
        assertEquals(3, userNode.alternatives.size)
        assertEquals(2, userNode.selectedIndex)
        assertEquals("edited prompt", userNode.selected?.textContent())
        assertEquals("old question", userNode.alternatives.first().textContent())
        assertEquals(3, answerNode.alternatives.size)
        assertEquals(2, answerNode.selectedIndex)
        assertEquals("new answer", answerNode.selected?.textContent())
        assertEquals("old answer", answerNode.alternatives.first().textContent())
    }

    @Test
    fun editsContextCheckpointInPlaceAndPreservesItsIdentity() = runTest {
        val checkpoint = ChatMessage(
            id = "checkpoint",
            role = ChatRole.ASSISTANT,
            parts = listOf(ChatPart.Text("old summary")),
            createdAtEpochMillis = 3,
            isContextCheckpoint = true,
        )
        val session = StreamingChatSession(
            initialConversation = ChatConversation(
                id = "conversation",
                assistantId = "assistant",
                nodes = listOf(MessageNode("checkpoint-node", listOf(checkpoint))),
                createdAtEpochMillis = 1,
            ),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ -> flow { } },
            nowMillis = { 10 },
        )

        assertTrue(session.editContextCheckpoint("checkpoint", listOf(ChatPart.Text("edited summary"))))

        val updated = session.snapshot.value.conversation
        val edited = updated.nodes.single().selected
        assertEquals(1, updated.nodes.size)
        assertEquals("checkpoint", edited?.id)
        assertEquals("edited summary", edited?.textContent())
        assertTrue(edited?.isContextCheckpoint == true)
        assertEquals(10, updated.updatedAtEpochMillis)
    }

    @Test
    fun deletesContextCheckpointNodeAndPreservesSiblingAlternatives() = runTest {
        val checkpoint = ChatMessage(
            id = "checkpoint",
            role = ChatRole.ASSISTANT,
            parts = listOf(ChatPart.Text("summary")),
            createdAtEpochMillis = 3,
            isContextCheckpoint = true,
        )
        val sibling = ChatMessage("sibling", ChatRole.ASSISTANT, listOf(ChatPart.Text("sibling")), 4)
        val trailing = ChatMessage("trailing", ChatRole.USER, listOf(ChatPart.Text("next")), 5)
        val session = StreamingChatSession(
            initialConversation = ChatConversation(
                id = "conversation",
                assistantId = "assistant",
                nodes = listOf(
                    MessageNode("checkpoint-node", listOf(checkpoint)),
                    MessageNode("branch-node", listOf(checkpoint.copy(id = "other"), sibling), selectedIndex = 1),
                    MessageNode("trailing-node", listOf(trailing)),
                ),
                createdAtEpochMillis = 1,
            ),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ -> flow { } },
        )

        assertTrue(session.deleteMessage("checkpoint"))
        assertTrue(session.deleteMessage("sibling"))

        val nodes = session.snapshot.value.conversation.nodes
        assertEquals(listOf("branch-node", "trailing-node"), nodes.map { it.id })
        assertEquals(listOf("other"), nodes.first().alternatives.map { it.id })
        assertEquals(0, nodes.first().selectedIndex)
        assertFalse(session.deleteMessage("missing"))
    }

    @Test
    fun messageDeletionIsBlockedWhileGenerationIsActive() = runTest {
        val existing = ChatMessage("existing", ChatRole.USER, listOf(ChatPart.Text("keep")), 1)
        val session = StreamingChatSession(
            initialConversation = ChatConversation(
                id = "conversation",
                assistantId = "assistant",
                nodes = listOf(MessageNode("existing-node", listOf(existing))),
                createdAtEpochMillis = 1,
            ),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ -> flow { awaitCancellation() } },
        )

        val generation = assertNotNull(session.send(listOf(ChatPart.Text("question"))))
        runCurrent()
        assertTrue(session.snapshot.value.isGenerating)
        assertFalse(session.deleteMessage("existing"))
        session.stop()
        generation.join()
        assertEquals("existing", session.snapshot.value.conversation.nodes.first().selected?.id)
    }

    @Test
    fun editingOlderUserMessageCreatesSelectedAlternativeAndKeepsLaterNodes() = runTest {
        val original = ChatMessage("old-user", ChatRole.USER, listOf(ChatPart.Text("original")), 1)
        val priorAlternative = ChatMessage("prior-user", ChatRole.USER, listOf(ChatPart.Text("prior")), 2)
        val answer = ChatMessage("answer", ChatRole.ASSISTANT, listOf(ChatPart.Text("answer")), 3)
        val session = StreamingChatSession(
            initialConversation = ChatConversation(
                id = "conversation",
                assistantId = "assistant",
                nodes = listOf(
                    MessageNode("user-node", listOf(original, priorAlternative)),
                    MessageNode("answer-node", listOf(answer)),
                ),
                createdAtEpochMillis = 1,
            ),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ -> flow { } },
            nowMillis = { 10 },
            newId = { "edited-user" },
        )
        val editedParts = listOf(ChatPart.Text("replacement"), ChatPart.Image("file:///photo.png", "image/png"))

        assertTrue(session.editUserMessageAlternative("old-user", editedParts))

        val updated = session.snapshot.value.conversation
        val userNode = updated.nodes.first()
        assertEquals(listOf("old-user", "prior-user", "edited-user"), userNode.alternatives.map { it.id })
        assertEquals(2, userNode.selectedIndex)
        assertEquals(editedParts, userNode.selected?.parts)
        assertEquals("answer-node", updated.nodes.last().id)
        assertEquals("answer", updated.nodes.last().selected?.textContent())
    }

    @Test
    fun editLastUserMessageRejectsEmptyPartsInvalidTailAndActiveGeneration() = runTest {
        val user = ChatMessage("user", ChatRole.USER, listOf(ChatPart.Text("question")), 1)
        val answer = ChatMessage("answer", ChatRole.ASSISTANT, listOf(ChatPart.Text("answer")), 2)
        fun session(conversation: ChatConversation, transport: ChatStreamTransport = ChatStreamTransport { _, _ -> flow { } }) =
            StreamingChatSession(conversation, backgroundScope, transport)

        val valid = session(
            ChatConversation(
                id = "valid",
                assistantId = "assistant",
                nodes = listOf(MessageNode("user-node", listOf(user)), MessageNode("answer-node", listOf(answer))),
                createdAtEpochMillis = 1,
            ),
        )
        assertNull(valid.editLastUserMessage(emptyList()))

        val invalidTail = session(
            ChatConversation(
                id = "invalid-tail",
                assistantId = "assistant",
                nodes = listOf(MessageNode("answer-node", listOf(answer)), MessageNode("user-node", listOf(user))),
                createdAtEpochMillis = 1,
            ),
        )
        assertNull(invalidTail.editLastUserMessage(listOf(ChatPart.Text("edited"))))

        val busy = session(
            ChatConversation("busy", "assistant", createdAtEpochMillis = 1),
            ChatStreamTransport { _, _ -> flow { awaitCancellation() } },
        )
        val generation = busy.send(listOf(ChatPart.Text("question")))
        runCurrent()
        val activeGeneration = assertNotNull(generation)
        assertTrue(busy.snapshot.value.isGenerating)
        assertNull(busy.editLastUserMessage(listOf(ChatPart.Text("edited"))))
        busy.stop()
        activeGeneration.join()
    }

    @Test
    fun stopKeepsThePartialAnswerAndClearsGeneratingState() = runTest {
        val transport = ChatStreamTransport { _, _ ->
            flow {
                emit(ChatStreamEvent.TextDelta("partial"))
                awaitCancellation()
            }
        }
        var nextId = 0
        val session = StreamingChatSession(
            initialConversation = ChatConversation("conversation", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = transport,
            nowMillis = { 10 },
            newId = { "stop-${nextId++}" },
        )

        val generation = session.send(listOf(ChatPart.Text("question")))
        runCurrent()
        assertTrue(session.snapshot.value.isGenerating)

        session.stop()
        generation?.join()

        val snapshot = session.snapshot.value
        assertFalse(snapshot.isGenerating)
        assertTrue(snapshot.wasStopped)
        assertEquals("partial", snapshot.conversation.selectedMessages.last().textContent())
    }

    @Test
    fun missingRegistryRejectsEveryToolCallAndReturnsResultsToTheModel() = runTest {
        var turns = 0
        val transport = ChatStreamTransport { _, messages ->
            turns++
            flow {
                if (turns == 1) {
                    emit(ChatStreamEvent.ToolCallDelta(0, "missing-1", "unavailable_a", "{}"))
                    emit(ChatStreamEvent.ToolCallDelta(1, "missing-2", "unavailable_b", "{}"))
                    emit(ChatStreamEvent.Finished("tool_calls"))
                } else {
                    val results = messages.filter { it.role == ChatRole.TOOL }
                    assertEquals(listOf("missing-1", "missing-2"), results.map { it.toolCallId })
                    assertTrue(results.all { it.textContent() == "{\"error\":\"tool_not_executed\"}" })
                    emit(ChatStreamEvent.TextDelta("I could not run those tools."))
                }
            }
        }
        var nextId = 0
        val session = StreamingChatSession(
            initialConversation = ChatConversation("c", "a", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = transport,
            newId = { "missing-${nextId++}" },
        )

        session.send(listOf(ChatPart.Text("run tools")))!!.join()

        assertEquals(2, turns)
        assertEquals("I could not run those tools.", session.snapshot.value.conversation.selectedMessages.last().textContent())
        val toolParts = session.snapshot.value.conversation.selectedMessages.flatMap { it.parts }.filterIsInstance<ChatPart.Tool>()
        assertEquals(listOf(ToolApproval.DENIED, ToolApproval.DENIED), toolParts.map { it.approval })
    }

    @Test
    fun disabledAssistantWebSearchDoesNotExecuteRegisteredSearchTools() = runTest {
        var executions = 0
        var turns = 0
        val registry = FunctionToolRegistry(
            listOf(
                RegisteredFunctionTool(OpenAiToolDefinition("search_web", "Search", "{}")) {
                    executions++
                    JsonObject(emptyMap())
                },
                RegisteredFunctionTool(OpenAiToolDefinition("scrape_web", "Scrape", "{}")) {
                    executions++
                    JsonObject(emptyMap())
                },
            ),
        )
        val transport = ChatStreamTransport { _, messages ->
            turns++
            flow {
                if (turns == 1) {
                    emit(ChatStreamEvent.ToolCallDelta(0, "disabled-search", "search_web", "{}"))
                    emit(ChatStreamEvent.Finished("tool_calls"))
                } else {
                    assertTrue(messages.any { it.role == ChatRole.TOOL && it.toolCallId == "disabled-search" })
                    emit(ChatStreamEvent.TextDelta("Web search is disabled."))
                }
            }
        }
        var nextId = 0
        val session = StreamingChatSession(
            initialConversation = ChatConversation(
                "c", "a", createdAtEpochMillis = 1,
                config = ConversationConfig(webSearchEnabled = false),
            ),
            scope = backgroundScope,
            transport = transport,
            newId = { "disabled-${nextId++}" },
            toolRegistry = registry,
        )

        session.send(listOf(ChatPart.Text("search")))!!.join()

        assertEquals(0, executions)
        assertEquals(2, turns)
        val tool = session.snapshot.value.conversation.selectedMessages.flatMap { it.parts }
            .filterIsInstance<ChatPart.Tool>().single()
        assertEquals(ToolApproval.DENIED, tool.approval)
        assertEquals("{\"error\":\"tool_not_executed\"}", tool.output)
    }

    @Test
    fun registeredToolRunsAndItsResultIsSentBackToTheTransport() = runTest {
        var handlerCalls = 0
        var transportTurns = 0
        val registry = FunctionToolRegistry(
            listOf(RegisteredFunctionTool(OpenAiToolDefinition("echo", "Echo", "{\"type\":\"object\"}")) {
                handlerCalls++
                JsonObject(mapOf("result" to it.getValue("value")))
            }),
        )
        val transport = ChatStreamTransport { _, messages ->
            transportTurns++
            flow {
                if (transportTurns == 1) {
                    emit(ChatStreamEvent.ToolCallDelta(0, "call-1", "echo", "{\"value\":\"hello\"}"))
                    emit(ChatStreamEvent.Finished("tool_calls"))
                } else {
                    assertTrue(messages.any { it.role == ChatRole.TOOL && it.toolCallId == "call-1" })
                    emit(ChatStreamEvent.TextDelta("done"))
                }
            }
        }
        var id = 0
        val session = StreamingChatSession(
            initialConversation = ChatConversation("c", "a", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = transport,
            newId = { "tool-${id++}" },
            toolRegistry = registry,
        )

        session.send(listOf(ChatPart.Text("run")))!!.join()

        assertEquals(1, handlerCalls)
        assertEquals(2, transportTurns)
        assertEquals("done", session.snapshot.value.conversation.selectedMessages.last().textContent())
        assertEquals("{\"result\":\"hello\"}", session.snapshot.value.conversation.selectedMessages[1].parts.filterIsInstance<ChatPart.Tool>().single().output)
    }

    @Test
    fun conflictingCallIdsAcrossOneStreamedCallAreRejectedBeforeExecution() = runTest {
        var executions = 0
        var turns = 0
        val registry = FunctionToolRegistry(
            listOf(RegisteredFunctionTool(OpenAiToolDefinition("echo", "Echo", "{}")) {
                executions++
                JsonObject(emptyMap())
            }),
        )
        val session = StreamingChatSession(
            initialConversation = ChatConversation("conflicting-call-id", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                turns++
                flow {
                    if (turns == 1) {
                        emit(ChatStreamEvent.ToolCallDelta(0, "call-original", "echo", "{}"))
                        emit(ChatStreamEvent.ToolCallDelta(0, "call-conflicting", null, ""))
                    } else {
                        assertTrue(messages.any { it.role == ChatRole.TOOL && it.toolCallId == "call-original" })
                        emit(ChatStreamEvent.TextDelta("The malformed call was rejected."))
                    }
                }
            },
            toolRegistry = registry,
        )

        session.send(listOf(ChatPart.Text("run")))!!.join()

        val tool = session.snapshot.value.conversation.selectedMessages.flatMap(ChatMessage::parts)
            .filterIsInstance<ChatPart.Tool>().single()
        assertEquals(0, executions)
        assertEquals(ToolApproval.DENIED, tool.approval)
        assertEquals("call-original", tool.callId)
        assertEquals("{\"error\":\"tool_not_executed\"}", tool.output)
        assertEquals(2, turns)
    }

    @Test
    fun duplicateProviderCallIdsGetDistinctRejectionResultsAndCanRecover() = runTest {
        var executions = 0
        var turns = 0
        val registry = FunctionToolRegistry(
            listOf(RegisteredFunctionTool(OpenAiToolDefinition("echo", "Echo", "{}")) {
                executions++
                JsonObject(emptyMap())
            }),
        )
        val session = StreamingChatSession(
            initialConversation = ChatConversation("duplicate-call-id", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                turns++
                flow {
                    if (turns == 1) {
                        emit(ChatStreamEvent.ToolCallDelta(0, "reused-call", "echo", "{}"))
                        emit(ChatStreamEvent.ToolCallDelta(1, "reused-call", "echo", "{}"))
                    } else {
                        val results = messages.filter { it.role == ChatRole.TOOL }
                        assertEquals(2, results.size)
                        assertEquals(2, results.map { it.toolCallId }.toSet().size)
                        assertTrue(results.all { it.textContent() == "{\"error\":\"tool_not_executed\"}" })
                        emit(ChatStreamEvent.TextDelta("The invalid tool batch was rejected."))
                    }
                }
            },
            toolRegistry = registry,
        )

        session.send(listOf(ChatPart.Text("run")))!!.join()

        val tools = session.snapshot.value.conversation.selectedMessages.flatMap(ChatMessage::parts)
            .filterIsInstance<ChatPart.Tool>()
        assertEquals(0, executions)
        assertEquals(2, turns)
        assertEquals(2, tools.size)
        assertEquals(2, tools.map { it.callId }.toSet().size)
        assertTrue(tools.all { it.approval == ToolApproval.DENIED })
        assertEquals("The invalid tool batch was rejected.", session.snapshot.value.conversation.selectedMessages.last().textContent())
    }

    @Test
    fun oversizedStreamedToolArgumentsAreRejectedWithoutCallingHandler() = runTest {
        val chunk = "x".repeat(70 * 1024)
        var handlerCalls = 0
        var transportTurns = 0
        val registry = FunctionToolRegistry(
            listOf(RegisteredFunctionTool(OpenAiToolDefinition("write", "Write", "{\"type\":\"object\"}")) {
                handlerCalls++
                JsonObject(emptyMap())
            }),
        )
        val session = StreamingChatSession(
            initialConversation = ChatConversation("c", "a", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ ->
                transportTurns++
                flow {
                    if (transportTurns == 1) {
                        emit(ChatStreamEvent.ToolCallDelta(0, "large-call", "write", chunk))
                        emit(ChatStreamEvent.ToolCallDelta(0, null, null, chunk))
                    } else emit(ChatStreamEvent.TextDelta("done"))
                }
            },
            toolRegistry = registry,
        )

        session.send(listOf(ChatPart.Text("run")))!!.join()

        val tool = session.snapshot.value.conversation.selectedMessages
            .flatMap(ChatMessage::parts)
            .filterIsInstance<ChatPart.Tool>()
            .single()
        assertEquals(0, handlerCalls)
        assertEquals(2, transportTurns)
        assertEquals(ToolApproval.DENIED, tool.approval)
        assertEquals("{\"error\":\"tool_not_executed\"}", tool.output)
        assertEquals(chunk.length, tool.inputJson.length)
    }

    @Test
    fun oversizedStreamedToolNameAndCallIdAreRejectedWithoutUnboundedBuffering() = runTest {
        val firstNameChunk = "n".repeat(600)
        val secondNameChunk = "m".repeat(600)
        val oversizedCallId = "c".repeat(1_025)
        var handlerCalls = 0
        var transportTurns = 0
        val registry = FunctionToolRegistry(
            listOf(RegisteredFunctionTool(OpenAiToolDefinition("write", "Write", "{\"type\":\"object\"}")) {
                handlerCalls++
                JsonObject(emptyMap())
            }),
        )
        val session = StreamingChatSession(
            initialConversation = ChatConversation("bounded-tool-metadata", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                transportTurns++
                flow {
                    if (transportTurns == 1) {
                        emit(ChatStreamEvent.ToolCallDelta(0, "name-call", firstNameChunk, "{}"))
                        emit(ChatStreamEvent.ToolCallDelta(0, null, secondNameChunk, ""))
                        emit(ChatStreamEvent.ToolCallDelta(1, oversizedCallId, "write", "{}"))
                    } else {
                        val returned = messages.filter { it.role == ChatRole.TOOL }
                        assertEquals(1, returned.size)
                        assertEquals("name-call", returned.single().toolCallId)
                        assertEquals("{\"error\":\"tool_not_executed\"}", returned.single().textContent())
                        emit(ChatStreamEvent.TextDelta("The invalid tool calls were rejected."))
                    }
                }
            },
            toolRegistry = registry,
        )

        session.send(listOf(ChatPart.Text("run")))!!.join()

        val toolParts = session.snapshot.value.conversation.selectedMessages
            .flatMap(ChatMessage::parts)
            .filterIsInstance<ChatPart.Tool>()
        assertEquals(0, handlerCalls)
        assertEquals(2, transportTurns)
        assertEquals(2, toolParts.size)
        assertEquals(firstNameChunk.length, toolParts[0].name.length)
        assertEquals("name-call", toolParts[0].callId)
        assertEquals("{\"error\":\"tool_not_executed\"}", toolParts[0].output)
        assertEquals("", toolParts[1].callId)
        assertEquals("write", toolParts[1].name)
        assertEquals("{\"error\":\"tool_not_executed\"}", toolParts[1].output)
    }

    @Test
    fun oversizedToolCallBatchIsRejectedBeforeAnyToolExecutes() = runTest {
        var handlerCalls = 0
        var transportTurns = 0
        val registry = FunctionToolRegistry(
            listOf(RegisteredFunctionTool(OpenAiToolDefinition("read", "Read", "{\"type\":\"object\"}")) {
                handlerCalls++
                JsonObject(emptyMap())
            }),
        )
        val session = StreamingChatSession(
            initialConversation = ChatConversation("c", "a", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ ->
                transportTurns++
                flow {
                    repeat(33) { index ->
                        emit(ChatStreamEvent.ToolCallDelta(index, "call-$index", "read", "{}"))
                    }
                }
            },
            toolRegistry = registry,
        )

        session.send(listOf(ChatPart.Text("run")))!!.join()

        val toolParts = session.snapshot.value.conversation.selectedMessages
            .flatMap(ChatMessage::parts)
            .filterIsInstance<ChatPart.Tool>()
        assertEquals(0, handlerCalls)
        assertEquals(1, transportTurns)
        assertEquals(32, toolParts.size)
        assertTrue(toolParts.all { it.approval == ToolApproval.DENIED && it.output == "{\"error\":\"tool_not_executed\"}" })
        assertEquals("The tool call limit was reached.", session.snapshot.value.errorMessage)
    }

    @Test
    fun approvalRequiredToolPausesUntilApprovedThenRunsAndResumesTransport() = runTest {
        var handlerCalls = 0
        var automaticCalls = 0
        var transportTurns = 0
        val registry = FunctionToolRegistry(
            listOf(
                RegisteredFunctionTool(
                    definition = OpenAiToolDefinition("write", "Write data", "{\"type\":\"object\"}"),
                    requiresApproval = { true },
                ) { handlerCalls++; JsonObject(mapOf("written" to kotlinx.serialization.json.JsonPrimitive(true))) },
                RegisteredFunctionTool(OpenAiToolDefinition("read", "Read data", "{\"type\":\"object\"}")) {
                    automaticCalls++
                    JsonObject(emptyMap())
                },
            ),
        )
        val transport = ChatStreamTransport { _, messages ->
            transportTurns++
            flow {
                if (transportTurns == 1) {
                    emit(ChatStreamEvent.ToolCallDelta(0, "approval-call", "write", "{}"))
                    emit(ChatStreamEvent.ToolCallDelta(1, "automatic-call", "read", "{}"))
                    emit(ChatStreamEvent.Finished("tool_calls"))
                } else {
                    assertTrue(messages.any { it.role == ChatRole.TOOL && it.toolCallId == "approval-call" })
                    assertTrue(messages.any { it.role == ChatRole.TOOL && it.toolCallId == "automatic-call" })
                    emit(ChatStreamEvent.TextDelta("approved result"))
                }
            }
        }
        var id = 0
        val session = StreamingChatSession(
            initialConversation = ChatConversation("c", "a", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = transport,
            newId = { "approval-${id++}" },
            toolRegistry = registry,
        )

        session.send(listOf(ChatPart.Text("run")))!!.join()
        assertEquals(0, handlerCalls)
        assertEquals(0, automaticCalls)
        assertFalse(session.snapshot.value.isGenerating)
        assertTrue(session.isAwaitingToolApproval)
        assertEquals(setOf("approval-call"), session.snapshot.value.pendingToolCallIds)
        assertFalse(session.resolveToolApproval("unknown-call", approved = true))
        assertTrue(session.resolveToolApproval("approval-call", approved = true))
        runCurrent()

        assertEquals(1, handlerCalls)
        assertEquals(1, automaticCalls)
        assertEquals(2, transportTurns)
        assertFalse(session.isAwaitingToolApproval)
        val tool = session.snapshot.value.conversation.selectedMessages
            .filter { it.role == ChatRole.ASSISTANT }
            .flatMap { it.parts }
            .filterIsInstance<ChatPart.Tool>()
            .single { it.callId == "approval-call" }
        assertEquals(ToolApproval.APPROVED, tool.approval)
        assertEquals("{\"written\":true}", tool.output)
        val automaticTool = session.snapshot.value.conversation.selectedMessages
            .filter { it.role == ChatRole.ASSISTANT }
            .flatMap { it.parts }
            .filterIsInstance<ChatPart.Tool>()
            .single { it.callId == "automatic-call" }
        assertEquals(ToolApproval.AUTO, automaticTool.approval)
        assertEquals("{}", automaticTool.output)
        assertTrue(session.snapshot.value.conversation.selectedMessages.last().textContent().contains("approved result"))
    }

    @Test
    fun deniedApprovalNeverRunsHandlerAndReturnsSafeToolResult() = runTest {
        var handlerCalls = 0
        var turns = 0
        val registry = FunctionToolRegistry(
            listOf(
                RegisteredFunctionTool(
                    definition = OpenAiToolDefinition("danger", "Dangerous action", "{\"type\":\"object\"}"),
                    requiresApproval = { true },
                ) { handlerCalls++; JsonObject(emptyMap()) },
            ),
        )
        var id = 0
        val session = StreamingChatSession(
            initialConversation = ChatConversation("c", "a", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                turns++
                flow {
                    if (turns == 1) emit(ChatStreamEvent.ToolCallDelta(0, "denied-call", "danger", "{}"))
                    else {
                        assertTrue(messages.any { it.role == ChatRole.TOOL && it.toolCallId == "denied-call" })
                        emit(ChatStreamEvent.TextDelta("denial handled"))
                    }
                }
            },
            newId = { "deny-${id++}" },
            toolRegistry = registry,
        )

        session.send(listOf(ChatPart.Text("run")))!!.join()
        assertTrue(session.resolveToolApproval("denied-call", approved = false))
        runCurrent()

        assertEquals(0, handlerCalls)
        assertEquals(2, turns)
        val tool = session.snapshot.value.conversation.selectedMessages
            .filter { it.role == ChatRole.ASSISTANT }
            .flatMap { it.parts }
            .filterIsInstance<ChatPart.Tool>()
            .single { it.callId == "denied-call" }
        assertEquals(ToolApproval.DENIED, tool.approval)
        assertEquals("{\"error\":\"tool_not_executed\"}", tool.output)
    }

    @Test
    fun approvalResumePreservesTheConfiguredToolRoundLimit() = runTest {
        var executions = 0
        var turns = 0
        var id = 0
        val registry = FunctionToolRegistry(
            listOf(
                RegisteredFunctionTool(
                    definition = OpenAiToolDefinition("approve-loop", "Approve loop", "{\"type\":\"object\"}"),
                    requiresApproval = { true },
                ) { executions++; JsonObject(emptyMap()) },
            ),
        )
        val session = StreamingChatSession(
            initialConversation = ChatConversation("c", "a", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ ->
                turns++
                flow { emit(ChatStreamEvent.ToolCallDelta(0, "limit-call-$turns", "approve-loop", "{}")) }
            },
            newId = { "approval-limit-${id++}" },
            toolRegistry = registry,
            maxToolRounds = 1,
        )

        session.send(listOf(ChatPart.Text("run")))!!.join()
        assertTrue(session.resolveToolApproval("limit-call-1", approved = true))
        runCurrent()

        assertEquals(1, executions)
        assertEquals(2, turns)
        assertEquals("The tool execution limit was reached.", session.snapshot.value.errorMessage)
    }

    @Test
    fun sequentialToolRoundsReturnEachResultBeforeTheNextProviderTurn() = runTest {
        val handlerCalls = mutableListOf<String>()
        var turns = 0
        var id = 0
        val registry = FunctionToolRegistry(
            listOf(
                RegisteredFunctionTool(OpenAiToolDefinition("lookup", "Look up a city", "{\"type\":\"object\"}")) {
                    handlerCalls += "lookup"
                    JsonObject(mapOf("city" to kotlinx.serialization.json.JsonPrimitive("Paris")))
                },
                RegisteredFunctionTool(OpenAiToolDefinition("choose", "Choose an outfit", "{\"type\":\"object\"}")) {
                    handlerCalls += "choose"
                    JsonObject(mapOf("outfit" to kotlinx.serialization.json.JsonPrimitive("coat")))
                },
            ),
        )
        val session = StreamingChatSession(
            initialConversation = ChatConversation("sequential-tools", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                turns++
                flow {
                    when (turns) {
                        1 -> {
                            emit(ChatStreamEvent.ToolCallDelta(0, "lookup-call", "lookup", "{\"city\":\"Paris\"}"))
                            emit(ChatStreamEvent.Usage(ChatUsage(promptTokens = 10, completionTokens = 2, cachedTokens = 1, totalTokens = 12)))
                        }
                        2 -> {
                            assertTrue(messages.any { it.role == ChatRole.TOOL && it.toolCallId == "lookup-call" && it.textContent().contains("Paris") })
                            emit(ChatStreamEvent.ToolCallDelta(0, "choose-call", "choose", "{\"weather\":\"cold\"}"))
                            emit(ChatStreamEvent.Usage(ChatUsage(promptTokens = 20, completionTokens = 3, cachedTokens = 2, totalTokens = 23)))
                        }
                        3 -> {
                            assertTrue(messages.any { it.role == ChatRole.TOOL && it.toolCallId == "lookup-call" && it.textContent().contains("Paris") })
                            assertTrue(messages.any { it.role == ChatRole.TOOL && it.toolCallId == "choose-call" && it.textContent().contains("coat") })
                            emit(ChatStreamEvent.TextDelta("Wear a coat in Paris."))
                            emit(ChatStreamEvent.Usage(ChatUsage(promptTokens = 30, completionTokens = 4, cachedTokens = 3, totalTokens = 34)))
                        }
                    }
                }
            },
            newId = { "sequential-tool-${id++}" },
            toolRegistry = registry,
            maxToolRounds = 2,
        )

        session.send(listOf(ChatPart.Text("What should I wear in Paris?")))!!.join()

        assertEquals(listOf("lookup", "choose"), handlerCalls)
        assertEquals(3, turns)
        assertTrue(session.snapshot.value.conversation.selectedMessages.last().textContent().contains("Wear a coat in Paris."))
        assertEquals(ChatUsage(promptTokens = 60, completionTokens = 9, cachedTokens = 6, totalTokens = 69), session.snapshot.value.conversation.selectedMessages.last().usage)
    }

    @Test
    fun failedToolReturnsSafeFailureResultAndAllowsModelRecovery() = runTest {
        var handlerCalls = 0
        var turns = 0
        val registry = FunctionToolRegistry(
            listOf(
                RegisteredFunctionTool(OpenAiToolDefinition("lookup", "Look up a value", "{\"type\":\"object\"}")) {
                    handlerCalls++
                    error("private backend detail")
                },
            ),
        )
        val session = StreamingChatSession(
            initialConversation = ChatConversation("tool-failure-recovery", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                turns++
                flow {
                    if (turns == 1) {
                        emit(ChatStreamEvent.ToolCallDelta(0, "lookup-call", "lookup", "{}"))
                    } else {
                        val result = messages.single { it.role == ChatRole.TOOL && it.toolCallId == "lookup-call" }
                        assertEquals("{\"error\":\"tool_execution_failed\"}", result.textContent())
                        assertFalse(result.textContent().contains("private backend detail"))
                        emit(ChatStreamEvent.TextDelta("The lookup failed, so I could not confirm the value."))
                    }
                }
            },
            toolRegistry = registry,
        )

        session.send(listOf(ChatPart.Text("Look this up")))!!.join()

        assertEquals(1, handlerCalls)
        assertEquals(2, turns)
        assertTrue(session.snapshot.value.conversation.selectedMessages.last().textContent().contains("could not confirm"))
    }

    @Test
    fun failedToolInBatchDoesNotBlockSiblingToolOrLoseEitherResult() = runTest {
        var failureCalls = 0
        var successCalls = 0
        var turns = 0
        val registry = FunctionToolRegistry(
            listOf(
                RegisteredFunctionTool(OpenAiToolDefinition("fail_lookup", "Fail lookup", "{}")) {
                    failureCalls++
                    error("private lookup detail")
                },
                RegisteredFunctionTool(OpenAiToolDefinition("load_record", "Load record", "{}")) {
                    successCalls++
                    JsonObject(mapOf("record" to kotlinx.serialization.json.JsonPrimitive("r-17")))
                },
            ),
        )
        val session = StreamingChatSession(
            initialConversation = ChatConversation("mixed-tool-batch", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                turns++
                flow {
                    if (turns == 1) {
                        emit(ChatStreamEvent.ToolCallDelta(0, "fail-call", "fail_lookup", "{}"))
                        emit(ChatStreamEvent.ToolCallDelta(1, "record-call", "load_record", "{}"))
                    } else {
                        val results = messages.filter { it.role == ChatRole.TOOL }
                        assertEquals(listOf("fail-call", "record-call"), results.map { it.toolCallId })
                        assertEquals("{\"error\":\"tool_execution_failed\"}", results[0].textContent())
                        assertFalse(results[0].textContent().contains("private lookup detail"))
                        assertEquals("{\"record\":\"r-17\"}", results[1].textContent())
                        emit(ChatStreamEvent.TextDelta("The record was loaded; the optional lookup failed."))
                    }
                }
            },
            toolRegistry = registry,
        )

        session.send(listOf(ChatPart.Text("Load the record and look it up")))!!.join()

        assertEquals(1, failureCalls)
        assertEquals(1, successCalls)
        assertEquals(2, turns)
        assertTrue(session.snapshot.value.conversation.selectedMessages.last().textContent().contains("record was loaded"))
    }

    @Test
    fun cancellingApprovedBatchDoesNotRepeatAnInterruptedTool() = runTest {
        var firstCalls = 0
        var secondCalls = 0
        var providerTurns = 0
        var id = 0
        val registry = FunctionToolRegistry(
            listOf(
                RegisteredFunctionTool(
                    OpenAiToolDefinition("first", "First approved step", "{\"type\":\"object\"}"),
                    requiresApproval = { true },
                ) {
                    firstCalls++
                    JsonObject(mapOf("step" to kotlinx.serialization.json.JsonPrimitive("first")))
                },
                RegisteredFunctionTool(
                    OpenAiToolDefinition("second", "Second approved step", "{\"type\":\"object\"}"),
                    requiresApproval = { true },
                ) {
                    secondCalls++
                    if (secondCalls == 1) awaitCancellation()
                    JsonObject(mapOf("step" to kotlinx.serialization.json.JsonPrimitive("second")))
                },
            ),
        )
        val session = StreamingChatSession(
            initialConversation = ChatConversation("cancelled-batch", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                providerTurns++
                flow {
                    if (providerTurns == 1) {
                        emit(ChatStreamEvent.ToolCallDelta(0, "first-call", "first", "{}"))
                        emit(ChatStreamEvent.ToolCallDelta(1, "second-call", "second", "{}"))
                    } else {
                        assertTrue(messages.any { it.role == ChatRole.TOOL && it.toolCallId == "first-call" })
                        assertTrue(messages.any {
                            it.role == ChatRole.TOOL && it.toolCallId == "second-call" &&
                                it.textContent().contains("tool_execution_interrupted")
                        })
                        emit(ChatStreamEvent.TextDelta("both steps completed"))
                    }
                }
            },
            newId = { "cancelled-batch-${id++}" },
            toolRegistry = registry,
        )

        session.send(listOf(ChatPart.Text("run both steps")))!!.join()
        assertTrue(session.resolveToolApproval("first-call", approved = true))
        assertFalse(session.canResumeApprovedToolCalls)
        assertTrue(session.resolveToolApproval("second-call", approved = true))
        runCurrent()
        assertEquals(1, firstCalls)
        assertEquals(1, secondCalls)

        session.stop()
        runCurrent()
        assertFalse(session.snapshot.value.isGenerating)
        assertTrue(session.snapshot.value.wasStopped)
        assertTrue(session.canResumeApprovedToolCalls)
        assertEquals("{\"step\":\"first\"}", session.snapshot.value.conversation.selectedMessages
            .flatMap { it.parts }.filterIsInstance<ChatPart.Tool>().single { it.callId == "first-call" }.output)
        assertTrue(session.snapshot.value.conversation.selectedMessages
            .flatMap { it.parts }.filterIsInstance<ChatPart.Tool>().single { it.callId == "second-call" }
            .output.orEmpty().contains("tool_execution_interrupted"))

        assertTrue(session.resumeApprovedToolCalls())
        runCurrent()
        assertEquals(1, firstCalls)
        assertEquals(1, secondCalls)
        assertEquals(2, providerTurns)
        assertTrue(session.snapshot.value.conversation.selectedMessages.last().textContent().contains("both steps completed"))
    }

    @Test
    fun stoppingApprovedBatchBeforeItsLazyJobStartsClearsGeneratingState() = runTest {
        var handlerCalls = 0
        val registry = FunctionToolRegistry(
            listOf(
                RegisteredFunctionTool(
                    OpenAiToolDefinition("write", "Write", "{}"),
                    requiresApproval = { true },
                ) {
                    handlerCalls++
                    JsonObject(emptyMap())
                },
            ),
        )
        val session = StreamingChatSession(
            initialConversation = ChatConversation("lazy-approval-stop", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ ->
                flow { emit(ChatStreamEvent.ToolCallDelta(0, "write-call", "write", "{}")) }
            },
            toolRegistry = registry,
        )

        session.send(listOf(ChatPart.Text("write")))!!.join()
        assertTrue(session.resolveToolApproval("write-call", approved = true))
        assertTrue(session.snapshot.value.isGenerating)

        session.stop()
        runCurrent()

        assertFalse(session.snapshot.value.isGenerating)
        assertTrue(session.snapshot.value.wasStopped)
        assertTrue(session.canResumeApprovedToolCalls)
        assertEquals(0, handlerCalls)
    }

    @Test
    fun recreatedSessionContinuesInterruptedBatchWithoutRepeatingTool() = runTest {
        var toolCalls = 0
        var resumedProviderTurns = 0
        val registry = FunctionToolRegistry(
            listOf(RegisteredFunctionTool(OpenAiToolDefinition("side-effect", "Side effect", "{}")) {
                toolCalls++
                awaitCancellation()
            }),
        )
        val interrupted = StreamingChatSession(
            initialConversation = ChatConversation("restart-tool", "assistant", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ ->
                flow { emit(ChatStreamEvent.ToolCallDelta(0, "restart-call", "side-effect", "{}")) }
            },
            toolRegistry = registry,
        )
        val interruptedJob = interrupted.send(listOf(ChatPart.Text("run side effect")))!!
        runCurrent()
        interrupted.stop()
        interruptedJob.join()
        val persisted = interrupted.snapshot.value.conversation
        assertTrue(persisted.selectedMessages.flatMap { it.parts }.filterIsInstance<ChatPart.Tool>()
            .single().output.orEmpty().contains("tool_execution_interrupted"))

        val restored = StreamingChatSession(
            initialConversation = persisted,
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                resumedProviderTurns++
                assertTrue(messages.any { it.role == ChatRole.TOOL && it.toolCallId == "restart-call" })
                flow { emit(ChatStreamEvent.TextDelta("continued after restart")) }
            },
            toolRegistry = registry,
        )
        runCurrent()

        assertEquals(1, toolCalls)
        assertEquals(1, resumedProviderTurns)
        assertTrue(restored.snapshot.value.conversation.selectedMessages.last().textContent().contains("continued after restart"))
        assertEquals(1, restored.snapshot.value.conversation.selectedMessages.count {
            it.role == ChatRole.TOOL && it.toolCallId == "restart-call"
        })
    }

    @Test
    fun recreatedSessionRepairsCompletedToolWithoutPersistedResultMessage() = runTest {
        var handlerCalls = 0
        var providerTurns = 0
        val registry = FunctionToolRegistry(
            listOf(RegisteredFunctionTool(OpenAiToolDefinition("side-effect", "Side effect", "{}")) {
                handlerCalls++
                JsonObject(mapOf("done" to kotlinx.serialization.json.JsonPrimitive(true)))
            }),
        )
        val user = ChatMessage(id = "user-message", role = ChatRole.USER, parts = listOf(ChatPart.Text("run")), createdAtEpochMillis = 1)
        val assistant = ChatMessage(
            id = "assistant-message",
            role = ChatRole.ASSISTANT,
            parts = listOf(
                ChatPart.Tool(
                    callId = "completed-call",
                    name = "side-effect",
                    inputJson = "{}",
                    output = "{\"done\":true}",
                    approval = ToolApproval.AUTO,
                ),
            ),
            createdAtEpochMillis = 2,
        )
        val persisted = ChatConversation(
            id = "restart-missing-result",
            assistantId = "assistant",
            nodes = listOf(MessageNode("user-node", listOf(user)), MessageNode("assistant-node", listOf(assistant))),
            createdAtEpochMillis = 1,
        )
        val restored = StreamingChatSession(
            initialConversation = persisted,
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                providerTurns++
                assertEquals(1, messages.count { it.role == ChatRole.TOOL && it.toolCallId == "completed-call" })
                assertEquals("{\"done\":true}", messages.single { it.role == ChatRole.TOOL }.textContent())
                flow { emit(ChatStreamEvent.TextDelta("Recovered continuation.")) }
            },
            toolRegistry = registry,
        )
        runCurrent()

        assertEquals(0, handlerCalls)
        assertEquals(1, providerTurns)
        assertEquals(1, restored.snapshot.value.conversation.selectedMessages.count {
            it.role == ChatRole.TOOL && it.toolCallId == "completed-call"
        })
        assertEquals("Recovered continuation.", restored.snapshot.value.conversation.selectedMessages.last().textContent())
    }

    @Test
    fun recreatedSessionContinuesAfterCompletedTerminalToolBatch() = runTest {
        var handlerCalls = 0
        var providerTurns = 0
        val registry = FunctionToolRegistry(
            listOf(RegisteredFunctionTool(OpenAiToolDefinition("lookup", "Lookup", "{}")) {
                handlerCalls++
                JsonObject(emptyMap())
            }),
        )
        val assistant = ChatMessage(
            id = "assistant-message",
            role = ChatRole.ASSISTANT,
            parts = listOf(
                ChatPart.Tool("completed-call", "lookup", "{}", output = "{\"found\":true}", approval = ToolApproval.AUTO),
            ),
            createdAtEpochMillis = 2,
        )
        val result = ChatMessage(
            id = "tool-result-message",
            role = ChatRole.TOOL,
            parts = listOf(ChatPart.Text("{\"found\":true}")),
            createdAtEpochMillis = 3,
            toolCallId = "completed-call",
        )
        val conversation = ChatConversation(
            id = "restart-after-tool-results",
            assistantId = "assistant",
            nodes = listOf(MessageNode("assistant-node", listOf(assistant)), MessageNode("result-node", listOf(result))),
            createdAtEpochMillis = 1,
        )
        val restored = StreamingChatSession(
            initialConversation = conversation,
            scope = backgroundScope,
            transport = ChatStreamTransport { _, messages ->
                providerTurns++
                assertEquals(1, messages.count { it.role == ChatRole.TOOL && it.toolCallId == "completed-call" })
                flow { emit(ChatStreamEvent.TextDelta("Recovered final answer.")) }
            },
            toolRegistry = registry,
        )
        runCurrent()

        assertEquals(0, handlerCalls)
        assertEquals(1, providerTurns)
        assertEquals("Recovered final answer.", restored.snapshot.value.conversation.selectedMessages.last().textContent())
    }

    @Test
    fun unknownToolIsReturnedAsDeniedWithoutExecutingHandler() = runTest {
        var handlerCalls = 0
        val registry = FunctionToolRegistry(
            listOf(RegisteredFunctionTool(OpenAiToolDefinition("allowed", "Allowed", "{\"type\":\"object\"}")) {
                handlerCalls++
                JsonObject(emptyMap())
            }),
        )
        var turn = 0
        var id = 0
        val session = StreamingChatSession(
            initialConversation = ChatConversation("c", "a", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ ->
                flow {
                    if (turn++ == 0) emit(ChatStreamEvent.ToolCallDelta(0, "call-x", "not-allowed", "{}"))
                    else emit(ChatStreamEvent.TextDelta("safe"))
                }
            },
            newId = { "unknown-${id++}" },
            toolRegistry = registry,
        )

        session.send(listOf(ChatPart.Text("run")))!!.join()

        assertEquals(0, handlerCalls)
        val deniedTool = session.snapshot.value.conversation.selectedMessages
            .filter { it.role == ChatRole.ASSISTANT }
            .flatMap { it.parts }
            .filterIsInstance<ChatPart.Tool>()
            .single { it.callId == "call-x" }
        assertEquals("{\"error\":\"tool_not_executed\"}", deniedTool.output)
    }

    @Test
    fun toolRoundLimitStopsFurtherExecution() = runTest {
        var executions = 0
        var turns = 0
        val registry = FunctionToolRegistry(
            listOf(RegisteredFunctionTool(OpenAiToolDefinition("loop", "Loop", "{\"type\":\"object\"}")) {
                executions++
                JsonObject(emptyMap())
            }),
        )
        var id = 0
        val session = StreamingChatSession(
            initialConversation = ChatConversation("c", "a", createdAtEpochMillis = 1),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ ->
                turns++
                flow { emit(ChatStreamEvent.ToolCallDelta(0, "call-$turns", "loop", "{}")) }
            },
            newId = { "limit-${id++}" },
            toolRegistry = registry,
            maxToolRounds = 1,
        )

        session.send(listOf(ChatPart.Text("run")))!!.join()

        assertEquals(1, executions)
        assertEquals(2, turns)
        assertEquals("The tool execution limit was reached.", session.snapshot.value.errorMessage)
    }

    @Test
    fun agentModeAllowsLongerSequentialToolWorkflows() = runTest {
        var executions = 0
        var requests = 0
        val registry = FunctionToolRegistry(
            listOf(RegisteredFunctionTool(OpenAiToolDefinition("agent_step", "Agent step", "{}")) {
                executions++
                JsonObject(mapOf("step" to kotlinx.serialization.json.JsonPrimitive(executions)))
            }),
        )
        val session = StreamingChatSession(
            initialConversation = ChatConversation(
                id = "agent-long-workflow",
                assistantId = "assistant",
                config = ConversationConfig(agentModeEnabled = true),
                createdAtEpochMillis = 1,
            ),
            scope = backgroundScope,
            transport = ChatStreamTransport { _, _ ->
                requests++
                flow {
                    if (requests <= 5) {
                        emit(ChatStreamEvent.ToolCallDelta(0, "agent-call-$requests", "agent_step", "{}"))
                    } else {
                        emit(ChatStreamEvent.TextDelta("Finished all steps."))
                    }
                }
            },
            toolRegistry = registry,
        )

        session.send(listOf(ChatPart.Text("Complete a five-step task")))!!.join()

        assertEquals(5, executions)
        assertEquals(6, requests)
        assertEquals("Finished all steps.", session.snapshot.value.conversation.selectedMessages.last().textContent())
        assertNull(session.snapshot.value.errorMessage)
    }
}
