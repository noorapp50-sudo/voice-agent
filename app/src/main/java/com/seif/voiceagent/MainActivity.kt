package com.seif.voiceagent

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        KeyStore.init(this)
        statusText = findViewById(R.id.statusText)

        findViewById<Button>(R.id.btnA11y).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (e: Exception) {
                toast("مش قادر أفتح إعدادات الوصولية")
            }
        }

        findViewById<Button>(R.id.btnOverlay).setOnClickListener {
            if (Settings.canDrawOverlays(this)) {
                toast("الإذن ممنوح بالفعل")
                return@setOnClickListener
            }
            try {
                val i = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(i)
            } catch (e: Exception) {
                toast("افتح الإعدادات واسمح بالظهور فوق التطبيقات")
            }
        }

        findViewById<Button>(R.id.btnMic).setOnClickListener { askMic() }

        findViewById<Button>(R.id.btnBattery).setOnClickListener {
            try {
                val i = Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
                startActivity(i)
            } catch (e: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                } catch (e2: Exception) {
                    toast("مش قادر أفتح إعدادات البطارية")
                }
            }
        }

        findViewById<Button>(R.id.btnKey).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        findViewById<Button>(R.id.btnLogs).setOnClickListener {
            startActivity(Intent(this, LogsActivity::class.java))
        }

        findViewById<Button>(R.id.btnStart).setOnClickListener { startAgent() }

        findViewById<Button>(R.id.btnRun).setOnClickListener {
            val et = findViewById<android.widget.EditText>(R.id.etCommand)
            val text = et.text.toString().trim()
            if (text.isEmpty()) {
                toast("اكتب الأمر الأول")
                return@setOnClickListener
            }
            if (!isA11yEnabled()) {
                toast("فعّل خدمة الوصول الأول")
                return@setOnClickListener
            }
            if (KeyStore.enabled().isEmpty()) {
                toast("ضيف مفتاح API من الإعدادات الأول")
                return@setOnClickListener
            }
            OverlayService.start(this)
            AgentEngine.submitCommand(this, text)
            toast("بنفّذ: $text")
        }

        findViewById<Button>(R.id.btnStop).setOnClickListener {
            AgentEngine.stop("اتوقف")
            OverlayService.stop(this)
            toast("اتوقف")
            refresh()
        }

        askMic()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun askMic() {
        val needed = ArrayList<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) needed.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) needed.add(Manifest.permission.POST_NOTIFICATIONS)
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), 100)
        }
    }

    private fun startAgent() {
        if (!isA11yEnabled()) {
            toast("فعّل خدمة الوصول الأول")
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            toast("اسمح بالظهور فوق التطبيقات")
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            askMic()
            return
        }
        if (KeyStore.enabled().isEmpty()) {
            toast("ضيف مفتاح API من الإعدادات الأول")
            startActivity(Intent(this, SettingsActivity::class.java))
            return
        }
        OverlayService.start(this)
        toast("شغال — اضغط المايك العايم واتكلم")
        refresh()
    }

    private fun refresh() {
        val a11y = if (isA11yEnabled()) "✅" else "❌"
        val overlay = if (Settings.canDrawOverlays(this)) "✅" else "❌"
        val mic = if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) "✅" else "❌"
        val key = if (KeyStore.enabled().isNotEmpty()) "✅" else "❌"
        val running = if (OverlayService.running) "شغال" else "متوقف"
        val keys = KeyStore.enabled()
        val first = keys.firstOrNull()
        val keysLine = if (first == null) "مفيش مفاتيح" else "${keys.size} مفتاح — الأول: ${first.label()}"
        statusText.text =
            "الحالة: $running\n" +
                "خدمة الوصول: $a11y    فوق التطبيقات: $overlay\n" +
                "المايك: $mic    المفاتيح: $key\n" +
                keysLine
    }

    private fun isA11yEnabled(): Boolean {
        if (AgentAccessibilityService.isRunning()) return true
        val expected = ComponentName(this, AgentAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any {
            it.equals(expected.flattenToString(), true) ||
                it.equals(expected.flattenToShortString(), true)
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
