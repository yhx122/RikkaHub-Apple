package me.rerere.rikkahub.shared.core.chat

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class ReasoningLevelCompatibilityTest {
    @Test
    fun enumSerializesLikeAndroidAndLegacyBooleanSnapshotsStillLoad() {
        assertEquals("\"xhigh\"", Json.encodeToString(ReasoningLevel.XHIGH))

        val oldOff = Json.decodeFromString<ConversationConfig>("""{"reasoningEnabled":false}""")
        val oldOn = Json.decodeFromString<ConversationConfig>("""{"reasoningEnabled":true}""")
        assertEquals(ReasoningLevel.OFF, oldOff.effectiveReasoningLevel)
        assertEquals(ReasoningLevel.AUTO, oldOn.effectiveReasoningLevel)

        val newConfig = Json.decodeFromString<ConversationConfig>("""{"reasoningLevel":"high"}""")
        assertEquals(ReasoningLevel.HIGH, newConfig.effectiveReasoningLevel)
        assertEquals("\"high\"", Json.encodeToString(newConfig.reasoningLevel))
    }
}
