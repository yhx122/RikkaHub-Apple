package me.rerere.rikkahub.shared.core.provider

import me.rerere.rikkahub.shared.core.security.CredentialVault

/** Exposes an unsaved API-key field to provider discovery without persisting it prematurely. */
class ProviderCredentialDraftVault(
    private val delegate: CredentialVault,
    private val providerId: String,
    draftApiKey: String?,
) : CredentialVault {
    private val apiKey = draftApiKey?.takeIf(String::isNotBlank)

    override fun getSecret(providerId: String, credentialName: String): String? =
        if (providerId == this.providerId && credentialName == OpenAiCompatibleModelDiscovery.API_KEY_CREDENTIAL && apiKey != null) {
            apiKey
        } else {
            delegate.getSecret(providerId, credentialName)
        }

    override fun setSecret(providerId: String, credentialName: String, value: String): Boolean =
        delegate.setSecret(providerId, credentialName, value)

    override fun removeSecret(providerId: String, credentialName: String): Boolean =
        delegate.removeSecret(providerId, credentialName)
}
