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
