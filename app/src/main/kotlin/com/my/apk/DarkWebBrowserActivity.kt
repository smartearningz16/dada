package com.my.apk

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.Selection
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.app.DownloadManager
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.webkit.ProfileStore
import androidx.webkit.ProxyConfig as WebKitProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.ScriptHandler
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class DarkWebBrowserActivity : AppCompatActivity() {

    companion object {
        private const val START_PAGE_URL = "https://darkweb.local/"
        private const val PROFILE_STEALTH = "darkweb_stealth_1"
    }

    private val bgExecutor = Executors.newCachedThreadPool()

    private lateinit var rootLayout: LinearLayout
    private var bgVideoView: FullScreenVideoBackgroundView? = null
    private var introOverlay: DarkWebIntroOverlay? = null
    private lateinit var btnChromiumToggle: Button
    private lateinit var btnDesktopToggle: Button
    private lateinit var btnLangSet: Button
    private lateinit var btnProxySet: Button
    private lateinit var btnProxyToggle: Button
    private lateinit var tvStatusStrip: TextView

    private lateinit var btnBack: Button
    private lateinit var btnForward: Button
    private lateinit var etUrlBar: EditText
    private lateinit var btnGoUrl: Button
    private lateinit var btnActiveReload: Button
    private lateinit var btnClearDataMenu: Button

    private lateinit var pane1Frame: FrameLayout
    private lateinit var progressBar1: ProgressBar
    private lateinit var webView1: WebView

    private var currentRealUrl: String = ""
    private var currentPageTitle: String = "New Tab"
    private var currentProgress: Int = 100

    private var hasSavedProxy: Boolean = false
    private var isProxyOn: Boolean = false
    private var isChromiumMode: Boolean = false
    private var isEphemeralChromium: Boolean = false
    private var isDesktopMode: Boolean = false
    private var isTrackerBlockerOn: Boolean = true
    private var isHttpsUpgradeOn: Boolean = true
    private var isWebRtcBlockOn: Boolean = true
    private var isCloudflareDohOn: Boolean = true
    private val blockedTrackerCount = AtomicInteger(0)
    @Volatile private var activePageHost: String = ""
    private var currentCustomLanguage: String = DarkWebNetEngine.DEFAULT_CUSTOM_LANGUAGE
    private var currentIdentity: DarkWebFingerprintEngine.TabIdentity = DarkWebFingerprintEngine.generateRandomIdentity()
    private var scriptHandler: ScriptHandler? = null
    private var fpHandler: ScriptHandler? = null
    private var zoomHandler: ScriptHandler? = null
    private var lastFittedPaneDp: Float = 0f
    private var currentConfig: DarkWebNetEngine.DarkWebProxyConfig = DarkWebNetEngine.DarkWebProxyConfig()
    private var activeBridge: DarkWebNetEngine.DarkWebProxyBridge? = null
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = pendingFileCallback ?: return@registerForActivityResult
        pendingFileCallback = null
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        cb.onReceiveValue(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)

        val (savedFlag, loadedCfg) = DarkWebNetEngine.loadConfig(this)
        hasSavedProxy = savedFlag
        currentConfig = loadedCfg
        isProxyOn = savedFlag && DarkWebNetEngine.isSavedEnabled(this)
        isChromiumMode = DarkWebChromiumEngine.isChromiumEngineEnabled(this) && !isProxyOn
        isEphemeralChromium = DarkWebChromiumEngine.isEphemeralModeEnabled(this)
        isDesktopMode = DarkWebNetEngine.isDesktopModeEnabled(this)
        isTrackerBlockerOn = DarkWebNetEngine.isTrackerBlockerEnabled(this)
        isHttpsUpgradeOn = DarkWebNetEngine.isHttpsUpgradeEnabled(this)
        isWebRtcBlockOn = DarkWebNetEngine.isWebRtcBlockEnabled(this)
        isCloudflareDohOn = DarkWebNetEngine.isCloudflareDohEnabled(this)
        currentCustomLanguage = DarkWebNetEngine.loadCustomLanguage(this)

        // Warm up installed Chromium host engine immediately for zero-lag launches
        DarkWebChromiumEngine.bindAndWarmup(this, "https://www.instagram.com/")

        buildUi()
        initWebView()
        updateChromiumToggleUi()
        updateDesktopToggleUi()
        updateProxyControlsUi()

        // Always activate Cloudflare DoH DNS (1.1.1.1 / 1.0.0.1) across the entire WebView immediately!
        if (isProxyOn && hasSavedProxy) {
            applyProxyOverrideForBothTabs(currentConfig, showToast = false)
        } else {
            applyProxyOverrideForBothTabs(currentConfig.dnsOnlyConfig(), showToast = false)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val wv = currentWebView()
                if (wv.canGoBack()) {
                    wv.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()

    private fun makeCardDrawable(
        fillHex: String,
        strokeHex: String,
        radiusDp: Float = 12f,
        strokeWidthDp: Float = 1f
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * resources.displayMetrics.density
            setColor(Color.parseColor(fillHex))
            setStroke(
                (strokeWidthDp * resources.displayMetrics.density).toInt().coerceAtLeast(1),
                Color.parseColor(strokeHex)
            )
        }
    }

    private fun safeGetFont(resId: Int): Typeface? {
        return try {
            ResourcesCompat.getFont(this, resId)
        } catch (_: Throwable) {
            null
        }
    }

    private fun isWebFeatureSupported(feature: String): Boolean {
        return try {
            WebViewFeature.isFeatureSupported(feature)
        } catch (_: Throwable) {
            false
        }
    }

    private fun buildUi() {
        val sansFont = safeGetFont(R.font.plus_jakarta_sans)
        val monoFont = safeGetFont(R.font.jetbrains_mono)

        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // 1. Top Header Bar
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#90090E14"))
            setPadding(dp(12f), dp(4f), dp(12f), dp(4f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val brandIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_darkweb_logo)
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = "Dark Web Logo"
            background = makeCardDrawable("#010A11", "#22FF66", 8f, 1f)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(30f), dp(30f)).apply {
                marginEnd = dp(10f)
            }
        }
        header.addView(brandIcon)

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = "DARK WEB"
            textSize = 14.5f
            setTextColor(Color.parseColor("#F8FAFC"))
            setTypeface(sansFont, Typeface.BOLD)
            maxLines = 1
        })
        titleCol.addView(TextView(this).apply {
            text = "Chromium Stealth"
            textSize = 10f
            setTextColor(Color.parseColor("#67E8F9"))
            setTypeface(monoFont, Typeface.NORMAL)
            maxLines = 1
        })
        header.addView(titleCol)

        btnDesktopToggle = Button(this).apply {
            text = "PC: OFF"
            contentDescription = "Toggle Desktop Mode ON or OFF"
            textSize = 11f
            setTextColor(Color.parseColor("#CBD5E1"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#111822", "#334155", 10f, 1.2f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            minWidth = dp(48f)
            setPadding(dp(10f), 0, dp(10f), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(48f)
            ).apply { marginEnd = dp(6f) }
            setOnClickListener { toggleDesktopModeWithoutReload() }
        }
        header.addView(btnDesktopToggle)

        btnLangSet = Button(this).apply {
            text = "Lang"
            contentDescription = "Set Custom Language Code"
            textSize = 11.5f
            setTextColor(Color.parseColor("#C4B5FD"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#161026", "#A855F7", 10f, 1.2f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            minWidth = dp(48f)
            setPadding(dp(10f), 0, dp(10f), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(48f)
            )
            setOnClickListener { showLanguageConfigDialog() }
        }
        header.addView(btnLangSet)
        rootLayout.addView(header)

        // 1B. Dedicated Always-Visible Chromium Engine Control Bar
        val chromiumBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#B0070C12"))
            setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        btnChromiumToggle = Button(this).apply {
            text = "⚡ Chromium: ON"
            contentDescription = "Toggle Real Chromium Engine ON or OFF"
            textSize = 11f
            setTextColor(Color.parseColor("#041E15"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#22FF66", "#22FF66", 10f, 0f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(44f)
            setPadding(dp(6f), 0, dp(6f), 0)
            layoutParams = LinearLayout.LayoutParams(0, dp(44f), 1.1f).apply { marginEnd = dp(6f) }
            setOnClickListener { toggleChromiumEngineMode() }
        }
        chromiumBar.addView(btnChromiumToggle)

        val btnChromiumHost = Button(this).apply {
            text = "⚙ Chromium Host"
            contentDescription = "Choose Chromium Host Browser and Site Data Settings"
            textSize = 11f
            setTextColor(Color.parseColor("#67E8F9"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#0B1C26", "#0EA5E9", 10f, 1.1f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(44f)
            setPadding(dp(6f), 0, dp(6f), 0)
            layoutParams = LinearLayout.LayoutParams(0, dp(44f), 1f).apply { marginEnd = dp(6f) }
            setOnClickListener { showChromiumHostDialog() }
        }
        chromiumBar.addView(btnChromiumHost)

        val btnOpenChromium = Button(this).apply {
            text = "🚀 Open Chromium"
            contentDescription = "Open Current Link or Instagram in Chromium Now"
            textSize = 11f
            setTextColor(Color.parseColor("#FDBA74"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#1A1208", "#EA580C", 10f, 1.1f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(44f)
            setPadding(dp(6f), 0, dp(6f), 0)
            layoutParams = LinearLayout.LayoutParams(0, dp(44f), 1f)
            setOnClickListener {
                val target = etUrlBar.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    ?.let { normalizeInputToUrl(it) }
                    ?: currentRealUrl.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                    ?: "https://www.instagram.com/"
                if (!openUrlInChromiumIfActive(target)) {
                    Toast.makeText(this@DarkWebBrowserActivity, "No Chromium browser installed on device.", Toast.LENGTH_SHORT).show()
                }
            }
        }
        chromiumBar.addView(btnOpenChromium)
        rootLayout.addView(chromiumBar)

        // 2. Proxy & Status Control Strip
        val statusProxyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#90070B10"))
            setPadding(dp(12f), dp(3f), dp(12f), dp(4f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        tvStatusStrip = TextView(this).apply {
            textSize = 10.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(monoFont, Typeface.NORMAL)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8f)
            }
        }
        statusProxyRow.addView(tvStatusStrip)

        btnProxySet = Button(this).apply {
            text = "Proxy Set"
            contentDescription = "Configure Proxy and DNS"
            textSize = 11f
            setTextColor(Color.parseColor("#E2E8F0"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#0F1A24", "#0EA5E9", 10f, 1.2f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            minWidth = dp(48f)
            setPadding(dp(10f), 0, dp(10f), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(48f)
            ).apply { marginEnd = dp(6f) }
            setOnClickListener { showProxySetDialog() }
        }
        statusProxyRow.addView(btnProxySet)

        btnProxyToggle = Button(this).apply {
            text = "Proxy: OFF"
            contentDescription = "Toggle Proxy ON or OFF"
            textSize = 11f
            setTextColor(Color.parseColor("#CBD5E1"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#131922", "#334155", 10f, 1.2f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            minWidth = dp(48f)
            setPadding(dp(10f), 0, dp(10f), 0)
            visibility = View.GONE // Appears only after saving proxy settings
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(48f)
            )
            setOnClickListener { toggleProxyStateWithoutReload() }
        }
        statusProxyRow.addView(btnProxyToggle)
        rootLayout.addView(statusProxyRow)

        // 3. URL & Navigation Bar
        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#900A0F16"))
            setPadding(dp(6f), dp(3f), dp(6f), dp(4f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        btnBack = makeNavIconBtn("←", "Go Back", sansFont) {
            if (webView1.canGoBack()) webView1.goBack()
        }
        navRow.addView(btnBack)

        btnForward = makeNavIconBtn("→", "Go Forward", sansFont) {
            if (webView1.canGoForward()) webView1.goForward()
        }
        navRow.addView(btnForward)

        etUrlBar = EditText(this).apply {
            hint = "Enter URL or link..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 13f
            setTypeface(monoFont, Typeface.NORMAL)
            background = makeCardDrawable("#060A0F", "#243242", 10f, 1f)
            isSingleLine = true
            setSelectAllOnFocus(true)
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
            layoutParams = LinearLayout.LayoutParams(0, dp(48f), 1f).apply {
                marginStart = dp(4f)
                marginEnd = dp(4f)
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                    navigateActiveTabFromBar()
                    true
                } else {
                    false
                }
            }
        }
        navRow.addView(etUrlBar)

        btnGoUrl = Button(this).apply {
            text = "Go"
            contentDescription = "Open Link"
            textSize = 12f
            setTextColor(Color.parseColor("#041E15"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#22FF66", "#22FF66", 10f, 0f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumWidth = dp(48f)
            minimumHeight = dp(48f)
            setPadding(dp(10f), 0, dp(10f), 0)
            layoutParams = LinearLayout.LayoutParams(dp(48f), dp(48f)).apply {
                marginEnd = dp(4f)
            }
            setOnClickListener { navigateActiveTabFromBar() }
        }
        navRow.addView(btnGoUrl)

        btnActiveReload = makeNavIconBtn("↻", "Reload Page", sansFont) {
            reloadCurrentPage()
        }
        navRow.addView(btnActiveReload)

        btnClearDataMenu = Button(this).apply {
            text = "Data"
            contentDescription = "Wipe Data and Rotate Identity"
            textSize = 11.5f
            setTextColor(Color.parseColor("#FDA4AF"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#1F0D14", "#F43F5E", 10f, 1f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumWidth = dp(48f)
            minimumHeight = dp(48f)
            setPadding(dp(8f), 0, dp(8f), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(48f)
            ).apply { marginStart = dp(2f) }
            setOnClickListener { showClearDataChooserDialog() }
        }
        navRow.addView(btnClearDataMenu)
        rootLayout.addView(navRow)

        // 4. Full-Screen Single-Tab Stealth WebView Container
        pane1Frame = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        progressBar1 = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                dp(3f),
                Gravity.TOP
            )
        }
        pane1Frame.addView(progressBar1)
        rootLayout.addView(pane1Frame)

        val videoBg = FullScreenVideoBackgroundView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        bgVideoView = videoBg

        val outerHost = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#05080B"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            addView(videoBg)
            addView(rootLayout)
        }

        val overlay = DarkWebIntroOverlay(this, currentCustomLanguage, enableSynthAudio = false) {
            introOverlay = null
        }
        introOverlay = overlay
        outerHost.addView(
            overlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(outerHost)
    }

    private fun makeNavIconBtn(
        label: String,
        desc: String,
        font: Typeface?,
        onClick: () -> Unit
    ): Button {
        return Button(this).apply {
            text = label
            contentDescription = desc
            textSize = 16f
            setTextColor(Color.parseColor("#E2E8F0"))
            setTypeface(font, Typeface.BOLD)
            background = makeCardDrawable("#0F1722", "#1E293B", 10f, 1f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            setPadding(0, 0, 0, 0)
            minimumWidth = dp(48f)
            minimumHeight = dp(48f)
            layoutParams = LinearLayout.LayoutParams(dp(44f), dp(48f)).apply {
                marginEnd = dp(3f)
            }
            setOnClickListener { onClick() }
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun initWebView() {
        webView1 = createConfiguredWebView(profileName = PROFILE_STEALTH)

        pane1Frame.addView(
            webView1,
            0,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        webView1.visibility = View.VISIBLE
        webView1.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                etUrlBar.clearFocus()
            }
            false
        }
        webView1.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val density = resources.displayMetrics.density.coerceAtLeast(1f)
            val newDp = (v.width / density)
            if (newDp >= 120f && kotlin.math.abs(newDp - lastFittedPaneDp) >= 4f) {
                lastFittedPaneDp = newDp
                installFitToPaneScript(webView1)
                webView1.evaluateJavascript(buildFitToPaneJs(newDp), null)
            }
        }

        loadStartPage(webView1)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(profileName: String): WebView {
        val wv = WebView(this)
        if (isWebFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                ProfileStore.getInstance().getOrCreateProfile(profileName)
                WebViewCompat.setProfile(wv, profileName)
            } catch (_: Throwable) {
            }
        }
        try {
            val cm = getCookieManagerForWebView(wv)
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(wv, true)
        } catch (_: Throwable) {
        }

        wv.setBackgroundColor(Color.TRANSPARENT)
        wv.setInitialScale(0)
        wv.overScrollMode = View.OVER_SCROLL_NEVER
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            textZoom = 100
            layoutAlgorithm = WebSettings.LayoutAlgorithm.NORMAL
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            saveFormData = false
            @Suppress("DEPRECATION")
            savePassword = false
            setGeolocationEnabled(false)
            setNeedInitialFocus(false)
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
        }

        // Prevent Android WebView from leaking app package name via X-Requested-With header
        if (isWebFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            try {
                WebSettingsCompat.setRequestedWithHeaderOriginAllowList(wv.settings, emptySet())
            } catch (_: Throwable) {
            }
        }
        if (isWebFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
            try {
                WebSettingsCompat.setSafeBrowsingEnabled(wv.settings, false)
            } catch (_: Throwable) {
            }
        }
        // Disable Privacy Sandbox / Attribution Reporting cross-site tracking
        if (isWebFeatureSupported(WebViewFeature.ATTRIBUTION_REGISTRATION_BEHAVIOR)) {
            try {
                WebSettingsCompat.setAttributionRegistrationBehavior(
                    wv.settings,
                    WebSettingsCompat.ATTRIBUTION_BEHAVIOR_DISABLED
                )
            } catch (_: Throwable) {
            }
        }

        wv.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (isFinishing || isDestroyed || url.isNullOrBlank()) return@setDownloadListener
            val guessedName = try {
                URLUtil.guessFileName(url, contentDisposition, mimeType)
            } catch (_: Throwable) {
                "download_file"
            }
            AlertDialog.Builder(this@DarkWebBrowserActivity)
                .setTitle("Download File")
                .setMessage("Download \"$guessedName\"?")
                .setPositiveButton("Download") { _, _ ->
                    try {
                        val req = DownloadManager.Request(Uri.parse(url)).apply {
                            setMimeType(mimeType)
                            addRequestHeader("User-Agent", userAgent ?: wv.settings.userAgentString)
                            val cookies = try { getCookieManagerForWebView(wv).getCookie(url) } catch (_: Throwable) { null }
                            if (!cookies.isNullOrEmpty()) addRequestHeader("Cookie", cookies)
                            setTitle(guessedName)
                            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                            setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, guessedName)
                        }
                        val dm = getSystemService(DOWNLOAD_SERVICE) as? DownloadManager
                        dm?.enqueue(req)
                        Toast.makeText(this@DarkWebBrowserActivity, "Downloading $guessedName...", Toast.LENGTH_SHORT).show()
                    } catch (_: Throwable) {
                        Toast.makeText(this@DarkWebBrowserActivity, "Download failed.", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        applyIdentityUserAgentToWebView(wv)
        installFingerprintScript(wv)
        installFitToPaneScript(wv)
        installCustomLanguageScript(wv)

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                if (isTrackerBlockerOn && request != null && !request.isForMainFrame) {
                    val reqHost = request.url?.host.orEmpty()
                    if (reqHost.isNotEmpty() && DarkWebNetEngine.isBlockedTrackerHost(reqHost, activePageHost)) {
                        val count = blockedTrackerCount.incrementAndGet()
                        if (count == 1 || count % 5 == 0) {
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) updateProxyControlsUi()
                            }
                        }
                        return WebResourceResponse(
                            "text/plain",
                            "utf-8",
                            200,
                            "OK",
                            mapOf("Cache-Control" to "no-store"),
                            ByteArrayInputStream(ByteArray(0))
                        )
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString().orEmpty()
                if (url.isBlank()) return false
                val lower = url.lowercase(Locale.US)
                if (lower.startsWith("file://") || lower.startsWith("content://") || lower.startsWith("javascript:")) {
                    return true
                }
                if (lower.startsWith("http://") || lower.startsWith("https://")) {
                    if (request?.isForMainFrame == true && !request.isRedirect && view != null) {
                        val upgraded = maybeUpgradeToHttps(url)
                        if (isChromiumMode && openUrlInChromiumIfActive(upgraded)) {
                            return true
                        }
                        loadUrlWithCustomLanguage(view, upgraded)
                        return true
                    }
                    return false
                }
                if (lower == "about:blank") {
                    return false
                }
                if (lower.startsWith("intent://")) {
                    try {
                        val intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                        val fallback = intent.getStringExtra("browser_fallback_url")
                        if (!fallback.isNullOrBlank() && view != null) {
                            loadUrlWithCustomLanguage(view, maybeUpgradeToHttps(fallback))
                        }
                    } catch (_: Exception) {
                    }
                    return true
                }
                // Guard external scheme launches (prevents silent installed-app fingerprinting)
                if (!isFinishing && !isDestroyed) {
                    AlertDialog.Builder(this@DarkWebBrowserActivity)
                        .setTitle("External App Blocked")
                        .setMessage("This page tried to open an external app link:\n$url\n\nAllow opening it?")
                        .setPositiveButton("Open") { _, _ ->
                            try {
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            } catch (_: Exception) {
                            }
                        }
                        .setNegativeButton("Block", null)
                        .show()
                }
                return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                val u = url.orEmpty()
                activePageHost = if (u == START_PAGE_URL) "" else hostOf(u)
                val pDp = view?.let { getPaneWidthDp(it) } ?: 360f
                val langProf = DarkWebNetEngine.resolveCountryLanguage(currentCustomLanguage)
                val fpJs = DarkWebFingerprintEngine.buildAntiFingerprintJs(
                    currentIdentity,
                    isDesktopMode,
                    langProf,
                    blockWebRtc = isWebRtcBlockOn,
                    blockTrackers = isTrackerBlockerOn
                )
                view?.evaluateJavascript(fpJs, null)
                view?.evaluateJavascript(buildFitToPaneJs(pDp), null)
                if (u != START_PAGE_URL) {
                    updateTabMetadata(u, null)
                } else {
                    updateTabMetadata("", "New Tab")
                }
                syncUrlBarWithActiveTab()
                syncNavButtonStates()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                val u = url.orEmpty()
                activePageHost = if (u == START_PAGE_URL) "" else hostOf(u)
                val title = view?.title?.trim().orEmpty()
                val pDp = view?.let { getPaneWidthDp(it) } ?: 360f
                val langProf = DarkWebNetEngine.resolveCountryLanguage(currentCustomLanguage)
                val fpJs = DarkWebFingerprintEngine.buildAntiFingerprintJs(
                    currentIdentity,
                    isDesktopMode,
                    langProf,
                    blockWebRtc = isWebRtcBlockOn,
                    blockTrackers = isTrackerBlockerOn
                )
                view?.evaluateJavascript(fpJs, null)
                view?.evaluateJavascript(buildFitToPaneJs(pDp), null)
                if (u == START_PAGE_URL) {
                    updateTabMetadata("", "New Tab")
                } else {
                    updateTabMetadata(u, title.ifEmpty { hostOf(u) })
                }
                syncUrlBarWithActiveTab()
                syncNavButtonStates()
                updateProxyControlsUi()
                try {
                    val cm = getCookieManagerForWebView(view ?: webView1)
                    cm.flush()
                } catch (_: Throwable) {
                }
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: android.webkit.PermissionRequest?) {
                if (request == null) return
                try {
                    val host = request.origin?.host?.lowercase(Locale.US).orEmpty()
                    val isTrustedVerify = host == "instagram.com" || host.endsWith(".instagram.com") ||
                        host == "facebook.com" || host.endsWith(".facebook.com") ||
                        host == "meta.com" || host.endsWith(".meta.com")
                    if (isTrustedVerify) {
                        // Keep Instagram/Meta human verification (video selfie) working smoothly
                        request.grant(request.resources)
                    } else if (!isFinishing && !isDestroyed) {
                        val resSummary = request.resources.joinToString(", ") {
                            it.substringAfterLast('.').replace("RESOURCE_", "")
                        }
                        AlertDialog.Builder(this@DarkWebBrowserActivity)
                            .setTitle("Permission Blocked")
                            .setMessage("Site \"${host.ifBlank { "unknown" }}\" requested access to: $resSummary.\n\nAllow or keep blocked?")
                            .setPositiveButton("Allow") { _, _ ->
                                try { request.grant(request.resources) } catch (_: Throwable) {}
                            }
                            .setNegativeButton("Block") { _, _ ->
                                try { request.deny() } catch (_: Throwable) {}
                            }
                            .setOnCancelListener {
                                try { request.deny() } catch (_: Throwable) {}
                            }
                            .show()
                    } else {
                        request.deny()
                    }
                } catch (_: Throwable) {
                    try { request.deny() } catch (_: Throwable) {}
                }
            }
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                currentProgress = newProgress
                updateTabProgressUi(newProgress)
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                val u = view?.url.orEmpty()
                if (u != START_PAGE_URL && !title.isNullOrBlank()) {
                    updateTabMetadata(null, title.trim())
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                pendingFileCallback?.onReceiveValue(null)
                pendingFileCallback = filePathCallback
                return try {
                    val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                    fileChooserLauncher.launch(intent)
                    true
                } catch (_: Exception) {
                    pendingFileCallback = null
                    false
                }
            }

            override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                if (isFinishing || isDestroyed) {
                    result?.cancel()
                    return true
                }
                AlertDialog.Builder(this@DarkWebBrowserActivity)
                    .setTitle("Dark Web")
                    .setMessage(message.orEmpty())
                    .setPositiveButton("OK") { _, _ -> result?.confirm() }
                    .setOnCancelListener { result?.cancel() }
                    .show()
                return true
            }

            override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                if (isFinishing || isDestroyed) {
                    result?.cancel()
                    return true
                }
                AlertDialog.Builder(this@DarkWebBrowserActivity)
                    .setTitle("Confirm")
                    .setMessage(message.orEmpty())
                    .setPositiveButton("OK") { _, _ -> result?.confirm() }
                    .setNegativeButton("Cancel") { _, _ -> result?.cancel() }
                    .setOnCancelListener { result?.cancel() }
                    .show()
                return true
            }

            override fun onJsPrompt(
                view: WebView?,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: JsPromptResult?
            ): Boolean {
                if (isFinishing || isDestroyed) {
                    result?.cancel()
                    return true
                }
                val input = EditText(this@DarkWebBrowserActivity).apply {
                    setText(defaultValue.orEmpty())
                }
                AlertDialog.Builder(this@DarkWebBrowserActivity)
                    .setTitle(message.orEmpty())
                    .setView(input)
                    .setPositiveButton("OK") { _, _ -> result?.confirm(input.text?.toString().orEmpty()) }
                    .setNegativeButton("Cancel") { _, _ -> result?.cancel() }
                    .setOnCancelListener { result?.cancel() }
                    .show()
                return true
            }
        }

        return wv
    }

    private fun getCookieManagerForWebView(wv: WebView): CookieManager {
        if (isWebFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                return WebViewCompat.getProfile(wv).cookieManager
            } catch (_: Throwable) {
            }
        }
        return CookieManager.getInstance()
    }

    private fun getWebStorageForWebView(wv: WebView): WebStorage {
        if (isWebFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                return WebViewCompat.getProfile(wv).webStorage
            } catch (_: Throwable) {
            }
        }
        return WebStorage.getInstance()
    }

    private fun loadStartPage(wv: WebView) {
        currentRealUrl = ""
        activePageHost = ""
        currentPageTitle = "New Tab"
        val id = currentIdentity
        val escapedLang = TextUtils.htmlEncode(currentCustomLanguage)
        val escapedId = TextUtils.htmlEncode(id.idTag)
        val escapedTz = TextUtils.htmlEncode(id.timeZoneId)
        val escapedDns = TextUtils.htmlEncode(currentConfig.effectiveDnsString())
        val dohLabel = if (isCloudflareDohOn) "Encrypted DoH" else "DNS"
        val escapedModel = TextUtils.htmlEncode(if (isDesktopMode) "${id.desktopPlatformVer} PC" else id.mobileModel)
        val blockedCount = blockedTrackerCount.get()
        val chromiumHost = DarkWebChromiumEngine.resolveBestHost(this)
        val embeddedVer = DarkWebChromiumEngine.getEmbeddedChromiumVersion(this)
        val engineLabel = if (isChromiumMode && chromiumHost != null) {
            val ephTag = if (isEphemeralChromium) "Incognito" else "Chrome Tab"
            "🌐 ${chromiumHost.label} ${chromiumHost.versionName} ($ephTag)"
        } else {
            "⚡ Isolated $embeddedVer (Auto IG Clear • Screen Rec OK)"
        }
        val escapedEngine = TextUtils.htmlEncode(engineLabel)
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, minimum-scale=1.0, user-scalable=no">
            <style>
              html, body { -webkit-text-size-adjust:100%; text-size-adjust:100%; touch-action:pan-y; overflow-x:hidden; min-height:100vh; }
              body { background:rgba(5,8,11,0.34); color:#E2E8F0; font-family:sans-serif; margin:0; padding:18px 16px; }
              .badge { display:inline-block; padding:4px 10px; border-radius:999px; background:rgba(15,36,25,0.78); color:#22FF66; border:1px solid #166534; font-size:11.5px; font-weight:700; }
              .pills { display:flex; flex-wrap:wrap; gap:6px; margin-top:10px; }
              .chromepill { display:inline-block; padding:5px 9px; border-radius:8px; background:rgba(6,34,20,0.86); color:#4ADE80; border:1px solid #22C55E; font-size:11px; font-family:monospace; font-weight:700; }
              .dnspill { display:inline-block; padding:5px 9px; border-radius:8px; background:rgba(30,20,6,0.82); color:#FDBA74; border:1px solid #EA580C; font-size:11px; font-family:monospace; font-weight:700; }
              .shieldpill { display:inline-block; padding:5px 9px; border-radius:8px; background:rgba(8,36,24,0.82); color:#34D399; border:1px solid #059669; font-size:11px; font-family:monospace; font-weight:700; }
              .idpill { display:inline-block; padding:5px 9px; border-radius:8px; background:rgba(9,27,36,0.78); color:#67E8F9; border:1px solid #0E7490; font-size:11px; font-family:monospace; }
              .langpill { display:inline-block; padding:5px 9px; border-radius:8px; background:rgba(22,16,38,0.78); color:#C4B5FD; border:1px solid #6D28D9; font-size:11px; font-family:monospace; word-break:break-all; }
              h1 { margin:14px 0 6px; font-size:20px; color:#FFFFFF; }
              p { color:#CBD5E1; font-size:13px; line-height:1.45; margin:0 0 14px; }
              .grid { display:grid; grid-template-columns:1fr 1fr; gap:8px; }
              a.chip { text-decoration:none; padding:12px 10px; border-radius:10px; background:rgba(13,21,32,0.74); border:1px solid #1E293B; color:#67E8F9; font-size:13px; font-weight:600; text-align:center; }
            </style>
            </head>
            <body>
              <div class="badge">DARK WEB • CHROMIUM ENGINE + ZERO-TRACE</div>
              <div class="pills">
                <div class="chromepill">$escapedEngine</div>
                <div class="dnspill">☁️ CF $dohLabel: $escapedDns</div>
                <div class="shieldpill">🛡 Trackers Blocked: $blockedCount</div>
                <div class="idpill">ID: $escapedId ($escapedModel)</div>
                <div class="idpill">TZ: $escapedTz</div>
                <div class="langpill">Lang: $escapedLang</div>
              </div>
              <h1>Chromium Stealth Ready</h1>
              <p>Isolated Chromium Engine Active — Screen Share/Record OK, 1-Tap Instagram-Only Cookie Clear (0% Main Chrome Touch), Cloudflare DoH 1.1.1.1 & 108-Signal Shield.</p>
              <div class="grid">
                <a class="chip" href="https://www.instagram.com/">Instagram (PWA)</a>
                <a class="chip" href="https://dnsleaktest.com">DNS Leak Test</a>
                <a class="chip" href="https://1.1.1.1/cdn-cgi/trace">Cloudflare Trace</a>
                <a class="chip" href="https://whoer.net">whoer.net</a>
                <a class="chip" href="https://ipleak.net">ipleak.net</a>
                <a class="chip" href="https://browserleaks.com/webrtc">WebRTC Leak</a>
                <a class="chip" href="https://browserleaks.com/canvas">Canvas Leak</a>
                <a class="chip" href="https://abrahamjuliot.github.io/creepjs/">CreepJS Check</a>
                <a class="chip" href="https://browserleaks.com/javascript">JS Identity</a>
                <a class="chip" href="https://duckduckgo.com">DuckDuckGo</a>
              </div>
            </body>
            </html>
        """.trimIndent()
        wv.loadDataWithBaseURL(START_PAGE_URL, html, "text/html", "UTF-8", null)
        syncUrlBarWithActiveTab()
    }

    private fun getPaneWidthDp(wv: WebView): Float {
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val measured = if (wv.width > 0) (wv.width / density) else (resources.displayMetrics.widthPixels / density)
        return measured.coerceAtLeast(240f)
    }

    private fun applyIdentityUserAgentToWebView(wv: WebView) {
        try {
            wv.settings.userAgentString = DarkWebFingerprintEngine.resolveUserAgent(currentIdentity, isDesktopMode)
        } catch (_: Throwable) {
        }
    }

    private fun installFingerprintScript(wv: WebView) {
        if (!isWebFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val langProf = DarkWebNetEngine.resolveCountryLanguage(currentCustomLanguage)
        val script = DarkWebFingerprintEngine.buildAntiFingerprintJs(
            currentIdentity,
            isDesktopMode,
            langProf,
            blockWebRtc = isWebRtcBlockOn,
            blockTrackers = isTrackerBlockerOn
        )
        try {
            try { fpHandler?.remove() } catch (_: Throwable) {}
            fpHandler = WebViewCompat.addDocumentStartJavaScript(wv, script, setOf("*"))
        } catch (_: Throwable) {
        }
    }

    private fun buildFitToPaneJs(paneWidthDp: Float): String {
        val safePaneDp = String.format(Locale.US, "%.2f", paneWidthDp.coerceAtLeast(240f))
        val desktopFlag = if (isDesktopMode) "true" else "false"
        return """
            (function(){
              try {
                var PANE_DP = $safePaneDp;
                var IS_DESKTOP = $desktopFlag;
                function applyFit() {
                  var head = document.head || document.getElementsByTagName('head')[0] || document.documentElement;
                  if (!head) return;
                  var isLocal = (location && location.href && location.href.indexOf('https://darkweb.local') === 0);
                  if (isLocal) return;
                  var host = (location && location.hostname) ? location.hostname.toLowerCase() : '';
                  var isSocial = (host.indexOf('instagram.com') !== -1 || host.indexOf('facebook.com') !== -1 || host.indexOf('meta.com') !== -1);
                  if (isSocial && !IS_DESKTOP) return; // Keep Instagram mobile layout pure for touch and captcha verification
                  var baseW = IS_DESKTOP ? 1024 : PANE_DP;
                  var sw = Math.max(
                    document.documentElement ? (document.documentElement.scrollWidth || 0) : 0,
                    document.body ? (document.body.scrollWidth || 0) : 0
                  );
                  var targetW = Math.min(Math.max(baseW, sw > (baseW + 18) ? sw : baseW), 1600);
                  var scaleNum = Math.max(0.06, Math.min(1.0, PANE_DP / targetW));
                  var scale = scaleNum.toFixed(4);
                  var metaContent = 'width=' + targetW + ', initial-scale=' + scale + ', minimum-scale=' + scale + ', maximum-scale=' + scale + ', user-scalable=no';
                  var metas = document.querySelectorAll('meta[name="viewport"]');
                  if (metas.length > 0) {
                    for (var i = 0; i < metas.length; i++) {
                      if (metas[i].getAttribute('content') !== metaContent) {
                        metas[i].setAttribute('content', metaContent);
                      }
                    }
                  } else {
                    var m = document.createElement('meta');
                    m.name = 'viewport';
                    m.content = metaContent;
                    head.appendChild(m);
                  }
                  if (!document.getElementById('__dw_fit_style')) {
                    var st = document.createElement('style');
                    st.id = '__dw_fit_style';
                    st.textContent = 'html, body { max-width: 100% !important; overflow-x: hidden !important; -webkit-text-size-adjust: 100% !important; text-size-adjust: 100% !important; touch-action: pan-y !important; } img, video, iframe, canvas, svg, table { max-width: 100% !important; } * { box-sizing: border-box; }';
                    head.appendChild(st);
                  }
                }
                applyFit();
                if (document.readyState === 'loading') {
                  document.addEventListener('DOMContentLoaded', applyFit, { once: true });
                }
                window.addEventListener('load', function(){
                  applyFit();
                  setTimeout(applyFit, 300);
                }, { once: true });
              } catch(e){}
            })();
        """.trimIndent()
    }

    private fun installFitToPaneScript(wv: WebView) {
        if (!isWebFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val script = buildFitToPaneJs(getPaneWidthDp(wv))
        try {
            try { zoomHandler?.remove() } catch (_: Throwable) {}
            zoomHandler = WebViewCompat.addDocumentStartJavaScript(wv, script, setOf("*"))
        } catch (_: Throwable) {
        }
    }

    private fun installCustomLanguageScript(wv: WebView) {
        // Unified into installFingerprintScript() so Intl.DateTimeFormat, navigator.language,
        // speechSynthesis voices, iframes & workers all stay 100% native-cloaked with zero double-wrapping.
        try { scriptHandler?.remove() } catch (_: Throwable) {}
        scriptHandler = null
        installFingerprintScript(wv)
    }

    private fun maybeUpgradeToHttps(url: String): String {
        if (!isHttpsUpgradeOn) return url
        if (!url.startsWith("http://", ignoreCase = true)) return url
        val host = hostOf(url).lowercase(Locale.US)
        if (host.isBlank() ||
            host == "localhost" ||
            host == "127.0.0.1" ||
            host.endsWith(".local") ||
            host.endsWith(".onion") ||
            host == "ip-api.com" ||
            host.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$"))
        ) {
            return url
        }
        return "https://" + url.substring(7)
    }

    private fun loadUrlWithCustomLanguage(wv: WebView, url: String) {
        val targetUrl = maybeUpgradeToHttps(url)
        val prof = DarkWebNetEngine.resolveCountryLanguage(currentCustomLanguage)
        val headers = LinkedHashMap<String, String>().apply {
            put("Accept-Language", prof.acceptHeader)
            put("DNT", "1")
            put("Sec-GPC", "1")
            put("Upgrade-Insecure-Requests", "1")
            putAll(DarkWebFingerprintEngine.buildClientHintsHeaders(currentIdentity, isDesktopMode))
        }
        try {
            wv.loadUrl(targetUrl, headers)
        } catch (_: Throwable) {
            wv.loadUrl(targetUrl)
        }
    }

    private fun currentWebView(): WebView = webView1

    private fun reloadCurrentPage() {
        val cur = webView1.url.orEmpty()
        if (cur.isBlank() || cur == START_PAGE_URL) {
            loadStartPage(webView1)
        } else {
            loadUrlWithCustomLanguage(webView1, cur)
        }
        Toast.makeText(this, "Reloading...", Toast.LENGTH_SHORT).show()
    }

    private fun openUrlInChromiumIfActive(url: String): Boolean {
        val targetUrl = maybeUpgradeToHttps(url)
        val prof = DarkWebNetEngine.resolveCountryLanguage(currentCustomLanguage)
        val launched = DarkWebChromiumEngine.launchInChromium(
            ctx = this,
            url = targetUrl,
            acceptLanguage = prof.acceptHeader,
            ephemeral = isEphemeralChromium
        )
        if (launched) {
            currentRealUrl = targetUrl
            syncUrlBarWithActiveTab()
        }
        return launched
    }

    private fun navigateActiveTabFromBar() {
        val raw = etUrlBar.text?.toString().orEmpty().trim()
        if (raw.isEmpty()) return
        hideKeyboard()
        val resolved = normalizeInputToUrl(raw)
        if (isChromiumMode && openUrlInChromiumIfActive(resolved)) {
            return
        }
        loadUrlWithCustomLanguage(webView1, resolved)
        webView1.requestFocus()
    }

    private fun normalizeInputToUrl(raw: String): String {
        val t = raw.trim()
        val lower = t.lowercase(Locale.US)
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower == "about:blank") {
            return t
        }
        val looksLikeHost = !t.contains(' ') && (
            t.contains('.') ||
                lower.startsWith("localhost") ||
                t.startsWith("[") ||
                t.contains(':')
            )
        return if (looksLikeHost) {
            "https://$t"
        } else {
            "https://duckduckgo.com/?q=" + Uri.encode(t)
        }
    }

    private fun hideKeyboard() {
        try {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(etUrlBar.windowToken, 0)
        } catch (_: Exception) {
        }
    }

    private fun hostOf(url: String): String {
        return try {
            Uri.parse(url).host?.takeIf { it.isNotBlank() } ?: url
        } catch (_: Exception) {
            url
        }
    }

    private fun updateTabMetadata(newUrl: String?, newTitle: String?) {
        if (newUrl != null) currentRealUrl = newUrl
        if (newTitle != null) currentPageTitle = newTitle
    }

    private fun syncUrlBarWithActiveTab() {
        val url = currentRealUrl
        if (!etUrlBar.hasFocus()) {
            etUrlBar.setText(url)
            etUrlBar.setSelection(url.length)
        } else if (url.isEmpty()) {
            etUrlBar.setText("")
        }
    }

    private fun syncNavButtonStates() {
        btnBack.alpha = if (webView1.canGoBack()) 1f else 0.45f
        btnForward.alpha = if (webView1.canGoForward()) 1f else 0.45f
    }

    private fun updateTabProgressUi(progress: Int) {
        if (progress in 1..99) {
            progressBar1.visibility = View.VISIBLE
            progressBar1.progress = progress
        } else {
            progressBar1.visibility = View.GONE
        }
    }

    private fun toggleDesktopModeWithoutReload() {
        isDesktopMode = !isDesktopMode
        DarkWebNetEngine.setDesktopModeEnabled(this, isDesktopMode)

        // Apply new randomized Desktop/Mobile UA, fingerprint script, and viewport script WITHOUT reloading WebView.
        applyIdentityUserAgentToWebView(webView1)
        installFingerprintScript(webView1)
        installFitToPaneScript(webView1)

        updateDesktopToggleUi()
        updateProxyControlsUi()
        Toast.makeText(
            this,
            if (isDesktopMode) "Desktop Mode ON (No Reload)" else "Desktop Mode OFF (No Reload)",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun toggleChromiumEngineMode() {
        val next = !isChromiumMode
        if (next && DarkWebChromiumEngine.resolveBestHost(this) == null) {
            Toast.makeText(
                this,
                "No external Chromium/Chrome found — using Embedded Chromium Engine.",
                Toast.LENGTH_SHORT
            ).show()
            isChromiumMode = false
            DarkWebChromiumEngine.setChromiumEngineEnabled(this, false)
            updateChromiumToggleUi()
            updateProxyControlsUi()
            return
        }
        isChromiumMode = next
        DarkWebChromiumEngine.setChromiumEngineEnabled(this, next)
        if (next) {
            DarkWebChromiumEngine.bindAndWarmup(this, currentRealUrl.ifBlank { "https://www.instagram.com/" })
        }
        updateChromiumToggleUi()
        updateProxyControlsUi()
        if (currentRealUrl.isBlank()) {
            loadStartPage(webView1)
        }
        val hostName = DarkWebChromiumEngine.resolveBestHost(this)?.label ?: "Chrome"
        Toast.makeText(
            this,
            if (next) "🌐 External $hostName Tab ON (Clear IG via Chrome 🔒 icon)" else "⚡ Isolated Chromium ON (Auto IG Clear • Screen Rec OK)",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun updateChromiumToggleUi() {
        val host = DarkWebChromiumEngine.resolveBestHost(this)
        if (isChromiumMode && host != null) {
            btnChromiumToggle.text = "🌐 Chrome Tab: ON"
            btnChromiumToggle.setTextColor(Color.parseColor("#041E15"))
            btnChromiumToggle.background = makeCardDrawable("#38BDF8", "#38BDF8", 10f, 0f)
        } else {
            btnChromiumToggle.text = "⚡ Chromium: Isolated"
            btnChromiumToggle.setTextColor(Color.parseColor("#041E15"))
            btnChromiumToggle.background = makeCardDrawable("#22FF66", "#22FF66", 10f, 0f)
        }
    }

    private fun updateDesktopToggleUi() {
        if (isDesktopMode) {
            btnDesktopToggle.text = "PC: ON"
            btnDesktopToggle.setTextColor(Color.parseColor("#041E15"))
            btnDesktopToggle.background = makeCardDrawable("#22FF66", "#22FF66", 10f, 0f)
        } else {
            btnDesktopToggle.text = "PC: OFF"
            btnDesktopToggle.setTextColor(Color.parseColor("#CBD5E1"))
            btnDesktopToggle.background = makeCardDrawable("#111822", "#334155", 10f, 1.2f)
        }
    }

    private fun updateProxyControlsUi() {
        btnProxyToggle.visibility = if (hasSavedProxy) View.VISIBLE else View.GONE
        val modeTag = if (isDesktopMode) "PC" else "Mobile"
        val idTag = currentIdentity.idTag
        val isInstagramActive = currentRealUrl.contains("instagram.com", ignoreCase = true)
        val primaryDns = currentConfig.cleanEffectiveDnsList().firstOrNull()?.first ?: "1.1.1.1"
        val dnsBadge = if (currentConfig.isCloudflareDns()) {
            if (isCloudflareDohOn) "☁️ CF DoH $primaryDns" else "☁️ CF $primaryDns"
        } else {
            "DNS $primaryDns"
        }
        val blk = blockedTrackerCount.get()
        val blkPart = if (isTrackerBlockerOn && blk > 0) " • 🛡 $blk" else ""
        val chHost = DarkWebChromiumEngine.resolveBestHost(this)

        if (isChromiumMode && chHost != null) {
            val ephStr = if (isEphemeralChromium) "Ephemeral" else "Std"
            tvStatusStrip.text = "⚡ ${chHost.label} ${chHost.versionName} ($ephStr) • $currentCustomLanguage • Long-press ⚡ to switch"
            tvStatusStrip.setTextColor(Color.parseColor("#4ADE80"))
            if (isProxyOn && hasSavedProxy) {
                btnProxyToggle.text = "Proxy: ON"
                btnProxyToggle.setTextColor(Color.parseColor("#041E15"))
                btnProxyToggle.background = makeCardDrawable("#22FF66", "#22FF66", 10f, 0f)
            } else {
                btnProxyToggle.text = "Proxy: OFF"
                btnProxyToggle.setTextColor(Color.parseColor("#FDA4AF"))
                btnProxyToggle.background = makeCardDrawable("#1A0F14", "#F43F5E", 10f, 1.2f)
            }
            return
        }

        if (isProxyOn && hasSavedProxy) {
            btnProxyToggle.text = "Proxy: ON"
            btnProxyToggle.setTextColor(Color.parseColor("#041E15"))
            btnProxyToggle.background = makeCardDrawable("#22FF66", "#22FF66", 10f, 0f)
            val endpoint = "${currentConfig.cleanHost()}:${currentConfig.port}"
            tvStatusStrip.text = "🛡 Proxy ON ($endpoint) • $dnsBadge$blkPart • $modeTag • ID $idTag"
            tvStatusStrip.setTextColor(Color.parseColor("#34D399"))
        } else {
            btnProxyToggle.text = "Proxy: OFF"
            btnProxyToggle.setTextColor(Color.parseColor("#FDA4AF"))
            btnProxyToggle.background = makeCardDrawable("#1A0F14", "#F43F5E", 10f, 1.2f)
            if (isInstagramActive && hasSavedProxy) {
                tvStatusStrip.text = "⚠️ PROXY OFF ($dnsBadge ON) • Tap Proxy ON • ID $idTag"
                tvStatusStrip.setTextColor(Color.parseColor("#FCD34D"))
            } else if (hasSavedProxy) {
                tvStatusStrip.text = "$dnsBadge ON$blkPart • Proxy OFF • $modeTag • ID $idTag • ${currentIdentity.timeZoneId}"
                tvStatusStrip.setTextColor(Color.parseColor("#67E8F9"))
            } else {
                tvStatusStrip.text = "$dnsBadge ON$blkPart • $modeTag • ID $idTag • TZ ${currentIdentity.timeZoneId} • $currentCustomLanguage"
                tvStatusStrip.setTextColor(Color.parseColor("#67E8F9"))
            }
        }
    }

    private fun showLanguageConfigDialog() {
        val sansFont = safeGetFont(R.font.plus_jakarta_sans)
        val monoFont = safeGetFont(R.font.jetbrains_mono)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0F14"))
            setPadding(dp(18f), dp(18f), dp(18f), dp(16f))
        }

        container.addView(TextView(this).apply {
            text = "Custom Browser Language"
            textSize = 17f
            setTextColor(Color.parseColor("#F8FAFC"))
            setTypeface(sansFont, Typeface.BOLD)
        })

        container.addView(TextView(this).apply {
            text = "Select or enter standard BCP-47 language tag (e.g. en-US, bn-BD, en-GB). Matched with Instagram & Meta anti-bot WAF."
            textSize = 12f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(sansFont, Typeface.NORMAL)
            setPadding(0, dp(4f), 0, dp(12f))
        })

        val etLang = EditText(this).apply {
            setText(currentCustomLanguage)
            hint = "en-US"
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.parseColor("#C4B5FD"))
            textSize = 13.5f
            setTypeface(monoFont, Typeface.BOLD)
            background = makeCardDrawable("#060A0F", "#6D28D9", 10f, 1.2f)
            isSingleLine = true
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48f)
            ).apply { bottomMargin = dp(10f) }
        }
        container.addView(etLang)

        // Quick Preset Chips for Instagram Anti-Ban
        val presetRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6f) }
        }
        fun makePresetBtn(label: String, tag: String): Button {
            return Button(this).apply {
                text = label
                textSize = 11.5f
                setTextColor(Color.parseColor("#E2E8F0"))
                setTypeface(sansFont, Typeface.BOLD)
                background = makeCardDrawable("#0F1722", "#334155", 8f, 1f)
                isAllCaps = false
                stateListAnimator = null
                elevation = 0f
                minimumHeight = dp(42f)
                setPadding(dp(6f), 0, dp(6f), 0)
                layoutParams = LinearLayout.LayoutParams(0, dp(42f), 1f).apply { marginEnd = dp(6f) }
                setOnClickListener {
                    etLang.setText(tag)
                    etLang.setSelection(tag.length)
                }
            }
        }
        presetRow1.addView(makePresetBtn("🇺🇸 US", "en-US"))
        presetRow1.addView(makePresetBtn("🇬🇧 UK", "en-GB"))
        presetRow1.addView(makePresetBtn("🇧🇩 BD", "bn-BD").apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = 0
        })
        container.addView(presetRow1)

        val presetRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10f) }
        }
        presetRow2.addView(makePresetBtn("🇮🇳 India", "hi-IN"))
        presetRow2.addView(makePresetBtn("🇦🇪 Arabic", "ar"))
        presetRow2.addView(makePresetBtn("Default (US)", "en-US").apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = 0
        })
        container.addView(presetRow2)

        var dialog: AlertDialog? = null

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        actionRow.addView(Button(this).apply {
            text = "Save"
            textSize = 13f
            setTextColor(Color.parseColor("#041E15"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#22FF66", "#22FF66", 10f, 0f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            layoutParams = LinearLayout.LayoutParams(0, dp(48f), 1f).apply { marginEnd = dp(8f) }
            setOnClickListener {
                val saved = DarkWebNetEngine.saveCustomLanguage(
                    this@DarkWebBrowserActivity,
                    etLang.text?.toString().orEmpty()
                )
                currentCustomLanguage = saved
                installCustomLanguageScript(webView1)
                updateProxyControlsUi()
                Toast.makeText(
                    this@DarkWebBrowserActivity,
                    "Custom language saved (No Reload)",
                    Toast.LENGTH_SHORT
                ).show()
                dialog?.dismiss()
            }
        })
        actionRow.addView(Button(this).apply {
            text = "Cancel"
            textSize = 12.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            setTypeface(monoFont, Typeface.BOLD)
            background = makeCardDrawable("#111822", "#334155", 10f, 1f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            layoutParams = LinearLayout.LayoutParams(0, dp(48f), 1f)
            setOnClickListener { dialog?.dismiss() }
        })
        container.addView(actionRow)

        dialog = AlertDialog.Builder(this)
            .setView(container)
            .create()
        dialog.window?.setBackgroundDrawable(makeCardDrawable("#0A0F14", "#1E293B", 16f, 1.2f))
        dialog.show()
    }

    private fun toggleProxyStateWithoutReload() {
        if (!hasSavedProxy || !currentConfig.hasUpstreamProxy()) {
            showProxySetDialog()
            return
        }
        val nextOn = !isProxyOn
        isProxyOn = nextOn
        DarkWebNetEngine.setSavedEnabled(this, nextOn)
        if (nextOn && isChromiumMode) {
            // Route Proxy traffic through Embedded Chromium Stealth engine automatically
            isChromiumMode = false
            DarkWebChromiumEngine.setChromiumEngineEnabled(this, false)
            updateChromiumToggleUi()
        }
        updateProxyControlsUi()

        if (nextOn) {
            applyProxyOverrideForBothTabs(currentConfig, showToast = true)
        } else {
            // Keep encrypted Cloudflare DoH DNS bridge running even when upstream Proxy is OFF!
            applyProxyOverrideForBothTabs(
                currentConfig.dnsOnlyConfig(),
                showToast = true,
                customToastMsg = "Proxy OFF • Cloudflare DNS Active (No Reload)"
            )
        }
    }

    private fun applyProxyOverrideForBothTabs(
        cfg: DarkWebNetEngine.DarkWebProxyConfig,
        showToast: Boolean,
        customToastMsg: String? = null
    ) {
        if (!isWebFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            if (showToast) {
                Toast.makeText(this, "WebView Proxy/DNS Override is not supported on this device.", Toast.LENGTH_LONG).show()
            }
            return
        }
        val dohFlag = isCloudflareDohOn
        bgExecutor.execute {
            val newBridge = try {
                DarkWebNetEngine.DarkWebProxyBridge(cfg, useDoh = dohFlag)
            } catch (_: Exception) {
                null
            }
            if (newBridge == null) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        if (cfg.hasUpstreamProxy()) {
                            isProxyOn = false
                            DarkWebNetEngine.setSavedEnabled(this, false)
                        }
                        updateProxyControlsUi()
                        if (showToast) {
                            Toast.makeText(this, "Failed to start local DNS/proxy bridge.", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                return@execute
            }

            val oldBridge = activeBridge
            activeBridge = newBridge

            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    try { newBridge.close() } catch (_: Exception) {}
                    return@runOnUiThread
                }
                try {
                    val wkCfg = WebKitProxyConfig.Builder()
                        .addProxyRule("http://127.0.0.1:${newBridge.localPort}")
                        .addBypassRule("darkweb.local")
                        .addBypassRule("localhost")
                        .addBypassRule("127.0.0.1")
                        .addBypassRule("<local>")
                        .build()
                    ProxyController.getInstance().setProxyOverride(
                        wkCfg,
                        { cmd -> bgExecutor.execute(cmd) }
                    ) {
                        // Intentionally empty: NEVER reload WebView when switching DNS/proxy bridge.
                        try { oldBridge?.close() } catch (_: Exception) {}
                        if (showToast) {
                            val msg = customToastMsg ?: if (cfg.hasUpstreamProxy()) {
                                "Proxy ON + Cloudflare DNS (No Reload)"
                            } else {
                                "☁️ Cloudflare DNS Active (No Reload)"
                            }
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) {
                                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        // Silently sync timezone & locale to proxy exit IP when upstream proxy is ON
                        if (cfg.hasUpstreamProxy() && isProxyOn) {
                            bgExecutor.execute {
                                val geo = try {
                                    DarkWebNetEngine.fetchCurrentExitGeo(newBridge.localPort)
                                } catch (_: Throwable) {
                                    null
                                }
                                if (geo != null && geo.countryCode.isNotBlank() && isProxyOn && activeBridge === newBridge) {
                                    runOnUiThread {
                                        if (!isFinishing && !isDestroyed && isProxyOn && activeBridge === newBridge) {
                                            currentIdentity = DarkWebFingerprintEngine.generateIdentityForGeo(geo)
                                            val langProfile = DarkWebNetEngine.resolveCountryLanguage(geo.countryCode)
                                            currentCustomLanguage = langProfile.displayTag
                                            DarkWebNetEngine.saveCustomLanguage(this, currentCustomLanguage)
                                            applyIdentityUserAgentToWebView(webView1)
                                            installFingerprintScript(webView1)
                                            updateProxyControlsUi()
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (e: Throwable) {
                    try { newBridge.close() } catch (_: Exception) {}
                    if (showToast) {
                        Toast.makeText(this, "Bridge error: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun clearProxyOverrideForBothTabs(showToast: Boolean) {
        val oldBridge = activeBridge
        activeBridge = null
        if (isWebFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            try {
                ProxyController.getInstance().clearProxyOverride(
                    { cmd -> bgExecutor.execute(cmd) }
                ) {
                    bgExecutor.execute {
                        try { oldBridge?.close() } catch (_: Exception) {}
                    }
                    if (showToast) {
                        runOnUiThread {
                            if (!isFinishing && !isDestroyed) {
                                Toast.makeText(this, "Proxy OFF (No Reload)", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                bgExecutor.execute { try { oldBridge?.close() } catch (_: Exception) {} }
            }
        } else {
            bgExecutor.execute { try { oldBridge?.close() } catch (_: Exception) {} }
        }
    }

    private fun showClearDataChooserDialog() {
        val sansFont = safeGetFont(R.font.plus_jakarta_sans)
        val monoFont = safeGetFont(R.font.jetbrains_mono)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0A0F14"))
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(18f), dp(18f), dp(16f))
        }
        scroll.addView(container)

        container.addView(TextView(this).apply {
            text = "Stealth Shields & Data"
            textSize = 17f
            setTextColor(Color.parseColor("#F8FAFC"))
            setTypeface(sansFont, Typeface.BOLD)
        })

        container.addView(TextView(this).apply {
            text = "ID: ${currentIdentity.idTag} • TZ: ${currentIdentity.timeZoneId}\nDNS: ${currentConfig.effectiveDnsString()} (${if (isCloudflareDohOn) "Encrypted DoH" else "UDP/TCP"})\nTrackers Blocked: ${blockedTrackerCount.get()}"
            textSize = 11.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(monoFont, Typeface.NORMAL)
            setPadding(0, dp(6f), 0, dp(12f))
        })

        fun makeShieldToggle(
            title: String,
            initialOn: Boolean,
            onToggle: (Boolean) -> Unit
        ): Button {
            var state = initialOn
            return Button(this).apply {
                fun refresh() {
                    text = if (state) "● $title: ON" else "○ $title: OFF"
                    setTextColor(Color.parseColor(if (state) "#22FF66" else "#94A3B8"))
                    background = if (state) {
                        makeCardDrawable("#0D2419", "#22FF66", 10f, 1.1f)
                    } else {
                        makeCardDrawable("#0F151E", "#334155", 10f, 1f)
                    }
                }
                textSize = 12f
                setTypeface(sansFont, Typeface.BOLD)
                isAllCaps = false
                stateListAnimator = null
                elevation = 0f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(dp(14f), 0, dp(14f), 0)
                minimumHeight = dp(44f)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(44f)
                ).apply { bottomMargin = dp(7f) }
                refresh()
                setOnClickListener {
                    state = !state
                    refresh()
                    onToggle(state)
                }
            }
        }

        container.addView(makeShieldToggle("☁️ Cloudflare Encrypted DoH (1.1.1.1)", isCloudflareDohOn) { on ->
            isCloudflareDohOn = on
            DarkWebNetEngine.setCloudflareDohEnabled(this, on)
            val targetCfg = if (isProxyOn && hasSavedProxy) currentConfig else currentConfig.dnsOnlyConfig()
            applyProxyOverrideForBothTabs(targetCfg, showToast = false)
            updateProxyControlsUi()
        })

        container.addView(makeShieldToggle("🛡 Tracker & Ad Blocker", isTrackerBlockerOn) { on ->
            isTrackerBlockerOn = on
            DarkWebNetEngine.setTrackerBlockerEnabled(this, on)
            installFingerprintScript(webView1)
            updateProxyControlsUi()
        })

        container.addView(makeShieldToggle("🔒 Auto-HTTPS Upgrade", isHttpsUpgradeOn) { on ->
            isHttpsUpgradeOn = on
            DarkWebNetEngine.setHttpsUpgradeEnabled(this, on)
        })

        container.addView(makeShieldToggle("🚫 WebRTC Zero-Leak Shield", isWebRtcBlockOn) { on ->
            isWebRtcBlockOn = on
            DarkWebNetEngine.setWebRtcBlockEnabled(this, on)
            installFingerprintScript(webView1)
        })

        var dialog: AlertDialog? = null

        val btnClearIgOnly = Button(this).apply {
            text = "🧹 Clear Instagram Only (Cookies + Data)"
            textSize = 13f
            setTextColor(Color.parseColor("#041E15"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#22FF66", "#22FF66", 10f, 0f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(50f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(50f)
            ).apply {
                topMargin = dp(6f)
                bottomMargin = dp(8f)
            }
            setOnClickListener {
                dialog?.dismiss()
                clearInstagramOnlyData()
            }
        }
        container.addView(btnClearIgOnly)

        val btnClearExternalChromeIg = Button(this).apply {
            text = "🌐 Clear IG Only in External Chrome (Safe)"
            textSize = 12.5f
            setTextColor(Color.parseColor("#FDBA74"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#1A1208", "#EA580C", 10f, 1.1f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48f)
            ).apply { bottomMargin = dp(8f) }
            setOnClickListener {
                dialog?.dismiss()
                Toast.makeText(
                    this@DarkWebBrowserActivity,
                    "Chrome-এ শুধু Instagram ক্লিয়ার করতে উপরের 🔒 আইকন → Cookies & site data → Delete দিন (পূর্ণ Chrome ক্লিয়ার হবে না)",
                    Toast.LENGTH_LONG
                ).show()
                DarkWebChromiumEngine.openChromiumSiteSettings(
                    this@DarkWebBrowserActivity,
                    "https://www.instagram.com/"
                )
            }
        }
        container.addView(btnClearExternalChromeIg)

        val btnWipeAll = Button(this).apply {
            text = "Wipe All DarkWeb Traces & New Identity"
            textSize = 13f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#1E1218", "#F43F5E", 10f, 1.2f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48f)
            ).apply {
                bottomMargin = dp(8f)
            }
            setOnClickListener {
                clearAllStealthData()
                dialog?.dismiss()
            }
        }
        container.addView(btnWipeAll)

        val btnRotateId = Button(this).apply {
            text = "New Random Identity (No Reload)"
            textSize = 13f
            setTextColor(Color.parseColor("#041E15"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#22FF66", "#22FF66", 10f, 0f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48f)
            ).apply { bottomMargin = dp(8f) }
            setOnClickListener {
                rotateIdentityWithoutReload()
                dialog?.dismiss()
            }
        }
        container.addView(btnRotateId)

        val btnChromiumSettings = Button(this).apply {
            text = "⚡ Chromium Engine & Site Data"
            textSize = 13f
            setTextColor(Color.parseColor("#4ADE80"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#0A2216", "#22C55E", 10f, 1.2f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48f)
            ).apply { bottomMargin = dp(8f) }
            setOnClickListener {
                dialog?.dismiss()
                showChromiumHostDialog()
            }
        }
        container.addView(btnChromiumSettings)

        val btnShieldReport = Button(this).apply {
            text = "🛡 108-Signal Shield Report"
            textSize = 13f
            setTextColor(Color.parseColor("#67E8F9"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#0B1C26", "#0EA5E9", 10f, 1.2f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48f)
            ).apply { bottomMargin = dp(8f) }
            setOnClickListener {
                dialog?.dismiss()
                showShieldReportDialog()
            }
        }
        container.addView(btnShieldReport)

        val btnClose = Button(this).apply {
            text = "Close"
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
            setTypeface(monoFont, Typeface.BOLD)
            background = makeCardDrawable("#111822", "#334155", 10f, 1f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48f)
            )
            setOnClickListener { dialog?.dismiss() }
        }
        container.addView(btnClose)

        dialog = AlertDialog.Builder(this)
            .setView(scroll)
            .create()
        dialog.window?.setBackgroundDrawable(makeCardDrawable("#0A0F14", "#1E293B", 16f, 1.2f))
        dialog.show()
    }

    private fun showShieldReportDialog() {
        val sansFont = safeGetFont(R.font.plus_jakarta_sans)
        val monoFont = safeGetFont(R.font.jetbrains_mono)
        val id = currentIdentity
        val langProf = DarkWebNetEngine.resolveCountryLanguage(currentCustomLanguage)
        val scrW = if (isDesktopMode) id.desktopWidth else id.mobileWidth
        val scrH = if (isDesktopMode) id.desktopHeight else id.mobileHeight
        val availH = if (isDesktopMode) (id.desktopHeight - id.desktopTaskbarPx) else id.mobileHeight
        val dpr = if (isDesktopMode) id.desktopDpr else id.mobileDpr
        val arch = if (isDesktopMode) id.desktopArch else "arm64"
        val gpuR = if (isDesktopMode) id.desktopGpuRenderer else id.mobileGpuRenderer
        val gpuV = if (isDesktopMode) id.desktopGpuVendor else id.mobileGpuVendor
        val chromeVer = if (isDesktopMode) id.desktopChromeVer else id.mobileChromeVer
        val proxySummary = if (isProxyOn && hasSavedProxy) {
            "ON (${currentConfig.scheme.name} ${currentConfig.cleanHost()}:${currentConfig.port})"
        } else {
            "OFF (Direct + Cloudflare DoH)"
        }
        val utcHours = -(id.tzOffsetMinutes / 60.0)
        val utcStr = String.format(Locale.US, "UTC%+.1f", utcHours)

        val reportText = buildString {
            append("[ 1. NETWORK & IP (1-13) ]\n")
            append("• Proxy / IP / ISP / ASN: $proxySummary\n")
            append("• IPv4 / IPv6: IPv4-Strict (IPv6 Leak Minimized)\n")
            append("• DNS: ${currentConfig.effectiveDnsString()} (${if (isCloudflareDohOn) "Encrypted DoH 443" else "UDP/TCP"})\n")
            append("• WebRTC IP: ${if (isWebRtcBlockOn) "Zero-Leak (STUN/ICE/SDP Stripped)" else "Default"}\n")
            append("• Connection / Latency: Masked (4g / RTT ${50 + (id.noiseSeed % 4) * 25}ms)\n\n")

            append("[ 2. LOCATION & TIME (14-23) ]\n")
            append("• Time Zone / Offset: ${id.timeZoneId} ($utcStr)\n")
            append("• Local Time / Date / Intl: Full ICU Virtualized\n")
            append("• Language / Locale: ${langProf.displayTag} (${langProf.acceptHeader})\n")
            append("• Geolocation Permission: Denied / Prompt Cloaked\n\n")

            append("[ 3. DEVICE INFORMATION (24-35) ]\n")
            append("• Device / OEM: ${if (isDesktopMode) "${id.desktopPlatformVer} Desktop PC" else "${id.mobileManufacturer} ${id.mobileModel}"}\n")
            append("• OS / Type / Arch: ${if (isDesktopMode) id.desktopPlatformVer else "Android ${id.mobileAndroidVer}"} • $arch\n")
            append("• CPU / RAM: ${id.cores} Cores • ${id.ramGb} GB (Spec-Capped)\n")
            append("• GPU: $gpuR\n")
            append("• Touch / Battery: ${if (isDesktopMode) "0 pts (Desktop)" else "5 pts (Mobile)"} • ${(id.batteryLevel * 100).toInt()}%\n\n")

            append("[ 4. BROWSER INFORMATION (36-45) ]\n")
            append("• Browser / Engine: Chrome $chromeVer (Blink / V8)\n")
            append("• UA & Client Hints: Sec-CH-UA + High-Entropy Matched\n")
            append("• Platform: ${if (isDesktopMode) id.desktopPlatform else "Linux armv8l"}\n")
            append("• JS / Wasm / Cookies / DNT: Enabled • DNT=1 • Sec-GPC=1\n\n")

            append("[ 5. SCREEN INFORMATION (46-55) ]\n")
            append("• Resolution / Avail: ${scrW}x${scrH} (Avail ${scrW}x${availH})\n")
            append("• DPR / Color / Pixel Depth: ${dpr}x • 24-bit • 24-bit\n")
            append("• Orientation / Refresh: ${if (isDesktopMode) "landscape" else "portrait"} • ${id.refreshRateHz}Hz Grid\n\n")

            append("[ 6. BROWSER FINGERPRINT (56-67) ]\n")
            append("• Canvas / Emoji / TextMetrics: Seeded Noise (#${id.idTag})\n")
            append("• WebGL / WebGPU: $gpuV (Extensions & readPixels Masked)\n")
            append("• AudioContext / Analyser: ${id.audioSampleRate}Hz Seeded Noise\n")
            append("• Fonts / ClientRects: OEM/Bangla Fonts Hidden + Jitter\n\n")

            append("[ 7. STORAGE & SESSION (68-78) ]\n")
            append("• Isolated Profile: $PROFILE_STEALTH (Multi-Profile)\n")
            append("• Cookies / Local / Session / IDB / Cache / SW: 1-Tap Deep Wipe\n")
            append("• Storage Quota: ${id.storageQuotaBytes / (1024L * 1024L * 1024L)} GB Masked\n\n")

            append("[ 8. BROWSER FEATURES (79-89) ]\n")
            append("• WebRTC / WebGL / WebGPU / Web Audio: Hardened\n")
            append("• MediaDevices / Clipboard: Empty List • Read Blocked\n")
            append("• Camera / Mic / Notify / Location: Guarded / Prompt\n")
            append("• Pop-ups: Blocked (Auto-Popup OFF)\n\n")

            append("[ 9. NETWORK & CONNECTION (90-95) ]\n")
            append("• Type / Speed / RTT / Downlink: Spoofed Consistent 4G\n")
            append("• Online / Network Change Events: Neutralized\n\n")

            append("[ 10. OTHER SIGNALS (96-108) ]\n")
            append("• Input / Pointer / Touch: matchMedia & Events Coherent\n")
            append("• Keyboard / Accessibility / Motion / Scheme: Normalized (${if (id.prefersDarkScheme) "Dark" else "Light"})\n")
            append("• Automation / Headless: Stripped (webdriver=false, Plugins OK)\n")
            append("• Trackers & Beacons Blocked: ${blockedTrackerCount.get()} • Attribution OFF\n")
            append("• Device & Session Consistency: 100% Unified Profile #${id.idTag}")
        }

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0A0F14"))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(18f), dp(18f), dp(16f))
        }
        scroll.addView(box)

        box.addView(TextView(this).apply {
            text = "🛡 108-Signal Anti-Detect Shield"
            textSize = 16.5f
            setTextColor(Color.parseColor("#22FF66"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8f))
        })

        box.addView(TextView(this).apply {
            text = reportText
            textSize = 11f
            setTextColor(Color.parseColor("#E2E8F0"))
            setTypeface(monoFont, Typeface.NORMAL)
            setLineSpacing(dp(2f).toFloat(), 1.05f)
            background = makeCardDrawable("#060A0F", "#1E293B", 10f, 1f)
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12f) }
        })

        var dlg: AlertDialog? = null
        box.addView(Button(this).apply {
            text = "Close"
            textSize = 13f
            setTextColor(Color.parseColor("#041E15"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#22FF66", "#22FF66", 10f, 0f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48f)
            )
            setOnClickListener { dlg?.dismiss() }
        })

        dlg = AlertDialog.Builder(this)
            .setView(scroll)
            .create()
        dlg.window?.setBackgroundDrawable(makeCardDrawable("#0A0F14", "#1E293B", 16f, 1.2f))
        dlg.show()
    }

    private fun showChromiumHostDialog() {
        val sansFont = safeGetFont(R.font.plus_jakarta_sans)
        val monoFont = safeGetFont(R.font.jetbrains_mono)
        val hosts = DarkWebChromiumEngine.discoverChromiumHosts(this)
        val activeHost = DarkWebChromiumEngine.resolveBestHost(this)
        val embeddedVer = DarkWebChromiumEngine.getEmbeddedChromiumVersion(this)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0A0F14"))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(18f), dp(18f), dp(16f))
        }
        scroll.addView(box)

        box.addView(TextView(this).apply {
            text = "⚡ Chromium Browser Engine"
            textSize = 17f
            setTextColor(Color.parseColor("#22FF66"))
            setTypeface(sansFont, Typeface.BOLD)
        })

        box.addView(TextView(this).apply {
            text = "Active Host: ${activeHost?.let { "${it.label} (${it.versionName})" } ?: "None detected"}\nEmbedded Runtime: $embeddedVer"
            textSize = 11.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(monoFont, Typeface.NORMAL)
            setPadding(0, dp(6f), 0, dp(12f))
        })

        var dlg: AlertDialog? = null

        // Ephemeral (Auto-Wipe Incognito) Toggle
        var ephState = isEphemeralChromium
        val btnEph = Button(this).apply {
            fun refresh() {
                text = if (ephState) "● Incognito Mode: ON (Blocks Screen Record)" else "○ Incognito Mode: OFF (Screen Record / Share OK)"
                setTextColor(Color.parseColor(if (ephState) "#FACC15" else "#22FF66"))
                background = if (ephState) makeCardDrawable("#241F0D", "#FACC15", 10f, 1.1f)
                else makeCardDrawable("#0D2419", "#22FF66", 10f, 1.1f)
            }
            textSize = 12f
            setTypeface(sansFont, Typeface.BOLD)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(dp(14f), 0, dp(14f), 0)
            minimumHeight = dp(46f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(46f)
            ).apply { bottomMargin = dp(10f) }
            refresh()
            setOnClickListener {
                ephState = !ephState
                isEphemeralChromium = ephState
                DarkWebChromiumEngine.setEphemeralModeEnabled(this@DarkWebBrowserActivity, ephState)
                refresh()
                updateProxyControlsUi()
                if (currentRealUrl.isBlank()) loadStartPage(webView1)
            }
        }
        box.addView(btnEph)

        // Installed Chromium Host Picker
        if (hosts.isNotEmpty()) {
            box.addView(TextView(this).apply {
                text = "Select Installed Chromium Engine:"
                textSize = 12f
                setTextColor(Color.parseColor("#67E8F9"))
                setTypeface(sansFont, Typeface.BOLD)
                setPadding(dp(2f), 0, 0, dp(6f))
            })
            for (h in hosts) {
                val isSelected = activeHost?.packageName == h.packageName
                box.addView(Button(this).apply {
                    text = "${if (isSelected) "✓ " else ""}${h.label} (${h.versionName})\n${h.packageName}"
                    textSize = 11.5f
                    setTextColor(Color.parseColor(if (isSelected) "#22FF66" else "#E2E8F0"))
                    setTypeface(monoFont, Typeface.BOLD)
                    background = if (isSelected) {
                        makeCardDrawable("#0D2419", "#22FF66", 10f, 1.2f)
                    } else {
                        makeCardDrawable("#0F1722", "#334155", 10f, 1f)
                    }
                    isAllCaps = false
                    stateListAnimator = null
                    elevation = 0f
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
                    minimumHeight = dp(52f)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6f) }
                    setOnClickListener {
                        DarkWebChromiumEngine.setSelectedHostPackage(this@DarkWebBrowserActivity, h.packageName)
                        isChromiumMode = true
                        DarkWebChromiumEngine.setChromiumEngineEnabled(this@DarkWebBrowserActivity, true)
                        DarkWebChromiumEngine.bindAndWarmup(this@DarkWebBrowserActivity, currentRealUrl.ifBlank { "https://www.instagram.com/" })
                        updateChromiumToggleUi()
                        updateProxyControlsUi()
                        if (currentRealUrl.isBlank()) loadStartPage(webView1)
                        Toast.makeText(this@DarkWebBrowserActivity, "⚡ Active Chromium: ${h.label}", Toast.LENGTH_SHORT).show()
                        dlg?.dismiss()
                    }
                })
            }
        }

        // One-Tap Open Current URL in Chromium
        if (currentRealUrl.startsWith("http://") || currentRealUrl.startsWith("https://")) {
            box.addView(Button(this).apply {
                text = "🚀 Open Current Page in Chromium"
                textSize = 13f
                setTextColor(Color.parseColor("#041E15"))
                setTypeface(sansFont, Typeface.BOLD)
                background = makeCardDrawable("#22FF66", "#22FF66", 10f, 0f)
                isAllCaps = false
                stateListAnimator = null
                elevation = 0f
                minimumHeight = dp(48f)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(48f)
                ).apply {
                    topMargin = dp(4f)
                    bottomMargin = dp(8f)
                }
                setOnClickListener {
                    dlg?.dismiss()
                    if (!openUrlInChromiumIfActive(currentRealUrl)) {
                        Toast.makeText(this@DarkWebBrowserActivity, "No Chromium browser available.", Toast.LENGTH_SHORT).show()
                    }
                }
            })
        }

        // Chromium Site Settings / Manage Data (from Chromium WebAPK ManageDataLauncherActivity)
        box.addView(Button(this).apply {
            text = "🧹 Chromium Site Settings / Clear Site Data"
            textSize = 12.5f
            setTextColor(Color.parseColor("#FDBA74"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#1A1208", "#EA580C", 10f, 1.1f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48f)
            ).apply {
                topMargin = dp(4f)
                bottomMargin = dp(8f)
            }
            setOnClickListener {
                val ok = DarkWebChromiumEngine.openChromiumSiteSettings(
                    this@DarkWebBrowserActivity,
                    currentRealUrl.ifBlank { "https://www.instagram.com/" }
                )
                if (!ok) {
                    Toast.makeText(this@DarkWebBrowserActivity, "Site Settings shortcut not supported by this browser.", Toast.LENGTH_SHORT).show()
                }
                dlg?.dismiss()
            }
        })

        box.addView(Button(this).apply {
            text = "Close"
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
            setTypeface(monoFont, Typeface.BOLD)
            background = makeCardDrawable("#111822", "#334155", 10f, 1f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48f)
            )
            setOnClickListener { dlg?.dismiss() }
        })

        dlg = AlertDialog.Builder(this)
            .setView(scroll)
            .create()
        dlg.window?.setBackgroundDrawable(makeCardDrawable("#0A0F14", "#1E293B", 16f, 1.2f))
        dlg.show()
    }

    private fun rotateIdentityWithoutReload() {
        Toast.makeText(this, "🔍 Checking Exit IP & Rotating Identity...", Toast.LENGTH_SHORT).show()
        val bridgePort = activeBridge?.localPort
        bgExecutor.execute {
            val geo = DarkWebNetEngine.fetchCurrentExitGeo(bridgePort)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (geo != null && geo.countryCode.isNotBlank()) {
                    currentIdentity = DarkWebFingerprintEngine.generateIdentityForGeo(geo)
                    val langProfile = DarkWebNetEngine.resolveCountryLanguage(geo.countryCode)
                    currentCustomLanguage = langProfile.displayTag
                    DarkWebNetEngine.saveCustomLanguage(this, currentCustomLanguage)
                    applyIdentityUserAgentToWebView(webView1)
                    installFingerprintScript(webView1)
                    installCustomLanguageScript(webView1)
                    updateProxyControlsUi()
                    Toast.makeText(
                        this,
                        "✅ 100% Match: ${geo.country} (${geo.ip})\nTZ: ${geo.timezone} • Lang: $currentCustomLanguage",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    val freshIdentity = DarkWebFingerprintEngine.generateRandomIdentity()
                    currentIdentity = freshIdentity
                    applyIdentityUserAgentToWebView(webView1)
                    installFingerprintScript(webView1)
                    updateProxyControlsUi()
                    Toast.makeText(
                        this,
                        "New Identity ${freshIdentity.idTag} (${freshIdentity.timeZoneId}) • No Reload",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun clearInstagramOnlyData() {
        val isMultiProfile = isWebFeatureSupported(WebViewFeature.MULTI_PROFILE)
        val mpCm = if (isMultiProfile) {
            try { getCookieManagerForWebView(webView1) } catch (_: Throwable) { null }
        } else null
        val mpStorage = if (isMultiProfile) {
            try { getWebStorageForWebView(webView1) } catch (_: Throwable) { null }
        } else null

        val wasOnInstagram = currentRealUrl.contains("instagram.com", ignoreCase = true) ||
            webView1.url.orEmpty().contains("instagram.com", ignoreCase = true)

        DarkWebChromiumEngine.clearInstagramOnlyCookiesAndStorage(
            webView = webView1,
            multiProfileCm = mpCm,
            multiProfileStorage = mpStorage
        ) {
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val freshIdentity = DarkWebFingerprintEngine.generateRandomIdentity()
                currentIdentity = freshIdentity
                applyIdentityUserAgentToWebView(webView1)
                installFingerprintScript(webView1)
                updateProxyControlsUi()

                if (wasOnInstagram) {
                    webView1.stopLoading()
                    loadUrlWithCustomLanguage(webView1, "https://www.instagram.com/")
                }

                if (isChromiumMode) {
                    Toast.makeText(
                        this,
                        "✅ DarkWeb Instagram ক্লিয়ার হয়েছে! External Chrome-এ শুধু IG ক্লিয়ার করতে 🔒 → Cookies → Delete দিন",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    Toast.makeText(
                        this,
                        "✅ শুধু Instagram কুকি ও ডেটা ক্লিয়ার হয়েছে! (আপনার Chrome ডেটা ১০০% নিরাপদ)",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun clearAllStealthData() {
        val isMultiProfile = isWebFeatureSupported(WebViewFeature.MULTI_PROFILE)
        blockedTrackerCount.set(0)

        try {
            // Deep-wipe JS storages, CacheStorage, IndexedDB & ServiceWorkers before tearing down page
            webView1.evaluateJavascript(
                "(function(){try{localStorage.clear();sessionStorage.clear();}catch(e){}try{if(window.caches&&caches.keys){caches.keys().then(function(ks){ks.forEach(function(k){caches.delete(k);});});}}catch(e){}try{if(navigator.serviceWorker&&navigator.serviceWorker.getRegistrations){navigator.serviceWorker.getRegistrations().then(function(rs){rs.forEach(function(r){r.unregister();});});}}catch(e){}try{if(window.indexedDB&&indexedDB.databases){indexedDB.databases().then(function(dbs){dbs.forEach(function(d){if(d&&d.name)indexedDB.deleteDatabase(d.name);});});}}catch(e){}})();",
                null
            )
        } catch (_: Throwable) {
        }

        try {
            webView1.stopLoading()
            webView1.clearCache(true)
            webView1.clearFormData()
            webView1.clearHistory()
        } catch (_: Throwable) {
        }

        if (isMultiProfile) {
            try {
                val cm = getCookieManagerForWebView(webView1)
                cm.removeAllCookies {
                    try { cm.flush() } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {
            }
            try {
                getWebStorageForWebView(webView1).deleteAllData()
            } catch (_: Throwable) {
            }
        } else {
            try {
                val cm = CookieManager.getInstance()
                cm.removeAllCookies {
                    try { cm.flush() } catch (_: Throwable) {}
                }
                WebStorage.getInstance().deleteAllData()
            } catch (_: Throwable) {
            }
        }

        Toast.makeText(this, "🔍 Checking Exit IP & Syncing 100% Country Profile...", Toast.LENGTH_SHORT).show()

        val bridgePort = activeBridge?.localPort
        bgExecutor.execute {
            val geo = DarkWebNetEngine.fetchCurrentExitGeo(bridgePort)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (geo != null && geo.countryCode.isNotBlank()) {
                    currentIdentity = DarkWebFingerprintEngine.generateIdentityForGeo(geo)
                    val langProfile = DarkWebNetEngine.resolveCountryLanguage(geo.countryCode)
                    currentCustomLanguage = langProfile.displayTag
                    DarkWebNetEngine.saveCustomLanguage(this, currentCustomLanguage)
                    applyIdentityUserAgentToWebView(webView1)
                    installFingerprintScript(webView1)
                    installCustomLanguageScript(webView1)
                    loadStartPage(webView1)
                    updateProxyControlsUi()
                    Toast.makeText(
                        this,
                        "✅ 100% Match: ${geo.country} (${geo.ip})\nTZ: ${geo.timezone} • Lang: $currentCustomLanguage",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    val freshIdentity = DarkWebFingerprintEngine.generateRandomIdentity()
                    currentIdentity = freshIdentity
                    applyIdentityUserAgentToWebView(webView1)
                    installFingerprintScript(webView1)
                    loadStartPage(webView1)
                    updateProxyControlsUi()
                    Toast.makeText(
                        this,
                        "All traces wiped • New ID ${freshIdentity.idTag}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun showProxySetDialog() {
        val sansFont = safeGetFont(R.font.plus_jakarta_sans)
        val monoFont = safeGetFont(R.font.jetbrains_mono)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0A0F14"))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(18f), dp(18f), dp(18f))
        }
        scroll.addView(box)

        box.addView(TextView(this).apply {
            text = "Proxy & Custom DNS"
            textSize = 17f
            setTextColor(Color.parseColor("#F8FAFC"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        box.addView(TextView(this).apply {
            text = "Configure Server, Port, DNS (e.g. 57.144.222.34) & Auth. Save to unlock the ON/OFF switch."
            textSize = 12f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(sansFont, Typeface.NORMAL)
            setPadding(0, dp(4f), 0, dp(12f))
        })

        // Proxy Type selector
        var selectedScheme = currentConfig.scheme
        val schemeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10f) }
        }
        val schemeButtons = LinkedHashMap<DarkWebNetEngine.ProxyScheme, Button>()
        fun refreshSchemeChips() {
            for ((sch, btn) in schemeButtons) {
                val active = sch == selectedScheme
                btn.background = if (active) {
                    makeCardDrawable("#0D261B", "#22FF66", 9f, 1.3f)
                } else {
                    makeCardDrawable("#0E141C", "#243242", 9f, 1f)
                }
                btn.setTextColor(Color.parseColor(if (active) "#22FF66" else "#94A3B8"))
            }
        }
        for (scheme in DarkWebNetEngine.ProxyScheme.entries) {
            val b = Button(this).apply {
                text = scheme.name
                textSize = 11.5f
                setTypeface(monoFont, Typeface.BOLD)
                isAllCaps = false
                stateListAnimator = null
                elevation = 0f
                minimumHeight = dp(48f)
                layoutParams = LinearLayout.LayoutParams(0, dp(44f), 1f).apply {
                    marginEnd = if (scheme != DarkWebNetEngine.ProxyScheme.SOCKS5) dp(6f) else 0
                }
                setOnClickListener {
                    selectedScheme = scheme
                    refreshSchemeChips()
                }
            }
            schemeButtons[scheme] = b
            schemeRow.addView(b)
        }
        refreshSchemeChips()
        box.addView(schemeRow)

        fun addFieldLabel(txt: String) {
            box.addView(TextView(this).apply {
                text = txt
                textSize = 11.5f
                setTextColor(Color.parseColor("#67E8F9"))
                setTypeface(sansFont, Typeface.BOLD)
                setPadding(dp(2f), dp(4f), 0, dp(4f))
            })
        }

        fun makeInput(hintTxt: String, initial: String, inputTypeFlags: Int): EditText {
            return EditText(this).apply {
                hint = hintTxt
                setText(initial)
                setHintTextColor(Color.parseColor("#64748B"))
                setTextColor(Color.parseColor("#F8FAFC"))
                textSize = 13f
                setTypeface(monoFont, Typeface.NORMAL)
                background = makeCardDrawable("#060A0F", "#243242", 10f, 1f)
                isSingleLine = true
                inputType = inputTypeFlags
                setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(48f)
                ).apply { bottomMargin = dp(8f) }
            }
        }

        addFieldLabel("Server (Host or IP)")
        val etServer = makeInput(
            "e.g. 192.168.1.10 or host:port:user:pass",
            currentConfig.cleanHost(),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        )
        box.addView(etServer)

        addFieldLabel("Port")
        val etPort = makeInput(
            "e.g. 8080",
            if (currentConfig.port > 0) currentConfig.port.toString() else "",
            InputType.TYPE_CLASS_NUMBER
        )
        box.addView(etPort)

        addFieldLabel("DNS Server (Pre-set: Cloudflare DoH 1.1.1.1)")
        val etDns = makeInput(
            "1.1.1.1, 1.0.0.1",
            currentConfig.effectiveDnsString(),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        )
        box.addView(etDns)

        val dnsPresetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8f) }
        }
        fun makeDnsPresetBtn(label: String, value: String, isLast: Boolean = false): Button {
            return Button(this).apply {
                text = label
                textSize = 10.5f
                setTextColor(Color.parseColor("#FDBA74"))
                setTypeface(monoFont, Typeface.BOLD)
                background = makeCardDrawable("#1A1208", "#EA580C", 8f, 1f)
                isAllCaps = false
                stateListAnimator = null
                elevation = 0f
                minimumHeight = dp(38f)
                setPadding(dp(4f), 0, dp(4f), 0)
                layoutParams = LinearLayout.LayoutParams(0, dp(38f), 1f).apply {
                    marginEnd = if (isLast) 0 else dp(5f)
                }
                setOnClickListener {
                    etDns.setText(value)
                    etDns.setSelection(value.length)
                }
            }
        }
        dnsPresetRow.addView(makeDnsPresetBtn("☁️ CF 1.1.1.1", DarkWebNetEngine.DEFAULT_CLOUDFLARE_DNS))
        dnsPresetRow.addView(makeDnsPresetBtn("🛡 Malware", DarkWebNetEngine.CLOUDFLARE_MALWARE_DNS))
        dnsPresetRow.addView(makeDnsPresetBtn("👨‍👩‍👧 Family", DarkWebNetEngine.CLOUDFLARE_FAMILY_DNS, isLast = true))
        box.addView(dnsPresetRow)

        addFieldLabel("Username (Optional)")
        val etUser = makeInput(
            "Proxy username",
            currentConfig.user,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        )
        box.addView(etUser)

        addFieldLabel("Password (Optional)")
        var passVisible = false
        val passRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48f)
            ).apply { bottomMargin = dp(10f) }
        }
        val etPass = EditText(this).apply {
            hint = "Proxy password"
            setText(currentConfig.pass)
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 13f
            setTypeface(monoFont, Typeface.NORMAL)
            background = makeCardDrawable("#060A0F", "#243242", 10f, 1f)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(0, dp(48f), 1f).apply {
                marginEnd = dp(6f)
            }
        }
        val btnTogglePass = Button(this).apply {
            text = "Show"
            textSize = 11f
            setTextColor(Color.parseColor("#67E8F9"))
            setTypeface(monoFont, Typeface.BOLD)
            background = makeCardDrawable("#0F1722", "#1E293B", 10f, 1f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumWidth = dp(48f)
            minimumHeight = dp(48f)
            layoutParams = LinearLayout.LayoutParams(dp(64f), dp(48f))
            setOnClickListener {
                passVisible = !passVisible
                val pos = etPass.selectionStart.coerceAtLeast(0)
                etPass.inputType = if (passVisible) {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                } else {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                Selection.setSelection(etPass.text, pos.coerceAtMost(etPass.text.length))
                text = if (passVisible) "Hide" else "Show"
            }
        }
        passRow.addView(etPass)
        passRow.addView(btnTogglePass)
        box.addView(passRow)

        val tvTestResult = TextView(this).apply {
            text = "Tap 'Test Proxy' to verify proxy & DNS before saving."
            textSize = 12f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(monoFont, Typeface.NORMAL)
            background = makeCardDrawable("#070B10", "#1E293B", 10f, 1f)
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12f) }
        }
        box.addView(tvTestResult)

        fun readParsedConfig(): DarkWebNetEngine.DarkWebProxyConfig {
            val portVal = etPort.text?.toString()?.trim()?.toIntOrNull() ?: 0
            return DarkWebNetEngine.parseServerInput(
                rawServer = etServer.text?.toString().orEmpty(),
                explicitPort = portVal,
                explicitDns = etDns.text?.toString().orEmpty(),
                explicitUser = etUser.text?.toString().orEmpty(),
                explicitPass = etPass.text?.toString().orEmpty(),
                explicitScheme = selectedScheme
            )
        }

        var dialog: AlertDialog? = null

        val actionRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8f) }
        }

        val btnTestProxy = Button(this).apply {
            text = "Test Proxy"
            textSize = 12.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#0F2336", "#0EA5E9", 10f, 1.2f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            layoutParams = LinearLayout.LayoutParams(0, dp(48f), 1f).apply {
                marginEnd = dp(8f)
            }
            setOnClickListener {
                val cfg = readParsedConfig()
                if (!cfg.isConfigured()) {
                    tvTestResult.text = "❌ Enter Server + Port (or DNS IP) first."
                    tvTestResult.setTextColor(Color.parseColor("#FDA4AF"))
                    return@setOnClickListener
                }
                isEnabled = false
                text = "Testing..."
                tvTestResult.text = "⏳ Testing proxy & DNS connection..."
                tvTestResult.setTextColor(Color.parseColor("#67E8F9"))

                bgExecutor.execute {
                    val rep = DarkWebNetEngine.testProxyAndDns(cfg, useDoh = isCloudflareDohOn)
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        isEnabled = true
                        text = "Test Proxy"
                        if (rep.ok) {
                            val countrySuffix = if (rep.country.isNotEmpty()) " • ${rep.country}" else ""
                            tvTestResult.text = buildString {
                                append("✅ Connected (${rep.detectedScheme.name}, ${rep.latencyMs}ms)\n")
                                append("🌐 Exit IP: ${rep.exitIp}$countrySuffix\n")
                                append("🛰 ${rep.dnsStatus}")
                            }
                            tvTestResult.setTextColor(Color.parseColor("#34D399"))
                        } else {
                            tvTestResult.text = buildString {
                                append("❌ Failed: ${rep.error}\n")
                                append("🛰 ${rep.dnsStatus}")
                            }
                            tvTestResult.setTextColor(Color.parseColor("#FDA4AF"))
                        }
                    }
                }
            }
        }
        actionRow1.addView(btnTestProxy)

        val btnSaveProxy = Button(this).apply {
            text = "Save"
            textSize = 13f
            setTextColor(Color.parseColor("#041E15"))
            setTypeface(sansFont, Typeface.BOLD)
            background = makeCardDrawable("#22FF66", "#22FF66", 10f, 0f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            layoutParams = LinearLayout.LayoutParams(0, dp(48f), 1f)
            setOnClickListener {
                val parsed = readParsedConfig()
                val cfg = parsed.copy(dns = parsed.effectiveDnsString())
                if (cfg.cleanHost().isNotEmpty() && cfg.port !in 1..65535) {
                    tvTestResult.text = "❌ Enter a valid Port (1–65535)."
                    tvTestResult.setTextColor(Color.parseColor("#FDA4AF"))
                    return@setOnClickListener
                }

                currentConfig = cfg
                hasSavedProxy = cfg.hasUpstreamProxy()
                if (!hasSavedProxy) {
                    isProxyOn = false
                    DarkWebNetEngine.setSavedEnabled(this@DarkWebBrowserActivity, false)
                }
                DarkWebNetEngine.saveConfig(this@DarkWebBrowserActivity, cfg)
                updateProxyControlsUi()

                // Apply updated Proxy+DNS or Cloudflare DNS bridge live WITHOUT reloading!
                if (isProxyOn && hasSavedProxy) {
                    applyProxyOverrideForBothTabs(cfg, showToast = false)
                } else {
                    applyProxyOverrideForBothTabs(cfg.dnsOnlyConfig(), showToast = false)
                }

                Toast.makeText(
                    this@DarkWebBrowserActivity,
                    if (hasSavedProxy) "Saved! Use Proxy ON/OFF to connect (DNS Active)." else "☁️ DNS (${cfg.effectiveDnsString()}) Applied Live!",
                    Toast.LENGTH_SHORT
                ).show()
                dialog?.dismiss()
            }
        }
        actionRow1.addView(btnSaveProxy)
        box.addView(actionRow1)

        val actionRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        if (hasSavedProxy) {
            actionRow2.addView(Button(this).apply {
                text = "Clear Saved"
                textSize = 12f
                setTextColor(Color.parseColor("#FDA4AF"))
                setTypeface(sansFont, Typeface.BOLD)
                background = makeCardDrawable("#1E1218", "#F43F5E", 10f, 1f)
                isAllCaps = false
                stateListAnimator = null
                elevation = 0f
                minimumHeight = dp(48f)
                layoutParams = LinearLayout.LayoutParams(0, dp(48f), 1f).apply {
                    marginEnd = dp(8f)
                }
                setOnClickListener {
                    hasSavedProxy = false
                    isProxyOn = false
                    currentConfig = DarkWebNetEngine.DarkWebProxyConfig()
                    DarkWebNetEngine.clearSavedConfig(this@DarkWebBrowserActivity)
                    applyProxyOverrideForBothTabs(currentConfig.dnsOnlyConfig(), showToast = false)
                    updateProxyControlsUi()
                    Toast.makeText(this@DarkWebBrowserActivity, "Proxy cleared • Cloudflare DNS 1.1.1.1 active.", Toast.LENGTH_SHORT).show()
                    dialog?.dismiss()
                }
            })
        }
        actionRow2.addView(Button(this).apply {
            text = "Close"
            textSize = 12f
            setTextColor(Color.parseColor("#CBD5E1"))
            setTypeface(monoFont, Typeface.BOLD)
            background = makeCardDrawable("#111822", "#334155", 10f, 1f)
            isAllCaps = false
            stateListAnimator = null
            elevation = 0f
            minimumHeight = dp(48f)
            layoutParams = LinearLayout.LayoutParams(0, dp(48f), 1f)
            setOnClickListener { dialog?.dismiss() }
        })
        box.addView(actionRow2)

        dialog = AlertDialog.Builder(this)
            .setView(scroll)
            .create()
        dialog.window?.setBackgroundDrawable(makeCardDrawable("#0A0F14", "#1E293B", 16f, 1.2f))
        dialog.show()
    }

    override fun onResume() {
        super.onResume()
        bgVideoView?.resumePlayback()
    }

    override fun onPause() {
        bgVideoView?.pausePlayback()
        try {
            getCookieManagerForWebView(webView1).flush()
        } catch (_: Throwable) {
        }
        super.onPause()
    }

    override fun onStop() {
        try {
            introOverlay?.let { ov ->
                ov.stopImmediately()
                ov.visibility = View.GONE
            }
            introOverlay = null
        } catch (_: Exception) {
        }
        super.onStop()
    }

    override fun onDestroy() {
        DarkWebChromiumEngine.unbind(this)
        bgVideoView?.releasePlayback()
        bgVideoView = null
        try {
            introOverlay?.stopImmediately()
            introOverlay = null
        } catch (_: Exception) {
        }
        try {
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = null
        } catch (_: Exception) {
        }
        val bridgeToClose = activeBridge
        activeBridge = null
        if (isWebFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            try {
                ProxyController.getInstance().clearProxyOverride(
                    { cmd -> Thread(cmd).start() }
                ) {
                    try { bridgeToClose?.close() } catch (_: Exception) {}
                }
            } catch (_: Throwable) {
                try { bridgeToClose?.close() } catch (_: Exception) {}
            }
        } else {
            try { bridgeToClose?.close() } catch (_: Exception) {}
        }
        try {
            webView1.destroy()
        } catch (_: Exception) {
        }
        bgExecutor.shutdownNow()
        super.onDestroy()
    }
}
