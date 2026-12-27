package me.rerere.rikkahub.ui.components.speech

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
    val speechId = remember { platform.Foundation.NSUUID().UUIDString }
    val synthesizer = remember { AVSpeechSynthesizer() }
    val delegate = remember(synthesizer) {
        object : NSObject(), AVSpeechSynthesizerDelegateProtocol {
            override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didFinishSpeechUtterance: AVSpeechUtterance) {
                speaking = false
                if (activeSpeechId == speechId) {
                    activeSpeechId = null
                    stopActiveSpeech = null
                }
            }

            override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didCancelSpeechUtterance: AVSpeechUtterance) {
                speaking = false
                if (activeSpeechId == speechId) {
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
                    utterance.rate = AVSpeechUtteranceDefaultSpeechRate
                    speaking = synthesizer.speakUtterance(utterance)
                    if (!speaking) {
                        failed = true
                        activeSpeechId = null
                        stopActiveSpeech = null
                    } else {
                        activeSpeechId = speechId
                        stopActiveSpeech = {
                            synthesizer.stopSpeakingAtBoundary(AVSpeechBoundaryImmediate)
                            speaking = false
                        }
                    }
                } catch (_: Throwable) {
                    failed = true
                    speaking = false
                }
            }
        },
        modifier = modifier,
    ) {
        Text(when {
            failed -> "系统朗读不可用"
            speaking -> "停止朗读"
            else -> "系统朗读"
        })
    }
}
