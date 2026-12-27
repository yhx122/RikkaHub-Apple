package me.rerere.rikkahub.ui.settings

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberPlatformBooleanPreferenceStore(): BooleanPreferenceStore {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        val preferences = context.getSharedPreferences("rikkahub_display_settings", Context.MODE_PRIVATE)
        object : BooleanPreferenceStore {
            override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
                preferences.getBoolean(key, defaultValue)

            override fun putBoolean(key: String, value: Boolean) {
                preferences.edit().putBoolean(key, value).apply()
            }
        }
    }
}
