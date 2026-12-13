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
import android.text.InputFilter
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
import java.io.File
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Collections
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class MetaCreator4Activity : AppCompatActivity() {

    private val webFileChooser = WebViewFileChooserHelper(this)

    companion object {
        private const val PREFS_NAME = "meta_creator_4_prefs"
        private const val KEY_STORAGE_JSON = "creator4_storage_json"
        private const val KEY_SELECTED_COUNTRY = "selected_country"
        private const val KEY_BATCH_COUNT = "saved_batch_count"
        private const val KEY_SAVED_PASS = "saved_password"
        private const val KEY_MUSE_COOKIE = "muse_cookie"
        private const val KEY_META_JURISDICTION = "meta_jurisdiction"
        private const val KEY_CREATED_EMAILS = "created_emails"

        private const val MIN_BATCH = 1
        private const val MAX_BATCH = 5
        private const val MAX_ACCESS_DENIED_RETRIES = 3

        private const val MODE_IDLE = "idle"
        private const val MODE_CREATOR4 = "creator4"
        private const val MODE_SETUP_2FA = "setup_2fa"

        private val MUSE_START_URL get() = SecureApiVault.museReferer()
        private val META_CREATE_START_URL get() = SecureApiVault.creator4GoogleRef()

        private val TWO_FACTOR_URL get() = SecureApiVault.metaTwoFactorUrl()
        private val CONTACT_POINTS_URL get() = SecureApiVault.metaContactPointsUrl()

        private const val CHROME_UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Mobile Safari/537.36"

        private data class MetaJurisdictionOption(val code: String, val flag: String, val name: String)

        private val META_JURISDICTION_OPTIONS = listOf(
            MetaJurisdictionOption("BD", "🇧🇩", "Bangladesh"),
            MetaJurisdictionOption("UK", "🇬🇧", "United Kingdom"),
            MetaJurisdictionOption("US", "🇺🇸", "United States"),
            MetaJurisdictionOption("DE", "🇩🇪", "Germany"),
            MetaJurisdictionOption("DR", "🇩🇴", "Dominican Rep."),
            MetaJurisdictionOption("CA", "🇨🇦", "Canada")
        )
        private const val JURISDICTION_RANDOM = "RANDOM"

        private data class IncognitoSessionProfile(
            val profileName: String,
            val sessionSeed: Long,
            val hwConcurrency: Int,
            val deviceMemoryGb: Int,
            val batteryLevel: Double,
            val batteryCharging: Boolean,
            val batteryDischargingSec: Int,
            val storageQuotaBytes: Long,
            val micDeviceId: String,
            val camDeviceId: String,
            val speakerDeviceId: String,
            val mediaGroupId: String
        )

        private val secureRandom = SecureRandom()

        private fun randomHexId(bytesLen: Int = 32): String {
            val bytes = ByteArray(bytesLen)
            secureRandom.nextBytes(bytes)
            val sb = StringBuilder(bytesLen * 2)
            for (b in bytes) {
                sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
            }
            return sb.toString()
        }

        private fun createRandomIncognitoProfile(tabSlot: Int = 0): IncognitoSessionProfile {
            val coreOptions = intArrayOf(4, 6, 8)
            val memOptions = intArrayOf(4, 6, 8)
            val charging = secureRandom.nextBoolean()
            val batteryPct = (32 + secureRandom.nextInt(63)) / 100.0
            val dischargingSec = if (charging) -1 else (4200 + secureRandom.nextInt(14400))
            val quotaMb = 256L + secureRandom.nextInt(320)
            val suffix = randomHexId(6)
            return IncognitoSessionProfile(
                profileName = "incog4_t${tabSlot}_${System.currentTimeMillis()}_$suffix",
                sessionSeed = secureRandom.nextLong() and 0x7FFFFFFFL,
                hwConcurrency = coreOptions[secureRandom.nextInt(coreOptions.size)],
                deviceMemoryGb = memOptions[secureRandom.nextInt(memOptions.size)],
                batteryLevel = batteryPct,
                batteryCharging = charging,
                batteryDischargingSec = dischargingSec,
                storageQuotaBytes = quotaMb * 1024L * 1024L,
                micDeviceId = randomHexId(32),
                camDeviceId = randomHexId(32),
                speakerDeviceId = randomHexId(32),
                mediaGroupId = randomHexId(32)
            )
        }

        private fun buildViaBrowserHeaders(): Map<String, String> = mapOf(
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/jxl,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7",
            "Accept-Language" to "en-US,en;q=0.9",
            "DNT" to "1",
            "DPR" to "2",
            "Upgrade-Insecure-Requests" to "1",
            "Sec-CH-Prefers-Color-Scheme" to "light",
            "X-Requested-With" to "mark.via.gp"
        )

        private fun buildIncognitoStealthJs(profile: IncognitoSessionProfile): String {
            val dischargingExpr = if (profile.batteryDischargingSec < 0) "Infinity" else profile.batteryDischargingSec.toString()
            val chargingTimeExpr = if (profile.batteryCharging) (900 + (profile.sessionSeed % 2400L)).toString() else "Infinity"
            return """
            (function() {
                try {
                    var h = (location && location.hostname ? location.hostname : '').toLowerCase();
                    if (h && h.indexOf('muse.ai') === -1 && h.indexOf('meta.com') === -1 && h.indexOf('meta.ai') === -1 && h.indexOf('facebook.com') === -1) {
                        return;
                    }
                } catch (e) {}
                var SESSION_SEED = ${profile.sessionSeed};
                if (window.__incognito4ShieldSeed === SESSION_SEED) return;
                window.__incognito4ShieldSeed = SESSION_SEED;

                try {
                    Object.defineProperty(navigator, 'webdriver', {
                        get: function() { return false; },
                        configurable: true
                    });
                } catch (e) {}
                try {
                    Object.defineProperty(navigator, 'doNotTrack', {
                        get: function() { return '1'; },
                        configurable: true
                    });
                } catch (e) {}
                try {
                    Object.defineProperty(navigator, 'languages', {
                        get: function() { return ['en-US', 'en']; },
                        configurable: true
                    });
                    Object.defineProperty(navigator, 'language', {
                        get: function() { return 'en-US'; },
                        configurable: true
                    });
                } catch (e) {}
                try {
                    Object.defineProperty(navigator, 'hardwareConcurrency', {
                        get: function() { return ${profile.hwConcurrency}; },
                        configurable: true
                    });
                } catch (e) {}
                try {
                    Object.defineProperty(navigator, 'deviceMemory', {
                        get: function() { return ${profile.deviceMemoryGb}; },
                        configurable: true
                    });
                } catch (e) {}
                try {
                    if (!navigator.maxTouchPoints || navigator.maxTouchPoints < 1) {
                        Object.defineProperty(navigator, 'maxTouchPoints', {
                            get: function() { return 5; },
                            configurable: true
                        });
                    }
                } catch (e) {}
                try {
                    if (typeof window.matchMedia === 'function' && !window.__viaLightMediaPatched) {
                        window.__viaLightMediaPatched = true;
                        var origMatchMedia = window.matchMedia.bind(window);
                        window.matchMedia = function(query) {
                            var mql = origMatchMedia(query);
                            var q = String(query || '').replace(/\s+/g, '').toLowerCase();
                            if (q.indexOf('prefers-color-scheme:dark') !== -1 || q.indexOf('prefers-color-scheme:light') !== -1) {
                                var forcedMatch = q.indexOf('prefers-color-scheme:light') !== -1;
                                try {
                                    return {
                                        matches: forcedMatch,
                                        media: mql && mql.media ? mql.media : query,
                                        onchange: null,
                                        addListener: function(fn) { if (mql && mql.addListener) mql.addListener(fn); },
                                        removeListener: function(fn) { if (mql && mql.removeListener) mql.removeListener(fn); },
                                        addEventListener: function(t, fn, o) { if (mql && mql.addEventListener) mql.addEventListener(t, fn, o); },
                                        removeEventListener: function(t, fn, o) { if (mql && mql.removeEventListener) mql.removeEventListener(t, fn, o); },
                                        dispatchEvent: function(e) { return mql && mql.dispatchEvent ? mql.dispatchEvent(e) : false; }
                                    };
                                } catch (e) {}
                            }
                            return mql;
                        };
                    }
                } catch (e) {}
                try {
                    if (typeof window.Notification === 'undefined') {
                        window.Notification = {
                            permission: 'default',
                            requestPermission: function() { return Promise.resolve('default'); }
                        };
                    }
                } catch (e) {}
                try {
                    if (typeof window.chrome === 'undefined') {
                        Object.defineProperty(window, 'chrome', {
                            value: {},
                            writable: true,
                            enumerable: false,
                            configurable: true
                        });
                    }
                } catch (e) {}
                try {
                    if (typeof navigator.getBattery === 'function') {
                        var fakeBattery = {
                            charging: ${profile.batteryCharging},
                            chargingTime: $chargingTimeExpr,
                            dischargingTime: $dischargingExpr,
                            level: ${profile.batteryLevel},
                            onchargingchange: null,
                            onchargingtimechange: null,
                            ondischargingtimechange: null,
                            onlevelchange: null,
                            addEventListener: function() {},
                            removeEventListener: function() {},
                            dispatchEvent: function() { return false; }
                        };
                        navigator.getBattery = function() { return Promise.resolve(fakeBattery); };
                    }
                } catch (e) {}
                try {
                    if (navigator.storage && typeof navigator.storage.estimate === 'function') {
                        var origEstimate = navigator.storage.estimate.bind(navigator.storage);
                        navigator.storage.estimate = function() {
                            return origEstimate().then(function(res) {
                                var usage = (res && typeof res.usage === 'number') ? Math.min(res.usage, 1048576) : 0;
                                return { quota: ${profile.storageQuotaBytes}, usage: usage };
                            }).catch(function() {
                                return { quota: ${profile.storageQuotaBytes}, usage: 0 };
                            });
                        };
                    }
                } catch (e) {}
                try {
                    if (navigator.mediaDevices && typeof navigator.mediaDevices.enumerateDevices === 'function') {
                        var sessionDevices = [
                            { deviceId: '${profile.micDeviceId}', kind: 'audioinput', label: '', groupId: '${profile.mediaGroupId}' },
                            { deviceId: '${profile.camDeviceId}', kind: 'videoinput', label: '', groupId: '${profile.mediaGroupId}' },
                            { deviceId: '${profile.speakerDeviceId}', kind: 'audiooutput', label: '', groupId: '${profile.mediaGroupId}' }
                        ];
                        navigator.mediaDevices.enumerateDevices = function() {
                            return Promise.resolve(sessionDevices.map(function(d) {
                                return Object.assign({}, d, { toJSON: function() { return d; } });
                            }));
                        };
                    }
                } catch (e) {}
                try {
                    if (!window.__metaTabViewportLocked) {
                        window.__metaTabViewportLocked = true;
                        var lockViewport = function() {
                            try {
                                var head = document.head || document.getElementsByTagName('head')[0];
                                if (!head) return;
                                var vp = document.querySelector('meta[name="viewport"]');
                                if (!vp) {
                                    vp = document.createElement('meta');
                                    vp.name = 'viewport';
                                    head.appendChild(vp);
                                }
                                var desired = 'width=device-width, initial-scale=1.0, minimum-scale=1.0, maximum-scale=1.0, user-scalable=no';
                                if (vp.getAttribute('content') !== desired) {
                                    vp.setAttribute('content', desired);
                                }
                            } catch (e2) {}
                        };
                        lockViewport();
                        document.addEventListener('DOMContentLoaded', lockViewport, true);
                        window.addEventListener('load', lockViewport, true);
                        document.addEventListener('focusin', lockViewport, true);
                    }
                } catch (e) {}

                try {
                    if (!window.__metaTabScrollStabilized) {
                        window.__metaTabScrollStabilized = true;
                        var origFocus = HTMLElement.prototype.focus;
                        if (typeof origFocus === 'function') {
                            HTMLElement.prototype.focus = function(opts) {
                                try {
                                    if (opts && typeof opts === 'object') {
                                        var copy = {};
                                        for (var k in opts) { copy[k] = opts[k]; }
                                        copy.preventScroll = true;
                                        return origFocus.call(this, copy);
                                    }
                                    return origFocus.call(this, { preventScroll: true });
                                } catch (err) {
                                    return origFocus.call(this);
                                }
                            };
                        }
                        var origScrollIntoView = Element.prototype.scrollIntoView;
                        var lastScrollIntoViewAt = 0;
                        if (typeof origScrollIntoView === 'function') {
                            Element.prototype.scrollIntoView = function(arg) {
                                try {
                                    var rect = this.getBoundingClientRect();
                                    var vh = window.innerHeight || document.documentElement.clientHeight || 0;
                                    var vw = window.innerWidth || document.documentElement.clientWidth || 0;
                                    if (rect && rect.height > 0 && rect.width > 0 &&
                                        rect.top >= -16 && rect.bottom <= (vh + 16) &&
                                        rect.left >= -16 && rect.right <= (vw + 16)) {
                                        return;
                                    }
                                    var now = Date.now();
                                    if (now - lastScrollIntoViewAt < 250) {
                                        return;
                                    }
                                    lastScrollIntoViewAt = now;
                                    return origScrollIntoView.call(this, { behavior: 'auto', block: 'nearest', inline: 'nearest' });
                                } catch (err) {}
                            };
                        }
                    }
                } catch (e) {}
            })();
            """.trimIndent()
        }
    }

    private var adminGuard: AdminControlManager.GuardHandle? = null
    private lateinit var prefs: SharedPreferences
    private val ui = Handler(Looper.getMainLooper())
    private val storageLock = Any()

    // Tabs
    private lateinit var btnTabSetup: Button
    private lateinit var btnTabWebView: Button
    private lateinit var scrollSetupPanel: ScrollView
    private lateinit var layoutWebViewPanel: LinearLayout

    // Controls
    private lateinit var btnCookieDialog: Button
    private lateinit var btnMetaCountryDialog: Button
    private lateinit var btnSelectPhoneCountry: Button
    private lateinit var btnRandomPhoneCountry: Button
    private lateinit var etPassword: EditText
    private lateinit var etBatchCount: EditText
    private lateinit var btnPassBatchDialog: Button
    private lateinit var btnStartCreator: Button
    private lateinit var btnCreatedEmailsDialog: Button
    private lateinit var btnStopCreator: Button

    // Status & Output
    private lateinit var tvStage1Status: TextView
    private lateinit var tvStage2Status: TextView
    private lateinit var tvStage3Status: TextView
    private lateinit var tvStatusTicker: TextView
    private lateinit var threadRowsContainer: LinearLayout
    private lateinit var final2faCard: LinearLayout
    private lateinit var tvFinal2faTitle: TextView
    private lateinit var etFinal2faNumbers: EditText
    private lateinit var btnCopyFinalNumbers: Button

    // Pipeline & Tab State
    private enum class PipelineStage { IDLE, STAGE1_CREATE, STAGE2_CONSOLE_OTP, STAGE3_2FA }
    private enum class TabStageState { RUNNING, DONE, SKIPPED, REMOVED }

    private inner class CreatorTabSession(
        val tabIndex: Int,
        val password: String,
        var incognitoProfile: IncognitoSessionProfile,
        var stealthJs: String,
        val cardView: LinearLayout,
        val tvHeader: TextView,
        val btnExpand: Button,
        val webContainer: FrameLayout,
        val overlayStatusView: TextView,
        val logRowView: TextView
    ) {
        val lock = Any()
        var webView: WebView? = null
        var boundProfileName: String? = null
        @Volatile var autoStep: String = "1"
        @Volatile var currentEmail: String = ""
        @Volatile var currentNumber: String = ""
        @Volatile var current2faPhone: String = ""
        @Volatile var capturedSecretKey: String = ""
        @Volatile var stageState: TabStageState = TabStageState.RUNNING
        @Volatile var lastStatusText: String = "Opening..."
        @Volatile var lastProgressAtMs: Long = System.currentTimeMillis()
        @Volatile var watchdogRecoveryCount: Int = 0
        @Volatile var mainFrameRetryCount: Int = 0
        @Volatile var accessDeniedRetries: Int = 0
        @Volatile var lastAccessDeniedHandledMs: Long = 0L
        @Volatile var watchdogActive: Boolean = false
        @Volatile var museLoginReady: Boolean = false
        @Volatile var heldCreateSlot: Boolean = false
    }

    private lateinit var tabsGridContainer: LinearLayout
    private lateinit var tvEmptyWebTabs: TextView
    private lateinit var tvWebStatus: TextView
    private lateinit var btnWebReload: Button
    private lateinit var btnWebClear: Button
    private lateinit var btnWebStop: Button
    private lateinit var btnStartFk2faControl: Button
    private lateinit var btnStartFk2faWeb: Button

    private var activeTab = "setup"
    private var cachedCreator4Script: String? = null
    private var cachedStage32faScript: String? = null
    private var isStartingClear = false

    @Volatile
    private var currentStage: PipelineStage = PipelineStage.IDLE

    @Volatile
    private var creatorBatchRunning = false

    @Volatile
    private var fk2faBatchAuthorized = false

    @Volatile
    private var creatorBatchTotal = 0

    @Volatile
    private var creatorCleanupScheduled = false

    @Volatile
    private var stopRequested = false

    private var focusedTabIndex: Int = -1
    private val activeTabSessions = Collections.synchronizedList(mutableListOf<CreatorTabSession>())
    private val stage1CreatedEmails = Collections.synchronizedList(mutableListOf<String>())
    private val stage2SuccessEmails = Collections.synchronizedList(mutableListOf<String>())

    // Fallback queues when WebView MULTI_PROFILE is unavailable
    private var multiProfileFallbackRemaining = 0
    private var multiProfileFallbackNextIndex = 0
    private var multiProfileFallbackPassword = ""
    private val stage3FallbackQueue = Collections.synchronizedList(mutableListOf<String>())

    // Stage 2 Console Coordinator
    @Volatile
    private var activeStage2Thread: Thread? = null
    @Volatile
    private var activeStage2Executor: ExecutorService? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        AdminControlManager.init(this)

        if (BuildConfig.APP_EDITION != "META_IG" && Firebase.auth.currentUser == null) {
            Toast.makeText(this, "লগইন প্রয়োজন।", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)

        buildUi()
        loadSavedState()
        renderEmptyWebTabsState()
        refreshSetupUi()

        adminGuard = AdminControlManager.attachActivityGuard(
            activity = this,
            workKey = AdminControlManager.WORK_META_CREATOR,
            allowSwitchWork = true
        )

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (activeTab == "webview") {
                    if (focusedTabIndex >= 0) {
                        toggleFocusTab(focusedTabIndex)
                    } else {
                        switchTab("setup")
                    }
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
        refreshSetupUi()
    }

    override fun onDestroy() {
        stopRequested = true
        creatorBatchRunning = false
        currentStage = PipelineStage.IDLE
        interruptStage2Workers()
        adminGuard?.detach()
        adminGuard = null
        destroyAllTabSessionsAndProfilesSync()
        super.onDestroy()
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

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0E1315"))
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
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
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
            text = "4. META CREATOR"
            textSize = 14.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        titleCol.addView(TextView(this).apply {
            text = "Create (1-5) → Console Muse OTP → Muse Login → FK 2FA"
            textSize = 9.5f
            setTextColor(Color.parseColor("#38BDF8"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        header.addView(titleCol)

        val btnSwitchWork = Button(this).apply {
            text = "⇄ Work"
            contentDescription = "Switch Workspace"
            textSize = 11.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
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
                    Intent(this@MetaCreator4Activity, WorkSelectorActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                )
            }
        }
        header.addView(btnSwitchWork)
        outer.addView(header)

        // Accent Strip
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (3 * d).toInt()
            )
        }
        listOf("#38BDF8", "#10B981", "#06B6D4", "#8B5CF6").forEach { hex ->
            strip.addView(View(this).apply {
                setBackgroundColor(Color.parseColor(hex))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
        }
        outer.addView(strip)

        // 2-Tab Bar
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#12171A"))
            setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
        }
        btnTabSetup = Button(this).apply {
            text = "🚀 CREATOR & CONSOLE"
            textSize = 11.5f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { switchTab("setup") }
        }
        btnTabWebView = Button(this).apply {
            text = "🌐 TABS"
            textSize = 11.5f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f)
            setOnClickListener { switchTab("webview") }
        }
        tabBar.addView(btnTabSetup)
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
        // PANEL 1: SETUP & CONSOLE STATUS
        // ==============================
        scrollSetupPanel = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val setupRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (18 * d).toInt())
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

        // Row 1: [🍪 Muse Cookie] + [🌍 Meta: BD ▼]
        val cookieMetaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        btnCookieDialog = Button(this).apply {
            text = "🍪 Muse Cookie"
            textSize = 11.5f
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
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
        cookieMetaRow.addView(btnCookieDialog)

        btnMetaCountryDialog = Button(this).apply {
            text = "🌍 Meta: BD ▼"
            textSize = 11.5f
            setTextColor(Color.parseColor("#34D399"))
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
        cookieMetaRow.addView(btnMetaCountryDialog)
        formCard.addView(cookieMetaRow)

        // Row 2: Phone Country Picker + Random
        val phoneCountryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        btnSelectPhoneCountry = Button(this).apply {
            text = "📱 Bangladesh (+880) ▼"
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
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { showPhoneCountryPickerDialog() }
        }
        phoneCountryRow.addView(btnSelectPhoneCountry)

        btnRandomPhoneCountry = Button(this).apply {
            text = "🎲 Random"
            textSize = 11f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_violet)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (42 * d).toInt()
            )
            setOnClickListener {
                setSelectedPhoneCountry(CountryPhoneRegistry.RANDOM_COUNTRY_KEY)
                Toast.makeText(this@MetaCreator4Activity, "🎲 Random Number Country চালু হয়েছে!", Toast.LENGTH_SHORT).show()
            }
        }
        phoneCountryRow.addView(btnRandomPhoneCountry)
        formCard.addView(phoneCountryRow)

        // Row 3: Password + Batch (1-5) + Dialog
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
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
            filters = arrayOf(InputFilter.LengthFilter(1))
            isSingleLine = true
            gravity = Gravity.CENTER
            setText("5")
            textSize = 13f
            typeface = monoFont
            setTextColor(Color.parseColor("#38BDF8"))
            setHintTextColor(Color.parseColor("#64748B"))
            hint = "1-5"
            setBackgroundResource(R.drawable.bg_input_surface)
            layoutParams = LinearLayout.LayoutParams((52 * d).toInt(), (42 * d).toInt()).apply {
                marginEnd = (6 * d).toInt()
            }
        }
        passBatchRow.addView(etBatchCount)

        btnPassBatchDialog = Button(this).apply {
            text = "⚙️ Pass/Batch"
            textSize = 10.5f
            setTextColor(Color.parseColor("#C4B5FD"))
            setBackgroundResource(R.drawable.bg_btn_violet_soft)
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
        formCard.addView(passBatchRow)

        // Row 4: [🚀 START META CREATOR] + [📧 Emails (0)] + [⏹ Stop]
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        btnStartCreator = Button(this).apply {
            text = "🚀 START CREATOR"
            textSize = 12.5f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, (46 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { startCreatorBatch() }
        }
        actionRow.addView(btnStartCreator)

        btnCreatedEmailsDialog = Button(this).apply {
            text = "📧 Emails (0)"
            textSize = 11f
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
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

        btnStopCreator = Button(this).apply {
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
        actionRow.addView(btnStopCreator)
        formCard.addView(actionRow)

        btnStartFk2faControl = Button(this).apply {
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
            ).apply { topMargin = (8 * d).toInt() }
            setOnClickListener { startFk2faAfterMuseLogin() }
        }
        formCard.addView(btnStartFk2faControl)

        // 3-Stage Live Status Box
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
            text = "⚡ Stage 1 (Multi-Tab Create 1-5): Ready"
            textSize = 11f
            setTextColor(Color.parseColor("#38BDF8"))
            setTypeface(monoFont, Typeface.BOLD)
        }
        stageStatusBox.addView(tvStage1Status)

        tvStage2Status = TextView(this).apply {
            text = "📩 Stage 2 (Console Muse Login OTP): Waiting"
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(monoFont, Typeface.BOLD)
            setPadding(0, (3 * d).toInt(), 0, 0)
        }
        stageStatusBox.addView(tvStage2Status)

        tvStage3Status = TextView(this).apply {
            text = "🔐 Stage 3 (Multi-Tab Muse Login → FK 2FA → Del Mail): Waiting"
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(monoFont, Typeface.BOLD)
            setPadding(0, (3 * d).toInt(), 0, 0)
        }
        stageStatusBox.addView(tvStage3Status)
        formCard.addView(stageStatusBox)

        tvStatusTicker = TextView(this).apply {
            text = "Status: Muse Cookie, Country ও Tab (1-5) সেট করে START চাপুন। Stage 1 → Stage 2 (Console OTP) → Stage 3 (2FA Tabs) অটো চলবে।"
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
        formCard.addView(tvStatusTicker)

        threadRowsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (8 * d).toInt() }
        }
        formCard.addView(threadRowsContainer)
        setupRoot.addView(formCard)

        // Final Completed Accounts Card
        final2faCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundResource(R.drawable.bg_card_emerald)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        tvFinal2faTitle = TextView(this).apply {
            text = "✅ Completed 2FA Accounts (0)"
            textSize = 11.5f
            setTextColor(Color.parseColor("#34D399"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (6 * d).toInt())
        }
        final2faCard.addView(tvFinal2faTitle)

        etFinal2faNumbers = EditText(this).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            isSingleLine = false
            setHorizontallyScrolling(true)
            minLines = 3
            maxLines = 7
            gravity = Gravity.TOP or Gravity.START
            textSize = 11f
            typeface = monoFont
            setTextColor(Color.parseColor("#A7F3D0"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        final2faCard.addView(etFinal2faNumbers)

        btnCopyFinalNumbers = Button(this).apply {
            text = "📋 COPY ALL ACCOUNTS (0)"
            textSize = 12.5f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (46 * d).toInt()
            )
            setOnClickListener {
                val txt = etFinal2faNumbers.text.toString().trim()
                if (txt.isEmpty()) {
                    Toast.makeText(this@MetaCreator4Activity, "কপি করার মতো কোনো অ্যাকাউন্ট নেই!", Toast.LENGTH_SHORT).show()
                } else {
                    copyTextToClipboard("MetaCreator4Accounts", txt, "✅ সব Completed (Number\\tPassword\\t2FA) কপি হয়েছে!")
                }
            }
        }
        final2faCard.addView(btnCopyFinalNumbers)
        setupRoot.addView(final2faCard)

        scrollSetupPanel.addView(setupRoot)
        bodyFrame.addView(scrollSetupPanel)

        // ==============================
        // PANEL 2: MULTI-TAB WEBVIEW
        // ==============================
        layoutWebViewPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val webToolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0E1315"))
            setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
        }
        tvWebStatus = TextView(this).apply {
            text = "🌐 Ready"
            textSize = 11f
            setTextColor(Color.parseColor("#E2E8F0"))
            setTypeface(monoFont, Typeface.BOLD)
            isSingleLine = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (6 * d).toInt()
            }
        }
        webToolbar.addView(tvWebStatus)

        btnWebReload = Button(this).apply {
            text = "↻"
            contentDescription = "Reload Active Tabs"
            textSize = 13f
            setTextColor(Color.WHITE)
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams((42 * d).toInt(), (36 * d).toInt()).apply {
                marginEnd = (5 * d).toInt()
            }
            setOnClickListener { reloadAllActiveTabs() }
        }
        webToolbar.addView(btnWebReload)

        btnWebClear = Button(this).apply {
            text = "🧹"
            contentDescription = "Clear Tabs and Cookies"
            textSize = 12f
            setTextColor(Color.WHITE)
            setBackgroundResource(R.drawable.bg_btn_solid_violet)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams((42 * d).toInt(), (36 * d).toInt()).apply {
                marginEnd = (5 * d).toInt()
            }
            setOnClickListener {
                setTicker("🧹 সব ট্যাব ও WebView ডেটা ক্লিয়ার হচ্ছে...", "#67E8F9")
                stopAllProcesses()
                clearAllLeftoverWebViewDataBeforeStart {
                    setTicker("✅ সব ট্যাব ও WebView ক্লিয়ার হয়েছে!", "#4ADE80")
                    Toast.makeText(this@MetaCreator4Activity, "All Tabs & Cookies Cleared!", Toast.LENGTH_SHORT).show()
                }
            }
        }
        webToolbar.addView(btnWebClear)

        btnWebStop = Button(this).apply {
            text = "⏹"
            contentDescription = "Stop All Tabs"
            textSize = 12f
            setTextColor(Color.WHITE)
            setBackgroundResource(R.drawable.bg_btn_stop)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams((42 * d).toInt(), (36 * d).toInt())
            setOnClickListener {
                stopAllProcesses()
                switchTab("setup")
            }
        }
        webToolbar.addView(btnWebStop)
        layoutWebViewPanel.addView(webToolbar)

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

        val tabsBodyFrame = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0A0D0E"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        tabsGridContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        tabsBodyFrame.addView(tabsGridContainer)

        tvEmptyWebTabs = TextView(this).apply {
            text = "🌐 কোনো অ্যাক্টিভ ট্যাব নেই\n\nSTART CREATOR চালু করলে Stage 1 (Account Create) এবং Stage 3 (Muse Login → FK 2FA)\n১ থেকে ৫টি আলাদা কুকি-আইসোলেটেড ট্যাবে এখানে ওপেন হবে।"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#64748B"))
            typeface = sansFont
            setPadding((24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        tabsBodyFrame.addView(tvEmptyWebTabs)

        layoutWebViewPanel.addView(tabsBodyFrame)
        bodyFrame.addView(layoutWebViewPanel)

        outer.addView(bodyFrame)
        rootContainer.addView(outer)
        setContentView(rootContainer)

        switchTab("setup")
    }

    private fun switchTab(tab: String) {
        activeTab = tab
        scrollSetupPanel.visibility = if (tab == "setup") View.VISIBLE else View.GONE
        layoutWebViewPanel.visibility = if (tab == "webview") View.VISIBLE else View.GONE

        btnTabSetup.setBackgroundResource(if (tab == "setup") R.drawable.bg_btn_solid_blue else R.drawable.bg_btn_unselected)
        btnTabSetup.setTextColor(Color.parseColor(if (tab == "setup") "#FFFFFF" else "#CBD5E1"))

        btnTabWebView.setBackgroundResource(if (tab == "webview") R.drawable.bg_btn_solid_violet else R.drawable.bg_btn_unselected)
        btnTabWebView.setTextColor(Color.parseColor(if (tab == "webview") "#FFFFFF" else "#CBD5E1"))

        if (tab == "setup") {
            refreshSetupUi()
        }
    }

    private fun loadSavedState() {
        val savedPass = prefs.getString(KEY_SAVED_PASS, "MyStrongPass@2026")?.ifEmpty { "MyStrongPass@2026" } ?: "MyStrongPass@2026"
        val savedBatch = prefs.getInt(KEY_BATCH_COUNT, 5).coerceIn(MIN_BATCH, MAX_BATCH)
        etPassword.setText(savedPass)
        etBatchCount.setText(savedBatch.toString())

        val savedEmails = prefs.getString(KEY_CREATED_EMAILS, "").orEmpty()
            .lines().map { it.trim() }.filter { it.isNotEmpty() }
        synchronized(stage1CreatedEmails) {
            stage1CreatedEmails.clear()
            stage1CreatedEmails.addAll(savedEmails)
        }

        updatePhoneCountrySelectorUi()
        updateCompactSummaryButtons()
    }

    // ==========================================
    // 🍪 MUSE COOKIE & 🌍 META COUNTRY HELPERS
    // ==========================================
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

    private fun extractMuseCsrf(cookie: String): String {
        for (part in cookie.split(";")) {
            val trimmed = part.trim()
            if (trimmed.startsWith("hatch_native_auth_csrf=")) {
                val rawVal = trimmed.split("=", limit = 2).getOrNull(1).orEmpty()
                return rawVal.split(".")[0].trim()
            } else if (trimmed.startsWith("csrftoken=")) {
                return trimmed.split("=", limit = 2).getOrNull(1).orEmpty().trim()
            }
        }
        return ""
    }

    private fun getSavedMuseCookie(): String =
        normalizeCookieHeader(prefs.getString(KEY_MUSE_COOKIE, "").orEmpty())

    private fun getSelectedMetaJurisdiction(): String {
        val raw = prefs.getString(KEY_META_JURISDICTION, "BD").orEmpty().trim()
        return if (raw == JURISDICTION_RANDOM || META_JURISDICTION_OPTIONS.any { it.code == raw }) {
            raw
        } else {
            "BD"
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

    private fun updateCompactSummaryButtons() {
        if (::btnCookieDialog.isInitialized) {
            val hasMuse = MetaCreator.buildMusePySession(getSavedMuseCookie()) != null
            btnCookieDialog.text = if (hasMuse) "🍪 Muse Cookie: ✅ Ready" else "🍪 Muse Cookie: ❌ Set"
            btnCookieDialog.setTextColor(Color.parseColor(if (hasMuse) "#34D399" else "#FDA4AF"))
        }
        if (::btnMetaCountryDialog.isInitialized) {
            val sel = getSelectedMetaJurisdiction()
            val label = if (sel == JURISDICTION_RANDOM) {
                "🎲 Meta: RANDOM ▼"
            } else {
                val opt = META_JURISDICTION_OPTIONS.firstOrNull { it.code == sel }
                if (opt != null) "${opt.flag} Meta: [\"${opt.code}\"] ▼" else "🌍 Meta: $sel ▼"
            }
            btnMetaCountryDialog.text = label
        }
        if (::btnCreatedEmailsDialog.isInitialized) {
            val count = synchronized(stage1CreatedEmails) { stage1CreatedEmails.size }
            btnCreatedEmailsDialog.text = "📧 Emails ($count)"
        }
    }

    private fun showSetCookiesDialog() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12171A"))
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        }

        val museRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (6 * d).toInt() }
        }
        museRow.addView(TextView(this).apply {
            text = "Muse AI Cookie (hatch_native_auth_csrf=...)"
            textSize = 11.5f
            setTextColor(Color.parseColor("#34D399"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        val etDialogMuse = EditText(this).apply {
            hint = "Muse AI Cookie পেস্ট করুন..."
            setText(prefs.getString(KEY_MUSE_COOKIE, ""))
            textSize = 11.5f
            typeface = monoFont
            setTextColor(Color.parseColor("#F8FAFC"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
            maxLines = 4
            gravity = Gravity.TOP or Gravity.START
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        }

        museRow.addView(Button(this).apply {
            text = "📋 Paste"
            textSize = 10.5f
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (32 * d).toInt()
            ).apply { marginEnd = (5 * d).toInt() }
            setOnClickListener {
                val clip = readClipboardText()
                if (clip.isNotEmpty()) etDialogMuse.setText(clip)
            }
        })
        museRow.addView(Button(this).apply {
            text = "🧹"
            textSize = 10.5f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_btn_rose_soft)
            stateListAnimator = null
            elevation = 0f
            layoutParams = LinearLayout.LayoutParams((32 * d).toInt(), (32 * d).toInt())
            setOnClickListener { etDialogMuse.setText("") }
        })
        container.addView(museRow)
        container.addView(etDialogMuse)

        val dialog = AlertDialog.Builder(this)
            .setTitle("🍪 Set Muse AI Cookie (Stage 2 OTP Login)")
            .setView(container)
            .setNegativeButton("বাতিল", null)
            .create()

        container.addView(Button(this).apply {
            text = "💾 SAVE MUSE COOKIE"
            textSize = 13f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (44 * d).toInt()
            )
            setOnClickListener {
                val museCk = normalizeCookieHeader(etDialogMuse.text.toString())
                prefs.edit().putString(KEY_MUSE_COOKIE, museCk).apply()
                updateCompactSummaryButtons()
                Toast.makeText(this@MetaCreator4Activity, "✅ Muse AI Cookie সেভ হয়েছে!", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
        })
        dialog.show()
    }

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
            text = "Stage 2 Muse OTP Login এর কান্ট্রি (region) সিলেক্ট করুন:"
            textSize = 11.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = sansFont
            setPadding(0, 0, 0, (10 * d).toInt())
        })

        val dialog = AlertDialog.Builder(this)
            .setTitle("🌍 Meta Region (6 + Random)")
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
                        setSelectedMetaJurisdiction(opt.code)
                        Toast.makeText(
                            this@MetaCreator4Activity,
                            "🌍 Meta Region: [\"${opt.code}\"] সেট হয়েছে!",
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
                setSelectedMetaJurisdiction(JURISDICTION_RANDOM)
                Toast.makeText(
                    this@MetaCreator4Activity,
                    "🎲 Meta Region: RANDOM সেট হয়েছে!",
                    Toast.LENGTH_SHORT
                ).show()
                dialog.dismiss()
            }
        })

        dialog.show()
    }

    private fun showCreatedEmailsDialog() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        val stage1List = synchronized(stage1CreatedEmails) { stage1CreatedEmails.toList() }
        val stage2List = synchronized(stage2SuccessEmails) { stage2SuccessEmails.toList() }
        val displayList = if (stage2List.isNotEmpty()) stage2List else stage1List

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12171A"))
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        }

        container.addView(TextView(this).apply {
            text = "Stage 1 Created: ${stage1List.size} • Stage 2 Muse OTP Confirmed: ${stage2List.size}"
            textSize = 11f
            setTextColor(Color.parseColor("#67E8F9"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (8 * d).toInt())
        })

        val etEmails = EditText(this).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            isSingleLine = false
            setHorizontallyScrolling(true)
            minLines = 5
            maxLines = 9
            gravity = Gravity.TOP or Gravity.START
            textSize = 11.5f
            typeface = monoFont
            setTextColor(Color.parseColor("#E2E8F0"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            setText(
                if (displayList.isEmpty()) "এখনো কোনো ইমেইল তৈরি হয়নি।"
                else displayList.joinToString("\n")
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        container.addView(etEmails)

        val dialog = AlertDialog.Builder(this)
            .setTitle("📧 Created & OTP-Confirmed Emails")
            .setView(container)
            .setNegativeButton("বন্ধ করুন", null)
            .create()

        container.addView(Button(this).apply {
            text = "📋 COPY EMAILS (${displayList.size})"
            textSize = 12.5f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (44 * d).toInt()
            )
            setOnClickListener {
                if (displayList.isEmpty()) {
                    Toast.makeText(this@MetaCreator4Activity, "কপি করার মতো ইমেইল নেই!", Toast.LENGTH_SHORT).show()
                } else {
                    copyTextToClipboard("MetaCreator4Emails", displayList.joinToString("\n"), "✅ ${displayList.size}টি ইমেইল কপি হয়েছে!")
                    dialog.dismiss()
                }
            }
        })
        dialog.show()
    }

    // ==========================================
    // 📱 PHONE COUNTRY PICKER & PASS/BATCH
    // ==========================================
    private fun getSelectedPhoneCountryKey(): String {
        return prefs.getString(KEY_SELECTED_COUNTRY, "Bangladesh")
            ?.trim()
            ?.ifEmpty { "Bangladesh" }
            ?: "Bangladesh"
    }

    private fun setSelectedPhoneCountry(countryKey: String) {
        prefs.edit().putString(KEY_SELECTED_COUNTRY, countryKey).apply()
        mergeExtStorageJson(JSONObject().apply { put("selected_country", countryKey) })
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
                val tv = (convertView as? TextView) ?: TextView(this@MetaCreator4Activity).apply {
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
                if (q.isEmpty()) {
                    visibleItems.addAll(allItems)
                } else {
                    allItems.filterTo(visibleItems) {
                        it.label.lowercase().contains(q) || it.key.lowercase().contains(q)
                    }
                }
                adapter.notifyDataSetChanged()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        val dialog = AlertDialog.Builder(this)
            .setTitle("📱 Number Country (${CountryPhoneRegistry.ALL_COUNTRIES.size} Countries)")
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
            text = "২. Parallel Tab সংখ্যা (Min 1 • Max 5):"
            textSize = 11.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (6 * d).toInt())
        })

        var chosenBatch = (etBatchCount.text.toString().toIntOrNull() ?: 5).coerceIn(MIN_BATCH, MAX_BATCH)
        val batchBtns = mutableListOf<Button>()
        val batchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        }

        fun refreshBatchBtnStyles() {
            for ((idx, b) in batchBtns.withIndex()) {
                val num = idx + 1
                if (num == chosenBatch) {
                    b.setBackgroundResource(R.drawable.bg_btn_selected_emerald)
                    b.setTextColor(Color.parseColor("#041E15"))
                } else {
                    b.setBackgroundResource(R.drawable.bg_input_surface)
                    b.setTextColor(Color.parseColor("#F1F5F9"))
                }
            }
        }

        for (num in MIN_BATCH..MAX_BATCH) {
            val b = Button(this).apply {
                text = num.toString()
                textSize = 13f
                setTypeface(monoFont, Typeface.BOLD)
                stateListAnimator = null
                elevation = 0f
                layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f).apply {
                    if (num < MAX_BATCH) marginEnd = (6 * d).toInt()
                }
                setOnClickListener {
                    chosenBatch = num
                    refreshBatchBtnStyles()
                }
            }
            batchBtns.add(b)
            batchRow.addView(b)
        }
        refreshBatchBtnStyles()
        container.addView(batchRow)

        val dialog = AlertDialog.Builder(this)
            .setTitle("⚙️ Password & Batch (1-5)")
            .setView(container)
            .setNegativeButton("বাতিল", null)
            .create()

        container.addView(Button(this).apply {
            text = "💾 SAVE PASSWORD & BATCH"
            textSize = 13f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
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
                etPassword.setText(pass)
                etBatchCount.setText(chosenBatch.toString())
                prefs.edit()
                    .putInt(KEY_BATCH_COUNT, chosenBatch)
                    .putString(KEY_SAVED_PASS, pass)
                    .apply()
                mergeExtStorageJson(JSONObject().apply { put("saved_pass", pass) })
                Toast.makeText(this@MetaCreator4Activity, "✅ Password ও Batch ($chosenBatch) সেভ হয়েছে!", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
        })

        dialog.show()
    }

    // ==========================================
    // 🚀 STAGE 1: MULTI-TAB META CREATE (1..5 ISOLATED TABS)
    // ==========================================
    private fun startCreatorBatch() {
        if (creatorBatchRunning || isStartingClear || currentStage != PipelineStage.IDLE) {
            Toast.makeText(this, "কাজ চলছে, অনুগ্রহ করে অপেক্ষা করুন...", Toast.LENGTH_SHORT).show()
            return
        }

        val museCookie = getSavedMuseCookie()
        val testMuseSess = MetaCreator.buildMusePySession(museCookie)
        if (museCookie.length < 15 || testMuseSess == null) {
            Toast.makeText(
                this,
                "অনুগ্রহ করে প্রথমে Muse AI Cookie (hatch_native_auth_csrf সহ) সেট করুন!",
                Toast.LENGTH_LONG
            ).show()
            showSetCookiesDialog()
            return
        }

        val password = etPassword.text.toString().trim().ifEmpty { "MyStrongPass@2026" }
        if (password.length < 6) {
            Toast.makeText(this, "কমপক্ষে ৬ অক্ষরের পাসওয়ার্ড দিন!", Toast.LENGTH_SHORT).show()
            return
        }

        val rawBatch = etBatchCount.text.toString().trim().toIntOrNull()
        if (rawBatch == null || rawBatch < MIN_BATCH || rawBatch > MAX_BATCH) {
            val clamped = (rawBatch ?: MAX_BATCH).coerceIn(MIN_BATCH, MAX_BATCH)
            etBatchCount.setText(clamped.toString())
            Toast.makeText(this, "Batch সংখ্যা Min 1 এবং Max 5 এর মধ্যে দিন!", Toast.LENGTH_SHORT).show()
            return
        }

        prefs.edit()
            .putInt(KEY_BATCH_COUNT, rawBatch)
            .putString(KEY_SAVED_PASS, password)
            .putString(KEY_CREATED_EMAILS, "")
            .apply()

        synchronized(stage1CreatedEmails) { stage1CreatedEmails.clear() }
        synchronized(stage2SuccessEmails) { stage2SuccessEmails.clear() }
        stage3FallbackQueue.clear()

        mergeExtStorageJson(JSONObject().apply {
            put("active_mode", MODE_CREATOR4)
            put("is_running", true)
            put("twofa_running", false)
            put("auto_step", "1")
            put("saved_pass", password)
            put("selected_country", getSelectedPhoneCountryKey())
            put("completed_2fa_numbers", JSONArray())
            put("email_list", JSONArray())
            put("current_email", "")
            put("current_number", "")
            put("current_2fa_phone", "")
            put("captured_secret_key", "")
        })

        if (::final2faCard.isInitialized) {
            final2faCard.visibility = View.GONE
            etFinal2faNumbers.setText("")
            btnCopyFinalNumbers.visibility = View.GONE
            tvFinal2faTitle.text = "✅ Completed 2FA Accounts (0)"
        }

        stopRequested = false
        interruptStage2Workers()
        destroyAllTabSessionsAndProfilesSync()

        currentStage = PipelineStage.STAGE1_CREATE
        creatorBatchRunning = true
        creatorBatchTotal = rawBatch
        creatorCleanupScheduled = false
        focusedTabIndex = -1
        multiProfileFallbackRemaining = 0
        multiProfileFallbackNextIndex = 0
        multiProfileFallbackPassword = password
        isStartingClear = true
        refreshSetupUi()

        setStageIndicator(tvStage1Status, "⚡ Stage 1 ($rawBatch Tabs): 🧹 Preparing isolated tabs...", "#38BDF8")
        setStageIndicator(tvStage2Status, "📩 Stage 2 (Console Muse Login OTP): Waiting for Stage 1...", "#94A3B8")
        setStageIndicator(tvStage3Status, "🔐 Stage 3 (Multi-Tab Muse Login → FK 2FA → Del Mail): Waiting...", "#94A3B8")
        setTicker("🧹 আগের সেশন ক্লিয়ার করে $rawBatch টি আলাদা ট্যাবে Stage 1 (Meta Create + Edit Email) শুরু হচ্ছে...", "#38BDF8")

        // Pre-warm temp mail session in background for Stage 2 OTP polling
        Thread {
            try {
                MetaCreator.ensureFreshTempMailSession(this@MetaCreator4Activity, forceRefresh = false)
            } catch (_: Exception) {
            }
        }.start()

        clearAllLeftoverWebViewDataBeforeStart {
            isStartingClear = false
            if (stopRequested || isFinishing || isDestroyed || !creatorBatchRunning) {
                refreshSetupUi()
                return@clearAllLeftoverWebViewDataBeforeStart
            }
            refreshSetupUi()
            spawnStage1TabGrid(rawBatch, password)
        }
    }

    private fun loadCreator4Script(): String {
        cachedCreator4Script?.let { return it }
        val s = EmbeddedDexScripts.getMetaCreator4Script()
        cachedCreator4Script = s
        return s
    }

    private fun loadStage32faScript(): String {
        cachedStage32faScript?.let { return it }
        val s = EmbeddedDexScripts.getMetaAi2faScript()
        cachedStage32faScript = s
        return s
    }

    private fun renderEmptyWebTabsState() {
        if (!::tabsGridContainer.isInitialized || !::tvEmptyWebTabs.isInitialized) return
        tabsGridContainer.removeAllViews()
        tabsGridContainer.visibility = View.GONE
        tvEmptyWebTabs.visibility = View.VISIBLE
        if (::btnTabWebView.isInitialized) {
            btnTabWebView.text = "🌐 TABS"
        }
    }

    private fun updateMultiTabCountersUi() {
        ui.post {
            val sessions = synchronized(activeTabSessions) { activeTabSessions.toList() }
            if (sessions.isEmpty()) {
                if (::btnTabWebView.isInitialized) {
                    btnTabWebView.text = "🌐 TABS"
                }
                return@post
            }
            val runningCount = sessions.count { it.stageState == TabStageState.RUNNING }
            val readyWaitCount = sessions.count {
                currentStage == PipelineStage.STAGE3_2FA && it.stageState == TabStageState.RUNNING && it.museLoginReady
            }
            val doneCount = sessions.count { it.stageState == TabStageState.DONE }
            val totalCount = creatorBatchTotal.coerceAtLeast(sessions.size)
            val stageLabel = if (currentStage == PipelineStage.STAGE3_2FA) "Stage 3 (2FA)" else "Stage 1 (Create)"

            if (::btnTabWebView.isInitialized) {
                btnTabWebView.text = "🌐 TABS ($runningCount/${sessions.size})"
            }
            val statusTxt = when {
                readyWaitCount > 0 && !fk2faBatchAuthorized ->
                    "🌐 Muse OK ($readyWaitCount Ready) • ▶ START FK 2FA চাপুন"
                runningCount > 0 ->
                    "🌐 $stageLabel • ${sessions.size} Tabs Live • 🔄 $runningCount Active • ✅ $doneCount/$totalCount Done"
                else ->
                    "✅ $stageLabel সব ট্যাব সম্পন্ন ($doneCount/$totalCount)..."
            }
            if (::tvWebStatus.isInitialized) {
                tvWebStatus.text = statusTxt
            }
            if (currentStage == PipelineStage.STAGE1_CREATE) {
                setStageIndicator(
                    tvStage1Status,
                    "⚡ Stage 1 (${sessions.size} Tabs): 🔄 $runningCount Active • ✅ $doneCount/$totalCount Created",
                    if (runningCount > 0) "#38BDF8" else "#4ADE80"
                )
            } else if (currentStage == PipelineStage.STAGE3_2FA) {
                if (readyWaitCount > 0 && !fk2faBatchAuthorized) {
                    setStageIndicator(
                        tvStage3Status,
                        "⏸ Stage 3 Muse Login Done ($readyWaitCount Ready) — ▶ START FK 2FA চাপুন",
                        "#4ADE80"
                    )
                } else {
                    setStageIndicator(
                        tvStage3Status,
                        "🔐 Stage 3 (${sessions.size} Tabs): 🔄 $runningCount Active • ✅ $doneCount/$totalCount 2FA Done",
                        if (runningCount > 0) "#C4B5FD" else "#4ADE80"
                    )
                }
            }
            refreshFk2faStartGateUi()
        }
    }

    private fun applyResponsiveTabScale(session: CreatorTabSession) {
        val container = session.webContainer
        val wv = session.webView ?: return
        val slotW = container.width
        val slotH = container.height
        if (slotW <= 0 || slotH <= 0) return

        val tabCount = synchronized(activeTabSessions) { activeTabSessions.size }.coerceAtLeast(1)
        val isFocused = focusedTabIndex == session.tabIndex
        val targetFocusability = if (isFocused) {
            ViewGroup.FOCUS_AFTER_DESCENDANTS
        } else {
            ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        if (container.descendantFocusability != targetFocusability) {
            container.descendantFocusability = targetFocusability
        }

        val d = resources.displayMetrics.density
        if (isFocused || tabCount <= 1) {
            val lp = wv.layoutParams
            if (lp == null || lp.width != FrameLayout.LayoutParams.MATCH_PARENT || lp.height != FrameLayout.LayoutParams.MATCH_PARENT) {
                wv.layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            }
            if (wv.settings.textZoom != 100) {
                wv.settings.textZoom = 100
            }
            if (wv.pivotX != 0f) wv.pivotX = 0f
            if (wv.pivotY != 0f) wv.pivotY = 0f
            if (kotlin.math.abs(wv.scaleX - 1f) > 0.002f) wv.scaleX = 1f
            if (kotlin.math.abs(wv.scaleY - 1f) > 0.002f) wv.scaleY = 1f
            return
        }

        val targetMinW = 360f * d
        val targetMinH = 640f * d
        val targetTextZoom = 90
        if (wv.settings.textZoom != targetTextZoom) {
            wv.settings.textZoom = targetTextZoom
        }

        val scale = minOf(slotW / targetMinW, slotH / targetMinH, 1f).coerceAtLeast(0.18f)
        val virtualW = kotlin.math.max(slotW, kotlin.math.ceil((slotW / scale).toDouble()).toInt())
        val virtualH = kotlin.math.max(slotH, kotlin.math.ceil((slotH / scale).toDouble()).toInt())

        val lp = wv.layoutParams
        if (lp == null || kotlin.math.abs(lp.width - virtualW) > 6 || kotlin.math.abs(lp.height - virtualH) > 6) {
            wv.layoutParams = FrameLayout.LayoutParams(virtualW, virtualH)
        }
        if (wv.pivotX != 0f) wv.pivotX = 0f
        if (wv.pivotY != 0f) wv.pivotY = 0f
        if (kotlin.math.abs(wv.scaleX - scale) > 0.004f) wv.scaleX = scale
        if (kotlin.math.abs(wv.scaleY - scale) > 0.004f) wv.scaleY = scale
    }

    private fun toggleFocusTab(tabIdx: Int) {
        val sessions = synchronized(activeTabSessions) { activeTabSessions.toList() }
        if (sessions.isEmpty()) {
            focusedTabIndex = -1
            return
        }
        focusedTabIndex = if (focusedTabIndex == tabIdx) -1 else tabIdx

        for (i in 0 until tabsGridContainer.childCount) {
            val row = tabsGridContainer.getChildAt(i) as? LinearLayout ?: continue
            var rowHasFocused = false
            for (j in 0 until row.childCount) {
                val child = row.getChildAt(j)
                val matchingSession = sessions.firstOrNull { it.cardView === child }
                if (matchingSession != null && matchingSession.tabIndex == focusedTabIndex) {
                    rowHasFocused = true
                }
            }
            if (focusedTabIndex >= 0) {
                row.visibility = if (rowHasFocused) View.VISIBLE else View.GONE
                for (j in 0 until row.childCount) {
                    val child = row.getChildAt(j)
                    val matchingSession = sessions.firstOrNull { it.cardView === child }
                    if (matchingSession != null && matchingSession.tabIndex == focusedTabIndex) {
                        child.visibility = View.VISIBLE
                        matchingSession.btnExpand.text = "⊟"
                    } else {
                        child.visibility = View.GONE
                    }
                }
            } else {
                row.visibility = View.VISIBLE
                for (j in 0 until row.childCount) {
                    val child = row.getChildAt(j)
                    child.visibility = View.VISIBLE
                    val matchingSession = sessions.firstOrNull { it.cardView === child }
                    matchingSession?.btnExpand?.text = "⛶"
                }
            }
        }
        ui.post {
            for (s in sessions) {
                applyResponsiveTabScale(s)
            }
        }
    }

    private fun layoutTabCardsGrid(sessionsToShow: List<CreatorTabSession>) {
        if (!::tabsGridContainer.isInitialized || !::tvEmptyWebTabs.isInitialized) return
        val d = resources.displayMetrics.density

        for (s in sessionsToShow) {
            (s.cardView.parent as? ViewGroup)?.removeView(s.cardView)
            s.cardView.visibility = View.VISIBLE
            s.btnExpand.text = "⛶"
        }
        tabsGridContainer.removeAllViews()

        if (sessionsToShow.isEmpty()) {
            renderEmptyWebTabsState()
            return
        }

        tabsGridContainer.visibility = View.VISIBLE
        tvEmptyWebTabs.visibility = View.GONE

        val chunks = if (sessionsToShow.size == 1) {
            listOf(sessionsToShow)
        } else {
            sessionsToShow.chunked(2)
        }

        for ((rowIdx, chunk) in chunks.withIndex()) {
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                ).apply {
                    if (rowIdx < chunks.lastIndex) bottomMargin = (4 * d).toInt()
                }
            }

            for ((colIdx, sess) in chunk.withIndex()) {
                val cardLp = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    1f
                ).apply {
                    if (chunks.first().size == 2 && colIdx == 0) marginEnd = (4 * d).toInt()
                }
                sess.cardView.layoutParams = cardLp
                rowLayout.addView(sess.cardView)
            }

            if (sessionsToShow.size > 1 && chunk.size == 1) {
                rowLayout.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        1f
                    )
                })
            }

            tabsGridContainer.addView(rowLayout)
        }

        tabsGridContainer.post {
            for (s in sessionsToShow) {
                applyResponsiveTabScale(s)
            }
        }
    }

    private fun spawnStage1TabGrid(totalCount: Int, password: String, startTabIndex: Int = 0) {
        if (isFinishing || isDestroyed || stopRequested) return

        val multiProfileSupported = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        val launchCount = if (multiProfileSupported) {
            totalCount
        } else {
            multiProfileFallbackRemaining = (totalCount - 1).coerceAtLeast(0)
            multiProfileFallbackNextIndex = startTabIndex + 1
            multiProfileFallbackPassword = password
            setTicker("⚠️ Multi-Profile অসমর্থিত হওয়ায় ১টি ট্যাবে একের পর এক চলছে...", "#FBBF24")
            1
        }

        threadRowsContainer.removeAllViews()
        threadRowsContainer.visibility = View.VISIBLE

        val createdSessions = mutableListOf<CreatorTabSession>()
        for (offset in 0 until launchCount) {
            val idx = startTabIndex + offset
            val sess = createAndConfigureTabSession(idx, password, presetEmail = "")
            createdSessions.add(sess)
            threadRowsContainer.addView(sess.logRowView)
        }

        synchronized(activeTabSessions) {
            activeTabSessions.clear()
            activeTabSessions.addAll(createdSessions)
        }

        layoutTabCardsGrid(createdSessions)
        switchTab("webview")
        updateMultiTabCountersUi()

        for ((offset, sess) in createdSessions.withIndex()) {
            val wv = sess.webView ?: continue
            val cm = getTabCookieManager(sess)
            val ws = getTabWebStorage(sess)
            val startDelayMs = offset * 650L
            try {
                ws.deleteAllData()
            } catch (_: Exception) {
            }
            try {
                cm.removeSessionCookies(null)
                cm.removeAllCookies {
                    try {
                        cm.flush()
                    } catch (_: Exception) {
                    }
                    ui.postDelayed({
                        if (!stopRequested && creatorBatchRunning && currentStage == PipelineStage.STAGE1_CREATE &&
                            sess.stageState == TabStageState.RUNNING && sess.webView === wv
                        ) {
                            applyResponsiveTabScale(sess)
                            updateTabHeaderStatus(sess, "Meta Signup...", "#38BDF8")
                            sess.lastProgressAtMs = System.currentTimeMillis()
                            wv.loadUrl(META_CREATE_START_URL, buildViaBrowserHeaders())
                            startTabWatchdog(sess)
                        }
                    }, startDelayMs)
                }
            } catch (_: Exception) {
                ui.postDelayed({
                    if (!stopRequested && creatorBatchRunning && currentStage == PipelineStage.STAGE1_CREATE &&
                        sess.stageState == TabStageState.RUNNING && sess.webView === wv
                    ) {
                        applyResponsiveTabScale(sess)
                        updateTabHeaderStatus(sess, "Meta Signup...", "#38BDF8")
                        sess.lastProgressAtMs = System.currentTimeMillis()
                        wv.loadUrl(META_CREATE_START_URL, buildViaBrowserHeaders())
                        startTabWatchdog(sess)
                    }
                }, startDelayMs)
            }
        }
    }

    // ==========================================
    // 📩 STAGE 2: CONSOLE MUSE LOGIN OTP CONFIRM (NO WEBVIEW TABS)
    // ==========================================
    private fun interruptStage2Workers() {
        try {
            activeStage2Thread?.interrupt()
        } catch (_: Exception) {
        }
        activeStage2Thread = null
        try {
            activeStage2Executor?.shutdownNow()
        } catch (_: Exception) {
        }
        activeStage2Executor = null
    }

    private fun runStage2ConsoleMuseOtp(createdEmails: List<String>, password: String) {
        if (stopRequested || isFinishing || isDestroyed) return
        if (createdEmails.isEmpty()) {
            completePipelineEarly("⚠️ Stage 1 এ কোনো অ্যাকাউন্ট তৈরি হয়নি।", "#F87171")
            return
        }

        val museCookie = getSavedMuseCookie()
        val csrf = extractMuseCsrf(museCookie)
        if (museCookie.length < 15 || csrf.isEmpty()) {
            completePipelineEarly("❌ Muse Cookie পাওয়া যায়নি বা অকার্যকর!", "#F87171")
            return
        }

        currentStage = PipelineStage.STAGE2_CONSOLE_OTP
        creatorBatchRunning = true
        switchTab("setup")
        refreshSetupUi()

        val d = resources.displayMetrics.density
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val total = createdEmails.size
        val threadRegions = List(total) { resolveMetaJurisdictionForThread() }
        val rowViews = mutableListOf<TextView>()

        threadRowsContainer.removeAllViews()
        threadRowsContainer.visibility = View.VISIBLE

        for (i in createdEmails.indices) {
            val tv = TextView(this).apply {
                text = "⏳ [${i + 1}/$total • ${threadRegions[i]}] ${createdEmails[i]}\n   ↳ Waiting for Muse OTP..."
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
            }
            rowViews.add(tv)
            threadRowsContainer.addView(tv)
        }

        fun updateConsoleRow(index: Int, icon: String, detail: String, colorHex: String) {
            ui.post {
                if (index in rowViews.indices) {
                    rowViews[index].text = "$icon [${index + 1}/$total • ${threadRegions[index]}] ${createdEmails[index]}\n   ↳ $detail"
                    rowViews[index].setTextColor(Color.parseColor(colorHex))
                }
            }
        }

        val okCounter = AtomicInteger(0)
        val failCounter = AtomicInteger(0)

        fun refreshStage2Header() {
            val ok = okCounter.get()
            val bad = failCounter.get()
            setStageIndicator(
                tvStage2Status,
                "📩 Stage 2 (Console OTP): ✅ $ok/$total Confirmed • ❌ $bad Failed",
                if (ok > 0) "#38BDF8" else "#FBBF24"
            )
        }

        refreshStage2Header()
        setTicker("📩 Stage 2 (Console): $total টি অ্যাকাউন্টে Muse Login OTP কনফার্ম শুরু হচ্ছে...", "#38BDF8")

        val coordinator = Thread {
            var pool: ExecutorService? = null
            try {
                val initSession = MetaCreator.ensureFreshTempMailSession(this@MetaCreator4Activity, forceRefresh = false)
                if (!initSession.ok) {
                    for (i in createdEmails.indices) {
                        failCounter.incrementAndGet()
                        updateConsoleRow(i, "❌", "Temp Mail Error: ${initSession.error}", "#F87171")
                    }
                    refreshStage2Header()
                    ui.post {
                        completePipelineEarly("❌ Temp Mail Error: ${initSession.error}", "#F87171")
                    }
                    return@Thread
                }

                pool = Executors.newFixedThreadPool(total.coerceIn(1, MAX_BATCH))
                activeStage2Executor = pool
                val latch = CountDownLatch(total)

                for (i in createdEmails.indices) {
                    val email = createdEmails[i]
                    val region = threadRegions[i]
                    val num = i + 1

                    pool.execute {
                        try {
                            if (stopRequested) {
                                failCounter.incrementAndGet()
                                updateConsoleRow(i, "⏹", "Stopped", "#94A3B8")
                                return@execute
                            }

                            val sessRes = MetaCreator.ensureFreshTempMailSession(this@MetaCreator4Activity, forceRefresh = false)
                            if (!sessRes.ok) {
                                failCounter.incrementAndGet()
                                updateConsoleRow(i, "❌", "Mail Cookie Failed", "#F87171")
                                return@execute
                            }

                            val sessionCookie = arrayOf(museCookie)
                            val triedCodes = mutableSetOf<String>()

                            updateConsoleRow(i, "📨", "Sending Muse Login OTP ($region)...", "#67E8F9")
                            setTicker("[$num/$total] Sending Muse OTP: $email", "#67E8F9")

                            val sendRes = MetaCreator.museSendOtp(email, region, museCookie, csrf, sessionCookie)
                            if (sendRes != "OK") {
                                failCounter.incrementAndGet()
                                updateConsoleRow(i, "❌", "Send OTP Fail: $sendRes", "#F87171")
                                setTicker("[$num/$total] ❌ Send OTP Fail: $sendRes", "#F87171")
                                return@execute
                            }

                            updateConsoleRow(i, "⏳", "Waiting Login OTP from email...", "#FBBF24")
                            try {
                                Thread.sleep(2500L)
                            } catch (_: InterruptedException) {
                                failCounter.incrementAndGet()
                                updateConsoleRow(i, "⏹", "Interrupted", "#94A3B8")
                                return@execute
                            }

                            var confirmed = false
                            var lastConfirmErr = ""
                            val maxAttempts = 9
                            for (attempt in 1..maxAttempts) {
                                if (stopRequested) break
                                updateConsoleRow(i, "🔎", "Checking Login OTP ($attempt/$maxAttempts)...", "#67E8F9")
                                setTicker("[$num/$total] 📩 Login OTP Check ($attempt/$maxAttempts): $email", "#67E8F9")

                                val mailRes = MetaCreator.fetchMetaLoginOtpFromTempMail(
                                    this@MetaCreator4Activity,
                                    email,
                                    triedCodes
                                )
                                if (mailRes.ok && mailRes.loginOtp.isNotEmpty()) {
                                    val otp = mailRes.loginOtp
                                    triedCodes.add(otp)
                                    updateConsoleRow(i, "🔑", "Confirming Login OTP ($otp)...", "#38BDF8")
                                    setTicker("[$num/$total] 🔑 Confirming OTP $otp...", "#38BDF8")

                                    val confRes = MetaCreator.museConfirmOtp(otp, email, sessionCookie[0], csrf)
                                    if (confRes == "OK") {
                                        confirmed = true
                                        okCounter.incrementAndGet()
                                        synchronized(stage2SuccessEmails) {
                                            if (!stage2SuccessEmails.contains(email)) {
                                                stage2SuccessEmails.add(email)
                                            }
                                        }
                                        updateConsoleRow(i, "✅", "Muse Login OTP Confirmed ($otp)!", "#4ADE80")
                                        setTicker("[$num/$total] ✅ OTP Confirmed: $email", "#4ADE80")
                                        break
                                    } else {
                                        lastConfirmErr = confRes
                                        updateConsoleRow(i, "⚠️", "Confirm ($otp) Retry: $confRes", "#FBBF24")
                                    }
                                }

                                if (attempt < maxAttempts && !stopRequested) {
                                    try {
                                        Thread.sleep(2500L)
                                    } catch (_: InterruptedException) {
                                        break
                                    }
                                }
                            }

                            if (!confirmed && !stopRequested) {
                                failCounter.incrementAndGet()
                                val errTxt = if (lastConfirmErr.isNotEmpty()) "Confirm Fail: $lastConfirmErr" else "No Login OTP (9/9)"
                                updateConsoleRow(i, "❌", errTxt, "#F87171")
                                setTicker("[$num/$total] ❌ $errTxt ($email)", "#F87171")
                            }
                        } catch (e: Exception) {
                            failCounter.incrementAndGet()
                            updateConsoleRow(i, "❌", "Error: ${e.message}", "#F87171")
                        } finally {
                            refreshStage2Header()
                            latch.countDown()
                        }
                    }
                }

                latch.await()

                val confirmedList = synchronized(stage2SuccessEmails) { stage2SuccessEmails.toList() }
                prefs.edit().putString(KEY_CREATED_EMAILS, confirmedList.joinToString("\n")).apply()

                ui.post {
                    updateCompactSummaryButtons()
                    if (stopRequested) {
                        completePipelineEarly("⏹ প্রসেস থামানো হয়েছে।", "#94A3B8")
                    } else if (confirmedList.isEmpty()) {
                        setStageIndicator(
                            tvStage2Status,
                            "📩 Stage 2 (Console OTP): ❌ 0/$total Confirmed (Stop)",
                            "#F87171"
                        )
                        completePipelineEarly("❌ কোনো অ্যাকাউন্টে Muse Login OTP কনফার্ম হয়নি। Muse Cookie চেক করুন।", "#F87171")
                    } else {
                        setStageIndicator(
                            tvStage2Status,
                            "📩 Stage 2 (Console OTP): ✅ ${confirmedList.size}/$total Confirmed!",
                            "#4ADE80"
                        )
                        launchStage3WebView2fa(confirmedList, password)
                    }
                }
            } catch (e: Exception) {
                if (!stopRequested) {
                    ui.post {
                        completePipelineEarly("❌ Stage 2 Error: ${e.message}", "#F87171")
                    }
                }
            } finally {
                try {
                    pool?.shutdownNow()
                } catch (_: Exception) {
                }
                activeStage2Executor = null
                activeStage2Thread = null
            }
        }
        activeStage2Thread = coordinator
        coordinator.start()
    }

    // ==========================================
    // 🔐 STAGE 3: MULTI-TAB MUSE.AI EMAIL+PASS LOGIN → FK 2FA → ADD MOBILE → AUTH APP → DEL MAIL
    // ==========================================
    private fun launchStage3WebView2fa(emails: List<String>, password: String) {
        if (emails.isEmpty() || stopRequested || isFinishing || isDestroyed) {
            completePipelineEarly("⚠️ Stage 3 এর জন্য কোনো কনফার্মড ইমেইল নেই।", "#FBBF24")
            return
        }

        val emailArr = JSONArray()
        emails.forEach { emailArr.put(it) }

        mergeExtStorageJson(JSONObject().apply {
            put("active_mode", MODE_SETUP_2FA)
            put("is_running", false)
            put("twofa_running", true)
            put("auto_step", "1")
            put("saved_pass", password)
            put("email_list", emailArr)
            put("email_index", 0)
            put("current_2fa_phone", "")
            put("captured_secret_key", "")
            put("saved_device_name", "Smart Earning Z")
            put("selected_country", getSelectedPhoneCountryKey())
            put("completed_2fa_numbers", JSONArray())
        })

        destroyAllTabSessionsAndProfilesSync()
        currentStage = PipelineStage.STAGE3_2FA
        fk2faBatchAuthorized = false
        creatorBatchRunning = true
        creatorBatchTotal = emails.size
        creatorCleanupScheduled = false
        focusedTabIndex = -1
        stage3FallbackQueue.clear()
        multiProfileFallbackPassword = password
        isStartingClear = true
        refreshSetupUi()

        val total = emails.size
        setStageIndicator(tvStage3Status, "🔐 Stage 3 ($total Isolated Tabs): 🧹 Preparing muse.ai...", "#C4B5FD")
        setTicker("🧹 কুকি ক্লিয়ার করে $total টি আলাদা ট্যাবে Muse Login (Email+Pass) → FK 2FA → Del Mail শুরু হচ্ছে...", "#C4B5FD")

        clearAllLeftoverWebViewDataBeforeStart {
            isStartingClear = false
            if (stopRequested || isFinishing || isDestroyed || !creatorBatchRunning || currentStage != PipelineStage.STAGE3_2FA) {
                refreshSetupUi()
                return@clearAllLeftoverWebViewDataBeforeStart
            }
            refreshSetupUi()
            spawnStage3TabGrid(emails, password)
        }
    }

    private fun spawnStage3TabGrid(emails: List<String>, password: String, startIndexOffset: Int = 0) {
        if (isFinishing || isDestroyed || stopRequested) return

        val multiProfileSupported = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        val launchEmails = if (multiProfileSupported) {
            emails
        } else {
            stage3FallbackQueue.clear()
            if (emails.size > 1) {
                stage3FallbackQueue.addAll(emails.drop(1))
            }
            setTicker("⚠️ Multi-Profile অসমর্থিত হওয়ায় ১টি ট্যাবে একের পর এক Stage 3 চলছে...", "#FBBF24")
            listOf(emails.first())
        }

        if (startIndexOffset == 0) {
            threadRowsContainer.removeAllViews()
        }
        threadRowsContainer.visibility = View.VISIBLE

        val createdSessions = mutableListOf<CreatorTabSession>()
        for ((idx, mail) in launchEmails.withIndex()) {
            val sess = createAndConfigureTabSession(startIndexOffset + idx, password, presetEmail = mail)
            createdSessions.add(sess)
            threadRowsContainer.addView(sess.logRowView)
        }

        synchronized(activeTabSessions) {
            activeTabSessions.clear()
            activeTabSessions.addAll(createdSessions)
        }

        layoutTabCardsGrid(createdSessions)
        switchTab("webview")
        updateMultiTabCountersUi()

        for ((offset, sess) in createdSessions.withIndex()) {
            val wv = sess.webView ?: continue
            val cm = getTabCookieManager(sess)
            val ws = getTabWebStorage(sess)
            val startDelayMs = offset * 600L
            try {
                ws.deleteAllData()
            } catch (_: Exception) {
            }
            try {
                cm.removeSessionCookies(null)
                cm.removeAllCookies {
                    try {
                        cm.flush()
                    } catch (_: Exception) {
                    }
                    ui.postDelayed({
                        if (!stopRequested && creatorBatchRunning && currentStage == PipelineStage.STAGE3_2FA &&
                            sess.stageState == TabStageState.RUNNING && sess.webView === wv
                        ) {
                            applyResponsiveTabScale(sess)
                            updateTabHeaderStatus(sess, "Muse Login...", "#C4B5FD")
                            sess.lastProgressAtMs = System.currentTimeMillis()
                            wv.loadUrl(MUSE_START_URL, buildViaBrowserHeaders())
                            startTabWatchdog(sess)
                        }
                    }, startDelayMs)
                }
            } catch (_: Exception) {
                ui.postDelayed({
                    if (!stopRequested && creatorBatchRunning && currentStage == PipelineStage.STAGE3_2FA &&
                        sess.stageState == TabStageState.RUNNING && sess.webView === wv
                    ) {
                        applyResponsiveTabScale(sess)
                        updateTabHeaderStatus(sess, "Muse Login...", "#C4B5FD")
                        sess.lastProgressAtMs = System.currentTimeMillis()
                        wv.loadUrl(MUSE_START_URL, buildViaBrowserHeaders())
                        startTabWatchdog(sess)
                    }
                }, startDelayMs)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createAndConfigureTabSession(
        tabIndex: Int,
        password: String,
        presetEmail: String
    ): CreatorTabSession {
        val d = resources.displayMetrics.density
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val profile = createRandomIncognitoProfile(tabIndex)
        val stealthJs = buildIncognitoStealthJs(profile)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_row_item)
            setPadding((2 * d).toInt(), (2 * d).toInt(), (2 * d).toInt(), (2 * d).toInt())
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#161D21"))
            setPadding((6 * d).toInt(), (2 * d).toInt(), (4 * d).toInt(), (2 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (26 * d).toInt()
            )
        }

        val initialLabel = if (presetEmail.isNotEmpty()) {
            "T${tabIndex + 1}•${presetEmail.substringBefore("@").take(10)} • Init"
        } else {
            "T${tabIndex + 1} • Init"
        }
        val tvHeader = TextView(this).apply {
            text = initialLabel
            textSize = 9.5f
            setTextColor(Color.parseColor("#38BDF8"))
            setTypeface(monoFont, Typeface.BOLD)
            isSingleLine = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (4 * d).toInt()
            }
        }
        headerRow.addView(tvHeader)

        val btnExpand = Button(this).apply {
            text = "⛶"
            contentDescription = "Expand Tab ${tabIndex + 1}"
            textSize = 10f
            setTextColor(Color.parseColor("#CBD5E1"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
            stateListAnimator = null
            elevation = 0f
            setPadding(0, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams((26 * d).toInt(), (22 * d).toInt())
        }
        headerRow.addView(btnExpand)
        card.addView(headerRow)

        val webContainer = object : FrameLayout(this) {
            override fun requestChildRectangleOnScreen(
                child: View,
                rectangle: Rect,
                immediate: Boolean
            ): Boolean = false
        }.apply {
            clipChildren = true
            clipToPadding = true
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            setBackgroundColor(Color.parseColor("#0D1214"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val overlayDone = TextView(this).apply {
            visibility = View.GONE
            gravity = Gravity.CENTER
            textSize = 11f
            typeface = sansFont
            setTextColor(Color.parseColor("#34D399"))
            setBackgroundColor(Color.parseColor("#101619"))
            setPadding((8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val logRow = TextView(this).apply {
            text = if (presetEmail.isNotEmpty()) {
                "⏳ [T${tabIndex + 1}] $presetEmail • Starting Muse 2FA..."
            } else {
                "⏳ [T${tabIndex + 1}] Initializing isolated tab..."
            }
            textSize = 10.5f
            typeface = monoFont
            setTextColor(Color.parseColor("#CBD5E1"))
            setBackgroundResource(R.drawable.bg_row_item)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (4 * d).toInt() }
        }

        val wv = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0D1214"))
            overScrollMode = View.OVER_SCROLL_NEVER
            isNestedScrollingEnabled = false
        }
        val session = CreatorTabSession(
            tabIndex = tabIndex,
            password = password,
            incognitoProfile = profile,
            stealthJs = stealthJs,
            cardView = card,
            tvHeader = tvHeader,
            btnExpand = btnExpand,
            webContainer = webContainer,
            overlayStatusView = overlayDone,
            logRowView = logRow
        )
        session.currentEmail = presetEmail
        session.webView = wv

        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                ProfileStore.getInstance().getOrCreateProfile(profile.profileName)
                WebViewCompat.setProfile(wv, profile.profileName)
                session.boundProfileName = profile.profileName
            } catch (_: Throwable) {
                session.boundProfileName = null
            }
        }

        configureWebViewInstance(wv, session)

        wv.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )
        webContainer.addView(wv)
        webContainer.addView(overlayDone)
        webContainer.addOnLayoutChangeListener { v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            val newW = right - left
            val newH = bottom - top
            val oldW = oldRight - oldLeft
            val oldH = oldBottom - oldTop
            if (newW > 0 && newH > 0 && (newW != oldW || newH != oldH)) {
                v.post { applyResponsiveTabScale(session) }
            }
        }
        btnExpand.setOnClickListener { toggleFocusTab(tabIndex) }

        card.addView(webContainer)
        return session
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebViewInstance(wv: WebView, session: CreatorTabSession) {
        val settings = wv.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = false
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = false
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.textZoom = 90
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.setSupportMultipleWindows(false)
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.mediaPlaybackRequiresUserGesture = true
        settings.setGeolocationEnabled(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            settings.offscreenPreRaster = true
        }
        wv.isHorizontalScrollBarEnabled = false
        wv.isVerticalScrollBarEnabled = false
        @Suppress("DEPRECATION")
        settings.saveFormData = false
        @Suppress("DEPRECATION")
        settings.setSavePassword(false)
        settings.userAgentString = CHROME_UA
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
                WebViewCompat.addDocumentStartJavaScript(wv, session.stealthJs, setOf("*"))
            } catch (_: Throwable) {
            }
        }

        val tabCm = getTabCookieManager(session)
        tabCm.setAcceptCookie(true)
        tabCm.setAcceptThirdPartyCookies(wv, true)

        wv.addJavascriptInterface(TabCreator4Bridge(session), "AndroidMetaAiBridge")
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
                if (lower.contains("muse.ai") || lower.contains("meta.com") || lower.contains("meta.ai") || lower.contains("facebook.com")) {
                    view?.evaluateJavascript(session.stealthJs, null)
                }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                val lower = url.lowercase()
                if (lower.startsWith("http://") || lower.startsWith("https://") || lower == "about:blank") {
                    return false
                }
                return true
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (url.isNullOrBlank()) return
                val lower = url.lowercase()
                if (!stopRequested && session.stageState == TabStageState.RUNNING && creatorBatchRunning) {
                    if (lower.contains("muse.ai") || lower.contains("meta.com") || lower.contains("meta.ai") || lower.contains("facebook.com")) {
                        view?.evaluateJavascript(session.stealthJs, null)
                        injectActiveStageScriptIntoTab(session)
                    }
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url.isNullOrBlank()) return
                val lower = url.lowercase()
                if (!stopRequested && session.stageState == TabStageState.RUNNING && creatorBatchRunning) {
                    if (lower.contains("google.com/url")) {
                        view?.evaluateJavascript(
                            "(function(){try{var a=document.querySelector('a[href*=\"meta.ai\"],a[href*=\"meta.com\"]');if(a&&a.href){location.replace(a.href);return;}var all=document.querySelectorAll('a[href^=\"http\"]');for(var i=0;i<all.length;i++){var h=all[i].href||'';if(h.indexOf('google.')===-1){location.replace(h);return;}}}catch(e){}})();",
                            null
                        )
                    } else if (lower.contains("muse.ai") || lower.contains("meta.com") || lower.contains("meta.ai") || lower.contains("facebook.com")) {
                        session.mainFrameRetryCount = 0
                        session.lastProgressAtMs = System.currentTimeMillis()
                        view?.evaluateJavascript(session.stealthJs, null)
                        injectActiveStageScriptIntoTab(session)
                    }
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true && !stopRequested && creatorBatchRunning && session.stageState == TabStageState.RUNNING) {
                    val failUrl = request.url?.toString()
                    if (!failUrl.isNullOrBlank() && session.mainFrameRetryCount < 4) {
                        session.mainFrameRetryCount++
                        updateTabHeaderStatus(session, "↻ Net Retry ${session.mainFrameRetryCount}", "#FBBF24")
                        ui.postDelayed({
                            if (!stopRequested && creatorBatchRunning && session.stageState == TabStageState.RUNNING && session.webView === view) {
                                view?.loadUrl(failUrl, buildViaBrowserHeaders())
                            }
                        }, 2200L)
                    }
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

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                if (session.webView === view) {
                    ui.post {
                        if (!isFinishing && !isDestroyed && session.stageState == TabStageState.RUNNING) {
                            synchronized(session.lock) {
                                session.stageState = TabStageState.SKIPPED
                            }
                            handleSingleTabFinished(session, isDone = false, detailLine = "⚠️ SKIPPED\nRenderer Reset")
                        }
                    }
                    return true
                }
                return super.onRenderProcessGone(view, detail)
            }
        }
    }

    private fun getTabCookieManager(session: CreatorTabSession): CookieManager {
        val wv = session.webView
        if (wv != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                return WebViewCompat.getProfile(wv).cookieManager
            } catch (_: Throwable) {
            }
        }
        return CookieManager.getInstance()
    }

    private fun getTabWebStorage(session: CreatorTabSession): WebStorage {
        val wv = session.webView
        if (wv != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                return WebViewCompat.getProfile(wv).webStorage
            } catch (_: Throwable) {
            }
        }
        return WebStorage.getInstance()
    }

    private fun injectActiveStageScriptIntoTab(session: CreatorTabSession) {
        val wv = session.webView ?: return
        try {
            val script = when (currentStage) {
                PipelineStage.STAGE1_CREATE -> loadCreator4Script()
                PipelineStage.STAGE3_2FA -> loadStage32faScript()
                else -> return
            }
            wv.evaluateJavascript(script, null)
        } catch (_: Exception) {
            updateTabHeaderStatus(session, "❌ Script Err", "#F87171")
        }
    }

    private fun startTabWatchdog(session: CreatorTabSession) {
        if (session.watchdogActive) return
        session.watchdogActive = true
        session.lastProgressAtMs = System.currentTimeMillis()
        session.watchdogRecoveryCount = 0

        lateinit var tick: Runnable
        tick = Runnable {
            val wv = session.webView
            val stageSnapshot = currentStage
            if (stopRequested || !creatorBatchRunning || isFinishing || isDestroyed ||
                (stageSnapshot != PipelineStage.STAGE1_CREATE && stageSnapshot != PipelineStage.STAGE3_2FA) ||
                session.stageState != TabStageState.RUNNING || wv == null
            ) {
                session.watchdogActive = false
                return@Runnable
            }

            val curUrl = wv.url.orEmpty().lowercase()
            if (curUrl.contains("muse.ai") || curUrl.contains("meta.com") || curUrl.contains("meta.ai") || curUrl.contains("facebook.com")) {
                val guardFlag = if (stageSnapshot == PipelineStage.STAGE3_2FA) {
                    "window.__metaAi2faExtInjected===true"
                } else {
                    "window.__metaCreator4ExtInjected===true"
                }
                try {
                    wv.evaluateJavascript("(function(){return $guardFlag?'1':'0';})();") { res ->
                        if (!stopRequested && creatorBatchRunning && currentStage == stageSnapshot &&
                            session.stageState == TabStageState.RUNNING && session.webView === wv
                        ) {
                            val clean = res?.replace("\"", "")?.trim()
                            if (clean != "1") {
                                wv.evaluateJavascript(session.stealthJs, null)
                                injectActiveStageScriptIntoTab(session)
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }

            if (stageSnapshot == PipelineStage.STAGE3_2FA && session.museLoginReady && !fk2faBatchAuthorized) {
                session.lastProgressAtMs = System.currentTimeMillis()
                session.watchdogRecoveryCount = 0
                ui.postDelayed(tick, 4000L)
                return@Runnable
            }

            val idleMs = System.currentTimeMillis() - session.lastProgressAtMs
            val maxIdleMs = if (stageSnapshot == PipelineStage.STAGE1_CREATE) 30_000L else 28_000L
            if (idleMs > maxIdleMs) {
                if (session.watchdogRecoveryCount >= 3) {
                    session.watchdogActive = false
                    synchronized(session.lock) {
                        if (session.stageState != TabStageState.RUNNING) return@Runnable
                        session.stageState = TabStageState.SKIPPED
                    }
                    handleSingleTabFinished(session, isDone = false, detailLine = "⚠️ SKIPPED\nTimeout / Stuck")
                    return@Runnable
                }
                session.watchdogRecoveryCount++
                session.lastProgressAtMs = System.currentTimeMillis()
                val stepNum = session.autoStep.toDoubleOrNull()?.toInt() ?: 1
                updateTabHeaderStatus(session, "↻ Recover S$stepNum...", "#FBBF24")
                if (stageSnapshot == PipelineStage.STAGE1_CREATE) {
                    if (curUrl.isBlank() || curUrl == "about:blank") {
                        wv.loadUrl(META_CREATE_START_URL, buildViaBrowserHeaders())
                    } else {
                        wv.reload()
                    }
                } else {
                    when {
                        stepNum in 1..4 -> {
                            if (curUrl.isBlank() || curUrl == "about:blank") {
                                wv.loadUrl(MUSE_START_URL, buildViaBrowserHeaders())
                            } else {
                                wv.reload()
                            }
                        }
                        stepNum == 5 && !fk2faBatchAuthorized -> {
                            if (curUrl.isBlank() || curUrl == "about:blank") {
                                wv.loadUrl(MUSE_START_URL, buildViaBrowserHeaders())
                            } else {
                                wv.reload()
                            }
                        }
                        stepNum in 5..8 || stepNum == 12 -> {
                            wv.loadUrl(TWO_FACTOR_URL, buildViaBrowserHeaders())
                        }
                        stepNum in 9..11 || stepNum in 13..16 -> {
                            wv.loadUrl(CONTACT_POINTS_URL, buildViaBrowserHeaders())
                        }
                        else -> wv.reload()
                    }
                }
            }

            ui.postDelayed(tick, 4000L)
        }
        ui.postDelayed(tick, 4500L)
    }

    private fun updateTabHeaderStatus(session: CreatorTabSession, label: String, colorHex: String) {
        val idLabel = when {
            session.currentEmail.isNotEmpty() -> session.currentEmail.substringBefore("@").take(10)
            session.currentNumber.isNotEmpty() -> session.currentNumber.takeLast(8)
            else -> "Meta"
        }
        session.lastStatusText = label
        ui.post {
            session.tvHeader.text = "T${session.tabIndex + 1}•$idLabel • $label"
            session.tvHeader.setTextColor(Color.parseColor(colorHex))
            session.logRowView.text = "• [T${session.tabIndex + 1}•$idLabel] $label"
            session.logRowView.setTextColor(Color.parseColor(colorHex))
        }
    }

    private fun reloadAllActiveTabs() {
        val sessions = synchronized(activeTabSessions) { activeTabSessions.toList() }
        if (sessions.isEmpty()) {
            Toast.makeText(this, "রিলোড করার মতো অ্যাক্টিভ ট্যাব নেই!", Toast.LENGTH_SHORT).show()
            return
        }
        val fallbackUrl = if (currentStage == PipelineStage.STAGE3_2FA) MUSE_START_URL else META_CREATE_START_URL
        var reloaded = 0
        for (s in sessions) {
            if (s.stageState == TabStageState.RUNNING) {
                val wv = s.webView
                if (wv != null) {
                    val cur = wv.url
                    if (cur.isNullOrBlank() || cur == "about:blank") {
                        wv.loadUrl(fallbackUrl, buildViaBrowserHeaders())
                    } else {
                        wv.reload()
                    }
                    reloaded++
                }
            }
        }
        if (reloaded > 0) {
            setTicker("↻ $reloaded টি অ্যাক্টিভ ট্যাব রিলোড করা হয়েছে।", "#67E8F9")
        }
    }

    private fun stopAllProcesses() {
        stopRequested = true
        creatorBatchRunning = false
        fk2faBatchAuthorized = false
        creatorCleanupScheduled = false
        currentStage = PipelineStage.IDLE
        multiProfileFallbackRemaining = 0
        stage3FallbackQueue.clear()
        interruptStage2Workers()
        destroyAllTabSessionsAndProfilesSync()

        mergeExtStorageJson(JSONObject().apply {
            put("active_mode", MODE_IDLE)
            put("is_running", false)
            put("twofa_running", false)
            put("auto_step", "1")
        })
        setTicker("⏹ সব প্রসেস ও ট্যাব থামানো হয়েছে।", "#94A3B8")
        refreshSetupUi()
    }

    private fun setStageIndicator(view: TextView, text: String, colorHex: String) {
        ui.post {
            view.text = text
            view.setTextColor(Color.parseColor(colorHex))
        }
    }

    private fun releaseSessionCreateSlotIfHeld(session: CreatorTabSession) {
        val shouldRelease = synchronized(session.lock) {
            if (session.heldCreateSlot) {
                session.heldCreateSlot = false
                true
            } else {
                false
            }
        }
        if (shouldRelease) {
            MetaCreateRateGuard.releaseCreateSlot(this)
        }
    }

    private fun destroySingleTabWebViewAndProfile(session: CreatorTabSession) {
        releaseSessionCreateSlotIfHeld(session)
        val wv = session.webView
        val profileName = session.boundProfileName
        session.webView = null
        session.boundProfileName = null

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
                    expireRemainingMetaCookies(it)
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
                session.webContainer.removeView(wv)
                wv.destroy()
            } catch (_: Exception) {
            }
        }

        if (profileName != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            ui.postDelayed({
                try {
                    val store = ProfileStore.getInstance()
                    store.getProfile(profileName)?.let { prof ->
                        prof.webStorage.deleteAllData()
                        prof.cookieManager.removeSessionCookies(null)
                        prof.cookieManager.removeAllCookies(null)
                        prof.cookieManager.flush()
                    }
                    store.deleteProfile(profileName)
                } catch (_: Throwable) {
                }
            }, 150L)
        }
    }

    private fun destroyAllTabSessionsAndProfilesSync() {
        val sessions = synchronized(activeTabSessions) {
            val copy = activeTabSessions.toList()
            activeTabSessions.clear()
            copy
        }
        focusedTabIndex = -1
        for (sess in sessions) {
            destroySingleTabWebViewAndProfile(sess)
        }
        if (::tabsGridContainer.isInitialized) {
            ui.post { renderEmptyWebTabsState() }
        }
        deleteAllIncog4Profiles()
        clearWebViewCacheDirsOnly(emptySet())
    }

    private fun expireRemainingMetaCookies(cm: CookieManager) {
        val urlsAndDomains = listOf(
            SecureApiVault.museHomeUrl() to ".muse.ai",
            SecureApiVault.authMetaOrigin() to ".meta.com",
            SecureApiVault.metaCom() to ".meta.com",
            SecureApiVault.metaAccountsCenter() to ".meta.com",
            SecureApiVault.metaAiWww() to ".meta.ai",
            SecureApiVault.metaAi() to ".meta.ai",
            SecureApiVault.metaAiAuth() to ".meta.ai",
            SecureApiVault.fbMOrigin() to ".facebook.com",
            SecureApiVault.fbWwwOrigin() to ".facebook.com",
            SecureApiVault.fbCom() to ".facebook.com"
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

    private fun clearWebViewCacheDirsOnly(keepProfileNames: Set<String> = emptySet()) {
        try {
            val cacheDirs = listOfNotNull(applicationContext.cacheDir, applicationContext.codeCacheDir)
            val targetNames = listOf("webview", "chromium", "http-cache", "gpu")
            for (root in cacheDirs) {
                root.listFiles()?.forEach { child ->
                    val lower = child.name.lowercase(Locale.US)
                    if (targetNames.any { lower.contains(it) }) {
                        try {
                            child.deleteRecursively()
                        } catch (_: Exception) {
                        }
                    }
                }
            }

            val dataRoot = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                applicationContext.dataDir
            } else {
                applicationContext.filesDir.parentFile
            }
            val appWebViewDir = if (dataRoot != null) File(dataRoot, "app_webview") else null
            if (appWebViewDir != null && appWebViewDir.exists()) {
                val trackTargets = setOf(
                    "cache", "code cache", "gpucache", "service worker", "shared dictionary",
                    "blob_storage", "indexeddb", "local storage", "session storage",
                    "network persistent state", "transportsecurity", "quotamanager",
                    "quotamanager-journal", "sharedstorage", "topics", "attributionreporting",
                    "trust tokens", "webstorage", "databases", "history", "visited links",
                    "top sites", "web data", "login data", "autofillstrikedatabase"
                )
                appWebViewDir.listFiles()?.forEach { child ->
                    val lower = child.name.lowercase(Locale.US)
                    if (lower.contains("incog4_") && keepProfileNames.none { child.name.contains(it) }) {
                        try {
                            child.deleteRecursively()
                        } catch (_: Exception) {
                        }
                    } else if (lower == "default" && child.isDirectory) {
                        child.listFiles()?.forEach { sub ->
                            if (trackTargets.contains(sub.name.lowercase(Locale.US))) {
                                try {
                                    sub.deleteRecursively()
                                } catch (_: Exception) {
                                }
                            }
                        }
                    } else if (trackTargets.contains(lower)) {
                        try {
                            child.deleteRecursively()
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun deleteAllIncog4Profiles() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
        try {
            val store = ProfileStore.getInstance()
            val names = try {
                store.allProfileNames.toList()
            } catch (_: Throwable) {
                emptyList()
            }
            for (name in names) {
                if (name.startsWith("incog4_")) {
                    try {
                        store.getProfile(name)?.let { prof ->
                            prof.webStorage.deleteAllData()
                            prof.cookieManager.removeSessionCookies(null)
                            prof.cookieManager.removeAllCookies(null)
                            prof.cookieManager.flush()
                        }
                    } catch (_: Throwable) {
                    }
                    try {
                        store.deleteProfile(name)
                    } catch (_: Throwable) {
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun clearAllLeftoverWebViewDataBeforeStart(onComplete: () -> Unit) {
        ui.post {
            if (isFinishing || isDestroyed) return@post
            if (::tvWebStatus.isInitialized) {
                tvWebStatus.text = "🧹 Cleaning previous cookies & profiles..."
            }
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
                expireRemainingMetaCookies(defaultCm)
                defaultCm.flush()
                deleteAllIncog4Profiles()
                clearWebViewCacheDirsOnly(emptySet())
                ui.postDelayed({
                    if (!isFinishing && !isDestroyed) {
                        onComplete()
                    }
                }, 260L)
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
            prefs.edit().putString(KEY_STORAGE_JSON, current.toString()).commit()
        }
        ui.post { refreshSetupUi() }
    }

    private fun refreshSetupUi() {
        if (!::tvStage1Status.isInitialized) return
        val state = readExtStorageJson()
        val activeSessionsCopy = synchronized(activeTabSessions) { activeTabSessions.toList() }
        val anyRunning = creatorBatchRunning || currentStage != PipelineStage.IDLE

        val doneTabs = activeSessionsCopy.count { it.stageState == TabStageState.DONE }
        val numbersArr = state.optJSONArray("completed_2fa_numbers") ?: JSONArray()
        val finalNumbers = mutableListOf<String>()
        for (i in 0 until numbersArr.length()) {
            val n = numbersArr.optString(i, "").trim()
            if (n.isNotEmpty()) finalNumbers.add(n)
        }

        btnStopCreator.visibility = if (anyRunning) View.VISIBLE else View.GONE
        btnStartCreator.isEnabled = !anyRunning && !isStartingClear
        btnStartCreator.alpha = if (btnStartCreator.isEnabled) 1f else 0.55f
        updateCompactSummaryButtons()

        if (currentStage == PipelineStage.STAGE3_2FA && creatorBatchRunning) {
            val runningTabs = activeSessionsCopy.count { it.stageState == TabStageState.RUNNING }
            tvStage3Status.text = "🔐 Stage 3 (${activeSessionsCopy.size} Tabs): 🔄 $runningTabs Active • ✅ ${maxOf(doneTabs, finalNumbers.size)}/$creatorBatchTotal"
            tvStage3Status.setTextColor(Color.parseColor("#C4B5FD"))
        } else if (currentStage == PipelineStage.IDLE && finalNumbers.isNotEmpty()) {
            tvStage3Status.text = "🔐 Stage 3 (Multi-Tab 2FA): ✅ ${finalNumbers.size} Complete!"
            tvStage3Status.setTextColor(Color.parseColor("#4ADE80"))
        }

        if (finalNumbers.isNotEmpty()) {
            final2faCard.visibility = View.VISIBLE
            tvFinal2faTitle.text = if (anyRunning) {
                "⚡ Real-Time Saved (Number\tPass\t2FA: ${finalNumbers.size})..."
            } else {
                "✅ Completed 2FA Accounts (${finalNumbers.size})"
            }
            etFinal2faNumbers.setText(finalNumbers.joinToString("\n"))
            btnCopyFinalNumbers.visibility = View.VISIBLE
            btnCopyFinalNumbers.text = "📋 COPY ALL ACCOUNTS (${finalNumbers.size})"
        } else {
            final2faCard.visibility = View.GONE
            etFinal2faNumbers.setText("")
            btnCopyFinalNumbers.visibility = View.GONE
        }
        refreshFk2faStartGateUi()
    }

    private fun refreshFk2faStartGateUi() {
        val sessions = synchronized(activeTabSessions) { activeTabSessions.toList() }
        val readyCount = sessions.count { it.stageState == TabStageState.RUNNING && it.museLoginReady }
        val showGate = creatorBatchRunning && currentStage == PipelineStage.STAGE3_2FA &&
            !stopRequested && !fk2faBatchAuthorized && readyCount > 0
        val label = "▶ START FK 2FA ($readyCount Ready)"
        if (::btnStartFk2faControl.isInitialized) {
            btnStartFk2faControl.visibility = if (showGate) View.VISIBLE else View.GONE
            btnStartFk2faControl.text = label
        }
        if (::btnStartFk2faWeb.isInitialized) {
            btnStartFk2faWeb.visibility = if (showGate) View.VISIBLE else View.GONE
            btnStartFk2faWeb.text = label
        }
    }

    private fun startFk2faAfterMuseLogin() {
        if (!creatorBatchRunning || currentStage != PipelineStage.STAGE3_2FA || stopRequested || isFinishing || isDestroyed) return
        fk2faBatchAuthorized = true
        refreshFk2faStartGateUi()

        val sessions = synchronized(activeTabSessions) { activeTabSessions.toList() }
        var startedCount = 0
        for (s in sessions) {
            if (s.stageState == TabStageState.RUNNING) {
                val isReady: Boolean
                synchronized(s.lock) {
                    isReady = s.museLoginReady || s.autoStep == "5.5"
                    s.lastProgressAtMs = System.currentTimeMillis()
                    s.watchdogRecoveryCount = 0
                    if (isReady) {
                        s.autoStep = "6"
                    }
                }
                if (isReady) {
                    startedCount++
                    updateTabHeaderStatus(s, "🔐 FK 2FA Starting...", "#C4B5FD")
                    s.webView?.loadUrl(TWO_FACTOR_URL, buildViaBrowserHeaders())
                }
            }
        }
        setTicker(
            "🚀 START FK 2FA ক্লিক হয়েছে ($startedCount ট্যাব) — এখন FK 2FA → Number → Key → Del Mail চলবে!",
            "#C4B5FD"
        )
        updateMultiTabCountersUi()
    }

    private fun setTicker(msg: String, colorHex: String) {
        ui.post {
            if (::tvStatusTicker.isInitialized) {
                tvStatusTicker.text = msg
                tvStatusTicker.setTextColor(Color.parseColor(colorHex))
            }
            if (::tvWebStatus.isInitialized && synchronized(activeTabSessions) { activeTabSessions.isEmpty() }) {
                tvWebStatus.text = msg
            }
        }
    }

    private fun copyTextToClipboard(label: String, text: String, toastMsg: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(this, toastMsg, Toast.LENGTH_SHORT).show()
    }

    // ==========================================
    // 🌉 UNIFIED PER-TAB BRIDGE (STAGE 1 CREATE + ACCESS DENIED RETRY & STAGE 3 2FA)
    // ==========================================
    private inner class TabCreator4Bridge(private val session: CreatorTabSession) {

        @JavascriptInterface
        fun storageGet(): String {
            synchronized(session.lock) {
                val active = !stopRequested && creatorBatchRunning && session.stageState == TabStageState.RUNNING
                return if (currentStage == PipelineStage.STAGE3_2FA) {
                    JSONObject().apply {
                        put("active_mode", if (active) MODE_SETUP_2FA else MODE_IDLE)
                        put("twofa_running", active)
                        put("fk2fa_authorized", fk2faBatchAuthorized)
                        put("auto_step", session.autoStep)
                        put("saved_pass", session.password)
                        put("email_list", JSONArray().put(session.currentEmail))
                        put("email_index", 0)
                        put("current_2fa_phone", session.current2faPhone)
                        put("captured_secret_key", session.capturedSecretKey)
                        put("saved_device_name", "Smart Earning Z")
                        put("selected_country", getSelectedPhoneCountryKey())
                    }.toString()
                } else {
                    val stage1Active = active && currentStage == PipelineStage.STAGE1_CREATE
                    JSONObject().apply {
                        put("active_mode", if (stage1Active) MODE_CREATOR4 else MODE_IDLE)
                        put("is_running", stage1Active)
                        put("auto_step", session.autoStep)
                        put("saved_pass", session.password)
                        put("current_email", session.currentEmail)
                        put("current_number", session.currentNumber)
                        put("current_2fa_phone", session.current2faPhone)
                        put("captured_secret_key", session.capturedSecretKey)
                        put("saved_device_name", "Smart Earning Z")
                        put("selected_country", getSelectedPhoneCountryKey())
                    }.toString()
                }
            }
        }

        @JavascriptInterface
        fun storageSet(jsonStr: String) {
            try {
                val obj = JSONObject(jsonStr)
                synchronized(session.lock) {
                    if (obj.has("auto_step")) {
                        val nextStep = obj.optString("auto_step", session.autoStep)
                        if (nextStep != session.autoStep) {
                            session.lastProgressAtMs = System.currentTimeMillis()
                            session.watchdogRecoveryCount = 0
                        }
                        session.autoStep = nextStep
                    }
                    if (obj.has("current_email")) {
                        session.currentEmail = obj.optString("current_email", "")
                        session.lastProgressAtMs = System.currentTimeMillis()
                    }
                    if (obj.has("current_number")) {
                        session.currentNumber = obj.optString("current_number", "")
                        session.lastProgressAtMs = System.currentTimeMillis()
                    }
                    if (obj.has("current_2fa_phone")) {
                        session.current2faPhone = obj.optString("current_2fa_phone", "")
                        session.lastProgressAtMs = System.currentTimeMillis()
                    }
                    if (obj.has("captured_secret_key")) {
                        session.capturedSecretKey = obj.optString("captured_secret_key", "")
                        if (session.capturedSecretKey.isNotEmpty()) {
                            session.lastProgressAtMs = System.currentTimeMillis()
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        @JavascriptInterface
        fun storageRemove(keysJsonStr: String) {
            try {
                val arr = JSONArray(keysJsonStr)
                synchronized(session.lock) {
                    for (i in 0 until arr.length()) {
                        when (arr.optString(i, "")) {
                            "auto_step" -> session.autoStep = "1"
                            "current_email" -> if (currentStage == PipelineStage.STAGE1_CREATE) session.currentEmail = ""
                            "current_number" -> session.currentNumber = ""
                            "current_2fa_phone" -> session.current2faPhone = ""
                            "captured_secret_key" -> session.capturedSecretKey = ""
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        @JavascriptInterface
        fun navigate2fa() {
            ui.post {
                if (!stopRequested && creatorBatchRunning && session.stageState == TabStageState.RUNNING) {
                    if (!fk2faBatchAuthorized) {
                        synchronized(session.lock) {
                            session.museLoginReady = true
                            session.autoStep = "5.5"
                            session.lastProgressAtMs = System.currentTimeMillis()
                        }
                        refreshFk2faStartGateUi()
                    } else {
                        session.webView?.loadUrl(TWO_FACTOR_URL, buildViaBrowserHeaders())
                    }
                }
            }
        }

        @JavascriptInterface
        fun navigateContactPoints() {
            ui.post {
                if (!stopRequested && creatorBatchRunning && session.stageState == TabStageState.RUNNING) {
                    session.webView?.loadUrl(CONTACT_POINTS_URL, buildViaBrowserHeaders())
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
        fun generateTempEmail(): String {
            if (currentStage == PipelineStage.STAGE1_CREATE && !ensureStage1CreateSlotOrDeny()) {
                return ""
            }
            return MetaCreator.createTempMailAccount()?.email.orEmpty()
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

        private fun ensureStage1CreateSlotOrDeny(): Boolean {
            if (currentStage != PipelineStage.STAGE1_CREATE) return true
            val alreadyHeldOrInactive = synchronized(session.lock) {
                when {
                    session.stageState != TabStageState.RUNNING -> return false
                    session.heldCreateSlot -> true
                    else -> false
                }
            }
            if (alreadyHeldOrInactive) return true
            if (MetaCreateRateGuard.tryAcquireCreateSlot(this@MetaCreator4Activity)) {
                synchronized(session.lock) {
                    session.heldCreateSlot = true
                }
                return true
            }
            synchronized(session.lock) {
                if (session.stageState != TabStageState.RUNNING) return false
                session.stageState = TabStageState.REMOVED
            }
            ui.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    removeTabAndRelayoutGrid(
                        session,
                        "❌ T${session.tabIndex + 1} ${MetaCreateRateGuard.authenticDeniedMessage()} — Tab Removed!"
                    )
                }
            }, 850L)
            return false
        }

        // --- Stage 1 Callbacks ---
        @JavascriptInterface
        fun onStepStatus(stepNum: Int, msg: String) {
            if (currentStage == PipelineStage.STAGE1_CREATE && stepNum >= 2 && !ensureStage1CreateSlotOrDeny()) {
                return
            }
            session.lastProgressAtMs = System.currentTimeMillis()
            session.watchdogRecoveryCount = 0
            val clean = msg.replace(Regex("^\\[\\d+/\\d+\\]\\s*"), "").trim()
            updateTabHeaderStatus(session, "S$stepNum • $clean", "#38BDF8")
            setTicker("[T${session.tabIndex + 1}] $clean", "#38BDF8")
        }

        @JavascriptInterface
        fun registerAccessDeniedAttempt(): Int {
            if (stopRequested || !creatorBatchRunning || isFinishing || isDestroyed) return -1
            val now = System.currentTimeMillis()
            val retryNum: Int
            synchronized(session.lock) {
                if (session.stageState != TabStageState.RUNNING) return -1
                if ((now - session.lastAccessDeniedHandledMs) < 2200L) {
                    return if (session.accessDeniedRetries > MAX_ACCESS_DENIED_RETRIES) -1 else session.accessDeniedRetries
                }
                session.lastAccessDeniedHandledMs = now
                session.accessDeniedRetries++
                retryNum = session.accessDeniedRetries
                session.lastProgressAtMs = now
            }

            if (retryNum <= MAX_ACCESS_DENIED_RETRIES) {
                ui.post {
                    updateTabHeaderStatus(session, "⚠️ Denied Retry $retryNum/$MAX_ACCESS_DENIED_RETRIES", "#FBBF24")
                    setTicker(
                        "⚠️ [T${session.tabIndex + 1}] Access Denied — Close করে Confirm Retry ($retryNum/$MAX_ACCESS_DENIED_RETRIES) চলছে...",
                        "#FBBF24"
                    )
                }
                return retryNum
            } else {
                synchronized(session.lock) {
                    if (session.stageState == TabStageState.RUNNING) {
                        session.stageState = TabStageState.REMOVED
                    }
                }
                ui.post {
                    removeTabAndRelayoutGrid(
                        session,
                        "❌ T${session.tabIndex + 1} Access Denied (3x Retry Failed) — Tab Removed!"
                    )
                }
                return -1
            }
        }

        @JavascriptInterface
        fun retryTabFromAccessDenied() {
            ui.post {
                if (stopRequested || !creatorBatchRunning || isFinishing || isDestroyed) return@post
                val stateSnapshot: TabStageState
                val retries: Int
                synchronized(session.lock) {
                    stateSnapshot = session.stageState
                    retries = session.accessDeniedRetries
                }
                if (stateSnapshot != TabStageState.RUNNING) return@post
                if (retries <= MAX_ACCESS_DENIED_RETRIES) {
                    retryTabFromStartAfterAccessDenied(session)
                } else {
                    synchronized(session.lock) {
                        session.stageState = TabStageState.REMOVED
                    }
                    removeTabAndRelayoutGrid(
                        session,
                        "❌ T${session.tabIndex + 1} Access Denied (3x Retry Failed) — Tab Removed!"
                    )
                }
            }
        }

        @JavascriptInterface
        fun onAccessDeniedDetected() {
            val res = registerAccessDeniedAttempt()
            if (res > 0) {
                retryTabFromAccessDenied()
            }
        }

        @JavascriptInterface
        fun skipAccountAndNext(reason: String) {
            ui.post {
                if (stopRequested || isFinishing || isDestroyed) return@post
                synchronized(session.lock) {
                    if (session.stageState != TabStageState.RUNNING) return@post
                    session.stageState = TabStageState.SKIPPED
                }
                handleSingleTabFinished(session, isDone = false, detailLine = "⚠️ SKIPPED\n$reason")
            }
        }

        @JavascriptInterface
        fun onCreateAccountDone(rawEmail: String) {
            ui.post {
                if (stopRequested || isFinishing || isDestroyed || currentStage != PipelineStage.STAGE1_CREATE) return@post
                synchronized(session.lock) {
                    if (session.stageState != TabStageState.RUNNING) return@post
                    session.stageState = TabStageState.DONE
                }
                val finalEmail = rawEmail.trim().ifEmpty { session.currentEmail.trim() }
                if (finalEmail.isNotEmpty()) {
                    val wasHeld = synchronized(session.lock) {
                        val h = session.heldCreateSlot
                        session.heldCreateSlot = false
                        h
                    }
                    if (wasHeld || MetaCreateRateGuard.tryAcquireCreateSlot(this@MetaCreator4Activity)) {
                        MetaCreateRateGuard.commitCreateSlot(this@MetaCreator4Activity)
                    }
                    synchronized(stage1CreatedEmails) {
                        if (!stage1CreatedEmails.contains(finalEmail)) {
                            stage1CreatedEmails.add(finalEmail)
                        }
                        prefs.edit().putString(KEY_CREATED_EMAILS, stage1CreatedEmails.joinToString("\n")).apply()
                    }
                    updateCompactSummaryButtons()
                    handleSingleTabFinished(
                        session = session,
                        isDone = true,
                        detailLine = "✅ CREATED\n$finalEmail\nReady for Muse OTP"
                    )
                } else {
                    releaseSessionCreateSlotIfHeld(session)
                    handleSingleTabFinished(
                        session = session,
                        isDone = false,
                        detailLine = "⚠️ SKIPPED\nNo Email Captured"
                    )
                }
            }
        }

        // --- Stage 3 Callbacks (PAYLOAD_META_AI_2FA) ---
        @JavascriptInterface
        fun clear2faDataAndNextAccount() {
            ui.post {
                if (stopRequested || session.stageState != TabStageState.RUNNING) return@post
                val wv = session.webView ?: return@post
                val cm = getTabCookieManager(session)
                val ws = getTabWebStorage(session)
                updateTabHeaderStatus(session, "Resetting...", "#C4B5FD")
                ws.deleteAllData()
                cm.removeSessionCookies(null)
                cm.removeAllCookies {
                    cm.flush()
                    synchronized(session.lock) {
                        session.autoStep = "1"
                        session.museLoginReady = false
                        session.current2faPhone = ""
                        session.capturedSecretKey = ""
                    }
                    refreshFk2faStartGateUi()
                    if (!stopRequested && creatorBatchRunning && currentStage == PipelineStage.STAGE3_2FA &&
                        session.stageState == TabStageState.RUNNING && session.webView === wv
                    ) {
                        wv.loadUrl(MUSE_START_URL, buildViaBrowserHeaders())
                    }
                }
            }
        }

        @JavascriptInterface
        fun onMuseLoginReady() {
            if (currentStage != PipelineStage.STAGE3_2FA) return
            var changed = false
            synchronized(session.lock) {
                if (!session.museLoginReady) {
                    session.museLoginReady = true
                    session.autoStep = "5.5"
                    session.lastProgressAtMs = System.currentTimeMillis()
                    session.watchdogRecoveryCount = 0
                    changed = true
                }
            }
            if (changed) {
                ui.post {
                    if (isFinishing || isDestroyed) return@post
                    updateTabHeaderStatus(session, "✅ Muse OK • Wait FK 2FA", "#4ADE80")
                    updateMultiTabCountersUi()
                    refreshSetupUi()
                    setTicker(
                        "✅ [T${session.tabIndex + 1}] Muse Login শেষ! ▶ START FK 2FA বাটনে ক্লিক করলে FK 2FA শুরু হবে।",
                        "#4ADE80"
                    )
                }
            }
        }

        @JavascriptInterface
        fun on2faStepStatus(stepNum: Int, msg: String) {
            session.lastProgressAtMs = System.currentTimeMillis()
            session.watchdogRecoveryCount = 0
            val clean = msg.replace(Regex("^\\[\\d+/\\d+\\]\\s*"), "").trim()
            updateTabHeaderStatus(session, "S$stepNum • $clean", "#C4B5FD")
            setTicker("[T${session.tabIndex + 1}] $clean", "#C4B5FD")
        }

        @JavascriptInterface
        fun skip2faAccountAndNext() {
            ui.post {
                if (stopRequested || isFinishing || isDestroyed) return@post
                synchronized(session.lock) {
                    if (session.stageState != TabStageState.RUNNING) return@post
                    session.stageState = TabStageState.SKIPPED
                }
                handleSingleTabFinished(session, isDone = false, detailLine = "⚠️ SKIPPED\nTimeout / Blocked")
            }
        }

        @JavascriptInterface
        fun finish2faAccountAndNext(processedEmail: String, rawPhone: String, rawSecretKey: String) {
            ui.post {
                if (stopRequested || !creatorBatchRunning || currentStage != PipelineStage.STAGE3_2FA || isFinishing || isDestroyed) return@post
                synchronized(session.lock) {
                    if (session.stageState != TabStageState.RUNNING) return@post
                    session.stageState = TabStageState.DONE
                }

                val pwd = session.password.ifEmpty {
                    etPassword.text.toString().trim().ifEmpty { "MyStrongPass@2026" }
                }
                val fallbackSecret = synchronized(session.lock) { session.capturedSecretKey }
                val cleanSecret = rawSecretKey.ifBlank { fallbackSecret }
                    .uppercase(Locale.US)
                    .replace(Regex("[^A-Z2-7]"), "")

                val phoneSource = rawPhone.ifBlank {
                    synchronized(session.lock) { session.current2faPhone }
                }
                val digitsOnly = phoneSource.trim().replace(Regex("[^0-9]"), "")
                var formattedPhone = ""
                if (digitsOnly.isNotEmpty()) {
                    formattedPhone = "+$digitsOnly"
                    val formattedRow = if (cleanSecret.isNotEmpty()) {
                        "$formattedPhone\t$pwd\t$cleanSecret"
                    } else {
                        "$formattedPhone\t$pwd"
                    }
                    synchronized(storageLock) {
                        val st = readExtStorageJson()
                        val numbersArr = st.optJSONArray("completed_2fa_numbers") ?: JSONArray()
                        var alreadyPresent = false
                        for (k in 0 until numbersArr.length()) {
                            val existing = numbersArr.optString(k, "").trim()
                            if (existing == formattedRow || existing.startsWith("$formattedPhone\t")) {
                                alreadyPresent = true
                                break
                            }
                        }
                        if (!alreadyPresent) {
                            numbersArr.put(formattedRow)
                            st.put("completed_2fa_numbers", numbersArr)
                            prefs.edit().putString(KEY_STORAGE_JSON, st.toString()).commit()
                        }
                    }
                }

                ui.post { refreshSetupUi() }
                val summaryLabel = if (formattedPhone.isNotEmpty()) formattedPhone else processedEmail.ifBlank { session.currentEmail }
                handleSingleTabFinished(
                    session = session,
                    isDone = true,
                    detailLine = "✅ COMPLETE\n$summaryLabel\n2FA + Mail Del OK"
                )
            }
        }
    }

    private fun retryTabFromStartAfterAccessDenied(session: CreatorTabSession) {
        val wv = session.webView ?: return
        val cm = getTabCookieManager(session)
        val ws = getTabWebStorage(session)
        val reloadUrl = if (currentStage == PipelineStage.STAGE3_2FA) MUSE_START_URL else META_CREATE_START_URL

        synchronized(session.lock) {
            session.autoStep = "1"
            session.museLoginReady = false
            if (currentStage == PipelineStage.STAGE1_CREATE) {
                session.currentEmail = ""
            }
            session.currentNumber = ""
            session.current2faPhone = ""
            session.capturedSecretKey = ""
            session.watchdogRecoveryCount = 0
            session.mainFrameRetryCount = 0
            session.lastProgressAtMs = System.currentTimeMillis()
        }

        try {
            wv.stopLoading()
            wv.clearCache(true)
            wv.clearHistory()
        } catch (_: Exception) {
        }
        try {
            ws.deleteAllData()
        } catch (_: Exception) {
        }
        try {
            expireRemainingMetaCookies(cm)
            cm.removeSessionCookies(null)
            cm.removeAllCookies {
                try {
                    cm.flush()
                } catch (_: Exception) {
                }
                ui.postDelayed({
                    if (!stopRequested && creatorBatchRunning && session.stageState == TabStageState.RUNNING && session.webView === wv) {
                        session.lastProgressAtMs = System.currentTimeMillis()
                        wv.loadUrl(reloadUrl, buildViaBrowserHeaders())
                    }
                }, 600L)
            }
        } catch (_: Exception) {
            ui.postDelayed({
                if (!stopRequested && creatorBatchRunning && session.stageState == TabStageState.RUNNING && session.webView === wv) {
                    session.lastProgressAtMs = System.currentTimeMillis()
                    wv.loadUrl(reloadUrl, buildViaBrowserHeaders())
                }
            }, 600L)
        }
    }

    private fun removeTabAndRelayoutGrid(session: CreatorTabSession, reason: String) {
        if (focusedTabIndex == session.tabIndex) {
            focusedTabIndex = -1
        }
        destroySingleTabWebViewAndProfile(session)

        synchronized(activeTabSessions) {
            activeTabSessions.remove(session)
        }

        ui.post {
            session.logRowView.text = reason
            session.logRowView.setTextColor(Color.parseColor("#F87171"))
            val remaining = synchronized(activeTabSessions) { activeTabSessions.toList() }
            layoutTabCardsGrid(remaining)
            setTicker(reason, "#F87171")
            updateMultiTabCountersUi()
            checkIfAllActiveTabsFinished()
        }
    }

    private fun handleSingleTabFinished(session: CreatorTabSession, isDone: Boolean, detailLine: String) {
        if (focusedTabIndex == session.tabIndex) {
            toggleFocusTab(session.tabIndex)
        }
        destroySingleTabWebViewAndProfile(session)

        updateTabHeaderStatus(
            session,
            if (isDone) "✅ Done" else "⚠️ Skipped",
            if (isDone) "#34D399" else "#FBBF24"
        )
        session.overlayStatusView.text = detailLine
        session.overlayStatusView.setTextColor(Color.parseColor(if (isDone) "#34D399" else "#FBBF24"))
        session.overlayStatusView.visibility = View.VISIBLE

        updateMultiTabCountersUi()
        checkIfAllActiveTabsFinished()
    }

    private fun checkIfAllActiveTabsFinished() {
        val sessionsCopy = synchronized(activeTabSessions) { activeTabSessions.toList() }
        val anyStillRunning = sessionsCopy.any { it.stageState == TabStageState.RUNNING }
        if (anyStillRunning) return

        if (currentStage == PipelineStage.STAGE1_CREATE) {
            if (multiProfileFallbackRemaining > 0 && !stopRequested && !isFinishing && !isDestroyed) {
                val nextIdx = multiProfileFallbackNextIndex
                multiProfileFallbackRemaining--
                destroyAllTabSessionsAndProfilesSync()
                clearAllLeftoverWebViewDataBeforeStart {
                    if (!stopRequested && creatorBatchRunning && currentStage == PipelineStage.STAGE1_CREATE && !isFinishing && !isDestroyed) {
                        spawnStage1TabGrid(1, multiProfileFallbackPassword, startTabIndex = nextIdx)
                    }
                }
                return
            }

            if (creatorCleanupScheduled) return
            creatorCleanupScheduled = true
            setTicker("✅ Stage 1 সব ট্যাব সম্পন্ন! Stage 2 (Console Muse OTP) শুরু হচ্ছে...", "#4ADE80")
            ui.postDelayed({
                if (isFinishing || isDestroyed) return@postDelayed
                creatorCleanupScheduled = false
                destroyAllTabSessionsAndProfilesSync()

                val createdList = synchronized(stage1CreatedEmails) { stage1CreatedEmails.toList() }
                val totalTarget = creatorBatchTotal
                val pwd = multiProfileFallbackPassword.ifEmpty {
                    etPassword.text.toString().trim().ifEmpty { "MyStrongPass@2026" }
                }

                mergeExtStorageJson(JSONObject().apply {
                    put("is_running", false)
                    put("active_mode", MODE_IDLE)
                    put("auto_step", "1")
                })

                if (stopRequested) {
                    completePipelineEarly("⏹ প্রসেস থামানো হয়েছে।", "#94A3B8")
                } else if (createdList.isEmpty()) {
                    setStageIndicator(tvStage1Status, "⚡ Stage 1: ❌ 0/$totalTarget Created", "#F87171")
                    completePipelineEarly("❌ Stage 1 এ কোনো অ্যাকাউন্ট তৈরি হয়নি।", "#F87171")
                } else {
                    setStageIndicator(
                        tvStage1Status,
                        "⚡ Stage 1: ✅ ${createdList.size}/$totalTarget Created!",
                        "#4ADE80"
                    )
                    runStage2ConsoleMuseOtp(createdList, pwd)
                }
            }, 850L)
        } else if (currentStage == PipelineStage.STAGE3_2FA) {
            val nextFallback = synchronized(stage3FallbackQueue) {
                if (stage3FallbackQueue.isNotEmpty()) stage3FallbackQueue.removeAt(0) else null
            }
            if (nextFallback != null && !stopRequested && !isFinishing && !isDestroyed) {
                destroyAllTabSessionsAndProfilesSync()
                clearAllLeftoverWebViewDataBeforeStart {
                    if (!stopRequested && creatorBatchRunning && currentStage == PipelineStage.STAGE3_2FA && !isFinishing && !isDestroyed) {
                        spawnStage3TabGrid(listOf(nextFallback), multiProfileFallbackPassword)
                    }
                }
                return
            }

            if (creatorCleanupScheduled) return
            creatorCleanupScheduled = true
            setTicker("🎉 Stage 3 সব ট্যাবের কাজ শেষ! সব ট্যাব রিমুভ ও ক্লিয়ার হচ্ছে...", "#4ADE80")
            ui.postDelayed({
                if (isFinishing || isDestroyed) return@postDelayed
                destroyAllTabSessionsAndProfilesSync()
                completeStage3Batch(creatorBatchTotal)
            }, 900L)
        }
    }

    private fun completePipelineEarly(msg: String, colorHex: String) {
        creatorBatchRunning = false
        fk2faBatchAuthorized = false
        creatorCleanupScheduled = false
        currentStage = PipelineStage.IDLE
        mergeExtStorageJson(JSONObject().apply {
            put("is_running", false)
            put("twofa_running", false)
            put("active_mode", MODE_IDLE)
            put("auto_step", "1")
            put("captured_secret_key", "")
        })
        setTicker(msg, colorHex)
        refreshSetupUi()
        switchTab("setup")
    }

    private fun completeStage3Batch(total: Int) {
        creatorBatchRunning = false
        fk2faBatchAuthorized = false
        creatorCleanupScheduled = false
        currentStage = PipelineStage.IDLE
        val latest = readExtStorageJson()
        val finalArr = latest.optJSONArray("completed_2fa_numbers") ?: JSONArray()
        val finalNumbers = mutableListOf<String>()
        for (i in 0 until finalArr.length()) {
            val n = finalArr.optString(i, "").trim()
            if (n.isNotEmpty()) finalNumbers.add(n)
        }

        mergeExtStorageJson(JSONObject().apply {
            put("is_running", false)
            put("twofa_running", false)
            put("active_mode", MODE_IDLE)
            put("auto_step", "1")
            put("captured_secret_key", "")
        })
        refreshSetupUi()

        setStageIndicator(
            tvStage3Status,
            "🔐 Stage 3 (Multi-Tab 2FA): ✅ ${finalNumbers.size} / $total Complete!",
            if (finalNumbers.isNotEmpty()) "#4ADE80" else "#FBBF24"
        )

        if (finalNumbers.isNotEmpty()) {
            val joined = finalNumbers.joinToString("\n")
            copyTextToClipboard(
                "MetaCreator4Accounts",
                joined,
                "🎉 সব কাজ শেষ! ${finalNumbers.size}টি অ্যাকাউন্ট (Number\\tPass\\t2FA) অটো Copy হয়েছে!"
            )
            setTicker(
                "🎉 সব কমপ্লিট ও সব ট্যাব রিমুভ! ${finalNumbers.size}টি অ্যাকাউন্ট নিচে শো করছে ও Copy হয়েছে।",
                "#4ADE80"
            )
        } else {
            setTicker("⚠️ প্রসেস শেষ হয়েছে ও সব ট্যাব রিমুভ হয়েছে।", "#FBBF24")
        }
        switchTab("setup")
    }
}
