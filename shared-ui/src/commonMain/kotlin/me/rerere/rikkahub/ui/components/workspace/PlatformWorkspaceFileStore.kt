package me.rerere.rikkahub.ui.components.workspace

import androidx.compose.runtime.Composable
import me.rerere.rikkahub.shared.core.workspace.WorkspaceFileStore

@Composable
expect fun rememberPlatformWorkspaceFileStore(workspaceId: String): WorkspaceFileStore
