package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class OriginalConversationCapsuleImporterTest {
    @Test
    fun importsAllAlternativesDeduplicatesRepeatedReferencesAndRewritesNestedToolUrls() = runTest {
        val sourceUrl = "file:///android/app/files/upload/photo.png"
        var stored: List<ConversationCapsuleAttachment>? = null
        val result = OriginalConversationCapsuleImporter.importCapsule(
            manifest = manifest(
                messages = """[
                  {"id":"$userId","role":"assistant","parts":[{"type":"image","url":"$sourceUrl","unknownPartField":{"kept":true}}],"futureMessageField":"kept"},
                  {"id":"$assistantId","role":"assistant","parts":[{"type":"tool","toolCallId":"call","toolName":"tool","input":"{}","output":[{"type":"document","url":"$sourceUrl","fileName":"photo.png","mime":"image/png"}]}]}
                ]""",
                attachments = attachment(sourceUrl, "attachments/photo.png"),
            ),
            archiveEntries = mapOf("attachments/photo.png" to byteArrayOf(1, 2, 3)),
            fileStore = ConversationCapsuleFileStore { files ->
                stored = files
                staged(mapOf(sourceUrl to "rikka-file://conversation/photo.png"))
            },
        )

        val capsule = when (result) {
            is OriginalConversationCapsuleImportResult.Valid -> result.capsule
            is OriginalConversationCapsuleImportResult.Invalid -> error(result.issues.joinToString())
        }
        assertEquals(1, stored?.size)
        assertEquals(listOf(1.toByte(), 2.toByte(), 3.toByte()), stored!!.single().bytes.toList())
        assertEquals(2, capsule.conversation.nodes.single().messages.size)
        val alternatives = capsule.conversation.nodes.single().messages
        val user = alternatives[0]
        assertEquals("kept", user["futureMessageField"]?.jsonPrimitive?.content)
        val userPart = user["parts"]!!.jsonArray.single().jsonObject
        assertEquals("rikka-file://conversation/photo.png", userPart["url"]?.jsonPrimitive?.content)
        assertEquals(true, userPart["unknownPartField"]!!.jsonObject["kept"]!!.jsonPrimitive.content.toBoolean())
        val toolOutput = alternatives[1]["parts"]!!.jsonArray.single().jsonObject["output"]!!.jsonArray.single().jsonObject
        assertEquals("rikka-file://conversation/photo.png", toolOutput["url"]?.jsonPrimitive?.content)
        assertEquals(mapOf(sourceUrl to "rikka-file://conversation/photo.png"), capsule.replacementUris)
    }

    @Test
    fun rejectsMissingAndExtraArchiveEntriesBeforeCallingStore() = runTest {
        var storeCalls = 0
        val store = ConversationCapsuleFileStore {
            storeCalls++
            staged(emptyMap())
        }
        val sourceUrl = "file:///app/file.png"
        val messageJson = """[{"id":"$userId","role":"user","parts":[{"type":"image","url":"$sourceUrl"}]}]"""

        val missing = OriginalConversationCapsuleImporter.importCapsule(
            manifest(messageJson, attachments = attachment(sourceUrl, "attachments/photo.png")),
            emptyMap(),
            store,
        )
        assertIs<OriginalConversationCapsuleImportResult.Invalid>(missing)

        val extra = OriginalConversationCapsuleImporter.importCapsule(
            manifest(messageJson),
            mapOf("attachments/unlisted.png" to byteArrayOf(9)),
            store,
        )
        assertIs<OriginalConversationCapsuleImportResult.Invalid>(extra)
        assertEquals(0, storeCalls)
    }

    @Test
    fun rejectsUnsafePathsDuplicateEntriesAndUnlistedLocalReferences() = runTest {
        val sourceUrl = "file:///app/file.png"
        val messageJson = """[{"id":"$userId","role":"user","parts":[{"type":"image","url":"$sourceUrl"}]}]"""
        val store = ConversationCapsuleFileStore { error("store must not be called") }
        val unsafe = OriginalConversationCapsuleImporter.importCapsule(
            manifest(messageJson, attachment(sourceUrl, "attachments/../photo.png")),
            mapOf("attachments/../photo.png" to byteArrayOf(1)),
            store,
        )
        assertIs<OriginalConversationCapsuleImportResult.Invalid>(unsafe)
        assertTrue(unsafe.issues.any { it.contains("unsafe") })

        val missingReference = OriginalConversationCapsuleImporter.importCapsule(
            manifest(messageJson),
            emptyMap(),
            store,
        )
        assertIs<OriginalConversationCapsuleImportResult.Invalid>(missingReference)
        assertTrue(missingReference.issues.any { it.contains("missing referenced") })
    }

    @Test
    fun rejectsDuplicateManifestUrlsAndArchivePaths() = runTest {
        val sourceUrl = "file:///app/file.png"
        val messageJson = """[{"id":"$userId","role":"user","parts":[{"type":"image","url":"$sourceUrl"}]}]"""
        val store = ConversationCapsuleFileStore { error("store must not be called") }
        val duplicateUrl = OriginalConversationCapsuleImporter.importCapsule(
            manifest(
                messages = messageJson,
                attachments = "${attachment(sourceUrl, "attachments/one.png")},${attachment(sourceUrl, "attachments/two.png")}",
            ),
            mapOf("attachments/one.png" to byteArrayOf(1), "attachments/two.png" to byteArrayOf(2)),
            store,
        )
        assertIs<OriginalConversationCapsuleImportResult.Invalid>(duplicateUrl)
        assertTrue(duplicateUrl.issues.any { it.contains("duplicate attachment sourceUrl") })

        val duplicatePath = OriginalConversationCapsuleImporter.importCapsule(
            manifest(
                messages = messageJson,
                attachments = "${attachment(sourceUrl, "attachments/one.png")},${attachment("file:///app/other.png", "attachments/one.png")}",
            ),
            mapOf("attachments/one.png" to byteArrayOf(1)),
            store,
        )
        assertIs<OriginalConversationCapsuleImportResult.Invalid>(duplicatePath)
        assertTrue(duplicatePath.issues.any { it.contains("duplicate attachment archivePath") })
    }

    @Test
    fun rejectsStoreMappingThatDoesNotCoverEverySourceUrl() = runTest {
        val sourceUrl = "file:///app/file.png"
        val messageJson = """[{"id":"$userId","role":"user","parts":[{"type":"image","url":"$sourceUrl"}]}]"""
        var rolledBack = false
        val result = OriginalConversationCapsuleImporter.importCapsule(
            manifest(messageJson, attachment(sourceUrl, "attachments/photo.png")),
            mapOf("attachments/photo.png" to byteArrayOf(1)),
            ConversationCapsuleFileStore {
                object : ConversationCapsuleStagedFiles {
                    override val replacementUris = emptyMap<String, String>()
                    override suspend fun commit() = Unit
                    override suspend fun rollback() { rolledBack = true }
                }
            },
        )
        assertIs<OriginalConversationCapsuleImportResult.Invalid>(result)
        assertEquals(true, result.issues.any { it.contains("incomplete URI mapping") })
        assertEquals(true, rolledBack)
    }

    @Test
    fun rejectsStoreMappingThatAliasesDifferentAttachmentsAndRollsBack() = runTest {
        val firstUrl = "file:///app/first.png"
        val secondUrl = "file:///app/second.png"
        val messageJson = """[{"id":"$userId","role":"user","parts":[{"type":"image","url":"$firstUrl"},{"type":"image","url":"$secondUrl"}]}]"""
        var rolledBack = false
        val result = OriginalConversationCapsuleImporter.importCapsule(
            manifest(
                messageJson,
                attachments = "${attachment(firstUrl, "attachments/first.png")},${attachment(secondUrl, "attachments/second.png")}",
            ),
            mapOf("attachments/first.png" to byteArrayOf(1), "attachments/second.png" to byteArrayOf(2)),
            ConversationCapsuleFileStore {
                object : ConversationCapsuleStagedFiles {
                    override val replacementUris = mapOf(
                        firstUrl to "rikka-file://conversation/shared.png",
                        secondUrl to "rikka-file://conversation/shared.png",
                    )
                    override suspend fun commit() = Unit
                    override suspend fun rollback() { rolledBack = true }
                }
            },
        )

        assertIs<OriginalConversationCapsuleImportResult.Invalid>(result)
        assertTrue(result.issues.any { it.contains("reused a destination URI") })
        assertEquals(true, rolledBack)
    }

    private fun staged(mapping: Map<String, String>) = object : ConversationCapsuleStagedFiles {
        override val replacementUris = mapping
        override suspend fun commit() = Unit
        override suspend fun rollback() = Unit
    }

    private fun manifest(
        messages: String = """[{"id":"$userId","role":"user","parts":[{"type":"text","text":"hello"}]}]""",
        attachments: String = "",
    ): String = """{
      "format":"rikkahub-conversation-capsule",
      "version":1,
      "conversation":{
        "id":"$conversationId","assistantId":"$assistantId","title":"capsule",
        "legacyNodesJson":"[]","createAtEpochMillis":100,"updateAtEpochMillis":200,
        "chatSuggestionsJson":"[]","isPinned":false,"customSystemPrompt":"",
        "modeInjectionIdsJson":"[]","lorebookIdsJson":"[]","workspaceCwd":"",
        "folderId":"","configJson":"","preview":""
      },
      "nodes":[{"id":"$nodeId","conversationId":"$conversationId","nodeIndex":0,"messagesJson":${jsonString(messages)},"selectIndex":0}],
      "attachments":[$attachments]
    }"""

    private fun attachment(sourceUrl: String, archivePath: String) =
        """{"sourceUrl":"$sourceUrl","archivePath":"$archivePath","fileName":"photo.png","mediaType":"image/png"}"""

    private fun jsonString(value: String): String = buildString {
        append('"')
        value.forEach { char ->
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(char)
            }
        }
        append('"')
    }

    private companion object {
        const val conversationId = "11111111-1111-4111-8111-111111111111"
        const val assistantId = "22222222-2222-4222-8222-222222222222"
        const val nodeId = "33333333-3333-4333-8333-333333333333"
        const val userId = "44444444-4444-4444-8444-444444444444"
    }
}
