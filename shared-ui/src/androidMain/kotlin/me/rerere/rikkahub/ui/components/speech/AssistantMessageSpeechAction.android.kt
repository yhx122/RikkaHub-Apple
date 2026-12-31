package me.rerere.rikkahub.ui.components.speech

import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.shared.core.speech.assistantSpeechRateLabel
import me.rerere.rikkahub.shared.core.speech.nextAssistantSpeechRate
import androidx.compose.ui.platform.LocalContext
import java.util.Locale
import java.util.UUID

private var activeSpeechId: String? = null
private var stopActiveSpeech: (() -> Unit)? = null

@Composable
actual fun AssistantMessageSpeechAction(text: String, modifier: Modifier) {
    val context = LocalContext.current
    val latestText by rememberUpdatedState(assistantSpeechText(text))
    val speechText = assistantSpeechText(text)
    var ready by remember { mutableStateOf(false) }
    var speaking by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var speechRate by remember { mutableFloatStateOf(1f) }
    var currentUtteranceId by remember { mutableStateOf<String?>(null) }
    val speechId = remember { UUID.randomUUID().toString() }
    val engine = remember(context) {
        TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            failed = status != TextToSpeech.SUCCESS
        }
    }
    DisposableEffect(engine, text) {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { if (utteranceId == currentUtteranceId) speaking = true }
            override fun onDone(utteranceId: String?) {
                if (utteranceId != currentUtteranceId) return
                speaking = false
                currentUtteranceId = null
                if (activeSpeechId == speechId) {
                    activeSpeechId = null
                    stopActiveSpeech = null
                }
            }
            @Deprecated("Deprecated by Android")
            override fun onError(utteranceId: String?) { if (utteranceId == currentUtteranceId) { speaking = false; failed = true; currentUtteranceId = null } }
            override fun onError(utteranceId: String?, errorCode: Int) { if (utteranceId == currentUtteranceId) { speaking = false; failed = true; currentUtteranceId = null } }
        })
        onDispose {
            if (activeSpeechId == speechId) {
                engine.stop()
                activeSpeechId = null
                stopActiveSpeech = null
            }
            currentUtteranceId = null
            speaking = false
        }
    }
    DisposableEffect(engine) {
        onDispose {
            engine.stop()
            engine.shutdown()
        }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(enabled = speechRate > 0.75f, onClick = { speechRate = nextAssistantSpeechRate(speechRate, -1) }, modifier = Modifier.semantics { contentDescription = "减慢朗读速度" }) { Text("−") }
        Text(assistantSpeechRateLabel(speechRate), modifier = Modifier.semantics { contentDescription = assistantSpeechRateLabel(speechRate) })
        TextButton(enabled = speechRate < 1.5f, onClick = { speechRate = nextAssistantSpeechRate(speechRate, 1) }, modifier = Modifier.semantics { contentDescription = "加快朗读速度" }) { Text("+") }
        TextButton(
            enabled = speechText.isNotBlank() && (ready || speaking || failed),
            onClick = {
                if (speaking) {
                    engine.stop()
                    currentUtteranceId = null
                    speaking = false
                    if (activeSpeechId == speechId) {
                        activeSpeechId = null
                        stopActiveSpeech = null
                    }
                } else {
                    failed = false
                    stopActiveSpeech?.invoke()
                    currentUtteranceId = UUID.randomUUID().toString()
                    engine.language = Locale.getDefault()
                    engine.setSpeechRate(speechRate)
                    val result = engine.speak(latestText, TextToSpeech.QUEUE_FLUSH, null, currentUtteranceId)
                    if (result == TextToSpeech.ERROR) {
                        currentUtteranceId = null
                        failed = true
                        activeSpeechId = null
                        stopActiveSpeech = null
                    } else {
                        speaking = true
                        activeSpeechId = speechId
                        stopActiveSpeech = { engine.stop(); currentUtteranceId = null; speaking = false }
                    }
                }
            },
        ) {
            Text(assistantSpeechActionLabel(speaking, failed))
        }
    }
}
