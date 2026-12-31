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

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun chat(messages: List<Msg>, maxTokens: Int = 320): String {
        val keys = KeyStore.enabled()
        if (keys.isEmpty()) {
            throw IOException("مفيش مفاتيح شغالة. ضيف مفتاح من الإعدادات.")
        }
        val errors = StringBuilder()
        for (k in keys) {
            try {
                val reply = call(k, messages, maxTokens)
                KeyStore.bumpUsage(k.id)
                return reply
            } catch (e: Exception) {
                val msg = e.message ?: "خطأ غير معروف"
                errors.append("• ").append(k.label()).append(": ").append(msg).append('\n')
                LogStore.add("ai", "فشل ${k.label()}: $msg")
            }
        }
        throw IOException("كل المفاتيح فشلت:\n${errors.toString().trim()}")
    }

    /** اختبار مفتاح واحد: طلب صغير جدًا + نتيجة واضحة. */
    fun testKey(k: KeyStore.Key): KeyTest {
        val start = System.currentTimeMillis()
        return try {
            call(k, listOf(Msg("system", "رد بكلمة واحدة بس."), Msg("user", "قول: تمام")), 8)
            val ms = System.currentTimeMillis() - start
            KeyTest(true, "شغال — رد في ${ms / 1000.0} ثانية")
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
            KeyTest(false, "خطأ: " + (e.message ?: "").take(80))
        }
    }

    fun call(k: KeyStore.Key, messages: List<Msg>, maxTokens: Int): String {
        val base = KeyStore.baseUrlFor(k.provider, k.baseUrl).trim().trimEnd('/')
        if (base.isEmpty()) throw IOException("محتاج رابط (base URL) للمفتاح ده")
        val arr = JSONArray()
        for (m in messages) {
            arr.put(JSONObject().put("role", m.role).put("content", m.content))
        }
        val body = JSONObject()
            .put("model", k.model.ifBlank { KeyStore.defaultModel(k.provider) })
            .put("messages", arr)
            .put("temperature", 0.1)
            .put("max_tokens", maxTokens)
            .put("stream", false)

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
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) {
                val brief = text.replace("\n", " ").take(220)
                throw ProviderError(resp.code, resp.header("Retry-After"), "HTTP ${resp.code}: $brief")
            }
            val choices = JSONObject(text).optJSONArray("choices")
                ?: throw IOException("رد غير متوقع: ${text.take(180)}")
            if (choices.length() == 0) throw IOException("رد فاضي من الموديل")
            val msg = choices.getJSONObject(0).optJSONObject("message")
                ?: throw IOException("رد غير متوقع من المزوّد")
            val content = msg.optString("content", "")
            if (content.isBlank()) throw IOException("الموديل رجّع نص فاضي")
            return content
        }
    }
}
