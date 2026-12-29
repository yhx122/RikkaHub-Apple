package me.rerere.rikkahub.ui.components.richtext

internal fun branchPositionLabel(selectedIndex: Int, alternativeCount: Int): String =
    if (alternativeCount <= 0) "0/0" else "${selectedIndex.coerceIn(0, alternativeCount - 1) + 1}/$alternativeCount"

internal fun shouldShowBranchControls(alternativeCount: Int): Boolean = alternativeCount > 1

internal fun branchControlDescription(action: String, selectedIndex: Int, alternativeCount: Int): String =
    if (alternativeCount <= 0) {
        "$action，无可用分支"
    } else {
        val current = selectedIndex.coerceIn(0, alternativeCount - 1) + 1
        "$action，当前第 $current 个分支，共 $alternativeCount 个分支"
    }
