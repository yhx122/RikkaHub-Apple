package me.rerere.rikkahub.ui.components.speech

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Uses the operating system's local speech synthesizer; this is not a remote TTS provider. */
@Composable
expect fun AssistantMessageSpeechAction(text: String, modifier: Modifier = Modifier)

internal fun assistantSpeechActionLabel(speaking: Boolean, failed: Boolean): String = when {
    failed -> "系统朗读不可用"
    speaking -> "停止朗读"
    else -> "系统朗读"
}

