@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.speech

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryRecord
import platform.AVFAudio.AVAudioSessionModeMeasurement
import platform.AVFAudio.setActive
import platform.Speech.SFSpeechAudioBufferRecognitionRequest
import platform.Speech.SFSpeechRecognizer
import platform.Speech.SFSpeechRecognizerAuthorizationStatus
import platform.Speech.SFSpeechRecognizerAuthorizationStatusAuthorized
import platform.Speech.SFSpeechRecognizerAuthorizationStatusDenied
import platform.Speech.SFSpeechRecognizerAuthorizationStatusNotDetermined
import platform.Speech.SFSpeechRecognizerAuthorizationStatusRestricted
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/** iOS speech capture. Retain this object until onFinished fires or cancel() is called. */
@OptIn(ExperimentalForeignApi::class)
class IosSpeechCapture(
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onError: (SpeechCaptureError) -> Unit,
    private val onCancelled: () -> Unit,
    private val onFinished: () -> Unit,
) : NSObject() {
    private val engine = AVAudioEngine()
    private var request: SFSpeechAudioBufferRecognitionRequest? = null
    private var task: platform.Speech.SFSpeechRecognitionTask? = null
    private var stopped = false
    private var stopRequested = false
    private var inputTapInstalled = false

    fun start() {
        if (request != null || stopped) return
        SFSpeechRecognizer.requestAuthorization { status ->
            dispatch_async(dispatch_get_main_queue()) {
                if (stopped) return@dispatch_async
                when (status) {
                    SFSpeechRecognizerAuthorizationStatusAuthorized -> requestMicrophone()
                    SFSpeechRecognizerAuthorizationStatusNotDetermined,
                    SFSpeechRecognizerAuthorizationStatusDenied,
                    SFSpeechRecognizerAuthorizationStatusRestricted -> fail(SpeechCaptureError.PermissionDenied)
                    else -> fail(SpeechCaptureError.RecognitionUnavailable)
                }
            }
        }
    }

    private fun requestMicrophone() {
        AVAudioSession.sharedInstance().requestRecordPermission { granted ->
            dispatch_async(dispatch_get_main_queue()) {
                if (stopped) return@dispatch_async
                if (granted) beginRecognition() else fail(SpeechCaptureError.PermissionDenied)
            }
        }
    }

    private fun beginRecognition() {
        if (stopped) return
        val recognizer = SFSpeechRecognizer() ?: run {
            fail(SpeechCaptureError.RecognitionUnavailable)
            return
        }
        if (!recognizer.isAvailable()) {
            fail(SpeechCaptureError.RecognitionUnavailable)
            return
        }
        try {
            val audioSession = AVAudioSession.sharedInstance()
            audioSession.setCategory(AVAudioSessionCategoryRecord, mode = AVAudioSessionModeMeasurement, options = 0uL, error = null)
            audioSession.setActive(active = true, error = null)
            val speechRequest = SFSpeechAudioBufferRecognitionRequest()
            speechRequest.shouldReportPartialResults = true
            request = speechRequest
            val input = engine.inputNode
            val format = input.outputFormatForBus(0u)
            input.installTapOnBus(0u, bufferSize = 1024u, format = format) { buffer, _ ->
                buffer?.let { speechRequest.appendAudioPCMBuffer(it) }
            }
            inputTapInstalled = true
            engine.prepare()
            engine.startAndReturnError(null)
            task = recognizer.recognitionTaskWithRequest(speechRequest) { result, error ->
                if (result != null) {
                    val text = result.bestTranscription.formattedString
                    dispatch_async(dispatch_get_main_queue()) {
                        if (result.isFinal()) {
                            if (text.isBlank()) fail(SpeechCaptureError.RecognitionFailed) else finishWithText(text)
                        } else if (!stopped) onPartial(text)
                    }
                }
                if (error != null && !stopped) {
                    dispatch_async(dispatch_get_main_queue()) { fail(SpeechCaptureError.RecognitionFailed) }
                }
            }
        } catch (_: Throwable) {
            fail(SpeechCaptureError.RecognitionFailed)
        }
    }

    fun stop() {
        if (stopped) return
        val activeRequest = request
        val activeTask = task
        if (activeRequest == null || activeTask == null) {
            cancel()
            return
        }
        if (stopRequested) return
        stopRequested = true
        activeRequest.endAudio()
        if (engine.running) engine.stop()
        removeInputTap()
        activeTask.finish()
    }

    fun cancel() {
        if (stopped) return
        stopped = true
        cleanup()
        onCancelled()
        onFinished()
    }

    private fun finishWithText(text: String) {
        if (stopped) return
        stopped = true
        cleanup()
        onFinal(text)
        onFinished()
    }

    private fun fail(reason: SpeechCaptureError) {
        if (stopped) return
        stopped = true
        cleanup()
        onError(reason)
        onFinished()
    }

    private fun cleanup() {
        if (engine.running) engine.stop()
        removeInputTap()
        task?.cancel()
        task = null
        request = null
        AVAudioSession.sharedInstance().setActive(active = false, error = null)
    }

    private fun removeInputTap() {
        if (inputTapInstalled) {
            engine.inputNode.removeTapOnBus(0u)
            inputTapInstalled = false
        }
    }
}
