package me.rerere.rikkahub.ui.components.skills

import me.rerere.rikkahub.shared.core.skills.SkillRepositoryResult
import me.rerere.rikkahub.shared.core.skills.IndexedSkill

/** User-facing errors for durable Skills catalog operations. */
internal fun skillRepositoryFailureMessage(result: SkillRepositoryResult): String? =
    (result as? SkillRepositoryResult.Failure)?.let { failure ->
        when (failure.reason) {
            SkillRepositoryResult.Reason.INVALID_SKILL -> "SKILL.md 格式无效，或现有技能数据无法读取。"
            SkillRepositoryResult.Reason.ALREADY_EXISTS -> "同名技能已存在。"
            SkillRepositoryResult.Reason.NOT_FOUND -> "技能已不存在，请刷新后重试。"
            SkillRepositoryResult.Reason.PERSISTENCE_FAILED -> "技能设置未保存，请检查设备存储后重试。"
        }
    }

/** Do not tell users the catalog is empty when loading it actually failed. */
internal fun skillCatalogEmptyMessage(loadFailed: Boolean): String =
    if (loadFailed) "无法确认已安装的技能，请检查存储后重试。" else "尚未安装技能。"

internal fun skillToggleAccessibilityLabel(name: String, enabled: Boolean): String =
    "${if (enabled) "停用" else "启用"}技能 $name"

internal fun skillToggleAccessibilityState(enabled: Boolean): String =
    if (enabled) "已启用" else "已停用"

internal enum class SkillEnablementFilter {
    ALL,
    ENABLED,
    DISABLED,
}

/** Search the installed catalogue and optionally narrow it to enabled or disabled skills. */
internal fun filterInstalledSkills(
    skills: List<IndexedSkill>,
    query: String,
    enablement: SkillEnablementFilter = SkillEnablementFilter.ALL,
): List<IndexedSkill> {
    val term = query.trim()
    return skills.filter { skill ->
        val matchesEnablement = when (enablement) {
            SkillEnablementFilter.ALL -> true
            SkillEnablementFilter.ENABLED -> skill.enabled
            SkillEnablementFilter.DISABLED -> !skill.enabled
        }
        matchesEnablement && (term.isEmpty() ||
            skill.metadata.name.contains(term, ignoreCase = true) ||
            skill.metadata.description.contains(term, ignoreCase = true))
    }
}

internal data class SkillBulkRemovalOutcome(
    val latestSkills: List<IndexedSkill>?,
    val removedNames: Set<String>,
    val failedNames: Set<String>,
)

/** Attempts every selected removal and keeps failed names available for a retry. */
internal suspend fun removeSkillsInOrder(
    names: List<String>,
    remove: suspend (String) -> SkillRepositoryResult,
): SkillBulkRemovalOutcome {
    var latestSkills: List<IndexedSkill>? = null
    val removed = linkedSetOf<String>()
    val failed = linkedSetOf<String>()
    names.distinct().forEach { name ->
        when (val result = remove(name)) {
            is SkillRepositoryResult.Success -> {
                latestSkills = result.skills
                removed += name
            }
            is SkillRepositoryResult.Failure -> failed += name
        }
    }
    return SkillBulkRemovalOutcome(latestSkills, removed, failed)
}

internal fun skillBulkRemovalMessage(outcome: SkillBulkRemovalOutcome): String = when {
    outcome.removedNames.isEmpty() -> "所选技能未移除，请重试。"
    outcome.failedNames.isEmpty() -> "已移除 ${outcome.removedNames.size} 个技能。"
    else -> "已移除 ${outcome.removedNames.size} 个技能；${outcome.failedNames.size} 个未能移除，仍保留在列表中。"
}

internal data class SkillBulkEnablementOutcome(
    val latestSkills: List<IndexedSkill>?,
    val updatedNames: Set<String>,
    val failedNames: Set<String>,
    val enabled: Boolean,
)

/** Apply each selected enablement change independently, retaining failures for retry. */
internal suspend fun setSkillsEnabledInOrder(
    names: List<String>,
    enabled: Boolean,
    update: suspend (String, Boolean) -> SkillRepositoryResult,
): SkillBulkEnablementOutcome {
    var latestSkills: List<IndexedSkill>? = null
    val updated = linkedSetOf<String>()
    val failed = linkedSetOf<String>()
    names.distinct().forEach { name ->
        when (val result = update(name, enabled)) {
            is SkillRepositoryResult.Success -> {
                latestSkills = result.skills
                updated += name
            }
            is SkillRepositoryResult.Failure -> failed += name
        }
    }
    return SkillBulkEnablementOutcome(latestSkills, updated, failed, enabled)
}

internal fun skillBulkEnablementMessage(outcome: SkillBulkEnablementOutcome): String {
    val action = if (outcome.enabled) "启用" else "停用"
    return when {
        outcome.updatedNames.isEmpty() -> "所选技能未能$action，请重试。"
        outcome.failedNames.isEmpty() -> "已$action ${outcome.updatedNames.size} 个技能。"
        else -> "已$action ${outcome.updatedNames.size} 个技能；${outcome.failedNames.size} 个未能更新，仍保留在选择中。"
    }
}
