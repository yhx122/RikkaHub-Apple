package me.rerere.rikkahub.ui.settings

import androidx.compose.runtime.Composable

/** Small non-secret string preference boundary for platform settings storage. */
interface StringPreferenceStore {
    fun getString(key: String, defaultValue: String = ""): String
    fun putString(key: String, value: String)
}

@Composable
expect fun rememberPlatformStringPreferenceStore(): StringPreferenceStore
