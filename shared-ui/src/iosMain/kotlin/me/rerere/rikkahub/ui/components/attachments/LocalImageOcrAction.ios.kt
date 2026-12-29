package me.rerere.rikkahub.ui.components.attachments

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.selection.SelectionContainer
import kotlinx.coroutines.launch

/** User-triggered on-device OCR; the recognizer itself enforces the app attachment sandbox. */
@Composable
actual fun LocalImageOcrAction(uri: String, modifier: Modifier) {
    if (!uri.startsWith("file:")) return
    val scope = rememberCoroutineScope()
    var loading by remember(uri) { mutableStateOf(false) }
    var attempted by remember(uri) { mutableStateOf(false) }
    var failed by remember(uri) { mutableStateOf(false) }
    var text by remember(uri) { mutableStateOf("") }

    TextButton(
        enabled = !loading,
        modifier = modifier,
        onClick = {
            loading = true
            attempted = false
            scope.launch {
                val recognized = LocalAttachmentOcr.recognize(uri)
                loading = false
                attempted = true
                failed = recognized == null
                text = recognized.orEmpty()
            }
        },
    ) {
        if (loading) CircularProgressIndicator() else Text("识别图片文字")
    }

    if (attempted) {
        AlertDialog(
            onDismissRequest = { attempted = false },
            title = { Text("图片文字识别") },
            text = {
                when {
                    failed -> Text("无法读取或识别此图片。")
                    text.isBlank() -> Text("图片中未识别到文字。")
                    else -> SelectionContainer { Text(text) }
                }
            },
            confirmButton = { TextButton(onClick = { attempted = false }) { Text("关闭") } },
        )
    }
}
