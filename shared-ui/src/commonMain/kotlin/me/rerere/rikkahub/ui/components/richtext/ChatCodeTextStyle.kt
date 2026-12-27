package me.rerere.rikkahub.ui.components.richtext

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily

/** Matches BetterText code rendering: monospace glyphs with programming ligatures disabled. */
internal fun chatCodeTextStyle(base: TextStyle): TextStyle = base.copy(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = CHAT_CODE_FONT_FEATURES,
)

internal const val CHAT_CODE_FONT_FEATURES = "'calt' 0, 'liga' 0, 'clig' 0"
