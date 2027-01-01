package me.rerere.rikkahub.ui.components.skills

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import me.rerere.rikkahub.shared.core.skills.SkillPackage

/** Imports a selected skill directory into app-owned storage; no external URI is retained. */
@Composable
expect fun SkillPackagePickerButton(
    onSkillPackagePicked: (SkillPackage) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
)
