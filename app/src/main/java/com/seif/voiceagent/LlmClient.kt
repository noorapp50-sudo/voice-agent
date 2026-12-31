package com.seif.voiceagent

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * طبقة واحدة لكل المزوّدين (كلهم OpenAI-compatible).
 * بتلفّ على المفاتيح بالترتيب: أول مفتاح يرد بنجاح هو اللي بيستخدمه،
 * ولو مفتاح رجّع 429 أو أي خطأ بتنتقل للي بعده في نفس المهمة.
 */
object LlmClient {

    data class Msg(val role: String, val content: String)

    class ProviderError(val code: Int, val retryAfter: String?, message: String) : IOException(message)

    data class KeyTest(val ok: Boolean, val message: String)

    private data class ModelReply(val text: String, val model: String)

    private class EmptyModelResponseException(val model: String) : IOException("الموديل رجّع نص فاضي")

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun chat(messages: List<Msg>, maxTokens: Int = 512): String {
        val keys = KeyStore.enabled()
        if (keys.isEmpty()) {
            throw IOException("مفيش مفاتيح شغالة. ضيف مفتاح من الإعدادات.")
        }
        val errors = StringBuilder()
        for (k in keys) {
            try {
                val reply = completeWithFallback(k, messages, maxTokens)
                KeyStore.bumpUsage(k.id)
                LogStore.add("ai", "الموديل المستخدم: ${reply.model}")
                return reply.text
            } catch (e: Exception) {
                val msg = e.message ?: "خطأ غير معروف"
                errors.append("• ").append(k.label()).append(": ").append(msg).append('\n')
                LogStore.add("ai", "فشل ${k.label()}: $msg")
            }
        }
        throw IOException("كل المفاتيح فشلت:\n${errors.toString().trim()}")
    }

    /** اختبار مفتاح واحد: طلب قصير، وحد التوكنز يسمح لموديلات التفكير بإرجاع محتوى. */
    fun testKey(k: KeyStore.Key): KeyTest {
        val start = System.currentTimeMillis()
        return try {
            val reply = completeWithFallback(
                k,
                listOf(Msg("system", "رد بكلمة واحدة بس."), Msg("user", "قول: تمام")),
                512
            )
            val ms = System.currentTimeMillis() - start
            KeyTest(true, "شغال — ${reply.model} — رد في ${ms / 1000.0} ثانية")
        } catch (e: ProviderError) {
            when (e.code) {
                401, 403 -> KeyTest(false, "مفتاح غلط (${e.code})")
                429 -> KeyTest(false, "خلص الحد (429)" + if (e.retryAfter != null) " — يرجع بعد ${e.retryAfter} ثانية" else "")
                404 -> KeyTest(false, "الموديل مش موجود (404)")
                else -> KeyTest(false, "خطأ ${e.code}")
            }
        } catch (e: java.net.UnknownHostException) {
            KeyTest(false, "مفيش نت")
        } catch (e: java.net.SocketTimeoutException) {
            KeyTest(false, "السيرفر مش راد")
        } catch (e: Exception) {
            KeyTest(false, "خطأ: " + (e.message ?: "").take(120))
        }
    }

    fun call(k: KeyStore.Key, messages: List<Msg>, maxTokens: Int = 512): String =
        completeWithFallback(k, messages, maxTokens).text

    private fun completeWithFallback(k: KeyStore.Key, messages: List<Msg>, maxTokens: Int): ModelReply {
        val candidates = candidateModels(k.provider, k.model.ifBlank { KeyStore.defaultModel(k.provider) })
        var lastFallbackError: Exception? = null

        for ((index, model) in candidates.withIndex()) {
            try {
                val text = callOnce(k, messages, maxTokens, model)
                if (index > 0) LogStore.add("ai", "نجح fallback بالموديل: $model")
                return ModelReply(text, model)
            } catch (e: EmptyModelResponseException) {
                LogStore.add("ai", "رد فاضي من الموديل: $model")
                if (index == candidates.lastIndex) {
                    throw IOException(
                        "رد فاضي بعد تجربة الموديلات: ${candidates.joinToString(", ")}",
                        e
                    )
                }
            } catch (e: Exception) {
                if (index == 0 || k.provider != "groq") throw e
                lastFallbackError = e
                LogStore.add("ai", "فشل fallback للموديل $model: ${(e.message ?: "خطأ غير معروف").take(120)}")
            }
        }

        if (lastFallbackError != null) throw lastFallbackError
        throw IOException("الموديل رجّع نص فاضي")
    }

    internal fun candidateModels(provider: String, model: String): List<String> {
        val primary = model.ifBlank { KeyStore.defaultModel(provider) }
        if (provider != "groq") return listOf(primary)
        return listOf(primary, "openai/gpt-oss-20b", "qwen/qwen3.8-27b").distinct()
    }

    internal fun extractMessageText(message: JSONObject): String? {
        val content = valueAsText(message.opt("content"))
        if (content.isNotBlank()) return content.trim()

        for (field in arrayOf("reasoning", "reasoning_content")) {
            val reasoning = valueAsText(message.opt(field))
            if (reasoning.isNotBlank()) return reasoning.trim()
        }
        return null
    }

    private fun valueAsText(value: Any?): String = when (value) {
        null, JSONObject.NULL -> ""
        is String -> value
        is JSONArray -> buildString {
            for (i in 0 until value.length()) {
                val item = value.optJSONObject(i)
                if (item != null) append(item.optString("text", ""))
                else append(value.optString(i, ""))
            }
        }
        else -> value.toString()
    }

    internal fun buildChatBody(provider: String, model: String, messages: List<Msg>, maxTokens: Int): JSONObject {
        val arr = JSONArray()
        for (m in messages) {
            arr.put(JSONObject().put("role", m.role).put("content", m.content))
        }
        val body = JSONObject()
            .put("model", model)
            .put("messages", arr)
            .put("temperature", 0.1)
            .put("max_tokens", maxTokens)
            .put("stream", false)
        if (provider == "groq" && model.startsWith("openai/gpt-oss-")) {
            body.put("reasoning_effort", "low")
        }
        return body
    }

    private fun callOnce(k: KeyStore.Key, messages: List<Msg>, maxTokens: Int, model: String): String {
        val base = KeyStore.baseUrlFor(k.provider, k.baseUrl).trim().trimEnd('/')
        if (base.isEmpty()) throw IOException("محتاج رابط (base URL) للمفتاح ده")
        val body = buildChatBody(k.provider, model, messages, maxTokens)

        val builder = Request.Builder()
            .url("$base/chat/completions")
            .addHeader("Authorization", "Bearer " + k.key)
            .addHeader("Content-Type", "application/json")
            .post(body.toString().toRequestBody(JSON_MEDIA))
        if (k.provider == "openrouter") {
            builder.addHeader("HTTP-Referer", "https://github.com/noorapp50-sudo/voice-agent")
            builder.addHeader("X-Title", "Voice Agent")
        }

        client.newCall(builder.build()).execute().use { resp ->
            val responseText = resp.body?.string() ?: ""
            if (!resp.isSuccessful) {
                val brief = responseText.replace("\n", " ").take(220)
                throw ProviderError(resp.code, resp.header("Retry-After"), "HTTP ${resp.code}: $brief")
            }
            val choices = JSONObject(responseText).optJSONArray("choices")
                ?: throw IOException("رد غير متوقع: ${responseText.take(180)}")
            if (choices.length() == 0) throw EmptyModelResponseException(model)
            val msg = choices.getJSONObject(0).optJSONObject("message")
                ?: throw IOException("رد غير متوقع من المزوّد")
            val content = extractMessageText(msg)
            if (content.isNullOrBlank()) throw EmptyModelResponseException(model)
            return content
        }
    }
}
