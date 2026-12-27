package me.rerere.rikkahub.shared.core.document

import me.rerere.rikkahub.shared.core.chat.ChatPart
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleCommitCoordinator
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleCommitResult

/** Uses the capsule transaction coordinator for a persisted message that references one staged image. */
object StagedImageMessageCommitCoordinator {
    suspend fun commit(
        attachment: StagedImageAttachmentResult.Staged,
        persist: suspend (ChatPart.Image) -> Unit,
    ): ConversationCapsuleCommitResult = ConversationCapsuleCommitCoordinator.commit(attachment.files) {
        persist(attachment.part)
    }
}
