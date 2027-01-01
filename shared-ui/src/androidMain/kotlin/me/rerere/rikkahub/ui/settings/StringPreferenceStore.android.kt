package me.rerere.rikkahub.ui.settings

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberPlatformStringPreferenceStore(): StringPreferenceStore {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        val preferences = context.getSharedPreferences("rikkahub_search_settings", Context.MODE_PRIVATE)
        object : StringPreferenceStore {
            override fun getString(key: String, defaultValue: String): String =
                preferences.getString(key, defaultValue) ?: defaultValue

            override fun putString(key: String, value: String) {
                preferences.edit().putString(key, value).apply()
            }
        }
    }
}
