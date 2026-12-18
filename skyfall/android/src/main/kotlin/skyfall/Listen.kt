package skyfall

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.*
import android.view.Gravity

// A visible activity owns the microphone for one utterance. No background mic or cloud fallback.
class Listen : Activity(), RecognitionListener {
    private var recognizer: SpeechRecognizer? = null
    private var delivered = false
    private var error: String? = null
    private var result: String? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Bar.live?.listening(true)
        setContentView(
            stack().apply {
                round(panel)
                pad(22)
                add(
                    label("Listening on device…", 18, periwinkle, true).apply {
                        gravity = Gravity.CENTER
                    },
                    250,
                )
                add(button("Stop listening") { finish() }, h = 48, top = 20)
            }
        )
        if (
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
            listen()
        else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7)
    }

    override fun onRequestPermissionsResult(
        code: Int,
        permissions: Array<out String>,
        grants: IntArray,
    ) {
        super.onRequestPermissionsResult(code, permissions, grants)
        if (grants.firstOrNull() == PackageManager.PERMISSION_GRANTED) listen()
        else fail("Microphone permission is off.")
    }

    private fun listen() {
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(this))
            return fail("Install on-device recognition first.")
        try {
            recognizer =
                SpeechRecognizer.createOnDeviceSpeechRecognizer(this).apply {
                    setRecognitionListener(this@Listen)
                    startListening(
                        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(
                                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                            )
                            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    )
                }
        } catch (_: RuntimeException) {
            fail("On-device speech unavailable.")
        }
    }

    private fun fail(text: String) {
        error = text
        finish()
    }

    override fun onError(error: Int) = fail("No offline speech result. Check your voice pack.")

    override fun onResults(results: Bundle) {
        result = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
        finish()
    }

    override fun onStop() {
        if (!isChangingConfigurations) {
            recognizer?.cancel()
            if (!delivered) {
                delivered = true
                Bar.live?.heard(result, error)
            }
            finish()
        }
        super.onStop()
    }

    override fun onDestroy() {
        recognizer?.destroy()
        super.onDestroy()
    }

    override fun onReadyForSpeech(params: Bundle?) = Unit

    override fun onBeginningOfSpeech() = Unit

    override fun onRmsChanged(rmsdB: Float) = Unit

    override fun onBufferReceived(buffer: ByteArray?) = Unit

    override fun onEndOfSpeech() = Unit

    override fun onPartialResults(partialResults: Bundle?) = Unit

    override fun onEvent(type: Int, params: Bundle?) = Unit
}
