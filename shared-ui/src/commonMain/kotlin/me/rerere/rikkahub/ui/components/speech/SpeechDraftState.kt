package me.rerere.rikkahub.ui.components.speech

enum class SpeechCapturePhase { Idle, RequestingPermission, Listening, Failed }

data class SpeechDraftState(
    val phase: SpeechCapturePhase = SpeechCapturePhase.Idle,
    val baseText: String = "",
    val transcript: String = "",
    val error: SpeechCaptureError? = null,
) {
    val composedText: String
        get() = baseText + if (transcript.isBlank()) "" else if (baseText.isBlank()) transcript else " $transcript"
}

enum class SpeechCaptureError { PermissionDenied, RecognitionUnavailable, RecognitionFailed }

fun SpeechDraftState.start(base: String) = copy(
    phase = SpeechCapturePhase.RequestingPermission,
    baseText = base,
    transcript = "",
    error = null,
)

fun SpeechDraftState.partial(text: String) = copy(phase = SpeechCapturePhase.Listening, transcript = text, error = null)
fun SpeechDraftState.finish(text: String) = copy(phase = SpeechCapturePhase.Idle, transcript = text, error = null)
fun SpeechDraftState.cancel() = SpeechDraftState()
fun SpeechDraftState.fail(reason: SpeechCaptureError) = copy(phase = SpeechCapturePhase.Failed, error = reason)
