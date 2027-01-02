package me.rerere.rikkahub.shared.core.security.oauth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.Clock

/** Holds one short-lived browser transaction and atomically consumes it on the first callback. */
class OAuthPendingSessionRegistry(
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val pendingSessionLifetimeMillis: Long = DEFAULT_PENDING_SESSION_LIFETIME_MILLIS,
) {
    private data class PendingSession(val session: OAuthFlowSession, val expiresAtMillis: Long)

    init { require(pendingSessionLifetimeMillis > 0) { "Pending OAuth lifetime must be positive" } }

    private val pending = MutableStateFlow<PendingSession?>(null)
    val hasPendingSession: Boolean get() = activePending() != null
    private val mutableLastResult = MutableStateFlow<OAuthFlowResult?>(null)
    val lastResult: StateFlow<OAuthFlowResult?> = mutableLastResult.asStateFlow()

    fun register(session: OAuthFlowSession) {
        val now = nowMillis()
        val expiresAt = if (now > Long.MAX_VALUE - pendingSessionLifetimeMillis) Long.MAX_VALUE
        else now + pendingSessionLifetimeMillis
        pending.value = PendingSession(session, expiresAt)
        mutableLastResult.value = null
    }

    suspend fun deliver(callbackUri: String): OAuthFlowResult {
        val registered = activePending() ?: return OAuthFlowResult.InvalidCallback
        // StateFlow compare-and-set makes duplicate callbacks from concurrent platform events
        // mutually exclusive. If registration changed while this callback was starting, leave
        // the new transaction intact for its own callback.
        if (!pending.compareAndSet(registered, null)) return OAuthFlowResult.InvalidCallback
        return registered.session.complete(callbackUri).also { mutableLastResult.value = it }
    }

    /** Cancels and forgets the active browser transaction; its later callback cannot be consumed. */
    fun cancel(): Boolean {
        val registered = activePending() ?: return false
        if (!pending.compareAndSet(registered, null)) return false
        mutableLastResult.value = OAuthFlowResult.Cancelled
        return true
    }

    fun clear() {
        pending.value = null
        mutableLastResult.value = null
    }

    /** Removes an abandoned browser transaction once its authorization window has elapsed. */
    private fun activePending(): PendingSession? {
        while (true) {
            val current = pending.value ?: return null
            if (nowMillis() < current.expiresAtMillis) return current
            if (pending.compareAndSet(current, null)) {
                mutableLastResult.value = OAuthFlowResult.InvalidCallback
                return null
            }
        }
    }

    companion object {
        const val DEFAULT_PENDING_SESSION_LIFETIME_MILLIS: Long = 15 * 60 * 1000L

        /** Shared app transaction consumed by the platform deep-link adapter. */
        val shared = OAuthPendingSessionRegistry()
    }
}
