package com.my.apk

import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale

class NewFacebookActivity : AppCompatActivity() {

    private var adminGuard: AdminControlManager.GuardHandle? = null

    private lateinit var layoutSetup: View
    private lateinit var layoutConsole: View
    private lateinit var layoutNumOtp: View
    private lateinit var layoutOverlay: View

    private lateinit var btnNavSetup: Button
    private lateinit var btnNavConsole: Button
    private lateinit var btnNavNumOtp: Button
    private lateinit var btnNavOverlay: Button

    // Setup views
    private lateinit var tvSetupRangeStatus: TextView
    private lateinit var tvSetupPasswordStatus: TextView
    private lateinit var tvSetupProxyStatus: TextView
    private lateinit var etPassword: EditText
    private lateinit var btnTogglePass: Button
    private lateinit var btnSavePassword: Button
    private lateinit var btnProxySetup: Button
    private lateinit var tvLogs: TextView
    private lateinit var scrollLogs: ScrollView

    // Console views
    private lateinit var etManualRange: EditText
    private lateinit var btnManualUse: Button
    private lateinit var tvLiveRangeStats: TextView
    private lateinit var listLiveFacebookRanges: LinearLayout
    private lateinit var tvConsoleStats: TextView
    private lateinit var listConsoleHits: LinearLayout
    private lateinit var tvConsoleFooter: TextView
    private lateinit var btnConsoleClear: Button

    // Num&OTP views
    private lateinit var tvNumOtpCount: TextView
    private lateinit var btnDeleteAll: Button
    private lateinit var listNumOtp: LinearLayout

    // Overlay views
    private lateinit var layoutOverlayPermLock: View
    private lateinit var scrollOverlayContent: View
    private lateinit var tvPermOverlayStatus: TextView
    private lateinit var tvPermNotifStatus: TextView
    private lateinit var btnGrantPermissions: Button
    private lateinit var tvOverlayBadge: TextView
    private lateinit var tvOverlayStatus: TextView
    private lateinit var tvOverlayConfigSummary: TextView
    private lateinit var switchShowCreate: Switch
    private lateinit var switchShowGetNum: Switch
    private lateinit var tvSizeValue: TextView
    private lateinit var seekOverlaySize: SeekBar
    private lateinit var btnSizeSmall: Button
    private lateinit var btnSizeNormal: Button
    private lateinit var btnSizeLarge: Button
    private lateinit var btnSizeXl: Button
    private lateinit var btnStartOverlay: Button
    private lateinit var btnStopOverlay: Button

    private var currentTab = "setup"
    private var isPasswordVisible = false
    private var savedPassword = DEFAULT_PASSWORD
    private var selectedRange = ""
    private var proxyConfig = NewFacebookEngine.ProxyConfig()

    private val panelUsed = Collections.synchronizedSet(mutableSetOf<String>())
    private val savedAccounts = Collections.synchronizedList(mutableListOf<NewFbAccount>())
    private val consoleSeenIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val consoleHits = Collections.synchronizedList(mutableListOf<ConsoleHit>())
    private val liveFacebookRanges = Collections.synchronizedList(mutableListOf<String>())
    private val instagramOnlyRanges = Collections.synchronizedSet(mutableSetOf<String>())
    private val confirmedFacebookRanges = Collections.synchronizedSet(mutableSetOf<String>())
    private var consoleTotalSeen = 0
    private var consoleLastUpdate = "-"

    @Volatile
    private var isConsolePolling = false
    private var consolePollThread: Thread? = null

    private val uiHandler = Handler(Looper.getMainLooper())
    private val countdownTicker = object : Runnable {
        override fun run() {
            if (currentTab == "numotp" && !isFinishing && !isDestroyed) {
                val hasActiveCountdown = synchronized(savedAccounts) {
                    savedAccounts.any { it.otpExpireTime > System.currentTimeMillis() }
                }
                if (hasActiveCountdown) {
                    renderNumOtpList()
                }
                uiHandler.postDelayed(this, 1000L)
            }
        }
    }

    data class ConsoleHit(
        val sid: String,
        val range: String,
        val time: Long,
        val message: String,
        val code: String
    )

    data class NewFbAccount(
        val name: String,
        val number: String,
        val uid: String,
        val password: String,
        val cookie: String,
        val isGetNumOnly: Boolean = false,
        var otpStatus: String = "None",
        var otpExpireTime: Long = 0L
    )

    companion object {
        private const val PREFS_NEW_FB = "new_fb_prefs"
        private const val PREFS_PROXY = "new_fb_proxy_prefs"
        private const val KEY_PASSWORD = "saved_password"
        private const val KEY_SELECTED_RANGE = "selected_range"
        private const val KEY_SAVED_ACCOUNTS = "saved_accounts"
        private const val DEFAULT_PASSWORD = "arafat@@##"

        private const val POLL_INTERVAL_MS = 5000L
        private const val MAX_NUM_ATTEMPTS = 30
        private const val OTP_WATCH_MS = 20 * 60 * 1000L
        private const val REQ_POST_NOTIF = 5192
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        AdminControlManager.init(this)

        if (BuildConfig.APP_EDITION != "FB" && Firebase.auth.currentUser == null) {
            startActivity(
                Intent(this, WorkSelectorActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
            finish()
            return
        }

        loadSettings()
        loadSavedAccounts()
        NewFbOverlayService.loadSettings(this)

        buildUi()
        wireOverlayCallbacks()
        refreshSetupUi()
        refreshOverlayUi()
        showPage("setup")

        adminGuard = AdminControlManager.attachActivityGuard(
            activity = this,
            workKey = AdminControlManager.WORK_FB_NEW,
            allowSwitchWork = true
        )
    }

    override fun onResume() {
        super.onResume()
        AdminControlManager.refreshNow()
        wireOverlayCallbacks()
        refreshSetupUi()
        refreshOverlayUi()
        if (currentTab == "numotp") {
            renderNumOtpList()
            startCountdownTicker()
        } else if (currentTab == "console") {
            startConsolePolling()
        }
    }

    override fun onPause() {
        stopCountdownTicker()
        stopConsolePolling()
        super.onPause()
    }

    override fun onDestroy() {
        stopCountdownTicker()
        stopConsolePolling()
        NewFbOverlayService.onUiStateChanged = null
        if (isFinishing) {
            NewFbOverlayService.onTriggerCreate = null
            NewFbOverlayService.onTriggerGetNum = null
        }
        adminGuard?.detach()
        adminGuard = null
        super.onDestroy()
    }

    private fun wireOverlayCallbacks() {
        NewFbOverlayService.onTriggerCreate = { onStatus ->
            triggerCreateFromOverlay(onStatus)
        }
        NewFbOverlayService.onTriggerGetNum = { onStatus ->
            triggerGetNumFromOverlay(onStatus)
        }
        NewFbOverlayService.onUiStateChanged = {
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    refreshOverlayUi()
                }
            }
        }
    }

    private fun buildUi() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0D0E"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Top Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0E1315"))
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (62 * d).toInt()
            )
        }

        val btnBackHeader = Button(this).apply {
            text = "←"
            contentDescription = "Back to Facebook hub"
            textSize = 16f
            setTextColor(Color.parseColor("#6EE7B7"))
            setBackgroundResource(R.drawable.bg_btn_emerald_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            layoutParams = LinearLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt()).apply {
                marginEnd = (10 * d).toInt()
            }
            setOnClickListener { finish() }
        }
        topBar.addView(btnBackHeader)

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = "NEW FACEBOOK"
            textSize = 16f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        titleCol.addView(TextView(this).apply {
            text = "Free FB Suite • No Approval"
            textSize = 11f
            setTextColor(Color.parseColor("#34D399"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        topBar.addView(titleCol)

        val btnSwitchWork = Button(this).apply {
            text = "⇄ Work"
            contentDescription = "Switch workspace"
            textSize = 11f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (48 * d).toInt()
            )
            setOnClickListener {
                startActivity(
                    Intent(this@NewFacebookActivity, WorkSelectorActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                )
            }
        }
        topBar.addView(btnSwitchWork)
        root.addView(topBar)

        // Accent strip
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (3 * d).toInt()
            )
        }
        listOf("#10B981", "#06B6D4", "#8B5CF6", "#F59E0B").forEach { hex ->
            strip.addView(View(this).apply {
                setBackgroundColor(Color.parseColor(hex))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
        }
        root.addView(strip)

        // Content Frame
        val contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        layoutSetup = buildSetupTab(d, sansFont, monoFont)
        layoutConsole = buildConsoleTab(d, sansFont, monoFont)
        layoutNumOtp = buildNumOtpTab(d, sansFont, monoFont)
        layoutOverlay = buildOverlayTab(d, sansFont, monoFont)

        contentFrame.addView(layoutSetup)
        contentFrame.addView(layoutConsole)
        contentFrame.addView(layoutNumOtp)
        contentFrame.addView(layoutOverlay)
        root.addView(contentFrame)

        // Bottom 4-Tab Nav
        val navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#0E1315"))
            setPadding((6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (60 * d).toInt()
            )
        }

        fun makeNavBtn(label: String, desc: String, onClick: () -> Unit): Button {
            return Button(this).apply {
                text = label
                contentDescription = desc
                textSize = 11f
                setTypeface(sansFont, Typeface.BOLD)
                stateListAnimator = null
                elevation = 0f
                isAllCaps = false
                setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins((3 * d).toInt(), 0, (3 * d).toInt(), 0)
                }
                setOnClickListener { onClick() }
            }
        }

        btnNavSetup = makeNavBtn("⚙️ Setup", "Open Setup tab") { showPage("setup") }
        btnNavConsole = makeNavBtn("📡 Console", "Open Console tab") { showPage("console") }
        btnNavNumOtp = makeNavBtn("📱 Num&OTP", "Open Num and OTP tab") { showPage("numotp") }
        btnNavOverlay = makeNavBtn("🪟 Overlay", "Open Overlay Create tab") { showPage("overlay") }

        navBar.addView(btnNavSetup)
        navBar.addView(btnNavConsole)
        navBar.addView(btnNavNumOtp)
        navBar.addView(btnNavOverlay)
        root.addView(navBar)

        setContentView(root)
    }

    private fun buildSetupTab(d: Float, sansFont: Typeface?, monoFont: Typeface?): View {
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (20 * d).toInt())
        }

        // Status Summary Card
        val summaryCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_summary)
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * d).toInt() }
        }
        summaryCard.addView(TextView(this).apply {
            text = "ACTIVE CONFIGURATION"
            textSize = 10f
            letterSpacing = 0.06f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(monoFont, Typeface.BOLD)
            setPadding(0, 0, 0, (6 * d).toInt())
        })
        tvSetupRangeStatus = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#F1F5F9"))
            typeface = monoFont
            setPadding(0, (2 * d).toInt(), 0, (2 * d).toInt())
            setOnClickListener { showPage("console") }
        }
        tvSetupPasswordStatus = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = monoFont
            setPadding(0, (2 * d).toInt(), 0, (2 * d).toInt())
        }
        tvSetupProxyStatus = TextView(this).apply {
            textSize = 12f
            typeface = monoFont
            setPadding(0, (2 * d).toInt(), 0, (2 * d).toInt())
        }
        summaryCard.addView(tvSetupRangeStatus)
        summaryCard.addView(tvSetupPasswordStatus)
        summaryCard.addView(tvSetupProxyStatus)
        body.addView(summaryCard)

        // Password Card
        val passCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_blue)
            setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * d).toInt() }
        }
        passCard.addView(TextView(this).apply {
            text = "PASSWORD SETUP"
            textSize = 13f
            setTextColor(Color.parseColor("#67E8F9"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (8 * d).toInt())
        })

        val passInputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        etPassword = EditText(this).apply {
            hint = "Enter account password"
            setText(savedPassword)
            setTextColor(Color.parseColor("#FFFFFF"))
            setHintTextColor(Color.parseColor("#64748B"))
            textSize = 13f
            typeface = monoFont
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            transformationMethod = UiMotionHelper.DotMaskTransformationMethod
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            }
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f).apply {
                marginEnd = (8 * d).toInt()
            }
        }
        btnTogglePass = Button(this).apply {
            text = "SHOW"
            contentDescription = "Toggle password visibility"
            textSize = 11f
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
            setTypeface(monoFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams((68 * d).toInt(), (48 * d).toInt())
            setOnClickListener { togglePasswordVisibility() }
        }
        passInputRow.addView(etPassword)
        passInputRow.addView(btnTogglePass)
        passCard.addView(passInputRow)

        btnSavePassword = Button(this).apply {
            text = "💾 SAVE PASSWORD"
            contentDescription = "Save password"
            textSize = 13f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            )
            setOnClickListener { savePasswordFromInput() }
        }
        passCard.addView(btnSavePassword)
        body.addView(passCard)

        // Proxy Card (Mandatory)
        val proxyCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_amber)
            setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * d).toInt() }
        }
        proxyCard.addView(TextView(this).apply {
            text = "PROXY SETUP (MANDATORY)"
            textSize = 13f
            setTextColor(Color.parseColor("#FCD34D"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        proxyCard.addView(TextView(this).apply {
            text = "Create করার জন্য Proxy সেট করা বাধ্যতামূলক। Proxy সেট না থাকলে Create কাজ করবে না। Test Proxy-তে Country নাম দেখাবে।"
            textSize = 11.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = sansFont
            setPadding(0, (6 * d).toInt(), 0, (12 * d).toInt())
        })
        btnProxySetup = Button(this).apply {
            text = "🌐 PROXY SETUP & TEST"
            contentDescription = "Configure and test proxy"
            textSize = 13f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_amber)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            )
            setOnClickListener { showProxyDialog() }
        }
        proxyCard.addView(btnProxySetup)
        body.addView(proxyCard)

        // Activity Log Card
        val logCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val logHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (8 * d).toInt())
        }
        logHead.addView(TextView(this).apply {
            text = "LIVE LOG"
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(monoFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        logHead.addView(Button(this).apply {
            text = "Clear"
            textSize = 10f
            setTextColor(Color.parseColor("#CBD5E1"))
            setBackgroundResource(R.drawable.bg_btn_unselected)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (34 * d).toInt()
            )
            setOnClickListener { tvLogs.text = "" }
        })
        logCard.addView(logHead)

        scrollLogs = ScrollView(this).apply {
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (210 * d).toInt()
            )
        }
        tvLogs = TextView(this).apply {
            text = "NEW FACEBOOK ready.\n1. Console থেকে Range সিলেক্ট করুন\n2. Password সেভ করুন এবং Proxy সেট করুন\n3. Overlay Create থেকে CREATE / GET NUM চালান\n"
            textSize = 11f
            typeface = monoFont
            setTextColor(Color.parseColor("#94A3B8"))
        }
        scrollLogs.addView(tvLogs)
        logCard.addView(scrollLogs)
        body.addView(logCard)

        scroll.addView(body)
        return scroll
    }

    private fun buildConsoleTab(d: Float, sansFont: Typeface?, monoFont: Typeface?): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        topRow.addView(TextView(this).apply {
            text = "RANGE & SMS CONSOLE"
            textSize = 14f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        btnConsoleClear = Button(this).apply {
            text = "Clear"
            textSize = 11f
            setTextColor(Color.parseColor("#CBD5E1"))
            setBackgroundResource(R.drawable.bg_btn_unselected)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams((72 * d).toInt(), (40 * d).toInt())
            setOnClickListener {
                consoleHits.clear()
                consoleSeenIds.clear()
                consoleTotalSeen = 0
                renderConsoleHits()
                updateConsoleStats()
            }
        }
        topRow.addView(btnConsoleClear)
        container.addView(topRow)

        // Manual Range Input Row
        val manualRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        etManualRange = EditText(this).apply {
            hint = "Manual Range e.g. 26134XXXXXX"
            setTextColor(Color.parseColor("#FFFFFF"))
            setHintTextColor(Color.parseColor("#64748B"))
            textSize = 12f
            typeface = monoFont
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(0, (46 * d).toInt(), 1f).apply {
                marginEnd = (8 * d).toInt()
            }
        }
        btnManualUse = Button(this).apply {
            text = "USE"
            contentDescription = "Use manual range"
            textSize = 12f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            layoutParams = LinearLayout.LayoutParams((72 * d).toInt(), (46 * d).toInt())
            setOnClickListener { useManualRange() }
        }
        manualRow.addView(etManualRange)
        manualRow.addView(btnManualUse)
        container.addView(manualRow)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val listContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        tvLiveRangeStats = TextView(this).apply {
            text = "Live Facebook Ranges: loading..."
            textSize = 11f
            setTextColor(Color.parseColor("#DDD6FE"))
            setTypeface(monoFont, Typeface.BOLD)
            setPadding(0, 0, 0, (6 * d).toInt())
        }
        listContent.addView(tvLiveRangeStats)

        listLiveFacebookRanges = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * d).toInt() }
        }
        listContent.addView(listLiveFacebookRanges)

        tvConsoleStats = TextView(this).apply {
            text = "Seen: 0 | FB Hits: 0 | Last: -"
            textSize = 11f
            setTextColor(Color.parseColor("#FCD34D"))
            setTypeface(monoFont, Typeface.BOLD)
            setPadding(0, (4 * d).toInt(), 0, (6 * d).toInt())
        }
        listContent.addView(tvConsoleStats)

        listConsoleHits = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        listContent.addView(listConsoleHits)

        scroll.addView(listContent)
        container.addView(scroll)

        tvConsoleFooter = TextView(this).apply {
            text = "Tap any range or SMS row to select"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#94A3B8"))
            typeface = monoFont
            setPadding(0, (8 * d).toInt(), 0, 0)
        }
        container.addView(tvConsoleFooter)

        return container
    }

    private fun buildNumOtpTab(d: Float, sansFont: Typeface?, monoFont: Typeface?): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        tvNumOtpCount = TextView(this).apply {
            text = "NUM & OTP (0)"
            textSize = 14f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnDeleteAll = Button(this).apply {
            text = "DEL ALL"
            contentDescription = "Delete all saved numbers"
            textSize = 11f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_stop)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            layoutParams = LinearLayout.LayoutParams((86 * d).toInt(), (40 * d).toInt())
            setOnClickListener { confirmDeleteAll() }
        }
        topRow.addView(tvNumOtpCount)
        topRow.addView(btnDeleteAll)
        container.addView(topRow)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        listNumOtp = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(listNumOtp)
        container.addView(scroll)

        return container
    }

    private fun buildOverlayTab(d: Float, sansFont: Typeface?, monoFont: Typeface?): View {
        val container = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Permission lock panel
        layoutOverlayPermLock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding((20 * d).toInt(), (24 * d).toInt(), (20 * d).toInt(), (24 * d).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val lockCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_rose)
            setPadding((18 * d).toInt(), (18 * d).toInt(), (18 * d).toInt(), (18 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        lockCard.addView(TextView(this).apply {
            text = "🔐 PERMISSIONS REQUIRED"
            textSize = 15f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (10 * d).toInt())
        })
        tvPermOverlayStatus = TextView(this).apply {
            textSize = 12f
            typeface = monoFont
            setPadding(0, (3 * d).toInt(), 0, (3 * d).toInt())
        }
        tvPermNotifStatus = TextView(this).apply {
            textSize = 12f
            typeface = monoFont
            setPadding(0, (3 * d).toInt(), 0, (14 * d).toInt())
        }
        lockCard.addView(tvPermOverlayStatus)
        lockCard.addView(tvPermNotifStatus)

        btnGrantPermissions = Button(this).apply {
            text = "🔐 ALLOW ALL PERMISSIONS"
            contentDescription = "Allow overlay and notification permissions"
            textSize = 13f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            )
            setOnClickListener { requestAllPermissions() }
        }
        lockCard.addView(btnGrantPermissions)
        (layoutOverlayPermLock as LinearLayout).addView(lockCard)
        container.addView(layoutOverlayPermLock)

        // Overlay Controls ScrollView
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        scrollOverlayContent = scroll

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (20 * d).toInt())
        }

        // Status Card
        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_teal)
            setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * d).toInt() }
        }
        val statusTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (8 * d).toInt())
        }
        statusTop.addView(TextView(this).apply {
            text = "OVERLAY CREATE"
            textSize = 15f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        tvOverlayBadge = TextView(this).apply {
            text = "STOPPED"
            textSize = 10f
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
        }
        statusTop.addView(tvOverlayBadge)
        statusCard.addView(statusTop)

        tvOverlayStatus = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#5EEAD4"))
            typeface = monoFont
            setPadding(0, 0, 0, (6 * d).toInt())
        }
        tvOverlayConfigSummary = TextView(this).apply {
            textSize = 11.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = monoFont
        }
        statusCard.addView(tvOverlayStatus)
        statusCard.addView(tvOverlayConfigSummary)
        body.addView(statusCard)

        // Button ON/OFF Toggles Card
        val toggleCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_blue)
            setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * d).toInt() }
        }
        toggleCard.addView(TextView(this).apply {
            text = "FLOATING BUTTONS ON / OFF"
            textSize = 12f
            setTextColor(Color.parseColor("#67E8F9"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (8 * d).toInt())
        })

        val createToggleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (54 * d).toInt()
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        val createLabelCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        createLabelCol.addView(TextView(this).apply {
            text = "CREATE Button"
            textSize = 13f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        createLabelCol.addView(TextView(this).apply {
            text = "Auto-create FB via Proxy (no country code)"
            textSize = 10.5f
            setTextColor(Color.parseColor("#94A3B8"))
            typeface = sansFont
        })
        switchShowCreate = Switch(this).apply {
            contentDescription = "Toggle CREATE overlay button"
            isChecked = NewFbOverlayService.showCreateButton
            thumbTintList = ColorStateList.valueOf(Color.parseColor("#34D399"))
            trackTintList = ColorStateList.valueOf(Color.parseColor("#334155"))
            setOnCheckedChangeListener { _, isChecked ->
                NewFbOverlayService.setCreateButtonEnabled(this@NewFacebookActivity, isChecked)
            }
        }
        createToggleRow.addView(createLabelCol)
        createToggleRow.addView(switchShowCreate)
        toggleCard.addView(createToggleRow)

        val getNumToggleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (54 * d).toInt()
            )
        }
        val getNumLabelCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        getNumLabelCol.addView(TextView(this).apply {
            text = "GET NUM Button"
            textSize = 13f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        getNumLabelCol.addView(TextView(this).apply {
            text = "Get number only (no FB create) + 20m OTP"
            textSize = 10.5f
            setTextColor(Color.parseColor("#94A3B8"))
            typeface = sansFont
        })
        switchShowGetNum = Switch(this).apply {
            contentDescription = "Toggle GET NUM overlay button"
            isChecked = NewFbOverlayService.showGetNumButton
            thumbTintList = ColorStateList.valueOf(Color.parseColor("#C4B5FD"))
            trackTintList = ColorStateList.valueOf(Color.parseColor("#334155"))
            setOnCheckedChangeListener { _, isChecked ->
                NewFbOverlayService.setGetNumButtonEnabled(this@NewFacebookActivity, isChecked)
            }
        }
        getNumToggleRow.addView(getNumLabelCol)
        getNumToggleRow.addView(switchShowGetNum)
        toggleCard.addView(getNumToggleRow)
        body.addView(toggleCard)

        // Button Size Control Card
        val sizeCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_violet)
            setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        }
        val sizeTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (8 * d).toInt())
        }
        sizeTop.addView(TextView(this).apply {
            text = "BUTTON SIZE"
            textSize = 12f
            setTextColor(Color.parseColor("#DDD6FE"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        tvSizeValue = TextView(this).apply {
            text = "${NewFbOverlayService.currentSizePercent}%"
            textSize = 13f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(monoFont, Typeface.BOLD)
        }
        sizeTop.addView(tvSizeValue)
        sizeCard.addView(sizeTop)

        seekOverlaySize = SeekBar(this).apply {
            max = 120
            progress = (NewFbOverlayService.currentSizePercent - 60).coerceIn(0, 120)
            progressTintList = ColorStateList.valueOf(Color.parseColor("#8B5CF6"))
            thumbTintList = ColorStateList.valueOf(Color.parseColor("#DDD6FE"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val pct = (progress + 60).coerceIn(60, 180)
                    updateSizePresetUi(pct)
                    NewFbOverlayService.updateSizeRealtime(this@NewFacebookActivity, pct)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        sizeCard.addView(seekOverlaySize)

        val presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (42 * d).toInt()
            )
        }
        fun makePresetBtn(label: String, pct: Int): Button {
            return Button(this).apply {
                text = label
                textSize = 11f
                setTypeface(sansFont, Typeface.BOLD)
                stateListAnimator = null
                elevation = 0f
                isAllCaps = false
                setPadding(0, 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins((3 * d).toInt(), 0, (3 * d).toInt(), 0)
                }
                setOnClickListener { applySizePreset(pct) }
            }
        }
        btnSizeSmall = makePresetBtn("Small", 75)
        btnSizeNormal = makePresetBtn("Normal", 100)
        btnSizeLarge = makePresetBtn("Large", 130)
        btnSizeXl = makePresetBtn("XL", 160)
        presetRow.addView(btnSizeSmall)
        presetRow.addView(btnSizeNormal)
        presetRow.addView(btnSizeLarge)
        presetRow.addView(btnSizeXl)
        sizeCard.addView(presetRow)
        body.addView(sizeCard)

        // Start / Stop Buttons
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (52 * d).toInt()
            )
        }
        btnStartOverlay = Button(this).apply {
            text = "▶ START OVERLAY"
            contentDescription = "Start floating overlay"
            textSize = 13f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                marginEnd = (8 * d).toInt()
            }
            setOnClickListener { startOverlay() }
        }
        btnStopOverlay = Button(this).apply {
            text = "■ STOP OVERLAY"
            contentDescription = "Stop floating overlay"
            textSize = 13f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_stop)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener { stopOverlay() }
        }
        actionRow.addView(btnStartOverlay)
        actionRow.addView(btnStopOverlay)
        body.addView(actionRow)

        scroll.addView(body)
        container.addView(scroll)
        return container
    }

    private fun showPage(target: String) {
        currentTab = target
        layoutSetup.visibility = if (target == "setup") View.VISIBLE else View.GONE
        layoutConsole.visibility = if (target == "console") View.VISIBLE else View.GONE
        layoutNumOtp.visibility = if (target == "numotp") View.VISIBLE else View.GONE
        layoutOverlay.visibility = if (target == "overlay") View.VISIBLE else View.GONE

        btnNavSetup.setBackgroundResource(if (target == "setup") R.drawable.bg_nav_active_blue else R.drawable.bg_nav_inactive)
        btnNavConsole.setBackgroundResource(if (target == "console") R.drawable.bg_nav_active_violet else R.drawable.bg_nav_inactive)
        btnNavNumOtp.setBackgroundResource(if (target == "numotp") R.drawable.bg_nav_active_amber else R.drawable.bg_nav_inactive)
        btnNavOverlay.setBackgroundResource(if (target == "overlay") R.drawable.bg_nav_active_teal else R.drawable.bg_nav_inactive)

        btnNavSetup.setTextColor(Color.parseColor(if (target == "setup") "#FFFFFF" else "#22D3EE"))
        btnNavConsole.setTextColor(Color.parseColor(if (target == "console") "#FFFFFF" else "#C4B5FD"))
        btnNavNumOtp.setTextColor(Color.parseColor(if (target == "numotp") "#FFFFFF" else "#FCD34D"))
        btnNavOverlay.setTextColor(Color.parseColor(if (target == "overlay") "#FFFFFF" else "#5EEAD4"))

        if (target == "console") {
            startConsolePolling()
        } else {
            stopConsolePolling()
        }

        if (target == "numotp") {
            renderNumOtpList()
            startCountdownTicker()
        } else {
            stopCountdownTicker()
        }

        if (target == "overlay") {
            refreshOverlayUi()
            if (!hasAllPermissions()) {
                requestAllPermissions()
            }
        }

        if (target == "setup") {
            refreshSetupUi()
        }
    }

    private fun startCountdownTicker() {
        uiHandler.removeCallbacks(countdownTicker)
        uiHandler.postDelayed(countdownTicker, 1000L)
    }

    private fun stopCountdownTicker() {
        uiHandler.removeCallbacks(countdownTicker)
    }

    // ══════════════════════════════════════════════════════════
    // SETTINGS & PERSISTENCE
    // ══════════════════════════════════════════════════════════

    private fun loadSettings() {
        val prefs = getSharedPreferences(PREFS_NEW_FB, Context.MODE_PRIVATE)
        val rawPass = prefs.getString(KEY_PASSWORD, "") ?: ""
        savedPassword = if (rawPass.isNotEmpty()) {
            SecureVault.decryptLocal(this, rawPass, DEFAULT_PASSWORD).ifEmpty { DEFAULT_PASSWORD }
        } else {
            DEFAULT_PASSWORD
        }
        selectedRange = prefs.getString(KEY_SELECTED_RANGE, "") ?: ""

        val p = getSharedPreferences(PREFS_PROXY, Context.MODE_PRIVATE)
        proxyConfig = NewFacebookEngine.ProxyConfig(
            host = SecureVault.decryptLocal(this, p.getString("host", "") ?: "", ""),
            port = SecureVault.decryptLocal(this, p.getString("port", "") ?: "", "0").toIntOrNull() ?: 0,
            user = SecureVault.decryptLocal(this, p.getString("user", "") ?: "", ""),
            pass = SecureVault.decryptLocal(this, p.getString("pass", "") ?: "", ""),
            lastCountry = p.getString("last_country", "") ?: ""
        )
    }

    private fun savePasswordFromInput() {
        val input = etPassword.text.toString().trim()
        if (input.isEmpty()) {
            Toast.makeText(this, "Password লিখুন", Toast.LENGTH_SHORT).show()
            return
        }
        savedPassword = input
        getSharedPreferences(PREFS_NEW_FB, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PASSWORD, SecureVault.encryptLocal(this, input))
            .apply()
        refreshSetupUi()
        appendLog("[✓] Password saved")
        Toast.makeText(this, "✅ Password Saved!", Toast.LENGTH_SHORT).show()
    }

    private fun saveSelectedRange(range: String) {
        selectedRange = range
        getSharedPreferences(PREFS_NEW_FB, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SELECTED_RANGE, range)
            .apply()
        refreshSetupUi()
        refreshOverlayUi()
    }

    private fun saveProxySettings(cfg: NewFacebookEngine.ProxyConfig) {
        proxyConfig = cfg
        getSharedPreferences(PREFS_PROXY, Context.MODE_PRIVATE).edit()
            .putString("host", SecureVault.encryptLocal(this, cfg.host))
            .putString("port", SecureVault.encryptLocal(this, cfg.port.toString()))
            .putString("user", SecureVault.encryptLocal(this, cfg.user))
            .putString("pass", SecureVault.encryptLocal(this, cfg.pass))
            .putString("last_country", cfg.lastCountry)
            .apply()
        refreshSetupUi()
        refreshOverlayUi()
    }

    private fun togglePasswordVisibility() {
        isPasswordVisible = !isPasswordVisible
        etPassword.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        etPassword.transformationMethod = if (isPasswordVisible) {
            null
        } else {
            UiMotionHelper.DotMaskTransformationMethod
        }
        btnTogglePass.text = if (isPasswordVisible) "HIDE" else "SHOW"
        etPassword.setSelection(etPassword.text.length)
    }

    private fun refreshSetupUi() {
        tvSetupRangeStatus.text = if (selectedRange.isEmpty()) {
            "Range: Not Selected (Tap to select in Console)"
        } else {
            "Range: $selectedRange (${CountryLookup.formatLabel(selectedRange)})"
        }
        tvSetupPasswordStatus.text = "Password: ${savedPassword.ifEmpty { DEFAULT_PASSWORD }}"
        if (proxyConfig.isValid()) {
            val cPart = if (proxyConfig.lastCountry.isNotEmpty()) " • ${proxyConfig.lastCountry}" else ""
            val stateTag = if (NewFbOverlayService.isProxyActive) "🟢 ON (CONNECTED)" else "⚪ OFF (Ready)"
            tvSetupProxyStatus.text = "Proxy: $stateTag • ${proxyConfig.host}:${proxyConfig.port}$cPart"
            tvSetupProxyStatus.setTextColor(
                Color.parseColor(if (NewFbOverlayService.isProxyActive) "#34D399" else "#67E8F9")
            )
        } else {
            tvSetupProxyStatus.text = "Proxy: ⚠ Not Set (Create requires Proxy!)"
            tvSetupProxyStatus.setTextColor(Color.parseColor("#FDA4AF"))
        }
    }

    private fun showProxyDialog() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
        }

        fun makeField(hintText: String, initialValue: String, isNumeric: Boolean = false, isSecret: Boolean = false): EditText {
            return EditText(this).apply {
                hint = hintText
                setText(initialValue)
                setTextColor(Color.WHITE)
                setHintTextColor(Color.parseColor("#94A3B8"))
                textSize = 13f
                typeface = monoFont
                inputType = when {
                    isNumeric -> InputType.TYPE_CLASS_NUMBER
                    isSecret -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    else -> InputType.TYPE_CLASS_TEXT
                }
                if (isSecret) {
                    transformationMethod = UiMotionHelper.DotMaskTransformationMethod
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                    }
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (8 * d).toInt() }
            }
        }

        val etServer = makeField("Server IP / Host", proxyConfig.host)
        val etPort = makeField("Port", if (proxyConfig.port > 0) proxyConfig.port.toString() else "", isNumeric = true)
        val etUser = makeField("Username (Optional)", proxyConfig.user)
        val etPass = makeField("Password (Optional)", proxyConfig.pass, isSecret = true)

        var detectedCountry = proxyConfig.lastCountry

        val tvResult = TextView(this).apply {
            text = if (detectedCountry.isNotEmpty()) "Last Country: $detectedCountry" else ""
            textSize = 12f
            typeface = monoFont
            setTextColor(Color.parseColor("#34D399"))
            setPadding(0, (8 * d).toInt(), 0, (4 * d).toInt())
        }

        val btnTest = Button(this).apply {
            text = "🧪 TEST PROXY (CHECK COUNTRY)"
            textSize = 12f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (44 * d).toInt()
            ).apply { topMargin = (6 * d).toInt() }
        }

        btnTest.setOnClickListener {
            val testCfg = NewFacebookEngine.ProxyConfig(
                host = etServer.text.toString().trim(),
                port = etPort.text.toString().trim().toIntOrNull() ?: 0,
                user = etUser.text.toString().trim(),
                pass = etPass.text.toString().trim()
            )
            if (!testCfg.isValid()) {
                tvResult.setTextColor(Color.parseColor("#FDA4AF"))
                tvResult.text = "⚠ Valid IP ও Port দিন"
                return@setOnClickListener
            }
            tvResult.setTextColor(Color.parseColor("#FCD34D"))
            tvResult.text = "Testing proxy..."
            Thread {
                val res = NewFacebookEngine.testProxy(testCfg)
                runOnUiThread {
                    if (res.ok) {
                        detectedCountry = res.countryLabel
                        tvResult.setTextColor(Color.parseColor("#34D399"))
                        tvResult.text = "✅ IP: ${res.ip}\nCountry: ${res.countryLabel}"
                    } else {
                        tvResult.setTextColor(Color.parseColor("#FDA4AF"))
                        tvResult.text = "❌ Failed: ${res.error}"
                    }
                }
            }.start()
        }

        layout.addView(etServer)
        layout.addView(etPort)
        layout.addView(etUser)
        layout.addView(etPass)
        layout.addView(btnTest)
        layout.addView(tvResult)

        AlertDialog.Builder(this)
            .setTitle("🌐 Proxy Settings (Mandatory)")
            .setView(layout)
            .setPositiveButton("SAVE") { _, _ ->
                val host = etServer.text.toString().trim()
                val port = etPort.text.toString().trim().toIntOrNull() ?: 0
                val user = etUser.text.toString().trim()
                val pass = etPass.text.toString().trim()
                val cfg = NewFacebookEngine.ProxyConfig(
                    host = host,
                    port = port,
                    user = user,
                    pass = pass,
                    lastCountry = detectedCountry
                )
                saveProxySettings(cfg)
                if (cfg.isValid()) {
                    appendLog("[✓] Proxy saved: ${cfg.host}:${cfg.port} ${cfg.lastCountry}")
                    Toast.makeText(this, "✅ Proxy Saved!", Toast.LENGTH_SHORT).show()
                } else {
                    appendLog("[!] Proxy cleared / incomplete")
                    Toast.makeText(this, "⚠ Valid Proxy IP & Port প্রয়োজন", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ══════════════════════════════════════════════════════════
    // CONSOLE & LIVE RANGES
    // ══════════════════════════════════════════════════════════

    private fun startConsolePolling() {
        if (isConsolePolling) return
        isConsolePolling = true
        consolePollThread = Thread {
            while (isConsolePolling) {
                try {
                    fetchConsoleOnce()
                    fetchLiveAccessRanges()
                } catch (e: Exception) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            tvConsoleFooter.text = "⚠ ${e.localizedMessage}"
                        }
                    }
                }
                try {
                    Thread.sleep(POLL_INTERVAL_MS)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
        consolePollThread?.start()
    }

    private fun stopConsolePolling() {
        isConsolePolling = false
        consolePollThread?.interrupt()
        consolePollThread = null
    }

    private fun isInstagramOrOther(sid: String, msg: String): Boolean {
        val s = sid.lowercase()
        val m = msg.lowercase()
        val blocked = listOf(
            "instagram", "insta", "ig-", "ig ", "whatsapp", "tiktok",
            "telegram", "snapchat", "twitter", "google", "youtube"
        )
        return blocked.any { s.contains(it) || m.contains(it) }
    }

    private fun isFacebookHit(h: JSONObject): Boolean {
        val sid = h.optString("sid", "").lowercase()
        val msg = h.optString("message", "").lowercase()
        if (isInstagramOrOther(sid, msg)) return false
        return msg.contains("facebook") ||
            msg.contains("fb-") ||
            msg.contains("fb ") ||
            msg.contains("فيسبوك") ||
            msg.contains("ফেসবুক") ||
            msg.contains("फेसबुक")
    }

    private fun fetchLiveAccessRanges() {
        try {
            val req = Request.Builder()
                .url(SecureVault.endpointLiveAccess(this))
                .addHeader(SecureVault.authHeader(this), SecureVault.apiKey(this))
                .addHeader("Accept", "application/json")
                .get()
                .build()
            val body = SecureVault.getStrictApiClient().newCall(req).execute().use { res ->
                res.body?.string()
            } ?: return
            val js = JSONObject(body)
            val data = js.optJSONObject("data") ?: js
            val services = data.optJSONArray("services") ?: JSONArray()
            val fetched = mutableListOf<String>()
            for (i in 0 until services.length()) {
                val srv = services.optJSONObject(i) ?: continue
                val sid = srv.optString("sid", "")
                if (sid.contains("instagram", ignoreCase = true) || sid.contains("insta", ignoreCase = true)) continue
                if (sid.equals("FACEBOOK", ignoreCase = true)) {
                    val rangesArr = srv.optJSONArray("ranges") ?: JSONArray()
                    for (r in 0 until rangesArr.length()) {
                        val rStr = rangesArr.optString(r, "")
                        if (rStr.isNotEmpty() && !(rStr in instagramOnlyRanges && rStr !in confirmedFacebookRanges)) {
                            fetched.add(rStr)
                        }
                    }
                }
            }
            synchronized(liveFacebookRanges) {
                liveFacebookRanges.clear()
                liveFacebookRanges.addAll(fetched)
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) renderLiveFacebookRanges()
            }
        } catch (e: Exception) {
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    tvConsoleFooter.text = "⚠ Range: ${e.localizedMessage ?: "Fetch failed"}"
                }
            }
        }
    }

    private fun fetchConsoleOnce() {
        try {
            val req = Request.Builder()
                .url(SecureVault.endpointConsole(this))
                .addHeader(SecureVault.authHeader(this), SecureVault.apiKey(this))
                .addHeader("Accept", "application/json")
                .get()
                .build()
            val res = SecureVault.getStrictApiClient().newCall(req).execute()
            val body = res.body?.string() ?: return
            res.body?.close()
            val js = JSONObject(body)
            val data = js.optJSONObject("data") ?: js
            val hitsArr = data.optJSONArray("hits") ?: JSONArray()
            consoleTotalSeen = maxOf(consoleTotalSeen, hitsArr.length())
            val newHits = mutableListOf<ConsoleHit>()
            for (i in 0 until hitsArr.length()) {
                val h = hitsArr.optJSONObject(i) ?: continue
                val sid = h.optString("sid", "")
                val range = h.optString("range", "-")
                val message = h.optString("message", "")
                if (isInstagramOrOther(sid, message)) {
                    if (range.isNotEmpty() && range != "-") instagramOnlyRanges.add(range)
                    continue
                }
                if (!isFacebookHit(h)) continue
                if (range.isNotEmpty() && range != "-") confirmedFacebookRanges.add(range)
                val time = h.optLong("time", 0L)
                val uid = "$sid|$range|$time|$message"
                if (uid in consoleSeenIds) continue
                consoleSeenIds.add(uid)
                newHits.add(
                    ConsoleHit(
                        sid = sid,
                        range = range,
                        time = time,
                        message = message,
                        code = NewFacebookEngine.extractOtp(message, null)
                    )
                )
            }
            newHits.sortByDescending { it.time }
            synchronized(consoleHits) {
                consoleHits.removeAll { isInstagramOrOther(it.sid, it.message) }
                consoleHits.addAll(0, newHits)
                while (consoleHits.size > 100) consoleHits.removeAt(consoleHits.size - 1)
            }
            consoleLastUpdate = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    renderConsoleHits()
                    updateConsoleStats()
                    tvConsoleFooter.text = "✅ Tap any range or SMS row to select"
                }
            }
        } catch (e: Exception) {
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    tvConsoleFooter.text = "⚠ ${e.localizedMessage}"
                }
            }
        }
    }

    private fun updateConsoleStats() {
        val hitCount = synchronized(consoleHits) { consoleHits.size }
        tvConsoleStats.text = "Seen: $consoleTotalSeen  |  FB Hits: $hitCount  |  Last: $consoleLastUpdate"
    }

    private fun renderLiveFacebookRanges() {
        listLiveFacebookRanges.removeAllViews()
        val snapshot = synchronized(liveFacebookRanges) { liveFacebookRanges.toList() }
        tvLiveRangeStats.text = "Live Facebook Ranges: ${snapshot.size}  |  Last: $consoleLastUpdate"
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        if (snapshot.isEmpty()) {
            listLiveFacebookRanges.addView(TextView(this).apply {
                text = "No Live Facebook Ranges available"
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 11f
                gravity = Gravity.CENTER
                typeface = sansFont
                setPadding(16, 20, 16, 20)
            })
            return
        }

        var currentRow: LinearLayout? = null
        for ((idx, range) in snapshot.withIndex()) {
            if (idx % 2 == 0) {
                currentRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = (8 * d).toInt() }
                }
                listLiveFacebookRanges.addView(currentRow)
            }
            val bgRes = when (idx % 5) {
                0 -> R.drawable.bg_btn_selected_emerald to "#041E15"
                1 -> R.drawable.bg_btn_solid_blue to "#FFFFFF"
                2 -> R.drawable.bg_btn_solid_violet to "#FFFFFF"
                3 -> R.drawable.bg_btn_solid_amber to "#FFFFFF"
                else -> R.drawable.bg_btn_solid_teal to "#FFFFFF"
            }
            val country = CountryLookup.lookup(range)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundResource(bgRes.first)
                setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(0, (54 * d).toInt(), 1f).apply {
                    if (idx % 2 != 0) marginStart = (8 * d).toInt()
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { selectRangeFromConsole(range) }
            }
            card.addView(TextView(this).apply {
                text = country.displayLabel
                textSize = 11f
                setTypeface(sansFont, Typeface.BOLD)
                setTextColor(Color.parseColor(bgRes.second))
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            card.addView(TextView(this).apply {
                text = range
                textSize = 10f
                setTypeface(monoFont, Typeface.BOLD)
                setTextColor(Color.parseColor(bgRes.second))
                alpha = 0.9f
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (2 * d).toInt() }
            })
            currentRow?.addView(card)
        }
        if (snapshot.size % 2 == 1 && currentRow != null) {
            currentRow.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, (54 * d).toInt(), 1f).apply {
                    marginStart = (8 * d).toInt()
                }
            })
        }
    }

    private fun renderConsoleHits() {
        listConsoleHits.removeAllViews()
        val snapshot = synchronized(consoleHits) { consoleHits.toList() }
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        if (snapshot.isEmpty()) {
            listConsoleHits.addView(TextView(this).apply {
                text = "Waiting for Facebook SMS hits..."
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 12f
                gravity = Gravity.CENTER
                typeface = sansFont
                setBackgroundResource(R.drawable.bg_card_blue)
                setPadding(24, 42, 24, 42)
            })
            return
        }

        val themes = listOf(
            Triple(R.drawable.bg_card_blue, R.drawable.bg_dot_blue, "#67E8F9"),
            Triple(R.drawable.bg_card_violet, R.drawable.bg_dot_violet, "#DDD6FE"),
            Triple(R.drawable.bg_card_emerald, R.drawable.bg_dot_emerald, "#6EE7B7"),
            Triple(R.drawable.bg_card_amber, R.drawable.bg_dot_amber, "#FCD34D"),
            Triple(R.drawable.bg_card_teal, R.drawable.bg_dot_rose, "#5EEAD4")
        )
        for ((index, h) in snapshot.withIndex()) {
            val theme = themes[index % themes.size]
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(theme.first)
                setPadding((10 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (8 * d).toInt() }
            }

            card.addView(View(this).apply {
                setBackgroundResource(theme.second)
                layoutParams = LinearLayout.LayoutParams((4 * d).toInt(), LinearLayout.LayoutParams.MATCH_PARENT).apply {
                    marginEnd = (10 * d).toInt()
                }
            })

            val bodyCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (5 * d).toInt() }
            }
            topRow.addView(TextView(this).apply {
                text = "FB"
                setTextColor(Color.WHITE)
                setBackgroundResource(R.drawable.bg_btn_solid_blue)
                setTypeface(sansFont, Typeface.BOLD)
                textSize = 9f
                setPadding((7 * d).toInt(), (2 * d).toInt(), (7 * d).toInt(), (2 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = (6 * d).toInt() }
            })
            topRow.addView(TextView(this).apply {
                text = h.range
                setTextColor(Color.parseColor(theme.third))
                setTypeface(monoFont, Typeface.BOLD)
                textSize = 11f
                maxLines = 1
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            topRow.addView(TextView(this).apply {
                text = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(h.time))
                setTextColor(Color.parseColor("#94A3B8"))
                typeface = monoFont
                textSize = 10f
                setPadding((6 * d).toInt(), 0, (8 * d).toInt(), 0)
            })
            topRow.addView(TextView(this).apply {
                text = h.code.ifEmpty { "-" }
                setTextColor(Color.parseColor(if (h.code.isNotEmpty()) "#041E15" else "#FFFFFF"))
                setBackgroundResource(if (h.code.isNotEmpty()) R.drawable.bg_btn_selected_emerald else R.drawable.bg_btn_unselected)
                setTypeface(monoFont, Typeface.BOLD)
                textSize = 11f
                setPadding((9 * d).toInt(), (3 * d).toInt(), (9 * d).toInt(), (3 * d).toInt())
            })
            bodyCol.addView(topRow)

            bodyCol.addView(TextView(this).apply {
                text = CountryLookup.lookup(h.range).displayLabel
                setTextColor(Color.parseColor("#FFFFFF"))
                setBackgroundResource(R.drawable.bg_input_surface)
                setTypeface(sansFont, Typeface.BOLD)
                textSize = 10.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding((8 * d).toInt(), (3 * d).toInt(), (8 * d).toInt(), (3 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (4 * d).toInt() }
            })

            val cleaned = h.message.replace(Regex("\\s+"), " ").trim()
            bodyCol.addView(TextView(this).apply {
                text = if (cleaned.length > 110) cleaned.substring(0, 110) + "..." else cleaned
                setTextColor(Color.parseColor("#F1F5F9"))
                typeface = sansFont
                textSize = 11f
                maxLines = 3
            })

            card.addView(bodyCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            card.setOnClickListener { selectRangeFromConsole(h.range) }
            listConsoleHits.addView(card)
        }
    }

    private fun selectRangeFromConsole(range: String) {
        if (range.isEmpty() || range == "-") {
            Toast.makeText(this, "Invalid range", Toast.LENGTH_SHORT).show()
            return
        }
        saveSelectedRange(range)
        appendLog("[✓] Selected range: $range (${CountryLookup.formatLabel(range)})")
        Toast.makeText(this, "Selected: $range (${CountryLookup.formatLabel(range)})", Toast.LENGTH_SHORT).show()
        showPage("setup")
    }

    private fun useManualRange() {
        val manual = etManualRange.text.toString().trim().uppercase()
        if (manual.isEmpty()) {
            Toast.makeText(this, "Range লিখুন", Toast.LENGTH_SHORT).show()
            return
        }
        if (!manual.contains("X") || manual.count { it == 'X' } < 2) {
            Toast.makeText(this, "কমপক্ষে 2টি X দিন (e.g. 26134XXXXXX)", Toast.LENGTH_LONG).show()
            return
        }
        etManualRange.setText("")
        selectRangeFromConsole(manual)
    }

    // ══════════════════════════════════════════════════════════
    // NUM & OTP LIST + 20-MINUTE WATCHER
    // ══════════════════════════════════════════════════════════

    private fun loadSavedAccounts() {
        synchronized(savedAccounts) {
            savedAccounts.clear()
            val raw = getSharedPreferences(PREFS_NEW_FB, Context.MODE_PRIVATE)
                .getString(KEY_SAVED_ACCOUNTS, "[]") ?: "[]"
            val jsonStr = SecureVault.decryptLocal(this, raw, "[]")
            try {
                val arr = JSONArray(jsonStr)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    savedAccounts.add(
                        NewFbAccount(
                            name = obj.optString("name", "Unknown"),
                            number = obj.optString("number", ""),
                            uid = obj.optString("uid", ""),
                            password = obj.optString("password", ""),
                            cookie = obj.optString("cookie", ""),
                            isGetNumOnly = obj.optBoolean("isGetNumOnly", false),
                            otpStatus = obj.optString("otpStatus", "None"),
                            otpExpireTime = obj.optLong("otpExpireTime", 0L)
                        )
                    )
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun saveAccountsToPrefs() {
        synchronized(savedAccounts) {
            val arr = JSONArray()
            for (acc in savedAccounts) {
                val obj = JSONObject().apply {
                    put("name", acc.name)
                    put("number", acc.number)
                    put("uid", acc.uid)
                    put("password", acc.password)
                    put("cookie", acc.cookie)
                    put("isGetNumOnly", acc.isGetNumOnly)
                    put("otpStatus", acc.otpStatus)
                    put("otpExpireTime", acc.otpExpireTime)
                }
                arr.put(obj)
            }
            val encrypted = SecureVault.encryptLocal(this, arr.toString())
            getSharedPreferences(PREFS_NEW_FB, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_SAVED_ACCOUNTS, encrypted)
                .apply()
        }
    }

    private fun renderNumOtpList() {
        val snapshot = synchronized(savedAccounts) { savedAccounts.toList() }
        tvNumOtpCount.text = "NUM & OTP (${snapshot.size})"
        listNumOtp.removeAllViews()

        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        if (snapshot.isEmpty()) {
            listNumOtp.addView(TextView(this).apply {
                text = "এখনো কোনো Number বা Account সেভ হয়নি।\nOverlay Create থেকে CREATE অথবা GET NUM চাপুন।"
                setTextColor(Color.parseColor("#64748B"))
                textSize = 12f
                typeface = sansFont
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_card)
                setPadding((16 * d).toInt(), (28 * d).toInt(), (16 * d).toInt(), (28 * d).toInt())
            })
            return
        }

        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val now = System.currentTimeMillis()
        for (acc in snapshot) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(if (acc.isGetNumOnly) R.drawable.bg_card_violet else R.drawable.bg_card_blue)
                setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (10 * d).toInt() }
            }

            val row1 = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row1.addView(TextView(this).apply {
                text = "+${acc.number}"
                setTextColor(Color.parseColor("#FFFFFF"))
                setTypeface(monoFont, Typeface.BOLD)
                textSize = 15f
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row1.addView(TextView(this).apply {
                text = acc.name
                setTextColor(Color.parseColor(if (acc.isGetNumOnly) "#DDD6FE" else "#67E8F9"))
                setTypeface(sansFont, if (acc.isGetNumOnly) Typeface.BOLD else Typeface.NORMAL)
                textSize = 12f
            })
            card.addView(row1)

            val row2 = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (6 * d).toInt(), 0, (10 * d).toInt())
            }
            row2.addView(TextView(this).apply {
                text = if (acc.isGetNumOnly) "Mode: GET NUM ONLY (No Account)" else "UID: ${acc.uid}"
                setTextColor(Color.parseColor("#CBD5E1"))
                typeface = monoFont
                textSize = 11f
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            var displayStatus = acc.otpStatus
            if (acc.otpExpireTime > 0L) {
                displayStatus = if (now < acc.otpExpireTime) {
                    val rem = (acc.otpExpireTime - now) / 1000L
                    "${rem / 60}m ${rem % 60}s left"
                } else {
                    "Expired"
                }
            }
            val otpCode = if (displayStatus.startsWith("OTP:")) displayStatus.removePrefix("OTP:").trim() else ""
            val (badgeBg, badgeFg) = when {
                otpCode.isNotEmpty() -> R.drawable.bg_badge_green to "#34D399"
                displayStatus == "Expired" -> R.drawable.bg_badge_rose to "#FDA4AF"
                else -> R.drawable.bg_badge_amber to "#FBBF24"
            }
            row2.addView(TextView(this).apply {
                text = if (otpCode.isNotEmpty()) "📋 $displayStatus" else displayStatus
                setTextColor(Color.parseColor(badgeFg))
                setBackgroundResource(badgeBg)
                setTypeface(monoFont, Typeface.BOLD)
                textSize = 10f
                setPadding((8 * d).toInt(), (3 * d).toInt(), (8 * d).toInt(), (3 * d).toInt())
                if (otpCode.isNotEmpty()) {
                    setOnClickListener {
                        cm.setPrimaryClip(ClipData.newPlainText("OTP", otpCode))
                        Toast.makeText(this@NewFacebookActivity, "OTP Copied: $otpCode", Toast.LENGTH_SHORT).show()
                    }
                }
            })
            card.addView(row2)

            val btnRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (40 * d).toInt()
                )
            }
            fun makeBtn(label: String, bgRes: Int, fg: String, onClick: () -> Unit): Button {
                return Button(this).apply {
                    text = label
                    textSize = 10f
                    setPadding(0, 0, 0, 0)
                    setTextColor(Color.parseColor(fg))
                    setBackgroundResource(bgRes)
                    setTypeface(sansFont, Typeface.BOLD)
                    stateListAnimator = null
                    elevation = 0f
                    isAllCaps = false
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                        setMargins((3 * d).toInt(), 0, (3 * d).toInt(), 0)
                    }
                    setOnClickListener { onClick() }
                }
            }

            btnRow.addView(makeBtn("NUM", R.drawable.bg_btn_solid_blue, "#FFFFFF") {
                cm.setPrimaryClip(ClipData.newPlainText("Number", "+${acc.number}"))
                Toast.makeText(this, "Copied +${acc.number}", Toast.LENGTH_SHORT).show()
            })

            if (otpCode.isNotEmpty()) {
                btnRow.addView(makeBtn("OTP", R.drawable.bg_btn_selected_emerald, "#041E15") {
                    cm.setPrimaryClip(ClipData.newPlainText("OTP", otpCode))
                    Toast.makeText(this, "OTP Copied: $otpCode", Toast.LENGTH_SHORT).show()
                })
            }

            if (!acc.isGetNumOnly && acc.uid.isNotEmpty() && acc.uid != "NO_ACC") {
                btnRow.addView(makeBtn("UID", R.drawable.bg_btn_solid_violet, "#FFFFFF") {
                    cm.setPrimaryClip(ClipData.newPlainText("UID", acc.uid))
                    Toast.makeText(this, "UID Copied!", Toast.LENGTH_SHORT).show()
                })
                if (acc.cookie.isNotEmpty()) {
                    btnRow.addView(makeBtn("COOKIE", R.drawable.bg_btn_solid_teal, "#FFFFFF") {
                        cm.setPrimaryClip(ClipData.newPlainText("Cookie", acc.cookie))
                        Toast.makeText(this, "Cookie Copied!", Toast.LENGTH_SHORT).show()
                    })
                }
            }

            btnRow.addView(makeBtn("DEL", R.drawable.bg_btn_stop, "#FFFFFF") {
                AlertDialog.Builder(this)
                    .setTitle("Delete?")
                    .setMessage("Delete +${acc.number}?")
                    .setPositiveButton("Yes") { _, _ ->
                        synchronized(savedAccounts) {
                            savedAccounts.remove(acc)
                            saveAccountsToPrefs()
                        }
                        renderNumOtpList()
                    }
                    .setNegativeButton("No", null)
                    .show()
            })

            card.addView(btnRow)
            listNumOtp.addView(card)
        }
    }

    private fun confirmDeleteAll() {
        val empty = synchronized(savedAccounts) { savedAccounts.isEmpty() }
        if (empty) return
        AlertDialog.Builder(this)
            .setTitle("Delete All?")
            .setMessage("সব সেভ করা Number ও Account ডিলিট করবেন?")
            .setPositiveButton("Yes") { _, _ ->
                synchronized(savedAccounts) {
                    savedAccounts.clear()
                    saveAccountsToPrefs()
                }
                renderNumOtpList()
            }
            .setNegativeButton("No", null)
            .show()
    }

    private fun startOtpWatcher(phone: String) {
        Thread {
            try {
                appendLog("[~] 20m OTP watcher started for +$phone")
                val acc = synchronized(savedAccounts) { savedAccounts.find { it.number == phone } }
                acc?.let {
                    it.otpStatus = "Monitoring"
                    it.otpExpireTime = System.currentTimeMillis() + OTP_WATCH_MS
                    saveAccountsToPrefs()
                }

                val pre = NewFacebookEngine.fetchOtps(this)
                    .mapNotNull { NewFacebookEngine.otpFingerprint(it, phone) }
                    .toMutableSet()
                val deadline = System.currentTimeMillis() + OTP_WATCH_MS
                var found = false

                while (System.currentTimeMillis() < deadline) {
                    for (od in NewFacebookEngine.fetchOtps(this)) {
                        val rawNum = (od.optString("number").ifEmpty { od.optString("phone") })
                            .replace(Regex("\\D"), "")
                        if (rawNum.isEmpty() || !(phone.contains(rawNum) || rawNum.contains(phone))) continue
                        val fp = NewFacebookEngine.otpFingerprint(od, phone)
                        if (fp != null && pre.contains(fp)) continue
                        val msg = od.optString("message")
                            .ifEmpty { od.optString("sms").ifEmpty { od.optString("code") } }
                        val code = NewFacebookEngine.extractOtp(msg, od)
                        if (code.isNotEmpty()) {
                            appendLog("[★] OTP +$phone -> $code (Auto-Copied)")
                            acc?.let {
                                it.otpStatus = "OTP: $code"
                                it.otpExpireTime = 0L
                                saveAccountsToPrefs()
                            }
                            runOnUiThread {
                                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("OTP", code))
                                Toast.makeText(
                                    this@NewFacebookActivity,
                                    "OTP Copied: $code",
                                    Toast.LENGTH_SHORT
                                ).show()
                                if (currentTab == "numotp") renderNumOtpList()
                            }
                            if (NewFbOverlayService.isRunning) {
                                NewFbOverlayService.updateNotificationStatus("★ OTP Copied: $code (+$phone)")
                            }
                            found = true
                            break
                        }
                    }
                    if (found) break
                    Thread.sleep(POLL_INTERVAL_MS)
                }

                if (!found) {
                    acc?.let {
                        it.otpStatus = "Expired"
                        it.otpExpireTime = 0L
                        saveAccountsToPrefs()
                    }
                    runOnUiThread {
                        if (currentTab == "numotp") renderNumOtpList()
                    }
                }
            } catch (e: Exception) {
                appendLog("[!] OTP watcher error: ${e.localizedMessage}")
            }
        }.start()
    }

    // ══════════════════════════════════════════════════════════
    // OVERLAY PERMISSIONS, CONTROLS & ACTIONS
    // ══════════════════════════════════════════════════════════

    private fun hasOverlayPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
    }

    private fun hasNotifPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasAllPermissions(): Boolean = hasOverlayPermission() && hasNotifPermission()

    private fun requestAllPermissions() {
        if (!hasNotifPermission() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_POST_NOTIF)
            return
        }
        if (!hasOverlayPermission() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                Toast.makeText(this, "Enable 'Display over other apps' permission", Toast.LENGTH_LONG).show()
            } catch (_: Exception) {
                Toast.makeText(this, "Cannot open overlay settings", Toast.LENGTH_SHORT).show()
            }
            return
        }
        refreshOverlayUi()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_POST_NOTIF) {
            refreshOverlayUi()
            if (!hasOverlayPermission() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun applySizePreset(percent: Int) {
        val clamped = percent.coerceIn(60, 180)
        seekOverlaySize.progress = clamped - 60
        updateSizePresetUi(clamped)
        NewFbOverlayService.updateSizeRealtime(this, clamped)
    }

    private fun updateSizePresetUi(percent: Int) {
        tvSizeValue.text = "$percent%"
        fun stylePreset(btn: Button, active: Boolean) {
            btn.setBackgroundResource(if (active) R.drawable.bg_btn_solid_violet else R.drawable.bg_btn_unselected)
            btn.setTextColor(Color.parseColor(if (active) "#FFFFFF" else "#CBD5E1"))
        }
        stylePreset(btnSizeSmall, percent in 60..87)
        stylePreset(btnSizeNormal, percent in 88..114)
        stylePreset(btnSizeLarge, percent in 115..145)
        stylePreset(btnSizeXl, percent >= 146)
    }

    private fun refreshOverlayUi() {
        val overlayOk = hasOverlayPermission()
        val notifOk = hasNotifPermission()
        val allOk = overlayOk && notifOk

        layoutOverlayPermLock.visibility = if (allOk) View.GONE else View.VISIBLE
        scrollOverlayContent.visibility = if (allOk) View.VISIBLE else View.GONE

        tvPermOverlayStatus.text = if (overlayOk) "✅ Overlay Permission: Granted" else "⚠ Overlay Permission: Required"
        tvPermOverlayStatus.setTextColor(Color.parseColor(if (overlayOk) "#34D399" else "#FDA4AF"))
        tvPermNotifStatus.text = if (notifOk) "✅ Notification Permission: Granted" else "⚠ Notification Permission: Required"
        tvPermNotifStatus.setTextColor(Color.parseColor(if (notifOk) "#34D399" else "#FDA4AF"))

        val running = NewFbOverlayService.isRunning
        tvOverlayBadge.text = if (running) "ACTIVE" else "STOPPED"
        tvOverlayBadge.setBackgroundResource(if (running) R.drawable.bg_badge_green else R.drawable.bg_badge_rose)
        tvOverlayBadge.setTextColor(Color.parseColor(if (running) "#34D399" else "#FDA4AF"))
        tvOverlayStatus.text = NewFbOverlayService.lastStatus

        val rangeLabel = if (selectedRange.isEmpty()) "Not Selected" else "$selectedRange (${CountryLookup.formatLabel(selectedRange)})"
        val proxyLabel = if (proxyConfig.isValid()) {
            val cPart = if (proxyConfig.lastCountry.isNotEmpty()) " (${proxyConfig.lastCountry})" else ""
            val stateTag = if (NewFbOverlayService.isProxyActive) "🟢 ON" else "⚪ OFF"
            "$stateTag • ${proxyConfig.host}:${proxyConfig.port}$cPart"
        } else {
            "NOT SET (Create Blocked)"
        }
        tvOverlayConfigSummary.text = "Range: $rangeLabel\nProxy: $proxyLabel\nPassword: $savedPassword"

        if (switchShowCreate.isChecked != NewFbOverlayService.showCreateButton) {
            switchShowCreate.isChecked = NewFbOverlayService.showCreateButton
        }
        if (switchShowGetNum.isChecked != NewFbOverlayService.showGetNumButton) {
            switchShowGetNum.isChecked = NewFbOverlayService.showGetNumButton
        }
        updateSizePresetUi(NewFbOverlayService.currentSizePercent)
    }

    private fun startOverlay() {
        if (!hasAllPermissions()) {
            requestAllPermissions()
            return
        }
        if (selectedRange.isEmpty()) {
            Toast.makeText(this, "Console থেকে আগে Range সিলেক্ট করুন!", Toast.LENGTH_LONG).show()
            showPage("console")
            return
        }
        if (!NewFbOverlayService.showCreateButton && !NewFbOverlayService.showGetNumButton) {
            Toast.makeText(this, "CREATE অথবা GET NUM যেকোনো একটি বাটন ON রাখুন!", Toast.LENGTH_SHORT).show()
            return
        }
        if (NewFbOverlayService.showCreateButton && !proxyConfig.isValid()) {
            Toast.makeText(this, "Create এর জন্য Setup থেকে Proxy সেট করা বাধ্যতামূলক!", Toast.LENGTH_LONG).show()
            showPage("setup")
            showProxyDialog()
            return
        }
        wireOverlayCallbacks()
        val intent = Intent(this, NewFbOverlayService::class.java).apply {
            action = NewFbOverlayService.ACTION_START
        }
        ContextCompat.startForegroundService(this, intent)
        Toast.makeText(this, "Overlay Started!", Toast.LENGTH_SHORT).show()
        uiHandler.postDelayed({ refreshOverlayUi() }, 250L)
    }

    private fun stopOverlay() {
        try {
            stopService(Intent(this, NewFbOverlayService::class.java))
        } catch (_: Exception) {
        }
        Toast.makeText(this, "Overlay Stopped", Toast.LENGTH_SHORT).show()
        uiHandler.postDelayed({ refreshOverlayUi() }, 200L)
    }

    // ══════════════════════════════════════════════════════════
    // OVERLAY BUTTON HANDLERS: CREATE & GET NUM
    // ══════════════════════════════════════════════════════════

    private fun findFreeNumberForRange(range: String, tag: String): String? {
        var consecutivePanelFails = 0
        var consecutiveCheckErrors = 0
        for (attempt in 1..MAX_NUM_ATTEMPTS) {
            if (!NewFbOverlayService.isRunning) {
                appendLog("$tag ⏹ Overlay stopped")
                return null
            }
            val nd = NewFacebookEngine.fetchLiveNumber(this, range)
            if (nd == null) {
                consecutivePanelFails++
                appendLog("$tag ⚠ Panel number timeout ($consecutivePanelFails/5)")
                if (consecutivePanelFails >= 5) return null
                Thread.sleep(800)
                continue
            }
            consecutivePanelFails = 0
            val fullNumber = nd.optString("full_number", "").trim().trimStart('+').replace(Regex("\\D"), "")
            if (fullNumber.isEmpty() || fullNumber in panelUsed) {
                Thread.sleep(600)
                continue
            }
            val (status, desc) = NewFacebookEngine.checkNumberGraphql(fullNumber, proxyConfig.takeIf { it.isValid() })
            when (status) {
                "free" -> {
                    consecutiveCheckErrors = 0
                    panelUsed.add(fullNumber)
                    appendLog("$tag ✅ FREE: +$fullNumber")
                    return fullNumber
                }
                "taken" -> {
                    consecutiveCheckErrors = 0
                    panelUsed.add(fullNumber)
                    appendLog("$tag ⏭ Taken: +$fullNumber")
                    Thread.sleep(500)
                }
                else -> {
                    consecutiveCheckErrors++
                    appendLog("$tag ⚠ Check error: $desc")
                    if (consecutiveCheckErrors >= 4) return null
                    Thread.sleep(700)
                }
            }
        }
        return null
    }

    private fun triggerCreateFromOverlay(onStatus: (String, Boolean) -> Unit) {
        val range = selectedRange
        if (range.isEmpty()) {
            runOnUiThread { Toast.makeText(this, "Console থেকে Range সিলেক্ট করুন!", Toast.LENGTH_LONG).show() }
            onStatus("⚠ Select range in Console first", false)
            return
        }
        val cfg = proxyConfig
        if (!cfg.isValid()) {
            runOnUiThread {
                Toast.makeText(
                    this,
                    "Proxy সেট না করে NEW FACEBOOK Create করা যাবে না!",
                    Toast.LENGTH_LONG
                ).show()
            }
            appendLog("[!] CREATE blocked: Mandatory Proxy not set")
            onStatus("⚠ Proxy required (Mandatory)", false)
            return
        }

        val passToUse = savedPassword.ifEmpty { DEFAULT_PASSWORD }
        onStatus("🔍 Finding free number ($range)...", true)

        Thread {
            val tag = "[NEW-CREATE]"
            try {
                appendLog("\n$tag 🔍 Searching free number in $range...")
                val freePhone = findFreeNumberForRange(range, tag)
                if (freePhone == null) {
                    appendLog("$tag ✗ No free number found")
                    runOnUiThread {
                        Toast.makeText(this@NewFacebookActivity, "No free number found", Toast.LENGTH_SHORT).show()
                    }
                    onStatus("✗ No free number found", false)
                    return@Thread
                }

                val (cc, national) = CountryLookup.stripCountryCode(freePhone)
                appendLog("$tag 🔌 Connecting Proxy ${cfg.host}:${cfg.port}...")
                onStatus("🔌 Proxy Connecting...", true)

                val res = NewFacebookEngine.createLimitedCurlAccount(
                    fullNumberDigits = freePhone,
                    password = passToUse,
                    proxyConfig = cfg,
                    onProxyConnected = {
                        NewFbOverlayService.setProxyActive(true)
                        runOnUiThread { refreshSetupUi() }
                        appendLog("$tag 🟢 Proxy Connected! Waiting 1s before Create...")
                        onStatus("🟢 Proxy ON • Waiting 1s...", true)
                    },
                    onSendingRequest = {
                        appendLog("$tag 🏗 Sending Create Request (no CC: $cc -> $national)...")
                        onStatus("🏗 Creating +$freePhone...", true)
                    },
                    onProxyDisconnected = {
                        NewFbOverlayService.setProxyActive(false)
                        runOnUiThread { refreshSetupUi() }
                        appendLog("$tag ⚪ Proxy OFF (Auto Disconnected)")
                    }
                )

                if (res.optBoolean("ok", false)) {
                    val uid = res.optString("uid")
                    val cookie = res.optString("cookie")
                    val name = res.optString("name")
                    appendLog("$tag ✓ CREATED: $name | +$freePhone | UID: $uid")

                    val acc = NewFbAccount(
                        name = name,
                        number = freePhone,
                        uid = uid,
                        password = passToUse,
                        cookie = cookie,
                        isGetNumOnly = false
                    )
                    synchronized(savedAccounts) {
                        savedAccounts.add(0, acc)
                        saveAccountsToPrefs()
                    }

                    runOnUiThread {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Number", "+$freePhone"))
                        Toast.makeText(
                            this@NewFacebookActivity,
                            "Number Copied: +$freePhone",
                            Toast.LENGTH_SHORT
                        ).show()
                        if (currentTab == "numotp") renderNumOtpList()
                    }
                    onStatus("✅ +$freePhone Copied • Proxy OFF • Waiting OTP...", false)
                    startOtpWatcher(freePhone)
                } else {
                    val reason = res.optString("reason", "Failed")
                    appendLog("$tag ✗ Failed: $reason")
                    runOnUiThread {
                        Toast.makeText(this@NewFacebookActivity, "Create failed: $reason", Toast.LENGTH_SHORT).show()
                    }
                    onStatus("✗ Failed: $reason • Proxy OFF", false)
                }
            } catch (e: Exception) {
                NewFbOverlayService.setProxyActive(false)
                appendLog("$tag ✗ Error: ${e.localizedMessage}")
                onStatus("✗ Error: ${e.localizedMessage} • Proxy OFF", false)
            } finally {
                NewFbOverlayService.setProxyActive(false)
                runOnUiThread { refreshSetupUi() }
            }
        }.start()
    }

    private fun triggerGetNumFromOverlay(onStatus: (String, Boolean) -> Unit) {
        val range = selectedRange
        if (range.isEmpty()) {
            runOnUiThread { Toast.makeText(this, "Console থেকে Range সিলেক্ট করুন!", Toast.LENGTH_LONG).show() }
            onStatus("⚠ Select range in Console first", false)
            return
        }

        onStatus("🔍 Getting number ($range)...", true)
        Thread {
            val tag = "[GET-NUM]"
            try {
                appendLog("\n$tag 🔍 Fetching free number in $range (no account create)...")
                val freePhone = findFreeNumberForRange(range, tag)
                if (freePhone == null) {
                    appendLog("$tag ✗ No free number found")
                    runOnUiThread {
                        Toast.makeText(this@NewFacebookActivity, "No free number found", Toast.LENGTH_SHORT).show()
                    }
                    onStatus("✗ No free number found", false)
                    return@Thread
                }

                appendLog("$tag ✓ GOT NUMBER: +$freePhone (20m OTP watching)")
                val entry = NewFbAccount(
                    name = "GET NUM ONLY",
                    number = freePhone,
                    uid = "NO_ACC",
                    password = "",
                    cookie = "",
                    isGetNumOnly = true
                )
                synchronized(savedAccounts) {
                    savedAccounts.add(0, entry)
                    saveAccountsToPrefs()
                }

                runOnUiThread {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Number", "+$freePhone"))
                    Toast.makeText(
                        this@NewFacebookActivity,
                        "Number Copied: +$freePhone",
                        Toast.LENGTH_SHORT
                    ).show()
                    if (currentTab == "numotp") renderNumOtpList()
                }
                onStatus("✅ +$freePhone Copied • Waiting 20m OTP...", false)
                startOtpWatcher(freePhone)
            } catch (e: Exception) {
                appendLog("$tag ✗ Error: ${e.localizedMessage}")
                onStatus("✗ Error: ${e.localizedMessage}", false)
            }
        }.start()
    }

    private fun appendLog(msg: String) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            val line = "$msg\n"
            val colorHex = when {
                msg.contains("✓") || msg.contains("✅") || msg.contains("[✓]") -> "#34D399"
                msg.contains("✗") || msg.contains("⚠") || msg.contains("[!]") -> "#FB7185"
                msg.contains("★") -> "#FBBF24"
                msg.contains("🌐") || msg.contains("[~]") -> "#22D3EE"
                else -> "#E2E8F0"
            }
            val sp = SpannableString(line).apply {
                setSpan(ForegroundColorSpan(Color.parseColor(colorHex)), 0, line.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            tvLogs.append(sp)
            scrollLogs.post { scrollLogs.fullScroll(ScrollView.FOCUS_DOWN) }
        }
    }
}
