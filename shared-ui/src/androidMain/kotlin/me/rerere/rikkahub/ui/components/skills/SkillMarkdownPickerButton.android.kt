package me.rerere.rikkahub.ui.components.skills

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_SKILL_FILE_BYTES = 1024 * 1024

@Composable
actual fun SkillMarkdownPickerButton(
    onSkillFilePicked: (String) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
) {
    val context = LocalContext.current.applicationContext
    val pickedCallback = rememberUpdatedState(onSkillFilePicked)
    val errorCallback = rememberUpdatedState(onError)
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val content = withContext(Dispatchers.IO) { readSkillDocument(context, uri) }
                pickedCallback.value(content)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                errorCallback.value("无法安全读取 SKILL.md；请确认文件名并重试。")
            }
        }
    }
    Button(onClick = { picker.launch(arrayOf("*/*")) }, enabled = enabled, modifier = modifier) {
        Text("导入 SKILL.md")
    }
}

private fun readSkillDocument(context: Context, uri: Uri): String {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor ->
            if (!cursor.moveToFirst()) null else cursor.getString(0)
        } ?: error("missing display name")
    require(name.equals("SKILL.md", ignoreCase = true))
    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= MAX_SKILL_FILE_BYTES)
            output.write(buffer, 0, count)
        }
        output.toByteArray()
    } ?: error("file unavailable")
    return bytes.decodeToString(throwOnInvalidSequence = true)
}
