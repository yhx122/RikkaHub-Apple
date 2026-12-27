package me.rerere.rikkahub.shared.core.provider

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import io.ktor.http.URLProtocol
import io.ktor.http.Url

/** Non-secret provider setup. Credentials are held by [me.rerere.rikkahub.shared.core.security.CredentialVault]. */
@Serializable
enum class ProviderProtocol { OPENAI, ANTHROPIC, GEMINI }

@Serializable
data class OpenAiCompatibleProfile(
    val id: String,
    val name: String,
    val baseUrl: String,
    val modelId: String,
    val customHeaderNames: List<String> = emptyList(),
    val protocol: ProviderProtocol = ProviderProtocol.OPENAI,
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
        val catalog = json.decodeFromString<ProviderProfileCatalog>(stored)
        require(catalog.profiles.all(::isValidProfile)) { "Provider profile metadata is invalid." }
        require(catalog.profiles.map { it.id }.distinct().size == catalog.profiles.size) { "Provider profile IDs must be unique." }
        require(catalog.activeProfileId == null || catalog.profiles.any { it.id == catalog.activeProfileId }) {
            "Active provider profile does not exist."
        }
        return catalog
    }

    fun save(catalog: ProviderProfileCatalog): Boolean {
        if (catalog.profiles.any { !isValidProfile(it) }) return false
        if (catalog.profiles.map { it.id }.distinct().size != catalog.profiles.size) return false
        if (catalog.activeProfileId != null && catalog.profiles.none { it.id == catalog.activeProfileId }) return false
        return store.write(json.encodeToString(catalog))
    }

    private fun isValidProfile(profile: OpenAiCompatibleProfile): Boolean =
        profile.id.isNotBlank() && profile.name.isNotBlank() && profile.modelId.isNotBlank() &&
            isSafeBaseUrl(profile.baseUrl) && profile.customHeaderNames.all(::isValidHeaderName) &&
            profile.customHeaderNames.map { it.lowercase() }.distinct().size == profile.customHeaderNames.size

    /** RFC 9110 field-name token; persisted names later receive secret values from the credential vault. */
    private fun isValidHeaderName(value: String): Boolean = value.isNotEmpty() && value.all { character ->
        character in 'A'..'Z' || character in 'a'..'z' || character in '0'..'9' ||
            character in "!#$%&'*+-.^_`|~"
    }

    fun isSafeBaseUrl(value: String): Boolean = runCatching {
        val baseUrl = value.trim()
        val rawAuthority = baseUrl.substringAfter("://", "")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
        val url = Url(baseUrl)
        val host = url.host
        (url.protocol == URLProtocol.HTTPS || url.protocol == URLProtocol.HTTP) &&
            rawAuthority.isNotBlank() && !host.isNullOrBlank() &&
            url.user.isNullOrEmpty() && url.password.isNullOrEmpty() &&
            url.parameters.isEmpty() && url.fragment.isEmpty()
    }.getOrDefault(false)

}
