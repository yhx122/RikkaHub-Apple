package me.rerere.rikkahub.ui.components.migration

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
