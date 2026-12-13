package com.my.apk

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.HttpAuthHandler
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.webkit.ProfileStore
import androidx.webkit.ProxyConfig as WebKitProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Collections
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReferenceArray

class MetaCreate7Activity : AppCompatActivity() {

    private val webFileChooser = WebViewFileChooserHelper(this)

    data class MetaJurisdictionOption(
        val code: String,
        val flag: String,
        val name: String
    )

    companion object {
        private const val PREFS_NAME = "meta_create_7_prefs"
        private const val KEY_AUTO_COOKIE = "mc7_last_auto_cookie"
        private const val KEY_FULL_COOKIE = "mc7_manual_full_cookie"
        private const val KEY_RAW_CURL = "mc7_manual_raw_curl"
        private const val KEY_CONFIG_JSON = "mc7_manual_config_json"
        private const val CONFIG_SCHEMA_VERSION = 2
        private const val KEY_PASSWORD = "mc7_saved_password"
        private const val KEY_BATCH_COUNT = "mc7_batch_count"
        private const val KEY_META_JURISDICTION = "mc7_jurisdiction"
        private const val KEY_SUCCESS_EMAILS = "mc7_success_emails"
        private const val KEY_PROXY_HOST = "mc7_proxy_host"
        private const val KEY_PROXY_PORT = "mc7_proxy_port"
        private const val KEY_PROXY_USER = "mc7_proxy_user"
        private const val KEY_PROXY_PASS = "mc7_proxy_pass"
        private const val KEY_PROXY_COUNTRY = "mc7_proxy_country"

        private const val DEFAULT_PASSWORD = "MySecret@123"
        private const val JURISDICTION_RANDOM = "RANDOM"
        private const val MIN_BATCH = 1
        private const val MAX_BATCH = 10
        private const val DEFAULT_BATCH = 5
        private const val INCOG_PREFIX = "incog_mc7_"

        private val META_JURISDICTION_OPTIONS = listOf(
            MetaJurisdictionOption("BD", "🇧🇩", "Bangladesh"),
            MetaJurisdictionOption("UK", "🇬🇧", "United Kingdom"),
            MetaJurisdictionOption("US", "🇺🇸", "United States"),
            MetaJurisdictionOption("DE", "🇩🇪", "Germany"),
            MetaJurisdictionOption("DR", "🇩🇴", "Dominican Rep."),
            MetaJurisdictionOption("CA", "🇨🇦", "Canada")
        )
    }

    private var adminGuard: AdminControlManager.GuardHandle? = null
    private lateinit var prefs: SharedPreferences
    private val isClonedStandalone: Boolean by lazy { CloneModeHelper.isClonedMetaCreateApp(this) }
    private val ui = Handler(Looper.getMainLooper())
    private val secureRandom = SecureRandom()
    private val bgCleanupExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    // Controls
    private lateinit var btnCookieStatus: Button
    private lateinit var btnCountryDialog: Button
    private lateinit var etPassword: EditText
    private lateinit var etBatchCount: EditText
    private lateinit var btnProxySet: Button
    private lateinit var btnSettingsInfo: Button
    private lateinit var btnCloneDeviceProfile: Button
    private lateinit var btnStartCreate: Button
    private lateinit var btnStopCreate: Button

    // Status & Thread Rows
    private lateinit var tvStatusSummary: TextView
    private lateinit var tvProxyStatus: TextView
    private lateinit var tvTicker: TextView
    private lateinit var parallelRowsContainer: LinearLayout

    // Output Card (Success Emails Only, 1 per line)
    private lateinit var successEmailsCard: LinearLayout
    private lateinit var tvSuccessEmailsTitle: TextView
    private lateinit var etSuccessEmails: EditText
    private lateinit var btnCopySuccessEmails: Button
    private lateinit var btnClearSuccessEmails: Button

    // Hidden laid-out WebView containers (1..10 concurrent slots)
    private lateinit var hiddenStage1Host: FrameLayout
    private val hiddenSlotContainers = mutableListOf<FrameLayout>()

    // Clone-Only WebView Browser Tab Controls
    private var isWebViewTabActive = false
    private lateinit var btnTabMetaCreate: Button
    private lateinit var btnTabCloneWebView: Button
    private lateinit var mainCreateScroll: ScrollView
    private lateinit var cloneBrowserPanel: LinearLayout
    private lateinit var etCloneBrowserUrl: EditText
    private lateinit var btnCloneBrowserBack: Button
    private lateinit var btnCloneBrowserGo: Button
    private lateinit var btnCloneBrowserCopyCookie: Button
    private lateinit var btnCloneBrowserClearData: Button
    private lateinit var btnCloneBrowserReload: Button
    private lateinit var pbCloneBrowser: ProgressBar
    private lateinit var tvCloneBrowserStatus: TextView
    private lateinit var cloneBrowserContainer: FrameLayout
    private var cloneBrowserWebView: WebView? = null
    private var cloneBrowserProfileName: String? = null

    // Approval Gate (Same Device ID + Email Approval as 6. Number Meta V165)
    private lateinit var tvV165QuotaBanner: TextView
    private lateinit var v165LockOverlay: FrameLayout
    private lateinit var tvV165LockBadge: TextView
    private lateinit var tvV165LockTitle: TextView
    private lateinit var tvV165LockMessage: TextView
    private lateinit var tvV165LockEmail: TextView

    @Volatile private var isCreatingBatch = false
    @Volatile private var stopRequested = false
    @Volatile private var activeProxyLabel = ""
    @Volatile private var activeProxyClient: OkHttpClient? = null
    @Volatile private var cachedProxyConfig: NewFacebookEngine.ProxyConfig? = null
    @Volatile private var globalProxyOverridden = false
    @Volatile private var activeCoordinatorThread: Thread? = null

    private val activeRunners = Collections.synchronizedList(mutableListOf<V165Stage1WebViewRunner>())
    private val successEmailsList = Collections.synchronizedList(mutableListOf<String>())
    private val singleProfileWebViewLock = Semaphore(1)

    private val v165ApprovalListener: (AdminControlManager.V165ApprovalRecord?) -> Unit = {
        ui.post {
            if (!isFinishing && !isDestroyed) {
                refreshV165ApprovalUi()
            }
        }
    }

    private val v165TickerRunnable = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                refreshV165ApprovalUi()
                ui.postDelayed(this, 30_000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        AdminControlManager.init(this)

        if (BuildConfig.APP_EDITION != "META_IG") {
            val user = Firebase.auth.currentUser
            if (user == null || !user.isEmailVerified) {
                startActivity(
                    Intent(this, WorkSelectorActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
                finish()
                return
            }
        }

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        buildUi()
        loadSavedState()
        refreshV165ApprovalUi()

        val isClonedStandalone = CloneModeHelper.isClonedMetaCreateApp(this)
        adminGuard = AdminControlManager.attachActivityGuard(
            activity = this,
            workKey = AdminControlManager.WORK_META_CREATE_7,
            allowSwitchWork = !isClonedStandalone
        )
        AdminControlManager.addV165ApprovalListener(v165ApprovalListener)
        ui.postDelayed(v165TickerRunnable, 30_000L)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isCreatingBatch) {
                    stopBatchExecution()
                } else if (isClonedStandalone && isWebViewTabActive) {
                    val bwv = cloneBrowserWebView
                    if (bwv != null && bwv.canGoBack()) {
                        bwv.goBack()
                    } else {
                        switchCloneTab(showWebView = false)
                    }
                } else if (isClonedStandalone) {
                    finishAffinity()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        AdminControlManager.refreshNow()
        refreshUiState()
        refreshV165ApprovalUi()
    }

    override fun onDestroy() {
        stopRequested = true
        isCreatingBatch = false
        ui.removeCallbacks(v165TickerRunnable)
        AdminControlManager.removeV165ApprovalListener(v165ApprovalListener)
        try {
            activeCoordinatorThread?.interrupt()
        } catch (_: Exception) {
        }
        activeCoordinatorThread = null
        destroyAllActiveRunnersSync()
        destroyCloneBrowserWebViewSync()
        clearGlobalWebViewProxyOverrideSync()
        releaseActiveProxyClient()
        adminGuard?.detach()
        adminGuard = null
        try {
            bgCleanupExecutor.shutdown()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    private fun buildUi() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        val rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0A0D0E"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Hidden 360x640 laid-out host containing up to MAX_BATCH isolated slot FrameLayouts
        hiddenStage1Host = object : FrameLayout(this) {
            override fun requestChildRectangleOnScreen(
                child: View,
                rectangle: Rect,
                immediate: Boolean
            ): Boolean = false
        }.apply {
            alpha = 0f
            isClickable = false
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            layoutParams = FrameLayout.LayoutParams((360 * d).toInt(), (640 * d).toInt())
        }
        hiddenSlotContainers.clear()
        for (i in 0 until MAX_BATCH) {
            val slot = object : FrameLayout(this) {
                override fun requestChildRectangleOnScreen(
                    child: View,
                    rectangle: Rect,
                    immediate: Boolean
                ): Boolean = false
            }.apply {
                isClickable = false
                isFocusable = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            }
            hiddenSlotContainers.add(slot)
            hiddenStage1Host.addView(slot)
        }
        rootContainer.addView(hiddenStage1Host)

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0D0E"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Top Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0E1315"))
            elevation = 0f
            outlineProvider = null
            setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (56 * d).toInt()
            )
        }

        val isClonedStandalone = CloneModeHelper.isClonedMetaCreateApp(this)

        header.addView(Button(this).apply {
            text = "←"
            contentDescription = "Back"
            textSize = 15f
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            minimumWidth = (48 * d).toInt()
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt()).apply {
                marginEnd = (10 * d).toInt()
            }
            setOnClickListener {
                if (isClonedStandalone) finishAffinity() else finish()
            }
        })

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = "7. META CREATE"
            textSize = 14.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        titleCol.addView(TextView(this).apply {
            text = if (isClonedStandalone) {
                "Only Create (1-10 Parallel) • Manual Cookie • Custom Pass"
            } else {
                "Only Create (1-10 Parallel) • Auto Cookie • Custom Pass"
            }
            textSize = 10f
            setTextColor(Color.parseColor("#38BDF8"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        header.addView(titleCol)

        header.addView(Button(this).apply {
            text = "⇄ Work"
            contentDescription = "Switch work"
            textSize = 11.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            visibility = if (isClonedStandalone) View.GONE else View.VISIBLE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (40 * d).toInt()
            )
            setOnClickListener {
                if (!isClonedStandalone) {
                    startActivity(
                        Intent(this@MetaCreate7Activity, WorkSelectorActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                    )
                }
            }
        })
        outer.addView(header)

        // 4-color accent strip
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (3 * d).toInt()
            )
        }
        listOf("#38BDF8", "#10B981", "#F59E0B", "#8B5CF6").forEach { hex ->
            strip.addView(View(this).apply {
                setBackgroundColor(Color.parseColor(hex))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
        }
        outer.addView(strip)

        // Clone-Only Top Tab Bar: [🚀 META CREATE] [🌐 WEBVIEW]
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0D1214"))
            setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
            visibility = if (isClonedStandalone) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        btnTabMetaCreate = Button(this).apply {
            text = "🚀 META CREATE"
            contentDescription = "Switch to Meta Create tab"
            textSize = 11.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (44 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { switchCloneTab(showWebView = false) }
        }
        tabBar.addView(btnTabMetaCreate)

        btnTabCloneWebView = Button(this).apply {
            text = "🌐 WEBVIEW"
            contentDescription = "Switch to Clone WebView Browser tab"
            textSize = 11.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            setBackgroundResource(R.drawable.bg_btn_unselected)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (44 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f)
            setOnClickListener { switchCloneTab(showWebView = true) }
        }
        tabBar.addView(btnTabCloneWebView)
        outer.addView(tabBar)

        val bodyFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.parseColor("#0A0D0E"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        mainCreateScroll = scroll

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (20 * d).toInt())
        }

        tvV165QuotaBanner = TextView(this).apply {
            textSize = 11f
            gravity = Gravity.CENTER
            setTypeface(sansFont, Typeface.BOLD)
            setPadding((10 * d).toInt(), (7 * d).toInt(), (10 * d).toInt(), (7 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        content.addView(tvV165QuotaBanner)

        val formCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }

        // Row 1: [🍪 Cookie: 🤖 Auto] [🌍 Meta Country]
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }

        btnCookieStatus = Button(this).apply {
            text = if (isClonedStandalone) "🍪 Cookie Set ⚠️" else "🍪 Cookie: 🤖 Auto"
            contentDescription = if (isClonedStandalone) "Set manual cookie or cURL" else "Auto cookie status"
            textSize = 11.5f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minimumHeight = (48 * d).toInt()
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1.1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener {
                if (isClonedStandalone) {
                    showManualCookieAndCurlDialog()
                } else {
                    showAutoCookieInfoDialog()
                }
            }
        }
        row1.addView(btnCookieStatus)

        btnCountryDialog = Button(this).apply {
            contentDescription = "Select Meta create country"
            textSize = 11.5f
            setTextColor(Color.parseColor("#34D399"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minimumHeight = (48 * d).toInt()
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f)
            setOnClickListener { showCountryDialog() }
        }
        row1.addView(btnCountryDialog)
        formCard.addView(row1)

        // Row 2: [Custom Password EditText] + [Parallel Threads 1-10 EditText]
        val passLabelRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (4 * d).toInt() }
        }
        passLabelRow.addView(TextView(this).apply {
            text = "🔑 Custom Password"
            textSize = 10.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        passLabelRow.addView(TextView(this).apply {
            text = "⚡ Threads (1-10)"
            textSize = 10.5f
            gravity = Gravity.END
            setTextColor(Color.parseColor("#38BDF8"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        })
        formCard.addView(passLabelRow)

        val passBatchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }

        etPassword = EditText(this).apply {
            hint = DEFAULT_PASSWORD
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            }
            textSize = 13f
            typeface = monoFont
            setTextColor(Color.parseColor("#F8FAFC"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            minimumHeight = (48 * d).toInt()
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f).apply {
                marginEnd = (8 * d).toInt()
            }
        }
        passBatchRow.addView(etPassword)

        etBatchCount = EditText(this).apply {
            hint = "5"
            gravity = Gravity.CENTER
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(2))
            textSize = 14f
            setTypeface(monoFont, Typeface.BOLD)
            setTextColor(Color.parseColor("#38BDF8"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams((78 * d).toInt(), (48 * d).toInt())
        }
        passBatchRow.addView(etBatchCount)
        formCard.addView(passBatchRow)

        // Row 3: [⚙️ Quick Info/Reset] [🌐 Proxy]
        val row3 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }

        btnSettingsInfo = Button(this).apply {
            text = "⚙️ Reset Cache"
            contentDescription = "Clear WebView cache and cookies"
            textSize = 11.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            setBackgroundResource(R.drawable.bg_btn_unselected)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener {
                if (isCreatingBatch) {
                    Toast.makeText(this@MetaCreate7Activity, "প্রসেস চলাকালীন রিসেট করা যাবে না!", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                clearAllLeftoverWebViewDataBeforeStart {
                    if (!isClonedStandalone) {
                        prefs.edit().remove(KEY_AUTO_COOKIE).apply()
                    }
                    updateSummaryButtons()
                    val msg = if (isClonedStandalone) {
                        "🧹 WebView ক্যাশ ক্লিয়ার হয়েছে! (Manual Cookie সংরক্ষিত আছে)"
                    } else {
                        "🧹 WebView ও পুরনো Cookie ক্লিয়ার হয়েছে!"
                    }
                    Toast.makeText(this@MetaCreate7Activity, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
        row3.addView(btnSettingsInfo)

        btnProxySet = Button(this).apply {
            text = "🌐 Proxy: OFF"
            contentDescription = "Configure HTTP proxy"
            textSize = 11.5f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f)
            setOnClickListener { showProxyDialog() }
        }
        row3.addView(btnProxySet)
        formCard.addView(row3)

        // Clone-Only Virtual Device Identity Row (Hidden in main uncloned app)
        btnCloneDeviceProfile = Button(this).apply {
            text = "📱 Device Identity: Loading..."
            contentDescription = "Inspect or rotate virtual device fingerprint"
            textSize = 11f
            setTextColor(Color.parseColor("#A78BFA"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setTypeface(monoFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minimumHeight = (44 * d).toInt()
            visibility = if (isClonedStandalone) View.VISIBLE else View.GONE
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (44 * d).toInt()
            ).apply { bottomMargin = (8 * d).toInt() }
            setOnClickListener {
                if (isClonedStandalone) {
                    showCloneDeviceIdentityDialog()
                }
            }
        }
        formCard.addView(btnCloneDeviceProfile)

        // Action Row: [🚀 START META CREATE] + [⏹ STOP]
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        btnStartCreate = Button(this).apply {
            text = "🚀 START META CREATE"
            contentDescription = "Start Meta Create batch"
            textSize = 13f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (50 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(0, (50 * d).toInt(), 1f)
            setOnClickListener { startParallelMetaCreatePipeline() }
        }
        actionRow.addView(btnStartCreate)

        btnStopCreate = Button(this).apply {
            text = "⏹ STOP"
            contentDescription = "Stop Meta Create batch"
            textSize = 12f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_stop)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            visibility = View.GONE
            minimumHeight = (50 * d).toInt()
            setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (50 * d).toInt()
            ).apply { marginStart = (8 * d).toInt() }
            setOnClickListener { stopBatchExecution() }
        }
        actionRow.addView(btnStopCreate)
        formCard.addView(actionRow)
        content.addView(formCard)

        // Live Status Card
        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        tvStatusSummary = TextView(this).apply {
            text = "⚡ Ready (Only Meta Create • No 2FA • 1-10 Concurrent Threads)"
            textSize = 11.5f
            setTextColor(Color.parseColor("#38BDF8"))
            setTypeface(monoFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (4 * d).toInt() }
        }
        statusCard.addView(tvStatusSummary)

        tvProxyStatus = TextView(this).apply {
            text = "🌐 Proxy: OFF (Direct Connection)"
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
            typeface = monoFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (4 * d).toInt() }
        }
        statusCard.addView(tvProxyStatus)

        tvTicker = TextView(this).apply {
            text = if (isClonedStandalone) {
                "প্রথমে 🍪 Cookie সেট করুন — প্রতি থ্রেডে WebView ক্লিয়ার → Random UA → Manual Cookie → OTP → Kadabra চলবে।"
            } else {
                "প্রতি থ্রেডে WebView ক্লিয়ার → Random UA → Auto Cookie → OTP → Kadabra চলবে।"
            }
            textSize = 11f
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = sansFont
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
        }
        statusCard.addView(tvTicker)
        content.addView(statusCard)

        // Thread Progress Rows
        parallelRowsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        content.addView(parallelRowsContainer)

        // Success Emails Card (Line by line, Email Only)
        successEmailsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_emerald)
            setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        tvSuccessEmailsTitle = TextView(this).apply {
            text = "✅ Created Meta Emails (0)"
            textSize = 13f
            setTextColor(Color.parseColor("#34D399"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        successEmailsCard.addView(tvSuccessEmailsTitle)

        etSuccessEmails = EditText(this).apply {
            hint = "সফল তৈরি হওয়া ইমেইলগুলো এখানে লাইন-বাই-লাইন দেখাবে..."
            isFocusable = false
            isFocusableInTouchMode = false
            isSingleLine = false
            minLines = 3
            maxLines = 10
            gravity = Gravity.TOP or Gravity.START
            textSize = 12f
            typeface = monoFont
            setTextColor(Color.parseColor("#F8FAFC"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        successEmailsCard.addView(etSuccessEmails)

        val copyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        btnCopySuccessEmails = Button(this).apply {
            text = "📋 COPY SUCCESS EMAILS"
            contentDescription = "Copy all created emails"
            textSize = 12.5f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener {
                val txt = etSuccessEmails.text.toString().trim()
                if (txt.isEmpty()) {
                    Toast.makeText(this@MetaCreate7Activity, "কপি করার মতো কোনো ইমেইল নেই!", Toast.LENGTH_SHORT).show()
                } else {
                    val cnt = txt.lines().count { it.isNotBlank() }
                    copyTextToClipboard("MetaCreate7Emails", txt, "✅ $cnt টি ইমেইল (Email Only) কপি হয়েছে!")
                }
            }
        }
        copyRow.addView(btnCopySuccessEmails)

        val btnViewAllOtp = Button(this).apply {
            text = "📥 View All OTP"
            contentDescription = "View all OTPs for current batch emails"
            textSize = 12f
            setTextColor(Color.parseColor("#38BDF8"))
            setBackgroundResource(R.drawable.bg_btn_solid_violet)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (48 * d).toInt()
            ).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener {
                showViewAllOtpDialog()
            }
        }
        copyRow.addView(btnViewAllOtp)

        btnClearSuccessEmails = Button(this).apply {
            text = "🧹 Clear"
            contentDescription = "Clear created emails list"
            textSize = 12f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_btn_rose_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (48 * d).toInt()
            )
            setOnClickListener {
                synchronized(successEmailsList) {
                    successEmailsList.clear()
                    prefs.edit().remove(KEY_SUCCESS_EMAILS).apply()
                }
                refreshOutputCard()
                Toast.makeText(this@MetaCreate7Activity, "🧹 ইমেইল লিস্ট ক্লিয়ার হয়েছে!", Toast.LENGTH_SHORT).show()
            }
        }
        copyRow.addView(btnClearSuccessEmails)
        successEmailsCard.addView(copyRow)
        content.addView(successEmailsCard)

        scroll.addView(content)
        bodyFrame.addView(scroll)

        // Clone-Only Panel 2: Full Isolated WebView Browser
        cloneBrowserPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0D0E"))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val browserTopBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0E1315"))
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
        }

        // URL / Search Bar Row: [◀] [URL / Google Search EditText] [Go]
        val urlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (6 * d).toInt() }
        }

        btnCloneBrowserBack = Button(this).apply {
            text = "◀"
            contentDescription = "WebView back"
            textSize = 13f
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            minimumWidth = (48 * d).toInt()
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt()).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener {
                val wv = cloneBrowserWebView
                if (wv != null && wv.canGoBack()) {
                    wv.goBack()
                } else {
                    Toast.makeText(this@MetaCreate7Activity, "আগের কোনো পেজ নেই!", Toast.LENGTH_SHORT).show()
                }
            }
        }
        urlRow.addView(btnCloneBrowserBack)

        etCloneBrowserUrl = EditText(this).apply {
            hint = "Search or enter URL (e.g. auth.meta.com)"
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setSelectAllOnFocus(true)
            textSize = 12f
            typeface = monoFont
            setTextColor(Color.parseColor("#F8FAFC"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            minimumHeight = (48 * d).toInt()
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                    navigateCloneBrowserFromInput()
                    true
                } else false
            }
        }
        urlRow.addView(etCloneBrowserUrl)

        btnCloneBrowserGo = Button(this).apply {
            text = "Go"
            contentDescription = "Open URL or search"
            textSize = 12f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumWidth = (54 * d).toInt()
            minimumHeight = (48 * d).toInt()
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (48 * d).toInt())
            setOnClickListener { navigateCloneBrowserFromInput() }
        }
        urlRow.addView(btnCloneBrowserGo)
        browserTopBar.addView(urlRow)

        // Action Buttons Row: [🍪 Copy Cookie] [🧹 Data Clear] [↻ Reload]
        val actionBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (6 * d).toInt() }
        }

        btnCloneBrowserCopyCookie = Button(this).apply {
            text = "🍪 Copy Cookie"
            contentDescription = "Copy cookies from current website"
            textSize = 11f
            setTextColor(Color.parseColor("#34D399"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1.15f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { copyCloneBrowserCookies() }
        }
        actionBtnRow.addView(btnCloneBrowserCopyCookie)

        btnCloneBrowserClearData = Button(this).apply {
            text = "🧹 Data Clear"
            contentDescription = "Clear WebView cookies, cache and storage"
            textSize = 11f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_btn_rose_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { clearCloneBrowserData() }
        }
        actionBtnRow.addView(btnCloneBrowserClearData)

        btnCloneBrowserReload = Button(this).apply {
            text = "↻ Reload"
            contentDescription = "Reload current page"
            textSize = 11f
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_unselected)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 0.9f)
            setOnClickListener { reloadCloneBrowserPage() }
        }
        actionBtnRow.addView(btnCloneBrowserReload)
        browserTopBar.addView(actionBtnRow)

        tvCloneBrowserStatus = TextView(this).apply {
            text = "🌐 Isolated Clone Browser • সার্চ করুন অথবা URL দিন"
            textSize = 10.5f
            setTextColor(Color.parseColor("#94A3B8"))
            typeface = monoFont
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        browserTopBar.addView(tvCloneBrowserStatus)
        cloneBrowserPanel.addView(browserTopBar)

        pbCloneBrowser = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (3 * d).toInt()
            )
        }
        cloneBrowserPanel.addView(pbCloneBrowser)

        cloneBrowserContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0D1214"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        cloneBrowserPanel.addView(cloneBrowserContainer)
        bodyFrame.addView(cloneBrowserPanel)

        outer.addView(bodyFrame)
        rootContainer.addView(outer)

        // V165 Approval Lock Overlay (Exact same device + email approval system as 6. Number Meta V165)
        v165LockOverlay = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#E60A0D0E"))
            isClickable = true
            isFocusable = true
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val lockCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.bg_card_rose)
            setPadding((20 * d).toInt(), (22 * d).toInt(), (20 * d).toInt(), (20 * d).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply {
                marginStart = (22 * d).toInt()
                marginEnd = (22 * d).toInt()
            }
        }
        tvV165LockBadge = TextView(this).apply {
            text = "V165 APPROVAL REQUIRED"
            textSize = 10.5f
            setTextColor(Color.parseColor("#FCD34D"))
            setBackgroundResource(R.drawable.bg_badge_amber)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
        }
        lockCard.addView(tvV165LockBadge)

        tvV165LockTitle = TextView(this).apply {
            text = "7. META CREATE লক করা আছে"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, (12 * d).toInt(), 0, (6 * d).toInt())
        }
        lockCard.addView(tvV165LockTitle)

        tvV165LockMessage = TextView(this).apply {
            text = "এই অপশনটি ব্যবহার করতে অ্যাডমিনের (${AdminControlManager.ADMIN_TELEGRAM_ID}) কাছ থেকে আপনার Email + Device ID অ্যাপ্রুভ নিন।"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#E2E8F0"))
            typeface = sansFont
            setPadding(0, 0, 0, (12 * d).toInt())
        }
        lockCard.addView(tvV165LockMessage)

        tvV165LockEmail = TextView(this).apply {
            text = ""
            textSize = 11.5f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * d).toInt() }
        }
        lockCard.addView(tvV165LockEmail)

        lockCard.addView(Button(this).apply {
            text = "📋 COPY MY EMAIL"
            textSize = 12.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply { bottomMargin = (8 * d).toInt() }
            setOnClickListener {
                val em = if (BuildConfig.APP_EDITION == "META_IG") "" else Firebase.auth.currentUser?.email.orEmpty()
                copyTextToClipboard("AccountEmail", em, "✅ Email কপি হয়েছে: $em")
            }
        })

        lockCard.addView(Button(this).apply {
            text = "← Back to Hub"
            textSize = 12.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            setBackgroundResource(R.drawable.bg_btn_unselected)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            )
            setOnClickListener { finish() }
        })

        v165LockOverlay.addView(lockCard)
        rootContainer.addView(v165LockOverlay)

        setContentView(rootContainer)
    }

    private fun refreshV165ApprovalUi() {
        if (!::v165LockOverlay.isInitialized || !::tvV165QuotaBanner.isInitialized) return
        v165LockOverlay.visibility = View.GONE
        tvV165QuotaBanner.text = "✅ FREE & UNLIMITED • No Approval Required"
        tvV165QuotaBanner.setTextColor(Color.parseColor("#34D399"))
        tvV165QuotaBanner.setBackgroundResource(R.drawable.bg_badge_green)
        return
        @Suppress("UNREACHABLE_CODE")
        val userEmail = if (BuildConfig.APP_EDITION == "META_IG") "" else Firebase.auth.currentUser?.email.orEmpty()
        if (AdminControlManager.isCurrentUserAdmin()) {
            v165LockOverlay.visibility = View.GONE
            tvV165QuotaBanner.text = "👑 Admin Mode • V165 Unlimited Accounts & Time"
            tvV165QuotaBanner.setTextColor(Color.parseColor("#34D399"))
            tvV165QuotaBanner.setBackgroundResource(R.drawable.bg_badge_green)
            return
        }

        val rec = AdminControlManager.currentV165Approval
        val nowMs = AdminControlManager.currentTrustedTimeMs()
        when {
            rec != null && !rec.active -> {
                tvV165LockEmail.text = userEmail.ifBlank { "No Email" }
                tvV165LockBadge.text = "STOPPED BY ADMIN"
                tvV165LockTitle.text = "অ্যাডমিন V165 অ্যাক্সেস Stop করেছেন"
                tvV165LockMessage.text =
                    "অ্যাডমিন সাময়িকভাবে আপনার অ্যাক্সেস Stop করেছেন। পুনরায় চালু করতে অ্যাডমিনকে (${AdminControlManager.ADMIN_TELEGRAM_ID}) আপনার Email দিন।"
                tvV165QuotaBanner.text = "⏸️ Stopped by Admin"
                tvV165QuotaBanner.setTextColor(Color.parseColor("#FDA4AF"))
                tvV165QuotaBanner.setBackgroundResource(R.drawable.bg_badge_rose)
                if (!isCreatingBatch) {
                    v165LockOverlay.visibility = View.VISIBLE
                    v165LockOverlay.bringToFront()
                }
            }
            rec != null && rec.isValidToRun(nowMs) -> {
                v165LockOverlay.visibility = View.GONE
                tvV165QuotaBanner.text =
                    "✅ V165 Approved: বাকি ${rec.remainingAccounts()}/${rec.accountLimit} অ্যাকাউন্ট • সময়: ${rec.remainingTimeLabel(nowMs)}"
                tvV165QuotaBanner.setTextColor(Color.parseColor("#34D399"))
                tvV165QuotaBanner.setBackgroundResource(R.drawable.bg_badge_green)
            }
            else -> {
                tvV165LockEmail.text = userEmail.ifBlank { "No Email" }
                when {
                    rec != null && !rec.isTimeValid(nowMs) -> {
                        tvV165LockBadge.text = "TIME EXPIRED"
                        tvV165LockTitle.text = "আপনার V165 সময় শেষ হয়ে গেছে"
                        tvV165LockMessage.text =
                            "আপনার নির্ধারিত সময় (${rec.grantedDurationLabel()}) শেষ হয়েছে। রিনিউ করতে অ্যাডমিনকে (${AdminControlManager.ADMIN_TELEGRAM_ID}) আপনার Email পাঠান।"
                        tvV165QuotaBanner.text = "⌛ Approval Time Expired"
                        tvV165QuotaBanner.setTextColor(Color.parseColor("#FDA4AF"))
                        tvV165QuotaBanner.setBackgroundResource(R.drawable.bg_badge_rose)
                    }
                    rec != null && rec.remainingAccounts() <= 0 -> {
                        tvV165LockBadge.text = "LIMIT REACHED"
                        tvV165LockTitle.text = "সফল অ্যাকাউন্ট লিমিট শেষ"
                        tvV165LockMessage.text =
                            "আপনার ${rec.accountLimit}/${rec.accountLimit} টি সফল অ্যাকাউন্ট সম্পন্ন হয়েছে। নতুন লিমিট নিতে অ্যাডমিনকে (${AdminControlManager.ADMIN_TELEGRAM_ID}) Email দিন।"
                        tvV165QuotaBanner.text = "⛔ Limit Reached (${rec.accountsUsed}/${rec.accountLimit})"
                        tvV165QuotaBanner.setTextColor(Color.parseColor("#FCD34D"))
                        tvV165QuotaBanner.setBackgroundResource(R.drawable.bg_badge_amber)
                    }
                    else -> {
                        tvV165LockBadge.text = "V165 APPROVAL REQUIRED"
                        tvV165LockTitle.text = "7. META CREATE লক করা আছে"
                        tvV165LockMessage.text =
                            "এই অপশনটি ব্যবহার করতে অ্যাডমিনের (${AdminControlManager.ADMIN_TELEGRAM_ID}) কাছ থেকে আপনার Email + Device ID অ্যাপ্রুভ নিন।"
                        tvV165QuotaBanner.text = "🔒 V165 Approval Required"
                        tvV165QuotaBanner.setTextColor(Color.parseColor("#FCD34D"))
                        tvV165QuotaBanner.setBackgroundResource(R.drawable.bg_badge_amber)
                    }
                }
                if (!isCreatingBatch) {
                    v165LockOverlay.visibility = View.VISIBLE
                    v165LockOverlay.bringToFront()
                }
            }
        }
    }

    private fun loadSavedState() {
        val savedPass = prefs.getString(KEY_PASSWORD, DEFAULT_PASSWORD).orEmpty().ifEmpty { DEFAULT_PASSWORD }
        val savedBatch = prefs.getInt(KEY_BATCH_COUNT, DEFAULT_BATCH).coerceIn(MIN_BATCH, MAX_BATCH)
        etPassword.setText(savedPass)
        etBatchCount.setText(savedBatch.toString())

        val prevEmails = prefs.getString(KEY_SUCCESS_EMAILS, "").orEmpty()
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        synchronized(successEmailsList) {
            successEmailsList.clear()
            successEmailsList.addAll(prevEmails)
        }
        updateSummaryButtons()
        refreshOutputCard()
        refreshUiState()
    }

    private fun getSavedJurisdiction(): String {
        val raw = prefs.getString(KEY_META_JURISDICTION, "BD").orEmpty().uppercase(Locale.US)
        val valid = META_JURISDICTION_OPTIONS.any { it.code == raw } || raw == JURISDICTION_RANDOM
        return if (valid) raw else "BD"
    }

    private fun resolveMetaJurisdictionForThread(): String {
        val sel = getSavedJurisdiction()
        return if (sel == JURISDICTION_RANDOM) {
            META_JURISDICTION_OPTIONS[secureRandom.nextInt(META_JURISDICTION_OPTIONS.size)].code
        } else {
            sel
        }
    }

    private fun loadSavedProxyConfig(): NewFacebookEngine.ProxyConfig {
        cachedProxyConfig?.let { return it }
        val loaded = NewFacebookEngine.ProxyConfig(
            host = prefs.getString(KEY_PROXY_HOST, "").orEmpty().trim(),
            port = prefs.getInt(KEY_PROXY_PORT, 0),
            user = prefs.getString(KEY_PROXY_USER, "").orEmpty().trim(),
            pass = prefs.getString(KEY_PROXY_PASS, "").orEmpty().trim(),
            lastCountry = prefs.getString(KEY_PROXY_COUNTRY, "").orEmpty().trim()
        )
        cachedProxyConfig = loaded
        return loaded
    }

    private fun saveProxyConfig(cfg: NewFacebookEngine.ProxyConfig) {
        val clean = cfg.copy(
            host = cfg.host.trim(),
            user = cfg.user.trim(),
            pass = cfg.pass.trim(),
            lastCountry = cfg.lastCountry.trim()
        )
        cachedProxyConfig = clean
        prefs.edit()
            .putString(KEY_PROXY_HOST, clean.host)
            .putInt(KEY_PROXY_PORT, clean.port)
            .putString(KEY_PROXY_USER, clean.user)
            .putString(KEY_PROXY_PASS, clean.pass)
            .putString(KEY_PROXY_COUNTRY, clean.lastCountry)
            .apply()
        updateSummaryButtons()
    }

    private fun clearProxyConfig() {
        activeProxyLabel = ""
        cachedProxyConfig = NewFacebookEngine.ProxyConfig()
        releaseActiveProxyClient()
        prefs.edit()
            .remove(KEY_PROXY_HOST)
            .remove(KEY_PROXY_PORT)
            .remove(KEY_PROXY_USER)
            .remove(KEY_PROXY_PASS)
            .remove(KEY_PROXY_COUNTRY)
            .apply()
        updateSummaryButtons()
    }

    private fun releaseActiveProxyClient() {
        val client = activeProxyClient ?: return
        activeProxyClient = null
        try {
            bgCleanupExecutor.execute {
                try { client.connectionPool.evictAll() } catch (_: Exception) {}
                try { client.dispatcher.executorService.shutdown() } catch (_: Exception) {}
            }
        } catch (_: Exception) {
        }
    }

    private fun getSavedManualConfig(): MetaCreator.NumberMetaV165Config {
        val rawCookie = MetaCreator.normalizeV165Cookie(prefs.getString(KEY_FULL_COOKIE, "").orEmpty())
        val rawJson = prefs.getString(KEY_CONFIG_JSON, "").orEmpty()
        val base = MetaCreator.NumberMetaV165Config(cookie = rawCookie)
        if (rawJson.isBlank()) return base
        return try {
            val j = JSONObject(rawJson)
            val effectiveCookie = rawCookie.ifEmpty { MetaCreator.normalizeV165Cookie(j.optString("cookie", "")) }
            val hasCustomCurl = j.optBoolean("hasCustomCurl", base.hasCustomCurl)
            val savedVersion = j.optInt("schemaVersion", 1)
            if (!hasCustomCurl && savedVersion < CONFIG_SCHEMA_VERSION) {
                return base.copy(cookie = effectiveCookie, cookieOverridden = true)
            }
            base.copy(
                cookie = effectiveCookie,
                xFbEntryNonce = j.optString("xFbEntryNonce", base.xFbEntryNonce),
                lsd = j.optString("lsd", base.lsd),
                jazoest = j.optString("jazoest", base.jazoest),
                csi = j.optString("csi", base.csi),
                regIntegrity = j.optString("regIntegrity", base.regIntegrity),
                waterfallId = j.optString("waterfallId", base.waterfallId),
                sourceAppId = j.optString("sourceAppId", base.sourceAppId),
                referer = j.optString("referer", base.referer),
                redirectUri = j.optString("redirectUri", base.redirectUri),
                tosCmsId = j.optString("tosCmsId", base.tosCmsId),
                username = j.optString("username", base.username),
                dateOfBirth = j.optString("dateOfBirth", base.dateOfBirth),
                firstName = j.optString("firstName", base.firstName),
                lastName = j.optString("lastName", base.lastName),
                encryptedPassword = j.optString("encryptedPassword", base.encryptedPassword),
                hs = j.optString("hs", base.hs),
                rev = j.optString("rev", base.rev),
                sParam = j.optString("sParam", base.sParam),
                hsi = j.optString("hsi", base.hsi),
                dyn = j.optString("dyn", base.dyn),
                csr = j.optString("csr", base.csr),
                hsdp = j.optString("hsdp", base.hsdp),
                hblp = j.optString("hblp", base.hblp),
                sjsp = j.optString("sjsp", base.sjsp),
                spinR = j.optString("spinR", base.spinR),
                spinT = j.optString("spinT", base.spinT),
                regNavFlowName = j.optString("regNavFlowName", base.regNavFlowName),
                hasCustomCurl = hasCustomCurl,
                customUserAgent = j.optString("customUserAgent", base.customUserAgent),
                customSecChUa = j.optString("customSecChUa", base.customSecChUa),
                cookieOverridden = j.optBoolean("cookieOverridden", base.cookieOverridden)
            )
        } catch (_: Exception) {
            base
        }
    }

    private fun saveManualConfig(cfg: MetaCreator.NumberMetaV165Config, rawCurl: String = "") {
        val obj = JSONObject().apply {
            put("schemaVersion", CONFIG_SCHEMA_VERSION)
            put("cookie", cfg.cookie)
            put("xFbEntryNonce", cfg.xFbEntryNonce)
            put("lsd", cfg.lsd)
            put("jazoest", cfg.jazoest)
            put("csi", cfg.csi)
            put("regIntegrity", cfg.regIntegrity)
            put("waterfallId", cfg.waterfallId)
            put("sourceAppId", cfg.sourceAppId)
            put("referer", cfg.referer)
            put("redirectUri", cfg.redirectUri)
            put("tosCmsId", cfg.tosCmsId)
            put("username", cfg.username)
            put("dateOfBirth", cfg.dateOfBirth)
            put("firstName", cfg.firstName)
            put("lastName", cfg.lastName)
            put("encryptedPassword", cfg.encryptedPassword)
            put("hs", cfg.hs)
            put("rev", cfg.rev)
            put("sParam", cfg.sParam)
            put("hsi", cfg.hsi)
            put("dyn", cfg.dyn)
            put("csr", cfg.csr)
            put("hsdp", cfg.hsdp)
            put("hblp", cfg.hblp)
            put("sjsp", cfg.sjsp)
            put("spinR", cfg.spinR)
            put("spinT", cfg.spinT)
            put("regNavFlowName", cfg.regNavFlowName)
            put("hasCustomCurl", cfg.hasCustomCurl)
            put("customUserAgent", cfg.customUserAgent)
            put("customSecChUa", cfg.customSecChUa)
            put("cookieOverridden", cfg.cookieOverridden)
        }
        val ed = prefs.edit()
            .putString(KEY_FULL_COOKIE, cfg.cookie)
            .putString(KEY_CONFIG_JSON, obj.toString())
        if (rawCurl.isNotEmpty()) {
            ed.putString(KEY_RAW_CURL, rawCurl)
        } else {
            ed.remove(KEY_RAW_CURL)
        }
        ed.apply()
    }

    private fun saveAutoCollectedCookie(freshCookie: String) {
        if (isClonedStandalone) return
        val clean = MetaCreator.normalizeV165Cookie(freshCookie)
        if (clean.isEmpty()) return
        prefs.edit().putString(KEY_AUTO_COOKIE, clean).apply()
        ui.post {
            if (!isFinishing && !isDestroyed) updateSummaryButtons()
        }
    }

    private fun updateSummaryButtons() {
        if (!::btnCookieStatus.isInitialized) return
        if (isClonedStandalone) {
            val manualCfg = getSavedManualConfig()
            if (manualCfg.cookie.isNotBlank()) {
                btnCookieStatus.text = "🍪 Cookie: ✅ Ready"
                btnCookieStatus.setTextColor(Color.parseColor("#34D399"))
                btnCookieStatus.setBackgroundResource(R.drawable.bg_btn_blue_soft)
            } else {
                btnCookieStatus.text = "🍪 Cookie Set ⚠️"
                btnCookieStatus.setTextColor(Color.parseColor("#FCD34D"))
                btnCookieStatus.setBackgroundResource(R.drawable.bg_btn_rose_soft)
            }
        } else {
            val lastCk = prefs.getString(KEY_AUTO_COOKIE, "").orEmpty()
            btnCookieStatus.text = if (lastCk.isNotBlank()) "🍪 Cookie: 🤖 Auto ✅" else "🍪 Cookie: 🤖 Auto"
            btnCookieStatus.setTextColor(Color.parseColor(if (lastCk.isNotBlank()) "#34D399" else "#38BDF8"))
            btnCookieStatus.setBackgroundResource(R.drawable.bg_btn_blue_soft)
        }

        val j = getSavedJurisdiction()
        if (j == JURISDICTION_RANDOM) {
            btnCountryDialog.text = "🌍 Meta: 🎲 RANDOM ▼"
            btnCountryDialog.setTextColor(Color.parseColor("#FBBF24"))
        } else {
            val opt = META_JURISDICTION_OPTIONS.firstOrNull { it.code == j }
            btnCountryDialog.text = "${opt?.flag ?: "🌍"} Meta: [\"$j\"] ▼"
            btnCountryDialog.setTextColor(Color.parseColor("#34D399"))
        }

        val proxyCfg = loadSavedProxyConfig()
        if (activeProxyLabel.isNotEmpty()) {
            btnProxySet.text = "🌐 Proxy ON: $activeProxyLabel"
            btnProxySet.setTextColor(Color.parseColor("#34D399"))
            btnProxySet.setBackgroundResource(R.drawable.bg_btn_blue_soft)
            tvProxyStatus.text = "🌐 Proxy: ON ($activeProxyLabel)"
            tvProxyStatus.setTextColor(Color.parseColor("#34D399"))
        } else if (proxyCfg.isValid()) {
            val label = proxyCfg.lastCountry.ifBlank { "${proxyCfg.host}:${proxyCfg.port}" }
            btnProxySet.text = "🌐 Proxy: ${label.take(12)}"
            btnProxySet.setTextColor(Color.parseColor("#38BDF8"))
            btnProxySet.setBackgroundResource(R.drawable.bg_btn_blue_soft)
            val extra = if (proxyCfg.lastCountry.isNotEmpty()) " • ${proxyCfg.lastCountry}" else ""
            tvProxyStatus.text = "🌐 Proxy Ready: ${proxyCfg.host}:${proxyCfg.port}$extra"
            tvProxyStatus.setTextColor(Color.parseColor("#38BDF8"))
        } else {
            btnProxySet.text = "🌐 Proxy: OFF"
            btnProxySet.setTextColor(Color.parseColor("#FBBF24"))
            btnProxySet.setBackgroundResource(R.drawable.bg_btn_unselected)
            tvProxyStatus.text = "🌐 Proxy: OFF (Direct Connection)"
            tvProxyStatus.setTextColor(Color.parseColor("#94A3B8"))
        }

        if (isClonedStandalone && ::btnCloneDeviceProfile.isInitialized) {
            val cp = CloneModeHelper.getOrCreateCloneDeviceProfile(this, resolvePreferredCloneRegion(proxyCfg))
            if (cp != null) {
                btnCloneDeviceProfile.text = "📱 ${cp.displayName} (A${cp.androidVersion}) • ${cp.regionCode} • #${cp.identityTag}"
            }
        }
    }

    private fun resolvePreferredCloneRegion(
        proxyCfg: NewFacebookEngine.ProxyConfig = loadSavedProxyConfig(),
        explicitIso: String = ""
    ): String? {
        val iso = explicitIso.trim().uppercase(Locale.US)
        if (iso.length == 2) return iso
        if (proxyCfg.isValid() && proxyCfg.lastCountry.isNotBlank()) {
            val match = Regex("\\b(BD|US|UK|GB|DE|CA|DR|DO)\\b", RegexOption.IGNORE_CASE)
                .find(proxyCfg.lastCountry)
            if (match != null) return match.groupValues[1].uppercase(Locale.US)
        }
        val sel = getSavedJurisdiction()
        return if (sel == JURISDICTION_RANDOM) null else sel
    }

    private fun showCloneDeviceIdentityDialog() {
        val cp = CloneModeHelper.getOrCreateCloneDeviceProfile(this, resolvePreferredCloneRegion()) ?: return
        val msg = buildString {
            append("এই ক্লোন অ্যাপটি সম্পূর্ণ আলাদা একটি ফোনের পরিচয় নিয়ে কাজ করছে:\n\n")
            append("📱 Device: ${cp.brand} ${cp.displayName} (${cp.model})\n")
            append("🤖 OS / Chrome: Android ${cp.androidVersion} • Chrome ${cp.chromeMajor}.${cp.chromeBuild}\n")
            append("🖥️ Screen / DPR: ${cp.screenWidth}x${cp.screenHeight} • DPR ${cp.dpr} • ${cp.hwConcurrency} Core / ${cp.deviceMemoryGb}GB\n")
            append("🎮 GPU (WebGL): ${cp.gpuVendor} • ${cp.gpuRenderer}\n")
            append("🌍 Locale / TZ: ${cp.regionCode} • ${cp.timeZoneId} (${cp.localeTag})\n")
            append("🆔 Virtual Device ID:\n${cp.deviceUuid}\n\n")
            append("🛡️ Active Shields:\n")
            append("• App Signing Key & SSAID Isolated (${cp.packageName})\n")
            append("• TLS Cipher Suite Shuffle (Seed #${cp.identityTag})\n")
            append("• Canvas / WebGL / Audio Micro-Noise\n")
            append("• WebRTC Local IP Leak Guard\n")
            append("• X-Requested-With Stripped")
        }
        AlertDialog.Builder(this)
            .setTitle("📱 Clone Device Identity (#${cp.identityTag})")
            .setMessage(msg)
            .setPositiveButton("ঠিক আছে", null)
            .setNeutralButton("🎲 New Device") { _, _ ->
                if (isCreatingBatch) {
                    Toast.makeText(this, "প্রসেস চলাকালীন ডিভাইস বদলানো যাবে না!", Toast.LENGTH_SHORT).show()
                    return@setNeutralButton
                }
                val rotated = CloneModeHelper.rotateCloneDeviceIdentity(this, resolvePreferredCloneRegion())
                updateSummaryButtons()
                val label = rotated?.let { "${it.displayName} (#${it.identityTag})" } ?: "Updated"
                Toast.makeText(this, "🎲 নতুন Virtual Device সেট: $label", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun refreshUiState() {
        btnStartCreate.isEnabled = !isCreatingBatch
        btnStartCreate.alpha = if (btnStartCreate.isEnabled) 1f else 0.55f
        btnStopCreate.visibility = if (isCreatingBatch) View.VISIBLE else View.GONE
        updateSummaryButtons()
    }

    private fun refreshOutputCard() {
        val copyList = synchronized(successEmailsList) { successEmailsList.toList() }
        if (copyList.isEmpty()) {
            successEmailsCard.visibility = View.GONE
            etSuccessEmails.setText("")
            tvSuccessEmailsTitle.text = "✅ Created Meta Emails (0)"
        } else {
            successEmailsCard.visibility = View.VISIBLE
            tvSuccessEmailsTitle.text = if (isCreatingBatch) {
                "⚡ Real-Time Created Emails (${copyList.size})..."
            } else {
                "✅ Created Meta Emails (${copyList.size})"
            }
            etSuccessEmails.setText(copyList.joinToString("\n"))
            btnCopySuccessEmails.text = "📋 COPY SUCCESS EMAILS (${copyList.size})"
        }
    }

    private fun setTicker(msg: String, colorHex: String) {
        ui.post {
            if (isFinishing || isDestroyed) return@post
            tvTicker.text = msg
            tvTicker.setTextColor(Color.parseColor(colorHex))
        }
    }

    private fun showManualCookieAndCurlDialog() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val cur = getSavedManualConfig()

        val wrap = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12171A"))
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (10 * d).toInt())
        }

        box.addView(TextView(this).apply {
            text = "✍️ Clone অ্যাপে MANUAL COOKIE / cURL সিস্টেম চালু আছে (Auto Cookie নয়)।"
            textSize = 11.5f
            setTextColor(Color.parseColor("#FCD34D"))
            typeface = sansFont
            setPadding(0, 0, 0, (10 * d).toInt())
        })

        box.addView(TextView(this).apply {
            text = "1) FULL COOKIE (আবশ্যিক)"
            textSize = 10.5f
            setTextColor(Color.parseColor("#34D399"))
            setTypeface(monoFont, Typeface.BOLD)
            setPadding(0, 0, 0, (4 * d).toInt())
        })

        val etCookie = EditText(this).apply {
            hint = "datr=...; ps_l=1; ps_n=1; meta_csrf=..."
            setText(cur.cookie)
            setTextColor(Color.parseColor("#FFFFFF"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            textSize = 12f
            typeface = monoFont
            minLines = 3
            maxLines = 5
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * d).toInt() }
        }
        box.addView(etCookie)

        box.addView(TextView(this).apply {
            text = "2) OPTIONAL: PASTE FULL cURL"
            textSize = 10.5f
            setTextColor(Color.parseColor("#67E8F9"))
            setTypeface(monoFont, Typeface.BOLD)
            setPadding(0, 0, 0, (4 * d).toInt())
        })

        val etCurl = EditText(this).apply {
            hint = "curl --http2 -L -X POST 'https://auth.meta.com/...' (Optional)"
            setText(prefs.getString(KEY_RAW_CURL, ""))
            setTextColor(Color.parseColor("#E2E8F0"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            textSize = 11f
            typeface = monoFont
            minLines = 3
            maxLines = 6
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
        }
        box.addView(etCurl)
        wrap.addView(box)

        AlertDialog.Builder(this)
            .setTitle("🍪 Manual Cookie Setup (Clone)")
            .setView(wrap)
            .setPositiveButton("💾 Manual Save") { _, _ ->
                val rawCurl = etCurl.text.toString().trim()
                val manualCookie = MetaCreator.normalizeV165Cookie(etCookie.text.toString())
                val updated = if (rawCurl.isNotEmpty()) {
                    val parsed = MetaCreator.parseNumberMetaV165Input(rawCurl, cur)
                    when {
                        manualCookie.isNotEmpty() && manualCookie != cur.cookie -> {
                            parsed.copy(
                                cookie = manualCookie,
                                cookieOverridden = parsed.cookie.isNotEmpty() && manualCookie != parsed.cookie
                            )
                        }
                        parsed.cookie.isEmpty() && manualCookie.isNotEmpty() -> {
                            parsed.copy(cookie = manualCookie, cookieOverridden = true)
                        }
                        else -> parsed
                    }
                } else {
                    MetaCreator.NumberMetaV165Config(
                        cookie = manualCookie,
                        hasCustomCurl = false,
                        cookieOverridden = true
                    )
                }
                if (updated.cookie.isEmpty()) {
                    Toast.makeText(this, "⚠️ Manual Save করতে Full Cookie দিন!", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                saveManualConfig(updated, rawCurl)
                updateSummaryButtons()
                Toast.makeText(this, "✅ Manual Full Cookie সেভ হয়েছে!", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("🧹 Clear") { _, _ ->
                prefs.edit()
                    .remove(KEY_FULL_COOKIE)
                    .remove(KEY_RAW_CURL)
                    .remove(KEY_CONFIG_JSON)
                    .apply()
                updateSummaryButtons()
                Toast.makeText(this, "🧹 Manual Cookie ক্লিয়ার হয়েছে!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("বন্ধ করুন", null)
            .show()
    }

    private fun showAutoCookieInfoDialog() {
        val lastCk = prefs.getString(KEY_AUTO_COOKIE, "").orEmpty()
        val msg = buildString {
            append("🤖 7. META CREATE সব সময় Auto Cookie মোডে চলে।\n\n")
            append("প্রতিটি থ্রেড শুরু হওয়ার আগে WebView ডাটা ক্লিয়ার করে Fresh Random User-Agent দিয়ে auth.meta.com লোড করে নতুন Cookie সেভ করে ও সরাসরি অ্যাকাউন্ট তৈরি করে।\n\n")
            append(if (lastCk.isNotBlank()) "সর্বশেষ Auto-Saved Cookie:\n$lastCk" else "এখনো কোনো Cookie সংগ্রহ হয়নি (Start চাপলেই অটো সেভ হবে)।")
        }
        AlertDialog.Builder(this)
            .setTitle("🍪 Auto Cookie Engine")
            .setMessage(msg)
            .setPositiveButton("ঠিক আছে", null)
            .apply {
                if (lastCk.isNotBlank()) {
                    setNeutralButton("📋 Copy Cookie") { _, _ ->
                        copyTextToClipboard("MetaCreate7Cookie", lastCk, "✅ Cookie কপি হয়েছে!")
                    }
                }
            }
            .show()
    }

    private fun showCountryDialog() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val current = getSavedJurisdiction()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12171A"))
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        }
        container.addView(TextView(this).apply {
            text = "Meta Account Create করার কান্ট্রি সিলেক্ট করুন:"
            textSize = 11.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = sansFont
            setPadding(0, 0, 0, (10 * d).toInt())
        })

        val dialog = AlertDialog.Builder(this)
            .setTitle("🌍 Meta Create Country (6 + Random)")
            .setView(container)
            .setNegativeButton("বন্ধ করুন", null)
            .create()

        for (chunk in META_JURISDICTION_OPTIONS.chunked(2)) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (8 * d).toInt() }
            }
            for ((idx, opt) in chunk.withIndex()) {
                val isSelected = current == opt.code
                row.addView(Button(this).apply {
                    text = "${opt.flag} ${opt.code} (${opt.name})"
                    textSize = 11.5f
                    setTypeface(monoFont, Typeface.BOLD)
                    stateListAnimator = null
                    elevation = 0f
                    isAllCaps = false
                    if (isSelected) {
                        setBackgroundResource(R.drawable.bg_btn_selected_emerald)
                        setTextColor(Color.parseColor("#041E15"))
                    } else {
                        setBackgroundResource(R.drawable.bg_input_surface)
                        setTextColor(Color.parseColor("#F1F5F9"))
                    }
                    layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f).apply {
                        if (idx == 0 && chunk.size > 1) marginEnd = (6 * d).toInt()
                    }
                    setOnClickListener {
                        prefs.edit().putString(KEY_META_JURISDICTION, opt.code).apply()
                        updateSummaryButtons()
                        dialog.dismiss()
                    }
                })
            }
            container.addView(row)
        }

        val isRand = current == JURISDICTION_RANDOM
        container.addView(Button(this).apply {
            text = "🎲 RANDOM (BD • UK • US • DE • DR • CA)"
            textSize = 12f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            if (isRand) {
                setBackgroundResource(R.drawable.bg_btn_selected_emerald)
                setTextColor(Color.parseColor("#041E15"))
            } else {
                setBackgroundResource(R.drawable.bg_btn_solid_violet)
                setTextColor(Color.parseColor("#FFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (46 * d).toInt()
            )
            setOnClickListener {
                prefs.edit().putString(KEY_META_JURISDICTION, JURISDICTION_RANDOM).apply()
                updateSummaryButtons()
                dialog.dismiss()
            }
        })
        dialog.show()
    }

    private fun showProxyDialog() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val saved = loadSavedProxyConfig()
        var testedCountryLabel = saved.lastCountry

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12171A"))
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        }

        fun makeInput(hintTxt: String, initial: String, type: Int): EditText = EditText(this).apply {
            hint = hintTxt
            setText(initial)
            setTextColor(Color.parseColor("#FFFFFF"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            textSize = 12.5f
            typeface = monoFont
            isSingleLine = true
            inputType = type
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (44 * d).toInt()
            ).apply { bottomMargin = (8 * d).toInt() }
        }

        val etHost = makeInput("Proxy Host (e.g. us.cliproxy.io)", saved.host, InputType.TYPE_CLASS_TEXT)
        val etPort = makeInput("Port (e.g. 3010)", if (saved.port > 0) saved.port.toString() else "", InputType.TYPE_CLASS_NUMBER)
        val etUser = makeInput("Username (Optional)", saved.user, InputType.TYPE_CLASS_TEXT)
        val etPass = makeInput("Password (Optional)", saved.pass, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)

        val tvTest = TextView(this).apply {
            text = if (saved.isValid() && saved.lastCountry.isNotEmpty()) {
                "💾 Saved Country: ${saved.lastCountry}"
            } else {
                "টেস্ট করতে TEST PROXY বাটনে চাপুন।"
            }
            textSize = 11.5f
            setTextColor(Color.parseColor(if (saved.isValid() && saved.lastCountry.isNotEmpty()) "#34D399" else "#94A3B8"))
            setBackgroundResource(R.drawable.bg_input_surface)
            typeface = monoFont
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }

        val btnTest = Button(this).apply {
            text = "🧪 TEST PROXY"
            textSize = 12.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_cobalt)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (44 * d).toInt()
            ).apply { bottomMargin = (8 * d).toInt() }
            setOnClickListener {
                val cfg = NewFacebookEngine.ProxyConfig(
                    host = etHost.text.toString().trim(),
                    port = etPort.text.toString().trim().toIntOrNull() ?: 0,
                    user = etUser.text.toString().trim(),
                    pass = etPass.text.toString().trim()
                )
                if (!cfg.isValid()) {
                    tvTest.text = "❌ সঠিক Host ও Port দিন!"
                    tvTest.setTextColor(Color.parseColor("#F87171"))
                    return@setOnClickListener
                }
                isEnabled = false
                text = "🔄 TESTING..."
                tvTest.text = "⏳ Proxy চেক হচ্ছে..."
                tvTest.setTextColor(Color.parseColor("#FBBF24"))
                Thread {
                    val res = NewFacebookEngine.testProxy(cfg)
                    ui.post {
                        if (isFinishing || isDestroyed) return@post
                        isEnabled = true
                        text = "🧪 TEST PROXY"
                        if (res.ok) {
                            testedCountryLabel = res.countryLabel
                            val cInfo = res.countryLabel.ifBlank { res.countryIso }
                            tvTest.text = "✅ $cInfo • IP: ${res.ip}"
                            tvTest.setTextColor(Color.parseColor("#34D399"))
                        } else {
                            tvTest.text = "❌ Proxy Fail: ${res.error}"
                            tvTest.setTextColor(Color.parseColor("#F87171"))
                        }
                    }
                }.start()
            }
        }

        box.addView(etHost)
        box.addView(etPort)
        box.addView(etUser)
        box.addView(etPass)
        box.addView(btnTest)
        box.addView(tvTest)

        AlertDialog.Builder(this)
            .setTitle("🌐 Proxy Set (TempMail ছাড়া কাজ করবে)")
            .setView(box)
            .setPositiveButton("💾 Save") { _, _ ->
                val h = etHost.text.toString().trim()
                val p = etPort.text.toString().trim().toIntOrNull() ?: 0
                if (h.isEmpty() || p <= 0) {
                    clearProxyConfig()
                } else {
                    saveProxyConfig(
                        NewFacebookEngine.ProxyConfig(
                            host = h,
                            port = p,
                            user = etUser.text.toString().trim(),
                            pass = etPass.text.toString().trim(),
                            lastCountry = testedCountryLabel
                        )
                    )
                }
            }
            .setNeutralButton("🧹 Proxy OFF") { _, _ -> clearProxyConfig() }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    // ==========================================
    // PARALLEL META CREATE PIPELINE (1..10 THREADS, AUTO COOKIE, NO 2FA)
    // ==========================================
    private fun startParallelMetaCreatePipeline() {
        if (!AdminControlManager.hasValidV165Access()) {
            refreshV165ApprovalUi()
            Toast.makeText(
                this,
                "7. META CREATE চালাতে অ্যাডমিনের বৈধ Email + Device ID অ্যাপ্রুভাল প্রয়োজন!",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        if (isCreatingBatch) {
            Toast.makeText(this, "ইতিমধ্যে তৈরি হচ্ছে, অনুগ্রহ করে অপেক্ষা করুন...", Toast.LENGTH_SHORT).show()
            return
        }

        if (isClonedStandalone && getSavedManualConfig().cookie.isBlank()) {
            Toast.makeText(this, "⚠️ Clone অ্যাপে আগে 🍪 Cookie সেট করুন!", Toast.LENGTH_SHORT).show()
            showManualCookieAndCurlDialog()
            return
        }

        val password = etPassword.text.toString().trim().ifEmpty { DEFAULT_PASSWORD }
        if (password.length < 6) {
            Toast.makeText(this, "কমপক্ষে ৬ অক্ষরের কাস্টম পাসওয়ার্ড দিন!", Toast.LENGTH_SHORT).show()
            return
        }

        val rawBatch = etBatchCount.text.toString().trim().toIntOrNull()
        if (rawBatch == null || rawBatch < MIN_BATCH || rawBatch > MAX_BATCH) {
            val clamped = (rawBatch ?: DEFAULT_BATCH).coerceIn(MIN_BATCH, MAX_BATCH)
            etBatchCount.setText(clamped.toString())
            Toast.makeText(this, "থ্রেড সংখ্যা Min 1 এবং Max 10 এর মধ্যে দিন!", Toast.LENGTH_SHORT).show()
            return
        }

        val remainingQuota = AdminControlManager.getRemainingV165Quota()
        if (!AdminControlManager.isCurrentUserAdmin() && rawBatch > remainingQuota) {
            if (remainingQuota > 0) {
                val allowedBatch = remainingQuota.coerceIn(MIN_BATCH, MAX_BATCH)
                etBatchCount.setText(allowedBatch.toString())
                Toast.makeText(
                    this,
                    "আপনার বাকি সফল অ্যাকাউন্ট লিমিট মাত্র $remainingQuota টি! Thread $allowedBatch বা তার কম দিয়ে Start করুন।",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                refreshV165ApprovalUi()
            }
            return
        }

        prefs.edit()
            .putString(KEY_PASSWORD, password)
            .putInt(KEY_BATCH_COUNT, rawBatch)
            .apply()

        val proxyCfg = loadSavedProxyConfig()
        stopRequested = false
        isCreatingBatch = true
        activeProxyLabel = ""
        releaseActiveProxyClient()
        destroyAllActiveRunnersSync()
        clearGlobalWebViewProxyOverrideSync()

        synchronized(successEmailsList) {
            successEmailsList.clear()
        }
        prefs.edit().putString(KEY_SUCCESS_EMAILS, "").apply()
        refreshOutputCard()
        refreshUiState()

        if (proxyCfg.isValid()) {
            tvStatusSummary.text = "⚡ Proxy কানেক্ট হচ্ছে (${proxyCfg.host}:${proxyCfg.port})..."
            tvStatusSummary.setTextColor(Color.parseColor("#FBBF24"))
            setTicker("🔌 Proxy কানেক্ট হচ্ছে...", "#FBBF24")

            val t = Thread {
                try {
                    val testRes = NewFacebookEngine.testProxy(proxyCfg)
                    val client = if (testRes.ok && !stopRequested) {
                        if (isClonedStandalone) {
                            val cp = CloneModeHelper.getOrCreateCloneDeviceProfile(
                                this@MetaCreate7Activity,
                                resolvePreferredCloneRegion(proxyCfg, testRes.countryIso)
                            )
                            if (cp != null) {
                                CloneModeHelper.buildCloneIsolatedOkHttpClient(proxyCfg, cp)
                            } else {
                                NewFacebookEngine.buildClient(null, proxyCfg)
                            }
                        } else {
                            NewFacebookEngine.buildClient(null, proxyCfg)
                        }
                    } else null
                    ui.post {
                        if (isFinishing || isDestroyed) {
                            client?.let { c ->
                                try {
                                    bgCleanupExecutor.execute {
                                        try { c.connectionPool.evictAll() } catch (_: Exception) {}
                                        try { c.dispatcher.executorService.shutdown() } catch (_: Exception) {}
                                    }
                                } catch (_: Exception) {}
                            }
                            return@post
                        }
                        if (!testRes.ok || stopRequested || client == null) {
                            isCreatingBatch = false
                            activeProxyLabel = ""
                            releaseActiveProxyClient()
                            val err = if (stopRequested) "Stopped" else testRes.error
                            tvStatusSummary.text = "❌ Proxy Connect Failed: $err"
                            tvStatusSummary.setTextColor(Color.parseColor("#F87171"))
                            setTicker("❌ Proxy কানেক্ট ব্যর্থ: $err", "#F87171")
                            refreshUiState()
                            return@post
                        }
                        var updCfg = proxyCfg
                        if (testRes.countryLabel.isNotEmpty() && testRes.countryLabel != proxyCfg.lastCountry) {
                            updCfg = proxyCfg.copy(lastCountry = testRes.countryLabel)
                            cachedProxyConfig = updCfg
                            prefs.edit().putString(KEY_PROXY_COUNTRY, testRes.countryLabel).apply()
                        }
                        val cloneProfile = if (isClonedStandalone) {
                            CloneModeHelper.getOrCreateCloneDeviceProfile(
                                this@MetaCreate7Activity,
                                resolvePreferredCloneRegion(updCfg, testRes.countryIso)
                            )
                        } else null
                        activeProxyLabel = testRes.countryLabel.ifEmpty { "${proxyCfg.host}:${proxyCfg.port}" }
                        activeProxyClient = client
                        updateSummaryButtons()
                        launchParallelCreateThreads(password, rawBatch, updCfg, client, cloneProfile)
                    }
                } catch (tr: Throwable) {
                    ui.post {
                        if (isFinishing || isDestroyed) return@post
                        isCreatingBatch = false
                        activeProxyLabel = ""
                        releaseActiveProxyClient()
                        tvStatusSummary.text = "❌ Proxy Error: ${tr.message}"
                        tvStatusSummary.setTextColor(Color.parseColor("#F87171"))
                        refreshUiState()
                    }
                }
            }
            activeCoordinatorThread = t
            t.start()
        } else {
            val cloneProfile = if (isClonedStandalone) {
                CloneModeHelper.getOrCreateCloneDeviceProfile(this, resolvePreferredCloneRegion(proxyCfg))
            } else null
            val isolatedClient = if (cloneProfile != null) {
                CloneModeHelper.buildCloneIsolatedOkHttpClient(null, cloneProfile).also {
                    activeProxyClient = it
                }
            } else null
            launchParallelCreateThreads(password, rawBatch, proxyCfg, isolatedClient, cloneProfile)
        }
    }

    private fun launchParallelCreateThreads(
        password: String,
        rawBatch: Int,
        proxyCfg: NewFacebookEngine.ProxyConfig,
        proxyClient: OkHttpClient?,
        cloneProfile: CloneModeHelper.CloneDeviceProfile? = null
    ) {
        if (stopRequested || isFinishing || isDestroyed) {
            isCreatingBatch = false
            activeProxyLabel = ""
            releaseActiveProxyClient()
            refreshUiState()
            return
        }

        val d = resources.displayMetrics.density
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val threadRegions = List(rawBatch) { resolveMetaJurisdictionForThread() }
        val emails = AtomicReferenceArray<String>(rawBatch)
        for (i in 0 until rawBatch) emails.set(i, "")
        val rowViews = mutableListOf<TextView>()

        val useManualCookie = isClonedStandalone
        val manualCfgSnapshot = if (useManualCookie) getSavedManualConfig() else null

        parallelRowsContainer.removeAllViews()
        parallelRowsContainer.visibility = View.VISIBLE

        for (i in 0 until rawBatch) {
            val tv = TextView(this).apply {
                text = if (useManualCookie) {
                    "⏳ [T${i + 1}•${threadRegions[i]}] Preparing Manual Cookie & TempMail..."
                } else {
                    "⏳ [T${i + 1}•${threadRegions[i]}] Preparing Auto-Cookie & TempMail..."
                }
                textSize = 10.5f
                typeface = monoFont
                setTextColor(Color.parseColor("#CBD5E1"))
                setBackgroundResource(R.drawable.bg_row_item)
                maxLines = 4
                ellipsize = TextUtils.TruncateAt.END
                setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (5 * d).toInt() }
                setOnClickListener {
                    val fullMsg = text?.toString().orEmpty()
                    if (fullMsg.isNotEmpty()) {
                        AlertDialog.Builder(this@MetaCreate7Activity)
                            .setTitle("Thread ${i + 1} Status")
                            .setMessage(fullMsg)
                            .setPositiveButton("Copy") { _, _ ->
                                copyTextToClipboard("MetaCreate7T${i + 1}", fullMsg, "✅ কপি হয়েছে!")
                            }
                            .setNegativeButton("বন্ধ করুন", null)
                            .show()
                    }
                }
            }
            rowViews.add(tv)
            parallelRowsContainer.addView(tv)
        }

        fun updateRow(index: Int, icon: String, detail: String, colorHex: String) {
            ui.post {
                if (isFinishing || isDestroyed) return@post
                if (index in rowViews.indices) {
                    val mailLabel = emails.get(index).takeIf { !it.isNullOrEmpty() } ?: "TempMail"
                    rowViews[index].text = "$icon [T${index + 1}•${threadRegions[index]}] $mailLabel\n   ↳ $detail"
                    rowViews[index].setTextColor(Color.parseColor(colorHex))
                }
            }
        }

        val createdCount = AtomicInteger(0)
        val finishedCount = AtomicInteger(0)

        fun refreshHeaderProgress() {
            val ok = createdCount.get()
            val fin = finishedCount.get()
            ui.post {
                if (isFinishing || isDestroyed) return@post
                tvStatusSummary.text = "⚡ Parallel Create ($rawBatch Threads): ✅ $ok Created • $fin/$rawBatch Done"
                tvStatusSummary.setTextColor(Color.parseColor(if (ok > 0) "#4ADE80" else "#38BDF8"))
                refreshOutputCard()
            }
        }

        refreshHeaderProgress()
        setTicker(
            if (useManualCookie) {
                "🚀 $rawBatch টি থ্রেড একসাথে চালু হয়েছে (Clear WebView → Random UA → Manual Cookie → OTP → Kadabra)..."
            } else {
                "🚀 $rawBatch টি থ্রেড একসাথে চালু হয়েছে (Clear WebView → Random UA → Auto Cookie → OTP → Kadabra)..."
            },
            "#38BDF8"
        )

        val multiProfileSupported = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        val hasQuotaCap = !AdminControlManager.isCurrentUserAdmin()
        val quotaTickets = AtomicInteger(if (hasQuotaCap) AdminControlManager.getRemainingV165Quota() else Int.MAX_VALUE)

        val coordinator = Thread {
            try {
                // Clean stale WebView state once before spawning concurrent threads
                val preCleanLatch = CountDownLatch(1)
                clearAllLeftoverWebViewDataBeforeStart {
                    preCleanLatch.countDown()
                }
                try {
                    preCleanLatch.await(3500L, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                }

                // Configure WebView Proxy Override ONCE for the entire parallel batch if enabled
                if (!stopRequested && proxyCfg.isValid() && WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                    val pLatch = CountDownLatch(1)
                    ui.post {
                        try {
                            val rule = "${proxyCfg.host}:${proxyCfg.port}"
                            val wkCfg = WebKitProxyConfig.Builder().addProxyRule(rule).build()
                            ProxyController.getInstance().setProxyOverride(
                                wkCfg,
                                { cmd -> bgCleanupExecutor.execute(cmd) },
                                {
                                    globalProxyOverridden = true
                                    pLatch.countDown()
                                }
                            )
                        } catch (_: Throwable) {
                            pLatch.countDown()
                        }
                    }
                    try {
                        pLatch.await(4000L, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                    }
                }

                val pool = Executors.newFixedThreadPool(rawBatch)
                val doneLatch = CountDownLatch(rawBatch)

                for (i in 0 until rawBatch) {
                    pool.execute {
                        var runner: V165Stage1WebViewRunner? = null
                        var acquiredSerialLock = false
                        try {
                            if (stopRequested || Thread.currentThread().isInterrupted) {
                                updateRow(i, "⏹", "Stopped", "#94A3B8")
                                return@execute
                            }

                            // Slight stagger so simultaneous WebView initialization stays smooth on Android
                            val cloneJitter = if (cloneProfile != null) {
                                val span = (cloneProfile.jitterMaxMs - cloneProfile.jitterMinMs).toInt().coerceAtLeast(1)
                                cloneProfile.jitterMinMs + secureRandom.nextInt(span)
                            } else 0L
                            if (i > 0 || cloneJitter > 0L) {
                                try {
                                    Thread.sleep(i * 350L + cloneJitter)
                                } catch (_: InterruptedException) {
                                    updateRow(i, "⏹", "Stopped", "#94A3B8")
                                    return@execute
                                }
                            }
                            if (stopRequested) {
                                updateRow(i, "⏹", "Stopped", "#94A3B8")
                                return@execute
                            }

                            updateRow(i, "📧", "Creating tempfastmail.com...", "#67E8F9")
                            val mailAcc = MetaCreator.createTempMailAccount(this@MetaCreate7Activity)
                            if (mailAcc == null) {
                                updateRow(i, "❌", "Temp Mail তৈরি ব্যর্থ!", "#F87171")
                                return@execute
                            }
                            val email = mailAcc.email
                            emails.set(i, email)
                            val regionCode = threadRegions[i]

                            if (stopRequested) {
                                updateRow(i, "⏹", "Stopped", "#94A3B8")
                                return@execute
                            }

                            val sess = if (useManualCookie && manualCfgSnapshot != null) {
                                MetaCreator.buildNumberMetaV165Session(
                                    manualCfgSnapshot,
                                    allowEmptyCookie = false,
                                    cloneProfile = cloneProfile
                                )
                            } else {
                                MetaCreator.buildNumberMetaV165Session(
                                    MetaCreator.NumberMetaV165Config(
                                        cookie = "",
                                        hasCustomCurl = false,
                                        cookieOverridden = false,
                                        customUserAgent = "",
                                        customSecChUa = ""
                                    ),
                                    allowEmptyCookie = true,
                                    cloneProfile = cloneProfile
                                )
                            }
                            if (sess == null) {
                                updateRow(i, "❌", "Session init failed!", "#F87171")
                                return@execute
                            }

                            val canUseWebViewStage1 = !proxyCfg.isValid() || WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)
                            if (canUseWebViewStage1) {
                                if (!multiProfileSupported) {
                                    singleProfileWebViewLock.acquire()
                                    acquiredSerialLock = true
                                    val cLatch = CountDownLatch(1)
                                    clearAllLeftoverWebViewDataBeforeStart { cLatch.countDown() }
                                    try {
                                        cLatch.await(3000L, TimeUnit.MILLISECONDS)
                                    } catch (_: InterruptedException) {
                                    }
                                }

                                val slotHost = hiddenSlotContainers[i]
                                runner = V165Stage1WebViewRunner(
                                    context = this@MetaCreate7Activity,
                                    ui = ui,
                                    bgCleanupExecutor = bgCleanupExecutor,
                                    hostContainer = slotHost,
                                    sess = sess,
                                    targetEmail = email,
                                    proxyCfg = proxyCfg,
                                    autoCollectCookie = !useManualCookie,
                                    manageProxyPerRunner = false,
                                    tabSlot = i,
                                    isStopped = { stopRequested || isFinishing || isDestroyed },
                                    onCookieCollected = if (useManualCookie) null else { freshCk -> saveAutoCollectedCookie(freshCk) },
                                    cloneProfile = cloneProfile
                                )
                                activeRunners.add(runner)

                                updateRow(
                                    i,
                                    "🌐",
                                    if (useManualCookie) "Clear WebView + Random UA + Manual Cookie..." else "Clear WebView + Random UA + Auto Cookie...",
                                    "#67E8F9"
                                )
                                val sendRes = runner.runSendCodeAndCaptureTokens(
                                    onStageUpdate = { msg -> updateRow(i, "📨", msg, "#67E8F9") }
                                )
                                if (stopRequested) {
                                    updateRow(i, "⏹", "Stopped", "#94A3B8")
                                    return@execute
                                }
                                if (!sendRes.ok) {
                                    updateRow(i, "❌", "Curl 1 Fail: ${sendRes.message}", "#F87171")
                                    return@execute
                                }

                                updateRow(i, "⏳", "Waiting 6-Digit OTP...", "#FBBF24")
                                try {
                                    Thread.sleep(3000L)
                                } catch (_: InterruptedException) {
                                    updateRow(i, "⏹", "Stopped", "#94A3B8")
                                    return@execute
                                }

                                var accountCreated = false
                                var failReason = ""
                                val triedCodes = mutableSetOf<String>()
                                val maxAttempts = 20

                                for (attempt in 1..maxAttempts) {
                                    if (stopRequested) break
                                    updateRow(i, "📩", "6-OTP Check ($attempt/$maxAttempts)...", "#67E8F9")
                                    val mailRes = MetaCreator.fetchMuseCreateOtpFromTempMail(
                                        this@MetaCreate7Activity,
                                        email,
                                        triedCodes
                                    )
                                    if (!mailRes.ok && mailRes.error.isNotEmpty()) {
                                        failReason = "Mail Error: ${mailRes.error}"
                                        updateRow(i, "📩", "OTP Check ($attempt/$maxAttempts • ${mailRes.error})", "#FBBF24")
                                    } else if (mailRes.ok && mailRes.loginOtp.isNotEmpty()) {
                                        val otp = mailRes.loginOtp
                                        triedCodes.add(otp)
                                        updateRow(i, "🔑", "Curl 2: Confirm OTP ($otp)...", "#38BDF8")
                                        val confRes = runner.runConfirmCode(otp, regionCode)
                                        if (confRes.ok) {
                                            updateRow(i, "⏳", "OTP Confirmed — Kadabra Register...", "#38BDF8")
                                            try {
                                                Thread.sleep(1400L + secureRandom.nextInt(800))
                                            } catch (_: InterruptedException) {
                                                break
                                            }
                                            if (stopRequested) break

                                            // Reserve quota slot if non-admin
                                            if (hasQuotaCap && quotaTickets.decrementAndGet() < 0) {
                                                updateRow(i, "⛔", "V165 Quota Limit Reached!", "#FBBF24")
                                                break
                                            }

                                            updateRow(i, "📝", "Curl 3: Kadabra Save Credentials...", "#38BDF8")
                                            val regRes = runner.runKadabraRegister(regionCode, password)
                                            if (regRes.ok) {
                                                accountCreated = true
                                                createdCount.incrementAndGet()
                                                synchronized(successEmailsList) {
                                                    if (!successEmailsList.contains(email)) {
                                                        successEmailsList.add(email)
                                                    }
                                                    prefs.edit()
                                                        .putString(KEY_SUCCESS_EMAILS, successEmailsList.joinToString("\n"))
                                                        .apply()
                                                }
                                                AdminControlManager.consumeV165SuccessSlot(this@MetaCreate7Activity) {
                                                    ui.post {
                                                        if (!isFinishing && !isDestroyed) refreshV165ApprovalUi()
                                                    }
                                                }
                                                updateRow(i, "🎉", "CREATED ($otp) • Email Saved!", "#4ADE80")
                                                refreshHeaderProgress()
                                                break
                                            } else {
                                                if (hasQuotaCap) quotaTickets.incrementAndGet()
                                                failReason = "Curl 3 Register Fail: ${regRes.message}"
                                                updateRow(i, "❌", failReason, "#F87171")
                                                break
                                            }
                                        } else {
                                            val low = confRes.message.lowercase(Locale.US)
                                            val isFatal = low.contains("http 403") ||
                                                low.contains("http 401") ||
                                                low.contains("http 500") ||
                                                low.contains("registrationblocked") ||
                                                low.contains("registrationdisabled") ||
                                                low.contains("authflowexpired") ||
                                                low.contains("toomanyattempts")
                                            if (isFatal) {
                                                failReason = "Curl 2 Confirm Fail: ${confRes.message}"
                                                updateRow(i, "❌", failReason, "#F87171")
                                                break
                                            }
                                            failReason = "Confirm Retry (${confRes.message})"
                                            updateRow(i, "⚠️", failReason, "#FBBF24")
                                        }
                                    }
                                    if (attempt < maxAttempts && !stopRequested) {
                                        try {
                                            Thread.sleep(2800L)
                                        } catch (_: InterruptedException) {
                                            break
                                        }
                                    }
                                }
                                if (!accountCreated && !stopRequested && failReason.isEmpty()) {
                                    updateRow(i, "❌", "Create Failed (No 6-Digit OTP)", "#F87171")
                                }
                            } else {
                                // HTTP fallback when device lacks WebView PROXY_OVERRIDE with active proxy
                                updateRow(
                                    i,
                                    "🔄",
                                    if (useManualCookie) "Syncing Manual Cookie Session (HTTP)..." else "Auto Collecting Fresh Cookie (HTTP)...",
                                    "#67E8F9"
                                )
                                val syncOk = MetaCreator.syncV165SessionWithManualCookie(sess, proxyClient)
                                if (!useManualCookie && syncOk && sess.cookieStr.isNotBlank()) {
                                    saveAutoCollectedCookie(sess.cookieStr)
                                }
                                if (!syncOk) {
                                    updateRow(i, "❌", "Session Sync Fail!", "#F87171")
                                    return@execute
                                }
                                updateRow(i, "📨", "Curl 1: Send 6-OTP [$regionCode]...", "#67E8F9")
                                val sendRes = MetaCreator.v165SendCode(sess, email, proxyClient)
                                if (!sendRes.ok) {
                                    updateRow(i, "❌", "Curl 1 Fail: ${sendRes.message}", "#F87171")
                                    return@execute
                                }
                                Thread.sleep(3000L)
                                val triedCodes = mutableSetOf<String>()
                                var created = false
                                var failReason = ""
                                for (attempt in 1..20) {
                                    if (stopRequested) break
                                    updateRow(i, "📩", "6-OTP Check ($attempt/20)...", "#67E8F9")
                                    val mailRes = MetaCreator.fetchMuseCreateOtpFromTempMail(this@MetaCreate7Activity, email, triedCodes)
                                    if (mailRes.ok && mailRes.loginOtp.isNotEmpty()) {
                                        val otp = mailRes.loginOtp
                                        triedCodes.add(otp)
                                        val confRes = MetaCreator.v165ConfirmCode(sess, email, otp, regionCode, proxyClient)
                                        if (confRes.ok) {
                                            Thread.sleep(1400L + secureRandom.nextInt(800))
                                            if (hasQuotaCap && quotaTickets.decrementAndGet() < 0) {
                                                updateRow(i, "⛔", "V165 Quota Limit Reached!", "#FBBF24")
                                                break
                                            }
                                            val regRes = MetaCreator.v165KadabraRegister(sess, email, regionCode, password, proxyClient)
                                            if (regRes.ok) {
                                                created = true
                                                createdCount.incrementAndGet()
                                                synchronized(successEmailsList) {
                                                    if (!successEmailsList.contains(email)) successEmailsList.add(email)
                                                    prefs.edit().putString(KEY_SUCCESS_EMAILS, successEmailsList.joinToString("\n")).apply()
                                                }
                                                AdminControlManager.consumeV165SuccessSlot(this@MetaCreate7Activity) {
                                                    ui.post { if (!isFinishing && !isDestroyed) refreshV165ApprovalUi() }
                                                }
                                                updateRow(i, "🎉", "CREATED ($otp) • Email Saved!", "#4ADE80")
                                                refreshHeaderProgress()
                                                break
                                            } else {
                                                if (hasQuotaCap) quotaTickets.incrementAndGet()
                                                failReason = "Curl 3 Fail: ${regRes.message}"
                                                updateRow(i, "❌", failReason, "#F87171")
                                                break
                                            }
                                        } else {
                                            failReason = "Curl 2 Fail: ${confRes.message}"
                                            updateRow(i, "⚠️", failReason, "#FBBF24")
                                        }
                                    }
                                    if (attempt < 20 && !stopRequested) Thread.sleep(2800L)
                                }
                                if (!created && !stopRequested && failReason.isEmpty()) {
                                    updateRow(i, "❌", "Create Failed", "#F87171")
                                }
                            }
                        } catch (_: InterruptedException) {
                            updateRow(i, "⏹", "Stopped", "#94A3B8")
                        } catch (t: Throwable) {
                            updateRow(i, "❌", "Error: ${t.message ?: "Unknown"}", "#F87171")
                        } finally {
                            runner?.let {
                                activeRunners.remove(it)
                                it.destroySync()
                            }
                            if (acquiredSerialLock) {
                                try {
                                    singleProfileWebViewLock.release()
                                } catch (_: Exception) {
                                }
                            }
                            finishedCount.incrementAndGet()
                            refreshHeaderProgress()
                            doneLatch.countDown()
                        }
                    }
                }

                while (!stopRequested) {
                    if (doneLatch.await(300L, TimeUnit.MILLISECONDS)) break
                }
                if (stopRequested) {
                    pool.shutdownNow()
                } else {
                    pool.shutdown()
                }
                try {
                    doneLatch.await(3500L, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                }
            } finally {
                clearGlobalWebViewProxyOverrideSync()
                activeProxyLabel = ""
                releaseActiveProxyClient()
                val postClean = CountDownLatch(1)
                clearAllLeftoverWebViewDataBeforeStart { postClean.countDown() }
                try {
                    postClean.await(2500L, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                }

                ui.post {
                    if (isFinishing || isDestroyed) return@post
                    isCreatingBatch = false
                    activeCoordinatorThread = null
                    refreshUiState()
                    refreshOutputCard()
                    refreshV165ApprovalUi()

                    val finalEmails = synchronized(successEmailsList) { successEmailsList.toList() }
                    if (stopRequested) {
                        tvStatusSummary.text = "⏹ Stopped • Created ${finalEmails.size}/$rawBatch"
                        tvStatusSummary.setTextColor(Color.parseColor("#FBBF24"))
                        setTicker("⏹ প্রসেস থামানো হয়েছে।", "#FBBF24")
                    } else if (finalEmails.isNotEmpty()) {
                        tvStatusSummary.text = "🎉 Complete! Created ${finalEmails.size}/$rawBatch Meta Accounts (Email Only)"
                        tvStatusSummary.setTextColor(Color.parseColor("#4ADE80"))
                        val joined = finalEmails.joinToString("\n")
                        copyTextToClipboard(
                            "MetaCreate7Emails",
                            joined,
                            "🎉 ${finalEmails.size}টি সফল ইমেইল অটো Copy হয়েছে!"
                        )
                        setTicker("🎉 ${finalEmails.size}টি অ্যাকাউন্ট তৈরি সম্পন্ন! শুধু ইমেইলগুলো লাইন-বাই-লাইন কপি হয়েছে।", "#4ADE80")
                    } else {
                        tvStatusSummary.text = "❌ 0/$rawBatch টি অ্যাকাউন্ট তৈরি হয়েছে"
                        tvStatusSummary.setTextColor(Color.parseColor("#F87171"))
                        setTicker("❌ কোনো অ্যাকাউন্ট তৈরি হয়নি। আবার চেষ্টা করুন।", "#F87171")
                    }
                }
            }
        }
        activeCoordinatorThread = coordinator
        coordinator.start()
    }

    private fun stopBatchExecution() {
        stopRequested = true
        isCreatingBatch = false
        try {
            activeCoordinatorThread?.interrupt()
        } catch (_: Exception) {
        }
        destroyAllActiveRunnersSync()
        clearGlobalWebViewProxyOverrideSync()
        activeProxyLabel = ""
        releaseActiveProxyClient()
        setTicker("⏹ সব থ্রেড থামানো হচ্ছে...", "#FBBF24")
        refreshUiState()
    }

    private fun destroyAllActiveRunnersSync() {
        val copy = synchronized(activeRunners) {
            val l = activeRunners.toList()
            activeRunners.clear()
            l
        }
        for (r in copy) {
            try {
                r.destroySync()
            } catch (_: Exception) {
            }
        }
    }

    private fun clearGlobalWebViewProxyOverrideSync() {
        if (!globalProxyOverridden || !WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            globalProxyOverridden = false
            return
        }
        val latch = CountDownLatch(1)
        ui.post {
            try {
                ProxyController.getInstance().clearProxyOverride(
                    { cmd -> bgCleanupExecutor.execute(cmd) },
                    {
                        globalProxyOverridden = false
                        latch.countDown()
                    }
                )
            } catch (_: Throwable) {
                globalProxyOverridden = false
                latch.countDown()
            }
        }
        try {
            latch.await(2000L, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
        }
    }

    private fun clearAllLeftoverWebViewDataBeforeStart(onComplete: () -> Unit) {
        ui.post {
            if (isFinishing || isDestroyed) {
                onComplete()
                return@post
            }
            try {
                WebStorage.getInstance().deleteAllData()
                WebViewDatabase.getInstance(applicationContext).clearFormData()
                @Suppress("DEPRECATION")
                WebViewDatabase.getInstance(applicationContext).clearHttpAuthUsernamePassword()
            } catch (_: Exception) {
            }
            val cm = CookieManager.getInstance()
            V165WebViewShared.expireRemainingMetaCookies(cm)
            cm.removeSessionCookies(null)
            cm.removeAllCookies {
                if (isFinishing || isDestroyed) {
                    onComplete()
                    return@removeAllCookies
                }
                V165WebViewShared.expireRemainingMetaCookies(cm)
                cm.flush()
                V165WebViewShared.deleteIncogProfiles(V165WebViewShared.INCOG_PROFILE_PREFIX)
                V165WebViewShared.deleteIncogProfiles(INCOG_PREFIX)
                V165WebViewShared.clearWebViewCacheDirsOnly(applicationContext, bgCleanupExecutor, V165WebViewShared.INCOG_PROFILE_PREFIX)
                V165WebViewShared.clearWebViewCacheDirsOnly(applicationContext, bgCleanupExecutor, INCOG_PREFIX)
                ui.postDelayed({
                    if (!isFinishing && !isDestroyed) onComplete()
                }, 140L)
            }
        }
    }

    private fun copyTextToClipboard(label: String, text: String, toastMsg: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(this, toastMsg, Toast.LENGTH_SHORT).show()
    }

    // ==========================================
    // CLONE-ONLY ISOLATED WEBVIEW BROWSER
    // ==========================================
    private fun switchCloneTab(showWebView: Boolean) {
        if (!isClonedStandalone) return
        isWebViewTabActive = showWebView
        if (showWebView) {
            mainCreateScroll.visibility = View.GONE
            cloneBrowserPanel.visibility = View.VISIBLE
            btnTabMetaCreate.setBackgroundResource(R.drawable.bg_btn_unselected)
            btnTabMetaCreate.setTextColor(Color.parseColor("#CBD5E1"))
            btnTabCloneWebView.setBackgroundResource(R.drawable.bg_btn_solid_blue)
            btnTabCloneWebView.setTextColor(Color.parseColor("#FFFFFF"))
            ensureCloneBrowserWebViewInitialized(loadHomeIfBlank = true)
        } else {
            cloneBrowserPanel.visibility = View.GONE
            mainCreateScroll.visibility = View.VISIBLE
            btnTabMetaCreate.setBackgroundResource(R.drawable.bg_btn_solid_blue)
            btnTabMetaCreate.setTextColor(Color.parseColor("#FFFFFF"))
            btnTabCloneWebView.setBackgroundResource(R.drawable.bg_btn_unselected)
            btnTabCloneWebView.setTextColor(Color.parseColor("#CBD5E1"))
            hideKeyboard(etCloneBrowserUrl)
        }
    }

    private fun hideKeyboard(view: View) {
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(view.windowToken, 0)
        } catch (_: Exception) {
        }
    }

    private fun resolveSearchOrUrl(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return "https://www.google.com"
        val low = trimmed.lowercase(Locale.US)
        if (low.startsWith("http://") || low.startsWith("https://")) {
            return trimmed
        }
        val hasSpace = trimmed.any { it.isWhitespace() }
        val hasDot = trimmed.contains('.')
        if (hasSpace || !hasDot) {
            val encoded = try {
                URLEncoder.encode(trimmed, "UTF-8")
            } catch (_: Exception) {
                Uri.encode(trimmed)
            }
            return "https://www.google.com/search?q=$encoded"
        }
        return "https://$trimmed"
    }

    private fun cloneBrowserCookieManager(wv: WebView? = cloneBrowserWebView): CookieManager {
        if (wv != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                return WebViewCompat.getProfile(wv).cookieManager
            } catch (_: Throwable) {
            }
        }
        return CookieManager.getInstance()
    }

    private fun cloneBrowserWebStorage(wv: WebView? = cloneBrowserWebView): WebStorage {
        if (wv != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                return WebViewCompat.getProfile(wv).webStorage
            } catch (_: Throwable) {
            }
        }
        return WebStorage.getInstance()
    }

    private fun ensureCloneBrowserWebViewInitialized(loadHomeIfBlank: Boolean = false): WebView? {
        if (!isClonedStandalone) return null
        cloneBrowserWebView?.let { existing ->
            if (loadHomeIfBlank && (existing.url.isNullOrBlank() || existing.url == "about:blank")) {
                loadUrlInCloneBrowser("https://www.google.com")
            }
            return existing
        }

        val cp = CloneModeHelper.getOrCreateCloneDeviceProfile(this, resolvePreferredCloneRegion())
        val sessionProfile = V165WebViewShared.createRandomIncognitoProfile(
            tabSlot = 99,
            overrideUserAgent = cp?.userAgent,
            prefix = "clone_browser_",
            cloneProfile = cp
        )
        val stealthJs = V165WebViewShared.buildIncognitoStealthJs(sessionProfile, cp)

        val wv = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0D1214"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            val profName = "clone_browser_${cp?.identityTag ?: "default"}"
            try {
                ProfileStore.getInstance().getOrCreateProfile(profName)
                WebViewCompat.setProfile(wv, profName)
                cloneBrowserProfileName = profName
            } catch (_: Throwable) {
                cloneBrowserProfileName = null
            }
        }

        val cm = cloneBrowserCookieManager(wv)
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setGeolocationEnabled(false)
            userAgentString = sessionProfile.userAgent
            @Suppress("DEPRECATION")
            saveFormData = false
            @Suppress("DEPRECATION")
            setSavePassword(false)
            if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                WebSettingsCompat.setRequestedWithHeaderOriginAllowList(this, emptySet())
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ATTRIBUTION_REGISTRATION_BEHAVIOR)) {
                WebSettingsCompat.setAttributionRegistrationBehavior(
                    this,
                    WebSettingsCompat.ATTRIBUTION_BEHAVIOR_DISABLED
                )
            }
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            try {
                WebViewCompat.addDocumentStartJavaScript(wv, stealthJs, setOf("*"))
            } catch (_: Throwable) {
            }
        }

        webFileChooser.enableUploadSettings(wv)
        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                if (!::pbCloneBrowser.isInitialized) return
                if (newProgress in 1..99) {
                    pbCloneBrowser.visibility = View.VISIBLE
                    pbCloneBrowser.progress = newProgress
                } else {
                    pbCloneBrowser.visibility = View.GONE
                }
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                super.onReceivedTitle(view, title)
                val curUrl = view?.url.orEmpty()
                if (curUrl.isNotBlank() && curUrl != "about:blank" && ::tvCloneBrowserStatus.isInitialized) {
                    val tag = cp?.let { "${it.displayName} #${it.identityTag}" } ?: "Isolated"
                    tvCloneBrowserStatus.text = "🌐 [$tag] ${title?.take(28).orEmpty()} • $curUrl"
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean = webFileChooser.handleShowFileChooser(filePathCallback, fileChooserParams)
        }

        wv.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (url != null && url != "about:blank" &&
                    AntiCaptureShield.isCaptureEnvironmentActive(allowExplicitUserProxy = true)
                ) {
                    view?.stopLoading()
                    AntiCaptureShield.triggerDecoyOnly()
                    return
                }
                if (!url.isNullOrBlank() && url != "about:blank") {
                    if (::etCloneBrowserUrl.isInitialized && !etCloneBrowserUrl.hasFocus()) {
                        etCloneBrowserUrl.setText(url)
                    }
                    if (::tvCloneBrowserStatus.isInitialized) {
                        tvCloneBrowserStatus.text = "⏳ Loading: $url"
                    }
                }
                view?.evaluateJavascript(stealthJs, null)
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val u = request?.url?.toString() ?: return false
                val low = u.lowercase(Locale.US)
                return !(low.startsWith("http://") || low.startsWith("https://") || low == "about:blank")
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (!url.isNullOrBlank() && url != "about:blank" && ::etCloneBrowserUrl.isInitialized && !etCloneBrowserUrl.hasFocus()) {
                    etCloneBrowserUrl.setText(url)
                }
                view?.evaluateJavascript(stealthJs, null)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                view?.evaluateJavascript(stealthJs, null)
                if (::pbCloneBrowser.isInitialized) pbCloneBrowser.visibility = View.GONE
                val u = url.orEmpty()
                if (u.isNotBlank() && u != "about:blank") {
                    if (::etCloneBrowserUrl.isInitialized && !etCloneBrowserUrl.hasFocus()) {
                        etCloneBrowserUrl.setText(u)
                    }
                    if (::tvCloneBrowserStatus.isInitialized) {
                        val tag = cp?.let { "${it.displayName} #${it.identityTag}" } ?: "Isolated"
                        tvCloneBrowserStatus.text = "✅ [$tag] $u"
                    }
                }
            }

            override fun onReceivedHttpAuthRequest(
                view: WebView?,
                handler: HttpAuthHandler?,
                host: String?,
                realm: String?
            ) {
                val proxyCfg = loadSavedProxyConfig()
                if (proxyCfg.isValid() && proxyCfg.user.isNotEmpty()) {
                    handler?.proceed(proxyCfg.user, proxyCfg.pass)
                } else {
                    super.onReceivedHttpAuthRequest(view, handler, host, realm)
                }
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                handler?.cancel()
                AntiCaptureShield.triggerDecoyOnly()
            }
        }

        cloneBrowserContainer.removeAllViews()
        cloneBrowserContainer.addView(wv)
        cloneBrowserWebView = wv

        if (loadHomeIfBlank) {
            loadUrlInCloneBrowser("https://www.google.com")
        }
        return wv
    }

    private fun loadUrlInCloneBrowser(targetUrl: String) {
        val cp = CloneModeHelper.getOrCreateCloneDeviceProfile(this, resolvePreferredCloneRegion())
        val headers = V165WebViewShared.buildViaBrowserHeaders(cp)
        val wv = ensureCloneBrowserWebViewInitialized(loadHomeIfBlank = false) ?: return
        val proxyCfg = loadSavedProxyConfig()
        if (!isCreatingBatch && proxyCfg.isValid() && WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            try {
                val rule = "${proxyCfg.host}:${proxyCfg.port}"
                val wkCfg = WebKitProxyConfig.Builder().addProxyRule(rule).build()
                ProxyController.getInstance().setProxyOverride(
                    wkCfg,
                    { cmd -> bgCleanupExecutor.execute(cmd) },
                    {
                        globalProxyOverridden = true
                        ui.post {
                            if (!isFinishing && !isDestroyed && cloneBrowserWebView === wv) {
                                wv.loadUrl(targetUrl, headers)
                            }
                        }
                    }
                )
                return
            } catch (_: Throwable) {
            }
        }
        wv.loadUrl(targetUrl, headers)
    }

    private fun navigateCloneBrowserFromInput() {
        if (!isClonedStandalone) return
        val raw = etCloneBrowserUrl.text?.toString().orEmpty()
        val resolved = resolveSearchOrUrl(raw)
        etCloneBrowserUrl.setText(resolved)
        etCloneBrowserUrl.clearFocus()
        hideKeyboard(etCloneBrowserUrl)
        loadUrlInCloneBrowser(resolved)
    }

    private fun reloadCloneBrowserPage() {
        val wv = cloneBrowserWebView
        if (wv == null) {
            navigateCloneBrowserFromInput()
            return
        }
        val cur = wv.url.orEmpty()
        if (cur.isBlank() || cur == "about:blank") {
            val typed = etCloneBrowserUrl.text?.toString().orEmpty().trim()
            loadUrlInCloneBrowser(if (typed.isNotEmpty()) resolveSearchOrUrl(typed) else "https://www.google.com")
        } else {
            wv.reload()
            Toast.makeText(this, "↻ পেজ রিলোড হচ্ছে...", Toast.LENGTH_SHORT).show()
        }
    }

    private fun copyCloneBrowserCookies() {
        val wv = cloneBrowserWebView
        if (wv == null) {
            Toast.makeText(this, "⚠️ আগে কোনো ওয়েবসাইট ওপেন করুন!", Toast.LENGTH_SHORT).show()
            return
        }
        val cm = cloneBrowserCookieManager(wv)
        try {
            cm.flush()
        } catch (_: Exception) {
        }
        val curUrl = wv.url.orEmpty().ifBlank { etCloneBrowserUrl.text?.toString().orEmpty() }
        val urls = linkedSetOf<String>()
        if (curUrl.startsWith("http://", ignoreCase = true) || curUrl.startsWith("https://", ignoreCase = true)) {
            urls.add(curUrl)
            try {
                val u = Uri.parse(curUrl)
                val scheme = u.scheme ?: "https"
                val host = u.host.orEmpty()
                if (host.isNotBlank()) {
                    urls.add("$scheme://$host")
                    val lowHost = host.lowercase(Locale.US)
                    if (lowHost.contains("meta.com")) {
                        urls.add("https://auth.meta.com")
                        urls.add("https://www.meta.com")
                        urls.add("https://accountscenter.meta.com")
                    }
                    if (lowHost.contains("facebook.com")) {
                        urls.add("https://m.facebook.com")
                        urls.add("https://www.facebook.com")
                    }
                    if (lowHost.contains("instagram.com")) {
                        urls.add("https://www.instagram.com")
                        urls.add("https://i.instagram.com")
                    }
                }
            } catch (_: Exception) {
            }
        }
        if (urls.isEmpty()) {
            Toast.makeText(this, "⚠️ কোনো ওয়েবসাইট লোড করা নেই!", Toast.LENGTH_SHORT).show()
            return
        }

        val merged = LinkedHashMap<String, String>()
        for (target in urls) {
            val rawCk = try {
                cm.getCookie(target).orEmpty()
            } catch (_: Exception) {
                ""
            }
            for (part in rawCk.split(";")) {
                val p = part.trim()
                val eq = p.indexOf('=')
                if (eq > 0) {
                    val k = p.substring(0, eq).trim()
                    val v = p.substring(eq + 1).trim()
                    if (k.isNotEmpty() && v.isNotEmpty() && !v.equals("deleted", ignoreCase = true)) {
                        merged[k] = v
                    }
                }
            }
        }
        if (merged.isEmpty()) {
            Toast.makeText(this, "⚠️ এই ওয়েবসাইটে কোনো Cookie পাওয়া যায়নি!", Toast.LENGTH_SHORT).show()
            return
        }
        val cookieStr = merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
        copyTextToClipboard(
            "CloneBrowserCookies",
            cookieStr,
            "🍪 ${merged.size} টি Cookie কপি হয়েছে!"
        )
    }

    private fun clearCloneBrowserData() {
        val wv = cloneBrowserWebView
        val cm = cloneBrowserCookieManager(wv)
        val ws = cloneBrowserWebStorage(wv)
        try {
            ws.deleteAllData()
        } catch (_: Throwable) {
        }
        try {
            V165WebViewShared.expireRemainingMetaCookies(cm)
            cm.removeSessionCookies(null)
            cm.removeAllCookies {
                try {
                    cm.flush()
                } catch (_: Exception) {
                }
            }
        } catch (_: Throwable) {
        }
        try {
            WebViewDatabase.getInstance(applicationContext).clearFormData()
            @Suppress("DEPRECATION")
            WebViewDatabase.getInstance(applicationContext).clearHttpAuthUsernamePassword()
        } catch (_: Exception) {
        }
        if (wv != null) {
            try {
                wv.stopLoading()
                wv.clearCache(true)
                wv.clearFormData()
                wv.clearHistory()
                wv.loadUrl("about:blank")
            } catch (_: Exception) {
            }
        }
        etCloneBrowserUrl.setText("")
        tvCloneBrowserStatus.text = "🧹 WebView ডাটা, ক্যাশ ও Cookie ক্লিয়ার হয়েছে!"
        Toast.makeText(this, "🧹 সব WebView Data ও Cookie ক্লিয়ার হয়েছে!", Toast.LENGTH_SHORT).show()
    }

    private fun destroyCloneBrowserWebViewSync() {
        val wv = cloneBrowserWebView ?: return
        cloneBrowserWebView = null
        val pName = cloneBrowserProfileName
        cloneBrowserProfileName = null
        val latch = CountDownLatch(1)
        ui.post {
            try {
                val cm = cloneBrowserCookieManager(wv)
                val ws = cloneBrowserWebStorage(wv)
                ws.deleteAllData()
                cm.removeSessionCookies(null)
                cm.removeAllCookies(null)
                cm.flush()
            } catch (_: Throwable) {
            }
            try {
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.clearCache(true)
                wv.clearFormData()
                wv.clearHistory()
                if (::cloneBrowserContainer.isInitialized) {
                    cloneBrowserContainer.removeAllViews()
                }
                wv.destroy()
            } catch (_: Exception) {
            }
            if (pName != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                try {
                    ProfileStore.getInstance().deleteProfile(pName)
                } catch (_: Throwable) {
                }
            }
            latch.countDown()
        }
        try {
            latch.await(2000L, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
        }
    }

    private fun showViewAllOtpDialog() {
        val currentEmails = synchronized(successEmailsList) { successEmailsList.toList() }
        if (currentEmails.isEmpty()) {
            Toast.makeText(this, "⚠️ এই ব্যাচে কোনো সফল অ্যাকাউন্ট ইমেইল নেই!", Toast.LENGTH_SHORT).show()
            return
        }

        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        val d = resources.displayMetrics.density
        val dialogLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F172A"))
            setPadding((16 * d).toInt(), (16 * d).toInt(), (16 * d).toInt(), (16 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val titleView = TextView(this).apply {
            text = "📥 All Batch OTPs (${currentEmails.size} Accounts)"
            textSize = 16f
            setTextColor(Color.parseColor("#38BDF8"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * d).toInt() }
        }
        dialogLayout.addView(titleView)

        val scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (450 * d).toInt()
            )
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        scrollView.addView(container)
        dialogLayout.addView(scrollView)

        val dialog = AlertDialog.Builder(this)
            .setView(dialogLayout)
            .create()

        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val loadAllOtps = {
            container.removeAllViews()
            for ((idx, email) in currentEmails.withIndex()) {
                val emailCard = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.bg_input_surface)
                    setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = (10 * d).toInt() }
                }

                val emailHeader = TextView(this).apply {
                    text = "👤 [${idx + 1}] $email"
                    textSize = 13f
                    setTextColor(Color.parseColor("#E2E8F0"))
                    setTypeface(sansFont, Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = (6 * d).toInt() }
                }
                emailCard.addView(emailHeader)

                val statusTv = TextView(this).apply {
                    text = "⏳ Fetching messages & OTP..."
                    textSize = 12f
                    setTextColor(Color.parseColor("#FBBF24"))
                    setTypeface(sansFont, Typeface.NORMAL)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                }
                emailCard.addView(statusTv)
                container.addView(emailCard)

                // Background fetch
                Thread {
                    val (messages, err) = MetaCreator.fetchRawTempMailMessages(this@MetaCreate7Activity, email)
                    runOnUiThread {
                        if (messages == null) {
                            statusTv.text = "❌ Error: $err"
                            statusTv.setTextColor(Color.parseColor("#FDA4AF"))
                        } else if (messages.length() == 0) {
                            statusTv.text = "📭 Inbox empty (No incoming SMS/OTP yet)"
                            statusTv.setTextColor(Color.parseColor("#94A3B8"))
                        } else {
                            statusTv.visibility = View.GONE
                            val total = messages.length()
                            for (mIdx in 0 until total) {
                                val item = messages.optJSONObject(mIdx) ?: continue
                                val subj = item.optString("subject", "No Subject")
                                val codeExt = item.optString("code_extracted", item.optString("code", "")).trim()
                                val body = item.optString("body_text", item.optString("text", item.optString("snippet", "")))

                                val msgBox = LinearLayout(this@MetaCreate7Activity).apply {
                                    orientation = LinearLayout.VERTICAL
                                    setBackgroundResource(R.drawable.bg_input_surface)
                                    setPadding((8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
                                    layoutParams = LinearLayout.LayoutParams(
                                        LinearLayout.LayoutParams.MATCH_PARENT,
                                        LinearLayout.LayoutParams.WRAP_CONTENT
                                    ).apply { topMargin = (6 * d).toInt() }
                                }

                                val subjTv = TextView(this@MetaCreate7Activity).apply {
                                    text = "📧 Subject: $subj"
                                    textSize = 12f
                                    setTextColor(Color.parseColor("#38BDF8"))
                                    setTypeface(sansFont, Typeface.BOLD)
                                }
                                msgBox.addView(subjTv)

                                if (codeExt.isNotEmpty()) {
                                    val codeTv = TextView(this@MetaCreate7Activity).apply {
                                        text = "🔑 OTP Code: $codeExt"
                                        textSize = 13f
                                        setTextColor(Color.parseColor("#34D399"))
                                        setTypeface(sansFont, Typeface.BOLD)
                                    }
                                    msgBox.addView(codeTv)
                                }

                                val bodyTv = TextView(this@MetaCreate7Activity).apply {
                                    text = "💬 Message: ${if (body.length > 200) body.substring(0, 200) + "..." else body}"
                                    textSize = 11f
                                    setTextColor(Color.parseColor("#CBD5E1"))
                                }
                                msgBox.addView(bodyTv)

                                emailCard.addView(msgBox)
                            }
                        }
                    }
                }.start()
            }
        }

        loadAllOtps()

        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (10 * d).toInt() }
        }

        val btnRefresh = Button(this).apply {
            text = "🔄 Refresh All"
            textSize = 12f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener {
                loadAllOtps()
                Toast.makeText(this@MetaCreate7Activity, "🔄 রিফ্রেশ করা হচ্ছে...", Toast.LENGTH_SHORT).show()
            }
        }
        bottomRow.addView(btnRefresh)

        val btnClose = Button(this).apply {
            text = "❌ Close"
            textSize = 12f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_btn_rose_soft)
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f)
            setOnClickListener { dialog.dismiss() }
        }
        bottomRow.addView(btnClose)

        dialogLayout.addView(bottomRow)
        dialog.show()
    }
}
