package me.rerere.rikkahub.ui.components.migration

const val MAX_CAPSULE_ARCHIVE_BYTES = 288L * 1024 * 1024
const val MAX_CAPSULE_SELECTION_BYTES = 512L * 1024 * 1024

internal enum class CapsuleArchivePickerFailure {
    ArchiveTooLarge,
    SelectionTooLarge,
    InvalidSize,
}

internal class CapsuleArchivePickerException(
    val failure: CapsuleArchivePickerFailure,
) : Exception(
    when (failure) {
        CapsuleArchivePickerFailure.ArchiveTooLarge -> "ZIP 文件超过单个文件支持上限（288 MiB），请选择较小的归档。"
        CapsuleArchivePickerFailure.SelectionTooLarge -> "所选 ZIP 总量超过支持上限（512 MiB），请减少所选归档。"
        CapsuleArchivePickerFailure.InvalidSize -> "所选归档为空或大小无效，请重新选择 ZIP 文件。"
    },
)

internal fun capsuleArchivePickerFailure(sizes: List<Long>): CapsuleArchivePickerFailure? {
    if (sizes.isEmpty() || sizes.any { it <= 0 }) return CapsuleArchivePickerFailure.InvalidSize
    if (sizes.any { it > MAX_CAPSULE_ARCHIVE_BYTES }) return CapsuleArchivePickerFailure.ArchiveTooLarge
    var total = 0L
    sizes.forEach { size ->
        if (size > MAX_CAPSULE_SELECTION_BYTES - total) return CapsuleArchivePickerFailure.SelectionTooLarge
        total += size
    }
    return null
}

/** Shared size policy for ZIP picker results; it checks sizes before archives are parsed. */
internal fun capsuleArchiveSelectionIssue(sizes: List<Long>): String? {
    return when (capsuleArchivePickerFailure(sizes)) {
        null -> null
        CapsuleArchivePickerFailure.InvalidSize -> if (sizes.isEmpty()) "no archives selected" else "archive is empty or has an invalid size"
        CapsuleArchivePickerFailure.ArchiveTooLarge -> "archive exceeds the supported size"
        CapsuleArchivePickerFailure.SelectionTooLarge -> "selected archives exceed the supported total size"
    }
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
