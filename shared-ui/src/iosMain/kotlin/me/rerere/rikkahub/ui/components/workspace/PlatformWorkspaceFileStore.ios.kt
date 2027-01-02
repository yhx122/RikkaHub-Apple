package me.rerere.rikkahub.ui.components.workspace

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import me.rerere.rikkahub.shared.core.workspace.AppleAppWorkspaceFileStore
import me.rerere.rikkahub.shared.core.workspace.WorkspaceFileStore

@Composable
actual fun rememberPlatformWorkspaceFileStore(workspaceId: String): WorkspaceFileStore =
    remember(workspaceId) { AppleAppWorkspaceFileStore(workspaceId) }
