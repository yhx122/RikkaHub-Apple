package me.rerere.rikkahub.shared.core.migration

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.coroutines.cancellation.CancellationException

/** A validated attachment payload ready for platform-managed storage. */
data class ConversationCapsuleAttachment(
    val sourceUrl: String,
    val fileName: String,
    val mediaType: String?,
    val bytes: ByteArray,
)

/**
 * A staged file batch. Replacement URIs are stable final URIs, usable by the conversation once
 * the caller commits. The caller commits only after persistence succeeds and rolls back on failure.
 */
interface ConversationCapsuleStagedFiles {
    val replacementUris: Map<String, String>
    suspend fun commit()
    suspend fun rollback()
}

/**
 * Stages a complete attachment batch. Implementations must roll back partial staging if this call
 * throws. Database and file stores cannot provide one cross-store atomic commit; implementations
 * should clean abandoned staging data after process death and callers must commit/rollback around
 * conversation persistence.
 */
fun interface ConversationCapsuleFileStore {
    suspend fun stageBatch(attachments: List<ConversationCapsuleAttachment>): ConversationCapsuleStagedFiles
}

data class ImportedOriginalConversationCapsule(
    val conversation: ImportedOriginalConversation,
    val replacementUris: Map<String, String>,
    /** Commit after the conversation is persisted, or roll back when persistence fails. */
    val stagedFiles: ConversationCapsuleStagedFiles?,
    val unknownManifestFields: JsonObject = JsonObject(emptyMap()),
)

sealed interface OriginalConversationCapsuleImportResult {
    data class Valid(val capsule: ImportedOriginalConversationCapsule) : OriginalConversationCapsuleImportResult
    data class Invalid(val issues: List<String>) : OriginalConversationCapsuleImportResult
}

/**
 * Validates a v1 single-conversation capsule. `archiveEntries` contains only already-extracted
 * payload entries (the manifest itself is passed separately); the platform ZIP reader must pass
 * entry bytes without following archive paths on disk.
 */
object OriginalConversationCapsuleImporter {
    const val FORMAT = "rikkahub-conversation-capsule"
    const val VERSION = 1

    private val manifestJson = Json { ignoreUnknownKeys = true }

    suspend fun importCapsule(
        manifest: String,
        archiveEntries: Map<String, ByteArray>,
        fileStore: ConversationCapsuleFileStore,
    ): OriginalConversationCapsuleImportResult {
        val decoded = try {
            manifestJson.decodeFromString<ConversationCapsuleManifest>(manifest)
        } catch (_: Exception) {
            return OriginalConversationCapsuleImportResult.Invalid(listOf("manifest is not valid capsule JSON"))
        }
        if (decoded.format != FORMAT || decoded.version != VERSION) {
            return OriginalConversationCapsuleImportResult.Invalid(listOf("unsupported conversation capsule format or version"))
        }
        val manifestObject = try {
            manifestJson.parseToJsonElement(manifest).jsonObject
        } catch (_: Exception) {
            return OriginalConversationCapsuleImportResult.Invalid(listOf("manifest root is not a JSON object"))
        }
        val knownManifestKeys = setOf("format", "version", "conversation", "nodes", "attachments")
        val unknownManifestFields = JsonObject(manifestObject.filterKeys { it !in knownManifestKeys })
        val conversationFields = (manifestObject["conversation"] as? JsonObject).orEmpty()
        val knownConversationKeys = setOf(
            "id", "assistantId", "title", "legacyNodesJson", "createAtEpochMillis", "updateAtEpochMillis",
            "chatSuggestionsJson", "isPinned", "customSystemPrompt", "modeInjectionIdsJson", "lorebookIdsJson",
            "workspaceCwd", "folderId", "configJson", "preview",
        )
        val unknownConversationFields = JsonObject(conversationFields.filterKeys { it !in knownConversationKeys })
        val nodeManifestObjects = (manifestObject["nodes"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val knownNodeKeys = setOf("id", "conversationId", "nodeIndex", "messagesJson", "selectIndex")

        val issues = mutableListOf<String>()
        val attachmentByPath = linkedMapOf<String, CapsuleAttachmentManifest>()
        val sourceUrls = mutableSetOf<String>()
        decoded.attachments.forEach { attachment ->
            if (!attachment.sourceUrl.startsWith("file://") || attachment.sourceUrl.contains('\u0000')) {
                issues += "attachment sourceUrl is not a valid local file URL"
            }
            if (!attachment.fileName.isNotBlank() || attachment.fileName.contains('\u0000')) {
                issues += "attachment fileName is empty or invalid"
            }
            if (!isSafeArchivePath(attachment.archivePath)) {
                issues += "attachment archivePath is unsafe"
            }
            if (!sourceUrls.add(attachment.sourceUrl)) issues += "duplicate attachment sourceUrl"
            if (attachmentByPath.put(attachment.archivePath, attachment) != null) {
                issues += "duplicate attachment archivePath"
            }
        }
        archiveEntries.keys.forEach { path ->
            if (!isSafeArchivePath(path)) issues += "archive contains an unsafe entry path"
        }
        if (archiveEntries.keys != attachmentByPath.keys) {
            if (attachmentByPath.keys.any { it !in archiveEntries }) issues += "capsule attachment entry is missing"
            if (archiveEntries.keys.any { it !in attachmentByPath }) issues += "archive contains an unlisted entry"
        }
        if (issues.isNotEmpty()) return OriginalConversationCapsuleImportResult.Invalid(issues.distinct())

        val nodeRows = decoded.nodes.mapIndexed { index, node ->
            val nodeFields = nodeManifestObjects.getOrNull(index).orEmpty()
            OriginalMessageNodeRow(
                id = node.id,
                conversationId = node.conversationId,
                nodeIndex = node.nodeIndex,
                messagesJson = node.messagesJson,
                selectIndex = node.selectIndex,
                unknownFields = JsonObject(nodeFields.filterKeys { it !in knownNodeKeys }),
            )
        }
        val row = decoded.conversation.toRow(unknownConversationFields)
        val validatedConversation = when (val result = OriginalConversationJsonImporter.validate(row, nodeRows)) {
            is OriginalConversationImportResult.Invalid -> return OriginalConversationCapsuleImportResult.Invalid(result.issues)
            is OriginalConversationImportResult.Valid -> result.conversation
        }

        val referencedUrls = validatedConversation.nodes.asSequence()
            .flatMap { it.messages.asSequence() }
            .flatMap { message -> message.fileUrls().asSequence() }
            .toSet()
        if (referencedUrls != sourceUrls) {
            val missing = referencedUrls - sourceUrls
            val unused = sourceUrls - referencedUrls
            if (missing.isNotEmpty()) issues += "capsule is missing referenced local attachments"
            if (unused.isNotEmpty()) issues += "capsule contains unreferenced attachments"
            return OriginalConversationCapsuleImportResult.Invalid(issues)
        }

        val attachments = decoded.attachments
            .sortedBy { it.sourceUrl }
            .map { item ->
                ConversationCapsuleAttachment(
                    sourceUrl = item.sourceUrl,
                    fileName = item.fileName,
                    mediaType = item.mediaType,
                    bytes = archiveEntries.getValue(item.archivePath),
                )
            }
        val stagedFiles = if (attachments.isEmpty()) {
            null
        } else {
            try {
                fileStore.stageBatch(attachments)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return OriginalConversationCapsuleImportResult.Invalid(listOf("attachment storage failed"))
            }
        }
        val replacementUris = stagedFiles?.replacementUris.orEmpty()
        if (replacementUris.keys != sourceUrls || replacementUris.values.any(String::isBlank) ||
            replacementUris.values.toSet().size != replacementUris.size
        ) {
            try {
                stagedFiles?.rollback()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The storage implementation owns cleanup/recovery if rollback itself fails.
            }
            return OriginalConversationCapsuleImportResult.Invalid(
                listOf("attachment store returned an incomplete URI mapping or reused a destination URI"),
            )
        }

        val rewrittenNodes = validatedConversation.nodes.map { node ->
            node.copy(messages = node.messages.map { it.rewriteFileUrls(replacementUris) })
        }
        return OriginalConversationCapsuleImportResult.Valid(
            ImportedOriginalConversationCapsule(
                conversation = validatedConversation.copy(nodes = rewrittenNodes),
                replacementUris = replacementUris,
                stagedFiles = stagedFiles,
                unknownManifestFields = unknownManifestFields,
            ),
        )
    }

    private fun isSafeArchivePath(path: String): Boolean {
        if (path.isBlank() || path.startsWith('/') || '\\' in path || '\u0000' in path || ':' in path) return false
        val segments = path.split('/')
        return segments.size >= 2 && segments.first() == "attachments" &&
            segments.all { it.isNotBlank() && it != "." && it != ".." }
    }

    private fun JsonObject.fileUrls(): Set<String> = buildSet {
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

    private fun JsonObject.rewriteFileUrls(replacements: Map<String, String>): JsonObject =
        JsonObject(mapValues { (key, value) ->
            if (key == "url" && value is JsonPrimitive && value.isString) {
                replacements[value.content]?.let(::JsonPrimitive) ?: value
            } else {
                value.rewriteFileUrls(replacements)
            }
        })

    private fun JsonElement.rewriteFileUrls(replacements: Map<String, String>): JsonElement = when (this) {
        is JsonObject -> rewriteFileUrls(replacements)
        is JsonArray -> JsonArray(map { it.rewriteFileUrls(replacements) })
        else -> this
    }

    private fun ConversationRowManifest.toRow(unknownFields: JsonObject) = OriginalConversationEntityRow(
        id = id,
        assistantId = assistantId,
        title = title,
        legacyNodesJson = legacyNodesJson,
        createAtEpochMillis = createAtEpochMillis,
        updateAtEpochMillis = updateAtEpochMillis,
        chatSuggestionsJson = chatSuggestionsJson,
        isPinned = isPinned,
        customSystemPrompt = customSystemPrompt,
        modeInjectionIdsJson = modeInjectionIdsJson,
        lorebookIdsJson = lorebookIdsJson,
        workspaceCwd = workspaceCwd,
        folderId = folderId,
        configJson = configJson,
        preview = preview,
        unknownFields = unknownFields,
    )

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
