package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
}

/** Opens the native, user-mediated document picker and returns an app-private copy. */
@Composable
expect fun AttachmentPickerButton(
    onAttachmentPicked: (PickedAttachment) -> Unit,
    modifier: Modifier = Modifier,
)
