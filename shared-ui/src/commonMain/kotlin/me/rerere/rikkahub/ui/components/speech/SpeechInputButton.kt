package me.rerere.rikkahub.ui.components.speech

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

fun mergeSpeechTranscript(baseText: String, transcript: String): String =
    baseText + if (transcript.isBlank()) "" else if (baseText.isBlank()) transcript else " $transcript"

/** Native recognizer callback returns the whole current utterance, not a delta. */
@Composable
expect fun SpeechInputButton(
    baseText: String,
    enabled: Boolean,
    onTranscript: (text: String, isFinal: Boolean) -> Unit,
    onCancelled: () -> Unit,
    onError: (SpeechCaptureError) -> Unit,
    modifier: Modifier = Modifier,
)
