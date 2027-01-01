package me.rerere.rikkahub.ui.components.assistant

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import me.rerere.rikkahub.shared.core.assistant.PromptInjectionCatalogStore

private const val PROMPT_INJECTION_PREFERENCES = "rikkahub_prompt_injections"
private const val PROMPT_INJECTION_CATALOG_KEY = "catalog_json"

@Composable
actual fun rememberPlatformPromptInjectionCatalogStore(): PromptInjectionCatalogStore {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        val preferences = context.getSharedPreferences(PROMPT_INJECTION_PREFERENCES, Context.MODE_PRIVATE)
        object : PromptInjectionCatalogStore {
            override suspend fun read(): String? = preferences.getString(PROMPT_INJECTION_CATALOG_KEY, null)
            override suspend fun write(serializedCatalog: String): Boolean =
                preferences.edit().putString(PROMPT_INJECTION_CATALOG_KEY, serializedCatalog).commit()
        }
    }
}
