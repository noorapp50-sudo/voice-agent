package com.seif.voiceagent

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

object LlmClient {

    data class Msg(val role: String, val content: String)

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun chat(messages: List<Msg>, maxTokens: Int = 320): String {
        val provider = Prefs.provider()
        val key = Prefs.apiKey().trim()
        if (key.isEmpty()) {
            throw IOException("مفيش مفتاح API. افتح الإعدادات وحط المفتاح الأول.")
        }
        return if (provider == Prefs.GEMINI) gemini(messages, key, maxTokens)
        else openAiCompatible(provider, messages, key, maxTokens)
    }

    private fun baseUrlFor(provider: String): String = when (provider) {
        Prefs.GROQ -> "https://api.groq.com/openai/v1"
        Prefs.OPENROUTER -> "https://openrouter.ai/api/v1"
        Prefs.CUSTOM -> Prefs.baseUrl().trim().trimEnd('/')
        else -> "https://api.groq.com/openai/v1"
    }

    private fun openAiCompatible(provider: String, messages: List<Msg>, key: String, maxTokens: Int): String {
        val base = baseUrlFor(provider)
        if (base.isEmpty()) throw IOException("المزوّد custom محتاج رابط في الإعدادات.")
        val arr = JSONArray()
        for (m in messages) {
            arr.put(JSONObject().put("role", m.role).put("content", m.content))
        }
        val body = JSONObject()
            .put("model", Prefs.model().ifEmpty { Prefs.defaultModelFor(provider) })
            .put("messages", arr)
            .put("temperature", 0.1)
            .put("max_tokens", maxTokens)
            .put("stream", false)

        val builder = Request.Builder()
            .url("$base/chat/completions")
            .addHeader("Authorization", "Bearer $key")
            .addHeader("Content-Type", "application/json")
            .post(body.toString().toRequestBody(JSON_MEDIA))
        if (provider == Prefs.OPENROUTER) {
            builder.addHeader("HTTP-Referer", "https://github.com/noorapp50-sudo/voice-agent")
            builder.addHeader("X-Title", "Voice Agent")
        }
        val raw = execute(builder.build())
        val choices = JSONObject(raw).optJSONArray("choices")
            ?: throw IOException("رد غير متوقع من المزوّد: ${raw.take(200)}")
        if (choices.length() == 0) throw IOException("المزوّد رجّع رد فاضي.")
        val msg = choices.getJSONObject(0).optJSONObject("message")
            ?: throw IOException("رد غير متوقع من المزوّد.")
        return msg.optString("content", "").ifEmpty { throw IOException("الموديل رجّع نص فاضي.") }
    }

    private fun gemini(messages: List<Msg>, key: String, maxTokens: Int): String {
        val system = messages.filter { it.role == "system" }.joinToString("\n\n") { it.content }
        val contents = JSONArray()
        for (m in messages) {
            if (m.role == "system") continue
            val role = if (m.role == "assistant") "model" else "user"
            contents.put(
                JSONObject().put("role", role)
                    .put("parts", JSONArray().put(JSONObject().put("text", m.content)))
            )
        }
        val body = JSONObject().put("contents", contents)
        if (system.isNotEmpty()) {
            body.put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system)))
            )
        }
        body.put(
            "generationConfig",
            JSONObject().put("temperature", 0.1).put("maxOutputTokens", maxTokens)
        )
        val model = Prefs.model().ifEmpty { "gemini-2.0-flash" }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$key"
        val request = Request.Builder()
            .url(url)
            .addHeader("Content-Type", "application/json")
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        val raw = execute(request)
        val root = JSONObject(raw)
        val candidates = root.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            throw IOException("Gemini مرجّعش رد: ${raw.take(200)}")
        }
        val parts = candidates.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts")
            ?: throw IOException("رد غير متوقع من Gemini.")
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            sb.append(parts.getJSONObject(i).optString("text", ""))
        }
        if (sb.isEmpty()) throw IOException("Gemini رجّع نص فاضي.")
        return sb.toString()
    }

    private fun execute(request: Request): String {
        client.newCall(request).execute().use { resp ->
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) {
                val brief = text.replace("\n", " ").take(300)
                throw IOException("خطأ ${resp.code} من المزوّد: $brief")
            }
            return text
        }
    }
}
