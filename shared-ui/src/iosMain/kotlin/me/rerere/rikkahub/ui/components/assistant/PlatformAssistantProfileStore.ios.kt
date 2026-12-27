package me.rerere.rikkahub.ui.components.assistant

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import me.rerere.rikkahub.shared.core.assistant.AssistantProfileStore
import platform.Foundation.NSUserDefaults

private const val ASSISTANTS_CATALOG_KEY = "rikkahub.assistants.catalog.json"

@Composable
actual fun rememberPlatformAssistantProfileStore(): AssistantProfileStore = remember {
    val defaults = NSUserDefaults.standardUserDefaults
    object : AssistantProfileStore {
        override fun read(): String? = defaults.stringForKey(ASSISTANTS_CATALOG_KEY)
        override fun write(serializedCatalog: String): Boolean {
            defaults.setObject(serializedCatalog, ASSISTANTS_CATALOG_KEY)
            return true
        }
    }
}
