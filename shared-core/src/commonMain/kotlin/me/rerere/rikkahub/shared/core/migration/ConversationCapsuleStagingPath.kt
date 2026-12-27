package me.rerere.rikkahub.shared.core.migration

/** Path component rules shared by platform staging stores and their contract tests. */
object ConversationCapsuleStagingPath {
    private val batchIdPattern = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

    fun isSafeBatchId(value: String): Boolean = batchIdPattern.matches(value)
}
