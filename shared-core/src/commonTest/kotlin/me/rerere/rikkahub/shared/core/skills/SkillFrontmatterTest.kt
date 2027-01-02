package me.rerere.rikkahub.shared.core.skills

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class SkillFrontmatterTest {
    @Test
    fun parsesAndroidSkillCreatorFoldedDescriptionAndOptionalCompatibility() {
        val content = """---
            |name: web-research
            |description: >-
            |  Search and verify current facts.
            |  Prefer primary sources.
            |compatibility: Requires a workspace with python3
            |license: MIT
            |---
            |
            |# Instructions
            |Use the skill.
        """.trimMargin()

        val metadata = assertIs<SkillValidationResult.Valid>(SkillValidator.validate(content)).metadata
        assertEquals("web-research", metadata.name)
        assertEquals("Search and verify current facts. Prefer primary sources.", metadata.description)
        assertEquals("Requires a workspace with python3", metadata.compatibility)
        assertEquals("MIT", metadata.extraFields["license"])
    }

    @Test
    fun acceptsNestedOptionalMetadataLikeAndroidSkillManager() {
        val content = """---
            |name: annotated-skill
            |description: Use the skill when metadata accompanies the instructions.
            |metadata:
            |  author: RikkaHub community
            |  version: "1.2"
            |  links:
            |    - https://example.invalid/guide
            |    - https://example.invalid/reference
            |---
            |Instructions remain available.
        """.trimMargin()

        val metadata = assertIs<SkillValidationResult.Valid>(SkillValidator.validate(content)).metadata

        assertEquals("annotated-skill", metadata.name)
        assertEquals("Use the skill when metadata accompanies the instructions.", metadata.description)
    }

    @Test
    fun acceptsQuotedStringScalarsAndRejectsAndroidInvalidNames() {
        val valid = """---
            |name: 'my skill'
            |description: "Use this when: needed # safely"
            |---
        """.trimMargin()
        val metadata = assertIs<SkillValidationResult.Valid>(SkillValidator.validate(valid)).metadata
        assertEquals("my skill", metadata.name)
        assertEquals("Use this when: needed # safely", metadata.description)

        assertInvalid("---\nname: 123\ndescription: valid\n---", SkillValidationError.MissingName)
        assertInvalid("---\nname: .hidden\ndescription: valid\n---", SkillValidationError.NameStartsWithDot)
        assertInvalid("---\nname: a/b\ndescription: valid\n---", SkillValidationError.NameHasInvalidChars)
        assertInvalid("---\nname: \"  padded  \"\ndescription: valid\n---", SkillValidationError.NameHasSurroundingWhitespace)
        assertInvalid("---\nname: good\ndescription: \"\"\n---", SkillValidationError.MissingDescription)
    }

    @Test
    fun rejectsDuplicateOrUnclosedFrontmatterAndKeepsNonFrontmatterOutOfMetadata() {
        assertInvalid("---\nname: first\nname: second\ndescription: valid\n---", SkillValidationError.MalformedFrontmatter)
        assertInvalid("---\nname: missing-close\ndescription: valid", SkillValidationError.MalformedFrontmatter)
        assertInvalid("# no frontmatter\nname: ignored\ndescription: ignored", SkillValidationError.MissingName)
    }

    @Test
    fun rejectsSkillDocumentsLargerThanThePlatformImportLimit() {
        val content = "---\nname: bounded\ndescription: valid\n---\n" +
            "x".repeat(SkillValidator.MAX_CONTENT_BYTES)
        assertInvalid(content, SkillValidationError.ContentTooLarge)
    }

    private fun assertInvalid(content: String, expected: SkillValidationError) {
        val result = assertIs<SkillValidationResult.Invalid>(SkillValidator.validate(content))
        assertEquals(expected, result.error)
    }
}
