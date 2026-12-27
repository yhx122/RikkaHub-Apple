package me.rerere.rikkahub.ui.components.richtext

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.em

/** Matches Android BetterText inline code: primary-colored monospace at 0.9 em, without a pill background. */
internal fun markdownInlineCodeStyle(base: TextStyle, primary: Color): TextStyle = base.copy(
    color = primary,
    fontFamily = FontFamily.Monospace,
    fontSize = 0.9.em,
)
