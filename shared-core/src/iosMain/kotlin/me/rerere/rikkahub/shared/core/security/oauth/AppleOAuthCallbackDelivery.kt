package me.rerere.rikkahub.shared.core.security.oauth

/** Narrow bridge for an Apple URL-opening adapter to deliver an already captured callback.
 *
 * SwiftUI owns `.onOpenURL` and URL scheme registration. This bridge only forwards the URL to the
 * one-shot shared transaction; it neither interprets credentials nor persists token material.
 */
class AppleOAuthCallbackDelivery(private val session: OAuthFlowSession) {
    suspend fun deliver(callbackUrl: String): OAuthFlowResult = session.complete(callbackUrl)
}
