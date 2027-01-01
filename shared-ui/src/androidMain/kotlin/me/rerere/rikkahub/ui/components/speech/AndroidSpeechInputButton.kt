package me.rerere.rikkahub.ui.components.speech

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

/** Real system speech-recognition UI; callers merge the returned final transcript into the draft. */
@Composable
actual fun SpeechInputButton(
    baseText: String,
    enabled: Boolean,
    onTranscript: (text: String, isFinal: Boolean) -> Unit,
    onCancelled: () -> Unit,
    onError: (SpeechCaptureError) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_CANCELED) onCancelled()
        else if (result.resultCode == Activity.RESULT_OK) {
            val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (text.isNullOrBlank()) onError(SpeechCaptureError.RecognitionFailed) else onTranscript(mergeSpeechTranscript(baseText, text), true)
        } else onError(SpeechCaptureError.RecognitionFailed)
    }
    TextButton(
        enabled = enabled && SpeechRecognizer.isRecognitionAvailable(context),
        onClick = {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "请开始说话")
            }
            runCatching { launcher.launch(intent) }.onFailure { onError(SpeechCaptureError.RecognitionUnavailable) }
        },
        modifier = modifier,
    ) { Text("语音输入") }
}
