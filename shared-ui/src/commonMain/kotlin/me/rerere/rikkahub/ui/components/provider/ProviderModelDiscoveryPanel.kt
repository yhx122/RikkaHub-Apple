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
import kotlinx.coroutines.sync.Mutex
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
    val providerKey = ProviderModelDiscoveryKey(profile.id, profile.baseUrl, profile.protocol)
    var state by remember(profile.id, profile.baseUrl, profile.protocol) {
        mutableStateOf(ProviderModelDiscoveryUiState(providerKey = providerKey))
    }
    val visibleModels = remember(state.models, state.filterQuery) { filterDiscoveredModels(state.models, state.filterQuery) }
    val scope = rememberCoroutineScope()
    val requestMutex = remember(profile.id, profile.baseUrl, profile.protocol) { Mutex() }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                enabled = enabled && !state.isLoading,
                onClick = {
                    scope.launch {
                        if (requestMutex.tryLock()) {
                            state = state.beginAttempt(providerKey)
                            try {
                                state = state.succeeded(discovery.discover(profile), providerKey)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: ModelDiscoveryException) {
                                val message = when {
                                    failure.statusCode != null -> "模型发现失败（HTTP ${failure.statusCode}）；检查凭据后可重试。"
                                    failure.problem == me.rerere.rikkahub.shared.core.provider.ModelDiscoveryProblem.NETWORK_UNAVAILABLE ->
                                        "无法连接 Provider；检查地址或网络后可重试。"
                                    else -> "Provider 返回的模型列表格式无效；修正配置后可重试。"
                                }
                                state = state.failed(message, providerKey)
                            } catch (_: Exception) {
                                state = state.failed("无法连接 Provider。请检查地址、凭据和网络后重试。", providerKey)
                            } finally {
                                state = state.finishAttempt(providerKey)
                                requestMutex.unlock()
                            }
                        }
                    }
                },
            ) { Text(state.actionLabel()) }
            if (state.isLoading) CircularProgressIndicator()
            else if (state.hasLoaded && state.models.isEmpty()) Text("未发现可用模型")
            else if (state.models.isNotEmpty()) Text("发现 ${state.models.size} 个模型")
        }
        state.errorMessage?.let { message ->
            Text(message, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        if (state.models.isNotEmpty()) {
            OutlinedTextField(
                value = state.filterQuery,
                onValueChange = { state = state.copy(filterQuery = it) },
                label = { Text("筛选模型") },
                placeholder = { Text("按模型名称或 ID 搜索") },
                singleLine = true,
                enabled = enabled && !state.isLoading,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("显示 ${visibleModels.size} / ${state.models.size} 个模型")
        }
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp)) {
            items(visibleModels, key = DiscoveredModel::id) { model ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = model.id == profile.modelId,
                        onClick = { onModelSelected(model.id) },
                        enabled = enabled && !state.isLoading,
                    )
                    Column {
                        Text(model.displayName)
                        if (model.displayName != model.id) Text(model.id)
                    }
                }
            }
        }
        if (state.models.isNotEmpty() && visibleModels.isEmpty()) Text("没有匹配的模型")
    }
}
