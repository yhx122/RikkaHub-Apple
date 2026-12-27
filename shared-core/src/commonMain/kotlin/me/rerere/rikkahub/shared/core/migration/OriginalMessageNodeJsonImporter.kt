package me.rerere.rikkahub.shared.core.migration

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Values copied from the upstream Room `message_node` row without changing their identity. */
data class OriginalMessageNodeRow(
    val id: String,
    val conversationId: String,
    val nodeIndex: Int,
    val messagesJson: String,
    val selectIndex: Int,
    val unknownFields: JsonObject = JsonObject(emptyMap()),
)

/** Parsed node content remains raw so fields and part variants unknown to this build survive. */
data class ImportedOriginalMessageNode(
    val id: String,
    val nodeIndex: Int,
    val messages: List<JsonObject>,
    val selectIndex: Int,
    val unknownPartTypes: Set<String>,
    val unknownFields: JsonObject = JsonObject(emptyMap()),
) {
    val selectedMessage: JsonObject? get() = messages.getOrNull(selectIndex)
}

sealed interface OriginalMessageNodeImportResult {
    data class Valid(val nodes: List<ImportedOriginalMessageNode>) : OriginalMessageNodeImportResult
    data class Invalid(val issues: List<String>) : OriginalMessageNodeImportResult
}

/**
 * Read-only validator for upstream `MessageNodeEntity` rows. Upstream stores each node's
 * messages as a JSON array of serialized `UIMessage` objects and orders rows by `node_index`.
 * This intentionally does not decode into the temporary chat schema or write any storage.
 */
object OriginalMessageNodeJsonImporter {
    private val json = Json { ignoreUnknownKeys = false }
    private val uuidPattern = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    private val knownPartTypes = setOf(
        "text", "image", "video", "audio", "document", "reasoning", "search",
        "tool_call", "tool_result", "server_tool", "tool", "notice",
    )
    private val knownRoles = setOf("system", "user", "assistant", "tool")

    fun validate(
        conversationId: String,
        rows: List<OriginalMessageNodeRow>,
    ): OriginalMessageNodeImportResult {
        val issues = mutableListOf<String>()
        if (!conversationId.isUuid()) issues += "conversationId is not a UUID string"

        rows.groupBy { it.id.lowercase() }.filterValues { it.size > 1 }.keys.forEach {
            issues += "duplicate node id"
        }
        rows.groupBy { it.nodeIndex }.filterValues { it.size > 1 }.keys.forEach {
            issues += "duplicate node_index: $it"
        }
        rows.forEach { row ->
            val nodeLabel = "node_index ${row.nodeIndex}"
            if (!row.id.isUuid()) issues += "$nodeLabel: node id is not a UUID string"
            if (!row.conversationId.equals(conversationId, ignoreCase = true)) {
                issues += "$nodeLabel: conversation_id mismatch"
            }
            if (row.nodeIndex < 0) issues += "$nodeLabel: node_index is negative"
        }
        val orderedRows = rows.sortedBy { it.nodeIndex }
        orderedRows.forEachIndexed { expected, row ->
            if (row.nodeIndex != expected) issues += "node_index sequence has a gap at $expected"
        }

        val seenMessageIds = mutableSetOf<String>()
        val imported = orderedRows.mapNotNull { row ->
            val rowLabel = "node_index ${row.nodeIndex}"
            val messages = try {
                json.parseToJsonElement(row.messagesJson) as? JsonArray
                    ?: run {
                        issues += "$rowLabel: messages is not a JSON array"
                        return@mapNotNull null
                    }
            } catch (_: Exception) {
                issues += "$rowLabel: messages is not valid JSON"
                return@mapNotNull null
            }

            if (messages.isEmpty()) issues += "$rowLabel: messages array is empty"
            if (row.selectIndex !in messages.indices) {
                issues += "$rowLabel: select_index is outside messages"
            }

            val objects = messages.mapIndexedNotNull { messageIndex, element ->
                val message = element as? JsonObject
                if (message == null) {
                    issues += "$rowLabel message $messageIndex: value is not an object"
                    return@mapIndexedNotNull null
                }
                val messageId = message["id"].stringOrNull()
                if (messageId == null || !messageId.isUuid()) {
                    issues += "$rowLabel message $messageIndex: id is not a UUID string"
                } else if (!seenMessageIds.add(messageId.lowercase())) {
                    issues += "duplicate message id"
                }
                val role = message["role"].stringOrNull()
                if (role !in knownRoles) issues += "$rowLabel message $messageIndex: unknown or missing role"
                val parts = message["parts"] as? JsonArray
                if (parts == null) {
                    issues += "$rowLabel message $messageIndex: parts is not a JSON array"
                } else {
                    parts.forEachIndexed { partIndex, partElement ->
                        val part = partElement as? JsonObject
                        val type = part?.get("type").stringOrNull()
                        if (type.isNullOrBlank()) {
                            issues += "$rowLabel message $messageIndex part $partIndex: missing or blank type discriminator"
                        }
                    }
                }
                message
            }

            val unknownTypes = objects.asSequence()
                .flatMap { (it["parts"] as? JsonArray).orEmpty().asSequence() }
                .mapNotNull { (it as? JsonObject)?.get("type").stringOrNull() }
                .filterNot(knownPartTypes::contains)
                .toSet()
            ImportedOriginalMessageNode(row.id, row.nodeIndex, objects, row.selectIndex, unknownTypes, row.unknownFields)
        }

        return if (issues.isEmpty()) {
            OriginalMessageNodeImportResult.Valid(imported)
        } else {
            OriginalMessageNodeImportResult.Invalid(issues)
        }
    }

    private fun String.isUuid(): Boolean = uuidPattern.matches(this)

    private fun JsonElement?.stringOrNull(): String? =
        (this as? JsonPrimitive)?.takeIf { it.isString }?.content
}
