package me.rerere.rikkahub.ui.components.speech

fun mergeSpeechTranscript(baseText: String, transcript: String): String =
    baseText + if (transcript.isBlank()) "" else if (baseText.isBlank()) transcript else " $transcript"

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

private val SpeechDraftState.isCapturing: Boolean
    get() = phase == SpeechCapturePhase.RequestingPermission || phase == SpeechCapturePhase.Listening

/** Ignore callbacks queued by a recognizer after the user has cancelled or the session ended. */
fun SpeechDraftState.partial(text: String) =
    if (isCapturing) copy(phase = SpeechCapturePhase.Listening, transcript = text, error = null) else this

fun SpeechDraftState.finish(text: String) =
    if (isCapturing) copy(phase = SpeechCapturePhase.Idle, transcript = text, error = null) else this

/** Cancel discards only this recognition attempt and keeps the text that was present before it. */
fun SpeechDraftState.cancel() = copy(phase = SpeechCapturePhase.Idle, transcript = "", error = null)

fun SpeechDraftState.fail(reason: SpeechCaptureError) =
    if (isCapturing) copy(phase = SpeechCapturePhase.Failed, error = reason) else this
