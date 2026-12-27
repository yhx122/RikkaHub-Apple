package me.rerere.rikkahub.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.Foundation.NSUserDefaults

@Composable
actual fun rememberPlatformBooleanPreferenceStore(): BooleanPreferenceStore = remember {
    val defaults = NSUserDefaults.standardUserDefaults
    object : BooleanPreferenceStore {
        override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
            if (defaults.objectForKey(key) == null) defaultValue else defaults.boolForKey(key)

        override fun putBoolean(key: String, value: Boolean) {
            defaults.setBool(value, forKey = key)
        }
    }
}
