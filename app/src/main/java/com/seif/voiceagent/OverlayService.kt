package com.seif.voiceagent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlin.math.abs

class OverlayService : Service() {

    companion object {
        const val ACTION_STOP = "com.seif.voiceagent.STOP_AGENT"
        const val ACTION_EXIT = "com.seif.voiceagent.EXIT"
        private const val CHANNEL_ID = "va_overlay"
        private const val NOTIF_ID = 4211

        @Volatile
        var running = false
            private set

        fun start(ctx: Context) {
            val i = Intent(ctx, OverlayService::class.java)
            ContextCompat.startForegroundService(ctx, i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, OverlayService::class.java))
        }
    }

    private lateinit var wm: WindowManager
    private val main = Handler(Looper.getMainLooper())

    private var container: LinearLayout? = null
    private var bubble: TextView? = null
    private var statusView: TextView? = null
    private var stopBtn: TextView? = null

    private var containerParams: WindowManager.LayoutParams? = null
    private var stopParams: WindowManager.LayoutParams? = null

    private val busListener = object : AgentBus.Listener {
        override fun onStatus(text: String) {
            main.post { setStatus(text) }
        }

        override fun onTranscript(text: String, isFinal: Boolean) {
            main.post { setStatus(if (isFinal) "«$text»" else "… $text") }
        }

        override fun onSay(text: String) {
            main.post { setStatus(text) }
        }

        override fun onFinished() {
            main.post { setBubbleState(false) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForegroundCompat()
        running = true
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (!Settings.canDrawOverlays(this)) {
            LogStore.add("overlay", "إذن الظهور فوق التطبيقات مش ممنوح")
            stopSelf()
            return
        }
        buildOverlay()
        AgentEngine.start(this)
        AgentBus.add(busListener)
        LogStore.add("overlay", "الزر العايم اشتغل")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> AgentEngine.stop("اتوقف من الإشعار")
            ACTION_EXIT -> {
                AgentEngine.stop("اتقفل")
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        AgentBus.remove(busListener)
        running = false
        AgentEngine.release()
        try { container?.let { wm.removeView(it) } } catch (e: Exception) {}
        try { stopBtn?.let { wm.removeView(it) } } catch (e: Exception) {}
        container = null
        stopBtn = null
        LogStore.add("overlay", "الزر العايم اتقفل")
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = PendingIntent.getActivity(
            this, 2, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setSmallIcon(R.drawable.ic_app)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.stop), stopIntent)
            .build()
    }

    private fun startForegroundCompat() {
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun circle(color: Int, sizeDp: Int): GradientDrawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.OVAL
        d.setColor(color)
        d.setStroke(dp(2), Color.parseColor("#66FFFFFF"))
        d.setSize(dp(sizeDp), dp(sizeDp))
        return d
    }

    private fun rounded(color: Int): GradientDrawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.RECTANGLE
        d.cornerRadius = dp(16).toFloat()
        d.setColor(color)
        return d
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

    private fun buildOverlay() {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL

        val b = TextView(this)
        b.text = "🎤"
        b.textSize = 24f
        b.gravity = Gravity.CENTER
        b.background = circle(Color.parseColor("#2E63C7"), 60)
        b.width = dp(60)
        b.height = dp(60)
        b.elevation = dp(6).toFloat()
        row.addView(b)

        val s = TextView(this)
        s.text = "بيسمع…"
        s.textSize = 12f
        s.setTextColor(Color.WHITE)
        s.background = rounded(Color.parseColor("#CC101828"))
        s.setPadding(dp(10), dp(6), dp(10), dp(6))
        s.maxWidth = dp(220)
        s.maxLines = 3
        val lpS = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lpS.marginStart = dp(8)
        row.addView(s, lpS)

        val cp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        cp.gravity = Gravity.TOP or Gravity.START
        cp.x = dp(8)
        cp.y = dp(220)
        containerParams = cp
        wm.addView(row, cp)

        val st = TextView(this)
        st.text = "■"
        st.textSize = 20f
        st.setTextColor(Color.WHITE)
        st.gravity = Gravity.CENTER
        st.background = circle(Color.parseColor("#D32F2F"), 48)
        st.width = dp(48)
        st.height = dp(48)
        val sp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        sp.gravity = Gravity.BOTTOM or Gravity.END
        sp.x = dp(16)
        sp.y = dp(160)
        stopParams = sp
        wm.addView(st, sp)

        container = row
        bubble = b
        statusView = s
        stopBtn = st

        st.setOnClickListener {
            AgentEngine.stop("اتوقف بالزر")
            setStatus("متوقف — دوس على المايك تاني")
            setBubbleState(false)
        }

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false

        b.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX
                    downY = ev.rawY
                    startX = cp.x
                    startY = cp.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - downX).toInt()
                    val dy = (ev.rawY - downY).toInt()
                    if (abs(dx) > dp(8) || abs(dy) > dp(8)) moved = true
                    cp.x = startX + dx
                    cp.y = startY + dy
                    try { wm.updateViewLayout(row, cp) } catch (e: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) toggleListening()
                    true
                }
                else -> false
            }
        }

        b.setOnLongClickListener {
            AgentEngine.stop("اتقفل")
            stopSelf()
            true
        }

        setBubbleState(AgentEngine.listening)
    }

    private fun toggleListening() {
        if (AgentEngine.listening) {
            AgentEngine.stop("وقفت الاستماع")
            setStatus("متوقف — دوس على المايك")
            setBubbleState(false)
        } else {
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                setStatus("إذن المايك مش ممنوح")
                return
            }
            AgentEngine.start(this)
            setBubbleState(true)
        }
    }

    private fun setBubbleState(listening: Boolean) {
        main.post {
            bubble?.background = circle(
                Color.parseColor(if (listening) "#1FA97A" else "#2E63C7"), 60
            )
        }
    }

    private fun setStatus(text: String) {
        main.post {
            statusView?.text = text
            statusView?.visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        }
    }
}
