package me.rerere.rikkahub.shared.core.security.oauth

/** Platform storage for the single pending browser transaction. Apple stores this in Keychain. */
interface OAuthPendingSessionStore {
    /** Replace the pending transaction. The implementation must fail if secure storage is unavailable. */
    fun save(payload: String): Boolean

    /** Read and delete the transaction. Return null unless deletion succeeds before returning data. */
    fun consume(): String?

    /** Delete any pending transaction. */
    fun clear(): Boolean

    /** Whether a transaction record is present; false on storage errors. */
    fun hasPending(): Boolean
}
