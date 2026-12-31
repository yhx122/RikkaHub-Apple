package me.rerere.rikkahub.ui.components.speech

import kotlin.test.Test
import kotlin.test.assertEquals

class SpeechDraftStateTest {
    @Test
    fun mergeReplacesTheRecognizedSuffixWithoutDuplicatingPartialText() {
        assertEquals("existing words new partial", mergeSpeechTranscript("existing words", "new partial"))
        assertEquals("new partial", mergeSpeechTranscript("", "new partial"))
    }

    @Test
    fun partialAndFinalTranscriptReplaceOnlyTheSpeechSuffix() {
        val listening = SpeechDraftState().start("keep this").partial("draft words")
        assertEquals("keep this draft words", listening.composedText)
        val finished = listening.finish("final words")
        assertEquals(SpeechCapturePhase.Idle, finished.phase)
        assertEquals("keep this final words", finished.composedText)
    }

    @Test
    fun cancellationKeepsComposerTextAndIgnoresLateNativeCallbacks() {
        val cancelled = SpeechDraftState().start("keep this").partial("discard me").cancel()
        assertEquals(SpeechCapturePhase.Idle, cancelled.phase)
        assertEquals("keep this", cancelled.composedText)
        assertEquals(cancelled, cancelled.partial("late partial"))
        assertEquals(cancelled, cancelled.finish("late final"))
        assertEquals(cancelled, cancelled.fail(SpeechCaptureError.RecognitionFailed))
    }

    @Test
    fun permissionFailureIsRecoverableAndTerminalCallbacksCannotReplaceIt() {
        val denied = SpeechDraftState().start("draft").fail(SpeechCaptureError.PermissionDenied)
        assertEquals(SpeechCapturePhase.Failed, denied.phase)
        assertEquals(SpeechCaptureError.PermissionDenied, denied.error)
        assertEquals(denied, denied.partial("late partial"))
        assertEquals(denied, denied.finish("late final"))
        assertEquals(SpeechCapturePhase.RequestingPermission, denied.start("retry").phase)
    }
}
