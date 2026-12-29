package me.rerere.rikkahub.ui.components.attachments

import kotlin.test.Test
import kotlin.test.assertEquals

class ChatImageAccessibilityTest {
    @Test
    fun usesProvidedAltTextAndMeaningfulFallback() {
        assertEquals("图表：月度用量", chatImageAccessibilityName("  图表：月度用量  "))
        assertEquals("聊天图片附件", chatImageAccessibilityName(null))
        assertEquals("聊天图片附件", chatImageAccessibilityName("  "))
    }

    @Test
    fun exposesLoadingFailureRetryAndFullScreenInteraction() {
        val altText = "产品截图"
        assertEquals("产品截图，加载中", chatImageLoadingAccessibilityLabel(altText))
        assertEquals("产品截图，图片加载失败", chatImageFailureAccessibilityLabel(altText, "图片加载失败"))
        assertEquals("重试加载图片：产品截图", chatImageRetryAccessibilityLabel(altText))
        assertEquals("产品截图；可双指缩放并拖动查看", fullScreenChatImageAccessibilityLabel(altText))
        assertEquals("打开全屏图片预览：产品截图", chatImagePreviewActionLabel(altText))
    }
}
