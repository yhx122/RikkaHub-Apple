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
    fun importsRawAssistantAndCompatibleProviderWhileSecretsGoOnlyToVault() {
        val assistants = MemoryAssistantStore()
        val providers = MemoryProviderStore()
        val vault = MemoryVault()
        val plan = AndroidBackupSettingsImportAdapter.prepare(
            decodeSettings(
                """{
                    "assistantId":"11111111-1111-1111-1111-111111111111",
                    "assistants":[{"id":"11111111-1111-1111-1111-111111111111","name":"Writer","enabledSkills":["research"],"futureField":{"keep":true}}],
                    "providers":[{"type":"openai","id":"22222222-2222-2222-2222-222222222222","name":"Work","baseUrl":"https://example.test/v1","apiKey":"provider-secret","models":[{"id":"33333333-3333-3333-3333-333333333333","modelId":"model-v1","displayName":"Model"}],"customHeaders":[{"name":"Authorization","value":"Bearer header-secret"}]}],
                    "dynamicColor":false,"themeId":"night","webServerAccessPassword":"must-not-import"
                }""".encodeToByteArray(),
            ),
            assistantStore = assistants,
            providerRepository = ProviderProfileRepository(providers),
        )

        assertEquals(1, plan.providerCatalog.profiles.size)
        assertEquals(setOf("Authorization"), plan.providerCatalog.profiles.single().customHeaderNames.toSet())
        assertEquals(setOf("dynamicColor", "themeId"), plan.preferences.values.keys)
        assertFalse(plan.preferences.values.toString().contains("must-not-import"))
        assertFalse(plan.toString().contains("provider-secret"))
        assertFalse(plan.toString().contains("header-secret"))

        val applied = AndroidBackupSettingsImportAdapter.apply(
            plan, assistants, providers, ProviderProfileRepository(providers), vault,
        )
        assertIs<AndroidBackupSettingsApplyResult.Applied>(applied)
        val profileId = plan.providerCatalog.profiles.single().id
        assertEquals("provider-secret", vault.getSecret(profileId, "apiKey"))
        assertEquals("Bearer header-secret", vault.getSecret(profileId, "header:Authorization"))
        assertFalse(providers.serialized.orEmpty().contains("provider-secret"))
        assertFalse(providers.serialized.orEmpty().contains("header-secret"))
        assertTrue(assistants.serialized.orEmpty().contains("futureField"))
        assertTrue(assistants.serialized.orEmpty().contains("research"))
    }

    @Test
    fun reportsAccountTokensAndSkipsAssistantHeadersThatCannotUseVault() {
        val plan = AndroidBackupSettingsImportAdapter.prepare(
            decodeSettings(
                """{
                    "assistants":[{"id":"11111111-1111-1111-1111-111111111111","customHeaders":[{"name":"Authorization","value":"Bearer secret"}]}],
                    "providers":[{"type":"chatgpt","id":"22222222-2222-2222-2222-222222222222","credential":{"accessToken":"token-secret"}}]
                }""".encodeToByteArray(),
            ),
            assistantStore = MemoryAssistantStore(),
            providerRepository = ProviderProfileRepository(MemoryProviderStore()),
        )

        assertTrue(plan.issues.any { "Apple assistant-vault mapping" in it })
        assertTrue(plan.issues.any { "account tokens" in it })
        assertTrue(plan.credentials.isEmpty())
        assertFalse(plan.toString().contains("token-secret"))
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
