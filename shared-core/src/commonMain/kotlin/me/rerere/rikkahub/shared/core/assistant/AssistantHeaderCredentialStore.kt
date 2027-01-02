package me.rerere.rikkahub.shared.core.assistant

import me.rerere.rikkahub.shared.core.security.CredentialVault

/** Stores assistant custom header values in the platform credential vault, keyed by assistant ID. */
class AssistantHeaderCredentialStore(private val vault: CredentialVault) {
    fun get(assistantId: String, headerName: String): String? =
        vault.getSecret(assistantId, credentialName(headerName))

    fun set(assistantId: String, headerName: String, value: String): Boolean =
        if (assistantId.isBlank() || !isValidHeaderName(headerName)) false
        else if (value.isBlank()) vault.removeSecret(assistantId, credentialName(headerName))
        else vault.setSecret(assistantId, credentialName(headerName), value)

    /** Replace a known header set atomically, restoring prior secrets if any vault operation fails. */
    fun replace(
        assistantId: String,
        previous: List<AssistantCustomHeader>,
        next: List<AssistantCustomHeader>,
    ): Boolean = transact(assistantId, previous, next) { true }

    /** Commits profile storage and vault values as one rollback-aware assistant edit. */
    fun transact(
        assistantId: String,
        previous: List<AssistantCustomHeader>,
        next: List<AssistantCustomHeader>,
        commit: () -> Boolean,
    ): Boolean {
        if (assistantId.isBlank() || !next.all { isValidHeaderName(it.name) } ||
            next.map { it.name.lowercase() }.distinct().size != next.size
        ) return false
        val names = (previous.map { it.name } + next.map { it.name }).distinctBy(String::lowercase)
        val old = names.associate { name -> name.lowercase() to get(assistantId, name) }
        val attempted = mutableListOf<String>()
        for (header in next) {
            attempted += header.name
            if (!set(assistantId, header.name, header.value)) {
                restore(assistantId, attempted, old)
                return false
            }
        }
        val nextNames = next.mapTo(mutableSetOf()) { it.name.lowercase() }
        for (name in previous.map { it.name }.distinctBy(String::lowercase).filterNot { it.lowercase() in nextNames }) {
            attempted += name
            if (!vault.removeSecret(assistantId, credentialName(name))) {
                restore(assistantId, attempted, old)
                return false
            }
        }
        if (commit()) return true
        restore(assistantId, attempted, old)
        return false
    }

    fun resolve(assistantId: String, headerNames: List<String>): List<Pair<String, String>> =
        headerNames.mapNotNull { name -> get(assistantId, name)?.takeIf(String::isNotBlank)?.let { name to it } }

    fun removeAll(assistantId: String, headerNames: List<String>): Boolean {
        if (assistantId.isBlank()) return false
        val previous = headerNames.distinctBy(String::lowercase).associate { it.lowercase() to get(assistantId, it) }
        val removed = mutableListOf<String>()
        for (name in previous.keys) {
            if (!vault.removeSecret(assistantId, credentialName(name))) {
                restore(assistantId, removed + name, previous)
                return false
            }
            removed += name
        }
        return true
    }

    private fun restore(assistantId: String, names: List<String>, previous: Map<String, String?>) {
        names.distinctBy(String::lowercase).asReversed().forEach { name ->
            val value = previous[name.lowercase()]
            if (value == null) vault.removeSecret(assistantId, credentialName(name))
            else vault.setSecret(assistantId, credentialName(name), value)
        }
    }

    companion object {
        fun credentialName(headerName: String): String = "assistant-header:${headerName.lowercase()}"

        fun isValidHeaderName(value: String): Boolean = value.isNotEmpty() && value.all { character ->
            character in 'A'..'Z' || character in 'a'..'z' || character in '0'..'9' ||
                character in "!#$%&'*+-.^_`|~"
        }
    }
}
