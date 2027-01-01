package me.rerere.rikkahub.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.Foundation.NSUserDefaults

@Composable
actual fun rememberPlatformStringPreferenceStore(): StringPreferenceStore = remember {
    val defaults = NSUserDefaults.standardUserDefaults
    object : StringPreferenceStore {
        override fun getString(key: String, defaultValue: String): String =
            defaults.stringForKey(key) ?: defaultValue

        override fun putString(key: String, value: String) {
            defaults.setObject(value, forKey = key)
        }
    }
}
