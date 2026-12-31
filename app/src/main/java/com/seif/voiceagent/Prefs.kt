package com.seif.voiceagent

import android.content.Context
import android.content.SharedPreferences

object Prefs {

    const val GROQ = "groq"
    const val OPENROUTER = "openrouter"
    const val GEMINI = "gemini"
    const val CUSTOM = "custom"

    private const val NAME = "va_prefs"
    private var sp: SharedPreferences? = null

    fun init(ctx: Context) {
        if (sp == null) {
            sp = ctx.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        }
    }

    private fun p(): SharedPreferences =
        sp ?: throw IllegalStateException("Prefs مش initialized")

    fun provider(): String = p().getString("provider", GROQ) ?: GROQ
    fun setProvider(v: String) { p().edit().putString("provider", v).apply() }

    fun apiKey(): String = p().getString("api_key", "") ?: ""
    fun setApiKey(v: String) { p().edit().putString("api_key", v).apply() }

    fun model(): String = p().getString("model", defaultModelFor(provider())) ?: defaultModelFor(provider())
    fun setModel(v: String) { p().edit().putString("model", v).apply() }

    fun baseUrl(): String = p().getString("base_url", "") ?: ""
    fun setBaseUrl(v: String) { p().edit().putString("base_url", v).apply() }

    fun language(): String = p().getString("language", "ar-EG") ?: "ar-EG"
    fun setLanguage(v: String) { p().edit().putString("language", v).apply() }

    fun ttsEnabled(): Boolean = p().getBoolean("tts", true)
    fun setTts(v: Boolean) { p().edit().putBoolean("tts", v).apply() }

    fun maxSteps(): Int = p().getInt("max_steps", 14)
    fun setMaxSteps(v: Int) { p().edit().putInt("max_steps", v).apply() }

    fun stepDelayMs(): Int = p().getInt("step_delay", 1200)
    fun setStepDelay(v: Int) { p().edit().putInt("step_delay", v).apply() }

    fun defaultModelFor(provider: String): String = when (provider) {
        GROQ -> "llama-3.3-70b-versatile"
        OPENROUTER -> "meta-llama/llama-3.3-70b-instruct:free"
        GEMINI -> "gemini-2.0-flash"
        else -> ""
    }
}
