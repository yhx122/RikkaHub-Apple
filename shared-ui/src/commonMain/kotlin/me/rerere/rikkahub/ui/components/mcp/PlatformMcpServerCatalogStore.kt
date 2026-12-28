package me.rerere.rikkahub.ui.components.mcp

import androidx.compose.runtime.Composable
import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerCatalogStore

/** Stores credential-free MCP server definitions in the platform's private preferences. */
@Composable
expect fun rememberPlatformMcpServerCatalogStore(): AndroidMcpServerCatalogStore
