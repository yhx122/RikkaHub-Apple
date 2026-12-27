package me.rerere.rikkahub.shared.core.assistant

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Ordered assistant list and active selection, matching Android's settings semantics. */
data class AssistantProfileCatalog internal constructor(
    val orderedAssistantIds: List<String>,
    val activeAssistantId: String?,
    val entries: Map<String, AssistantConfigSnapshot>,
    val rawEnvelope: JsonObject = JsonObject(emptyMap()),
) {
    val currentAssistantId: String?
        get() = activeAssistantId?.takeIf { it in entries } ?: orderedAssistantIds.firstOrNull()

    companion object {
        fun empty() = AssistantProfileCatalog(emptyList(), null, emptyMap())
    }
}

/** Platform preference boundary for assistant profiles; storage is supplied by the host app. */
interface AssistantProfileStore {
    fun read(): String?
    fun write(serializedCatalog: String): Boolean
}

/** Lossless assistant CRUD and active selection over JSON-backed snapshots. */
class AssistantProfileRepository(
    private val store: AssistantProfileStore,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    fun load(): AssistantProfileCatalog {
        val source = store.read() ?: return AssistantProfileCatalog.empty()
        val root = json.parseToJsonElement(source).jsonObject
        val ids = (root[IDS_KEY] as? JsonArray)?.map { it.jsonPrimitive.content }
            ?: error("Assistant catalog is missing its ordered IDs.")
        require(ids.all(String::isNotBlank) && ids.distinct().size == ids.size) { "Assistant IDs must be non-empty and unique." }
        val encodedEntries = root[ENTRIES_KEY]?.jsonObject ?: error("Assistant catalog is missing its entries.")
        require(encodedEntries.keys == ids.toSet()) { "Assistant catalog IDs and entries do not match." }
        val entries = ids.associateWith { id ->
            val snapshot = AssistantConfigSnapshot.decode(json.encodeToString(JsonObject.serializer(), encodedEntries.getValue(id)))
            require(snapshot.assistant["id"]?.jsonPrimitive?.contentOrNull == id) {
                "Assistant entry ID does not match its catalog key."
            }
            snapshot
        }
        val storedActive = (root[ACTIVE_KEY] as? JsonPrimitive)?.contentOrNull
        val active = storedActive?.takeIf { it in entries } ?: ids.firstOrNull()
        return AssistantProfileCatalog(ids, active, entries, root)
    }

    fun create(snapshot: AssistantConfigSnapshot): Boolean {
        val id = snapshot.assistant["id"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: return false
        val current = load()
        if (id in current.entries) return false
        val ids = current.orderedAssistantIds + id
        return save(current.copy(
            orderedAssistantIds = ids,
            activeAssistantId = current.currentAssistantId ?: id,
            entries = current.entries + (id to snapshot),
        ))
    }

    fun update(id: String, patch: AssistantPatch): Boolean {
        val current = load()
        val existing = current.entries[id] ?: return false
        return save(current.copy(entries = current.entries + (id to existing.withAssistantPatch(patch))))
    }

    /** Android refuses to delete the last assistant. */
    fun delete(id: String): Boolean {
        val current = load()
        if (id !in current.entries || current.orderedAssistantIds.size <= 1) return false
        val ids = current.orderedAssistantIds.filterNot { it == id }
        return save(current.copy(
            orderedAssistantIds = ids,
            activeAssistantId = if (current.currentAssistantId == id) ids.firstOrNull() else current.currentAssistantId,
            entries = current.entries - id,
        ))
    }

    fun select(id: String): Boolean {
        val current = load()
        if (id !in current.entries) return false
        return save(current.copy(activeAssistantId = id))
    }

    private fun save(catalog: AssistantProfileCatalog): Boolean {
        if (catalog.orderedAssistantIds.isEmpty() ||
            catalog.orderedAssistantIds.any(String::isBlank) ||
            catalog.orderedAssistantIds.distinct().size != catalog.orderedAssistantIds.size ||
            catalog.entries.keys != catalog.orderedAssistantIds.toSet() ||
            catalog.entries.any { (id, snapshot) -> snapshot.assistant["id"]?.jsonPrimitive?.contentOrNull != id } ||
            catalog.activeAssistantId == null || catalog.activeAssistantId !in catalog.entries
        ) return false

        val knownFields = buildJsonObject {
            put(IDS_KEY, buildJsonArray { catalog.orderedAssistantIds.forEach { add(JsonPrimitive(it)) } })
            put(ACTIVE_KEY, catalog.activeAssistantId!!)
            put(ENTRIES_KEY, buildJsonObject {
                catalog.orderedAssistantIds.forEach { id -> put(id, catalog.entries.getValue(id).raw) }
            })
        }
        val serialized = json.encodeToString(JsonObject.serializer(), JsonObject(catalog.rawEnvelope + knownFields))
        return store.write(serialized)
    }

    private companion object {
        const val IDS_KEY = "assistantIds"
        const val ACTIVE_KEY = "activeAssistantId"
        const val ENTRIES_KEY = "entries"
    }
}
