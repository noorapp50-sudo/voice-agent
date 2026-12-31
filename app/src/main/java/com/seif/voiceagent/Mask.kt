package com.seif.voiceagent

/**
 * إخفاء أي حاجة شكلها مفتاح أو توكن قبل أي طباعة أو لوج.
 * التطبيق بيظهر في سكرين شوتس، فمفيش سر بيطلع في نص.
 */
object Mask {

    private val PATTERNS = listOf(
        Regex("sk-[A-Za-z0-9_\\-]{10,}"),
        Regex("gsk_[A-Za-z0-9_\\-]{10,}"),
        Regex("sk-or-v1-[A-Za-z0-9_\\-]{10,}"),
        Regex("AIza[A-Za-z0-9_\\-]{20,}"),
        Regex("gh[pousr]_[A-Za-z0-9]{20,}"),
        Regex("[A-Za-z0-9_\\-]{40,}")
    )

    fun redact(text: String): String {
        var out = text
        for (p in PATTERNS) {
            out = p.replace(out, "***")
        }
        return out
    }

    fun redactAll(texts: List<String>): String = redact(texts.joinToString("\n"))
}
