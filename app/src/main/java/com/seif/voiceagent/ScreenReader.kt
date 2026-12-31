package com.seif.voiceagent

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/**
 * بيحوّل شجرة الـ accessibility node لنص مضغوط، كل عنصر ليه رقم (index)
 * عشان الوكيل يقدر ينقر عليه أو يكتب فيه.
 */
object ScreenReader {

    class Item(val index: Int, val node: AccessibilityNodeInfo)

    data class Snapshot(
        val packageName: String,
        val text: String,
        val items: List<Item>,
        val sensitiveReason: String?
    )

    private val SENSITIVE = listOf(
        Pair(Regex("كلمة المرور|كلمة السر|باسورد|رمز الدخول|الرقم السري|رمز PIN", RegexOption.IGNORE_CASE), "باسورد"),
        Pair(Regex("password|passcode|passwd", RegexOption.IGNORE_CASE), "باسورد"),
        Pair(Regex("رمز التحقق|كود التحقق|رمز التأكيد|رمز التفعيل|كود التفعيل", RegexOption.IGNORE_CASE), "كود تحقق"),
        Pair(Regex("verification code|one[- ]time|otp|2fa|two[- ]factor|authenticator", RegexOption.IGNORE_CASE), "كود تحقق"),
        Pair(Regex("رقم البطاقة|بطاقة الائتمان|بطاقة الدفع|cvv|cvc|card number", RegexOption.IGNORE_CASE), "بيانات بطاقة"),
        Pair(Regex("إتمام الشراء|اتمام الشراء|ادفع الآن|ادفع الان|الدفع|payment|checkout|pay now|apple pay|google pay", RegexOption.IGNORE_CASE), "شاشة دفع"),
        Pair(Regex("iban|رقم الحساب البنكي|تحويل بنكي", RegexOption.IGNORE_CASE), "بيانات بنكية"),
        Pair(Regex("تأكيد الهوية|التحقق من الهوية|identity verification|verify your identity", RegexOption.IGNORE_CASE), "تحقق هوية")
    )

    fun build(root: AccessibilityNodeInfo?, pkg: String): Snapshot? {
        if (root == null) return null
        val items = ArrayList<Item>()
        val sb = StringBuilder()
        val sensitiveHits = ArrayList<String>()
        var visited = 0

        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 40 || visited > 400) return
            visited++
            val index = items.size
            items.add(Item(index, node))
            val line = describe(node, index)
            if (line != null) {
                if (sb.length < 9000) sb.append(line).append('\n')
                val label = node.text?.toString() ?: node.contentDescription?.toString() ?: ""
                if (label.isNotEmpty()) {
                    for ((re, why) in SENSITIVE) {
                        if (re.containsMatchIn(label) && !sensitiveHits.contains(why)) sensitiveHits.add(why)
                    }
                }
            }
            if (node.isPassword) {
                if (!sensitiveHits.contains("خانة باسورد")) sensitiveHits.add("خانة باسورد")
            }
            val n = node.childCount
            for (i in 0 until n) {
                val child = try { node.getChild(i) } catch (e: Exception) { null }
                walk(child, depth + 1)
            }
        }

        walk(root, 0)

        val ownApp = pkg.startsWith("com.seif.voiceagent")
        val reason = when {
            ownApp -> null
            sensitiveHits.isEmpty() -> null
            else -> sensitiveHits.joinToString(" + ")
        }

        return Snapshot(
            packageName = pkg.ifEmpty { root.packageName?.toString() ?: "" },
            text = sb.toString().trim(),
            items = items,
            sensitiveReason = reason
        )
    }

    private fun describe(node: AccessibilityNodeInfo, index: Int): String? {
        val label = (node.text?.toString() ?: node.contentDescription?.toString() ?: "").trim()
        val hint = node.hintText?.toString()?.trim() ?: ""
        val id = node.viewIdResourceName?.substringAfterLast('/') ?: ""
        val cls = node.className?.toString()?.substringAfterLast('.') ?: ""
        val clickable = node.isClickable
        val editable = node.isEditable
        val scrollable = node.isScrollable
        val checkable = node.isCheckable

        if (label.isEmpty() && hint.isEmpty() && !clickable && !editable && !scrollable && !checkable) return null

        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.width() <= 0 || rect.height() <= 0) return null

        val flags = StringBuilder()
        if (clickable) flags.append(" click")
        if (editable) flags.append(" edit")
        if (scrollable) flags.append(" scroll")
        if (checkable) flags.append(if (node.isChecked) " checked" else " check")
        if (node.isFocused) flags.append(" focus")
        if (node.isPassword) flags.append(" pwd")

        val b = StringBuilder()
        b.append('[').append(index).append("] ").append(cls)
        if (label.isNotEmpty()) b.append(" \"").append(label.replace('\n', ' ').take(120)).append('"')
        if (hint.isNotEmpty()) b.append(" hint=\"").append(hint.replace('\n', ' ').take(60)).append('"')
        if (id.isNotEmpty()) b.append(" id=").append(id)
        b.append(flags)
        b.append(" @").append(rect.centerX()).append(',').append(rect.centerY())
        return b.toString()
    }
}
