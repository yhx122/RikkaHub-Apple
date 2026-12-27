package me.rerere.rikkahub.ui.components.speech

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Uses the operating system's local speech synthesizer; this is not a remote TTS provider. */
@Composable
expect fun AssistantMessageSpeechAction(text: String, modifier: Modifier = Modifier)
