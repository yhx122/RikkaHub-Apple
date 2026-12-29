package me.rerere.rikkahub.ui.components.skills

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.rerere.rikkahub.shared.core.skills.IndexedSkill
import me.rerere.rikkahub.shared.core.skills.SkillRepositoryResult
import me.rerere.rikkahub.shared.core.skills.SkillsRepository

/**
 * Manages installed SKILL.md documents. The host owns native file selection and returns the
 * selected document text through [onFileSelected]; only repository-validated files appear here.
 */
@Composable
fun SkillsProfilesPanel(
    repository: SkillsRepository,
    onImportSkillFile: (onFileSelected: (String) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    var skills by remember(repository) { mutableStateOf<List<IndexedSkill>>(emptyList()) }
    var status by remember(repository) { mutableStateOf<String?>(null) }
    var loading by remember(repository) { mutableStateOf(true) }
    var deleteTarget by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun reload(showSuccess: String? = null) {
        when (val result = repository.load()) {
            is SkillRepositoryResult.Success -> {
                skills = result.skills
                status = showSuccess
            }
            is SkillRepositoryResult.Failure -> status = skillRepositoryFailureMessage(result)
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

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Skills", style = MaterialTheme.typography.titleMedium)
            Button(onClick = {
                onImportSkillFile { content ->
                    scope.launch {
                        when (val result = repository.install(content)) {
                            is SkillRepositoryResult.Success -> {
                                skills = result.skills
                                status = "已导入技能。"
                            }
                            is SkillRepositoryResult.Failure -> status = skillRepositoryFailureMessage(result)
                        }
                    }
                }
            }) { Text("导入 SKILL.md") }
        }
        Text(
            "导入符合 Agent Skills 格式的 SKILL.md。启用的技能可供助手使用。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (loading) Text("正在读取已安装技能…", style = MaterialTheme.typography.bodyMedium)
        else if (skills.isEmpty()) Text("尚未安装技能。", style = MaterialTheme.typography.bodyMedium)
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(skills, key = { it.metadata.name }) { skill ->
                SkillCard(
                    skill = skill,
                    onEnabledChange = { enabled ->
                        updateSkill({ repository.setEnabled(skill.metadata.name, enabled) }, "技能状态已保存。")
                    },
                    onRemove = { deleteTarget = skill.metadata.name },
                )
            }
        }
        status?.let { message ->
            Text(
                message,
                color = if (message.contains("失败") || message.contains("无效") || message.contains("未保存")) {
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
            text = { Text("确定移除“$name”？移除后，技能文件将从应用保存的目录中删除。") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    updateSkill({ repository.delete(name) }, "技能已移除。")
                }) { Text("移除") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun SkillCard(
    skill: IndexedSkill,
    onEnabledChange: (Boolean) -> Unit,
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
                Switch(checked = skill.enabled, onCheckedChange = onEnabledChange)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OutlinedButton(onClick = onRemove) { Text("移除") }
            }
        }
    }
}
