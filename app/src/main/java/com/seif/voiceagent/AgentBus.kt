package com.seif.voiceagent

import java.util.concurrent.CopyOnWriteArrayList

object AgentBus {

    interface Listener {
        fun onStatus(text: String) {}
        fun onTranscript(text: String, isFinal: Boolean) {}
        fun onSay(text: String) {}
        fun onA11yChanged() {}
        fun onFinished() {}
    }

    private val listeners = CopyOnWriteArrayList<Listener>()

    fun add(l: Listener) { if (!listeners.contains(l)) listeners.add(l) }
    fun remove(l: Listener) { listeners.remove(l) }

    fun status(text: String) {
        val safe = Mask.redact(text)
        for (l in listeners) { try { l.onStatus(safe) } catch (e: Exception) {} }
    }

    fun transcript(text: String, isFinal: Boolean) {
        val safe = Mask.redact(text)
        for (l in listeners) { try { l.onTranscript(safe, isFinal) } catch (e: Exception) {} }
    }

    fun say(text: String) {
        val safe = Mask.redact(text)
        for (l in listeners) { try { l.onSay(safe) } catch (e: Exception) {} }
    }
    fun a11yChanged() { for (l in listeners) { try { l.onA11yChanged() } catch (e: Exception) {} } }
    fun finished() { for (l in listeners) { try { l.onFinished() } catch (e: Exception) {} } }
}
