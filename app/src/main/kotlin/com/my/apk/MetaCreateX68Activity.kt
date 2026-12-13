package com.my.apk

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.http.SslError
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.HttpAuthHandler
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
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
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Collections
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicReferenceArray

class MetaCreateX68Activity : AppCompatActivity() {

    data class MetaJurisdictionOption(
        val code: String,
        val flag: String,
        val name: String
    )

    companion object {
        private const val PREFS_NAME = "meta_create_x68_prefs"
        private const val KEY_STORAGE_JSON = "ext_storage_json"
        private const val KEY_MUSE_COOKIE = "saved_platform_muse_cookie"
        private const val KEY_COOKIE_MODE = "saved_cookie_mode"
        private const val KEY_MANUAL_COOKIE_V1 = "saved_manual_muse_cookie_v1"
        private const val KEY_MANUAL_COOKIE_V2 = "saved_manual_muse_cookie_v2"
        private const val KEY_META_JURISDICTION = "saved_meta_jurisdiction"
        private const val KEY_BATCH_COUNT = "saved_batch_count"
        private const val KEY_CREATED_EMAILS = "saved_created_emails"
        private const val KEY_COMPLETED_ACCOUNTS = "saved_completed_email_pass"
        private const val KEY_CREATE_API_VERSION = "saved_create_api_version"
        private const val KEY_PROXY_HOST = "saved_proxy_host"
        private const val KEY_PROXY_PORT = "saved_proxy_port"
        private const val KEY_PROXY_USER = "saved_proxy_user"
        private const val KEY_PROXY_PASS = "saved_proxy_pass"
        private const val KEY_PROXY_COUNTRY = "saved_proxy_country"

        private const val COOKIE_MODE_AUTO = "auto"
        private const val COOKIE_MODE_MANUAL = "manual"
        private const val API_VERSION_V1 = "V1"
        private const val API_VERSION_V2 = "V2"
        private const val JURISDICTION_RANDOM = "RANDOM"
        private const val MIN_BATCH = 1
        private const val DEFAULT_THREADS = 3

        private val META_JURISDICTION_OPTIONS = listOf(
            MetaJurisdictionOption("BD", "🇧🇩", "Bangladesh"),
            MetaJurisdictionOption("UK", "🇬🇧", "United Kingdom"),
            MetaJurisdictionOption("US", "🇺🇸", "United States"),
            MetaJurisdictionOption("DE", "🇩🇪", "Germany"),
            MetaJurisdictionOption("DR", "🇩🇴", "Dominican Rep."),
            MetaJurisdictionOption("CA", "🇨🇦", "Canada")
        )

        private val secureRandom = SecureRandom()
    }

    private var adminGuard: AdminControlManager.GuardHandle? = null
    private lateinit var prefs: SharedPreferences
    private val ui = Handler(Looper.getMainLooper())
    private val storageLock = Any()

    // Compact Dialog Triggers & Inputs on Main Screen
    private lateinit var btnModeV1: Button
    private lateinit var btnModeV2: Button
    private lateinit var btnCookieDialog: Button
    private lateinit var btnMetaCountryDialog: Button
    private lateinit var btnPassBatchDialog: Button
    private lateinit var btnSettingMenuDialog: Button
    private lateinit var btnProxySetDialog: Button
    private lateinit var etPassword: EditText
    private lateinit var etBatchCount: EditText
    private lateinit var btnCreatedEmailsDialog: Button
    private lateinit var btnStartCreate: Button
    private lateinit var btnStopCreate: Button

    // Live Progress Status & Parallel Thread Rows
    private lateinit var tvStage1Status: TextView
    private lateinit var tvProxyStatus: TextView
    private lateinit var tvCreateTicker: TextView
    private lateinit var parallelRowsContainer: LinearLayout

    // Final Completed Accounts Card (ONLY accounts that finish Create + Password Reset: line-by-line email password)
    private lateinit var finalAccountsCard: LinearLayout
    private lateinit var tvFinalAccountsTitle: TextView
    private lateinit var etFinalAccounts: EditText
    private lateinit var btnCopyFinalAccounts: Button
    private lateinit var btnClearFinalAccounts: Button

    // Paid Approval Gate & Live Quota Strip
    private lateinit var tvPaidQuotaBanner: TextView
    private lateinit var paidLockOverlay: FrameLayout
    private lateinit var tvPaidLockBadge: TextView
    private lateinit var tvPaidLockTitle: TextView
    private lateinit var tvPaidLockMessage: TextView
    private lateinit var tvPaidLockEmail: TextView

    private val paidApprovalListener: (AdminControlManager.MetaPaidApprovalRecord?) -> Unit = {
        ui.post {
            if (!isFinishing && !isDestroyed) {
                refreshPaidApprovalUi()
            }
        }
    }

    private val paidTickerRunnable = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                refreshPaidApprovalUi()
                ui.postDelayed(this, 30_000L)
            }
        }
    }

    @Volatile
    private var isCollectingCookie = false

    @Volatile
    private var isCreatingBatch = false

    @Volatile
    private var activeStage1ProxyLabel: String = ""

    @Volatile
    private var activeStage1ProxyClient: OkHttpClient? = null

    @Volatile
    private var isWebViewProxyOverrideActive: Boolean = false

    @Volatile
    private var cachedProxyConfig: NewFacebookEngine.ProxyConfig? = null

    private val bgCleanupExecutor = Executors.newSingleThreadExecutor()

    private lateinit var hiddenCookieHost: FrameLayout
    private var cookieCollectorWebView: WebView? = null
    private var cookieCollectPollRunnable: Runnable? = null
    private var cookieCollectTimeoutRunnable: Runnable? = null
    private val cookieCollectSeq = AtomicInteger(0)

    @Volatile
    private var stopRequested = false

    private val activeBatchThreads = Collections.synchronizedList(mutableListOf<Thread>())
    private val latestCreatedEmails = Collections.synchronizedList(mutableListOf<String>())
    private val completedAccountsList = Collections.synchronizedList(mutableListOf<String>())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        AdminControlManager.init(this)

        if (BuildConfig.APP_EDITION != "META_IG") {
            val user = Firebase.auth.currentUser
            if (user == null || !user.isEmailVerified) {
                Toast.makeText(this, "ভেরিফাইড Gmail লগইন প্রয়োজন।", Toast.LENGTH_LONG).show()
                finish()
                return
            }
        }

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)

        buildUi()
        loadSavedState()
        refreshCreateUi()
        refreshPaidApprovalUi()

        adminGuard = AdminControlManager.attachActivityGuard(
            activity = this,
            workKey = AdminControlManager.WORK_META_CREATE_X68,
            allowSwitchWork = true
        )
        AdminControlManager.addMetaPaidApprovalListener(paidApprovalListener)
        ui.postDelayed(paidTickerRunnable, 30_000L)
    }

    override fun onResume() {
        super.onResume()
        AdminControlManager.refreshNow()
        refreshCreateUi()
        refreshPaidApprovalUi()
    }

    override fun onDestroy() {
        stopRequested = true
        isCollectingCookie = false
        isCreatingBatch = false
        activeStage1ProxyLabel = ""
        releaseActiveStage1ProxyClient()
        ui.removeCallbacks(paidTickerRunnable)
        AdminControlManager.removeMetaPaidApprovalListener(paidApprovalListener)
        interruptActiveBatchThreads()
        destroyHiddenCookieCollector()
        clearWebViewProxyOverride(null)
        adminGuard?.detach()
        adminGuard = null
        try {
            bgCleanupExecutor.shutdown()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    private fun interruptActiveBatchThreads() {
        synchronized(activeBatchThreads) {
            for (t in activeBatchThreads) {
                try {
                    t.interrupt()
                } catch (_: Exception) {
                }
            }
            activeBatchThreads.clear()
        }
    }

    private fun buildUi() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        val rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0A0D0E"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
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
        val btnBack = Button(this).apply {
            text = "←"
            contentDescription = "Back"
            textSize = 15f
            setTextColor(Color.parseColor("#5EEAD4"))
            setBackgroundResource(R.drawable.bg_btn_teal_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            layoutParams = LinearLayout.LayoutParams((42 * d).toInt(), (42 * d).toInt()).apply {
                marginEnd = (10 * d).toInt()
            }
            setOnClickListener { finish() }
        }
        header.addView(btnBack)

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = "9. META CREATE X68"
            textSize = 14.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        titleCol.addView(TextView(this).apply {
            text = "Create (V1/V2) → Password Reset → Email & Password"
            textSize = 10f
            setTextColor(Color.parseColor("#2DD4BF"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        header.addView(titleCol)

        val btnSwitchWork = Button(this).apply {
            text = "⇄ Work"
            textSize = 11.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_teal)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (38 * d).toInt()
            )
            setOnClickListener {
                startActivity(
                    Intent(this@MetaCreateX68Activity, WorkSelectorActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                )
            }
        }
        header.addView(btnSwitchWork)
        outer.addView(header)

        // 4-color accent strip
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (3 * d).toInt()
            )
        }
        listOf("#14B8A6", "#06B6D4", "#F59E0B", "#0EA5E9").forEach { hex ->
            strip.addView(View(this).apply {
                setBackgroundColor(Color.parseColor(hex))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
        }
        outer.addView(strip)

        val bodyFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        // Hidden host layered behind opaque panel so Auto Cookie WebView executes JS/cookies reliably
        hiddenCookieHost = FrameLayout(this).apply {
            visibility = View.VISIBLE
            alpha = 1f
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        bodyFrame.addView(hiddenCookieHost)

        // Main Create + Password Reset Panel
        val scrollCreatePanel = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.parseColor("#0A0D0E"))
            isClickable = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val createRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (18 * d).toInt())
        }

        tvPaidQuotaBanner = TextView(this).apply {
            text = "🔑 Paid Approval: Checking..."
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#2DD4BF"))
            setBackgroundResource(R.drawable.bg_btn_teal_soft)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        createRoot.addView(tvPaidQuotaBanner)

        val formCreateCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_teal)
            setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }

        // Row 0: V1 / V2 Selector
        val modeSelectorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }

        btnModeV1 = Button(this).apply {
            text = "⚡ Meta Ai V1"
            textSize = 11.5f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener {
                if (isCreatingBatch || isCollectingCookie) {
                    Toast.makeText(this@MetaCreateX68Activity, "কাজ চলার সময় V1/V2 পরিবর্তন করা যাবে না।", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                setSelectedApiVersion(API_VERSION_V1)
                Toast.makeText(this@MetaCreateX68Activity, "⚡ Meta Ai V1 সিলেক্ট হয়েছে!", Toast.LENGTH_SHORT).show()
            }
        }
        modeSelectorRow.addView(btnModeV1)

        btnModeV2 = Button(this).apply {
            text = "🚀 Meta Ai V2"
            textSize = 11.5f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f)
            setOnClickListener {
                if (isCreatingBatch || isCollectingCookie) {
                    Toast.makeText(this@MetaCreateX68Activity, "কাজ চলার সময় V1/V2 পরিবর্তন করা যাবে না।", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                setSelectedApiVersion(API_VERSION_V2)
                Toast.makeText(this@MetaCreateX68Activity, "🚀 Meta Ai V2 সিলেক্ট হয়েছে!", Toast.LENGTH_SHORT).show()
            }
        }
        modeSelectorRow.addView(btnModeV2)
        formCreateCard.addView(modeSelectorRow)

        // Row 1: [🍪 Cookie] [🌍 Meta Country (6 + Random)]
        val dialogRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }

        btnCookieDialog = Button(this).apply {
            text = "🍪 Meta Ai Auto Cookie"
            textSize = 11.5f
            setTextColor(Color.parseColor("#5EEAD4"))
            setBackgroundResource(R.drawable.bg_btn_teal_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { showSetCookiesDialog() }
        }
        dialogRow1.addView(btnCookieDialog)

        btnMetaCountryDialog = Button(this).apply {
            text = "🌍 Meta: UK ▼"
            textSize = 11.5f
            setTextColor(Color.parseColor("#2DD4BF"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f)
            setOnClickListener { showMetaJurisdictionDialog() }
        }
        dialogRow1.addView(btnMetaCountryDialog)
        formCreateCard.addView(dialogRow1)

        // Row 2: Password + Batch (1-5) + Pass/Batch Dialog
        val passBatchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }

        etPassword = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            }
            isSingleLine = true
            setText("MyStrongPass@2026")
            textSize = 12f
            typeface = monoFont
            setTextColor(Color.parseColor("#F1F5F9"))
            setHintTextColor(Color.parseColor("#64748B"))
            hint = "Password"
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
        }
        passBatchRow.addView(etPassword)

        etBatchCount = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(3))
            isSingleLine = true
            gravity = Gravity.CENTER
            setText(DEFAULT_THREADS.toString())
            textSize = 13f
            typeface = monoFont
            setTextColor(Color.parseColor("#2DD4BF"))
            setHintTextColor(Color.parseColor("#64748B"))
            hint = "Thr"
            setBackgroundResource(R.drawable.bg_input_surface)
            layoutParams = LinearLayout.LayoutParams((58 * d).toInt(), (42 * d).toInt()).apply {
                marginEnd = (6 * d).toInt()
            }
        }
        passBatchRow.addView(etBatchCount)

        btnPassBatchDialog = Button(this).apply {
            text = "🔑 Pass/Thr"
            textSize = 10.5f
            setTextColor(Color.parseColor("#FCD34D"))
            setBackgroundResource(R.drawable.bg_btn_amber_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (42 * d).toInt()
            )
            setOnClickListener { showPasswordAndBatchDialog() }
        }
        passBatchRow.addView(btnPassBatchDialog)
        formCreateCard.addView(passBatchRow)

        // Row 3: [⚙️ Setting] + [🌐 Proxy Set]
        val settingsProxyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }

        btnSettingMenuDialog = Button(this).apply {
            text = "⚙️ Setting"
            contentDescription = "Settings"
            textSize = 11.5f
            setTextColor(Color.parseColor("#E2E8F0"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { showSettingHubDialog() }
        }
        settingsProxyRow.addView(btnSettingMenuDialog)

        btnProxySetDialog = Button(this).apply {
            text = "🌐 Proxy Set (OFF)"
            textSize = 11.5f
            setTextColor(Color.parseColor("#FBBF24"))
            setBackgroundResource(R.drawable.bg_btn_teal_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f)
            setOnClickListener { showProxySetDialog() }
        }
        settingsProxyRow.addView(btnProxySetDialog)
        formCreateCard.addView(settingsProxyRow)

        // Row 4: [🚀 CREATE & RESET] + [📧 Emails] + [⏹ Stop]
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        btnStartCreate = Button(this).apply {
            text = "🚀 START NON-STOP"
            textSize = 12f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_teal)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, (46 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { startCreateAndResetPipeline() }
        }
        actionRow.addView(btnStartCreate)

        btnCreatedEmailsDialog = Button(this).apply {
            text = "📧 Emails (0)"
            textSize = 11f
            setTextColor(Color.parseColor("#5EEAD4"))
            setBackgroundResource(R.drawable.bg_btn_teal_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (46 * d).toInt()
            )
            setOnClickListener { showCreatedEmailsDialog() }
        }
        actionRow.addView(btnCreatedEmailsDialog)

        btnStopCreate = Button(this).apply {
            text = "⏹ Stop"
            textSize = 11.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_stop)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            visibility = View.GONE
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (46 * d).toInt()
            ).apply { marginStart = (6 * d).toInt() }
            setOnClickListener { stopAllProcesses() }
        }
        actionRow.addView(btnStopCreate)
        formCreateCard.addView(actionRow)

        // Compact Live Progress Status Box
        val stageStatusBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (10 * d).toInt() }
        }
        tvStage1Status = TextView(this).apply {
            text = "♾️ Non-Stop Create 6-OTP → Password Reset 8-OTP: Ready"
            textSize = 11f
            setTextColor(Color.parseColor("#2DD4BF"))
            setTypeface(monoFont, Typeface.BOLD)
        }
        stageStatusBox.addView(tvStage1Status)

        tvProxyStatus = TextView(this).apply {
            text = "🌐 Proxy: OFF (Direct Connection)"
            textSize = 10.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(monoFont, Typeface.BOLD)
            setPadding(0, (3 * d).toInt(), 0, 0)
        }
        stageStatusBox.addView(tvProxyStatus)
        formCreateCard.addView(stageStatusBox)

        tvCreateTicker = TextView(this).apply {
            text = "Status: ইচ্ছামতো Thread সংখ্যা লিখে START NON-STOP চাপুন — Stop না করা পর্যন্ত চলবে।"
            textSize = 10.5f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#94A3B8"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setTypeface(monoFont, Typeface.NORMAL)
            setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (6 * d).toInt() }
        }
        formCreateCard.addView(tvCreateTicker)

        parallelRowsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (8 * d).toInt() }
        }
        formCreateCard.addView(parallelRowsContainer)
        createRoot.addView(formCreateCard)

        // Final Completed Accounts Card (Line-by-Line Email Password)
        finalAccountsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundResource(R.drawable.bg_card_teal)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        tvFinalAccountsTitle = TextView(this).apply {
            text = "✅ Completed Accounts (0)"
            textSize = 11.5f
            setTextColor(Color.parseColor("#2DD4BF"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (6 * d).toInt())
        }
        finalAccountsCard.addView(tvFinalAccountsTitle)

        etFinalAccounts = EditText(this).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            isSingleLine = false
            setHorizontallyScrolling(true)
            minLines = 3
            maxLines = 10
            gravity = Gravity.TOP or Gravity.START
            textSize = 11.5f
            typeface = monoFont
            setTextColor(Color.parseColor("#99F6E4"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        finalAccountsCard.addView(etFinalAccounts)

        val finalBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        btnCopyFinalAccounts = Button(this).apply {
            text = "📋 COPY EMAIL & PASS (0)"
            textSize = 12f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_teal)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                0,
                (44 * d).toInt(),
                1f
            ).apply { marginEnd = (6 * d).toInt() }
            setOnClickListener {
                val txt = etFinalAccounts.text.toString().trim()
                if (txt.isEmpty()) {
                    Toast.makeText(this@MetaCreateX68Activity, "কপি করার মতো কোনো অ্যাকাউন্ট নেই!", Toast.LENGTH_SHORT).show()
                } else {
                    copyTextToClipboard(
                        "MetaCreateX68Accounts",
                        txt,
                        "✅ সব সফল অ্যাকাউন্ট (email password) লাইন বাই লাইন কপি হয়েছে!"
                    )
                }
            }
        }
        finalBtnRow.addView(btnCopyFinalAccounts)

        btnClearFinalAccounts = Button(this).apply {
            text = "🧹 Clear"
            contentDescription = "Clear completed accounts list"
            textSize = 11.5f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_btn_rose_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (44 * d).toInt()
            )
            setOnClickListener {
                synchronized(completedAccountsList) {
                    completedAccountsList.clear()
                }
                prefs.edit().putString(KEY_COMPLETED_ACCOUNTS, "").apply()
                refreshCreateUi()
                Toast.makeText(this@MetaCreateX68Activity, "🧹 লিস্ট ক্লিয়ার হয়েছে!", Toast.LENGTH_SHORT).show()
            }
        }
        finalBtnRow.addView(btnClearFinalAccounts)
        finalAccountsCard.addView(finalBtnRow)
        createRoot.addView(finalAccountsCard)

        scrollCreatePanel.addView(createRoot)
        bodyFrame.addView(scrollCreatePanel)

        outer.addView(bodyFrame)
        rootContainer.addView(outer)

        // Paid Approval Gate Overlay
        paidLockOverlay = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#F50A0D0E"))
            isClickable = true
            isFocusable = true
            visibility = View.GONE
            elevation = 0f
            outlineProvider = null
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val lockCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.bg_card_amber)
            elevation = 0f
            outlineProvider = null
            setPadding((20 * d).toInt(), (24 * d).toInt(), (20 * d).toInt(), (24 * d).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply {
                marginStart = (20 * d).toInt()
                marginEnd = (20 * d).toInt()
            }
        }
        tvPaidLockBadge = TextView(this).apply {
            text = "PAID APPROVAL REQUIRED"
            textSize = 11f
            setTextColor(Color.parseColor("#FCD34D"))
            setBackgroundResource(R.drawable.bg_badge_amber)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((14 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        }
        lockCard.addView(tvPaidLockBadge)

        tvPaidLockTitle = TextView(this).apply {
            text = "9. META CREATE X68 লক করা আছে"
            textSize = 18.5f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        lockCard.addView(tvPaidLockTitle)

        tvPaidLockMessage = TextView(this).apply {
            text = "এই অপশনটি ব্যবহার করতে অ্যাডমিনের (${AdminControlManager.ADMIN_TELEGRAM_ID}) কাছ থেকে আপনার Email অ্যাপ্রুভ নিন।"
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = sansFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        }
        lockCard.addView(tvPaidLockMessage)

        tvPaidLockEmail = TextView(this).apply {
            text = if (BuildConfig.APP_EDITION == "META_IG") "" else Firebase.auth.currentUser?.email.orEmpty()
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#2DD4BF"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * d).toInt() }
        }
        lockCard.addView(tvPaidLockEmail)

        lockCard.addView(Button(this).apply {
            text = "📋 Copy My Email"
            textSize = 12.5f
            setTextColor(Color.parseColor("#5EEAD4"))
            setBackgroundResource(R.drawable.bg_btn_teal_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            outlineProvider = null
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply { bottomMargin = (8 * d).toInt() }
            setOnClickListener {
                val em = if (BuildConfig.APP_EDITION == "META_IG") "" else Firebase.auth.currentUser?.email.orEmpty()
                if (em.isNotBlank()) {
                    copyTextToClipboard("PaidUserEmail", em, "✅ Email কপি হয়েছে: $em")
                }
            }
        })

        lockCard.addView(Button(this).apply {
            text = "↻ Check Approval Status"
            textSize = 12.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_teal)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            outlineProvider = null
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply { bottomMargin = (8 * d).toInt() }
            setOnClickListener {
                AdminControlManager.refreshNow()
                refreshPaidApprovalUi()
                Toast.makeText(this@MetaCreateX68Activity, "স্ট্যাটাস চেক করা হচ্ছে...", Toast.LENGTH_SHORT).show()
            }
        })

        lockCard.addView(Button(this).apply {
            text = "← Go Back"
            textSize = 12.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            setBackgroundResource(R.drawable.bg_btn_unselected)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            outlineProvider = null
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            )
            setOnClickListener { finish() }
        })

        paidLockOverlay.addView(lockCard)
        rootContainer.addView(paidLockOverlay)

        setContentView(rootContainer)
    }

    private fun refreshPaidApprovalUi() {
        if (!::paidLockOverlay.isInitialized || !::tvPaidQuotaBanner.isInitialized) return
        paidLockOverlay.visibility = View.GONE
        tvPaidQuotaBanner.text = "✅ FREE & UNLIMITED • No Approval Required"
        tvPaidQuotaBanner.setTextColor(Color.parseColor("#2DD4BF"))
        tvPaidQuotaBanner.setBackgroundResource(R.drawable.bg_btn_teal_soft)
        return
        val userEmail = Firebase.auth.currentUser?.email.orEmpty()

        val rec = AdminControlManager.currentMetaPaidApproval
        val nowMs = AdminControlManager.currentTrustedTimeMs()
        val trialRem = AdminControlManager.getRemainingTrialQuota()
        when {
            rec != null && !rec.active -> {
                tvPaidLockEmail.text = userEmail.ifBlank { "No Email" }
                tvPaidLockBadge.text = "STOPPED BY ADMIN"
                tvPaidLockTitle.text = "অ্যাডমিন অ্যাক্সেস Stop করেছেন"
                tvPaidLockMessage.text =
                    "অ্যাডমিন সাময়িকভাবে আপনার অ্যাক্সেস Stop করেছেন। পুনরায় চালু করতে অ্যাডমিনকে (${AdminControlManager.ADMIN_TELEGRAM_ID}) আপনার Email দিন।"
                tvPaidQuotaBanner.text = "⏸️ Stopped by Admin"
                tvPaidQuotaBanner.setTextColor(Color.parseColor("#FDA4AF"))
                tvPaidQuotaBanner.setBackgroundResource(R.drawable.bg_badge_rose)
                if (!isCreatingBatch && !isCollectingCookie) {
                    paidLockOverlay.visibility = View.VISIBLE
                    paidLockOverlay.bringToFront()
                }
            }
            rec != null && rec.isValidToRun(nowMs) -> {
                paidLockOverlay.visibility = View.GONE
                tvPaidQuotaBanner.text =
                    "✅ Approved: বাকি ${rec.remainingAccounts()}/${rec.accountLimit} অ্যাকাউন্ট • সময়: ${rec.remainingTimeLabel(nowMs)}"
                tvPaidQuotaBanner.setTextColor(Color.parseColor("#2DD4BF"))
                tvPaidQuotaBanner.setBackgroundResource(R.drawable.bg_btn_teal_soft)
            }
            trialRem > 0 -> {
                paidLockOverlay.visibility = View.GONE
                tvPaidQuotaBanner.text =
                    "🎁 Free Trial: বাকি $trialRem/${AdminControlManager.META_PAID_FREE_TRIAL_LIMIT} সফল অ্যাকাউন্ট (কোনো Approval লাগবে না)"
                tvPaidQuotaBanner.setTextColor(Color.parseColor("#2DD4BF"))
                tvPaidQuotaBanner.setBackgroundResource(R.drawable.bg_btn_teal_soft)
            }
            else -> {
                tvPaidLockEmail.text = userEmail.ifBlank { "No Email" }
                when {
                    rec != null && !rec.isTimeValid(nowMs) -> {
                        tvPaidLockBadge.text = "TIME EXPIRED"
                        tvPaidLockTitle.text = "আপনার সময় শেষ হয়ে গেছে"
                        tvPaidLockMessage.text =
                            "আপনার নির্ধারিত সময় (${rec.grantedDurationLabel()}) শেষ হয়েছে। রিনিউ করতে অ্যাডমিনকে (${AdminControlManager.ADMIN_TELEGRAM_ID}) আপনার Email পাঠান।"
                        tvPaidQuotaBanner.text = "⌛ Approval Time Expired"
                        tvPaidQuotaBanner.setTextColor(Color.parseColor("#FDA4AF"))
                        tvPaidQuotaBanner.setBackgroundResource(R.drawable.bg_badge_rose)
                    }
                    rec != null && rec.remainingAccounts() <= 0 -> {
                        tvPaidLockBadge.text = "LIMIT REACHED"
                        tvPaidLockTitle.text = "সফল অ্যাকাউন্ট লিমিট শেষ"
                        tvPaidLockMessage.text =
                            "আপনার ${rec.accountLimit}/${rec.accountLimit} টি সফল অ্যাকাউন্ট সম্পন্ন হয়েছে। নতুন লিমিট নিতে অ্যাডমিনকে (${AdminControlManager.ADMIN_TELEGRAM_ID}) Email দিন।"
                        tvPaidQuotaBanner.text = "⛔ Limit Reached (${rec.accountsUsed}/${rec.accountLimit})"
                        tvPaidQuotaBanner.setTextColor(Color.parseColor("#FCD34D"))
                        tvPaidQuotaBanner.setBackgroundResource(R.drawable.bg_badge_amber)
                    }
                    else -> {
                        tvPaidLockBadge.text = "FREE TRIAL ENDED (30/30)"
                        tvPaidLockTitle.text = "ফ্রি ট্রায়াল (30/30) শেষ"
                        tvPaidLockMessage.text =
                            "এই Gmail দিয়ে আপনার ১ বারের ৩০টি ফ্রি সফল অ্যাকাউন্ট শেষ হয়েছে। আনলিমিটেড বা নতুন লিমিট চালাতে অ্যাডমিনের (${AdminControlManager.ADMIN_TELEGRAM_ID}) কাছে আপনার Email পাঠিয়ে অ্যাপ্রুভাল নিন।"
                        tvPaidQuotaBanner.text = "🔒 Free Trial Ended (30/30) • Approval Required"
                        tvPaidQuotaBanner.setTextColor(Color.parseColor("#FCD34D"))
                        tvPaidQuotaBanner.setBackgroundResource(R.drawable.bg_badge_amber)
                    }
                }
                if (!isCreatingBatch && !isCollectingCookie) {
                    paidLockOverlay.visibility = View.VISIBLE
                    paidLockOverlay.bringToFront()
                }
            }
        }
    }

    private fun readClipboardText(): String {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        return cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty().trim()
    }

    private fun normalizeCookieHeader(raw: String): String {
        var cleaned = raw
            .replace("\r", " ")
            .replace("\n", ";")
            .removePrefix("Cookie:")
            .removePrefix("cookie:")
            .trim()
        if (cleaned.contains("\t")) {
            val tabParts = cleaned.split("\t", limit = 2)
            if (tabParts[0].contains("@") && tabParts.getOrNull(1)?.contains("=") == true) {
                cleaned = tabParts[1].trim()
            }
        }
        val map = LinkedHashMap<String, String>()
        for (segment in cleaned.split(";")) {
            val part = segment.trim()
            val eqIdx = part.indexOf('=')
            if (eqIdx > 0) {
                val k = part.substring(0, eqIdx).trim()
                val v = part.substring(eqIdx + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) {
                    map[k] = v
                }
            }
        }
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun getSavedMuseCookie(): String =
        normalizeCookieHeader(prefs.getString(KEY_MUSE_COOKIE, "").orEmpty())

    private fun getSelectedCookieMode(): String {
        val raw = prefs.getString(KEY_COOKIE_MODE, COOKIE_MODE_AUTO).orEmpty().trim()
        return if (raw == COOKIE_MODE_MANUAL) COOKIE_MODE_MANUAL else COOKIE_MODE_AUTO
    }

    private fun setSelectedCookieMode(mode: String) {
        val normalized = if (mode == COOKIE_MODE_MANUAL) COOKIE_MODE_MANUAL else COOKIE_MODE_AUTO
        prefs.edit().putString(KEY_COOKIE_MODE, normalized).apply()
        updateCompactSummaryButtons()
    }

    private fun getManualCookieKey(apiVersion: String = getSelectedApiVersion()): String =
        if (apiVersion == API_VERSION_V2) KEY_MANUAL_COOKIE_V2 else KEY_MANUAL_COOKIE_V1

    private fun getSavedManualCookie(apiVersion: String = getSelectedApiVersion()): String =
        normalizeCookieHeader(prefs.getString(getManualCookieKey(apiVersion), "").orEmpty())

    private fun saveManualCookie(apiVersion: String, rawCookie: String) {
        prefs.edit()
            .putString(getManualCookieKey(apiVersion), normalizeCookieHeader(rawCookie))
            .apply()
        updateCompactSummaryButtons()
    }

    private fun getSelectedApiVersion(): String {
        val raw = prefs.getString(KEY_CREATE_API_VERSION, API_VERSION_V1).orEmpty().trim()
        return if (raw == API_VERSION_V2) API_VERSION_V2 else API_VERSION_V1
    }

    private fun setSelectedApiVersion(version: String) {
        val normalized = if (version == API_VERSION_V2) API_VERSION_V2 else API_VERSION_V1
        val prev = getSelectedApiVersion()
        val edit = prefs.edit().putString(KEY_CREATE_API_VERSION, normalized)
        if (prev != normalized) {
            edit.putString(KEY_MUSE_COOKIE, "")
        }
        edit.apply()
        updateCompactSummaryButtons()
    }

    private fun isMuseCookieValidForVersion(rawCookie: String, apiVersion: String = getSelectedApiVersion()): Boolean {
        if (rawCookie.length < 15) return false
        return if (apiVersion == API_VERSION_V2) {
            MetaCreator.buildGadgetsMuseSession(rawCookie) != null
        } else {
            MetaCreator.buildPlatformMuseSession(rawCookie) != null
        }
    }

    private fun getSelectedMetaJurisdiction(): String {
        val raw = prefs.getString(KEY_META_JURISDICTION, "UK").orEmpty().trim()
        return if (raw == JURISDICTION_RANDOM || META_JURISDICTION_OPTIONS.any { it.code == raw }) {
            raw
        } else {
            "UK"
        }
    }

    private fun setSelectedMetaJurisdiction(code: String) {
        prefs.edit().putString(KEY_META_JURISDICTION, code).apply()
        updateCompactSummaryButtons()
    }

    private fun resolveMetaJurisdictionForThread(): String {
        val sel = getSelectedMetaJurisdiction()
        return if (sel == JURISDICTION_RANDOM) {
            META_JURISDICTION_OPTIONS[secureRandom.nextInt(META_JURISDICTION_OPTIONS.size)].code
        } else {
            sel
        }
    }

    // ==========================================
    // 🍪 DIALOG 1: META AI COOKIE (AUTO & MANUAL)
    // ==========================================
    private fun showSetCookiesDialog() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        val apiVer = getSelectedApiVersion()
        val autoCk = getSavedMuseCookie()
        val manualCk = getSavedManualCookie(apiVer)
        val hasAutoCookie = isMuseCookieValidForVersion(autoCk, apiVer)
        val hasManualCookie = isMuseCookieValidForVersion(manualCk, apiVer)
        var chosenMode = getSelectedCookieMode()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12171A"))
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        }

        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }

        val btnAutoMode = Button(this).apply {
            text = "🤖 Auto Cookie"
            textSize = 11.5f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
        }
        val btnManualMode = Button(this).apply {
            text = "✍️ Manual Cookie"
            textSize = 11.5f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f)
        }
        modeRow.addView(btnAutoMode)
        modeRow.addView(btnManualMode)
        container.addView(modeRow)

        val tvModeDesc = TextView(this).apply {
            textSize = 11.5f
            typeface = sansFont
            setPadding(0, 0, 0, (10 * d).toInt())
        }
        container.addView(tvModeDesc)

        val autoSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        if (hasAutoCookie) {
            autoSection.addView(TextView(this).apply {
                text = "Captured Auto Cookie ($apiVer): ${autoCk.length} chars"
                textSize = 11f
                typeface = monoFont
                setTextColor(Color.parseColor("#94A3B8"))
                setBackgroundResource(R.drawable.bg_input_surface)
                setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (10 * d).toInt() }
            })
        }

        val manualSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val manualHeaderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (6 * d).toInt() }
        }
        val domainHint = if (apiVer == API_VERSION_V2) "gadgets.muse.ai" else "platform.muse.ai"
        manualHeaderRow.addView(TextView(this).apply {
            text = "$apiVer Cookie ($domainHint)"
            textSize = 11.5f
            setTextColor(Color.parseColor("#2DD4BF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        val etDialogManual = EditText(this).apply {
            hint = "datr=...; hatch_native_auth_csrf=... পেস্ট করুন"
            setText(manualCk)
            textSize = 11.5f
            typeface = monoFont
            setTextColor(Color.parseColor("#F8FAFC"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
            maxLines = 5
            gravity = Gravity.TOP or Gravity.START
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }

        manualHeaderRow.addView(Button(this).apply {
            text = "📋 Paste"
            textSize = 10.5f
            setTextColor(Color.parseColor("#5EEAD4"))
            setBackgroundResource(R.drawable.bg_btn_teal_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (30 * d).toInt()
            ).apply { marginEnd = (5 * d).toInt() }
            setOnClickListener {
                val clip = readClipboardText()
                if (clip.isNotEmpty()) etDialogManual.setText(clip)
            }
        })
        manualHeaderRow.addView(Button(this).apply {
            text = "🧹"
            contentDescription = "Clear cookie input"
            textSize = 10.5f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_btn_rose_soft)
            stateListAnimator = null
            elevation = 0f
            layoutParams = LinearLayout.LayoutParams((32 * d).toInt(), (30 * d).toInt())
            setOnClickListener { etDialogManual.setText("") }
        })
        manualSection.addView(manualHeaderRow)
        manualSection.addView(etDialogManual)

        container.addView(autoSection)
        container.addView(manualSection)

        val dialog = AlertDialog.Builder(this)
            .setTitle("🍪 Meta Create X68 Cookie ($apiVer — Auto / Manual)")
            .setView(container)
            .setNegativeButton("বন্ধ করুন", null)
            .create()

        val btnPrimaryAction = Button(this).apply {
            textSize = 12.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_teal)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (44 * d).toInt()
            ).apply { bottomMargin = (8 * d).toInt() }
            setOnClickListener {
                if (chosenMode == COOKIE_MODE_MANUAL) {
                    val ck = normalizeCookieHeader(etDialogManual.text.toString())
                    if (!isMuseCookieValidForVersion(ck, apiVer)) {
                        Toast.makeText(
                            this@MetaCreateX68Activity,
                            "❌ সঠিক $apiVer Manual Cookie দিন (datr বা hatch_native_auth_csrf থাকতে হবে)!",
                            Toast.LENGTH_LONG
                        ).show()
                        return@setOnClickListener
                    }
                    saveManualCookie(apiVer, ck)
                    setSelectedCookieMode(COOKIE_MODE_MANUAL)
                    Toast.makeText(
                        this@MetaCreateX68Activity,
                        "✅ $apiVer Manual Cookie সেভ ও চালু হয়েছে!",
                        Toast.LENGTH_SHORT
                    ).show()
                    dialog.dismiss()
                } else {
                    setSelectedCookieMode(COOKIE_MODE_AUTO)
                    Toast.makeText(
                        this@MetaCreateX68Activity,
                        "🤖 $apiVer Auto Cookie মোড চালু হয়েছে!",
                        Toast.LENGTH_SHORT
                    ).show()
                    dialog.dismiss()
                }
            }
        }
        container.addView(btnPrimaryAction)

        val btnClear = Button(this).apply {
            text = "🧹 Clear Saved Cookie"
            textSize = 12f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_btn_rose_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (40 * d).toInt()
            )
            setOnClickListener {
                if (chosenMode == COOKIE_MODE_MANUAL) {
                    etDialogManual.setText("")
                    prefs.edit().putString(getManualCookieKey(apiVer), "").apply()
                    updateCompactSummaryButtons()
                    Toast.makeText(this@MetaCreateX68Activity, "🧹 $apiVer Manual Cookie ক্লিয়ার হয়েছে।", Toast.LENGTH_SHORT).show()
                } else {
                    prefs.edit().putString(KEY_MUSE_COOKIE, "").apply()
                    updateCompactSummaryButtons()
                    Toast.makeText(this@MetaCreateX68Activity, "🧹 Auto Cookie ক্লিয়ার হয়েছে।", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                }
            }
        }
        container.addView(btnClear)

        fun refreshCookieDialogModeUi() {
            val isManual = chosenMode == COOKIE_MODE_MANUAL
            if (isManual) {
                btnManualMode.setBackgroundResource(R.drawable.bg_btn_solid_teal)
                btnManualMode.setTextColor(Color.parseColor("#FFFFFF"))
                btnManualMode.text = "✍️ Manual Cookie ✓"
                btnAutoMode.setBackgroundResource(R.drawable.bg_input_surface)
                btnAutoMode.setTextColor(Color.parseColor("#CBD5E1"))
                btnAutoMode.text = "🤖 Auto Cookie"
                tvModeDesc.text = if (hasManualCookie) {
                    "✅ Manual Cookie মোড: নিচে আপনার $apiVer Cookie সেভ করা আছে। Create চাপলে অটো কালেক্ট ছাড়াই সরাসরি এই Cookie দিয়ে কাজ হবে।"
                } else {
                    "✍️ Manual Cookie মোড: নিচে আপনার $apiVer Cookie পেস্ট করে Save করুন। Create চাপলে অটো কালেক্ট স্কিপ হবে।"
                }
                tvModeDesc.setTextColor(Color.parseColor(if (hasManualCookie) "#2DD4BF" else "#FBBF24"))
                autoSection.visibility = View.GONE
                manualSection.visibility = View.VISIBLE
                btnPrimaryAction.text = "💾 SAVE & USE MANUAL COOKIE"
                btnClear.text = "🧹 Clear Saved $apiVer Manual Cookie"
            } else {
                btnAutoMode.setBackgroundResource(R.drawable.bg_btn_solid_teal)
                btnAutoMode.setTextColor(Color.parseColor("#FFFFFF"))
                btnAutoMode.text = "🤖 Auto Cookie ✓"
                btnManualMode.setBackgroundResource(R.drawable.bg_input_surface)
                btnManualMode.setTextColor(Color.parseColor("#CBD5E1"))
                btnManualMode.text = "✍️ Manual Cookie"
                tvModeDesc.text = if (hasAutoCookie) {
                    "🤖 Auto Cookie মোড: প্রতিবার Create Start করলে আগের WebView ডেটা ক্লিয়ার হয়ে অটোমেটিক নতুন $apiVer Cookie সংগ্রহ হবে।"
                } else {
                    "⚡ Auto Cookie মোড: Create Start চাপলেই ব্যাকগ্রাউন্ডে অটোমেটিক নতুন $apiVer Cookie সংগ্রহ হয়ে কাজ শুরু হবে।"
                }
                tvModeDesc.setTextColor(Color.parseColor("#5EEAD4"))
                autoSection.visibility = View.VISIBLE
                manualSection.visibility = View.GONE
                btnPrimaryAction.text = "✅ USE AUTO COOKIE MODE"
                btnClear.text = "🧹 Clear Saved Auto Cookie"
            }
        }

        btnAutoMode.setOnClickListener {
            chosenMode = COOKIE_MODE_AUTO
            refreshCookieDialogModeUi()
        }
        btnManualMode.setOnClickListener {
            chosenMode = COOKIE_MODE_MANUAL
            refreshCookieDialogModeUi()
        }
        refreshCookieDialogModeUi()

        dialog.show()
    }

    // ==========================================
    // 🌍 DIALOG 2: META CREATE COUNTRY (BD, UK, US, DE, DR, CA + RANDOM)
    // ==========================================
    private fun showMetaJurisdictionDialog() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val current = getSelectedMetaJurisdiction()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12171A"))
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        }

        container.addView(TextView(this).apply {
            text = "Meta Account Create করার কান্ট্রি (region) সিলেক্ট করুন:"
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
                val btn = Button(this).apply {
                    text = "${opt.flag} ${opt.code} (${opt.name})"
                    textSize = 11.5f
                    setTypeface(monoFont, Typeface.BOLD)
                    stateListAnimator = null
                    elevation = 0f
                    isAllCaps = false
                    if (isSelected) {
                        setBackgroundResource(R.drawable.bg_btn_solid_teal)
                        setTextColor(Color.parseColor("#FFFFFF"))
                    } else {
                        setBackgroundResource(R.drawable.bg_input_surface)
                        setTextColor(Color.parseColor("#F1F5F9"))
                    }
                    layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f).apply {
                        if (idx == 0 && chunk.size > 1) marginEnd = (6 * d).toInt()
                    }
                    setOnClickListener {
                        setSelectedMetaJurisdiction(opt.code)
                        Toast.makeText(
                            this@MetaCreateX68Activity,
                            "🌍 Meta Create Country: [\"${opt.code}\"] সেট হয়েছে!",
                            Toast.LENGTH_SHORT
                        ).show()
                        dialog.dismiss()
                    }
                }
                row.addView(btn)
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
                setBackgroundResource(R.drawable.bg_btn_solid_teal)
                setTextColor(Color.parseColor("#FFFFFF"))
            } else {
                setBackgroundResource(R.drawable.bg_btn_solid_amber)
                setTextColor(Color.parseColor("#FFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (46 * d).toInt()
            )
            setOnClickListener {
                setSelectedMetaJurisdiction(JURISDICTION_RANDOM)
                Toast.makeText(
                    this@MetaCreateX68Activity,
                    "🎲 Meta Create Country: RANDOM সেট হয়েছে!",
                    Toast.LENGTH_SHORT
                ).show()
                dialog.dismiss()
            }
        })

        dialog.show()
    }

    // ==========================================
    // ⚙️ DIALOG 3: PASSWORD & CUSTOM THREADS
    // ==========================================
    private fun showPasswordAndBatchDialog() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12171A"))
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        }

        container.addView(TextView(this).apply {
            text = "১. অ্যাকাউন্টের Password:"
            textSize = 11.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (6 * d).toInt())
        })

        val etDlgPass = EditText(this).apply {
            setText(etPassword.text.toString())
            hint = "MyStrongPass@2026"
            isSingleLine = true
            textSize = 13f
            typeface = monoFont
            setTextColor(Color.parseColor("#F8FAFC"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (44 * d).toInt()
            ).apply { bottomMargin = (12 * d).toInt() }
        }
        container.addView(etDlgPass)

        container.addView(TextView(this).apply {
            text = "২. Thread সংখ্যা লিখুন (ইচ্ছামতো, Non-Stop চলবে):"
            textSize = 11.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (6 * d).toInt())
        })

        val currentThreads = (etBatchCount.text.toString().toIntOrNull() ?: DEFAULT_THREADS).coerceAtLeast(MIN_BATCH)
        val etDlgThreads = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(3))
            isSingleLine = true
            setText(currentThreads.toString())
            hint = "যেমন: 3, 5, 10, 20"
            textSize = 13.5f
            typeface = monoFont
            setTextColor(Color.parseColor("#2DD4BF"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (44 * d).toInt()
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        container.addView(etDlgThreads)

        val presets = listOf(1, 3, 5, 10, 20)
        val batchBtns = mutableListOf<Pair<Int, Button>>()
        val batchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        }

        fun refreshBatchBtnStyles(selectedVal: Int) {
            for ((num, b) in batchBtns) {
                if (num == selectedVal) {
                    b.setBackgroundResource(R.drawable.bg_btn_solid_teal)
                    b.setTextColor(Color.parseColor("#FFFFFF"))
                } else {
                    b.setBackgroundResource(R.drawable.bg_input_surface)
                    b.setTextColor(Color.parseColor("#F1F5F9"))
                }
            }
        }

        for ((idx, num) in presets.withIndex()) {
            val b = Button(this).apply {
                text = num.toString()
                textSize = 12.5f
                setTypeface(monoFont, Typeface.BOLD)
                stateListAnimator = null
                elevation = 0f
                layoutParams = LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f).apply {
                    if (idx < presets.lastIndex) marginEnd = (6 * d).toInt()
                }
                setOnClickListener {
                    etDlgThreads.setText(num.toString())
                    etDlgThreads.setSelection(etDlgThreads.text.length)
                    refreshBatchBtnStyles(num)
                }
            }
            batchBtns.add(num to b)
            batchRow.addView(b)
        }
        refreshBatchBtnStyles(currentThreads)
        container.addView(batchRow)

        val dialog = AlertDialog.Builder(this)
            .setTitle("⚙️ Password & Non-Stop Threads")
            .setView(container)
            .setNegativeButton("বাতিল", null)
            .create()

        container.addView(Button(this).apply {
            text = "💾 SAVE PASSWORD & THREADS"
            textSize = 13f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_teal)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (44 * d).toInt()
            )
            setOnClickListener {
                val pass = etDlgPass.text.toString().trim().ifEmpty { "MyStrongPass@2026" }
                val chosenThreads = etDlgThreads.text.toString().trim().toIntOrNull()
                if (chosenThreads == null || chosenThreads < MIN_BATCH) {
                    Toast.makeText(this@MetaCreateX68Activity, "Thread সংখ্যা কমপক্ষে 1 দিন!", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                etPassword.setText(pass)
                etBatchCount.setText(chosenThreads.toString())
                prefs.edit().putInt(KEY_BATCH_COUNT, chosenThreads).apply()
                mergeExtStorageJson(JSONObject().apply { put("saved_pass", pass) })
                updateCompactSummaryButtons()
                Toast.makeText(this@MetaCreateX68Activity, "✅ Password ও Threads ($chosenThreads) সেভ হয়েছে!", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
        })

        dialog.show()
    }

    // ==========================================
    // 📧 DIALOG 4: VIEW / COPY CREATED EMAILS ONLY
    // ==========================================
    private fun showCreatedEmailsDialog() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        val emailsList = synchronized(latestCreatedEmails) {
            if (latestCreatedEmails.isNotEmpty()) {
                latestCreatedEmails.toList()
            } else {
                prefs.getString(KEY_CREATED_EMAILS, "").orEmpty()
                    .lines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            }
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12171A"))
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        }

        val etEmailsBox = EditText(this).apply {
            setText(emailsList.joinToString("\n"))
            hint = "এখনো কোনো সফল ইমেইল তৈরি হয়নি।"
            isFocusable = false
            isFocusableInTouchMode = false
            isSingleLine = false
            minLines = 4
            maxLines = 8
            gravity = Gravity.TOP or Gravity.START
            textSize = 12f
            typeface = monoFont
            setTextColor(Color.parseColor("#F8FAFC"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * d).toInt() }
        }
        container.addView(etEmailsBox)

        val dialog = AlertDialog.Builder(this)
            .setTitle("📧 Created & Reset Emails (${emailsList.size})")
            .setView(container)
            .setNegativeButton("বন্ধ করুন", null)
            .create()

        container.addView(Button(this).apply {
            text = "📋 COPY EMAILS ONLY (${emailsList.size})"
            textSize = 13f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_teal)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (44 * d).toInt()
            )
            setOnClickListener {
                val txt = etEmailsBox.text.toString().trim()
                if (txt.isEmpty()) {
                    Toast.makeText(this@MetaCreateX68Activity, "কপি করার মতো ইমেইল নেই!", Toast.LENGTH_SHORT).show()
                } else {
                    copyTextToClipboard("CreatedX68Emails", txt, "✅ ${emailsList.size}টি ইমেইল লাইন বাই লাইন কপি হয়েছে!")
                    dialog.dismiss()
                }
            }
        })

        dialog.show()
    }

    // ==========================================
    // ⚙️ DIALOG 5: SETTING MENU & 🌐 PROXY SET
    // ==========================================
    private fun loadSavedProxyConfig(): NewFacebookEngine.ProxyConfig {
        cachedProxyConfig?.let { return it }
        val host = SecureVault.decryptLocal(this, prefs.getString(KEY_PROXY_HOST, "") ?: "", "").trim()
        val port = prefs.getInt(KEY_PROXY_PORT, 0)
        val user = SecureVault.decryptLocal(this, prefs.getString(KEY_PROXY_USER, "") ?: "", "").trim()
        val pass = SecureVault.decryptLocal(this, prefs.getString(KEY_PROXY_PASS, "") ?: "", "").trim()
        val country = prefs.getString(KEY_PROXY_COUNTRY, "")?.trim().orEmpty()
        val loaded = NewFacebookEngine.ProxyConfig(
            host = host,
            port = port,
            user = user,
            pass = pass,
            lastCountry = country
        )
        cachedProxyConfig = loaded
        return loaded
    }

    private fun saveProxyConfig(cfg: NewFacebookEngine.ProxyConfig) {
        val cleanCfg = cfg.copy(
            host = cfg.host.trim(),
            user = cfg.user.trim(),
            pass = cfg.pass.trim(),
            lastCountry = cfg.lastCountry.trim()
        )
        cachedProxyConfig = cleanCfg
        prefs.edit().apply {
            putString(KEY_PROXY_HOST, SecureVault.encryptLocal(this@MetaCreateX68Activity, cleanCfg.host))
            putInt(KEY_PROXY_PORT, cleanCfg.port)
            putString(KEY_PROXY_USER, SecureVault.encryptLocal(this@MetaCreateX68Activity, cleanCfg.user))
            putString(KEY_PROXY_PASS, SecureVault.encryptLocal(this@MetaCreateX68Activity, cleanCfg.pass))
            putString(KEY_PROXY_COUNTRY, cleanCfg.lastCountry)
            apply()
        }
        updateCompactSummaryButtons()
    }

    private fun clearProxyConfig() {
        activeStage1ProxyLabel = ""
        cachedProxyConfig = NewFacebookEngine.ProxyConfig()
        releaseActiveStage1ProxyClient()
        prefs.edit()
            .remove(KEY_PROXY_HOST)
            .remove(KEY_PROXY_PORT)
            .remove(KEY_PROXY_USER)
            .remove(KEY_PROXY_PASS)
            .remove(KEY_PROXY_COUNTRY)
            .apply()
        updateCompactSummaryButtons()
    }

    private fun releaseActiveStage1ProxyClient() {
        val client = activeStage1ProxyClient ?: return
        activeStage1ProxyClient = null
        try {
            bgCleanupExecutor.execute {
                try {
                    client.connectionPool.evictAll()
                } catch (_: Exception) {
                }
                try {
                    client.dispatcher.executorService.shutdown()
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun showSettingHubDialog() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12171A"))
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        }

        container.addView(TextView(this).apply {
            text = "প্রতিটি সেটিং আলাদাভাবে কনফিগার করুন:"
            textSize = 11.5f
            setTextColor(Color.parseColor("#94A3B8"))
            typeface = sansFont
            setPadding(0, 0, 0, (10 * d).toInt())
        })

        val dialog = AlertDialog.Builder(this)
            .setTitle("⚙️ Meta Create X68 Settings")
            .setView(container)
            .setNegativeButton("বন্ধ করুন", null)
            .create()

        fun addSettingItem(label: String, bgRes: Int, textColorHex: String, onClick: () -> Unit) {
            container.addView(Button(this).apply {
                text = label
                textSize = 12.5f
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                setTextColor(Color.parseColor(textColorHex))
                setBackgroundResource(bgRes)
                setTypeface(sansFont, Typeface.BOLD)
                stateListAnimator = null
                elevation = 0f
                isAllCaps = false
                setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (46 * d).toInt()
                ).apply { bottomMargin = (8 * d).toInt() }
                setOnClickListener {
                    dialog.dismiss()
                    onClick()
                }
            })
        }

        addSettingItem("🔑 Password Set & Custom Threads", R.drawable.bg_btn_amber_soft, "#FCD34D") {
            showPasswordAndBatchDialog()
        }
        addSettingItem("🍪 Meta Ai Cookie (Auto / Manual)", R.drawable.bg_btn_teal_soft, "#5EEAD4") {
            showSetCookiesDialog()
        }
        addSettingItem("🌍 Meta Create Country", R.drawable.bg_input_surface, "#2DD4BF") {
            showMetaJurisdictionDialog()
        }
        addSettingItem("🌐 Proxy Set (Create + Forgot Pass)", R.drawable.bg_btn_teal_soft, "#38BDF8") {
            showProxySetDialog()
        }

        dialog.show()
    }

    private fun showProxySetDialog() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val saved = loadSavedProxyConfig()
        var testedCountryLabel = saved.lastCountry

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12171A"))
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        }

        container.addView(TextView(this).apply {
            text = "Create থেকে Forgot Password (Reset Success) পর্যন্ত এই Proxy দিয়ে কাজ হবে।"
            textSize = 11f
            setTextColor(Color.parseColor("#5EEAD4"))
            typeface = sansFont
            setPadding(0, 0, 0, (10 * d).toInt())
        })

        fun makeField(hintTxt: String, initial: String, type: Int): EditText {
            return EditText(this).apply {
                hint = hintTxt
                setText(initial)
                inputType = type
                isSingleLine = true
                textSize = 12.5f
                typeface = monoFont
                setTextColor(Color.parseColor("#F8FAFC"))
                setHintTextColor(Color.parseColor("#64748B"))
                setBackgroundResource(R.drawable.bg_input_surface)
                setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (44 * d).toInt()
                ).apply { bottomMargin = (8 * d).toInt() }
            }
        }

        val etServer = makeField("Server / Host (e.g. 123.45.67.89)", saved.host, InputType.TYPE_CLASS_TEXT)
        val etPort = makeField("Port (e.g. 8080)", if (saved.port > 0) saved.port.toString() else "", InputType.TYPE_CLASS_NUMBER)
        val etUser = makeField("Username (Optional)", saved.user, InputType.TYPE_CLASS_TEXT)
        val etPass = makeField("Password (Optional)", saved.pass, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)

        container.addView(etServer)
        container.addView(etPort)
        container.addView(etUser)
        container.addView(etPass)

        val tvTestResult = TextView(this).apply {
            text = if (saved.isValid() && saved.lastCountry.isNotEmpty()) {
                "💾 Saved Country: ${saved.lastCountry}"
            } else {
                "টেস্ট করতে TEST PROXY বাটনে চাপুন।"
            }
            textSize = 11.5f
            typeface = monoFont
            setTextColor(Color.parseColor(if (saved.isValid() && saved.lastCountry.isNotEmpty()) "#2DD4BF" else "#94A3B8"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }

        val btnTestProxy = Button(this).apply {
            text = "🧪 TEST PROXY"
            textSize = 12.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_amber)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (44 * d).toInt()
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        container.addView(btnTestProxy)
        container.addView(tvTestResult)

        btnTestProxy.setOnClickListener {
            val host = etServer.text.toString().trim()
            val port = etPort.text.toString().trim().toIntOrNull() ?: 0
            val user = etUser.text.toString().trim()
            val pass = etPass.text.toString().trim()
            val testCfg = NewFacebookEngine.ProxyConfig(host = host, port = port, user = user, pass = pass)
            if (!testCfg.isValid()) {
                tvTestResult.setTextColor(Color.parseColor("#F87171"))
                tvTestResult.text = "❌ সঠিক Server এবং Port দিন (1-65535)!"
                return@setOnClickListener
            }

            btnTestProxy.isEnabled = false
            btnTestProxy.text = "🔄 TESTING..."
            tvTestResult.setTextColor(Color.parseColor("#FBBF24"))
            tvTestResult.text = "🔄 Proxy কানেক্ট ও Country চেক হচ্ছে..."

            Thread {
                val res = NewFacebookEngine.testProxy(testCfg)
                ui.post {
                    if (isFinishing || isDestroyed) return@post
                    btnTestProxy.isEnabled = true
                    btnTestProxy.text = "🧪 TEST PROXY"
                    if (res.ok) {
                        testedCountryLabel = res.countryLabel
                        tvTestResult.setTextColor(Color.parseColor("#2DD4BF"))
                        tvTestResult.text = "✅ Proxy ভালো আছে!\n🌍 Country: ${res.countryLabel}\n🌐 IP: ${res.ip}"
                    } else {
                        tvTestResult.setTextColor(Color.parseColor("#F87171"))
                        tvTestResult.text = "❌ Proxy কাজ করছে না: ${res.error}"
                    }
                }
            }.start()
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("🌐 Proxy Set (Meta Create X68)")
            .setView(container)
            .setNegativeButton("বাতিল", null)
            .setNeutralButton("🧹 Proxy অফ করুন") { _, _ ->
                clearProxyConfig()
                Toast.makeText(this@MetaCreateX68Activity, "🔒 Proxy রিমুভ/অফ করা হয়েছে!", Toast.LENGTH_SHORT).show()
            }
            .create()

        container.addView(Button(this).apply {
            text = "💾 SAVE PROXY"
            textSize = 13f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_teal)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (44 * d).toInt()
            )
            setOnClickListener {
                val host = etServer.text.toString().trim()
                val port = etPort.text.toString().trim().toIntOrNull() ?: 0
                val user = etUser.text.toString().trim()
                val pass = etPass.text.toString().trim()
                val cfg = NewFacebookEngine.ProxyConfig(
                    host = host,
                    port = port,
                    user = user,
                    pass = pass,
                    lastCountry = testedCountryLabel
                )
                if (!cfg.isValid()) {
                    Toast.makeText(this@MetaCreateX68Activity, "❌ সঠিক Server এবং Port দিন!", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                saveProxyConfig(cfg)
                Toast.makeText(
                    this@MetaCreateX68Activity,
                    if (cfg.lastCountry.isNotEmpty()) "✅ Proxy সেভ হয়েছে (${cfg.lastCountry})!" else "✅ Proxy সেভ হয়েছে!",
                    Toast.LENGTH_SHORT
                ).show()
                dialog.dismiss()
            }
        })

        dialog.show()
    }

    private fun updateCompactSummaryButtons() {
        if (!::btnCookieDialog.isInitialized) return
        val apiVer = getSelectedApiVersion()
        if (::btnModeV1.isInitialized && ::btnModeV2.isInitialized) {
            val isV2 = apiVer == API_VERSION_V2
            if (isV2) {
                btnModeV1.setBackgroundResource(R.drawable.bg_input_surface)
                btnModeV1.setTextColor(Color.parseColor("#CBD5E1"))
                btnModeV1.text = "⚡ Meta Ai V1"
                btnModeV2.setBackgroundResource(R.drawable.bg_btn_solid_teal)
                btnModeV2.setTextColor(Color.parseColor("#FFFFFF"))
                btnModeV2.text = "🚀 Meta Ai V2 ✓"
            } else {
                btnModeV1.setBackgroundResource(R.drawable.bg_btn_solid_teal)
                btnModeV1.setTextColor(Color.parseColor("#FFFFFF"))
                btnModeV1.text = "⚡ Meta Ai V1 ✓"
                btnModeV2.setBackgroundResource(R.drawable.bg_input_surface)
                btnModeV2.setTextColor(Color.parseColor("#CBD5E1"))
                btnModeV2.text = "🚀 Meta Ai V2"
            }
        }
        val isManualMode = getSelectedCookieMode() == COOKIE_MODE_MANUAL
        val activeCookie = if (isManualMode) getSavedManualCookie(apiVer) else getSavedMuseCookie()
        val cookiesReady = isMuseCookieValidForVersion(activeCookie, apiVer)

        when {
            isCollectingCookie -> {
                btnCookieDialog.text = "⏳ Collecting ($apiVer)..."
                btnCookieDialog.setTextColor(Color.parseColor("#FBBF24"))
            }
            isManualMode && cookiesReady -> {
                btnCookieDialog.text = "🍪 $apiVer Manual: ✅"
                btnCookieDialog.setTextColor(Color.parseColor("#2DD4BF"))
            }
            isManualMode -> {
                btnCookieDialog.text = "🍪 $apiVer Manual: ⚠️"
                btnCookieDialog.setTextColor(Color.parseColor("#FBBF24"))
            }
            cookiesReady -> {
                btnCookieDialog.text = "🍪 $apiVer Auto: ✅"
                btnCookieDialog.setTextColor(Color.parseColor("#2DD4BF"))
            }
            else -> {
                btnCookieDialog.text = "🍪 $apiVer Auto"
                btnCookieDialog.setTextColor(Color.parseColor("#5EEAD4"))
            }
        }

        val jur = getSelectedMetaJurisdiction()
        if (jur == JURISDICTION_RANDOM) {
            btnMetaCountryDialog.text = "🌍 Meta: 🎲 RANDOM ▼"
            btnMetaCountryDialog.setTextColor(Color.parseColor("#FBBF24"))
        } else {
            val opt = META_JURISDICTION_OPTIONS.firstOrNull { it.code == jur }
            val flag = opt?.flag ?: "🌍"
            btnMetaCountryDialog.text = "$flag Meta: [\"$jur\"] ▼"
            btnMetaCountryDialog.setTextColor(Color.parseColor("#2DD4BF"))
        }

        val proxyCfg = loadSavedProxyConfig()
        if (::btnProxySetDialog.isInitialized) {
            if (activeStage1ProxyLabel.isNotEmpty()) {
                btnProxySetDialog.text = "🌐 Proxy ON: $activeStage1ProxyLabel"
                btnProxySetDialog.setTextColor(Color.parseColor("#2DD4BF"))
            } else if (proxyCfg.isValid()) {
                val cLabel = proxyCfg.lastCountry.ifEmpty { "${proxyCfg.host}:${proxyCfg.port}" }
                btnProxySetDialog.text = "🌐 Proxy Set ($cLabel)"
                btnProxySetDialog.setTextColor(Color.parseColor("#38BDF8"))
            } else {
                btnProxySetDialog.text = "🌐 Proxy Set (OFF)"
                btnProxySetDialog.setTextColor(Color.parseColor("#FBBF24"))
            }
        }

        if (::tvProxyStatus.isInitialized) {
            if (activeStage1ProxyLabel.isNotEmpty()) {
                tvProxyStatus.text = "🌐 Proxy: ON ($activeStage1ProxyLabel) — Create & Forgot Pass"
                tvProxyStatus.setTextColor(Color.parseColor("#2DD4BF"))
            } else if (proxyCfg.isValid()) {
                val extra = if (proxyCfg.lastCountry.isNotEmpty()) " • ${proxyCfg.lastCountry}" else ""
                tvProxyStatus.text = "🌐 Proxy Ready: ${proxyCfg.host}:${proxyCfg.port}$extra"
                tvProxyStatus.setTextColor(Color.parseColor("#38BDF8"))
            } else {
                tvProxyStatus.text = "🌐 Proxy: OFF (Direct Connection)"
                tvProxyStatus.setTextColor(Color.parseColor("#94A3B8"))
            }
        }

        val countEmails = synchronized(latestCreatedEmails) { latestCreatedEmails.size }
        btnCreatedEmailsDialog.text = "📧 Emails ($countEmails)"
    }

    private fun loadSavedState() {
        val state = readExtStorageJson()
        val savedPass = state.optString("saved_pass", "MyStrongPass@2026").ifEmpty { "MyStrongPass@2026" }
        val savedBatch = prefs.getInt(KEY_BATCH_COUNT, DEFAULT_THREADS).coerceAtLeast(MIN_BATCH)
        etPassword.setText(savedPass)
        etBatchCount.setText(savedBatch.toString())

        val prevEmails = prefs.getString(KEY_CREATED_EMAILS, "").orEmpty()
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        synchronized(latestCreatedEmails) {
            latestCreatedEmails.clear()
            latestCreatedEmails.addAll(prevEmails)
        }

        val prevAccounts = prefs.getString(KEY_COMPLETED_ACCOUNTS, "").orEmpty()
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        synchronized(completedAccountsList) {
            completedAccountsList.clear()
            completedAccountsList.addAll(prevAccounts)
        }

        updateCompactSummaryButtons()
    }

    // ==========================================
    // 🚀 CREATE (6-OTP) + FORGOT PASSWORD RESET (8-OTP)
    //    -> LINE-BY-LINE EMAIL PASSWORD OUTPUT
    // ==========================================
    private fun destroyHiddenCookieCollector() {
        cookieCollectSeq.incrementAndGet()
        cookieCollectPollRunnable?.let { ui.removeCallbacks(it) }
        cookieCollectPollRunnable = null
        cookieCollectTimeoutRunnable?.let { ui.removeCallbacks(it) }
        cookieCollectTimeoutRunnable = null

        val wv = cookieCollectorWebView
        cookieCollectorWebView = null
        if (wv != null) {
            try {
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.clearFormData()
                wv.clearHistory()
                if (::hiddenCookieHost.isInitialized) {
                    hiddenCookieHost.removeView(wv)
                }
            } catch (_: Exception) {
            }
            ui.post {
                try {
                    wv.destroy()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun readCollectedSubmissionCookies(
        cm: CookieManager,
        currentUrl: String? = null,
        apiVersion: String = getSelectedApiVersion()
    ): String {
        val urls = if (apiVersion == API_VERSION_V2) {
            val base = SecureApiVault.gadgetsMuseBase()
            linkedSetOf(
                SecureApiVault.gadgetsMuseLoginUrl(),
                SecureApiVault.gadgetsMuseReferer(),
                "$base/api/auth/native/bootstrap",
                base
            )
        } else {
            val base = SecureApiVault.platformMuseBase()
            linkedSetOf(
                SecureApiVault.platformMuseSubmissionUrl(),
                "$base/login?return_to=%2Fsubmission",
                "$base/api/auth/native/bootstrap",
                base,
                SecureApiVault.museHomeUrl()
            )
        }
        if (!currentUrl.isNullOrBlank() && currentUrl.startsWith("https://")) {
            urls.add(currentUrl)
        }
        val merged = LinkedHashMap<String, String>()
        for (u in urls) {
            val raw = try { cm.getCookie(u).orEmpty() } catch (_: Exception) { "" }
            if (raw.isBlank()) continue
            for (part in raw.split(";")) {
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
        return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun applyWebViewProxyOverride(
        proxyCfg: NewFacebookEngine.ProxyConfig,
        onReady: () -> Unit
    ) {
        if (!proxyCfg.isValid() || !WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            clearWebViewProxyOverride(onReady)
            return
        }
        val cleanHost = proxyCfg.host.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore("/")
        if (cleanHost.isEmpty()) {
            clearWebViewProxyOverride(onReady)
            return
        }
        try {
            val wkProxyConfig = androidx.webkit.ProxyConfig.Builder()
                .addProxyRule("http://$cleanHost:${proxyCfg.port}")
                .build()
            isWebViewProxyOverrideActive = true
            ProxyController.getInstance().setProxyOverride(
                wkProxyConfig,
                { r -> ui.post(r) },
                Runnable {
                    if (!isFinishing && !isDestroyed) {
                        onReady()
                    }
                }
            )
        } catch (_: Throwable) {
            isWebViewProxyOverrideActive = false
            ui.post {
                if (!isFinishing && !isDestroyed) {
                    onReady()
                }
            }
        }
    }

    private fun clearWebViewProxyOverride(onCleared: (() -> Unit)? = null) {
        if (!isWebViewProxyOverrideActive || !WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            isWebViewProxyOverrideActive = false
            onCleared?.let { cb -> ui.post { if (!isFinishing && !isDestroyed) cb() } }
            return
        }
        isWebViewProxyOverrideActive = false
        try {
            ProxyController.getInstance().clearProxyOverride(
                { r -> ui.post(r) },
                Runnable {
                    onCleared?.let { cb ->
                        if (!isFinishing && !isDestroyed) cb()
                    }
                }
            )
        } catch (_: Throwable) {
            onCleared?.let { cb ->
                ui.post { if (!isFinishing && !isDestroyed) cb() }
            }
        }
    }

    private fun collectFreshMetaAiCookieFromHiddenWebView(
        apiVersion: String = getSelectedApiVersion(),
        proxyCfg: NewFacebookEngine.ProxyConfig = NewFacebookEngine.ProxyConfig(),
        onResult: (String?) -> Unit
    ) {
        val targetCookieUrl = if (apiVersion == API_VERSION_V2) {
            SecureApiVault.gadgetsMuseLoginUrl()
        } else {
            SecureApiVault.platformMuseSubmissionUrl()
        }
        ui.post {
            if (isFinishing || isDestroyed || stopRequested) {
                isCollectingCookie = false
                clearWebViewProxyOverride { onResult(null) }
                return@post
            }

            destroyHiddenCookieCollector()
            val seq = cookieCollectSeq.incrementAndGet()
            var finished = false
            var pageFinishedAtMs = 0L
            var currentLoadUrl: String? = null
            var retryCount = 0
            var proxyAuthAttempts = 0
            val startedAtMs = System.currentTimeMillis()

            fun completeOnce(cookieResult: String?) {
                if (finished || seq != cookieCollectSeq.get()) return
                finished = true
                destroyHiddenCookieCollector()
                clearWebViewProxyOverride {
                    onResult(cookieResult)
                }
            }

            if (AntiCaptureShield.isCaptureEnvironmentActive(allowExplicitUserProxy = true)) {
                AntiCaptureShield.triggerDecoyOnly()
                completeOnce(null)
                return@post
            }

            applyWebViewProxyOverride(proxyCfg) {
                if (finished || seq != cookieCollectSeq.get() || isFinishing || isDestroyed || stopRequested) {
                    completeOnce(null)
                    return@applyWebViewProxyOverride
                }
                try {
                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)

                    val wv = WebView(this@MetaCreateX68Activity).apply {
                        visibility = View.VISIBLE
                        alpha = 1f
                        isClickable = false
                        isFocusable = false
                        isFocusableInTouchMode = false
                        setOnTouchListener { _, _ -> true }
                        layoutParams = FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            cacheMode = WebSettings.LOAD_NO_CACHE
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            javaScriptCanOpenWindowsAutomatically = false
                            setSupportMultipleWindows(false)
                            setGeolocationEnabled(false)
                            @Suppress("DEPRECATION")
                            saveFormData = false
                            @Suppress("DEPRECATION")
                            setSavePassword(false)
                            userAgentString =
                                "Mozilla/5.0 (Linux; Android 12; itel S665L Build/SP1A.210812.016) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/157.0.8103.50 Mobile Safari/537.36"
                        }
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun onReceivedHttpAuthRequest(
                                view: WebView?,
                                handler: HttpAuthHandler?,
                                host: String?,
                                realm: String?
                            ) {
                                if (handler != null && proxyCfg.isValid() &&
                                    (proxyCfg.user.isNotEmpty() || proxyCfg.pass.isNotEmpty()) &&
                                    proxyAuthAttempts < 3
                                ) {
                                    proxyAuthAttempts++
                                    handler.proceed(proxyCfg.user, proxyCfg.pass)
                                    return
                                }
                                handler?.cancel()
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                if (url != null && url != "about:blank") {
                                    currentLoadUrl = url
                                    if (AntiCaptureShield.isCaptureEnvironmentActive(allowExplicitUserProxy = true)) {
                                        view?.stopLoading()
                                        AntiCaptureShield.triggerDecoyOnly()
                                        completeOnce(null)
                                    }
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (!url.isNullOrBlank() && url != "about:blank") {
                                    currentLoadUrl = url
                                    pageFinishedAtMs = System.currentTimeMillis()
                                }
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val target = request?.url?.toString()?.lowercase(Locale.US) ?: return false
                                return !(target.startsWith("https://") || target.startsWith("http://") || target == "about:blank")
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                super.onReceivedError(view, request, error)
                                if (request?.isForMainFrame == true &&
                                    !finished &&
                                    seq == cookieCollectSeq.get() &&
                                    !stopRequested &&
                                    retryCount < 2
                                ) {
                                    retryCount++
                                    ui.postDelayed({
                                        if (!finished && seq == cookieCollectSeq.get() && !stopRequested) {
                                            view?.loadUrl(targetCookieUrl)
                                        }
                                    }, 900L)
                                }
                            }

                            override fun onReceivedSslError(
                                view: WebView?,
                                handler: SslErrorHandler?,
                                error: SslError?
                            ) {
                                handler?.cancel()
                                AntiCaptureShield.triggerDecoyOnly()
                                completeOnce(null)
                            }
                        }
                    }

                    cm.setAcceptThirdPartyCookies(wv, true)
                    cookieCollectorWebView = wv
                    if (::hiddenCookieHost.isInitialized) {
                        hiddenCookieHost.removeAllViews()
                        hiddenCookieHost.addView(wv)
                    }

                    wv.loadUrl(targetCookieUrl)

                    var lastFlushAtMs = 0L
                    val pollTask = object : Runnable {
                        override fun run() {
                            if (finished || seq != cookieCollectSeq.get()) return
                            if (stopRequested || isFinishing || isDestroyed) {
                                completeOnce(null)
                                return
                            }
                            val nowForFlush = System.currentTimeMillis()
                            if (pageFinishedAtMs > 0L && nowForFlush - lastFlushAtMs >= 1400L) {
                                lastFlushAtMs = nowForFlush
                                try {
                                    cm.flush()
                                } catch (_: Exception) {
                                }
                            }
                            val merged = readCollectedSubmissionCookies(cm, currentLoadUrl, apiVersion)
                            val hasDatr = merged.contains("datr=")
                            val hasCsrf = merged.contains("hatch_native_auth_csrf=")
                            val hasDevice = merged.contains("hatch_native_auth_device=")
                            val hasDeviceOrState = hasDevice ||
                                merged.contains("hatch_native_auth_state=") ||
                                merged.contains("hatch_native_auth_temp=")
                            val now = System.currentTimeMillis()
                            val sinceFinish = if (pageFinishedAtMs > 0L) (now - pageFinishedAtMs) else -1L
                            val elapsed = now - startedAtMs

                            if (apiVersion == API_VERSION_V2) {
                                if (hasCsrf && hasDevice && (merged.contains("hatch_native_auth_state=") || sinceFinish >= 800L)) {
                                    completeOnce(merged)
                                    return
                                }
                                if (hasCsrf && hasDeviceOrState && sinceFinish >= 1500L) {
                                    completeOnce(merged)
                                    return
                                }
                                if ((hasCsrf || hasDevice) && sinceFinish >= 2200L && elapsed >= 5500L &&
                                    isMuseCookieValidForVersion(merged, apiVersion)
                                ) {
                                    completeOnce(merged)
                                    return
                                }
                            } else {
                                if (hasDatr && hasCsrf && (hasDeviceOrState || sinceFinish >= 900L)) {
                                    completeOnce(merged)
                                    return
                                }
                                if (hasCsrf && hasDeviceOrState && sinceFinish >= 1800L) {
                                    completeOnce(merged)
                                    return
                                }
                                if ((hasDatr || hasCsrf) && sinceFinish >= 2200L && elapsed >= 5500L &&
                                    isMuseCookieValidForVersion(merged, apiVersion)
                                ) {
                                    completeOnce(merged)
                                    return
                                }
                            }

                            val nextPoll = this
                            cookieCollectPollRunnable = nextPoll
                            ui.postDelayed(nextPoll, 350L)
                        }
                    }
                    val timeoutTask = Runnable {
                        if (finished || seq != cookieCollectSeq.get()) return@Runnable
                        try {
                            cm.flush()
                        } catch (_: Exception) {
                        }
                        val merged = readCollectedSubmissionCookies(cm, currentLoadUrl, apiVersion)
                        val valid = if (isMuseCookieValidForVersion(merged, apiVersion)) {
                            merged
                        } else {
                            null
                        }
                        completeOnce(valid)
                    }

                    cookieCollectPollRunnable = pollTask
                    cookieCollectTimeoutRunnable = timeoutTask
                    ui.postDelayed(pollTask, 650L)
                    ui.postDelayed(timeoutTask, 25_000L)
                } catch (_: Exception) {
                    completeOnce(null)
                }
            }
        }
    }

    private fun startCreateAndResetPipeline() {
        if (!AdminControlManager.hasValidMetaPaidAccess()) {
            refreshPaidApprovalUi()
            Toast.makeText(
                this,
                "9. META CREATE X68 চালাতে বৈধ Email অ্যাপ্রুভাল ও লিমিট প্রয়োজন!",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        if (isCreatingBatch || isCollectingCookie) {
            Toast.makeText(this, "নন-স্টপ কাজ চলছে! থামাতে ⏹ Stop চাপুন।", Toast.LENGTH_SHORT).show()
            return
        }

        val password = etPassword.text.toString().trim().ifEmpty { "MyStrongPass@2026" }
        if (password.length < 6) {
            Toast.makeText(this, "কমপক্ষে ৬ অক্ষরের পাসওয়ার্ড দিন!", Toast.LENGTH_SHORT).show()
            return
        }

        val threadCount = etBatchCount.text.toString().trim().toIntOrNull()
        if (threadCount == null || threadCount < MIN_BATCH) {
            etBatchCount.setText(DEFAULT_THREADS.toString())
            Toast.makeText(this, "Thread সংখ্যা কমপক্ষে 1 দিন!", Toast.LENGTH_SHORT).show()
            return
        }

        val remainingQuota = AdminControlManager.getRemainingMetaPaidQuota()
        if (!AdminControlManager.isCurrentUserAdmin() && remainingQuota <= 0) {
            refreshPaidApprovalUi()
            Toast.makeText(
                this,
                "আপনার অ্যাকাউন্ট লিমিট শেষ হয়ে গেছে!",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val apiVersion = getSelectedApiVersion()
        val isManualCookieMode = getSelectedCookieMode() == COOKIE_MODE_MANUAL
        val savedManualCookie = if (isManualCookieMode) getSavedManualCookie(apiVersion) else ""
        if (isManualCookieMode && !isMuseCookieValidForVersion(savedManualCookie, apiVersion)) {
            Toast.makeText(
                this,
                "⚠️ $apiVersion Manual Cookie সেভ করা নেই বা সঠিক নয়! Cookie সেট করুন অথবা Auto Cookie চালু করুন।",
                Toast.LENGTH_LONG
            ).show()
            showSetCookiesDialog()
            return
        }

        val proxyCfg = loadSavedProxyConfig()

        prefs.edit().putInt(KEY_BATCH_COUNT, threadCount).apply()
        mergeExtStorageJson(JSONObject().apply {
            put("saved_pass", password)
        })

        stopRequested = false
        isCollectingCookie = false
        isCreatingBatch = true
        activeStage1ProxyLabel = ""
        releaseActiveStage1ProxyClient()
        interruptActiveBatchThreads()
        destroyHiddenCookieCollector()

        if (!isManualCookieMode) {
            prefs.edit().putString(KEY_MUSE_COOKIE, "").apply()
        }
        parallelRowsContainer.removeAllViews()
        parallelRowsContainer.visibility = View.GONE

        tvStage1Status.text = if (proxyCfg.isValid()) {
            "♾️ ($apiVersion • $threadCount Thr): 🔌 Proxy কানেক্ট করার প্রস্তুতি..."
        } else if (isManualCookieMode) {
            "♾️ ($apiVersion • $threadCount Thr): ✍️ Manual Cookie প্রস্তুত হচ্ছে..."
        } else {
            "⏳ ($apiVersion • $threadCount Thr): Wait Collecting Meta Ai Cookie..."
        }
        tvStage1Status.setTextColor(Color.parseColor("#2DD4BF"))
        setCreateTicker(
            if (proxyCfg.isValid()) "🔌 Proxy কানেক্টের প্রস্তুতি চলছে ($threadCount Threads Non-Stop)..."
            else if (isManualCookieMode) "✍️ Manual Cookie দিয়ে $threadCount Threads Non-Stop শুরু হচ্ছে..."
            else "⏳ Wait Collecting Meta Ai $apiVersion Cookie...",
            "#2DD4BF"
        )
        updateCompactSummaryButtons()
        refreshCreateUi()

        fun proceedAfterProxyReady(connectedProxyClient: OkHttpClient?, activeProxyCfg: NewFacebookEngine.ProxyConfig) {
            if (stopRequested || isFinishing || isDestroyed) {
                isCreatingBatch = false
                isCollectingCookie = false
                activeStage1ProxyLabel = ""
                releaseActiveStage1ProxyClient()
                setCreateTicker("⏹ প্রসেস থামানো হয়েছে।", "#FBBF24")
                refreshCreateUi()
                return
            }

            if (isManualCookieMode) {
                setCreateTicker(
                    "✅ $apiVersion Manual Cookie রেডি! $threadCount Threads Non-Stop শুরু হচ্ছে...",
                    "#2DD4BF"
                )
                startParallelCreateAfterCookieReady(
                    museCookie = savedManualCookie,
                    password = password,
                    threadCount = threadCount,
                    apiVersion = apiVersion,
                    stage1ProxyClient = connectedProxyClient,
                    isManualCookieMode = true,
                    activeProxyCfg = activeProxyCfg
                )
                return
            }

            isCreatingBatch = false
            isCollectingCookie = true
            val cookieProxyTag = if (activeProxyCfg.isValid()) " (Proxy ON)" else ""
            tvStage1Status.text = "⏳ ($apiVersion • $threadCount Thr): Wait Collecting Meta Ai Cookie$cookieProxyTag..."
            tvStage1Status.setTextColor(Color.parseColor("#2DD4BF"))
            setCreateTicker("⏳ Wait Collecting Meta Ai $apiVersion Cookie$cookieProxyTag...", "#2DD4BF")
            refreshCreateUi()

            clearAutoCookieWebStorageOnly {
                if (stopRequested || isFinishing || isDestroyed) {
                    isCollectingCookie = false
                    activeStage1ProxyLabel = ""
                    releaseActiveStage1ProxyClient()
                    setCreateTicker("⏹ প্রসেস থামানো হয়েছে।", "#FBBF24")
                    refreshCreateUi()
                    return@clearAutoCookieWebStorageOnly
                }
                collectFreshMetaAiCookieFromHiddenWebView(apiVersion, activeProxyCfg) { collectedCookie ->
                    isCollectingCookie = false
                    if (stopRequested || isFinishing || isDestroyed) {
                        activeStage1ProxyLabel = ""
                        releaseActiveStage1ProxyClient()
                        setCreateTicker("⏹ প্রসেস থামানো হয়েছে।", "#FBBF24")
                        refreshCreateUi()
                        return@collectFreshMetaAiCookieFromHiddenWebView
                    }

                    val museCookie = collectedCookie.orEmpty()
                    if (!isMuseCookieValidForVersion(museCookie, apiVersion)) {
                        activeStage1ProxyLabel = ""
                        releaseActiveStage1ProxyClient()
                        tvStage1Status.text = "❌ ($apiVersion): Meta Ai Cookie পাওয়া যায়নি"
                        tvStage1Status.setTextColor(Color.parseColor("#F87171"))
                        setCreateTicker("❌ Meta Ai $apiVersion Cookie সংগ্রহ করা যায়নি। নেটওয়ার্ক চেক করে আবার চেষ্টা করুন।", "#F87171")
                        refreshCreateUi()
                        return@collectFreshMetaAiCookieFromHiddenWebView
                    }

                    prefs.edit().putString(KEY_MUSE_COOKIE, museCookie).apply()
                    setCreateTicker("✅ Meta Ai $apiVersion Auto Cookie সেট হয়েছে! $threadCount Threads Non-Stop শুরু হচ্ছে...", "#2DD4BF")
                    startParallelCreateAfterCookieReady(
                        museCookie = museCookie,
                        password = password,
                        threadCount = threadCount,
                        apiVersion = apiVersion,
                        stage1ProxyClient = connectedProxyClient,
                        isManualCookieMode = false,
                        activeProxyCfg = activeProxyCfg
                    )
                }
            }
        }

        if (proxyCfg.isValid()) {
            tvStage1Status.text = "♾️ ($apiVersion): 🔌 Proxy কানেক্ট হচ্ছে (${proxyCfg.host}:${proxyCfg.port})..."
            tvStage1Status.setTextColor(Color.parseColor("#FBBF24"))
            tvProxyStatus.text = "🔌 Proxy কানেক্ট হচ্ছে (${proxyCfg.host}:${proxyCfg.port})..."
            tvProxyStatus.setTextColor(Color.parseColor("#FBBF24"))
            setCreateTicker("🔌 Proxy কানেক্ট হচ্ছে (${proxyCfg.host}:${proxyCfg.port})...", "#FBBF24")
            refreshCreateUi()

            val proxyConnectThread = Thread {
                try {
                    val proxyTest = NewFacebookEngine.testProxy(proxyCfg)
                    val builtProxyClient = if (proxyTest.ok && !stopRequested) {
                        NewFacebookEngine.buildClient(null, proxyCfg)
                    } else {
                        null
                    }
                    ui.post {
                        if (isFinishing || isDestroyed) {
                            builtProxyClient?.let { c ->
                                try {
                                    bgCleanupExecutor.execute {
                                        try { c.connectionPool.evictAll() } catch (_: Exception) {}
                                        try { c.dispatcher.executorService.shutdown() } catch (_: Exception) {}
                                    }
                                } catch (_: Exception) {
                                }
                            }
                            return@post
                        }
                        if (!proxyTest.ok || stopRequested || builtProxyClient == null) {
                            isCreatingBatch = false
                            isCollectingCookie = false
                            activeStage1ProxyLabel = ""
                            releaseActiveStage1ProxyClient()
                            val errMsg = if (stopRequested) "Stopped" else proxyTest.error
                            tvStage1Status.text = "♾️ ($apiVersion): ❌ Proxy Connect Failed"
                            tvStage1Status.setTextColor(Color.parseColor("#F87171"))
                            tvProxyStatus.text = "❌ Proxy Connect Failed: $errMsg"
                            tvProxyStatus.setTextColor(Color.parseColor("#F87171"))
                            setCreateTicker("❌ Proxy কানেক্ট হয়নি: $errMsg — Create বন্ধ রয়েছে।", "#F87171")
                            if (!stopRequested) {
                                Toast.makeText(this@MetaCreateX68Activity, "❌ Proxy কানেক্ট ব্যর্থ: $errMsg", Toast.LENGTH_LONG).show()
                            }
                            refreshCreateUi()
                            return@post
                        }

                        var updatedProxyCfg = proxyCfg
                        if (proxyTest.countryLabel.isNotEmpty() && proxyTest.countryLabel != proxyCfg.lastCountry) {
                            updatedProxyCfg = proxyCfg.copy(lastCountry = proxyTest.countryLabel)
                            cachedProxyConfig = updatedProxyCfg
                            prefs.edit().putString(KEY_PROXY_COUNTRY, proxyTest.countryLabel).apply()
                        }
                        activeStage1ProxyLabel = proxyTest.countryLabel.ifEmpty { "${proxyCfg.host}:${proxyCfg.port}" }
                        activeStage1ProxyClient = builtProxyClient
                        updateCompactSummaryButtons()
                        setCreateTicker(
                            "✅ Proxy Connected: ${proxyTest.countryLabel} (${proxyTest.ip}) — $threadCount Threads Non-Stop চলবে!",
                            "#2DD4BF"
                        )
                        proceedAfterProxyReady(builtProxyClient, updatedProxyCfg)
                    }
                } catch (t: Throwable) {
                    ui.post {
                        if (isFinishing || isDestroyed) return@post
                        isCreatingBatch = false
                        isCollectingCookie = false
                        activeStage1ProxyLabel = ""
                        releaseActiveStage1ProxyClient()
                        val errMsg = t.message?.takeIf { it.isNotBlank() } ?: "Proxy connection error"
                        tvStage1Status.text = "♾️ ($apiVersion): ❌ Proxy Connect Failed"
                        tvStage1Status.setTextColor(Color.parseColor("#F87171"))
                        tvProxyStatus.text = "❌ Proxy Connect Failed: $errMsg"
                        tvProxyStatus.setTextColor(Color.parseColor("#F87171"))
                        setCreateTicker("❌ Proxy কানেক্ট হয়নি: $errMsg — Create বন্ধ রয়েছে।", "#F87171")
                        refreshCreateUi()
                    }
                }
            }
            activeBatchThreads.add(proxyConnectThread)
            proxyConnectThread.start()
        } else {
            activeStage1ProxyLabel = ""
            releaseActiveStage1ProxyClient()
            updateCompactSummaryButtons()
            proceedAfterProxyReady(null, proxyCfg)
        }
    }

    private fun startParallelCreateAfterCookieReady(
        museCookie: String,
        password: String,
        threadCount: Int,
        apiVersion: String = getSelectedApiVersion(),
        stage1ProxyClient: OkHttpClient? = null,
        isManualCookieMode: Boolean = false,
        activeProxyCfg: NewFacebookEngine.ProxyConfig = loadSavedProxyConfig()
    ) {
        if (stopRequested || isFinishing || isDestroyed) {
            isCreatingBatch = false
            activeStage1ProxyLabel = ""
            releaseActiveStage1ProxyClient()
            refreshCreateUi()
            return
        }
        isCreatingBatch = true
        updateCompactSummaryButtons()
        refreshCreateUi()

        val d = resources.displayMetrics.density
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        val emails = AtomicReferenceArray<String>(threadCount)
        val threadRegions = AtomicReferenceArray<String>(threadCount)
        val threadCycles = IntArray(threadCount) { 0 }
        for (idx in 0 until threadCount) {
            emails.set(idx, "")
            threadRegions.set(idx, resolveMetaJurisdictionForThread())
        }
        val rowViews = mutableListOf<TextView>()

        parallelRowsContainer.removeAllViews()
        parallelRowsContainer.visibility = View.VISIBLE

        for (i in 0 until threadCount) {
            val tv = TextView(this).apply {
                text = "⏳ [T${i + 1}•#0•${threadRegions.get(i)}] Starting Non-Stop Thread..."
                textSize = 10.5f
                typeface = monoFont
                setTextColor(Color.parseColor("#CBD5E1"))
                setBackgroundResource(R.drawable.bg_row_item)
                maxLines = 4
                ellipsize = TextUtils.TruncateAt.END
                setPadding((8 * d).toInt(), (5 * d).toInt(), (8 * d).toInt(), (5 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (4 * d).toInt() }
                setOnClickListener {
                    val fullMsg = text?.toString().orEmpty()
                    if (fullMsg.isNotEmpty()) {
                        AlertDialog.Builder(this@MetaCreateX68Activity)
                            .setTitle("Thread ${i + 1} Status")
                            .setMessage(fullMsg)
                            .setPositiveButton("Copy") { _, _ ->
                                copyTextToClipboard("Thread${i + 1}X68Log", fullMsg, "✅ কপি হয়েছে!")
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
            val cyc = if (index in threadCycles.indices) threadCycles[index] else 0
            val reg = threadRegions.get(index) ?: "US"
            val mailLabel = emails.get(index).takeIf { !it.isNullOrEmpty() } ?: "Temp Mail"
            ui.post {
                if (isFinishing || isDestroyed) return@post
                if (index in rowViews.indices) {
                    rowViews[index].text = "$icon [T${index + 1}•#$cyc•$reg] $mailLabel\n   ↳ $detail"
                    rowViews[index].setTextColor(Color.parseColor(colorHex))
                }
            }
        }

        val createdCount = AtomicInteger(0)
        val resetOkCount = AtomicInteger(0)
        val activeMuseCookieRef = AtomicReference(museCookie)
        val cookieRefreshLock = Any()
        val lastCookieRefreshAt = AtomicLong(System.currentTimeMillis())

        fun refreshStage1Header() {
            val c = createdCount.get()
            val r = resetOkCount.get()
            ui.post {
                if (isFinishing || isDestroyed) return@post
                tvStage1Status.text = "♾️ ($apiVersion • $threadCount Thr Non-Stop): Created $c • Reset OK: $r"
                tvStage1Status.setTextColor(Color.parseColor("#2DD4BF"))
                refreshCreateUi()
            }
        }

        fun isLikelyCookieExpiryMsg(msg: String): Boolean {
            val low = msg.lowercase(Locale.ROOT)
            return low.contains("http 401") ||
                low.contains("http 403") ||
                low.contains("authflowexpired") ||
                low.contains("unauthorized") ||
                low.contains("csrf") ||
                low.contains("cookie") ||
                low.contains("session")
        }

        fun tryRefreshAutoCookieIfNeeded(threadIdx: Int): String? {
            if (isManualCookieMode || stopRequested || isFinishing || isDestroyed) return null
            synchronized(cookieRefreshLock) {
                if (stopRequested || isFinishing || isDestroyed) return null
                val now = System.currentTimeMillis()
                if (now - lastCookieRefreshAt.get() < 20_000L) {
                    return activeMuseCookieRef.get()
                }
                updateRow(threadIdx, "🍪", "Refreshing Auto Cookie...", "#FBBF24")
                setCreateTicker("🍪 Auto Cookie রিফ্রেশ হচ্ছে (Non-Stop চালু আছে)...", "#FBBF24")

                val refreshedRef = AtomicReference<String?>(null)
                val refreshLatch = CountDownLatch(1)
                clearAutoCookieWebStorageOnly {
                    if (stopRequested || isFinishing || isDestroyed) {
                        refreshLatch.countDown()
                        return@clearAutoCookieWebStorageOnly
                    }
                    collectFreshMetaAiCookieFromHiddenWebView(apiVersion, activeProxyCfg) { newCookie ->
                        if (!newCookie.isNullOrEmpty() && isMuseCookieValidForVersion(newCookie, apiVersion)) {
                            refreshedRef.set(newCookie)
                        }
                        refreshLatch.countDown()
                    }
                }
                try {
                    refreshLatch.await(35L, TimeUnit.SECONDS)
                } catch (_: InterruptedException) {
                    return null
                }
                val newCookie = refreshedRef.get()
                if (!newCookie.isNullOrEmpty()) {
                    activeMuseCookieRef.set(newCookie)
                    lastCookieRefreshAt.set(System.currentTimeMillis())
                    prefs.edit().putString(KEY_MUSE_COOKIE, newCookie).apply()
                    setCreateTicker("✅ Auto Cookie রিফ্রেশ হয়েছে! $threadCount Threads Non-Stop চলছে...", "#2DD4BF")
                    return newCookie
                }
                return null
            }
        }

        refreshStage1Header()

        val coordinator = Thread {
            var activeProxyClient: OkHttpClient? = stage1ProxyClient
            try {
                val proxyTag = if (activeStage1ProxyLabel.isNotEmpty()) " [Proxy ON: $activeStage1ProxyLabel]" else ""
                setCreateTicker(
                    "♾️ $threadCount টি থ্রেডে$proxyTag Non-Stop Create + Pass Reset চলছে — Stop না করা পর্যন্ত চলবে!",
                    "#2DD4BF"
                )

                val latch = CountDownLatch(threadCount)
                for (i in 0 until threadCount) {
                    val worker = Thread {
                        try {
                            if (i > 0) {
                                try {
                                    Thread.sleep(minOf(i * 450L, 4500L))
                                } catch (_: InterruptedException) {
                                    return@Thread
                                }
                            }

                            var cycle = 0
                            var terminatedByAccessDenied = false
                            while (!stopRequested && !isFinishing && !isDestroyed) {
                                if (!AdminControlManager.isCurrentUserAdmin() && AdminControlManager.getRemainingMetaPaidQuota() <= 0) {
                                    stopRequested = true
                                    updateRow(i, "⚠️", "Account Quota Finished — Stopping...", "#FBBF24")
                                    break
                                }

                                cycle++
                                threadCycles[i] = cycle
                                val regionCode = resolveMetaJurisdictionForThread()
                                threadRegions.set(i, regionCode)
                                emails.set(i, "")

                                try {
                                    updateRow(i, "📧", "Creating tempfastmail.com account...", "#5EEAD4")
                                    val mailAcc = MetaCreator.createTempMailAccount(this@MetaCreateX68Activity)
                                    if (mailAcc == null) {
                                        updateRow(i, "❌", "Temp Mail তৈরি ব্যর্থ! Retrying next...", "#F87171")
                                    } else if (!stopRequested) {
                                        val email = mailAcc.email
                                        emails.set(i, email)
                                        val isV2 = apiVersion == API_VERSION_V2
                                        var currentCookie = activeMuseCookieRef.get().orEmpty()
                                        var museSessV1 = if (isV2) null else MetaCreator.buildPlatformMuseSession(currentCookie)
                                        var museSessV2 = if (isV2) MetaCreator.buildGadgetsMuseSession(currentCookie) else null

                                        if ((isV2 && museSessV2 == null) || (!isV2 && museSessV1 == null)) {
                                            val refreshed = tryRefreshAutoCookieIfNeeded(i)
                                            if (!refreshed.isNullOrEmpty()) {
                                                currentCookie = refreshed
                                                museSessV1 = if (isV2) null else MetaCreator.buildPlatformMuseSession(currentCookie)
                                                museSessV2 = if (isV2) MetaCreator.buildGadgetsMuseSession(currentCookie) else null
                                            }
                                        }

                                        if ((isV2 && museSessV2 == null) || (!isV2 && museSessV1 == null)) {
                                            updateRow(i, "❌", "Invalid Meta Ai $apiVersion Cookie", "#F87171")
                                        } else {
                                            updateRow(i, "🔄", "Initializing Meta Ai $apiVersion Session...", "#5EEAD4")
                                            var bootRes = if (isV2) {
                                                MetaCreator.gadgetsMuseBootstrap(museSessV2!!, activeProxyClient)
                                            } else {
                                                MetaCreator.platformMuseBootstrap(museSessV1!!, activeProxyClient)
                                            }
                                            if (!bootRes.ok && !stopRequested) {
                                                if (!isManualCookieMode && isLikelyCookieExpiryMsg(bootRes.message)) {
                                                    val refreshed = tryRefreshAutoCookieIfNeeded(i)
                                                    if (!refreshed.isNullOrEmpty()) {
                                                        museSessV1 = if (isV2) null else MetaCreator.buildPlatformMuseSession(refreshed)
                                                        museSessV2 = if (isV2) MetaCreator.buildGadgetsMuseSession(refreshed) else null
                                                    }
                                                } else {
                                                    Thread.sleep(900L)
                                                }
                                                if (!stopRequested && ((isV2 && museSessV2 != null) || (!isV2 && museSessV1 != null))) {
                                                    bootRes = if (isV2) {
                                                        MetaCreator.gadgetsMuseBootstrap(museSessV2!!, activeProxyClient)
                                                    } else {
                                                        MetaCreator.platformMuseBootstrap(museSessV1!!, activeProxyClient)
                                                    }
                                                }
                                            }

                                            if (!bootRes.ok) {
                                                updateRow(i, "❌", "Session Fail: ${bootRes.message}", "#F87171")
                                            } else if (!stopRequested) {
                                                updateRow(i, "📨", "Meta Ai $apiVersion Send OTP [$regionCode]...", "#5EEAD4")
                                                var sendRes = if (isV2) {
                                                    MetaCreator.gadgetsMuseSendOtp(museSessV2!!, email, regionCode, activeProxyClient)
                                                } else {
                                                    MetaCreator.platformMuseSendOtp(museSessV1!!, email, regionCode, activeProxyClient)
                                                }
                                                if (!sendRes.ok && !stopRequested) {
                                                    if (!isManualCookieMode && isLikelyCookieExpiryMsg(sendRes.message)) {
                                                        tryRefreshAutoCookieIfNeeded(i)
                                                    } else {
                                                        Thread.sleep(1000L)
                                                    }
                                                    if (!stopRequested) {
                                                        sendRes = if (isV2) {
                                                            MetaCreator.gadgetsMuseSendOtp(museSessV2!!, email, regionCode, activeProxyClient)
                                                        } else {
                                                            MetaCreator.platformMuseSendOtp(museSessV1!!, email, regionCode, activeProxyClient)
                                                        }
                                                    }
                                                }

                                                if (!sendRes.ok) {
                                                    updateRow(i, "❌", "Send OTP Fail: ${sendRes.message}", "#F87171")
                                                    if (MetaCreateRateGuard.isDeniedErrorMessage(sendRes.message) &&
                                                        MetaCreateRateGuard.isQuotaReached(this@MetaCreateX68Activity)
                                                    ) {
                                                        terminatedByAccessDenied = true
                                                    }
                                                } else if (!stopRequested) {
                                                    updateRow(i, "⏳", "Waiting 6-Digit Create OTP...", "#FBBF24")
                                                    Thread.sleep(3000L)

                                                    var accountCreated = false
                                                    var v2VerifyViaReset = false
                                                    var usedCreateOtp = ""
                                                    var createFailReason = ""
                                                    val triedCreateCodes = mutableSetOf<String>()
                                                    val maxCreateAttempts = 20

                                                    for (attempt in 1..maxCreateAttempts) {
                                                        if (stopRequested) break
                                                        updateRow(i, "📩", "Create 6-OTP Check (Direct $attempt/$maxCreateAttempts)...", "#5EEAD4")

                                                        val mailRes = MetaCreator.fetchMuseCreateOtpFromTempMail(
                                                            this@MetaCreateX68Activity,
                                                            email,
                                                            triedCreateCodes
                                                        )
                                                        if (!mailRes.ok && mailRes.error.isNotEmpty()) {
                                                            createFailReason = "Mail Error: ${mailRes.error}"
                                                            updateRow(i, "📩", "Create 6-OTP Check (Direct $attempt/$maxCreateAttempts • ${mailRes.error})", "#FBBF24")
                                                        } else if (mailRes.ok && mailRes.loginOtp.isNotEmpty()) {
                                                            val createOtp = mailRes.loginOtp
                                                            triedCreateCodes.add(createOtp)
                                                            val proxyBadge = if (activeProxyClient != null) " [Proxy]" else ""
                                                            updateRow(i, "🔑", "Confirming 6-Digit OTP$proxyBadge ($createOtp)...", "#38BDF8")

                                                            val confRes = if (isV2) {
                                                                MetaCreator.gadgetsMuseConfirmOtp(museSessV2!!, createOtp, activeProxyClient)
                                                            } else {
                                                                MetaCreator.platformMuseConfirmOtp(museSessV1!!, createOtp, activeProxyClient)
                                                            }
                                                            if (confRes.ok) {
                                                                updateRow(i, "📝", "Registering Account (Arafat Bhai)...", "#38BDF8")
                                                                val regRes = if (isV2) {
                                                                    MetaCreator.gadgetsMuseRegisterCompletion(
                                                                        museSessV2!!,
                                                                        "Arafat",
                                                                        "Bhai",
                                                                        "2004-11-29",
                                                                        activeProxyClient
                                                                    )
                                                                } else {
                                                                    MetaCreator.platformMuseRegisterCompletion(
                                                                        museSessV1!!,
                                                                        "Arafat",
                                                                        "Bhai",
                                                                        "2000-11-28",
                                                                        activeProxyClient
                                                                    )
                                                                }
                                                                if (regRes.ok) {
                                                                    accountCreated = true
                                                                    usedCreateOtp = createOtp
                                                                    createdCount.incrementAndGet()
                                                                    refreshStage1Header()
                                                                    updateRow(i, "✅", "Meta Ai $apiVersion Created ($createOtp)! Starting Pass Reset...", "#2DD4BF")
                                                                    break
                                                                } else if (isV2 && !(MetaCreateRateGuard.isDeniedErrorMessage(regRes.message) &&
                                                                        MetaCreateRateGuard.isQuotaReached(this@MetaCreateX68Activity))
                                                                ) {
                                                                    accountCreated = true
                                                                    v2VerifyViaReset = true
                                                                    usedCreateOtp = createOtp
                                                                    updateRow(
                                                                        i,
                                                                        "⚠️",
                                                                        "V2 Register Msg (${regRes.message.take(65)}) → Trying Pass Reset...",
                                                                        "#FBBF24"
                                                                    )
                                                                    break
                                                                } else {
                                                                    createFailReason = "Register Fail: ${regRes.message}"
                                                                    updateRow(i, "❌", createFailReason, "#F87171")
                                                                    if (MetaCreateRateGuard.isDeniedErrorMessage(regRes.message) &&
                                                                        MetaCreateRateGuard.isQuotaReached(this@MetaCreateX68Activity)
                                                                    ) {
                                                                        terminatedByAccessDenied = true
                                                                    }
                                                                    break
                                                                }
                                                            } else {
                                                                val msgLower = confRes.message.lowercase(Locale.ROOT)
                                                                val isFatalConfirm = msgLower.contains("http 403") ||
                                                                    msgLower.contains("http 401") ||
                                                                    msgLower.contains("http 500") ||
                                                                    msgLower.contains("registrationblocked") ||
                                                                    msgLower.contains("registrationdisabled") ||
                                                                    msgLower.contains("authflowexpired") ||
                                                                    msgLower.contains("toomanyattempts") ||
                                                                    msgLower.contains("completionhandleinvalid")
                                                                if (isFatalConfirm) {
                                                                    if (!isManualCookieMode && (msgLower.contains("http 401") || msgLower.contains("http 403") || msgLower.contains("authflowexpired"))) {
                                                                        tryRefreshAutoCookieIfNeeded(i)
                                                                    }
                                                                    if (isV2) {
                                                                        accountCreated = true
                                                                        v2VerifyViaReset = true
                                                                        usedCreateOtp = createOtp
                                                                        updateRow(
                                                                            i,
                                                                            "⚠️",
                                                                            "V2 Confirm Msg (${confRes.message.take(65)}) → Trying Pass Reset...",
                                                                            "#FBBF24"
                                                                        )
                                                                        break
                                                                    }
                                                                    createFailReason = "Confirm Fail: ${confRes.message}"
                                                                    updateRow(i, "❌", createFailReason, "#F87171")
                                                                    break
                                                                }
                                                                createFailReason = "Confirm Retry (${confRes.message})"
                                                                updateRow(i, "⚠️", createFailReason, "#FBBF24")
                                                            }
                                                        } else if (mailRes.ok && mailRes.totalMessages > 0) {
                                                            updateRow(i, "📩", "Create 6-OTP Check (Direct $attempt/$maxCreateAttempts • Mail: ${mailRes.totalMessages})", "#5EEAD4")
                                                        }

                                                        if (attempt < maxCreateAttempts && !stopRequested) {
                                                            Thread.sleep(2800L)
                                                        }
                                                    }

                                                    if (!accountCreated) {
                                                        if (!stopRequested) {
                                                            updateRow(
                                                                i,
                                                                "❌",
                                                                createFailReason.ifEmpty { "Create Failed (No 6-Digit OTP)" },
                                                                "#F87171"
                                                            )
                                                        }
                                                    } else if (!stopRequested) {
                                                        // =====================================================
                                                        // PART B: META PASSWORD RESET
                                                        // =====================================================
                                                        Thread.sleep(1200L)

                                                        val resetSess = MetaCreator.MetaResetSession(activeProxyClient)
                                                        updateRow(i, "🔍", "Reset Step 1: Searching Account...", "#5EEAD4")
                                                        var s1 = resetSess.step1HandleForgot(email)
                                                        if (!s1.ok && !stopRequested) {
                                                            for (retry in 1..2) {
                                                                Thread.sleep(1500L)
                                                                if (stopRequested) break
                                                                s1 = resetSess.step1HandleForgot(email)
                                                                if (s1.ok) break
                                                            }
                                                        }
                                                        if (!s1.ok) {
                                                            if (!stopRequested) {
                                                                val failLabel = if (v2VerifyViaReset) {
                                                                    "V2 Not Created / Reset Fail: ${s1.message}"
                                                                } else {
                                                                    "Reset Search Fail: ${s1.message}"
                                                                }
                                                                updateRow(i, "❌", failLabel, "#F87171")
                                                            }
                                                        } else if (!stopRequested) {
                                                            if (v2VerifyViaReset) {
                                                                createdCount.incrementAndGet()
                                                                refreshStage1Header()
                                                                updateRow(i, "✅", "V2 Account Found! Sending Reset OTP...", "#2DD4BF")
                                                            }

                                                            updateRow(i, "📨", "Reset Step 2: Sending Reset OTP...", "#5EEAD4")
                                                            var s2 = resetSess.step2SendNonce()
                                                            if (!s2.ok && !stopRequested) {
                                                                Thread.sleep(1200L)
                                                                if (!stopRequested) {
                                                                    s2 = resetSess.step2SendNonce()
                                                                }
                                                            }
                                                            if (!s2.ok) {
                                                                if (!stopRequested) {
                                                                    updateRow(i, "❌", "Reset Send OTP Fail: ${s2.message}", "#F87171")
                                                                }
                                                            } else if (!stopRequested) {
                                                                updateRow(i, "⏳", "Waiting Reset OTP (8-Digit / Code)...", "#FBBF24")
                                                                Thread.sleep(3200L)

                                                                var passwordResetOk = false
                                                                var resetFailReason = ""
                                                                val triedResetCodes = mutableSetOf<String>()
                                                                if (usedCreateOtp.isNotEmpty()) triedResetCodes.add(usedCreateOtp)
                                                                val maxResetAttempts = 20

                                                                for (attempt in 1..maxResetAttempts) {
                                                                    if (stopRequested) break
                                                                    updateRow(i, "📩", "Reset OTP Check (Direct $attempt/$maxResetAttempts)...", "#5EEAD4")

                                                                    val resetMailRes = MetaCreator.fetchMetaResetOtpFromTempMail(
                                                                        this@MetaCreateX68Activity,
                                                                        email,
                                                                        triedResetCodes
                                                                    )
                                                                    if (resetMailRes.checkpointDetected) {
                                                                        resetFailReason = "Account Checkpointed (Confirm Human)"
                                                                        updateRow(i, "⚠️", resetFailReason, "#F87171")
                                                                        break
                                                                    } else if (!resetMailRes.ok && resetMailRes.error.isNotEmpty()) {
                                                                        resetFailReason = "Reset Mail Error: ${resetMailRes.error}"
                                                                        updateRow(i, "📩", "Reset OTP Check (Direct $attempt/$maxResetAttempts • ${resetMailRes.error})", "#FBBF24")
                                                                    } else if (resetMailRes.ok && resetMailRes.loginOtp.isNotEmpty()) {
                                                                        val resetOtp = resetMailRes.loginOtp
                                                                        triedResetCodes.add(resetOtp)
                                                                        updateRow(i, "🔐", "Verifying Reset OTP ($resetOtp)...", "#38BDF8")

                                                                        val s3 = resetSess.step3ValidateNonce(resetOtp)
                                                                        if (s3.ok) {
                                                                            updateRow(i, "🔒", "Updating Password → $password...", "#FCD34D")
                                                                            val s4 = resetSess.step4UpdatePassword(password)
                                                                            if (s4.ok) {
                                                                                passwordResetOk = true
                                                                                resetOkCount.incrementAndGet()
                                                                                val accountLine = "$email $password"
                                                                                synchronized(latestCreatedEmails) {
                                                                                    if (!latestCreatedEmails.contains(email)) {
                                                                                        latestCreatedEmails.add(email)
                                                                                        prefs.edit()
                                                                                            .putString(KEY_CREATED_EMAILS, latestCreatedEmails.joinToString("\n"))
                                                                                            .apply()
                                                                                    }
                                                                                }
                                                                                synchronized(completedAccountsList) {
                                                                                    if (!completedAccountsList.contains(accountLine)) {
                                                                                        completedAccountsList.add(accountLine)
                                                                                        prefs.edit()
                                                                                            .putString(KEY_COMPLETED_ACCOUNTS, completedAccountsList.joinToString("\n"))
                                                                                            .apply()
                                                                                    }
                                                                                }
                                                                                AdminControlManager.consumeMetaPaidSuccessSlot(this@MetaCreateX68Activity) { res ->
                                                                                    ui.post {
                                                                                        if (isFinishing || isDestroyed) return@post
                                                                                        res.onSuccess {
                                                                                            refreshPaidApprovalUi()
                                                                                            if (!AdminControlManager.isCurrentUserAdmin() && AdminControlManager.getRemainingMetaPaidQuota() <= 0) {
                                                                                                stopRequested = true
                                                                                            }
                                                                                        }
                                                                                    }
                                                                                }
                                                                                refreshStage1Header()
                                                                                updateRow(
                                                                                    i,
                                                                                    "🎉",
                                                                                    "Saved OK ($resetOtp)! Next account starting...",
                                                                                    "#4ADE80"
                                                                                )
                                                                                break
                                                                            } else {
                                                                                resetFailReason = "Pass Change Fail: ${s4.message}"
                                                                                updateRow(i, "❌", resetFailReason, "#F87171")
                                                                                break
                                                                            }
                                                                        } else {
                                                                            resetFailReason = "Reset OTP Retry (${s3.message})"
                                                                            updateRow(i, "⚠️", resetFailReason, "#FBBF24")
                                                                        }
                                                                    } else if (resetMailRes.ok && resetMailRes.totalMessages > 0) {
                                                                        updateRow(i, "📩", "Reset OTP Check (Direct $attempt/$maxResetAttempts • Mail: ${resetMailRes.totalMessages})", "#5EEAD4")
                                                                    }

                                                                    if (attempt < maxResetAttempts && !stopRequested) {
                                                                        Thread.sleep(3000L)
                                                                    }
                                                                }

                                                                if (!passwordResetOk && !stopRequested) {
                                                                    updateRow(
                                                                        i,
                                                                        "❌",
                                                                        resetFailReason.ifEmpty { "Pass Reset Failed (No Reset OTP)" },
                                                                        "#F87171"
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } catch (_: InterruptedException) {
                                    break
                                } catch (t: Throwable) {
                                    if (!stopRequested) {
                                        updateRow(i, "❌", "Error: ${t.message} — Next cycle...", "#F87171")
                                    }
                                }

                                if (terminatedByAccessDenied || stopRequested || isFinishing || isDestroyed) break
                                try {
                                    Thread.sleep(1200L)
                                } catch (_: InterruptedException) {
                                    break
                                }
                            }

                            if (!terminatedByAccessDenied) {
                                updateRow(i, "⏹", "Stopped (Total Cycles: $cycle)", "#94A3B8")
                            }
                        } finally {
                            latch.countDown()
                        }
                    }
                    activeBatchThreads.add(worker)
                    worker.start()
                }

                try {
                    latch.await()
                } catch (_: InterruptedException) {
                }

                // Cleanup Proxy after stop
                activeStage1ProxyLabel = ""
                val clientToEvict = activeProxyClient
                activeProxyClient = null
                if (clientToEvict != null) {
                    try {
                        bgCleanupExecutor.execute {
                            try { clientToEvict.connectionPool.evictAll() } catch (_: Exception) {}
                            try { clientToEvict.dispatcher.executorService.shutdown() } catch (_: Exception) {}
                        }
                    } catch (_: Exception) {
                    }
                }
                releaseActiveStage1ProxyClient()

                val completedSnap = synchronized(completedAccountsList) { completedAccountsList.toList() }
                val finalCreated = createdCount.get()
                val finalResetOk = resetOkCount.get()
                isCreatingBatch = false

                ui.post {
                    if (isFinishing || isDestroyed) return@post
                    updateCompactSummaryButtons()
                    refreshCreateUi()
                    refreshPaidApprovalUi()
                    tvStage1Status.text = "⏹ ($apiVersion • $threadCount Thr): Stopped • Created $finalCreated • Reset OK: $finalResetOk"
                    tvStage1Status.setTextColor(Color.parseColor(if (finalResetOk > 0) "#4ADE80" else "#FBBF24"))
                    if (finalResetOk > 0 && completedSnap.isNotEmpty()) {
                        val joined = completedSnap.joinToString("\n")
                        copyTextToClipboard(
                            "MetaCreateX68Accounts",
                            joined,
                            "⏹ Non-Stop বন্ধ হয়েছে! মোট ${completedSnap.size}টি অ্যাকাউন্ট Copy হয়েছে!"
                        )
                        setCreateTicker(
                            "⏹ Non-Stop বন্ধ হয়েছে! এই সেশনে Reset OK: $finalResetOk টি • মোট সেভড: ${completedSnap.size} টি।",
                            "#4ADE80"
                        )
                    } else {
                        setCreateTicker("⏹ Non-Stop প্রসেস বন্ধ হয়েছে। (Created: $finalCreated • Reset OK: $finalResetOk)", "#FBBF24")
                    }
                }
            } catch (t: Throwable) {
                isCreatingBatch = false
                setCreateTicker("❌ Error: ${t.message}", "#F87171")
                ui.post {
                    if (!isFinishing && !isDestroyed) refreshCreateUi()
                }
            } finally {
                activeStage1ProxyLabel = ""
                val clientToEvict = activeProxyClient
                activeProxyClient = null
                if (clientToEvict != null) {
                    try {
                        bgCleanupExecutor.execute {
                            try { clientToEvict.connectionPool.evictAll() } catch (_: Exception) {}
                            try { clientToEvict.dispatcher.executorService.shutdown() } catch (_: Exception) {}
                        }
                    } catch (_: Exception) {
                    }
                }
                releaseActiveStage1ProxyClient()
                synchronized(activeBatchThreads) {
                    activeBatchThreads.clear()
                }
                ui.post {
                    if (!isFinishing && !isDestroyed) {
                        updateCompactSummaryButtons()
                        refreshCreateUi()
                    }
                }
            }
        }
        activeBatchThreads.add(coordinator)
        coordinator.start()
    }

    private fun stopAllProcesses() {
        stopRequested = true
        isCollectingCookie = false
        isCreatingBatch = false
        activeStage1ProxyLabel = ""
        releaseActiveStage1ProxyClient()
        interruptActiveBatchThreads()
        destroyHiddenCookieCollector()
        clearWebViewProxyOverride(null)
        setCreateTicker("⏹ প্রসেস থামানো হয়েছে।", "#94A3B8")
        refreshCreateUi()
    }

    private fun expireRemainingMetaCookies(cm: CookieManager) {
        val urlsAndDomains = listOf(
            SecureApiVault.museHomeUrl() to ".muse.ai",
            SecureApiVault.platformMuseBase() to ".muse.ai",
            SecureApiVault.gadgetsMuseBase() to ".muse.ai",
            SecureApiVault.authMetaOrigin() to ".meta.com",
            SecureApiVault.metaCom() to ".meta.com"
        )
        for ((url, parentDomain) in urlsAndDomains) {
            try {
                val raw = cm.getCookie(url).orEmpty().trim()
                if (raw.isEmpty()) continue
                raw.split(";").forEach { part ->
                    val eq = part.indexOf('=')
                    if (eq > 0) {
                        val name = part.substring(0, eq).trim()
                        if (name.isNotEmpty()) {
                            cm.setCookie(url, "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0; Path=/")
                            cm.setCookie(url, "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0; Path=/; Domain=$parentDomain")
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        try {
            cm.flush()
        } catch (_: Exception) {
        }
    }

    private fun clearAutoCookieWebStorageOnly(onComplete: () -> Unit) {
        ui.post {
            if (isFinishing || isDestroyed) return@post
            try {
                WebStorage.getInstance().deleteAllData()
                WebViewDatabase.getInstance(applicationContext).clearFormData()
                @Suppress("DEPRECATION")
                WebViewDatabase.getInstance(applicationContext).clearHttpAuthUsernamePassword()
            } catch (_: Exception) {
            }
            val defaultCm = CookieManager.getInstance()
            expireRemainingMetaCookies(defaultCm)
            defaultCm.removeSessionCookies(null)
            defaultCm.removeAllCookies {
                if (isFinishing || isDestroyed) return@removeAllCookies
                expireRemainingMetaCookies(defaultCm)
                defaultCm.flush()
                ui.postDelayed({
                    if (!isFinishing && !isDestroyed) {
                        onComplete()
                    }
                }, 120L)
            }
        }
    }

    private fun readExtStorageJson(): JSONObject {
        synchronized(storageLock) {
            val raw = prefs.getString(KEY_STORAGE_JSON, "{}") ?: "{}"
            return try {
                JSONObject(raw)
            } catch (_: Exception) {
                JSONObject()
            }
        }
    }

    private fun mergeExtStorageJson(patch: JSONObject) {
        synchronized(storageLock) {
            val current = readExtStorageJson()
            val keys = patch.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                current.put(k, patch.get(k))
            }
            prefs.edit().putString(KEY_STORAGE_JSON, current.toString()).apply()
        }
        ui.post {
            if (!isFinishing && !isDestroyed) refreshCreateUi()
        }
    }

    private fun refreshCreateUi() {
        if (!::btnStartCreate.isInitialized) return
        val anyRunning = isCreatingBatch || isCollectingCookie

        val completedCopy = synchronized(completedAccountsList) { completedAccountsList.toList() }

        btnStopCreate.visibility = if (anyRunning) View.VISIBLE else View.GONE
        btnStartCreate.isEnabled = !anyRunning
        btnStartCreate.alpha = if (btnStartCreate.isEnabled) 1f else 0.55f
        updateCompactSummaryButtons()

        if (completedCopy.isNotEmpty()) {
            finalAccountsCard.visibility = View.VISIBLE
            tvFinalAccountsTitle.text = if (anyRunning) {
                "⚡ Real-Time Saved (Email Password: ${completedCopy.size})..."
            } else {
                "✅ Completed Accounts (Email Password: ${completedCopy.size})"
            }
            etFinalAccounts.setText(completedCopy.joinToString("\n"))
            btnCopyFinalAccounts.text = "📋 COPY EMAIL & PASS (${completedCopy.size})"
        } else {
            finalAccountsCard.visibility = View.GONE
            etFinalAccounts.setText("")
        }
    }

    private fun setCreateTicker(msg: String, colorHex: String) {
        ui.post {
            if (isFinishing || isDestroyed) return@post
            tvCreateTicker.text = msg
            tvCreateTicker.setTextColor(Color.parseColor(colorHex))
        }
    }

    private fun copyTextToClipboard(label: String, text: String, toastMsg: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(this, toastMsg, Toast.LENGTH_SHORT).show()
    }
}
