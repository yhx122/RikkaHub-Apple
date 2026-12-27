package me.rerere.rikkahub.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/** Minimal persistent Boolean preference boundary implemented with platform settings storage. */
interface BooleanPreferenceStore {
    fun getBoolean(key: String, defaultValue: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
}

internal const val LATEX_RENDERING_ENABLED_KEY = "display.enableLatexRendering"
internal const val LATEX_RENDERING_ENABLED_DEFAULT = true

class LatexRenderingPreference(private val store: BooleanPreferenceStore) {
    fun isEnabled(): Boolean = store.getBoolean(LATEX_RENDERING_ENABLED_KEY, LATEX_RENDERING_ENABLED_DEFAULT)

    fun setEnabled(enabled: Boolean) {
        store.putBoolean(LATEX_RENDERING_ENABLED_KEY, enabled)
    }
}

data class LatexRenderingSettingState(
    val enabled: Boolean,
    val onEnabledChange: (Boolean) -> Unit,
)

@Composable
expect fun rememberPlatformBooleanPreferenceStore(): BooleanPreferenceStore

/** Returns the persisted choice and writes every change through to Android SharedPreferences/iOS UserDefaults. */
@Composable
fun rememberLatexRenderingSetting(): LatexRenderingSettingState {
    val store = rememberPlatformBooleanPreferenceStore()
    val preference = androidx.compose.runtime.remember(store) { LatexRenderingPreference(store) }
    var enabled by androidx.compose.runtime.remember(store) {
        androidx.compose.runtime.mutableStateOf(preference.isEnabled())
    }
    val update: (Boolean) -> Unit = androidx.compose.runtime.remember(preference) {
        { value ->
            preference.setEnabled(value)
            enabled = value
        }
    }
    return LatexRenderingSettingState(enabled = enabled, onEnabledChange = update)
}
