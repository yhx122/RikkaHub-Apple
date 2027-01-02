package me.rerere.rikkahub.shared.core.chat

import kotlinx.serialization.Serializable

@Serializable
data class ConversationFolder(
    val id: String,
    val assistantId: String,
    val name: String,
    val sortIndex: Int = 0,
    val createdAt: Long,
)

/** The ordered set of conversations and the conversation currently shown by the chat UI. */
@Serializable
data class ConversationLibrary(
    val conversations: List<ChatConversation>,
    val activeId: String,
    val folders: List<ConversationFolder> = emptyList(),
) {
    init {
        require(conversations.isNotEmpty()) { "A conversation library must contain a conversation" }
        require(conversations.map { it.id }.toSet().size == conversations.size) { "Conversation IDs must be unique" }
        require(activeId in conversations.map { it.id }) { "The active conversation must exist in the library" }
        require(folders.all { it.id.isNotBlank() }) { "Folder ID must not be blank" }
        require(folders.map { it.id }.toSet().size == folders.size) { "Folder IDs must be unique" }
        require(folders.all { it.assistantId.isNotBlank() }) { "Folder assistant ID must not be blank" }
        require(folders.all { it.name.isNotBlank() }) { "Folder name must not be blank" }
        require(conversations.all { conversation ->
            conversation.folderId == null || folders.any { folder ->
                folder.id == conversation.folderId && folder.assistantId == conversation.assistantId
            }
        }) { "Conversation folder must exist and belong to the same assistant" }
        conversations.forEach(::validateConversation)
    }

    val active: ChatConversation
        get() = conversations.single { it.id == activeId }

    fun update(chat: ChatConversation): ConversationLibrary {
        val index = conversations.indexOfFirst { it.id == chat.id }
        require(index >= 0) { "Conversation was not found" }
        return copy(conversations = conversations.toMutableList().also { it[index] = chat })
    }

    /**
     * Keeps a newer composer draft while accepting a concurrently saved message/session snapshot.
     * Session writes can suspend while the user continues typing; merging only this field avoids
     * replacing the newer text with the draft captured when the write began.
     */
    fun mergeLatestDraftFrom(latest: ConversationLibrary, conversationId: String): ConversationLibrary {
        val target = conversations.firstOrNull { it.id == conversationId } ?: return this
        val newer = latest.conversations.firstOrNull { it.id == conversationId } ?: return this
        return if (target.draftText == newer.draftText) this else update(target.copy(draftText = newer.draftText))
    }

    fun create(chat: ChatConversation): ConversationLibrary {
        require(conversations.none { it.id == chat.id }) { "Conversation already exists" }
        validateConversation(chat)
        return copy(conversations = conversations + chat, activeId = chat.id)
    }

    fun createFolder(folder: ConversationFolder): ConversationLibrary {
        require(folder.id.isNotBlank()) { "Folder ID must not be blank" }
        require(folder.name.isNotBlank()) { "Folder name must not be blank" }
        require(folder.assistantId.isNotBlank()) { "Folder assistant ID must not be blank" }
        require(folders.none { it.id == folder.id }) { "Folder already exists" }
        require(conversations.any { it.assistantId == folder.assistantId }) { "Assistant was not found" }
        return copy(folders = folders + folder)
    }

    fun renameFolder(id: String, name: String): ConversationLibrary {
        require(name.isNotBlank()) { "Folder name must not be blank" }
        val folderIndex = folders.indexOfFirst { it.id == id }
        require(folderIndex >= 0) { "Folder was not found" }
        if (folders[folderIndex].name == name) return this
        return copy(folders = folders.toMutableList().also { it[folderIndex] = it[folderIndex].copy(name = name) })
    }

    fun deleteFolder(id: String): ConversationLibrary {
        require(folders.any { it.id == id }) { "Folder was not found" }
        return copy(
            folders = folders.filterNot { it.id == id },
            conversations = conversations.map { conversation ->
                if (conversation.folderId == id) conversation.copy(folderId = null, folderAssignmentModified = true) else conversation
            },
        )
    }

    fun moveToFolder(conversationId: String, folderId: String?): ConversationLibrary {
        val conversation = conversations.firstOrNull { it.id == conversationId }
            ?: error("Conversation was not found")
        if (folderId != null) {
            val folder = folders.firstOrNull { it.id == folderId } ?: error("Folder was not found")
            require(folder.assistantId == conversation.assistantId) {
                "Conversation can only move to a folder owned by the same assistant"
            }
        }
        return if (conversation.folderId == folderId && conversation.folderAssignmentModified) this
        else update(conversation.copy(folderId = folderId, folderAssignmentModified = true))
    }

    /**
     * Creates an independent message-tree prefix ending at [messageId], selects that exact
     * alternative at its node, and makes the fork active. IDs and creation time come from the caller.
     * Attachment parts are retained as-is; platforms that own local attachment files must provide
     * their own copy strategy before deleting either conversation.
     */
    fun forkAtMessage(
        sourceConversationId: String,
        messageId: String,
        newConversationId: String,
        nowEpochMillis: Long,
        newNodeId: (Int) -> String,
        newMessageId: (nodeIndex: Int, alternativeIndex: Int) -> String,
    ): ConversationLibrary {
        val source = conversations.firstOrNull { it.id == sourceConversationId }
            ?: error("Conversation was not found")
        val targetNodeIndex = source.nodes.indexOfFirst { node -> node.alternatives.any { it.id == messageId } }
        require(targetNodeIndex >= 0) { "Message was not found" }
        val targetNode = source.nodes[targetNodeIndex]
        val targetAlternativeIndex = targetNode.alternatives.indexOfFirst { it.id == messageId }
        val prefix = source.nodes.take(targetNodeIndex + 1).mapIndexed { index, node ->
            node.copy(
                id = newNodeId(index),
                alternatives = node.alternatives.mapIndexed { alternativeIndex, message ->
                    message.copy(id = newMessageId(index, alternativeIndex))
                },
                selectedIndex = if (index == targetNodeIndex) targetAlternativeIndex else node.selectedIndex,
            )
        }
        val fork = source.copy(
            id = newConversationId,
            title = nextForkTitle(
                source.title,
                conversations.asSequence()
                    .filter { it.assistantId == source.assistantId }
                    .mapTo(mutableSetOf()) { it.title },
            ),
            nodes = prefix,
            createdAtEpochMillis = nowEpochMillis,
            updatedAtEpochMillis = nowEpochMillis,
            pinned = false,
            draftText = "",
            androidRawPayload = null,
        )
        return create(fork)
    }

    fun select(id: String): ConversationLibrary {
        require(conversations.any { it.id == id }) { "Conversation was not found" }
        return if (activeId == id) this else copy(activeId = id)
    }

    fun rename(id: String, title: String): ConversationLibrary {
        val chat = conversations.firstOrNull { it.id == id } ?: error("Conversation was not found")
        return update(chat.copy(title = title))
    }

    fun setPinned(id: String, pinned: Boolean): ConversationLibrary {
        val chat = conversations.firstOrNull { it.id == id } ?: error("Conversation was not found")
        return if (chat.pinned == pinned) this else update(chat.copy(pinned = pinned))
    }

    fun delete(id: String): ConversationLibrary {
        require(conversations.size > 1) { "The last conversation cannot be deleted" }
        val index = conversations.indexOfFirst { it.id == id }
        require(index >= 0) { "Conversation was not found" }
        val remaining = conversations.toMutableList().also { it.removeAt(index) }
        val nextActive = if (activeId == id) remaining.getOrNull(index)?.id ?: remaining.last().id else activeId
        return copy(conversations = remaining, activeId = nextActive)
    }

    companion object {
        private fun validateConversation(chat: ChatConversation) {
            require(chat.id.isNotBlank()) { "Conversation ID must not be blank" }
            require(chat.assistantId.isNotBlank()) { "Assistant ID must not be blank" }
            require(chat.nodes.all { it.id.isNotBlank() }) { "Message node IDs must not be blank" }
            require(chat.nodes.map { it.id }.toSet().size == chat.nodes.size) { "Message node IDs must be unique" }
            chat.nodes.forEach { node ->
                require(node.alternatives.isNotEmpty()) { "Message nodes must contain an alternative" }
                require(node.selectedIndex in node.alternatives.indices) { "Selected message branch is out of range" }
                require(node.alternatives.all { it.id.isNotBlank() }) { "Message IDs must not be blank" }
                require(node.alternatives.map { it.id }.toSet().size == node.alternatives.size) { "Message IDs must be unique within a node" }
            }
            val messageIds = chat.nodes.flatMap { node -> node.alternatives.map { it.id } }
            require(messageIds.toSet().size == messageIds.size) { "Message IDs must be unique within a conversation" }
        }
    }
}

private val forkTitleSuffixRegex = Regex("""\((\d+)\)$""")

private fun nextForkTitle(sourceTitle: String, existingTitles: Set<String>): String {
    val suffix = forkTitleSuffixRegex.find(sourceTitle)
    val baseTitle = suffix?.let { sourceTitle.removeRange(it.range) } ?: sourceTitle
    val start = suffix?.groupValues?.get(1)?.toIntOrNull()?.plus(1) ?: 1
    return generateSequence(start) { it + 1 }
        .map { "$baseTitle($it)" }
        .first { it !in existingTitles }
}
