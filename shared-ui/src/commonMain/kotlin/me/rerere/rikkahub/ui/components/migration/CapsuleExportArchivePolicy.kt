package me.rerere.rikkahub.ui.components.migration

internal fun capsuleExportArchiveIssue(size: Long): String? = when {
    size <= 0 -> "生成的归档为空"
    size > MAX_CAPSULE_ARCHIVE_BYTES -> "归档超过支持的大小限制"
    else -> null
}
