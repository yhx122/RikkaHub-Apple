package me.rerere.rikkahub.shared.core.security.oauth

/** Narrow bridge for an Apple URL-opening adapter to deliver an already captured callback.
 *
 * SwiftUI owns `.onOpenURL` and URL scheme registration. This bridge only forwards the URL to the
 * one-shot shared transaction; it neither interprets credentials nor persists token material.
 */
class AppleOAuthCallbackDelivery(private val session: OAuthFlowSession) {
    suspend fun deliver(callbackUrl: String): OAuthFlowResult = session.complete(callbackUrl)
}

/** SwiftUI app-entry bridge. App code delivers URLs here; provider screens register a pending session. */
object AppleOAuthCallbackRegistry {
    private val pending = OAuthPendingSessionRegistry.shared

    fun register(session: OAuthFlowSession) = pending.register(session)
    fun clear() = pending.clear()
    fun cancelPending(): Boolean = pending.cancel()
    suspend fun deliver(callbackUrl: String): OAuthFlowResult = pending.deliver(callbackUrl)
}
