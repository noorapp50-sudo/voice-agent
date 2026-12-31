package com.seif.voiceagent

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * استماع مستمر بالـ SpeechRecognizer المدمج في أندرويد (على الجهاز، مجاني).
 * بيعيد نفسه لوحده بعد كل نتيجة أو خطأ.
 */
class SpeechInput(
    private val ctx: Context,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onStatus: (String) -> Unit
) {

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    @Volatile
    var active = false
        private set

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { onStatus("اتفضل اتكلم…") }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onError(error: Int) {
            val msg = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH -> ""
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> ""
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "إذن المايك مش ممنوح"
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "مشكلة شبكة في التعرف على الكلام"
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> ""
                SpeechRecognizer.ERROR_CLIENT -> ""
                SpeechRecognizer.ERROR_AUDIO -> "مشكلة في المايك"
                else -> "خطأ في التعرف على الكلام ($error)"
            }
            if (msg.isNotEmpty()) {
                LogStore.add("mic", msg)
                onStatus(msg)
            }
            restart(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1200 else 500)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!text.isNullOrBlank()) onPartial(text)
        }

        override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!text.isNullOrBlank()) {
                onFinal(text)
            } else {
                restart(400)
            }
        }
    }

    fun start() {
        if (active) return
        active = true
        main.post { listen() }
    }

    fun pause() {
        active = false
        main.post {
            try { recognizer?.cancel() } catch (e: Exception) {}
            try { recognizer?.destroy() } catch (e: Exception) {}
            recognizer = null
        }
    }

    fun resume() {
        if (active) return
        active = true
        main.post { listen() }
    }

    fun release() {
        active = false
        main.post {
            try { recognizer?.destroy() } catch (e: Exception) {}
            recognizer = null
        }
    }

    private fun listen() {
        if (!active) return
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            onStatus("التعرف على الكلام مش متاح على الجهاز ده")
            active = false
            return
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(ctx)
            recognizer?.setRecognitionListener(listener)
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Prefs.language())
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, Prefs.language())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
        }
        try {
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            LogStore.add("mic", "فشل بدء الاستماع: ${e.message}")
            restart(800)
        }
    }

    private fun restart(delayMs: Long) {
        if (!active) return
        main.postDelayed({
            if (active) {
                try { recognizer?.cancel() } catch (e: Exception) {}
                listen()
            }
        }, delayMs)
    }
}
