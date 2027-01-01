package me.rerere.rikkahub.shared.core.security.oauth

import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.accept
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.content.TextContent
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
data class OAuthTokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("token_type") val tokenType: String = "Bearer",
    @SerialName("expires_in") val expiresIn: Long? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("id_token") val idToken: String? = null,
    val scope: String? = null,
)

data class AuthorizationUrlRequest(
    val authorizationEndpoint: String,
    val clientId: String,
    val redirectUri: String,
    val pkce: Pkce,
    val state: String,
    val scope: String? = null,
    val resources: List<String> = emptyList(),
    val additionalParameters: Map<String, String> = emptyMap(),
)

data class AuthorizationCodeTokenRequest(
    val tokenEndpoint: String,
    val clientId: String,
    val code: String,
    val codeVerifier: String,
    val redirectUri: String,
    val clientSecret: String? = null,
    val resources: List<String> = emptyList(),
    val additionalParameters: Map<String, String> = emptyMap(),
)

enum class OAuthTokenEncoding { FORM, JSON }

data class RefreshTokenRequest(
    val tokenEndpoint: String,
    val clientId: String,
    val refreshToken: String,
    val clientSecret: String? = null,
    val scope: String? = null,
    val resources: List<String> = emptyList(),
    val additionalParameters: Map<String, String> = emptyMap(),
    val encoding: OAuthTokenEncoding = OAuthTokenEncoding.FORM,
)

class OAuthHttpException(val statusCode: Int) : Exception("OAuth request failed (HTTP $statusCode)")

/** Common OAuth URL and token exchange layer. Browser launch/callback delivery stay platform-owned. */
class OAuthHttpClient(
    private val client: HttpClient,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    fun buildAuthorizationUrl(request: AuthorizationUrlRequest): String {
        require(request.state.isNotBlank()) { "OAuth state is required" }
        val builder = URLBuilder(request.authorizationEndpoint)
        builder.parameters.append("response_type", "code")
        builder.parameters.append("client_id", request.clientId)
        builder.parameters.append("redirect_uri", request.redirectUri)
        builder.parameters.append("code_challenge", request.pkce.challenge)
        builder.parameters.append("code_challenge_method", "S256")
        builder.parameters.append("state", request.state)
        request.scope?.takeIf(String::isNotBlank)?.let { builder.parameters.append("scope", it) }
        request.resources.forEach { builder.parameters.append("resource", it) }
        request.additionalParameters.forEach { (name, value) ->
            if (isAdditionalParameterAllowed(name, AUTHORIZATION_RESERVED_PARAMETERS)) builder.parameters.append(name, value)
        }
        return builder.buildString()
    }

    suspend fun exchangeAuthorizationCode(request: AuthorizationCodeTokenRequest): OAuthTokenResponse {
        val parameters = buildList {
            add("grant_type" to "authorization_code")
            add("code" to request.code)
            add("redirect_uri" to request.redirectUri)
            add("client_id" to request.clientId)
            add("code_verifier" to request.codeVerifier)
            request.clientSecret?.takeIf(String::isNotBlank)?.let { add("client_secret" to it) }
            request.resources.forEach { add("resource" to it) }
            request.additionalParameters.forEach { (name, value) ->
                if (isAdditionalParameterAllowed(name, AUTHORIZATION_CODE_RESERVED_PARAMETERS)) add(name to value)
            }
        }
        return postForm(request.tokenEndpoint, parameters)
    }

    suspend fun refreshToken(request: RefreshTokenRequest): OAuthTokenResponse {
        val parameters = buildList {
            add("grant_type" to "refresh_token")
            add("refresh_token" to request.refreshToken)
            add("client_id" to request.clientId)
            request.clientSecret?.takeIf(String::isNotBlank)?.let { add("client_secret" to it) }
            request.scope?.takeIf(String::isNotBlank)?.let { add("scope" to it) }
            request.resources.forEach { add("resource" to it) }
            request.additionalParameters.forEach { (name, value) ->
                if (isAdditionalParameterAllowed(name, REFRESH_RESERVED_PARAMETERS)) add(name to value)
            }
        }
        return when (request.encoding) {
            OAuthTokenEncoding.FORM -> postForm(request.tokenEndpoint, parameters)
            OAuthTokenEncoding.JSON -> postJson(request.tokenEndpoint, parameters)
        }
    }

    private suspend fun postForm(endpoint: String, parameters: List<Pair<String, String>>): OAuthTokenResponse {
        val encoded = parameters.joinToString("&") { (name, value) ->
            listOf(name, value).joinToString("=") { encodeFormComponent(it) }
        }
        return post(endpoint, ContentType.Application.FormUrlEncoded, encoded)
    }

    private suspend fun postJson(endpoint: String, parameters: List<Pair<String, String>>): OAuthTokenResponse {
        val body = buildJsonObject { parameters.forEach { (name, value) -> put(name, value) } }.toString()
        return post(endpoint, ContentType.Application.Json, body)
    }

    private suspend fun post(endpoint: String, contentType: ContentType, body: String): OAuthTokenResponse {
        val response = client.post(endpoint) {
            contentType(contentType)
            accept(ContentType.Application.Json)
            header(HttpHeaders.CacheControl, "no-store")
            setBody(TextContent(body, contentType))
            timeout { requestTimeoutMillis = 30_000 }
        }
        if (response.status.value !in 200..299) throw OAuthHttpException(response.status.value)
        return runCatching { json.decodeFromString<OAuthTokenResponse>(response.bodyAsText()) }
            .getOrElse { throw OAuthHttpException(response.status.value) }
    }

    private fun encodeFormComponent(value: String): String = URLBuilder().apply {
        parameters.append("value", value)
    }.build().encodedQuery.substringAfter("value=")

    private fun isAdditionalParameterAllowed(name: String, reserved: Set<String>): Boolean =
        reserved.none { it.equals(name, ignoreCase = true) }

    private companion object {
        val AUTHORIZATION_RESERVED_PARAMETERS = setOf(
            "response_type", "client_id", "redirect_uri", "code_challenge", "code_challenge_method", "state",
        )
        val AUTHORIZATION_CODE_RESERVED_PARAMETERS = setOf(
            "grant_type", "code", "redirect_uri", "client_id", "code_verifier", "client_secret",
        )
        val REFRESH_RESERVED_PARAMETERS = setOf("grant_type", "refresh_token", "client_id", "client_secret")
    }
}
