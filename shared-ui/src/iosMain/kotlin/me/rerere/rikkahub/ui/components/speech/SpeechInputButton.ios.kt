package me.rerere.rikkahub.ui.components.speech

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

@Composable
actual fun SpeechInputButton(
    baseText: String,
    enabled: Boolean,
    onTranscript: (text: String, isFinal: Boolean) -> Unit,
    onCancelled: () -> Unit,
    onError: (SpeechCaptureError) -> Unit,
    modifier: Modifier,
) {
    val transcriptCallback by rememberUpdatedState(onTranscript)
    val cancelledCallback by rememberUpdatedState(onCancelled)
    val errorCallback by rememberUpdatedState(onError)
    var capture by remember { mutableStateOf<IosSpeechCapture?>(null) }
    DisposableEffect(capture) {
        val activeCapture = capture
        onDispose { activeCapture?.cancel() }
    }
    Row {
    TextButton(enabled = enabled, onClick = {
        val current = capture
        if (current != null) {
            current.stop()
            return@TextButton
        }
        lateinit var created: IosSpeechCapture
        created = IosSpeechCapture(
            onPartial = { transcriptCallback(mergeSpeechTranscript(baseText, it), false) },
            onFinal = { transcriptCallback(mergeSpeechTranscript(baseText, it), true) },
            onError = errorCallback,
            onCancelled = cancelledCallback,
            onFinished = { if (capture === created) capture = null },
        )
        capture = created
        created.start()
    }, modifier = modifier.semantics {
        contentDescription = if (capture == null) "开始语音输入" else "停止语音识别并保留结果"
    }) {
        Text(if (capture == null) "语音输入" else "停止识别")
    }
    if (capture != null) TextButton(
        onClick = { capture?.cancel() },
        modifier = Modifier.semantics { contentDescription = "取消语音输入并丢弃本次识别" },
    ) { Text("取消") }
    }
}
