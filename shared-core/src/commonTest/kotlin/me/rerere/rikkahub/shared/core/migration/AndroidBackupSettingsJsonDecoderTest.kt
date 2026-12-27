package me.rerere.rikkahub.shared.core.migration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonPrimitive

class AndroidBackupSettingsJsonDecoderTest {
    @Test
    fun retainsRawJsonAndUnknownFieldsWhileIndexingKnownAndroidSettingsKeys() {
        val raw = """{
            "dynamicColor": false,
            "providers": [],
            "launchCount": 12,
            "futurePreference": {"nested": [1, true]}
        }"""

        val document = assertIs<AndroidBackupSettingsDecodeResult.Valid>(
            AndroidBackupSettingsJsonDecoder.decode(raw.encodeToByteArray()),
        ).document

        assertEquals(raw, document.rawJson)
        assertEquals(setOf("dynamicColor", "providers", "launchCount"), document.recognizedKeysPresent)
        assertEquals("12", document.launchCount?.jsonPrimitive?.content)
        assertEquals("""{"futurePreference":{"nested":[1,true]}}""", document.unknownFields.toString())
        assertTrue("init" !in AndroidBackupSettingsJsonDecoder.knownSettingsKeys)
    }

    @Test
    fun rejectsInvalidUtf8MalformedJsonNonObjectsAndOversizedInput() {
        assertIs<AndroidBackupSettingsDecodeResult.Invalid>(
            AndroidBackupSettingsJsonDecoder.decode(byteArrayOf(0xc3.toByte(), 0x28)),
        )
        assertIs<AndroidBackupSettingsDecodeResult.Invalid>(
            AndroidBackupSettingsJsonDecoder.decode("{".encodeToByteArray()),
        )
        assertIs<AndroidBackupSettingsDecodeResult.Invalid>(
            AndroidBackupSettingsJsonDecoder.decode("[]".encodeToByteArray()),
        )
        assertIs<AndroidBackupSettingsDecodeResult.Invalid>(
            AndroidBackupSettingsJsonDecoder.decode("{}".encodeToByteArray(), maxBytes = 1),
        )
    }
}
