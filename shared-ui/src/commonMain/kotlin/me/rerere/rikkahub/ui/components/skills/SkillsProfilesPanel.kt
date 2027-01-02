package me.rerere.rikkahub.ui.components.skills

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.rerere.rikkahub.shared.core.skills.IndexedSkill
import me.rerere.rikkahub.shared.core.skills.SkillRepositoryResult
import me.rerere.rikkahub.shared.core.skills.SkillPackage
import me.rerere.rikkahub.shared.core.skills.SkillValidationResult
import me.rerere.rikkahub.shared.core.skills.SkillValidator
import me.rerere.rikkahub.shared.core.skills.SkillsRepository

/**
 * Manages installed SKILL.md documents. Platform document pickers return file text; only
 * repository-validated documents appear in the catalog.
 */
@Composable
fun SkillsProfilesPanel(
    repository: SkillsRepository,
    modifier: Modifier = Modifier,
) {
    var skills by remember(repository) { mutableStateOf<List<IndexedSkill>>(emptyList()) }
    var status by remember(repository) { mutableStateOf<String?>(null) }
    var loading by remember(repository) { mutableStateOf(true) }
    var catalogLoadFailed by remember(repository) { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<String?>(null) }
    var previewTarget by remember { mutableStateOf<IndexedSkill?>(null) }
    var replaceTarget by remember { mutableStateOf<String?>(null) }
    var pendingReplacement by remember { mutableStateOf<SkillPackage?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun reload(showSuccess: String? = null) {
        when (val result = repository.load()) {
            is SkillRepositoryResult.Success -> {
                skills = result.skills
                status = showSuccess
                catalogLoadFailed = false
            }
            is SkillRepositoryResult.Failure -> {
                status = skillRepositoryFailureMessage(result)
                catalogLoadFailed = true
            }
        }
        loading = false
    }

    LaunchedEffect(repository) { reload() }

    fun updateSkill(operation: suspend () -> SkillRepositoryResult, success: String) {
        scope.launch {
            when (val result = operation()) {
                is SkillRepositoryResult.Success -> {
                    skills = result.skills
                    status = success
                }
                is SkillRepositoryResult.Failure -> status = skillRepositoryFailureMessage(result)
            }
        }
    }

    fun importSkill(packageContent: SkillPackage) {
        importSkillPackage(
            packageContent = packageContent,
            skills = skills,
            onReplace = { name, replacement ->
                replaceTarget = name
                pendingReplacement = replacement
            },
            onInstall = { newSkill ->
                scope.launch {
                    when (val result = repository.install(newSkill)) {
                        is SkillRepositoryResult.Success -> {
                            skills = result.skills
                            status = "已导入技能。"
                        }
                        is SkillRepositoryResult.Failure -> status = skillRepositoryFailureMessage(result)
                    }
                }
            },
        )
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Skills", style = MaterialTheme.typography.titleMedium)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SkillMarkdownPickerButton(
                    onSkillFilePicked = { content -> importSkill(SkillPackage(content)) },
                    onError = { status = it },
                    modifier = Modifier.weight(1f),
                )
                SkillPackagePickerButton(
                    onSkillPackagePicked = ::importSkill,
                    onError = { status = it },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            "可导入 SKILL.md 或完整技能目录；目录中的引用文件会安全复制到应用保存区，供助手按需读取。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (loading) Text("正在读取已安装技能…", style = MaterialTheme.typography.bodyMedium)
        else if (skills.isEmpty()) {
            Text(skillCatalogEmptyMessage(catalogLoadFailed), style = MaterialTheme.typography.bodyMedium)
            if (catalogLoadFailed) {
                OutlinedButton(onClick = {
                    loading = true
                    status = null
                    scope.launch { reload() }
                }) {
                    Text("重试读取")
                }
            }
        } else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(skills, key = { it.metadata.name }) { skill ->
                SkillCard(
                    skill = skill,
                    onEnabledChange = { enabled ->
                        updateSkill({ repository.setEnabled(skill.metadata.name, enabled) }, "技能状态已保存。")
                    },
                    onPreview = { previewTarget = skill },
                    onRemove = { deleteTarget = skill.metadata.name },
                )
            }
        }
        status?.let { message ->
            Text(
                message,
                color = if (message.contains("失败") || message.contains("无效") || message.contains("未保存") || message.contains("无法")) {
                    MaterialTheme.colorScheme.error
                } else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }

    deleteTarget?.let { name ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("移除技能") },
            text = { Text("确定从应用保存的技能列表中移除“$name”？") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    updateSkill({ repository.delete(name) }, "技能已移除。")
                }) { Text("移除") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } },
        )
    }

    previewTarget?.let { skill ->
        AlertDialog(
            onDismissRequest = { previewTarget = null },
            title = { Text(skill.metadata.name) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(skill.metadata.description, style = MaterialTheme.typography.bodyMedium)
                    skill.metadata.compatibility?.takeIf { it.isNotBlank() }?.let { compatibility ->
                        Text("兼容性：$compatibility", style = MaterialTheme.typography.bodySmall)
                    }
                    val resourcePreview = skillResourcePreviews(skill.resources)
                    if (resourcePreview.items.isNotEmpty()) {
                        Text("引用文件内容", style = MaterialTheme.typography.labelMedium)
                        resourcePreview.items.forEach { resource ->
                            Text(resource.path, style = MaterialTheme.typography.bodySmall)
                            Text(resource.content, style = MaterialTheme.typography.bodySmall)
                            if (resource.isTruncated) {
                                Text("内容较长，预览已截断。", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (resourcePreview.omittedResourceCount > 0) {
                            Text(
                                "另有 ${resourcePreview.omittedResourceCount} 个引用文件未显示。",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                    Text("SKILL.md 原文", style = MaterialTheme.typography.labelMedium)
                    Text(skill.content, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { previewTarget = null }) { Text("关闭") }
            },
        )
    }

    replaceTarget?.let { name ->
        AlertDialog(
            onDismissRequest = {
                replaceTarget = null
                pendingReplacement = null
            },
            title = { Text("更新技能") },
            text = { Text("已安装“$name”。用所选内容更新技能及其引用文件，并保留当前启用状态？") },
            confirmButton = {
                TextButton(onClick = {
                    val packageContent = pendingReplacement
                    replaceTarget = null
                    pendingReplacement = null
                    if (packageContent != null) updateSkill({ repository.replace(packageContent) }, "技能已更新。")
                }) { Text("更新") }
            },
            dismissButton = {
                TextButton(onClick = {
                    replaceTarget = null
                    pendingReplacement = null
                }) { Text("取消") }
            },
        )
    }
}

private fun importSkillPackage(
    packageContent: SkillPackage,
    skills: List<IndexedSkill>,
    onReplace: (String, SkillPackage) -> Unit,
    onInstall: (SkillPackage) -> Unit,
) {
    val metadata = (SkillValidator.validate(packageContent.skillMarkdown) as? SkillValidationResult.Valid)?.metadata
    if (metadata != null && skills.any { it.metadata.name == metadata.name }) onReplace(metadata.name, packageContent)
    else onInstall(packageContent)
}

@Composable
private fun SkillCard(
    skill: IndexedSkill,
    onEnabledChange: (Boolean) -> Unit,
    onPreview: () -> Unit,
    onRemove: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(skill.metadata.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        skill.metadata.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = skill.enabled,
                    onCheckedChange = onEnabledChange,
                    modifier = Modifier.semantics {
                        contentDescription = skillToggleAccessibilityLabel(skill.metadata.name, skill.enabled)
                        stateDescription = skillToggleAccessibilityState(skill.enabled)
                    },
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onPreview) { Text("查看") }
                OutlinedButton(onClick = onRemove) { Text("移除") }
            }
        }
    }
}
