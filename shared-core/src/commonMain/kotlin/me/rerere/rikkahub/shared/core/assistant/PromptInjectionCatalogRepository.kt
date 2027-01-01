package me.rerere.rikkahub.shared.core.assistant

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Platform boundary for the non-secret Assistant mode injection and Lorebook settings JSON. */
interface PromptInjectionCatalogStore {
    suspend fun read(): String?
    /** A false result must leave the previously stored catalog intact. */
    suspend fun write(serializedCatalog: String): Boolean
}

sealed interface PromptInjectionCatalogResult {
    data class Success(val catalog: PromptInjectionCatalog) : PromptInjectionCatalogResult
    data class Failure(val reason: Reason) : PromptInjectionCatalogResult

    enum class Reason {
        INVALID_JSON,
        INVALID_CATALOG,
        DUPLICATE_ID,
        INVALID_REGEX,
        LIMIT_EXCEEDED,
        NOT_FOUND,
        PERSISTENCE_FAILED,
    }
}

/** Lossless CRUD for the Android 3.4.1 `modeInjections` and `lorebooks` settings fields. */
class PromptInjectionCatalogRepository(
    private val store: PromptInjectionCatalogStore,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    },
) {
    private val mutex = Mutex()
    private var initialized = false
    private var catalog = PromptInjectionCatalog()
    private var rawEnvelope = JsonObject(emptyMap())

    suspend fun load(): PromptInjectionCatalogResult = mutex.withLock { loadLocked() }

    /** Returns exactly the definitions linked by this Assistant's snapshot. */
    suspend fun loadSelected(modeInjectionIds: Set<String>, lorebookIds: Set<String>): PromptInjectionCatalogResult =
        mutex.withLock {
            when (val loaded = loadLocked()) {
                is PromptInjectionCatalogResult.Failure -> loaded
                is PromptInjectionCatalogResult.Success -> PromptInjectionCatalogResult.Success(
                    PromptInjectionCatalog(
                        modeInjections = loaded.catalog.modeInjections.filter { it.id in modeInjectionIds },
                        lorebooks = loaded.catalog.lorebooks.filter { it.id in lorebookIds },
                    ),
                )
            }
        }

    suspend fun upsertModeInjection(injection: PromptInjection.Mode): PromptInjectionCatalogResult = mutex.withLock {
        ensureLoaded() ?: return@withLock PromptInjectionCatalogResult.Failure(PromptInjectionCatalogResult.Reason.PERSISTENCE_FAILED)
        val next = catalog.copy(modeInjections = catalog.modeInjections.filterNot { it.id == injection.id } + injection)
        persist(next)
    }

    suspend fun deleteModeInjection(id: String): PromptInjectionCatalogResult = mutex.withLock {
        ensureLoaded() ?: return@withLock PromptInjectionCatalogResult.Failure(PromptInjectionCatalogResult.Reason.PERSISTENCE_FAILED)
        if (catalog.modeInjections.none { it.id == id }) return@withLock PromptInjectionCatalogResult.Failure(PromptInjectionCatalogResult.Reason.NOT_FOUND)
        persist(catalog.copy(modeInjections = catalog.modeInjections.filterNot { it.id == id }))
    }

    suspend fun upsertLorebook(lorebook: PromptLorebook): PromptInjectionCatalogResult = mutex.withLock {
        ensureLoaded() ?: return@withLock PromptInjectionCatalogResult.Failure(PromptInjectionCatalogResult.Reason.PERSISTENCE_FAILED)
        val next = catalog.copy(lorebooks = catalog.lorebooks.filterNot { it.id == lorebook.id } + lorebook)
        persist(next)
    }

    suspend fun deleteLorebook(id: String): PromptInjectionCatalogResult = mutex.withLock {
        ensureLoaded() ?: return@withLock PromptInjectionCatalogResult.Failure(PromptInjectionCatalogResult.Reason.PERSISTENCE_FAILED)
        if (catalog.lorebooks.none { it.id == id }) return@withLock PromptInjectionCatalogResult.Failure(PromptInjectionCatalogResult.Reason.NOT_FOUND)
        persist(catalog.copy(lorebooks = catalog.lorebooks.filterNot { it.id == id }))
    }

    private suspend fun ensureLoaded(): Boolean? = when (loadLocked()) {
        is PromptInjectionCatalogResult.Success -> true
        is PromptInjectionCatalogResult.Failure -> null
    }

    private suspend fun loadLocked(): PromptInjectionCatalogResult {
        if (initialized) return PromptInjectionCatalogResult.Success(catalog)
        val source = try {
            store.read()
        } catch (_: Exception) {
            return PromptInjectionCatalogResult.Failure(PromptInjectionCatalogResult.Reason.PERSISTENCE_FAILED)
        }
        if (source == null) {
            initialized = true
            return PromptInjectionCatalogResult.Success(catalog)
        }
        val root = try {
            json.parseToJsonElement(source).jsonObject
        } catch (_: Exception) {
            return PromptInjectionCatalogResult.Failure(PromptInjectionCatalogResult.Reason.INVALID_JSON)
        }
        val decoded = try {
            json.decodeFromString(PromptInjectionCatalog.serializer(), root.toString())
        } catch (_: Exception) {
            return PromptInjectionCatalogResult.Failure(PromptInjectionCatalogResult.Reason.INVALID_CATALOG)
        }
        val validation = validate(decoded)
        if (validation != null) return PromptInjectionCatalogResult.Failure(validation)
        catalog = decoded
        rawEnvelope = root
        initialized = true
        return PromptInjectionCatalogResult.Success(catalog)
    }

    private suspend fun persist(next: PromptInjectionCatalog): PromptInjectionCatalogResult {
        val validation = validate(next)
        if (validation != null) return PromptInjectionCatalogResult.Failure(validation)
        val encoded = try {
            json.encodeToJsonElement(PromptInjectionCatalog.serializer(), next)
        } catch (_: Exception) {
            return PromptInjectionCatalogResult.Failure(PromptInjectionCatalogResult.Reason.INVALID_CATALOG)
        }
        val merged = preserveUnknownFields(rawEnvelope, encoded) as? JsonObject
            ?: return PromptInjectionCatalogResult.Failure(PromptInjectionCatalogResult.Reason.INVALID_CATALOG)
        val serialized = try {
            json.encodeToString(JsonObject.serializer(), merged)
        } catch (_: Exception) {
            return PromptInjectionCatalogResult.Failure(PromptInjectionCatalogResult.Reason.INVALID_CATALOG)
        }
        val written = try {
            store.write(serialized)
        } catch (_: Exception) {
            false
        }
        if (!written) return PromptInjectionCatalogResult.Failure(PromptInjectionCatalogResult.Reason.PERSISTENCE_FAILED)
        catalog = next
        rawEnvelope = merged
        initialized = true
        return PromptInjectionCatalogResult.Success(catalog)
    }

    private fun validate(value: PromptInjectionCatalog): PromptInjectionCatalogResult.Reason? {
        if (value.modeInjections.size > MAX_MODE_INJECTIONS || value.lorebooks.size > MAX_LOREBOOKS ||
            value.lorebooks.sumOf { it.entries.size } > MAX_ENTRIES
        ) return PromptInjectionCatalogResult.Reason.LIMIT_EXCEEDED
        if (value.modeInjections.any { !it.id.isValidId() } || value.lorebooks.any { !it.id.isValidId() } ||
            value.lorebooks.any { book -> book.entries.any { !it.id.isValidId() } }
        ) return PromptInjectionCatalogResult.Reason.INVALID_CATALOG
        if (value.modeInjections.map { it.id }.distinct().size != value.modeInjections.size ||
            value.lorebooks.map { it.id }.distinct().size != value.lorebooks.size ||
            value.lorebooks.any { book -> book.entries.map { it.id }.distinct().size != book.entries.size }
        ) return PromptInjectionCatalogResult.Reason.DUPLICATE_ID
        if (value.lorebooks.any { book -> book.entries.any { entry ->
                entry.content.length > MAX_CONTENT_CHARS || entry.keywords.size > MAX_KEYWORDS ||
                    entry.keywords.any { it.length > MAX_KEYWORD_CHARS }
            } } || value.modeInjections.any { it.content.length > MAX_CONTENT_CHARS }
        ) return PromptInjectionCatalogResult.Reason.LIMIT_EXCEEDED
        val invalidRegex = value.lorebooks.asSequence().flatMap { it.entries.asSequence() }
            .filter { it.useRegex }
            .flatMap { it.keywords.asSequence() }
            .any { pattern -> pattern.length > MAX_REGEX_CHARS || runCatching { Regex(pattern) }.isFailure }
        return if (invalidRegex) PromptInjectionCatalogResult.Reason.INVALID_REGEX else null
    }

    private fun String.isValidId(): Boolean = isNotBlank() && length <= MAX_ID_CHARS

    private companion object {
        const val MAX_MODE_INJECTIONS = 512
        const val MAX_LOREBOOKS = 256
        const val MAX_ENTRIES = 4_096
        const val MAX_CONTENT_CHARS = 100_000
        const val MAX_KEYWORDS = 64
        const val MAX_KEYWORD_CHARS = 4_096
        const val MAX_REGEX_CHARS = 256
        const val MAX_ID_CHARS = 256
    }
}

/** Merge encoded known values into stored objects while retaining future Android fields. */
private fun preserveUnknownFields(previous: JsonElement?, current: JsonElement): JsonElement = when {
    previous is JsonObject && current is JsonObject -> JsonObject(
        previous + current.mapValues { (key, value) -> preserveUnknownFields(previous[key], value) },
    )
    previous is JsonArray && current is JsonArray -> {
        val oldById = previous.mapNotNull { value -> value.objectId()?.let { it to value } }.toMap()
        JsonArray(current.map { value -> preserveUnknownFields(value.objectId()?.let(oldById::get), value) })
    }
    else -> current
}

private fun JsonElement.objectId(): String? =
    (this as? JsonObject)?.get("id")?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }

