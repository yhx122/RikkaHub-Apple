package me.rerere.rikkahub.shared.core.security.oauth

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
/** Provider parameters needed to create one authorization transaction. */
data class OAuthFlowRequest(
    val providerId: String,
    val authorizationEndpoint: String,
    val tokenEndpoint: String,
    val clientId: String,
    val redirectUri: String,
    val scope: String? = null,
    val clientSecret: String? = null,
    val resources: List<String> = emptyList(),
    val additionalParameters: Map<String, String> = emptyMap(),
)

/** Platform adapter persists credentials in Keychain/Keystore; common code never stores them itself. */
fun interface OAuthCredentialStore {
    suspend fun save(providerId: String, token: OAuthTokenResponse): Boolean
}

sealed interface OAuthFlowResult {
    data object Cancelled : OAuthFlowResult
    data object Stored : OAuthFlowResult
    data object StateMismatch : OAuthFlowResult
    data object ProviderRejected : OAuthFlowResult
    data object InvalidCallback : OAuthFlowResult
    data object TokenExchangeFailed : OAuthFlowResult
    data object SecureStoreFailed : OAuthFlowResult
}

class OAuthFlowCoordinator(
    private val crypto: OAuthPkceCrypto,
    private val http: OAuthHttpClient,
    private val credentialStore: OAuthCredentialStore,
) {
    fun begin(request: OAuthFlowRequest): OAuthFlowSession {
        require(request.providerId.isNotBlank()) { "Provider ID is required" }
        val pkce = generatePkce(crypto)
        val state = generateOAuthState(crypto)
        val authorizationUrl = http.buildAuthorizationUrl(
            AuthorizationUrlRequest(
                authorizationEndpoint = request.authorizationEndpoint,
                clientId = request.clientId,
                redirectUri = request.redirectUri,
                pkce = pkce,
                state = state,
                scope = request.scope,
                resources = request.resources,
                additionalParameters = request.additionalParameters,
            ),
        )
        return OAuthFlowSession(request, authorizationUrl, state, pkce.verifier, http, credentialStore)
    }

    /** Rebuilds a one-shot session from a Keychain payload after the app process was terminated. */
    internal fun restorePendingSession(payload: String, nowMillis: Long, lifetimeMillis: Long): OAuthFlowSession? =
        runCatching {
            val root = Json.parseToJsonElement(payload).jsonObject
            require(root.requiredInt("version") == PENDING_OAUTH_SNAPSHOT_VERSION)
            val createdAtMillis = root.requiredLong("createdAtMillis")
            require(nowMillis >= createdAtMillis && nowMillis - createdAtMillis < lifetimeMillis)
            val requestObject = root.getValue("request").jsonObject
            val request = OAuthFlowRequest(
                providerId = requestObject.requiredString("providerId").also { require(it.isNotBlank()) },
                authorizationEndpoint = requestObject.requiredString("authorizationEndpoint"),
                tokenEndpoint = requestObject.requiredString("tokenEndpoint"),
                clientId = requestObject.requiredString("clientId"),
                redirectUri = requestObject.requiredString("redirectUri"),
                scope = requestObject.optionalString("scope"),
                clientSecret = requestObject.optionalString("clientSecret"),
                resources = requestObject.getValue("resources").jsonArray.map { it.jsonPrimitive.content },
                additionalParameters = requestObject.getValue("additionalParameters").jsonObject.mapValues { (_, value) ->
                    value.jsonPrimitive.content
                },
            )
            val expectedState = root.requiredString("state").also { require(it.isNotBlank()) }
            val codeVerifier = root.requiredString("codeVerifier")
            // Validate verifier shape before it can reach the token endpoint.
            pkceS256Challenge(codeVerifier, crypto)
            OAuthFlowSession(
                request = request,
                authorizationUrl = root.requiredString("authorizationUrl"),
                expectedState = expectedState,
                codeVerifier = codeVerifier,
                http = http,
                credentialStore = credentialStore,
            )
        }.getOrNull()
}

/** One-shot transaction returned to a platform browser/deep-link adapter. */
class OAuthFlowSession internal constructor(
    private val request: OAuthFlowRequest,
    val authorizationUrl: String,
    private val expectedState: String,
    private val codeVerifier: String,
    private val http: OAuthHttpClient,
    private val credentialStore: OAuthCredentialStore,
) {
    private var completed = false

    internal fun pendingSnapshot(createdAtMillis: Long): String = buildJsonObject {
        put("version", PENDING_OAUTH_SNAPSHOT_VERSION)
        put("createdAtMillis", createdAtMillis)
        put("authorizationUrl", authorizationUrl)
        put("state", expectedState)
        put("codeVerifier", codeVerifier)
        putJsonObject("request") {
            put("providerId", request.providerId)
            put("authorizationEndpoint", request.authorizationEndpoint)
            put("tokenEndpoint", request.tokenEndpoint)
            put("clientId", request.clientId)
            put("redirectUri", request.redirectUri)
            request.scope?.let { put("scope", it) }
            request.clientSecret?.let { put("clientSecret", it) }
            putJsonArray("resources") { request.resources.forEach { add(JsonPrimitive(it)) } }
            putJsonObject("additionalParameters") {
                request.additionalParameters.forEach { (name, value) -> put(name, value) }
            }
        }
    }.toString()

    suspend fun complete(callbackUri: String): OAuthFlowResult {
        if (completed) return OAuthFlowResult.InvalidCallback
        completed = true
        return when (val callback = parseOAuthCallback(request.redirectUri, callbackUri, expectedState)) {
            is OAuthCallbackResult.Authorized -> {
                val token = try {
                    http.exchangeAuthorizationCode(
                        AuthorizationCodeTokenRequest(
                            tokenEndpoint = request.tokenEndpoint,
                            clientId = request.clientId,
                            code = callback.code,
                            codeVerifier = codeVerifier,
                            redirectUri = request.redirectUri,
                            clientSecret = request.clientSecret,
                            resources = request.resources,
                            additionalParameters = request.additionalParameters,
                        ),
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    return OAuthFlowResult.TokenExchangeFailed
                }
                if (credentialStore.save(request.providerId, token)) OAuthFlowResult.Stored
                else OAuthFlowResult.SecureStoreFailed
            }
            OAuthCallbackResult.StateMismatch -> OAuthFlowResult.StateMismatch
            OAuthCallbackResult.ProviderRejected -> OAuthFlowResult.ProviderRejected
            OAuthCallbackResult.InvalidCallback -> OAuthFlowResult.InvalidCallback
        }
    }
}

private const val PENDING_OAUTH_SNAPSHOT_VERSION = 1

private fun JsonObject.requiredString(name: String): String =
    getValue(name).jsonPrimitive.contentOrNull ?: error("Missing OAuth field: $name")

private fun JsonObject.optionalString(name: String): String? =
    this[name]?.jsonPrimitive?.contentOrNull

private fun JsonObject.requiredInt(name: String): Int =
    getValue(name).jsonPrimitive.content.toInt()

private fun JsonObject.requiredLong(name: String): Long =
    getValue(name).jsonPrimitive.content.toLong()
