package me.rerere.rikkahub.ui.components.chat

internal data class MessageCopyFeedback(
    val buttonLabel: String,
    val contentDescription: String,
    val stateDescription: String,
)

internal fun messageCopyFeedback(copied: Boolean): MessageCopyFeedback =
    if (copied) {
        MessageCopyFeedback("已复制", "消息已复制", "完整消息文本已复制到剪贴板")
    } else {
        MessageCopyFeedback("复制", "复制消息文本", "消息文本尚未复制")
    }
