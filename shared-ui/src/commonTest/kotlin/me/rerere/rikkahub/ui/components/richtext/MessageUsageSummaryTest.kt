package me.rerere.rikkahub.ui.components.richtext

import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.shared.core.chat.ChatUsage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MessageUsageSummaryTest {
    @Test
    fun hidesMissingAndEmptyUsage() {
        assertNull(message(usage = null).usageSummaryText())
        assertNull(message(usage = ChatUsage()).usageSummaryText())
    }

    @Test
    fun formatsTokenCountsCacheAndRecordedGenerationSpeedAndDuration() {
        val message = message(
            usage = ChatUsage(promptTokens = 1_234, completionTokens = 567, cachedTokens = 120),
            generationTimeMillis = 56_700,
        )

        assertEquals("输入 1,234 · 输出 567 · 缓存 120 · 10.0 tok/s · 56.7s", message.usageSummaryText())
    }

    @Test
    fun omitsRateForMissingDurationAndCacheWhenZero() {
        assertEquals(
            "输入 0 · 输出 7",
            message(usage = ChatUsage(completionTokens = 7), generationTimeMillis = 0).usageSummaryText(),
        )
    }

    private fun message(usage: ChatUsage?, generationTimeMillis: Long? = null) = ChatMessage(
        role = ChatRole.ASSISTANT,
        parts = emptyList(),
        createdAtEpochMillis = 1,
        usage = usage,
        generationTimeMillis = generationTimeMillis,
    )
}
