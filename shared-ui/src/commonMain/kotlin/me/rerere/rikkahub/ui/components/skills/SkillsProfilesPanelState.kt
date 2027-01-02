package me.rerere.rikkahub.ui.components.skills

import me.rerere.rikkahub.shared.core.skills.SkillRepositoryResult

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
