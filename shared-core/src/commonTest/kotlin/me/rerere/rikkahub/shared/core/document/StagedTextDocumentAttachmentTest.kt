package me.rerere.rikkahub.shared.core.document

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleAttachment
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleFileStore
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleStagedFiles

class StagedTextDocumentAttachmentTest {
    @Test
    fun validBytesAreStagedAndMessagePartUsesStoreUri() = runTest {
        val sourceUrl = "file:///picker/source/note.txt"
        var received: List<ConversationCapsuleAttachment>? = null
        val result = StagedTextDocumentAttachment.stage(
            sourceUrl, "note.txt", "text/plain", "hello".encodeToByteArray(),
            ConversationCapsuleFileStore { attachments ->
                received = attachments
                staged(mapOf(sourceUrl to "file:///app/capsule/note"))
            },
        )
        val value = assertIs<StagedTextDocumentAttachmentResult.Staged>(result)
        assertEquals(1, received?.size)
        assertEquals("hello", received!!.single().bytes.decodeToString())
        assertEquals(ChatPart.Document("file:///app/capsule/note", "note.txt", "text/plain"), value.part)
        assertEquals("hello", value.decodedText)
        value.files.commit()
    }

    @Test
    fun rejectedTextDoesNotWriteAndInvalidMappingRollsBackStagedBytes() = runTest {
        var stageCalls = 0
        val rejectingStore = ConversationCapsuleFileStore {
            stageCalls++
            staged(emptyMap())
        }
        val invalidText = StagedTextDocumentAttachment.stage(
            "file:///source/note.txt", "note.txt", "application/pdf", byteArrayOf(1), rejectingStore,
        )
        assertIs<StagedTextDocumentAttachmentResult.Rejected>(invalidText)
        assertEquals(0, stageCalls)

        var rolledBack = false
        val badMapping = StagedTextDocumentAttachment.stage(
            "file:///source/note.txt", "note.txt", "text/plain", "hello".encodeToByteArray(),
            ConversationCapsuleFileStore {
                object : ConversationCapsuleStagedFiles {
                    override val replacementUris = emptyMap<String, String>()
                    override suspend fun commit() = Unit
                    override suspend fun rollback() { rolledBack = true }
                }
            },
        )
        assertIs<StagedTextDocumentAttachmentResult.Rejected>(badMapping)
        assertEquals(true, rolledBack)
    }

    private fun staged(mapping: Map<String, String>) = object : ConversationCapsuleStagedFiles {
        override val replacementUris = mapping
        override suspend fun commit() = Unit
        override suspend fun rollback() = Unit
    }
}
