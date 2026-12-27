package me.rerere.rikkahub.ui.components.speech

import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.util.Locale
import java.util.UUID

private var activeSpeechId: String? = null
private var stopActiveSpeech: (() -> Unit)? = null

@Composable
actual fun AssistantMessageSpeechAction(text: String, modifier: Modifier) {
    val context = LocalContext.current
    val latestText by rememberUpdatedState(text)
    var ready by remember { mutableStateOf(false) }
    var speaking by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val speechId = remember { UUID.randomUUID().toString() }
    val engine = remember(context) {
        TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            failed = status != TextToSpeech.SUCCESS
        }
    }
    DisposableEffect(engine, text) {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { speaking = true }
            override fun onDone(utteranceId: String?) {
                speaking = false
                if (activeSpeechId == speechId) {
                    activeSpeechId = null
                    stopActiveSpeech = null
                }
            }
            @Deprecated("Deprecated by Android")
            override fun onError(utteranceId: String?) { speaking = false; failed = true }
            override fun onError(utteranceId: String?, errorCode: Int) { speaking = false; failed = true }
        })
        onDispose {
            if (activeSpeechId == speechId) {
                engine.stop()
                activeSpeechId = null
                stopActiveSpeech = null
            }
            speaking = false
        }
    }
    DisposableEffect(engine) {
        onDispose {
            engine.stop()
            engine.shutdown()
        }
    }
    TextButton(
        enabled = text.isNotBlank() && (ready || speaking || failed),
        onClick = {
            if (speaking) {
                engine.stop()
                speaking = false
                if (activeSpeechId == speechId) {
                    activeSpeechId = null
                    stopActiveSpeech = null
                }
            } else {
                failed = false
                stopActiveSpeech?.invoke()
                engine.language = Locale.getDefault()
                val result = engine.speak(latestText, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
                if (result == TextToSpeech.ERROR) {
                    failed = true
                    activeSpeechId = null
                    stopActiveSpeech = null
                } else {
                    speaking = true
                    activeSpeechId = speechId
                    stopActiveSpeech = { engine.stop(); speaking = false }
                }
            }
        },
        modifier = modifier,
    ) {
        Text(
            text = when {
                failed -> "系统朗读不可用"
                speaking -> "停止朗读"
                else -> "系统朗读"
            },
        )
    }
}
