package com.seif.voiceagent

import android.os.Bundle
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class LogsActivity : AppCompatActivity() {

    private lateinit var logText: TextView
    private lateinit var logScroll: ScrollView

    private val listener: (String) -> Unit = { line ->
        runOnUiThread {
            logText.append(line + "\n")
            logScroll.post { logScroll.fullScroll(ScrollView.FOCUS_DOWN) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_logs)
        logText = findViewById(R.id.logText)
        logScroll = findViewById(R.id.logScroll)
        logText.text = LogStore.snapshot().joinToString("\n")
        logScroll.post { logScroll.fullScroll(ScrollView.FOCUS_DOWN) }
        LogStore.addListener(listener)
        findViewById<Button>(R.id.btnClear).setOnClickListener {
            LogStore.clear()
            logText.text = ""
        }
    }

    override fun onDestroy() {
        LogStore.removeListener(listener)
        super.onDestroy()
    }
}
