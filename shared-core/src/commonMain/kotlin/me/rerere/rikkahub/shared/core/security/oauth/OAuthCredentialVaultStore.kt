package me.rerere.rikkahub.shared.core.security.oauth

import me.rerere.rikkahub.shared.core.security.CredentialVault
import kotlin.time.Clock

/** Transactionally writes OAuth response material to the platform vault, never profile snapshots. */
class OAuthCredentialVaultStore(
    private val vault: CredentialVault,
    private val nowEpochMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : OAuthCredentialStore {
    override suspend fun save(providerId: String, token: OAuthTokenResponse): Boolean {
        if (token.accessToken.isBlank()) return false
        val values = listOf(
            ACCESS_TOKEN to token.accessToken,
            REFRESH_TOKEN to token.refreshToken,
            ID_TOKEN to token.idToken,
            TOKEN_TYPE to token.tokenType.takeIf(String::isNotBlank),
            EXPIRES_IN to token.expiresIn?.toString(),
            EXPIRES_AT to token.expiresAtEpochMillis(nowEpochMillis())?.toString(),
        )
        return writeValues(providerId, values)
    }

    /** Saves a refresh response, retaining rotating credentials omitted by providers. */
    suspend fun saveRefreshResponse(providerId: String, token: OAuthTokenResponse): Boolean {
        if (token.accessToken.isBlank()) return false
        val merged = token.copy(
            refreshToken = token.refreshToken?.takeIf(String::isNotBlank)
                ?: vault.getSecret(providerId, REFRESH_TOKEN),
            idToken = token.idToken?.takeIf(String::isNotBlank)
                ?: vault.getSecret(providerId, ID_TOKEN),
        )
        // A response without expires_in leaves the new access-token lifetime unknown; never retain
        // the prior access token's expiry value as if it described this token.
        return save(providerId, merged)
    }

    private fun writeValues(providerId: String, values: List<Pair<String, String?>>): Boolean {
        val previous = values.associate { (key, _) -> key to vault.getSecret(providerId, key) }
        val written = mutableListOf<String>()
        for ((key, value) in values) {
            val success = if (value == null) vault.removeSecret(providerId, key)
            else vault.setSecret(providerId, key, value)
            if (!success) {
                written.asReversed().forEach { rollbackKey ->
                    val old = previous[rollbackKey]
                    if (old == null) vault.removeSecret(providerId, rollbackKey)
                    else vault.setSecret(providerId, rollbackKey, old)
                }
                return false
            }
            written += key
        }
        return true
    }

    /** Removes all OAuth response credentials atomically when a provider's OAuth identity changes. */
    fun clear(providerId: String): Boolean {
        val keys = listOf(ACCESS_TOKEN, REFRESH_TOKEN, ID_TOKEN, TOKEN_TYPE, EXPIRES_IN, EXPIRES_AT)
        val previous = keys.associateWith { vault.getSecret(providerId, it) }
        val removed = mutableListOf<String>()
        for (key in keys) {
            if (previous[key] == null) continue
            if (!vault.removeSecret(providerId, key)) {
                removed.asReversed().forEach { restoredKey ->
                    previous[restoredKey]?.let { vault.setSecret(providerId, restoredKey, it) }
                }
                return false
            }
            removed += key
        }
        return true
    }

    companion object {
        const val ACCESS_TOKEN = "oauthAccessToken"
        const val REFRESH_TOKEN = "oauthRefreshToken"
        const val ID_TOKEN = "oauthIdToken"
        const val TOKEN_TYPE = "oauthTokenType"
        const val EXPIRES_IN = "oauthExpiresIn"
        const val EXPIRES_AT = "oauthExpiresAtEpochMillis"
    }
}

/** Computes absolute expiry safely; null means the server gave no usable expiry. */
fun OAuthTokenResponse.expiresAtEpochMillis(nowEpochMillis: Long): Long? {
    val seconds = expiresIn?.takeIf { it > 0 } ?: return null
    if (nowEpochMillis < 0 || seconds > (Long.MAX_VALUE - nowEpochMillis) / 1_000L) return null
    return nowEpochMillis + seconds * 1_000L
}
