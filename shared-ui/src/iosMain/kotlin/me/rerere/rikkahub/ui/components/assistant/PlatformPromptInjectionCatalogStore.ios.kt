package me.rerere.rikkahub.ui.components.assistant

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import me.rerere.rikkahub.shared.core.assistant.PromptInjectionCatalogStore
import platform.Foundation.NSUserDefaults

private const val PROMPT_INJECTION_CATALOG_KEY = "rikkahub.prompt-injections.catalog.json"

@Composable
actual fun rememberPlatformPromptInjectionCatalogStore(): PromptInjectionCatalogStore = remember {
    val defaults = NSUserDefaults.standardUserDefaults
    object : PromptInjectionCatalogStore {
        override suspend fun read(): String? = defaults.stringForKey(PROMPT_INJECTION_CATALOG_KEY)
        override suspend fun write(serializedCatalog: String): Boolean {
            defaults.setObject(serializedCatalog, PROMPT_INJECTION_CATALOG_KEY)
            return true
        }
    }
}
