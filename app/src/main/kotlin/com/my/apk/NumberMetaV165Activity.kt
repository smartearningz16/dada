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
import android.webkit.HttpAuthHandler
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
import androidx.webkit.ProxyConfig as WebKitProxyConfig
import androidx.webkit.ProxyController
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicReferenceArray
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class NumberMetaV165Activity : AppCompatActivity() {

    private val webFileChooser = WebViewFileChooserHelper(this)

    data class MetaJurisdictionOption(
        val code: String,
        val flag: String,
        val name: String
    )

    companion object {
        private const val PREFS_NAME = "number_meta_v165_prefs"
        private const val KEY_FULL_COOKIE = "v165_full_cookie"
        private const val KEY_AUTO_COOKIE_MODE = "v165_auto_cookie_mode"
        private const val KEY_RAW_CURL = "v165_raw_curl"
        private const val KEY_CONFIG_JSON = "v165_config_json"
        private const val CONFIG_SCHEMA_VERSION = 2
        private const val KEY_META_JURISDICTION = "v165_jurisdiction"
        private const val KEY_BATCH_COUNT = "v165_batch_count"
        private const val KEY_CREATED_EMAILS = "v165_created_emails"
        private const val KEY_PROXY_HOST = "v165_proxy_host"
        private const val KEY_PROXY_PORT = "v165_proxy_port"
        private const val KEY_PROXY_USER = "v165_proxy_user"
        private const val KEY_PROXY_PASS = "v165_proxy_pass"
        private const val KEY_PROXY_COUNTRY = "v165_proxy_country"

        private const val KEY_STORAGE_JSON = "v165_ext_storage_json"
        private const val KEY_SELECTED_COUNTRY = "v165_selected_phone_country"
        private const val DEFAULT_PASSWORD = "MySecret@123"

        private const val JURISDICTION_RANDOM = "RANDOM"
        private const val MIN_BATCH = 1
        private const val MAX_BATCH = 2
        private const val INCOG_PROFILE_PREFIX = "incog_v165_"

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
            val userAgent: String,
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

        private fun createRandomIncognitoProfile(
            tabSlot: Int = 0,
            overrideUserAgent: String? = null
        ): IncognitoSessionProfile {
            val coreOptions = intArrayOf(4, 6, 8)
            val memOptions = intArrayOf(4, 6, 8)
            val charging = secureRandom.nextBoolean()
            val batteryPct = (32 + secureRandom.nextInt(63)) / 100.0
            val dischargingSec = if (charging) -1 else (4200 + secureRandom.nextInt(14400))
            val quotaMb = 256L + secureRandom.nextInt(320)
            val suffix = randomHexId(6)
            val finalUa = overrideUserAgent?.takeIf { it.isNotBlank() }
                ?: MetaCreator.randomV165UserAgentString()
            return IncognitoSessionProfile(
                profileName = "${INCOG_PROFILE_PREFIX}t${tabSlot}_${System.currentTimeMillis()}_$suffix",
                userAgent = finalUa,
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

    // Controls
    private lateinit var btnCookieSet: Button
    private lateinit var btnCountryDialog: Button
    private lateinit var btnSelectPhoneCountry: Button
    private lateinit var btnRandomPhoneCountry: Button
    private lateinit var etPassword: EditText
    private lateinit var etBatchCount: EditText
    private lateinit var btnPassBatchDialog: Button
    private lateinit var btnSettingMenuDialog: Button
    private lateinit var btnProxySet: Button
    private lateinit var btnStartCreate: Button
    private lateinit var btnViewEmails: Button
    private lateinit var btnStopCreate: Button

    // Timeline Box & Parallel Rows
    private lateinit var tvStage1Status: TextView
    private lateinit var tvStage3Status: TextView
    private lateinit var tvProxyStatus: TextView
    private lateinit var tvCreateTicker: TextView
    private lateinit var parallelRowsContainer: LinearLayout

    // Final Completed 2FA Accounts Card
    private lateinit var final2faCard: LinearLayout
    private lateinit var tvFinal2faTitle: TextView
    private lateinit var etFinal2faNumbers: EditText
    private lateinit var btnCopyFinalNumbers: Button

    // Email Approval Gate & Live Quota Strip (ONLY for 6. Number Meta V165, No Free Trial)
    private lateinit var tvV165QuotaBanner: TextView
    private lateinit var v165LockOverlay: FrameLayout
    private lateinit var tvV165LockBadge: TextView
    private lateinit var tvV165LockTitle: TextView
    private lateinit var tvV165LockMessage: TextView
    private lateinit var tvV165LockEmail: TextView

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

    // Tab 2: Multi-Tab Parallel WebView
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

    @Volatile
    private var activeStage1ProxyClient: OkHttpClient? = null

    @Volatile
    private var cachedProxyConfig: NewFacebookEngine.ProxyConfig? = null

    private val bgCleanupExecutor = Executors.newSingleThreadExecutor()
    private var focusedTabIndex: Int = -1
    private val activeTabSessions = Collections.synchronizedList(mutableListOf<WebViewTabSession>())
    private val multiProfileFallbackQueue = Collections.synchronizedList(mutableListOf<String>())
    private var multiProfileFallbackPassword: String = ""

    private data class Stage1BrowserSnapshot(
        val userAgent: String,
        val trustCookies: List<Pair<String, String>>
    )

    private val activeBatchThreads = Collections.synchronizedList(mutableListOf<Thread>())
    private val createdEmailsList = Collections.synchronizedList(mutableListOf<String>())
    private val stage1BrowserSnapshotByEmail = ConcurrentHashMap<String, Stage1BrowserSnapshot>()
    private lateinit var hiddenStage1Host: FrameLayout

    @Volatile
    private var activeStage1Runner: V165Stage1WebViewRunner? = null

    private fun isAutoCookieMode(): Boolean = prefs.getBoolean(KEY_AUTO_COOKIE_MODE, true)

    private fun saveAutoCollectedCookie(freshCookie: String) {
        val clean = MetaCreator.normalizeV165Cookie(freshCookie)
        if (clean.isEmpty()) return
        val cur = getSavedConfig()
        saveConfig(cur.copy(cookie = clean, cookieOverridden = false), prefs.getString(KEY_RAW_CURL, "").orEmpty())
        ui.post {
            if (!isFinishing && !isDestroyed) updateCompactSummaryButtons()
        }
    }

    private fun extractStage1TrustCookies(cookieStr: String): List<Pair<String, String>> {
        val allowedNames = setOf("datr", "ps_l", "ps_n", "sb", "meta_csrf", "wd", "dpr", "locale")
        val out = LinkedHashMap<String, String>()
        for (rawPart in cookieStr.split(";")) {
            val p = rawPart.trim()
            val eq = p.indexOf('=')
            if (eq > 0) {
                val name = p.substring(0, eq).trim()
                val value = p.substring(eq + 1).trim()
                if (name.lowercase(Locale.US) in allowedNames && value.isNotEmpty()) {
                    out[name] = value
                }
            }
        }
        return out.entries.map { it.key to it.value }
    }

    private fun seedStage1TrustCookies(cm: CookieManager, email: String) {
        val snapshot = stage1BrowserSnapshotByEmail[email] ?: return
        if (snapshot.trustCookies.isEmpty()) return
        val metaTargets = listOf(
            "https://auth.meta.com",
            "https://www.meta.com",
            "https://accountscenter.meta.com"
        )
        for ((name, value) in snapshot.trustCookies) {
            for (target in metaTargets) {
                try {
                    cm.setCookie(target, "$name=$value; Path=/; Domain=.meta.com; Secure")
                } catch (_: Exception) {
                }
            }
        }
        try {
            cm.flush()
        } catch (_: Exception) {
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
        renderEmptyWebTabsState()
        refreshCreateUi()
        refreshV165ApprovalUi()

        adminGuard = AdminControlManager.attachActivityGuard(
            activity = this,
            workKey = AdminControlManager.WORK_NUMBER_META_V165,
            allowSwitchWork = true
        )
        AdminControlManager.addV165ApprovalListener(v165ApprovalListener)
        ui.postDelayed(v165TickerRunnable, 30_000L)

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
        refreshV165ApprovalUi()
    }

    override fun onDestroy() {
        stopRequested = true
        twofaBatchRunning = false
        activeStage1ProxyLabel = ""
        releaseActiveStage1ProxyClient()
        ui.removeCallbacks(v165TickerRunnable)
        AdminControlManager.removeV165ApprovalListener(v165ApprovalListener)
        interruptActiveBatchThreads()
        adminGuard?.detach()
        adminGuard = null
        activeStage1Runner?.destroySync()
        activeStage1Runner = null
        destroyAllTabSessionsAndProfilesSync()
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

    // ==========================================
    // UI SETUP (TIMELINE + CUSTOM PASSWORD + MULTI-TAB WEBVIEW)
    // ==========================================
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
            layoutParams = FrameLayout.LayoutParams(
                (360 * d).toInt(),
                (640 * d).toInt()
            )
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

        val btnBack = Button(this).apply {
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
            layoutParams = LinearLayout.LayoutParams((44 * d).toInt(), (44 * d).toInt()).apply {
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
            text = "6. NUMBER META V165"
            textSize = 14.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        titleCol.addView(TextView(this).apply {
            text = "V165 (1-2) → Custom Pass → Muse Login → FK 2FA → Del Mail"
            textSize = 10f
            setTextColor(Color.parseColor("#F59E0B"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        header.addView(titleCol)

        val btnSwitchWork = Button(this).apply {
            text = "⇄ Work"
            contentDescription = "Switch work"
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
                    Intent(this@NumberMetaV165Activity, WorkSelectorActivity::class.java)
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
        listOf("#F59E0B", "#10B981", "#06B6D4", "#8B5CF6").forEach { hex ->
            strip.addView(View(this).apply {
                setBackgroundColor(Color.parseColor(hex))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
        }
        outer.addView(strip)

        // 2-Mode Tab Bar
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#0D1214"))
            elevation = 0f
            outlineProvider = null
            setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
        }
        btnTabCreate = Button(this).apply {
            text = "🚀 CREATE & 2FA"
            textSize = 11.5f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            outlineProvider = null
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
            outlineProvider = null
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
        // PANEL 1: CREATE & AUTO 2FA + TIMELINE
        // ==============================
        scrollCreatePanel = ScrollView(this).apply {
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
        createRoot.addView(tvV165QuotaBanner)

        val formCreateCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }

        // Row 1: [🍪 Manual Cookie / cURL] [🌍 Meta Country]
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }

        btnCookieSet = Button(this).apply {
            textSize = 11.5f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1.15f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { showCookieAndCurlDialog() }
        }
        row1.addView(btnCookieSet)

        btnCountryDialog = Button(this).apply {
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
            layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f)
            setOnClickListener { showCountryDialog() }
        }
        row1.addView(btnCountryDialog)
        formCreateCard.addView(row1)

        // Row 2: [📱 Number Country Picker] + [🎲 Random]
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
            layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f).apply {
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
                (44 * d).toInt()
            )
            setOnClickListener {
                setSelectedPhoneCountry(CountryPhoneRegistry.RANDOM_COUNTRY_KEY)
                Toast.makeText(this@NumberMetaV165Activity, "🎲 Random Number Country চালু হয়েছে!", Toast.LENGTH_SHORT).show()
            }
        }
        phoneCountryRow.addView(btnRandomPhoneCountry)
        formCreateCard.addView(phoneCountryRow)

        // Row 3: [etPassword] + [etBatchCount (1-2)] + [🔑 Pass/Batch]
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
            setText(DEFAULT_PASSWORD)
            textSize = 12f
            typeface = monoFont
            setTextColor(Color.parseColor("#F1F5F9"))
            setHintTextColor(Color.parseColor("#64748B"))
            hint = "Custom Password"
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
        }
        passBatchRow.addView(etPassword)

        etBatchCount = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(1))
            isSingleLine = true
            gravity = Gravity.CENTER
            setText("1")
            textSize = 13f
            typeface = monoFont
            setTextColor(Color.parseColor("#38BDF8"))
            setHintTextColor(Color.parseColor("#64748B"))
            hint = "1-2"
            setBackgroundResource(R.drawable.bg_input_surface)
            layoutParams = LinearLayout.LayoutParams((48 * d).toInt(), (44 * d).toInt()).apply {
                marginEnd = (6 * d).toInt()
            }
        }
        passBatchRow.addView(etBatchCount)

        btnPassBatchDialog = Button(this).apply {
            text = "🔑 Pass/Batch"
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
                (44 * d).toInt()
            )
            setOnClickListener { showPasswordAndBatchDialog() }
        }
        passBatchRow.addView(btnPassBatchDialog)
        formCreateCard.addView(passBatchRow)

        // Row 4: [⚙️ Setting] + [🌐 Proxy Set]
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
            layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { showSettingHubDialog() }
        }
        settingsProxyRow.addView(btnSettingMenuDialog)

        btnProxySet = Button(this).apply {
            textSize = 11.5f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f)
            setOnClickListener { showProxyDialog() }
        }
        settingsProxyRow.addView(btnProxySet)
        formCreateCard.addView(settingsProxyRow)

        // Row 5: [🚀 CREATE & AUTO 2FA] + [📧 Emails] + [⏹ Stop]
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
            contentDescription = "Start Number Meta V165 create with custom password, Muse login and 2FA"
            textSize = 12f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { startFullCreateAnd2faPipeline() }
        }
        actionRow.addView(btnStartCreate)

        btnViewEmails = Button(this).apply {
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
                (48 * d).toInt()
            )
            setOnClickListener { showCreatedEmailsDialog() }
        }
        actionRow.addView(btnViewEmails)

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
                (48 * d).toInt()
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

        // Compact Live Timeline Status Box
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
            text = "⚡ Step 1 (Send OTP → Confirm OTP → Kadabra Register): Ready"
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
            text = "Status: Manual Cookie, Custom Password ও Batch (1-2) সেট করে CREATE & AUTO 2FA চাপুন।"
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
                    Toast.makeText(this@NumberMetaV165Activity, "কপি করার মতো কোনো অ্যাকাউন্ট নেই!", Toast.LENGTH_SHORT).show()
                } else {
                    copyTextToClipboard("NumberMetaV165Accounts", txt, "✅ সব Completed (Number\\tPassword\\t2FA) কপি হয়েছে!")
                }
            }
        }
        final2faCard.addView(btnCopyFinalNumbers)
        createRoot.addView(final2faCard)

        scrollCreatePanel.addView(createRoot)
        bodyFrame.addView(scrollCreatePanel)

        // ==============================
        // PANEL 2: MULTI-TAB LIVE WEBVIEW
        // ==============================
        layoutWebViewPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#0A0D0E"))
            isClickable = true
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
            contentDescription = "Reload active tabs"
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
            contentDescription = "Clear WebView tabs and cookies"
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
                    Toast.makeText(this@NumberMetaV165Activity, "All Tabs & Cookies Cleared!", Toast.LENGTH_SHORT).show()
                }
            }
        }
        webToolbar.addView(btnWebClear)

        btnWebStop = Button(this).apply {
            text = "⏹"
            contentDescription = "Stop WebView tabs"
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
            text = "🌐 কোনো অ্যাক্টিভ ট্যাব নেই\n\nCREATE & AUTO 2FA চালু করলে সফল অ্যাকাউন্ট অনুযায়ী\n১ থেকে ২টি আলাদা কুকি-আইসোলেটেড ট্যাব এখানে ওপেন হবে।"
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

        // Email Approval Gate Overlay (ONLY for 6. NUMBER META V165, No Free Trial)
        v165LockOverlay = FrameLayout(this).apply {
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
        tvV165LockBadge = TextView(this).apply {
            text = "V165 APPROVAL REQUIRED"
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
        lockCard.addView(tvV165LockBadge)

        tvV165LockTitle = TextView(this).apply {
            text = "6. NUMBER META V165 লক করা আছে"
            textSize = 18.5f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        lockCard.addView(tvV165LockTitle)

        tvV165LockMessage = TextView(this).apply {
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
        lockCard.addView(tvV165LockMessage)

        tvV165LockEmail = TextView(this).apply {
            text = if (BuildConfig.APP_EDITION == "META_IG") "" else Firebase.auth.currentUser?.email.orEmpty()
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#34D399"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * d).toInt() }
        }
        lockCard.addView(tvV165LockEmail)

        lockCard.addView(Button(this).apply {
            text = "📋 Copy My Email"
            contentDescription = "Copy My Email"
            textSize = 12.5f
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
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
                    copyTextToClipboard("V165UserEmail", em, "✅ Email কপি হয়েছে: $em")
                }
            }
        })

        lockCard.addView(Button(this).apply {
            text = "↻ Check Approval Status"
            contentDescription = "Check Approval Status"
            textSize = 12.5f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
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
                refreshV165ApprovalUi()
                Toast.makeText(this@NumberMetaV165Activity, "স্ট্যাটাস চেক করা হচ্ছে...", Toast.LENGTH_SHORT).show()
            }
        })

        lockCard.addView(Button(this).apply {
            text = "← Go Back"
            contentDescription = "Go Back"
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

        v165LockOverlay.addView(lockCard)
        rootContainer.addView(v165LockOverlay)

        setContentView(rootContainer)
        switchTab("create")
    }

    private fun refreshV165ApprovalUi() {
        if (!::v165LockOverlay.isInitialized || !::tvV165QuotaBanner.isInitialized) return
        v165LockOverlay.visibility = View.GONE
        tvV165QuotaBanner.text = "✅ FREE & UNLIMITED • No Approval Required"
        tvV165QuotaBanner.setTextColor(Color.parseColor("#34D399"))
        tvV165QuotaBanner.setBackgroundResource(R.drawable.bg_badge_green)
        return
        @Suppress("UNREACHABLE_CODE")
        val userEmail = Firebase.auth.currentUser?.email.orEmpty()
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
                if (!isCreatingBatch && !twofaBatchRunning) {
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
                        tvV165LockTitle.text = "6. NUMBER META V165 লক করা আছে"
                        tvV165LockMessage.text =
                            "এই অপশনটি ব্যবহার করতে অ্যাডমিনের (${AdminControlManager.ADMIN_TELEGRAM_ID}) কাছ থেকে আপনার Email অ্যাপ্রুভ নিন।"
                        tvV165QuotaBanner.text = "🔒 V165 Approval Required"
                        tvV165QuotaBanner.setTextColor(Color.parseColor("#FCD34D"))
                        tvV165QuotaBanner.setBackgroundResource(R.drawable.bg_badge_amber)
                    }
                }
                if (!isCreatingBatch && !twofaBatchRunning) {
                    v165LockOverlay.visibility = View.VISIBLE
                    v165LockOverlay.bringToFront()
                }
            }
        }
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

    // ==========================================
    // CONFIG, PROXY, COOKIE & STORAGE HELPERS
    // ==========================================
    private fun getSavedConfig(): MetaCreator.NumberMetaV165Config {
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

    private fun saveConfig(cfg: MetaCreator.NumberMetaV165Config, rawCurl: String = "") {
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

    private fun loadSavedState() {
        val state = readExtStorageJson()
        val savedPass = state.optString("saved_pass", DEFAULT_PASSWORD).ifEmpty { DEFAULT_PASSWORD }
        val savedBatch = prefs.getInt(KEY_BATCH_COUNT, 1).coerceIn(MIN_BATCH, MAX_BATCH)
        etPassword.setText(savedPass)
        etBatchCount.setText(savedBatch.toString())

        val prevEmails = prefs.getString(KEY_CREATED_EMAILS, "").orEmpty()
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        synchronized(createdEmailsList) {
            createdEmailsList.clear()
            createdEmailsList.addAll(prevEmails)
        }

        updatePhoneCountrySelectorUi()
        updateCompactSummaryButtons()
    }

    private fun updateCompactSummaryButtons() {
        if (!::btnCookieSet.isInitialized) return
        val cfg = getSavedConfig()
        if (isAutoCookieMode()) {
            btnCookieSet.text = if (cfg.cookie.isNotBlank()) "🍪 Cookie: 🤖 Auto ✅" else "🍪 Cookie: 🤖 Auto"
            btnCookieSet.setTextColor(Color.parseColor(if (cfg.cookie.isNotBlank()) "#34D399" else "#38BDF8"))
            btnCookieSet.setBackgroundResource(R.drawable.bg_btn_blue_soft)
        } else if (cfg.cookie.isNotBlank()) {
            btnCookieSet.text = "🍪 Cookie: ✅ Ready"
            btnCookieSet.setTextColor(Color.parseColor("#34D399"))
            btnCookieSet.setBackgroundResource(R.drawable.bg_btn_blue_soft)
        } else {
            btnCookieSet.text = "🍪 Cookie Set ⚠️"
            btnCookieSet.setTextColor(Color.parseColor("#FCD34D"))
            btnCookieSet.setBackgroundResource(R.drawable.bg_btn_rose_soft)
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
        if (activeStage1ProxyLabel.isNotEmpty()) {
            btnProxySet.text = "🌐 Proxy ON: $activeStage1ProxyLabel"
            btnProxySet.setTextColor(Color.parseColor("#34D399"))
            btnProxySet.setBackgroundResource(R.drawable.bg_btn_blue_soft)
        } else if (proxyCfg.isValid()) {
            val label = proxyCfg.lastCountry.ifBlank { "${proxyCfg.host}:${proxyCfg.port}" }
            btnProxySet.text = "🌐 Proxy: ${label.take(12)}"
            btnProxySet.setTextColor(Color.parseColor("#38BDF8"))
            btnProxySet.setBackgroundResource(R.drawable.bg_btn_blue_soft)
        } else {
            btnProxySet.text = "🌐 Proxy: OFF"
            btnProxySet.setTextColor(Color.parseColor("#FBBF24"))
            btnProxySet.setBackgroundResource(R.drawable.bg_btn_unselected)
        }

        if (::tvProxyStatus.isInitialized) {
            when {
                activeStage1ProxyLabel.isNotEmpty() -> {
                    tvProxyStatus.text = "🌐 Proxy: ON ($activeStage1ProxyLabel) — V165 Create"
                    tvProxyStatus.setTextColor(Color.parseColor("#34D399"))
                }
                twofaBatchRunning -> {
                    tvProxyStatus.text = "🔒 Proxy: Auto OFF — Muse Login ও FK 2FA Direct মোডে চলছে"
                    tvProxyStatus.setTextColor(Color.parseColor("#C4B5FD"))
                }
                proxyCfg.isValid() -> {
                    val extra = if (proxyCfg.lastCountry.isNotEmpty()) " • ${proxyCfg.lastCountry}" else ""
                    tvProxyStatus.text = "🌐 Proxy Ready: ${proxyCfg.host}:${proxyCfg.port}$extra (Step 1 ON → Step 2 Auto OFF)"
                    tvProxyStatus.setTextColor(Color.parseColor("#38BDF8"))
                }
                else -> {
                    tvProxyStatus.text = "🌐 Proxy: OFF (Direct Connection)"
                    tvProxyStatus.setTextColor(Color.parseColor("#94A3B8"))
                }
            }
        }

        val countEmails = synchronized(createdEmailsList) { createdEmailsList.size }
        btnViewEmails.text = "📧 Emails ($countEmails)"
    }

    // ==========================================
    // DIALOGS
    // ==========================================
    private fun showCookieAndCurlDialog() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val cur = getSavedConfig()

        val wrap = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12171A"))
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (10 * d).toInt())
        }

        val modeBanner = if (isAutoCookieMode()) {
            "🤖 বর্তমান মোড: AUTO COOKIE (প্রতিটি অ্যাকাউন্টে আগে WebView ক্লিয়ার হয়ে Random UA দিয়ে নতুন Cookie অটো সেভ হবে)।"
        } else {
            "✍️ বর্তমান মোড: MANUAL COOKIE / cURL।"
        }
        box.addView(TextView(this).apply {
            text = modeBanner
            textSize = 11.5f
            setTextColor(Color.parseColor(if (isAutoCookieMode()) "#38BDF8" else "#CBD5E1"))
            typeface = sansFont
            setPadding(0, 0, 0, (10 * d).toInt())
        })

        box.addView(TextView(this).apply {
            text = "1) FULL COOKIE (Auto Saved বা Manual বসান)"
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
            text = "2) OPTIONAL: PASTE FULL cURL (Manual cURL ব্যবহার করলে)"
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
            .setTitle("🍪 Auto / Manual Cookie Setup (V165)")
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
                prefs.edit().putBoolean(KEY_AUTO_COOKIE_MODE, false).apply()
                saveConfig(updated, rawCurl)
                updateCompactSummaryButtons()
                Toast.makeText(this, "✅ Manual Full Cookie সেভ হয়েছে!", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("🤖 Auto Cookie") { _, _ ->
                prefs.edit()
                    .putBoolean(KEY_AUTO_COOKIE_MODE, true)
                    .remove(KEY_FULL_COOKIE)
                    .remove(KEY_RAW_CURL)
                    .remove(KEY_CONFIG_JSON)
                    .apply()
                updateCompactSummaryButtons()
                Toast.makeText(this, "🤖 Auto Cookie মোড চালু হয়েছে! প্রতি অ্যাকাউন্টে নতুন Cookie নেবে।", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("বন্ধ করুন", null)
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
                        prefs.edit().putString(KEY_META_JURISDICTION, opt.code).apply()
                        updateCompactSummaryButtons()
                        Toast.makeText(
                            this@NumberMetaV165Activity,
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
                prefs.edit().putString(KEY_META_JURISDICTION, JURISDICTION_RANDOM).apply()
                updateCompactSummaryButtons()
                Toast.makeText(
                    this@NumberMetaV165Activity,
                    "🎲 Meta Create Country: RANDOM সেট হয়েছে!",
                    Toast.LENGTH_SHORT
                ).show()
                dialog.dismiss()
            }
        })

        dialog.show()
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
                val tv = (convertView as? TextView) ?: TextView(this@NumberMetaV165Activity).apply {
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
            text = "১. কাস্টম পাসওয়ার্ড (#PWD_BROWSER:0 দিয়ে সরাসরি সেট হবে):"
            textSize = 11.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (6 * d).toInt())
        })

        val etDlgPass = EditText(this).apply {
            setText(etPassword.text.toString())
            hint = DEFAULT_PASSWORD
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
            text = "২. Batch সংখ্যা সিলেক্ট করুন (Min 1 • Max 2):"
            textSize = 11.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (6 * d).toInt())
        })

        var chosenBatch = (etBatchCount.text.toString().toIntOrNull() ?: 1).coerceIn(MIN_BATCH, MAX_BATCH)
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
                val num = idx + MIN_BATCH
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
                text = "$num Account${if (num > 1) "s" else ""}"
                textSize = 12.5f
                setTypeface(monoFont, Typeface.BOLD)
                stateListAnimator = null
                elevation = 0f
                isAllCaps = false
                layoutParams = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f).apply {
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
            .setTitle("🔑 Custom Password & Batch (1-2)")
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
                val pass = etDlgPass.text.toString().trim().ifEmpty { DEFAULT_PASSWORD }
                if (pass.length < 6) {
                    Toast.makeText(this@NumberMetaV165Activity, "কমপক্ষে ৬ অক্ষরের পাসওয়ার্ড দিন!", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                etPassword.setText(pass)
                etBatchCount.setText(chosenBatch.toString())
                prefs.edit().putInt(KEY_BATCH_COUNT, chosenBatch).apply()
                mergeExtStorageJson(JSONObject().apply { put("saved_pass", pass) })
                updateCompactSummaryButtons()
                Toast.makeText(this@NumberMetaV165Activity, "✅ Password ও Batch ($chosenBatch) সেভ হয়েছে!", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
        })

        dialog.show()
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
            .setTitle("⚙️ NUMBER META V165 Settings")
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

        addSettingItem("🔑 Custom Password & Batch (1-2)", R.drawable.bg_btn_violet_soft, "#C4B5FD") {
            showPasswordAndBatchDialog()
        }
        addSettingItem("🍪 Manual Full Cookie / cURL (V165)", R.drawable.bg_btn_blue_soft, "#67E8F9") {
            showCookieAndCurlDialog()
        }
        addSettingItem("🌍 Meta Create Country", R.drawable.bg_input_surface, "#34D399") {
            showCountryDialog()
        }
        addSettingItem("📱 2FA Number Country", R.drawable.bg_input_surface, "#F1F5F9") {
            showPhoneCountryPickerDialog()
        }
        addSettingItem("🌐 Proxy Set (Step 1 V165 Create)", R.drawable.bg_btn_blue_soft, "#38BDF8") {
            showProxyDialog()
        }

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

        box.addView(TextView(this).apply {
            text = "Step 1 (V165 OTP Send → Confirm → Kadabra Register) পর্যন্ত Proxy ON থাকবে। এরপর Step 2 (Muse Login ও FK 2FA)-তে অটো Proxy OFF হয়ে Direct চলবে।"
            textSize = 11f
            setTextColor(Color.parseColor("#67E8F9"))
            typeface = sansFont
            setPadding(0, 0, 0, (10 * d).toInt())
        })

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
                val h = etHost.text.toString().trim()
                val p = etPort.text.toString().trim().toIntOrNull() ?: 0
                val cfg = NewFacebookEngine.ProxyConfig(
                    host = h,
                    port = p,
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
            .setNeutralButton("🧹 Proxy OFF") { _, _ ->
                clearProxyConfig()
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun showCreatedEmailsDialog() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        val emailsSnapshot = synchronized(createdEmailsList) {
            if (createdEmailsList.isNotEmpty()) {
                createdEmailsList.toList()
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
            setText(emailsSnapshot.joinToString("\n"))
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
            .setTitle("📧 Created V165 Emails (${emailsSnapshot.size})")
            .setView(container)
            .setNeutralButton("🧹 Clear") { _, _ ->
                synchronized(createdEmailsList) {
                    createdEmailsList.clear()
                    prefs.edit().remove(KEY_CREATED_EMAILS).apply()
                }
                updateCompactSummaryButtons()
            }
            .setNegativeButton("বন্ধ করুন", null)
            .create()

        container.addView(Button(this).apply {
            text = "📋 COPY EMAILS ONLY (${emailsSnapshot.size})"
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
                    Toast.makeText(this@NumberMetaV165Activity, "কপি করার মতো ইমেইল নেই!", Toast.LENGTH_SHORT).show()
                } else {
                    copyTextToClipboard("V165CreatedEmails", txt, "✅ ${emailsSnapshot.size}টি ইমেইল কপি হয়েছে!")
                    dialog.dismiss()
                }
            }
        })

        dialog.show()
    }

    // ==========================================
    // STEP 1 (V165 CURL 1->2->3 WITH CUSTOM PASSWORD) -> STEP 2 (MUSE LOGIN + FK 2FA + DEL MAIL)
    // ==========================================
    private fun startFullCreateAnd2faPipeline() {
        if (!AdminControlManager.hasValidV165Access()) {
            refreshV165ApprovalUi()
            Toast.makeText(
                this,
                "6. NUMBER META V165 চালাতে অ্যাডমিনের বৈধ Email অ্যাপ্রুভাল ও লিমিট প্রয়োজন!",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        if (isCreatingBatch || isStartingClear || twofaBatchRunning) {
            Toast.makeText(this, "কাজ চলছে, অনুগ্রহ করে অপেক্ষা করুন...", Toast.LENGTH_SHORT).show()
            return
        }

        val autoCookie = isAutoCookieMode()
        val cfg = getSavedConfig()
        if (!autoCookie && cfg.cookie.isBlank()) {
            Toast.makeText(this, "⚠️ আগে 🍪 Full Cookie সেট করুন অথবা Auto Cookie চালু করুন!", Toast.LENGTH_SHORT).show()
            showCookieAndCurlDialog()
            return
        }

        val password = etPassword.text.toString().trim().ifEmpty { DEFAULT_PASSWORD }
        if (password.length < 6) {
            Toast.makeText(this, "কমপক্ষে ৬ অক্ষরের কাস্টম পাসওয়ার্ড দিন!", Toast.LENGTH_SHORT).show()
            return
        }

        val rawBatch = etBatchCount.text.toString().trim().toIntOrNull()
        if (rawBatch == null || rawBatch < MIN_BATCH || rawBatch > MAX_BATCH) {
            val clamped = (rawBatch ?: MIN_BATCH).coerceIn(MIN_BATCH, MAX_BATCH)
            etBatchCount.setText(clamped.toString())
            Toast.makeText(this, "Batch সংখ্যা Min 1 এবং Max 2 এর মধ্যে দিন!", Toast.LENGTH_SHORT).show()
            return
        }

        val remainingQuota = AdminControlManager.getRemainingV165Quota()
        if (!AdminControlManager.isCurrentUserAdmin() && rawBatch > remainingQuota) {
            if (remainingQuota > 0) {
                val allowedBatch = remainingQuota.coerceIn(MIN_BATCH, MAX_BATCH)
                etBatchCount.setText(allowedBatch.toString())
                Toast.makeText(
                    this,
                    "আপনার বাকি সফল অ্যাকাউন্ট লিমিট মাত্র $remainingQuota টি! Batch $allowedBatch বা তার কম দিয়ে Start করুন।",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                refreshV165ApprovalUi()
            }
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
        isStartingClear = false
        isCreatingBatch = true
        activeStage1ProxyLabel = ""
        releaseActiveStage1ProxyClient()
        interruptActiveBatchThreads()
        val hadActiveTabs = synchronized(activeTabSessions) { activeTabSessions.isNotEmpty() }
        if (hadActiveTabs) {
            destroyAllTabSessionsAndProfilesSync()
        }
        synchronized(createdEmailsList) {
            createdEmailsList.clear()
        }
        stage1BrowserSnapshotByEmail.clear()
        prefs.edit().putString(KEY_CREATED_EMAILS, "").apply()

        if (::final2faCard.isInitialized) {
            final2faCard.visibility = View.GONE
            etFinal2faNumbers.setText("")
            btnCopyFinalNumbers.visibility = View.GONE
            tvFinal2faTitle.text = "✅ Completed 2FA Accounts (0)"
        }
        parallelRowsContainer.removeAllViews()
        parallelRowsContainer.visibility = View.GONE

        tvStage1Status.text = if (proxyCfg.isValid()) {
            "⚡ Step 1 (V165): 🔌 Proxy কানেক্ট করার প্রস্তুতি..."
        } else if (autoCookie) {
            "⚡ Step 1 (V165): 🤖 Auto Cookie + Random UA দিয়ে শুরু হচ্ছে..."
        } else {
            "⚡ Step 1 (V165): ✍️ Manual Cookie দিয়ে শুরু হচ্ছে..."
        }
        tvStage1Status.setTextColor(Color.parseColor("#38BDF8"))
        setStage3Indicator("🔐 Step 2 (Muse Login → FK 2FA → Number → Key → Del Mail): Waiting...", "#94A3B8")
        setCreateTicker(
            when {
                proxyCfg.isValid() -> "🔌 Proxy কানেক্টের প্রস্তুতি চলছে..."
                autoCookie -> "🤖 Auto Cookie + Random UA দিয়ে Step 1 (Clear → Cookie Save → OTP → Kadabra) শুরু হচ্ছে..."
                else -> "🚀 Manual Cookie দিয়ে Step 1 (OTP Send → Confirm → Kadabra) শুরু হচ্ছে..."
            },
            "#38BDF8"
        )
        updateCompactSummaryButtons()
        refreshCreateUi()

        if (proxyCfg.isValid()) {
            tvStage1Status.text = "⚡ Step 1 (V165): 🔌 Proxy কানেক্ট হচ্ছে (${proxyCfg.host}:${proxyCfg.port})..."
            tvProxyStatus.text = "🔌 Proxy কানেক্ট হচ্ছে (${proxyCfg.host}:${proxyCfg.port})..."
            tvProxyStatus.setTextColor(Color.parseColor("#FBBF24"))
            setCreateTicker("🔌 Proxy কানেক্ট হচ্ছে (${proxyCfg.host}:${proxyCfg.port})...", "#FBBF24")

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
                                } catch (_: Exception) {}
                            }
                            return@post
                        }
                        if (!proxyTest.ok || stopRequested || builtProxyClient == null) {
                            isCreatingBatch = false
                            activeStage1ProxyLabel = ""
                            releaseActiveStage1ProxyClient()
                            val errMsg = if (stopRequested) "Stopped" else proxyTest.error
                            tvStage1Status.text = "⚡ Step 1 (V165): ❌ Proxy Connect Failed"
                            tvStage1Status.setTextColor(Color.parseColor("#F87171"))
                            tvProxyStatus.text = "❌ Proxy Connect Failed: $errMsg"
                            tvProxyStatus.setTextColor(Color.parseColor("#F87171"))
                            setCreateTicker("❌ Proxy কানেক্ট হয়নি: $errMsg — Create বন্ধ রয়েছে।", "#F87171")
                            if (!stopRequested) {
                                Toast.makeText(this@NumberMetaV165Activity, "❌ Proxy কানেক্ট ব্যর্থ: $errMsg", Toast.LENGTH_LONG).show()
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
                            "✅ Proxy Connected: ${proxyTest.countryLabel} (${proxyTest.ip}) — V165 Create চলছে!",
                            "#34D399"
                        )
                        startSequentialV165Create(cfg, password, rawBatch, updatedProxyCfg, builtProxyClient)
                    }
                } catch (t: Throwable) {
                    ui.post {
                        if (isFinishing || isDestroyed) return@post
                        isCreatingBatch = false
                        activeStage1ProxyLabel = ""
                        releaseActiveStage1ProxyClient()
                        val errMsg = t.message?.takeIf { it.isNotBlank() } ?: "Proxy connection error"
                        tvStage1Status.text = "⚡ Step 1 (V165): ❌ Proxy Connect Failed"
                        tvStage1Status.setTextColor(Color.parseColor("#F87171"))
                        tvProxyStatus.text = "❌ Proxy Connect Failed: $errMsg"
                        tvProxyStatus.setTextColor(Color.parseColor("#F87171"))
                        setCreateTicker("❌ Proxy কানেক্ট হয়নি: $errMsg", "#F87171")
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
            startSequentialV165Create(cfg, password, rawBatch, proxyCfg, null)
        }
    }

    private fun startSequentialV165Create(
        cfg: MetaCreator.NumberMetaV165Config,
        password: String,
        rawBatch: Int,
        proxyCfg: NewFacebookEngine.ProxyConfig,
        stage1ProxyClient: OkHttpClient?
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

        val emails = AtomicReferenceArray<String>(rawBatch)
        for (idx in 0 until rawBatch) emails.set(idx, "")
        val threadRegions = List(rawBatch) { resolveMetaJurisdictionForThread() }
        val rowViews = mutableListOf<TextView>()

        parallelRowsContainer.removeAllViews()
        parallelRowsContainer.visibility = View.VISIBLE

        for (i in 0 until rawBatch) {
            val tv = TextView(this).apply {
                text = "⏳ [#${i + 1}•${threadRegions[i]}] Temp Mail তৈরি হচ্ছে... • Waiting..."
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
                        AlertDialog.Builder(this@NumberMetaV165Activity)
                            .setTitle("Account ${i + 1} Status")
                            .setMessage(fullMsg)
                            .setPositiveButton("Copy") { _, _ ->
                                copyTextToClipboard("V165Account${i + 1}Log", fullMsg, "✅ কপি হয়েছে!")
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
                    val mailLabel = emails.get(index).takeIf { !it.isNullOrEmpty() } ?: "Temp Mail"
                    rowViews[index].text = "$icon [#${index + 1}•${threadRegions[index]}] $mailLabel\n   ↳ $detail"
                    rowViews[index].setTextColor(Color.parseColor(colorHex))
                }
            }
        }

        val createdCount = AtomicInteger(0)

        fun refreshStage1Header() {
            val c = createdCount.get()
            ui.post {
                if (isFinishing || isDestroyed) return@post
                tvStage1Status.text = "⚡ Step 1 (Sequential): Created $c/$rawBatch (Custom Pass OK)"
                tvStage1Status.setTextColor(Color.parseColor("#38BDF8"))
                updateCompactSummaryButtons()
            }
        }

        refreshStage1Header()
        setStage3Indicator("🔐 Step 2 (Muse Login → FK 2FA → Number → Key → Del Mail): Waiting for Step 1...", "#94A3B8")

        val coordinator = Thread {
            var activeProxyClient: OkHttpClient? = stage1ProxyClient
            try {
                val proxyTag = if (activeStage1ProxyLabel.isNotEmpty()) " [Proxy ON: $activeStage1ProxyLabel]" else ""
                setCreateTicker(
                    "🚀 $rawBatch টি অ্যাকাউন্ট একে একে (Non-Thread)$proxyTag TempMail → OTP → Kadabra চলছে...",
                    "#38BDF8"
                )

                for (i in 0 until rawBatch) {
                    if (stopRequested || Thread.currentThread().isInterrupted) {
                        updateRow(i, "⏹", "Stopped", "#94A3B8")
                        break
                    }
                    if (i > 0) {
                        updateRow(i, "⏳", "আগের অ্যাকাউন্ট শেষ — ২ সেকেন্ড পর শুরু হচ্ছে...", "#67E8F9")
                        try {
                            Thread.sleep(2200L)
                        } catch (_: InterruptedException) {
                            updateRow(i, "⏹", "Stopped", "#94A3B8")
                            break
                        }
                        if (stopRequested) {
                            updateRow(i, "⏹", "Stopped", "#94A3B8")
                            break
                        }
                    }

                    try {
                        updateRow(i, "📧", "Creating tempfastmail.com account...", "#67E8F9")
                        val mailAcc = MetaCreator.createTempMailAccount(this@NumberMetaV165Activity)
                        if (mailAcc == null) {
                            updateRow(i, "❌", "Temp Mail (tempfastmail.com) তৈরি ব্যর্থ!", "#F87171")
                            continue
                        }
                        if (stopRequested) {
                            updateRow(i, "⏹", "Stopped", "#94A3B8")
                            break
                        }

                        val email = mailAcc.email
                        emails.set(i, email)
                        val regionCode = threadRegions[i]
                        val autoCookie = isAutoCookieMode()

                        val sess = if (autoCookie) {
                            MetaCreator.buildNumberMetaV165Session(
                                cfg.copy(
                                    cookie = "",
                                    hasCustomCurl = false,
                                    cookieOverridden = false,
                                    customUserAgent = "",
                                    customSecChUa = ""
                                ),
                                allowEmptyCookie = true
                            )
                        } else {
                            MetaCreator.buildNumberMetaV165Session(cfg)
                        }
                        if (sess == null) {
                            updateRow(i, "❌", "Invalid Manual Cookie!", "#F87171")
                            continue
                        }

                        val canUseWebViewStage1 = !proxyCfg.isValid() || WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)
                        if (canUseWebViewStage1) {
                            var stage1Runner: V165Stage1WebViewRunner? = null
                            try {
                                if (autoCookie) {
                                    updateRow(i, "🧹", "Clearing WebView & Picking Random UA...", "#67E8F9")
                                    val clearLatch = CountDownLatch(1)
                                    clearAllLeftoverWebViewDataBeforeStart {
                                        clearLatch.countDown()
                                    }
                                    awaitLatchInterruptibly(clearLatch, 3500L)
                                    if (stopRequested) {
                                        updateRow(i, "⏹", "Stopped", "#94A3B8")
                                        break
                                    }
                                }
                                stage1Runner = V165Stage1WebViewRunner(
                                    context = this@NumberMetaV165Activity,
                                    ui = ui,
                                    bgCleanupExecutor = bgCleanupExecutor,
                                    hostContainer = hiddenStage1Host,
                                    sess = sess,
                                    targetEmail = email,
                                    proxyCfg = proxyCfg,
                                    autoCollectCookie = autoCookie,
                                    manageProxyPerRunner = true,
                                    tabSlot = 9,
                                    isStopped = { stopRequested || isFinishing || isDestroyed },
                                    onCookieCollected = if (autoCookie) {
                                        { freshCk -> saveAutoCollectedCookie(freshCk) }
                                    } else {
                                        null
                                    }
                                )
                                activeStage1Runner = stage1Runner

                                updateRow(
                                    i,
                                    "🌐",
                                    if (autoCookie) "Random UA + Auto Collecting Fresh Cookie..." else "Syncing Live Meta Session (Manual Cookie)...",
                                    "#67E8F9"
                                )
                                val sendRes = stage1Runner.runSendCodeAndCaptureTokens(
                                    onStageUpdate = { msg -> updateRow(i, "📨", msg, "#67E8F9") }
                                )
                                if (stopRequested) {
                                    updateRow(i, "⏹", "Stopped", "#94A3B8")
                                    break
                                }
                                if (!sendRes.ok) {
                                    updateRow(i, "❌", "Curl 1 Send Fail: ${sendRes.message}", "#F87171")
                                    continue
                                }

                                updateRow(i, "⏳", "Waiting 6-Digit Create OTP...", "#FBBF24")
                                try {
                                    Thread.sleep(3000L)
                                } catch (_: InterruptedException) {
                                    updateRow(i, "⏹", "Stopped", "#94A3B8")
                                    break
                                }

                                var accountCreated = false
                                var createFailReason = ""
                                val triedCreateCodes = mutableSetOf<String>()
                                val maxCreateAttempts = 20

                                for (attempt in 1..maxCreateAttempts) {
                                    if (stopRequested) break
                                    updateRow(i, "📩", "Create 6-OTP Check (Direct $attempt/$maxCreateAttempts)...", "#67E8F9")

                                    val mailRes = MetaCreator.fetchMuseCreateOtpFromTempMail(
                                        this@NumberMetaV165Activity,
                                        email,
                                        triedCreateCodes
                                    )
                                    if (!mailRes.ok && mailRes.error.isNotEmpty()) {
                                        createFailReason = "Mail Error: ${mailRes.error}"
                                        updateRow(i, "📩", "Create 6-OTP Check ($attempt/$maxCreateAttempts • ${mailRes.error})", "#FBBF24")
                                    } else if (mailRes.ok && mailRes.loginOtp.isNotEmpty()) {
                                        val createOtp = mailRes.loginOtp
                                        triedCreateCodes.add(createOtp)
                                        val proxyBadge = if (proxyCfg.isValid()) " [Proxy]" else ""
                                        updateRow(i, "🔑", "Curl 2: Confirm OTP$proxyBadge ($createOtp)...", "#38BDF8")

                                        val confRes = stage1Runner.runConfirmCode(createOtp, regionCode)
                                        if (confRes.ok) {
                                            updateRow(i, "⏳", "OTP Confirmed — Completing Kadabra Profile...", "#38BDF8")
                                            try {
                                                Thread.sleep(1400L + secureRandom.nextInt(900))
                                            } catch (_: InterruptedException) {
                                                break
                                            }
                                            if (stopRequested) {
                                                updateRow(i, "⏹", "Stopped", "#94A3B8")
                                                break
                                            }
                                            updateRow(i, "📝", "Curl 3: Kadabra Save Credentials...", "#38BDF8")
                                            val regRes = stage1Runner.runKadabraRegister(regionCode, password)
                                            if (regRes.ok) {
                                                stage1Runner.syncCookiesIntoSession()
                                                accountCreated = true
                                                createdCount.incrementAndGet()
                                                stage1BrowserSnapshotByEmail[email] = Stage1BrowserSnapshot(
                                                    userAgent = sess.userAgent,
                                                    trustCookies = extractStage1TrustCookies(sess.cookieStr)
                                                )
                                                synchronized(createdEmailsList) {
                                                    if (!createdEmailsList.contains(email)) {
                                                        createdEmailsList.add(email)
                                                    }
                                                    prefs.edit()
                                                        .putString(KEY_CREATED_EMAILS, createdEmailsList.joinToString("\n"))
                                                        .apply()
                                                }
                                                refreshStage1Header()
                                                updateRow(
                                                    i,
                                                    "🎉",
                                                    "V165 Created ($createOtp) + Custom Pass OK! → Muse & FK 2FA",
                                                    "#4ADE80"
                                                )
                                                break
                                            } else {
                                                createFailReason = "Curl 3 Register Fail: ${regRes.message}"
                                                updateRow(i, "❌", createFailReason, "#F87171")
                                                break
                                            }
                                        } else {
                                            val msgLower = confRes.message.lowercase(Locale.US)
                                            val isFatalConfirm = msgLower.contains("http 403") ||
                                                msgLower.contains("http 401") ||
                                                msgLower.contains("http 500") ||
                                                msgLower.contains("registrationblocked") ||
                                                msgLower.contains("registrationdisabled") ||
                                                msgLower.contains("authflowexpired") ||
                                                msgLower.contains("toomanyattempts")
                                            if (isFatalConfirm) {
                                                createFailReason = "Curl 2 Confirm Fail: ${confRes.message}"
                                                updateRow(i, "❌", createFailReason, "#F87171")
                                                break
                                            }
                                            createFailReason = "Confirm Retry (${confRes.message})"
                                            updateRow(i, "⚠️", createFailReason, "#FBBF24")
                                        }
                                    } else if (mailRes.ok && mailRes.totalMessages > 0) {
                                        updateRow(i, "📩", "Create 6-OTP Check ($attempt/$maxCreateAttempts • Mail: ${mailRes.totalMessages})", "#67E8F9")
                                    }

                                    if (attempt < maxCreateAttempts && !stopRequested) {
                                        try {
                                            Thread.sleep(2800L)
                                        } catch (_: InterruptedException) {
                                            break
                                        }
                                    }
                                }

                                if (!accountCreated && !stopRequested) {
                                    updateRow(
                                        i,
                                        "❌",
                                        createFailReason.ifEmpty { "V165 Create Failed (No 6-Digit OTP)" },
                                        "#F87171"
                                    )
                                }
                            } finally {
                                activeStage1Runner = null
                                stage1Runner?.destroySync()
                            }
                        } else {
                            val needInitialSync = autoCookie || !cfg.hasCustomCurl || cfg.cookieOverridden || i > 0
                            if (needInitialSync) {
                                updateRow(i, "🔄", if (autoCookie) "Auto Collecting Fresh Cookie..." else "Syncing V165 Session (Manual Cookie)...", "#67E8F9")
                                var syncOk = MetaCreator.syncV165SessionWithManualCookie(sess, activeProxyClient)
                                if (!syncOk && !stopRequested) {
                                    try {
                                        Thread.sleep(900L)
                                    } catch (_: InterruptedException) {
                                        break
                                    }
                                    if (!stopRequested) {
                                        syncOk = MetaCreator.syncV165SessionWithManualCookie(sess, activeProxyClient)
                                    }
                                }
                                if (syncOk && autoCookie && sess.cookieStr.isNotBlank()) {
                                    saveAutoCollectedCookie(sess.cookieStr)
                                }
                                if (!syncOk) {
                                    updateRow(i, "❌", "Session Sync ব্যর্থ (fresh Cookie দিন)", "#F87171")
                                    continue
                                }
                            }

                            updateRow(i, "📨", "Curl 1: Send 6-OTP [$regionCode]...", "#67E8F9")
                            var sendRes = MetaCreator.v165SendCode(sess, email, activeProxyClient)
                            if (!sendRes.ok && !stopRequested) {
                                if (!needInitialSync) {
                                    MetaCreator.syncV165SessionWithManualCookie(sess, activeProxyClient)
                                } else {
                                    try {
                                        Thread.sleep(1000L)
                                    } catch (_: InterruptedException) {
                                        break
                                    }
                                }
                                if (!stopRequested) {
                                    sendRes = MetaCreator.v165SendCode(sess, email, activeProxyClient)
                                }
                            }
                            if (!sendRes.ok) {
                                updateRow(i, "❌", "Curl 1 Send Fail: ${sendRes.message}", "#F87171")
                                continue
                            }

                            updateRow(i, "⏳", "Waiting 6-Digit Create OTP...", "#FBBF24")
                            try {
                                Thread.sleep(3000L)
                            } catch (_: InterruptedException) {
                                updateRow(i, "⏹", "Stopped", "#94A3B8")
                                break
                            }

                            var accountCreated = false
                            var createFailReason = ""
                            val triedCreateCodes = mutableSetOf<String>()
                            val maxCreateAttempts = 20

                            for (attempt in 1..maxCreateAttempts) {
                                if (stopRequested) break
                                updateRow(i, "📩", "Create 6-OTP Check (Direct $attempt/$maxCreateAttempts)...", "#67E8F9")

                                val mailRes = MetaCreator.fetchMuseCreateOtpFromTempMail(
                                    this@NumberMetaV165Activity,
                                    email,
                                    triedCreateCodes
                                )
                                if (!mailRes.ok && mailRes.error.isNotEmpty()) {
                                    createFailReason = "Mail Error: ${mailRes.error}"
                                    updateRow(i, "📩", "Create 6-OTP Check ($attempt/$maxCreateAttempts • ${mailRes.error})", "#FBBF24")
                                } else if (mailRes.ok && mailRes.loginOtp.isNotEmpty()) {
                                    val createOtp = mailRes.loginOtp
                                    triedCreateCodes.add(createOtp)
                                    val proxyBadge = if (activeProxyClient != null) " [Proxy]" else ""
                                    updateRow(i, "🔑", "Curl 2: Confirm OTP$proxyBadge ($createOtp)...", "#38BDF8")

                                    val confRes = MetaCreator.v165ConfirmCode(
                                        sess = sess,
                                        email = email,
                                        rawOtp = createOtp,
                                        regionCode = regionCode,
                                        httpClient = activeProxyClient
                                    )
                                    if (confRes.ok) {
                                        updateRow(i, "⏳", "OTP Confirmed — Completing Kadabra Profile...", "#38BDF8")
                                        try {
                                            Thread.sleep(1400L + secureRandom.nextInt(900))
                                        } catch (_: InterruptedException) {
                                            break
                                        }
                                        if (stopRequested) {
                                            updateRow(i, "⏹", "Stopped", "#94A3B8")
                                            break
                                        }
                                        updateRow(i, "📝", "Curl 3: Kadabra Save Credentials...", "#38BDF8")
                                        val regRes = MetaCreator.v165KadabraRegister(
                                            sess = sess,
                                            email = email,
                                            regionCode = regionCode,
                                            customPassword = password,
                                            httpClient = activeProxyClient
                                        )
                                        if (regRes.ok) {
                                            accountCreated = true
                                            createdCount.incrementAndGet()
                                            stage1BrowserSnapshotByEmail[email] = Stage1BrowserSnapshot(
                                                userAgent = sess.userAgent,
                                                trustCookies = extractStage1TrustCookies(sess.cookieStr)
                                            )
                                            synchronized(createdEmailsList) {
                                                if (!createdEmailsList.contains(email)) {
                                                    createdEmailsList.add(email)
                                                }
                                                prefs.edit()
                                                    .putString(KEY_CREATED_EMAILS, createdEmailsList.joinToString("\n"))
                                                    .apply()
                                            }
                                            refreshStage1Header()
                                            updateRow(
                                                i,
                                                "🎉",
                                                "V165 Created ($createOtp) + Custom Pass OK! → Muse & FK 2FA",
                                                "#4ADE80"
                                            )
                                            break
                                        } else {
                                            createFailReason = "Curl 3 Register Fail: ${regRes.message}"
                                            updateRow(i, "❌", createFailReason, "#F87171")
                                            break
                                        }
                                    } else {
                                        val msgLower = confRes.message.lowercase(Locale.US)
                                        val isFatalConfirm = msgLower.contains("http 403") ||
                                            msgLower.contains("http 401") ||
                                            msgLower.contains("http 500") ||
                                            msgLower.contains("registrationblocked") ||
                                            msgLower.contains("registrationdisabled") ||
                                            msgLower.contains("authflowexpired") ||
                                            msgLower.contains("toomanyattempts")
                                        if (isFatalConfirm) {
                                            createFailReason = "Curl 2 Confirm Fail: ${confRes.message}"
                                            updateRow(i, "❌", createFailReason, "#F87171")
                                            break
                                        }
                                        createFailReason = "Confirm Retry (${confRes.message})"
                                        updateRow(i, "⚠️", createFailReason, "#FBBF24")
                                    }
                                } else if (mailRes.ok && mailRes.totalMessages > 0) {
                                    updateRow(i, "📩", "Create 6-OTP Check ($attempt/$maxCreateAttempts • Mail: ${mailRes.totalMessages})", "#67E8F9")
                                }

                                if (attempt < maxCreateAttempts && !stopRequested) {
                                    try {
                                        Thread.sleep(2800L)
                                    } catch (_: InterruptedException) {
                                        break
                                    }
                                }
                            }

                            if (!accountCreated && !stopRequested) {
                                updateRow(
                                    i,
                                    "❌",
                                    createFailReason.ifEmpty { "V165 Create Failed (No 6-Digit OTP)" },
                                    "#F87171"
                                )
                            }
                        }
                    } catch (t: Throwable) {
                        updateRow(i, "❌", "Error: ${t.message}", "#F87171")
                    }
                }

                // Turn Proxy OFF before Step 2 (Muse Login + FK 2FA)
                activeStage1ProxyLabel = ""
                val clientToEvict = activeProxyClient
                activeProxyClient = null
                if (clientToEvict != null) {
                    try {
                        bgCleanupExecutor.execute {
                            try { clientToEvict.connectionPool.evictAll() } catch (_: Exception) {}
                            try { clientToEvict.dispatcher.executorService.shutdown() } catch (_: Exception) {}
                        }
                    } catch (_: Exception) {}
                }
                releaseActiveStage1ProxyClient()

                val readyEmails = synchronized(createdEmailsList) { createdEmailsList.toList() }
                if (readyEmails.isNotEmpty() && !stopRequested) {
                    try {
                        Thread.sleep(2000L)
                    } catch (_: InterruptedException) {
                    }
                }
                isCreatingBatch = false

                ui.post {
                    if (isFinishing || isDestroyed) return@post
                    updateCompactSummaryButtons()
                    if (stopRequested) {
                        setCreateTicker("⏹ প্রসেস থামানো হয়েছে।", "#FBBF24")
                        refreshCreateUi()
                    } else if (readyEmails.isEmpty()) {
                        tvStage1Status.text = "⚡ Step 1: ❌ 0/$rawBatch টি অ্যাকাউন্ট V165 Create সফল হয়নি"
                        tvStage1Status.setTextColor(Color.parseColor("#F87171"))
                        setCreateTicker("❌ কোনো অ্যাকাউন্ট Create সম্পন্ন হয়নি। আবার চেষ্টা করুন।", "#F87171")
                        refreshCreateUi()
                    } else {
                        tvStage1Status.text = "⚡ Step 1: ✅ ${readyEmails.size}/$rawBatch V165 Created (Custom Pass OK)!"
                        tvStage1Status.setTextColor(Color.parseColor("#4ADE80"))
                        if (proxyCfg.isValid()) {
                            tvProxyStatus.text = "🔒 Proxy: Auto OFF — এখন Direct মোডে Muse Login ও FK 2FA চলবে"
                            tvProxyStatus.setTextColor(Color.parseColor("#C4B5FD"))
                        }
                        launchStage2WebView2faForEmails(readyEmails, password)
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
                    } catch (_: Exception) {}
                }
                releaseActiveStage1ProxyClient()
                synchronized(activeBatchThreads) {
                    activeBatchThreads.clear()
                }
                ui.post {
                    if (!isFinishing && !isDestroyed) updateCompactSummaryButtons()
                }
            }
        }
        activeBatchThreads.add(coordinator)
        coordinator.start()
    }

    private fun awaitLatchInterruptibly(latch: CountDownLatch, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!stopRequested && !isFinishing && !isDestroyed) {
            val rem = deadline - System.currentTimeMillis()
            if (rem <= 0L) return latch.count == 0L
            try {
                if (latch.await(minOf(rem, 250L), TimeUnit.MILLISECONDS)) return true
            } catch (_: InterruptedException) {
                return false
            }
        }
        return false
    }

    // ==========================================
    // STEP 2: MULTI-TAB ISOLATED WEBVIEW ENGINE (MUSE LOGIN -> FK 2FA -> NUMBER -> KEY -> DEL MAIL)
    // ==========================================
    private fun load2faAssetScript(): String {
        cached2faScript?.let { return it }
        val s = patchV165Fast2faScript(EmbeddedDexScripts.getRawMetaAi2faScript())
        cached2faScript = s
        return s
    }

    private fun patchV165Fast2faScript(raw: String): String {
        var out = raw

        // 1. Tighten deadlock recovery timeout
        out = out.replace(
            "(Date.now() - processingStartedAt) > 10000",
            "(Date.now() - processingStartedAt) > 7000"
        )

        // 2. Make SMS option selection deterministic (match SMS/Text label before falling back to radios[1])
        out = out.replace(
            """    function findSMSOptionElement() {
        const radios = document.querySelectorAll('div[role="radio"]');
        if (radios.length >= 2) {
            return radios[1];
        }
        if (!document.body) return null;
        const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
        let node;
        while ((node = walker.nextNode())) {
            const text = node.textContent.trim().toLowerCase();
            if (text.includes("sms or whatsapp") || text.includes("telephone number")) {
                let el = node.parentElement;
                return el.closest('div[role="radio"], div[tabindex], label') || el;
            }
        }
        return null;
    }""",
            """    function findSMSOptionElement() {
        if (document.body) {
            const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
            let node;
            while ((node = walker.nextNode())) {
                const text = node.textContent.trim().toLowerCase();
                if (text.includes("text message") || text.includes("sms or whatsapp") || text.includes("telephone number") || text === "sms") {
                    let el = node.parentElement;
                    const matchEl = el.closest('div[role="radio"], label, div[tabindex]') || el;
                    if (matchEl && isElementVisible(matchEl)) return matchEl;
                }
            }
        }
        const radios = Array.from(document.querySelectorAll('div[role="radio"]')).filter(isElementVisible);
        if (radios.length >= 2) {
            return radios[1];
        }
        return radios[0] || null;
    }"""
        )
        out = out.replace(
            """    function isSMSOptionSelected() {
        const radios = document.querySelectorAll('div[role="radio"]');
        if (radios.length >= 2) {
            return radios[1].getAttribute('aria-checked') === 'true';
        }

        const smsEl = findSMSOptionElement();
        if (smsEl) {
            if (smsEl.getAttribute('aria-checked') === 'true') return true;
            const radioChild = smsEl.querySelector('[aria-checked="true"]');
            if (radioChild) return true;
        }
        return false;
    }""",
            """    function isSMSOptionSelected() {
        const smsEl = findSMSOptionElement();
        if (smsEl) {
            if (smsEl.getAttribute('aria-checked') === 'true') return true;
            if (smsEl.querySelector('[aria-checked="true"]')) return true;
            const checkedInput = smsEl.querySelector('input[type="radio"]:checked');
            if (checkedInput) return true;
        }
        const radios = Array.from(document.querySelectorAll('div[role="radio"]')).filter(isElementVisible);
        if (radios.length >= 2 && radios[1].getAttribute('aria-checked') === 'true') {
            return true;
        }
        return false;
    }"""
        )

        // 3. Speed up Step 4 post-password check & Step 5 Muse->2FA redirect (cuts ~6.5s delay!)
        out = out.replace(
            """                        isProcessing = false;
                        processingStartedAt = 0;
                    }, 1300);""",
            """                        isProcessing = false;
                        processingStartedAt = 0;
                    }, 600);"""
        )
        out = out.replace(
            """        else if (step === 5) {
            const curHref5 = (window.location.href || '').toLowerCase();
            if (curHref5.includes("auth.meta.com") && step5WaitCount < 14) {
                step5WaitCount++;
                notify2faStatus(5, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Completing login redirect...`);
                return;
            }
            isProcessing = true;
            processingStartedAt = Date.now();
            notify2faStatus(5, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Authorizing session...`);
            setTimeout(() => {
                notify2faStatus(5, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Opening 2FA page...`);
                step5WaitCount = 0;
                setStep(6);
                chrome.runtime.sendMessage({ action: "NAVIGATE_2FA" });
                isProcessing = false;
                processingStartedAt = 0;
            }, 1600);
        }""",
            """        else if (step === 5) {
            const curHref5 = (window.location.href || '').toLowerCase();
            if (curHref5.includes("auth.meta.com") && step5WaitCount < 3) {
                step5WaitCount++;
                notify2faStatus(5, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Completing login redirect...`);
                return;
            }
            isProcessing = true;
            processingStartedAt = Date.now();
            notify2faStatus(5, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Opening 2FA page...`);
            setTimeout(() => {
                step5WaitCount = 0;
                setStep(6);
                chrome.runtime.sendMessage({ action: "NAVIGATE_2FA" });
                isProcessing = false;
                processingStartedAt = 0;
            }, 250);
        }"""
        )

        // 4. Fix Step 6 & Step 7 stalls (password re-auth, direct Auth App transition, single click SMS radio)
        out = out.replace(
            """        else if (step === 6) {
            const screenText = (document.body.innerText || '').toLowerCase();
            if (screenText.includes("add phone number") || document.querySelector('input[type="tel"], input[name="phone_number"]')) {
                setStep(8);
                checkCount = 0;
            } else if (screenText.includes("sms or whatsapp") || screenText.includes("choose how you want")) {
                setStep(7);
                checkCount = 0;
            } else {
                const getStartedBtn = findGetStartedButton();
                if (getStartedBtn) {
                    isProcessing = true;
                    processingStartedAt = Date.now();
                    notify2faStatus(6, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Clicking 'Get started'...`);
                    normalClick(getStartedBtn);
                    setTimeout(() => {
                        isProcessing = false;
                        processingStartedAt = 0;
                    }, 650);
                } else if (screenText.includes("two-factor authentication") && !screenText.includes("loading")) {
                    const acctItem = document.querySelector('a[href*="two_factor"]') || findClickableByText("meta");
                    if (acctItem && isElementVisible(acctItem)) {
                        isProcessing = true;
                        processingStartedAt = Date.now();
                        notify2faStatus(6, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Selecting account for 2FA...`);
                        normalClick(acctItem);
                        setTimeout(() => {
                            isProcessing = false;
                            processingStartedAt = 0;
                        }, 750);
                    }
                }
            }
        }
        else if (step === 7) {
            const screenText = (document.body.innerText || '').toLowerCase();
            if (screenText.includes("add phone number") || document.querySelector('input[type="tel"], input[name="phone_number"]')) {
                setStep(8);
                checkCount = 0;
                return;
            }

            if (isSMSOptionSelected()) {
                isProcessing = true;
                notify2faStatus(7, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] SMS selected -> Continue`);
                const continueBtn = findContinueButton() || findConfirmOrContinueButton();
                if (continueBtn) {
                    normalClick(continueBtn);
                    setTimeout(() => {
                        isProcessing = false;
                    }, 800);
                } else {
                    isProcessing = false;
                }
            } else {
                isProcessing = true;
                notify2faStatus(7, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Selecting SMS option...`);
                const smsInfoEl = findSMSOptionElement();
                if (smsInfoEl) {
                    normalClick(smsInfoEl);
                }
                const radios = document.querySelectorAll('div[role="radio"]');
                if (radios.length >= 2) {
                    normalClick(radios[1]);
                }
                setTimeout(() => {
                    isProcessing = false;
                }, 800);
            }
        }""",
            """        else if (step === 6) {
            const screenText = (document.body.innerText || '').toLowerCase();
            const pass6 = Array.from(document.querySelectorAll('input[type="password"]')).find(isElementVisible);
            if (pass6) {
                isProcessing = true;
                processingStartedAt = Date.now();
                if (pass6.value !== savedPassword) {
                    notify2faStatus(6, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Re-entering password...`);
                    setReactInputValue(pass6, savedPassword);
                }
                setTimeout(() => {
                    const cBtn = findContinueButton() || findNextButton() || findConfirmOrContinueButton();
                    if (cBtn) normalClick(cBtn);
                    setTimeout(() => { isProcessing = false; processingStartedAt = 0; }, 850);
                }, 400);
                return;
            }
            if (screenText.includes("instructions for setup") || screenText.includes("scan this barcode") ||
                screenText.includes("set up extra protection") || screenText.includes("help protect your account") ||
                screenText.includes("connect device") || screenText.includes("enter the 6-digit code")) {
                setStep(12);
                checkCount = 0;
            } else if (screenText.includes("add phone number") || Array.from(document.querySelectorAll('input[type="tel"], input[name="phone_number"]')).some(isElementVisible)) {
                setStep(8);
                checkCount = 0;
            } else if (screenText.includes("sms or whatsapp") || screenText.includes("choose how you want") || screenText.includes("text message (sms)")) {
                setStep(7);
                checkCount = 0;
            } else {
                const getStartedBtn = findGetStartedButton() || findClickableByText("set up");
                if (getStartedBtn) {
                    isProcessing = true;
                    processingStartedAt = Date.now();
                    notify2faStatus(6, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Clicking 'Get started'...`);
                    normalClick(getStartedBtn);
                    setTimeout(() => {
                        isProcessing = false;
                        processingStartedAt = 0;
                    }, 600);
                } else if (screenText.includes("two-factor authentication") && !screenText.includes("loading")) {
                    let acctItem = Array.from(document.querySelectorAll('a[href*="two_factor"], div[role="button"], button')).find(el => {
                        if (!isElementVisible(el)) return false;
                        if (el.closest('header, nav, [role="banner"]')) return false;
                        const t = (el.innerText || '').trim().toLowerCase();
                        return t.includes('@') || (t.includes('meta') && t.length > 4 && t.length < 80);
                    });
                    if (!acctItem) acctItem = document.querySelector('a[href*="two_factor"]') || findClickableByText("meta");
                    if (acctItem && isElementVisible(acctItem)) {
                        isProcessing = true;
                        processingStartedAt = Date.now();
                        notify2faStatus(6, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Selecting account for 2FA...`);
                        normalClick(acctItem);
                        setTimeout(() => {
                            isProcessing = false;
                            processingStartedAt = 0;
                        }, 650);
                    }
                }
            }
        }
        else if (step === 7) {
            const screenText = (document.body.innerText || '').toLowerCase();
            if (screenText.includes("instructions for setup") || screenText.includes("scan this barcode") ||
                screenText.includes("connect device") || screenText.includes("enter the 6-digit code")) {
                setStep(12);
                checkCount = 0;
                return;
            }
            if (screenText.includes("add phone number") || Array.from(document.querySelectorAll('input[type="tel"], input[name="phone_number"]')).some(isElementVisible)) {
                setStep(8);
                checkCount = 0;
                return;
            }
            if (isSMSOptionSelected()) {
                isProcessing = true;
                processingStartedAt = Date.now();
                notify2faStatus(7, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] SMS selected -> Continue`);
                const continueBtn = findContinueButton() || findConfirmOrContinueButton();
                if (continueBtn) {
                    normalClick(continueBtn);
                    setTimeout(() => {
                        isProcessing = false;
                        processingStartedAt = 0;
                    }, 650);
                } else {
                    isProcessing = false;
                    processingStartedAt = 0;
                }
            } else {
                isProcessing = true;
                processingStartedAt = Date.now();
                notify2faStatus(7, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Selecting SMS option...`);
                const smsInfoEl = findSMSOptionElement();
                if (smsInfoEl) {
                    normalClick(smsInfoEl);
                } else {
                    const radios = Array.from(document.querySelectorAll('div[role="radio"]')).filter(isElementVisible);
                    if (radios.length >= 2) {
                        normalClick(radios[1]);
                    } else if (radios.length === 1) {
                        normalClick(radios[0]);
                    }
                }
                setTimeout(() => {
                    isProcessing = false;
                    processingStartedAt = 0;
                }, 600);
            }
        }"""
        )

        // 5. Fix Step 8, 9, 10, 11 stalls (visible tel input check, error number retry, Contact Points labels)
        out = out.replace(
            """        else if (step === 8) {
            const phoneInput = document.querySelector('input[type="tel"], input[type="text"], input[name="phone_number"], input[autocomplete="tel"]');
            if (phoneInput) {
                isProcessing = true;

                if (!phoneInput.value || phoneInput.value.trim().length < 5) {
                    const randomNum = generateRandomCountryNumber();
                    current2FAPhone = randomNum;
                    chrome.storage.local.set({ 'current_2fa_phone': current2FAPhone });
                    notify2faStatus(8, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] 2FA Number: ${'$'}{randomNum}`);
                    setReactInputValue(phoneInput, randomNum);
                }

                setTimeout(() => {
                    const nextBtn = findNextButton() || findConfirmOrContinueButton();
                    if (nextBtn && !nextBtn.disabled && nextBtn.getAttribute('aria-disabled') !== 'true') {
                        normalClick(nextBtn);

                        setTimeout(() => {
                            notify2faStatus(8, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Opening Contact Points...`);
                            setStep(9);
                            chrome.runtime.sendMessage({ action: "NAVIGATE_CONTACT_POINTS" });
                            isProcessing = false;
                            processingStartedAt = 0;
                            checkCount = 0;
                        }, 2100);
                    } else {
                        isProcessing = false;
                        processingStartedAt = 0;
                    }
                }, 800);
            }
        }""",
            """        else if (step === 8) {
            const bodyTxt8 = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
            if (bodyTxt8.includes("enter confirmation code") || bodyTxt8.includes("enter the 6-digit code we sent") || bodyTxt8.includes("check your messages")) {
                notify2faStatus(8, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Number accepted -> Opening Contact Points...`);
                setStep(9);
                chrome.runtime.sendMessage({ action: "NAVIGATE_CONTACT_POINTS" });
                checkCount = 0;
                return;
            }
            const pass8 = Array.from(document.querySelectorAll('input[type="password"]')).find(isElementVisible);
            if (pass8) {
                isProcessing = true;
                processingStartedAt = Date.now();
                if (pass8.value !== savedPassword) setReactInputValue(pass8, savedPassword);
                setTimeout(() => {
                    const cBtn = findContinueButton() || findNextButton();
                    if (cBtn) normalClick(cBtn);
                    setTimeout(() => { isProcessing = false; processingStartedAt = 0; }, 800);
                }, 400);
                return;
            }
            const phoneInput = Array.from(document.querySelectorAll('input[type="tel"], input[name="phone_number"], input[autocomplete="tel"], input[inputmode="tel"]')).find(isElementVisible) ||
                Array.from(document.querySelectorAll('input[type="text"]')).find(isElementVisible);
            if (phoneInput) {
                isProcessing = true;
                processingStartedAt = Date.now();
                const hasNumErr = bodyTxt8.includes("valid phone") || bodyTxt8.includes("invalid") || bodyTxt8.includes("try another") || bodyTxt8.includes("couldn't");
                if (hasNumErr || !phoneInput.value || phoneInput.value.trim().length < 5) {
                    const randomNum = generateRandomCountryNumber();
                    current2FAPhone = randomNum;
                    chrome.storage.local.set({ 'current_2fa_phone': current2FAPhone });
                    notify2faStatus(8, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] 2FA Number: ${'$'}{randomNum}`);
                    setReactInputValue(phoneInput, randomNum);
                }
                setTimeout(() => {
                    const nextBtn = findNextButton() || findConfirmOrContinueButton();
                    if (nextBtn && !nextBtn.disabled && nextBtn.getAttribute('aria-disabled') !== 'true') {
                        normalClick(nextBtn);
                        setTimeout(() => {
                            const afterLow8 = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
                            const errAfter = afterLow8.includes("valid phone") || afterLow8.includes("invalid") || afterLow8.includes("try another");
                            const stillTel8 = Array.from(document.querySelectorAll('input[type="tel"], input[name="phone_number"]')).some(isElementVisible);
                            if (errAfter && stillTel8) {
                                const retryNum = generateRandomCountryNumber();
                                current2FAPhone = retryNum;
                                chrome.storage.local.set({ 'current_2fa_phone': retryNum });
                                setReactInputValue(phoneInput, retryNum);
                                isProcessing = false;
                                processingStartedAt = 0;
                                return;
                            }
                            notify2faStatus(8, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Opening Contact Points...`);
                            setStep(9);
                            chrome.runtime.sendMessage({ action: "NAVIGATE_CONTACT_POINTS" });
                            isProcessing = false;
                            processingStartedAt = 0;
                            checkCount = 0;
                        }, 1600);
                    } else {
                        isProcessing = false;
                        processingStartedAt = 0;
                    }
                }, 650);
            }
        }"""
        )

        out = out.replace(
            """const addContactBtn = findClickableByText("add new contact info") || findClickableByText("add a new contact");""",
            """const addContactBtn = findClickableByText("add new contact info") || findClickableByText("add a new contact") || findClickableByText("add new contact");"""
        )
        out = out.replace(
            """            const addMobileBtn = findClickableByText("add mobile number");
            if (addMobileBtn) {
                isProcessing = true;
                notify2faStatus(10, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Clicking 'Add mobile number'...`);
                normalClick(addMobileBtn);
                setTimeout(() => {
                    setStep(11);
                    isProcessing = false;
                    checkCount = 0;
                }, 650);
            } else if (checkCount % 8 === 0) {
                const retryAddContact = findClickableByText("add new contact info") || findClickableByText("add a new contact");""",
            """            if (Array.from(document.querySelectorAll('input[type="tel"], input[name="phone_number"]')).some(isElementVisible)) {
                setStep(11);
                checkCount = 0;
                return;
            }
            const addMobileBtn = findClickableByText("add mobile number");
            if (addMobileBtn) {
                isProcessing = true;
                processingStartedAt = Date.now();
                notify2faStatus(10, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Clicking 'Add mobile number'...`);
                normalClick(addMobileBtn);
                setTimeout(() => {
                    setStep(11);
                    isProcessing = false;
                    processingStartedAt = 0;
                    checkCount = 0;
                }, 550);
            } else if (checkCount % 4 === 0) {
                const retryAddContact = findClickableByText("add new contact info") || findClickableByText("add a new contact") || findClickableByText("add new contact");"""
        )

        out = out.replace(
            """        else if (step === 11) {
            const phoneInput = document.querySelector('input[type="tel"], input[type="text"], input[name="phone_number"], input[autocomplete="tel"]');
            if (phoneInput) {
                isProcessing = true;
                const numToUse = (current2FAPhone || generateRandomCountryNumber()).replace(/^\+/, '');
                current2FAPhone = numToUse;
                chrome.storage.local.set({ 'current_2fa_phone': numToUse });
                if (!phoneInput.value || phoneInput.value.trim() !== numToUse) {
                    notify2faStatus(11, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Adding Mobile: ${'$'}{numToUse}`);
                    setReactInputValue(phoneInput, numToUse);
                }
                setTimeout(() => {
                    const nextBtn = findNextButton() || findConfirmOrContinueButton();
                    if (nextBtn && !nextBtn.disabled && nextBtn.getAttribute('aria-disabled') !== 'true') {
                        normalClick(nextBtn);
                        setTimeout(() => {
                            notify2faStatus(11, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Starting Auth App 2FA...`);
                            capturedSecretKey = '';
                            authAppOtpSubmittedAt = 0;
                            chrome.storage.local.set({ 'captured_secret_key': '' });
                            setStep(12);
                            chrome.runtime.sendMessage({ action: "NAVIGATE_2FA" });
                            isProcessing = false;
                            processingStartedAt = 0;
                            checkCount = 0;
                        }, 2100);
                    } else {
                        isProcessing = false;
                        processingStartedAt = 0;
                    }
                }, 750);
            }
        }""",
            """        else if (step === 11) {
            const bodyTxt11 = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
            if (bodyTxt11.includes("enter confirmation code") || bodyTxt11.includes("we sent a code")) {
                capturedSecretKey = '';
                authAppOtpSubmittedAt = 0;
                chrome.storage.local.set({ 'captured_secret_key': '' });
                setStep(12);
                chrome.runtime.sendMessage({ action: "NAVIGATE_2FA" });
                checkCount = 0;
                return;
            }
            const phoneInput = Array.from(document.querySelectorAll('input[type="tel"], input[name="phone_number"], input[autocomplete="tel"], input[inputmode="tel"]')).find(isElementVisible) ||
                Array.from(document.querySelectorAll('input[type="text"]')).find(isElementVisible);
            if (phoneInput) {
                isProcessing = true;
                processingStartedAt = Date.now();
                const hasErr11 = bodyTxt11.includes("valid phone") || bodyTxt11.includes("invalid") || bodyTxt11.includes("try another") || bodyTxt11.includes("couldn't");
                const numToUse = ((hasErr11 ? '' : current2FAPhone) || generateRandomCountryNumber()).replace(/^\+/, '');
                current2FAPhone = numToUse;
                chrome.storage.local.set({ 'current_2fa_phone': numToUse });
                if (!phoneInput.value || phoneInput.value.trim() !== numToUse) {
                    notify2faStatus(11, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Adding Mobile: ${'$'}{numToUse}`);
                    setReactInputValue(phoneInput, numToUse);
                }
                setTimeout(() => {
                    const nextBtn = findNextButton() || findConfirmOrContinueButton();
                    if (nextBtn && !nextBtn.disabled && nextBtn.getAttribute('aria-disabled') !== 'true') {
                        normalClick(nextBtn);
                        setTimeout(() => {
                            const afterLow11 = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
                            const errAfter11 = afterLow11.includes("valid phone") || afterLow11.includes("invalid") || afterLow11.includes("try another");
                            const stillTel11 = Array.from(document.querySelectorAll('input[type="tel"], input[name="phone_number"]')).some(isElementVisible);
                            if (errAfter11 && stillTel11) {
                                const retry11 = generateRandomCountryNumber().replace(/^\+/, '');
                                current2FAPhone = retry11;
                                chrome.storage.local.set({ 'current_2fa_phone': retry11 });
                                setReactInputValue(phoneInput, retry11);
                                isProcessing = false;
                                processingStartedAt = 0;
                                return;
                            }
                            notify2faStatus(11, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Starting Auth App 2FA...`);
                            capturedSecretKey = '';
                            authAppOtpSubmittedAt = 0;
                            chrome.storage.local.set({ 'captured_secret_key': '' });
                            setStep(12);
                            chrome.runtime.sendMessage({ action: "NAVIGATE_2FA" });
                            isProcessing = false;
                            processingStartedAt = 0;
                            checkCount = 0;
                        }, 1600);
                    } else {
                        isProcessing = false;
                        processingStartedAt = 0;
                    }
                }, 650);
            }
        }"""
        )

        // 6. Fix Step 12 FK Auth App 2FA stalls (especially in concurrent Tab 2):
        //    - Make secret banner pointer-events:none and expose __resetV165SecretKey
        //    - Make findAuthButtonByText skip banner, skip hidden/disabled controls, and match aria-label
        //    - Make scanFullScreenForSecretKey read live DOM before stale cached key and ignore banner
        //    - Upgrade safeAuthClick with PointerEvent + MouseEvent + elementFromPoint + optional force bypass
        //    - Prevent Copy key from blocking Enter code, and harden Connect device + 6-digit OTP steps
        out = out.replace(
            "banner.style.cssText = 'position:fixed;top:0;left:0;width:100%;background:#1877f2;color:#ffffff;font-family:sans-serif;font-weight:bold;font-size:14px;text-align:center;padding:10px 5px;z-index:9999999;box-shadow:0px 4px 12px rgba(0,0,0,0.4);letter-spacing:0.5px;';",
            "banner.style.cssText = 'position:fixed;top:0;left:0;width:100%;pointer-events:none;background:#1877f2;color:#ffffff;font-family:sans-serif;font-weight:bold;font-size:14px;text-align:center;padding:10px 5px;z-index:9999999;box-shadow:0px 4px 12px rgba(0,0,0,0.4);letter-spacing:0.5px;';"
        )
        out = out.replace(
            """    function removeSecretBanner() {
        try {
            const banner = document.getElementById('meta-2fa-top-banner');
            if (banner) banner.remove();
        } catch (e) {}
    }""",
            """    function removeSecretBanner() {
        try {
            const banner = document.getElementById('meta-2fa-top-banner');
            if (banner) banner.remove();
        } catch (e) {}
    }
    window.__resetV165SecretKey = function() {
        capturedSecretKey = '';
        authAppOtpSubmittedAt = 0;
        removeSecretBanner();
    };"""
        )
        out = out.replace(
            """    function findAuthButtonByText(textToFind) {
        const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
        let node;
        while ((node = walker.nextNode())) {
            if (node.textContent.replace(/\s+/g, ' ').trim().toLowerCase() === textToFind.toLowerCase()) {
                let el = node.parentElement;
                let btn = el.closest('button, div[role="button"], a, div[tabindex]') || el;
                const rect = btn.getBoundingClientRect();
                if (rect.width > 0 && rect.height > 0) return btn;
            }
        }
        return null;
    }""",
            """    function findAuthButtonByText(textToFind) {
        if (!document.body) return null;
        const target = textToFind.replace(/\s+/g, ' ').trim().toLowerCase();
        const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
        let node;
        while ((node = walker.nextNode())) {
            const parentEl = node.parentElement;
            if (!parentEl || (parentEl.closest && parentEl.closest('#meta-2fa-top-banner'))) continue;
            const norm = node.textContent.replace(/\s+/g, ' ').trim().toLowerCase();
            if (norm === target) {
                const btn = parentEl.closest('button, div[role="button"], [role="button"], span[role="button"], a, div[tabindex]') || parentEl;
                if (!btn || (btn.closest && btn.closest('#meta-2fa-top-banner'))) continue;
                if (btn.disabled || btn.getAttribute('aria-disabled') === 'true') continue;
                if (!isElementVisible(btn)) continue;
                return btn;
            }
        }
        const labeled = document.querySelectorAll('button, div[role="button"], [role="button"], span[role="button"], a, div[tabindex]');
        for (const el of labeled) {
            if (el.closest && el.closest('#meta-2fa-top-banner')) continue;
            if (el.disabled || el.getAttribute('aria-disabled') === 'true') continue;
            if (!isElementVisible(el)) continue;
            const label = (el.getAttribute('aria-label') || el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim().toLowerCase();
            if (label === target) return el;
        }
        return null;
    }"""
        )
        out = out.replace(
            """    function scanFullScreenForSecretKey() {
        if (capturedSecretKey && isValidSecretKey(capturedSecretKey)) return capturedSecretKey;
        const copyBtn = findAuthButtonByText("Copy key");
        if (copyBtn) {
            let parent = copyBtn.closest('div');
            for (let depth = 0; depth < 5 && parent; depth++) {
                const txt = (parent.innerText || parent.textContent || '').replace(/\u00A0/g, ' ');
                const blockMatch = txt.match(/\b([A-Z2-7]{4}\s+){3}[A-Z2-7]{4}\b/gi);
                if (blockMatch && blockMatch[0]) {
                    const cleanKey = blockMatch[0].replace(/[^A-Z2-7]/gi, '').toUpperCase();
                    if (cleanKey.length >= 16 && cleanKey.length <= 32) return cleanKey;
                }
                const matches = txt.match(/\b([A-Z2-7]{4}[\s-]?){4,8}\b/gi);
                if (matches) {
                    for (const match of matches) {
                        if (isValidSecretKey(match)) {
                            return match.replace(/[^A-Z2-7]/gi, '').toUpperCase();
                        }
                    }
                }
                parent = parent.parentElement;
            }
        }
        const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
        let node;
        while ((node = walker.nextNode())) {
            const raw = node.textContent.replace(/\u00A0/g, ' ').trim();
            if (isValidSecretKey(raw)) {
                return raw.replace(/[^A-Z2-7]/gi, '').toUpperCase();
            }
        }
        return null;
    }""",
            """    function scanFullScreenForSecretKey() {
        const copyBtn = findAuthButtonByText("Copy key");
        if (copyBtn) {
            let parent = copyBtn.closest('div') || copyBtn.parentElement;
            for (let depth = 0; depth < 6 && parent; depth++) {
                const txt = (parent.innerText || parent.textContent || '').replace(/\u00A0/g, ' ');
                const blockMatch = txt.match(/\b([A-Z2-7]{4}\s+){3,7}[A-Z2-7]{4}\b/gi);
                if (blockMatch && blockMatch[0]) {
                    const cleanKey = blockMatch[0].replace(/[^A-Z2-7]/gi, '').toUpperCase();
                    if (cleanKey.length >= 16 && cleanKey.length <= 32 && isValidSecretKey(cleanKey)) return cleanKey;
                }
                const matches = txt.match(/\b([A-Z2-7]{4}[\s-]?){4,8}\b/gi);
                if (matches) {
                    for (const match of matches) {
                        if (isValidSecretKey(match)) {
                            return match.replace(/[^A-Z2-7]/gi, '').toUpperCase();
                        }
                    }
                }
                parent = parent.parentElement;
            }
        }
        if (document.body) {
            const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
            let node;
            while ((node = walker.nextNode())) {
                if (node.parentElement && node.parentElement.closest && node.parentElement.closest('#meta-2fa-top-banner')) continue;
                const raw = node.textContent.replace(/\u00A0/g, ' ').trim();
                if (isValidSecretKey(raw)) {
                    return raw.replace(/[^A-Z2-7]/gi, '').toUpperCase();
                }
            }
        }
        if (capturedSecretKey && isValidSecretKey(capturedSecretKey)) return capturedSecretKey;
        return null;
    }"""
        )
        out = out.replace(
            """    function safeAuthClick(element) {
        if (!element) return;
        const now = Date.now();
        if (now - lastAuthAppClickAt < 800) return;
        lastAuthAppClickAt = now;
        try {
            if (document.activeElement && document.activeElement.tagName === 'INPUT') {
                document.activeElement.blur();
            }
        } catch (e) {}
        try { element.scrollIntoView({ behavior: 'instant', block: 'center' }); } catch (e) {}
        const rect = element.getBoundingClientRect();
        const cx = rect.left + rect.width / 2;
        const cy = rect.top + rect.height / 2;
        try {
            element.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true, view: window, clientX: cx, clientY: cy }));
            element.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, cancelable: true, view: window, clientX: cx, clientY: cy }));
        } catch (e) {}
        try { element.click(); } catch (e) {}
    }""",
            """    function safeAuthClick(element, force) {
        if (!element) return false;
        if (element.disabled || element.getAttribute('aria-disabled') === 'true') return false;
        const now = Date.now();
        const minGap = force ? 900 : 1200;
        if (now - lastAuthAppClickAt < minGap) return false;
        lastAuthAppClickAt = now;
        try {
            if (document.activeElement && document.activeElement.tagName === 'INPUT') {
                document.activeElement.blur();
            }
        } catch (e) {}
        try { element.scrollIntoView({ behavior: 'instant', block: 'center' }); } catch (e) {}
        try { element.click(); } catch (e) {}
        return true;
    }"""
        )
        out = out.replace(
            """            if (authAppOtpSubmittedAt > 0) {
                if (nowMs - authAppOtpSubmittedAt < 2000) return;
                const stillOnOtp = bodyText.includes("get your code from your authentication app") || bodyText.includes("enter the 6-digit code");
                if (!stillOnOtp) {
                    isProcessing = true;
                    const doneBtn = findAuthButtonByText("Done");
                    if (doneBtn) {
                        safeAuthClick(doneBtn);
                    }
                    setTimeout(() => {
                        authAppOtpSubmittedAt = 0;
                        removeSecretBanner();
                        notify2faStatus(12, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Auth App 2FA On -> Opening Contact Points...`);
                        setStep(13);
                        chrome.runtime.sendMessage({ action: "NAVIGATE_CONTACT_POINTS" });
                        isProcessing = false;
                        checkCount = 0;
                    }, doneBtn ? 900 : 600);
                    return;
                } else if (nowMs - authAppOtpSubmittedAt >= 4500) {
                    authAppOtpSubmittedAt = 0;
                } else {
                    return;
                }
            }""",
            """            if (authAppOtpSubmittedAt > 0) {
                const elapsedOtpMs = nowMs - authAppOtpSubmittedAt;
                if (elapsedOtpMs < 3500) return;
                const stillOnOtp = bodyText.includes("get your code from your authentication app") || bodyText.includes("enter the 6-digit code");
                if (!stillOnOtp) {
                    isProcessing = true;
                    processingStartedAt = Date.now();
                    const doneBtn = findAuthButtonByText("Done");
                    if (doneBtn) {
                        safeAuthClick(doneBtn);
                    }
                    setTimeout(() => {
                        authAppOtpSubmittedAt = 0;
                        removeSecretBanner();
                        notify2faStatus(12, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Auth App 2FA On -> Opening Contact Points...`);
                        setStep(13);
                        chrome.runtime.sendMessage({ action: "NAVIGATE_CONTACT_POINTS" });
                        isProcessing = false;
                        processingStartedAt = 0;
                        checkCount = 0;
                    }, doneBtn ? 1100 : 700);
                    return;
                }
                const hasOtpError = bodyText.includes("incorrect") || bodyText.includes("invalid") ||
                    bodyText.includes("didn't work") || bodyText.includes("doesn't match") ||
                    bodyText.includes("try again") || bodyText.includes("check the code") ||
                    bodyText.includes("wrong code");
                if ((hasOtpError && elapsedOtpMs >= 5500) || elapsedOtpMs >= 9500) {
                    authAppOtpSubmittedAt = 0;
                } else {
                    return;
                }
            }"""
        )
        out = out.replace(
            """            // STEP 1: "Set up extra protection" -> Click "Get started"
            if (bodyText.includes("set up extra protection") || bodyText.includes("add an extra login step")) {
                const getStartedBtn = findAuthButtonByText("Get started");
                if (getStartedBtn) {
                    isProcessing = true;
                    notify2faStatus(12, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Auth App: Clicking 'Get started'...`);
                    safeAuthClick(getStartedBtn);
                    checkCount = 0;
                    setTimeout(() => { isProcessing = false; }, 800);
                    return;
                }
            }

            // STEP 2: "Help protect your account" -> Click "Continue"
            if (bodyText.includes("help protect your account") || bodyText.includes("choose how you want to receive")) {
                const continueBtn = findAuthButtonByText("Continue");
                if (continueBtn) {
                    isProcessing = true;
                    notify2faStatus(12, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Auth App: Clicking 'Continue'...`);
                    safeAuthClick(continueBtn);
                    checkCount = 0;
                    setTimeout(() => { isProcessing = false; }, 800);
                    return;
                }
            }

            // STEP 3: "Instructions for setup" -> Capture Key, Show Banner, Click "Enter code"
            if (bodyText.includes("instructions for setup") || bodyText.includes("scan this barcode")) {
                if (bodyText.includes("loading...") && !capturedSecretKey) {
                    return;
                }
                const key = scanFullScreenForSecretKey();
                if (key) {
                    updateCapturedKey(key);
                }
                const copyBtnExists = findAuthButtonByText("Copy key");
                if (copyBtnExists && !capturedSecretKey) {
                    safeAuthClick(copyBtnExists);
                }
                const enterCodeBtn = findAuthButtonByText("Enter code") || findAuthButtonByText("Next");
                if (enterCodeBtn && capturedSecretKey) {
                    isProcessing = true;
                    notify2faStatus(12, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] 2FA Key Captured -> Entering code...`);
                    safeAuthClick(enterCodeBtn);
                    checkCount = 0;
                    setTimeout(() => { isProcessing = false; }, 800);
                    return;
                }
            }

            // STEP 4: "Connect device" -> Fill Device Name & Click "Next"
            if (bodyText.includes("connect device") || bodyText.includes("name this device")) {
                const visibleInputs = Array.from(document.querySelectorAll('input')).filter(inp => {
                    const r = inp.getBoundingClientRect();
                    return r.width > 0 && r.height > 0;
                });
                const nameInput = visibleInputs[0] || document.querySelector('input[type="text"], input:not([type])');
                if (nameInput) {
                    isProcessing = true;
                    notify2faStatus(12, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Naming device '${'$'}{authAppDeviceName}'...`);
                    setAuthReactInputValue(nameInput, authAppDeviceName);
                    checkCount = 0;
                    setTimeout(() => {
                        const nextBtn = findAuthButtonByText("Next");
                        if (nextBtn) {
                            safeAuthClick(nextBtn);
                        }
                        setTimeout(() => { isProcessing = false; }, 800);
                    }, 400);
                    return;
                }
            }

            // STEP 5: "Get your code from your authentication app" -> OTP Fill & Submit
            if (bodyText.includes("get your code from your authentication app") || bodyText.includes("enter the 6-digit code")) {
                const visibleInputs = Array.from(document.querySelectorAll('input')).filter(inp => {
                    const r = inp.getBoundingClientRect();
                    return r.width > 0 && r.height > 0;
                });
                const codeInput = visibleInputs[0] || document.querySelector('input[type="text"], input[type="number"], input[inputmode="numeric"]');
                if (codeInput && capturedSecretKey) {
                    isProcessing = true;
                    notify2faStatus(12, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Generating 2FA OTP...`);
                    getAuthAppOTPCode(capturedSecretKey).then((otpCode) => {
                        if (otpCode && otpCode.length === 6) {
                            notify2faStatus(12, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Submitting 2FA OTP (${'$'}{otpCode})...`);
                            setAuthReactInputValue(codeInput, otpCode);
                            checkCount = 0;
                            setTimeout(() => {
                                const nextBtn = findAuthButtonByText("Next");
                                if (nextBtn) {
                                    safeAuthClick(nextBtn);
                                    authAppOtpSubmittedAt = Date.now();
                                }
                                setTimeout(() => { isProcessing = false; }, 800);
                            }, 400);
                        } else {
                            isProcessing = false;
                        }
                    }).catch(() => {
                        isProcessing = false;
                    });
                    return;
                }
            }""",
            """            // STEP 0: If landed on 2FA hub / account selector, enter Authentication App flow
            if (bodyText.includes("two-factor authentication") &&
                !bodyText.includes("instructions for setup") &&
                !bodyText.includes("help protect your account") &&
                !bodyText.includes("connect device") &&
                !bodyText.includes("get your code from your authentication app") &&
                !bodyText.includes("enter the 6-digit code") &&
                !bodyText.includes("two-factor authentication is on") &&
                !bodyText.includes("loading...")) {
                const authOpt = findAuthButtonByText("Authentication app") || findAuthButtonByText("Get started") || findAuthButtonByText("Add extra security");
                const acctLink = document.querySelector('a[href*="two_factor"]');
                const target12 = authOpt || (acctLink && isElementVisible(acctLink) ? acctLink : null);
                if (target12) {
                    isProcessing = true;
                    processingStartedAt = Date.now();
                    notify2faStatus(12, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Opening Auth App setup...`);
                    safeAuthClick(target12, true);
                    checkCount = 0;
                    setTimeout(() => { isProcessing = false; processingStartedAt = 0; }, 700);
                    return;
                }
            }
            // STEP 1: "Set up extra protection" -> Click "Get started"
            if (bodyText.includes("set up extra protection") || bodyText.includes("add an extra login step")) {
                const getStartedBtn = findAuthButtonByText("Get started") || findAuthButtonByText("Set up");
                if (getStartedBtn) {
                    isProcessing = true;
                    processingStartedAt = Date.now();
                    notify2faStatus(12, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Auth App: Clicking 'Get started'...`);
                    safeAuthClick(getStartedBtn, true);
                    checkCount = 0;
                    setTimeout(() => { isProcessing = false; processingStartedAt = 0; }, 700);
                    return;
                }
            }
            // STEP 2: "Help protect your account" -> Select "Authentication app" radio then click "Continue"
            if (bodyText.includes("help protect your account") || bodyText.includes("choose how you want to receive")) {
                const authRadio = Array.from(document.querySelectorAll('div[role="radio"], label, div[role="button"]')).find(el => {
                    if (!isElementVisible(el)) return false;
                    const t = (el.innerText || '').toLowerCase();
                    return t.includes("authentication app") || t.includes("authenticator app");
                });
                if (authRadio) {
                    const alreadyChecked = authRadio.getAttribute('aria-checked') === 'true' ||
                        !!authRadio.querySelector('[aria-checked="true"], input[type="radio"]:checked');
                    if (!alreadyChecked) {
                        isProcessing = true;
                        processingStartedAt = Date.now();
                        notify2faStatus(12, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Selecting Authentication app...`);
                        safeAuthClick(authRadio, true);
                        setTimeout(() => { isProcessing = false; processingStartedAt = 0; }, 500);
                        return;
                    }
                }
                const continueBtn = findAuthButtonByText("Continue") || findAuthButtonByText("Next");
                if (continueBtn) {
                    isProcessing = true;
                    processingStartedAt = Date.now();
                    notify2faStatus(12, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Auth App: Clicking 'Continue'...`);
                    safeAuthClick(continueBtn, true);
                    checkCount = 0;
                    setTimeout(() => { isProcessing = false; processingStartedAt = 0; }, 700);
                    return;
                }
            }
            // STEP 3: "Instructions for setup" -> Capture Key, Show Banner, Click "Enter code"
            if (bodyText.includes("instructions for setup") || bodyText.includes("scan this barcode")) {
                if (bodyText.includes("loading...") && !capturedSecretKey) {
                    return;
                }
                let key = scanFullScreenForSecretKey();
                if (!key) {
                    const spans = document.querySelectorAll('span, code, strong, div');
                    for (let si = 0; si < spans.length; si++) {
                        if (spans[si].closest && spans[si].closest('#meta-2fa-top-banner')) continue;
                        const st = (spans[si].innerText || '').replace(/[^A-Za-z2-7]/g, '').toUpperCase();
                        if (st.length >= 16 && st.length <= 32 && /[A-Z]/.test(st) && /[2-7]/.test(st) && isValidSecretKey(st)) {
                            key = st;
                            break;
                        }
                    }
                }
                if (key) {
                    updateCapturedKey(key);
                } else {
                    const copyBtnExists = findAuthButtonByText("Copy key");
                    if (copyBtnExists && !capturedSecretKey) {
                        safeAuthClick(copyBtnExists);
                    }
                }
                const enterCodeBtn = findAuthButtonByText("Enter code") || findAuthButtonByText("Continue") || findAuthButtonByText("Next");
                if (enterCodeBtn && capturedSecretKey) {
                    isProcessing = true;
                    processingStartedAt = Date.now();
                    notify2faStatus(12, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] 2FA Key Captured -> Entering code...`);
                    setTimeout(() => {
                        safeAuthClick(enterCodeBtn);
                        checkCount = 0;
                        setTimeout(() => { isProcessing = false; processingStartedAt = 0; }, 1600);
                    }, 500);
                    return;
                }
            }
            // STEP 4: "Connect device" -> Fill Device Name & Click "Next"
            if (bodyText.includes("connect device") || bodyText.includes("name this device")) {
                const visibleInputs = Array.from(document.querySelectorAll('input')).filter(inp => {
                    if (inp.closest && inp.closest('#meta-2fa-top-banner')) return false;
                    if (inp.disabled || inp.readOnly) return false;
                    const r = inp.getBoundingClientRect();
                    return r.width > 0 && r.height > 0 && isElementVisible(inp);
                });
                const nameInput = visibleInputs[0] || document.querySelector('input[type="text"], input:not([type])');
                if (nameInput) {
                    isProcessing = true;
                    processingStartedAt = Date.now();
                    notify2faStatus(12, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Naming device '${'$'}{authAppDeviceName}'...`);
                    setAuthReactInputValue(nameInput, authAppDeviceName);
                    checkCount = 0;
                    setTimeout(() => {
                        const nextBtn = findAuthButtonByText("Next") || findAuthButtonByText("Continue");
                        if (nextBtn) {
                            safeAuthClick(nextBtn);
                        }
                        setTimeout(() => { isProcessing = false; processingStartedAt = 0; }, 1500);
                    }, 650);
                    return;
                }
            }
            // STEP 5: "Get your code from your authentication app" -> Calm Single-Submit OTP
            if (bodyText.includes("get your code from your authentication app") || bodyText.includes("enter the 6-digit code")) {
                if (authAppOtpSubmittedAt > 0) return;
                if (!capturedSecretKey) {
                    try {
                        const bannerEl = document.getElementById('meta-2fa-top-banner');
                        const bannerKey = (bannerEl ? bannerEl.innerText : '').replace(/[^A-Za-z2-7]/g, '').toUpperCase();
                        if (bannerKey.length >= 16 && bannerKey.length <= 32) {
                            capturedSecretKey = bannerKey;
                        } else if (window.AndroidMetaAiBridge && window.AndroidMetaAiBridge.storageGet) {
                            const stObj = JSON.parse(window.AndroidMetaAiBridge.storageGet() || '{}');
                            if (stObj && stObj.captured_secret_key && stObj.captured_secret_key.length >= 16) {
                                capturedSecretKey = stObj.captured_secret_key;
                            }
                        }
                    } catch (e) {}
                }
                const visibleInputs = Array.from(document.querySelectorAll('input')).filter(inp => {
                    if (inp.closest && inp.closest('#meta-2fa-top-banner')) return false;
                    if (inp.disabled || inp.readOnly) return false;
                    const r = inp.getBoundingClientRect();
                    return r.width > 0 && r.height > 0 && isElementVisible(inp);
                });
                const codeInput = visibleInputs[0] || document.querySelector('input[type="text"], input[type="number"], input[inputmode="numeric"]');
                if (codeInput && capturedSecretKey) {
                    isProcessing = true;
                    processingStartedAt = Date.now();
                    try {
                        if (window.AndroidMetaAiBridge && window.AndroidMetaAiBridge.ping2faHeartbeat) {
                            window.AndroidMetaAiBridge.ping2faHeartbeat();
                        }
                    } catch (e) {}
                    const secLeft = 30 - (Math.floor(Date.now() / 1000) % 30);
                    const boundaryWaitMs = secLeft <= 2 ? (secLeft * 1000) + 450 : 0;
                    notify2faStatus(12, boundaryWaitMs > 0
                        ? `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Waiting for fresh 2FA OTP...`
                        : `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Generating 2FA OTP...`);
                    setTimeout(() => {
                        processingStartedAt = Date.now();
                        getAuthAppOTPCode(capturedSecretKey).then((otpCode) => {
                            if (otpCode && otpCode.length === 6) {
                                notify2faStatus(12, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Entering 2FA OTP (${'$'}{otpCode})...`);
                                setAuthReactInputValue(codeInput, otpCode);
                                checkCount = 0;
                                setTimeout(() => {
                                    const curVal = String(codeInput.value || '').replace(/\D/g, '');
                                    if (curVal !== otpCode) {
                                        setAuthReactInputValue(codeInput, otpCode);
                                    }
                                    setTimeout(() => {
                                        const nextBtn = findAuthButtonByText("Next") || findAuthButtonByText("Continue") || findAuthButtonByText("Confirm");
                                        if (nextBtn && safeAuthClick(nextBtn)) {
                                            authAppOtpSubmittedAt = Date.now();
                                            processingStartedAt = Date.now();
                                            notify2faStatus(12, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Verifying 2FA OTP (${'$'}{otpCode})...`);
                                        }
                                        setTimeout(() => { isProcessing = false; processingStartedAt = 0; }, 2200);
                                    }, curVal !== otpCode ? 600 : 150);
                                }, 850);
                            } else {
                                isProcessing = false;
                                processingStartedAt = 0;
                            }
                        }).catch(() => {
                            isProcessing = false;
                            processingStartedAt = 0;
                        });
                    }, boundaryWaitMs);
                    return;
                }
            }"""
        )

        // Speed up Step 13 empty-email check slightly
        out = out.replace(
            """if (bodyTxt13.includes("contact info") && !bodyTxt13.includes("@") && checkCount >= 6)""",
            """if (bodyTxt13.includes("contact info") && !bodyTxt13.includes("@") && checkCount >= 4)"""
        )

        // Ensure ALL remaining isProcessing = true blocks also stamp processingStartedAt
        out = out.replace(
            Regex("""isProcessing\s*=\s*true;(?!\s*processingStartedAt)"""),
            "isProcessing = true; processingStartedAt = Date.now();"
        )
        return EmbeddedDexScripts.patchMuseLoginPauseGate(out)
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

        if (synchronized(activeTabSessions) { activeTabSessions.isNotEmpty() }) {
            destroyAllTabSessionsAndProfilesSync()
        }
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
        setStage3Indicator("🔐 Step 2 ($total Isolated Tabs): 🧹 Preparing...", "#C4B5FD")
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

        val rowLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        for ((colIdx, sess) in createdSessions.withIndex()) {
            val cardLp = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.MATCH_PARENT,
                1f
            ).apply {
                if (createdSessions.size == 2 && colIdx == 0) marginEnd = (4 * d).toInt()
            }
            sess.cardView.layoutParams = cardLp
            rowLayout.addView(sess.cardView)
        }
        tabsGridContainer.addView(rowLayout)

        switchTab("webview")
        tabsGridContainer.post {
            for (s in createdSessions) {
                applyResponsiveTabScale(s)
            }
        }
        updateMultiTabCountersUi()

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
                    seedStage1TrustCookies(cm, sess.email)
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
                seedStage1TrustCookies(cm, sess.email)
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
        if (container.descendantFocusability != ViewGroup.FOCUS_AFTER_DESCENDANTS) {
            container.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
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
            if (wv.settings.textZoom != 100) wv.settings.textZoom = 100
            if (wv.pivotX != 0f) wv.pivotX = 0f
            if (wv.pivotY != 0f) wv.pivotY = 0f
            if (kotlin.math.abs(wv.scaleX - 1f) > 0.002f) wv.scaleX = 1f
            if (kotlin.math.abs(wv.scaleY - 1f) > 0.002f) wv.scaleY = 1f
            return
        }

        val targetMinW = 360f * d
        val targetMinH = 640f * d
        if (wv.settings.textZoom != 90) wv.settings.textZoom = 90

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
            for (s in sessions) applyResponsiveTabScale(s)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createAndConfigureTabSession(tabIndex: Int, email: String, password: String): WebViewTabSession {
        val d = resources.displayMetrics.density
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val stage1Ua = stage1BrowserSnapshotByEmail[email]?.userAgent
        val profile = createRandomIncognitoProfile(tabIndex, overrideUserAgent = stage1Ua)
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
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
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
        settings.textZoom = 85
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
                        // Once Muse login redirects back to muse.ai, wait for Start FK 2FA unless already authorized
                        if (session.autoStep == "5" && lower.contains("muse.ai") && !lower.contains("auth.") && !lower.contains("login")) {
                            ui.postDelayed({
                                if (!stopRequested && twofaBatchRunning && session.stageState == TabStageState.RUNNING &&
                                    session.webView === view && (session.autoStep == "5" || session.autoStep == "5.5")
                                ) {
                                    if (fk2faBatchAuthorized) {
                                        synchronized(session.lock) {
                                            session.autoStep = "6"
                                            session.lastProgressAtMs = System.currentTimeMillis()
                                        }
                                        updateTabHeaderStatus(session, "S5 • Opening 2FA...", "#C4B5FD")
                                        view?.loadUrl(TWO_FACTOR_URL, buildViaBrowserHeaders())
                                    } else {
                                        var markedNow = false
                                        synchronized(session.lock) {
                                            if (!session.museLoginReady) {
                                                session.museLoginReady = true
                                                session.autoStep = "5.5"
                                                session.lastProgressAtMs = System.currentTimeMillis()
                                                session.watchdogRecoveryCount = 0
                                                markedNow = true
                                            }
                                        }
                                        if (markedNow) {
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
                            }, 350L)
                        }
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
        } catch (_: Exception) {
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
                ui.postDelayed(tick, 2500L)
                return@Runnable
            }

            val stepNumNow = session.autoStep.toDoubleOrNull()?.toInt() ?: 1
            val idleLimitMs = if (stepNumNow == 12) 30_000L else 13_000L
            val idleMs = System.currentTimeMillis() - session.lastProgressAtMs
            if (idleMs > idleLimitMs) {
                if (session.watchdogRecoveryCount >= 4) {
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
                    stepNum == 12 -> {
                        synchronized(session.lock) {
                            session.capturedSecretKey = ""
                        }
                        try {
                            wv.evaluateJavascript("window.__resetV165SecretKey && window.__resetV165SecretKey();", null)
                        } catch (_: Exception) {
                        }
                        wv.loadUrl(TWO_FACTOR_URL, buildViaBrowserHeaders())
                    }
                    stepNum == 5 && !fk2faBatchAuthorized -> {
                        if (curUrl.isBlank() || curUrl == "about:blank") {
                            wv.loadUrl(MUSE_START_URL, buildViaBrowserHeaders())
                        } else {
                            wv.reload()
                        }
                    }
                    stepNum in 5..8 -> wv.loadUrl(TWO_FACTOR_URL, buildViaBrowserHeaders())
                    stepNum in 9..11 || stepNum in 13..16 -> wv.loadUrl(CONTACT_POINTS_URL, buildViaBrowserHeaders())
                    else -> wv.reload()
                }
            }

            ui.postDelayed(tick, 2500L)
        }
        ui.postDelayed(tick, 3000L)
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

    private fun stopAllProcesses() {
        stopRequested = true
        isCreatingBatch = false
        twofaBatchRunning = false
        fk2faBatchAuthorized = false
        twofaCleanupScheduled = false
        activeStage1ProxyLabel = ""
        releaseActiveStage1ProxyClient()
        activeStage1Runner?.destroySync()
        activeStage1Runner = null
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
            if (isFinishing || isDestroyed) return@post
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
        clearWebViewCacheDirsOnly()
    }

    private fun expireRemainingMetaCookies(cm: CookieManager) {
        val urlsAndDomains = listOf(
            SecureApiVault.museHomeUrl() to ".muse.ai",
            SecureApiVault.platformMuseBase() to ".muse.ai",
            SecureApiVault.gadgetsMuseBase() to ".muse.ai",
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

    private fun clearWebViewCacheDirsOnly() {
        try {
            bgCleanupExecutor.execute {
                try {
                    val dataRoot = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        applicationContext.dataDir
                    } else {
                        applicationContext.filesDir.parentFile
                    }
                    val appWebViewDir = if (dataRoot != null) File(dataRoot, "app_webview") else null
                    if (appWebViewDir != null && appWebViewDir.exists()) {
                        appWebViewDir.listFiles()?.forEach { child ->
                            if (child.name.lowercase(Locale.US).contains(INCOG_PROFILE_PREFIX)) {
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
                if (name.startsWith(INCOG_PROFILE_PREFIX)) {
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
                if (isFinishing || isDestroyed) return@removeAllCookies
                expireRemainingMetaCookies(defaultCm)
                defaultCm.flush()
                deleteAllIncogProfiles()
                clearWebViewCacheDirsOnly()
                ui.postDelayed({
                    if (!isFinishing && !isDestroyed) {
                        onComplete()
                    }
                }, 160L)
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
            if (isFinishing || isDestroyed) return@post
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
    // PER-TAB @JavascriptInterface BRIDGE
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
        fun ping2faHeartbeat() {
            session.lastProgressAtMs = System.currentTimeMillis()
        }

        @JavascriptInterface
        fun on2faStepStatus(stepNum: Int, msg: String) {
            val clean = msg.replace(Regex("^\\[\\d+/\\d+\\]\\s*"), "").trim()
            val newLabel = "S$stepNum • $clean"
            if (session.lastStatusText != newLabel) {
                session.lastProgressAtMs = System.currentTimeMillis()
                session.watchdogRecoveryCount = 0
                updateTabHeaderStatus(session, newLabel, "#C4B5FD")
                setCreateTicker("[T${session.tabIndex + 1}] $clean", "#C4B5FD")
            }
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
                    etPassword.text.toString().trim().ifEmpty { DEFAULT_PASSWORD }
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

                // Deduct 1 V165 approval slot ONLY now because this account completed 100% (Create + Muse + FK 2FA + Del Mail)
                AdminControlManager.consumeV165SuccessSlot(this@NumberMetaV165Activity) { res ->
                    ui.post {
                        if (isFinishing || isDestroyed) return@post
                        res.onSuccess { updated ->
                            if (!AdminControlManager.isCurrentUserAdmin() && AdminControlManager.getRemainingV165Quota() <= 0) {
                                synchronized(multiProfileFallbackQueue) {
                                    multiProfileFallbackQueue.clear()
                                }
                                val msg = if (updated != null && updated.accountLimit > 0 && updated.remainingAccounts() <= 0) {
                                    "⛔ আপনার V165 সফল অ্যাকাউন্ট লিমিট (${updated.accountLimit}/${updated.accountLimit}) সম্পন্ন হয়েছে!"
                                } else {
                                    "🔒 আপনার V165 অনুমোদনের সীমা বা মেয়াদ শেষ হয়েছে! নতুন অনুমোদনের জন্য অ্যাডমিনকে বলুন।"
                                }
                                setCreateTicker(msg, "#FBBF24")
                            }
                            refreshV165ApprovalUi()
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
            if (!AdminControlManager.isCurrentUserAdmin() && AdminControlManager.getRemainingV165Quota() <= 0) {
                synchronized(multiProfileFallbackQueue) {
                    multiProfileFallbackQueue.clear()
                }
            }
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
                refreshV165ApprovalUi()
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
                "NumberMetaV165Accounts",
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
