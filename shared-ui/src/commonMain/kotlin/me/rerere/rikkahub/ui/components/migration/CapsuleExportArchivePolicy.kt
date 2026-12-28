package me.rerere.rikkahub.ui.components.migration

internal fun capsuleExportArchiveIssue(size: Long): String? = when {
    size <= 0 -> "生成的归档为空"
    size > MAX_CAPSULE_ARCHIVE_BYTES -> "归档超过支持的大小限制"
    else -> null
}

internal fun isCapsuleArchiveSaveCancelled(failure: Throwable): Boolean =
    failure is CapsuleArchiveSaveCancelledException

internal fun capsuleExportFailureMessage(issues: List<String>): String = issues.distinct().joinToString("；") { issue ->
    when (issue) {
        "a referenced attachment is unavailable" -> "会话中引用的附件文件不可用，无法生成完整归档。请恢复附件文件后重试。"
        "a referenced attachment could not be read" -> "读取会话附件失败，请检查应用附件存储空间后重试。"
        "attachment exceeds the supported size" -> "单个附件超过导出大小限制，请移除或缩小该附件后重试。"
        "capsule attachments exceed the supported total size" -> "附件总量超过导出大小限制，请减少附件后重试。"
        "capsule has too many attachments" -> "附件数量超过导出限制，请减少附件后重试。"
        "capsule export is missing referenced local attachments" -> "会话引用的附件没有完整包含在归档中，请检查附件后重试。"
        "capsule export contains unreferenced attachments" -> "会话附件清单与消息引用不一致，请重新打开会话后重试。"
        "attachment sourceUrl is not a valid local file URL" -> "会话包含无效的本地附件地址，无法安全导出。"
        "attachment fileName is empty or invalid" -> "会话包含无效附件名称，无法生成归档。"
        "duplicate attachment sourceUrl" -> "会话包含重复附件地址，无法生成归档。"
        else -> "归档检查失败，请检查会话附件后重试。"
    }
}
