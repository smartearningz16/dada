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
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Collections
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class MetaAiActivity : AppCompatActivity() {

    private val webFileChooser = WebViewFileChooserHelper(this)

    data class MetaJurisdictionOption(
        val code: String,
        val flag: String,
        val name: String
    )

    companion object {
        private const val PREFS_NAME = "meta_ai_creator_prefs"
        private const val KEY_STORAGE_JSON = "ext_storage_json"
        private const val KEY_SELECTED_COUNTRY = "selected_country"
        private const val KEY_META_COOKIE = "saved_meta_cookie"
        private const val KEY_MUSE_COOKIE = "saved_muse_cookie"
        private const val KEY_META_JURISDICTION = "saved_meta_jurisdiction"
        private const val KEY_BATCH_COUNT = "saved_batch_count"
        private const val KEY_CREATED_EMAILS = "saved_created_emails"
        private const val KEY_PROXY_HOST = "meta_ai_proxy_host"
        private const val KEY_PROXY_PORT = "meta_ai_proxy_port"
        private const val KEY_PROXY_USER = "meta_ai_proxy_user"
        private const val KEY_PROXY_PASS = "meta_ai_proxy_pass"
        private const val KEY_PROXY_COUNTRY = "meta_ai_proxy_country"

        private const val JURISDICTION_RANDOM = "RANDOM"
        private const val MIN_BATCH = 1
        private const val MAX_BATCH = 5

        private const val MODE_IDLE = "idle"
        private const val MODE_SETUP_2FA = "setup_2fa"

        private val MUSE_START_URL get() = SecureApiVault.museReferer()

        private val TWO_FACTOR_URL get() = SecureApiVault.metaTwoFactorUrl()
        private val CONTACT_POINTS_URL get() = SecureApiVault.metaContactPointsUrl()

        private const val CHROME_UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Mobile Safari/537.36"

        private val META_JURISDICTION_OPTIONS = listOf(
            MetaJurisdictionOption("BD", "🇧🇩", "Bangladesh"),
            MetaJurisdictionOption("UK", "🇬🇧", "United Kingdom"),
            MetaJurisdictionOption("US", "🇺🇸", "United States"),
            MetaJurisdictionOption("DE", "🇩🇪", "Germany"),
            MetaJurisdictionOption("DR", "🇩🇴", "Dominican Rep."),
            MetaJurisdictionOption("CA", "🇨🇦", "Canada")
        )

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
                profileName = "incog_t${tabSlot}_${System.currentTimeMillis()}_$suffix",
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
                    if (h && h.indexOf('meta.com') === -1 && h.indexOf('meta.ai') === -1 && h.indexOf('facebook.com') === -1 && h.indexOf('muse.ai') === -1) {
                        return;
                    }
                } catch (e) {}
                var SESSION_SEED = ${profile.sessionSeed};
                if (window.__incognitoShieldSeed === SESSION_SEED) return;
                window.__incognitoShieldSeed = SESSION_SEED;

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
    private lateinit var btnTabCreate: Button
    private lateinit var btnTabWebView: Button
    private lateinit var scrollCreatePanel: ScrollView
    private lateinit var layoutWebViewPanel: LinearLayout

    // Compact Dialog Triggers & Inputs on Main Screen
    private lateinit var btnCookieDialog: Button
    private lateinit var btnMetaCountryDialog: Button
    private lateinit var btnPassBatchDialog: Button
    private lateinit var btnSettingMenuDialog: Button
    private lateinit var btnProxySetDialog: Button
    private lateinit var btnSelectPhoneCountry: Button
    private lateinit var btnRandomPhoneCountry: Button
    private lateinit var etPassword: EditText
    private lateinit var etBatchCount: EditText
    private lateinit var btnCreatedEmailsDialog: Button
    private lateinit var btnStartCreate: Button
    private lateinit var btnStopCreate: Button

    // Live Progress Status & Parallel Thread Rows
    private lateinit var tvStage1Status: TextView
    private lateinit var tvStage3Status: TextView
    private lateinit var tvProxyStatus: TextView
    private lateinit var tvCreateTicker: TextView
    private lateinit var parallelRowsContainer: LinearLayout

    // Final Completed Numbers Card (ONLY accounts that finish 2FA + Add Mobile + Secret Key + Remove Email)
    private lateinit var final2faCard: LinearLayout
    private lateinit var tvFinal2faTitle: TextView
    private lateinit var etFinal2faNumbers: EditText
    private lateinit var btnCopyFinalNumbers: Button

    // Tab 2: Multi-Tab Parallel WebView Panel Views
    private enum class TabStageState { RUNNING, DONE, SKIPPED }

    private inner class WebViewTabSession(
        val tabIndex: Int,
        val email: String,
        val password: String,
        val incognitoProfile: IncognitoSessionProfile,
        val stealthJs: String,
        val cardView: LinearLayout,
        val tvHeader: TextView,
        val btnExpand: Button,
        val webContainer: FrameLayout,
        val overlayStatusView: TextView
    ) {
        val lock = Any()
        var webView: WebView? = null
        var boundProfileName: String? = null
        @Volatile var autoStep: String = "1"
        @Volatile var current2faPhone: String = ""
        @Volatile var capturedSecretKey: String = ""
        @Volatile var stageState: TabStageState = TabStageState.RUNNING
        @Volatile var lastStatusText: String = "Muse Loading..."
        @Volatile var lastProgressAtMs: Long = System.currentTimeMillis()
        @Volatile var watchdogRecoveryCount: Int = 0
        @Volatile var mainFrameRetryCount: Int = 0
        @Volatile var watchdogActive: Boolean = false
        @Volatile var museLoginReady: Boolean = false
    }

    private lateinit var tabsGridContainer: LinearLayout
    private lateinit var tvEmptyWebTabs: TextView
    private lateinit var tvWebStatus: TextView
    private lateinit var btnWebReload: Button
    private lateinit var btnWebClear: Button
    private lateinit var btnWebStop: Button
    private lateinit var btnStartFk2faControl: Button
    private lateinit var btnStartFk2faWeb: Button

    private var activeTab = "create"
    private var cached2faScript: String? = null
    private var isStartingClear = false

    @Volatile
    private var isCreatingBatch = false

    @Volatile
    private var twofaBatchRunning = false

    @Volatile
    private var fk2faBatchAuthorized = false

    @Volatile
    private var twofaBatchTotal = 0

    @Volatile
    private var twofaCleanupScheduled = false

    @Volatile
    private var stopRequested = false

    @Volatile
    private var activeStage1ProxyLabel: String = ""

    private var focusedTabIndex: Int = -1
    private val activeTabSessions = Collections.synchronizedList(mutableListOf<WebViewTabSession>())
    private val multiProfileFallbackQueue = Collections.synchronizedList(mutableListOf<String>())
    private var multiProfileFallbackPassword: String = ""

    private val activeBatchThreads = Collections.synchronizedList(mutableListOf<Thread>())
    private val latestCreatedEmails = Collections.synchronizedList(mutableListOf<String>())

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
        refreshCreateUi()

        adminGuard = AdminControlManager.attachActivityGuard(
            activity = this,
            workKey = AdminControlManager.WORK_META_AI,
            allowSwitchWork = true
        )

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (activeTab == "webview") {
                    if (focusedTabIndex >= 0) {
                        toggleFocusTab(focusedTabIndex)
                    } else {
                        switchTab("create")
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
        refreshCreateUi()
    }

    override fun onDestroy() {
        stopRequested = true
        twofaBatchRunning = false
        interruptActiveBatchThreads()
        adminGuard?.detach()
        adminGuard = null
        destroyAllTabSessionsAndProfilesSync()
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
            text = "META AI CREATOR + 2FA"
            textSize = 14.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        titleCol.addView(TextView(this).apply {
            text = "Parallel Create (1-5) → Muse Login → FK 2FA → Del Mail"
            textSize = 10f
            setTextColor(Color.parseColor("#C4B5FD"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        header.addView(titleCol)

        val btnSwitchWork = Button(this).apply {
            text = "⇄ Work"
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
                    Intent(this@MetaAiActivity, WorkSelectorActivity::class.java)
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
        listOf("#8B5CF6", "#06B6D4", "#10B981", "#EC4899").forEach { hex ->
            strip.addView(View(this).apply {
                setBackgroundColor(Color.parseColor(hex))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
        }
        outer.addView(strip)

        // 2-Mode Clean Tab Bar
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#12171A"))
            setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
        }
        btnTabCreate = Button(this).apply {
            text = "🚀 CREATE & 2FA"
            textSize = 11.5f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { switchTab("create") }
        }
        btnTabWebView = Button(this).apply {
            text = "🌐 WEBVIEW"
            textSize = 11.5f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f)
            setOnClickListener { switchTab("webview") }
        }
        tabBar.addView(btnTabCreate)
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
        // PANEL 1: COMPACT DIALOG-BASED SETTINGS + PARALLEL CREATE + AUTO MUSE 2FA
        // ==============================
        scrollCreatePanel = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val createRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (18 * d).toInt())
        }

        val formCreateCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }

        // Row 1 of Dialog Buttons: [🍪 Set Cookies]  [🌍 Meta Country (6 + Random)]
        val dialogRow1 = LinearLayout(this).apply {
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
        dialogRow1.addView(btnCookieDialog)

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
        dialogRow1.addView(btnMetaCountryDialog)
        formCreateCard.addView(dialogRow1)

        // Row 2: 2FA Number Country Dialog + Quick Random Button
        val phoneCountryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        btnSelectPhoneCountry = Button(this).apply {
            text = "📱 Number: Bangladesh (+880) ▼"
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
                Toast.makeText(this@MetaAiActivity, "🎲 Random Number Country চালু হয়েছে!", Toast.LENGTH_SHORT).show()
            }
        }
        phoneCountryRow.addView(btnRandomPhoneCountry)
        formCreateCard.addView(phoneCountryRow)

        // Row 3: Compact Password + Batch (1-5) + Dialog Editor Button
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
        formCreateCard.addView(passBatchRow)

        // Row 3.5: [⚙️ Setting] + [🌐 Proxy Set]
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
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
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

        // Row 4: [🚀 CREATE & AUTO 2FA] + [📧 Emails Dialog] + [⏹ Stop]
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        btnStartCreate = Button(this).apply {
            text = "🚀 CREATE & AUTO 2FA"
            textSize = 13f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, (46 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { startFullCreateAnd2faPipeline() }
        }
        actionRow.addView(btnStartCreate)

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
        formCreateCard.addView(btnStartFk2faControl)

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
            text = "⚡ Step 1 (Muse Create 6-OTP → Pass Reset 8-OTP): Ready"
            textSize = 11f
            setTextColor(Color.parseColor("#38BDF8"))
            setTypeface(monoFont, Typeface.BOLD)
        }
        stageStatusBox.addView(tvStage1Status)

        tvStage3Status = TextView(this).apply {
            text = "🔐 Step 2 (Muse Login → FK 2FA → Number → Key → Del Mail): Waiting"
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(monoFont, Typeface.BOLD)
            setPadding(0, (3 * d).toInt(), 0, 0)
        }
        stageStatusBox.addView(tvStage3Status)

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
            text = "Status: Cookie ও Country সেট করে CREATE & AUTO 2FA চাপুন।"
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

        // Final Completed Numbers Card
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
                (44 * d).toInt()
            )
            setOnClickListener {
                val txt = etFinal2faNumbers.text.toString().trim()
                if (txt.isEmpty()) {
                    Toast.makeText(this@MetaAiActivity, "কপি করার মতো কোনো অ্যাকাউন্ট নেই!", Toast.LENGTH_SHORT).show()
                } else {
                    copyTextToClipboard("MetaAi2faAccounts", txt, "✅ সব Completed (Number\\tPassword\\t2FA) কপি হয়েছে!")
                }
            }
        }
        final2faCard.addView(btnCopyFinalNumbers)
        createRoot.addView(final2faCard)

        scrollCreatePanel.addView(createRoot)
        bodyFrame.addView(scrollCreatePanel)

        // ==============================
        // PANEL 2: LIVE WEBVIEW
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
                setCreateTicker("🧹 সব ট্যাব ও WebView ডেটা ক্লিয়ার হচ্ছে...", "#67E8F9")
                stopAllProcesses()
                clearAllLeftoverWebViewDataBeforeStart {
                    setCreateTicker("✅ সব ট্যাব ও WebView ক্লিয়ার হয়েছে!", "#4ADE80")
                    Toast.makeText(this@MetaAiActivity, "All Tabs & Cookies Cleared!", Toast.LENGTH_SHORT).show()
                }
            }
        }
        webToolbar.addView(btnWebClear)

        btnWebStop = Button(this).apply {
            text = "⏹"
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
                switchTab("create")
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
            text = "🌐 কোনো অ্যাক্টিভ ট্যাব নেই\n\nCREATE & AUTO 2FA চালু করলে সফল অ্যাকাউন্ট অনুযায়ী\n১ থেকে ৫টি আলাদা কুকি-আইসোলেটেড ট্যাব এখানে ওপেন হবে।"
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

        switchTab("create")
    }

    private fun switchTab(tab: String) {
        activeTab = tab
        scrollCreatePanel.visibility = if (tab == "create") View.VISIBLE else View.GONE
        layoutWebViewPanel.visibility = if (tab == "webview") View.VISIBLE else View.GONE

        btnTabCreate.setBackgroundResource(if (tab == "create") R.drawable.bg_btn_solid_blue else R.drawable.bg_btn_unselected)
        btnTabCreate.setTextColor(Color.parseColor(if (tab == "create") "#FFFFFF" else "#CBD5E1"))

        btnTabWebView.setBackgroundResource(if (tab == "webview") R.drawable.bg_btn_solid_violet else R.drawable.bg_btn_unselected)
        btnTabWebView.setTextColor(Color.parseColor(if (tab == "webview") "#FFFFFF" else "#CBD5E1"))

        if (tab == "create") {
            refreshCreateUi()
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

    private fun getSavedMetaCookie(): String =
        normalizeCookieHeader(prefs.getString(KEY_META_COOKIE, "").orEmpty())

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

    // ==========================================
    // 🍪 DIALOG 1: SET MUSE AI COOKIE ONLY (META COOKIE IS BUILT-IN FROM CURL)
    // ==========================================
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
                (30 * d).toInt()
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
            layoutParams = LinearLayout.LayoutParams((32 * d).toInt(), (30 * d).toInt())
            setOnClickListener { etDialogMuse.setText("") }
        })
        container.addView(museRow)
        container.addView(etDialogMuse)

        val dialog = AlertDialog.Builder(this)
            .setTitle("🍪 Set Muse AI Cookie")
            .setView(container)
            .setNegativeButton("বাতিল", null)
            .create()

        val btnSave = Button(this).apply {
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
                prefs.edit()
                    .putString(KEY_MUSE_COOKIE, museCk)
                    .apply()
                updateCompactSummaryButtons()
                Toast.makeText(this@MetaAiActivity, "✅ Muse AI Cookie সেভ হয়েছে!", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
        }
        container.addView(btnSave)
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
            text = "Meta Account Create করার কান্ট্রি (regulation_jurisdiction) সিলেক্ট করুন:"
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
                            this@MetaAiActivity,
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
                    this@MetaAiActivity,
                    "🎲 Meta Create Country: RANDOM সেট হয়েছে!",
                    Toast.LENGTH_SHORT
                ).show()
                dialog.dismiss()
            }
        })

        dialog.show()
    }

    // ==========================================
    // ⚙️ DIALOG 3: PASSWORD & BATCH SIZE (1-5)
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
            text = "২. Batch সংখ্যা সিলেক্ট করুন (Min 1 • Max 5):"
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
                prefs.edit().putInt(KEY_BATCH_COUNT, chosenBatch).apply()
                mergeExtStorageJson(JSONObject().apply { put("saved_pass", pass) })
                updateCompactSummaryButtons()
                Toast.makeText(this@MetaAiActivity, "✅ Password ও Batch ($chosenBatch) সেভ হয়েছে!", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
        })

        dialog.show()
    }

    // ==========================================
    // 📧 DIALOG 4: VIEW / COPY CREATED EMAILS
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
            .setTitle("📧 Created & Muse-Logged Emails (${emailsList.size})")
            .setView(container)
            .setNegativeButton("বন্ধ করুন", null)
            .create()

        container.addView(Button(this).apply {
            text = "📋 COPY EMAILS ONLY (${emailsList.size})"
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
                val txt = etEmailsBox.text.toString().trim()
                if (txt.isEmpty()) {
                    Toast.makeText(this@MetaAiActivity, "কপি করার মতো ইমেইল নেই!", Toast.LENGTH_SHORT).show()
                } else {
                    copyTextToClipboard("CreatedMetaEmails", txt, "✅ ${emailsList.size}টি ইমেইল লাইন বাই লাইন কপি হয়েছে!")
                    dialog.dismiss()
                }
            }
        })

        dialog.show()
    }

    // ==========================================
    // ⚙️ DIALOG 5: SETTING MENU & 🌐 PROXY SET (META AI ONLY)
    // ==========================================
    private fun loadSavedProxyConfig(): NewFacebookEngine.ProxyConfig {
        val host = SecureVault.decryptLocal(this, prefs.getString(KEY_PROXY_HOST, "") ?: "", "").trim()
        val port = prefs.getInt(KEY_PROXY_PORT, 0)
        val user = SecureVault.decryptLocal(this, prefs.getString(KEY_PROXY_USER, "") ?: "", "").trim()
        val pass = SecureVault.decryptLocal(this, prefs.getString(KEY_PROXY_PASS, "") ?: "", "").trim()
        val country = prefs.getString(KEY_PROXY_COUNTRY, "")?.trim().orEmpty()
        return NewFacebookEngine.ProxyConfig(
            host = host,
            port = port,
            user = user,
            pass = pass,
            lastCountry = country
        )
    }

    private fun saveProxyConfig(cfg: NewFacebookEngine.ProxyConfig) {
        prefs.edit().apply {
            putString(KEY_PROXY_HOST, SecureVault.encryptLocal(this@MetaAiActivity, cfg.host.trim()))
            putInt(KEY_PROXY_PORT, cfg.port)
            putString(KEY_PROXY_USER, SecureVault.encryptLocal(this@MetaAiActivity, cfg.user.trim()))
            putString(KEY_PROXY_PASS, SecureVault.encryptLocal(this@MetaAiActivity, cfg.pass.trim()))
            putString(KEY_PROXY_COUNTRY, cfg.lastCountry.trim())
            apply()
        }
        updateCompactSummaryButtons()
    }

    private fun clearProxyConfig() {
        activeStage1ProxyLabel = ""
        prefs.edit()
            .remove(KEY_PROXY_HOST)
            .remove(KEY_PROXY_PORT)
            .remove(KEY_PROXY_USER)
            .remove(KEY_PROXY_PASS)
            .remove(KEY_PROXY_COUNTRY)
            .apply()
        updateCompactSummaryButtons()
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
            .setTitle("⚙️ Meta AI Settings")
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

        addSettingItem("🔑 Password Set & Batch (1-5)", R.drawable.bg_btn_violet_soft, "#C4B5FD") {
            showPasswordAndBatchDialog()
        }
        addSettingItem("🍪 Muse Cookie Set", R.drawable.bg_btn_blue_soft, "#67E8F9") {
            showSetCookiesDialog()
        }
        addSettingItem("🌍 Meta Create Country", R.drawable.bg_input_surface, "#34D399") {
            showMetaJurisdictionDialog()
        }
        addSettingItem("📱 2FA Number Country", R.drawable.bg_input_surface, "#F1F5F9") {
            showPhoneCountryPickerDialog()
        }
        addSettingItem("🌐 Proxy Set (Create + Forgot Pass)", R.drawable.bg_btn_blue_soft, "#38BDF8") {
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
            text = "Create থেকে Forgot Password পর্যন্ত Proxy ON থাকবে। এরপর Muse Login ও 2FA তে অটো Proxy OFF হয়ে যাবে।"
            textSize = 11f
            setTextColor(Color.parseColor("#67E8F9"))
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
            setTextColor(Color.parseColor(if (saved.isValid() && saved.lastCountry.isNotEmpty()) "#34D399" else "#94A3B8"))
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
            setBackgroundResource(R.drawable.bg_btn_cobalt)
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
                        tvTestResult.setTextColor(Color.parseColor("#34D399"))
                        tvTestResult.text = "✅ Proxy ভালো আছে!\n🌍 Country: ${res.countryLabel}\n🌐 IP: ${res.ip}"
                    } else {
                        tvTestResult.setTextColor(Color.parseColor("#F87171"))
                        tvTestResult.text = "❌ Proxy কাজ করছে না: ${res.error}"
                    }
                }
            }.start()
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("🌐 Proxy Set (Meta AI Only)")
            .setView(container)
            .setNegativeButton("বাতিল", null)
            .setNeutralButton("🧹 Proxy অফ করুন") { _, _ ->
                clearProxyConfig()
                Toast.makeText(this@MetaAiActivity, "🔒 Proxy রিমুভ/অফ করা হয়েছে!", Toast.LENGTH_SHORT).show()
            }
            .create()

        container.addView(Button(this).apply {
            text = "💾 SAVE PROXY"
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
                    Toast.makeText(this@MetaAiActivity, "❌ সঠিক Server এবং Port দিন!", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                saveProxyConfig(cfg)
                Toast.makeText(
                    this@MetaAiActivity,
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
        val museCk = getSavedMuseCookie()
        val museCsrf = extractMuseCsrf(museCk)
        val cookiesReady = museCk.length >= 15 && museCsrf.isNotEmpty()

        if (cookiesReady) {
            btnCookieDialog.text = "🍪 Muse Cookie: ✅ Ready"
            btnCookieDialog.setTextColor(Color.parseColor("#34D399"))
        } else {
            btnCookieDialog.text = "🍪 Set Muse Cookie ⚠️"
            btnCookieDialog.setTextColor(Color.parseColor("#FBBF24"))
        }

        val jur = getSelectedMetaJurisdiction()
        if (jur == JURISDICTION_RANDOM) {
            btnMetaCountryDialog.text = "🌍 Meta: 🎲 RANDOM ▼"
            btnMetaCountryDialog.setTextColor(Color.parseColor("#FBBF24"))
        } else {
            val opt = META_JURISDICTION_OPTIONS.firstOrNull { it.code == jur }
            val flag = opt?.flag ?: "🌍"
            btnMetaCountryDialog.text = "$flag Meta: [\"$jur\"] ▼"
            btnMetaCountryDialog.setTextColor(Color.parseColor("#34D399"))
        }

        val proxyCfg = loadSavedProxyConfig()
        if (::btnProxySetDialog.isInitialized) {
            if (activeStage1ProxyLabel.isNotEmpty()) {
                btnProxySetDialog.text = "🌐 Proxy ON: $activeStage1ProxyLabel"
                btnProxySetDialog.setTextColor(Color.parseColor("#34D399"))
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
                tvProxyStatus.setTextColor(Color.parseColor("#34D399"))
            } else if (twofaBatchRunning) {
                tvProxyStatus.text = "🔒 Proxy: Auto OFF — Muse Login & FK 2FA Direct মোডে চলছে"
                tvProxyStatus.setTextColor(Color.parseColor("#C4B5FD"))
            } else if (proxyCfg.isValid()) {
                val extra = if (proxyCfg.lastCountry.isNotEmpty()) " • ${proxyCfg.lastCountry}" else ""
                tvProxyStatus.text = "🌐 Proxy Ready: ${proxyCfg.host}:${proxyCfg.port}$extra (Stage 1 ON → Stage 2 Auto OFF)"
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
        val savedBatch = prefs.getInt(KEY_BATCH_COUNT, 5).coerceIn(MIN_BATCH, MAX_BATCH)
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

        updatePhoneCountrySelectorUi()
        updateCompactSummaryButtons()
    }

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
            hint = "🔍 Country নাম বা কোড লিখুন (যেমন: United States, +93)"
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
                val tv = (convertView as? TextView) ?: TextView(this@MetaAiActivity).apply {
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

    // ==========================================
    // 🌐 MULTI-TAB ISOLATED WEBVIEW ENGINE (1..5 SIMULTANEOUS TABS)
    // ==========================================
    private fun load2faAssetScript(): String {
        cached2faScript?.let { return it }
        val s = EmbeddedDexScripts.getMetaAi2faScript()
        cached2faScript = s
        return s
    }

    private fun renderEmptyWebTabsState() {
        if (!::tabsGridContainer.isInitialized || !::tvEmptyWebTabs.isInitialized) return
        tabsGridContainer.removeAllViews()
        tabsGridContainer.visibility = View.GONE
        tvEmptyWebTabs.visibility = View.VISIBLE
        if (::btnTabWebView.isInitialized) {
            btnTabWebView.text = "🌐 WEBVIEW"
        }
    }

    private fun updateMultiTabCountersUi() {
        ui.post {
            val sessions = synchronized(activeTabSessions) { activeTabSessions.toList() }
            if (sessions.isEmpty()) {
                if (::btnTabWebView.isInitialized) {
                    btnTabWebView.text = "🌐 WEBVIEW"
                }
                return@post
            }
            val runningCount = sessions.count { it.stageState == TabStageState.RUNNING }
            val readyWaitCount = sessions.count { it.stageState == TabStageState.RUNNING && it.museLoginReady }
            val doneCount = sessions.count { it.stageState == TabStageState.DONE }
            val totalCount = twofaBatchTotal.coerceAtLeast(sessions.size)
            if (::btnTabWebView.isInitialized) {
                btnTabWebView.text = "🌐 TABS ($runningCount/${sessions.size})"
            }
            val statusTxt = when {
                readyWaitCount > 0 && !fk2faBatchAuthorized ->
                    "🌐 Muse OK ($readyWaitCount Ready) • ▶ START FK 2FA চাপুন"
                runningCount > 0 ->
                    "🌐 ${sessions.size} Tabs Live • 🔄 $runningCount Active • ✅ $doneCount/$totalCount Done"
                else ->
                    "✅ সব ট্যাব সম্পন্ন ($doneCount/$totalCount) — ক্লিয়ার হচ্ছে..."
            }
            if (::tvWebStatus.isInitialized) {
                tvWebStatus.text = statusTxt
            }
            if (readyWaitCount > 0 && !fk2faBatchAuthorized) {
                setStage3Indicator(
                    "⏸ Muse Login Done ($readyWaitCount Ready) — ▶ START FK 2FA চাপুন",
                    "#4ADE80"
                )
            } else {
                setStage3Indicator(
                    "🔐 Step 2 (${sessions.size} Tabs Parallel): 🔄 $runningCount Active • ✅ $doneCount/$totalCount",
                    if (runningCount > 0) "#C4B5FD" else "#4ADE80"
                )
            }
            refreshFk2faStartGateUi()
        }
    }

    private fun applyResponsiveTabScale(session: WebViewTabSession) {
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

    @SuppressLint("SetJavaScriptEnabled")
    private fun createAndConfigureTabSession(tabIndex: Int, email: String, password: String): WebViewTabSession {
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

        val shortEmail = email.substringBefore("@").take(11)
        val tvHeader = TextView(this).apply {
            text = "T${tabIndex + 1}•$shortEmail • Init"
            textSize = 9.5f
            setTextColor(Color.parseColor("#67E8F9"))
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

        val wv = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0D1214"))
            overScrollMode = View.OVER_SCROLL_NEVER
            isNestedScrollingEnabled = false
        }
        val session = WebViewTabSession(
            tabIndex = tabIndex,
            email = email,
            password = password,
            incognitoProfile = profile,
            stealthJs = stealthJs,
            cardView = card,
            tvHeader = tvHeader,
            btnExpand = btnExpand,
            webContainer = webContainer,
            overlayStatusView = overlayDone
        )
        session.webView = wv

        // Isolate cookies & web storage strictly per tab via ProfileStore
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                ProfileStore.getInstance().getOrCreateProfile(profile.profileName)
                WebViewCompat.setProfile(wv, profile.profileName)
                session.boundProfileName = profile.profileName
            } catch (_: Throwable) {
                session.boundProfileName = null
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
                WebViewCompat.addDocumentStartJavaScript(wv, stealthJs, setOf("*"))
            } catch (_: Throwable) {
            }
        }

        val tabCm = getTabCookieManager(session)
        tabCm.setAcceptCookie(true)
        tabCm.setAcceptThirdPartyCookies(wv, true)

        wv.addJavascriptInterface(TabMetaAiBridge(session), "AndroidMetaAiBridge")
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
                if (!stopRequested && session.stageState == TabStageState.RUNNING && twofaBatchRunning) {
                    if (lower.contains("muse.ai") || lower.contains("meta.com") || lower.contains("meta.ai") || lower.contains("facebook.com")) {
                        view?.evaluateJavascript(session.stealthJs, null)
                        inject2faScriptIntoTab(session)
                    }
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url.isNullOrBlank()) return
                val lower = url.lowercase()
                if (!stopRequested && session.stageState == TabStageState.RUNNING && twofaBatchRunning) {
                    if (lower.contains("muse.ai") || lower.contains("meta.com") || lower.contains("meta.ai") || lower.contains("facebook.com")) {
                        session.mainFrameRetryCount = 0
                        session.lastProgressAtMs = System.currentTimeMillis()
                        view?.evaluateJavascript(session.stealthJs, null)
                        inject2faScriptIntoTab(session)
                    }
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true && !stopRequested && twofaBatchRunning && session.stageState == TabStageState.RUNNING) {
                    val failUrl = request.url?.toString()
                    if (!failUrl.isNullOrBlank() && session.mainFrameRetryCount < 4) {
                        session.mainFrameRetryCount++
                        updateTabHeaderStatus(session, "↻ Net Retry ${session.mainFrameRetryCount}", "#FBBF24")
                        ui.postDelayed({
                            if (!stopRequested && twofaBatchRunning && session.stageState == TabStageState.RUNNING && session.webView === view) {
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

    private fun getTabCookieManager(session: WebViewTabSession): CookieManager {
        val wv = session.webView
        if (wv != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                return WebViewCompat.getProfile(wv).cookieManager
            } catch (_: Throwable) {
            }
        }
        return CookieManager.getInstance()
    }

    private fun getTabWebStorage(session: WebViewTabSession): WebStorage {
        val wv = session.webView
        if (wv != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                return WebViewCompat.getProfile(wv).webStorage
            } catch (_: Throwable) {
            }
        }
        return WebStorage.getInstance()
    }

    private fun inject2faScriptIntoTab(session: WebViewTabSession) {
        val wv = session.webView ?: return
        try {
            wv.evaluateJavascript(load2faAssetScript(), null)
        } catch (e: Exception) {
            updateTabHeaderStatus(session, "❌ Script Err", "#F87171")
        }
    }

    private fun startTabWatchdog(session: WebViewTabSession) {
        if (session.watchdogActive) return
        session.watchdogActive = true
        session.lastProgressAtMs = System.currentTimeMillis()
        session.watchdogRecoveryCount = 0

        lateinit var tick: Runnable
        tick = Runnable {
            val wv = session.webView
            if (stopRequested || !twofaBatchRunning || isFinishing || isDestroyed ||
                session.stageState != TabStageState.RUNNING || wv == null
            ) {
                session.watchdogActive = false
                return@Runnable
            }

            val curUrl = wv.url.orEmpty().lowercase()
            if (curUrl.contains("muse.ai") || curUrl.contains("meta.com") || curUrl.contains("meta.ai") || curUrl.contains("facebook.com")) {
                try {
                    wv.evaluateJavascript("(function(){return window.__metaAi2faExtInjected===true?'1':'0';})();") { res ->
                        if (!stopRequested && twofaBatchRunning && session.stageState == TabStageState.RUNNING && session.webView === wv) {
                            val clean = res?.replace("\"", "")?.trim()
                            if (clean != "1") {
                                wv.evaluateJavascript(session.stealthJs, null)
                                inject2faScriptIntoTab(session)
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }

            if (session.museLoginReady && !fk2faBatchAuthorized) {
                session.lastProgressAtMs = System.currentTimeMillis()
                session.watchdogRecoveryCount = 0
                ui.postDelayed(tick, 4000L)
                return@Runnable
            }

            val idleMs = System.currentTimeMillis() - session.lastProgressAtMs
            if (idleMs > 28_000L) {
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

            ui.postDelayed(tick, 4000L)
        }
        ui.postDelayed(tick, 4500L)
    }

    private fun updateTabHeaderStatus(session: WebViewTabSession, label: String, colorHex: String) {
        val shortEmail = session.email.substringBefore("@").take(10)
        session.lastStatusText = label
        ui.post {
            session.tvHeader.text = "T${session.tabIndex + 1}•$shortEmail • $label"
            session.tvHeader.setTextColor(Color.parseColor(colorHex))
        }
    }

    private fun reloadAllActiveTabs() {
        val sessions = synchronized(activeTabSessions) { activeTabSessions.toList() }
        if (sessions.isEmpty()) {
            Toast.makeText(this, "রিলোড করার মতো অ্যাক্টিভ ট্যাব নেই!", Toast.LENGTH_SHORT).show()
            return
        }
        var reloaded = 0
        for (s in sessions) {
            if (s.stageState == TabStageState.RUNNING) {
                val wv = s.webView
                if (wv != null) {
                    val cur = wv.url
                    if (cur.isNullOrBlank() || cur == "about:blank") {
                        wv.loadUrl(MUSE_START_URL, buildViaBrowserHeaders())
                    } else {
                        wv.reload()
                    }
                    reloaded++
                }
            }
        }
        if (reloaded > 0) {
            setCreateTicker("↻ $reloaded টি অ্যাক্টিভ ট্যাব রিলোড করা হয়েছে।", "#67E8F9")
        }
    }

    // ==========================================
    // 🚀 STEP 1 (PARALLEL MUSE CREATE 6-OTP + PASSWORD RESET 8-OTP) -> STEP 2 (MUSE LOGIN + FK 2FA + MOBILE + SECRET KEY + DEL MAIL)
    // ==========================================
    private fun startFullCreateAnd2faPipeline() {
        if (isCreatingBatch || isStartingClear) {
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

        val proxyCfg = loadSavedProxyConfig()
        prefs.edit().putInt(KEY_BATCH_COUNT, rawBatch).apply()
        mergeExtStorageJson(JSONObject().apply {
            put("saved_pass", password)
            put("selected_country", getSelectedPhoneCountryKey())
            put("completed_2fa_numbers", JSONArray())
            put("email_list", JSONArray())
            put("email_list_raw", "")
            put("current_2fa_phone", "")
            put("captured_secret_key", "")
        })

        stopRequested = false
        isCreatingBatch = true
        activeStage1ProxyLabel = ""
        interruptActiveBatchThreads()
        synchronized(latestCreatedEmails) {
            latestCreatedEmails.clear()
        }
        prefs.edit().putString(KEY_CREATED_EMAILS, "").apply()
        if (::final2faCard.isInitialized) {
            final2faCard.visibility = View.GONE
            etFinal2faNumbers.setText("")
            btnCopyFinalNumbers.visibility = View.GONE
            tvFinal2faTitle.text = "✅ Completed 2FA Accounts (0)"
        }
        updateCompactSummaryButtons()
        refreshCreateUi()

        val d = resources.displayMetrics.density
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        val emails = java.util.concurrent.atomic.AtomicReferenceArray<String>(rawBatch)
        for (idx in 0 until rawBatch) {
            emails.set(idx, "")
        }
        val threadRegions = List(rawBatch) { resolveMetaJurisdictionForThread() }
        val rowViews = mutableListOf<TextView>()

        parallelRowsContainer.removeAllViews()
        parallelRowsContainer.visibility = View.VISIBLE

        for (i in 0 until rawBatch) {
            val tv = TextView(this).apply {
                text = "⏳ [T${i + 1}•${threadRegions[i]}] Temp Mail তৈরি হচ্ছে... • Waiting..."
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
                        AlertDialog.Builder(this@MetaAiActivity)
                            .setTitle("Thread ${i + 1} Status")
                            .setMessage(fullMsg)
                            .setPositiveButton("Copy") { _, _ ->
                                copyTextToClipboard("Thread${i + 1}Log", fullMsg, "✅ কপি হয়েছে!")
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
                if (index in rowViews.indices) {
                    val mailLabel = emails.get(index).takeIf { !it.isNullOrEmpty() } ?: "Temp Mail"
                    rowViews[index].text = "$icon [T${index + 1}•${threadRegions[index]}] $mailLabel\n   ↳ $detail"
                    rowViews[index].setTextColor(Color.parseColor(colorHex))
                }
            }
        }

        val createdCount = AtomicInteger(0)
        val resetOkCount = AtomicInteger(0)

        fun refreshStage1Header() {
            val c = createdCount.get()
            val r = resetOkCount.get()
            ui.post {
                tvStage1Status.text = "⚡ Step 1 (Parallel): Muse Created $c/$rawBatch • Pass Reset OK: $r/$rawBatch"
                tvStage1Status.setTextColor(Color.parseColor("#38BDF8"))
                updateCompactSummaryButtons()
            }
        }

        refreshStage1Header()
        setStage3Indicator("🔐 Step 2 (Muse Login → FK 2FA → Del Mail): Waiting for Step 1...", "#94A3B8")

        val coordinator = Thread {
            var stage1ProxyClient: OkHttpClient? = null
            try {
                if (proxyCfg.isValid()) {
                    ui.post {
                        tvStage1Status.text = "⚡ Step 1: 🔌 Proxy কানেক্ট হচ্ছে (${proxyCfg.host}:${proxyCfg.port})..."
                        tvStage1Status.setTextColor(Color.parseColor("#FBBF24"))
                        tvProxyStatus.text = "🔌 Proxy কানেক্ট হচ্ছে (${proxyCfg.host}:${proxyCfg.port})..."
                        tvProxyStatus.setTextColor(Color.parseColor("#FBBF24"))
                    }
                    setCreateTicker("🔌 Proxy কানেক্ট হচ্ছে (${proxyCfg.host}:${proxyCfg.port})...", "#FBBF24")
                    val proxyTest = NewFacebookEngine.testProxy(proxyCfg)
                    if (!proxyTest.ok || stopRequested) {
                        isCreatingBatch = false
                        activeStage1ProxyLabel = ""
                        val errMsg = if (stopRequested) "Stopped" else proxyTest.error
                        setCreateTicker("❌ Proxy কানেক্ট হয়নি: $errMsg — Create বন্ধ রয়েছে।", "#F87171")
                        for (i in 0 until rawBatch) {
                            updateRow(i, "❌", "Proxy Connect Failed: $errMsg", "#F87171")
                        }
                        ui.post {
                            tvStage1Status.text = "⚡ Step 1: ❌ Proxy Connect Failed"
                            tvStage1Status.setTextColor(Color.parseColor("#F87171"))
                            tvProxyStatus.text = "❌ Proxy Connect Failed: $errMsg"
                            tvProxyStatus.setTextColor(Color.parseColor("#F87171"))
                            Toast.makeText(this@MetaAiActivity, "❌ Proxy কানেক্ট ব্যর্থ: $errMsg", Toast.LENGTH_LONG).show()
                            refreshCreateUi()
                        }
                        return@Thread
                    }
                    if (proxyTest.countryLabel.isNotEmpty() && proxyTest.countryLabel != proxyCfg.lastCountry) {
                        prefs.edit().putString(KEY_PROXY_COUNTRY, proxyTest.countryLabel).apply()
                    }
                    activeStage1ProxyLabel = proxyTest.countryLabel.ifEmpty { "${proxyCfg.host}:${proxyCfg.port}" }
                    stage1ProxyClient = NewFacebookEngine.buildClient(null, proxyCfg)
                    ui.post { updateCompactSummaryButtons() }
                    setCreateTicker(
                        "✅ Proxy Connected: ${proxyTest.countryLabel} (${proxyTest.ip}) — Create ও Forgot Pass চলবে!",
                        "#34D399"
                    )
                } else {
                    activeStage1ProxyLabel = ""
                    ui.post { updateCompactSummaryButtons() }
                }

                val proxyTag = if (activeStage1ProxyLabel.isNotEmpty()) " [Proxy ON: $activeStage1ProxyLabel]" else ""
                setCreateTicker(
                    "🚀 $rawBatch টি প্যারালাল থ্রেডে$proxyTag Temp Mail (temp-mail.io) ও Muse Create + Pass Reset চলছে...",
                    "#38BDF8"
                )

                val latch = CountDownLatch(rawBatch)
                for (i in 0 until rawBatch) {
                    val worker = Thread {
                        try {
                            if (i > 0) {
                                try {
                                    Thread.sleep(i * 550L)
                                } catch (_: InterruptedException) {
                                    return@Thread
                                }
                            }
                            if (stopRequested) {
                                updateRow(i, "⏹", "Stopped", "#94A3B8")
                                return@Thread
                            }
                            updateRow(i, "📧", "Creating temp-mail.io account...", "#67E8F9")
                            val mailAcc = MetaCreator.createTempMailAccount()
                            if (mailAcc == null) {
                                updateRow(i, "❌", "Temp Mail (temp-mail.io) তৈরি ব্যর্থ!", "#F87171")
                                return@Thread
                            }
                            if (stopRequested) {
                                updateRow(i, "⏹", "Stopped", "#94A3B8")
                                return@Thread
                            }
                            val email = mailAcc.email
                            emails.set(i, email)
                            val regionCode = threadRegions[i]
                            val museSess = MetaCreator.buildMusePySession(museCookie)
                            if (museSess == null) {
                                updateRow(i, "❌", "Invalid Muse Cookie (No CSRF)", "#F87171")
                                return@Thread
                            }

                            // =====================================================
                            // PART A: MUSE ACCOUNT CREATE (muse.py)
                            // 1) send-otp -> 2) 6-Digit Create OTP -> 3) confirm-otp -> 4) register-completion
                            // =====================================================
                            updateRow(i, "📨", "Muse Send OTP [$regionCode]...", "#67E8F9")
                            var sendRes = MetaCreator.musePySendOtp(museSess, email, regionCode, stage1ProxyClient)
                            if (!sendRes.ok && !stopRequested) {
                                try {
                                    Thread.sleep(1000L)
                                } catch (_: InterruptedException) {
                                    return@Thread
                                }
                                sendRes = MetaCreator.musePySendOtp(museSess, email, regionCode, stage1ProxyClient)
                            }
                            if (!sendRes.ok) {
                                updateRow(i, "❌", "Muse Send Fail: ${sendRes.message}", "#F87171")
                                return@Thread
                            }

                            updateRow(i, "⏳", "Waiting 6-Digit Create OTP...", "#FBBF24")
                            try {
                                Thread.sleep(3000L)
                            } catch (_: InterruptedException) {
                                updateRow(i, "⏹", "Stopped", "#94A3B8")
                                return@Thread
                            }

                            var accountCreated = false
                            var usedCreateOtp = ""
                            var createFailReason = ""
                            val triedCreateCodes = mutableSetOf<String>()
                            val maxCreateAttempts = 14

                            for (attempt in 1..maxCreateAttempts) {
                                if (stopRequested) break
                                updateRow(i, "📩", "Create 6-OTP Check ($attempt/$maxCreateAttempts)...", "#67E8F9")

                                val mailRes = MetaCreator.fetchMuseCreateOtpFromTempMail(
                                    this@MetaAiActivity,
                                    email,
                                    triedCreateCodes
                                )
                                if (!mailRes.ok && mailRes.error.isNotEmpty()) {
                                    createFailReason = "Mail Error: ${mailRes.error}"
                                } else if (mailRes.ok && mailRes.loginOtp.isNotEmpty()) {
                                    val createOtp = mailRes.loginOtp
                                    triedCreateCodes.add(createOtp)
                                    updateRow(i, "🔑", "Confirming 6-Digit OTP ($createOtp)...", "#38BDF8")

                                    val confRes = MetaCreator.musePyConfirmOtp(museSess, createOtp, stage1ProxyClient)
                                    if (confRes.ok) {
                                        updateRow(i, "📝", "Registering Account (Bhai Arafat)...", "#38BDF8")
                                        val regRes = MetaCreator.musePyRegisterCompletion(
                                            museSess,
                                            "Bhai",
                                            "Arafat",
                                            "2004-11-27",
                                            stage1ProxyClient
                                        )
                                        if (regRes.ok) {
                                            accountCreated = true
                                            usedCreateOtp = createOtp
                                            createdCount.incrementAndGet()
                                            refreshStage1Header()
                                            updateRow(i, "✅", "Muse Created ($createOtp)! Starting Pass Reset...", "#34D399")
                                            break
                                        } else {
                                            createFailReason = "Register Fail: ${regRes.message}"
                                            updateRow(i, "❌", createFailReason, "#F87171")
                                            break
                                        }
                                    } else {
                                        val msgLower = confRes.message.lowercase()
                                        val isFatalConfirm = msgLower.contains("http 403") ||
                                            msgLower.contains("http 401") ||
                                            msgLower.contains("registrationblocked") ||
                                            msgLower.contains("registrationdisabled") ||
                                            msgLower.contains("authflowexpired") ||
                                            msgLower.contains("toomanyattempts") ||
                                            msgLower.contains("completionhandleinvalid")
                                        if (isFatalConfirm) {
                                            createFailReason = "Confirm Fail: ${confRes.message}"
                                            updateRow(i, "❌", createFailReason, "#F87171")
                                            break
                                        }
                                        createFailReason = "Confirm Retry (${confRes.message})"
                                        updateRow(i, "⚠️", createFailReason, "#FBBF24")
                                    }
                                }

                                if (attempt < maxCreateAttempts && !stopRequested) {
                                    try {
                                        Thread.sleep(2800L)
                                    } catch (_: InterruptedException) {
                                        break
                                    }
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
                                return@Thread
                            }

                            if (stopRequested) {
                                updateRow(i, "⏹", "Stopped", "#94A3B8")
                                return@Thread
                            }

                            // =====================================================
                            // PART B: META PASSWORD RESET (museReset.py)
                            // 1) handle-forgot-password -> 2) send-nonce -> 3) 8-Digit Reset OTP -> 4) validate-nonce -> 5) update-password
                            // =====================================================
                            try {
                                Thread.sleep(1200L)
                            } catch (_: InterruptedException) {
                                return@Thread
                            }

                            val resetSess = MetaCreator.MetaResetSession(stage1ProxyClient)
                            updateRow(i, "🔍", "Reset Step 1: Searching Account...", "#67E8F9")
                            var s1 = resetSess.step1HandleForgot(email)
                            if (!s1.ok && !stopRequested) {
                                for (retry in 1..2) {
                                    try {
                                        Thread.sleep(1500L)
                                    } catch (_: InterruptedException) {
                                        return@Thread
                                    }
                                    if (stopRequested) return@Thread
                                    s1 = resetSess.step1HandleForgot(email)
                                    if (s1.ok) break
                                }
                            }
                            if (!s1.ok) {
                                updateRow(i, "❌", "Reset Search Fail: ${s1.message}", "#F87171")
                                return@Thread
                            }

                            updateRow(i, "📨", "Reset Step 2: Sending 8-Digit Reset OTP...", "#67E8F9")
                            var s2 = resetSess.step2SendNonce()
                            if (!s2.ok && !stopRequested) {
                                try {
                                    Thread.sleep(1200L)
                                } catch (_: InterruptedException) {
                                    return@Thread
                                }
                                if (!stopRequested) {
                                    s2 = resetSess.step2SendNonce()
                                }
                            }
                            if (!s2.ok) {
                                updateRow(i, "❌", "Reset Send OTP Fail: ${s2.message}", "#F87171")
                                return@Thread
                            }

                            updateRow(i, "⏳", "Waiting 8-Digit Reset OTP...", "#FBBF24")
                            try {
                                Thread.sleep(3200L)
                            } catch (_: InterruptedException) {
                                updateRow(i, "⏹", "Stopped", "#94A3B8")
                                return@Thread
                            }

                            var passwordResetOk = false
                            var resetFailReason = ""
                            val triedResetCodes = mutableSetOf<String>()
                            if (usedCreateOtp.isNotEmpty()) triedResetCodes.add(usedCreateOtp)
                            val maxResetAttempts = 15

                            for (attempt in 1..maxResetAttempts) {
                                if (stopRequested) break
                                updateRow(i, "📩", "Reset 8-OTP Check ($attempt/$maxResetAttempts)...", "#67E8F9")

                                val resetMailRes = MetaCreator.fetchMetaResetOtpFromTempMail(
                                    this@MetaAiActivity,
                                    email,
                                    triedResetCodes
                                )
                                if (resetMailRes.checkpointDetected) {
                                    resetFailReason = "Account Checkpointed (Confirm Human)"
                                    updateRow(i, "⚠️", resetFailReason, "#F87171")
                                    break
                                } else if (!resetMailRes.ok && resetMailRes.error.isNotEmpty()) {
                                    resetFailReason = "Reset Mail Error: ${resetMailRes.error}"
                                } else if (resetMailRes.ok && resetMailRes.loginOtp.isNotEmpty()) {
                                    val resetOtp = resetMailRes.loginOtp
                                    triedResetCodes.add(resetOtp)
                                    updateRow(i, "🔐", "Verifying 8-Digit OTP ($resetOtp)...", "#38BDF8")

                                    val s3 = resetSess.step3ValidateNonce(resetOtp)
                                    if (s3.ok) {
                                        updateRow(i, "🔒", "Updating Password → $password...", "#C4B5FD")
                                        val s4 = resetSess.step4UpdatePassword(password)
                                        if (s4.ok) {
                                            passwordResetOk = true
                                            resetOkCount.incrementAndGet()
                                            synchronized(latestCreatedEmails) {
                                                latestCreatedEmails.add(email)
                                                prefs.edit()
                                                    .putString(KEY_CREATED_EMAILS, latestCreatedEmails.joinToString("\n"))
                                                    .apply()
                                            }
                                            refreshStage1Header()
                                            updateRow(
                                                i,
                                                "🎉",
                                                "Created ($usedCreateOtp) + Pass Reset ($resetOtp) OK!",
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
                                }

                                if (attempt < maxResetAttempts && !stopRequested) {
                                    try {
                                        Thread.sleep(3000L)
                                    } catch (_: InterruptedException) {
                                        break
                                    }
                                }
                            }

                            if (!passwordResetOk && !stopRequested) {
                                updateRow(
                                    i,
                                    "❌",
                                    resetFailReason.ifEmpty { "Pass Reset Failed (No 8-Digit OTP)" },
                                    "#F87171"
                                )
                            }
                        } catch (e: Exception) {
                            updateRow(i, "❌", "Error: ${e.message}", "#F87171")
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

                // Forgot Password complete -> immediately turn Proxy OFF before Stage 2 (Muse Login + FK 2FA)
                activeStage1ProxyLabel = ""
                try {
                    stage1ProxyClient?.connectionPool?.evictAll()
                } catch (_: Exception) {
                }
                stage1ProxyClient = null

                val readyEmails = synchronized(latestCreatedEmails) { latestCreatedEmails.toList() }
                isCreatingBatch = false

                ui.post {
                    updateCompactSummaryButtons()
                    if (stopRequested) {
                        setCreateTicker("⏹ প্রসেস থামানো হয়েছে।", "#FBBF24")
                        refreshCreateUi()
                    } else if (readyEmails.isEmpty()) {
                        tvStage1Status.text = "⚡ Step 1: ❌ 0/$rawBatch টি অ্যাকাউন্ট Create + Password Reset সফল হয়নি"
                        tvStage1Status.setTextColor(Color.parseColor("#F87171"))
                        setCreateTicker("❌ কোনো অ্যাকাউন্টে Create ও Password Reset সম্পন্ন হয়নি। Muse Cookie চেক করুন।", "#F87171")
                        refreshCreateUi()
                    } else {
                        tvStage1Status.text = "⚡ Step 1: ✅ ${readyEmails.size}/$rawBatch Created & Password Reset Done!"
                        tvStage1Status.setTextColor(Color.parseColor("#4ADE80"))
                        if (proxyCfg.isValid()) {
                            tvProxyStatus.text = "🔒 Proxy: Auto OFF — এখন Direct মোডে Muse Login ও FK 2FA চলবে"
                            tvProxyStatus.setTextColor(Color.parseColor("#C4B5FD"))
                        }
                        launchStage2WebView2faForEmails(readyEmails, password)
                    }
                }
            } catch (e: Exception) {
                isCreatingBatch = false
                setCreateTicker("❌ Error: ${e.message}", "#F87171")
                ui.post { refreshCreateUi() }
            } finally {
                activeStage1ProxyLabel = ""
                try {
                    stage1ProxyClient?.connectionPool?.evictAll()
                } catch (_: Exception) {
                }
                stage1ProxyClient = null
                synchronized(activeBatchThreads) {
                    activeBatchThreads.clear()
                }
                ui.post { updateCompactSummaryButtons() }
            }
        }
        activeBatchThreads.add(coordinator)
        coordinator.start()
    }

    private fun launchStage2WebView2faForEmails(emails: List<String>, password: String) {
        if (emails.isEmpty() || stopRequested) {
            refreshCreateUi()
            return
        }

        val emailArr = JSONArray()
        emails.forEach { emailArr.put(it) }

        val patch = JSONObject().apply {
            put("active_mode", MODE_SETUP_2FA)
            put("is_running", false)
            put("twofa_running", true)
            put("auto_step", "1")
            put("email_list_raw", emails.joinToString("\n"))
            put("saved_pass", password)
            put("email_list", emailArr)
            put("email_index", 0)
            put("current_2fa_phone", "")
            put("captured_secret_key", "")
            put("saved_device_name", "Smart Earning Z")
            put("selected_country", getSelectedPhoneCountryKey())
            put("completed_2fa_numbers", JSONArray())
        }
        mergeExtStorageJson(patch)

        destroyAllTabSessionsAndProfilesSync()
        fk2faBatchAuthorized = false
        twofaBatchRunning = true
        twofaBatchTotal = emails.size
        twofaCleanupScheduled = false
        focusedTabIndex = -1
        multiProfileFallbackQueue.clear()
        multiProfileFallbackPassword = password
        isStartingClear = true
        refreshCreateUi()

        val total = emails.size
        setStage3Indicator(
            "🔐 Step 2 ($total Isolated Tabs): 🧹 Preparing...",
            "#C4B5FD"
        )
        setCreateTicker(
            "🧹 আগের সেশন ক্লিয়ার করে $total টি আলাদা ট্যাবে একসাথে Muse Login ও FK 2FA শুরু হচ্ছে...",
            "#C4B5FD"
        )

        clearAllLeftoverWebViewDataBeforeStart {
            isStartingClear = false
            if (stopRequested || isFinishing || isDestroyed || !twofaBatchRunning) {
                refreshCreateUi()
                return@clearAllLeftoverWebViewDataBeforeStart
            }
            refreshCreateUi()
            spawnConcurrentTabGrid(emails, password)
        }
    }

    private fun spawnConcurrentTabGrid(emails: List<String>, password: String) {
        if (isFinishing || isDestroyed || stopRequested) return

        val multiProfileSupported = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        val launchEmails = if (multiProfileSupported) {
            emails
        } else {
            // Fallback only if device WebView lacks MULTI_PROFILE isolation
            multiProfileFallbackQueue.clear()
            if (emails.size > 1) {
                multiProfileFallbackQueue.addAll(emails.drop(1))
            }
            setCreateTicker("⚠️ Multi-Profile অসমর্থিত হওয়ায় ১টি ট্যাবে একের পর এক চলছে...", "#FBBF24")
            listOf(emails.first())
        }

        val d = resources.displayMetrics.density
        tabsGridContainer.removeAllViews()
        tabsGridContainer.visibility = View.VISIBLE
        tvEmptyWebTabs.visibility = View.GONE

        val createdSessions = mutableListOf<WebViewTabSession>()
        for ((idx, mail) in launchEmails.withIndex()) {
            createdSessions.add(createAndConfigureTabSession(idx, mail, password))
        }
        synchronized(activeTabSessions) {
            activeTabSessions.clear()
            activeTabSessions.addAll(createdSessions)
        }

        // Arrange 1..5 tabs cleanly in grid rows (1 col for 1 tab; 2 cols for 2..5 tabs)
        val chunks = if (createdSessions.size == 1) {
            listOf(createdSessions)
        } else {
            createdSessions.chunked(2)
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

            // Keep odd slot same width in 2-col layout (3 or 5 tabs) so page scales uniformly
            if (createdSessions.size > 1 && chunk.size == 1) {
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

        switchTab("webview")
        tabsGridContainer.post {
            for (s in createdSessions) {
                applyResponsiveTabScale(s)
            }
        }
        updateMultiTabCountersUi()

        // Ensure each tab clears its own Profile CookieManager & starts Muse with gentle staggering
        for (sess in createdSessions) {
            val wv = sess.webView ?: continue
            val cm = getTabCookieManager(sess)
            val ws = getTabWebStorage(sess)
            val startDelayMs = sess.tabIndex * 600L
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
                        if (!stopRequested && twofaBatchRunning && sess.stageState == TabStageState.RUNNING && sess.webView === wv) {
                            applyResponsiveTabScale(sess)
                            updateTabHeaderStatus(sess, "Muse Login...", "#67E8F9")
                            sess.lastProgressAtMs = System.currentTimeMillis()
                            wv.loadUrl(MUSE_START_URL, buildViaBrowserHeaders())
                            startTabWatchdog(sess)
                        }
                    }, startDelayMs)
                }
            } catch (_: Exception) {
                ui.postDelayed({
                    if (!stopRequested && twofaBatchRunning && sess.stageState == TabStageState.RUNNING && sess.webView === wv) {
                        applyResponsiveTabScale(sess)
                        updateTabHeaderStatus(sess, "Muse Login...", "#67E8F9")
                        sess.lastProgressAtMs = System.currentTimeMillis()
                        wv.loadUrl(MUSE_START_URL, buildViaBrowserHeaders())
                        startTabWatchdog(sess)
                    }
                }, startDelayMs)
            }
        }
    }

    private fun stopAllProcesses() {
        stopRequested = true
        isCreatingBatch = false
        twofaBatchRunning = false
        fk2faBatchAuthorized = false
        twofaCleanupScheduled = false
        activeStage1ProxyLabel = ""
        multiProfileFallbackQueue.clear()
        interruptActiveBatchThreads()
        destroyAllTabSessionsAndProfilesSync()

        val patch = JSONObject().apply {
            put("active_mode", MODE_IDLE)
            put("is_running", false)
            put("twofa_running", false)
            put("auto_step", "1")
        }
        mergeExtStorageJson(patch)
        setCreateTicker("⏹ সব প্রসেস ও ট্যাব থামানো হয়েছে।", "#94A3B8")
        refreshCreateUi()
    }

    private fun setStage3Indicator(text: String, colorHex: String) {
        ui.post {
            if (::tvStage3Status.isInitialized) {
                tvStage3Status.text = text
                tvStage3Status.setTextColor(Color.parseColor(colorHex))
            }
        }
    }

    private fun destroySingleTabWebViewAndProfile(session: WebViewTabSession) {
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
        deleteAllIncogProfiles()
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
                    if (lower.contains("incog_") && keepProfileNames.none { child.name.contains(it) }) {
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

    private fun deleteAllIncogProfiles() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
        try {
            val store = ProfileStore.getInstance()
            val names = try {
                store.allProfileNames.toList()
            } catch (_: Throwable) {
                emptyList()
            }
            for (name in names) {
                if (name.startsWith("incog_")) {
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
                deleteAllIncogProfiles()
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
        ui.post { refreshCreateUi() }
    }

    private fun refreshCreateUi() {
        if (!::tvStage3Status.isInitialized) return
        val state = readExtStorageJson()
        val mode = state.optString("active_mode", MODE_IDLE)
        val activeSessionsCopy = synchronized(activeTabSessions) { activeTabSessions.toList() }
        val twofaActive = twofaBatchRunning || (state.optBoolean("twofa_running", false) && mode == MODE_SETUP_2FA)
        val anyRunning = isCreatingBatch || twofaActive

        val emailListArr = state.optJSONArray("email_list") ?: JSONArray()
        val twofaTotal = if (twofaBatchTotal > 0) twofaBatchTotal else emailListArr.length()
        val doneTabs = activeSessionsCopy.count { it.stageState == TabStageState.DONE }

        val numbersArr = state.optJSONArray("completed_2fa_numbers") ?: JSONArray()
        val finalNumbers = mutableListOf<String>()
        for (i in 0 until numbersArr.length()) {
            val n = numbersArr.optString(i, "").trim()
            if (n.isNotEmpty()) finalNumbers.add(n)
        }

        btnStopCreate.visibility = if (anyRunning) View.VISIBLE else View.GONE
        btnStartCreate.isEnabled = !anyRunning && !isStartingClear
        btnStartCreate.alpha = if (btnStartCreate.isEnabled) 1f else 0.55f
        updateCompactSummaryButtons()

        if (twofaActive) {
            val runningTabs = activeSessionsCopy.count { it.stageState == TabStageState.RUNNING }
            tvStage3Status.text = "🔐 Step 2 (${activeSessionsCopy.size} Tabs Parallel): 🔄 $runningTabs Active • ✅ ${maxOf(doneTabs, finalNumbers.size)}/$twofaTotal"
            tvStage3Status.setTextColor(Color.parseColor("#C4B5FD"))
        } else if (twofaTotal > 0 && finalNumbers.isNotEmpty() && !isCreatingBatch) {
            tvStage3Status.text = "🔐 Step 2 (Multi-Tab): ✅ ${finalNumbers.size} / $twofaTotal Complete"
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
        val showGate = twofaBatchRunning && !stopRequested && !fk2faBatchAuthorized && readyCount > 0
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
        if (!twofaBatchRunning || stopRequested || isFinishing || isDestroyed) return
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
        setCreateTicker(
            "🚀 START FK 2FA ক্লিক হয়েছে ($startedCount ট্যাব) — এখন FK 2FA → Number → Key → Del Mail চলবে!",
            "#C4B5FD"
        )
        updateMultiTabCountersUi()
    }

    private fun setCreateTicker(msg: String, colorHex: String) {
        ui.post {
            tvCreateTicker.text = msg
            tvCreateTicker.setTextColor(Color.parseColor(colorHex))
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
    // 🌉 PER-TAB @JavascriptInterface BRIDGE (STRICTLY ISOLATED PER TAB)
    // ==========================================
    private inner class TabMetaAiBridge(private val session: WebViewTabSession) {

        @JavascriptInterface
        fun storageGet(): String {
            synchronized(session.lock) {
                val active = !stopRequested && twofaBatchRunning && session.stageState == TabStageState.RUNNING
                return JSONObject().apply {
                    put("active_mode", if (active) MODE_SETUP_2FA else MODE_IDLE)
                    put("twofa_running", active)
                    put("fk2fa_authorized", fk2faBatchAuthorized)
                    put("auto_step", session.autoStep)
                    put("saved_pass", session.password)
                    put("email_list", JSONArray().put(session.email))
                    put("email_index", 0)
                    put("current_2fa_phone", session.current2faPhone)
                    put("captured_secret_key", session.capturedSecretKey)
                    put("saved_device_name", "Smart Earning Z")
                    put("selected_country", getSelectedPhoneCountryKey())
                }.toString()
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
                if (!stopRequested && twofaBatchRunning && session.stageState == TabStageState.RUNNING) {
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
                if (!stopRequested && twofaBatchRunning && session.stageState == TabStageState.RUNNING) {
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
                    if (!stopRequested && twofaBatchRunning && session.stageState == TabStageState.RUNNING && session.webView === wv) {
                        wv.loadUrl(MUSE_START_URL, buildViaBrowserHeaders())
                    }
                }
            }
        }

        @JavascriptInterface
        fun onMuseLoginReady() {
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
                    refreshCreateUi()
                    setCreateTicker(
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
            setCreateTicker("[T${session.tabIndex + 1}] $clean", "#C4B5FD")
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
                if (stopRequested || !twofaBatchRunning || isFinishing || isDestroyed) return@post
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

                val digitsOnly = rawPhone.trim().replace(Regex("[^0-9]"), "")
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

                ui.post { refreshCreateUi() }
                val summaryPhone = if (formattedPhone.isNotEmpty()) formattedPhone else session.email
                handleSingleTabFinished(
                    session = session,
                    isDone = true,
                    detailLine = "✅ COMPLETE\n$summaryPhone\n2FA + Mail Del OK"
                )
            }
        }
    }

    private fun handleSingleTabFinished(session: WebViewTabSession, isDone: Boolean, detailLine: String) {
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

        val sessionsCopy = synchronized(activeTabSessions) { activeTabSessions.toList() }
        val anyStillRunning = sessionsCopy.any { it.stageState == TabStageState.RUNNING }

        if (!anyStillRunning) {
            // If legacy WebView fallback has queued emails, run next in a fresh single tab
            val nextFallback = synchronized(multiProfileFallbackQueue) {
                if (multiProfileFallbackQueue.isNotEmpty()) multiProfileFallbackQueue.removeAt(0) else null
            }
            if (nextFallback != null && !stopRequested && !isFinishing && !isDestroyed) {
                destroyAllTabSessionsAndProfilesSync()
                clearAllLeftoverWebViewDataBeforeStart {
                    if (!stopRequested && twofaBatchRunning && !isFinishing && !isDestroyed) {
                        spawnConcurrentTabGrid(listOf(nextFallback), multiProfileFallbackPassword)
                    }
                }
                return
            }

            if (twofaCleanupScheduled) return
            twofaCleanupScheduled = true
            setCreateTicker("🎉 সব ট্যাবের কাজ শেষ! সব ট্যাব রিমুভ ও ক্লিয়ার হচ্ছে...", "#4ADE80")
            ui.postDelayed({
                if (isFinishing || isDestroyed) return@postDelayed
                destroyAllTabSessionsAndProfilesSync()
                completeStage3Batch(twofaBatchTotal)
            }, 900L)
        }
    }

    private fun completeStage3Batch(total: Int) {
        twofaBatchRunning = false
        fk2faBatchAuthorized = false
        twofaCleanupScheduled = false
        val latest = readExtStorageJson()
        val finalArr = latest.optJSONArray("completed_2fa_numbers") ?: JSONArray()
        val finalNumbers = mutableListOf<String>()
        for (i in 0 until finalArr.length()) {
            val n = finalArr.optString(i, "").trim()
            if (n.isNotEmpty()) finalNumbers.add(n)
        }

        mergeExtStorageJson(JSONObject().apply {
            put("twofa_running", false)
            put("active_mode", MODE_IDLE)
            put("auto_step", "1")
            put("captured_secret_key", "")
        })
        refreshCreateUi()

        setStage3Indicator(
            "🔐 Step 2 (Multi-Tab): ✅ ${finalNumbers.size} / $total Complete!",
            "#4ADE80"
        )

        if (finalNumbers.isNotEmpty()) {
            val joined = finalNumbers.joinToString("\n")
            copyTextToClipboard(
                "MetaAi2faAccounts",
                joined,
                "🎉 সব কাজ শেষ! ${finalNumbers.size}টি অ্যাকাউন্ট (Number\\tPass\\t2FA) অটো Copy হয়েছে!"
            )
            setCreateTicker(
                "🎉 সব কমপ্লিট ও সব ট্যাব রিমুভ! ${finalNumbers.size}টি অ্যাকাউন্ট নিচে শো করছে ও Copy হয়েছে।",
                "#4ADE80"
            )
        } else {
            setCreateTicker("⚠️ প্রসেস শেষ হয়েছে ও সব ট্যাব রিমুভ হয়েছে।", "#FBBF24")
        }
        switchTab("create")
    }
}
