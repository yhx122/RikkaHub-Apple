package me.rerere.rikkahub.shared.core.provider

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Non-secret provider setup. Credentials are held by [me.rerere.rikkahub.shared.core.security.CredentialVault]. */
@Serializable
data class OpenAiCompatibleProfile(
    val id: String,
    val name: String,
    val baseUrl: String,
    val modelId: String,
    val customHeaders: Map<String, String> = emptyMap(),
)

@Serializable
data class ProviderProfileCatalog(
    val profiles: List<OpenAiCompatibleProfile> = emptyList(),
    val activeProfileId: String? = null,
)

/** Platform preference boundary; only non-secret serialized provider metadata is stored here. */
interface ProviderProfileStore {
    fun read(): String?
    fun write(serializedCatalog: String): Boolean
}

class ProviderProfileRepository(
    private val store: ProviderProfileStore,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    fun load(): ProviderProfileCatalog {
        val stored = store.read() ?: return ProviderProfileCatalog()
        return json.decodeFromString<ProviderProfileCatalog>(stored)
    }

    fun save(catalog: ProviderProfileCatalog): Boolean =
        store.write(json.encodeToString(catalog))
}
