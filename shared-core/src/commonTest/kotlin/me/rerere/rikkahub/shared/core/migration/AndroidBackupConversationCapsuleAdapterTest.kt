package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class AndroidBackupConversationCapsuleAdapterTest {
    @Test
    fun explicitBackupPathsFeedResolvedBytesIntoCapsuleExporterAndImporter() = runTest {
        val sourceUrl = "file:///device/files/upload/note.txt"
        val row = OriginalConversationEntityRow(
            id = conversationId,
            assistantId = assistantId,
            title = "imported conversation",
            legacyNodesJson = "[]",
            createAtEpochMillis = 1,
            updateAtEpochMillis = 2,
            chatSuggestionsJson = "[]",
            isPinned = false,
            customSystemPrompt = "",
            modeInjectionIdsJson = "[]",
            lorebookIdsJson = "[]",
            workspaceCwd = "",
            folderId = "",
            configJson = "",
            preview = "",
        )
        val node = OriginalMessageNodeRow(
            id = nodeId,
            conversationId = conversationId,
            nodeIndex = 0,
            messagesJson = """[{"id":"$messageId","role":"user","parts":[{"type":"document","url":"$sourceUrl","fileName":"note.txt","mime":"text/plain"}]}]""",
            selectIndex = 0,
        )
        val bytes = "note body".encodeToByteArray()
        val exported = assertIs<OriginalConversationCapsuleExportResult.Valid>(
            AndroidBackupConversationCapsuleAdapter.exportConversation(
                conversation = row,
                nodes = listOf(node),
                filesDirFileUriPrefix = "file:///device/files/",
                archiveRootPrefix = "",
                backupEntries = listOf(AndroidBackupAttachmentEntry("upload/note.txt", bytes, "text/plain")),
                localFileUrls = setOf(sourceUrl),
            ),
        ).capsule

        val imported = assertIs<OriginalConversationCapsuleImportResult.Valid>(
            OriginalConversationCapsuleImporter.importCapsule(
                exported.manifestJson,
                exported.archiveEntries,
                ConversationCapsuleFileStore { attachments ->
                    assertEquals(bytes.toList(), attachments.single().bytes.toList())
                    object : ConversationCapsuleStagedFiles {
                        override val replacementUris = mapOf(sourceUrl to "file:///apple/note.txt")
                        override suspend fun commit() = Unit
                        override suspend fun rollback() = Unit
                    }
                },
            ),
        ).capsule
        assertEquals("file:///apple/note.txt", imported.conversation.nodes.single().messages.single()["parts"]!!.jsonArray.single().jsonObject["url"]!!.jsonPrimitive.content)
    }

    private companion object {
        const val conversationId = "11111111-1111-4111-8111-111111111111"
        const val assistantId = "22222222-2222-4222-8222-222222222222"
        const val nodeId = "33333333-3333-4333-8333-333333333333"
        const val messageId = "44444444-4444-4444-8444-444444444444"
    }
}
