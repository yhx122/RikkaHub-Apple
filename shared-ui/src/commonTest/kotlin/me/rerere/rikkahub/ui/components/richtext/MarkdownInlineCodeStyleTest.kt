package me.rerere.rikkahub.ui.components.richtext

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MarkdownInlineCodeStyleTest {
    @Test
    fun inlineCodeUsesBetterTextMonospacePrimaryAndRelativeSize() {
        val primary = Color(0xFF336699)
        val style = markdownInlineCodeStyle(TextStyle(fontSize = 18.sp), primary)

        assertEquals(primary, style.color)
        assertEquals(FontFamily.Monospace, style.fontFamily)
        assertEquals(0.9f, style.fontSize.value)
        assertTrue(style.fontSize.isEm)
    }
}
