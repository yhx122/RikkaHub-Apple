package me.rerere.rikkahub.ui.components.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import me.rerere.rikkahub.ui.components.richtext.branchControlDescription
import me.rerere.rikkahub.ui.components.richtext.branchPositionLabel
import me.rerere.rikkahub.ui.components.richtext.shouldShowBranchControls

/** Accessible branch navigation with callbacks carrying the target alternative index. */
@Composable
fun MessageBranchControls(
    selectedIndex: Int,
    alternativeCount: Int,
    enabled: Boolean,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!shouldShowBranchControls(alternativeCount)) return
    val position = branchPositionLabel(selectedIndex, alternativeCount)
    Row(modifier = modifier, horizontalArrangement = Arrangement.Center) {
        TextButton(
            enabled = enabled && selectedIndex > 0,
            onClick = { onSelectIndex(selectedIndex - 1) },
            modifier = Modifier.semantics {
                contentDescription = branchControlDescription("上一分支", selectedIndex, alternativeCount)
                stateDescription = position
            },
        ) { Text("‹") }
        Text(position, style = MaterialTheme.typography.labelMedium)
        TextButton(
            enabled = enabled && selectedIndex < alternativeCount - 1,
            onClick = { onSelectIndex(selectedIndex + 1) },
            modifier = Modifier.semantics {
                contentDescription = branchControlDescription("下一分支", selectedIndex, alternativeCount)
                stateDescription = position
            },
        ) { Text("›") }
    }
}
