package me.rerere.rikkahub.ui.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LatexRenderingPreferenceTest {
    @Test
    fun defaultsToEnabledLikeAndroidDisplaySetting() {
        assertTrue(LatexRenderingPreference(FakeStore()).isEnabled())
    }

    @Test
    fun changeIsWrittenAndReadByANewPreferenceInstance() {
        val store = FakeStore()
        LatexRenderingPreference(store).setEnabled(false)

        assertEquals(false, LatexRenderingPreference(store).isEnabled())
        assertEquals(false, store.values[LATEX_RENDERING_ENABLED_KEY])
    }

    private class FakeStore : BooleanPreferenceStore {
        val values = mutableMapOf<String, Boolean>()
        override fun getBoolean(key: String, defaultValue: Boolean) = values[key] ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) { values[key] = value }
    }
}
