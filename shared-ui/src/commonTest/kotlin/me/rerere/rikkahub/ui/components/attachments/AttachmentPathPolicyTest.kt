package me.rerere.rikkahub.ui.components.attachments

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AttachmentPathPolicyTest {
    @Test
    fun allowsFilesUnderEitherAppPrivateAttachmentRoot() {
        assertTrue(isStrictDescendantPath("/app/files/attachments/image.png", "/app/files/attachments"))
        assertTrue(isStrictDescendantPath("/app/files/rikkahub/capsule-attachments/files/image.png", "/app/files/rikkahub/capsule-attachments/files"))
    }

    @Test
    fun rejectsRootItselfAndSiblingPrefixPaths() {
        assertFalse(isStrictDescendantPath("/app/files/attachments", "/app/files/attachments"))
        assertFalse(isStrictDescendantPath("/app/files/attachments-evil/image.png", "/app/files/attachments"))
        assertFalse(isStrictDescendantPath("/outside/image.png", "/app/files/attachments"))
    }
}
