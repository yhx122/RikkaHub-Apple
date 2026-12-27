package me.rerere.rikkahub.ui.components.richtext

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals

class ChatCodeTextStyleTest {
    @Test
    fun usesMonospaceWithoutProgrammingLigaturesAndPreservesOtherStyle() {
        val base = TextStyle(fontSize = 15.sp, letterSpacing = 0.2.sp)

        val actual = chatCodeTextStyle(base)

        assertEquals(FontFamily.Monospace, actual.fontFamily)
        assertEquals(CHAT_CODE_FONT_FEATURES, actual.fontFeatureSettings)
        assertEquals(base.fontSize, actual.fontSize)
        assertEquals(base.letterSpacing, actual.letterSpacing)
    }

    @Test
    fun syntaxPaletteFollowsActiveSurfaceBrightness() {
        assertEquals(true, chatCodeUsesDarkPalette(Color(0xFF121212)))
        assertEquals(false, chatCodeUsesDarkPalette(Color(0xFFFDFDFD)))
    }
}
