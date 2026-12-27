package me.rerere.rikkahub.ui.components.attachments

import me.rerere.rikkahub.shared.core.chat.ChatPart

/** Metadata returned only after the user chooses a document in the platform picker. */
data class PickedAttachment(
    val uri: String,
    val fileName: String,
    val mimeType: String,
) {
    /** Platform implementations return a copy in app-private storage, never the source URL. */
    fun toDocumentPart(): ChatPart.Document {
        require(uri.startsWith("file:")) { "Picked document must use an app-private file URI" }
        require(fileName.isNotBlank()) { "Picked document name is missing" }
        require(mimeType.isNotBlank()) { "Picked document MIME type is missing" }
        return ChatPart.Document(uri = uri, fileName = fileName, mimeType = mimeType)
    }

    fun toChatPart(): ChatPart {
        require(uri.startsWith("file:")) { "Picked attachment must use an app-private file URI" }
        require(fileName.isNotBlank()) { "Picked attachment name is missing" }
        require(mimeType.isNotBlank()) { "Picked attachment MIME type is missing" }
        return if (mimeType.startsWith("image/", ignoreCase = true)) {
            ChatPart.Image(uri = uri, mimeType = mimeType)
        } else {
            toDocumentPart()
        }
    }
}
