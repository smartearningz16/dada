package com.my.apk

import android.annotation.SuppressLint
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
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.webkit.ProfileStore
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewMediaIntegrityApiStatusConfig
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.util.Collections
import java.util.Locale
import java.util.concurrent.Executors
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class IgCreate8Activity : AppCompatActivity() {

    companion object {
        private const val PREFS_NAME = "ig_create_8_prefs"
        private const val KEY_EMAILS_INPUT = "ig8_emails_input"
        private const val KEY_PASSWORD = "ig8_saved_password"
        private const val KEY_SELECTED_COUNTRY = "ig8_selected_phone_country"
        private const val KEY_COMPLETED_ACCOUNTS = "ig8_completed_accounts"
        private const val DEFAULT_PASSWORD = "MySecret@123"
        private const val INCOG_PREFIX = "incog_ig8_"

        private const val MODE_IDLE = "idle"
        private const val MODE_SETUP_2FA = "setup_2fa"

        private val MUSE_START_URL get() = SecureApiVault.museReferer()
        private val TWO_FACTOR_URL get() = SecureApiVault.metaTwoFactorUrl()
        private val CONTACT_POINTS_URL get() = SecureApiVault.metaContactPointsUrl()
    }

    private var adminGuard: AdminControlManager.GuardHandle? = null
    private val webFileChooser = WebViewFileChooserHelper(this)
    private lateinit var prefs: SharedPreferences
    private val ui = Handler(Looper.getMainLooper())
    private val bgCleanupExecutor = Executors.newSingleThreadExecutor()
    private val accountLock = Any()

    // Tabs
    private lateinit var btnTabMain: Button
    private lateinit var btnTabWebView: Button
    private lateinit var scrollMainPanel: ScrollView
    private lateinit var layoutWebViewPanel: LinearLayout

    // Main Panel Views
    private lateinit var tvEmailCountBadge: TextView
    private lateinit var etEmailsInput: EditText
    private lateinit var btnClearEmails: Button
    private lateinit var etPassword: EditText
    private lateinit var btnSelectPhoneCountry: Button
    private lateinit var btnRandomPhoneCountry: Button
    private lateinit var btnStartQueue: Button
    private lateinit var btnStopQueue: Button
    private lateinit var tvProgressStatus: TextView
    private lateinit var tvTicker: TextView

    // Output Card
    private lateinit var finalAccountsCard: LinearLayout
    private lateinit var tvFinalAccountsTitle: TextView
    private lateinit var etCompletedAccounts: EditText
    private lateinit var btnCopyAccounts: Button
    private lateinit var btnClearCompleted: Button

    // Single WebView Tab Views
    private lateinit var tvWebStatus: TextView
    private lateinit var btnWebReload: Button
    private lateinit var btnWebClear: Button
    private lateinit var btnWebStop: Button
    private lateinit var singleWebContainer: FrameLayout
    private lateinit var tvEmptyWebState: TextView

    private var activeTab = "main"

    @Volatile private var queueRunning = false
    @Volatile private var stopRequested = false

    private val emailQueue = Collections.synchronizedList(mutableListOf<String>())
    private var totalEmailsInQueue = 0
    private var currentQueuePosition = 0
    private var doneCount = 0
    private var skippedCount = 0
    private val completedAccountsList = Collections.synchronizedList(mutableListOf<String>())

    // Active Single WebView Session State
    private var activeWebView: WebView? = null
    private var activeBoundProfileName: String? = null
    @Volatile private var activeAccountId: Int = 0
    @Volatile private var currentEmail: String = ""
    @Volatile private var currentPassword: String = DEFAULT_PASSWORD
    @Volatile private var currentStealthJs: String = ""
    @Volatile private var autoStep: String = "1"
    @Volatile private var current2faPhone: String = ""
    @Volatile private var capturedSecretKey: String = ""
    @Volatile private var lastProgressAtMs: Long = 0L
    @Volatile private var lastStatusLabel: String = ""
    @Volatile private var watchdogRecoveryCount: Int = 0
    @Volatile private var mainFrameRetryCount: Int = 0
    @Volatile private var watchdogActive: Boolean = false
    @Volatile private var museLoginReadyForTab: Boolean = false
    @Volatile private var fk2faAuthorizedForTab: Boolean = false

    private lateinit var btnStartFk2faMain: Button
    private lateinit var btnStartFk2faWeb: Button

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

        adminGuard = AdminControlManager.attachActivityGuard(
            activity = this,
            workKey = AdminControlManager.WORK_IG_CREATE_8,
            allowSwitchWork = true
        )

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (activeTab == "webview") {
                    switchTab("main")
                } else if (queueRunning) {
                    stopAllProcesses()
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
    }

    override fun onDestroy() {
        stopRequested = true
        queueRunning = false
        watchdogActive = false
        destroyCurrentSingleWebViewAndProfileSync()
        V165WebViewShared.deleteIncogProfiles(INCOG_PREFIX)
        V165WebViewShared.clearWebViewCacheDirsOnly(applicationContext, bgCleanupExecutor, INCOG_PREFIX)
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

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0D0E"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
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
            setOnClickListener { finish() }
        })

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = "8. IG CREATE"
            textSize = 14.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        titleCol.addView(TextView(this).apply {
            text = "1-Tab Sequential • Muse Login → FK 2FA → Del Mail"
            textSize = 10f
            setTextColor(Color.parseColor("#F472B6"))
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
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (40 * d).toInt()
            )
            setOnClickListener {
                startActivity(
                    Intent(this@IgCreate8Activity, WorkSelectorActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                )
            }
        })
        outer.addView(header)

        // Accent Strip
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (3 * d).toInt()
            )
        }
        listOf("#EC4899", "#8B5CF6", "#06B6D4", "#10B981").forEach { hex ->
            strip.addView(View(this).apply {
                setBackgroundColor(Color.parseColor(hex))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
        }
        outer.addView(strip)

        // 2-Tab Bar
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#0D1214"))
            elevation = 0f
            outlineProvider = null
            setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
        }
        btnTabMain = Button(this).apply {
            text = "📝 ACCOUNTS & LOG"
            textSize = 11.5f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (44 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { switchTab("main") }
        }
        btnTabWebView = Button(this).apply {
            text = "🌐 WEBVIEW (1 TAB)"
            textSize = 11.5f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (44 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f)
            setOnClickListener { switchTab("webview") }
        }
        tabBar.addView(btnTabMain)
        tabBar.addView(btnTabWebView)
        outer.addView(tabBar)

        val bodyFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        // ==============================
        // PANEL 1: EMAIL INPUTS + PASS + COUNTRY + OUTPUT
        // ==============================
        scrollMainPanel = ScrollView(this).apply {
            isFillViewport = true
            isClickable = true
            isFocusable = true
            setBackgroundColor(Color.parseColor("#0A0D0E"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val mainRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (20 * d).toInt())
        }

        val formCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }

        val emailHdrRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (6 * d).toInt() }
        }
        tvEmailCountBadge = TextView(this).apply {
            text = "📧 Emails Line-by-Line (0)"
            textSize = 11.5f
            setTextColor(Color.parseColor("#F472B6"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        emailHdrRow.addView(tvEmailCountBadge)

        btnClearEmails = Button(this).apply {
            text = "🧹 Clear"
            contentDescription = "Clear email list"
            textSize = 10.5f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_btn_rose_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (34 * d).toInt()
            )
            setOnClickListener {
                if (queueRunning) {
                    Toast.makeText(this@IgCreate8Activity, "কাজ চলাকালীন ক্লিয়ার করা যাবে না!", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                etEmailsInput.setText("")
                prefs.edit().remove(KEY_EMAILS_INPUT).apply()
            }
        }
        emailHdrRow.addView(btnClearEmails)
        formCard.addView(emailHdrRow)

        etEmailsInput = EditText(this).apply {
            hint = "user1@tempfastmail.com\nuser2@tempfastmail.com\n(প্রতি লাইনে ১টি ইমেইল পেস্ট করুন)"
            isSingleLine = false
            minLines = 5
            maxLines = 9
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
            ).apply { bottomMargin = (10 * d).toInt() }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    val cnt = parseEmailsFromInput(s?.toString().orEmpty()).size
                    tvEmailCountBadge.text = "📧 Emails Line-by-Line ($cnt)"
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        formCard.addView(etEmailsInput)

        // Password box right below emails
        formCard.addView(TextView(this).apply {
            text = "🔑 Account Password (সব অ্যাকাউন্টের জন্য ১টি পাসওয়ার্ড):"
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (4 * d).toInt())
        })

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
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        formCard.addView(etPassword)

        // Phone Country Row
        val phoneCountryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        btnSelectPhoneCountry = Button(this).apply {
            text = "📱 Bangladesh (+880) ▼"
            contentDescription = "Select 2FA phone country"
            textSize = 11.5f
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setTextColor(Color.parseColor("#F1F5F9"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minimumHeight = (48 * d).toInt()
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { showPhoneCountryPickerDialog() }
        }
        phoneCountryRow.addView(btnSelectPhoneCountry)

        btnRandomPhoneCountry = Button(this).apply {
            text = "🎲 Random"
            contentDescription = "Random phone country"
            textSize = 11f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_violet)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (48 * d).toInt()
            )
            setOnClickListener {
                setSelectedPhoneCountry(CountryPhoneRegistry.RANDOM_COUNTRY_KEY)
                Toast.makeText(this@IgCreate8Activity, "🎲 Random Number Country চালু হয়েছে!", Toast.LENGTH_SHORT).show()
            }
        }
        phoneCountryRow.addView(btnRandomPhoneCountry)
        formCard.addView(phoneCountryRow)

        // Start & Stop Buttons
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        btnStartQueue = Button(this).apply {
            text = "🚀 START IG CREATE"
            contentDescription = "Start sequential IG Create queue"
            textSize = 13f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_pink)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (50 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(0, (50 * d).toInt(), 1f)
            setOnClickListener { startSequentialIgQueue() }
        }
        actionRow.addView(btnStartQueue)

        btnStopQueue = Button(this).apply {
            text = "⏹ STOP"
            contentDescription = "Stop IG Create queue"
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
            setOnClickListener { stopAllProcesses() }
        }
        actionRow.addView(btnStopQueue)
        formCard.addView(actionRow)

        btnStartFk2faMain = Button(this).apply {
            text = "▶ START FK 2FA"
            contentDescription = "Start FK 2FA after Muse login"
            textSize = 13f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            visibility = View.GONE
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply { topMargin = (8 * d).toInt() }
            setOnClickListener { startFk2faAfterMuseLogin() }
        }
        formCard.addView(btnStartFk2faMain)
        mainRoot.addView(formCard)

        // Status Card
        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        tvProgressStatus = TextView(this).apply {
            text = "🌐 1-Tab Sequential Ready (Each Login: Full WebView Clear + Fresh Random UA)"
            textSize = 11.5f
            setTextColor(Color.parseColor("#F472B6"))
            setTypeface(monoFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (6 * d).toInt() }
        }
        statusCard.addView(tvProgressStatus)

        tvTicker = TextView(this).apply {
            text = "ইমেইল ও পাসওয়ার্ড দিয়ে Start চাপুন। প্রতিটি অ্যাকাউন্ট ১টি WebView ট্যাবে Muse Login → FK 2FA → Del Mail করবে।"
            textSize = 11f
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = sansFont
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
        }
        statusCard.addView(tvTicker)
        mainRoot.addView(statusCard)

        // Final Output Card
        finalAccountsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_emerald)
            setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        tvFinalAccountsTitle = TextView(this).apply {
            text = "✅ Completed IG/2FA Accounts (0)"
            textSize = 13f
            setTextColor(Color.parseColor("#34D399"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        finalAccountsCard.addView(tvFinalAccountsTitle)

        etCompletedAccounts = EditText(this).apply {
            hint = "কমপ্লিট হওয়া Number\\tPass\\t2FA এখানে দেখাবে..."
            isFocusable = false
            isFocusableInTouchMode = false
            isSingleLine = false
            minLines = 3
            maxLines = 10
            gravity = Gravity.TOP or Gravity.START
            textSize = 11.5f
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
        finalAccountsCard.addView(etCompletedAccounts)

        val copyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        btnCopyAccounts = Button(this).apply {
            text = "📋 COPY ACCOUNTS"
            contentDescription = "Copy completed accounts"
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
                val txt = etCompletedAccounts.text.toString().trim()
                if (txt.isEmpty()) {
                    Toast.makeText(this@IgCreate8Activity, "কপি করার মতো অ্যাকাউন্ট নেই!", Toast.LENGTH_SHORT).show()
                } else {
                    val cnt = txt.lines().count { it.isNotBlank() }
                    copyTextToClipboard("IgCreate8Accounts", txt, "✅ $cnt টি অ্যাকাউন্ট কপি হয়েছে!")
                }
            }
        }
        copyRow.addView(btnCopyAccounts)

        btnClearCompleted = Button(this).apply {
            text = "🧹 Clear"
            contentDescription = "Clear completed accounts"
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
                synchronized(completedAccountsList) {
                    completedAccountsList.clear()
                    prefs.edit().remove(KEY_COMPLETED_ACCOUNTS).apply()
                }
                refreshOutputCard()
                Toast.makeText(this@IgCreate8Activity, "🧹 আউটপুট লিস্ট ক্লিয়ার হয়েছে!", Toast.LENGTH_SHORT).show()
            }
        }
        copyRow.addView(btnClearCompleted)
        finalAccountsCard.addView(copyRow)
        mainRoot.addView(finalAccountsCard)

        scrollMainPanel.addView(mainRoot)
        bodyFrame.addView(scrollMainPanel)

        // ==============================
        // PANEL 2: SINGLE WEBVIEW TAB
        // ==============================
        layoutWebViewPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0D0E"))
            visibility = View.INVISIBLE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val webControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0E1315"))
            setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
        }
        tvWebStatus = TextView(this).apply {
            text = "🌐 1-Tab Browser Idle"
            textSize = 11f
            setTextColor(Color.parseColor("#F472B6"))
            setTypeface(monoFont, Typeface.BOLD)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (6 * d).toInt()
            }
        }
        webControls.addView(tvWebStatus)

        btnWebReload = Button(this).apply {
            text = "↻ Reload"
            textSize = 10.5f
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (36 * d).toInt()).apply {
                marginEnd = (5 * d).toInt()
            }
            setOnClickListener {
                val wv = activeWebView
                if (wv == null) {
                    Toast.makeText(this@IgCreate8Activity, "অ্যাক্টিভ WebView নেই!", Toast.LENGTH_SHORT).show()
                } else {
                    val cur = wv.url
                    if (cur.isNullOrBlank() || cur == "about:blank") {
                        wv.loadUrl(MUSE_START_URL, V165WebViewShared.buildViaBrowserHeaders())
                    } else {
                        wv.reload()
                    }
                }
            }
        }
        webControls.addView(btnWebReload)

        btnWebClear = Button(this).apply {
            text = "🧹 Clear"
            textSize = 10.5f
            setTextColor(Color.parseColor("#FCD34D"))
            setBackgroundResource(R.drawable.bg_btn_unselected)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (36 * d).toInt()).apply {
                marginEnd = (5 * d).toInt()
            }
            setOnClickListener {
                clearAllWebViewDataSync {
                    Toast.makeText(this@IgCreate8Activity, "🧹 WebView ও Cookie ক্লিয়ার হয়েছে!", Toast.LENGTH_SHORT).show()
                }
            }
        }
        webControls.addView(btnWebClear)

        btnWebStop = Button(this).apply {
            text = "⏹ Stop"
            textSize = 10.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_stop)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (36 * d).toInt())
            setOnClickListener { stopAllProcesses() }
        }
        webControls.addView(btnWebStop)
        layoutWebViewPanel.addView(webControls)

        btnStartFk2faWeb = Button(this).apply {
            text = "▶ START FK 2FA"
            contentDescription = "Start FK 2FA after Muse login"
            textSize = 12.5f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            visibility = View.GONE
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply {
                marginStart = (8 * d).toInt()
                marginEnd = (8 * d).toInt()
                topMargin = (4 * d).toInt()
                bottomMargin = (4 * d).toInt()
            }
            setOnClickListener { startFk2faAfterMuseLogin() }
        }
        layoutWebViewPanel.addView(btnStartFk2faWeb)

        val webStageBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        singleWebContainer = object : FrameLayout(this) {
            override fun requestChildRectangleOnScreen(
                child: View,
                rectangle: Rect,
                immediate: Boolean
            ): Boolean = false
        }.apply {
            setBackgroundColor(Color.parseColor("#0D1214"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        webStageBox.addView(singleWebContainer)

        tvEmptyWebState = TextView(this).apply {
            text = "🌐 1-Tab Sequential Browser\n\nএকসাথে একাধিক ট্যাব খোলা হবে না।\nStart চাপলেই ১টি WebView ট্যাবে প্রতি অ্যাকাউন্টের আগে ক্লিয়ার ও Random UA সেট হয়ে কাজ শুরু হবে।"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#94A3B8"))
            typeface = sansFont
            setPadding((24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        webStageBox.addView(tvEmptyWebState)
        layoutWebViewPanel.addView(webStageBox)
        bodyFrame.addView(layoutWebViewPanel)

        outer.addView(bodyFrame)
        setContentView(outer)
        switchTab("main")
    }

    private fun switchTab(tab: String) {
        activeTab = tab
        if (tab == "webview") {
            scrollMainPanel.visibility = View.GONE
            layoutWebViewPanel.visibility = View.VISIBLE
            layoutWebViewPanel.isClickable = true
            layoutWebViewPanel.bringToFront()
        } else {
            layoutWebViewPanel.visibility = View.INVISIBLE
            layoutWebViewPanel.isClickable = false
            scrollMainPanel.visibility = View.VISIBLE
            scrollMainPanel.bringToFront()
        }

        btnTabMain.setBackgroundResource(if (tab == "main") R.drawable.bg_btn_solid_pink else R.drawable.bg_btn_unselected)
        btnTabMain.setTextColor(Color.parseColor(if (tab == "main") "#FFFFFF" else "#CBD5E1"))

        btnTabWebView.setBackgroundResource(if (tab == "webview") R.drawable.bg_btn_solid_violet else R.drawable.bg_btn_unselected)
        btnTabWebView.setTextColor(Color.parseColor(if (tab == "webview") "#FFFFFF" else "#CBD5E1"))
    }

    private fun loadSavedState() {
        val savedEmails = prefs.getString(KEY_EMAILS_INPUT, "").orEmpty()
        val savedPass = prefs.getString(KEY_PASSWORD, DEFAULT_PASSWORD).orEmpty().ifEmpty { DEFAULT_PASSWORD }
        val prevDone = prefs.getString(KEY_COMPLETED_ACCOUNTS, "").orEmpty()
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        etEmailsInput.setText(savedEmails)
        etPassword.setText(savedPass)
        synchronized(completedAccountsList) {
            completedAccountsList.clear()
            completedAccountsList.addAll(prevDone)
        }
        updatePhoneCountrySelectorUi()
        refreshOutputCard()
        refreshUiState()
    }

    private fun parseEmailsFromInput(raw: String): List<String> {
        val seen = LinkedHashSet<String>()
        raw.lines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isNotEmpty() && trimmed.contains("@") && !trimmed.contains(" ")) {
                seen.add(trimmed)
            }
        }
        return seen.toList()
    }

    private fun getSelectedPhoneCountryKey(): String {
        return prefs.getString(KEY_SELECTED_COUNTRY, "Bangladesh")
            ?.trim()
            ?.ifEmpty { "Bangladesh" }
            ?: "Bangladesh"
    }

    private fun setSelectedPhoneCountry(countryKey: String) {
        prefs.edit().putString(KEY_SELECTED_COUNTRY, countryKey).apply()
        updatePhoneCountrySelectorUi()
    }

    private fun updatePhoneCountrySelectorUi() {
        if (!::btnSelectPhoneCountry.isInitialized || !::btnRandomPhoneCountry.isInitialized) return
        val key = getSelectedPhoneCountryKey()
        val isRandom = key.equals(CountryPhoneRegistry.RANDOM_COUNTRY_KEY, ignoreCase = true)
        btnSelectPhoneCountry.text = "📱 ${CountryPhoneRegistry.formatDisplayLabel(key)} ▼"
        if (isRandom) {
            btnRandomPhoneCountry.setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            btnRandomPhoneCountry.setTextColor(Color.parseColor("#041E15"))
        } else {
            btnRandomPhoneCountry.setBackgroundResource(R.drawable.bg_btn_solid_violet)
            btnRandomPhoneCountry.setTextColor(Color.parseColor("#FFFFFF"))
        }
    }

    private fun showPhoneCountryPickerDialog() {
        val d = resources.displayMetrics.density
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12171A"))
            setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
        }

        val searchBox = EditText(this).apply {
            hint = "🔍 Country নাম বা কোড লিখুন (যেমন: United States, +880)"
            isSingleLine = true
            textSize = 13f
            typeface = sansFont
            setTextColor(Color.parseColor("#F1F5F9"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (46 * d).toInt()
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        container.addView(searchBox)

        data class PickerItem(val key: String, val label: String)
        val allItems = mutableListOf<PickerItem>().apply {
            add(
                PickerItem(
                    CountryPhoneRegistry.RANDOM_COUNTRY_KEY,
                    "🎲 Random (All ${CountryPhoneRegistry.ALL_COUNTRIES.size} Countries)"
                )
            )
            CountryPhoneRegistry.ALL_COUNTRIES.forEach { spec ->
                add(PickerItem(spec.name, "${spec.name}  (+${spec.dialCode})"))
            }
        }
        val visibleItems = allItems.toMutableList()
        val currentKey = getSelectedPhoneCountryKey()

        val listView = ListView(this).apply {
            dividerHeight = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (360 * d).toInt()
            )
        }

        val adapter = object : ArrayAdapter<PickerItem>(this, 0, visibleItems) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = (convertView as? TextView) ?: TextView(this@IgCreate8Activity).apply {
                    textSize = 13f
                    typeface = monoFont
                    setPadding((12 * d).toInt(), (11 * d).toInt(), (12 * d).toInt(), (11 * d).toInt())
                }
                val item = visibleItems[position]
                val isSelected = item.key.equals(currentKey, ignoreCase = true)
                tv.text = if (isSelected) "✅ ${item.label}" else item.label
                tv.setTextColor(Color.parseColor(if (isSelected) "#34D399" else "#E2E8F0"))
                tv.setBackgroundColor(Color.parseColor(if (isSelected) "#19262B" else "#12171A"))
                return tv
            }
        }
        listView.adapter = adapter
        container.addView(listView)

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = s?.toString()?.trim()?.lowercase().orEmpty()
                visibleItems.clear()
                if (q.isEmpty()) visibleItems.addAll(allItems)
                else allItems.filterTo(visibleItems) {
                    it.label.lowercase().contains(q) || it.key.lowercase().contains(q)
                }
                adapter.notifyDataSetChanged()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        val dialog = AlertDialog.Builder(this)
            .setTitle("📱 2FA নাম্বার কান্ট্রি সিলেক্ট করুন (${CountryPhoneRegistry.ALL_COUNTRIES.size} Countries)")
            .setView(container)
            .setNegativeButton("বন্ধ করুন", null)
            .create()

        listView.setOnItemClickListener { _, _, position, _ ->
            val picked = visibleItems.getOrNull(position) ?: return@setOnItemClickListener
            setSelectedPhoneCountry(picked.key)
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun refreshUiState() {
        btnStartQueue.isEnabled = !queueRunning
        btnStartQueue.alpha = if (btnStartQueue.isEnabled) 1f else 0.55f
        btnStopQueue.visibility = if (queueRunning) View.VISIBLE else View.GONE
        etEmailsInput.isEnabled = !queueRunning
        etPassword.isEnabled = !queueRunning
        btnClearEmails.isEnabled = !queueRunning
        btnTabWebView.text = if (queueRunning && totalEmailsInQueue > 0) {
            "🌐 WEBVIEW ($currentQueuePosition/$totalEmailsInQueue)"
        } else {
            "🌐 WEBVIEW (1 TAB)"
        }
        refreshFk2faStartGateUi()
    }

    private fun refreshFk2faStartGateUi() {
        val showGate = queueRunning && !stopRequested && museLoginReadyForTab && !fk2faAuthorizedForTab && activeWebView != null
        val label = if (totalEmailsInQueue > 0) {
            "▶ START FK 2FA ($currentQueuePosition/$totalEmailsInQueue)"
        } else {
            "▶ START FK 2FA"
        }
        if (::btnStartFk2faMain.isInitialized) {
            btnStartFk2faMain.visibility = if (showGate) View.VISIBLE else View.GONE
            btnStartFk2faMain.text = label
        }
        if (::btnStartFk2faWeb.isInitialized) {
            btnStartFk2faWeb.visibility = if (showGate) View.VISIBLE else View.GONE
            btnStartFk2faWeb.text = label
        }
    }

    private fun startFk2faAfterMuseLogin() {
        if (!queueRunning || stopRequested || isFinishing || isDestroyed) return
        val wv = activeWebView ?: return
        fk2faAuthorizedForTab = true
        refreshFk2faStartGateUi()
        synchronized(accountLock) {
            autoStep = "6"
            lastProgressAtMs = System.currentTimeMillis()
            watchdogRecoveryCount = 0
        }
        val shortEmail = currentEmail.substringBefore("@").take(12)
        tvWebStatus.text = "[$currentQueuePosition/$totalEmailsInQueue] $shortEmail • 🔐 FK 2FA Starting..."
        tvProgressStatus.text = "[$currentQueuePosition/$totalEmailsInQueue] 🔐 FK 2FA Running • ✅ $doneCount Done"
        tvProgressStatus.setTextColor(Color.parseColor("#C4B5FD"))
        setTicker("[$currentQueuePosition/$totalEmailsInQueue] 🚀 START FK 2FA ক্লিক হয়েছে → FK 2FA চলছে...", "#C4B5FD")
        wv.loadUrl(TWO_FACTOR_URL, V165WebViewShared.buildViaBrowserHeaders())
    }

    private fun refreshOutputCard() {
        val list = synchronized(completedAccountsList) { completedAccountsList.toList() }
        if (list.isEmpty()) {
            finalAccountsCard.visibility = View.GONE
            etCompletedAccounts.setText("")
            tvFinalAccountsTitle.text = "✅ Completed IG/2FA Accounts (0)"
        } else {
            finalAccountsCard.visibility = View.VISIBLE
            tvFinalAccountsTitle.text = if (queueRunning) {
                "⚡ Real-Time Saved (Number\\tPass\\t2FA: ${list.size})..."
            } else {
                "✅ Completed IG/2FA Accounts (${list.size})"
            }
            etCompletedAccounts.setText(list.joinToString("\n"))
            btnCopyAccounts.text = "📋 COPY ACCOUNTS (${list.size})"
        }
    }

    private fun setTicker(msg: String, colorHex: String) {
        ui.post {
            if (isFinishing || isDestroyed) return@post
            tvTicker.text = msg
            tvTicker.setTextColor(Color.parseColor(colorHex))
        }
    }

    // ==========================================
    // SEQUENTIAL 1-TAB QUEUE EXECUTION
    // ==========================================
    private fun startSequentialIgQueue() {
        if (queueRunning) {
            Toast.makeText(this, "প্রসেস ইতিমধ্যে চলছে...", Toast.LENGTH_SHORT).show()
            return
        }

        val rawEmailsText = etEmailsInput.text.toString()
        val parsed = parseEmailsFromInput(rawEmailsText)
        if (parsed.isEmpty()) {
            Toast.makeText(this, "⚠️ লাইন-বাই-লাইন বৈধ ইমেইল দিন!", Toast.LENGTH_SHORT).show()
            return
        }

        val password = etPassword.text.toString().trim().ifEmpty { DEFAULT_PASSWORD }
        if (password.length < 6) {
            Toast.makeText(this, "কমপক্ষে ৬ অক্ষরের পাসওয়ার্ড দিন!", Toast.LENGTH_SHORT).show()
            return
        }

        prefs.edit()
            .putString(KEY_EMAILS_INPUT, rawEmailsText)
            .putString(KEY_PASSWORD, password)
            .apply()

        stopRequested = false
        queueRunning = true
        currentPassword = password
        synchronized(emailQueue) {
            emailQueue.clear()
            emailQueue.addAll(parsed)
        }
        totalEmailsInQueue = parsed.size
        currentQueuePosition = 0
        doneCount = 0
        skippedCount = 0

        synchronized(completedAccountsList) {
            completedAccountsList.clear()
        }
        prefs.edit().remove(KEY_COMPLETED_ACCOUNTS).apply()

        refreshOutputCard()
        refreshUiState()
        tvProgressStatus.text = "⏳ Starting 1-Tab Sequential ($totalEmailsInQueue Emails)..."
        tvProgressStatus.setTextColor(Color.parseColor("#38BDF8"))
        setTicker("🧹 পুরনো WebView ডাটা ক্লিয়ার করে ১ম অ্যাকাউন্ট শুরু হচ্ছে...", "#38BDF8")
        switchTab("webview")

        advanceToNextEmailInQueue()
    }

    private fun advanceToNextEmailInQueue() {
        ui.post {
            if (isFinishing || isDestroyed) return@post
            if (stopRequested || !queueRunning) {
                finishEntireQueue(wasStopped = true)
                return@post
            }

            val nextEmail = synchronized(emailQueue) {
                if (emailQueue.isNotEmpty()) emailQueue.removeAt(0) else null
            }
            if (nextEmail == null) {
                finishEntireQueue(wasStopped = false)
                return@post
            }

            currentQueuePosition++
            val pos = currentQueuePosition
            val total = totalEmailsInQueue

            watchdogActive = false
            destroyCurrentSingleWebViewAndProfileSync()

            tvProgressStatus.text = "🔄 Account $pos/$total • Clearing WebView & Generating Random UA..."
            tvProgressStatus.setTextColor(Color.parseColor("#38BDF8"))
            tvWebStatus.text = "[$pos/$total] 🧹 Clearing WebView..."
            tvEmptyWebState.visibility = View.VISIBLE
            setTicker("[$pos/$total] $nextEmail → WebView ক্লিয়ার + Random User-Agent সেট হচ্ছে...", "#67E8F9")
            refreshUiState()

            clearAllWebViewDataSync {
                if (stopRequested || !queueRunning || isFinishing || isDestroyed) {
                    finishEntireQueue(wasStopped = true)
                    return@clearAllWebViewDataSync
                }
                launchSingleWebViewForEmail(nextEmail, pos, total)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun launchSingleWebViewForEmail(email: String, pos: Int, total: Int) {
        val profile = V165WebViewShared.createRandomIncognitoProfile(
            tabSlot = 0,
            prefix = INCOG_PREFIX
        )
        val stealthJs = V165WebViewShared.buildIncognitoStealthJs(profile)
        val newAccountId = activeAccountId + 1

        synchronized(accountLock) {
            activeAccountId = newAccountId
            currentEmail = email
            currentStealthJs = stealthJs
            autoStep = "1"
            current2faPhone = ""
            capturedSecretKey = ""
            lastStatusLabel = ""
            lastProgressAtMs = System.currentTimeMillis()
            watchdogRecoveryCount = 0
            mainFrameRetryCount = 0
            museLoginReadyForTab = false
            fk2faAuthorizedForTab = false
        }
        refreshFk2faStartGateUi()

        val wv = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0D1214"))
            overScrollMode = View.OVER_SCROLL_NEVER
            isNestedScrollingEnabled = false
        }
        activeWebView = wv

        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                ProfileStore.getInstance().getOrCreateProfile(profile.profileName)
                WebViewCompat.setProfile(wv, profile.profileName)
                activeBoundProfileName = profile.profileName
            } catch (_: Throwable) {
                activeBoundProfileName = null
            }
        }

        val settings = wv.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = false
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = false
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.setSupportMultipleWindows(false)
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.mediaPlaybackRequiresUserGesture = true
        settings.setGeolocationEnabled(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            settings.offscreenPreRaster = true
        }
        @Suppress("DEPRECATION")
        settings.saveFormData = false
        @Suppress("DEPRECATION")
        settings.setSavePassword(false)
        settings.userAgentString = profile.userAgent
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            wv.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            wv.isForceDarkAllowed = false
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, false)
        } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
            @Suppress("DEPRECATION")
            WebSettingsCompat.setForceDark(settings, WebSettingsCompat.FORCE_DARK_OFF)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ATTRIBUTION_REGISTRATION_BEHAVIOR)) {
            WebSettingsCompat.setAttributionRegistrationBehavior(
                settings,
                WebSettingsCompat.ATTRIBUTION_BEHAVIOR_DISABLED
            )
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEBVIEW_MEDIA_INTEGRITY_API_STATUS)) {
            WebSettingsCompat.setWebViewMediaIntegrityApiStatus(
                settings,
                WebViewMediaIntegrityApiStatusConfig.Builder(
                    WebViewMediaIntegrityApiStatusConfig.WEBVIEW_MEDIA_INTEGRITY_API_DISABLED
                ).build()
            )
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            try {
                WebViewCompat.addDocumentStartJavaScript(wv, stealthJs, setOf("*"))
            } catch (_: Throwable) {
            }
        }

        val cm = activeCookieManager()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)

        wv.addJavascriptInterface(SingleTabMetaBridge(newAccountId), "AndroidMetaAiBridge")
        webFileChooser.enableUploadSettings(wv)
        wv.webChromeClient = webFileChooser.createWebChromeClient()
        wv.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (url != null && url != "about:blank" && AntiCaptureShield.isCaptureEnvironmentActive(allowExplicitUserProxy = true)) {
                    view?.stopLoading()
                    AntiCaptureShield.triggerDecoyOnly()
                    return
                }
                val lower = url?.lowercase() ?: return
                if (lower.contains("meta.com") || lower.contains("meta.ai") || lower.contains("facebook.com") || lower.contains("muse.ai")) {
                    view?.evaluateJavascript(currentStealthJs, null)
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                val lower = url.lowercase()
                return !(lower.startsWith("http://") || lower.startsWith("https://") || lower == "about:blank")
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (url.isNullOrBlank()) return
                val lower = url.lowercase()
                if (!stopRequested && queueRunning && activeAccountId == newAccountId) {
                    if (lower.contains("muse.ai") || lower.contains("meta.com") || lower.contains("meta.ai") || lower.contains("facebook.com")) {
                        view?.evaluateJavascript(currentStealthJs, null)
                        inject2faScript(view)
                    }
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url.isNullOrBlank()) return
                val lower = url.lowercase()
                if (!stopRequested && queueRunning && activeAccountId == newAccountId) {
                    if (lower.contains("muse.ai") || lower.contains("meta.com") || lower.contains("meta.ai") || lower.contains("facebook.com")) {
                        mainFrameRetryCount = 0
                        lastProgressAtMs = System.currentTimeMillis()
                        view?.evaluateJavascript(currentStealthJs, null)
                        inject2faScript(view)
                        if (autoStep == "5" && lower.contains("muse.ai") && !lower.contains("auth.") && !lower.contains("login")) {
                            ui.postDelayed({
                                if (!stopRequested && queueRunning && activeAccountId == newAccountId &&
                                    activeWebView === view && (autoStep == "5" || autoStep == "5.5")
                                ) {
                                    if (fk2faAuthorizedForTab) {
                                        synchronized(accountLock) {
                                            autoStep = "6"
                                            lastProgressAtMs = System.currentTimeMillis()
                                        }
                                        tvWebStatus.text = "[$pos/$total] S5 • Opening 2FA..."
                                        view?.loadUrl(TWO_FACTOR_URL, V165WebViewShared.buildViaBrowserHeaders())
                                    } else {
                                        var markedNow = false
                                        synchronized(accountLock) {
                                            if (!museLoginReadyForTab) {
                                                museLoginReadyForTab = true
                                                autoStep = "5.5"
                                                lastProgressAtMs = System.currentTimeMillis()
                                                watchdogRecoveryCount = 0
                                                markedNow = true
                                            }
                                        }
                                        if (markedNow) {
                                            val shortMail = email.substringBefore("@").take(12)
                                            tvWebStatus.text = "[$pos/$total] $shortMail • ✅ Muse OK • Wait FK 2FA"
                                            tvProgressStatus.text = "[$pos/$total] ✅ Muse Login Done • ▶ START FK 2FA চাপুন"
                                            tvProgressStatus.setTextColor(Color.parseColor("#4ADE80"))
                                            refreshFk2faStartGateUi()
                                            setTicker("✅ [$pos/$total] $email Muse Login শেষ! ▶ START FK 2FA বাটনে ক্লিক করলে FK 2FA শুরু হবে।", "#4ADE80")
                                        }
                                    }
                                }
                            }, 350L)
                        }
                    }
                }
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true && !stopRequested && queueRunning && activeAccountId == newAccountId) {
                    val failUrl = request.url?.toString()
                    if (!failUrl.isNullOrBlank() && mainFrameRetryCount < 4) {
                        mainFrameRetryCount++
                        tvWebStatus.text = "[$pos/$total] ↻ Net Retry $mainFrameRetryCount"
                        ui.postDelayed({
                            if (!stopRequested && queueRunning && activeAccountId == newAccountId && activeWebView === view) {
                                view?.loadUrl(failUrl, V165WebViewShared.buildViaBrowserHeaders())
                            }
                        }, 2200L)
                    }
                }
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                handler?.cancel()
                AntiCaptureShield.triggerDecoyOnly()
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                if (activeWebView === view && activeAccountId == newAccountId) {
                    ui.post {
                        if (!isFinishing && !isDestroyed && queueRunning && activeAccountId == newAccountId) {
                            skippedCount++
                            setTicker("⚠️ [$pos/$total] $email Renderer Reset → পরের ইমেইলে যাচ্ছে...", "#FBBF24")
                            advanceToNextEmailInQueue()
                        }
                    }
                    return true
                }
                return super.onRenderProcessGone(view, detail)
            }
        }

        singleWebContainer.removeAllViews()
        wv.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )
        singleWebContainer.addView(wv)
        tvEmptyWebState.visibility = View.GONE

        val shortEmail = email.substringBefore("@").take(14)
        tvProgressStatus.text = "[$pos/$total] 🔄 $email • ✅ $doneCount Done • ⚠️ $skippedCount Skip"
        tvProgressStatus.setTextColor(Color.parseColor("#C4B5FD"))
        tvWebStatus.text = "[$pos/$total] $shortEmail • Muse Loading (Random UA)"

        wv.loadUrl(MUSE_START_URL, V165WebViewShared.buildViaBrowserHeaders())
        startSingleWatchdog(newAccountId, pos, total, email)
    }

    private fun inject2faScript(wv: WebView?) {
        val view = wv ?: return
        try {
            view.evaluateJavascript(V165WebViewShared.loadPatched2faAssetScript(), null)
        } catch (_: Exception) {
        }
    }

    private fun startSingleWatchdog(accountId: Int, pos: Int, total: Int, email: String) {
        watchdogActive = true
        lastProgressAtMs = System.currentTimeMillis()
        watchdogRecoveryCount = 0

        lateinit var tick: Runnable
        tick = Runnable {
            val wv = activeWebView
            if (stopRequested || !queueRunning || isFinishing || isDestroyed || activeAccountId != accountId || wv == null) {
                watchdogActive = false
                return@Runnable
            }

            val curUrl = wv.url.orEmpty().lowercase()
            if (curUrl.contains("muse.ai") || curUrl.contains("meta.com") || curUrl.contains("meta.ai") || curUrl.contains("facebook.com")) {
                try {
                    wv.evaluateJavascript("(function(){return window.__metaAi2faExtInjected===true?'1':'0';})();") { res ->
                        if (!stopRequested && queueRunning && activeAccountId == accountId && activeWebView === wv) {
                            val clean = res?.replace("\"", "")?.trim()
                            if (clean != "1") {
                                wv.evaluateJavascript(currentStealthJs, null)
                                inject2faScript(wv)
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }

            if (museLoginReadyForTab && !fk2faAuthorizedForTab) {
                lastProgressAtMs = System.currentTimeMillis()
                watchdogRecoveryCount = 0
                ui.postDelayed(tick, 2500L)
                return@Runnable
            }

            val stepNumNow = autoStep.toDoubleOrNull()?.toInt() ?: 1
            val idleLimitMs = if (stepNumNow == 12) 30_000L else 13_000L
            val idleMs = System.currentTimeMillis() - lastProgressAtMs
            if (idleMs > idleLimitMs) {
                if (watchdogRecoveryCount >= 4) {
                    watchdogActive = false
                    skippedCount++
                    setTicker("⚠️ [$pos/$total] $email Timeout/Blocked → পরের ইমেইলে যাচ্ছে...", "#FBBF24")
                    advanceToNextEmailInQueue()
                    return@Runnable
                }
                watchdogRecoveryCount++
                lastProgressAtMs = System.currentTimeMillis()
                tvWebStatus.text = "[$pos/$total] ↻ Recover S$stepNumNow (${watchdogRecoveryCount}/4)"
                when {
                    stepNumNow in 1..4 -> {
                        if (curUrl.isBlank() || curUrl == "about:blank") {
                            wv.loadUrl(MUSE_START_URL, V165WebViewShared.buildViaBrowserHeaders())
                        } else {
                            wv.reload()
                        }
                    }
                    stepNumNow == 12 -> {
                        synchronized(accountLock) {
                            capturedSecretKey = ""
                        }
                        try {
                            wv.evaluateJavascript("window.__resetV165SecretKey && window.__resetV165SecretKey();", null)
                        } catch (_: Exception) {
                        }
                        wv.loadUrl(TWO_FACTOR_URL, V165WebViewShared.buildViaBrowserHeaders())
                    }
                    stepNumNow == 5 && !fk2faAuthorizedForTab -> {
                        if (curUrl.isBlank() || curUrl == "about:blank") {
                            wv.loadUrl(MUSE_START_URL, V165WebViewShared.buildViaBrowserHeaders())
                        } else {
                            wv.reload()
                        }
                    }
                    stepNumNow in 5..8 -> wv.loadUrl(TWO_FACTOR_URL, V165WebViewShared.buildViaBrowserHeaders())
                    stepNumNow in 9..11 || stepNumNow in 13..16 -> wv.loadUrl(CONTACT_POINTS_URL, V165WebViewShared.buildViaBrowserHeaders())
                    else -> wv.reload()
                }
            }

            ui.postDelayed(tick, 2500L)
        }
        ui.postDelayed(tick, 3000L)
    }

    private fun finishEntireQueue(wasStopped: Boolean) {
        queueRunning = false
        watchdogActive = false
        museLoginReadyForTab = false
        fk2faAuthorizedForTab = false
        refreshFk2faStartGateUi()
        synchronized(emailQueue) { emailQueue.clear() }
        destroyCurrentSingleWebViewAndProfileSync()
        clearAllWebViewDataSync {
            if (isFinishing || isDestroyed) return@clearAllWebViewDataSync
            tvEmptyWebState.visibility = View.VISIBLE
            tvWebStatus.text = "🌐 1-Tab Browser Idle"
            refreshUiState()
            refreshOutputCard()

            val doneList = synchronized(completedAccountsList) { completedAccountsList.toList() }
            if (wasStopped) {
                tvProgressStatus.text = "⏹ Stopped • ✅ $doneCount/$totalEmailsInQueue Done • ⚠️ $skippedCount Skipped"
                tvProgressStatus.setTextColor(Color.parseColor("#FBBF24"))
                setTicker("⏹ প্রসেস থামানো হয়েছে ও WebView ক্লিয়ার হয়েছে।", "#FBBF24")
            } else {
                tvProgressStatus.text = "🎉 Queue Complete! ✅ ${doneList.size}/$totalEmailsInQueue Complete • ⚠️ $skippedCount Skipped"
                tvProgressStatus.setTextColor(Color.parseColor("#4ADE80"))
                if (doneList.isNotEmpty()) {
                    val joined = doneList.joinToString("\n")
                    copyTextToClipboard(
                        "IgCreate8Accounts",
                        joined,
                        "🎉 সব শেষ! ${doneList.size}টি অ্যাকাউন্ট (Number\\tPass\\t2FA) অটো Copy হয়েছে!"
                    )
                    setTicker("🎉 সব ইমেইলের কাজ শেষ! ${doneList.size}টি অ্যাকাউন্ট কপি হয়েছে।", "#4ADE80")
                } else {
                    setTicker("⚠️ কোনো অ্যাকাউন্ট সম্পন্ন হয়নি।", "#FBBF24")
                }
            }
            switchTab("main")
        }
    }

    private fun stopAllProcesses() {
        stopRequested = true
        finishEntireQueue(wasStopped = true)
    }

    private fun activeCookieManager(): CookieManager {
        val wv = activeWebView
        if (wv != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                return WebViewCompat.getProfile(wv).cookieManager
            } catch (_: Throwable) {
            }
        }
        return CookieManager.getInstance()
    }

    private fun activeWebStorage(): WebStorage {
        val wv = activeWebView
        if (wv != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                return WebViewCompat.getProfile(wv).webStorage
            } catch (_: Throwable) {
            }
        }
        return WebStorage.getInstance()
    }

    private fun destroyCurrentSingleWebViewAndProfileSync() {
        val wv = activeWebView
        val pName = activeBoundProfileName
        activeWebView = null
        activeBoundProfileName = null

        if (wv != null) {
            try {
                val cm = if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    try { WebViewCompat.getProfile(wv).cookieManager } catch (_: Throwable) { null }
                } else null
                val ws = if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    try { WebViewCompat.getProfile(wv).webStorage } catch (_: Throwable) { null }
                } else null
                ws?.deleteAllData()
                cm?.let {
                    V165WebViewShared.expireRemainingMetaCookies(it)
                    it.removeSessionCookies(null)
                    it.removeAllCookies(null)
                    it.flush()
                }
            } catch (_: Throwable) {
            }
            try {
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.clearCache(true)
                wv.clearFormData()
                wv.clearHistory()
                @Suppress("DEPRECATION")
                wv.clearSslPreferences()
                wv.removeJavascriptInterface("AndroidMetaAiBridge")
                singleWebContainer.removeView(wv)
                wv.destroy()
            } catch (_: Exception) {
            }
        }
        singleWebContainer.removeAllViews()

        if (pName != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            ui.postDelayed({
                try {
                    val store = ProfileStore.getInstance()
                    store.getProfile(pName)?.let { prof ->
                        prof.webStorage.deleteAllData()
                        prof.cookieManager.removeSessionCookies(null)
                        prof.cookieManager.removeAllCookies(null)
                        prof.cookieManager.flush()
                    }
                    store.deleteProfile(pName)
                } catch (_: Throwable) {
                }
            }, 140L)
        }
    }

    private fun clearAllWebViewDataSync(onComplete: () -> Unit) {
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
                V165WebViewShared.deleteIncogProfiles(INCOG_PREFIX)
                V165WebViewShared.clearWebViewCacheDirsOnly(applicationContext, bgCleanupExecutor, INCOG_PREFIX)
                ui.postDelayed({
                    if (!isFinishing && !isDestroyed) onComplete()
                }, 150L)
            }
        }
    }

    // ==========================================
    // SINGLE-TAB @JavascriptInterface BRIDGE
    // ==========================================
    private inner class SingleTabMetaBridge(private val accountId: Int) {

        @JavascriptInterface
        fun storageGet(): String {
            synchronized(accountLock) {
                val active = !stopRequested && queueRunning && activeAccountId == accountId
                return JSONObject().apply {
                    put("active_mode", if (active) MODE_SETUP_2FA else MODE_IDLE)
                    put("twofa_running", active)
                    put("fk2fa_authorized", fk2faAuthorizedForTab)
                    put("auto_step", autoStep)
                    put("saved_pass", currentPassword)
                    put("email_list", JSONArray().put(currentEmail))
                    put("email_index", 0)
                    put("current_2fa_phone", current2faPhone)
                    put("captured_secret_key", capturedSecretKey)
                    put("saved_device_name", "Smart Earning Z")
                    put("selected_country", getSelectedPhoneCountryKey())
                }.toString()
            }
        }

        @JavascriptInterface
        fun storageSet(jsonStr: String) {
            if (activeAccountId != accountId) return
            try {
                val obj = JSONObject(jsonStr)
                synchronized(accountLock) {
                    if (obj.has("auto_step")) {
                        val next = obj.optString("auto_step", autoStep)
                        if (next != autoStep) {
                            lastProgressAtMs = System.currentTimeMillis()
                            watchdogRecoveryCount = 0
                        }
                        autoStep = next
                    }
                    if (obj.has("current_2fa_phone")) {
                        current2faPhone = obj.optString("current_2fa_phone", "")
                        lastProgressAtMs = System.currentTimeMillis()
                    }
                    if (obj.has("captured_secret_key")) {
                        capturedSecretKey = obj.optString("captured_secret_key", "")
                        if (capturedSecretKey.isNotEmpty()) {
                            lastProgressAtMs = System.currentTimeMillis()
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        @JavascriptInterface
        fun storageRemove(keysJsonStr: String) {
            if (activeAccountId != accountId) return
            try {
                val arr = JSONArray(keysJsonStr)
                synchronized(accountLock) {
                    for (i in 0 until arr.length()) {
                        when (arr.optString(i, "")) {
                            "auto_step" -> autoStep = "1"
                            "current_2fa_phone" -> current2faPhone = ""
                            "captured_secret_key" -> capturedSecretKey = ""
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        @JavascriptInterface
        fun navigate2fa() {
            ui.post {
                if (!stopRequested && queueRunning && activeAccountId == accountId) {
                    if (!fk2faAuthorizedForTab) {
                        synchronized(accountLock) {
                            museLoginReadyForTab = true
                            autoStep = "5.5"
                            lastProgressAtMs = System.currentTimeMillis()
                        }
                        refreshFk2faStartGateUi()
                    } else {
                        activeWebView?.loadUrl(TWO_FACTOR_URL, V165WebViewShared.buildViaBrowserHeaders())
                    }
                }
            }
        }

        @JavascriptInterface
        fun navigateContactPoints() {
            ui.post {
                if (!stopRequested && queueRunning && activeAccountId == accountId) {
                    activeWebView?.loadUrl(CONTACT_POINTS_URL, V165WebViewShared.buildViaBrowserHeaders())
                }
            }
        }

        @JavascriptInterface
        fun generateRandomPhone(withPlus: Boolean): String {
            val selected = getSelectedPhoneCountryKey()
            val gen = CountryPhoneRegistry.generateRandomPhone(selected)
            return if (withPlus) gen.withPlus else gen.withoutPlus
        }

        @JavascriptInterface
        fun generateTotp(rawSecret: String): String {
            return try {
                val cleaned = rawSecret.uppercase(Locale.US).replace(Regex("[^A-Z2-7]"), "")
                if (cleaned.length < 8) return ""
                val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
                var bits = 0
                var value = 0
                val out = ArrayList<Byte>(cleaned.length)
                for (ch in cleaned) {
                    val idx = alphabet.indexOf(ch)
                    if (idx < 0) continue
                    value = (value shl 5) or idx
                    bits += 5
                    if (bits >= 8) {
                        out.add(((value ushr (bits - 8)) and 0xFF).toByte())
                        bits -= 8
                    }
                }
                val keyBytes = ByteArray(out.size) { out[it] }
                if (keyBytes.isEmpty()) return ""
                val counter = System.currentTimeMillis() / 1000L / 30L
                val msg = ByteBuffer.allocate(8).putLong(counter).array()
                val mac = Mac.getInstance("HmacSHA1")
                mac.init(SecretKeySpec(keyBytes, "HmacSHA1"))
                val hash = mac.doFinal(msg)
                val offset = hash[hash.size - 1].toInt() and 0x0F
                val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
                    ((hash[offset + 1].toInt() and 0xFF) shl 16) or
                    ((hash[offset + 2].toInt() and 0xFF) shl 8) or
                    (hash[offset + 3].toInt() and 0xFF)
                val otp = binary % 1000000
                String.format(Locale.US, "%06d", otp)
            } catch (_: Exception) {
                ""
            }
        }

        @JavascriptInterface
        fun clear2faDataAndNextAccount() {
            ui.post {
                if (stopRequested || !queueRunning || activeAccountId != accountId) return@post
                val wv = activeWebView ?: return@post
                val cm = activeCookieManager()
                val ws = activeWebStorage()
                tvWebStatus.text = "[$currentQueuePosition/$totalEmailsInQueue] Resetting..."
                ws.deleteAllData()
                cm.removeSessionCookies(null)
                cm.removeAllCookies {
                    cm.flush()
                    synchronized(accountLock) {
                        autoStep = "1"
                        museLoginReadyForTab = false
                        current2faPhone = ""
                        capturedSecretKey = ""
                    }
                    refreshFk2faStartGateUi()
                    if (!stopRequested && queueRunning && activeAccountId == accountId && activeWebView === wv) {
                        wv.loadUrl(MUSE_START_URL, V165WebViewShared.buildViaBrowserHeaders())
                    }
                }
            }
        }

        @JavascriptInterface
        fun onMuseLoginReady() {
            if (activeAccountId != accountId || !queueRunning || stopRequested) return
            var changed = false
            synchronized(accountLock) {
                if (!museLoginReadyForTab) {
                    museLoginReadyForTab = true
                    autoStep = "5.5"
                    lastProgressAtMs = System.currentTimeMillis()
                    watchdogRecoveryCount = 0
                    changed = true
                }
            }
            if (changed) {
                ui.post {
                    if (isFinishing || isDestroyed || activeAccountId != accountId) return@post
                    val shortEmail = currentEmail.substringBefore("@").take(12)
                    tvWebStatus.text = "[$currentQueuePosition/$totalEmailsInQueue] $shortEmail • ✅ Muse OK • Wait FK 2FA"
                    tvProgressStatus.text = "[$currentQueuePosition/$totalEmailsInQueue] ✅ Muse Login Done • ▶ START FK 2FA চাপুন"
                    tvProgressStatus.setTextColor(Color.parseColor("#4ADE80"))
                    refreshFk2faStartGateUi()
                    setTicker(
                        "✅ [$currentQueuePosition/$totalEmailsInQueue] $currentEmail Muse Login শেষ! ▶ START FK 2FA বাটনে ক্লিক করলে FK 2FA শুরু হবে।",
                        "#4ADE80"
                    )
                }
            }
        }

        @JavascriptInterface
        fun ping2faHeartbeat() {
            if (activeAccountId == accountId) {
                lastProgressAtMs = System.currentTimeMillis()
            }
        }

        @JavascriptInterface
        fun on2faStepStatus(stepNum: Int, msg: String) {
            if (activeAccountId != accountId) return
            val clean = msg.replace(Regex("^\\[\\d+/\\d+\\]\\s*"), "").trim()
            val newLabel = "S$stepNum • $clean"
            if (lastStatusLabel != newLabel) {
                lastStatusLabel = newLabel
                lastProgressAtMs = System.currentTimeMillis()
                watchdogRecoveryCount = 0
                ui.post {
                    if (isFinishing || isDestroyed || activeAccountId != accountId) return@post
                    val shortEmail = currentEmail.substringBefore("@").take(12)
                    tvWebStatus.text = "[$currentQueuePosition/$totalEmailsInQueue] $shortEmail • $newLabel"
                    tvProgressStatus.text = "[$currentQueuePosition/$totalEmailsInQueue] $newLabel • ✅ $doneCount Done"
                }
                setTicker("[$currentQueuePosition/$totalEmailsInQueue] $currentEmail → $clean", "#C4B5FD")
            }
        }

        @JavascriptInterface
        fun skip2faAccountAndNext() {
            ui.post {
                if (stopRequested || !queueRunning || isFinishing || isDestroyed || activeAccountId != accountId) return@post
                watchdogActive = false
                skippedCount++
                setTicker("⚠️ [$currentQueuePosition/$totalEmailsInQueue] $currentEmail স্কিপ হয়েছে → পরের ইমেইলে যাচ্ছে...", "#FBBF24")
                advanceToNextEmailInQueue()
            }
        }

        @JavascriptInterface
        fun finish2faAccountAndNext(processedEmail: String, rawPhone: String, rawSecretKey: String) {
            ui.post {
                if (stopRequested || !queueRunning || isFinishing || isDestroyed || activeAccountId != accountId) return@post
                watchdogActive = false

                val pwd = currentPassword.ifEmpty { DEFAULT_PASSWORD }
                val cleanSecret = rawSecretKey.ifBlank { synchronized(accountLock) { capturedSecretKey } }
                    .uppercase(Locale.US)
                    .replace(Regex("[^A-Z2-7]"), "")
                val resolvedRawPhone = rawPhone.ifBlank { synchronized(accountLock) { current2faPhone } }
                val digitsOnly = resolvedRawPhone.trim().replace(Regex("[^0-9]"), "")

                if (digitsOnly.isNotEmpty()) {
                    val formattedPhone = "+$digitsOnly"
                    val formattedRow = if (cleanSecret.isNotEmpty()) {
                        "$formattedPhone\t$pwd\t$cleanSecret"
                    } else {
                        "$formattedPhone\t$pwd"
                    }
                    synchronized(completedAccountsList) {
                        val exists = completedAccountsList.any {
                            it == formattedRow || it.startsWith("$formattedPhone\t")
                        }
                        if (!exists) {
                            completedAccountsList.add(formattedRow)
                            prefs.edit()
                                .putString(KEY_COMPLETED_ACCOUNTS, completedAccountsList.joinToString("\n"))
                                .apply()
                        }
                    }
                    doneCount++
                    setTicker("✅ [$currentQueuePosition/$totalEmailsInQueue] $currentEmail কমপ্লিট ($formattedPhone) → পরের ইমেইলে যাচ্ছে...", "#4ADE80")
                } else {
                    skippedCount++
                    setTicker("⚠️ [$currentQueuePosition/$totalEmailsInQueue] $currentEmail (No Phone) → পরের ইমেইলে যাচ্ছে...", "#FBBF24")
                }

                refreshOutputCard()
                advanceToNextEmailInQueue()
            }
        }
    }

    private fun copyTextToClipboard(label: String, text: String, toastMsg: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(this, toastMsg, Toast.LENGTH_SHORT).show()
    }
}
