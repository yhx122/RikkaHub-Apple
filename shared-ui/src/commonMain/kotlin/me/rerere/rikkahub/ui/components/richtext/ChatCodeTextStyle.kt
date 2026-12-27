package me.rerere.rikkahub.ui.components.richtext

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** Matches BetterText code rendering: monospace glyphs with programming ligatures disabled. */
internal fun chatCodeTextStyle(base: TextStyle): TextStyle = base.copy(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = CHAT_CODE_FONT_FEATURES,
)

internal const val CHAT_CODE_FONT_FEATURES = "'calt' 0, 'liga' 0, 'clig' 0"

/** Resolves the syntax palette from the active app surface, including an explicit user theme choice. */
internal fun chatCodeUsesDarkPalette(surface: Color): Boolean = surface.luminance() < 0.5f
