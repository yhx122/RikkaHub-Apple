package me.rerere.rikkahub.ui.components.migration

import me.rerere.rikkahub.shared.core.migration.AndroidBackupSettingsDocument
import me.rerere.rikkahub.shared.core.migration.AndroidFullBackupArchive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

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

/** Displays only non-secret model-selection preferences that the importer can safely retain. */
fun androidBackupModelPreferencePreview(preferences: Map<String, JsonElement>): List<String> {
    val labels = listOf(
        "chatModelId" to "聊天模型",
        "fastModelId" to "快速模型",
        "fastModelReasoningLevel" to "快速模型推理级别",
        "memoryModelId" to "记忆模型",
        "memoryModelReasoningLevel" to "记忆模型推理级别",
        "imageGenerationModelId" to "图片生成模型",
        "translateModeId" to "翻译模式",
        "ocrModelId" to "OCR 模型",
        "favoriteModels" to "收藏模型",
    )
    return labels.mapNotNull { (key, label) ->
        val value = preferences[key] ?: return@mapNotNull null
        val rendered = when (value) {
            is JsonArray -> value.take(8).joinToString(", ") { item ->
                (item as? JsonPrimitive)?.contentOrNull ?: item.toString()
            } + if (value.size > 8) " 等 ${value.size} 项" else ""
            is JsonPrimitive -> value.contentOrNull ?: value.toString()
            else -> value.toString()
        }.replace('\n', ' ').replace('\r', ' ').take(MAX_PREFERENCE_PREVIEW_VALUE_CHARS)
        "$label：${rendered.ifBlank { "（空）" }}"
    }
}

private const val MAX_PREFERENCE_PREVIEW_VALUE_CHARS = 160

/** Keeps both format checks visible when the selected ZIP cannot be reviewed or imported. */
fun capsuleArchiveImportFailure(capsuleIssues: List<String>, androidBackupIssues: List<String>): String = buildString {
    append("无法识别此归档：它不是可导入的会话 ZIP，也不是受支持的 Android 全量备份。")
    if (capsuleIssues.isNotEmpty()) append(" 会话 ZIP 检查：${capsuleIssues.joinToString("；")}。")
    if (androidBackupIssues.isNotEmpty()) append(" Android 备份检查：${androidBackupIssues.joinToString("；")}。")
}
