package me.rerere.rikkahub.shared.core.migration

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.rikkahub.shared.core.chat.ChatConversation

/** Builds a complete ZIP from retained Android rows and attachment bytes supplied by the caller. */
object AndroidConversationCapsuleExportBridge {
    const val DEFAULT_MAX_ATTACHMENT_BYTES = OriginalConversationCapsuleZipExporter.DEFAULT_MAX_ATTACHMENT_BYTES
    const val DEFAULT_MAX_TOTAL_ATTACHMENT_BYTES = OriginalConversationCapsuleZipExporter.DEFAULT_MAX_TOTAL_ATTACHMENT_BYTES
    const val DEFAULT_MAX_ATTACHMENT_COUNT = OriginalConversationCapsuleZipExporter.DEFAULT_MAX_ATTACHMENT_COUNT

    /**
     * [readAttachment] must perform a bounded read from the caller's store. This bridge checks the
     * returned byte count again and rejects the entire export if any referenced URL is unavailable.
     */
    suspend fun export(
        conversation: ChatConversation,
        readAttachment: suspend (sourceUrl: String) -> ByteArray?,
        maxAttachmentBytes: Long = DEFAULT_MAX_ATTACHMENT_BYTES,
        maxTotalAttachmentBytes: Long = DEFAULT_MAX_TOTAL_ATTACHMENT_BYTES,
        maxAttachmentCount: Int = DEFAULT_MAX_ATTACHMENT_COUNT,
    ): OriginalConversationCapsuleZipExportResult {
        val raw = conversation.androidRawPayload
            ?: return invalid("conversation has no Android raw payload")
        if (maxAttachmentBytes <= 0 || maxTotalAttachmentBytes < 0 || maxAttachmentCount < 0) {
            return invalid("capsule export limits are invalid")
        }

        val metadataByUrl = linkedMapOf<String, AttachmentMetadata>()
        raw.nodes.forEach { node ->
            node.messages.forEach { message -> message.collectAttachments(metadataByUrl) }
        }
        if (metadataByUrl.size > maxAttachmentCount) return invalid("capsule has too many attachments")

        var totalBytes = 0L
        val attachments = ArrayList<OriginalConversationCapsuleAttachmentInput>(metadataByUrl.size)
        for ((url, metadata) in metadataByUrl) {
            val bytes = try {
                readAttachment(url)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return invalid("a referenced attachment could not be read")
            } ?: return invalid("a referenced attachment is unavailable")
            if (bytes.size.toLong() > maxAttachmentBytes) return invalid("attachment exceeds the supported size")
            if (bytes.size.toLong() > maxTotalAttachmentBytes - totalBytes) {
                return invalid("capsule attachments exceed the supported total size")
            }
            totalBytes += bytes.size.toLong()
            attachments += OriginalConversationCapsuleAttachmentInput(
                sourceUrl = url,
                fileName = metadata.fileName ?: url.substringAfterLast('/').substringBefore('?').ifBlank { "attachment" },
                mediaType = metadata.mediaType,
                bytes = bytes,
            )
        }

        val row = raw.row
        val conversationRow = OriginalConversationEntityRow(
            id = row.id,
            assistantId = row.assistantId,
            title = row.title,
            legacyNodesJson = row.legacyNodesJson,
            createAtEpochMillis = row.createAtEpochMillis,
            updateAtEpochMillis = row.updateAtEpochMillis,
            chatSuggestionsJson = row.chatSuggestionsJson,
            isPinned = row.isPinned,
            customSystemPrompt = row.customSystemPrompt,
            modeInjectionIdsJson = row.modeInjectionIdsJson,
            lorebookIdsJson = row.lorebookIdsJson,
            workspaceCwd = row.workspaceCwd,
            folderId = row.folderId,
            configJson = row.configJson,
            preview = row.preview,
            unknownFields = row.unknownFields,
        )
        val nodes = raw.nodes.map { node ->
            val favorite = conversation.nodes.firstOrNull { projected -> projected.id == node.id }?.isFavorite
            OriginalMessageNodeRow(
                id = node.id,
                conversationId = node.conversationId,
                nodeIndex = node.nodeIndex,
                messagesJson = Json.encodeToString(JsonArray(node.messages)),
                selectIndex = node.selectIndex,
                unknownFields = node.withProjectedFavorite(favorite).unknownFields,
            )
        }
        return OriginalConversationCapsuleZipExporter.export(
            conversation = conversationRow,
            nodes = nodes,
            attachments = attachments,
            unknownManifestFields = raw.unknownManifestFields,
            maxAttachmentBytes = maxAttachmentBytes,
            maxTotalAttachmentBytes = maxTotalAttachmentBytes,
            maxAttachmentCount = maxAttachmentCount,
        )
    }

    private fun JsonElement.collectAttachments(into: LinkedHashMap<String, AttachmentMetadata>) {
        when (this) {
            is JsonObject -> {
                val url = (this["url"] as? JsonPrimitive)
                    ?.takeIf { it.isString }
                    ?.content
                    ?.takeIf { it.startsWith("file://") && it != "file://" }
                if (url != null) {
                    val metadata = AttachmentMetadata(
                        fileName = string("fileName", "filename"),
                        mediaType = string("mime", "mimeType", "mediaType"),
                    )
                    val existing = into[url]
                    into[url] = if (existing == null) metadata else AttachmentMetadata(
                        fileName = existing.fileName ?: metadata.fileName,
                        mediaType = existing.mediaType ?: metadata.mediaType,
                    )
                }
                values.forEach { it.collectAttachments(into) }
            }
            is JsonArray -> forEach { it.collectAttachments(into) }
            else -> Unit
        }
    }

    private fun JsonObject.string(vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
    }

    private data class AttachmentMetadata(val fileName: String?, val mediaType: String?)

    private fun invalid(issue: String) = OriginalConversationCapsuleZipExportResult.Invalid(listOf(issue))
}
