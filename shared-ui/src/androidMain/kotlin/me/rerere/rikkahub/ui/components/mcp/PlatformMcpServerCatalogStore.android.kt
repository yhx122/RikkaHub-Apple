package me.rerere.rikkahub.ui.components.mcp

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerCatalogStore

private const val MCP_PREFERENCES = "rikkahub_mcp_servers"
private const val MCP_CATALOG_KEY = "catalog_json"

@Composable
actual fun rememberPlatformMcpServerCatalogStore(): AndroidMcpServerCatalogStore {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        val preferences = context.getSharedPreferences(MCP_PREFERENCES, Context.MODE_PRIVATE)
        object : AndroidMcpServerCatalogStore {
            override fun read(): String? = preferences.getString(MCP_CATALOG_KEY, null)
            override fun write(serializedCatalog: String): Boolean =
                preferences.edit().putString(MCP_CATALOG_KEY, serializedCatalog).commit()
        }
    }
}
