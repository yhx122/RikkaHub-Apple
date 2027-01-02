package me.rerere.rikkahub.ui.components.migration

import me.rerere.rikkahub.shared.core.chat.AndroidConversationRawPayload
import me.rerere.rikkahub.shared.core.chat.AndroidConversationRowPayload
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.MessageNode
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleStagedFiles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CapsuleArchiveReviewSummaryTest {
    @Test
    fun androidFolderPreviewDeduplicatesAndSortsPreservedNames() {
        fun conversation(id: String, names: List<String>) = ChatConversation(
            id = id,
            assistantId = "assistant",
            createdAtEpochMillis = 1,
            androidRawPayload = AndroidConversationRawPayload(
                row = AndroidConversationRowPayload(
                    id = id, assistantId = "assistant", title = "", legacyNodesJson = "[]",
                    createAtEpochMillis = 1, updateAtEpochMillis = 1, chatSuggestionsJson = "[]",
                    isPinned = false, customSystemPrompt = "", modeInjectionIdsJson = "[]", lorebookIdsJson = "[]",
                    workspaceCwd = "", folderId = "", configJson = "{}", preview = "",
                    unknownFields = buildJsonObject {
                        put("androidConversationFolders", buildJsonArray {
                            names.forEach { name -> add(buildJsonObject { put("name", name) }) }
                        })
                    },
                ),
                nodes = emptyList(),
            ),
        )

        assertEquals(
            listOf("Archive", "Research"),
            summarizeAndroidFolderNames(listOf(conversation("c1", listOf("Research", "Archive")), conversation("c2", listOf("Research")))),
        )
        assertEquals(emptyList(), summarizeAndroidFolderNames(listOf(ChatConversation("plain", "assistant", createdAtEpochMillis = 1))))
    }

    @Test
    fun reviewCountsIncludeEveryMessageAlternativeAndStagedAttachment() {
        val conversation = ChatConversation(
            id = "c",
            assistantId = "a",
            nodes = listOf(
                MessageNode("first", listOf(message("user", ChatRole.USER, "Question"))),
                MessageNode(
                    "second",
                    listOf(
                        message("answer-a", ChatRole.ASSISTANT, "First answer"),
                        message("answer-b", ChatRole.ASSISTANT, "Alternative answer"),
                    ),
                    selectedIndex = 1,
                ),
            ),
            createdAtEpochMillis = 1,
        )

        assertEquals(
            CapsuleConversationReviewCounts(messageNodes = 2, messages = 3, attachments = 4),
            capsuleConversationReviewCounts(conversation, 4),
        )
    }

    @Test
    fun previewsLatestSelectedBranchTextAndBoundsLongContent() {
        val conversation = ChatConversation(
            id = "c",
            assistantId = "a",
            title = "Imported title",
            nodes = listOf(
                MessageNode("user", listOf(message("user", ChatRole.USER, "Question"))),
                MessageNode(
                    "answer",
                    listOf(
                        message("old", ChatRole.ASSISTANT, "Unselected answer"),
                        message("new", ChatRole.ASSISTANT, "  " + "x".repeat(20) + "  "),
                    ),
                    selectedIndex = 1,
                ),
            ),
            createdAtEpochMillis = 1,
        )

        assertEquals("${"x".repeat(17)}…", capsuleConversationContentPreview(conversation, maxCharacters = 18))
    }

    @Test
    fun attachmentPreviewShowsSafeDocumentNamesAndMediaCounts() {
        val conversation = ChatConversation(
            id = "c",
            assistantId = "a",
            nodes = listOf(
                MessageNode(
                    "attachments",
                    listOf(
                        ChatMessage(
                            id = "attachment-message",
                            role = ChatRole.USER,
                            parts = listOf(
                                ChatPart.Document("file:///private/report", "../private/report #1.txt", "text/plain"),
                                ChatPart.Image("file:///private/image"),
                                ChatPart.Image("file:///private/second-image"),
                                ChatPart.Audio("file:///private/audio"),
                            ),
                            createdAtEpochMillis = 1,
                        ),
                    ),
                ),
            ),
            createdAtEpochMillis = 1,
        )

        assertEquals("文档：report #1.txt · 图片 2 · 音频 1", capsuleConversationAttachmentPreview(conversation))
    }

    @Test
    fun missingAttachmentFailureExplainsHowToRecover() {
        assertEquals(
            "归档中有消息引用附件，但 ZIP 缺少附件内容。请在 Android 原版重新导出完整会话归档后再试；此次未导入。",
            capsuleImportIssueMessage(listOf("capsule is missing referenced local attachments")),
        )
    }

    @Test
    fun invalidArchiveIssueExplainsSafeRecovery() {
        assertEquals(
            "归档包含不安全的附件路径，已阻止导入。请从原版重新导出归档。",
            capsuleImportIssueMessage(listOf("archive contains an unsafe payload path")),
        )
    }

    @Test
    fun failedFormatChecksKeepAndroidBackupDiagnosticVisible() {
        val message = capsuleArchiveImportFailure(
            capsuleIssues = listOf("capsule manifest is invalid"),
            androidBackupIssues = listOf("backup is missing settings.json"),
        )
        kotlin.test.assertTrue(message.contains("capsule manifest is invalid"))
        kotlin.test.assertTrue(message.contains("backup is missing settings.json"))
    }

    @Test
    fun reviewCleanupAttemptsEveryStagedFileAndReportsPartialFailure() = kotlinx.coroutines.test.runTest {
        val rolledBack = mutableListOf<String>()
        val result = rollbackCapsuleReviewFiles(
            listOf(
                staged("first", rolledBack, fails = true),
                staged("second", rolledBack),
            ),
        )

        assertTrue(result)
        assertEquals(listOf("second", "first"), rolledBack)
        assertFalse(rollbackCapsuleReviewFiles(emptyList()))
    }

    private fun message(id: String, role: ChatRole, text: String) = ChatMessage(
        id = id,
        role = role,
        parts = listOf(ChatPart.Text(text)),
        createdAtEpochMillis = 1,
    )

    private fun staged(name: String, rolledBack: MutableList<String>, fails: Boolean = false) =
        object : ConversationCapsuleStagedFiles {
            override val replacementUris: Map<String, String> = emptyMap()
            override suspend fun commit() = Unit
            override suspend fun rollback() {
                rolledBack += name
                if (fails) error("cleanup failed")
            }
        }
}
