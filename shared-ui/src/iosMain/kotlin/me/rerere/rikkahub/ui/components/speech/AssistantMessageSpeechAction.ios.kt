package me.rerere.rikkahub.ui.components.speech

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.weight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.shared.core.speech.assistantSpeechRateLabel
import me.rerere.rikkahub.shared.core.speech.nextAssistantSpeechRate
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVSpeechBoundaryImmediate
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechSynthesizerDelegateProtocol
import platform.AVFAudio.AVSpeechUtterance
import platform.AVFAudio.AVSpeechUtteranceDefaultSpeechRate
import platform.AVFAudio.speakUtterance
import platform.Foundation.NSObject

private var activeSpeechId: String? = null
private var stopActiveSpeech: (() -> Unit)? = null

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun AssistantMessageSpeechAction(text: String, modifier: Modifier) {
    val latestText by rememberUpdatedState(text)
    var speaking by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var speechRate by remember { mutableFloatStateOf(1f) }
    val synthesizer = remember(text) { AVSpeechSynthesizer() }
    val speechId = remember(synthesizer) { platform.Foundation.NSUUID().UUIDString }
    val delegate = remember(synthesizer) {
        object : NSObject(), AVSpeechSynthesizerDelegateProtocol {
            override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didFinishSpeechUtterance: AVSpeechUtterance) {
                if (activeSpeechId == speechId) {
                    speaking = false
                    activeSpeechId = null
                    stopActiveSpeech = null
                }
            }

            override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didCancelSpeechUtterance: AVSpeechUtterance) {
                if (activeSpeechId == speechId) {
                    speaking = false
                    activeSpeechId = null
                    stopActiveSpeech = null
                }
            }
        }
    }
    DisposableEffect(synthesizer, text) {
        synthesizer.delegate = delegate
        onDispose {
            if (activeSpeechId == speechId) {
                synthesizer.stopSpeakingAtBoundary(AVSpeechBoundaryImmediate)
                activeSpeechId = null
                stopActiveSpeech = null
            }
            speaking = false
        }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(enabled = speechRate > 0.75f, onClick = { speechRate = nextAssistantSpeechRate(speechRate, -1) }, modifier = Modifier.semantics { contentDescription = "减慢朗读速度" }) { Text("−") }
        Text(assistantSpeechRateLabel(speechRate), modifier = Modifier.semantics { contentDescription = assistantSpeechRateLabel(speechRate) })
        TextButton(enabled = speechRate < 1.5f, onClick = { speechRate = nextAssistantSpeechRate(speechRate, 1) }, modifier = Modifier.semantics { contentDescription = "加快朗读速度" }) { Text("+") }
        TextButton(
            enabled = text.isNotBlank(),
            onClick = {
                if (speaking) {
                    synthesizer.stopSpeakingAtBoundary(AVSpeechBoundaryImmediate)
                    speaking = false
                    if (activeSpeechId == speechId) {
                        activeSpeechId = null
                        stopActiveSpeech = null
                    }
                } else {
                    failed = false
                    try {
                        stopActiveSpeech?.invoke()
                        val utterance = AVSpeechUtterance(latestText)
                        utterance.rate = AVSpeechUtteranceDefaultSpeechRate * speechRate
                        synthesizer.speakUtterance(utterance)
                        speaking = true
                        activeSpeechId = speechId
                        stopActiveSpeech = {
                            synthesizer.stopSpeakingAtBoundary(AVSpeechBoundaryImmediate)
                            speaking = false
                        }
                    } catch (_: Throwable) {
                        failed = true
                        speaking = false
                    }
                }
            },
        ) {
            Text(assistantSpeechActionLabel(speaking, failed))
        }
    }
}
