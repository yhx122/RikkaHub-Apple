package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.ChatUsage
import me.rerere.rikkahub.shared.core.chat.ConversationFolder
import me.rerere.rikkahub.shared.core.chat.ConversationLibrary
import me.rerere.rikkahub.shared.core.chat.AndroidConversationRawPayload
import me.rerere.rikkahub.shared.core.chat.AndroidConversationRowPayload
import me.rerere.rikkahub.shared.core.chat.AndroidMessageNodePayload
import me.rerere.rikkahub.shared.core.chat.MessageNode

class AndroidConversationProjectionTest {
    @Test
    fun androidFolderRecoveryReusesCaseInsensitiveUuidMatch() {
        val folderId = "55555555-5555-4555-8555-555555555555"
        val androidFolderId = folderId.uppercase()
        val existingFolder = ConversationFolder(folderId, assistantId, "Existing", sortIndex = 4, createdAt = 9)
        val conversation = ChatConversation(
            id = conversationId,
            assistantId = assistantId,
            createdAtEpochMillis = 1,
            folderId = folderId,
            androidRawPayload = AndroidConversationRawPayload(
                row = AndroidConversationRowPayload(
                    id = conversationId, assistantId = assistantId, title = "Imported", legacyNodesJson = "[]",
                    createAtEpochMillis = 1, updateAtEpochMillis = 1, chatSuggestionsJson = "[]", isPinned = false,
                    customSystemPrompt = "", modeInjectionIdsJson = "[]", lorebookIdsJson = "[]", workspaceCwd = "",
                    folderId = androidFolderId, configJson = "{}", preview = "",
                    unknownFields = buildJsonObject {
                        put("androidConversationFolders", buildJsonArray {
                            add(buildJsonObject {
                                put("id", androidFolderId)
                                put("assistantId", assistantId)
                                put("name", "Android duplicate")
                                put("sortIndex", 0)
                                put("createAt", 1)
                            })
                        })
                    },
                ),
                nodes = emptyList(),
            ),
        )
        val library = ConversationLibrary(listOf(conversation), conversationId, folders = listOf(existingFolder))

        val recovered = library.withAndroidConversationFolders()

        assertEquals(listOf(existingFolder), recovered.folders)
        assertEquals(folderId, recovered.conversations.single().folderId)
    }

    @Test
    fun exportPreservesRawFolderIdUnlessUserExplicitlyMovesConversationOut() {
        val conversation = ChatConversation(
            id = conversationId,
            assistantId = assistantId,
            createdAtEpochMillis = 1,
            androidRawPayload = AndroidConversationRawPayload(
                row = AndroidConversationRowPayload(
                    id = conversationId, assistantId = assistantId, title = "Imported", legacyNodesJson = "[]",
                    createAtEpochMillis = 1, updateAtEpochMillis = 1, chatSuggestionsJson = "[]", isPinned = false,
                    customSystemPrompt = "", modeInjectionIdsJson = "[]", lorebookIdsJson = "[]", workspaceCwd = "",
                    folderId = "22222222-2222-4222-8222-222222222222", configJson = "{}", preview = "",
                ),
                nodes = emptyList(),
            ),
        )

        fun exportedFolderId(chat: ChatConversation): String = assertIs<OriginalConversationCapsuleExportResult.Valid>(
            OriginalConversationCapsuleExporter.exportAndroidProjection(chat, emptyList()),
        ).capsule.manifestJson.let { manifest ->
            Json.parseToJsonElement(manifest).jsonObject.getValue("conversation").jsonObject
                .getValue("folderId").jsonPrimitive.content
        }

        assertEquals("22222222-2222-4222-8222-222222222222", exportedFolderId(conversation))
        assertEquals("", exportedFolderId(conversation.copy(folderId = null, folderAssignmentModified = true)))
    }

    @Test
    fun exportPersistsNewFavoriteWhenSourceNodeHadNoFavoriteExtension() {
        val conversation = ChatConversation(
            id = conversationId,
            assistantId = assistantId,
            nodes = listOf(MessageNode(
                nodeId,
                listOf(ChatMessage(id = messageId, role = ChatRole.USER, parts = emptyList<ChatPart>(), createdAtEpochMillis = 1)),
                selectedIndex = 0,
                isFavorite = true,
            )),
            createdAtEpochMillis = 1,
            androidRawPayload = AndroidConversationRawPayload(
                row = AndroidConversationRowPayload(
                    id = conversationId, assistantId = assistantId, title = "Imported", legacyNodesJson = "[]",
                    createAtEpochMillis = 1, updateAtEpochMillis = 1, chatSuggestionsJson = "[]", isPinned = false,
                    customSystemPrompt = "", modeInjectionIdsJson = "[]", lorebookIdsJson = "[]", workspaceCwd = "",
                    folderId = "", configJson = "{}", preview = "",
                ),
                nodes = listOf(AndroidMessageNodePayload(
                    nodeId, conversationId, 0,
                    listOf(buildJsonObject {
                        put("id", messageId)
                        put("role", "user")
                        put("parts", buildJsonArray { })
                    }),
                    0,
                )),
            ),
        )

        val exported = assertIs<OriginalConversationCapsuleExportResult.Valid>(
            OriginalConversationCapsuleExporter.exportAndroidProjection(conversation, emptyList()),
        ).capsule
        val node = Json.parseToJsonElement(exported.manifestJson).jsonObject["nodes"]!!.jsonArray.single().jsonObject
        assertEquals("true", node["isFavorite"]!!.jsonPrimitive.content)
    }

    @Test
    fun snapshotReloadThenExporterKeepsUnknownAndroidRowNodeMessageAndPartFields() = runTest {
        val sourceUrl = "file:///android/files/upload/photo.png"
        val localUrl = "file:///apple/capsule/photo"
        val rawMessages = """[{"id":"$messageId","role":"assistant","createdAt":"2026-08-12T09:01:00.123","modelId":"model-1","modelSnapshot":{"modelId":"model-1","displayName":"Original Model"},"usage":{"promptTokens":12,"completionTokens":8,"cachedTokens":3,"totalTokens":20},"generationTimeMs":450,"isContextCheckpoint":true,"parts":[{"type":"image","url":"$sourceUrl","mime":"image/png","futurePart":{"keep":true}},{"type":"search","futureSearch":{"raw":7}}],"futureMessage":{"keep":true}}]"""
        val manifest = buildJsonObject {
            put("format", OriginalConversationCapsuleImporter.FORMAT)
            put("version", OriginalConversationCapsuleImporter.VERSION)
            put("futureManifest", buildJsonObject { put("keep", true) })
            put("conversation", buildJsonObject {
                put("id", conversationId)
                put("assistantId", assistantId)
                put("title", "Imported")
                put("legacyNodesJson", "[]")
                put("createAtEpochMillis", 1)
                put("updateAtEpochMillis", 2)
                put("chatSuggestionsJson", "[]")
                put("isPinned", true)
                put("customSystemPrompt", "prompt")
                put("modeInjectionIdsJson", "[]")
                put("lorebookIdsJson", "[]")
                put("workspaceCwd", "/workspace")
                put("folderId", "")
                put("configJson", "{}")
                put("preview", "summary")
                put("futureColumn", buildJsonObject { put("keep", true) })
            })
            put("nodes", buildJsonArray {
                add(buildJsonObject {
                    put("id", nodeId)
                    put("conversationId", conversationId)
                    put("nodeIndex", 0)
                    put("messagesJson", rawMessages)
                    put("selectIndex", 0)
                    put("isFavorite", true)
                    put("futureNodeColumn", buildJsonObject { put("keep", true) })
                })
            })
            put("attachments", buildJsonArray {
                add(buildJsonObject {
                    put("sourceUrl", sourceUrl)
                    put("archivePath", "attachments/photo.png")
                    put("fileName", "photo.png")
                    put("mediaType", "image/png")
                })
            })
        }.toString()
        val imported = assertIs<OriginalConversationCapsuleImportResult.Valid>(
            OriginalConversationCapsuleImporter.importCapsule(
                manifest,
                mapOf("attachments/photo.png" to byteArrayOf(1, 2, 3)),
                ConversationCapsuleFileStore { attachments ->
                    assertEquals(1, attachments.size)
                    object : ConversationCapsuleStagedFiles {
                        override val replacementUris = mapOf(sourceUrl to localUrl)
                        override suspend fun commit() = Unit
                        override suspend fun rollback() = Unit
                    }
                },
            ),
        ).capsule

        val projection = imported.toChatConversation()
        assertEquals(1, projection.nodes.single().alternatives.size)
        val projectedMessage = projection.nodes.single().alternatives.single()
        assertEquals("model-1", projectedMessage.modelId)
        assertEquals(
            LocalDateTime.parse("2026-08-12T09:01:00.123").toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds(),
            projectedMessage.createdAtEpochMillis,
        )
        assertEquals("Original Model", projectedMessage.modelNameSnapshot)
        assertEquals(ChatUsage(12, 8, 3, 20), projectedMessage.usage)
        assertEquals(450, projectedMessage.generationTimeMillis)
        assertEquals(true, projectedMessage.isContextCheckpoint)
        assertEquals(true, projection.nodes.single().isFavorite)
        assertNotNull(projection.androidRawPayload)
        val reloaded = Json.decodeFromString<ChatConversation>(Json.encodeToString(projection))
        assertEquals(projection, reloaded)
        val unFavorited = reloaded.copy(nodes = reloaded.nodes.map { it.setFavorite(false) })
        val reexported = assertIs<OriginalConversationCapsuleExportResult.Valid>(
            OriginalConversationCapsuleExporter.exportAndroidProjection(
                unFavorited,
                listOf(OriginalConversationCapsuleAttachmentInput(localUrl, "photo.png", "image/png", byteArrayOf(1, 2, 3))),
            ),
        ).capsule

        val root = Json.parseToJsonElement(reexported.manifestJson).jsonObject
        assertEquals(true, root["futureManifest"]!!.jsonObject["keep"]!!.jsonPrimitive.content.toBoolean())
        assertEquals(true, root["conversation"]!!.jsonObject["futureColumn"]!!.jsonObject["keep"]!!.jsonPrimitive.content.toBoolean())
        val node = root["nodes"]!!.jsonArray.single().jsonObject
        assertEquals(false, node["isFavorite"]!!.jsonPrimitive.content.toBoolean())
        assertEquals(true, node["futureNodeColumn"]!!.jsonObject["keep"]!!.jsonPrimitive.content.toBoolean())
        val message = Json.parseToJsonElement(node["messagesJson"]!!.jsonPrimitive.content).jsonArray.single().jsonObject
        assertEquals(true, message["futureMessage"]!!.jsonObject["keep"]!!.jsonPrimitive.content.toBoolean())
        val parts = message["parts"]!!.jsonArray
        assertEquals(localUrl, parts[0].jsonObject["url"]!!.jsonPrimitive.content)
        assertEquals(true, parts[0].jsonObject["futurePart"]!!.jsonObject["keep"]!!.jsonPrimitive.content.toBoolean())
        assertEquals(7, parts[1].jsonObject["futureSearch"]!!.jsonObject["raw"]!!.jsonPrimitive.content.toInt())
    }

    private companion object {
        const val conversationId = "11111111-1111-4111-8111-111111111111"
        const val assistantId = "22222222-2222-4222-8222-222222222222"
        const val nodeId = "33333333-3333-4333-8333-333333333333"
        const val messageId = "44444444-4444-4444-8444-444444444444"
    }
}
