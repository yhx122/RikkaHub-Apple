package me.rerere.rikkahub.shared.core.security.oauth

/** Holds at most one in-flight platform browser transaction and consumes it once. */
class OAuthPendingSessionRegistry {
    private var pending: OAuthFlowSession? = null

    fun register(session: OAuthFlowSession) {
        pending = session
    }

    suspend fun deliver(callbackUri: String): OAuthFlowResult {
        val session = pending ?: return OAuthFlowResult.InvalidCallback
        pending = null
        return session.complete(callbackUri)
    }

    fun clear() {
        pending = null
    }
}
