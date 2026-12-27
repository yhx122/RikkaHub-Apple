package me.rerere.rikkahub.ui.components.migration

import me.rerere.rikkahub.shared.core.migration.AndroidBackupSettingsDocument
import me.rerere.rikkahub.shared.core.migration.AndroidFullBackupArchive

/** Honest preview metadata; it does not imply that opaque Room database bytes can be restored. */
data class AndroidBackupPreviewSummary(
    val recognizedSettingsCount: Int,
    val unknownSettingsCount: Int,
    val databaseSizeBytes: Int?,
    val hasWal: Boolean,
    val attachmentFileCount: Int,
    val ignoredEntryCount: Int,
)

fun summarizeAndroidFullBackup(
    backup: AndroidFullBackupArchive,
    settings: AndroidBackupSettingsDocument,
): AndroidBackupPreviewSummary = AndroidBackupPreviewSummary(
    recognizedSettingsCount = settings.recognizedKeysPresent.size,
    unknownSettingsCount = settings.unknownFields.size,
    databaseSizeBytes = backup.databaseBytes?.size,
    hasWal = backup.walBytes != null,
    attachmentFileCount = backup.files.size,
    ignoredEntryCount = backup.ignoredEntryNames.size,
)

/** Keeps both format checks visible when the selected ZIP cannot be reviewed or imported. */
fun capsuleArchiveImportFailure(capsuleIssues: List<String>, androidBackupIssues: List<String>): String = buildString {
    append("无法识别此归档：它不是可导入的会话 ZIP，也不是受支持的 Android 全量备份。")
    if (capsuleIssues.isNotEmpty()) append(" 会话 ZIP 检查：${capsuleIssues.joinToString("；")}。")
    if (androidBackupIssues.isNotEmpty()) append(" Android 备份检查：${androidBackupIssues.joinToString("；")}。")
}
