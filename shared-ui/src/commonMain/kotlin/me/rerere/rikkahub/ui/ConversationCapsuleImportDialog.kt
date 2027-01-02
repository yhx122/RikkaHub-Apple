package me.rerere.rikkahub.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import me.rerere.rikkahub.shared.core.chat.ChatConversation
import me.rerere.rikkahub.shared.core.chat.ConversationLibrary
import me.rerere.rikkahub.shared.core.migration.ConversationCapsuleStagedFiles
import me.rerere.rikkahub.shared.core.migration.ConversationLibraryImportResult
import me.rerere.rikkahub.shared.core.migration.AndroidBackupSettingsDecodeResult
import me.rerere.rikkahub.shared.core.migration.AndroidBackupSettingsJsonDecoder
import me.rerere.rikkahub.shared.core.migration.AndroidFullBackupZipReadResult
import me.rerere.rikkahub.shared.core.migration.AndroidFullBackupZipReader
import me.rerere.rikkahub.shared.core.migration.AndroidFullBackupSqliteDecoder
import me.rerere.rikkahub.shared.core.migration.AndroidFullBackupMemoryRow
import me.rerere.rikkahub.shared.core.migration.AndroidFullBackupConversationImportAdapter
import me.rerere.rikkahub.shared.core.migration.AndroidFullBackupConversationPrepareResult
import me.rerere.rikkahub.shared.core.migration.AndroidBackupSettingsImportAdapter
import me.rerere.rikkahub.shared.core.migration.AndroidBackupSettingsImportPlan
import me.rerere.rikkahub.shared.core.migration.AndroidBackupSettingsApplyResult
import me.rerere.rikkahub.shared.core.migration.AndroidMcpServerCatalogRepository
import me.rerere.rikkahub.shared.core.assistant.AssistantProfileStore
import me.rerere.rikkahub.shared.core.provider.ProviderProfileRepository
import me.rerere.rikkahub.shared.core.migration.ImportedOriginalConversationCapsule
import me.rerere.rikkahub.shared.core.migration.OriginalConversationCapsuleImportResult
import me.rerere.rikkahub.shared.core.migration.OriginalConversationCapsuleZipImporter
import me.rerere.rikkahub.shared.core.migration.PreparedConversationLibraryImport
import me.rerere.rikkahub.shared.core.migration.toChatConversation
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.rerere.rikkahub.ui.components.migration.CapsuleArchivePickerButton
import me.rerere.rikkahub.ui.components.migration.AndroidBackupPreviewSummary
import me.rerere.rikkahub.ui.components.migration.summarizeAndroidFolderNames
import me.rerere.rikkahub.ui.components.migration.PickedCapsuleArchive
import me.rerere.rikkahub.ui.components.migration.capsuleConversationIsSelectable
import me.rerere.rikkahub.ui.components.migration.selectableCapsuleReviewKeys
import me.rerere.rikkahub.ui.components.migration.capsuleReviewSelectionSummary
import me.rerere.rikkahub.ui.components.migration.summarizeAndroidFullBackup
import me.rerere.rikkahub.ui.components.migration.androidBackupModelPreferencePreview
import me.rerere.rikkahub.ui.components.migration.capsuleConversationContentPreview
import me.rerere.rikkahub.ui.components.migration.capsuleConversationAttachmentPreview
import me.rerere.rikkahub.ui.components.migration.capsuleConversationReviewCounts
import me.rerere.rikkahub.ui.components.migration.capsuleImportIssueMessage
import me.rerere.rikkahub.ui.components.migration.capsuleArchiveImportFailure
import me.rerere.rikkahub.ui.components.migration.rollbackCapsuleReviewFiles
import me.rerere.rikkahub.ui.components.migration.rememberPlatformConversationCapsuleFileStore
import me.rerere.rikkahub.shared.core.memory.StoredMemoryFile

private data class CapsuleReviewItem(
    val key: Int,
    val archiveName: String,
    val conversation: ChatConversation?,
    val stagedFiles: ConversationCapsuleStagedFiles?,
    val issue: String? = null,
    val androidBackupPreview: AndroidBackupPreviewSummary? = null,
    val androidSettingsPlan: AndroidBackupSettingsImportPlan? = null,
    val androidMemoryFiles: List<StoredMemoryFile> = emptyList(),
)

private data class AndroidBackupApplyRequest(
    val settingsPlan: AndroidBackupSettingsImportPlan?,
    val memoryFiles: List<StoredMemoryFile>,
)

@Composable
internal fun ConversationCapsuleImportDialog(
    library: ConversationLibrary,
    enabled: Boolean,
    assistantStore: AssistantProfileStore,
    providerRepository: ProviderProfileRepository,
    mcpServerRepository: AndroidMcpServerCatalogRepository? = null,
    onDismiss: () -> Unit,
    onImport: suspend (List<PreparedConversationLibraryImport>) -> ConversationLibraryImportResult,
    onApplyAndroidSettings: suspend (AndroidBackupSettingsImportPlan?, List<StoredMemoryFile>) -> AndroidBackupSettingsApplyResult,
) {
    val fileStore = rememberPlatformConversationCapsuleFileStore()
    val scope = rememberCoroutineScope()
    val reviewItems = remember { mutableStateListOf<CapsuleReviewItem>() }
    val existingConversationIds = remember(library.conversations) { library.conversations.mapTo(mutableSetOf()) { it.id } }
    var selectedKeys by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var pickedArchives by remember { mutableStateOf<List<PickedCapsuleArchive>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var settingsPlanToConfirm by remember { mutableStateOf<AndroidBackupApplyRequest?>(null) }

    LaunchedEffect(pickedArchives) {
        if (pickedArchives.isEmpty()) return@LaunchedEffect
        loading = true
        status = null
        statusIsError = false
        val parsed = mutableListOf<CapsuleReviewItem>()
        var nextReviewKey = 0
        try {
            pickedArchives.forEach { archive ->
                // Keep the result delivery atomic with registering its staged files below. If the
                // caller is cancelled while switching dispatchers, a completed import result can
                // otherwise be dropped before `parsed` owns the rollback handle.
                val result = withContext(NonCancellable + Dispatchers.Default) {
                    OriginalConversationCapsuleZipImporter.importZip(archive.bytes, fileStore)
                }
                parsed.addAll(when (result) {
                    is OriginalConversationCapsuleImportResult.Valid -> listOf(result.capsule.toReviewItem(nextReviewKey++, archive.displayName))
                    is OriginalConversationCapsuleImportResult.Invalid -> {
                        when (val backup = withContext(Dispatchers.Default) {
                            AndroidFullBackupZipReader.read(archive.bytes)
                        }) {
                            is AndroidFullBackupZipReadResult.Valid -> {
                                when (val settings = AndroidBackupSettingsJsonDecoder.decode(backup.backup.settingsJson)) {
                                    is AndroidBackupSettingsDecodeResult.Valid -> {
                                        val preview = summarizeAndroidFullBackup(backup.backup, settings.document)
                                        val settingsPlan = withContext(Dispatchers.Default) {
                                            AndroidBackupSettingsImportAdapter.prepare(
                                                document = settings.document,
                                                assistantStore = assistantStore,
                                                providerRepository = providerRepository,
                                                mcpServerRepository = mcpServerRepository,
                                            )
                                        }
                                        val databaseBytes = backup.backup.databaseBytes
                                        if (databaseBytes == null) {
                                            listOf(CapsuleReviewItem(
                                                key = nextReviewKey++, archiveName = archive.displayName,
                                                conversation = null, stagedFiles = null, androidBackupPreview = preview,
                                                issue = "备份未包含会话数据库；仅显示结构预览。",
                                                androidSettingsPlan = settingsPlan,
                                            ))
                                        } else {
                                            when (val decoded = withContext(Dispatchers.Default) {
                                                AndroidFullBackupSqliteDecoder.decode(databaseBytes, backup.backup.walBytes)
                                            }) {
                                                is me.rerere.rikkahub.shared.core.migration.AndroidFullBackupSqliteDecodeResult.Invalid -> listOf(
                                                    CapsuleReviewItem(
                                                        key = nextReviewKey++, archiveName = archive.displayName,
                                                        conversation = null, stagedFiles = null, androidBackupPreview = preview,
                                                        issue = "Android 会话数据库无法读取：${decoded.issues.joinToString("；")}",
                                                        androidSettingsPlan = settingsPlan,
                                                    ),
                                                )
                                                is me.rerere.rikkahub.shared.core.migration.AndroidFullBackupSqliteDecodeResult.Valid -> {
                                                    val memoryFiles = decoded.memoryFiles.map { row ->
                                                        StoredMemoryFile(row.assistantId, row.path, row.content, row.updatedAt)
                                                    }
                                                    if (decoded.conversations.isEmpty()) listOf(CapsuleReviewItem(
                                                        key = nextReviewKey++, archiveName = archive.displayName,
                                                        conversation = null, stagedFiles = null, androidBackupPreview = preview,
                                                        issue = "备份数据库中没有可导入会话。",
                                                        androidSettingsPlan = settingsPlan,
                                                        androidMemoryFiles = memoryFiles,
                                                    )) else {
                                                        when (val prepared = withContext(NonCancellable + Dispatchers.Default) {
                                                            AndroidFullBackupConversationImportAdapter.prepare(
                                                                rows = decoded.conversations,
                                                                backupFiles = backup.backup.files,
                                                                filesDirFileUriPrefix = decoded.conversations.attachmentFileUriPrefix()
                                                                    ?: "file:///android/files/",
                                                                archiveRootPrefix = "",
                                                                fileStore = fileStore,
                                                                favorites = decoded.favorites,
                                                            )
                                                        }) {
                                                            is AndroidFullBackupConversationPrepareResult.Invalid -> listOf(CapsuleReviewItem(
                                                                key = nextReviewKey++, archiveName = archive.displayName,
                                                                conversation = null, stagedFiles = null, androidBackupPreview = preview,
                                                                issue = "备份会话无法安全暂存：${prepared.issues.joinToString("；")}" +
                                                                    if (prepared.rollbackFailed) "（部分附件清理失败）" else "",
                                                                androidSettingsPlan = settingsPlan,
                                                                androidMemoryFiles = memoryFiles,
                                                            ))
                                                            is AndroidFullBackupConversationPrepareResult.Prepared -> prepared.conversations.map { item ->
                                                                CapsuleReviewItem(
                                                                    key = nextReviewKey++, archiveName = archive.displayName,
                                                                    conversation = item.conversation, stagedFiles = item.stagedFiles,
                                                                )
                                                            }.let { imports ->
                                                                val folderNames = summarizeAndroidFolderNames(prepared.conversations.map { it.conversation })
                                                                listOf(CapsuleReviewItem(
                                                                    key = nextReviewKey++, archiveName = archive.displayName,
                                                                    conversation = null, stagedFiles = null,
                                                                    androidBackupPreview = preview.copy(
                                                                        importedFolderNames = folderNames,
                                                                        favoriteCount = decoded.favorites.size,
                                                                    ),
                                                                    androidSettingsPlan = settingsPlan,
                                                                    androidMemoryFiles = memoryFiles,
                                                                )) + imports
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    is AndroidBackupSettingsDecodeResult.Invalid -> listOf(CapsuleReviewItem(
                                        key = nextReviewKey++,
                                        archiveName = archive.displayName,
                                        conversation = null,
                                        stagedFiles = null,
                                        issue = "Android 备份 settings.json 无效：${settings.issues.joinToString("；")}",
                                    ))
                                }
                            }
                            is AndroidFullBackupZipReadResult.Invalid -> listOf(CapsuleReviewItem(
                                key = nextReviewKey++,
                                archiveName = archive.displayName,
                                conversation = null,
                                stagedFiles = null,
                                issue = capsuleArchiveImportFailure(
                                    capsuleIssues = listOf(capsuleImportIssueMessage(result.issues)),
                                    androidBackupIssues = backup.issues,
                                ),
                            ))
                        }
                    }
                })
                coroutineContext.ensureActive()
            }
            reviewItems.clear()
            reviewItems.addAll(parsed)
            selectedKeys = parsed.filter { item ->
                item.conversation?.id?.let { capsuleConversationIsSelectable(it, existingConversationIds) } == true
            }.mapTo(mutableSetOf()) { it.key }
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                rollbackCapsuleReviewFiles(parsed.mapNotNull { it.stagedFiles })
            }
            throw cancelled
        } catch (_: Exception) {
            val cleanupFailed = rollbackCapsuleReviewFiles(parsed.mapNotNull { it.stagedFiles })
            reviewItems.clear()
            selectedKeys = emptySet()
            pickedArchives = emptyList()
            status = if (cleanupFailed) {
                "归档预览失败，且部分暂存附件清理失败；重启后会清理遗留数据。请重新选择归档。"
            } else {
                "归档预览失败，暂存附件已清理。请重新选择归档后重试。"
            }
            statusIsError = true
        } finally {
            loading = false
        }
    }

    fun cancelAndClose() {
        if (loading || importing) return
        settingsPlanToConfirm = null
        importing = true
        scope.launch {
            val cleanupFailed = withContext(NonCancellable) {
                rollbackCapsuleReviewFiles(reviewItems.mapNotNull { it.stagedFiles })
            }
            reviewItems.clear()
            importing = false
            if (cleanupFailed) {
                status = "已取消导入，但部分暂存附件清理失败；重启后会清理遗留暂存数据。"
                statusIsError = true
            } else {
                onDismiss()
            }
        }
    }

    fun chooseDifferentArchives() {
        if (loading || importing) return
        settingsPlanToConfirm = null
        importing = true
        scope.launch {
            val cleanupFailed = withContext(NonCancellable) {
                rollbackCapsuleReviewFiles(reviewItems.mapNotNull { it.stagedFiles })
            }
            reviewItems.clear()
            selectedKeys = emptySet()
            pickedArchives = emptyList()
            importing = false
            statusIsError = cleanupFailed
            status = if (cleanupFailed) {
                "已清除审核清单，但暂存附件清理失败；重启后会清理遗留数据。现在可以重新选择归档。"
            } else {
                null
            }
        }
    }

    fun importSelected() {
        if (loading || importing || !enabled) return
        val valid = reviewItems.filter { it.conversation != null }
        val selected = valid.filter { it.key in selectedKeys }
        val unchecked = valid.filterNot { it.key in selectedKeys }
        if (selected.isEmpty()) return
        importing = true
        scope.launch {
            val unselectedCleanupFailed = withContext(NonCancellable) {
                rollbackCapsuleReviewFiles(unchecked.mapNotNull { it.stagedFiles })
            }
            if (unselectedCleanupFailed) {
                val selectedCleanupFailed = rollbackCapsuleReviewFiles(selected.mapNotNull { it.stagedFiles })
                reviewItems.clear()
                status = if (selectedCleanupFailed) {
                    "附件暂存清理失败，未导入会话；重启后会再次清理遗留暂存数据。"
                } else {
                    "无法清理未选择会话的暂存附件，未执行导入。"
                }
                statusIsError = true
                importing = false
                return@launch
            }
            val prepared = selected.mapNotNull { item ->
                item.conversation?.let { PreparedConversationLibraryImport(it, item.stagedFiles) }
            }
            val result = try {
                onImport(prepared)
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) {
                    rollbackCapsuleReviewFiles(selected.mapNotNull { it.stagedFiles })
                }
                throw cancelled
            } catch (_: Exception) {
                rollbackCapsuleReviewFiles(selected.mapNotNull { it.stagedFiles })
                reviewItems.clear()
                selectedKeys = emptySet()
                status = "会话库导入失败，已尝试清理暂存附件。"
                statusIsError = true
                importing = false
                return@launch
            }
            reviewItems.clear()
            selectedKeys = emptySet()
            status = result.message()
            statusIsError = result !is ConversationLibraryImportResult.Committed
            importing = false
        }
    }

    AlertDialog(
        onDismissRequest = ::cancelAndClose,
        title = { Text("导入会话") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CapsuleArchivePickerButton(
                    enabled = enabled && !loading && !importing && reviewItems.isEmpty(),
                    onArchivesPicked = { archives ->
                        if (!loading && !importing) pickedArchives = archives
                    },
                    onError = { status = it; statusIsError = true },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("可一次选择多个 RikkaHub 会话 ZIP。文件会先验证并显示清单，确认后才写入会话库。")
                if (loading || importing) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator()
                        Text(if (loading) "正在验证归档并暂存附件…" else "正在保存所选会话…")
                    }
                }
                if (reviewItems.isNotEmpty()) {
                    val reviewSummary = capsuleReviewSelectionSummary(
                        candidates = reviewItems.map { item -> item.key to item.conversation?.id },
                        existingIds = existingConversationIds,
                        selectedKeys = selectedKeys,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(
                            enabled = enabled && !loading && !importing,
                            onClick = {
                                selectedKeys = selectableCapsuleReviewKeys(
                                    reviewItems.mapNotNull { item -> item.conversation?.let { item.key to it.id } },
                                    existingConversationIds,
                                )
                            },
                        ) { Text("全选可导入") }
                        TextButton(
                            enabled = enabled && !loading && !importing && selectedKeys.isNotEmpty(),
                            onClick = { selectedKeys = emptySet() },
                        ) { Text("清除选择") }
                        TextButton(
                            enabled = !loading && !importing,
                            onClick = ::chooseDifferentArchives,
                        ) { Text("重新选择归档") }
                    }
                    Text(
                        "已选 ${reviewSummary.selectedCount} · 可导入 ${reviewSummary.importableCount} · " +
                            "ID 冲突 ${reviewSummary.conflictCount} · 暂不可直接导入 ${reviewSummary.notDirectlyImportableCount}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                        items(reviewItems, key = { it.key }) { item ->
                            val conversation = item.conversation
                            if (conversation == null) {
                                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                    if (item.androidBackupPreview != null) {
                                        val preview = item.androidBackupPreview
                                        Text("Android 全量备份预览", style = MaterialTheme.typography.titleSmall)
                                        Text(item.archiveName)
                                        Text("识别的设置项 ${preview.recognizedSettingsCount} 个，未知设置项 ${preview.unknownSettingsCount} 个")
                                        Text("数据库 ${preview.databaseSizeBytes?.let { "$it bytes" } ?: "未包含"} · WAL ${if (preview.hasWal) "已包含" else "未包含"}")
                                        Text("应用文件 ${preview.attachmentFileCount} 个 · 忽略条目 ${preview.ignoredEntryCount} 个")
                                        Text("Android 收藏 ${preview.favoriteCount} 项（所选会话中的消息节点收藏会随会话恢复）")
                                        if (preview.importedFolderNames.isNotEmpty()) {
                                            Text("恢复的 Android 文件夹（元数据保留）：${preview.importedFolderNames.joinToString("、")}")
                                        }
                                        Text(
                                            "数据库以只读方式解析；选中的会话及引用附件会在确认后导入。助手与兼容 Provider 可单独确认导入。",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        item.androidSettingsPlan?.let { plan ->
                                            Text("可导入助手 ${plan.importedAssistantCount} 个 · Provider 模型 ${plan.importedProviderProfileCount} 个 · MCP 服务器 ${plan.importedMcpServerCount} 个 · 安全凭据 ${plan.credentials.size} 项")
                                            Text("${plan.preferences.values.size} 项白名单偏好仅生成映射结果，尚未写入系统偏好。")
                                            androidBackupModelPreferencePreview(plan.preferences.values).forEach { preference ->
                                                Text(preference, style = MaterialTheme.typography.bodySmall)
                                            }
                                            plan.issues.forEach { issue -> Text("提示：$issue", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                        }
                                        if (item.androidMemoryFiles.isNotEmpty()) {
                                            Text("可导入 ${item.androidMemoryFiles.size} 个助手记忆 Markdown 文件。")
                                        }
                                        val plan = item.androidSettingsPlan?.takeIf { it.applicable }
                                        val hasSettings = plan != null &&
                                            (plan.importedAssistantCount > 0 || plan.importedProviderProfileCount > 0 ||
                                                plan.importedMcpServerCount > 0 || plan.credentials.isNotEmpty())
                                        if (hasSettings || item.androidMemoryFiles.isNotEmpty()) {
                                            TextButton(
                                                enabled = !loading && !importing,
                                                onClick = {
                                                    settingsPlanToConfirm = AndroidBackupApplyRequest(plan, item.androidMemoryFiles)
                                                },
                                            ) {
                                                Text(if (item.androidMemoryFiles.isNotEmpty()) "导入备份设置与记忆…" else "导入助手 / Provider / MCP…")
                                            }
                                        }
                                        item.issue?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                    } else {
                                        Text(item.archiveName, style = MaterialTheme.typography.titleSmall)
                                        Text(item.issue.orEmpty(), color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            } else {
                                val selected = item.key in selectedKeys
                                val conflict = conversation.id in existingConversationIds
                                val counts = capsuleConversationReviewCounts(
                                    conversation,
                                    item.stagedFiles?.replacementUris?.size ?: 0,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = selected,
                                        enabled = !loading && !importing && enabled && !conflict,
                                        onCheckedChange = { checked ->
                                            selectedKeys = if (checked) selectedKeys + item.key else selectedKeys - item.key
                                        },
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(conversation.title.ifBlank { "新对话" }, style = MaterialTheme.typography.titleSmall)
                                        Text("${item.archiveName} · ${counts.messageNodes} 个节点 · ${counts.messages} 条消息（含分支） · ${counts.attachments} 个附件")
                                        capsuleConversationAttachmentPreview(conversation)?.let { attachments ->
                                            Text("附件预览：$attachments", style = MaterialTheme.typography.bodySmall)
                                        }
                                        Text("ID ${conversation.id}", style = MaterialTheme.typography.labelSmall)
                                        capsuleConversationContentPreview(conversation)?.let { preview ->
                                            Text(
                                                "内容预览：$preview",
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (library.conversations.any { it.id == conversation.id }) {
                                            Text("会话 ID 已存在，将保留现有会话", color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                status?.let {
                    Text(
                        it,
                        color = if (statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !loading && !importing, onClick = ::cancelAndClose) { Text("取消") }
        },
        confirmButton = {
            TextButton(
                enabled = enabled && !loading && !importing && reviewItems.any { it.conversation != null && it.key in selectedKeys },
                onClick = ::importSelected,
            ) { Text("导入所选") }
        },
    )

    settingsPlanToConfirm?.let { request ->
        val plan = request.settingsPlan
        AlertDialog(
            onDismissRequest = { if (!importing) settingsPlanToConfirm = null },
            title = { Text(if (plan == null) "导入助手记忆" else "导入助手、Provider、MCP 与记忆") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (plan != null) {
                        Text("将新增 ${plan.importedAssistantCount} 个助手、${plan.importedProviderProfileCount} 个 Provider 模型、${plan.importedMcpServerCount} 个 MCP 服务器，并把 ${plan.credentials.size} 项凭据写入 Apple 安全凭据库。")
                        Text("白名单偏好 ${plan.preferences.values.size} 项目前只生成映射结果，不会持久化。")
                        androidBackupModelPreferencePreview(plan.preferences.values).forEach { preference ->
                            Text(preference, style = MaterialTheme.typography.bodySmall)
                        }
                        plan.issues.take(12).forEach { Text("• $it", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (plan.issues.size > 12) Text("另有 ${plan.issues.size - 12} 条提示。")
                    }
                    if (request.memoryFiles.isNotEmpty()) Text("将合并 ${request.memoryFiles.size} 个记忆文件；相同助手与路径会采用备份内容，其他本地记忆会保留。")
                    status?.let { Text(it, color = if (statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = enabled && !loading && !importing && plan?.applicable != false,
                    onClick = {
                        importing = true
                        status = null
                        scope.launch {
                            val result = try {
                                onApplyAndroidSettings(plan, request.memoryFiles)
                            } catch (_: Exception) {
                                AndroidBackupSettingsApplyResult.Failed("设置导入失败。", rollbackFailed = false)
                            }
                            when (result) {
                                is AndroidBackupSettingsApplyResult.Applied -> {
                                    status = "已导入助手 ${result.importedAssistants} 个、Provider 模型 ${result.importedProviderProfiles} 个、MCP 服务器 ${result.importedMcpServers} 个，安全保存凭据 ${result.storedCredentials} 项。偏好仍未写入。" +
                                        result.warnings.joinToString(separator = "；", prefix = if (result.warnings.isEmpty()) "" else " 提示：")
                                    statusIsError = false
                                    settingsPlanToConfirm = null
                                }
                                is AndroidBackupSettingsApplyResult.Failed -> {
                                    status = result.issue + if (result.rollbackFailed) " 凭据或目录回滚未能全部完成，请检查状态。" else ""
                                    statusIsError = true
                                }
                            }
                            importing = false
                        }
                    },
                ) { Text("确认导入") }
            },
            dismissButton = {
                TextButton(enabled = !importing, onClick = { settingsPlanToConfirm = null }) { Text("取消") }
            },
        )
    }
}

private fun ImportedOriginalConversationCapsule.toReviewItem(key: Int, archiveName: String) = CapsuleReviewItem(
    key = key,
    archiveName = archiveName,
    conversation = toChatConversation(),
    stagedFiles = stagedFiles,
)

internal fun List<me.rerere.rikkahub.shared.core.migration.AndroidFullBackupConversationRows>.attachmentFileUriPrefix(): String? {
    val urls = flatMap { conversation ->
        conversation.messageNodes.flatMap { node ->
            runCatching { Json.parseToJsonElement(node.messagesJson) as? JsonArray }
                .getOrNull().orEmpty().flatMap { message ->
                    fun collect(element: kotlinx.serialization.json.JsonElement): List<String> = when (element) {
                        is JsonObject -> element.flatMap { (key, value) ->
                            (if (key == "url" && value is JsonPrimitive && value.isString && value.content.startsWith("file:///")) {
                                listOf(value.content)
                            } else emptyList()) + collect(value)
                        }
                        is JsonArray -> element.flatMap(::collect)
                        else -> emptyList()
                    }
                    collect(message)
                }
        }
    }.distinct()
    if (urls.isEmpty()) return null
    val prefixes = urls.map { url ->
        val rootIndex = listOf("upload/", "fonts/", "skills/", "media_creation/")
            .mapNotNull { root -> url.indexOf(root).takeIf { it >= 0 } }
            .minOrNull()
            ?: return null
        url.substring(0, rootIndex)
    }.distinct()
    return prefixes.singleOrNull()?.takeIf { it.startsWith("file:///") && it.endsWith('/') }
}

private fun ConversationLibraryImportResult.message(): String = when (this) {
    is ConversationLibraryImportResult.Committed -> "已导入 ${summary.importedIds.size} 个会话，跳过 ${summary.skippedConflictingIds.size} 个冲突会话。"
    is ConversationLibraryImportResult.NoChanges -> if (cleanupFailed) {
        "没有可导入的新会话；附件暂存清理失败。"
    } else {
        "没有可导入的新会话；跳过 ${skippedConflictingIds.size} 个 ID 冲突。"
    }
    is ConversationLibraryImportResult.InvalidInput -> if (cleanupFailed) "会话清单无效，且附件暂存清理失败。" else "会话清单无效，导入已取消。"
    is ConversationLibraryImportResult.AttachmentCommitFailed -> if (rollbackFailed) {
        "附件保存失败，且未能完整回滚；重启后会清理遗留暂存数据。"
    } else {
        "附件保存失败，已回滚会话导入。"
    }
    is ConversationLibraryImportResult.PersistenceFailed -> if (rollbackFailed) {
        "会话库保存失败，且附件回滚未完成；重启后会清理遗留暂存数据。"
    } else {
        "会话库保存失败，已回滚附件导入。"
    }
}
