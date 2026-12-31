package com.seif.voiceagent

import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.switchmaterial.SwitchMaterial

class SettingsActivity : AppCompatActivity() {

    private val providerValues = arrayOf(Prefs.GROQ, Prefs.OPENROUTER, Prefs.GEMINI, Prefs.CUSTOM)
    private val providerLabels = arrayOf(
        "Groq (مجاني — الافتراضي)",
        "OpenRouter (موديل مجاني)",
        "Google Gemini",
        "مخصص (OpenAI-compatible)"
    )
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

    private var initialising = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        spinnerProvider = findViewById(R.id.spinnerProvider)
        spinnerLang = findViewById(R.id.spinnerLang)
        etKey = findViewById(R.id.etKey)
        etModel = findViewById(R.id.etModel)
        etBaseUrl = findViewById(R.id.etBaseUrl)
        etMaxSteps = findViewById(R.id.etMaxSteps)
        etDelay = findViewById(R.id.etDelay)
        switchTts = findViewById(R.id.switchTts)
        tvTest = findViewById(R.id.tvTest)

        spinnerProvider.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, providerLabels)
        spinnerLang.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, langLabels)

        etKey.setText(Prefs.apiKey())
        etModel.setText(Prefs.model())
        etBaseUrl.setText(Prefs.baseUrl())
        etMaxSteps.setText(Prefs.maxSteps().toString())
        etDelay.setText(Prefs.stepDelayMs().toString())
        switchTts.isChecked = Prefs.ttsEnabled()

        val pIdx = providerValues.indexOf(Prefs.provider()).let { if (it < 0) 0 else it }
        spinnerProvider.setSelection(pIdx)
        val lIdx = langValues.indexOf(Prefs.language()).let { if (it < 0) 0 else it }
        spinnerLang.setSelection(lIdx)
        initialising = false

        spinnerProvider.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (initialising) return
                val current = etModel.text.toString().trim()
                val isAnotherDefault = providerValues.any { it != providerValues[position] && Prefs.defaultModelFor(it) == current }
                if (current.isEmpty() || isAnotherDefault) {
                    etModel.setText(Prefs.defaultModelFor(providerValues[position]))
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        findViewById<Button>(R.id.btnSave).setOnClickListener {
            save()
            Toast.makeText(this, "اتحفظ", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnTest).setOnClickListener {
            save()
            testConnection()
        }
    }

    private fun save() {
        Prefs.setProvider(providerValues[spinnerProvider.selectedItemPosition])
        Prefs.setApiKey(etKey.text.toString().trim())
        Prefs.setModel(etModel.text.toString().trim())
        Prefs.setBaseUrl(etBaseUrl.text.toString().trim())
        Prefs.setLanguage(langValues[spinnerLang.selectedItemPosition])
        Prefs.setTts(switchTts.isChecked)
        Prefs.setMaxSteps(etMaxSteps.text.toString().toIntOrNull() ?: 14)
        Prefs.setStepDelay(etDelay.text.toString().toIntOrNull() ?: 1200)
        LogStore.add("settings", "الإعدادات اتحفظت: ${Prefs.provider()} / ${Prefs.model()}")
    }

    private fun testConnection() {
        tvTest.text = "بجرّب الاتصال…"
        Thread {
            val result = try {
                val reply = LlmClient.chat(
                    listOf(
                        LlmClient.Msg("system", "رد بكلمة واحدة بس."),
                        LlmClient.Msg("user", "قول: تمام")
                    ),
                    maxTokens = 20
                )
                "✅ الاتصال شغال. الموديل رد: ${reply.trim().take(80)}"
            } catch (e: Exception) {
                "❌ ${e.message}"
            }
            runOnUiThread { tvTest.text = result }
        }.start()
    }
}
