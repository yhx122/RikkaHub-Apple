package me.rerere.rikkahub.shared.core.security.oauth

import kotlinx.coroutines.CancellationException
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
