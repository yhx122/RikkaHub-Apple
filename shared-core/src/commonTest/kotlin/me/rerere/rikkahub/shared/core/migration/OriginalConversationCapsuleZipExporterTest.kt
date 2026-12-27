package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class OriginalConversationCapsuleZipExporterTest {
    @Test
    fun writesArchiveKodecZipThatTheCapsuleImporterReadsWithoutLosingAttachmentOrRawRows() = runTest {
        val sourceUrl = "file:///android/files/upload/photo.png"
        val original = row()
        val messages = """[{"id":"$messageId","role":"user","parts":[{"type":"image","url":"$sourceUrl","future":"kept"}]}]"""
        val written = assertIs<OriginalConversationCapsuleZipExportResult.Valid>(
            OriginalConversationCapsuleZipExporter.export(
                original,
                listOf(OriginalMessageNodeRow(nodeId, conversationId, 0, messages, 0)),
                listOf(OriginalConversationCapsuleAttachmentInput(sourceUrl, "photo.png", "image/png", byteArrayOf(8, 6, 7, 5, 3, 0, 9))),
            ),
        ).archive

        assertTrue(written.archiveBytes.size < OriginalConversationCapsuleZipExporter.DEFAULT_MAX_ARCHIVE_BYTES)
        assertEquals(1, written.attachmentCount)
        var stored: List<ConversationCapsuleAttachment>? = null
        val imported = assertIs<OriginalConversationCapsuleImportResult.Valid>(
            OriginalConversationCapsuleZipImporter.importZip(
                written.archiveBytes,
                ConversationCapsuleFileStore { attachments ->
                    stored = attachments
                    object : ConversationCapsuleStagedFiles {
                        override val replacementUris = mapOf(sourceUrl to "file:///app/capsules/photo")
                        override suspend fun commit() = Unit
                        override suspend fun rollback() = Unit
                    }
                },
            ),
        ).capsule

        assertEquals(original.id, imported.conversation.id)
        assertEquals(original.title, imported.conversation.title)
        assertEquals(original.configJson, imported.conversation.configJson)
        assertEquals(sourceUrl, stored!!.single().sourceUrl)
        assertEquals(listOf(8.toByte(), 6, 7, 5, 3, 0, 9), stored!!.single().bytes.toList())
        assertTrue(imported.conversation.nodes.single().messages.single().toString().contains("file:///app/capsules/photo"))
        assertTrue(imported.conversation.nodes.single().messages.single().toString().contains("future"))
    }

    @Test
    fun enforcesAttachmentAndArchiveBudgetsBeforeWritingZip() {
        val largeAttachment = listOf(OriginalConversationCapsuleAttachmentInput("file:///source", "x", null, ByteArray(5)))
        val node = OriginalMessageNodeRow(
            nodeId,
            conversationId,
            0,
            """[{"id":"$messageId","role":"user","parts":[{"type":"document","url":"file:///source"}]}]""",
            0,
        )
        val attachmentLimit = assertIs<OriginalConversationCapsuleZipExportResult.Invalid>(
            OriginalConversationCapsuleZipExporter.export(row(), listOf(node), largeAttachment, maxAttachmentBytes = 4),
        )
        assertTrue(attachmentLimit.issues.any { it.contains("attachment") })
        val archiveLimit = assertIs<OriginalConversationCapsuleZipExportResult.Invalid>(
            OriginalConversationCapsuleZipExporter.export(row(), listOf(node), largeAttachment, maxArchiveBytes = 100),
        )
        assertTrue(archiveLimit.issues.any { it.contains("ZIP") })
    }

    private fun row() = OriginalConversationEntityRow(
        id = conversationId,
        assistantId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
        title = "Android backup conversation",
        legacyNodesJson = "[]",
        createAtEpochMillis = 123,
        updateAtEpochMillis = 456,
        chatSuggestionsJson = "[]",
        isPinned = true,
        customSystemPrompt = "system",
        modeInjectionIdsJson = "[]",
        lorebookIdsJson = "[]",
        workspaceCwd = "",
        folderId = "",
        configJson = "{}",
        preview = "preview",
    )

    companion object {
        private const val conversationId = "11111111-1111-4111-8111-111111111111"
        private const val nodeId = "22222222-2222-4222-8222-222222222222"
        private const val messageId = "33333333-3333-4333-8333-333333333333"
    }
}
