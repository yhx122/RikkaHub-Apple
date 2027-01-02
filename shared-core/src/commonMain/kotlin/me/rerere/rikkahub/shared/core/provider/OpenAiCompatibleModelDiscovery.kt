package me.rerere.rikkahub.shared.core.provider

import io.ktor.client.HttpClient
import io.ktor.client.statement.HttpResponse
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.coroutines.CancellationException
import me.rerere.rikkahub.shared.core.security.CredentialVault
import me.rerere.rikkahub.shared.core.security.oauth.OAuthAccessTokenResolver

data class DiscoveredModel(val id: String, val displayName: String = id)

/** Canonical list endpoint, accepting either a provider base URL or an already-suffixed path. */
internal fun OpenAiCompatibleProfile.modelDiscoveryEndpoint(): String {
    val configuredUrl = baseUrl.trim()
    // Query parameters belong to the configured provider URL and must remain after the
    // endpoint path. Appending /models after a query produces a malformed request URL.
    val queryIndex = configuredUrl.indexOf('?')
    val fragmentIndex = configuredUrl.indexOf('#')
    val hasQuery = queryIndex >= 0 && (fragmentIndex < 0 || queryIndex < fragmentIndex)
    val query = if (hasQuery) configuredUrl.substring(queryIndex).substringBefore('#') else ""
    val base = (if (hasQuery) configuredUrl.substring(0, queryIndex) else configuredUrl)
        .substringBefore('#')
        .trimEnd('/')
    val root = when (protocol) {
        ProviderProtocol.OPENAI, ProviderProtocol.OPENAI_RESPONSES -> base.removeSuffix("/chat/completions").removeSuffix("/responses").removeSuffix("/models")
        ProviderProtocol.ANTHROPIC -> base.removeSuffix("/messages").removeSuffix("/models").removeSuffix("/v1")
        ProviderProtocol.GEMINI -> base.removeSuffix("/models").removeSuffix("/v1beta")
    }.trimEnd('/')
    val suffix = when (protocol) {
        ProviderProtocol.OPENAI, ProviderProtocol.OPENAI_RESPONSES -> "/models"
        ProviderProtocol.ANTHROPIC -> "/v1/models"
        ProviderProtocol.GEMINI -> "/v1beta/models"
    }
    return "$root$suffix$query"
}

enum class ModelDiscoveryProblem { INVALID_RESPONSE, NETWORK_UNAVAILABLE }

/** Content-free error: response bodies, credentials, and provider URLs are never included. */
class ModelDiscoveryException(
    val statusCode: Int? = null,
    val problem: ModelDiscoveryProblem? = null,
) : Exception(
    statusCode?.let { "Model discovery failed (HTTP $it)" }
        ?: if (problem == ModelDiscoveryProblem.NETWORK_UNAVAILABLE) "Provider connection failed"
        else "Provider returned an invalid model list",
)

/** Discovers chat models using the profile's native authentication and pagination rules. */
class OpenAiCompatibleModelDiscovery(
    private val client: HttpClient,
    private val vault: CredentialVault,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    private val oauthTokens = OAuthAccessTokenResolver(client, vault)

    suspend fun discover(profile: OpenAiCompatibleProfile): List<DiscoveredModel> {
        val base = profile.baseUrl.trim().trimEnd('/')
        require(base.startsWith("https://") || base.startsWith("http://")) { "Base URL must use HTTP or HTTPS" }
        val endpoint = profile.modelDiscoveryEndpoint()
        val apiKey = vault.getSecret(profile.id, API_KEY_CREDENTIAL)
        var oauthToken = if (profile.oauth != null) {
            oauthTokens.resolve(profile.id, profile.oauth)
        } else null
        val models = linkedMapOf<String, DiscoveredModel>()
        val seen = mutableSetOf<String>()
        var cursor: String? = null
        do {
            var response = requestPage(profile, endpoint, cursor, oauthToken, apiKey)
            val oauth = profile.oauth
            if (response.status.value == 401 && oauth != null && oauthToken != null) {
                val refreshed = oauthTokens.resolve(profile.id, oauth, rejectedAccessToken = oauthToken)
                    ?.takeIf { it != oauthToken }
                if (refreshed != null) {
                    oauthToken = refreshed
                    response = requestPage(profile, endpoint, cursor, oauthToken, apiKey)
                }
            }
            if (response.status.value !in 200..299) throw ModelDiscoveryException(statusCode = response.status.value)
            val body = response.bodyAsText()
            cursor = try {
                val root = json.parseToJsonElement(body).jsonObject
                val gemini = profile.protocol == ProviderProtocol.GEMINI
                val entries = root[if (gemini) "models" else "data"]?.jsonArray
                    ?: throw IllegalArgumentException("Model list is missing")
                entries.forEach { entry ->
                    val item = runCatching { entry.jsonObject }.getOrNull() ?: return@forEach
                    if (gemini && item["supportedGenerationMethods"]?.jsonArray?.any {
                            it.jsonPrimitive.content == "generateContent"
                        } != true) return@forEach
                    val raw = (item[if (gemini) "name" else "id"] as? JsonPrimitive)?.contentOrNull
                        ?.takeIf(String::isNotBlank) ?: return@forEach
                    val id = if (gemini) raw.removePrefix("models/") else raw.trim()
                    if (id.isBlank()) return@forEach
                    val displayName = when (profile.protocol) {
                        ProviderProtocol.OPENAI, ProviderProtocol.OPENAI_RESPONSES -> id
                        ProviderProtocol.ANTHROPIC -> (item["display_name"] as? JsonPrimitive)?.contentOrNull
                        ProviderProtocol.GEMINI -> (item["displayName"] as? JsonPrimitive)?.contentOrNull
                    }?.takeIf(String::isNotBlank) ?: id
                    models[id] = DiscoveredModel(id, displayName)
                }
                when (profile.protocol) {
                    ProviderProtocol.GEMINI -> root["nextPageToken"]?.jsonPrimitive?.contentOrNull
                    ProviderProtocol.ANTHROPIC -> if (root["has_more"]?.jsonPrimitive?.content == "true")
                        root.getValue("last_id").jsonPrimitive.content else null
                    ProviderProtocol.OPENAI, ProviderProtocol.OPENAI_RESPONSES -> null
                }?.takeIf(String::isNotBlank)?.also { require(seen.size < 100 && seen.add(it)) }
            } catch (_: Exception) {
                throw ModelDiscoveryException(problem = ModelDiscoveryProblem.INVALID_RESPONSE)
            }
        } while (cursor != null)
        return models.values.toList()
    }

    private suspend fun requestPage(
        profile: OpenAiCompatibleProfile,
        endpoint: String,
        cursor: String?,
        oauthToken: String?,
        apiKey: String?,
    ): HttpResponse = try {
        client.get(endpoint) {
            val standardHeaders = mutableListOf<Pair<String, String>>()
            when (profile.protocol) {
                ProviderProtocol.OPENAI, ProviderProtocol.OPENAI_RESPONSES -> (oauthToken ?: apiKey?.takeIf(String::isNotBlank))?.let {
                    standardHeaders += HttpHeaders.Authorization to "Bearer $it"
                }
                ProviderProtocol.ANTHROPIC -> {
                    standardHeaders += "anthropic-version" to "2023-06-01"
                    if (oauthToken != null) standardHeaders += HttpHeaders.Authorization to "Bearer $oauthToken"
                    else apiKey?.takeIf(String::isNotBlank)?.let { standardHeaders += "x-api-key" to it }
                    cursor?.let { parameter("after_id", it) }
                }
                ProviderProtocol.GEMINI -> {
                    if (oauthToken != null) standardHeaders += HttpHeaders.Authorization to "Bearer $oauthToken"
                    else apiKey?.takeIf(String::isNotBlank)?.let { standardHeaders += "x-goog-api-key" to it }
                    parameter("pageSize", "100")
                    cursor?.let { parameter("pageToken", it) }
                }
            }
            val customHeaders = profile.customHeaderNames.mapNotNull { name ->
                vault.getSecret(profile.id, "header:$name")?.let { name to it }
            }
            mergeRequestHeaders(standardHeaders, customHeaders).forEach { (name, value) -> header(name, value) }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        throw ModelDiscoveryException(problem = ModelDiscoveryProblem.NETWORK_UNAVAILABLE)
    }

    companion object {
        const val API_KEY_CREDENTIAL = "apiKey"
    }
}
