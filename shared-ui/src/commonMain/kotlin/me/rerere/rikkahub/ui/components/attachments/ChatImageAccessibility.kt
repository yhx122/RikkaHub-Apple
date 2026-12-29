package me.rerere.rikkahub.ui.components.attachments

internal fun chatImageAccessibilityName(altText: String?): String =
    altText?.trim()?.takeIf(String::isNotEmpty) ?: "聊天图片附件"

internal fun chatImagePreviewActionLabel(altText: String?): String =
    "打开全屏图片预览：${chatImageAccessibilityName(altText)}"

internal fun chatImageLoadingAccessibilityLabel(altText: String?): String =
    "${chatImageAccessibilityName(altText)}，加载中"

internal fun chatImageFailureAccessibilityLabel(altText: String?, message: String): String =
    "${chatImageAccessibilityName(altText)}，$message"

internal fun chatImageRetryAccessibilityLabel(altText: String?): String =
    "重试加载图片：${chatImageAccessibilityName(altText)}"

internal fun fullScreenChatImageAccessibilityLabel(altText: String?): String =
    "${chatImageAccessibilityName(altText)}；可双指缩放并拖动查看"
