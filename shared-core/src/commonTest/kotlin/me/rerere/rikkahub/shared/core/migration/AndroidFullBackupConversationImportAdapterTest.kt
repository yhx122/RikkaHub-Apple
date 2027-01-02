package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ConversationLibrary

class AndroidFullBackupConversationImportAdapterTest {
    @Test
    fun rejectsCaseOnlyDuplicateConversationIdsBeforeStagingFiles() = runTest {
        var stagingCalls = 0
        val result = AndroidFullBackupConversationImportAdapter.prepare(
            rows = listOf(
                AndroidFullBackupConversationRows(row(), emptyList()),
                AndroidFullBackupConversationRows(row().copy(id = conversationId.uppercase()), emptyList()),
            ),
            backupFiles = emptyMap(),
            filesDirFileUriPrefix = "file:///device/files/",
            archiveRootPrefix = "",
            fileStore = ConversationCapsuleFileStore {
                stagingCalls++
                error("duplicate rows must be rejected before attachment staging")
            },
        )

        val invalid = assertIs<AndroidFullBackupConversationPrepareResult.Invalid>(result)
        assertEquals(listOf("Android backup contains duplicate conversation IDs"), invalid.issues)
        assertEquals(0, stagingCalls)
    }

    @Test
    fun caseOnlyConflictWithExistingLibraryConversationIsSkippedWithoutWriting() = runTest {
        val existing = ChatConversation(conversationId, assistantId, "Existing", createdAtEpochMillis = 1)
        val current = ConversationLibrary(listOf(existing), conversationId)
        var persistCalled = false
        val result = AndroidFullBackupConversationImportAdapter.import(
            current = current,
            rows = listOf(AndroidFullBackupConversationRows(row().copy(id = conversationId.uppercase()), emptyList())),
            backupFiles = emptyMap(),
            filesDirFileUriPrefix = "file:///device/files/",
            archiveRootPrefix = "",
            fileStore = ConversationCapsuleFileStore { error("no attachments should be staged") },
        ) {
            persistCalled = true
            true
        }

        val libraryImport = assertIs<AndroidFullBackupConversationImportResult.LibraryImport>(result).result
        val noChanges = assertIs<ConversationLibraryImportResult.NoChanges>(libraryImport)
        assertEquals(listOf(conversationId), noChanges.skippedConflictingIds)
        assertFalse(persistCalled)
    }

    @Test
    fun projectsDecodedBackupRowsAndPreservesRawBranchesAndUnknownFields() = runTest {
        val row = row().copy(unknownFields = JsonObject(mapOf("futureColumn" to kotlinx.serialization.json.JsonPrimitive("kept"))))
        val nodes = listOf(
            OriginalMessageNodeRow(
                id = nodeId,
                conversationId = conversationId,
                nodeIndex = 0,
                messagesJson = """[
                    {"id":"$messageId","role":"user","parts":[{"type":"text","text":"old branch"}]},
                    {"id":"$secondMessageId","role":"user","parts":[{"type":"text","text":"current branch"}]}
                ]""".trimIndent(),
                selectIndex = 1,
                unknownFields = JsonObject(mapOf("futureNodeColumn" to kotlinx.serialization.json.JsonPrimitive(7))),
            ),
        )
        val result = AndroidFullBackupConversationImportAdapter.prepare(
            rows = listOf(AndroidFullBackupConversationRows(row, nodes)),
            backupFiles = emptyMap(),
            filesDirFileUriPrefix = "file:///device/files/",
            archiveRootPrefix = "",
            fileStore = ConversationCapsuleFileStore { error("no attachments should be staged") },
        )

        val prepared = assertIs<AndroidFullBackupConversationPrepareResult.Prepared>(result).conversations.single().conversation
        assertEquals(conversationId, prepared.id)
        assertEquals("Imported", prepared.title)
        assertEquals(2, prepared.nodes.single().alternatives.size)
        assertEquals(1, prepared.nodes.single().selectedIndex)
        assertEquals("current branch", prepared.nodes.single().alternatives[1].textContent())
        assertEquals("kept", prepared.androidRawPayload!!.row.unknownFields["futureColumn"]!!.jsonPrimitive.content)
        assertEquals(7, prepared.androidRawPayload!!.nodes.single().unknownFields["futureNodeColumn"]!!.jsonPrimitive.intOrNull)
    }

    @Test
    fun mapsAndroidNodeFavoritesIntoImportedConversationProjection() = runTest {
        val favorite = AndroidFullBackupFavoriteRow(
            id = "node:$conversationId:$nodeId",
            type = "node",
            refKey = "node:$conversationId:$nodeId",
            refJson = "{\"conversationId\":\"$conversationId\",\"nodeId\":\"$nodeId\"}",
            snapshotJson = "",
            metaJson = null,
            createdAt = 1,
            updatedAt = 2,
        )
        val node = OriginalMessageNodeRow(
            id = nodeId,
            conversationId = conversationId,
            nodeIndex = 0,
            messagesJson = """[{"id":"$messageId","role":"assistant","parts":[{"type":"text","text":"saved"}]}]""",
            selectIndex = 0,
        )

        val result = AndroidFullBackupConversationImportAdapter.prepare(
            rows = listOf(AndroidFullBackupConversationRows(row(), listOf(node))),
            backupFiles = emptyMap(),
            filesDirFileUriPrefix = "file:///device/files/",
            archiveRootPrefix = "",
            fileStore = ConversationCapsuleFileStore { error("no attachments should be staged") },
            favorites = listOf(favorite),
        )

        val imported = assertIs<AndroidFullBackupConversationPrepareResult.Prepared>(result).conversations.single().conversation
        assertTrue(imported.nodes.single().isFavorite)
        assertEquals("true", imported.androidRawPayload!!.nodes.single().unknownFields["isFavorite"]!!.jsonPrimitive.content)
    }

    @Test
    fun canonicalizesImportedFolderIdToTheRoomFolderId() = runTest {
        val folderId = "44444444-4444-4444-8444-444444444444"
        val mapped = AndroidFullBackupRoomRowsMapper.map(
            conversations = listOf(row().copy(folderId = folderId.uppercase())),
            messageNodes = emptyList(),
            folders = listOf(AndroidFullBackupFolderRow(folderId, assistantId.uppercase(), "Research", 0, 1)),
        )!!.single()
        val prepared = AndroidFullBackupConversationImportAdapter.prepare(
            rows = listOf(mapped),
            backupFiles = emptyMap(),
            filesDirFileUriPrefix = "file:///device/files/",
            archiveRootPrefix = "",
            fileStore = ConversationCapsuleFileStore { error("no attachments should be staged") },
        )

        val conversation = assertIs<AndroidFullBackupConversationPrepareResult.Prepared>(prepared).conversations.single().conversation
        assertEquals(folderId, conversation.folderId)
    }

    @Test
    fun importedLibraryBatchStagesRewritesAndCommitsAndroidAttachment() = runTest {
        val sourceUrl = "file:///device/files/upload/note.txt"
        val row = row()
        val node = OriginalMessageNodeRow(
            nodeId,
            conversationId,
            0,
            """[{"id":"$messageId","role":"user","parts":[{"type":"document","url":"$sourceUrl","fileName":"note.txt","mime":"text/plain"}]}]""",
            0,
        )
        var stagedBytes: List<Byte>? = null
        var committed = false
        val store = ConversationCapsuleFileStore { attachments ->
            stagedBytes = attachments.single().bytes.toList()
            object : ConversationCapsuleStagedFiles {
                override val replacementUris = mapOf(sourceUrl to "file:///apple/imported/note.txt")
                override suspend fun commit() { committed = true }
                override suspend fun rollback() { error("successful persistence must not roll back") }
            }
        }
        val current = ConversationLibrary(
            listOf(ChatConversation("existing", assistantId, "Existing", createdAtEpochMillis = 1)),
            "existing",
        )
        var saved: ConversationLibrary? = null
        val bytes = "note body".encodeToByteArray()
        val result = AndroidFullBackupConversationImportAdapter.import(
            current,
            listOf(AndroidFullBackupConversationRows(row, listOf(node))),
            mapOf("upload/note.txt" to bytes),
            "file:///device/files/",
            "",
            store,
        ) {
            saved = it
            true
        }

        val summary = assertIs<AndroidFullBackupConversationImportResult.LibraryImport>(result).result
        val committedSummary = assertIs<ConversationLibraryImportResult.Committed>(summary).summary
        assertTrue(committed)
        assertEquals(bytes.toList(), stagedBytes)
        assertEquals(listOf(conversationId), committedSummary.importedIds)
        val imported = committedSummary.library.active
        val rawUrl = imported.androidRawPayload!!.nodes.single().messages.single()["parts"]!!.jsonArray.single()
            .jsonObject["url"]!!.jsonPrimitive.content
        assertEquals("file:///apple/imported/note.txt", rawUrl)
        assertEquals(
            "file:///apple/imported/note.txt",
            saved!!.active.androidRawPayload!!.nodes.single().messages.single()["parts"]!!.jsonArray
                .single().jsonObject["url"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun oneInvalidRowRollsBackEarlierStagedAttachmentsAndImportsNothing() = runTest {
        val sourceUrl = "file:///device/files/upload/note.txt"
        val events = mutableListOf<String>()
        val store = ConversationCapsuleFileStore {
            object : ConversationCapsuleStagedFiles {
                override val replacementUris = mapOf(sourceUrl to "file:///apple/imported/note.txt")
                override suspend fun commit() { events += "commit" }
                override suspend fun rollback() { events += "rollback" }
            }
        }
        val node = OriginalMessageNodeRow(
            nodeId,
            conversationId,
            0,
            """[{"id":"$messageId","role":"user","parts":[{"type":"document","url":"$sourceUrl","fileName":"note.txt","mime":"text/plain"}]}]""",
            0,
        )
        val invalid = row().copy(id = "not-a-uuid")
        val result = AndroidFullBackupConversationImportAdapter.prepare(
            rows = listOf(
                AndroidFullBackupConversationRows(row(), listOf(node)),
                AndroidFullBackupConversationRows(invalid, emptyList()),
            ),
            backupFiles = mapOf("upload/note.txt" to byteArrayOf(1)),
            filesDirFileUriPrefix = "file:///device/files/",
            archiveRootPrefix = "",
            fileStore = store,
        )

        val failure = assertIs<AndroidFullBackupConversationPrepareResult.Invalid>(result)
        assertFalse(failure.rollbackFailed)
        assertTrue(failure.issues.any { it.contains("UUID") })
        assertEquals(listOf("rollback"), events)
    }

    private fun row() = OriginalConversationEntityRow(
        id = conversationId,
        assistantId = assistantId,
        title = "Imported",
        legacyNodesJson = "[]",
        createAtEpochMillis = 1,
        updateAtEpochMillis = 2,
        chatSuggestionsJson = "[]",
        isPinned = false,
        customSystemPrompt = "kept system prompt",
        modeInjectionIdsJson = "[]",
        lorebookIdsJson = "[]",
        workspaceCwd = "",
        folderId = "",
        configJson = "{}",
        preview = "latest message",
    )

    private companion object {
        const val conversationId = "11111111-1111-4111-8111-111111111111"
        const val assistantId = "22222222-2222-4222-8222-222222222222"
        const val nodeId = "33333333-3333-4333-8333-333333333333"
        const val messageId = "44444444-4444-4444-8444-444444444444"
        const val secondMessageId = "55555555-5555-4555-8555-555555555555"
    }
}
