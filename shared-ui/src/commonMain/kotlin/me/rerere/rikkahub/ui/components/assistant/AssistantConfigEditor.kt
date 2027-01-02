package me.rerere.rikkahub.ui.components.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.shared.core.assistant.AssistantConfigSnapshot
import me.rerere.rikkahub.shared.core.assistant.AssistantCustomHeader
import me.rerere.rikkahub.ui.components.ai.ReasoningLevelPicker

/** Reusable editor for typed Android Assistant settings. Storage remains owned by [onSave]. */
@Composable
fun AssistantConfigEditor(
    snapshot: AssistantConfigSnapshot,
    availableMcpServers: List<AssistantMcpServerOption>,
    availableSkills: List<AssistantSkillOption> = emptyList(),
    saving: Boolean = false,
    onSave: (AssistantConfigSnapshot) -> Unit,
    modifier: Modifier = Modifier,
) {
    var state by remember(snapshot) { mutableStateOf(AssistantConfigEditorState.from(snapshot)) }
    val patchIsValid = state.toPatchOrNull() != null
    val options = remember(availableMcpServers, state.mcpServers) {
        (availableMcpServers + state.mcpServers.filter { selected -> availableMcpServers.none { it.id == selected } }
            .map { AssistantMcpServerOption(it, it) }).distinctBy(AssistantMcpServerOption::id)
    }
    val installedSkillNames = remember(availableSkills) { availableSkills.mapTo(linkedSetOf(), AssistantSkillOption::name) }

    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedTextField(
            value = state.name,
            onValueChange = { state = state.copy(name = it) },
            label = { Text("助手名称") },
            enabled = !saving,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.systemPrompt,
            onValueChange = { state = state.copy(systemPrompt = it) },
            label = { Text("系统提示词") },
            enabled = !saving,
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.messageTemplate,
            onValueChange = { state = state.copy(messageTemplate = it) },
            label = { Text("用户消息模板") },
            supportingText = { Text("使用 {{ message }} 插入用户原始消息。") },
            enabled = !saving,
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        AssistantSwitchRow("允许单独设置对话系统提示词", state.allowConversationSystemPrompt, !saving) {
            state = state.copy(allowConversationSystemPrompt = it)
        }
        AssistantSwitchRow("启用时间提醒", state.enableTimeReminder, !saving) {
            state = state.copy(enableTimeReminder = it)
        }
        if (state.enableTimeReminder) {
            OutlinedTextField(
                value = state.timeReminderIntervalMinutes,
                onValueChange = { state = state.copy(timeReminderIntervalMinutes = it) },
                label = { Text("提醒间隔（分钟，至少 1）") },
                enabled = !saving,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        OutlinedTextField(
            value = state.chatModelId,
            onValueChange = { state = state.copy(chatModelId = it) },
            label = { Text("模型 ID（留空使用全局默认）") },
            enabled = !saving,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.workspaceId,
            onValueChange = { state = state.copy(workspaceId = it) },
            label = { Text("Workspace ID（留空使用无工作区）") },
            enabled = !saving,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        ReasoningLevelPicker(
            level = state.reasoningLevel,
            enabled = !saving,
            onSelected = { state = state.copy(reasoningLevel = it) },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.temperature,
            onValueChange = { state = state.copy(temperature = it) },
            label = { Text("Temperature（留空使用模型默认）") },
            enabled = !saving,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.topP,
            onValueChange = { state = state.copy(topP = it) },
            label = { Text("Top P（留空使用模型默认）") },
            enabled = !saving,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.maxTokens,
            onValueChange = { state = state.copy(maxTokens = it) },
            label = { Text("最大生成 Token 数（留空使用模型默认）") },
            enabled = !saving,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.contextMessageLimit,
            onValueChange = { state = state.copy(contextMessageLimit = it) },
            label = { Text("上下文消息上限（0 表示不限）") },
            enabled = !saving,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        AssistantSwitchRow("流式输出", state.streamOutput, !saving) { state = state.copy(streamOutput = it) }
        AssistantSwitchRow("启用记忆", state.enableMemory, !saving) { state = state.copy(enableMemory = it) }
        AssistantSwitchRow("使用全局记忆", state.useGlobalMemory, !saving && state.enableMemory) { state = state.copy(useGlobalMemory = it) }
        AssistantSwitchRow("自动整理记忆", state.autoConsolidateMemory, !saving && state.enableMemory) { state = state.copy(autoConsolidateMemory = it) }
        AssistantSwitchRow("引用最近对话", state.enableRecentChatsReference, !saving) { state = state.copy(enableRecentChatsReference = it) }
        AssistantSwitchRow("启用联网搜索", state.enableWebSearch, !saving) { state = state.copy(enableWebSearch = it) }

        HorizontalDivider()
        Text("MCP 服务")
        if (options.isEmpty()) Text("暂无可用 MCP 服务")
        options.forEach { option ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Checkbox(
                    checked = option.id in state.mcpServers,
                    enabled = !saving,
                    onCheckedChange = { checked ->
                        state = state.copy(mcpServers = if (checked) state.mcpServers + option.id else state.mcpServers - option.id)
                    },
                )
                Column {
                    Text(option.name)
                    if (option.name != option.id) Text(option.id)
                }
            }
        }

        HorizontalDivider()
        Text("本地工具")
        Text("工具是否可执行取决于当前平台及授权状态。")
        LOCAL_TOOL_OPTIONS.forEach { (wireName, label) ->
            val available = isAssistantLocalToolAvailable(wireName)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Checkbox(
                    checked = wireName in state.localTools,
                    enabled = !saving && available,
                    onCheckedChange = { checked ->
                        state = state.copy(
                            localTools = updateAssistantLocalToolSelection(state.localTools, wireName, checked),
                        )
                    },
                )
                Column {
                    Text(label)
                    if (!available) {
                        Text(
                            "当前平台不可用",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        HorizontalDivider()
        Text("自定义请求头")
        state.customHeaders.forEachIndexed { index, header ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = header.name,
                        onValueChange = { value -> state = state.updateHeader(index) { copy(name = value) } },
                        label = { Text("Header 名称") },
                        enabled = !saving,
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(enabled = !saving, onClick = {
                        state = state.copy(customHeaders = state.customHeaders.filterIndexed { current, _ -> current != index })
                    }) { Text("移除") }
                }
                OutlinedTextField(
                    value = header.value,
                    onValueChange = { value -> state = state.updateHeader(index) { copy(value = value) } },
                    label = { Text("Header 值") },
                    enabled = !saving,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        TextButton(enabled = !saving, onClick = {
            state = state.copy(customHeaders = state.customHeaders + AssistantCustomHeader("", ""))
        }) { Text("添加请求头") }

        HorizontalDivider()
        Text("自定义请求体字段")
        state.customBodies.forEachIndexed { index, body ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = body.key,
                        onValueChange = { value ->
                            state = state.copy(customBodies = state.customBodies.toMutableList().also {
                                it[index] = it[index].copy(key = value)
                            })
                        },
                        label = { Text("JSON 字段名") },
                        enabled = !saving,
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(enabled = !saving, onClick = {
                        state = state.copy(customBodies = state.customBodies.filterIndexed { current, _ -> current != index })
                    }) { Text("移除") }
                }
                OutlinedTextField(
                    value = body.valueJson,
                    onValueChange = { value ->
                        state = state.copy(customBodies = state.customBodies.toMutableList().also {
                            it[index] = it[index].copy(valueJson = value)
                        })
                    },
                    label = { Text("JSON 值") },
                    supportingText = { Text("可输入字符串、数字、布尔值、数组或对象。") },
                    enabled = !saving,
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        TextButton(enabled = !saving, onClick = {
            state = state.copy(customBodies = state.customBodies + AssistantCustomBodyDraft("", "null"))
        }) { Text("添加请求体字段") }

        Text("Skills", style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
        if (availableSkills.isEmpty()) {
            Text("尚未安装 Skill。请先导入 SKILL.md，再为此助手选择。")
        } else {
            availableSkills.sortedBy(AssistantSkillOption::name).forEach { skill ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = skill.name in state.enabledSkills,
                        enabled = !saving,
                        onCheckedChange = { checked ->
                            state = state.setSkillSelected(skill.name, checked, installedSkillNames)
                        },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(skill.name, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
                        if (skill.description.isNotBlank()) {
                            Text(skill.description, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        val uninstalledSkillNames = state.uninstalledSkillNames(installedSkillNames)
        if (uninstalledSkillNames.isNotEmpty()) {
            Text(
                "以下未安装的 Skill 名称来自现有助手配置，保存时会保留，但不会提供给模型：",
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
            )
            uninstalledSkillNames.sorted().forEach { name ->
                Text("• $name（未安装）", color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!patchIsValid) Text("请填写有效的数字；上下文消息上限必须是非负整数。", color = androidx.compose.material3.MaterialTheme.colorScheme.error)
        Text("此编辑器未展示的配置字段会继续保留。")
        Spacer(Modifier.height(2.dp))
        Button(
            enabled = !saving && patchIsValid,
            onClick = { state.applyTo(snapshot)?.let(onSave) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (saving) "保存中…" else "保存助手设置") }
    }
}

private val LOCAL_TOOL_OPTIONS = listOf(
    "javascript_engine" to "JavaScript 引擎",
    "time_info" to "时间信息",
    "clipboard" to "剪贴板",
    "tts" to "语音朗读",
    "ask_user" to "询问用户",
    "screen_time" to "屏幕时间",
    "calendar" to "日历",
    "chart_display" to "图表显示",
    "phone_use" to "手机操作",
)

@Composable
private fun AssistantSwitchRow(label: String, checked: Boolean, enabled: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label)
        Spacer(Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

private fun AssistantConfigEditorState.updateHeader(
    index: Int,
    update: AssistantCustomHeader.() -> AssistantCustomHeader,
): AssistantConfigEditorState = copy(
    customHeaders = customHeaders.toMutableList().also { headers -> headers[index] = headers[index].update() },
)
