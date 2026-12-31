package com.seif.voiceagent

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * قائمة مفاتيح المزوّدين بالترتيب، مخزّنة مشفّرة على الجهاز
 * (EncryptedSharedPreferences + Android Keystore). مفيش أي مفتاح في الكود أو الـ APK.
 */
object KeyStore {

    data class Key(
        val id: String,
        val provider: String,
        val key: String,
        val model: String,
        val baseUrl: String,
        val enabled: Boolean,
        val usedToday: Int,
        val usedDate: String
    ) {
        fun label(): String {
            val p = providerLabel(provider)
            return if (model.isBlank()) p else "$p · $model"
        }
    }

    val PROVIDERS = arrayOf("groq", "openrouter", "gemini", "cloudflare", "custom")
    val PROVIDER_LABELS = arrayOf(
        "Groq", "OpenRouter", "Google AI Studio", "Cloudflare Workers AI", "مخصص"
    )

    fun providerLabel(p: String): String {
        val i = PROVIDERS.indexOf(p)
        return if (i >= 0) PROVIDER_LABELS[i] else "مخصص"
    }

    fun defaultModel(p: String): String = when (p) {
        "groq" -> "llama-3.3-70b-versatile"
        "openrouter" -> "meta-llama/llama-3.3-70b-instruct:free"
        "gemini" -> "gemini-2.0-flash"
        "cloudflare" -> "@cf/meta/llama-3.3-70b-instruct-fp8-fast"
        else -> ""
    }

    fun baseUrlFor(p: String, custom: String): String = when (p) {
        "groq" -> "https://api.groq.com/openai/v1"
        "openrouter" -> "https://openrouter.ai/api/v1"
        "gemini" -> "https://generativelanguage.googleapis.com/v1beta/openai"
        "cloudflare" -> custom.ifBlank { "" }
        else -> custom
    }

    private const val ENC_NAME = "va_keys_enc"
    private const val PLAIN_NAME = "va_keys"
    private var sp: SharedPreferences? = null
    private val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun init(ctx: Context) {
        if (sp != null) return
        val app = ctx.applicationContext
        val encrypted = try {
            val masterKey = MasterKey.Builder(app)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                app,
                ENC_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            LogStore.add("keys", "تعذّر تشفير المخزن، هستخدم مخزن عادي: ${e.message}")
            null
        }
        if (encrypted != null) {
            sp = encrypted
            migrateFromPlain(app, encrypted)
        } else {
            sp = app.getSharedPreferences(PLAIN_NAME, Context.MODE_PRIVATE)
        }
    }

    /** ينقل مفاتيح النسخة القديمة غير المشفّرة للمخزن المشفّر ويمسحها. */
    private fun migrateFromPlain(app: Context, target: SharedPreferences) {
        try {
            val plain = app.getSharedPreferences(PLAIN_NAME, Context.MODE_PRIVATE)
            val old = plain.getString("keys", null) ?: return
            if (target.getString("keys", null) == null) {
                target.edit().putString("keys", old).apply()
            }
            plain.edit().remove("keys").apply()
        } catch (e: Exception) {
            LogStore.add("keys", "تعذّر نقل المفاتيح القديمة: ${e.message}")
        }
    }

    private fun p(): SharedPreferences =
        sp ?: throw IllegalStateException("KeyStore مش initialized")

    private fun today(): String = fmt.format(Date())

    fun all(): List<Key> {
        val raw = p().getString("keys", "[]") ?: "[]"
        val out = ArrayList<Key>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    Key(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        provider = o.optString("provider", "groq"),
                        key = o.optString("key", ""),
                        model = o.optString("model", ""),
                        baseUrl = o.optString("baseUrl", ""),
                        enabled = o.optBoolean("enabled", true),
                        usedToday = o.optInt("used", 0),
                        usedDate = o.optString("usedDate", "")
                    )
                )
            }
        } catch (e: Exception) {
            LogStore.add("keys", "خطأ في قراءة المفاتيح: ${e.message}")
        }
        return out
    }

    fun save(list: List<Key>) {
        val arr = JSONArray()
        for (k in list) {
            arr.put(
                JSONObject()
                    .put("id", k.id)
                    .put("provider", k.provider)
                    .put("key", k.key)
                    .put("model", k.model)
                    .put("baseUrl", k.baseUrl)
                    .put("enabled", k.enabled)
                    .put("used", k.usedToday)
                    .put("usedDate", k.usedDate)
            )
        }
        p().edit().putString("keys", arr.toString()).apply()
    }

    fun enabled(): List<Key> = all().filter { it.enabled && it.key.isNotBlank() }

    fun add(provider: String, key: String, model: String, baseUrl: String) {
        val list = ArrayList(all())
        list.add(
            Key(
                id = UUID.randomUUID().toString(),
                provider = provider,
                key = key.trim(),
                model = model.trim().ifBlank { defaultModel(provider) },
                baseUrl = baseUrl.trim(),
                enabled = true,
                usedToday = 0,
                usedDate = ""
            )
        )
        save(list)
        LogStore.add("keys", "اتضاف مفتاح ${providerLabel(provider)}")
    }

    fun remove(id: String) {
        val list = ArrayList(all())
        list.removeAll { it.id == id }
        save(list)
    }

    fun setEnabled(id: String, enabled: Boolean) {
        save(all().map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    fun move(id: String, up: Boolean) {
        val list = ArrayList(all())
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return
        val j = if (up) i - 1 else i + 1
        if (j < 0 || j >= list.size) return
        val tmp = list[i]
        list[i] = list[j]
        list[j] = tmp
        save(list)
    }

    fun bumpUsage(id: String) {
        val d = today()
        save(all().map {
            if (it.id == id) {
                val used = if (it.usedDate == d) it.usedToday + 1 else 1
                it.copy(usedToday = used, usedDate = d)
            } else {
                if (it.usedDate != d) it.copy(usedToday = 0, usedDate = d) else it
            }
        })
    }

    fun usedToday(k: Key): Int = if (k.usedDate == today()) k.usedToday else 0

    fun migrateIfNeeded() {
        if (all().isNotEmpty()) return
        val oldKey = Prefs.apiKey().trim()
        if (oldKey.isNotEmpty()) {
            add(Prefs.provider(), oldKey, Prefs.model(), Prefs.baseUrl())
            Prefs.setApiKey("")
        }
    }
}
