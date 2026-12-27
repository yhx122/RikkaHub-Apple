package me.rerere.rikkahub.shared.core.security.oauth

import me.rerere.rikkahub.shared.core.security.CredentialVault

/** Transactionally writes OAuth response material to the platform vault, never profile snapshots. */
class OAuthCredentialVaultStore(private val vault: CredentialVault) : OAuthCredentialStore {
    override suspend fun save(providerId: String, token: OAuthTokenResponse): Boolean {
        if (token.accessToken.isBlank()) return false
        val values = listOf(
            ACCESS_TOKEN to token.accessToken,
            REFRESH_TOKEN to token.refreshToken,
            ID_TOKEN to token.idToken,
            TOKEN_TYPE to token.tokenType.takeIf(String::isNotBlank),
            EXPIRES_IN to token.expiresIn?.toString(),
        )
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
        val keys = listOf(ACCESS_TOKEN, REFRESH_TOKEN, ID_TOKEN, TOKEN_TYPE, EXPIRES_IN)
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
    }
}
