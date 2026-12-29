package me.rerere.rikkahub.ui.components.richtext

import me.rerere.rikkahub.shared.core.chat.ChatMessage
import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.chat.ChatRole
import me.rerere.rikkahub.ui.components.chat.shareableAttachmentUris
import me.rerere.rikkahub.ui.components.chat.shareableMessageText
import me.rerere.rikkahub.ui.components.chat.MessageCopyFeedback
import me.rerere.rikkahub.ui.components.chat.messageCopyFeedback
import kotlin.test.Test
import kotlin.test.assertEquals

class MessageCopyTextTest {
    @Test
    fun copyAllActionFeedbackAnnouncesPendingAndCompletedCopy() {
        assertEquals(MessageCopyFeedback("复制", "复制消息文本", "消息文本尚未复制"), messageCopyFeedback(false))
        assertEquals(MessageCopyFeedback("已复制", "消息已复制", "完整消息文本已复制到剪贴板"), messageCopyFeedback(true))
    }

    @Test
    fun sharePolicyHidesBlankBodiesAndPreservesMessageText() {
        assertEquals(null, shareableMessageText(" \n "))
        assertEquals("**Answer**", shareableMessageText("**Answer**"))
    }

    @Test
    fun singleMessageShareIncludesOnlyVisibleMarkdownBody() {
        val message = ChatMessage(
            role = ChatRole.ASSISTANT,
            parts = listOf(
                ChatPart.Text("**Answer**"),
                ChatPart.Reasoning("private reasoning"),
                ChatPart.Image("file:///private/photo.png"),
            ),
            createdAtEpochMillis = 1,
        )

        assertEquals("**Answer**\n[图片附件]", shareableMessageText(message))
        assertEquals(null, shareableMessageText(message.copy(parts = listOf(ChatPart.Reasoning("hidden")))))
    }

    @Test
    fun shareIncludesAttachmentLabelsAndPreservesCodeAndQuoteMarkdown() {
        val message = ChatMessage(
            role = ChatRole.USER,
            parts = listOf(
                ChatPart.Text("> cited sentence\n\n```kotlin\nprintln(1)\n```"),
                ChatPart.Image("file:///tmp/diagram.png", "image/png"),
            ),
            createdAtEpochMillis = 1,
        )

        assertEquals("> cited sentence\n\n```kotlin\nprintln(1)\n```\n[图片附件：image/png]", shareableMessageText(message))
        assertEquals(
            "[图片附件]",
            shareableMessageText(message.copy(parts = listOf(ChatPart.Image("file:///tmp/only.png")))),
        )
    }

    @Test
    fun attachmentShareCandidatesContainOnlyPlainLocalUrisAndDeduplicate() {
        val message = ChatMessage(
            role = ChatRole.USER,
            parts = listOf(
                ChatPart.Text("message"),
                ChatPart.Image("file:///private/attachments/photo.png"),
                ChatPart.Document("file:///private/attachments/report.pdf", "report.pdf", "application/pdf"),
                ChatPart.Document("https://example.com/file.pdf", "file.pdf", "application/pdf"),
                ChatPart.Audio("file:///private/attachments/audio.m4a?token=private"),
                ChatPart.Video("file:///private/attachments/clip.mov"),
                ChatPart.Image("file:///private/attachments/photo.png"),
                ChatPart.Image("file://other-host/private/image.png"),
            ),
            createdAtEpochMillis = 1,
        )

        assertEquals(
            listOf(
                "file:///private/attachments/photo.png",
                "file:///private/attachments/report.pdf",
                "file:///private/attachments/clip.mov",
            ),
            shareableAttachmentUris(message),
        )
    }

    @Test
    fun preservesMarkdownTextAndExcludesReasoningAndAttachmentsLikeOriginalCopy() {
        val message = ChatMessage(
            role = ChatRole.ASSISTANT,
            parts = listOf(
                ChatPart.Text("**Answer**"),
                ChatPart.Reasoning("private reasoning"),
                ChatPart.Text("[source](https://example.com)"),
                ChatPart.Image("file:///tmp/image.png"),
            ),
            createdAtEpochMillis = 1,
        )

        assertEquals("**Answer**\n\n[source](https://example.com)\n", message.copyTextForClipboard())
    }

    @Test
    fun selectableCopyRowsKeepOnlyNonblankTextParts() {
        val message = ChatMessage(
            role = ChatRole.USER,
            parts = listOf(
                ChatPart.Text(" first "),
                ChatPart.Reasoning("hidden"),
                ChatPart.Text("  \n"),
                ChatPart.Image("file:///tmp/image.png"),
                ChatPart.Text("second"),
            ),
            createdAtEpochMillis = 2,
        )

        assertEquals(listOf(" first ", "second"), message.copyableTextParts())
    }
}
