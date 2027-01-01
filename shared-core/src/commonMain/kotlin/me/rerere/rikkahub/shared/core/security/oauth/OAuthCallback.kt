package me.rerere.rikkahub.shared.core.security.oauth

import io.ktor.http.Url

sealed interface OAuthCallbackResult {
    data class Authorized(val code: String) : OAuthCallbackResult
    data object StateMismatch : OAuthCallbackResult
    data object ProviderRejected : OAuthCallbackResult
    data object InvalidCallback : OAuthCallbackResult
}

/** Parse and validate a callback delivered by a platform-owned browser/deep-link adapter. */
fun parseOAuthCallback(
    expectedRedirectUri: String,
    callbackUri: String,
    expectedState: String,
): OAuthCallbackResult {
    if (expectedState.isBlank()) return OAuthCallbackResult.InvalidCallback
    val expected = runCatching { Url(expectedRedirectUri) }.getOrNull() ?: return OAuthCallbackResult.InvalidCallback
    val callback = runCatching { Url(callbackUri) }.getOrNull() ?: return OAuthCallbackResult.InvalidCallback
    if (expected.protocol != callback.protocol || expected.host != callback.host ||
        expected.port != callback.port || expected.encodedPath != callback.encodedPath
    ) return OAuthCallbackResult.InvalidCallback
    // A custom redirect may carry fixed routing parameters. Keep those bound to the
    // configured redirect while allowing OAuth's code/state/error response parameters.
    if (expected.parameters.names().any { name ->
            callback.parameters.getAll(name) != expected.parameters.getAll(name)
        }
    ) return OAuthCallbackResult.InvalidCallback

    val states = callback.parameters.getAll("state").orEmpty()
    if (states.size != 1 || !matchesOAuthState(expectedState, states.single())) return OAuthCallbackResult.StateMismatch
    if (callback.parameters.getAll("error").orEmpty().isNotEmpty()) return OAuthCallbackResult.ProviderRejected
    val codes = callback.parameters.getAll("code").orEmpty()
    if (codes.size != 1 || codes.single().isBlank()) return OAuthCallbackResult.InvalidCallback
    return OAuthCallbackResult.Authorized(codes.single())
}
