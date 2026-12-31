package com.seif.voiceagent

import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.switchmaterial.SwitchMaterial

class SettingsActivity : AppCompatActivity() {

    private val langValues = arrayOf("ar-EG", "ar-SA", "en-US")
    private val langLabels = arrayOf("عربي — مصر", "عربي — سعودي", "English (US)")

    private lateinit var spinnerProvider: Spinner
    private lateinit var spinnerLang: Spinner
    private lateinit var etKey: EditText
    private lateinit var etModel: EditText
    private lateinit var etBaseUrl: EditText
    private lateinit var etMaxSteps: EditText
    private lateinit var etDelay: EditText
    private lateinit var switchTts: SwitchMaterial
    private lateinit var tvTest: TextView
    private lateinit var keysContainer: LinearLayout

    private var initialising = true
    private val testResults = HashMap<String, String>()
    private val testing = HashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        KeyStore.init(this)
        KeyStore.migrateIfNeeded()

        spinnerProvider = findViewById(R.id.spinnerProvider)
        spinnerLang = findViewById(R.id.spinnerLang)
        etKey = findViewById(R.id.etKey)
        etModel = findViewById(R.id.etModel)
        etBaseUrl = findViewById(R.id.etBaseUrl)
        etMaxSteps = findViewById(R.id.etMaxSteps)
        etDelay = findViewById(R.id.etDelay)
        switchTts = findViewById(R.id.switchTts)
        tvTest = findViewById(R.id.tvTest)
        keysContainer = findViewById(R.id.keysContainer)

        spinnerProvider.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, KeyStore.PROVIDER_LABELS
        )
        spinnerLang.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, langLabels
        )

        etMaxSteps.setText(Prefs.maxSteps().toString())
        etDelay.setText(Prefs.stepDelayMs().toString())
        switchTts.isChecked = Prefs.ttsEnabled()
        val lIdx = langValues.indexOf(Prefs.language()).let { if (it < 0) 0 else it }
        spinnerLang.setSelection(lIdx)
        initialising = false

        spinnerProvider.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (initialising) return
                etModel.hint = "الموديل — الافتراضي: " + KeyStore.defaultModel(KeyStore.PROVIDERS[position])
                if (KeyStore.PROVIDERS[position] == "cloudflare") {
                    etBaseUrl.hint = "https://api.cloudflare.com/client/v4/accounts/ACCOUNT_ID/ai/v1"
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        findViewById<Button>(R.id.btnAddKey).setOnClickListener {
            val provider = KeyStore.PROVIDERS[spinnerProvider.selectedItemPosition]
            val key = etKey.text.toString().trim()
            if (key.isEmpty()) {
                toast("حط المفتاح الأول")
                return@setOnClickListener
            }
            if (provider == "cloudflare" && etBaseUrl.text.toString().isBlank()) {
                toast("Cloudflare محتاج الرابط فيه ACCOUNT_ID")
                return@setOnClickListener
            }
            KeyStore.add(provider, key, etModel.text.toString(), etBaseUrl.text.toString())
            etKey.setText("")
            etModel.setText("")
            etBaseUrl.setText("")
            rebuildKeys()
            toast("اتضاف")
        }

        findViewById<Button>(R.id.btnSave).setOnClickListener {
            saveGeneral()
            toast("اتحفظ")
        }

        findViewById<Button>(R.id.btnTest).setOnClickListener {
            saveGeneral()
            testAllKeys()
        }

        rebuildKeys()
    }

    private fun saveGeneral() {
        Prefs.setLanguage(langValues[spinnerLang.selectedItemPosition])
        Prefs.setTts(switchTts.isChecked)
        Prefs.setMaxSteps(etMaxSteps.text.toString().toIntOrNull() ?: 14)
        Prefs.setStepDelay(etDelay.text.toString().toIntOrNull() ?: 1200)
        LogStore.add("settings", "الإعدادات العامة اتحفظت")
    }

    private fun rebuildKeys() {
        keysContainer.removeAllViews()
        val keys = KeyStore.all()
        if (keys.isEmpty()) {
            val tv = TextView(this)
            tv.text = "مفيش مفاتيح لسه. ضيف واحد من تحت."
            tv.setTextColor(getColor(R.color.text_dim))
            tv.textSize = 13f
            keysContainer.addView(tv)
            return
        }
        for ((i, k) in keys.withIndex()) {
            val card = LinearLayout(this)
            card.orientation = LinearLayout.VERTICAL
            card.background = getDrawable(R.drawable.bg_card)
            card.setPadding(dp(12), dp(10), dp(12), dp(10))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.bottomMargin = dp(8)
            card.layoutParams = lp

            val title = TextView(this)
            title.text = "${i + 1}. ${k.label()}"
            title.setTextColor(getColor(R.color.text_main))
            title.textSize = 15f
            card.addView(title)

            val sub = TextView(this)
            val used = KeyStore.usedToday(k)
            var subText = "استُخدم النهاردة: $used" + if (k.enabled) "" else " — معطّل"
            if (testing.contains(k.id)) subText += "\nبختبر…"
            testResults[k.id]?.let { subText += "\n$it" }
            sub.text = subText
            sub.setTextColor(getColor(if (k.enabled) R.color.accent else R.color.text_dim))
            sub.textSize = 12f
            card.addView(sub)

            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.setPadding(0, dp(6), 0, 0)

            row.addView(smallButton("اختبر") { testOne(k) })
            row.addView(smallButton("▲") { KeyStore.move(k.id, true); rebuildKeys() })
            row.addView(smallButton("▼") { KeyStore.move(k.id, false); rebuildKeys() })
            row.addView(smallButton(if (k.enabled) "تعطيل" else "تفعيل") {
                KeyStore.setEnabled(k.id, !k.enabled)
                rebuildKeys()
            })
            row.addView(smallButton("حذف") {
                KeyStore.remove(k.id)
                rebuildKeys()
            })
            card.addView(row)
            keysContainer.addView(card)
        }
    }

    private fun smallButton(label: String, onClick: () -> Unit): TextView {
        val tv = TextView(this)
        tv.text = label
        tv.setTextColor(getColor(R.color.text_main))
        tv.textSize = 13f
        tv.background = getDrawable(R.drawable.bg_input)
        tv.setPadding(dp(12), dp(8), dp(12), dp(8))
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.marginEnd = dp(8)
        tv.layoutParams = lp
        tv.setOnClickListener { onClick() }
        return tv
    }

    private fun testOne(k: KeyStore.Key) {
        testing.add(k.id)
        testResults.remove(k.id)
        rebuildKeys()
        Thread {
            val r = LlmClient.testKey(k)
            runOnUiThread {
                testing.remove(k.id)
                testResults[k.id] = if (r.ok) "✅ ${r.message}" else "❌ ${r.message}"
                LogStore.add("keys", "اختبار ${k.label()}: ${r.message}")
                rebuildKeys()
            }
        }.start()
    }

    private fun testAllKeys() {
        val keys = KeyStore.all()
        if (keys.isEmpty()) {
            tvTest.text = "مفيش مفاتيح."
            return
        }
        tvTest.text = "بختبر ${keys.size} مفتاح بالترتيب…"
        Thread {
            val sb = StringBuilder()
            var working: String? = null
            for (k in keys) {
                if (!k.enabled) { sb.append("⏸ ${k.label()}: معطّل\n"); continue }
                val r = LlmClient.testKey(k)
                sb.append(if (r.ok) "✅" else "❌").append(' ').append(k.label()).append(": ").append(r.message).append('\n')
                LogStore.add("keys", "اختبار ${k.label()}: ${r.message}")
                runOnUiThread { testResults[k.id] = (if (r.ok) "✅ " else "❌ ") + r.message; rebuildKeys() }
                if (r.ok && working == null) working = k.label()
            }
            sb.append(if (working != null) "\nالشغال دلوقتي: $working" else "\nمفيش مفتاح شغال")
            runOnUiThread { tvTest.text = sb.toString() }
        }.start()
    }

    private fun testKeys() {
        val keys = KeyStore.enabled()
        if (keys.isEmpty()) {
            tvTest.text = "مفيش مفاتيح شغالة."
            return
        }
        tvTest.text = "بجرّب ${keys.size} مفتاح…"
        Thread {
            val sb = StringBuilder()
            for (k in keys) {
                val one = try {
                    val reply = LlmClient.chat(
                        listOf(
                            LlmClient.Msg("system", "رد بكلمة واحدة بس."),
                            LlmClient.Msg("user", "قول: تمام")
                        ),
                        maxTokens = 20
                    )
                    "✅ ${k.label()}: ${reply.trim().take(40)}"
                } catch (e: Exception) {
                    "❌ ${k.label()}: ${e.message?.take(140)}"
                }
                sb.append(one).append('\n')
                runOnUiThread { tvTest.text = sb.toString() }
            }
        }.start()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
