@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rerere.rikkahub.ui.components.speech

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryRecord
import platform.AVFAudio.AVAudioSessionModeMeasurement
import platform.Foundation.NSLocale
import platform.Speech.SFSpeechAudioBufferRecognitionRequest
import platform.Speech.SFSpeechRecognizer
import platform.Speech.SFSpeechRecognizerAuthorizationStatusAuthorized
import platform.Speech.SFSpeechRecognizerAuthorizationStatusNotDetermined
import platform.Speech.SFSpeechRecognizerAuthorizationStatusRestricted
import platform.Speech.SFSpeechRecognizerAuthorizationStatusDenied
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/** iOS speech capture. Retain this object until onFinished fires or cancel() is called. */
@OptIn(ExperimentalForeignApi::class)
class IosSpeechCapture(
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onError: (String) -> Unit,
    private val onCancelled: () -> Unit,
    private val onFinished: () -> Unit,
) : NSObject() {
    private val engine = AVAudioEngine()
    private var request: SFSpeechAudioBufferRecognitionRequest? = null
    private var task: platform.Speech.SFSpeechRecognitionTask? = null
    private var stopped = false

    fun start() {
        if (request != null || stopped) return
        SFSpeechRecognizer.requestAuthorization { status ->
            when (status) {
                SFSpeechRecognizerAuthorizationStatusAuthorized -> requestMicrophone()
                SFSpeechRecognizerAuthorizationStatusNotDetermined -> fail("Speech permission was not determined.")
                SFSpeechRecognizerAuthorizationStatusDenied -> fail("Speech recognition permission was denied. Enable it in Settings.")
                SFSpeechRecognizerAuthorizationStatusRestricted -> fail("Speech recognition is restricted on this device.")
                else -> fail("Speech recognition is unavailable.")
            }
        }
    }

    private fun requestMicrophone() {
        AVAudioSession.sharedInstance().requestRecordPermission { granted ->
            if (granted) beginRecognition() else fail("Microphone permission was denied. Enable it in Settings.")
        }
    }

    private fun beginRecognition() {
        if (stopped) return
        val recognizer = SFSpeechRecognizer(locale = NSLocale.currentLocale) ?: run {
            fail("Speech recognition is unavailable for the current locale.")
            return
        }
        if (!recognizer.isAvailable()) {
            fail("Speech recognition service is currently unavailable.")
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
                speechRequest.appendAudioPCMBuffer(buffer)
            }
            engine.prepare()
            engine.startAndReturnError(null)
            task = recognizer.recognitionTaskWithRequest(speechRequest) { result, error ->
                if (result != null) {
                    val text = result.bestTranscription.formattedString
                    dispatch_async(dispatch_get_main_queue()) {
                        if (result.isFinal()) finishWithText(text) else if (!stopped) onPartial(text)
                    }
                }
                if (error != null && !stopped) fail(error.localizedDescription)
            }
        } catch (failure: Throwable) {
            fail(failure.message ?: "Could not start speech recognition.")
        }
    }

    fun stop() {
        if (stopped) return
        request?.endAudio()
        engine.stop()
        engine.inputNode.removeTapOnBus(0u)
        task?.finish()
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

    private fun fail(message: String) {
        if (stopped) return
        stopped = true
        cleanup()
        onError(message)
        onFinished()
    }

    private fun cleanup() {
        if (engine.running) engine.stop()
        engine.inputNode.removeTapOnBus(0u)
        task?.cancel()
        task = null
        request = null
        AVAudioSession.sharedInstance().setActive(active = false, error = null)
    }
}
