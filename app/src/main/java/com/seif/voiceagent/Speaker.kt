package com.seif.voiceagent

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

object Speaker {

    private var tts: TextToSpeech? = null
    private var ready = false

    fun init(ctx: Context) {
        if (tts != null) return
        tts = TextToSpeech(ctx.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                try {
                    val candidates = listOf(
                        Locale.forLanguageTag("ar-EG"),
                        Locale.forLanguageTag("ar"),
                        Locale.forLanguageTag("ar-SA"),
                        Locale.US
                    )
                    for (loc in candidates) {
                        val res = tts?.setLanguage(loc)
                        if (res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED) break
                    }
                } catch (e: Exception) {
                }
            }
        }
    }

    fun speak(text: String) {
        if (text.isBlank()) return
        if (!Prefs.ttsEnabled()) return
        val t = tts ?: return
        if (!ready) return
        try {
            t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "va-" + System.currentTimeMillis())
        } catch (e: Exception) {
        }
    }

    fun stop() {
        try { tts?.stop() } catch (e: Exception) {}
    }

    fun shutdown() {
        try { tts?.stop() } catch (e: Exception) {}
        try { tts?.shutdown() } catch (e: Exception) {}
        tts = null
        ready = false
    }
}
