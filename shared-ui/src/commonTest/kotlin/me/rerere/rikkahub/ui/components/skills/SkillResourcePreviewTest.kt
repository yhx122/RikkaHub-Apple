package me.rerere.rikkahub.ui.components.skills

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SkillResourcePreviewTest {
    @Test
    fun sortsPathsAndBoundsLongResourceContent() {
        val preview = skillResourcePreviews(
            mapOf("z/example.md" to "short", "a/guide.md" to "x".repeat(MAX_SKILL_PREVIEW_RESOURCE_CHARS + 5)),
        )

        assertEquals(listOf("a/guide.md", "z/example.md"), preview.items.map { it.path })
        assertEquals(MAX_SKILL_PREVIEW_RESOURCE_CHARS, preview.items.first().content.length)
        assertTrue(preview.items.first().isTruncated)
        assertFalse(preview.items.last().isTruncated)
        assertEquals(0, preview.omittedResourceCount)
    }

    @Test
    fun capsNumberOfResourceExcerptsAndReportsOmittedCount() {
        val resources = (0..MAX_SKILL_PREVIEW_RESOURCES).associate { "ref-$it.md" to "value-$it" }

        val preview = skillResourcePreviews(resources)

        assertEquals(MAX_SKILL_PREVIEW_RESOURCES, preview.items.size)
        assertEquals(1, preview.omittedResourceCount)
        assertTrue(preview.items.zipWithNext().all { (left, right) -> left.path < right.path })
    }
}
