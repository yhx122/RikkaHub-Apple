package me.rerere.rikkahub.ui.components.speech

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Reads assistant prose with the operating system's local synthesizer; code, math, and images are omitted. */
@Composable
expect fun AssistantMessageSpeechAction(text: String, modifier: Modifier = Modifier)
