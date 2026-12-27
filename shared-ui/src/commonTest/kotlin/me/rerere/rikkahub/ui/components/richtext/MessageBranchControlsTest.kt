package me.rerere.rikkahub.ui.components.richtext

import kotlin.test.Test
import kotlin.test.assertEquals

class MessageBranchControlsTest {
    @Test
    fun branchControlsAnnouncePositionAndAction() {
        assertEquals("2/4", branchPositionLabel(1, 4))
        assertEquals("下一分支，2/4", branchControlDescription("下一分支", 1, 4))
    }

    @Test
    fun invalidIndicesAreClampedAndEmptyBranchesAreSafe() {
        assertEquals("1/3", branchPositionLabel(-1, 3))
        assertEquals("3/3", branchPositionLabel(9, 3))
        assertEquals("0/0", branchPositionLabel(0, 0))
    }

    @Test
    fun controlsOnlyAppearWhenThereAreAlternativesToNavigate() {
        assertEquals(false, shouldShowBranchControls(0))
        assertEquals(false, shouldShowBranchControls(1))
        assertEquals(true, shouldShowBranchControls(2))
    }
}
