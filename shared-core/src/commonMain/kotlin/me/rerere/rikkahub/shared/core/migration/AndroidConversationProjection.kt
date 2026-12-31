package me.rerere.rikkahub.shared.core.migration

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.shared.core.chat.AndroidConversationRawPayload
import me.rerere.rikkahub.shared.core.chat.AndroidConversationRowPayload
import me.rerere.rikkahub.shared.core.chat.AndroidMessageNodePayload
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.ChatUsage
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
        androidRawPayload = rawPayload,
    )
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
            folderId = row.folderId,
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
    if (isFavorite == null || "isFavorite" !in unknownFields) return this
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
        createdAtEpochMillis = defaultCreatedAt,
        providerId = this["providerId"].stringValue(),
        modelId = this["modelId"].stringValue(),
        modelNameSnapshot = (this["modelSnapshot"] as? JsonObject)?.get("displayName").stringValue(),
        toolCallId = this["toolCallId"].stringValue(),
        usage = (this["usage"] as? JsonObject)?.toChatUsage(),
        generationTimeMillis = this["generationTimeMs"].longValue(),
        isContextCheckpoint = this["isContextCheckpoint"].booleanValue() == true,
    )
}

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
