package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class OriginalConversationCapsuleZipImporterTest {
    @Test
    fun importerInflationBudgetCoversExporterAttachmentAndManifestBudgets() {
        assertTrue(
            OriginalConversationCapsuleZipExporter.DEFAULT_MAX_TOTAL_ATTACHMENT_BYTES +
                OriginalConversationCapsuleZipExporter.DEFAULT_MAX_MANIFEST_BYTES <=
                OriginalConversationCapsuleZipImporter.DEFAULT_MAX_TOTAL_UNCOMPRESSED_BYTES,
        )
    }

    @Test
    fun readsRealZipCapsuleAndStagesOnlyManifestReferencedPayloads() = runTest {
        val sourceUrl = "file:///android/data/image.png"
        val exported = assertIs<OriginalConversationCapsuleExportResult.Valid>(
            OriginalConversationCapsuleExporter.export(
                conversation(),
                listOf(OriginalMessageNodeRow(nodeId, conversationId, 0, """[{"id":"$messageId","role":"user","parts":[{"type":"image","url":"$sourceUrl"}]}]""", 0)),
                listOf(OriginalConversationCapsuleAttachmentInput(sourceUrl, "image.png", "image/png", byteArrayOf(3, 1, 4, 1))),
            ),
        ).capsule
        var staged: List<ConversationCapsuleAttachment>? = null
        val result = OriginalConversationCapsuleZipImporter.importZip(
            zipOf(mapOf(OriginalConversationCapsuleZipImporter.MANIFEST_ENTRY to exported.manifestJson.encodeToByteArray()) + exported.archiveEntries),
            ConversationCapsuleFileStore { attachments ->
                staged = attachments
                stagedFiles(mapOf(sourceUrl to "file:///local/imported-image"))
            },
        )

        val imported = assertIs<OriginalConversationCapsuleImportResult.Valid>(result).capsule
        assertEquals(conversationId, imported.conversation.id)
        assertEquals("file:///local/imported-image", imported.replacementUris[sourceUrl])
        assertEquals(listOf(3.toByte(), 1, 4, 1), staged!!.single().bytes.toList())
    }

    @Test
    fun preservesEscapedFileUrisAndSpecialAttachmentNamesAcrossCapsuleImportExport() = runTest {
        val sourceUrl = "file:///source/space%20hash%23percent%25.txt"
        val replacementUrl = "file:///app/CapsuleAttachments/files/space%20hash%23percent%25.txt"
        val fileName = "résumé #100% final.txt"
        val bytes = byteArrayOf(0, 7, 0xff.toByte())
        val originalNode = OriginalMessageNodeRow(
            nodeId,
            conversationId,
            0,
            """[{"id":"$messageId","role":"user","parts":[{"type":"document","url":"$sourceUrl"}]}]""",
            0,
        )
        val exported = assertIs<OriginalConversationCapsuleExportResult.Valid>(
            OriginalConversationCapsuleExporter.export(
                conversation(),
                listOf(originalNode),
                listOf(OriginalConversationCapsuleAttachmentInput(sourceUrl, fileName, "text/plain", bytes)),
            ),
        ).capsule
        var staged: ConversationCapsuleAttachment? = null
        val imported = assertIs<OriginalConversationCapsuleImportResult.Valid>(
            OriginalConversationCapsuleZipImporter.importZip(
                zipOf(mapOf(OriginalConversationCapsuleZipImporter.MANIFEST_ENTRY to exported.manifestJson.encodeToByteArray()) + exported.archiveEntries),
                ConversationCapsuleFileStore { attachments ->
                    staged = attachments.single()
                    stagedFiles(mapOf(sourceUrl to replacementUrl))
                },
            ),
        ).capsule

        assertEquals(fileName, staged?.fileName)
        assertEquals(bytes.toList(), staged?.bytes?.toList())
        assertEquals(replacementUrl, imported.replacementUris[sourceUrl])
        assertTrue(imported.conversation.nodes.single().messages.single().toString().contains(replacementUrl))

        val reExported = assertIs<OriginalConversationCapsuleExportResult.Valid>(
            OriginalConversationCapsuleExporter.export(
                conversation(),
                listOf(
                    OriginalMessageNodeRow(
                        nodeId,
                        conversationId,
                        0,
                        """[{"id":"$messageId","role":"user","parts":[{"type":"document","url":"$replacementUrl"}]}]""",
                        0,
                    ),
                ),
                listOf(OriginalConversationCapsuleAttachmentInput(replacementUrl, fileName, "text/plain", bytes)),
            ),
        ).capsule
        val reExportedName = Json.parseToJsonElement(reExported.manifestJson)
            .jsonObject.getValue("attachments").jsonArray.single().jsonObject.getValue("fileName").jsonPrimitive.content
        assertEquals(fileName, reExportedName)
    }

    @Test
    fun rejectsTraversalDuplicateMissingManifestAndInflatedByteOverflowWithoutStaging() = runTest {
        val exported = assertIs<OriginalConversationCapsuleExportResult.Valid>(
            OriginalConversationCapsuleExporter.export(conversation(), listOf(validEmptyMessageNode()), emptyList()),
        ).capsule
        val validManifest = exported.manifestJson.encodeToByteArray()
        var storeCalled = false
        val store = ConversationCapsuleFileStore {
            storeCalled = true
            stagedFiles(emptyMap())
        }

        assertInvalid(zipOf(mapOf("manifest.json" to validManifest, "attachments/../outside" to byteArrayOf(1))), store)
        assertInvalid(zipOf(duplicateEntries("manifest.json" to validManifest, "manifest.json" to validManifest)), store)
        assertInvalid(zipOf(mapOf("not-manifest.json" to validManifest)), store)
        assertInvalid(
            zipOfRecords(
                listOf(
                    ZipRecord("manifest.json", validManifest),
                    ZipRecord("attachments/large.bin", ByteArray(2048), method = 8, compressed = byteArrayOf(
                        99, 96, 24, 5, 163.toByte(), 96, 20, 140.toByte(), 130.toByte(), 81, 48, 10, 70, 1, 195.toByte(), 8, 3, 0,
                    )),
                ),
            ),
            store,
            maxTotalUncompressedBytes = validManifest.size.toLong() + 100,
        )
        assertFalse(storeCalled)
    }

    @Test
    fun rejectsArchiveInputAndManifestLimitsWithSanitizedIssues() = runTest {
        val exported = assertIs<OriginalConversationCapsuleExportResult.Valid>(
            OriginalConversationCapsuleExporter.export(conversation(), listOf(validEmptyMessageNode()), emptyList()),
        ).capsule
        val bytes = zipOf(mapOf("manifest.json" to exported.manifestJson.encodeToByteArray()))
        val archiveTooLarge = assertIs<OriginalConversationCapsuleImportResult.Invalid>(
            OriginalConversationCapsuleZipImporter.importZip(bytes, ConversationCapsuleFileStore { error("must not stage") }, maxArchiveBytes = 1),
        )
        assertTrue(archiveTooLarge.issues.single().contains("supported size"))
        val manifestTooLarge = assertIs<OriginalConversationCapsuleImportResult.Invalid>(
            OriginalConversationCapsuleZipImporter.importZip(bytes, ConversationCapsuleFileStore { error("must not stage") }, maxManifestBytes = 1),
        )
        assertTrue(manifestTooLarge.issues.single().contains("manifest"))
        assertFalse(archiveTooLarge.issues.single().contains("manifest.json"))
    }

    private suspend fun assertInvalid(
        zip: ByteArray,
        fileStore: ConversationCapsuleFileStore,
        maxTotalUncompressedBytes: Long = 256L * 1024 * 1024,
    ) {
        assertIs<OriginalConversationCapsuleImportResult.Invalid>(
            OriginalConversationCapsuleZipImporter.importZip(
                zip,
                fileStore,
                maxTotalUncompressedBytes = maxTotalUncompressedBytes,
            ),
        )
    }

    private fun conversation() = OriginalConversationEntityRow(
        id = conversationId,
        assistantId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
        title = "ZIP fixture",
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
    )

    private fun validEmptyMessageNode() = OriginalMessageNodeRow(
        id = nodeId,
        conversationId = conversationId,
        nodeIndex = 0,
        messagesJson = """[{"id":"$messageId","role":"user","parts":[]}]""",
        selectIndex = 0,
    )

    private fun stagedFiles(uris: Map<String, String>) = object : ConversationCapsuleStagedFiles {
        override val replacementUris = uris
        override suspend fun commit() = Unit
        override suspend fun rollback() = Unit
    }

    private fun zipOf(entries: Map<String, ByteArray>): ByteArray =
        zipOfRecords(entries.map { (name, bytes) -> ZipRecord(name, bytes) })

    private fun zipOf(entries: List<Pair<String, ByteArray>>): ByteArray =
        zipOfRecords(entries.map { (name, bytes) -> ZipRecord(name, bytes) })

    private fun zipOfRecords(entries: List<ZipRecord>): ByteArray {
        val out = mutableListOf<Byte>()
        val centralRecords = mutableListOf<List<Byte>>()
        entries.forEach { entry ->
            val encodedName = entry.name.encodeToByteArray()
            val data = entry.data
            val compressed = entry.compressed
            val crc = crc32(data)
            val localOffset = out.size
            out.writeInt(0x04034b50)
            out.writeShort(20)
            out.writeShort(0x0800)
            out.writeShort(entry.method)
            out.writeShort(0)
            out.writeShort(0)
            out.writeInt(crc)
            out.writeInt(compressed.size)
            out.writeInt(data.size)
            out.writeShort(encodedName.size)
            out.writeShort(0)
            out.addAll(encodedName.toList())
            out.addAll(compressed.toList())

            val central = mutableListOf<Byte>()
            central.writeInt(0x02014b50)
            central.writeShort(20)
            central.writeShort(20)
            central.writeShort(0x0800)
            central.writeShort(entry.method)
            central.writeShort(0)
            central.writeShort(0)
            central.writeInt(crc)
            central.writeInt(compressed.size)
            central.writeInt(data.size)
            central.writeShort(encodedName.size)
            central.writeShort(0)
            central.writeShort(0)
            central.writeShort(0)
            central.writeShort(0)
            central.writeInt(0)
            central.writeInt(localOffset)
            central.addAll(encodedName.toList())
            centralRecords += central
        }
        val centralOffset = out.size
        centralRecords.forEach { out.addAll(it) }
        val centralSize = out.size - centralOffset
        out.writeInt(0x06054b50)
        out.writeShort(0)
        out.writeShort(0)
        out.writeShort(entries.size)
        out.writeShort(entries.size)
        out.writeInt(centralSize)
        out.writeInt(centralOffset)
        out.writeShort(0)
        return out.toByteArray()
    }

    private fun duplicateEntries(vararg entries: Pair<String, ByteArray>) = entries.toList()

    private fun MutableList<Byte>.writeShort(value: Int) {
        add((value and 0xff).toByte())
        add(((value ushr 8) and 0xff).toByte())
    }

    private fun MutableList<Byte>.writeInt(value: Int) {
        repeat(4) { shift -> add(((value ushr (shift * 8)) and 0xff).toByte()) }
    }

    private fun crc32(bytes: ByteArray): Int {
        var crc = -1
        bytes.forEach { byte ->
            crc = crc xor (byte.toInt() and 0xff)
            repeat(8) { crc = if ((crc and 1) != 0) (crc ushr 1) xor 0xedb88320.toInt() else crc ushr 1 }
        }
        return crc.inv()
    }

    private data class ZipRecord(
        val name: String,
        val data: ByteArray,
        val method: Int = 0,
        val compressed: ByteArray = data,
    )

    companion object {
        private const val conversationId = "11111111-1111-4111-8111-111111111111"
        private const val nodeId = "22222222-2222-4222-8222-222222222222"
        private const val messageId = "33333333-3333-4333-8333-333333333333"
    }
}
