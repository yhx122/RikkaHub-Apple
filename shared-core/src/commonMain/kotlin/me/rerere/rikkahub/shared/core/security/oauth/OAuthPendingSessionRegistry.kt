package me.rerere.rikkahub.shared.core.security.oauth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.Clock

/** Holds one short-lived browser transaction and atomically consumes it on the first callback. */
class OAuthPendingSessionRegistry(
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val pendingSessionLifetimeMillis: Long = DEFAULT_PENDING_SESSION_LIFETIME_MILLIS,
    private var pendingSessionStore: OAuthPendingSessionStore? = null,
    private var recoveryCoordinator: OAuthFlowCoordinator? = null,
) {
    private data class PendingSession(
        val session: OAuthFlowSession,
        val expiresAtMillis: Long,
        val persistedPayload: String?,
    )

    init { require(pendingSessionLifetimeMillis > 0) { "Pending OAuth lifetime must be positive" } }

    private val pending = MutableStateFlow<PendingSession?>(null)
    val hasPendingSession: Boolean get() = activePending() != null || pendingSessionStore?.hasPending() == true
    private val mutableLastResult = MutableStateFlow<OAuthFlowResult?>(null)
    val lastResult: StateFlow<OAuthFlowResult?> = mutableLastResult.asStateFlow()

    /** Configure the Apple Keychain adapter and the coordinator used for process-death recovery. */
    fun configureRecovery(store: OAuthPendingSessionStore, coordinator: OAuthFlowCoordinator) {
        pendingSessionStore = store
        recoveryCoordinator = coordinator
    }

    /** Returns false when the transaction cannot be durably stored; callers must not open Safari. */
    fun register(session: OAuthFlowSession): Boolean {
        val now = nowMillis()
        val expiresAt = if (now > Long.MAX_VALUE - pendingSessionLifetimeMillis) Long.MAX_VALUE
        else now + pendingSessionLifetimeMillis
        val payload = if (pendingSessionStore != null) session.pendingSnapshot(now) else null
        if (payload != null && pendingSessionStore?.save(payload) != true) return false
        pending.value = PendingSession(session, expiresAt, payload)
        mutableLastResult.value = null
        return true
    }

    suspend fun deliver(callbackUri: String): OAuthFlowResult {
        val registered = activePending()
        if (registered == null) {
            val store = pendingSessionStore ?: return OAuthFlowResult.InvalidCallback
            // consume() deletes the Keychain record before payload validation or callback parsing.
            val payload = store.consume() ?: return OAuthFlowResult.InvalidCallback
            val coordinator = recoveryCoordinator ?: return OAuthFlowResult.InvalidCallback
            val recovered = coordinator.restorePendingSession(payload, nowMillis(), pendingSessionLifetimeMillis)
                ?: return OAuthFlowResult.InvalidCallback
            return recovered.complete(callbackUri).also { mutableLastResult.value = it }
        }
        // StateFlow compare-and-set makes duplicate callbacks from concurrent platform events
        // mutually exclusive. If registration changed while this callback was starting, leave
        // the new transaction intact for its own callback.
        if (!pending.compareAndSet(registered, null)) return OAuthFlowResult.InvalidCallback
        registered.persistedPayload?.let { expected ->
            val consumed = pendingSessionStore?.consume()
            if (consumed != expected) return OAuthFlowResult.InvalidCallback
        }
        return registered.session.complete(callbackUri).also { mutableLastResult.value = it }
    }

    /** Cancels and forgets the active browser transaction; its later callback cannot be consumed. */
    fun cancel(): Boolean {
        val registered = activePending()
        if (registered == null) {
            val store = pendingSessionStore ?: return false
            if (!store.hasPending() || !store.clear()) return false
            mutableLastResult.value = OAuthFlowResult.Cancelled
            return true
        }
        if (pendingSessionStore?.clear() == false) return false
        if (!pending.compareAndSet(registered, null)) return false
        mutableLastResult.value = OAuthFlowResult.Cancelled
        return true
    }

    fun clear(): Boolean {
        val cleared = pendingSessionStore?.clear() ?: true
        pending.value = null
        mutableLastResult.value = null
        return cleared
    }

    /** Removes an abandoned browser transaction once its authorization window has elapsed. */
    private fun activePending(): PendingSession? {
        while (true) {
            val current = pending.value ?: return null
            if (nowMillis() < current.expiresAtMillis) return current
            if (pending.compareAndSet(current, null)) {
                pendingSessionStore?.clear()
                mutableLastResult.value = OAuthFlowResult.InvalidCallback
                return null
            }
        }
    }

    companion object {
        const val DEFAULT_PENDING_SESSION_LIFETIME_MILLIS: Long = 10 * 60 * 1000L

        /** Shared app transaction consumed by the platform deep-link adapter. */
        val shared = OAuthPendingSessionRegistry()
    }
}
