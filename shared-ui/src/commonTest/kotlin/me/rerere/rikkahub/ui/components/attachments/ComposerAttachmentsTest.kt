package me.rerere.rikkahub.ui.components.attachments

import me.rerere.rikkahub.shared.core.chat.ChatPart
import kotlin.test.Test
import kotlin.test.assertEquals

class ComposerAttachmentsTest {
    @Test
    fun buildsTrimmedTextOnlyMessage() {
        assertEquals(
            listOf(ChatPart.Text("hello")),
            buildUserMessageParts("  hello\n", emptyList()),
        )
    }

    @Test
    fun buildsAttachmentOnlyMessageInPickerOrder() {
        assertEquals(
            listOf(document("a.pdf"), document("b.txt")),
            buildUserMessageParts(" \n ", listOf(picked("a.pdf"), picked("b.txt"))),
        )
    }

    @Test
    fun placesTrimmedTextBeforeSelectedDocuments() {
        assertEquals(
            listOf(ChatPart.Text("question"), document("one.pdf"), document("two.pdf")),
            buildUserMessageParts(" question ", listOf(picked("one.pdf"), picked("two.pdf"))),
        )
    }

    private fun picked(name: String) = PickedAttachment("file:///private/$name", name, "application/octet-stream")
    private fun document(name: String) = ChatPart.Document("file:///private/$name", name, "application/octet-stream")
}
