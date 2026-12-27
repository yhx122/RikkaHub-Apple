package me.rerere.rikkahub.shared.core.chat

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** Lossless Android Room row data kept beside the smaller Apple conversation projection. */
@Serializable
data class AndroidConversationRawPayload(
    val row: AndroidConversationRowPayload,
    val nodes: List<AndroidMessageNodePayload>,
    val unknownManifestFields: JsonObject = JsonObject(emptyMap()),
)

/** Android 3.4.1 ConversationEntity columns; unknown future columns remain in [unknownFields]. */
@Serializable
data class AndroidConversationRowPayload(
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
    val unknownFields: JsonObject = JsonObject(emptyMap()),
)

/** Android 3.4.1 message_node row plus raw message objects and future columns. */
@Serializable
data class AndroidMessageNodePayload(
    val id: String,
    val conversationId: String,
    val nodeIndex: Int,
    val messages: List<JsonObject>,
    val selectIndex: Int,
    val unknownFields: JsonObject = JsonObject(emptyMap()),
)
