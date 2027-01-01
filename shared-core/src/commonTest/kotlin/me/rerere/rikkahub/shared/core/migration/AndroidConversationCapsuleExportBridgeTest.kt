package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.rikkahub.shared.core.chat.AndroidConversationRawPayload
import me.rerere.rikkahub.shared.core.chat.AndroidConversationRowPayload
import me.rerere.rikkahub.shared.core.chat.AndroidMessageNodePayload
import me.rerere.rikkahub.shared.core.chat.ChatConversation

class AndroidConversationCapsuleExportBridgeTest {
    @Test
    fun exportsRawRowsAndDeduplicatedAttachmentBytesThroughReadCallback() = runTest {
        val sourceUrl = "file:///private/conversation/photo.png"
        val bytes = byteArrayOf(2, 7, 1, 8)
        var reads = 0
        val result = assertIs<OriginalConversationCapsuleZipExportResult.Valid>(
            AndroidConversationCapsuleExportBridge.export(conversation(sourceUrl), readAttachment = { url ->
                assertEquals(sourceUrl, url)
                reads++
                bytes
            }),
        )
        assertEquals(1, reads, "repeated URL references should be read once")

        var staged: List<ConversationCapsuleAttachment>? = null
        val imported = assertIs<OriginalConversationCapsuleImportResult.Valid>(
            OriginalConversationCapsuleZipImporter.importZip(result.archive.archiveBytes, fileStore = { attachments ->
                staged = attachments
                object : ConversationCapsuleStagedFiles {
                    override val replacementUris = mapOf(sourceUrl to "file:///restored/photo")
                    override suspend fun commit() = Unit
                    override suspend fun rollback() = Unit
                }
            }),
        ).capsule
        assertEquals(2, imported.conversation.nodes.single().messages.size)
        assertEquals("opaque-row", imported.conversation.unknownFields["futureColumn"]?.toString()?.trim('"'))
        val folder = imported.conversation.unknownFields["androidConversationFolder"] as kotlinx.serialization.json.JsonObject
        assertEquals("Research", folder["name"]?.toString()?.trim('"'))
        assertEquals("3", folder["sortIndex"]?.toString())
        val folderCatalog = imported.conversation.unknownFields["androidConversationFolders"] as kotlinx.serialization.json.JsonArray
        assertEquals(2, folderCatalog.size)
        assertEquals("Empty", (folderCatalog.first() as kotlinx.serialization.json.JsonObject)["name"]?.toString()?.trim('"'))
        assertEquals("opaque-node", imported.conversation.nodes.single().unknownFields["futureNode"]?.toString()?.trim('"'))
        val firstMessage = imported.conversation.nodes.single().messages.first()
        assertEquals("keep", firstMessage["futureMessage"]?.let { (it as kotlinx.serialization.json.JsonObject)["value"]?.toString()?.trim('"') })
        assertEquals("future-part", ((firstMessage["parts"] as kotlinx.serialization.json.JsonArray).first() as kotlinx.serialization.json.JsonObject)["futurePart"]?.toString()?.trim('"'))
        assertEquals(1, staged?.size)
        assertEquals("photo.png", staged?.single()?.fileName)
        assertEquals("image/png", staged?.single()?.mediaType)
        assertContentEquals(bytes, staged?.single()?.bytes)
    }

    @Test
    fun rejectsMissingOrOversizedAttachmentWithoutProducingArchive() = runTest {
        val sourceUrl = "file:///private/conversation/photo.png"
        assertIs<OriginalConversationCapsuleZipExportResult.Invalid>(
            AndroidConversationCapsuleExportBridge.export(conversation(sourceUrl), readAttachment = { null }),
        )
        assertIs<OriginalConversationCapsuleZipExportResult.Invalid>(
            AndroidConversationCapsuleExportBridge.export(
                conversation(sourceUrl),
                readAttachment = { byteArrayOf(1, 2, 3) },
                maxAttachmentBytes = 2,
            ),
        )
        assertNull(
            (AndroidConversationCapsuleExportBridge.export(conversation(sourceUrl), readAttachment = { null }) as? OriginalConversationCapsuleZipExportResult.Valid)
                ?.archive,
        )
    }

    private fun conversation(sourceUrl: String): ChatConversation {
        val part = buildJsonObject {
            put("type", "image")
            put("url", sourceUrl)
            put("fileName", "photo.png")
            put("mime", "image/png")
            put("futurePart", "future-part")
        }
        val message = buildJsonObject {
            put("id", messageId)
            put("role", "user")
            put("parts", kotlinx.serialization.json.buildJsonArray { add(part); add(part) })
            put("futureMessage", buildJsonObject { put("value", "keep") })
        }
        val alternate = buildJsonObject {
            put("id", alternateMessageId)
            put("role", "assistant")
            put("parts", kotlinx.serialization.json.buildJsonArray { })
        }
        return ChatConversation(
            id = conversationId,
            assistantId = assistantId,
            createdAtEpochMillis = 1,
            androidRawPayload = AndroidConversationRawPayload(
                row = AndroidConversationRowPayload(
                    id = conversationId,
                    assistantId = assistantId,
                    title = "Raw Android conversation",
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
                    configJson = "{}",
                    preview = "",
                    unknownFields = buildJsonObject {
                        put("futureColumn", "opaque-row")
                        put("androidConversationFolder", buildJsonObject {
                            put("id", "66666666-6666-4666-8666-666666666666")
                            put("assistantId", assistantId)
                            put("name", "Research")
                            put("sortIndex", 3)
                            put("createAt", 42)
                        })
                        put("androidConversationFolders", kotlinx.serialization.json.buildJsonArray {
                            add(buildJsonObject {
                                put("id", "77777777-7777-4777-8777-777777777777")
                                put("assistantId", assistantId)
                                put("name", "Empty")
                                put("sortIndex", 1)
                                put("createAt", 41)
                            })
                            add(buildJsonObject {
                                put("id", "66666666-6666-4666-8666-666666666666")
                                put("assistantId", assistantId)
                                put("name", "Research")
                                put("sortIndex", 3)
                                put("createAt", 42)
                            })
                        })
                    },
                ),
                nodes = listOf(
                    AndroidMessageNodePayload(
                        id = nodeId,
                        conversationId = conversationId,
                        nodeIndex = 0,
                        messages = listOf(message, alternate),
                        selectIndex = 1,
                        unknownFields = buildJsonObject { put("futureNode", "opaque-node") },
                    ),
                ),
                unknownManifestFields = buildJsonObject { put("futureManifest", true) },
            ),
        )
    }

    private companion object {
        const val conversationId = "11111111-1111-4111-8111-111111111111"
        const val assistantId = "22222222-2222-4222-8222-222222222222"
        const val nodeId = "33333333-3333-4333-8333-333333333333"
        const val messageId = "44444444-4444-4444-8444-444444444444"
        const val alternateMessageId = "55555555-5555-4555-8555-555555555555"
    }
}
