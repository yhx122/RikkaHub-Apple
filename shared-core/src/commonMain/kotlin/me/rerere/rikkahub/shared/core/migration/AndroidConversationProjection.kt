package me.rerere.rikkahub.shared.core.migration

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import me.rerere.rikkahub.shared.core.chat.AndroidConversationRawPayload
import me.rerere.rikkahub.shared.core.chat.AndroidConversationRowPayload
import me.rerere.rikkahub.shared.core.chat.AndroidMessageNodePayload
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.ChatUsage
import me.rerere.rikkahub.shared.core.chat.ConversationFolder
import me.rerere.rikkahub.shared.core.chat.ConversationLibrary
import me.rerere.rikkahub.shared.core.chat.ConversationConfig
import me.rerere.rikkahub.shared.core.chat.MessageNode
import me.rerere.rikkahub.shared.core.chat.ToolApproval

/** Creates a displayable Apple projection while retaining the complete Android rows and raw JSON. */
fun ImportedOriginalConversationCapsule.toChatConversation(): ChatConversation {
    val source = conversation
    val rawPayload = AndroidConversationRawPayload(
        row = AndroidConversationRowPayload(
            id = source.id,
            assistantId = source.assistantId,
            title = source.title,
            legacyNodesJson = source.legacyNodesJson,
            createAtEpochMillis = source.createAtEpochMillis,
            updateAtEpochMillis = source.updateAtEpochMillis,
            chatSuggestionsJson = source.chatSuggestionsJson,
            isPinned = source.isPinned,
            customSystemPrompt = source.customSystemPrompt,
            modeInjectionIdsJson = source.modeInjectionIdsJson,
            lorebookIdsJson = source.lorebookIdsJson,
            workspaceCwd = source.workspaceCwd,
            folderId = source.folderId,
            configJson = source.configJson,
            preview = source.preview,
            unknownFields = source.unknownFields,
        ),
        nodes = source.nodes.map { node ->
            AndroidMessageNodePayload(
                id = node.id,
                conversationId = source.id,
                nodeIndex = node.nodeIndex,
                messages = node.messages,
                selectIndex = node.selectIndex,
                unknownFields = node.unknownFields,
            )
        },
        unknownManifestFields = unknownManifestFields,
    )
    val config = runCatching { Json.decodeFromString<ConversationConfig>(source.configJson) }.getOrNull()
    return ChatConversation(
        id = source.id,
        assistantId = source.assistantId,
        title = source.title,
        nodes = source.nodes.map { node ->
            MessageNode(
                id = node.id,
                alternatives = node.messages.map { it.toChatMessage(source.createAtEpochMillis) },
                selectedIndex = node.selectIndex,
                isFavorite = (node.unknownFields["isFavorite"] as? JsonPrimitive)?.booleanOrNull == true,
            )
        },
        createdAtEpochMillis = source.createAtEpochMillis,
        updatedAtEpochMillis = source.updateAtEpochMillis,
        pinned = source.isPinned,
        config = config,
        systemPrompt = source.customSystemPrompt,
        folderId = source.folderId.takeIf(String::isNotBlank)?.let { folderId ->
            androidConversationFolderRows(source.unknownFields).firstOrNull {
                it.id.equals(folderId, ignoreCase = true) && it.assistantId.equals(source.assistantId, ignoreCase = true)
            }?.id
        },
        androidRawPayload = rawPayload,
    )
}

/** Reads preserved Android 3.4.1 folder metadata without changing its raw JSON payload. */
fun androidConversationFoldersFrom(conversations: List<ChatConversation>): List<ConversationFolder> =
    conversations.flatMap { conversation ->
        androidConversationFolderRows(conversation.androidRawPayload?.row?.unknownFields ?: JsonObject(emptyMap()))
    }.distinctBy { it.id.lowercase() }

/** Adds the backed-up Room folder catalog to a library before native folder links are applied. */
fun ConversationLibrary.withAndroidConversationFolders(): ConversationLibrary {
    val recovered = androidConversationFoldersFrom(conversations)
    if (recovered.isEmpty()) return this
    // Android IDs are UUIDs, so casing is not identity. Reuse an existing native folder with the
    // same UUID instead of creating a case-only duplicate that can break later folder operations.
    val mergedFolders = folders.toMutableList()
    val folderByCanonicalId = folders.associateBy { it.id.lowercase() }.toMutableMap()
    recovered.forEach { folder ->
        val canonicalId = folder.id.lowercase()
        val existing = folderByCanonicalId[canonicalId]
        if (existing == null) {
            mergedFolders += folder
            folderByCanonicalId[canonicalId] = folder
        }
    }
    val normalizedConversations = conversations.map { conversation ->
        val sourceId = conversation.folderId ?: return@map conversation
        val folder = folderByCanonicalId[sourceId.lowercase()]
            ?.takeIf { it.assistantId == conversation.assistantId }
            ?: return@map conversation
        if (sourceId == folder.id) conversation else conversation.copy(folderId = folder.id)
    }
    return copy(conversations = normalizedConversations, folders = mergedFolders)
}

private fun androidConversationFolderRows(fields: JsonObject): List<ConversationFolder> {
    val catalog = (fields["androidConversationFolders"] as? JsonArray).orEmpty()
    val linkedFolder = fields["androidConversationFolder"]
    return (catalog + listOfNotNull(linkedFolder)).mapNotNull { value ->
        val folder = value as? JsonObject ?: return@mapNotNull null
        val id = (folder["id"] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val assistantId = (folder["assistantId"] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
            ?: return@mapNotNull null
        val name = (folder["name"] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val sortIndex = (folder["sortIndex"] as? JsonPrimitive)?.intOrNull ?: 0
        val createdAt = (folder["createAt"] as? JsonPrimitive)?.longOrNull ?: 0L
        ConversationFolder(id, assistantId, name, sortIndex, createdAt)
    }
}

/** Re-exports the retained Android data rather than reconstructing it from the UI projection. */
fun OriginalConversationCapsuleExporter.exportAndroidProjection(
    conversation: ChatConversation,
    attachments: List<OriginalConversationCapsuleAttachmentInput>,
): OriginalConversationCapsuleExportResult {
    val raw = conversation.androidRawPayload
        ?: return OriginalConversationCapsuleExportResult.Invalid(listOf("conversation has no Android raw payload"))
    val row = raw.row
    return export(
        conversation = OriginalConversationEntityRow(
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
            folderId = if (conversation.folderAssignmentModified) conversation.folderId.orEmpty() else row.folderId,
            configJson = row.configJson,
            preview = row.preview,
            unknownFields = row.unknownFields,
        ),
        nodes = raw.nodes.map { node ->
            OriginalMessageNodeRow(
                id = node.id,
                conversationId = node.conversationId,
                nodeIndex = node.nodeIndex,
                messagesJson = Json.encodeToString(JsonArray(node.messages)),
                selectIndex = node.selectIndex,
                unknownFields = node.withProjectedFavorite(
                    conversation.nodes.firstOrNull { projected -> projected.id == node.id }?.isFavorite,
                ).unknownFields,
            )
        },
        attachments = attachments,
        unknownManifestFields = raw.unknownManifestFields,
    )
}

/** Keeps a capsule's optional node-level favorite field in sync when it originally existed. */
internal fun AndroidMessageNodePayload.withProjectedFavorite(isFavorite: Boolean?): AndroidMessageNodePayload {
    if (isFavorite == null) return this
    return copy(unknownFields = JsonObject(unknownFields + ("isFavorite" to JsonPrimitive(isFavorite))))
}

private fun JsonObject.toChatMessage(defaultCreatedAt: Long): ChatMessage {
    val role = when (this["role"].stringValue()) {
        "system" -> ChatRole.SYSTEM
        "user" -> ChatRole.USER
        "tool" -> ChatRole.TOOL
        else -> ChatRole.ASSISTANT
    }
    val typedParts = (this["parts"] as? JsonArray).orEmpty().mapNotNull(JsonElement::toChatPart)
    return ChatMessage(
        id = this["id"].stringValue().orEmpty(),
        role = role,
        parts = typedParts,
        createdAtEpochMillis = this["createdAt"].stringValue()?.let(::androidLocalDateTimeEpochMillis) ?: defaultCreatedAt,
        providerId = this["providerId"].stringValue(),
        modelId = this["modelId"].stringValue(),
        modelNameSnapshot = (this["modelSnapshot"] as? JsonObject)?.get("displayName").stringValue(),
        toolCallId = this["toolCallId"].stringValue(),
        usage = (this["usage"] as? JsonObject)?.toChatUsage(),
        generationTimeMillis = this["generationTimeMs"].longValue(),
        isContextCheckpoint = this["isContextCheckpoint"].booleanValue() == true,
    )
}

/** Android 3.4.1 serializes message timestamps as local ISO date-times without a zone. */
private fun androidLocalDateTimeEpochMillis(value: String): Long? = runCatching {
    LocalDateTime.parse(value).toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds()
}.getOrNull()

private fun JsonObject.toChatUsage(): ChatUsage {
    val promptTokens = this["promptTokens"].intValue() ?: 0
    val completionTokens = this["completionTokens"].intValue() ?: 0
    return ChatUsage(
        promptTokens = promptTokens,
        completionTokens = completionTokens,
        cachedTokens = this["cachedTokens"].intValue() ?: 0,
        totalTokens = this["totalTokens"].intValue() ?: promptTokens + completionTokens,
    )
}

private fun JsonElement?.toChatPart(): ChatPart? {
    val part = this as? JsonObject ?: return null
    val type = part["type"].stringValue() ?: return null
    val uri = part["url"].stringValue().orEmpty()
    val mime = part["mime"].stringValue()
    return when (type) {
        "text" -> part["text"].stringValue()?.let { ChatPart.Text(it) }
        "reasoning" -> part["reasoning"].stringValue()?.let { ChatPart.Reasoning(it) }
        "image" -> ChatPart.Image(uri, mime)
        "document" -> ChatPart.Document(uri, part["fileName"].stringValue().orEmpty(), mime.orEmpty())
        "audio" -> ChatPart.Audio(uri, mime)
        "video" -> ChatPart.Video(uri, mime)
        "tool" -> {
            val approval = when (part["approval"].stringValue()?.uppercase()) {
                "AUTO" -> ToolApproval.AUTO
                "APPROVED" -> ToolApproval.APPROVED
                "DENIED" -> ToolApproval.DENIED
                else -> ToolApproval.PENDING
            }
            ChatPart.Tool(
                callId = part["toolCallId"].stringValue().orEmpty(),
                name = part["toolName"].stringValue().orEmpty(),
                inputJson = part["input"]?.toString().orEmpty(),
                output = part["output"]?.toString(),
                approval = approval,
            )
        }
        else -> null // Unsupported Android variants remain intact in androidRawPayload.
    }
}

private fun JsonElement?.stringValue(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonElement?.intValue(): Int? = (this as? JsonPrimitive)?.intOrNull
private fun JsonElement?.longValue(): Long? = (this as? JsonPrimitive)?.longOrNull
private fun JsonElement?.booleanValue(): Boolean? = (this as? JsonPrimitive)?.booleanOrNull
