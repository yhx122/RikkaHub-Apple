package me.rerere.rikkahub.shared.core.security.oauth

import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import me.rerere.rikkahub.shared.core.provider.OAuthClientConfig
import me.rerere.rikkahub.shared.core.security.CredentialVault

/** Safe OAuth failure; provider response bodies and credential values are never included. */
class OAuthAccessTokenRefreshException(val statusCode: Int? = null) :
    Exception("OAuth access token refresh failed")

/** Resolves and refreshes standard public-client OAuth credentials using the platform vault. */
class OAuthAccessTokenResolver(
    client: HttpClient,
    private val vault: CredentialVault,
    private val nowEpochMillis: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
) {
    private val http = OAuthHttpClient(client)
    private val credentialStore = OAuthCredentialVaultStore(vault, nowEpochMillis)

    /** The process-wide lock prevents parallel callers from rotating one refresh token twice. */
    suspend fun resolve(
        providerId: String,
        config: OAuthClientConfig,
        rejectedAccessToken: String? = null,
    ): String? {
        refreshMutex.lock()
        try {
            val accessToken = vault.getSecret(providerId, OAuthCredentialVaultStore.ACCESS_TOKEN)
                ?.takeIf(String::isNotBlank) ?: return null
            val expiryValue = vault.getSecret(providerId, OAuthCredentialVaultStore.EXPIRES_AT)
            val expiry = expiryValue?.toLongOrNull()
            val legacyLifetime = vault.getSecret(providerId, OAuthCredentialVaultStore.EXPIRES_IN)?.toLongOrNull()
                ?.takeIf { it > 0 }
            val needsRefresh = accessToken == rejectedAccessToken || when {
                expiry != null -> expiry <= nowEpochMillis()
                expiryValue != null -> false // Malformed metadata is unknown; do not discard a usable token.
                legacyLifetime != null -> true // Older builds stored only a relative lifetime, without issue time.
                else -> false
            }
            if (!needsRefresh) return accessToken

            val refreshToken = vault.getSecret(providerId, OAuthCredentialVaultStore.REFRESH_TOKEN)
                ?.takeIf(String::isNotBlank) ?: throw OAuthAccessTokenRefreshException()
            val refreshed = try {
                http.refreshToken(
                    RefreshTokenRequest(
                        tokenEndpoint = config.tokenEndpoint,
                        clientId = config.clientId,
                        refreshToken = refreshToken,
                        clientSecret = vault.getSecret(providerId, CLIENT_SECRET_CREDENTIAL)?.takeIf(String::isNotBlank),
                        scope = config.scope,
                        resources = config.resources,
                    ),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: OAuthHttpException) {
                throw OAuthAccessTokenRefreshException(failure.statusCode)
            } catch (_: Exception) {
                throw OAuthAccessTokenRefreshException()
            }
            if (!credentialStore.saveRefreshResponse(providerId, refreshed)) throw OAuthAccessTokenRefreshException()
            return refreshed.accessToken.takeIf(String::isNotBlank) ?: throw OAuthAccessTokenRefreshException()
        } finally {
            refreshMutex.unlock()
        }
    }

    companion object {
        private val refreshMutex = Mutex()
        const val CLIENT_SECRET_CREDENTIAL = "oauthClientSecret"
    }
}
