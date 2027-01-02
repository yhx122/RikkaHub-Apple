package me.rerere.rikkahub.ui.components.migration

import me.rerere.rikkahub.shared.core.migration.AndroidBackupSettingsDocument
import me.rerere.rikkahub.shared.core.migration.AndroidFullBackupArchive
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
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
    /** Folder names recovered from the decoded Room rows and retained in conversation metadata. */
    val importedFolderNames: List<String> = emptyList(),
    /** Favorite rows decoded from the Android Room database; node favorites are restored with conversations. */
    val favoriteCount: Int = 0,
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

/** Names only; folder metadata remains in the imported raw payload for lossless round-tripping. */
fun summarizeAndroidFolderNames(conversations: List<ChatConversation>): List<String> =
    conversations.asSequence()
        .flatMap { conversation ->
            val folders = conversation.androidRawPayload?.row?.unknownFields?.get("androidConversationFolders") as? JsonArray
            folders.orEmpty().asSequence()
        }
        .mapNotNull { folder ->
            val value = (folder as? JsonObject)?.get("name") as? JsonPrimitive
            value?.content?.trim()?.takeIf(String::isNotBlank)
        }
        .distinct()
        .sorted()
        .take(MAX_PREVIEWED_ANDROID_FOLDERS)
        .toList()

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
private const val MAX_PREVIEWED_ANDROID_FOLDERS = 20

/** Keeps both format checks visible when the selected ZIP cannot be reviewed or imported. */
fun capsuleArchiveImportFailure(capsuleIssues: List<String>, androidBackupIssues: List<String>): String = buildString {
    append("无法识别此归档：它不是可导入的会话 ZIP，也不是受支持的 Android 全量备份。")
    if (capsuleIssues.isNotEmpty()) append(" 会话 ZIP 检查：${capsuleIssues.joinToString("；")}。")
    if (androidBackupIssues.isNotEmpty()) append(" Android 备份检查：${androidBackupIssues.joinToString("；")}。")
}
