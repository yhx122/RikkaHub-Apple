package me.rerere.rikkahub.shared.core.migration

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.rikkahub.shared.core.assistant.AssistantConfigSnapshot
import me.rerere.rikkahub.shared.core.assistant.AssistantCustomHeader
import me.rerere.rikkahub.shared.core.assistant.AssistantHeaderCredentialStore
import me.rerere.rikkahub.shared.core.assistant.AssistantProfileRepository
import me.rerere.rikkahub.shared.core.assistant.AssistantProfileStore
import me.rerere.rikkahub.shared.core.provider.OpenAiCompatibleProfile
import me.rerere.rikkahub.shared.core.provider.ProviderProfileCatalog
import me.rerere.rikkahub.shared.core.provider.ProviderProfileRepository
import me.rerere.rikkahub.shared.core.provider.ProviderProfileStore
import me.rerere.rikkahub.shared.core.provider.ProviderProtocol
import me.rerere.rikkahub.shared.core.security.CredentialVault
import me.rerere.rikkahub.shared.core.tools.McpServerCredentialNames

/** A vault write planned from a source provider. Its string form never reveals the value. */
data class AndroidBackupSettingCredential internal constructor(
    val profileId: String,
    val credentialName: String,
    internal val value: String,
) {
    override fun toString(): String = "AndroidBackupSettingCredential(profileId=$profileId, credentialName=$credentialName, value=[REDACTED])"
}

/** Non-secret preference subset that has stable counterparts in the Apple app. */
data class AndroidBackupSharedPreferences(val values: JsonObject)

data class AndroidBackupSettingsImportPlan internal constructor(
    val assistantCatalogJson: String,
    val providerCatalog: ProviderProfileCatalog,
    internal val baseAssistantStoreJson: String?,
    internal val baseProviderCatalog: ProviderProfileCatalog,
    val credentials: List<AndroidBackupSettingCredential>,
    val preferences: AndroidBackupSharedPreferences,
    val issues: List<String>,
    val importedAssistantCount: Int,
    val importedProviderProfileCount: Int,
    val mcpServerCatalog: AndroidMcpServerCatalog? = null,
    internal val baseMcpServerCatalog: AndroidMcpServerCatalog? = null,
    val importedMcpServerCount: Int = 0,
    val applicable: Boolean = true,
)

sealed interface AndroidBackupSettingsApplyResult {
    data class Applied(
        val importedAssistants: Int,
        val importedProviderProfiles: Int,
        val storedCredentials: Int,
        val importedMcpServers: Int = 0,
        val warnings: List<String> = emptyList(),
    ) : AndroidBackupSettingsApplyResult
    data class Failed(val issue: String, val rollbackFailed: Boolean) : AndroidBackupSettingsApplyResult
}

/**
 * Maps Android 3.4.1 Settings JSON into the repositories used by this port. Assistant and model
 * payloads stay raw and lossless. API keys and custom headers are written only to CredentialVault.
 * Preferences are returned to the host because the shared core has no portable settings store.
 */
object AndroidBackupSettingsImportAdapter {
    private val stablePreferenceKeys = setOf(
        "dynamicColor", "themeId", "favoriteModels", "chatModelId", "fastModelId",
        "fastModelReasoningLevel", "memoryModelId", "memoryModelReasoningLevel", "imageGenerationModelId",
        "translateModeId", "ocrModelId", "ocrPrompt", "enableAutoTitle", "titlePrompt", "enableSuggestion",
        "suggestionPrompt", "enableAutoCompress", "autoCompressThreshold", "translatePrompt",
        "translateTargetLanguage", "translateThinkingBudget", "quickMessages", "defaultTTSPlaybackSpeed",
    )

    fun prepare(
        document: AndroidBackupSettingsDocument,
        assistantStore: AssistantProfileStore,
        providerRepository: ProviderProfileRepository,
        mcpServerRepository: AndroidMcpServerCatalogRepository? = null,
    ): AndroidBackupSettingsImportPlan {
        val sourceDocument = AndroidBackupSettingsJsonMigrator.migrate(document)
        val issues = mutableListOf<String>()
        val baseAssistantStoreJson = assistantStore.read()
        val assistantRepository = AssistantProfileRepository(assistantStore)
        val currentAssistants = runCatching { assistantRepository.load() }.getOrElse {
            return invalidPlan("Current assistant catalog cannot be read safely.")
        }

        val importedAssistantRows = (sourceDocument.fields["assistants"] as? JsonArray).orEmpty()
        val importedSnapshots = linkedMapOf<String, AssistantConfigSnapshot>()
        val assistantCredentialCandidates = mutableListOf<AndroidBackupSettingCredential>()
        importedAssistantRows.forEachIndexed { index, element ->
            val assistant = element as? JsonObject
            val id = (assistant?.get("id") as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (assistant == null || id.isNullOrBlank()) {
                issues += "Assistant entry $index has no valid string ID and was skipped."
            } else if (currentAssistants.entries.keys.any { it.equals(id, ignoreCase = true) }) {
                issues += "Assistant $id already exists and was kept unchanged."
            } else {
                val headers = parseAssistantHeaders(assistant["customHeaders"])
                if (headers == null) {
                    issues += "Assistant $id contains malformed or duplicate custom headers and was skipped."
                    return@forEachIndexed
                }
                val snapshotRaw = buildJsonObject {
                    put("assistant", assistant.withRedactedCustomHeaders())
                    put("conversationConfig", JsonNull)
                }
                val snapshot = runCatching { AssistantConfigSnapshot.decode(snapshotRaw.toString()) }.getOrNull()
                if (snapshot == null) issues += "Assistant $id could not be validated and was skipped."
                else if (importedSnapshots.keys.any { it.equals(id, ignoreCase = true) }) {
                    issues += "Backup contains duplicate assistant ID $id; the duplicate entry was skipped."
                } else {
                    importedSnapshots[id] = snapshot
                    headers.filter { it.value.isNotBlank() }.forEach { header ->
                        assistantCredentialCandidates += AndroidBackupSettingCredential(
                            id,
                            AssistantHeaderCredentialStore.credentialName(header.name),
                            header.value,
                        )
                    }
                }
            }
        }
        val finalAssistantIds = currentAssistants.orderedAssistantIds + importedSnapshots.keys
        val sourceActiveId = (sourceDocument.fields["assistantId"] as? JsonPrimitive)?.contentOrNull
        val finalActiveId = sourceActiveId?.let { requestedId ->
            finalAssistantIds.firstOrNull { it.equals(requestedId, ignoreCase = true) }
        } ?: currentAssistants.currentAssistantId
            ?: finalAssistantIds.firstOrNull()
        val assistantEntries = currentAssistants.entries + importedSnapshots
        val assistantCatalogJson = Json.encodeToString(JsonObject.serializer(), JsonObject(
            currentAssistants.rawEnvelope + buildJsonObject {
                put("assistantIds", JsonArray(finalAssistantIds.map(::JsonPrimitive)))
                finalActiveId?.let { put("activeAssistantId", JsonPrimitive(it)) }
                put("entries", buildJsonObject {
                    finalAssistantIds.forEach { id -> put(id, assistantEntries.getValue(id).raw) }
                })
            },
        ))

        val providerCatalog = runCatching { providerRepository.load() }.getOrElse {
            return invalidPlan("Current provider catalog cannot be read safely.")
        }
        val baseMcpServerCatalog = mcpServerRepository?.let { repository ->
            runCatching(repository::load).getOrElse { return invalidPlan("Current MCP server catalog cannot be read safely.") }
        }
        val profileCandidates = mutableListOf<OpenAiCompatibleProfile>()
        val credentialCandidates = linkedMapOf<Pair<String, String>, AndroidBackupSettingCredential>()
        (sourceDocument.fields["providers"] as? JsonArray).orEmpty().forEachIndexed { providerIndex, element ->
            val provider = element as? JsonObject
            if (provider == null) {
                issues += "Provider entry $providerIndex is not an object and was skipped."
                return@forEachIndexed
            }
            val providerType = provider.string("type")?.lowercase()
            val protocol = when (providerType) {
                "openai" -> ProviderProtocol.OPENAI
                "google" -> ProviderProtocol.GEMINI
                "claude" -> ProviderProtocol.ANTHROPIC
                "chatgpt", "grok" -> {
                    if (provider["credential"] !is JsonNull && provider["credential"] != null) {
                        issues += "Provider ${provider.string("name") ?: providerIndex} contains Android account tokens; Apple vault identity mapping is unavailable, so tokens were not imported."
                    } else {
                        issues += "Account provider ${provider.string("name") ?: providerIndex} requires native sign-in and was not imported."
                    }
                    return@forEachIndexed
                }
                else -> {
                    issues += "Provider ${provider.string("name") ?: providerIndex} has unsupported type '${providerType ?: "missing"}' and was skipped."
                    return@forEachIndexed
                }
            }
            val providerId = provider.string("id")?.takeIf(String::isNotBlank)
            val baseUrl = provider.string("baseUrl")?.takeIf(String::isNotBlank)
            val providerName = provider.string("name")?.takeIf(String::isNotBlank)
            if (providerId == null || baseUrl == null || providerName == null) {
                issues += "Provider entry $providerIndex is missing an ID, name, or explicit base URL and was skipped."
                return@forEachIndexed
            }
            if ((protocol == ProviderProtocol.OPENAI && (
                    provider.boolean("useResponseApi") == true ||
                        provider.boolean("includeHistoryReasoning") == false ||
                        provider.string("chatCompletionsPath")?.let { it != "/chat/completions" } == true ||
                        provider.string("responsesPath")?.let { it != "/responses" } == true
                    )) ||
                (protocol == ProviderProtocol.GEMINI && (
                    provider.boolean("vertexAI") == true || provider.boolean("useServiceAccount") == true ||
                        provider.boolean("useInteractionsApi") == true || !provider.string("privateKey").isNullOrBlank()
                    )) ||
                (protocol == ProviderProtocol.ANTHROPIC && provider.boolean("promptCaching") == true)
            ) {
                issues += "Provider $providerName uses an API mode or credential shape that the Apple profile cannot represent safely and was skipped."
                return@forEachIndexed
            }
            val models = (provider["models"] as? JsonArray).orEmpty()
            if (models.isEmpty()) {
                issues += "Provider $providerName has no models and was skipped."
                return@forEachIndexed
            }
            val providerHeaders = parseHeaders(provider["customHeaders"])
            if (providerHeaders == null) {
                issues += "Provider $providerName has malformed custom headers and was skipped."
                return@forEachIndexed
            }
            val apiKey = provider.string("apiKey").orEmpty()
            models.forEachIndexed { modelIndex, modelElement ->
                val model = modelElement as? JsonObject
                val modelId = model?.string("modelId")?.takeIf(String::isNotBlank)
                val stableModelId = model?.string("id")?.takeIf(String::isNotBlank)
                if (model == null || modelId == null || stableModelId == null) {
                    issues += "Provider $providerName model $modelIndex has incomplete IDs and was skipped."
                    return@forEachIndexed
                }
                val profileId = "$providerId:$stableModelId"
                val modelHeaders = parseHeaders(model["customHeaders"])
                if (modelHeaders == null) {
                    issues += "Provider $providerName model $modelId has malformed custom headers and was skipped."
                    return@forEachIndexed
                }
                val headers = providerHeaders + modelHeaders
                val headerNames = headers.map { it.first }.distinctBy(String::lowercase)
                if (headerNames.size != headers.size) {
                    issues += "Provider $providerName model $modelId has duplicate custom header names and was skipped."
                    return@forEachIndexed
                }
                val customBody = parseCustomBody(model["customBodies"])
                if (customBody == null) {
                    issues += "Provider $providerName model $modelId has malformed custom body fields and was skipped."
                    return@forEachIndexed
                }
                val providerUnknownFields = safeUnknownFields(provider, PROVIDER_FIELDS)
                val modelUnknownFields = safeUnknownFields(model, MODEL_FIELDS)
                profileCandidates += OpenAiCompatibleProfile(
                    id = profileId,
                    name = "$providerName · ${model.string("displayName")?.ifBlank { modelId } ?: modelId}",
                    baseUrl = baseUrl,
                    modelId = modelId,
                    customHeaderNames = headerNames,
                    protocol = protocol,
                    customBody = customBody,
                    androidBackupUnknownFields = buildJsonObject {
                        if (providerUnknownFields.isNotEmpty()) put("provider", providerUnknownFields)
                        if (modelUnknownFields.isNotEmpty()) put("model", modelUnknownFields)
                    },
                )
                if (apiKey.isNotBlank()) credentialCandidates[profileId to "apiKey"] =
                    AndroidBackupSettingCredential(profileId, "apiKey", apiKey)
                headers.forEach { (name, value) ->
                    if (value.isNotBlank()) credentialCandidates[profileId to "header:$name"] =
                        AndroidBackupSettingCredential(profileId, "header:$name", value)
                }
            }
        }
        val existingProfileIds = providerCatalog.profiles.mapTo(mutableSetOf()) { it.id.lowercase() }
        val newProfiles = profileCandidates.groupBy { it.id.lowercase() }.values.flatMap { sameIdProfiles ->
            val profile = sameIdProfiles.first()
            when {
                profile.id.lowercase() in existingProfileIds -> {
                    issues += "Provider model ${profile.name} already exists and was kept unchanged."
                    credentialCandidates.keys.removeAll { it.first.equals(profile.id, ignoreCase = true) }
                    emptyList()
                }
                sameIdProfiles.size > 1 -> {
                    issues += "Backup contains duplicate Provider profile ID ${profile.id}; all copies were skipped to avoid credential mismatch."
                    credentialCandidates.keys.removeAll { it.first.equals(profile.id, ignoreCase = true) }
                    emptyList()
                }
                else -> sameIdProfiles
            }
        }
        val mergedProfiles = providerCatalog.profiles + newProfiles
        val nextProviderCatalog = ProviderProfileCatalog(
            profiles = mergedProfiles,
            activeProfileId = providerCatalog.activeProfileId ?: newProfiles.firstOrNull()?.id,
        )
        val mcpImport = if (mcpServerRepository != null && sourceDocument.fields["mcpServers"] != null) {
            prepareMcpServers(sourceDocument.fields["mcpServers"], baseMcpServerCatalog ?: AndroidMcpServerCatalog())
        } else null
        if (mcpServerRepository == null && sourceDocument.fields["mcpServers"] != null) {
            issues += "MCP server profiles were not imported because no MCP catalog repository was provided."
        }
        mcpImport?.issues?.let(issues::addAll)
        val importedMcpIds = mcpImport?.importedIds.orEmpty()
        val providerIds = nextProviderCatalog.profiles.mapTo(mutableSetOf()) { it.id.lowercase() }
        val collidingMcpIds = mcpImport?.catalog?.servers.orEmpty()
            .filter { it.id.lowercase() in importedMcpIds && it.id.lowercase() in providerIds }
            .mapTo(mutableSetOf()) { it.id.lowercase() }
        collidingMcpIds.forEach { id ->
            issues += "MCP server $id shares a credential namespace with a Provider profile; its import was skipped."
        }
        val safeMcpCatalog = mcpImport?.catalog?.let { catalog ->
            AndroidMcpServerCatalog(catalog.servers.filterNot { it.id.lowercase() in collidingMcpIds })
        }
        val safeMcpCredentialCandidates = mcpImport?.credentials.orEmpty().filterNot { it.profileId.lowercase() in collidingMcpIds }
        val mcpCredentialCandidates = safeMcpCredentialCandidates.filterNot { mcpCredential ->
            credentialCandidates.keys.any { (profileId, credentialName) ->
                profileId.equals(mcpCredential.profileId, ignoreCase = true) &&
                    credentialName.equals(mcpCredential.credentialName, ignoreCase = true)
            }
        }
        val mergedCredentials = assistantCredentialCandidates + credentialCandidates.values + mcpCredentialCandidates
        val preferences = JsonObject(sourceDocument.fields.filterKeys { it in stablePreferenceKeys })
        if (preferences.isNotEmpty()) {
            issues += "Compatible non-secret preferences were mapped, but this shared module has no portable settings store; the host must persist the returned preference payload."
        }
        return AndroidBackupSettingsImportPlan(
            assistantCatalogJson = assistantCatalogJson,
            providerCatalog = nextProviderCatalog,
            baseAssistantStoreJson = baseAssistantStoreJson,
            baseProviderCatalog = providerCatalog,
            credentials = mergedCredentials.toList(),
            preferences = AndroidBackupSharedPreferences(preferences),
            issues = issues,
            importedAssistantCount = importedSnapshots.size,
            importedProviderProfileCount = newProfiles.size,
            mcpServerCatalog = safeMcpCatalog,
            baseMcpServerCatalog = baseMcpServerCatalog,
            importedMcpServerCount = importedMcpIds.count { it !in collidingMcpIds },
        )
    }

    /** Applies repository data and vault credentials with best-effort rollback on any failed write. */
    fun apply(
        plan: AndroidBackupSettingsImportPlan,
        assistantStore: AssistantProfileStore,
        providerStore: ProviderProfileStore,
        providerRepository: ProviderProfileRepository,
        vault: CredentialVault,
        mcpServerRepository: AndroidMcpServerCatalogRepository? = null,
    ): AndroidBackupSettingsApplyResult {
        if (!plan.applicable) return AndroidBackupSettingsApplyResult.Failed(
            plan.issues.firstOrNull() ?: "Settings import plan is invalid.", rollbackFailed = false,
        )
        val currentAssistantStoreJson = assistantStore.read()
        val currentProviderCatalog = runCatching { providerRepository.load() }.getOrNull()
        if (currentAssistantStoreJson != plan.baseAssistantStoreJson || currentProviderCatalog != plan.baseProviderCatalog) {
            return AndroidBackupSettingsApplyResult.Failed(
                "Assistant or Provider settings changed after this preview; review the backup again before importing.",
                rollbackFailed = false,
            )
        }
        if (plan.baseMcpServerCatalog != null) {
            if (mcpServerRepository == null) {
                return AndroidBackupSettingsApplyResult.Failed("This import plan includes MCP profiles but no MCP catalog store was provided.", rollbackFailed = false)
            }
            val currentMcpCatalog = runCatching(mcpServerRepository::load).getOrNull()
            if (currentMcpCatalog != plan.baseMcpServerCatalog) {
                return AndroidBackupSettingsApplyResult.Failed(
                    "MCP server settings changed after this preview; review the backup again before importing.",
                    rollbackFailed = false,
                )
            }
        }
        val existingMcpIds = plan.baseMcpServerCatalog?.servers.orEmpty().mapTo(mutableSetOf()) { it.id.lowercase() }
        val importedMcpIds = plan.mcpServerCatalog?.servers.orEmpty()
            .map { it.id.lowercase() }
            .filterNot { it in existingMcpIds }
            .toSet()
        val orphanedMcpCredential = plan.credentials.firstOrNull { credential ->
            credential.profileId.lowercase() in importedMcpIds &&
                vault.getSecret(credential.profileId, credential.credentialName) != null
        }
        if (orphanedMcpCredential != null) {
            return AndroidBackupSettingsApplyResult.Failed(
                "An MCP credential already exists for a server ID in this backup; nothing was overwritten. Review the catalog before importing.",
                rollbackFailed = false,
            )
        }
        val newlyImportedAssistantIds = assistantIds(plan.assistantCatalogJson) - assistantIds(plan.baseAssistantStoreJson)
        val orphanedAssistantCredential = plan.credentials.firstOrNull { credential ->
            credential.profileId in newlyImportedAssistantIds &&
                credential.credentialName.startsWith(ASSISTANT_HEADER_CREDENTIAL_PREFIX) &&
                vault.getSecret(credential.profileId, credential.credentialName) != null
        }
        if (orphanedAssistantCredential != null) {
            return AndroidBackupSettingsApplyResult.Failed(
                "An assistant header credential already exists for an ID in this backup; nothing was overwritten. Review the assistant catalog before importing.",
                rollbackFailed = false,
            )
        }
        val previousAssistantJson = assistantStore.read()
        val previousProviderJson = providerStore.read()
        val previousAssistantCount = previousAssistantJson?.let(::assistantCount) ?: 0
        val plannedAssistantCount = assistantCount(plan.assistantCatalogJson)
        val previousProviderIds = runCatching { providerRepository.load().profiles.mapTo(mutableSetOf()) { it.id } }
            .getOrDefault(emptySet())
        val previousSecrets = plan.credentials.associate { credential ->
            (credential.profileId to credential.credentialName) to vault.getSecret(credential.profileId, credential.credentialName)
        }
        val attemptedSecrets = mutableListOf<AndroidBackupSettingCredential>()
        fun restoreSecrets(): Boolean {
            var failed = false
            attemptedSecrets.asReversed().forEach { credential ->
                val previous = previousSecrets[credential.profileId to credential.credentialName]
                val restored = if (previous == null) vault.removeSecret(credential.profileId, credential.credentialName)
                    else vault.setSecret(credential.profileId, credential.credentialName, previous)
                if (!restored) failed = true
            }
            return failed
        }
        plan.credentials.forEach { credential ->
            attemptedSecrets += credential
            if (!vault.setSecret(credential.profileId, credential.credentialName, credential.value)) {
                return AndroidBackupSettingsApplyResult.Failed(
                    "CredentialVault refused an imported credential; catalogues were not changed.",
                    rollbackFailed = restoreSecrets(),
                )
            }
        }
        if (!providerRepository.save(plan.providerCatalog)) {
            val providerRolledBack = providerStore.write(previousProviderJson ?: EMPTY_PROVIDER_CATALOG)
            val secretRollbackFailed = restoreSecrets()
            return AndroidBackupSettingsApplyResult.Failed(
                "Provider catalog could not be saved.", rollbackFailed = !providerRolledBack || secretRollbackFailed,
            )
        }
        if (!assistantStore.write(plan.assistantCatalogJson)) {
            val assistantRolledBack = assistantStore.write(previousAssistantJson ?: EMPTY_ASSISTANT_CATALOG)
            val providerRolledBack = providerStore.write(previousProviderJson ?: EMPTY_PROVIDER_CATALOG)
            val secretRollbackFailed = restoreSecrets()
            return AndroidBackupSettingsApplyResult.Failed(
                "Assistant catalog could not be saved.",
                rollbackFailed = !assistantRolledBack || !providerRolledBack || secretRollbackFailed,
            )
        }
        if (plan.mcpServerCatalog != null && mcpServerRepository?.replace(plan.mcpServerCatalog) != true) {
            val assistantRolledBack = assistantStore.write(previousAssistantJson ?: EMPTY_ASSISTANT_CATALOG)
            val providerRolledBack = providerStore.write(previousProviderJson ?: EMPTY_PROVIDER_CATALOG)
            val mcpRolledBack = mcpServerRepository?.replace(plan.baseMcpServerCatalog ?: AndroidMcpServerCatalog()) == true
            val secretRollbackFailed = restoreSecrets()
            return AndroidBackupSettingsApplyResult.Failed(
                "MCP server catalog could not be saved.",
                rollbackFailed = !assistantRolledBack || !providerRolledBack || !mcpRolledBack || secretRollbackFailed,
            )
        }
        return AndroidBackupSettingsApplyResult.Applied(
            importedAssistants = (plannedAssistantCount - previousAssistantCount).coerceAtLeast(0),
            importedProviderProfiles = plan.providerCatalog.profiles.count { it.id !in previousProviderIds },
            storedCredentials = attemptedSecrets.size,
            importedMcpServers = plan.importedMcpServerCount,
        )
    }

    private data class McpImportBatch(
        val catalog: AndroidMcpServerCatalog,
        val credentials: List<AndroidBackupSettingCredential>,
        val issues: List<String>,
        val importedIds: Set<String>,
    )

    private fun prepareMcpServers(element: JsonElement?, existing: AndroidMcpServerCatalog): McpImportBatch {
        val array = element as? JsonArray ?: return McpImportBatch(existing, emptyList(), listOf("MCP server backup is not a list and was skipped."), emptySet())
        val issues = mutableListOf<String>()
        val candidates = mutableListOf<Pair<AndroidMcpServerConfigRecord, List<Pair<String, String>>>>()
        val decodedIdCounts = mutableMapOf<String, Int>()
        array.forEachIndexed { index, serverElement ->
            val serverObject = serverElement as? JsonObject
            if (serverObject == null) {
                issues += "MCP server entry $index is not an object and was skipped."
                return@forEachIndexed
            }
            val decoded = AndroidMcpServerConfigJsonDecoder.decode(JsonArray(listOf(serverElement)).toString())
            val server = decoded.records.singleOrNull()
            if (server == null) {
                issues += "MCP server entry $index is invalid and was skipped."
                return@forEachIndexed
            }
            decodedIdCounts[server.id.lowercase()] = (decodedIdCounts[server.id.lowercase()] ?: 0) + 1
            val options = serverObject["commonOptions"] as? JsonObject ?: JsonObject(emptyMap())
            val rawHeaders = options["headers"] as? JsonArray ?: JsonArray(emptyList())
            val seenNames = mutableSetOf<String>()
            val secretHeaders = mutableListOf<Pair<String, String>>()
            var malformed = false
            rawHeaders.forEach { rawHeader ->
                val pair = rawHeader as? JsonArray
                val namePrimitive = pair?.getOrNull(0) as? JsonPrimitive
                val valuePrimitive = pair?.getOrNull(1) as? JsonPrimitive
                val name = namePrimitive?.takeIf { it.isString }?.contentOrNull
                val value = valuePrimitive?.takeIf { it.isString }?.contentOrNull
                if (name.isNullOrBlank() || value == null || !McpServerCredentialNames.isValidHeaderName(name) ||
                    (!value.isBlank() && !McpServerCredentialNames.isValidHeaderValue(value)) || !seenNames.add(name.lowercase())
                ) {
                    malformed = true
                } else if (value.isNotBlank()) {
                    secretHeaders += name to value
                }
            }
            if (malformed) {
                issues += "MCP server ${server.id} has invalid or duplicate header names; its profile and credentials were skipped."
            } else candidates += server to secretHeaders
        }
        val existingIds = existing.servers.mapTo(mutableSetOf()) { it.id.lowercase() }
        val imported = candidates.groupBy { it.first.id.lowercase() }.values.flatMap { duplicates ->
            val first = duplicates.first().first
            when {
                first.id.lowercase() in existingIds -> {
                    issues += "MCP server ${first.id} already exists and was kept unchanged."
                    emptyList()
                }
                (decodedIdCounts[first.id.lowercase()] ?: duplicates.size) > 1 -> {
                    issues += "Backup contains duplicate MCP server ID ${first.id}; all copies were skipped to avoid credential mismatch."
                    emptyList()
                }
                else -> duplicates
            }
        }
        val addedServers = imported.map { it.first }
        val credentials = imported.flatMap { (server, headers) ->
            headers.map { (name, value) -> AndroidBackupSettingCredential(server.id, McpServerCredentialNames.header(name), value) }
        }
        return McpImportBatch(
            AndroidMcpServerCatalog(existing.servers + addedServers),
            credentials,
            issues,
            addedServers.mapTo(mutableSetOf()) { it.id.lowercase() },
        )
    }

    private fun assistantCount(serialized: String): Int = runCatching {
        (Json.parseToJsonElement(serialized).jsonObject["assistantIds"] as? JsonArray)?.size ?: 0
    }.getOrDefault(0)

    private fun assistantIds(serialized: String?): Set<String> = runCatching {
        val root = Json.parseToJsonElement(serialized ?: return@runCatching emptySet()).jsonObject
        (root["assistantIds"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
    }.getOrDefault(emptySet())

    private fun parseAssistantHeaders(element: JsonElement?): List<AssistantCustomHeader>? {
        if (element == null || element === JsonNull) return emptyList()
        val headers = element as? JsonArray ?: return null
        val parsed = headers.map { value ->
            val header = value as? JsonObject ?: return null
            val name = header.string("name")?.takeIf { AssistantHeaderCredentialStore.isValidHeaderName(it) } ?: return null
            val rawValue = header["value"]
            val contents = when {
                rawValue == null || rawValue === JsonNull -> ""
                (rawValue as? JsonPrimitive)?.isString == true -> rawValue.content
                else -> return null
            }
            AssistantCustomHeader(name, contents)
        }
        if (parsed.map { it.name.lowercase() }.distinct().size != parsed.size) return null
        return parsed
    }

    private fun JsonObject.withRedactedCustomHeaders(): JsonObject {
        if ("customHeaders" !in this) return this
        val original = (this["customHeaders"] as? JsonArray).orEmpty()
        val redacted = JsonArray(original.mapIndexed { index, element ->
            val header = element as JsonObject
            JsonObject(header + ("value" to JsonPrimitive("")))
        })
        return JsonObject(this + ("customHeaders" to redacted))
    }

    private fun parseHeaders(element: JsonElement?): List<Pair<String, String>>? {
        if (element == null || element === JsonNull) return emptyList()
        val headers = element as? JsonArray ?: return null
        val result = mutableListOf<Pair<String, String>>()
        headers.forEach { value ->
            val header = value as? JsonObject ?: return null
            val name = header.string("name")?.takeIf(String::isNotBlank) ?: return null
            val contents = header.string("value") ?: return null
            result += name to contents
        }
        return result
    }

    private fun parseCustomBody(element: JsonElement?): JsonObject? {
        if (element == null || element === JsonNull) return JsonObject(emptyMap())
        val fields = element as? JsonArray ?: return null
        val result = linkedMapOf<String, JsonElement>()
        fields.forEach { value ->
            val field = value as? JsonObject ?: return null
            val key = field.string("key")?.takeIf(String::isNotBlank) ?: return null
            val bodyValue = field["value"] ?: return null
            if (result.put(key, bodyValue) != null) return null
        }
        return JsonObject(result)
    }

    private fun safeUnknownFields(source: JsonObject, knownFields: Set<String>): JsonObject = JsonObject(
        source.filterKeys { it !in knownFields && !isSensitiveField(it) }
            .mapValues { (_, value) -> removeSensitiveFields(value) },
    )

    private fun removeSensitiveFields(value: JsonElement): JsonElement = when (value) {
        is JsonObject -> JsonObject(value.filterKeysNotSensitive().mapValues { (_, nested) -> removeSensitiveFields(nested) })
        is JsonArray -> JsonArray(value.map(::removeSensitiveFields))
        else -> value
    }

    private fun JsonObject.filterKeysNotSensitive(): Map<String, JsonElement> = filterKeys { !isSensitiveField(it) }

    private fun isSensitiveField(name: String): Boolean {
        val key = name.lowercase().filter(Char::isLetterOrDigit)
        return listOf("authorization", "credential", "password", "secret", "token", "apikey", "accesskey", "privatekey").any(key::contains)
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.boolean(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

    private fun invalidPlan(issue: String) = AndroidBackupSettingsImportPlan(
        assistantCatalogJson = "{\"assistantIds\":[],\"entries\":{}}",
        providerCatalog = ProviderProfileCatalog(),
        baseAssistantStoreJson = null,
        baseProviderCatalog = ProviderProfileCatalog(),
        credentials = emptyList(),
        preferences = AndroidBackupSharedPreferences(JsonObject(emptyMap())),
        issues = listOf(issue),
        importedAssistantCount = 0,
        importedProviderProfileCount = 0,
        applicable = false,
    )

    private const val EMPTY_PROVIDER_CATALOG = "{\"profiles\":[],\"activeProfileId\":null}"
    private const val EMPTY_ASSISTANT_CATALOG = "{\"assistantIds\":[],\"entries\":{}}"
    private const val ASSISTANT_HEADER_CREDENTIAL_PREFIX = "assistant-header:"
    private val PROVIDER_FIELDS = setOf(
        "type", "id", "name", "baseUrl", "apiKey", "models", "customHeaders", "useResponseApi",
        "includeHistoryReasoning", "chatCompletionsPath", "responsesPath", "vertexAI", "useServiceAccount",
        "useInteractionsApi", "privateKey", "promptCaching", "credential",
    )
    private val MODEL_FIELDS = setOf("id", "modelId", "displayName", "customHeaders", "customBodies", "providerOverwrite")
}
