package me.rerere.rikkahub.ui.components.skills

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
expect fun SkillMarkdownPickerButton(
    onSkillFilePicked: (String) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
)
