package me.rerere.rikkahub.ui.components.attachments

/** Removes only attachments that left the pending composer set. */
fun stagedAttachmentUrisToDelete(previous: List<PickedAttachment>, current: List<PickedAttachment>): List<String> {
    val retained = current.asSequence().map(PickedAttachment::uri).toSet()
    return previous.asSequence().map(PickedAttachment::uri).filterNot(retained::contains).distinct().toList()
}

/** Keeps the last pending set alive until the composer is disposed or changes conversations. */
class ComposerStagedAttachmentOwner {
    var pending: List<PickedAttachment> = emptyList()
}
