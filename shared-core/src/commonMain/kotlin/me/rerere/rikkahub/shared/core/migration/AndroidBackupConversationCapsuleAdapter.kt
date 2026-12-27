package me.rerere.rikkahub.shared.core.migration

/** Joins caller-selected backup path resolution to the lossless v1 capsule exporter. */
object AndroidBackupConversationCapsuleAdapter {
    fun exportConversation(
        conversation: OriginalConversationEntityRow,
        nodes: List<OriginalMessageNodeRow>,
        filesDirFileUriPrefix: String,
        archiveRootPrefix: String,
        backupEntries: List<AndroidBackupAttachmentEntry>,
        localFileUrls: Set<String>,
    ): OriginalConversationCapsuleExportResult {
        val resolved = AndroidBackupAttachmentResolver.resolve(
            filesDirFileUriPrefix = filesDirFileUriPrefix,
            archiveRootPrefix = archiveRootPrefix,
            archiveEntries = backupEntries,
            localFileUrls = localFileUrls,
        )
        return when (resolved) {
            is AndroidBackupAttachmentResolutionResult.Invalid ->
                OriginalConversationCapsuleExportResult.Invalid(resolved.issues)
            is AndroidBackupAttachmentResolutionResult.Resolved ->
                OriginalConversationCapsuleExporter.export(conversation, nodes, resolved.attachments)
        }
    }
}
