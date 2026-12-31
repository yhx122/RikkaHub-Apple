package me.rerere.rikkahub.ui.components.speech

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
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
import kotlinx.cinterop.ObjCSignatureOverride
import platform.AVFAudio.AVSpeechBoundary
import platform.AVFAudio.AVSpeechSynthesisVoice
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechSynthesizerDelegateProtocol
import platform.AVFAudio.AVSpeechUtterance
import platform.AVFAudio.AVSpeechUtteranceDefaultSpeechRate
import platform.Foundation.NSUserDefaults
import platform.darwin.NSObject

private const val SYSTEM_DEFAULT_VOICE = "__system_default__"
private const val SPEECH_VOICE_PREFERENCE_KEY = "rikkahub.apple.assistantSpeechVoice"

private var activeSpeechId: String? = null
private var stopActiveSpeech: (() -> Unit)? = null

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun AssistantMessageSpeechAction(text: String, modifier: Modifier) {
    val latestText by rememberUpdatedState(assistantSpeechText(text))
    val speechText = assistantSpeechText(text)
    var speaking by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var speechRate by remember { mutableFloatStateOf(1f) }
    var showVoiceMenu by remember { mutableStateOf(false) }
    val preferences = remember { NSUserDefaults.standardUserDefaults }
    var selectedVoiceIdentifier by remember {
        mutableStateOf(preferences.stringForKey(SPEECH_VOICE_PREFERENCE_KEY) ?: SYSTEM_DEFAULT_VOICE)
    }
    val availableVoices = remember {
        AVSpeechSynthesisVoice.speechVoices()
            .mapNotNull { it as? AVSpeechSynthesisVoice }
            .sortedWith(
                compareBy<AVSpeechSynthesisVoice> { it.language.lowercase() }
                    .thenBy { it.name.lowercase() }
                    .thenBy { it.identifier },
            )
    }
    val selectedVoice = availableVoices.firstOrNull { it.identifier == selectedVoiceIdentifier }
    val selectedVoiceLabel = selectedVoice?.let { "${it.name} · ${it.language}" } ?: "系统默认"
    val synthesizer = remember(text) { AVSpeechSynthesizer() }
    val speechId = remember(synthesizer) { platform.Foundation.NSUUID().UUIDString }
    val delegate = remember(synthesizer) {
        object : NSObject(), AVSpeechSynthesizerDelegateProtocol {
            @ObjCSignatureOverride
            override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didFinishSpeechUtterance: AVSpeechUtterance) {
                if (activeSpeechId == speechId) {
                    speaking = false
                    activeSpeechId = null
                    stopActiveSpeech = null
                }
            }

            @ObjCSignatureOverride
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
                synthesizer.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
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
        Box {
            TextButton(
                onClick = { showVoiceMenu = true },
                modifier = Modifier.semantics { contentDescription = "朗读声音：$selectedVoiceLabel" },
            ) { Text(selectedVoice?.let { "声音：${it.name}" } ?: "声音：默认") }
            DropdownMenu(expanded = showVoiceMenu, onDismissRequest = { showVoiceMenu = false }) {
                DropdownMenuItem(
                    text = { Text(if (selectedVoice == null) "✓ 系统默认" else "系统默认") },
                    onClick = {
                        selectedVoiceIdentifier = SYSTEM_DEFAULT_VOICE
                        preferences.removeObjectForKey(SPEECH_VOICE_PREFERENCE_KEY)
                        showVoiceMenu = false
                    },
                )
                availableVoices.forEach { voice ->
                    val voiceLabel = "${voice.name} · ${voice.language}"
                    DropdownMenuItem(
                        text = { Text(if (voice.identifier == selectedVoiceIdentifier) "✓ $voiceLabel" else voiceLabel) },
                        onClick = {
                            selectedVoiceIdentifier = voice.identifier
                            preferences.setObject(voice.identifier, forKey = SPEECH_VOICE_PREFERENCE_KEY)
                            showVoiceMenu = false
                        },
                    )
                }
            }
        }
        TextButton(
            enabled = speechText.isNotBlank(),
            onClick = {
                if (speaking) {
                    synthesizer.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
                    speaking = false
                    if (activeSpeechId == speechId) {
                        activeSpeechId = null
                        stopActiveSpeech = null
                    }
                } else {
                    failed = false
                    try {
                        stopActiveSpeech?.invoke()
                        val utterance = AVSpeechUtterance(string = latestText)
                        utterance.rate = AVSpeechUtteranceDefaultSpeechRate * speechRate
                        utterance.voice = selectedVoice
                        synthesizer.speakUtterance(utterance)
                        speaking = true
                        activeSpeechId = speechId
                        stopActiveSpeech = {
                            synthesizer.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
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
