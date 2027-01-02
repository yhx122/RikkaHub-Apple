package me.rerere.rikkahub.shared.core.migration

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.rerere.rikkahub.shared.core.assistant.AssistantProfileStore
import me.rerere.rikkahub.shared.core.provider.ProviderProfileRepository
import me.rerere.rikkahub.shared.core.provider.ProviderProfileStore
import me.rerere.rikkahub.shared.core.security.CredentialVault

class AndroidBackupSettingsImportAdapterTest {
    @Test
    fun selectedAssistantIdMatchesImportedUuidRegardlessOfCase() {
        val assistantId = "11111111-1111-1111-1111-111111111111"
        val plan = AndroidBackupSettingsImportAdapter.prepare(
            decodeSettings(
                """{"assistantId":"${assistantId.uppercase()}","assistants":[{"id":"$assistantId","name":"Imported"}]}""".encodeToByteArray(),
            ),
            assistantStore = MemoryAssistantStore(),
            providerRepository = ProviderProfileRepository(MemoryProviderStore()),
        )

        val catalog = Json.parseToJsonElement(plan.assistantCatalogJson).jsonObject
        assertEquals(assistantId, catalog["activeAssistantId"]?.jsonPrimitive?.content)
    }

    @Test
    fun preservesGlobalModelPreferencesVerbatimForHostRestore() {
        val plan = AndroidBackupSettingsImportAdapter.prepare(
            decodeSettings(
                """{
                    "chatModelId":"chat-model-uuid",
                    "fastModelId":"fast-model-uuid",
                    "fastModelReasoningLevel":"HIGH",
                    "memoryModelId":"memory-model-uuid",
                    "memoryModelReasoningLevel":"LOW",
                    "imageGenerationModelId":"image-model-uuid",
                    "translateModeId":"translate-mode-uuid",
                    "ocrModelId":"ocr-model-uuid",
                    "favoriteModels":["chat-model-uuid","fast-model-uuid"]
                }""".encodeToByteArray(),
            ),
            assistantStore = MemoryAssistantStore(),
            providerRepository = ProviderProfileRepository(MemoryProviderStore()),
        )

        assertEquals(
            Json.parseToJsonElement(
                """{"chatModelId":"chat-model-uuid","fastModelId":"fast-model-uuid","fastModelReasoningLevel":"HIGH","memoryModelId":"memory-model-uuid","memoryModelReasoningLevel":"LOW","imageGenerationModelId":"image-model-uuid","translateModeId":"translate-mode-uuid","ocrModelId":"ocr-model-uuid","favoriteModels":["chat-model-uuid","fast-model-uuid"]}""",
            ).jsonObject,
            plan.preferences.values,
        )
    }

    @Test
    fun importsRawAssistantAndCompatibleProviderWhileSecretsGoOnlyToVault() {
        val assistants = MemoryAssistantStore()
        val providers = MemoryProviderStore()
        val vault = MemoryVault()
        val plan = AndroidBackupSettingsImportAdapter.prepare(
            decodeSettings(
                """{
                    "assistantId":"11111111-1111-1111-1111-111111111111",
                    "assistants":[{"id":"11111111-1111-1111-1111-111111111111","name":"Writer","enabledSkills":["research"],"futureField":{"keep":true}}],
                    "providers":[{"type":"openai","id":"22222222-2222-2222-2222-222222222222","name":"Work","baseUrl":"https://example.test/v1","apiKey":"provider-secret","futureProvider":{"keep":true,"nested":{"hint":"retain","token":"drop-provider-token"}},"models":[{"id":"33333333-3333-3333-3333-333333333333","modelId":"model-v1","displayName":"Model","futureModel":{"keep":"yes","apiKey":"drop-model-key"}}],"customHeaders":[{"name":"Authorization","value":"Bearer header-secret"}]}],
                    "dynamicColor":false,"themeId":"night","ocrPrompt":"Read all visible text","defaultTTSPlaybackSpeed":1.25,"webServerAccessPassword":"must-not-import"
                }""".encodeToByteArray(),
            ),
            assistantStore = assistants,
            providerRepository = ProviderProfileRepository(providers),
        )

        assertEquals(1, plan.providerCatalog.profiles.size)
        assertEquals(setOf("Authorization"), plan.providerCatalog.profiles.single().customHeaderNames.toSet())
        assertEquals(setOf("dynamicColor", "themeId", "ocrPrompt", "defaultTTSPlaybackSpeed"), plan.preferences.values.keys)
        assertEquals("Read all visible text", plan.preferences.values.getValue("ocrPrompt").jsonPrimitive.content)
        assertEquals("1.25", plan.preferences.values.getValue("defaultTTSPlaybackSpeed").jsonPrimitive.content)
        assertFalse(plan.preferences.values.toString().contains("must-not-import"))
        assertFalse(plan.toString().contains("provider-secret"))
        assertFalse(plan.toString().contains("header-secret"))
        val unknownFields = plan.providerCatalog.profiles.single().androidBackupUnknownFields
        assertTrue(unknownFields.toString().contains("futureProvider"))
        assertTrue(unknownFields.toString().contains("futureModel"))
        assertTrue(unknownFields.toString().contains("retain"))
        assertFalse(unknownFields.toString().contains("drop-provider-token"))
        assertFalse(unknownFields.toString().contains("drop-model-key"))

        val applied = AndroidBackupSettingsImportAdapter.apply(
            plan, assistants, providers, ProviderProfileRepository(providers), vault,
        )
        assertIs<AndroidBackupSettingsApplyResult.Applied>(applied)
        val profileId = plan.providerCatalog.profiles.single().id
        assertEquals("provider-secret", vault.getSecret(profileId, "apiKey"))
        assertEquals("Bearer header-secret", vault.getSecret(profileId, "header:Authorization"))
        assertFalse(providers.serialized.orEmpty().contains("provider-secret"))
        assertFalse(providers.serialized.orEmpty().contains("header-secret"))
        val persistedUnknownFields = ProviderProfileRepository(providers).load().profiles.single().androidBackupUnknownFields
        assertEquals(unknownFields, persistedUnknownFields)
        assertTrue(providers.serialized.orEmpty().contains("futureProvider"))
        assertTrue(providers.serialized.orEmpty().contains("futureModel"))
        assertFalse(providers.serialized.orEmpty().contains("drop-provider-token"))
        assertFalse(providers.serialized.orEmpty().contains("drop-model-key"))
        assertTrue(assistants.serialized.orEmpty().contains("futureField"))
        assertTrue(assistants.serialized.orEmpty().contains("research"))
    }

    @Test
    fun importsAssistantHeaderSecretsIntoVaultAndSkipsAccountTokens() {
        val assistants = MemoryAssistantStore()
        val providers = MemoryProviderStore()
        val vault = MemoryVault()
        val plan = AndroidBackupSettingsImportAdapter.prepare(
            decodeSettings(
                """{
                    "assistants":[{"id":"11111111-1111-1111-1111-111111111111","customHeaders":[{"name":"Authorization","value":"Bearer secret","futureHeader":{"keep":true}}]}],
                    "providers":[{"type":"chatgpt","id":"22222222-2222-2222-2222-222222222222","credential":{"accessToken":"token-secret"}}]
                }""".encodeToByteArray(),
            ),
            assistantStore = assistants,
            providerRepository = ProviderProfileRepository(providers),
        )

        assertTrue(plan.issues.any { "account tokens" in it })
        assertEquals(1, plan.importedAssistantCount)
        assertEquals(1, plan.credentials.size)
        assertFalse(plan.assistantCatalogJson.contains("Bearer secret"))
        assertTrue(plan.assistantCatalogJson.contains("futureHeader"))
        assertFalse(plan.toString().contains("token-secret"))

        val applied = AndroidBackupSettingsImportAdapter.apply(
            plan, assistants, providers, ProviderProfileRepository(providers), vault,
        )
        assertIs<AndroidBackupSettingsApplyResult.Applied>(applied)
        assertEquals(
            "Bearer secret",
            vault.getSecret("11111111-1111-1111-1111-111111111111", "assistant-header:authorization"),
        )
        assertFalse(assistants.serialized.orEmpty().contains("Bearer secret"))
    }

    @Test
    fun prepareMigratesLegacyAssistantAndProviderBeforeMappingCredentialsAndPreferences() {
        val plan = AndroidBackupSettingsImportAdapter.prepare(
            decodeSettings(
                """{
                    "assistantId":"11111111-1111-1111-1111-111111111111",
                    "assistants":[{"id":"11111111-1111-1111-1111-111111111111","allowConversationPromptInjection":true,"modeInjectionIds":["legacy"],"lorebookIds":["legacy"],"quickMessages":[{"title":"hello","content":"world"}]}],
                    "quickMessages":[],
                    "providers":[{"type":"openai","id":"22222222-2222-2222-2222-222222222222","name":"Old provider","baseUrl":"https://example.test/v1","apiKey":"old-secret","balanceOption":{"enabled":true,"apiPath":"/credits","resultPath":"total"},"models":[{"id":"33333333-3333-3333-3333-333333333333","modelId":"legacy-model"}]}],
                    "dynamicColor":false
                }""".encodeToByteArray(),
            ),
            MemoryAssistantStore(),
            ProviderProfileRepository(MemoryProviderStore()),
        )

        val assistantCatalog = Json.parseToJsonElement(plan.assistantCatalogJson).jsonObject
        val assistantId = assistantCatalog.getValue("assistantIds").jsonArray.single().jsonPrimitive.content
        val importedAssistant = assistantCatalog.getValue("entries").jsonObject.getValue(assistantId)
            .jsonObject.getValue("assistant").jsonObject
        assertFalse("allowConversationPromptInjection" in importedAssistant)
        assertTrue(importedAssistant.getValue("modeInjectionIds").jsonArray.isEmpty())
        assertTrue(importedAssistant.getValue("lorebookIds").jsonArray.isEmpty())
        val quickMessageId = importedAssistant.getValue("quickMessageIds").jsonArray.single().jsonPrimitive.content
        val globalQuickMessage = plan.preferences.values.getValue("quickMessages").jsonArray.single().jsonObject
        assertEquals(quickMessageId, globalQuickMessage.getValue("id").jsonPrimitive.content)
        assertEquals("https://example.test/v1", plan.providerCatalog.profiles.single().baseUrl)
        assertEquals("old-secret", plan.credentials.single { it.credentialName == "apiKey" }.value)
        assertFalse(plan.preferences.values.toString().contains("old-secret"))
    }

    @Test
    fun duplicateArchivePreviewCannotOverwriteSettingsOrVaultCredentials() {
        val assistants = MemoryAssistantStore()
        val providers = MemoryProviderStore()
        val vault = MemoryVault()
        val backup = decodeSettings(
            """{"assistantId":"11111111-1111-1111-1111-111111111111","assistants":[{"id":"11111111-1111-1111-1111-111111111111","name":"Imported"}],"providers":[{"type":"openai","id":"22222222-2222-2222-2222-222222222222","name":"Primary","baseUrl":"https://example.test/v1","apiKey":"source-key","models":[{"id":"33333333-3333-3333-3333-333333333333","modelId":"model"}]}]}""".encodeToByteArray(),
        )
        val reviewedTwiceBeforeApplying = AndroidBackupSettingsImportAdapter.prepare(
            backup, assistants, ProviderProfileRepository(providers),
        )
        val firstReview = AndroidBackupSettingsImportAdapter.prepare(backup, assistants, ProviderProfileRepository(providers))
        val firstApplied = AndroidBackupSettingsImportAdapter.apply(
            firstReview, assistants, providers, ProviderProfileRepository(providers), vault,
        )
        assertIs<AndroidBackupSettingsApplyResult.Applied>(firstApplied)
        val profileId = firstReview.providerCatalog.profiles.single().id
        assertEquals("source-key", vault.getSecret(profileId, "apiKey"))
        val assistantBeforeStaleApply = assistants.serialized
        val providerBeforeStaleApply = providers.serialized

        val staleApply = AndroidBackupSettingsImportAdapter.apply(
            reviewedTwiceBeforeApplying, assistants, providers, ProviderProfileRepository(providers), vault,
        )
        assertIs<AndroidBackupSettingsApplyResult.Failed>(staleApply)
        assertTrue(staleApply.issue.contains("changed after this preview"))
        assertEquals(assistantBeforeStaleApply, assistants.serialized)
        assertEquals(providerBeforeStaleApply, providers.serialized)
        assertEquals("source-key", vault.getSecret(profileId, "apiKey"))

        val repeatedImport = AndroidBackupSettingsImportAdapter.prepare(backup, assistants, ProviderProfileRepository(providers))
        assertEquals(0, repeatedImport.importedAssistantCount)
        assertEquals(0, repeatedImport.importedProviderProfileCount)
        assertTrue(repeatedImport.credentials.isEmpty())
        assertTrue(repeatedImport.issues.any { "already exists" in it })
        val noOverwrite = AndroidBackupSettingsImportAdapter.apply(
            repeatedImport, assistants, providers, ProviderProfileRepository(providers), vault,
        )
        assertIs<AndroidBackupSettingsApplyResult.Applied>(noOverwrite)
        assertEquals(0, noOverwrite.storedCredentials)
        assertEquals("source-key", vault.getSecret(profileId, "apiKey"))
    }

    @Test
    fun rollsBackPreviouslyWrittenVaultEntriesWhenSecureWriteFails() {
        val assistants = MemoryAssistantStore()
        val providers = MemoryProviderStore()
        val vault = MemoryVault(failOnWrite = 2)
        val plan = AndroidBackupSettingsImportAdapter.prepare(
            decodeSettings(
                """{"providers":[{"type":"openai","id":"22222222-2222-2222-2222-222222222222","name":"Work","baseUrl":"https://example.test/v1","apiKey":"key","customHeaders":[{"name":"X-Key","value":"header"}],"models":[{"id":"33333333-3333-3333-3333-333333333333","modelId":"model"}]}]}""".encodeToByteArray(),
            ),
            assistants,
            ProviderProfileRepository(providers),
        )

        val applied = AndroidBackupSettingsImportAdapter.apply(
            plan, assistants, providers, ProviderProfileRepository(providers), vault,
        )
        assertIs<AndroidBackupSettingsApplyResult.Failed>(applied)
        assertFalse(applied.rollbackFailed)
        assertTrue(vault.values.isEmpty())
        assertNull(providers.serialized)
        assertNull(assistants.serialized)
    }

    @Test
    fun mcpImportSkipsDuplicateIdsAndCaseInsensitiveHeaderNamesWithoutMisassigningSecrets() {
        val assistants = MemoryAssistantStore()
        val providers = MemoryProviderStore()
        val mcpStore = MemoryMcpServerCatalogStore()
        val mcpRepository = AndroidMcpServerCatalogRepository(mcpStore)
        val vault = MemoryVault()
        val plan = AndroidBackupSettingsImportAdapter.prepare(
            decodeSettings(
                """{
                    "mcpServers":[
                        {"type":"sse","id":"duplicate","url":"https://mcp.example/a","commonOptions":{"headers":[["Authorization","first-secret"]]}},
                        {"type":"sse","id":"DUPLICATE","url":"https://mcp.example/b","commonOptions":{"headers":[["Authorization","second-secret"]]}},
                        {"type":"streamable_http","id":"duplicate-header","url":"https://mcp.example/c","commonOptions":{"headers":[["X-Tenant","first-value"],["x-tenant","second-value"]]}},
                        {"type":"streamable_http","id":"safe","url":"https://mcp.example/d","commonOptions":{"headers":[["Authorization","safe-secret"],["X-Tenant","acme"]]}}
                    ]
                }""".encodeToByteArray(),
            ),
            assistants,
            ProviderProfileRepository(providers),
            mcpRepository,
        )

        assertEquals(listOf("safe"), plan.mcpServerCatalog?.servers?.map(AndroidMcpServerConfigRecord::id))
        assertEquals(1, plan.importedMcpServerCount)
        assertEquals(setOf("header:authorization", "header:x-tenant"), plan.credentials.map(AndroidBackupSettingCredential::credentialName).toSet())
        assertTrue(plan.issues.any { "duplicate MCP server ID" in it })
        assertTrue(plan.issues.any { "invalid or duplicate header names" in it })
        assertFalse(plan.toString().contains("safe-secret"))
        assertFalse(plan.toString().contains("first-secret"))
        assertFalse(plan.toString().contains("second-secret"))

        val applied = AndroidBackupSettingsImportAdapter.apply(
            plan,
            assistants,
            providers,
            ProviderProfileRepository(providers),
            vault,
            mcpRepository,
        )
        assertIs<AndroidBackupSettingsApplyResult.Applied>(applied)
        assertEquals("safe-secret", vault.getSecret("safe", "header:authorization"))
        assertEquals("acme", vault.getSecret("safe", "header:x-tenant"))
        assertNull(vault.getSecret("duplicate", "header:authorization"))
        assertNull(vault.getSecret("duplicate-header", "header:x-tenant"))
        assertEquals(listOf("safe"), mcpRepository.list().map(AndroidMcpServerConfigRecord::id))
    }

    @Test
    fun mcpImportRefusesToOverwriteAnExistingOrphanedVaultCredential() {
        val assistants = MemoryAssistantStore()
        val providers = MemoryProviderStore()
        val mcpRepository = AndroidMcpServerCatalogRepository(MemoryMcpServerCatalogStore())
        val vault = MemoryVault().also { it.values["orphan" to "header:authorization"] = "existing-secret" }
        val plan = AndroidBackupSettingsImportAdapter.prepare(
            decodeSettings(
                """{"mcpServers":[{"type":"sse","id":"orphan","url":"https://mcp.example/rpc","commonOptions":{"headers":[["Authorization","incoming-secret"]]}}]}""".encodeToByteArray(),
            ),
            assistants,
            ProviderProfileRepository(providers),
            mcpRepository,
        )

        val applied = AndroidBackupSettingsImportAdapter.apply(
            plan,
            assistants,
            providers,
            ProviderProfileRepository(providers),
            vault,
            mcpRepository,
        )

        assertIs<AndroidBackupSettingsApplyResult.Failed>(applied)
        assertFalse(applied.rollbackFailed)
        assertTrue(applied.issue.contains("nothing was overwritten"))
        assertEquals("existing-secret", vault.getSecret("orphan", "header:authorization"))
        assertTrue(mcpRepository.list().isEmpty())
    }

    @Test
    fun mcpCatalogWriteFailureRollsBackImportedHeadersAndOtherCatalogs() {
        val assistants = MemoryAssistantStore()
        val providers = MemoryProviderStore()
        val mcpRepository = AndroidMcpServerCatalogRepository(MemoryMcpServerCatalogStore(writeResults = mutableListOf(false, true)))
        val vault = MemoryVault()
        val plan = AndroidBackupSettingsImportAdapter.prepare(
            decodeSettings(
                """{"mcpServers":[{"type":"sse","id":"rollback","url":"https://mcp.example/rpc","commonOptions":{"headers":[["Authorization","rollback-secret"]]}}]}""".encodeToByteArray(),
            ),
            assistants,
            ProviderProfileRepository(providers),
            mcpRepository,
        )

        val applied = AndroidBackupSettingsImportAdapter.apply(
            plan,
            assistants,
            providers,
            ProviderProfileRepository(providers),
            vault,
            mcpRepository,
        )

        assertIs<AndroidBackupSettingsApplyResult.Failed>(applied)
        assertFalse(applied.rollbackFailed)
        assertTrue(vault.values.isEmpty())
        assertTrue(mcpRepository.list().isEmpty())
        assertTrue(assistants.serialized.orEmpty().contains("assistantIds"))
    }

    private fun decodeSettings(bytes: ByteArray): AndroidBackupSettingsDocument =
        (AndroidBackupSettingsJsonDecoder.decode(bytes) as AndroidBackupSettingsDecodeResult.Valid).document

    private class MemoryAssistantStore : AssistantProfileStore {
        var serialized: String? = null
        override fun read() = serialized
        override fun write(serializedCatalog: String): Boolean { serialized = serializedCatalog; return true }
    }

    private class MemoryProviderStore : ProviderProfileStore {
        var serialized: String? = null
        override fun read() = serialized
        override fun write(serializedCatalog: String): Boolean { serialized = serializedCatalog; return true }
    }

    private class MemoryMcpServerCatalogStore(
        private val writeResults: MutableList<Boolean> = mutableListOf(),
    ) : AndroidMcpServerCatalogStore {
        var serialized: String? = null
        override fun read() = serialized
        override fun write(serializedCatalog: String): Boolean {
            val result = if (writeResults.isEmpty()) true else writeResults.removeAt(0)
            if (result) serialized = serializedCatalog
            return result
        }
    }

    private class MemoryVault(private val failOnWrite: Int? = null) : CredentialVault {
        val values = mutableMapOf<Pair<String, String>, String>()
        private var writes = 0
        override fun getSecret(providerId: String, credentialName: String) = values[providerId to credentialName]
        override fun setSecret(providerId: String, credentialName: String, value: String): Boolean {
            writes++
            if (writes == failOnWrite) return false
            values[providerId to credentialName] = value
            return true
        }
        override fun removeSecret(providerId: String, credentialName: String): Boolean {
            values.remove(providerId to credentialName)
            return true
        }
    }
}
