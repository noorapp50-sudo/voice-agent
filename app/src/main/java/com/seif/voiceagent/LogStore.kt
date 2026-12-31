package com.seif.voiceagent

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

object LogStore {

    private val lines = ArrayList<String>()
    private val listeners = CopyOnWriteArrayList<(String) -> Unit>()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Synchronized
    fun add(tag: String, msg: String) {
        val line = "${fmt.format(Date())} [$tag] ${Mask.redact(msg)}"
        try { android.util.Log.d("VoiceAgent", line) } catch (e: Exception) {}
        lines.add(line)
        while (lines.size > 800) lines.removeAt(0)
        for (l in listeners) {
            try { l(line) } catch (e: Exception) { }
        }
    }

    @Synchronized
    fun snapshot(): List<String> = ArrayList(lines)

    @Synchronized
    fun clear() { lines.clear() }

    fun addListener(l: (String) -> Unit) { listeners.add(l) }
    fun removeListener(l: (String) -> Unit) { listeners.remove(l) }
}
