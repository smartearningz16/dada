package com.my.apk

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
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.res.ResourcesCompat
import kotlin.math.abs

class NewFbOverlayService : Service() {

    companion object {
        const val ACTION_START = "com.my.apk.NEW_FB_OVERLAY_START"
        const val ACTION_STOP = "com.my.apk.NEW_FB_OVERLAY_STOP"
        private const val CHANNEL_ID = "new_fb_overlay_channel"
        private const val NOTIF_ID = 7702
        private const val PREFS_NAME = "new_fb_overlay_prefs"
        private const val KEY_SIZE_PCT = "overlay_size_pct"
        private const val KEY_SHOW_CREATE = "show_create_btn"
        private const val KEY_SHOW_GET_NUM = "show_get_num_btn"
        private const val KEY_CREATE_X = "create_pos_x"
        private const val KEY_CREATE_Y = "create_pos_y"
        private const val KEY_GETNUM_X = "getnum_pos_x"
        private const val KEY_GETNUM_Y = "getnum_pos_y"

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var isCreateBusy: Boolean = false

        @Volatile
        var isGetNumBusy: Boolean = false

        @Volatile
        var isProxyActive: Boolean = false
            private set

        @Volatile
        var lastStatus: String = "Overlay stopped"
            private set

        @Volatile
        var currentSizePercent: Int = 100
            private set

        @Volatile
        var showCreateButton: Boolean = true
            private set

        @Volatile
        var showGetNumButton: Boolean = true
            private set

        @Volatile
        var onTriggerCreate: (((String, Boolean) -> Unit) -> Unit)? = null

        @Volatile
        var onTriggerGetNum: (((String, Boolean) -> Unit) -> Unit)? = null

        @Volatile
        var onUiStateChanged: (() -> Unit)? = null

        @Volatile
        private var activeInstance: NewFbOverlayService? = null

        fun loadSettings(context: Context) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            currentSizePercent = prefs.getInt(KEY_SIZE_PCT, 100).coerceIn(60, 180)
            showCreateButton = prefs.getBoolean(KEY_SHOW_CREATE, true)
            showGetNumButton = prefs.getBoolean(KEY_SHOW_GET_NUM, true)
        }

        fun updateSizeRealtime(context: Context, percent: Int) {
            val clamped = percent.coerceIn(60, 180)
            currentSizePercent = clamped
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_SIZE_PCT, clamped)
                .apply()
            activeInstance?.applySizeAndVisibilityOnMainThread()
        }

        fun setCreateButtonEnabled(context: Context, enabled: Boolean) {
            showCreateButton = enabled
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_SHOW_CREATE, enabled)
                .apply()
            activeInstance?.applySizeAndVisibilityOnMainThread()
            onUiStateChanged?.invoke()
        }

        fun setGetNumButtonEnabled(context: Context, enabled: Boolean) {
            showGetNumButton = enabled
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_SHOW_GET_NUM, enabled)
                .apply()
            activeInstance?.applySizeAndVisibilityOnMainThread()
            onUiStateChanged?.invoke()
        }

        fun updateCreateStatus(status: String, busy: Boolean) {
            isCreateBusy = busy
            lastStatus = status
            activeInstance?.applyStatusOnMainThread(status)
            onUiStateChanged?.invoke()
        }

        fun updateGetNumStatus(status: String, busy: Boolean) {
            isGetNumBusy = busy
            lastStatus = status
            activeInstance?.applyStatusOnMainThread(status)
            onUiStateChanged?.invoke()
        }

        fun updateNotificationStatus(status: String) {
            lastStatus = status
            activeInstance?.applyStatusOnMainThread(status)
            onUiStateChanged?.invoke()
        }

        fun setProxyActive(active: Boolean) {
            isProxyActive = active
            onUiStateChanged?.invoke()
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlayCreateBtn: TextView? = null
    private var createParams: WindowManager.LayoutParams? = null
    private var overlayGetNumBtn: TextView? = null
    private var getNumParams: WindowManager.LayoutParams? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        loadSettings(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        configureAppCheck(this, null)
        AdminControlManager.init(this)
        if (!AdminControlManager.isWorkAllowed(AdminControlManager.WORK_FB_NEW)) {
            Toast.makeText(this, "New Facebook currently OFF by Admin", Toast.LENGTH_SHORT).show()
            stopSelf()
            return START_NOT_STICKY
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Overlay permission required!", Toast.LENGTH_SHORT).show()
            stopSelf()
            return START_NOT_STICKY
        }

        loadSettings(this)
        ensureNotificationChannel()
        val notif = buildNotification("New FB Overlay active • CREATE / GET NUM")
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIF_ID, notif, fgsType)

        if (overlayCreateBtn == null || overlayGetNumBtn == null) {
            createOverlayButtons()
        }
        applySizeAndVisibilityOnMainThread()

        isRunning = true
        lastStatus = "Overlay active • CREATE=${if (showCreateButton) "ON" else "OFF"}, GET NUM=${if (showGetNumButton) "ON" else "OFF"}"
        onUiStateChanged?.invoke()
        return START_STICKY
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun createOverlayButtons() {
        val d = resources.displayMetrics.density
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val scale = currentSizePercent / 100f
        val diameter = (70f * d * scale).toInt().coerceAtLeast((48 * d).toInt())
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)

        if (overlayCreateBtn == null) {
            val savedX = prefs.getInt(KEY_CREATE_X, (20 * d).toInt())
            val savedY = prefs.getInt(KEY_CREATE_Y, (180 * d).toInt())
            val params = WindowManager.LayoutParams(
                diameter,
                diameter,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = savedX
                y = savedY
            }
            createParams = params

            val btn = TextView(this).apply {
                text = "CREATE"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#FFFFFF"))
                setTypeface(sansFont, Typeface.BOLD)
                textSize = (11f * scale).coerceIn(8.5f, 19f)
                setBackgroundResource(R.drawable.bg_overlay_create_btn)
                isSingleLine = true
                contentDescription = "New Facebook Create floating button"
                setPadding((4 * d * scale).toInt(), 0, (4 * d * scale).toInt(), 0)
                visibility = if (showCreateButton) View.VISIBLE else View.GONE
            }
            attachDragAndClick(
                view = btn,
                lpProvider = { createParams },
                keyX = KEY_CREATE_X,
                keyY = KEY_CREATE_Y,
                onTap = { handleCreateTap() }
            )
            UiMotionHelper.allowScreenCaptureForView(btn)
            overlayCreateBtn = btn
            try {
                windowManager?.addView(btn, params)
            } catch (e: Exception) {
                Toast.makeText(this, "Overlay error: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                overlayCreateBtn = null
                stopSelf()
                return
            }
        }

        if (overlayGetNumBtn == null) {
            val savedX = prefs.getInt(KEY_GETNUM_X, (104 * d).toInt())
            val savedY = prefs.getInt(KEY_GETNUM_Y, (180 * d).toInt())
            val params = WindowManager.LayoutParams(
                diameter,
                diameter,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = savedX
                y = savedY
            }
            getNumParams = params

            val btn = TextView(this).apply {
                text = "GET\nNUM"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#FFFFFF"))
                setTypeface(sansFont, Typeface.BOLD)
                textSize = (10.5f * scale).coerceIn(8f, 18f)
                setBackgroundResource(R.drawable.bg_overlay_getnum_btn)
                maxLines = 2
                contentDescription = "New Facebook Get Number floating button"
                setPadding((4 * d * scale).toInt(), 0, (4 * d * scale).toInt(), 0)
                visibility = if (showGetNumButton) View.VISIBLE else View.GONE
            }
            attachDragAndClick(
                view = btn,
                lpProvider = { getNumParams },
                keyX = KEY_GETNUM_X,
                keyY = KEY_GETNUM_Y,
                onTap = { handleGetNumTap() }
            )
            UiMotionHelper.allowScreenCaptureForView(btn)
            overlayGetNumBtn = btn
            try {
                windowManager?.addView(btn, params)
            } catch (e: Exception) {
                Toast.makeText(this, "Overlay error: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                overlayGetNumBtn = null
                stopSelf()
            }
        }
    }

    private fun attachDragAndClick(
        view: TextView,
        lpProvider: () -> WindowManager.LayoutParams?,
        keyX: String,
        keyY: String,
        onTap: () -> Unit
    ) {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false

        view.setOnTouchListener { v, event ->
            val lp = lpProvider() ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = lp.x
                    initialY = lp.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - initialTouchX
                    val dy = event.rawY - initialTouchY
                    if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        val metrics = resources.displayMetrics
                        val maxX = (metrics.widthPixels - lp.width).coerceAtLeast(0)
                        val maxY = (metrics.heightPixels - lp.height).coerceAtLeast(0)
                        lp.x = (initialX + dx.toInt()).coerceIn(0, maxX)
                        lp.y = (initialY + dy.toInt()).coerceIn(0, maxY)
                        try {
                            windowManager?.updateViewLayout(v, lp)
                        } catch (_: Exception) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (isDragging) {
                        prefs.edit()
                            .putInt(keyX, lp.x)
                            .putInt(keyY, lp.y)
                            .apply()
                    } else {
                        v.performClick()
                        onTap()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun handleCreateTap() {
        if (!AdminControlManager.isWorkAllowed(AdminControlManager.WORK_FB_NEW)) {
            Toast.makeText(this, "New Facebook currently OFF by Admin", Toast.LENGTH_SHORT).show()
            stopSelf()
            return
        }
        if (isCreateBusy) {
            Toast.makeText(this, "Creating account... please wait", Toast.LENGTH_SHORT).show()
            return
        }
        val trigger = onTriggerCreate
        if (trigger == null) {
            Toast.makeText(this, "Open NEW FACEBOOK to sync settings first", Toast.LENGTH_SHORT).show()
            startActivity(
                Intent(this, NewFacebookActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            )
            return
        }
        trigger.invoke { status, busy ->
            updateCreateStatus(status, busy)
        }
    }

    private fun handleGetNumTap() {
        if (!AdminControlManager.isWorkAllowed(AdminControlManager.WORK_FB_NEW)) {
            Toast.makeText(this, "New Facebook currently OFF by Admin", Toast.LENGTH_SHORT).show()
            stopSelf()
            return
        }
        if (isGetNumBusy) {
            Toast.makeText(this, "Getting number... please wait", Toast.LENGTH_SHORT).show()
            return
        }
        val trigger = onTriggerGetNum
        if (trigger == null) {
            Toast.makeText(this, "Open NEW FACEBOOK to sync settings first", Toast.LENGTH_SHORT).show()
            startActivity(
                Intent(this, NewFacebookActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            )
            return
        }
        trigger.invoke { status, busy ->
            updateGetNumStatus(status, busy)
        }
    }

    private fun applySizeAndVisibilityOnMainThread() {
        mainHandler.post {
            val d = resources.displayMetrics.density
            val scale = currentSizePercent / 100f
            val diameter = (70f * d * scale).toInt().coerceAtLeast((48 * d).toInt())
            val metrics = resources.displayMetrics

            overlayCreateBtn?.let { btn ->
                createParams?.let { lp ->
                    lp.width = diameter
                    lp.height = diameter
                    btn.textSize = (11f * scale).coerceIn(8.5f, 19f)
                    btn.setPadding((4 * d * scale).toInt(), 0, (4 * d * scale).toInt(), 0)
                    btn.visibility = if (showCreateButton) View.VISIBLE else View.GONE
                    lp.x = lp.x.coerceIn(0, (metrics.widthPixels - lp.width).coerceAtLeast(0))
                    lp.y = lp.y.coerceIn(0, (metrics.heightPixels - lp.height).coerceAtLeast(0))
                    try {
                        windowManager?.updateViewLayout(btn, lp)
                    } catch (_: Exception) {
                    }
                }
            }

            overlayGetNumBtn?.let { btn ->
                getNumParams?.let { lp ->
                    lp.width = diameter
                    lp.height = diameter
                    btn.textSize = (10.5f * scale).coerceIn(8f, 18f)
                    btn.setPadding((4 * d * scale).toInt(), 0, (4 * d * scale).toInt(), 0)
                    btn.visibility = if (showGetNumButton) View.VISIBLE else View.GONE
                    lp.x = lp.x.coerceIn(0, (metrics.widthPixels - lp.width).coerceAtLeast(0))
                    lp.y = lp.y.coerceIn(0, (metrics.heightPixels - lp.height).coerceAtLeast(0))
                    try {
                        windowManager?.updateViewLayout(btn, lp)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun applyStatusOnMainThread(status: String) {
        mainHandler.post {
            overlayCreateBtn?.let { btn ->
                btn.text = if (isCreateBusy) "Wait..." else "CREATE"
                btn.setBackgroundResource(
                    if (isCreateBusy) R.drawable.bg_overlay_create_busy else R.drawable.bg_overlay_create_btn
                )
            }
            overlayGetNumBtn?.let { btn ->
                btn.text = if (isGetNumBusy) "Wait..." else "GET\nNUM"
                btn.setBackgroundResource(
                    if (isGetNumBusy) R.drawable.bg_overlay_create_busy else R.drawable.bg_overlay_getnum_btn
                )
            }
            try {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIF_ID, buildNotification(status))
            } catch (_: Exception) {
            }
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "New Facebook Overlay",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Keeps floating CREATE & GET NUM buttons active"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = Intent(this, NewFacebookActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val openPending = PendingIntent.getActivity(this, 0, openIntent, piFlags)

        val stopIntent = Intent(this, NewFbOverlayService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(this, 1, stopIntent, piFlags)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("NEW FACEBOOK • Overlay")
            .setContentText(contentText)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, "Stop Overlay", stopPending)
            .build()
    }

    override fun onDestroy() {
        activeInstance = null
        isRunning = false
        isCreateBusy = false
        isGetNumBusy = false
        lastStatus = "Overlay stopped"
        overlayCreateBtn?.let { btn ->
            try {
                windowManager?.removeView(btn)
            } catch (_: Exception) {
            }
        }
        overlayGetNumBtn?.let { btn ->
            try {
                windowManager?.removeView(btn)
            } catch (_: Exception) {
            }
        }
        overlayCreateBtn = null
        createParams = null
        overlayGetNumBtn = null
        getNumParams = null
        onUiStateChanged?.invoke()
        super.onDestroy()
    }
}
