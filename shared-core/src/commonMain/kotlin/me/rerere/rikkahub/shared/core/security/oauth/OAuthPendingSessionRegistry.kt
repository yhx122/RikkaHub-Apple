package me.rerere.rikkahub.shared.core.security.oauth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Holds at most one in-flight platform browser transaction and consumes it once. */
class OAuthPendingSessionRegistry {
    private var pending: OAuthFlowSession? = null
    val hasPendingSession: Boolean get() = pending != null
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

    /** Cancels and forgets the active browser transaction; its later callback cannot be consumed. */
    fun cancel(): Boolean {
        if (pending == null) return false
        pending = null
        mutableLastResult.value = OAuthFlowResult.Cancelled
        return true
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
