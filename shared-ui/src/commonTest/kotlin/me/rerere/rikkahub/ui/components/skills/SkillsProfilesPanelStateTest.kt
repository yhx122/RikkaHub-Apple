package me.rerere.rikkahub.ui.components.skills

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.shared.core.skills.StoredSkill
import me.rerere.rikkahub.shared.core.skills.SkillRepositoryResult
import me.rerere.rikkahub.shared.core.skills.IndexedSkill
import me.rerere.rikkahub.shared.core.skills.SkillFrontmatter

class SkillsProfilesPanelStateTest {
    @Test
    fun mapsRepositoryFailuresToActionableMessages() {
        assertEquals(
            "SKILL.md 格式无效，或现有技能数据无法读取。",
            skillRepositoryFailureMessage(SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.INVALID_SKILL)),
        )
        assertEquals(
            "同名技能已存在。",
            skillRepositoryFailureMessage(SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.ALREADY_EXISTS)),
        )
        assertEquals(
            "技能设置未保存，请检查设备存储后重试。",
            skillRepositoryFailureMessage(SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.PERSISTENCE_FAILED)),
        )
    }

    @Test
    fun successfulRepositoryResultDoesNotShowAnError() {
        assertNull(skillRepositoryFailureMessage(SkillRepositoryResult.Success(emptyList())))
    }

    @Test
    fun distinguishesAnEmptyCatalogFromACatalogThatCouldNotBeLoaded() {
        assertEquals("尚未安装技能。", skillCatalogEmptyMessage(loadFailed = false))
        assertEquals("无法确认已安装的技能，请检查存储后重试。", skillCatalogEmptyMessage(loadFailed = true))
    }

    @Test
    fun skillToggleAccessibilityNamesTheSkillAndItsNextAction() {
        assertEquals("启用技能 research", skillToggleAccessibilityLabel("research", enabled = false))
        assertEquals("停用技能 research", skillToggleAccessibilityLabel("research", enabled = true))
        assertEquals("已启用", skillToggleAccessibilityState(enabled = true))
        assertEquals("已停用", skillToggleAccessibilityState(enabled = false))
    }

    @Test
    fun installedSkillSearchMatchesNameOrDescriptionWithoutReordering() {
        val skills = listOf(
            IndexedSkill(SkillFrontmatter("web-research", "Find and summarize primary sources"), "", true),
            IndexedSkill(SkillFrontmatter("translator", "Translate into Finnish"), "", false),
            IndexedSkill(SkillFrontmatter("summarizer", "Summarize a document"), "", true),
        )

        assertEquals(listOf("web-research", "summarizer"), filterInstalledSkills(skills, "  SUM  ").map { it.metadata.name })
        assertEquals(listOf("translator"), filterInstalledSkills(skills, "finnish").map { it.metadata.name })
        assertEquals(skills, filterInstalledSkills(skills, "  "))
        assertEquals(emptyList(), filterInstalledSkills(skills, "missing"))
    }

    @Test
    fun installedSkillSearchCanFilterEnabledAndDisabledSkills() {
        val skills = listOf(
            IndexedSkill(SkillFrontmatter("web-research", "Find primary sources"), "", true),
            IndexedSkill(SkillFrontmatter("translator", "Translate Finnish"), "", false),
            IndexedSkill(SkillFrontmatter("summarizer", "Summarize a document"), "", true),
        )

        assertEquals(
            listOf("web-research", "summarizer"),
            filterInstalledSkills(skills, "", SkillEnablementFilter.ENABLED).map { it.metadata.name },
        )
        assertEquals(
            listOf("translator"),
            filterInstalledSkills(skills, "", SkillEnablementFilter.DISABLED).map { it.metadata.name },
        )
        assertEquals(
            listOf("summarizer"),
            filterInstalledSkills(skills, "sum", SkillEnablementFilter.ENABLED).map { it.metadata.name },
        )
    }

    @Test
    fun bulkRemovalAttemptsEachUniqueSkillAndLeavesFailuresSelectedForRetry() = runTest {
        val calls = mutableListOf<String>()
        val outcome = removeSkillsInOrder(listOf("alpha", "beta", "alpha", "gamma")) { name ->
            calls += name
            if (name == "beta") SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.PERSISTENCE_FAILED)
            else SkillRepositoryResult.Success(emptyList())
        }

        assertEquals(listOf("alpha", "beta", "gamma"), calls)
        assertEquals(setOf("alpha", "gamma"), outcome.removedNames)
        assertEquals(setOf("beta"), outcome.failedNames)
        assertEquals("已移除 2 个技能；1 个未能移除，仍保留在列表中。", skillBulkRemovalMessage(outcome))
    }

    @Test
    fun bulkRemovalReportsWhenNothingCouldBeRemoved() = runTest {
        val outcome = removeSkillsInOrder(listOf("alpha")) {
            SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.PERSISTENCE_FAILED)
        }

        assertEquals("所选技能未移除，请重试。", skillBulkRemovalMessage(outcome))
        assertEquals(setOf("alpha"), outcome.failedNames)
    }

    @Test
    fun bulkEnablementUpdatesEachUniqueSkillAndKeepsFailuresSelected() = runTest {
        val calls = mutableListOf<Pair<String, Boolean>>()
        val latest = listOf(IndexedSkill(SkillFrontmatter("beta", "test"), "", true))
        val outcome = setSkillsEnabledInOrder(listOf("alpha", "beta", "alpha", "gamma"), true) { name, enabled ->
            calls += name to enabled
            if (name == "beta") SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.PERSISTENCE_FAILED)
            else SkillRepositoryResult.Success(latest)
        }

        assertEquals(listOf("alpha" to true, "beta" to true, "gamma" to true), calls)
        assertEquals(latest, outcome.latestSkills)
        assertEquals(setOf("alpha", "gamma"), outcome.updatedNames)
        assertEquals(setOf("beta"), outcome.failedNames)
        assertEquals("已启用 2 个技能；1 个未能更新，仍保留在选择中。", skillBulkEnablementMessage(outcome))
    }

    @Test
    fun bulkEnablementReportsWhenNoSelectedSkillCouldBeUpdated() = runTest {
        val outcome = setSkillsEnabledInOrder(listOf("alpha"), false) { _, _ ->
            SkillRepositoryResult.Failure(SkillRepositoryResult.Reason.PERSISTENCE_FAILED)
        }

        assertEquals("所选技能未能停用，请重试。", skillBulkEnablementMessage(outcome))
        assertEquals(setOf("alpha"), outcome.failedNames)
    }

    @Test
    fun platformStoreJsonPreservesSkillTextAndEnablement() {
        val stored = listOf(StoredSkill(
            "---\nname: demo\ndescription: test\n---\nbody",
            true,
            mapOf("references/guide.md" to "Reference content"),
        ))

        assertEquals(stored, SkillStoreJsonCodec.decode(SkillStoreJsonCodec.encode(stored)))
    }

    @Test
    fun platformStoreReadsLegacySkillRecordsWithoutResources() {
        val legacy = """[{"content":"---\nname: demo\ndescription: test\n---\nbody","enabled":true}]"""
        assertEquals(
            listOf(StoredSkill("---\nname: demo\ndescription: test\n---\nbody", true)),
            SkillStoreJsonCodec.decode(legacy),
        )
    }

    @Test
    fun platformStoreSerializesSkillResourcePathsInStableOrder() {
        val encoded = SkillStoreJsonCodec.encode(
            listOf(StoredSkill("skill", true, mapOf("z/example.md" to "z", "a/guide.md" to "a"))),
        )

        assertTrue(encoded.indexOf("a/guide.md") < encoded.indexOf("z/example.md"))
    }
}
