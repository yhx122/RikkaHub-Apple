package me.rerere.rikkahub.ui.components.migration

import kotlin.test.Test
import kotlin.test.assertEquals

class CapsuleArchiveSaverPolicyTest {
    @Test
    fun suggestedFileNameHasSafeLeafAndZipExtension() {
        assertEquals("rikkahub_export.zip", capsuleArchiveSuggestedFileName("folder/rikkahub_export.zip"))
        assertEquals("conversation-capsule.zip", capsuleArchiveSuggestedFileName("../\\\u0000"))
        assertEquals("export-name.zip", capsuleArchiveSuggestedFileName("export name"))
    }
}
