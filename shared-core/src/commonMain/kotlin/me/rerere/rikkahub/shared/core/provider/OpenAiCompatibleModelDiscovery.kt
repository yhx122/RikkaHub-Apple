package me.rerere.rikkahub.shared.core.provider

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.rerere.rikkahub.shared.core.security.CredentialVault

data class DiscoveredModel(val id: String, val displayName: String = id)

enum class ModelDiscoveryProblem { INVALID_RESPONSE }

/** Content-free error: response bodies, credentials, and provider URLs are never included. */
class ModelDiscoveryException(
    val statusCode: Int? = null,
    val problem: ModelDiscoveryProblem? = null,
) : Exception(
    statusCode?.let { "Model discovery failed (HTTP $it)" } ?: "Provider returned an invalid model list",
)

/** Fetches the OpenAI-compatible `/models` endpoint using secrets held by the platform vault. */
class OpenAiCompatibleModelDiscovery(
    private val client: HttpClient,
    private val vault: CredentialVault,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    suspend fun discover(profile: OpenAiCompatibleProfile): List<DiscoveredModel> {
        val base = profile.baseUrl.trim().trimEnd('/')
        require(base.startsWith("https://") || base.startsWith("http://")) { "Base URL must use HTTP or HTTPS" }
        val endpoint = when {
            base.endsWith("/models") -> base
            base.endsWith("/chat/completions") -> base.removeSuffix("/chat/completions") + "/models"
            else -> "$base/models"
        }
        val apiKey = vault.getSecret(profile.id, API_KEY_CREDENTIAL)
        val response = client.get(endpoint) {
            apiKey?.takeIf(String::isNotBlank)?.let { header(HttpHeaders.Authorization, "Bearer $it") }
            profile.customHeaderNames.forEach { name ->
                vault.getSecret(profile.id, "header:$name")?.let { value -> header(name, value) }
            }
        }
        if (response.status.value !in 200..299) throw ModelDiscoveryException(statusCode = response.status.value)
        val body = response.bodyAsText()
        return try {
            val root = json.parseToJsonElement(body).jsonObject
            root.getValue("data").jsonArray.mapNotNull { entry ->
                val item = entry.jsonObject
                val id = item["id"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)
                id?.let { DiscoveredModel(id = it, displayName = item["name"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: it) }
            }
        } catch (_: Exception) {
            throw ModelDiscoveryException(problem = ModelDiscoveryProblem.INVALID_RESPONSE)
        }
    }

    companion object {
        const val API_KEY_CREDENTIAL = "apiKey"
    }
}
