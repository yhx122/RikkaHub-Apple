package me.rerere.rikkahub.ui.components.migration

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleFileStore

data class PickedCapsuleArchive(val displayName: String, val bytes: ByteArray)

/** Opens the platform archive picker and returns bounded in-memory ZIP bytes. */
@Composable
expect fun CapsuleArchivePickerButton(
    onArchivesPicked: (List<PickedCapsuleArchive>) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
)

@Composable
expect fun rememberPlatformConversationCapsuleFileStore(): ConversationCapsuleFileStore

const val MAX_CAPSULE_ARCHIVE_BYTES = 288L * 1024 * 1024
const val MAX_CAPSULE_SELECTION_BYTES = 512L * 1024 * 1024
