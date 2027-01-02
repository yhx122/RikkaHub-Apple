package me.rerere.rikkahub.ui.components.workspace

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import me.rerere.rikkahub.shared.core.workspace.AndroidAppWorkspaceFileStore
import me.rerere.rikkahub.shared.core.workspace.WorkspaceFileStore

@Composable
actual fun rememberPlatformWorkspaceFileStore(workspaceId: String): WorkspaceFileStore {
    val context = LocalContext.current.applicationContext
    return remember(context, workspaceId) { AndroidAppWorkspaceFileStore(context.filesDir, workspaceId) }
}
