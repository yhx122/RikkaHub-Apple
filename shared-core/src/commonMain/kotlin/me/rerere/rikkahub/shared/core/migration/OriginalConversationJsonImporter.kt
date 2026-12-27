package me.rerere.rikkahub.shared.core.migration

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Snapshot of the persisted columns in the upstream Room ConversationEntity. */
data class OriginalConversationEntityRow(
    val id: String,
    val assistantId: String,
    val title: String,
    /** Legacy serialized field; current conversations store their nodes in message_node rows. */
    val legacyNodesJson: String,
    val createAtEpochMillis: Long,
    val updateAtEpochMillis: Long,
    val chatSuggestionsJson: String,
    val isPinned: Boolean,
    val customSystemPrompt: String,
    val modeInjectionIdsJson: String,
    val lorebookIdsJson: String,
    val workspaceCwd: String,
    /** Empty string is the Room representation of no folder. */
    val folderId: String,
    /** Kept opaque so newer or unsupported ConversationConfig fields are not lost. */
    val configJson: String,
    val preview: String,
    /** Unrecognized serialized columns retained for forward-compatible capsule round trips. */
    val unknownFields: JsonObject = JsonObject(emptyMap()),
)

/** Read-only import view. Raw JSON and all metadata remain available for a later lossless writer. */
data class ImportedOriginalConversation(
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
    val nodes: List<ImportedOriginalMessageNode>,
    val unknownFields: JsonObject = JsonObject(emptyMap()),
)

sealed interface OriginalConversationImportResult {
    data class Valid(val conversation: ImportedOriginalConversation) : OriginalConversationImportResult
    data class Invalid(val issues: List<String>) : OriginalConversationImportResult
}

/**
 * Validates one original Room conversation and its related message_node rows without writing
 * storage or decoding fields into the narrower temporary chat schema.
 */
object OriginalConversationJsonImporter {
    private val json = Json
    private val uuidPattern = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

    fun validate(
        row: OriginalConversationEntityRow,
        nodeRows: List<OriginalMessageNodeRow>,
    ): OriginalConversationImportResult {
        val issues = mutableListOf<String>()
        if (!row.id.isUuid()) issues += "conversation id is not a UUID string"
        if (!row.assistantId.isUuid()) issues += "assistant_id is not a UUID string"
        if (row.folderId.isNotEmpty() && !row.folderId.isUuid()) issues += "folder_id is neither empty nor a UUID string"
        validateUuidArray("mode_injection_ids", row.modeInjectionIdsJson, issues)
        validateUuidArray("lorebook_ids", row.lorebookIdsJson, issues)
        validateStringArray("suggestions", row.chatSuggestionsJson, issues)
        if (row.configJson.isNotEmpty()) {
            try {
                if (json.parseToJsonElement(row.configJson) !is JsonObject) {
                    issues += "config must be a JSON object"
                }
            } catch (_: Exception) {
                issues += "config is not valid JSON"
            }
        }

        val nodeResult = OriginalMessageNodeJsonImporter.validate(row.id, nodeRows)
        if (nodeResult is OriginalMessageNodeImportResult.Invalid) issues += nodeResult.issues
        if (issues.isNotEmpty()) return OriginalConversationImportResult.Invalid(issues)

        val nodes = (nodeResult as OriginalMessageNodeImportResult.Valid).nodes
        return OriginalConversationImportResult.Valid(
            ImportedOriginalConversation(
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
                nodes = nodes,
                unknownFields = row.unknownFields,
            ),
        )
    }

    private fun validateUuidArray(field: String, raw: String, issues: MutableList<String>) {
        val values = parseStringArray(field, raw, issues) ?: return
        if (values.any { !it.isUuid() }) issues += "$field contains a non-UUID value"
        if (values.map(String::lowercase).toSet().size != values.size) issues += "$field contains duplicate IDs"
    }

    private fun validateStringArray(field: String, raw: String, issues: MutableList<String>) {
        parseStringArray(field, raw, issues)
    }

    private fun parseStringArray(field: String, raw: String, issues: MutableList<String>): List<String>? {
        val array = try {
            json.parseToJsonElement(raw) as? JsonArray
        } catch (_: Exception) {
            null
        }
        if (array == null) {
            issues += "$field is not a valid JSON array"
            return null
        }
        val values = array.mapNotNull { (it as? JsonPrimitive)?.takeIf { value -> value.isString }?.content }
        if (values.size != array.size) {
            issues += "$field contains a non-string value"
            return null
        }
        return values
    }

    private fun String.isUuid(): Boolean = uuidPattern.matches(this)
}
