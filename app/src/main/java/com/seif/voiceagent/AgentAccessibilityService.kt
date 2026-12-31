package com.seif.voiceagent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AgentAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AgentAccessibilityService? = null
            private set
        fun isRunning(): Boolean = instance != null
    }

    var currentPackage: String = ""
        private set

    @Volatile
    private var last: ScreenReader.Snapshot? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        LogStore.add("a11y", "خدمة الوصول اتوصلت")
        AgentBus.a11yChanged()
    }

    override fun onDestroy() {
        instance = null
        LogStore.add("a11y", "خدمة الوصول اتقفلت")
        AgentBus.a11yChanged()
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString() ?: ""
            if (pkg.isNotEmpty() && pkg != currentPackage) {
                currentPackage = pkg
                LogStore.add("a11y", "شاشة: $pkg")
            }
        }
    }

    fun snapshot(): ScreenReader.Snapshot? {
        val root = try { rootInActiveWindow } catch (e: Exception) { null }
        if (root == null) return null
        val pkg = currentPackage.ifEmpty { root.packageName?.toString() ?: "" }
        val snap = ScreenReader.build(root, pkg)
        last = snap
        return snap
    }

    fun click(index: Int): Boolean {
        val item = last?.items?.getOrNull(index) ?: return false
        var node: AccessibilityNodeInfo? = item.node
        var depth = 0
        while (node != null && !node.isClickable && depth < 6) {
            node = try { node.parent } catch (e: Exception) { null }
            depth++
        }
        val target = node ?: item.node
        return try {
            if (!target.isVisibleToUser) false
            else target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } catch (e: Exception) {
            false
        }
    }

    fun setText(index: Int, text: String): Boolean {
        val item = last?.items?.getOrNull(index) ?: return false
        var node: AccessibilityNodeInfo? = item.node
        var depth = 0
        while (node != null && !node.isEditable && depth < 5) {
            node = try { node.parent } catch (e: Exception) { null }
            depth++
        }
        val target = node ?: item.node
        return try {
            val args = Bundle()
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            var ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            if (!ok) {
                target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("text", text))
                ok = target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            }
            ok
        } catch (e: Exception) {
            false
        }
    }

    fun tap(x: Int, y: Int): Boolean {
        val path = Path()
        path.moveTo(x.toFloat(), y.toFloat())
        val stroke = GestureDescription.StrokeDescription(path, 0, 70)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, ms: Int): Boolean {
        val path = Path()
        path.moveTo(x1.toFloat(), y1.toFloat())
        path.lineTo(x2.toFloat(), y2.toFloat())
        val stroke = GestureDescription.StrokeDescription(path, 0, ms.toLong().coerceIn(100, 3000))
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun longPress(x: Int, y: Int): Boolean {
        val path = Path()
        path.moveTo(x.toFloat(), y.toFloat())
        val stroke = GestureDescription.StrokeDescription(path, 0, 700)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun scroll(forward: Boolean): Boolean {
        val root = try { rootInActiveWindow } catch (e: Exception) { null }
        val node = if (root != null) findScrollable(root, 0) else null
        if (node != null) {
            val ok = node.performAction(
                if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            )
            if (ok) return true
        }
        val metrics = resources.displayMetrics
        val cx = metrics.widthPixels / 2
        return if (forward) swipe(cx, metrics.heightPixels * 3 / 4, cx, metrics.heightPixels / 4, 300)
        else swipe(cx, metrics.heightPixels / 4, cx, metrics.heightPixels * 3 / 4, 300)
    }

    private fun findScrollable(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        if (depth > 25) return null
        if (node.isScrollable && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) {
            val child = try { node.getChild(i) } catch (e: Exception) { null } ?: continue
            val found = findScrollable(child, depth + 1)
            if (found != null) return found
        }
        return null
    }

    fun global(name: String): Boolean {
        val action = when (name) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings" -> GLOBAL_ACTION_QUICK_SETTINGS
            "lock" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) GLOBAL_ACTION_LOCK_SCREEN else GLOBAL_ACTION_HOME
            else -> return false
        }
        return performGlobalAction(action)
    }

    fun openApp(query: String): String? {
        val q = query.trim()
        if (q.isEmpty()) return null
        val pm = packageManager
        val direct = pm.getLaunchIntentForPackage(q)
        if (direct != null) {
            direct.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return try { startActivity(direct); q } catch (e: Exception) { null }
        }
        val lower = q.lowercase()
        val apps = try { pm.getInstalledApplications(PackageManager.GET_META_DATA) } catch (e: Exception) { emptyList() }
        var best: android.content.pm.ApplicationInfo? = null
        for (app in apps) {
            val label = try { pm.getApplicationLabel(app).toString() } catch (e: Exception) { app.packageName }
            val l = label.lowercase()
            if (l == lower || app.packageName.lowercase() == lower) { best = app; break }
            if (best == null && (l.contains(lower) || app.packageName.lowercase().contains(lower))) best = app
        }
        val chosen = best ?: return null
        val intent = pm.getLaunchIntentForPackage(chosen.packageName) ?: return null
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            startActivity(intent)
            try { pm.getApplicationLabel(chosen).toString() } catch (e: Exception) { chosen.packageName }
        } catch (e: Exception) {
            null
        }
    }

    fun openUrl(url: String): Boolean {
        var u = url.trim()
        if (u.isEmpty()) return false
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
        return try {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(u))
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
            true
        } catch (e: Exception) {
            false
        }
    }
}
