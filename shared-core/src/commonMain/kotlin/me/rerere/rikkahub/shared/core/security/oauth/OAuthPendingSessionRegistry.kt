package me.rerere.rikkahub.shared.core.security.oauth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Holds at most one in-flight platform browser transaction and consumes it once. */
class OAuthPendingSessionRegistry {
    private var pending: OAuthFlowSession? = null
    private val mutableLastResult = MutableStateFlow<OAuthFlowResult?>(null)
    val lastResult: StateFlow<OAuthFlowResult?> = mutableLastResult.asStateFlow()

    fun register(session: OAuthFlowSession) {
        pending = session
        mutableLastResult.value = null
    }

    suspend fun deliver(callbackUri: String): OAuthFlowResult {
        val session = pending ?: return OAuthFlowResult.InvalidCallback
        pending = null
        return session.complete(callbackUri).also { mutableLastResult.value = it }
    }

    fun clear() {
        pending = null
        mutableLastResult.value = null
    }

    companion object {
        /** Shared app transaction consumed by the platform deep-link adapter. */
        val shared = OAuthPendingSessionRegistry()
    }
}
