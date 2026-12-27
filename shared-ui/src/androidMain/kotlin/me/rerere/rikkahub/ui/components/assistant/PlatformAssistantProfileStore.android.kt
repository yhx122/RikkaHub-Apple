package me.rerere.rikkahub.ui.components.assistant

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import me.rerere.rikkahub.shared.core.assistant.AssistantProfileStore

private const val ASSISTANTS_PREFERENCES = "rikkahub_assistants"
private const val ASSISTANTS_CATALOG_KEY = "catalog_json"

@Composable
actual fun rememberPlatformAssistantProfileStore(): AssistantProfileStore {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        val preferences = context.getSharedPreferences(ASSISTANTS_PREFERENCES, Context.MODE_PRIVATE)
        object : AssistantProfileStore {
            override fun read(): String? = preferences.getString(ASSISTANTS_CATALOG_KEY, null)
            override fun write(serializedCatalog: String): Boolean =
                preferences.edit().putString(ASSISTANTS_CATALOG_KEY, serializedCatalog).commit()
        }
    }
}
