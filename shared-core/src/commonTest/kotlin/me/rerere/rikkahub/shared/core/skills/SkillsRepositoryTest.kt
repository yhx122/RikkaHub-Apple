package me.rerere.rikkahub.shared.core.skills

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SkillsRepositoryTest {
    @Test
    fun installsIndexesAndKeepsOriginalSkillDocument() = runTest {
        val source = """---
            |name: summarize
            |description: Summarize supplied text
            |compatibility: iOS
            |---
            |Use the complete skill instructions.
        """.trimMargin()
        val repo = SkillsRepository(MemoryStore())

        val result = assertIs<SkillRepositoryResult.Success>(repo.install(source, enabled = true))
        assertEquals(1, result.skills.size)
        assertEquals("summarize", result.skills.single().metadata.name)
        assertEquals("iOS", result.skills.single().metadata.compatibility)
        assertEquals(source, result.skills.single().content)
        assertEquals(true, result.skills.single().enabled)
    }

    @Test
    fun rejectsInvalidAndDuplicateSkillNames() = runTest {
        val store = MemoryStore()
        val repo = SkillsRepository(store)
        assertEquals(
            SkillRepositoryResult.Reason.INVALID_SKILL,
            assertIs<SkillRepositoryResult.Failure>(repo.install("plain text")).reason,
        )
        val source = skill("search")
        assertIs<SkillRepositoryResult.Success>(repo.install(source))
        assertEquals(
            SkillRepositoryResult.Reason.ALREADY_EXISTS,
            assertIs<SkillRepositoryResult.Failure>(repo.install(source)).reason,
        )
        assertEquals(1, store.documents.size)
    }

    @Test
    fun rejectsNamesThatCouldEscapeOrHideTheInstalledSkillDirectory() = runTest {
        val repo = SkillsRepository(MemoryStore())
        listOf("../escape", "nested/name", "nested\\name", ".hidden", "bad\u0000name").forEach { name ->
            assertEquals(
                SkillRepositoryResult.Reason.INVALID_SKILL,
                assertIs<SkillRepositoryResult.Failure>(repo.install(skill(name))).reason,
            )
        }
        assertEquals(emptyList(), assertIs<SkillRepositoryResult.Success>(repo.load()).skills)
    }

    @Test
    fun replacementUpdatesDocumentAndPreservesEnablement() = runTest {
        val store = MemoryStore()
        val repo = SkillsRepository(store)
        assertIs<SkillRepositoryResult.Success>(repo.install(skill("rewrite", "old instructions"), enabled = true))

        val replacement = skill("rewrite", "new instructions")
        val updated = assertIs<SkillRepositoryResult.Success>(repo.replace(replacement))
        assertEquals(replacement, updated.skills.single().content)
        assertEquals(true, updated.skills.single().enabled)
        assertEquals(SkillRepositoryResult.Reason.NOT_FOUND, assertIs<SkillRepositoryResult.Failure>(repo.replace(skill("missing"))).reason)
        assertEquals(SkillRepositoryResult.Reason.INVALID_SKILL, assertIs<SkillRepositoryResult.Failure>(repo.replace("invalid")).reason)
    }

    @Test
    fun importsAndReplacesBoundedSkillResourcesAlongsideTheMarkdown() = runTest {
        val store = MemoryStore()
        val repo = SkillsRepository(store)
        val markdown = skill("research", "Read [the rubric](references/rubric.md).")
        // Android's SkillPaths resolves this conventional Markdown-relative spelling safely.
        val packageContent = SkillPackage(markdown, mapOf("./references/rubric.md" to "Prefer primary sources."))

        val installed = assertIs<SkillRepositoryResult.Success>(repo.install(packageContent, enabled = true)).skills.single()
        assertEquals("Prefer primary sources.", installed.resources["references/rubric.md"])
        assertEquals(setOf("references/rubric.md"), installed.resources.keys)
        assertEquals(true, installed.enabled)
        assertEquals(installed.resources, assertIs<SkillRepositoryResult.Success>(repo.load()).skills.single().resources)

        val updated = assertIs<SkillRepositoryResult.Success>(repo.replace(
            SkillPackage(skill("research", "Updated."), mapOf("./references/rubric.md" to "Updated rubric.")),
        )).skills.single()
        assertEquals("Updated rubric.", updated.resources["references/rubric.md"])
        assertEquals(true, updated.enabled)
    }

    @Test
    fun loadedAndroidRelativeResourcePathsAreExposedCanonically() = runTest {
        val store = MemoryStore().apply {
            documents = listOf(
                StoredSkill(
                    skill("research"),
                    enabled = true,
                    resources = mapOf("./references/rubric.md" to "Prefer primary sources."),
                ),
            )
        }

        val skill = assertIs<SkillRepositoryResult.Success>(SkillsRepository(store).load()).skills.single()

        assertEquals(mapOf("references/rubric.md" to "Prefer primary sources."), skill.resources)
    }

    @Test
    fun rejectsUnsafeOrOversizedSkillResourceBundlesWithoutReplacingExistingData() = runTest {
        val store = MemoryStore()
        val repo = SkillsRepository(store)
        val original = SkillPackage(skill("safe"), mapOf("guide.md" to "Existing guide"))
        assertIs<SkillRepositoryResult.Success>(repo.install(original, enabled = true))
        val unsafePaths = listOf("../outside", "/absolute", "nested\\escape", "nested//empty", "bad\u0000path")
        unsafePaths.forEach { path ->
            val result = repo.replace(SkillPackage(skill("safe", "Bad update"), mapOf(path to "x")))
            assertEquals(SkillRepositoryResult.Reason.INVALID_SKILL, assertIs<SkillRepositoryResult.Failure>(result).reason)
        }
        val tooLarge = repo.replace(SkillPackage(
            skill("safe", "Bad update"),
            mapOf("large.md" to "x".repeat(SkillPackageValidator.MAX_FILE_BYTES + 1)),
        ))
        assertEquals(SkillRepositoryResult.Reason.INVALID_SKILL, assertIs<SkillRepositoryResult.Failure>(tooLarge).reason)
        val saved = assertIs<SkillRepositoryResult.Success>(repo.load()).skills.single()
        assertEquals(original.resources, saved.resources)
        assertEquals(true, saved.enabled)
    }

    @Test
    fun rejectsResourcePathsThatCollideOnCaseInsensitiveAppleFilesystems() {
        val result = SkillPackageValidator.validate(
            SkillPackage(skill("portable"), mapOf("References/Guide.md" to "one", "references/guide.md" to "two")),
        )

        assertEquals(
            SkillPackageValidationError.InvalidPath,
            assertIs<SkillPackageValidationResult.Invalid>(result).error,
        )
    }

    @Test
    fun rejectsResourceAliasesThatNormalizeToTheSameAndroidPath() {
        val result = SkillPackageValidator.validate(
            SkillPackage(skill("portable"), mapOf("references/guide.md" to "one", "./references/guide.md" to "two")),
        )

        assertEquals(
            SkillPackageValidationError.InvalidPath,
            assertIs<SkillPackageValidationResult.Invalid>(result).error,
        )
    }

    @Test
    fun validatesSkillBundleFileCountAndAggregateByteBoundaries() {
        val allowedResources = (1 until SkillPackageValidator.MAX_FILE_COUNT)
            .associate { "references/$it.md" to "x" }
        assertEquals(
            SkillPackageValidationResult.Valid,
            SkillPackageValidator.validate(SkillPackage(skill("bounded"), allowedResources)),
        )
        val tooManyResources = allowedResources + ("references/overflow.md" to "x")
        assertEquals(
            SkillPackageValidationError.TooManyFiles,
            assertIs<SkillPackageValidationResult.Invalid>(
                SkillPackageValidator.validate(SkillPackage(skill("bounded"), tooManyResources)),
            ).error,
        )
        assertEquals(
            SkillPackageValidationError.PackageTooLarge,
            assertIs<SkillPackageValidationResult.Invalid>(
                SkillPackageValidator.validate(
                    SkillPackage(
                        skill("bounded"),
                        (1..8).associate { "large-$it.md" to "x".repeat(SkillPackageValidator.MAX_FILE_BYTES) },
                    ),
                ),
            ).error,
        )
    }

    @Test
    fun enableDisableAndDeletePersistActualCatalog() = runTest {
        val store = MemoryStore()
        val repo = SkillsRepository(store)
        assertIs<SkillRepositoryResult.Success>(repo.install(skill("translate")))
        assertEquals(true, assertIs<SkillRepositoryResult.Success>(repo.setEnabled("translate", true)).skills.single().enabled)
        assertEquals(false, assertIs<SkillRepositoryResult.Success>(repo.setEnabled("translate", false)).skills.single().enabled)
        assertEquals(emptyList(), assertIs<SkillRepositoryResult.Success>(repo.delete("translate")).skills)
    }

    @Test
    fun enablementAndDeleteSurviveRepositoryRecreation() = runTest {
        val store = MemoryStore()
        val firstRepository = SkillsRepository(store)
        assertIs<SkillRepositoryResult.Success>(firstRepository.install(skill("portable")))
        assertIs<SkillRepositoryResult.Success>(firstRepository.setEnabled("portable", true))

        val reloaded = SkillsRepository(store)
        assertTrue(assertIs<SkillRepositoryResult.Success>(reloaded.load()).skills.single().enabled)
        assertIs<SkillRepositoryResult.Success>(reloaded.delete("portable"))

        val afterDelete = SkillsRepository(store)
        assertEquals(emptyList(), assertIs<SkillRepositoryResult.Success>(afterDelete.load()).skills)
    }

    @Test
    fun enabledSkillsReturnsOnlyStoredEnabledSkillsSelectedForConversation() = runTest {
        val repo = SkillsRepository(MemoryStore())
        assertIs<SkillRepositoryResult.Success>(repo.install(skill("selected"), enabled = true))
        assertIs<SkillRepositoryResult.Success>(repo.install(skill("disabled"), enabled = false))
        assertIs<SkillRepositoryResult.Success>(repo.install(skill("unselected"), enabled = true))

        assertEquals(listOf("selected"), repo.enabledSkills(setOf("selected", "disabled")).map { it.metadata.name })
        assertEquals(emptyList(), repo.enabledSkills(emptySet()))
        assertEquals(listOf("selected", "unselected"), repo.enabledSkills().map { it.metadata.name })
    }

    @Test
    fun selectedSkillCatalogReadFailureIsSurfacedInsteadOfSilentlySkippingInstructions() = runTest {
        val store = MemoryStore().apply { failReads = true }
        val repo = SkillsRepository(store)

        val failure = kotlin.runCatching { repo.enabledSkills(setOf("research")) }.exceptionOrNull()

        val unavailable = assertIs<SkillRepositoryUnavailableException>(failure)
        assertEquals(SkillRepositoryResult.Reason.PERSISTENCE_FAILED, unavailable.reason)
        assertEquals(
            emptyList(),
            repo.enabledSkills(emptySet()),
            "An assistant with no selected Skills should not need to read the catalog",
        )
    }

    @Test
    fun failedWriteDoesNotChangeRepositorySnapshot() = runTest {
        val store = MemoryStore()
        val repo = SkillsRepository(store)
        assertIs<SkillRepositoryResult.Success>(repo.install(skill("review")))
        store.failWrites = true

        val failed = assertIs<SkillRepositoryResult.Failure>(repo.setEnabled("review", true))
        assertEquals(SkillRepositoryResult.Reason.PERSISTENCE_FAILED, failed.reason)
        assertEquals(false, assertIs<SkillRepositoryResult.Success>(repo.load()).skills.single().enabled)
        assertEquals(false, store.documents.single().enabled)
    }

    @Test
    fun failedCatalogRefreshInvalidatesCachedSkillsBeforeLaterMutation() = runTest {
        val store = MemoryStore()
        val repo = SkillsRepository(store)
        assertIs<SkillRepositoryResult.Success>(repo.install(skill("research")))

        val corruptedSnapshot = listOf(StoredSkill("not a skill"))
        store.documents = corruptedSnapshot
        assertEquals(
            SkillRepositoryResult.Reason.INVALID_SKILL,
            assertIs<SkillRepositoryResult.Failure>(repo.load()).reason,
        )

        assertEquals(
            SkillRepositoryResult.Reason.PERSISTENCE_FAILED,
            assertIs<SkillRepositoryResult.Failure>(repo.setEnabled("research", true)).reason,
        )
        assertEquals(corruptedSnapshot, store.documents)
    }

    @Test
    fun invalidOrDuplicatePersistedCatalogIsRejectedAsAWhole() = runTest {
        val invalidStore = MemoryStore().apply { documents = listOf(StoredSkill("not a skill")) }
        assertEquals(
            SkillRepositoryResult.Reason.INVALID_SKILL,
            assertIs<SkillRepositoryResult.Failure>(SkillsRepository(invalidStore).load()).reason,
        )

        val duplicate = skill("duplicate")
        val duplicateStore = MemoryStore().apply {
            documents = listOf(StoredSkill(duplicate, enabled = true), StoredSkill(duplicate))
        }
        assertEquals(
            SkillRepositoryResult.Reason.INVALID_SKILL,
            assertIs<SkillRepositoryResult.Failure>(SkillsRepository(duplicateStore).load()).reason,
        )
        assertEquals(2, duplicateStore.documents.size)
    }

    private fun skill(name: String, body: String = "Instructions for $name.") = "---\nname: $name\ndescription: Skill $name\n---\n$body\n"

    private class MemoryStore : SkillStore {
        var documents: List<StoredSkill> = emptyList()
        var failWrites = false
        var failReads = false
        override suspend fun read(): List<StoredSkill> {
            if (failReads) error("simulated storage failure")
            return documents
        }
        override suspend fun write(skills: List<StoredSkill>): Boolean {
            if (failWrites) return false
            documents = skills.toList()
            return true
        }
    }
}
