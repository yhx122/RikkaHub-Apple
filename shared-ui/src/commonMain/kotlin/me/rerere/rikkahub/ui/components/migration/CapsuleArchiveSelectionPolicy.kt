package me.rerere.rikkahub.ui.components.migration

const val MAX_CAPSULE_ARCHIVE_BYTES = 288L * 1024 * 1024
const val MAX_CAPSULE_SELECTION_BYTES = 512L * 1024 * 1024

/** Shared size policy for ZIP picker results; it checks sizes before archives are parsed. */
internal fun capsuleArchiveSelectionIssue(sizes: List<Long>): String? {
    if (sizes.isEmpty()) return "no archives selected"
    if (sizes.any { it <= 0 }) return "archive is empty or has an invalid size"
    if (sizes.any { it > MAX_CAPSULE_ARCHIVE_BYTES }) return "archive exceeds the supported size"
    var total = 0L
    sizes.forEach { size ->
        if (size > MAX_CAPSULE_SELECTION_BYTES - total) return "selected archives exceed the supported total size"
        total += size
    }
    return null
}

/** Existing IDs are keep-existing conflicts and cannot be selected for a no-op import. */
internal fun capsuleConversationIsSelectable(conversationId: String, existingIds: Set<String>): Boolean =
    conversationId.isNotBlank() && conversationId !in existingIds

internal fun selectableCapsuleReviewKeys(
    candidates: List<Pair<Int, String>>,
    existingIds: Set<String>,
): Set<Int> = candidates.filter { (_, conversationId) ->
    capsuleConversationIsSelectable(conversationId, existingIds)
}.mapTo(mutableSetOf()) { (key, _) -> key }

internal data class CapsuleReviewSelectionSummary(
    val selectedCount: Int,
    val importableCount: Int,
    val conflictCount: Int,
    val notDirectlyImportableCount: Int,
)

/** Read-only counts for the review header; it does not alter the selected batch. */
internal fun capsuleReviewSelectionSummary(
    candidates: List<Pair<Int, String?>>,
    existingIds: Set<String>,
    selectedKeys: Set<Int>,
): CapsuleReviewSelectionSummary = CapsuleReviewSelectionSummary(
    selectedCount = candidates.count { (key, _) -> key in selectedKeys },
    importableCount = candidates.count { (_, id) -> id != null && capsuleConversationIsSelectable(id, existingIds) },
    conflictCount = candidates.count { (_, id) -> id != null && id in existingIds },
    notDirectlyImportableCount = candidates.count { (_, id) -> id == null || id.isBlank() },
)
