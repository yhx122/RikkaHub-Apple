package me.rerere.rikkahub.shared.core.security

/** Platform-owned secret storage. Implementations must not persist values in app preferences or logs. */
interface CredentialVault {
    fun getSecret(providerId: String, credentialName: String): String?

    fun setSecret(providerId: String, credentialName: String, value: String): Boolean

    fun removeSecret(providerId: String, credentialName: String): Boolean
}
