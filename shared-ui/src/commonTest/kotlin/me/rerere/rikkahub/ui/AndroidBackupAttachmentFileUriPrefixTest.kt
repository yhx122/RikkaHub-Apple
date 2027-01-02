package me.rerere.rikkahub.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import me.rerere.rikkahub.shared.core.migration.AndroidFullBackupConversationRows
import me.rerere.rikkahub.shared.core.migration.OriginalConversationEntityRow
import me.rerere.rikkahub.shared.core.migration.OriginalMessageNodeRow

class AndroidBackupAttachmentFileUriPrefixTest {
    @Test
    fun derivesFilesDirectoryPrefixForEveryAndroidBackupAttachmentRoot() {
        val filesPrefix = "file:///data/user/0/example/files/"
        for (relativePath in listOf(
            "upload/photo.png",
            "fonts/custom.ttf",
            "skills/team/nested/SKILL.md",
            "media_creation/session/draft/result.png",
        )) {
            val sourceUrl = filesPrefix + relativePath
            assertEquals(filesPrefix, listOf(conversation(sourceUrl)).attachmentFileUriPrefix(), relativePath)
        }
    }

    private fun conversation(sourceUrl: String) = AndroidFullBackupConversationRows(
        conversation = OriginalConversationEntityRow(
            id = "11111111-1111-4111-8111-111111111111",
            assistantId = "22222222-2222-4222-8222-222222222222",
            title = "Attachment path test",
            legacyNodesJson = "[]",
            createAtEpochMillis = 1,
            updateAtEpochMillis = 1,
            chatSuggestionsJson = "[]",
            isPinned = false,
            customSystemPrompt = "",
            modeInjectionIdsJson = "[]",
            lorebookIdsJson = "[]",
            workspaceCwd = "",
            folderId = "",
            configJson = "{}",
            preview = "",
        ),
        messageNodes = listOf(OriginalMessageNodeRow(
            id = "33333333-3333-4333-8333-333333333333",
            conversationId = "11111111-1111-4111-8111-111111111111",
            nodeIndex = 0,
            messagesJson = """[{"parts":[{"type":"image","url":"$sourceUrl"}]}]""",
            selectIndex = 0,
        )),
    )
}
