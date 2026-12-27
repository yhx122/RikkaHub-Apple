package me.rerere.rikkahub.ui.components.richtext

internal fun branchPositionLabel(selectedIndex: Int, alternativeCount: Int): String =
    if (alternativeCount <= 0) "0/0" else "${selectedIndex.coerceIn(0, alternativeCount - 1) + 1}/$alternativeCount"

internal fun shouldShowBranchControls(alternativeCount: Int): Boolean = alternativeCount > 1

internal fun branchControlDescription(action: String, selectedIndex: Int, alternativeCount: Int): String =
    "$action，${branchPositionLabel(selectedIndex, alternativeCount)}"
