package me.rerere.rikkahub.ui.components.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.rikkahub.shared.core.assistant.AssistantCustomHeader
import me.rerere.rikkahub.shared.core.assistant.AssistantConfigSnapshot
import me.rerere.rikkahub.shared.core.assistant.AssistantHeaderCredentialStore
import me.rerere.rikkahub.shared.core.assistant.AssistantPatch
import me.rerere.rikkahub.shared.core.assistant.AssistantProfileCatalog
import me.rerere.rikkahub.shared.core.assistant.AssistantProfileRepository
import me.rerere.rikkahub.shared.core.assistant.PatchField
import me.rerere.rikkahub.shared.core.security.CredentialVault
import kotlin.uuid.Uuid

/** Assistant CRUD panel. Repository owns durable writes; callback lets the host refresh dependent UI. */
@Composable
fun AssistantProfilesPanel(
    repository: AssistantProfileRepository,
    availableMcpServers: List<AssistantMcpServerOption> = emptyList(),
    availableSkills: List<AssistantSkillOption> = emptyList(),
    onCatalogPersisted: (AssistantProfileCatalog) -> Unit = {},
    modifier: Modifier = Modifier,
    credentialVault: CredentialVault? = null,
) {
    val headerCredentialStore = remember(credentialVault) { credentialVault?.let(::AssistantHeaderCredentialStore) }
    val initialLoad = remember(repository) { runCatching(repository::load) }
    var catalog by remember(initialLoad) { mutableStateOf(initialLoad.getOrNull()) }
    var status by remember(initialLoad) {
        mutableStateOf(initialLoad.exceptionOrNull()?.message?.let { "助手配置读取失败：$it" })
    }
    var creatingId by remember(repository) { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    fun refreshAfterWrite() {
        val next = runCatching(repository::load).getOrElse {
            status = "助手已保存，但刷新列表失败：${it.message.orEmpty()}"
            return
        }
        catalog = next
        status = "助手设置已保存。"
        onCatalogPersisted(next)
    }

    fun selectAssistant(id: String) {
        if (!repository.select(id)) {
            status = "无法选择此助手。"
            return
        }
        val next = runCatching(repository::load).getOrNull() ?: return
        catalog = next
        status = null
        onCatalogPersisted(next)
    }

    fun saveAssistant(snapshot: AssistantConfigSnapshot) {
        val normalized = normalizeAssistantProfileForSave(snapshot)
        if (normalized == null) {
            status = "请填写助手名称，并检查数字配置是否有效。"
            return
        }
        saving = true
        val creating = creatingId
        val targetId = creating ?: catalog?.currentAssistantId
        val previousHeaders = targetId?.let { catalog?.entries?.get(it)?.let(::headersOf) }.orEmpty()
        val nextHeaders = headersOf(normalized)
        val sanitized = if (headerCredentialStore == null) normalized else normalized.withAssistantPatch(
            AssistantPatch(customHeaders = PatchField.Set(nextHeaders.map { it.copy(value = "") })),
        )
        fun persist(): Boolean = if (creating != null) {
            repository.create(sanitized)
        } else {
            val id = targetId
            val patch = AssistantConfigEditorState.from(sanitized).toPatchOrNull()?.let { value ->
                value.copy(name = PatchField.Set(AssistantConfigEditorState.from(sanitized).name.trim()))
            }
            id != null && patch != null && repository.update(id, patch)
        }
        val success = if (headerCredentialStore != null && targetId != null) {
            headerCredentialStore.transact(targetId, previousHeaders, nextHeaders, ::persist)
        } else persist()
        saving = false
        if (!success) {
            status = if (creatingId != null) "无法创建助手；ID 可能重复或存储失败。" else "助手未保存；请检查设置或设备存储。"
            return
        }
        val selected = creating == null || repository.select(creating)
        creatingId = null
        refreshAfterWrite()
        if (!selected) status = "助手已创建，但当前选择未能切换。"
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("助手配置", style = MaterialTheme.typography.titleMedium)
        catalog?.let { current ->
            if (current.orderedAssistantIds.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(current.orderedAssistantIds, key = { it }) { id ->
                        val name = (current.entries[id]?.assistant?.get("name") as? JsonPrimitive)
                            ?.contentOrNull?.takeIf(String::isNotBlank) ?: id
                        if (id == current.currentAssistantId) {
                            Button(onClick = {}, enabled = false) { Text(name) }
                        } else OutlinedButton(onClick = { selectAssistant(id) }) { Text(name) }
                    }
                }
            } else Text("暂无助手配置，请创建一个助手。")

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !saving,
                    onClick = {
                        val id = Uuid.random().toString()
                        creatingId = id
                        status = null
                    },
                ) { Text("新建助手") }
                if (creatingId == null && current.currentAssistantId != null) {
                    TextButton(enabled = !saving, onClick = { deleteTarget = current.currentAssistantId }) { Text("删除当前助手") }
                }
                if (creatingId != null) TextButton(enabled = !saving, onClick = { creatingId = null; status = null }) { Text("取消新建") }
            }

            val editorId = creatingId ?: current.currentAssistantId
            val snapshot = if (creatingId != null) newAssistantProfileSnapshot(creatingId!!) else editorId?.let { current.entries[it] }
            if (snapshot != null) {
                val editorSnapshot = if (headerCredentialStore == null || editorId == null) snapshot else {
                    val resolvedHeaders = headersOf(snapshot).map { header ->
                        headerCredentialStore.get(editorId, header.name)?.let { header.copy(value = it) } ?: header
                    }
                    snapshot.withAssistantPatch(AssistantPatch(customHeaders = PatchField.Set(resolvedHeaders)))
                }
                AssistantConfigEditor(
                    snapshot = editorSnapshot,
                    availableMcpServers = availableMcpServers,
                    availableSkills = availableSkills,
                    saving = saving,
                    onSave = ::saveAssistant,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 760.dp),
                )
            }
        }
        status?.let { Text(it, color = if (it.contains("失败") || it.contains("无法") || it.contains("未保存")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
    }

    deleteTarget?.let { id ->
        val label = (catalog?.entries?.get(id)?.assistant?.get("name") as? JsonPrimitive)
            ?.contentOrNull?.takeIf(String::isNotBlank) ?: id
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除助手") },
            text = { Text("确定删除“$label”？") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    val oldHeaders = catalog?.entries?.get(id)?.let(::headersOf).orEmpty()
                    val deleted = if (headerCredentialStore == null) repository.delete(id) else {
                        headerCredentialStore.transact(id, oldHeaders, emptyList()) { repository.delete(id) }
                    }
                    if (deleted) refreshAfterWrite()
                    else status = if ((catalog?.orderedAssistantIds?.size ?: 0) <= 1) "至少保留一个助手。" else "助手删除失败；安全凭据未删除。"
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } },
        )
    }
}

private fun headersOf(snapshot: AssistantConfigSnapshot): List<AssistantCustomHeader> =
    (snapshot.assistant["customHeaders"] as? JsonArray).orEmpty().mapNotNull { value ->
        val header = value as? JsonObject ?: return@mapNotNull null
        val name = (header["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
        val content = (header["value"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        AssistantCustomHeader(name, content)
    }

private fun newAssistantProfileSnapshot(id: String): AssistantConfigSnapshot = AssistantConfigSnapshot.decode(
    """{"assistant":{"id":"$id","name":"新助手","systemPrompt":"","streamOutput":true,"autoConsolidateMemory":true,"contextMessageLimit":0},"conversationConfig":{}}""",
)
