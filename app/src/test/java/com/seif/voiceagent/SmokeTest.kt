package com.seif.voiceagent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SmokeTest {

    @Before
    fun setup() {
        Prefs.init(RuntimeEnvironment.getApplication())
        KeyStore.init(RuntimeEnvironment.getApplication())
        KeyStore.save(emptyList())
    }

    @Test
    fun mainActivityLaunches() {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        assertNotNull(c.get())
        assertTrue(c.get().isFinishing.not())
    }

    @Test
    fun settingsActivityLaunches() {
        val c = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        assertNotNull(c.get())
    }

    @Test
    fun logsActivityLaunches() {
        val c = Robolectric.buildActivity(LogsActivity::class.java).setup()
        assertNotNull(c.get())
    }

    @Test
    fun keyStoreOrderingAndToggle() {
        KeyStore.add("groq", "k1", "m1", "")
        KeyStore.add("openrouter", "k2", "m2", "")
        assertEquals(2, KeyStore.all().size)
        assertEquals("k1", KeyStore.all()[0].key)

        KeyStore.move(KeyStore.all()[0].id, false)
        assertEquals("k2", KeyStore.all()[0].key)

        val second = KeyStore.all()[1]
        KeyStore.setEnabled(second.id, false)
        assertEquals(1, KeyStore.enabled().size)

        val only = KeyStore.enabled()[0]
        KeyStore.bumpUsage(only.id)
        KeyStore.bumpUsage(only.id)
        assertEquals(2, KeyStore.usedToday(KeyStore.all().first { it.id == only.id }))
    }

    @Test
    fun keyStoreRemoveAndDefaults() {
        KeyStore.add("cloudflare", "cfkey", "", "https://api.cloudflare.com/client/v4/accounts/abc/ai/v1")
        val k = KeyStore.all()[0]
        assertEquals("@cf/meta/llama-3.3-70b-instruct-fp8-fast", k.model)
        assertEquals("https://api.cloudflare.com/client/v4/accounts/abc/ai/v1", KeyStore.baseUrlFor(k.provider, k.baseUrl))
        KeyStore.remove(k.id)
        assertEquals(0, KeyStore.all().size)
    }

    @Test
    fun messageTextPrefersContentAndUsesReasoningWhenContentIsEmpty() {
        val withContent = org.json.JSONObject("""{"content":"تمام","reasoning":"تفكير داخلي"}""")
        assertEquals("تمام", LlmClient.extractMessageText(withContent))

        val withReasoning = org.json.JSONObject("""{"content":"   ","reasoning":"رد بديل"}""")
        assertEquals("رد بديل", LlmClient.extractMessageText(withReasoning))

        val withReasoningContent = org.json.JSONObject("""{"content":null,"reasoning_content":"رد بديل ٢"}""")
        assertEquals("رد بديل ٢", LlmClient.extractMessageText(withReasoningContent))
    }

    @Test
    fun groqFallbackModelsAreOrderedAndOtherProvidersAreUnchanged() {
        assertEquals(
            listOf("openai/gpt-oss-120b", "openai/gpt-oss-20b", "qwen/qwen3.8-27b"),
            LlmClient.candidateModels("groq", "openai/gpt-oss-120b")
        )
        assertEquals(listOf("my-model"), LlmClient.candidateModels("openrouter", "my-model"))
    }

    @Test
    fun chatRequestBodyUses512TokensAndReasoningLowForGptOssOnly() {
        val messages = listOf(LlmClient.Msg("user", "قول تمام"))
        val gptOss = LlmClient.buildChatBody("groq", "openai/gpt-oss-120b", messages, 512)
        assertEquals(512, gptOss.getInt("max_tokens"))
        assertEquals("low", gptOss.getString("reasoning_effort"))

        val qwen = LlmClient.buildChatBody("groq", "qwen/qwen3.8-27b", messages, 512)
        assertEquals(512, qwen.getInt("max_tokens"))
        assertEquals(false, qwen.has("reasoning_effort"))
    }

    @Test
    fun providerDefaults() {
        assertEquals("openai/gpt-oss-120b", KeyStore.defaultModel("groq"))
        assertEquals("gemini-2.0-flash", KeyStore.defaultModel("gemini"))
        assertTrue(KeyStore.baseUrlFor("groq", "").startsWith("https://api.groq.com"))
        assertTrue(KeyStore.baseUrlFor("gemini", "").contains("openai"))
    }
}
