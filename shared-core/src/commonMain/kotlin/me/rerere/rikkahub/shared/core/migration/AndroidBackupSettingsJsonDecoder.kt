package me.rerere.rikkahub.shared.core.migration

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Raw Android Settings backup plus an index of keys understood by Android 3.4.1. */
data class AndroidBackupSettingsDocument(
    /** Exact decoded UTF-8 text; keep this as the authoritative lossless representation. */
    val rawJson: String,
    /** Parsed view for inspection. Re-encoding this value may normalize whitespace/key order. */
    val fields: JsonObject,
    val recognizedKeysPresent: Set<String>,
    val unknownFields: JsonObject,
) {
    /** BackupManager's synthetic field; deliberately left unconverted for compatibility. */
    val launchCount: JsonElement? get() = fields[ANDROID_BACKUP_LAUNCH_COUNT_KEY]
}

const val ANDROID_BACKUP_LAUNCH_COUNT_KEY = "launchCount"

sealed interface AndroidBackupSettingsDecodeResult {
    data class Valid(val document: AndroidBackupSettingsDocument) : AndroidBackupSettingsDecodeResult
    data class Invalid(val issues: List<String>) : AndroidBackupSettingsDecodeResult
}

/** Bounded raw JSON decoder; it neither applies Android migrations nor decodes into Settings. */
object AndroidBackupSettingsJsonDecoder {
    const val DEFAULT_MAX_BYTES = 16L * 1024 * 1024

    /** Android 3.4.1 Settings serializer properties, excluding transient `init`. */
    val knownSettingsKeys: Set<String> = setOf(
        "dynamicColor", "themeId", "customThemes", "developerMode", "displaySetting", "networkSetting",
        "favoriteModels", "chatModelId", "fastModelId", "fastModelReasoningLevel", "memoryModelId",
        "memoryModelReasoningLevel", "imageGenerationModelId", "enableAutoTitle", "titlePrompt",
        "translateModeId", "translatePrompt", "translateThinkingBudget", "translateTargetLanguage",
        "enableSuggestion", "suggestionPrompt", "enableAutoCompress", "autoCompressThreshold", "ocrModelId",
        "ocrPrompt", "assistantId", "providers", "assistants", "assistantTags", "searchServices",
        "searchCommonOptions", "searchServiceSelected", "mcpServers", "webDavConfig", "s3Config",
        "uploadS3Config", "mediaGenerationProviders", "ttsProviders", "selectedTTSProviderId",
        "defaultTTSPlaybackSpeed", "asrProviders", "selectedASRProviderId", "modeInjections", "lorebooks",
        "quickMessages", "webServerEnabled", "webServerPort", "webServerJwtEnabled",
        "webServerAccessPassword", "webServerLocalhostOnly", "backupReminderConfig",
        "sponsorAlertDismissedAt", ANDROID_BACKUP_LAUNCH_COUNT_KEY,
    )

    private val json = Json

    fun decode(bytes: ByteArray, maxBytes: Long = DEFAULT_MAX_BYTES): AndroidBackupSettingsDecodeResult {
        if (maxBytes <= 0) return invalid("settings size limit is invalid")
        if (bytes.size.toLong() > maxBytes) return invalid("settings exceed the supported size")
        val raw = try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (_: Exception) {
            return invalid("settings are not valid UTF-8")
        }
        val fields = try {
            json.parseToJsonElement(raw) as? JsonObject
                ?: return invalid("settings root is not a JSON object")
        } catch (_: Exception) {
            return invalid("settings are not valid JSON")
        }
        val presentKnown = fields.keys intersect knownSettingsKeys
        val unknown = JsonObject(fields.filterKeys { it !in knownSettingsKeys })
        return AndroidBackupSettingsDecodeResult.Valid(
            AndroidBackupSettingsDocument(
                rawJson = raw,
                fields = fields,
                recognizedKeysPresent = presentKnown,
                unknownFields = unknown,
            ),
        )
    }

    private fun invalid(issue: String) = AndroidBackupSettingsDecodeResult.Invalid(listOf(issue))
}
