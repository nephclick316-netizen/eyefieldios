@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nephclick.eyefield.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionDuckOthers
import platform.AVFAudio.AVAudioSessionCategoryRecord
import platform.AVFAudio.AVAudioSessionModeMeasurement
import platform.AVFAudio.setActive
import platform.Foundation.NSLocale
import platform.Speech.SFSpeechAudioBufferRecognitionRequest
import platform.Speech.SFSpeechRecognitionTask
import platform.Speech.SFSpeechRecognizer
import platform.Speech.SFSpeechRecognizerAuthorizationStatus
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.NSEC_PER_SEC
import platform.darwin.dispatch_after
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time

private var activeEngine: AVAudioEngine? = null
private var activeTask: SFSpeechRecognitionTask? = null
private var activeRequest: SFSpeechAudioBufferRecognitionRequest? = null

private fun stopActiveSpeechSession() {
    try {
        activeEngine?.stop()
        activeEngine?.inputNode?.removeTapOnBus(0u)
    } catch (_: Throwable) {}
    try { activeRequest?.endAudio() } catch (_: Throwable) {}
    try { activeTask?.cancel() } catch (_: Throwable) {}
    activeEngine = null
    activeRequest = null
    activeTask = null
    try {
        AVAudioSession.sharedInstance().setActive(false, error = null)
    } catch (_: Throwable) {}
}

@Composable
actual fun rememberVoiceInputLauncher(
    language: String,
    onResult: (String) -> Unit
): () -> Unit {
    val latestOnResult by rememberUpdatedState(onResult)
    val latestLang by rememberUpdatedState(language)

    return remember {
        {
            // Toggle off if already listening
            if (activeEngine != null) {
                activeRequest?.endAudio()
                return@remember
            }

            SFSpeechRecognizer.requestAuthorization { status ->
                if (status != SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusAuthorized) {
                    return@requestAuthorization
                }
                AVAudioSession.sharedInstance().requestRecordPermission { micGranted ->
                    if (!micGranted) return@requestRecordPermission
                    dispatch_async(dispatch_get_main_queue()) {
                        try {
                            stopActiveSpeechSession()
                            val localeId = if (latestLang.lowercase().startsWith("fr")) "fr-FR" else "en-US"
                            val recognizer = SFSpeechRecognizer(locale = NSLocale(localeIdentifier = localeId))
                            if (!recognizer.isAvailable()) return@dispatch_async

                            val session = AVAudioSession.sharedInstance()
                            session.setCategory(
                                AVAudioSessionCategoryRecord,
                                mode = AVAudioSessionModeMeasurement,
                                options = AVAudioSessionCategoryOptionDuckOthers,
                                error = null
                            )
                            session.setActive(true, error = null)

                            val engine = AVAudioEngine()
                            val request = SFSpeechAudioBufferRecognitionRequest().apply {
                                shouldReportPartialResults = true
                            }
                            activeEngine = engine
                            activeRequest = request

                            var latestTranscript = ""
                            var delivered = false
                            fun finishAndDeliver() {
                                if (delivered) return
                                delivered = true
                                val spoken = latestTranscript.trim()
                                stopActiveSpeechSession()
                                if (spoken.isNotEmpty()) {
                                    latestOnResult(spoken)
                                }
                            }

                            activeTask = recognizer.recognitionTaskWithRequest(request) { result, error ->
                                if (result != null) {
                                    latestTranscript = result.bestTranscription.formattedString
                                    if (result.isFinal()) {
                                        finishAndDeliver()
                                    }
                                }
                                if (error != null) {
                                    finishAndDeliver()
                                }
                            }

                            val inputNode = engine.inputNode
                            val format = inputNode.outputFormatForBus(0u)
                            inputNode.installTapOnBus(0u, bufferSize = 1024u, format = format) { buffer, _ ->
                                if (buffer != null) {
                                    request.appendAudioPCMBuffer(buffer)
                                }
                            }

                            engine.prepare()
                            engine.startAndReturnError(null)

                            // Auto-stop after 8 seconds so the user gets their transcript even without manual stop
                            dispatch_after(
                                dispatch_time(DISPATCH_TIME_NOW, 8L * NSEC_PER_SEC.toLong()),
                                dispatch_get_main_queue()
                            ) {
                                if (activeEngine === engine) {
                                    finishAndDeliver()
                                }
                            }
                        } catch (_: Throwable) {
                            stopActiveSpeechSession()
                        }
                    }
                }
            }
        }
    }
}
