package me.rerere.rikkahub.ui.components.mcp

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerCatalogStore
import platform.Foundation.NSUserDefaults

private const val MCP_CATALOG_KEY = "rikkahub.mcp.servers.catalog.json"

@Composable
actual fun rememberPlatformMcpServerCatalogStore(): AndroidMcpServerCatalogStore = remember {
    val defaults = NSUserDefaults.standardUserDefaults
    object : AndroidMcpServerCatalogStore {
        override fun read(): String? = defaults.stringForKey(MCP_CATALOG_KEY)
        override fun write(serializedCatalog: String): Boolean {
            defaults.setObject(serializedCatalog, MCP_CATALOG_KEY)
            return true
        }
    }
}
