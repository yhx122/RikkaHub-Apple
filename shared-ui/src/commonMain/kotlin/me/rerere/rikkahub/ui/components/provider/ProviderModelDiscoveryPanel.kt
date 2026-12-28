package me.rerere.rikkahub.ui.components.provider

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.rerere.rikkahub.shared.core.provider.DiscoveredModel
import me.rerere.rikkahub.shared.core.provider.ModelDiscoveryException
import me.rerere.rikkahub.shared.core.provider.OpenAiCompatibleModelDiscovery
import me.rerere.rikkahub.shared.core.provider.OpenAiCompatibleProfile

/** Runs real provider model discovery and lets the host apply the selected model ID. */
@Composable
fun ProviderModelDiscoveryPanel(
    profile: OpenAiCompatibleProfile,
    discovery: OpenAiCompatibleModelDiscovery,
    onModelSelected: (String) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var models by remember(profile.id, profile.baseUrl, profile.protocol) { mutableStateOf<List<DiscoveredModel>>(emptyList()) }
    var isLoading by remember(profile.id, profile.baseUrl, profile.protocol) { mutableStateOf(false) }
    var hasLoaded by remember(profile.id, profile.baseUrl, profile.protocol) { mutableStateOf(false) }
    var errorMessage by remember(profile.id, profile.baseUrl, profile.protocol) { mutableStateOf<String?>(null) }
    var filterQuery by remember(profile.id, profile.baseUrl, profile.protocol) { mutableStateOf("") }
    val visibleModels = remember(models, filterQuery) { filterDiscoveredModels(models, filterQuery) }
    val scope = rememberCoroutineScope()

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                enabled = enabled && !isLoading,
                onClick = {
                    scope.launch {
                        isLoading = true
                        errorMessage = null
                        hasLoaded = false
                        models = emptyList()
                        filterQuery = ""
                        try {
                            models = discovery.discover(profile)
                            hasLoaded = true
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: ModelDiscoveryException) {
                            errorMessage = when {
                                failure.statusCode != null -> "模型发现失败（HTTP ${failure.statusCode}）；检查凭据后可重试。"
                                failure.problem == me.rerere.rikkahub.shared.core.provider.ModelDiscoveryProblem.NETWORK_UNAVAILABLE ->
                                    "无法连接 Provider；检查地址或网络后可重试。"
                                else -> "Provider 返回的模型列表格式无效；修正配置后可重试。"
                            }
                        } catch (_: Exception) {
                            errorMessage = "无法连接 Provider。请检查地址、凭据和网络后重试。"
                        } finally {
                            isLoading = false
                        }
                    }
                },
            ) { Text("发现模型") }
            if (isLoading) CircularProgressIndicator()
            else if (hasLoaded && models.isEmpty()) Text("未发现可用模型")
            else if (models.isNotEmpty()) Text("发现 ${models.size} 个模型")
        }
        errorMessage?.let { message ->
            Text(message, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        if (models.isNotEmpty()) {
            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                label = { Text("筛选模型") },
                placeholder = { Text("按模型名称或 ID 搜索") },
                singleLine = true,
                enabled = enabled && !isLoading,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("显示 ${visibleModels.size} / ${models.size} 个模型")
        }
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp)) {
            items(visibleModels, key = DiscoveredModel::id) { model ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = model.id == profile.modelId,
                        onClick = { onModelSelected(model.id) },
                        enabled = enabled && !isLoading,
                    )
                    Column {
                        Text(model.displayName)
                        if (model.displayName != model.id) Text(model.id)
                    }
                }
            }
        }
        if (models.isNotEmpty() && visibleModels.isEmpty()) Text("没有匹配的模型")
    }
}
