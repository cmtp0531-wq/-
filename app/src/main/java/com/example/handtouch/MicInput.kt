package com.example.handtouch

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * 채팅창의 마이크 버튼. 안드로이드 음성 인식(한국어)으로 한 마디를 받아 글자로 돌려준다.
 * 인식이 끝나면 저절로 꺼지고, 버튼을 다시 누르면 취소된다.
 */
class MicInput(
    private val activity: Activity,
    private val onText: (String) -> Unit,
    private val onListening: (Boolean) -> Unit,
    private val onError: (String) -> Unit
) {
    private var sr: SpeechRecognizer? = null
    private var listening = false

    fun toggle() {
        if (listening) stop() else start()
    }

    fun stop() {
        runCatching { sr?.cancel() }
        runCatching { sr?.destroy() }
        sr = null
        listening = false
        onListening(false)
    }

    private fun start() {
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MainActivity.REQ_MIC)
            onError("마이크 권한을 허용한 뒤 다시 눌러 줘")
            return
        }
        stop()
        if (!SpeechRecognizer.isRecognitionAvailable(activity)) {
            onError("이 기기에는 음성 인식이 없어")
            return
        }
        val r = SpeechRecognizer.createSpeechRecognizer(activity)
        sr = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onResults(results: Bundle?) {
                val said = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                stop()
                if (said.isBlank()) onError("못 들었어, 다시 말해 줘") else onText(said)
            }

            override fun onPartialResults(partialResults: Bundle?) {}

            override fun onError(error: Int) {
                stop()
                onError(
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "못 들었어, 다시 말해 줘"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "음성 인식 서버에 연결하지 못했어"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "마이크 권한이 없어"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "음성 인식이 아직 바빠"
                        else -> "음성 인식을 하지 못했어 ($error)"
                    }
                )
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        listening = true
        onListening(true)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        val ok = runCatching { r.startListening(intent) }.isSuccess
        if (!ok) {
            stop()
            onError("마이크를 열지 못했어")
        }
    }
}
