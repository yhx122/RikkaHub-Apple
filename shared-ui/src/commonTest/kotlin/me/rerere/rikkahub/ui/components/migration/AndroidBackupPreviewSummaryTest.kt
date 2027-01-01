package me.rerere.rikkahub.ui.components.migration

import me.rerere.rikkahub.shared.core.migration.AndroidBackupSettingsJsonDecoder
import me.rerere.rikkahub.shared.core.migration.AndroidFullBackupArchive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class AndroidBackupPreviewSummaryTest {
    @Test
    fun summarizesSettingsDatabaseAndPayloadsWithoutClaimingDatabaseRestore() {
        val backup = AndroidFullBackupArchive(
            settingsJson = "{}".encodeToByteArray(),
            databaseBytes = ByteArray(128),
            walBytes = byteArrayOf(1, 2),
            files = mapOf("upload/photo.png" to byteArrayOf(1)),
            ignoredEntryNames = listOf("rikka_hub-shm", "unknown/data.bin"),
        )
        val settings = assertIs<me.rerere.rikkahub.shared.core.migration.AndroidBackupSettingsDecodeResult.Valid>(
            AndroidBackupSettingsJsonDecoder.decode(
            """{"providers":[],"themeId":"dark","newSetting":true}""".encodeToByteArray(),
            ),
        ).document

        assertEquals(
            AndroidBackupPreviewSummary(
                recognizedSettingsCount = 2,
                unknownSettingsCount = 1,
                databaseSizeBytes = 128,
                hasWal = true,
                attachmentFileCount = 1,
                ignoredEntryCount = 2,
            ),
            summarizeAndroidFullBackup(backup, settings),
        )
    }

    @Test
    fun previewsRestoredModelIdsAndBoundsLongFavoritesWithoutExposingOtherPreferences() {
        val preferences = Json.parseToJsonElement(
            """{"chatModelId":"chat-id","favoriteModels":["one","two","three","four","five","six","seven","eight","nine"],"titlePrompt":"private text"}""",
        ).jsonObject

        val lines = androidBackupModelPreferencePreview(preferences)

        assertEquals("聊天模型：chat-id", lines.first())
        assertTrue(lines.last().contains("收藏模型：one, two, three, four, five, six, seven, eight 等 9 项"))
        assertTrue(lines.none { it.contains("private text") })
        assertTrue(lines.all { it.length <= 180 })
    }
}
