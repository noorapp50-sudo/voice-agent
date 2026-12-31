package com.seif.voiceagent

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * حلقة الوكيل: حالة الشاشة -> الموديل -> أمر JSON واحد -> تنفيذ -> تكرار.
 */
object AgentEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var speech: SpeechInput? = null
    private var job: Job? = null

    @Volatile
    private var busy = false

    @Volatile
    private var stopRequested = false

    @Volatile
    var listening = false
        private set

    fun isBusy(): Boolean = busy

    data class Cmd(val action: String, val target: String, val text: String, val say: String, val done: Boolean)

    private val SYSTEM_PROMPT = """
انت وكيل صوتي بيتحكم في موبايل أندرويد نيابة عن المستخدم. هتوصلك شاشة الموبايل كنص فيه عناصر مرقّمة، وترجع أمر واحد بس بصيغة JSON.

شكل الرد المطلوب (JSON واحد بس، بدون أي كلام حواليه):
{"action":"click","target":"12","text":"","say":"بفتح الإعدادات","done":false}

الحقول:
- action: click | tap | swipe | long_press | set_text | scroll | back | home | recents | notifications | quick_settings | open_app | open_url | wait | speak | done
- target: لـ click رقم العنصر بين الأقواس المربعة. لـ tap "x,y". لـ swipe "x1,y1,x2,y2". لـ scroll "down" أو "up". لـ open_app اسم التطبيق أو الباكدج. لـ wait المدة بالميلي ثانية.
- text: النص المطلوب كتابته في set_text، أو الرابط في open_url، أو الجملة في speak.
- say: جملة قصيرة بالعامية المصرية (اختياري).
- done: true لما المهمة تخلص أو لما تحتاج تسأل المستخدم.

قواعد مهمة:
1) أمر واحد في كل رد. مش أكتر.
2) استخدم أرقام العناصر من الشاشة اللي وصلتك. العنصر بيبان كده: [12] Button "إرسال" id=send click @540,1800 يعني index = 12.
3) بعد كل أمر هتشوف الشاشة الجديدة وتقرر الخطوة اللي بعدها. متخمنش إن حاجة نجحت من غير ما تشوفها.
4) للكتابة: نقر على خانة الكتابة الأول (لو مش واضح إنها متحددة)، وبعدين set_text.
5) لو التطبيق اللي عايزه مش مفتوح، استخدم open_app.
6) ممنوع تكتب أي باسورد أو كود تحقق أو رقم بطاقة أو أي سر. لو الشاشة فيها حاجة من دي، ارجع done=true وقول للمستخدم يتصرف بنفسه.
7) متخترعش أزرار أو عناصر مش موجودة في الشاشة. لو مش لاقي حاجة، ارجع done=true مع سبب واضح.
8) خليك مختصر جدًا في say.
""".trimIndent()

    fun start(ctx: Context) {
        val app = ctx.applicationContext
        Speaker.init(app)
        if (speech == null) {
            speech = SpeechInput(
                app,
                onPartial = { t -> AgentBus.transcript(t, false) },
                onFinal = { t -> AgentBus.transcript(t, true); handleCommand(t) },
                onStatus = { s -> AgentBus.status(s) }
            )
        }
        stopRequested = false
        listening = true
        speech?.resume()
        AgentBus.status("بيسمع… قول أمرك")
        LogStore.add("agent", "بدأ الاستماع")
    }

    /** تنفيذ أمر مكتوب (مش صوت) — مفيد لو المكان صاخب أو للاختبار. */
    fun submitCommand(ctx: Context, text: String) {
        val app = ctx.applicationContext
        Speaker.init(app)
        stopRequested = false
        handleCommand(text)
    }

    fun stop(reason: String) {
        stopRequested = true
        listening = false
        job?.cancel()
        job = null
        speech?.pause()
        Speaker.stop()
        busy = false
        AgentBus.status(reason)
        LogStore.add("agent", reason)
        AgentBus.finished()
    }

    fun release() {
        stopRequested = true
        listening = false
        job?.cancel()
        job = null
        speech?.release()
        speech = null
        Speaker.shutdown()
        busy = false
    }

    private fun handleCommand(text: String) {
        if (busy) {
            AgentBus.status("مشغول في مهمة… استنى ثانية")
            return
        }
        val a11y = AgentAccessibilityService.instance
        if (a11y == null) {
            AgentBus.status("خدمة الوصول مش شغالة — فعّلها من إعدادات أندرويد")
            Speaker.speak("خدمة الوصول مش شغالة")
            return
        }
        stopRequested = false
        busy = true
        listening = false
        speech?.pause()
        AgentBus.status("شغال على: $text")
        LogStore.add("user", text)
        job = scope.launch {
            try {
                runTask(text, a11y)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: "خطأ غير معروف"
                LogStore.add("err", msg)
                AgentBus.status("مشكلة: $msg")
                Speaker.speak("حصلت مشكلة")
            } finally {
                busy = false
                if (!stopRequested) resumeListening()
            }
        }
    }

    private fun resumeListening() {
        if (stopRequested) return
        listening = true
        speech?.resume()
        AgentBus.status("جاهز — اتكلم")
    }

    private suspend fun runTask(command: String, a11y: AgentAccessibilityService) {
        val messages = ArrayList<LlmClient.Msg>()
        messages.add(LlmClient.Msg("system", SYSTEM_PROMPT))
        delay(250)
        val first = a11y.snapshot()
        if (first == null) {
            say("مش قادر أشوف الشاشة. اقفل خدمة الوصول وافتحها تاني.")
            return
        }
        if (first.sensitiveReason != null) {
            sensitiveStop(first.sensitiveReason)
            return
        }
        messages.add(
            LlmClient.Msg(
                "user",
                "طلب المستخدم: $command\n\nالشاشة الحالية (${first.packageName}):\n${first.text}"
            )
        )

        var step = 0
        val maxSteps = Prefs.maxSteps().coerceIn(1, 40)
        while (step < maxSteps && !stopRequested) {
            AgentBus.status("بيفكر… (خطوة ${step + 1} من $maxSteps)")
            val raw = withContext(Dispatchers.IO) { LlmClient.chat(messages, maxTokens = 512) }
            LogStore.add("ai", Mask.redact(raw).replace("\n", " ").take(400))

            val cmd = parse(raw)
            if (cmd == null) {
                messages.add(LlmClient.Msg("assistant", raw.take(400)))
                messages.add(LlmClient.Msg("user", "ردك مش JSON صالح. رجّع JSON واحد بس زي المطلوب."))
                step++
                continue
            }
            if (cmd.say.isNotBlank()) {
                AgentBus.say(cmd.say)
                say(cmd.say)
            }
            if (cmd.done || cmd.action.equals("done", true)) {
                AgentBus.status("خلصت: ${cmd.say.ifBlank { "تمام" }}")
                return
            }

            val result = exec(cmd, a11y)
            LogStore.add("act", "${cmd.action} ${cmd.target} -> $result")
            if (result.startsWith("فشل") || result.startsWith("مرفوض") || result.startsWith("مش لاقي")) {
                say(shortSpeech(result))
            }
            delay(Prefs.stepDelayMs().toLong().coerceIn(200, 5000))

            val snap = a11y.snapshot()
            if (snap?.sensitiveReason != null) {
                sensitiveStop(snap.sensitiveReason)
                return
            }
            messages.add(LlmClient.Msg("assistant", raw.take(400)))
            messages.add(
                LlmClient.Msg(
                    "user",
                    "نتيجة الأمر: $result\n\nالشاشة الحالية (${snap?.packageName ?: "؟"}):\n${snap?.text ?: "مفيش شاشة مقروءة"}\n\nلو لسه فيه خطوة ابعت أمر واحد. لو خلصت رجّع done=true."
                )
            )
            step++
        }
        if (!stopRequested) AgentBus.status("وصلت لآخر خطوة مسموحة — قولّي أكمل.")
    }

    private suspend fun exec(cmd: Cmd, a11y: AgentAccessibilityService): String {
        val target = cmd.target.trim()
        return when (cmd.action.lowercase()) {
            "click" -> {
                val i = target.toIntOrNull() ?: return "target مش رقم: $target"
                if (a11y.click(i)) "تم النقر على [$i]" else "فشل النقر على [$i]"
            }
            "tap" -> {
                val p = nums(target)
                if (p.size < 2) "target غلط" else if (a11y.tap(p[0], p[1])) "تم اللمس" else "فشل اللمس"
            }
            "swipe" -> {
                val p = nums(target)
                if (p.size < 4) "target غلط" else if (a11y.swipe(p[0], p[1], p[2], p[3], 320)) "تم السحب" else "فشل السحب"
            }
            "long_press" -> {
                val p = nums(target)
                if (p.size < 2) "target غلط" else if (a11y.longPress(p[0], p[1])) "تم الضغط المطول" else "فشل"
            }
            "set_text" -> {
                val i = target.toIntOrNull() ?: return "target مش رقم: $target"
                if (looksSecret(cmd.text)) {
                    "مرفوض: النص شكله سر (أرقام طويلة أو كلمة باسورد) ومش هكتبه"
                } else if (a11y.setText(i, cmd.text)) {
                    "تمت الكتابة"
                } else {
                    "فشلت الكتابة"
                }
            }
            "scroll" -> {
                val forward = !target.lowercase().startsWith("up")
                if (a11y.scroll(forward)) "تم التمرير" else "فشل التمرير"
            }
            "back", "home", "recents", "notifications", "quick_settings" -> {
                if (a11y.global(cmd.action.lowercase())) "تم" else "فشل"
            }
            "open_app" -> a11y.openApp(if (target.isNotEmpty()) target else cmd.text)?.let { "اتفتح: $it" }
                ?: "مش لاقي تطبيق اسمه $target"
            "open_url" -> {
                val url = if (cmd.text.isNotBlank()) cmd.text else target
                if (a11y.openUrl(url)) "اتفتح الرابط" else "فشل فتح الرابط"
            }
            "wait" -> {
                val ms = (target.toIntOrNull() ?: 800).coerceIn(100, 8000)
                delay(ms.toLong())
                "استنيت $ms"
            }
            "speak" -> {
                say(cmd.text)
                "اتكلمت"
            }
            else -> "أمر مش معروف: ${cmd.action}"
        }
    }

    private fun parse(raw: String): Cmd? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            val o = JSONObject(raw.substring(start, end + 1))
            val action = o.optString("action", "").trim()
            if (action.isEmpty()) return null
            Cmd(
                action = action,
                target = o.optString("target", ""),
                text = o.optString("text", ""),
                say = o.optString("say", ""),
                done = o.optBoolean("done", false)
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun nums(s: String): List<Int> =
        Regex("-?\\d+").findAll(s).map { it.value.toInt() }.toList()

    private val SECRET_RE = Regex("\\d[\\d\\s-]{11,}\\d")
    private val SECRET_WORDS = Regex("cvv|cvc|password|passcode|باسورد|كلمة المرور", RegexOption.IGNORE_CASE)

    private fun looksSecret(text: String): Boolean {
        if (text.isBlank()) return false
        if (SECRET_WORDS.containsMatchIn(text)) return true
        val digits = text.count { it.isDigit() }
        if (digits >= 12) return true
        return false
    }

    private fun sensitiveStop(reason: String) {
        val msg = "وقفت ورجّعتلك التحكم: الشاشة دي فيها $reason. أنا مش هكتب أسرار."
        AgentBus.status(msg)
        AgentBus.say(msg)
        say(msg)
        LogStore.add("safety", "توقف تلقائي: $reason")
    }

    private fun shortSpeech(result: String): String = when {
        result.startsWith("مرفوض") -> "مش هكتب حاجة سرية"
        result.contains("النقر") -> "مش لاقي الزرار"
        result.contains("الكتابة") -> "مش عارف أكتب هنا"
        result.contains("تطبيق") -> "مش لاقي التطبيق"
        else -> "حصلت مشكلة في الخطوة دي"
    }

    private fun say(text: String) {
        if (text.isBlank()) return
        Speaker.speak(Mask.redact(text))
    }
}
