package me.rerere.rikkahub.shared.core.migration

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** Attachment bytes paired with the original message URL and display metadata. */
data class OriginalConversationCapsuleAttachmentInput(
    val sourceUrl: String,
    val fileName: String,
    val mediaType: String?,
    val bytes: ByteArray,
)

data class ExportedOriginalConversationCapsule(
    val manifestJson: String,
    /** Payload entries only; the archive writer adds these at the corresponding manifest paths. */
    val archiveEntries: Map<String, ByteArray>,
)

sealed interface OriginalConversationCapsuleExportResult {
    data class Valid(val capsule: ExportedOriginalConversationCapsule) : OriginalConversationCapsuleExportResult
    data class Invalid(val issues: List<String>) : OriginalConversationCapsuleExportResult
}

/** Builds the v1 manifest without decoding or flattening any persisted message JSON. */
object OriginalConversationCapsuleExporter {
    private val json = Json { encodeDefaults = true }

    fun export(
        conversation: OriginalConversationEntityRow,
        nodes: List<OriginalMessageNodeRow>,
        attachments: List<OriginalConversationCapsuleAttachmentInput>,
        unknownManifestFields: JsonObject = JsonObject(emptyMap()),
    ): OriginalConversationCapsuleExportResult {
        val validation = OriginalConversationJsonImporter.validate(conversation, nodes)
        if (validation is OriginalConversationImportResult.Invalid) {
            return OriginalConversationCapsuleExportResult.Invalid(validation.issues)
        }

        val issues = mutableListOf<String>()
        val sourceUrls = mutableSetOf<String>()
        val payloads = linkedMapOf<String, ByteArray>()
        val manifestAttachments = attachments.mapIndexed { index, attachment ->
            if (!attachment.sourceUrl.startsWith("file://") || attachment.sourceUrl == "file://") {
                issues += "attachment sourceUrl is not a valid local file URL"
            }
            if (attachment.fileName.isBlank() || attachment.fileName.contains('\u0000')) {
                issues += "attachment fileName is empty or invalid"
            }
            if (!sourceUrls.add(attachment.sourceUrl)) issues += "duplicate attachment sourceUrl"
            val path = "attachments/${attachment.archivePathToken(index)}"
            payloads[path] = attachment.bytes
            CapsuleAttachmentManifest(attachment.sourceUrl, path, attachment.fileName, attachment.mediaType)
        }

        val referencedUrls = nodes.flatMap { node ->
            (json.parseToJsonElement(node.messagesJson) as JsonArray).flatMap { message -> message.fileUrls() }
        }.toSet()
        if (referencedUrls != sourceUrls) {
            if ((referencedUrls - sourceUrls).isNotEmpty()) issues += "capsule export is missing referenced local attachments"
            if ((sourceUrls - referencedUrls).isNotEmpty()) issues += "capsule export contains unreferenced attachments"
        }

        if (issues.isNotEmpty()) return OriginalConversationCapsuleExportResult.Invalid(issues.distinct())
        val orderedNodes = nodes.sortedBy { it.nodeIndex }
        val manifest = ConversationCapsuleManifest(
            format = OriginalConversationCapsuleImporter.FORMAT,
            version = OriginalConversationCapsuleImporter.VERSION,
            conversation = ConversationRowManifest(
                id = conversation.id,
                assistantId = conversation.assistantId,
                title = conversation.title,
                legacyNodesJson = conversation.legacyNodesJson,
                createAtEpochMillis = conversation.createAtEpochMillis,
                updateAtEpochMillis = conversation.updateAtEpochMillis,
                chatSuggestionsJson = conversation.chatSuggestionsJson,
                isPinned = conversation.isPinned,
                customSystemPrompt = conversation.customSystemPrompt,
                modeInjectionIdsJson = conversation.modeInjectionIdsJson,
                lorebookIdsJson = conversation.lorebookIdsJson,
                workspaceCwd = conversation.workspaceCwd,
                folderId = conversation.folderId,
                configJson = conversation.configJson,
                preview = conversation.preview,
            ),
            nodes = orderedNodes.map {
                NodeRowManifest(it.id, it.conversationId, it.nodeIndex, it.messagesJson, it.selectIndex)
            },
            attachments = manifestAttachments,
        )
        val encoded = json.encodeToJsonElement(manifest).jsonObject
        val knownManifestKeys = setOf("format", "version", "conversation", "nodes", "attachments")
        val knownConversationKeys = setOf(
            "id", "assistantId", "title", "legacyNodesJson", "createAtEpochMillis", "updateAtEpochMillis",
            "chatSuggestionsJson", "isPinned", "customSystemPrompt", "modeInjectionIdsJson", "lorebookIdsJson",
            "workspaceCwd", "folderId", "configJson", "preview",
        )
        val conversationJson = (encoded["conversation"] as JsonObject) + conversation.unknownFields.filterKeys { it !in knownConversationKeys }
        val knownNodeKeys = setOf("id", "conversationId", "nodeIndex", "messagesJson", "selectIndex")
        val nodeJson = (encoded["nodes"] as JsonArray).mapIndexed { index, element ->
            JsonObject((element as JsonObject) + orderedNodes[index].unknownFields.filterKeys { it !in knownNodeKeys })
        }
        val capsuleJson = encoded + unknownManifestFields.filterKeys { it !in knownManifestKeys } +
            ("conversation" to JsonObject(conversationJson)) + ("nodes" to JsonArray(nodeJson))
        return OriginalConversationCapsuleExportResult.Valid(
            ExportedOriginalConversationCapsule(json.encodeToString(JsonObject(capsuleJson)), payloads),
        )
    }

    private fun OriginalConversationCapsuleAttachmentInput.archivePathToken(index: Int): String =
        "${index.toString().padStart(6, '0')}-${fileName.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifBlank { "attachment" }}"

    private fun JsonElement.fileUrls(): Set<String> = buildSet {
        fun collect(element: JsonElement) {
            when (element) {
                is JsonObject -> element.forEach { (key, value) ->
                    if (key == "url") {
                        (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                            ?.takeIf { it.startsWith("file://") }
                            ?.let { add(it) }
                    }
                    collect(value)
                }
                is JsonArray -> element.forEach(::collect)
                else -> Unit
            }
        }
        collect(this@fileUrls)
    }

    @Serializable
    private data class ConversationCapsuleManifest(
        val format: String,
        val version: Int,
        val conversation: ConversationRowManifest,
        val nodes: List<NodeRowManifest>,
        val attachments: List<CapsuleAttachmentManifest> = emptyList(),
    )

    @Serializable
    private data class ConversationRowManifest(
        val id: String,
        val assistantId: String,
        val title: String,
        val legacyNodesJson: String,
        val createAtEpochMillis: Long,
        val updateAtEpochMillis: Long,
        val chatSuggestionsJson: String,
        val isPinned: Boolean,
        val customSystemPrompt: String,
        val modeInjectionIdsJson: String,
        val lorebookIdsJson: String,
        val workspaceCwd: String,
        val folderId: String,
        val configJson: String,
        val preview: String,
    )

    @Serializable
    private data class NodeRowManifest(
        val id: String,
        val conversationId: String,
        val nodeIndex: Int,
        val messagesJson: String,
        val selectIndex: Int,
    )

    @Serializable
    private data class CapsuleAttachmentManifest(
        val sourceUrl: String,
        val archivePath: String,
        val fileName: String,
        val mediaType: String? = null,
    )
}
