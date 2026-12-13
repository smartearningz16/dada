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
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.DragEvent
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.ProfileStore
import androidx.webkit.ProxyConfig as WebKitProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.ScriptHandler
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
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class HorizonMeta10Activity : AppCompatActivity() {

    private val webFileChooser = WebViewFileChooserHelper(this)
    private var onExtensionPickedCallback: ((List<Uri>) -> Unit)? = null
    private val extensionZipPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (!uris.isNullOrEmpty()) {
            onExtensionPickedCallback?.invoke(uris)
        }
    }

    companion object {
        private const val PREFS_NAME = "horizon_meta_10_prefs"
        private const val KEY_STORAGE_JSON = "horizon10_storage_json"
        private const val KEY_MUSE_COOKIE = "horizon10_muse_cookie"
        private const val KEY_MUSE_COOKIE_SOURCE = "horizon10_muse_cookie_source"
        private const val MUSE_SRC_MANUAL = "manual"
        private const val MUSE_SRC_AUTO_DIRECT = "auto_direct"
        private const val MUSE_SRC_AUTO_PROXY = "auto_proxy"
        private const val KEY_ACCEPT_LANGUAGE = "horizon10_accept_language"
        private const val KEY_SELECTED_COUNTRY = "horizon10_phone_country"
        private const val KEY_META_JURISDICTION = "horizon10_meta_jurisdiction"
        private const val KEY_BATCH_COUNT = "horizon10_batch_count"
        private const val KEY_SAVED_PASS = "horizon10_saved_password"
        private const val KEY_READY_EMAILS = "horizon10_ready_emails"
        private const val KEY_LATEST_BATCH_EMAILS = "horizon10_latest_batch_emails"
        private const val KEY_STAGE2_PENDING_START = "horizon10_stage2_pending_start"
        private const val KEY_PROXY_HOST = "horizon10_proxy_host"
        private const val KEY_PROXY_PORT = "horizon10_proxy_port"
        private const val KEY_PROXY_USER = "horizon10_proxy_user"
        private const val KEY_PROXY_PASS = "horizon10_proxy_pass"
        private const val KEY_PROXY_COUNTRY = "horizon10_proxy_country"
        private const val KEY_PROXY_IP = "horizon10_proxy_ip"
        private const val KEY_PROXY_SCHEME = "horizon10_proxy_scheme"
        private const val KEY_PROXY_ENABLED = "horizon10_proxy_enabled"

        private const val DEFAULT_ACCEPT_LANGUAGE = "en-US,en;q=0.9"
        private const val MIN_BATCH = 1
        private const val MAX_BATCH = 6

        private const val MODE_IDLE = "idle"
        private const val MODE_SETUP_2FA = "setup_2fa"

        private val MUSE_START_URL get() = SecureApiVault.museReferer()
        private val TWO_FACTOR_URL get() = SecureApiVault.metaTwoFactorUrl()
        private val CONTACT_POINTS_URL get() = SecureApiVault.metaContactPointsUrl()

        private const val CHROME_UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Mobile Safari/537.36"

        private data class MetaJurisdictionOption(val code: String, val flag: String, val name: String)

        private val META_JURISDICTION_OPTIONS = listOf(
            MetaJurisdictionOption("US", "🇺🇸", "United States"),
            MetaJurisdictionOption("UK", "🇬🇧", "United Kingdom"),
            MetaJurisdictionOption("BD", "🇧🇩", "Bangladesh"),
            MetaJurisdictionOption("DE", "🇩🇪", "Germany"),
            MetaJurisdictionOption("DR", "🇩🇴", "Dominican Rep."),
            MetaJurisdictionOption("CA", "🇨🇦", "Canada")
        )
        private const val JURISDICTION_RANDOM = "RANDOM"

        private data class AcceptLanguageOption(val label: String, val headerValue: String)

        private val ACCEPT_LANGUAGE_PRESETS = listOf(
            AcceptLanguageOption("🇺🇸 English (US) — Default", "en-US,en;q=0.9"),
            AcceptLanguageOption("🇬🇧 English (UK)", "en-GB,en;q=0.9"),
            AcceptLanguageOption("🇨🇦 English (Canada)", "en-CA,en;q=0.9"),
            AcceptLanguageOption("🇦🇺 English (Australia)", "en-AU,en;q=0.9"),
            AcceptLanguageOption("🇫🇷 French (France)", "fr-FR,fr;q=0.9,en-US;q=0.8,en;q=0.7"),
            AcceptLanguageOption("🇨🇦 French (Canada)", "fr-CA,fr;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇧🇪 French (Belgium)", "fr-BE,fr;q=0.9,nl-BE;q=0.7"),
            AcceptLanguageOption("🇨🇭 French (Switzerland)", "fr-CH,fr;q=0.9,de-CH;q=0.7"),
            AcceptLanguageOption("🇩🇪 German (Germany)", "de-DE,de;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇪🇸 Spanish (Spain)", "es-ES,es;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇲🇽 Spanish (Mexico)", "es-MX,es;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇺🇸 Spanish (US)", "es-US,es;q=0.9,en-US;q=0.8"),
            AcceptLanguageOption("🇧🇷 Portuguese (Brazil)", "pt-BR,pt;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇵🇹 Portuguese (Portugal)", "pt-PT,pt;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇮🇹 Italian (Italy)", "it-IT,it;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇳🇱 Dutch (Netherlands)", "nl-NL,nl;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇧🇩 Bengali (Bangladesh)", "bn-BD,bn;q=0.9,en-US;q=0.8,en;q=0.7"),
            AcceptLanguageOption("🇮🇳 Hindi (India)", "hi-IN,hi;q=0.9,en-IN;q=0.8,en;q=0.7"),
            AcceptLanguageOption("🇸🇦 Arabic (Saudi Arabia)", "ar-SA,ar;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇯🇵 Japanese (Japan)", "ja-JP,ja;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇰🇷 Korean (Korea)", "ko-KR,ko;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇹🇷 Turkish (Turkey)", "tr-TR,tr;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇷🇺 Russian (Russia)", "ru-RU,ru;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇮🇩 Indonesian", "id-ID,id;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇹🇭 Thai (Thailand)", "th-TH,th;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇻🇳 Vietnamese", "vi-VN,vi;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇵🇱 Polish (Poland)", "pl-PL,pl;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇲🇾 Malay (Malaysia)", "ms-MY,ms;q=0.9,en;q=0.8"),
            AcceptLanguageOption("🇲🇲 Burmese (Myanmar)", "my-MM,my;q=0.9,en;q=0.8")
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
            val cores = intArrayOf(4, 6, 8)
            val mems = intArrayOf(4, 6, 8)
            val charging = secureRandom.nextBoolean()
            val batteryPct = (32 + secureRandom.nextInt(63)) / 100.0
            val dischargingSec = if (charging) -1 else (4200 + secureRandom.nextInt(14400))
            val quotaMb = 256L + secureRandom.nextInt(320)
            val suffix = randomHexId(6)
            return IncognitoSessionProfile(
                profileName = "incog10_t${tabSlot}_${System.currentTimeMillis()}_$suffix",
                sessionSeed = secureRandom.nextLong() and 0x7FFFFFFFL,
                hwConcurrency = cores[secureRandom.nextInt(cores.size)],
                deviceMemoryGb = mems[secureRandom.nextInt(mems.size)],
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

        private fun primaryLangTag(acceptLanguage: String): String {
            return acceptLanguage.split(',').firstOrNull()?.substringBefore(';')?.trim()
                ?.takeIf { it.isNotEmpty() } ?: "en-US"
        }

        private fun jsLanguagesArrayLiteral(acceptLanguage: String): String {
            val tags = acceptLanguage.split(',')
                .map { it.substringBefore(';').trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .ifEmpty { listOf("en-US", "en") }
            return tags.joinToString(prefix = "[", postfix = "]") { "'${it.replace("'", "")}'" }
        }

        private fun buildViaBrowserHeaders(acceptLanguage: String): Map<String, String> = mapOf(
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/jxl,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7",
            "Accept-Language" to acceptLanguage.ifBlank { DEFAULT_ACCEPT_LANGUAGE },
            "DNT" to "1",
            "DPR" to "2",
            "Upgrade-Insecure-Requests" to "1",
            "Sec-CH-Prefers-Color-Scheme" to "light"
        )

        private fun buildIncognitoStealthJs(profile: IncognitoSessionProfile, acceptLanguage: String): String {
            val primaryLang = primaryLangTag(acceptLanguage).replace("'", "")
            val langsArrJs = jsLanguagesArrayLiteral(acceptLanguage)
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
                if (window.__incognito10ShieldSeed === SESSION_SEED) return;
                window.__incognito10ShieldSeed = SESSION_SEED;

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
                        get: function() { return $langsArrJs; },
                        configurable: true
                    });
                    Object.defineProperty(navigator, 'language', {
                        get: function() { return '$primaryLang'; },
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
                    if (navigator.mediaDevices && typeof navigator.mediaDevices.enumerateDevices === 'function') {
                        var fakeDevs = [
                            { deviceId: '${profile.micDeviceId}', kind: 'audioinput', label: '', groupId: '${profile.mediaGroupId}' },
                            { deviceId: '${profile.speakerDeviceId}', kind: 'audiooutput', label: '', groupId: '${profile.mediaGroupId}' },
                            { deviceId: '${profile.camDeviceId}', kind: 'videoinput', label: '', groupId: '${profile.mediaGroupId}' }
                        ];
                        navigator.mediaDevices.enumerateDevices = function() {
                            return Promise.resolve(fakeDevs);
                        };
                    }
                } catch (e) {}
                try {
                    if (typeof navigator.getBattery === 'function') {
                        var fakeBattery = {
                            charging: ${profile.batteryCharging},
                            chargingTime: $chargingTimeExpr,
                            dischargingTime: $dischargingExpr,
                            level: ${profile.batteryLevel},
                            addEventListener: function() {},
                            removeEventListener: function() {},
                            dispatchEvent: function() { return false; }
                        };
                        navigator.getBattery = function() { return Promise.resolve(fakeBattery); };
                    }
                } catch (e) {}
                try {
                    if (navigator.storage && typeof navigator.storage.estimate === 'function') {
                        navigator.storage.estimate = function() {
                            return Promise.resolve({ quota: ${profile.storageQuotaBytes}, usage: 0 });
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
                    }
                } catch (e) {}
            })();
            """.trimIndent()
        }
    }

    private enum class PipelineStage {
        IDLE,
        STAGE1_BATCH_CREATE,
        STAGE3_READY_WAIT,
        STAGE3_MUSE_AND_2FA
    }

    private enum class TabStageState {
        RUNNING,
        DONE,
        SKIPPED
    }

    private class HorizonTabSession(
        val tabIndex: Int,
        val password: String,
        val acceptLanguage: String,
        val incognitoProfile: IncognitoSessionProfile,
        val stealthJs: String,
        val cardView: LinearLayout,
        val tvHeader: TextView,
        val btnExpand: Button,
        val webContainer: FrameLayout,
        val overlayStatusView: TextView,
        val logRowView: TextView,
        val numericTabId: Int
    ) {
        val lock = Any()

        @Volatile var webView: WebView? = null
        @Volatile var boundProfileName: String? = null
        val customExtScriptHandlers: MutableList<ScriptHandler> = Collections.synchronizedList(mutableListOf())
        @Volatile var stageState: TabStageState = TabStageState.RUNNING
        @Volatile var autoStep: String = "1"
        @Volatile var museLoginReady: Boolean = false
        @Volatile var currentEmail: String = ""
        @Volatile var current2faPhone: String = ""
        @Volatile var capturedSecretKey: String = ""
        @Volatile var authOtpSubmittedAtMs: Long = 0L
        @Volatile var lastStatusText: String = "Init"
        @Volatile var lastProgressAtMs: Long = System.currentTimeMillis()
        @Volatile var watchdogRecoveryCount: Int = 0
        @Volatile var mainFrameRetryCount: Int = 0
        @Volatile var watchdogActive: Boolean = false
    }

    private val nextTabIdSeq = AtomicInteger(1)

    private var adminGuard: AdminControlManager.GuardHandle? = null
    private lateinit var prefs: SharedPreferences
    private val ui = Handler(Looper.getMainLooper())
    private val storageLock = Any()

    // Tabs & Navigation
    private val isMetaOnlyEdition: Boolean by lazy { BuildConfig.APP_EDITION == "META" }
    private lateinit var tvHeaderTitle: TextView
    private lateinit var tvHeaderSubtitle: TextView
    private var btnHeaderLang: Button? = null
    private lateinit var btnSwitchWork: Button
    private lateinit var btnTabSetup: Button
    private lateinit var btnTabWebView: Button
    private lateinit var scrollSetupPanel: ScrollView
    private lateinit var layoutWebViewPanel: LinearLayout

    // Setup Views
    private lateinit var formCard: LinearLayout
    private lateinit var btnUploadExtensionsTop: Button
    private lateinit var btnLanguageDialog: Button
    private lateinit var btnJurisdictionDialog: Button
    private lateinit var btnPhoneCountryDialog: Button
    private lateinit var btnSetProxy: Button
    private lateinit var btnProxyToggle: Button
    private lateinit var tvProxyStatus: TextView
    private lateinit var tvMuseCookieLabel: TextView
    private lateinit var etMuseCookieBox: EditText
    private lateinit var btnPasteMuseCookie: Button
    private lateinit var btnAutoMuseCookie: Button
    private lateinit var btnSaveMuseCookie: Button
    private lateinit var btnClearMuseCookie: Button
    private lateinit var tvPasswordWorkersLabel: TextView
    private lateinit var etBatchCount: EditText
    private lateinit var etPassword: EditText
    private lateinit var tvQuotaBanner: TextView
    private lateinit var tvStatusSummary: TextView
    private lateinit var tvStage1Status: TextView
    private lateinit var tvStage2Status: TextView
    private lateinit var tvStage3Status: TextView
    private lateinit var tvStatusTicker: TextView
    private lateinit var btnStartPipeline: Button
    private lateinit var btnStopAll: Button
    private lateinit var btnStartFk2faControl: Button
    private lateinit var threadRowsContainer: LinearLayout

    // Gate 1 Card (Muse Login Start after Terminal OTP)
    private lateinit var stage2ReadyCard: LinearLayout
    private lateinit var tvStage2ReadyTitle: TextView
    private lateinit var etStage2ReadyAccounts: EditText
    private lateinit var btnStartStage2MuseLogin: Button
    private lateinit var btnClearStage2Accounts: Button

    // Final Accounts Card (after FK 2FA + Email Delete)
    private lateinit var final2faCard: LinearLayout
    private lateinit var tvFinal2faTitle: TextView
    private lateinit var etFinal2faNumbers: EditText
    private lateinit var btnCopyFinalNumbers: Button
    private lateinit var btnClearFinalNumbers: Button

    // WebView Panel Views
    private lateinit var tvWebStatus: TextView
    private lateinit var btnUploadExtensionsWeb: Button
    private lateinit var btnReloadAllTabs: Button
    private lateinit var btnStopWeb: Button
    private lateinit var btnViewAllOtpWeb: Button
    private lateinit var btnStartFk2faWeb: Button
    private lateinit var multiTabGridContainer: LinearLayout

    // Hidden Muse Cookie Auto-Collector & Extension Background Host
    private lateinit var hiddenCookieHost: FrameLayout
    private lateinit var hiddenExtBgHost: FrameLayout
    private var cookieCollectorWebView: WebView? = null
    private var cookieCollectorProfileName: String? = null
    private var cookieCollectPollRunnable: Runnable? = null
    private var cookieCollectTimeoutRunnable: Runnable? = null
    private val cookieCollectSeq = AtomicInteger(0)
    @Volatile private var activeCookieWebViewProxyBridge: NewFacebookEngine.LocalProxyBridge? = null
    @Volatile private var webViewProxyOverrideActive: Boolean = false

    // Pipeline Runtime State
    @Volatile private var currentStage: PipelineStage = PipelineStage.IDLE
    @Volatile private var pipelineRunning: Boolean = false
    @Volatile private var stopRequested: Boolean = false
    @Volatile private var fk2faBatchAuthorized: Boolean = false
    @Volatile private var isStartingClear: Boolean = false
    @Volatile private var isCollectingMuseCookie: Boolean = false
    @Volatile private var pendingStage2Password: String = ""
    @Volatile private var stage2PendingManualStart: Boolean = false
    @Volatile private var cleanupScheduled: Boolean = false
    private val pendingQuotaCommits = AtomicInteger(0)
    @Volatile private var focusedTabIndex: Int = -1
    @Volatile private var currentActiveTab: String = "setup"
    @Volatile private var batchTotal: Int = 0

    @Volatile private var activeStage1Thread: Thread? = null
    @Volatile private var activeStage1Executor: ExecutorService? = null
    @Volatile private var cachedProxyConfig: NewFacebookEngine.ProxyConfig? = null
    @Volatile private var activeStage1ProxyLabel: String = ""
    @Volatile private var activeStage1ProxyClient: OkHttpClient? = null
    private val activeStage1WorkerProxies =
        Collections.synchronizedList(mutableListOf<NewFacebookEngine.WorkerProxySession>())
    @Volatile private var stage1ProxyConnecting: Boolean = false
    @Volatile private var lastStage1ProxyIpsSummary: String = ""

    private val stage2ConfirmedEmails = Collections.synchronizedList(mutableListOf<String>())
    private val latestBatchEmails = Collections.synchronizedList(mutableListOf<String>())
    private val activeTabSessions = Collections.synchronizedList(mutableListOf<HorizonTabSession>())
    private val stage3FallbackQueue = Collections.synchronizedList(mutableListOf<String>())
    @Volatile private var multiProfileFallbackPassword: String = ""

    private val bgCleanupExecutor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLanguageManager.init(this)
        configureAppCheck(this, intent)
        AdminControlManager.init(this)

        val user = Firebase.auth.currentUser
        if (user == null || !user.isEmailVerified) {
            Toast.makeText(
                this,
                AppLanguageManager.trSys("Verified Gmail sign-in is required.", "ভেরিফাইড Gmail লগইন প্রয়োজন।"),
                Toast.LENGTH_LONG
            ).show()
            finish()
            return
        }

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        buildUi()
        WebViewExtensionManager.syncBackgroundEngines(this, hiddenExtBgHost)
        restoreSavedPreferences()
        applyLanguageUi()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentActiveTab == "webview") {
                    switchTab("setup")
                } else if (pipelineRunning) {
                    AlertDialog.Builder(this@HorizonMeta10Activity)
                        .setTitle(AppLanguageManager.trMeta("⚠️ Task Running", "⚠️ কাজ চলছে"))
                        .setMessage(AppLanguageManager.trMeta("Stop the running process and exit?", "প্রসেস থামিয়ে বের হতে চান?"))
                        .setPositiveButton(AppLanguageManager.trMeta("Stop & Exit", "থামিয়ে বের হোন")) { _, _ ->
                            stopAllProcesses()
                            finish()
                        }
                        .setNegativeButton(AppLanguageManager.trMeta("Stay", "থাকুন"), null)
                        .show()
                } else {
                    finish()
                }
            }
        })

        adminGuard = AdminControlManager.attachActivityGuard(
            activity = this,
            workKey = AdminControlManager.WORK_HORIZON_META_10,
            allowSwitchWork = true,
            allowQuotaExhaustedCopy = { hasCompletedNumbersVisible() }
        )
        AdminControlManager.addHorizonApprovalListener(horizonApprovalListener)
    }

    @Volatile
    private var isCheckingServerQuotaForStage3: Boolean = false

    @Volatile
    private var liveQuotaSyncActive: Boolean = false

    private val horizonLiveQuotaSyncRunnable = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed || !liveQuotaSyncActive) {
                liveQuotaSyncActive = false
                return
            }
            AdminControlManager.refreshHorizonApprovalAsync(this@HorizonMeta10Activity)
            val nextDelayMs = if (pipelineRunning || hasAnyRunningTabs()) 4_000L else 12_000L
            ui.postDelayed(this, nextDelayMs)
        }
    }

    private fun startHorizonLiveQuotaSync() {
        if (liveQuotaSyncActive) return
        liveQuotaSyncActive = true
        ui.removeCallbacks(horizonLiveQuotaSyncRunnable)
        ui.postDelayed(horizonLiveQuotaSyncRunnable, 1_500L)
    }

    private fun stopHorizonLiveQuotaSync() {
        liveQuotaSyncActive = false
        ui.removeCallbacks(horizonLiveQuotaSyncRunnable)
    }

    private val horizonApprovalListener: (AdminControlManager.MetaPaidApprovalRecord?) -> Unit = { rec ->
        ui.post {
            if (!isFinishing && !isDestroyed) {
                refreshAllUi()
                enforceRealtimeQuotaLimit(rec)
            }
        }
    }

    private fun enforceRealtimeQuotaLimit(rec: AdminControlManager.MetaPaidApprovalRecord?) {
        if (!AdminControlManager.isHorizonApprovalLoaded) return
        if (rec == null || !rec.isHorizonValidToRun()) {
            synchronized(stage3FallbackQueue) { stage3FallbackQueue.clear() }
            if (pipelineRunning || hasAnyRunningTabs()) {
                val lockReason = AdminControlManager.getHorizonLockReasonBangla().ifBlank {
                    AppLanguageManager.trMeta("Account limit reached!", "অ্যাকাউন্ট লিমিট শেষ!")
                }
                if (currentStage == PipelineStage.STAGE1_BATCH_CREATE) {
                    stopRequested = true
                    interruptStage1Workers()
                    setStageIndicator(tvStage1Status, "🔒 $lockReason", "#F87171")
                    completePipelineEarly("🔒 $lockReason", "#F87171")
                } else if (currentStage == PipelineStage.STAGE3_MUSE_AND_2FA) {
                    val running = synchronized(activeTabSessions) {
                        activeTabSessions.filter { it.stageState == TabStageState.RUNNING }
                    }
                    for (s in running) {
                        var shouldStop = false
                        synchronized(s.lock) {
                            if (s.stageState == TabStageState.RUNNING) {
                                s.stageState = TabStageState.SKIPPED
                                shouldStop = true
                            }
                        }
                        if (shouldStop) {
                            handleSingleTabFinished(s, isDone = false, detailLine = "🔒 $lockReason")
                        }
                    }
                    setTicker("🔒 $lockReason", "#FBBF24")
                }
            }
            return
        }

        val rem = rec.remainingEffectiveQuota()
        if (currentStage == PipelineStage.STAGE3_MUSE_AND_2FA && rem < Int.MAX_VALUE) {
            val running = synchronized(activeTabSessions) {
                activeTabSessions.filter { it.stageState == TabStageState.RUNNING }
            }
            if (running.size > rem) {
                synchronized(stage3FallbackQueue) { stage3FallbackQueue.clear() }
                // Keep the most-progressed tabs equal to exact global remaining quota; stop excess tabs immediately
                val ranked = running.sortedWith(
                    compareByDescending<HorizonTabSession> { it.autoStep.toDoubleOrNull() ?: 0.0 }
                        .thenByDescending { if (it.museLoginReady) 1 else 0 }
                        .thenBy { it.tabIndex }
                )
                val toCancel = ranked.drop(rem.coerceAtLeast(0))
                val quotaTxt = AppLanguageManager.trMeta(
                    "🔒 Limit Synced\n(${rec.accountsUsed}/${rec.accountLimit})",
                    "🔒 লিমিট সিঙ্ক হয়েছে\n(${rec.accountsUsed}/${rec.accountLimit})"
                )
                for (s in toCancel) {
                    var shouldStop = false
                    synchronized(s.lock) {
                        if (s.stageState == TabStageState.RUNNING) {
                            s.stageState = TabStageState.SKIPPED
                            shouldStop = true
                        }
                    }
                    if (shouldStop) {
                        handleSingleTabFinished(s, isDone = false, detailLine = quotaTxt)
                    }
                }
                setTicker(
                    AppLanguageManager.trMeta(
                        "⚡ Live Quota Synced: ${rec.horizonSummaryLine()} • Trimmed ${toCancel.size} extra tab(s)",
                        "⚡ লাইভ লিমিট সিঙ্ক: ${rec.horizonSummaryLine()} • অতিরিক্ত ${toCancel.size} ট্যাব বন্ধ হয়েছে"
                    ),
                    "#FBBF24"
                )
            } else {
                // Trim fallback queue so total queued + running never exceeds global remaining quota
                val maxFallback = (rem - running.size).coerceAtLeast(0)
                synchronized(stage3FallbackQueue) {
                    while (stage3FallbackQueue.size > maxFallback) {
                        stage3FallbackQueue.removeAt(stage3FallbackQueue.lastIndex)
                    }
                }
            }
        }
    }

    private fun hasCompletedNumbersVisible(): Boolean {
        val arr = readExtStorageJson().optJSONArray("completed_2fa_numbers") ?: return false
        return arr.length() > 0
    }

    @Volatile
    private var isActivityBackgrounded: Boolean = false
    @Volatile
    private var bgKeepAliveLoopActive: Boolean = false

    private val bgKeepAlivePulseRunnable = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) {
                bgKeepAliveLoopActive = false
                return
            }
            val runningSessions = synchronized(activeTabSessions) {
                activeTabSessions.filter { it.stageState == TabStageState.RUNNING }
            }
            if (!pipelineRunning && runningSessions.isEmpty()) {
                bgKeepAliveLoopActive = false
                stopBackgroundKeepAlive()
                return
            }
            if (runningSessions.isNotEmpty() && isActivityBackgrounded) {
                keepAllActiveWebViewsAwake()
            }
            ui.postDelayed(this, 2500L)
        }
    }

    private fun hasAnyRunningTabs(): Boolean = synchronized(activeTabSessions) {
        activeTabSessions.any { it.stageState == TabStageState.RUNNING }
    }

    private fun keepAllActiveWebViewsAwake() {
        val sessions = synchronized(activeTabSessions) { activeTabSessions.toList() }
        for (sess in sessions) {
            val wv = sess.webView ?: continue
            if (sess.stageState == TabStageState.RUNNING) {
                try {
                    wv.resumeTimers()
                    wv.onResume()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun startBackgroundKeepAlive(statusText: String) {
        HorizonKeepAliveService.startOrUpdate(this, statusText)
        if (!bgKeepAliveLoopActive) {
            bgKeepAliveLoopActive = true
            ui.removeCallbacks(bgKeepAlivePulseRunnable)
            ui.postDelayed(bgKeepAlivePulseRunnable, 1500L)
        }
    }

    private fun updateBackgroundKeepAlive(statusText: String) {
        if (pipelineRunning || hasAnyRunningTabs()) {
            HorizonKeepAliveService.startOrUpdate(this, statusText)
        }
    }

    private fun stopBackgroundKeepAlive() {
        bgKeepAliveLoopActive = false
        ui.removeCallbacks(bgKeepAlivePulseRunnable)
        HorizonKeepAliveService.stop(this)
    }

    override fun onResume() {
        super.onResume()
        isActivityBackgrounded = false
        AdminControlManager.refreshNow()
        AdminControlManager.refreshHorizonApprovalAsync(this)
        startHorizonLiveQuotaSync()
        applyLanguageUi()
        if (pipelineRunning || hasAnyRunningTabs()) {
            keepAllActiveWebViewsAwake()
        }
    }

    override fun onPause() {
        isActivityBackgrounded = true
        if (!pipelineRunning && !hasAnyRunningTabs()) {
            stopHorizonLiveQuotaSync()
        }
        if (pipelineRunning || hasAnyRunningTabs()) {
            // Keep WebView timers and JS engine active even when app is minimized
            keepAllActiveWebViewsAwake()
            val runningCount = synchronized(activeTabSessions) {
                activeTabSessions.count { it.stageState == TabStageState.RUNNING }
            }
            val msg = if (runningCount > 0) {
                "Running $runningCount WebView tab(s) in background..."
            } else {
                "Running batch pipeline in background..."
            }
            startBackgroundKeepAlive(msg)
        }
        super.onPause()
    }

    override fun onStop() {
        isActivityBackgrounded = true
        if (pipelineRunning || hasAnyRunningTabs()) {
            keepAllActiveWebViewsAwake()
            ui.postDelayed({
                if (!isFinishing && !isDestroyed && (pipelineRunning || hasAnyRunningTabs())) {
                    keepAllActiveWebViewsAwake()
                }
            }, 300L)
        }
        super.onStop()
    }

    override fun onDestroy() {
        stopHorizonLiveQuotaSync()
        stopBackgroundKeepAlive()
        AdminControlManager.removeHorizonApprovalListener(horizonApprovalListener)
        stopRequested = true
        pipelineRunning = false
        fk2faBatchAuthorized = false
        interruptStage1Workers()
        activeStage1ProxyLabel = ""
        stage1ProxyConnecting = false
        releaseActiveStage1ProxyClient()
        destroyHiddenMuseCookieCollector()
        destroyAllTabSessionsAndProfilesSync()
        WebViewExtensionManager.detachHost()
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
            setBackgroundResource(R.drawable.bg_cyber_canvas)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }
        ViewCompat.setOnApplyWindowInsetsListener(outer) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        // Top Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#070B0E"))
            setPadding((14 * d).toInt(), 0, (14 * d).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (56 * d).toInt()
            )
        }
        val btnBack = Button(this).apply {
            text = "<"
            contentDescription = AppLanguageManager.trMeta("Back", "পেছনে যান")
            textSize = 18f
            setTextColor(Color.parseColor("#34F575"))
            setBackgroundResource(R.drawable.bg_btn_emerald_soft)
            typeface = Typeface.DEFAULT_BOLD
            stateListAnimator = null
            elevation = 0f
            modifierTag("horizon10_back_button")
            layoutParams = LinearLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt()).apply {
                marginEnd = (10 * d).toInt()
            }
            setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        }
        header.addView(btnBack)

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        tvHeaderTitle = TextView(this).apply {
            text = AppLanguageManager.trMeta("3. META AI ULTRA PRO MAX", "৩. মেটা এআই আল্ট্রা প্রো ম্যাক্স")
            textSize = 14f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
        }
        titleCol.addView(tvHeaderTitle)
        tvHeaderSubtitle = TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "Muse Multi-Auto • Create > Start > Muse Login > FK 2FA > Del Mail",
                "মিউজ মাল্টি-অটো • ক্রিয়েট > স্টার্ট > লগইন > FK 2FA > মেইল ডিলিট"
            )
            textSize = 10f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#34F575"))
            setTypeface(sansFont, Typeface.BOLD)
        }
        titleCol.addView(tvHeaderSubtitle)
        header.addView(titleCol)

        if (isMetaOnlyEdition) {
            btnHeaderLang = Button(this).apply {
                text = AppLanguageManager.displayChipLabel()
                contentDescription = AppLanguageManager.trMeta("Change language", "ভাষা পরিবর্তন করুন")
                textSize = 11f
                setTextColor(Color.parseColor("#67E8F9"))
                setBackgroundResource(R.drawable.bg_btn_blue_soft)
                setTypeface(monoFont, Typeface.BOLD)
                stateListAnimator = null
                elevation = 0f
                isAllCaps = false
                minimumHeight = (48 * d).toInt()
                minWidth = (48 * d).toInt()
                setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
                modifierTag("horizon10_language_chip")
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    (48 * d).toInt()
                ).apply { marginEnd = (6 * d).toInt() }
                setOnClickListener { showLanguagePickerDialog() }
            }
            header.addView(btnHeaderLang)
        }

        btnSwitchWork = Button(this).apply {
            text = AppLanguageManager.trMeta("⇄ Work", "⇄ কাজ")
            contentDescription = AppLanguageManager.trMeta("Switch Work", "কাজ পরিবর্তন করুন")
            textSize = 11.5f
            setTextColor(Color.parseColor("#021A0A"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            modifierTag("horizon10_switch_work_button")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (48 * d).toInt()
            )
            setOnClickListener {
                startActivity(
                    Intent(this@HorizonMeta10Activity, WorkSelectorActivity::class.java)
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
        listOf("#22FF66", "#06B6D4", "#A855F7", "#EAB308").forEach { hex ->
            strip.addView(View(this).apply {
                setBackgroundColor(Color.parseColor(hex))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
        }
        outer.addView(strip)

        // Tab Switcher Bar
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#070B0E"))
            setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
        }
        btnTabSetup = Button(this).apply {
            text = AppLanguageManager.trMeta("⚡ CONTROL", "⚡ কন্ট্রোল")
            contentDescription = AppLanguageManager.trMeta("Control Tab", "কন্ট্রোল ট্যাব")
            textSize = 12f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            modifierTag("horizon10_tab_setup")
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { switchTab("setup") }
        }
        btnTabWebView = Button(this).apply {
            text = AppLanguageManager.trMeta("🌐 BROWSER TABS", "🌐 ব্রাউজার ট্যাব")
            contentDescription = AppLanguageManager.trMeta("Browser Tabs", "ব্রাউজার ট্যাব")
            textSize = 12f
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            modifierTag("horizon10_tab_webview")
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f)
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

        hiddenExtBgHost = FrameLayout(this).apply {
            visibility = View.VISIBLE
            alpha = 0.01f
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            layoutParams = FrameLayout.LayoutParams(
                (4 * d).toInt(),
                (4 * d).toInt()
            )
        }
        bodyFrame.addView(hiddenExtBgHost)

        // Setup Scroll Panel
        scrollSetupPanel = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundResource(R.drawable.bg_cyber_canvas)
            isClickable = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (18 * d).toInt())
        }

        // Main Configuration Card
        formCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_emerald)
            setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }

        // Top Upload Extensions Button (Always-on custom ZIP extension runner for all tabs)
        btnUploadExtensionsTop = Button(this).apply {
            text = AppLanguageManager.trMeta("🧩 Upload Extensions", "🧩 এক্সটেনশন আপলোড")
            contentDescription = AppLanguageManager.trMeta("Upload and manage custom browser extensions", "ব্রাউজার এক্সটেনশন আপলোড ও পরিচালনা করুন")
            textSize = 12f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#F8FAFC"))
            setBackgroundResource(R.drawable.bg_btn_violet_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            modifierTag("horizon10_upload_extensions_button")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply { bottomMargin = (8 * d).toInt() }
            setOnClickListener { showUploadExtensionsDialog() }
        }
        formCard.addView(btnUploadExtensionsTop)

        tvQuotaBanner = TextView(this).apply {
            text = AppLanguageManager.trMeta("⏳ Approval & Quota Checking...", "⏳ অ্যাপ্রুভাল ও লিমিট যাচাই হচ্ছে...")
            textSize = 11f
            typeface = monoFont
            setTextColor(Color.parseColor("#4ADE80"))
            setBackgroundResource(R.drawable.bg_badge_green)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        formCard.addView(tvQuotaBanner)

        tvStatusSummary = TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "🍪 Set Cookie • 🌐 Language: en-US,en;q=0.9",
                "🍪 কুকি সেট করুন • 🌐 ভাষা: en-US,en;q=0.9"
            )
            textSize = 10.5f
            typeface = monoFont
            setTextColor(Color.parseColor("#E2E8F0"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        formCard.addView(tvStatusSummary)

        // Action Row 1: Active Language + Region
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        btnLanguageDialog = Button(this).apply {
            text = "🌐 en-US ▼"
            contentDescription = "Select active accept language"
            textSize = 11.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#E0F2FE"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
            modifierTag("horizon10_language_button")
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { showAcceptLanguageDialog() }
        }
        btnJurisdictionDialog = Button(this).apply {
            text = "🌍 Region: US ▼"
            contentDescription = "Select Meta regulation region"
            textSize = 11.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#CCFBF1"))
            setBackgroundResource(R.drawable.bg_btn_teal_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
            modifierTag("horizon10_region_button")
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f)
            setOnClickListener { showJurisdictionDialog() }
        }
        row1.addView(btnLanguageDialog)
        row1.addView(btnJurisdictionDialog)
        formCard.addView(row1)

        // Action Row 2: 2FA Phone Number Country
        btnPhoneCountryDialog = Button(this).apply {
            text = "📱 Number ▼"
            contentDescription = "Select 2FA phone number country"
            textSize = 11.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#FEF08A"))
            setBackgroundResource(R.drawable.bg_btn_amber_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
            modifierTag("horizon10_phone_country_button")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply { bottomMargin = (8 * d).toInt() }
            setOnClickListener { showPhoneCountryPickerDialog() }
        }
        formCard.addView(btnPhoneCountryDialog)

        // Action Row 2.5: Optional Proxy Set + ON/OFF Toggle Button + Live Proxy Status Strip
        val proxyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (6 * d).toInt() }
        }
        btnSetProxy = Button(this).apply {
            text = AppLanguageManager.trMeta("🌐 Set Proxy", "🌐 Proxy সেট")
            contentDescription = AppLanguageManager.trMeta("Configure and test proxy for account creation", "অ্যাকাউন্ট ক্রিয়েটের জন্য প্রক্সি সেট ও টেস্ট করুন")
            textSize = 11.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#E0F2FE"))
            setBackgroundResource(R.drawable.bg_btn_cobalt)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            modifierTag("horizon10_set_proxy_button")
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1.35f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { showProxySetDialog() }
        }
        btnProxyToggle = Button(this).apply {
            text = AppLanguageManager.trMeta("⚪ Proxy: OFF", "⚪ প্রক্সি: OFF")
            contentDescription = AppLanguageManager.trMeta("Toggle Proxy ON or OFF for account creation", "প্রক্সি ON বা OFF করুন")
            textSize = 11.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#CBD5E1"))
            setBackgroundResource(R.drawable.bg_btn_unselected)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
            modifierTag("horizon10_proxy_toggle_button")
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 0.9f)
            setOnClickListener {
                if (pipelineRunning || isStartingClear || isCollectingMuseCookie) {
                    Toast.makeText(
                        this@HorizonMeta10Activity,
                        AppLanguageManager.trMeta("Cannot toggle Proxy while a task is running!", "কাজ চলাকালীন Proxy পরিবর্তন করা যাবে না!"),
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setOnClickListener
                }
                val currentlyOn = isProxyEnabled()
                if (!currentlyOn) {
                    val savedCfg = loadSavedProxyConfig()
                    if (!savedCfg.isValid()) {
                        Toast.makeText(
                            this@HorizonMeta10Activity,
                            AppLanguageManager.trMeta("⚠️ Set & Save Proxy first to turn ON!", "⚠️ ON করতে আগে Set Proxy দিয়ে প্রক্সি সেভ করুন!"),
                            Toast.LENGTH_SHORT
                        ).show()
                        showProxySetDialog()
                        return@setOnClickListener
                    }
                    setProxyEnabled(true)
                    refreshAllUi()
                    Toast.makeText(
                        this@HorizonMeta10Activity,
                        AppLanguageManager.trMeta("🟢 Proxy ON — Create will use saved proxy", "🟢 Proxy ON — এখন Proxy দিয়ে ক্রিয়েট হবে"),
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    setProxyEnabled(false)
                    refreshAllUi()
                    Toast.makeText(
                        this@HorizonMeta10Activity,
                        AppLanguageManager.trMeta("📱 Proxy OFF — Create will use Direct IP", "📱 Proxy OFF — এখন মোবাইলের Direct IP দিয়ে ক্রিয়েট হবে"),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        proxyRow.addView(btnSetProxy)
        proxyRow.addView(btnProxyToggle)
        formCard.addView(proxyRow)

        tvProxyStatus = TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "📱 Direct IP Mode (Mobile IP) — Set & toggle Proxy ON if needed.",
                "📱 Direct IP মোড (মোবাইলের নিজস্ব IP) — চাইলে Proxy সেট করে ON করতে পারেন।"
            )
            textSize = 10.5f
            typeface = monoFont
            setTextColor(Color.parseColor("#94A3B8"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (7 * d).toInt(), (10 * d).toInt(), (7 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        formCard.addView(tvProxyStatus)

        // Dedicated Muse AI Cookie Box (Sub-card matching reference cyber emerald style)
        val cookieSectionCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_cookie_section)
            setPadding((10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        tvMuseCookieLabel = TextView(this).apply {
            text = AppLanguageManager.trMeta("🍪 MUSE AI COOKIE", "🍪 মিউজ AI কুকি")
            textSize = 10.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#4ADE80"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (5 * d).toInt() }
        }
        cookieSectionCard.addView(tvMuseCookieLabel)

        val museBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (6 * d).toInt() }
        }
        btnPasteMuseCookie = Button(this).apply {
            text = AppLanguageManager.trMeta("📋 Paste", "📋 পেস্ট")
            contentDescription = AppLanguageManager.trMeta("Paste Muse AI Cookie", "মিউজ AI কুকি পেস্ট করুন")
            textSize = 10.5f
            maxLines = 1
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)
            modifierTag("horizon10_muse_paste_button")
            layoutParams = LinearLayout.LayoutParams(0, (38 * d).toInt(), 1f).apply {
                marginEnd = (5 * d).toInt()
            }
            setOnClickListener {
                val clip = readClipboardText()
                if (clip.isNotEmpty()) {
                    val norm = normalizeMuseCookie(clip)
                    etMuseCookieBox.setText(norm)
                    saveMuseCookie(norm, MUSE_SRC_MANUAL)
                    refreshAllUi()
                    val hasCsrf = extractMuseCsrf(norm).isNotEmpty()
                    Toast.makeText(
                        this@HorizonMeta10Activity,
                        if (hasCsrf) {
                            AppLanguageManager.trMeta("✅ Muse AI Cookie pasted & saved!", "✅ Muse AI Cookie পেস্ট ও সেভ হয়েছে!")
                        } else {
                            AppLanguageManager.trMeta("⚠️ Pasted, but hatch_native_auth_csrf not found!", "⚠️ পেস্ট হয়েছে, তবে hatch_native_auth_csrf পাওয়া যায়নি!")
                        },
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(
                        this@HorizonMeta10Activity,
                        AppLanguageManager.trMeta("Clipboard is empty!", "Clipboard খালি!"),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        btnAutoMuseCookie = Button(this).apply {
            text = AppLanguageManager.trMeta("⚡ Auto", "⚡ অটো")
            contentDescription = AppLanguageManager.trMeta("Auto fetch Muse AI Cookie", "অটো মিউজ AI কুকি আনুন")
            textSize = 10.5f
            maxLines = 1
            setTextColor(Color.parseColor("#FEF3C7"))
            setBackgroundResource(R.drawable.bg_btn_solid_amber)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)
            modifierTag("horizon10_muse_auto_button")
            layoutParams = LinearLayout.LayoutParams(0, (38 * d).toInt(), 1f).apply {
                marginEnd = (5 * d).toInt()
            }
            setOnClickListener {
                if (pipelineRunning || isStartingClear || isCollectingMuseCookie || stage1ProxyConnecting) return@setOnClickListener
                isEnabled = false
                text = "⏳..."
                collectMuseCookieViaHiddenWebView(getSavedAcceptLanguage(), null) { fetched ->
                    text = AppLanguageManager.trMeta("⚡ Auto", "⚡ অটো")
                    if (!fetched.isNullOrBlank() && extractMuseCsrf(fetched).isNotEmpty()) {
                        saveMuseCookie(fetched, MUSE_SRC_AUTO_DIRECT)
                        etMuseCookieBox.setText(getSavedMuseCookie())
                        Toast.makeText(
                            this@HorizonMeta10Activity,
                            AppLanguageManager.trMeta("✅ Muse AI Cookie auto-fetched!", "✅ Muse AI Cookie Auto-Fetch হয়েছে!"),
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        Toast.makeText(
                            this@HorizonMeta10Activity,
                            AppLanguageManager.trMeta("❌ Muse Cookie not found, enter manually.", "❌ Muse Cookie পাওয়া যায়নি, ম্যানুয়াল দিন।"),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    refreshAllUi()
                }
            }
        }
        btnSaveMuseCookie = Button(this).apply {
            text = AppLanguageManager.trMeta("💾 Save", "💾 সেভ")
            contentDescription = AppLanguageManager.trMeta("Save Muse AI Cookie", "মিউজ AI কুকি সেভ করুন")
            textSize = 10.5f
            maxLines = 1
            setTextColor(Color.parseColor("#021A0A"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)
            modifierTag("horizon10_muse_save_button")
            layoutParams = LinearLayout.LayoutParams(0, (38 * d).toInt(), 1f).apply {
                marginEnd = (5 * d).toInt()
            }
            setOnClickListener {
                val norm = normalizeMuseCookie(etMuseCookieBox.text.toString())
                etMuseCookieBox.setText(norm)
                saveMuseCookie(norm, MUSE_SRC_MANUAL)
                refreshAllUi()
                val csrf = extractMuseCsrf(norm)
                Toast.makeText(
                    this@HorizonMeta10Activity,
                    if (csrf.isNotEmpty()) {
                        AppLanguageManager.trMeta("✅ Muse AI Cookie saved!", "✅ Muse AI Cookie সেভ হয়েছে!")
                    } else {
                        AppLanguageManager.trMeta("⚠️ hatch_native_auth_csrf not found in Muse Cookie!", "⚠️ Muse Cookie তে hatch_native_auth_csrf পাওয়া যায়নি!")
                    },
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        btnClearMuseCookie = Button(this).apply {
            text = AppLanguageManager.trMeta("🧹 Clear", "🧹 ক্লিয়ার")
            contentDescription = AppLanguageManager.trMeta("Clear Muse AI Cookie", "মিউজ AI কুকি মুছুন")
            textSize = 10.5f
            maxLines = 1
            setTextColor(Color.parseColor("#FFE4E6"))
            setBackgroundResource(R.drawable.bg_btn_rose_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)
            modifierTag("horizon10_muse_clear_button")
            layoutParams = LinearLayout.LayoutParams(0, (38 * d).toInt(), 1f)
            setOnClickListener {
                etMuseCookieBox.setText("")
                saveMuseCookie("", "")
                refreshAllUi()
                Toast.makeText(
                    this@HorizonMeta10Activity,
                    AppLanguageManager.trMeta("🧹 Muse Cookie cleared!", "🧹 Muse Cookie ক্লিয়ার হয়েছে!"),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        museBtnRow.addView(btnPasteMuseCookie)
        museBtnRow.addView(btnAutoMuseCookie)
        museBtnRow.addView(btnSaveMuseCookie)
        museBtnRow.addView(btnClearMuseCookie)
        cookieSectionCard.addView(museBtnRow)

        etMuseCookieBox = EditText(this).apply {
            hint = AppLanguageManager.trMeta(
                "Paste Muse AI Cookie (hatch_native_auth_csrf=...)",
                "মিউজ AI কুকি পেস্ট করুন (hatch_native_auth_csrf=...)"
            )
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2
            maxLines = 3
            gravity = Gravity.TOP or Gravity.START
            textSize = 10.5f
            typeface = monoFont
            setTextColor(Color.parseColor("#F8FAFC"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            modifierTag("horizon10_muse_cookie_input")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        cookieSectionCard.addView(etMuseCookieBox)
        formCard.addView(cookieSectionCard)

        // Action Row 3: Custom Password + Parallel Worker Count (Sub-card with glowing violet border)
        val passwordSectionCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_password_section)
            setPadding((10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        tvPasswordWorkersLabel = TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "CUSTOM PASSWORD & PARALLEL WORKERS",
                "কাস্টম পাসওয়ার্ড ও প্যারালাল ওয়ার্কার"
            )
            textSize = 10f
            setTextColor(Color.parseColor("#E9D5FF"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (4 * d).toInt())
        }
        passwordSectionCard.addView(tvPasswordWorkersLabel)
        val row3 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        etPassword = EditText(this).apply {
            hint = AppLanguageManager.trMeta("Password (min 6 chars)", "পাসওয়ার্ড (কমপক্ষে ৬ অক্ষর)")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            }
            isSingleLine = true
            textSize = 12f
            typeface = monoFont
            setTextColor(Color.parseColor("#F8FAFC"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt())
            modifierTag("horizon10_password_input")
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 2.2f).apply {
                marginEnd = (6 * d).toInt()
            }
        }
        etBatchCount = EditText(this).apply {
            hint = "1-6"
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(1))
            gravity = Gravity.CENTER
            isSingleLine = true
            textSize = 13f
            setTypeface(monoFont, Typeface.BOLD)
            setTextColor(Color.parseColor("#FACC15"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
            modifierTag("horizon10_batch_count_input")
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 0.8f)
        }
        row3.addView(etPassword)
        row3.addView(etBatchCount)
        passwordSectionCard.addView(row3)
        formCard.addView(passwordSectionCard)

        // Create & Stop buttons
        val startRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        btnStartPipeline = Button(this).apply {
            text = AppLanguageManager.trMeta("🚀 START NEW BATCH", "🚀 নতুন ব্যাচ শুরু করুন")
            contentDescription = AppLanguageManager.trMeta("Create accounts using live remote config", "লাইভ কনফিগ দিয়ে অ্যাকাউন্ট তৈরি করুন")
            textSize = 12.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_start)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            modifierTag("horizon10_start_create_button")
            layoutParams = LinearLayout.LayoutParams(0, (50 * d).toInt(), 1f)
            setOnClickListener { startCreatePipeline() }
        }
        btnStopAll = Button(this).apply {
            text = AppLanguageManager.trMeta("⏹ STOP", "⏹ থামান")
            contentDescription = AppLanguageManager.trMeta("Stop active batch", "চলমান ব্যাচ থামান")
            textSize = 12f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_stop)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            visibility = View.GONE
            modifierTag("horizon10_stop_button")
            layoutParams = LinearLayout.LayoutParams((86 * d).toInt(), (50 * d).toInt()).apply {
                marginStart = (8 * d).toInt()
            }
            setOnClickListener { stopAllProcesses() }
        }
        startRow.addView(btnStartPipeline)
        startRow.addView(btnStopAll)
        formCard.addView(startRow)

        // Gate 2 Button on Control view (appears only after WebView Muse Login reaches Step 5.5)
        btnStartFk2faControl = Button(this).apply {
            text = AppLanguageManager.trMeta("▶ START FK 2FA (0 Ready)", "▶ FK 2FA শুরু করুন (0 রেডি)")
            contentDescription = AppLanguageManager.trMeta("Start FK 2FA and Delete Email", "FK 2FA ও ইমেইল ডিলিট শুরু করুন")
            textSize = 12.5f
            setTextColor(Color.parseColor("#021A0A"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            visibility = View.GONE
            modifierTag("horizon10_start_fk2fa_control")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (50 * d).toInt()
            ).apply { bottomMargin = (8 * d).toInt() }
            setOnClickListener { startFk2faAfterMuseLogin() }
        }
        formCard.addView(btnStartFk2faControl)

        // Live Stage Indicators
        tvStage1Status = TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "⚡ Stage 1 (Multi-Auto Create): Idle",
                "⚡ ধাপ ১ (মাল্টি-অটো ক্রিয়েট): অপেক্ষমান"
            )
            textSize = 11f
            typeface = monoFont
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, (2 * d).toInt(), 0, (2 * d).toInt())
        }
        tvStage2Status = TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "🌐 Remote Config: Live fetch on every Batch Start",
                "🌐 রিমোট কনফিগ: প্রতি ব্যাচ শুরুতে লাইভ লোড হবে"
            )
            textSize = 11f
            typeface = monoFont
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, (2 * d).toInt(), 0, (2 * d).toInt())
        }
        tvStage3Status = TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "🔐 Stage 3 (Muse Login > FK 2FA > Del Mail): Idle",
                "🔐 ধাপ ৩ (মিউজ লগইন > FK 2FA > মেইল ডিলিট): অপেক্ষমান"
            )
            textSize = 11f
            typeface = monoFont
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, (2 * d).toInt(), 0, (4 * d).toInt())
        }
        tvStatusTicker = TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "Set Muse Cookie & Password, then tap START NEW BATCH.",
                "Muse Cookie ও Password সেট করে নতুন ব্যাচ শুরু বাটনে চাপুন।"
            )
            textSize = 11f
            typeface = sansFont
            setTextColor(Color.parseColor("#FDE047"))
            setBackgroundResource(R.drawable.bg_badge_amber)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        threadRowsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        formCard.addView(tvStage1Status)
        formCard.addView(tvStage2Status)
        formCard.addView(tvStage3Status)
        formCard.addView(tvStatusTicker)
        formCard.addView(threadRowsContainer)
        root.addView(formCard)

        // Gate 1 Card: Ready after Create -> Click Start for Muse AI Login
        stage2ReadyCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundResource(R.drawable.bg_card_emerald)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        tvStage2ReadyTitle = TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "✅ Batch Created (0) — Tap Start to begin Muse Login",
                "✅ ব্যাচ তৈরি (0) — Start চাপলে Muse Login শুরু হবে"
            )
            textSize = 11.5f
            setTextColor(Color.parseColor("#5EEAD4"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (6 * d).toInt())
        }
        stage2ReadyCard.addView(tvStage2ReadyTitle)

        etStage2ReadyAccounts = EditText(this).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            isLongClickable = false
            setTextIsSelectable(false)
            isSingleLine = false
            setHorizontallyScrolling(true)
            minLines = 2
            maxLines = 5
            gravity = Gravity.TOP or Gravity.START
            textSize = 11f
            typeface = monoFont
            setTextColor(Color.parseColor("#E2E8F0"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        stage2ReadyCard.addView(etStage2ReadyAccounts)

        val gate1BtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        btnStartStage2MuseLogin = Button(this).apply {
            text = "▶ START MUSE LOGIN"
            contentDescription = "Start Muse AI login tabs"
            textSize = 12f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#021A0A"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            modifierTag("horizon10_start_muse_login_button")
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { startPendingMuseLoginManually() }
        }
        btnClearStage2Accounts = Button(this).apply {
            text = "🗑"
            contentDescription = "Clear ready accounts"
            textSize = 13f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_btn_rose_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            modifierTag("horizon10_clear_ready_button")
            layoutParams = LinearLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt())
            setOnClickListener {
                synchronized(stage2ConfirmedEmails) { stage2ConfirmedEmails.clear() }
                synchronized(latestBatchEmails) { latestBatchEmails.clear() }
                stage2PendingManualStart = false
                prefs.edit()
                    .remove(KEY_READY_EMAILS)
                    .remove(KEY_LATEST_BATCH_EMAILS)
                    .putBoolean(KEY_STAGE2_PENDING_START, false)
                    .apply()
                refreshAllUi()
            }
        }
        gate1BtnRow.addView(btnStartStage2MuseLogin)
        gate1BtnRow.addView(btnClearStage2Accounts)
        stage2ReadyCard.addView(gate1BtnRow)
        root.addView(stage2ReadyCard)

        // Final 2FA Completed Accounts Card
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
            textSize = 12f
            setTextColor(Color.parseColor("#4ADE80"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (6 * d).toInt())
        }
        final2faCard.addView(tvFinal2faTitle)

        etFinal2faNumbers = EditText(this).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            isSingleLine = false
            setHorizontallyScrolling(true)
            minLines = 2
            maxLines = 7
            gravity = Gravity.TOP or Gravity.START
            textSize = 11f
            typeface = monoFont
            setTextColor(Color.parseColor("#F8FAFC"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        final2faCard.addView(etFinal2faNumbers)

        val finalBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        btnCopyFinalNumbers = Button(this).apply {
            text = AppLanguageManager.trMeta("📋 COPY ALL ACCOUNTS", "📋 সব অ্যাকাউন্ট কপি করুন")
            contentDescription = AppLanguageManager.trMeta("Copy completed 2FA accounts", "সম্পন্ন হওয়া 2FA অ্যাকাউন্ট কপি করুন")
            textSize = 12f
            setTextColor(Color.parseColor("#021A0A"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            modifierTag("horizon10_copy_final_button")
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener {
                val txt = etFinal2faNumbers.text.toString().trim()
                if (txt.isEmpty()) {
                    Toast.makeText(
                        this@HorizonMeta10Activity,
                        AppLanguageManager.trMeta("No completed accounts to copy!", "কপি করার মতো অ্যাকাউন্ট নেই!"),
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    copyTextToClipboard(
                        "Horizon2faAccounts",
                        txt,
                        AppLanguageManager.trMeta("✅ Completed 2FA Accounts copied!", "✅ Completed 2FA Accounts কপি হয়েছে!")
                    )
                }
            }
        }
        btnClearFinalNumbers = Button(this).apply {
            text = "🗑"
            contentDescription = "Clear completed 2FA list"
            textSize = 13f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_btn_rose_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            modifierTag("horizon10_clear_final_button")
            layoutParams = LinearLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt())
            setOnClickListener {
                synchronized(storageLock) {
                    val st = readExtStorageJson()
                    st.put("completed_2fa_numbers", JSONArray())
                    prefs.edit().putString(KEY_STORAGE_JSON, st.toString()).apply()
                }
                refreshAllUi()
            }
        }
        finalBtnRow.addView(btnCopyFinalNumbers)
        finalBtnRow.addView(btnClearFinalNumbers)
        final2faCard.addView(finalBtnRow)
        root.addView(final2faCard)

        // Bottom Brand Footer
        val brandFooter = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, (6 * d).toInt(), 0, (4 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        brandFooter.addView(TextView(this).apply {
            text = "👑  META TOOL ULTRA PRO"
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#4ADE80"))
            setTypeface(sansFont, Typeface.BOLD)
        })
        brandFooter.addView(TextView(this).apply {
            text = "Premium System • Fast • Secure • Powerful"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#94A3B8"))
            typeface = sansFont
            setPadding(0, (2 * d).toInt(), 0, 0)
        })
        root.addView(brandFooter)

        scrollSetupPanel.addView(root)
        bodyFrame.addView(scrollSetupPanel)

        // WebView Panel
        layoutWebViewPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundResource(R.drawable.bg_cyber_canvas)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val webTopBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#070B0E"))
            setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
        }
        tvWebStatus = TextView(this).apply {
            text = AppLanguageManager.trMeta("Idle", "অপেক্ষমান")
            textSize = 11f
            typeface = monoFont
            setTextColor(Color.parseColor("#34F575"))
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (6 * d).toInt()
            }
        }
        btnUploadExtensionsWeb = Button(this).apply {
            text = AppLanguageManager.trMeta("🧩 Ext", "🧩 এক্সটেনশন")
            contentDescription = AppLanguageManager.trMeta("Manage custom browser extensions", "ব্রাউজার এক্সটেনশন পরিচালনা করুন")
            textSize = 11f
            setTextColor(Color.parseColor("#F8FAFC"))
            setBackgroundResource(R.drawable.bg_btn_violet_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
            modifierTag("horizon10_web_extensions_button")
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (48 * d).toInt()).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { showUploadExtensionsDialog() }
        }
        btnReloadAllTabs = Button(this).apply {
            text = AppLanguageManager.trMeta("↻ Reload", "↻ রিলোড")
            contentDescription = AppLanguageManager.trMeta("Reload active WebView tabs", "সক্রিয় ব্রাউজার ট্যাব রিলোড করুন")
            textSize = 11f
            setTextColor(Color.parseColor("#67E8F9"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            modifierTag("horizon10_reload_tabs_button")
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (48 * d).toInt()).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { reloadAllActiveTabs() }
        }
        btnStopWeb = Button(this).apply {
            text = AppLanguageManager.trMeta("⏹ Stop", "⏹ থামান")
            contentDescription = AppLanguageManager.trMeta("Stop WebView batch", "ব্রাউজার ব্যাচ থামান")
            textSize = 11f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_stop)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            modifierTag("horizon10_web_stop_button")
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (48 * d).toInt())
            setOnClickListener { stopAllProcesses() }
        }
        webTopBar.addView(tvWebStatus)
        webTopBar.addView(btnUploadExtensionsWeb)
        webTopBar.addView(btnReloadAllTabs)
        webTopBar.addView(btnStopWeb)
        layoutWebViewPanel.addView(webTopBar)

        // View All OTP button inside WebView Panel (always shows latest batch emails & live OTPs)
        btnViewAllOtpWeb = Button(this).apply {
            text = "📥 View All OTP (0)"
            contentDescription = "View all OTPs and SMS for current batch emails"
            textSize = 12.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            modifierTag("horizon10_view_all_otp_web")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply {
                marginStart = (8 * d).toInt()
                marginEnd = (8 * d).toInt()
                topMargin = (6 * d).toInt()
                bottomMargin = (2 * d).toInt()
            }
            setOnClickListener { showViewAllOtpDialog() }
        }
        layoutWebViewPanel.addView(btnViewAllOtpWeb)

        // Gate 2 Button inside WebView Panel
        btnStartFk2faWeb = Button(this).apply {
            text = "▶ START FK 2FA (0 Ready)"
            contentDescription = "Start FK 2FA and Delete Email"
            textSize = 12.5f
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            visibility = View.GONE
            modifierTag("horizon10_start_fk2fa_web")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (50 * d).toInt()
            ).apply {
                marginStart = (8 * d).toInt()
                marginEnd = (8 * d).toInt()
                topMargin = (6 * d).toInt()
                bottomMargin = (4 * d).toInt()
            }
            setOnClickListener { startFk2faAfterMuseLogin() }
        }
        layoutWebViewPanel.addView(btnStartFk2faWeb)

        multiTabGridContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        layoutWebViewPanel.addView(multiTabGridContainer)
        bodyFrame.addView(layoutWebViewPanel)

        outer.addView(bodyFrame)
        setContentView(outer)
        switchTab("setup")
    }

    private fun View.modifierTag(tag: String) {
        this.tag = tag
    }

    private fun switchTab(tab: String) {
        val isSetup = tab == "setup"
        currentActiveTab = if (isSetup) "setup" else "webview"
        val hasActiveTabs = synchronized(activeTabSessions) { activeTabSessions.isNotEmpty() }
        if (isSetup) {
            scrollSetupPanel.visibility = View.VISIBLE
            if (hasActiveTabs) {
                layoutWebViewPanel.visibility = View.VISIBLE
                layoutWebViewPanel.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                scrollSetupPanel.bringToFront()
            } else {
                layoutWebViewPanel.visibility = View.GONE
            }
        } else {
            layoutWebViewPanel.visibility = View.VISIBLE
            layoutWebViewPanel.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            layoutWebViewPanel.bringToFront()
            scrollSetupPanel.visibility = View.GONE
        }

        btnTabSetup.setBackgroundResource(if (isSetup) R.drawable.bg_btn_selected_emerald else R.drawable.bg_btn_unselected)
        btnTabSetup.setTextColor(Color.parseColor(if (isSetup) "#021A0A" else "#CBD5E1"))
        btnTabWebView.setBackgroundResource(if (!isSetup) R.drawable.bg_btn_selected_emerald else R.drawable.bg_btn_unselected)
        btnTabWebView.setTextColor(Color.parseColor(if (!isSetup) "#021A0A" else "#CBD5E1"))
    }

    private fun showLanguagePickerDialog() {
        val options = arrayOf("🇧🇩 বাংলা (Bangla)", "🇺🇸 English")
        val checkedIdx = if (AppLanguageManager.isBangla(this)) 0 else 1
        AlertDialog.Builder(this)
            .setTitle(AppLanguageManager.trMeta("Select Language", "ভাষা নির্বাচন করুন"))
            .setSingleChoiceItems(options, checkedIdx) { dialog, which ->
                val chosen = if (which == 0) AppLanguageManager.LANG_BN else AppLanguageManager.LANG_EN
                AppLanguageManager.setLanguage(this, chosen)
                applyLanguageUi()
                AdminControlManager.notifyUiLanguageChanged()
                dialog.dismiss()
                Toast.makeText(
                    this,
                    if (chosen == AppLanguageManager.LANG_BN) "✅ ভাষা বাংলা সেট করা হয়েছে" else "✅ Language set to English",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNegativeButton(AppLanguageManager.trMeta("Cancel", "বাতিল"), null)
            .show()
    }

    private fun applyLanguageUi() {
        if (isMetaOnlyEdition) {
            btnHeaderLang?.let {
                it.text = AppLanguageManager.displayChipLabel()
                it.contentDescription = AppLanguageManager.trMeta("Change language", "ভাষা পরিবর্তন করুন")
            }
        }
        if (::tvHeaderTitle.isInitialized) {
            tvHeaderTitle.text = AppLanguageManager.trMeta("3. META AI ULTRA PRO MAX", "৩. মেটা এআই আল্ট্রা প্রো ম্যাক্স")
            tvHeaderSubtitle.text = AppLanguageManager.trMeta(
                "Muse Multi-Auto • Create > Start > Muse Login > FK 2FA > Del Mail",
                "মিউজ মাল্টি-অটো • ক্রিয়েট > স্টার্ট > লগইন > FK 2FA > মেইল ডিলিট"
            )
            btnSwitchWork.text = AppLanguageManager.trMeta("⇄ Work", "⇄ কাজ")
            btnSwitchWork.contentDescription = AppLanguageManager.trMeta("Switch Work", "কাজ পরিবর্তন করুন")
            btnTabSetup.text = AppLanguageManager.trMeta("⚡ CONTROL", "⚡ কন্ট্রোল")
            btnTabWebView.text = AppLanguageManager.trMeta("🌐 BROWSER TABS", "🌐 ব্রাউজার ট্যাব")
            tvMuseCookieLabel.text = AppLanguageManager.trMeta("🍪 MUSE AI COOKIE", "🍪 মিউজ AI কুকি")
            btnPasteMuseCookie.text = AppLanguageManager.trMeta("📋 Paste", "📋 পেস্ট")
            if (!isCollectingMuseCookie) {
                btnAutoMuseCookie.text = AppLanguageManager.trMeta("⚡ Auto", "⚡ অটো")
            }
            btnSaveMuseCookie.text = AppLanguageManager.trMeta("💾 Save", "💾 সেভ")
            btnClearMuseCookie.text = AppLanguageManager.trMeta("🧹 Clear", "🧹 ক্লিয়ার")
            etMuseCookieBox.hint = AppLanguageManager.trMeta(
                "Paste Muse AI Cookie (hatch_native_auth_csrf=...)",
                "মিউজ AI কুকি পেস্ট করুন (hatch_native_auth_csrf=...)"
            )
            tvPasswordWorkersLabel.text = AppLanguageManager.trMeta(
                "CUSTOM PASSWORD & PARALLEL WORKERS",
                "কাস্টম পাসওয়ার্ড ও প্যারালাল ওয়ার্কার"
            )
            etPassword.hint = AppLanguageManager.trMeta("Password (min 6 chars)", "পাসওয়ার্ড (কমপক্ষে ৬ অক্ষর)")
            btnStopAll.text = AppLanguageManager.trMeta("⏹ STOP", "⏹ থামান")
            btnReloadAllTabs.text = AppLanguageManager.trMeta("↻ Reload", "↻ রিলোড")
            btnStopWeb.text = AppLanguageManager.trMeta("⏹ Stop", "⏹ থামান")
        }
        if (!pipelineRunning && currentStage == PipelineStage.IDLE && ::tvStage1Status.isInitialized) {
            tvStage1Status.text = AppLanguageManager.trMeta(
                "⚡ Stage 1 (Multi-Auto Create): Idle",
                "⚡ ধাপ ১ (মাল্টি-অটো ক্রিয়েট): অপেক্ষমান"
            )
            tvStage2Status.text = AppLanguageManager.trMeta(
                "🌐 Remote Config: Live fetch on every Batch Start",
                "🌐 রিমোট কনফিগ: প্রতি ব্যাচ শুরুতে লাইভ লোড হবে"
            )
            tvStage3Status.text = AppLanguageManager.trMeta(
                "🔐 Stage 3 (Muse Login > FK 2FA > Del Mail): Idle",
                "🔐 ধাপ ৩ (মিউজ লগইন > FK 2FA > মেইল ডিলিট): অপেক্ষমান"
            )
            tvStatusTicker.text = AppLanguageManager.trMeta(
                "Set Muse Cookie & Password, then tap START NEW BATCH.",
                "Muse Cookie ও Password সেট করে নতুন ব্যাচ শুরু বাটনে চাপুন।"
            )
            if (::tvWebStatus.isInitialized && synchronized(activeTabSessions) { activeTabSessions.isEmpty() }) {
                tvWebStatus.text = AppLanguageManager.trMeta("Idle", "অপেক্ষমান")
            }
        }
        refreshAllUi()
        updateMultiTabCountersUi()
    }

    // ==========================================
    // SAVED SETTINGS & DIALOGS
    // ==========================================

    private fun readClipboardText(): String {
        return try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
            val clip = cm.primaryClip ?: return ""
            if (clip.itemCount > 0) clip.getItemAt(0).coerceToText(this)?.toString()?.trim().orEmpty() else ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun normalizeMuseCookie(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val extracted = if (trimmed.contains("curl ", ignoreCase = true) || trimmed.contains("-H ") || trimmed.contains("-b ")) {
            val cookieFlag = Regex("""(?:-b|--cookie)\s+['"]([^'"]+)['"]""").find(trimmed)?.groupValues?.getOrNull(1)
            val cookieHeader = Regex("""(?i)-H\s+['"]cookie:\s*([^'"]+)['"]""").find(trimmed)?.groupValues?.getOrNull(1)
            cookieFlag ?: cookieHeader ?: trimmed
        } else {
            trimmed
        }
        val cleaned = extracted
            .replace("\r", " ")
            .replace("\n", " ")
            .replace(Regex("(?i)^cookie\\s*:\\s*"), "")
            .trim()
            .trim('"', '\'')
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
        return if (map.isNotEmpty()) {
            map.entries.joinToString("; ") { "${it.key}=${it.value}" }
        } else {
            cleaned
        }
    }

    private fun getSavedMuseCookie(): String {
        val enc = prefs.getString(KEY_MUSE_COOKIE, "") ?: ""
        return normalizeMuseCookie(SecureVault.decryptLocal(this, enc, ""))
    }

    private fun getMuseCookieSource(): String = prefs.getString(KEY_MUSE_COOKIE_SOURCE, "").orEmpty()

    private fun saveMuseCookie(raw: String, source: String? = null) {
        val norm = normalizeMuseCookie(raw)
        prefs.edit().apply {
            putString(KEY_MUSE_COOKIE, SecureVault.encryptLocal(this@HorizonMeta10Activity, norm))
            if (norm.isEmpty()) {
                remove(KEY_MUSE_COOKIE_SOURCE)
            } else if (source != null) {
                putString(KEY_MUSE_COOKIE_SOURCE, source)
            }
        }.apply()
    }

    private fun extractMuseCsrf(cookie: String): String {
        val normalized = normalizeMuseCookie(cookie)
        var fallbackCsrf = ""
        for (part in normalized.split(";")) {
            val trimmed = part.trim()
            if (trimmed.startsWith("hatch_native_auth_csrf=")) {
                val rawVal = trimmed.substringAfter("hatch_native_auth_csrf=").trim()
                return rawVal.substringBefore(".").trim()
            } else if (trimmed.startsWith("csrftoken=") && fallbackCsrf.isEmpty()) {
                fallbackCsrf = trimmed.substringAfter("csrftoken=").substringBefore(".").trim()
            }
        }
        return fallbackCsrf
    }

    private fun getSavedAcceptLanguage(): String {
        return prefs.getString(KEY_ACCEPT_LANGUAGE, DEFAULT_ACCEPT_LANGUAGE)
            ?.trim()?.ifEmpty { DEFAULT_ACCEPT_LANGUAGE } ?: DEFAULT_ACCEPT_LANGUAGE
    }

    private fun saveAcceptLanguage(langHeader: String) {
        prefs.edit().putString(KEY_ACCEPT_LANGUAGE, langHeader.trim().ifEmpty { DEFAULT_ACCEPT_LANGUAGE }).apply()
    }

    private fun getSavedJurisdiction(): String {
        return prefs.getString(KEY_META_JURISDICTION, "US")?.trim()?.ifEmpty { "US" } ?: "US"
    }

    private fun resolveJurisdictionForThread(): String {
        val saved = getSavedJurisdiction()
        if (saved.equals(JURISDICTION_RANDOM, ignoreCase = true)) {
            return META_JURISDICTION_OPTIONS[secureRandom.nextInt(META_JURISDICTION_OPTIONS.size)].code
        }
        return saved
    }

    private fun getSelectedPhoneCountryKey(): String {
        return prefs.getString(KEY_SELECTED_COUNTRY, CountryPhoneRegistry.RANDOM_COUNTRY_KEY)
            ?.trim()?.ifEmpty { CountryPhoneRegistry.RANDOM_COUNTRY_KEY }
            ?: CountryPhoneRegistry.RANDOM_COUNTRY_KEY
    }

    private fun restoreSavedPreferences() {
        val savedPwd = SecureVault.decryptLocal(this, prefs.getString(KEY_SAVED_PASS, "") ?: "", "")
        etPassword.setText(savedPwd.ifEmpty { "Horizon@2026" })
        val savedBatch = prefs.getInt(KEY_BATCH_COUNT, 1).coerceIn(MIN_BATCH, MAX_BATCH)
        etBatchCount.setText(savedBatch.toString())
        etMuseCookieBox.setText(getSavedMuseCookie())

        val readyLines = prefs.getString(KEY_READY_EMAILS, "").orEmpty()
            .lines().map { it.trim() }.filter { it.isNotEmpty() }
        synchronized(stage2ConfirmedEmails) {
            stage2ConfirmedEmails.clear()
            stage2ConfirmedEmails.addAll(readyLines)
        }
        val latestLines = prefs.getString(KEY_LATEST_BATCH_EMAILS, "").orEmpty()
            .lines().map { it.trim() }.filter { it.isNotEmpty() }
        synchronized(latestBatchEmails) {
            latestBatchEmails.clear()
            latestBatchEmails.addAll(if (latestLines.isNotEmpty()) latestLines else readyLines)
        }
        stage2PendingManualStart = prefs.getBoolean(KEY_STAGE2_PENDING_START, false) && readyLines.isNotEmpty()
    }

    private fun showAcceptLanguageDialog() {
        if (pipelineRunning) {
            Toast.makeText(
                this,
                AppLanguageManager.trMeta("Cannot change Language while running.", "কাজ চলাকালীন Language পরিবর্তন করা যাবে না।"),
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        val d = resources.displayMetrics.density
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * d).toInt(), (8 * d).toInt(), (14 * d).toInt(), (4 * d).toInt())
        }

        container.addView(TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "Custom Accept-Language (e.g. en-US,en;q=0.9):",
                "কাস্টম Accept-Language (উদাহরণ: en-US,en;q=0.9):"
            )
            textSize = 11f
            setTextColor(Color.parseColor("#CBD5E1"))
            setPadding(0, 0, 0, (4 * d).toInt())
        })
        val etCustomLang = EditText(this).apply {
            setText(getSavedAcceptLanguage())
            hint = "en-US,en;q=0.9"
            isSingleLine = true
            textSize = 12f
            typeface = monoFont
            setTextColor(Color.parseColor("#F8FAFC"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (44 * d).toInt()
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        container.addView(etCustomLang)

        val lv = ListView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (270 * d).toInt()
            )
        }
        val labels = ACCEPT_LANGUAGE_PRESETS.map { "${it.label}\n${it.headerValue}" }
        lv.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        container.addView(lv)

        val dialog = AlertDialog.Builder(this)
            .setTitle(
                AppLanguageManager.trMeta(
                    "🌐 Active Accept-Language (${ACCEPT_LANGUAGE_PRESETS.size} Presets)",
                    "🌐 সক্রিয় Accept-Language (${ACCEPT_LANGUAGE_PRESETS.size} প্রিসেট)"
                )
            )
            .setView(container)
            .setPositiveButton(AppLanguageManager.trMeta("Apply", "প্রয়োগ করুন")) { _, _ ->
                val chosen = etCustomLang.text.toString().trim().ifEmpty { DEFAULT_ACCEPT_LANGUAGE }
                saveAcceptLanguage(chosen)
                refreshAllUi()
                Toast.makeText(this, "✅ Language: $chosen", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(AppLanguageManager.trMeta("Cancel", "বাতিল"), null)
            .create()

        lv.setOnItemClickListener { _, _, pos, _ ->
            val preset = ACCEPT_LANGUAGE_PRESETS[pos]
            saveAcceptLanguage(preset.headerValue)
            refreshAllUi()
            dialog.dismiss()
            Toast.makeText(this, "✅ ${preset.label}", Toast.LENGTH_SHORT).show()
        }
        dialog.show()
    }

    private fun showJurisdictionDialog() {
        if (pipelineRunning) return
        val items = mutableListOf(AppLanguageManager.trMeta("🎲 Random (All Regions)", "🎲 র্যান্ডম (সব Region)"))
        val codes = mutableListOf(JURISDICTION_RANDOM)
        META_JURISDICTION_OPTIONS.forEach {
            items.add("${it.flag} ${it.name} (${it.code})")
            codes.add(it.code)
        }
        val cur = codes.indexOf(getSavedJurisdiction()).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(AppLanguageManager.trMeta("🌍 Meta Regulation Region", "🌍 মেটা রিজিয়ন (Region)"))
            .setSingleChoiceItems(items.toTypedArray(), cur) { dialog, which ->
                prefs.edit().putString(KEY_META_JURISDICTION, codes[which]).apply()
                refreshAllUi()
                dialog.dismiss()
            }
            .setNegativeButton(AppLanguageManager.trMeta("Cancel", "বাতিল"), null)
            .show()
    }

    private fun showPhoneCountryPickerDialog() {
        if (pipelineRunning) return
        val d = resources.displayMetrics.density
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12171A"))
            setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
        }

        val searchBox = EditText(this).apply {
            hint = AppLanguageManager.trMeta(
                "🔍 Search country or dial code (e.g. USA, +880)",
                "🔍 দেশের নাম বা কোড লিখুন (যেমন: Bangladesh, +880)"
            )
            isSingleLine = true
            textSize = 13f
            typeface = sansFont
            setTextColor(Color.parseColor("#F1F5F9"))
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        container.addView(searchBox)

        data class PickerItem(val key: String, val label: String, val dialCode: String = "")
        val allItems = mutableListOf<PickerItem>().apply {
            add(
                PickerItem(
                    CountryPhoneRegistry.RANDOM_COUNTRY_KEY,
                    AppLanguageManager.trMeta(
                        "🎲 Random (All ${CountryPhoneRegistry.ALL_COUNTRIES.size} Countries)",
                        "🎲 র্যান্ডম (সব ${CountryPhoneRegistry.ALL_COUNTRIES.size} দেশ)"
                    )
                )
            )
            CountryPhoneRegistry.ALL_COUNTRIES.forEach { spec ->
                add(PickerItem(spec.name, "${spec.name}  (+${spec.dialCode})", spec.dialCode))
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
                val tv = (convertView as? TextView) ?: TextView(this@HorizonMeta10Activity).apply {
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
                        it.label.lowercase().contains(q) ||
                            it.key.lowercase().contains(q) ||
                            it.dialCode.contains(q)
                    }
                }
                adapter.notifyDataSetChanged()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        val dialog = AlertDialog.Builder(this)
            .setTitle(
                AppLanguageManager.trMeta(
                    "📱 Number Country (${CountryPhoneRegistry.ALL_COUNTRIES.size} Countries)",
                    "📱 নাম্বারের দেশ (${CountryPhoneRegistry.ALL_COUNTRIES.size} দেশ)"
                )
            )
            .setView(container)
            .setNegativeButton(AppLanguageManager.trMeta("Cancel", "বাতিল"), null)
            .create()

        listView.setOnItemClickListener { _, _, position, _ ->
            val picked = visibleItems.getOrNull(position) ?: return@setOnItemClickListener
            prefs.edit().putString(KEY_SELECTED_COUNTRY, picked.key).apply()
            refreshAllUi()
            dialog.dismiss()
        }

        dialog.show()
    }

    // ==========================================
    // 🌐 OPTIONAL STAGE-1 PROXY SYSTEM (SET, TEST, SAVE, ON/OFF TOGGLE)
    // ==========================================
    private fun isProxyEnabled(): Boolean = prefs.getBoolean(KEY_PROXY_ENABLED, false)

    private fun setProxyEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PROXY_ENABLED, enabled).apply()
    }

    private fun loadSavedProxyConfig(): NewFacebookEngine.ProxyConfig {
        cachedProxyConfig?.let { return it }
        val host = SecureVault.decryptLocal(this, prefs.getString(KEY_PROXY_HOST, "") ?: "", "").trim()
        val port = prefs.getInt(KEY_PROXY_PORT, 0)
        val user = SecureVault.decryptLocal(this, prefs.getString(KEY_PROXY_USER, "") ?: "", "").trim()
        val pass = SecureVault.decryptLocal(this, prefs.getString(KEY_PROXY_PASS, "") ?: "", "").trim()
        val country = prefs.getString(KEY_PROXY_COUNTRY, "")?.trim().orEmpty()
        val schemeName = prefs.getString(KEY_PROXY_SCHEME, NewFacebookEngine.ProxyScheme.AUTO.name).orEmpty()
        val scheme = try {
            NewFacebookEngine.ProxyScheme.valueOf(schemeName)
        } catch (_: Exception) {
            NewFacebookEngine.ProxyScheme.AUTO
        }
        val loaded = NewFacebookEngine.ProxyConfig(
            host = host,
            port = port,
            user = user,
            pass = pass,
            lastCountry = country,
            scheme = scheme
        )
        cachedProxyConfig = loaded
        return loaded
    }

    private fun saveProxyConfig(cfg: NewFacebookEngine.ProxyConfig, lastIp: String = "") {
        val parsed = if (cfg.host.contains(":") || cfg.host.contains("@") || cfg.host.contains("://")) {
            NewFacebookEngine.parseProxyInput(
                rawHostOrLine = cfg.host,
                explicitPort = cfg.port,
                explicitUser = cfg.user,
                explicitPass = cfg.pass,
                explicitScheme = cfg.scheme
            ).copy(lastCountry = cfg.lastCountry.trim())
        } else {
            cfg.copy(
                host = cfg.host.trim(),
                user = cfg.user.trim(),
                pass = cfg.pass.trim(),
                lastCountry = cfg.lastCountry.trim()
            )
        }
        cachedProxyConfig = parsed
        prefs.edit().apply {
            putString(KEY_PROXY_HOST, SecureVault.encryptLocal(this@HorizonMeta10Activity, parsed.host))
            putInt(KEY_PROXY_PORT, parsed.port)
            putString(KEY_PROXY_USER, SecureVault.encryptLocal(this@HorizonMeta10Activity, parsed.user))
            putString(KEY_PROXY_PASS, SecureVault.encryptLocal(this@HorizonMeta10Activity, parsed.pass))
            putString(KEY_PROXY_COUNTRY, parsed.lastCountry)
            putString(KEY_PROXY_SCHEME, parsed.scheme.name)
            if (lastIp.isNotBlank()) {
                putString(KEY_PROXY_IP, lastIp.trim())
            } else {
                remove(KEY_PROXY_IP)
            }
            apply()
        }
        refreshAllUi()
    }

    private fun clearProxyConfig() {
        stage1ProxyConnecting = false
        activeStage1ProxyLabel = ""
        cachedProxyConfig = NewFacebookEngine.ProxyConfig()
        releaseActiveStage1ProxyClient()
        prefs.edit()
            .remove(KEY_PROXY_HOST)
            .remove(KEY_PROXY_PORT)
            .remove(KEY_PROXY_USER)
            .remove(KEY_PROXY_PASS)
            .remove(KEY_PROXY_COUNTRY)
            .remove(KEY_PROXY_IP)
            .remove(KEY_PROXY_SCHEME)
            .putBoolean(KEY_PROXY_ENABLED, false)
            .apply()
        refreshAllUi()
    }

    private fun clearWebViewProxyOverrideAsync(onCleared: (() -> Unit)? = null) {
        val bridge = activeCookieWebViewProxyBridge
        activeCookieWebViewProxyBridge = null
        val wasActive = webViewProxyOverrideActive
        webViewProxyOverrideActive = false
        if (bridge != null) {
            bgCleanupExecutor.execute {
                try { bridge.close() } catch (_: Exception) {}
            }
        }
        if (wasActive && WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            try {
                ProxyController.getInstance().clearProxyOverride(
                    { cmd -> bgCleanupExecutor.execute(cmd) },
                    { onCleared?.invoke() }
                )
                return
            } catch (_: Throwable) {
            }
        }
        onCleared?.invoke()
    }

    private fun releaseActiveStage1ProxyClient() {
        clearWebViewProxyOverrideAsync()
        val client = activeStage1ProxyClient
        activeStage1ProxyClient = null
        val workerSessions: List<NewFacebookEngine.WorkerProxySession> = synchronized(activeStage1WorkerProxies) {
            if (activeStage1WorkerProxies.isEmpty()) {
                emptyList()
            } else {
                val copy = activeStage1WorkerProxies.toList()
                activeStage1WorkerProxies.clear()
                copy
            }
        }
        if (client == null && workerSessions.isEmpty()) return
        try {
            bgCleanupExecutor.execute {
                if (client != null) {
                    try {
                        client.connectionPool.evictAll()
                    } catch (_: Exception) {
                    }
                    try {
                        client.dispatcher.executorService.shutdown()
                    } catch (_: Exception) {
                    }
                }
                for (session in workerSessions) {
                    try {
                        session.close()
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun showProxySetDialog() {
        if (pipelineRunning || isStartingClear || isCollectingMuseCookie) {
            Toast.makeText(
                this,
                AppLanguageManager.trMeta(
                    "Cannot edit Proxy while a task is running!",
                    "কাজ চলাকালীন Proxy পরিবর্তন করা যাবে না!"
                ),
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val saved = loadSavedProxyConfig()
        val savedIp = prefs.getString(KEY_PROXY_IP, "")?.trim().orEmpty()
        var testedCountryLabel = saved.lastCountry
        var testedIp = savedIp
        var selectedScheme = saved.scheme

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12171A"))
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (10 * d).toInt())
        }

        container.addView(TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "Save your Proxy here and use the Proxy ON/OFF toggle button anytime. ON = Create via Proxy (then auto-OFF for Muse Login/2FA); OFF = Mobile Direct IP.",
                "এখানে Proxy সেভ করে রাখুন এবং পাশে থাকা Proxy ON/OFF বাটন দিয়ে নিয়ন্ত্রণ করুন। ON রাখলে Proxy দিয়ে ক্রিয়েট হবে, OFF রাখলে মোবাইলের Direct IP দিয়ে ক্রিয়েট হবে।"
            )
            textSize = 11f
            setTextColor(Color.parseColor("#67E8F9"))
            typeface = sansFont
            setPadding(0, 0, 0, (10 * d).toInt())
        })

        // Protocol Selector Row: AUTO | SOCKS5 | HTTP
        val schemeLabel = TextView(this).apply {
            text = AppLanguageManager.trMeta("PROXY TYPE", "প্রক্সি ধরন")
            textSize = 10f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (4 * d).toInt())
        }
        container.addView(schemeLabel)

        val schemeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }

        lateinit var btnAutoScheme: Button
        lateinit var btnSocksScheme: Button
        lateinit var btnHttpScheme: Button

        fun refreshSchemeChips() {
            val map = listOf(
                Triple(btnAutoScheme, NewFacebookEngine.ProxyScheme.AUTO, "🔄 Auto"),
                Triple(btnSocksScheme, NewFacebookEngine.ProxyScheme.SOCKS, "🧦 SOCKS5"),
                Triple(btnHttpScheme, NewFacebookEngine.ProxyScheme.HTTP, "🌐 HTTP")
            )
            for ((btn, sc, label) in map) {
                val active = selectedScheme == sc
                btn.text = label
                btn.setBackgroundResource(if (active) R.drawable.bg_btn_selected_emerald else R.drawable.bg_btn_unselected)
                btn.setTextColor(Color.parseColor(if (active) "#041E15" else "#94A3B8"))
            }
        }

        fun makeSchemeChip(sc: NewFacebookEngine.ProxyScheme, isLast: Boolean): Button {
            return Button(this).apply {
                textSize = 11f
                maxLines = 1
                setTypeface(sansFont, Typeface.BOLD)
                stateListAnimator = null
                elevation = 0f
                isAllCaps = false
                setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)
                layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f).apply {
                    if (!isLast) marginEnd = (6 * d).toInt()
                }
                setOnClickListener {
                    selectedScheme = sc
                    refreshSchemeChips()
                }
            }
        }
        btnAutoScheme = makeSchemeChip(NewFacebookEngine.ProxyScheme.AUTO, false)
        btnSocksScheme = makeSchemeChip(NewFacebookEngine.ProxyScheme.SOCKS, false)
        btnHttpScheme = makeSchemeChip(NewFacebookEngine.ProxyScheme.HTTP, true)
        schemeRow.addView(btnAutoScheme)
        schemeRow.addView(btnSocksScheme)
        schemeRow.addView(btnHttpScheme)
        container.addView(schemeRow)
        refreshSchemeChips()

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
                    (48 * d).toInt()
                ).apply { bottomMargin = (8 * d).toInt() }
            }
        }

        val etServer = makeField(
            AppLanguageManager.trMeta("Server / Host (e.g. us.cliproxy.io)", "Server / Host (যেমন: us.cliproxy.io)"),
            saved.host,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        )
        val etPort = makeField(
            AppLanguageManager.trMeta("Port (e.g. 3010 or 8080)", "Port (যেমন: 3010 বা 8080)"),
            if (saved.port > 0) saved.port.toString() else "",
            InputType.TYPE_CLASS_NUMBER
        )
        val etUser = makeField(
            AppLanguageManager.trMeta("Username (Optional)", "Username (ঐচ্ছিক)"),
            saved.user,
            InputType.TYPE_CLASS_TEXT
        )
        val etPass = makeField(
            AppLanguageManager.trMeta("Password (Optional)", "Password (ঐচ্ছিক)"),
            saved.pass,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            }
        }

        container.addView(etServer)
        container.addView(etPort)
        container.addView(etUser)
        container.addView(etPass)

        fun readCurrentFormConfig(): NewFacebookEngine.ProxyConfig {
            val rawHost = etServer.text.toString().trim()
            val rawPort = etPort.text.toString().trim().toIntOrNull() ?: 0
            val rawUser = etUser.text.toString().trim()
            val rawPass = etPass.text.toString().trim()
            return NewFacebookEngine.parseProxyInput(
                rawHostOrLine = rawHost,
                explicitPort = rawPort,
                explicitUser = rawUser,
                explicitPass = rawPass,
                explicitScheme = selectedScheme
            )
        }

        val tvTestResult = TextView(this).apply {
            text = if (saved.isValid() && (saved.lastCountry.isNotEmpty() || savedIp.isNotEmpty())) {
                val ipLine = if (savedIp.isNotEmpty()) "\n🌐 IP: $savedIp" else ""
                val countryLine = if (saved.lastCountry.isNotEmpty()) "\n🌍 Country: ${saved.lastCountry}" else ""
                "💾 Saved Proxy (${saved.scheme.name})$countryLine$ipLine"
            } else {
                AppLanguageManager.trMeta(
                    "Enter Server, Port, Username, Password then tap TEST PROXY or SAVE.",
                    "Server, Port, Username ও Password দিয়ে TEST PROXY বা SAVE চাপুন।"
                )
            }
            textSize = 11.5f
            typeface = monoFont
            setTextColor(
                Color.parseColor(
                    if (saved.isValid() && (saved.lastCountry.isNotEmpty() || savedIp.isNotEmpty())) "#34D399" else "#94A3B8"
                )
            )
            setBackgroundResource(R.drawable.bg_input_surface)
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).toInt() }
        }

        val btnTestProxy = Button(this).apply {
            text = AppLanguageManager.trMeta("🧪 TEST PROXY (IP & Country)", "🧪 TEST PROXY (IP ও Country)")
            contentDescription = AppLanguageManager.trMeta("Test proxy connection and show IP and country", "প্রক্সি টেস্ট করে IP ও দেশের নাম দেখুন")
            textSize = 12.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_cobalt)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            modifierTag("horizon10_test_proxy_button")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply { bottomMargin = (8 * d).toInt() }
        }
        container.addView(btnTestProxy)
        container.addView(tvTestResult)

        btnTestProxy.setOnClickListener {
            val testCfg = readCurrentFormConfig()
            if (!testCfg.isValid()) {
                tvTestResult.setTextColor(Color.parseColor("#F87171"))
                tvTestResult.text = AppLanguageManager.trMeta(
                    "❌ Enter valid Server and Port (1-65535)!",
                    "❌ সঠিক Server এবং Port দিন (1-65535)!"
                )
                return@setOnClickListener
            }
            if (testCfg.host != etServer.text.toString().trim()) etServer.setText(testCfg.host)
            if (testCfg.port > 0 && etPort.text.toString().trim().isEmpty()) etPort.setText(testCfg.port.toString())
            if (testCfg.user.isNotEmpty() && etUser.text.toString().trim().isEmpty()) etUser.setText(testCfg.user)
            if (testCfg.pass.isNotEmpty() && etPass.text.toString().trim().isEmpty()) etPass.setText(testCfg.pass)
            if (testCfg.scheme != selectedScheme) {
                selectedScheme = testCfg.scheme
                refreshSchemeChips()
            }

            btnTestProxy.isEnabled = false
            btnTestProxy.text = AppLanguageManager.trMeta("🔄 TESTING...", "🔄 টেস্ট হচ্ছে...")
            tvTestResult.setTextColor(Color.parseColor("#FBBF24"))
            tvTestResult.text = AppLanguageManager.trMeta(
                "🔄 Connecting proxy & checking IP + Country...",
                "🔄 Proxy কানেক্ট ও IP + Country যাচাই হচ্ছে..."
            )

            Thread {
                val res = NewFacebookEngine.testProxy(testCfg)
                ui.post {
                    if (isFinishing || isDestroyed) return@post
                    btnTestProxy.isEnabled = true
                    btnTestProxy.text = AppLanguageManager.trMeta("🧪 TEST PROXY (IP & Country)", "🧪 TEST PROXY (IP ও Country)")
                    if (res.ok) {
                        testedCountryLabel = res.countryLabel
                        testedIp = res.ip
                        tvTestResult.setTextColor(Color.parseColor("#34D399"))
                        val ipDisplay = res.ip.ifBlank { "OK" }
                        val countryDisplay = res.countryLabel.ifBlank { "Connected" }
                        val typeLabel = if (res.detectedScheme == NewFacebookEngine.ProxyScheme.SOCKS) "SOCKS5" else "HTTP"
                        tvTestResult.text = AppLanguageManager.trMeta(
                            "✅ Proxy Connected ($typeLabel)!\n🌍 Country: $countryDisplay\n🌐 IP: $ipDisplay",
                            "✅ Proxy ভালো আছে ($typeLabel)!\n🌍 Country: $countryDisplay\n🌐 IP: $ipDisplay"
                        )
                    } else {
                        tvTestResult.setTextColor(Color.parseColor("#F87171"))
                        tvTestResult.text = AppLanguageManager.trMeta(
                            "❌ Proxy failed: ${res.error}",
                            "❌ Proxy কাজ করছে না: ${res.error}"
                        )
                    }
                }
            }.start()
        }

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#12171A"))
            addView(container)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(AppLanguageManager.trMeta("🌐 Proxy Settings (Stage 1)", "🌐 Proxy সেটিংস (ক্রিয়েট)"))
            .setView(scroll)
            .setPositiveButton(AppLanguageManager.trMeta("💾 SAVE", "💾 সেভ"), null)
            .setNeutralButton(AppLanguageManager.trMeta("🧹 Clear", "🧹 মুছুন")) { _, _ ->
                clearProxyConfig()
                Toast.makeText(
                    this@HorizonMeta10Activity,
                    AppLanguageManager.trMeta("📱 Proxy cleared! Create will use Direct IP.", "📱 Proxy মুছে ফেলা হয়েছে! এখন Direct IP দিয়ে ক্রিয়েট হবে।"),
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNegativeButton(AppLanguageManager.trMeta("Cancel", "বাতিল"), null)
            .create()

        dialog.show()
        UiMotionHelper.allowScreenCaptureForWindow(dialog.window)
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            val cfg = readCurrentFormConfig()
            if (!cfg.isValid()) {
                tvTestResult.setTextColor(Color.parseColor("#F87171"))
                tvTestResult.text = AppLanguageManager.trMeta(
                    "❌ Enter valid Server and Port (1-65535) to Save!",
                    "❌ সেভ করতে সঠিক Server এবং Port (1-65535) দিন!"
                )
                Toast.makeText(
                    this@HorizonMeta10Activity,
                    AppLanguageManager.trMeta("❌ Valid Server & Port required!", "❌ সঠিক Server ও Port দিন!"),
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }
            val sameEndpoint = cfg.cleanHost().equals(saved.cleanHost(), ignoreCase = true) && cfg.port == saved.port
            val finalCountry = if (sameEndpoint || testedCountryLabel != saved.lastCountry) testedCountryLabel else ""
            val finalIp = if (sameEndpoint || testedIp != savedIp) testedIp else ""
            if (!isProxyEnabled()) {
                setProxyEnabled(true)
            }
            saveProxyConfig(cfg.copy(lastCountry = finalCountry), lastIp = finalIp)
            dialog.dismiss()
            Toast.makeText(
                this@HorizonMeta10Activity,
                AppLanguageManager.trMeta(
                    "✅ Proxy saved (${cfg.cleanHost()}:${cfg.port})! Use ON/OFF button anytime.",
                    "✅ Proxy সেভ হয়েছে (${cfg.cleanHost()}:${cfg.port})! এখন ON/OFF বাটন দিয়ে চালাতে পারবেন।"
                ),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    // ==========================================
    // 🧩 CUSTOM EXTENSIONS MANAGER (ZIP / JS, ALWAYS-ON ALL TABS)
    // ==========================================
    private fun showUploadExtensionsDialog() {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#101518"))
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
        }

        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        lateinit var renderList: () -> Unit

        fun handlePickedExtensionUris(uris: List<Uri>) {
            if (uris.isEmpty()) return
            Toast.makeText(
                this,
                if (uris.size > 1) {
                    AppLanguageManager.trMeta("📦 Loading ${uris.size} extensions...", "📦 ${uris.size}টি Extension লোড হচ্ছে...")
                } else {
                    AppLanguageManager.trMeta("📦 Loading Extension ZIP...", "📦 Extension ZIP লোড হচ্ছে...")
                },
                Toast.LENGTH_SHORT
            ).show()
            bgCleanupExecutor.execute {
                val addedNames = mutableListOf<String>()
                val errors = mutableListOf<String>()
                for (uri in uris) {
                    val res = WebViewExtensionManager.importFromUri(this, uri, autoEnable = true)
                    if (res.success && res.extension != null) {
                        addedNames.add(res.extension.name)
                    } else if (res.error.isNotBlank()) {
                        errors.add(res.error)
                    }
                }
                val runningCount = WebViewExtensionManager.getRunningCount(this)
                ui.post {
                    if (isFinishing || isDestroyed) return@post
                    if (addedNames.isNotEmpty()) {
                        syncActiveExtensionsToAllOpenTabs()
                        refreshAllUi()
                        renderList()
                        Toast.makeText(
                            this,
                            AppLanguageManager.trMeta(
                                "✅ ${addedNames.joinToString(", ")} enabled! ($runningCount running together)",
                                "✅ ${addedNames.joinToString(", ")} চালু হয়েছে! (মোট $runningCount টি একসাথে ON)"
                            ),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    if (errors.isNotEmpty()) {
                        Toast.makeText(this, "❌ ${errors.first()}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        // Drag & Drop + Tap Upload Drop Zone (Supports 1, 2 or more extensions simultaneously)
        val dropZone = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_card_blue)
            setPadding((14 * d).toInt(), (16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt())
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * d).toInt() }
        }
        val tvDropTitle = TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "📦 Tap or Drag & Drop Extension (.zip / .js)",
                "📦 Tap বা Drag & Drop Extension (.zip / .js)"
            )
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#67E8F9"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (4 * d).toInt())
        }
        val tvDropSub = TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "Select 2 (or more) .zip/.js files at once or upload separately.\nAll uploaded extensions stay ON and run across every tab ✅",
                "একসাথে ২টি (বা একাধিক) .zip/.js ফাইল সিলেক্ট করতে পারবেন অথবা আলাদাভাবে আপলোড করতে পারবেন।\n২টা আপলোড করলে ২টাই একসাথে ON থাকবে ও সব ট্যাবে চলবে ✅"
            )
            textSize = 10.5f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = sansFont
        }
        dropZone.addView(tvDropTitle)
        dropZone.addView(tvDropSub)

        dropZone.setOnClickListener {
            onExtensionPickedCallback = { uris -> handlePickedExtensionUris(uris) }
            try {
                extensionZipPicker.launch(
                    arrayOf(
                        "application/zip",
                        "application/x-zip-compressed",
                        "application/octet-stream",
                        "text/javascript",
                        "application/javascript",
                        "*/*"
                    )
                )
            } catch (_: Exception) {
                extensionZipPicker.launch(arrayOf("*/*"))
            }
        }
        dropZone.setOnDragListener { v, event ->
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> true
                DragEvent.ACTION_DRAG_ENTERED -> {
                    v.setBackgroundResource(R.drawable.bg_card_emerald)
                    tvDropTitle.text = AppLanguageManager.trMeta("📥 Drop here (.zip / .js)!", "📥 এখানে ছেড়ে দিন (.zip / .js)!")
                    true
                }
                DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> {
                    v.setBackgroundResource(R.drawable.bg_card_blue)
                    tvDropTitle.text = AppLanguageManager.trMeta(
                        "📦 Tap or Drag & Drop Extension (.zip / .js)",
                        "📦 Tap বা Drag & Drop Extension (.zip / .js)"
                    )
                    true
                }
                DragEvent.ACTION_DROP -> {
                    v.setBackgroundResource(R.drawable.bg_card_blue)
                    tvDropTitle.text = AppLanguageManager.trMeta(
                        "📦 Tap or Drag & Drop Extension (.zip / .js)",
                        "📦 Tap বা Drag & Drop Extension (.zip / .js)"
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        try { requestDragAndDropPermissions(event) } catch (_: Throwable) {}
                    }
                    val clip = event.clipData
                    if (clip != null && clip.itemCount > 0) {
                        val droppedUris = mutableListOf<Uri>()
                        for (i in 0 until clip.itemCount) {
                            clip.getItemAt(i)?.uri?.let { droppedUris.add(it) }
                        }
                        handlePickedExtensionUris(droppedUris)
                    }
                    true
                }
                else -> false
            }
        }
        root.addView(dropZone)

        val tvSectionHeader = TextView(this).apply {
            text = AppLanguageManager.trMeta("INSTALLED EXTENSIONS (ALL TABS)", "ইনস্টল করা এক্সটেনশন (সব ট্যাব)")
            textSize = 10f
            setTextColor(Color.parseColor("#94A3B8"))
            setTypeface(sansFont, Typeface.BOLD)
            setPadding(0, 0, 0, (6 * d).toInt())
        }
        root.addView(tvSectionHeader)

        val btnEnableAll = Button(this).apply {
            text = AppLanguageManager.trMeta("▶ Enable All Together (All Running)", "▶ সবগুলো একসাথে ON করুন (All Running)")
            contentDescription = AppLanguageManager.trMeta("Enable all installed extensions together", "সব ইনস্টল করা এক্সটেনশন একসাথে চালু করুন")
            textSize = 11f
            maxLines = 1
            setTextColor(Color.parseColor("#041E15"))
            setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (40 * d).toInt()
            ).apply { bottomMargin = (8 * d).toInt() }
            setOnClickListener {
                WebViewExtensionManager.setAllExtensionsEnabled(this@HorizonMeta10Activity, true)
                syncActiveExtensionsToAllOpenTabs()
                refreshAllUi()
                renderList()
                Toast.makeText(
                    this@HorizonMeta10Activity,
                    AppLanguageManager.trMeta("✅ All extensions turned ON!", "✅ সব Extension একসাথে ON হয়েছে!"),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        root.addView(btnEnableAll)
        root.addView(listContainer)

        renderList = {
            listContainer.removeAllViews()
            val exts = WebViewExtensionManager.listExtensions(this)
            val activeCount = exts.count { it.enabled }
            tvSectionHeader.text = if (exts.isEmpty()) {
                AppLanguageManager.trMeta("INSTALLED EXTENSIONS (ALL TABS)", "ইনস্টল করা এক্সটেনশন (সব ট্যাব)")
            } else {
                AppLanguageManager.trMeta(
                    "INSTALLED EXTENSIONS (${exts.size}) • ● $activeCount ON (Running Together)",
                    "ইনস্টল করা এক্সটেনশন (${exts.size} টি) • ● $activeCount টি ON (একসাথে চলবে)"
                )
            }
            btnEnableAll.visibility = if (exts.size >= 2 && activeCount < exts.size) View.VISIBLE else View.GONE
            if (exts.isEmpty()) {
                listContainer.addView(TextView(this).apply {
                    text = AppLanguageManager.trMeta(
                        "No extension uploaded yet.\nTap above to pick 1 or more .zip/.js files.",
                        "এখনো কোনো Extension আপলোড করা হয়নি।\nউপরের বক্সে ট্যাপ করে ১টি বা ২টি .zip ফাইল দিন।"
                    )
                    textSize = 11f
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor("#64748B"))
                    setBackgroundResource(R.drawable.bg_input_surface)
                    setPadding((12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt())
                })
            } else {
                for (ext in exts) {
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(if (ext.enabled) R.drawable.bg_card_emerald else R.drawable.bg_row_item)
                        setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = (8 * d).toInt() }
                    }
                    card.addView(TextView(this).apply {
                        text = "${if (ext.enabled) "🟢" else "⚪"} ${ext.name} (v${ext.version})"
                        textSize = 12f
                        setTextColor(Color.parseColor("#F8FAFC"))
                        setTypeface(sansFont, Typeface.BOLD)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    val bgLabel = if (ext.hasBackground) {
                        if (WebViewExtensionManager.isBackgroundActive(ext.id)) " • BG: ON" else " • BG: OFF"
                    } else ""
                    card.addView(TextView(this).apply {
                        text = "MV${ext.manifestVersion} • ${ext.scriptCount} JS • ${ext.cssCount} CSS$bgLabel • ${
                            if (ext.enabled) AppLanguageManager.trMeta("ALWAYS RUNNING (All Tabs)", "সবসময় চালু (সব ট্যাব)") else AppLanguageManager.trMeta("OFF", "বন্ধ")
                        }"
                        textSize = 10f
                        typeface = monoFont
                        setTextColor(Color.parseColor(if (ext.enabled) "#34D399" else "#94A3B8"))
                        setPadding(0, (2 * d).toInt(), 0, (6 * d).toInt())
                    })
                    val btnRow = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val btnRunToggle = Button(this).apply {
                        text = if (ext.enabled) {
                            AppLanguageManager.trMeta("✅ RUNNING (All Tabs)", "✅ চলছে (সব ট্যাব)")
                        } else {
                            AppLanguageManager.trMeta("▶ RUN (Always On)", "▶ চালু করুন")
                        }
                        textSize = 11f
                        maxLines = 1
                        setTextColor(Color.parseColor(if (ext.enabled) "#041E15" else "#FFFFFF"))
                        setBackgroundResource(if (ext.enabled) R.drawable.bg_btn_selected_emerald else R.drawable.bg_btn_solid_indigo)
                        setTypeface(sansFont, Typeface.BOLD)
                        stateListAnimator = null
                        elevation = 0f
                        isAllCaps = false
                        layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f).apply {
                            marginEnd = (6 * d).toInt()
                        }
                        setOnClickListener {
                            val nextState = !ext.enabled
                            WebViewExtensionManager.setExtensionEnabled(this@HorizonMeta10Activity, ext.id, nextState)
                            syncActiveExtensionsToAllOpenTabs()
                            refreshAllUi()
                            renderList()
                            Toast.makeText(
                                this@HorizonMeta10Activity,
                                if (nextState) {
                                    AppLanguageManager.trMeta("✅ ${ext.name} enabled — always running in all tabs!", "✅ ${ext.name} চালু হয়েছে — সব ট্যাবে সবসময় রান থাকবে!")
                                } else {
                                    AppLanguageManager.trMeta("⏸ ${ext.name} disabled.", "⏸ ${ext.name} বন্ধ করা হয়েছে।")
                                },
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    val btnDel = Button(this).apply {
                        text = "🗑"
                        contentDescription = AppLanguageManager.trMeta("Delete extension ${ext.name}", "${ext.name} এক্সটেনশন মুছুন")
                        textSize = 13f
                        setTextColor(Color.parseColor("#FDA4AF"))
                        setBackgroundResource(R.drawable.bg_btn_rose_soft)
                        stateListAnimator = null
                        elevation = 0f
                        layoutParams = LinearLayout.LayoutParams((48 * d).toInt(), (42 * d).toInt())
                        setOnClickListener {
                            WebViewExtensionManager.removeExtension(this@HorizonMeta10Activity, ext.id)
                            syncActiveExtensionsToAllOpenTabs()
                            refreshAllUi()
                            renderList()
                            Toast.makeText(
                                this@HorizonMeta10Activity,
                                AppLanguageManager.trMeta("🗑 ${ext.name} deleted.", "🗑 ${ext.name} ডিলিট হয়েছে।"),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    btnRow.addView(btnRunToggle)
                    btnRow.addView(btnDel)
                    card.addView(btnRow)

                    // Second row: Extension Popup/Settings UI + Runtime Logs
                    val utilRow = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = (6 * d).toInt() }
                    }
                    if (ext.popupPath.isNotEmpty() || ext.optionsPath.isNotEmpty()) {
                        val btnPopupSettings = Button(this).apply {
                            text = AppLanguageManager.trMeta("⚙ Popup / Settings", "⚙ পপআপ / সেটিংস")
                            contentDescription = AppLanguageManager.trMeta("Open settings for ${ext.name}", "${ext.name} এর সেটিংস খুলুন")
                            textSize = 11f
                            maxLines = 1
                            setTextColor(Color.parseColor("#67E8F9"))
                            setBackgroundResource(R.drawable.bg_btn_blue_soft)
                            setTypeface(sansFont, Typeface.BOLD)
                            stateListAnimator = null
                            elevation = 0f
                            isAllCaps = false
                            layoutParams = LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f).apply {
                                marginEnd = (6 * d).toInt()
                            }
                            setOnClickListener { showExtensionSettingsPageDialog(ext) }
                        }
                        utilRow.addView(btnPopupSettings)
                    }
                    val btnLogs = Button(this).apply {
                        text = AppLanguageManager.trMeta("🐛 Logs", "🐛 লগ")
                        contentDescription = AppLanguageManager.trMeta("View logs for ${ext.name}", "${ext.name} এর লগ দেখুন")
                        textSize = 11f
                        maxLines = 1
                        setTextColor(Color.parseColor("#FDE68A"))
                        setBackgroundResource(R.drawable.bg_btn_violet_soft)
                        setTypeface(sansFont, Typeface.BOLD)
                        stateListAnimator = null
                        elevation = 0f
                        isAllCaps = false
                        layoutParams = if (ext.popupPath.isNotEmpty() || ext.optionsPath.isNotEmpty()) {
                            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (40 * d).toInt())
                        } else {
                            LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f)
                        }
                        setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
                        setOnClickListener { showExtensionLogsDialog(ext) }
                    }
                    utilRow.addView(btnLogs)
                    card.addView(utilRow)

                    listContainer.addView(card)
                }
            }
        }
        renderList()

        val scroll = ScrollView(this).apply { addView(root) }
        AlertDialog.Builder(this)
            .setTitle(AppLanguageManager.trMeta("🧩 Upload Extensions (All Tabs)", "🧩 এক্সটেনশন আপলোড (সব ট্যাব)"))
            .setView(scroll)
            .setPositiveButton(AppLanguageManager.trMeta("Done", "সম্পন্ন"), null)
            .setOnDismissListener { onExtensionPickedCallback = null }
            .show()
    }

    private fun showExtensionSettingsPageDialog(ext: WebViewExtensionManager.InstalledExtension) {
        val d = resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val initialPath = ext.popupPath.ifEmpty { ext.optionsPath }
        if (initialPath.isEmpty()) return

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D1214"))
            setPadding((4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
        }

        val targetHeight = (resources.displayMetrics.heightPixels * 0.56).toInt()
            .coerceIn((240 * d).toInt(), (460 * d).toInt())
        val wv = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                targetHeight
            )
        }

        if (ext.popupPath.isNotEmpty() && ext.optionsPath.isNotEmpty() && ext.popupPath != ext.optionsPath) {
            val switchRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (6 * d).toInt() }
            }
            val btnPopupTab = Button(this).apply {
                text = AppLanguageManager.trMeta("Popup UI", "পপআপ UI")
                textSize = 11f
                setTypeface(sansFont, Typeface.BOLD)
                isAllCaps = false
                setTextColor(Color.parseColor("#FFFFFF"))
                setBackgroundResource(R.drawable.bg_btn_solid_indigo)
                layoutParams = LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f).apply {
                    marginEnd = (6 * d).toInt()
                }
                setOnClickListener {
                    WebViewExtensionManager.configureExtensionPageWebView(this@HorizonMeta10Activity, ext, wv, ext.popupPath)
                }
            }
            val btnOptionsTab = Button(this).apply {
                text = AppLanguageManager.trMeta("Options / Key", "অপশন / কী")
                textSize = 11f
                setTypeface(sansFont, Typeface.BOLD)
                isAllCaps = false
                setTextColor(Color.parseColor("#67E8F9"))
                setBackgroundResource(R.drawable.bg_btn_blue_soft)
                layoutParams = LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f)
                setOnClickListener {
                    WebViewExtensionManager.configureExtensionPageWebView(this@HorizonMeta10Activity, ext, wv, ext.optionsPath)
                }
            }
            switchRow.addView(btnPopupTab)
            switchRow.addView(btnOptionsTab)
            container.addView(switchRow)
        }

        WebViewExtensionManager.configureExtensionPageWebView(this, ext, wv, initialPath)
        container.addView(wv)

        val dlg = AlertDialog.Builder(this)
            .setTitle("⚙ ${ext.name}")
            .setView(container)
            .setNeutralButton(AppLanguageManager.trMeta("📋 Paste", "📋 পেস্ট"), null)
            .setPositiveButton(AppLanguageManager.trMeta("Close", "বন্ধ"), null)
            .setOnDismissListener {
                try {
                    wv.stopLoading()
                    wv.destroy()
                } catch (_: Throwable) {}
            }
            .create()

        dlg.show()
        UiMotionHelper.allowScreenCaptureForWindow(dlg.window)
        dlg.window?.apply {
            clearFlags(
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
            )
            setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
            )
            setLayout((resources.displayMetrics.widthPixels * 0.96).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        wv.requestFocus()

        dlg.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clipText = cm?.primaryClip?.let { clip ->
                if (clip.itemCount > 0) clip.getItemAt(0)?.coerceToText(this)?.toString().orEmpty() else ""
            }.orEmpty()
            if (clipText.isEmpty()) {
                Toast.makeText(
                    this,
                    AppLanguageManager.trMeta("📋 Clipboard is empty!", "📋 ক্লিপবোর্ড খালি আছে!"),
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }
            val quoted = JSONObject.quote(clipText)
            val pasteJs = """
                (function(){
                    var val = $quoted;
                    var el = document.activeElement;
                    var isEditable = function(n) {
                        if (!n) return false;
                        var tag = (n.tagName || '').toLowerCase();
                        if (tag === 'textarea') return !n.disabled && !n.readOnly;
                        if (tag === 'input') {
                            var t = (n.type || 'text').toLowerCase();
                            return ['text','password','number','email','url','search','tel'].indexOf(t) !== -1 && !n.disabled && !n.readOnly;
                        }
                        return !!n.isContentEditable;
                    };
                    if (!isEditable(el)) {
                        var list = document.querySelectorAll('input, textarea');
                        for (var i = 0; i < list.length; i++) {
                            if (isEditable(list[i]) && list[i].offsetParent !== null) {
                                el = list[i];
                                break;
                            }
                        }
                    }
                    if (!el || !isEditable(el)) return 'NONE';
                    el.focus();
                    if (el.isContentEditable) {
                        el.textContent = val;
                    } else {
                        var proto = el.tagName.toLowerCase() === 'textarea' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
                        var desc = Object.getOwnPropertyDescriptor(proto, 'value');
                        if (desc && desc.set) desc.set.call(el, val);
                        else el.value = val;
                    }
                    el.dispatchEvent(new Event('input', { bubbles: true }));
                    el.dispatchEvent(new Event('change', { bubbles: true }));
                    return 'OK';
                })();
            """.trimIndent()
            wv.evaluateJavascript(pasteJs) { res ->
                val clean = res?.replace("\"", "")?.trim()
                if (clean == "OK") {
                    Toast.makeText(
                        this,
                        AppLanguageManager.trMeta("✅ Pasted!", "✅ পেস্ট হয়েছে!"),
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(
                        this,
                        AppLanguageManager.trMeta("⚠️ Tap an input box first", "⚠️ আগে কোনো লেখার বক্সে ট্যাপ করুন"),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun showExtensionLogsDialog(ext: WebViewExtensionManager.InstalledExtension) {
        val d = resources.displayMetrics.density
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val logs = WebViewExtensionManager.getExtensionLogs(ext.id)
        val text = if (logs.isEmpty()) {
            AppLanguageManager.trMeta(
                "No logs or errors yet.\nBG Engine: ${if (ext.hasBackground) (if (WebViewExtensionManager.isBackgroundActive(ext.id)) "ACTIVE" else "INACTIVE") else "None"}",
                "এখনো কোনো লগ বা এরর নেই।\nBG Engine: ${if (ext.hasBackground) (if (WebViewExtensionManager.isBackgroundActive(ext.id)) "ACTIVE" else "INACTIVE") else "None"}"
            )
        } else {
            logs.joinToString("\n")
        }
        val tv = TextView(this).apply {
            this.text = text
            textSize = 10f
            typeface = monoFont
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextIsSelectable(true)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B0F12"))
            addView(tv)
        }
        AlertDialog.Builder(this)
            .setTitle("🐛 ${ext.name} Logs")
            .setView(scroll)
            .setPositiveButton(AppLanguageManager.trMeta("Close", "বন্ধ"), null)
            .setNeutralButton(AppLanguageManager.trMeta("Copy", "কপি")) { _, _ ->
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("ext_logs", text))
                Toast.makeText(
                    this,
                    AppLanguageManager.trMeta("📋 Logs copied", "📋 Logs কপি হয়েছে"),
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNegativeButton(AppLanguageManager.trMeta("Clear", "ক্লিয়ার")) { _, _ ->
                WebViewExtensionManager.clearExtensionLogs(ext.id)
                Toast.makeText(
                    this,
                    AppLanguageManager.trMeta("🧹 Logs cleared", "🧹 Logs ক্লিয়ার হয়েছে"),
                    Toast.LENGTH_SHORT
                ).show()
            }
            .show()
    }

    private fun syncActiveExtensionsToAllOpenTabs() {
        WebViewExtensionManager.syncBackgroundEngines(this, if (::hiddenExtBgHost.isInitialized) hiddenExtBgHost else null)
        val sessions = synchronized(activeTabSessions) { activeTabSessions.toList() }
        ui.post {
            for (sess in sessions) {
                val wv = sess.webView ?: continue
                synchronized(sess.customExtScriptHandlers) {
                    for (h in sess.customExtScriptHandlers) {
                        try { h.remove() } catch (_: Throwable) {}
                    }
                    sess.customExtScriptHandlers.clear()
                }
                val handlers = WebViewExtensionManager.registerTabDocumentStartScripts(this, wv, sess.numericTabId)
                sess.customExtScriptHandlers.addAll(handlers)
                WebViewExtensionManager.injectIntoWebView(this, wv, sess.numericTabId)
            }
        }
    }

    // ==========================================
    // PIPELINE: FIREBASE CONFIG -> PYTHON-STYLE MULTI-AUTO CREATE -> GATE 1 (MUSE LOGIN) -> GATE 2 (FK 2FA + MAIL DELETE)
    // ==========================================
    private fun cookieContainsKey(cookieStr: String, cookieKey: String): Boolean {
        if (cookieStr.isBlank() || cookieKey.isBlank()) return false
        val target = cookieKey.trim()
        for (part in cookieStr.split(";")) {
            val eq = part.indexOf('=')
            if (eq > 0 && part.substring(0, eq).trim() == target) {
                return part.substring(eq + 1).trim().isNotEmpty()
            }
        }
        return false
    }

    private fun startCreatePipeline() {
        if (pipelineRunning || isStartingClear || isCollectingMuseCookie) {
            Toast.makeText(
                this,
                AppLanguageManager.trMeta("A task is already running!", "একটি কাজ ইতিমধ্যেই চলছে!"),
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        if (!AdminControlManager.hasHorizonSuiteEmailApproval()) {
            val lockReason = AdminControlManager.getHorizonLockReasonBangla()
            Toast.makeText(this, "🔒 $lockReason", Toast.LENGTH_LONG).show()
            AdminControlManager.refreshNow()
            refreshAllUi()
            return
        }

        val proxyCfg = loadSavedProxyConfig()
        val useProxy = isProxyEnabled() && proxyCfg.isValid()
        if (isProxyEnabled() && !proxyCfg.isValid()) {
            setProxyEnabled(false)
        }

        val prevSavedMuse = getSavedMuseCookie()
        val typedMuse = normalizeMuseCookie(etMuseCookieBox.text.toString())
        if (typedMuse.isNotEmpty()) {
            saveMuseCookie(typedMuse, if (typedMuse != prevSavedMuse) MUSE_SRC_MANUAL else null)
            etMuseCookieBox.setText(typedMuse)
        }
        val savedMuseCookie = getSavedMuseCookie()

        val password = etPassword.text.toString().trim()
        if (password.length < 6) {
            Toast.makeText(
                this,
                AppLanguageManager.trMeta(
                    "Enter a custom password of at least 6 characters!",
                    "কমপক্ষে 6 অক্ষরের Custom Password দিন!"
                ),
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        var count = etBatchCount.text.toString().trim().toIntOrNull()?.coerceIn(MIN_BATCH, MAX_BATCH) ?: 1
        val remQuota = AdminControlManager.getHorizonRemainingQuota()
        if (remQuota <= 0) {
            val lockReason = AdminControlManager.getHorizonLockReasonBangla()
            Toast.makeText(this, "🔒 $lockReason", Toast.LENGTH_LONG).show()
            refreshAllUi()
            return
        }
        if (count > remQuota) {
            count = remQuota.coerceIn(MIN_BATCH, MAX_BATCH)
            Toast.makeText(
                this,
                AppLanguageManager.trMeta(
                    "⚠️ Based on your remaining quota, max $count account(s) can run at once!",
                    "⚠️ আপনার বাকি লিমিট অনুযায়ী একসাথে সর্বোচ্চ $count টি অ্যাকাউন্ট চালানো যাবে!"
                ),
                Toast.LENGTH_LONG
            ).show()
        }
        etBatchCount.setText(count.toString())

        prefs.edit()
            .putString(KEY_SAVED_PASS, SecureVault.encryptLocal(this, password))
            .putInt(KEY_BATCH_COUNT, count)
            .putBoolean(KEY_STAGE2_PENDING_START, false)
            .remove(KEY_READY_EMAILS)
            .remove(KEY_LATEST_BATCH_EMAILS)
            .apply()

        stopRequested = false
        pipelineRunning = true
        fk2faBatchAuthorized = false
        stage2PendingManualStart = false
        pendingStage2Password = password
        batchTotal = count
        currentStage = PipelineStage.STAGE1_BATCH_CREATE
        activeStage1ProxyLabel = ""
        lastStage1ProxyIpsSummary = ""
        stage1ProxyConnecting = useProxy
        releaseActiveStage1ProxyClient()

        synchronized(stage2ConfirmedEmails) { stage2ConfirmedEmails.clear() }
        synchronized(latestBatchEmails) { latestBatchEmails.clear() }
        synchronized(storageLock) {
            val st = readExtStorageJson()
            st.put("completed_2fa_numbers", JSONArray())
            prefs.edit().putString(KEY_STORAGE_JSON, st.toString()).apply()
        }

        refreshAllUi()
        startBackgroundKeepAlive("Stage 1: Creating $count account(s)...")
        val acceptLanguage = getSavedAcceptLanguage()
        runPythonStyleBatchCreate(savedMuseCookie, acceptLanguage, password, count, if (useProxy) proxyCfg else null)
    }

    private fun interruptStage1Workers() {
        try {
            activeStage1Thread?.interrupt()
        } catch (_: Exception) {
        }
        activeStage1Thread = null
        try {
            activeStage1Executor?.shutdownNow()
        } catch (_: Exception) {
        }
        activeStage1Executor = null
    }

    private fun runPythonStyleBatchCreate(
        initialMuseCookie: String,
        acceptLanguage: String,
        plainPassword: String,
        requestedCount: Int,
        proxyCfg: NewFacebookEngine.ProxyConfig?
    ) {
        val d = resources.displayMetrics.density
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val rowViews = Collections.synchronizedList(mutableListOf<TextView>())
        val useProxy = proxyCfg != null && proxyCfg.isValid()

        threadRowsContainer.removeAllViews()
        threadRowsContainer.visibility = View.GONE

        if (useProxy && proxyCfg != null) {
            setStageIndicator(
                tvStage1Status,
                AppLanguageManager.trMeta(
                    "🔌 Stage 1: Connecting Proxy (${proxyCfg.cleanHost()}:${proxyCfg.port})...",
                    "🔌 ধাপ ১: Proxy কানেক্ট হচ্ছে (${proxyCfg.cleanHost()}:${proxyCfg.port})..."
                ),
                "#FBBF24"
            )
            setStageIndicator(
                tvStage2Status,
                AppLanguageManager.trMeta(
                    "🌐 Remote Config: Waiting for Proxy...",
                    "🌐 রিমোট কনফিগ: Proxy কানেক্টের অপেক্ষায়..."
                ),
                "#94A3B8"
            )
            setTicker(
                AppLanguageManager.trMeta(
                    "🔌 Connecting Proxy (${proxyCfg.cleanHost()}:${proxyCfg.port})...",
                    "🔌 Proxy কানেক্ট হচ্ছে (${proxyCfg.cleanHost()}:${proxyCfg.port})..."
                ),
                "#FBBF24"
            )
        } else {
            setStageIndicator(
                tvStage1Status,
                AppLanguageManager.trMeta(
                    "📱 Stage 1: Direct IP Mode — Loading config...",
                    "📱 ধাপ ১: Direct IP মোড — কনফিগ লোড হচ্ছে..."
                ),
                "#38BDF8"
            )
            setStageIndicator(
                tvStage2Status,
                AppLanguageManager.trMeta(
                    "🌐 Remote Config: Fetching via Direct IP...",
                    "🌐 রিমোট কনফিগ: Direct IP দিয়ে লোড হচ্ছে..."
                ),
                "#38BDF8"
            )
            setTicker(
                AppLanguageManager.trMeta(
                    "📱 Direct IP Mode • Loading live config...",
                    "📱 Direct IP মোড • লাইভ কনফিগ লোড হচ্ছে..."
                ),
                "#38BDF8"
            )
        }
        setStageIndicator(
            tvStage3Status,
            AppLanguageManager.trMeta("🔐 Stage 3 (Muse Login > FK 2FA > Del Mail): Waiting", "🔐 ধাপ ৩ (মিউজ লগইন > FK 2FA > মেইল ডিলিট): অপেক্ষায়"),
            "#94A3B8"
        )

        val coordinator = Thread {
            val workerThreads = mutableListOf<Thread>()
            try {
                if (!AdminControlManager.hasHorizonSuiteEmailApproval()) {
                    val lockReason = AdminControlManager.getHorizonLockReasonBangla()
                    ui.post {
                        setStageIndicator(tvStage1Status, "🔒 Stage 1: $lockReason", "#F87171")
                        completePipelineEarly("🔒 $lockReason", "#F87171")
                        Toast.makeText(this@HorizonMeta10Activity, "🔒 $lockReason", Toast.LENGTH_LONG).show()
                    }
                    return@Thread
                }
                if (stopRequested) {
                    ui.post {
                        completePipelineEarly(
                            AppLanguageManager.trMeta("⏹ Process stopped.", "⏹ প্রসেস থামানো হয়েছে।"),
                            "#94A3B8"
                        )
                    }
                    return@Thread
                }

                var activeProxyCfg: NewFacebookEngine.ProxyConfig? = null
                var proxyClient: OkHttpClient? = null
                if (useProxy && proxyCfg != null) {
                    stage1ProxyConnecting = true
                    ui.post { refreshAllUi() }
                    val proxyTest = NewFacebookEngine.testProxy(proxyCfg)
                    stage1ProxyConnecting = false
                    if (stopRequested) {
                        ui.post {
                            completePipelineEarly(
                                AppLanguageManager.trMeta("⏹ Process stopped.", "⏹ প্রসেস থামানো হয়েছে।"),
                                "#94A3B8"
                            )
                        }
                        return@Thread
                    }
                    if (!proxyTest.ok) {
                        val errTxt = proxyTest.error.ifBlank { "Proxy failed" }
                        ui.post {
                            setStageIndicator(
                                tvStage1Status,
                                AppLanguageManager.trMeta("❌ Stage 1: Proxy Connect Failed", "❌ ধাপ ১: Proxy কানেক্ট ব্যর্থ"),
                                "#F87171"
                            )
                            setStageIndicator(
                                tvStage2Status,
                                AppLanguageManager.trMeta("🌐 Remote Config: Stopped (Proxy failed)", "🌐 রিমোট কনফিগ: বন্ধ (Proxy কাজ করেনি)"),
                                "#94A3B8"
                            )
                            completePipelineEarly(
                                AppLanguageManager.trMeta("❌ Proxy Connect Failed: $errTxt", "❌ Proxy কানেক্ট ব্যর্থ: $errTxt"),
                                "#F87171"
                            )
                            Toast.makeText(
                                this@HorizonMeta10Activity,
                                AppLanguageManager.trMeta("❌ Proxy failed: $errTxt", "❌ Proxy কানেক্ট হয়নি: $errTxt"),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        return@Thread
                    }

                    val detectedProxyCfg = proxyCfg.copy(
                        scheme = proxyTest.detectedScheme,
                        lastCountry = proxyTest.countryLabel.ifBlank { proxyCfg.lastCountry }
                    )
                    activeProxyCfg = detectedProxyCfg
                    val savedUpdCfg = proxyCfg.copy(lastCountry = proxyTest.countryLabel.ifBlank { proxyCfg.lastCountry })
                    if (savedUpdCfg.lastCountry != proxyCfg.lastCountry || proxyTest.ip.isNotBlank()) {
                        cachedProxyConfig = savedUpdCfg
                        prefs.edit()
                            .putString(KEY_PROXY_COUNTRY, savedUpdCfg.lastCountry)
                            .apply {
                                if (proxyTest.ip.isNotBlank()) putString(KEY_PROXY_IP, proxyTest.ip)
                            }
                            .apply()
                    }
                    proxyClient = NewFacebookEngine.buildClient(null, detectedProxyCfg)
                    activeStage1ProxyClient = proxyClient
                    val proxyDisplayLabel = listOf(proxyTest.countryLabel, proxyTest.ip)
                        .filter { it.isNotBlank() }
                        .joinToString(" • ")
                        .ifEmpty { "${proxyCfg.cleanHost()}:${proxyCfg.port}" }
                    activeStage1ProxyLabel = proxyDisplayLabel

                    ui.post {
                        setStageIndicator(
                            tvStage1Status,
                            AppLanguageManager.trMeta(
                                "✅ Proxy ON ($proxyDisplayLabel) — Fetching config...",
                                "✅ Proxy চালু ($proxyDisplayLabel) — কনফিগ লোড হচ্ছে..."
                            ),
                            "#34D399"
                        )
                        setStageIndicator(
                            tvStage2Status,
                            AppLanguageManager.trMeta("🌐 Config: Fetching via Proxy...", "🌐 কনফিগ: Proxy দিয়ে লোড হচ্ছে..."),
                            "#38BDF8"
                        )
                        setTicker(
                            AppLanguageManager.trMeta(
                                "✅ Proxy Connected ($proxyDisplayLabel) • Loading live config via Proxy...",
                                "✅ Proxy কানেক্ট হয়েছে ($proxyDisplayLabel) • Proxy দিয়ে Config লোড হচ্ছে..."
                            ),
                            "#34D399"
                        )
                        refreshAllUi()
                    }
                } else {
                    stage1ProxyConnecting = false
                    activeStage1ProxyClient = null
                    activeStage1ProxyLabel = ""
                    ui.post { refreshAllUi() }
                }

                // Refresh approval & load Remote Config (via proxyClient if ON, or direct IP if OFF)
                AdminControlManager.refreshHorizonApprovalBlocking(this@HorizonMeta10Activity, customClient = proxyClient)
                if (!AdminControlManager.hasHorizonSuiteEmailApproval()) {
                    val lockReason = AdminControlManager.getHorizonLockReasonBangla()
                    ui.post {
                        setStageIndicator(tvStage1Status, "🔒 Stage 1: $lockReason", "#F87171")
                        completePipelineEarly("🔒 $lockReason", "#F87171")
                        Toast.makeText(this@HorizonMeta10Activity, "🔒 $lockReason", Toast.LENGTH_LONG).show()
                    }
                    return@Thread
                }

                val cfgRes = HorizonPyAutoEngine.fetchFreshRemoteConfig(this@HorizonMeta10Activity, proxyClient = proxyClient)
                // Close the temporary config-fetch proxy client immediately so each worker connects freshly with its own IP
                if (proxyClient != null) {
                    val tempCfgClient = proxyClient
                    proxyClient = null
                    activeStage1ProxyClient = null
                    try {
                        bgCleanupExecutor.execute {
                            try { tempCfgClient.connectionPool.evictAll() } catch (_: Exception) {}
                            try { tempCfgClient.dispatcher.executorService.shutdown() } catch (_: Exception) {}
                        }
                    } catch (_: Exception) {
                    }
                }
                if (stopRequested) {
                    ui.post {
                        completePipelineEarly(
                            AppLanguageManager.trMeta("⏹ Process stopped.", "⏹ প্রসেস থামানো হয়েছে।"),
                            "#94A3B8"
                        )
                    }
                    return@Thread
                }
                val cfg = cfgRes.getOrElse { err ->
                    val errMsg = err.message ?: AppLanguageManager.trMeta("Remote config fetch error", "রিমোট কনফিগ আনতে সমস্যা")
                    ui.post {
                        setStageIndicator(tvStage1Status, AppLanguageManager.trMeta("❌ Stage 1: Config Failed", "❌ ধাপ ১: কনফিগ ব্যর্থ"), "#F87171")
                        setStageIndicator(tvStage2Status, AppLanguageManager.trMeta("❌ Config Error: $errMsg", "❌ কনফিগ এরর: $errMsg"), "#F87171")
                        completePipelineEarly(AppLanguageManager.trMeta("❌ Config Load Failed: $errMsg", "❌ Config লোড ব্যর্থ: $errMsg"), "#F87171")
                        Toast.makeText(
                            this@HorizonMeta10Activity,
                            AppLanguageManager.trMeta("❌ Config load failed: $errMsg", "❌ Config লোড হয়নি: $errMsg"),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    return@Thread
                }

                var activeCookie = initialMuseCookie
                if (!cookieContainsKey(activeCookie, cfg.muse.csrfCookie)) {
                    ui.post {
                        setStageIndicator(
                            tvStage1Status,
                            AppLanguageManager.trMeta("🍪 Fetching ${cfg.muse.csrfCookie} cookie directly...", "🍪 Direct IP দিয়ে ${cfg.muse.csrfCookie} কুকি সংগ্রহ হচ্ছে..."),
                            "#FBBF24"
                        )
                    }
                    val latchCk = CountDownLatch(1)
                    var fetchedCk: String? = null
                    collectMuseCookieViaHiddenWebView(acceptLanguage, null) { c ->
                        fetchedCk = c
                        latchCk.countDown()
                    }
                    try {
                        latchCk.await(24L, java.util.concurrent.TimeUnit.SECONDS)
                    } catch (_: InterruptedException) {
                    }
                    if (stopRequested) {
                        ui.post {
                            completePipelineEarly(
                                AppLanguageManager.trMeta("⏹ Process stopped.", "⏹ প্রসেস থামানো হয়েছে।"),
                                "#94A3B8"
                            )
                        }
                        return@Thread
                    }
                    val normFetched = normalizeMuseCookie(fetchedCk.orEmpty())
                    if (normFetched.isNotEmpty() && cookieContainsKey(normFetched, cfg.muse.csrfCookie)) {
                        activeCookie = normFetched
                        ui.post {
                            saveMuseCookie(normFetched, MUSE_SRC_AUTO_DIRECT)
                            etMuseCookieBox.setText(getSavedMuseCookie())
                            refreshAllUi()
                        }
                    } else {
                        ui.post {
                            setStageIndicator(tvStage1Status, AppLanguageManager.trMeta("❌ Missing ${cfg.muse.csrfCookie}", "❌ ${cfg.muse.csrfCookie} পাওয়া যায়নি"), "#F87171")
                            completePipelineEarly(
                                AppLanguageManager.trMeta(
                                    "❌ ${cfg.muse.csrfCookie} not found in Muse Cookie!",
                                    "❌ Muse Cookie তে ${cfg.muse.csrfCookie} পাওয়া যায়নি!"
                                ),
                                "#F87171"
                            )
                            Toast.makeText(
                                this@HorizonMeta10Activity,
                                AppLanguageManager.trMeta(
                                    "❌ Missing ${cfg.muse.csrfCookie} in Muse Cookie!",
                                    "❌ Muse Cookie তে ${cfg.muse.csrfCookie} নেই!"
                                ),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        return@Thread
                    }
                }

                val remQuota = AdminControlManager.getHorizonRemainingQuota()
                if (remQuota <= 0) {
                    val lockReason = AdminControlManager.getHorizonLockReasonBangla()
                    ui.post {
                        setStageIndicator(tvStage1Status, "🔒 Stage 1: $lockReason", "#F87171")
                        completePipelineEarly("🔒 $lockReason", "#F87171")
                    }
                    return@Thread
                }

                val minW = cfg.workers.min.coerceIn(MIN_BATCH, MAX_BATCH)
                val maxW = maxOf(cfg.workers.max, MAX_BATCH).coerceIn(minW, MAX_BATCH)
                val total = requestedCount
                    .coerceIn(minW, maxW)
                    .coerceAtMost(remQuota)
                    .coerceAtLeast(1)
                batchTotal = total

                val regions = List(total) { resolveJurisdictionForThread() }
                val workerResults = arrayOfNulls<HorizonPyAutoEngine.WorkerResult>(total)
                val workerIpBadges = Array(total) { "" }
                val workerProxyOff = BooleanArray(total) { false }
                val workerLastState = Array(total) {
                    Triple(
                        "⏳",
                        AppLanguageManager.trMeta("Queued...", "অপেক্ষায়..."),
                        "#CBD5E1"
                    )
                }
                val batchUsedIps = Collections.synchronizedSet(LinkedHashSet<String>())
                val activeProxyWorkerCount = AtomicInteger(0)
                val connectedProxyWorkerCount = AtomicInteger(0)
                val okCount = AtomicInteger(0)
                val failCount = AtomicInteger(0)

                fun refreshLiveMultiProxyBanner() {
                    if (!useProxy || activeProxyCfg == null) return
                    val activeNow = activeProxyWorkerCount.get().coerceAtLeast(0)
                    val connectedNow = connectedProxyWorkerCount.get()
                    val uniqueIpCount = synchronized(batchUsedIps) { batchUsedIps.size }
                    activeStage1ProxyLabel = when {
                        activeNow > 0 ->
                            "$activeNow/$total ON • $uniqueIpCount IP${if (uniqueIpCount == 1) "" else "s"}"
                        connectedNow >= total -> ""
                        else ->
                            "Connecting $connectedNow/$total • $uniqueIpCount IP${if (uniqueIpCount == 1) "" else "s"}"
                    }
                    ui.post { refreshAllUi() }
                }

                fun updateHeader() {
                    val uniqueIpCount = synchronized(batchUsedIps) { batchUsedIps.size }
                    val ipTag = if (useProxy && activeProxyCfg != null && uniqueIpCount > 0) {
                        " • 🌐 $uniqueIpCount IP${if (uniqueIpCount == 1) "" else "s"}"
                    } else {
                        ""
                    }
                    setStageIndicator(
                        tvStage1Status,
                        AppLanguageManager.trMeta(
                            "⚡ Stage 1 (Multi-Auto): ✅ ${okCount.get()}/$total Created • ❌ ${failCount.get()} Failed$ipTag",
                            "⚡ ধাপ ১ (মাল্টি-অটো): ✅ ${okCount.get()}/$total তৈরি • ❌ ${failCount.get()} ব্যর্থ$ipTag"
                        ),
                        if (okCount.get() > 0) "#4ADE80" else "#38BDF8"
                    )
                }

                fun updateRow(index: Int, icon: String, detail: String, colorHex: String) {
                    workerLastState[index] = Triple(icon, detail, colorHex)
                    val ipBadge = workerIpBadges[index]
                    val isOff = workerProxyOff[index]
                    val bracketTag = buildString {
                        append("W${index + 1}/$total • ${regions[index]}")
                        if (ipBadge.isNotEmpty()) {
                            append(" • ")
                            append(ipBadge)
                            if (isOff) {
                                append(" • Proxy OFF")
                            }
                        }
                    }
                    ui.post {
                        val tv = synchronized(rowViews) { rowViews.getOrNull(index) } ?: return@post
                        tv.text = "$icon [$bracketTag] $detail"
                        tv.setTextColor(Color.parseColor(colorHex))
                    }
                }

                val uiRowsReady = CountDownLatch(1)
                ui.post {
                    try {
                        etBatchCount.setText(total.toString())
                        threadRowsContainer.removeAllViews()
                        synchronized(rowViews) { rowViews.clear() }
                        if (!stopRequested && !isFinishing && !isDestroyed) {
                            threadRowsContainer.visibility = View.VISIBLE
                            for (i in 0 until total) {
                                val tv = TextView(this@HorizonMeta10Activity).apply {
                                    text = AppLanguageManager.trMeta(
                                        "⏳ [W${i + 1}/$total • ${regions[i]}] Queued...",
                                        "⏳ [W${i + 1}/$total • ${regions[i]}] অপেক্ষায়..."
                                    )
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
                                synchronized(rowViews) { rowViews.add(tv) }
                                threadRowsContainer.addView(tv)
                            }
                            setStageIndicator(
                                tvStage2Status,
                                AppLanguageManager.trMeta(
                                    "✅ Live Config OK (Workers ${cfg.workers.min}..${cfg.workers.max}, Stagger ${cfg.workers.staggerSec}s)",
                                    "✅ লাইভ কনফিগ ঠিক আছে (Workers ${cfg.workers.min}..${cfg.workers.max}, Stagger ${cfg.workers.staggerSec}s)"
                                ),
                                "#4ADE80"
                            )
                            updateHeader()
                            setTicker(
                                if (useProxy && activeProxyCfg != null) {
                                    AppLanguageManager.trMeta(
                                        "🚀 Connecting $total separate proxy sessions (Unique IP per worker)...",
                                        "🚀 $total টি Worker এর জন্য আলাদা Proxy কানেক্ট ও আলাদা IP চালু হচ্ছে..."
                                    )
                                } else {
                                    AppLanguageManager.trMeta(
                                        "🚀 Creating accounts with $total worker(s)...",
                                        "🚀 $total টি Worker দিয়ে একাউন্ট তৈরি চলছে..."
                                    )
                                },
                                "#38BDF8"
                            )
                        }
                    } finally {
                        uiRowsReady.countDown()
                    }
                }
                uiRowsReady.await()

                if (useProxy && activeProxyCfg != null) {
                    refreshLiveMultiProxyBanner()
                }

                val staggerMs = (cfg.workers.staggerSec * 1000.0).toLong().coerceAtLeast(0L)
                for (i in 0 until total) {
                    if (stopRequested || !AdminControlManager.hasHorizonSuiteEmailApproval()) break
                    val liveRemNow = AdminControlManager.getHorizonRemainingQuota()
                    if (i >= liveRemNow) {
                        updateRow(
                            i,
                            "🔒",
                            AppLanguageManager.trMeta("Skipped (Live quota updated)", "স্কিপ (লাইভ লিমিট আপডেট হয়েছে)"),
                            "#FBBF24"
                        )
                        continue
                    }
                    val workerThread = Thread {
                        var workerProxySession: NewFacebookEngine.WorkerProxySession? = null
                        var workerProxyCountedActive = false
                        try {
                            val workerClient: OkHttpClient? = if (useProxy && activeProxyCfg != null) {
                                updateRow(
                                    i,
                                    "🔌",
                                    AppLanguageManager.trMeta(
                                        "Connecting Proxy #${i + 1}/$total (Unique IP)...",
                                        "Proxy #${i + 1}/$total কানেক্ট হচ্ছে (আলাদা IP)..."
                                    ),
                                    "#FACC15"
                                )
                                val session = NewFacebookEngine.connectWorkerProxy(
                                    proxyConfig = activeProxyCfg,
                                    usedIps = batchUsedIps,
                                    isStopped = { stopRequested || !AdminControlManager.hasHorizonSuiteEmailApproval() }
                                )
                                if (stopRequested || !AdminControlManager.hasHorizonSuiteEmailApproval()) {
                                    session.close()
                                    return@Thread
                                }
                                if (!session.ok || session.client == null) {
                                    session.close()
                                    val pErr = session.error.ifBlank { "Proxy connect failed" }
                                    workerResults[i] = HorizonPyAutoEngine.WorkerResult(
                                        index = i,
                                        success = false,
                                        phase = "PROXY",
                                        message = "Proxy #${i + 1} failed: $pErr",
                                        email = "",
                                        password = plainPassword,
                                        uid = ""
                                    )
                                    failCount.incrementAndGet()
                                    updateRow(
                                        i,
                                        "❌",
                                        AppLanguageManager.trMeta(
                                            "Proxy #${i + 1} Failed: $pErr",
                                            "Proxy #${i + 1} ব্যর্থ: $pErr"
                                        ),
                                        "#F87171"
                                    )
                                    updateHeader()
                                    return@Thread
                                }
                                workerProxySession = session
                                activeStage1WorkerProxies.add(session)
                                workerProxyCountedActive = true
                                activeProxyWorkerCount.incrementAndGet()
                                connectedProxyWorkerCount.incrementAndGet()
                                workerIpBadges[i] = session.shortBadge()
                                if (session.ip.isNotBlank()) {
                                    prefs.edit().putString(KEY_PROXY_IP, session.ip).apply()
                                }
                                refreshLiveMultiProxyBanner()
                                updateHeader()
                                updateRow(
                                    i,
                                    "🌐",
                                    AppLanguageManager.trMeta(
                                        "Proxy #${i + 1} ON • Creating account...",
                                        "Proxy #${i + 1} চালু • একাউন্ট তৈরি হচ্ছে..."
                                    ),
                                    "#38BDF8"
                                )
                                session.client
                            } else {
                                null
                            }

                            val res = HorizonPyAutoEngine.runWorker(
                                context = this@HorizonMeta10Activity,
                                idx = i,
                                cfg = cfg,
                                password = plainPassword,
                                region = regions[i],
                                cookie = activeCookie,
                                proxyClient = workerClient,
                                isStopped = { stopRequested || !AdminControlManager.hasHorizonSuiteEmailApproval() },
                                onProgress = { _, icon, msg, colorHex, email ->
                                    if (email.isNotEmpty()) {
                                        var added = false
                                        synchronized(latestBatchEmails) {
                                            if (!latestBatchEmails.contains(email)) {
                                                latestBatchEmails.add(email)
                                                prefs.edit()
                                                    .putString(KEY_LATEST_BATCH_EMAILS, latestBatchEmails.joinToString("\n"))
                                                    .apply()
                                                added = true
                                            }
                                        }
                                        if (added) {
                                            ui.post { updateViewAllOtpWebButtonUi() }
                                        }
                                    }
                                    updateRow(i, icon, msg, colorHex)
                                }
                            )
                            workerResults[i] = res
                            if (res.success) {
                                okCount.incrementAndGet()
                            } else {
                                failCount.incrementAndGet()
                            }
                            updateHeader()
                        } finally {
                            if (workerProxySession != null) {
                                activeStage1WorkerProxies.remove(workerProxySession)
                                try {
                                    workerProxySession.close()
                                } catch (_: Exception) {
                                }
                                if (workerProxyCountedActive) {
                                    activeProxyWorkerCount.decrementAndGet()
                                }
                                workerProxyOff[i] = true
                                val (lastIcon, lastMsg, lastColor) = workerLastState[i]
                                updateRow(i, lastIcon, lastMsg, lastColor)
                                refreshLiveMultiProxyBanner()
                            }
                        }
                    }
                    workerThreads.add(workerThread)
                    workerThread.start()
                    if (i < total - 1 && staggerMs > 0L && !stopRequested) {
                        try {
                            Thread.sleep(staggerMs)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                }

                for (t in workerThreads) {
                    try {
                        t.join()
                    } catch (_: InterruptedException) {
                    }
                }

                val createdEmails = workerResults
                    .filterNotNull()
                    .filter { it.success && it.email.isNotEmpty() }
                    .map { it.email }

                val usedIpList = synchronized(batchUsedIps) { batchUsedIps.toList() }
                lastStage1ProxyIpsSummary = if (usedIpList.isNotEmpty()) {
                    val preview = usedIpList.take(6).joinToString(", ")
                    val more = if (usedIpList.size > 6) " +${usedIpList.size - 6}" else ""
                    "${usedIpList.size} IP${if (usedIpList.size == 1) "" else "s"}: $preview$more"
                } else {
                    ""
                }

                // Stage 1 finished -> immediately turn Proxy OFF before Stage 2 (Muse Login, FK 2FA, Del Mail)
                stage1ProxyConnecting = false
                activeStage1ProxyLabel = ""
                releaseActiveStage1ProxyClient()

                ui.post {
                    if (stopRequested) {
                        completePipelineEarly(
                            AppLanguageManager.trMeta("⏹ Process stopped.", "⏹ প্রসেস থামানো হয়েছে।"),
                            "#94A3B8"
                        )
                    } else if (createdEmails.isEmpty()) {
                        completePipelineEarly(
                            AppLanguageManager.trMeta(
                                "❌ No account created (${failCount.get()} Failed).",
                                "❌ কোনো অ্যাকাউন্ট তৈরি হয়নি (${failCount.get()} Failed)।"
                            ),
                            "#F87171"
                        )
                    } else {
                        // GATE 1: Pause and show "▶ START MUSE LOGIN" button! (Proxy is now OFF)
                        pipelineRunning = false
                        currentStage = PipelineStage.STAGE3_READY_WAIT
                        stage2PendingManualStart = true
                        pendingStage2Password = plainPassword
                        synchronized(stage2ConfirmedEmails) {
                            stage2ConfirmedEmails.clear()
                            stage2ConfirmedEmails.addAll(createdEmails)
                        }
                        synchronized(latestBatchEmails) {
                            latestBatchEmails.clear()
                            latestBatchEmails.addAll(createdEmails)
                        }
                        prefs.edit()
                            .putString(KEY_READY_EMAILS, createdEmails.joinToString("\n"))
                            .putString(KEY_LATEST_BATCH_EMAILS, createdEmails.joinToString("\n"))
                            .putBoolean(KEY_STAGE2_PENDING_START, true)
                            .apply()
                        val ipDoneSuffix = if (usedIpList.isNotEmpty()) {
                            " • 🌐 ${usedIpList.size} IP${if (usedIpList.size == 1) "" else "s"}"
                        } else {
                            ""
                        }
                        setStageIndicator(
                            tvStage1Status,
                            AppLanguageManager.trMeta(
                                "⚡ Stage 1 (Multi-Auto): ✅ ${createdEmails.size}/$total Created!$ipDoneSuffix (Proxy OFF)",
                                "⚡ ধাপ ১ (মাল্টি-অটো): ✅ ${createdEmails.size}/$total তৈরি!$ipDoneSuffix (Proxy বন্ধ)"
                            ),
                            "#4ADE80"
                        )
                        setStageIndicator(
                            tvStage3Status,
                            AppLanguageManager.trMeta(
                                "⏸️ Ready (${createdEmails.size}): Tap '▶ START MUSE LOGIN' below (No Proxy)",
                                "⏸️ রেডি (${createdEmails.size}): নিচের '▶ START MUSE LOGIN' চাপুন (Proxy ছাড়া)"
                            ),
                            "#67E8F9"
                        )
                        setTicker(
                            AppLanguageManager.trMeta(
                                "✅ ${createdEmails.size}/$total created!$ipDoneSuffix • Proxy OFF — tap ▶ START MUSE LOGIN.",
                                "✅ ${createdEmails.size}/$total তৈরি হয়েছে!$ipDoneSuffix • Proxy OFF — ▶ START MUSE LOGIN চাপুন।"
                            ),
                            "#4ADE80"
                        )
                        refreshAllUi()
                    }
                }
            } catch (e: Exception) {
                if (!stopRequested) {
                    ui.post { completePipelineEarly("❌ Batch Error: ${e.message}", "#F87171") }
                }
            } finally {
                stage1ProxyConnecting = false
                activeStage1ProxyLabel = ""
                releaseActiveStage1ProxyClient()
                for (t in workerThreads) {
                    if (t.isAlive) {
                        try { t.interrupt() } catch (_: Exception) {}
                    }
                }
                activeStage1Executor = null
                activeStage1Thread = null
            }
        }
        activeStage1Thread = coordinator
        coordinator.start()
    }

    // Gate 1 click handler -> Verifies fresh SERVER quota first, then starts WebView Muse Login
    private fun startPendingMuseLoginManually() {
        if (pipelineRunning || isStartingClear || isCollectingMuseCookie || isCheckingServerQuotaForStage3) return
        val rawEmails = synchronized(stage2ConfirmedEmails) {
            if (stage2ConfirmedEmails.isNotEmpty()) stage2ConfirmedEmails.toList()
            else prefs.getString(KEY_READY_EMAILS, "").orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
        }
        if (rawEmails.isEmpty()) {
            Toast.makeText(
                this,
                AppLanguageManager.trMeta("No confirmed accounts ready for login!", "লগইনের জন্য কোনো কনফার্মড অ্যাকাউন্ট নেই!"),
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        isCheckingServerQuotaForStage3 = true
        setTicker(
            AppLanguageManager.trMeta(
                "🔄 Checking live server quota before Muse Login...",
                "🔄 Muse Login শুরুর আগে লাইভ সার্ভার লিমিট চেক হচ্ছে..."
            ),
            "#38BDF8"
        )

        AdminControlManager.refreshHorizonApprovalAsync(this) { _ ->
            isCheckingServerQuotaForStage3 = false
            if (isFinishing || isDestroyed || pipelineRunning || isStartingClear || isCollectingMuseCookie) return@refreshHorizonApprovalAsync

            if (!AdminControlManager.hasHorizonSuiteEmailApproval()) {
                val lockReason = AdminControlManager.getHorizonLockReasonBangla()
                Toast.makeText(this, "🔒 $lockReason", Toast.LENGTH_LONG).show()
                setTicker("🔒 $lockReason", "#F87171")
                refreshAllUi()
                return@refreshHorizonApprovalAsync
            }

            val remQuota = AdminControlManager.getHorizonRemainingQuota()
            if (remQuota <= 0) {
                val lockReason = AdminControlManager.getHorizonLockReasonBangla()
                Toast.makeText(this, "🔒 $lockReason", Toast.LENGTH_LONG).show()
                setTicker("🔒 $lockReason", "#F87171")
                refreshAllUi()
                return@refreshHorizonApprovalAsync
            }

            val emails = if (rawEmails.size > remQuota) {
                Toast.makeText(
                    this,
                    AppLanguageManager.trMeta(
                        "⚠️ Live remaining quota is $remQuota — Muse Login will run for max $remQuota account(s)!",
                        "⚠️ লাইভ বাকি লিমিট অনুযায়ী সর্বোচ্চ $remQuota টি অ্যাকাউন্টে Muse Login চলবে!"
                    ),
                    Toast.LENGTH_LONG
                ).show()
                rawEmails.take(remQuota)
            } else {
                rawEmails
            }
            val pwd = etPassword.text.toString().trim()
                .ifEmpty { pendingStage2Password }
                .ifEmpty { "Horizon@2026" }

            stage2PendingManualStart = false
            stage1ProxyConnecting = false
            activeStage1ProxyLabel = ""
            releaseActiveStage1ProxyClient()
            prefs.edit().putBoolean(KEY_STAGE2_PENDING_START, false).apply()
            launchStage3MuseLoginTabs(emails, pwd)
        }
    }

    private fun launchStage3MuseLoginTabs(emails: List<String>, password: String) {
        if (emails.isEmpty() || stopRequested || isFinishing || isDestroyed) return
        // Muse Login, FK 2FA, and Del Mail always run directly WITHOUT proxy
        stage1ProxyConnecting = false
        activeStage1ProxyLabel = ""
        releaseActiveStage1ProxyClient()
        val acceptLanguage = getSavedAcceptLanguage()

        val emailArr = JSONArray()
        emails.forEach { emailArr.put(it) }
        mergeExtStorageJson(JSONObject().apply {
            put("active_mode", MODE_SETUP_2FA)
            put("twofa_running", true)
            put("auto_step", "1")
            put("saved_pass", password)
            put("email_list", emailArr)
            put("email_index", 0)
            put("current_2fa_phone", "")
            put("captured_secret_key", "")
            put("saved_device_name", "Meta AI")
            put("selected_country", getSelectedPhoneCountryKey())
        })

        destroyAllTabSessionsAndProfilesSync()
        stopRequested = false
        currentStage = PipelineStage.STAGE3_MUSE_AND_2FA
        fk2faBatchAuthorized = true
        pipelineRunning = true
        batchTotal = emails.size
        cleanupScheduled = false
        pendingQuotaCommits.set(0)
        focusedTabIndex = -1
        stage3FallbackQueue.clear()
        multiProfileFallbackPassword = password
        isStartingClear = true
        refreshAllUi()
        startBackgroundKeepAlive("Stage 3: ${emails.size} tab(s) running...")

        setStageIndicator(
            tvStage3Status,
            AppLanguageManager.trMeta(
                "🌐 Stage 3 (${emails.size} Tabs): 🧹 Preparing Muse Login ($acceptLanguage)...",
                "🌐 ধাপ ৩ (${emails.size} ট্যাব): 🧹 Muse Login প্রস্তুত হচ্ছে ($acceptLanguage)..."
            ),
            "#C4B5FD"
        )
        setTicker(
            AppLanguageManager.trMeta(
                "🧹 Clearing cookies & starting Muse AI Login in ${emails.size} tab(s)...",
                "🧹 কুকি ক্লিয়ার করে ${emails.size} টি ট্যাবে Muse AI Login চালু হচ্ছে..."
            ),
            "#C4B5FD"
        )

        clearAllLeftoverWebViewDataBeforeStart {
            clearWebViewProxyOverrideAsync {
                ui.post {
                    isStartingClear = false
                    if (stopRequested || isFinishing || isDestroyed || !pipelineRunning || currentStage != PipelineStage.STAGE3_MUSE_AND_2FA) {
                        refreshAllUi()
                        return@post
                    }
                    refreshAllUi()
                    spawnStage3TabGrid(emails, password, acceptLanguage)
                }
            }
        }
    }

    private fun spawnStage3TabGrid(emails: List<String>, password: String, acceptLanguage: String, startIndexOffset: Int = 0) {
        if (isFinishing || isDestroyed || stopRequested) return

        val multiProfileSupported = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        val launchEmails = if (multiProfileSupported) {
            emails
        } else {
            stage3FallbackQueue.clear()
            if (emails.size > 1) stage3FallbackQueue.addAll(emails.drop(1))
            setTicker(
                AppLanguageManager.trMeta(
                    "⚠️ Multi-Profile unsupported — running Muse Login sequentially in 1 tab...",
                    "⚠️ Multi-Profile অসমর্থিত হওয়ায় ১টি ট্যাবে একের পর এক Muse Login চলছে..."
                ),
                "#FBBF24"
            )
            listOf(emails.first())
        }

        if (startIndexOffset == 0) {
            threadRowsContainer.removeAllViews()
        }
        threadRowsContainer.visibility = View.VISIBLE

        val createdSessions = mutableListOf<HorizonTabSession>()
        for ((idx, mail) in launchEmails.withIndex()) {
            val sess = createAndConfigureTabSession(
                tabIndex = startIndexOffset + idx,
                password = password,
                presetEmail = mail,
                acceptLanguage = acceptLanguage
            )
            createdSessions.add(sess)
            threadRowsContainer.addView(sess.logRowView)
        }

        synchronized(activeTabSessions) {
            activeTabSessions.clear()
            activeTabSessions.addAll(createdSessions)
        }

        focusedTabIndex = -1
        layoutTabCardsGrid(createdSessions)
        switchTab("webview")
        multiTabGridContainer.post {
            for (s in createdSessions) {
                applyResponsiveTabScale(s)
            }
        }
        updateMultiTabCountersUi()

        val headers = buildViaBrowserHeaders(acceptLanguage)
        for ((offset, sess) in createdSessions.withIndex()) {
            val wv = sess.webView ?: continue
            val cm = getTabCookieManager(sess)
            val ws = getTabWebStorage(sess)
            val startDelayMs = offset * 450L
            val tabHeaders = headers
            try { ws.deleteAllData() } catch (_: Exception) {}
            try {
                cm.removeSessionCookies(null)
                cm.removeAllCookies(null)
                cm.flush()
            } catch (_: Exception) {}
            ui.postDelayed({
                if (!stopRequested && pipelineRunning && currentStage == PipelineStage.STAGE3_MUSE_AND_2FA &&
                    sess.stageState == TabStageState.RUNNING && sess.webView === wv
                ) {
                    applyResponsiveTabScale(sess)
                    updateTabHeaderStatus(sess, "Muse Login...", "#C4B5FD")
                    sess.lastProgressAtMs = System.currentTimeMillis()
                    wv.loadUrl(MUSE_START_URL, tabHeaders)
                    startTabWatchdog(sess)
                }
            }, startDelayMs)
        }
    }

    // Gate 2 click handler -> Starts FK 2FA -> Phone -> Secret Key -> Delete Email!
    private fun startFk2faAfterMuseLogin() {
        if (!pipelineRunning || currentStage != PipelineStage.STAGE3_MUSE_AND_2FA || stopRequested || isFinishing || isDestroyed) return
        if (!AdminControlManager.hasHorizonSuiteEmailApproval()) {
            val lockReason = AdminControlManager.getHorizonLockReasonBangla()
            Toast.makeText(this, "🔒 $lockReason", Toast.LENGTH_LONG).show()
            stopAllProcesses()
            return
        }
        fk2faBatchAuthorized = true
        refreshFk2faStartGateUi()

        val savedLang = getSavedAcceptLanguage()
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
                        s.authOtpSubmittedAtMs = 0L
                    }
                }
                if (isReady) {
                    startedCount++
                    updateTabHeaderStatus(s, "🔐 FK 2FA Starting...", "#C4B5FD")
                    s.webView?.loadUrl(TWO_FACTOR_URL, buildViaBrowserHeaders(savedLang))
                }
            }
        }
        setTicker(
            AppLanguageManager.trMeta(
                "🚀 START FK 2FA clicked ($startedCount tab(s)) — FK 2FA → Number → Key → Del Mail starting!",
                "🚀 START FK 2FA ক্লিক হয়েছে ($startedCount ট্যাব) — এখন FK 2FA → Number → Key → Del Mail চলবে!"
            ),
            "#C4B5FD"
        )
        updateMultiTabCountersUi()
    }

    // ==========================================
    // HIDDEN MUSE COOKIE AUTO-FETCH (WHEN NEEDED)
    // ==========================================
    @SuppressLint("SetJavaScriptEnabled")
    private fun collectMuseCookieViaHiddenWebView(
        acceptLanguage: String,
        proxyConfig: NewFacebookEngine.ProxyConfig? = null,
        onComplete: (String?) -> Unit
    ) {
        ui.post {
            if (isFinishing || isDestroyed) {
                onComplete(null)
                return@post
            }
            destroyHiddenMuseCookieCollector()
            val seq = cookieCollectSeq.incrementAndGet()
            isCollectingMuseCookie = true

            var finished = false
            var pageFinishedAtMs = 0L

            fun completeOnce(cookieStr: String?) {
                if (finished) return
                finished = true
                cookieCollectPollRunnable?.let { ui.removeCallbacks(it) }
                cookieCollectTimeoutRunnable?.let { ui.removeCallbacks(it) }
                cookieCollectPollRunnable = null
                cookieCollectTimeoutRunnable = null
                isCollectingMuseCookie = false
                destroyHiddenMuseCookieCollector()
                onComplete(cookieStr)
            }

            try {
                val useProxy = proxyConfig != null && proxyConfig.isValid()
                if (useProxy && !WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                    completeOnce(null)
                    return@post
                }

                val cookieProfile = createRandomIncognitoProfile(tabSlot = seq)
                val cookieStealthJs = buildIncognitoStealthJs(cookieProfile, acceptLanguage)
                val cookieHeaders = buildViaBrowserHeaders(acceptLanguage)
                val wv = WebView(this)
                wv.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    userAgentString = CHROME_UA
                }
                if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                    WebSettingsCompat.setRequestedWithHeaderOriginAllowList(wv.settings, emptySet())
                }
                if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    try {
                        WebViewCompat.addDocumentStartJavaScript(wv, cookieStealthJs, setOf("*"))
                    } catch (_: Throwable) {
                    }
                }
                var cm = CookieManager.getInstance()
                var ws = WebStorage.getInstance()
                var isolatedProfileName: String? = null
                if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    try {
                        val freshName = "incog10_muse_${System.currentTimeMillis()}_$seq"
                        val prof = ProfileStore.getInstance().getOrCreateProfile(freshName)
                        WebViewCompat.setProfile(wv, freshName)
                        isolatedProfileName = freshName
                        cm = prof.cookieManager
                        ws = prof.webStorage
                    } catch (_: Throwable) {
                    }
                }
                cookieCollectorProfileName = isolatedProfileName
                cookieCollectorWebView = wv
                hiddenCookieHost.removeAllViews()
                hiddenCookieHost.addView(wv)
                cm.setAcceptCookie(true)
                cm.setAcceptThirdPartyCookies(wv, true)
                try { ws.deleteAllData() } catch (_: Throwable) {}
                expireRemainingMetaCookies(cm)

                val pollTask = object : Runnable {
                    override fun run() {
                        if (finished || seq != cookieCollectSeq.get() || isFinishing || isDestroyed) return
                        try { cm.flush() } catch (_: Exception) {}
                        val merged = readMergedMuseCookies(cm)
                        val hasCsrf = merged.contains("hatch_native_auth_csrf=")
                        val hasState = merged.contains("hatch_native_auth_device=") || merged.contains("hatch_native_auth_state=")
                        val sinceFinish = if (pageFinishedAtMs > 0L) System.currentTimeMillis() - pageFinishedAtMs else -1L
                        if (hasCsrf && (hasState || sinceFinish >= 1200L)) {
                            completeOnce(merged)
                            return
                        }
                        cookieCollectPollRunnable = this
                        ui.postDelayed(this, 400L)
                    }
                }
                val timeoutTask = Runnable {
                    if (finished || seq != cookieCollectSeq.get()) return@Runnable
                    try { cm.flush() } catch (_: Exception) {}
                    val merged = readMergedMuseCookies(cm)
                    completeOnce(if (extractMuseCsrf(merged).isNotEmpty()) merged else null)
                }

                wv.webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        try { view?.evaluateJavascript(cookieStealthJs, null) } catch (_: Throwable) {}
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        try { view?.evaluateJavascript(cookieStealthJs, null) } catch (_: Throwable) {}
                        if (pageFinishedAtMs == 0L && url != null && url.contains("muse.ai")) {
                            pageFinishedAtMs = System.currentTimeMillis()
                        }
                    }
                }
                cookieCollectPollRunnable = pollTask
                cookieCollectTimeoutRunnable = timeoutTask
                ui.postDelayed(pollTask, 1200L)
                ui.postDelayed(timeoutTask, 22_000L)

                if (useProxy && proxyConfig != null) {
                    bgCleanupExecutor.execute {
                        val bridge = try {
                            NewFacebookEngine.LocalProxyBridge(proxyConfig)
                        } catch (_: Exception) {
                            null
                        }
                        if (bridge == null) {
                            ui.post { completeOnce(null) }
                            return@execute
                        }
                        activeCookieWebViewProxyBridge = bridge
                        ui.post {
                            if (finished || seq != cookieCollectSeq.get() || isFinishing || isDestroyed) {
                                try { bridge.close() } catch (_: Exception) {}
                                return@post
                            }
                            try {
                                val wkCfg = WebKitProxyConfig.Builder()
                                    .addProxyRule("http://127.0.0.1:${bridge.localPort}")
                                    .build()
                                ProxyController.getInstance().setProxyOverride(
                                    wkCfg,
                                    { cmd -> bgCleanupExecutor.execute(cmd) }
                                ) {
                                    webViewProxyOverrideActive = true
                                    ui.post {
                                        if (!finished && seq == cookieCollectSeq.get() && !isFinishing && !isDestroyed) {
                                            wv.loadUrl(MUSE_START_URL, cookieHeaders)
                                        }
                                    }
                                }
                            } catch (_: Throwable) {
                                completeOnce(null)
                            }
                        }
                    }
                } else {
                    wv.loadUrl(MUSE_START_URL, cookieHeaders)
                }
            } catch (_: Exception) {
                completeOnce(null)
            }
        }
    }

    private fun readMergedMuseCookies(cm: CookieManager): String {
        val map = LinkedHashMap<String, String>()
        listOf("https://muse.ai", "https://auth.muse.ai", MUSE_START_URL).forEach { u ->
            val raw = cm.getCookie(u).orEmpty()
            for (part in raw.split(";")) {
                val t = part.trim()
                val eq = t.indexOf('=')
                if (eq > 0) map[t.substring(0, eq).trim()] = t.substring(eq + 1).trim()
            }
        }
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun destroyHiddenMuseCookieCollector() {
        cookieCollectPollRunnable?.let { ui.removeCallbacks(it) }
        cookieCollectTimeoutRunnable?.let { ui.removeCallbacks(it) }
        cookieCollectPollRunnable = null
        cookieCollectTimeoutRunnable = null
        clearWebViewProxyOverrideAsync()
        val wv = cookieCollectorWebView
        val profName = cookieCollectorProfileName
        cookieCollectorWebView = null
        cookieCollectorProfileName = null
        if (wv != null) {
            try {
                hiddenCookieHost.removeView(wv)
                wv.stopLoading()
                wv.destroy()
            } catch (_: Throwable) {
            }
        }
        if (!profName.isNullOrBlank() && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            bgCleanupExecutor.execute {
                try { ProfileStore.getInstance().deleteProfile(profName) } catch (_: Throwable) {}
            }
        }
    }

    // ==========================================
    // MULTI-TAB WEBVIEW MANAGEMENT (STAGE 3)
    // ==========================================
    @SuppressLint("SetJavaScriptEnabled")
    private fun createAndConfigureTabSession(
        tabIndex: Int,
        password: String,
        presetEmail: String,
        acceptLanguage: String
    ): HorizonTabSession {
        val d = resources.displayMetrics.density
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val profile = createRandomIncognitoProfile(tabSlot = tabIndex)
        val stealthJs = buildIncognitoStealthJs(profile, acceptLanguage)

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
        val maskedPresetEmail = HorizonPyAutoEngine.maskEmail(presetEmail)
        val maskedPresetLocal = HorizonPyAutoEngine.maskEmailLocal(presetEmail).ifEmpty { "Meta" }
        val tvHeader = TextView(this).apply {
            text = "T${tabIndex + 1}•$maskedPresetLocal • Init"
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
        val btnExpand = Button(this).apply {
            text = "⛶"
            contentDescription = "Expand Tab ${tabIndex + 1}"
            textSize = 10f
            setTextColor(Color.parseColor("#CBD5E1"))
            setBackgroundResource(R.drawable.bg_btn_blue_soft)
            stateListAnimator = null
            elevation = 0f
            setPadding(0, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams((28 * d).toInt(), (22 * d).toInt())
        }
        headerRow.addView(tvHeader)
        headerRow.addView(btnExpand)
        card.addView(headerRow)

        val webContainer = object : FrameLayout(this) {
            override fun requestChildRectangleOnScreen(child: View, rectangle: Rect, immediate: Boolean): Boolean = false
        }.apply {
            clipChildren = true
            clipToPadding = true
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            setBackgroundColor(Color.parseColor("#0D1214"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val overlayDone = TextView(this).apply {
            visibility = View.GONE
            gravity = Gravity.CENTER
            textSize = 11f
            typeface = sansFont
            setTextColor(Color.parseColor("#34D399"))
            setBackgroundColor(Color.parseColor("#101619"))
            setPadding((8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }

        val logRow = TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "⏳ [T${tabIndex + 1}] $maskedPresetEmail • Starting Muse Login...",
                "⏳ [T${tabIndex + 1}] $maskedPresetEmail • Muse Login শুরু হচ্ছে..."
            )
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

        val session = HorizonTabSession(
            tabIndex = tabIndex,
            password = password,
            acceptLanguage = acceptLanguage,
            incognitoProfile = profile,
            stealthJs = stealthJs,
            cardView = card,
            tvHeader = tvHeader,
            btnExpand = btnExpand,
            webContainer = webContainer,
            overlayStatusView = overlayDone,
            logRowView = logRow,
            numericTabId = nextTabIdSeq.getAndIncrement()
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
        wv.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        webContainer.addView(wv)
        webContainer.addView(overlayDone)
        webContainer.addOnLayoutChangeListener { v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if ((right - left) > 0 && (bottom - top) > 0 && ((right - left) != (oldRight - oldLeft) || (bottom - top) != (oldBottom - oldTop))) {
                v.post { applyResponsiveTabScale(session) }
            }
        }
        btnExpand.setOnClickListener { toggleFocusTab(tabIndex) }
        card.addView(webContainer)
        return session
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebViewInstance(wv: WebView, session: HorizonTabSession) {
        val settings = wv.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = false
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.textZoom = 90
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.setSupportMultipleWindows(false)
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.mediaPlaybackRequiresUserGesture = false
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
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ATTRIBUTION_REGISTRATION_BEHAVIOR)) {
            WebSettingsCompat.setAttributionRegistrationBehavior(settings, WebSettingsCompat.ATTRIBUTION_BEHAVIOR_DISABLED)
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

        wv.addJavascriptInterface(TabHorizonBridge(session), "AndroidMetaAiBridge")
        WebViewExtensionManager.syncBackgroundEngines(this, if (::hiddenExtBgHost.isInitialized) hiddenExtBgHost else null)
        session.customExtScriptHandlers.clear()
        session.customExtScriptHandlers.addAll(
            WebViewExtensionManager.registerTabExtensionScripts(this, session.numericTabId, wv, session.currentEmail)
        )
        webFileChooser.enableUploadSettings(wv)
        wv.webChromeClient = webFileChooser.createWebChromeClient()
        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val extAsset = WebViewExtensionManager.interceptExtensionAssetRequest(this@HorizonMeta10Activity, request)
                if (extAsset != null) return extAsset
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (url != null) {
                    WebViewExtensionManager.updateTabUrl(session.numericTabId, url)
                }
                val lower = url?.lowercase() ?: return
                if (lower.contains("muse.ai") || lower.contains("meta.com") || lower.contains("meta.ai") || lower.contains("facebook.com")) {
                    view?.evaluateJavascript(session.stealthJs, null)
                }
                if (view != null && (lower.startsWith("http://") || lower.startsWith("https://"))) {
                    WebViewExtensionManager.injectIntoWebView(this@HorizonMeta10Activity, view, session.numericTabId)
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
                WebViewExtensionManager.updateTabUrl(session.numericTabId, url)
                val lower = url.lowercase()
                if (view != null && (lower.startsWith("http://") || lower.startsWith("https://"))) {
                    WebViewExtensionManager.injectIntoWebView(this@HorizonMeta10Activity, view, session.numericTabId)
                }
                if (!stopRequested && session.stageState == TabStageState.RUNNING && pipelineRunning) {
                    if (lower.contains("muse.ai") || lower.contains("meta.com") || lower.contains("meta.ai") || lower.contains("facebook.com")) {
                        view?.evaluateJavascript(session.stealthJs, null)
                        inject2faScriptIntoTab(session)
                    }
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url.isNullOrBlank()) return
                WebViewExtensionManager.updateTabUrl(session.numericTabId, url)
                val lower = url.lowercase()
                if (view != null && (lower.startsWith("http://") || lower.startsWith("https://"))) {
                    WebViewExtensionManager.injectIntoWebView(this@HorizonMeta10Activity, view, session.numericTabId)
                }
                if (!stopRequested && session.stageState == TabStageState.RUNNING && pipelineRunning) {
                    if (lower.contains("muse.ai") || lower.contains("meta.com") || lower.contains("meta.ai") || lower.contains("facebook.com")) {
                        session.mainFrameRetryCount = 0
                        session.lastProgressAtMs = System.currentTimeMillis()
                        view?.evaluateJavascript(session.stealthJs, null)
                        inject2faScriptIntoTab(session)
                    }
                }
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true && !stopRequested && pipelineRunning && session.stageState == TabStageState.RUNNING) {
                    val failUrl = request.url?.toString()
                    if (!failUrl.isNullOrBlank() && session.mainFrameRetryCount < 4) {
                        session.mainFrameRetryCount++
                        updateTabHeaderStatus(session, "↻ Net Retry ${session.mainFrameRetryCount}", "#FBBF24")
                        ui.postDelayed({
                            if (!stopRequested && pipelineRunning && session.stageState == TabStageState.RUNNING && session.webView === view) {
                                view?.loadUrl(failUrl, buildViaBrowserHeaders(session.acceptLanguage))
                            }
                        }, 2200L)
                    }
                }
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                handler?.cancel()
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                if (session.webView === view) {
                    ui.post {
                        if (isFinishing || isDestroyed || session.stageState != TabStageState.RUNNING) return@post
                        if (!stopRequested && pipelineRunning && currentStage == PipelineStage.STAGE3_MUSE_AND_2FA &&
                            session.watchdogRecoveryCount < 2
                        ) {
                            session.watchdogRecoveryCount++
                            session.lastProgressAtMs = System.currentTimeMillis()
                            updateTabHeaderStatus(session, "↻ Recover Tab...", "#FBBF24")
                            try {
                                session.webContainer.removeView(view)
                                view?.destroy()
                            } catch (_: Throwable) {}
                            val freshWv = WebView(this@HorizonMeta10Activity).apply {
                                setBackgroundColor(Color.parseColor("#0D1214"))
                                overScrollMode = View.OVER_SCROLL_NEVER
                                isNestedScrollingEnabled = false
                            }
                            session.webView = freshWv
                            val profName = session.boundProfileName
                            if (!profName.isNullOrBlank() && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                                try {
                                    ProfileStore.getInstance().getOrCreateProfile(profName)
                                    WebViewCompat.setProfile(freshWv, profName)
                                } catch (_: Throwable) {}
                            }
                            configureWebViewInstance(freshWv, session)
                            freshWv.layoutParams = FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT
                            )
                            session.webContainer.addView(freshWv, 0)
                            applyResponsiveTabScale(session)
                            val stepNum = session.autoStep.toDoubleOrNull()?.toInt() ?: 1
                            val targetUrl = when {
                                stepNum in 6..8 || (stepNum == 12 && session.authOtpSubmittedAtMs <= 0L) -> TWO_FACTOR_URL
                                stepNum in 9..11 || (stepNum == 12 && session.authOtpSubmittedAtMs > 0L) || stepNum in 13..16 -> CONTACT_POINTS_URL
                                else -> MUSE_START_URL
                            }
                            freshWv.loadUrl(targetUrl, buildViaBrowserHeaders(session.acceptLanguage))
                        } else {
                            synchronized(session.lock) { session.stageState = TabStageState.SKIPPED }
                            handleSingleTabFinished(
                                session,
                                isDone = false,
                                detailLine = AppLanguageManager.trMeta(
                                    "⚠️ SKIPPED\nRenderer Reset",
                                    "⚠️ স্কিপ হয়েছে\nরেন্ডারার রিসেট"
                                )
                            )
                        }
                    }
                    return true
                }
                return super.onRenderProcessGone(view, detail)
            }
        }
    }

    private fun inject2faScriptIntoTab(session: HorizonTabSession) {
        val wv = session.webView ?: return
        try {
            wv.evaluateJavascript(EmbeddedDexScripts.getMetaAi2faScript(), null)
        } catch (_: Exception) {
            updateTabHeaderStatus(session, "❌ Script Err", "#F87171")
        }
    }

    private fun startTabWatchdog(session: HorizonTabSession) {
        if (session.watchdogActive) return
        session.watchdogActive = true
        session.lastProgressAtMs = System.currentTimeMillis()
        session.watchdogRecoveryCount = 0

        val headers = buildViaBrowserHeaders(session.acceptLanguage)
        lateinit var tick: Runnable
        tick = Runnable {
            val wv = session.webView
            if (stopRequested || !pipelineRunning || isFinishing || isDestroyed ||
                currentStage != PipelineStage.STAGE3_MUSE_AND_2FA ||
                session.stageState != TabStageState.RUNNING || wv == null
            ) {
                session.watchdogActive = false
                return@Runnable
            }

            val curUrl = wv.url.orEmpty().lowercase()
            if (curUrl.contains("muse.ai") || curUrl.contains("meta.com") || curUrl.contains("meta.ai") || curUrl.contains("facebook.com")) {
                try {
                    wv.evaluateJavascript(
                        "(function(){var alive=(window.__metaAi2faExtInjected===true&&(Date.now()-(window.__metaAi2faLastTickAt||0))<12000);if(!alive){window.__metaAi2faExtInjected=false;}return alive?'1':'0';})();"
                    ) { res ->
                        if (!stopRequested && pipelineRunning && currentStage == PipelineStage.STAGE3_MUSE_AND_2FA &&
                            session.stageState == TabStageState.RUNNING && session.webView === wv
                        ) {
                            if (res?.replace("\"", "")?.trim() != "1") {
                                if (curUrl.startsWith("http://") || curUrl.startsWith("https://")) {
                                    WebViewExtensionManager.injectIntoWebView(this@HorizonMeta10Activity, wv, session.numericTabId)
                                }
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
            if (idleMs > 48_000L) {
                if (session.watchdogRecoveryCount >= 4) {
                    session.watchdogActive = false
                    synchronized(session.lock) {
                        if (session.stageState != TabStageState.RUNNING) return@Runnable
                        session.stageState = TabStageState.SKIPPED
                    }
                    handleSingleTabFinished(
                        session,
                        isDone = false,
                        detailLine = AppLanguageManager.trMeta(
                            "⚠️ SKIPPED\nTimeout / Stuck",
                            "⚠️ স্কিপ হয়েছে\nটাইমআউট / আটকে গেছে"
                        )
                    )
                    return@Runnable
                }
                session.watchdogRecoveryCount++
                session.lastProgressAtMs = System.currentTimeMillis()
                val stepNum = session.autoStep.toDoubleOrNull()?.toInt() ?: 1
                updateTabHeaderStatus(session, "↻ Recover S$stepNum...", "#FBBF24")
                when {
                    stepNum in 1..4 -> if (curUrl.isBlank() || curUrl == "about:blank") wv.loadUrl(MUSE_START_URL, headers) else wv.reload()
                    stepNum == 5 && !fk2faBatchAuthorized -> if (curUrl.isBlank() || curUrl == "about:blank") wv.loadUrl(MUSE_START_URL, headers) else wv.reload()
                    stepNum in 5..8 || (stepNum == 12 && session.authOtpSubmittedAtMs <= 0L) -> wv.loadUrl(TWO_FACTOR_URL, headers)
                    stepNum in 9..11 || (stepNum == 12 && session.authOtpSubmittedAtMs > 0L) || stepNum in 13..16 -> wv.loadUrl(CONTACT_POINTS_URL, headers)
                    else -> wv.reload()
                }
            }
            ui.postDelayed(tick, 4000L)
        }
        ui.postDelayed(tick, 4500L)
    }

    private fun layoutTabCardsGrid(sessions: List<HorizonTabSession>) {
        multiTabGridContainer.removeAllViews()
        if (sessions.isEmpty()) return
        val d = resources.displayMetrics.density

        val chunks: List<List<HorizonTabSession>> = if (sessions.size == 1) {
            listOf(sessions)
        } else {
            sessions.chunked(2)
        }

        for (rIdx in chunks.indices) {
            val rowSessions = chunks[rIdx]
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                ).apply {
                    if (rIdx < chunks.lastIndex) bottomMargin = (4 * d).toInt()
                }
            }
            for (cIdx in rowSessions.indices) {
                val sess = rowSessions[cIdx]
                (sess.cardView.parent as? ViewGroup)?.removeView(sess.cardView)
                sess.cardView.visibility = View.VISIBLE
                sess.cardView.layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    1f
                ).apply {
                    if (chunks.first().size == 2 && cIdx == 0) marginEnd = (4 * d).toInt()
                }
                sess.btnExpand.text = if (focusedTabIndex == sess.tabIndex) "⊟" else "⛶"
                rowLayout.addView(sess.cardView)
            }
            if (sessions.size > 1 && rowSessions.size == 1) {
                rowLayout.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        1f
                    )
                })
            }
            multiTabGridContainer.addView(rowLayout)
        }
        if (focusedTabIndex in sessions.indices) {
            applyFocusVisibility(sessions)
        }
    }

    private fun applyFocusVisibility(sessions: List<HorizonTabSession>) {
        val d = resources.displayMetrics.density
        val rowCount = multiTabGridContainer.childCount
        for (i in 0 until rowCount) {
            val row = multiTabGridContainer.getChildAt(i) as? LinearLayout ?: continue
            var rowHasFocused = false
            for (j in 0 until row.childCount) {
                val child = row.getChildAt(j)
                val matchingSession = sessions.firstOrNull { it.cardView === child }
                if (matchingSession != null && matchingSession.tabIndex == focusedTabIndex) {
                    rowHasFocused = true
                }
            }
            if (focusedTabIndex >= 0) {
                row.visibility = View.VISIBLE
                row.alpha = if (rowHasFocused) 1f else 0.01f
                row.layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    if (rowHasFocused) 0 else 1,
                    if (rowHasFocused) 1f else 0f
                ).apply {
                    bottomMargin = 0
                }
                for (j in 0 until row.childCount) {
                    val child = row.getChildAt(j)
                    val matchingSession = sessions.firstOrNull { it.cardView === child }
                    if (matchingSession != null && matchingSession.tabIndex == focusedTabIndex) {
                        child.visibility = View.VISIBLE
                        child.alpha = 1f
                        child.layoutParams = LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            1f
                        ).apply { marginEnd = 0 }
                        matchingSession.btnExpand.text = "⊟"
                    } else {
                        child.visibility = View.VISIBLE
                        child.alpha = 0.01f
                        child.layoutParams = LinearLayout.LayoutParams(
                            1,
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            0f
                        ).apply { marginEnd = 0 }
                        matchingSession?.btnExpand?.text = "⛶"
                    }
                }
            } else {
                row.visibility = View.VISIBLE
                row.alpha = 1f
                row.layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                ).apply {
                    bottomMargin = if (i < rowCount - 1) (4 * d).toInt() else 0
                }
                for (j in 0 until row.childCount) {
                    val child = row.getChildAt(j)
                    child.visibility = View.VISIBLE
                    child.alpha = 1f
                    child.layoutParams = LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        1f
                    ).apply {
                        marginEnd = if (sessions.size > 1 && row.childCount == 2 && j == 0) (4 * d).toInt() else 0
                    }
                    val matchingSession = sessions.firstOrNull { it.cardView === child }
                    matchingSession?.btnExpand?.text = "⛶"
                }
            }
        }
    }

    private fun toggleFocusTab(tabIndex: Int) {
        val sessions = synchronized(activeTabSessions) { activeTabSessions.toList() }
        if (sessions.isEmpty()) {
            focusedTabIndex = -1
            return
        }
        focusedTabIndex = if (focusedTabIndex == tabIndex) -1 else tabIndex
        applyFocusVisibility(sessions)
        ui.post {
            for (s in sessions) {
                applyResponsiveTabScale(s)
            }
        }
    }

    private fun applyResponsiveTabScale(session: HorizonTabSession) {
        val container = session.webContainer
        val wv = session.webView ?: return
        val tabCount = synchronized(activeTabSessions) { activeTabSessions.size }.coerceAtLeast(1)
        val isFocused = focusedTabIndex == session.tabIndex
        val isAnotherFocused = focusedTabIndex >= 0 && !isFocused
        val slotW = container.width
        val slotH = container.height

        val d = resources.displayMetrics.density
        if (isAnotherFocused) {
            container.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            val virtualW = (360f * d).toInt().coerceAtLeast(360)
            val virtualH = (640f * d).toInt().coerceAtLeast(640)
            val lp = wv.layoutParams
            if (lp == null || kotlin.math.abs(lp.width - virtualW) > 6 || kotlin.math.abs(lp.height - virtualH) > 6) {
                wv.layoutParams = FrameLayout.LayoutParams(virtualW, virtualH)
            }
            if (wv.settings.textZoom != 90) wv.settings.textZoom = 90
            return
        }

        if (slotW <= 0 || slotH <= 0) return

        val targetFocusability = if (isFocused || tabCount <= 1) {
            ViewGroup.FOCUS_AFTER_DESCENDANTS
        } else {
            ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        if (container.descendantFocusability != targetFocusability) {
            container.descendantFocusability = targetFocusability
        }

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

    private fun updateTabHeaderStatus(session: HorizonTabSession, label: String, colorHex: String) {
        val idLabel = HorizonPyAutoEngine.maskEmailLocal(session.currentEmail).ifEmpty { "Meta" }
        session.lastStatusText = label
        ui.post {
            session.tvHeader.text = "T${session.tabIndex + 1}•$idLabel • $label"
            session.tvHeader.setTextColor(Color.parseColor(colorHex))
            session.logRowView.text = "• [T${session.tabIndex + 1}•$idLabel] $label"
            session.logRowView.setTextColor(Color.parseColor(colorHex))
        }
    }

    private fun handleSingleTabFinished(session: HorizonTabSession, isDone: Boolean, detailLine: String) {
        val colorHex = if (isDone) "#34D399" else "#FBBF24"
        ui.post {
            session.overlayStatusView.text = detailLine
            session.overlayStatusView.setTextColor(Color.parseColor(colorHex))
            session.overlayStatusView.visibility = View.VISIBLE
            updateTabHeaderStatus(
                session,
                if (isDone) AppLanguageManager.trMeta("DONE", "সম্পন্ন") else AppLanguageManager.trMeta("SKIPPED", "স্কিপড"),
                colorHex
            )

            val wv = session.webView
            if (wv != null) {
                try {
                    wv.stopLoading()
                    wv.visibility = View.GONE
                } catch (_: Exception) {
                }
            }
            updateMultiTabCountersUi()

            if (!stopRequested && pipelineRunning && currentStage == PipelineStage.STAGE3_MUSE_AND_2FA) {
                if (!AdminControlManager.hasHorizonSuiteEmailApproval() || AdminControlManager.getHorizonRemainingQuota() <= 0) {
                    synchronized(stage3FallbackQueue) { stage3FallbackQueue.clear() }
                } else {
                    val nextFallbackEmail = synchronized(stage3FallbackQueue) {
                        if (stage3FallbackQueue.isNotEmpty()) stage3FallbackQueue.removeAt(0) else null
                    }
                    if (nextFallbackEmail != null) {
                        val doneCount = synchronized(activeTabSessions) { activeTabSessions.size }
                        spawnStage3TabGrid(
                            listOf(nextFallbackEmail),
                            multiProfileFallbackPassword,
                            getSavedAcceptLanguage(),
                            startIndexOffset = doneCount
                        )
                        return@post
                    }
                }
            }

            val allSettled = synchronized(activeTabSessions) {
                activeTabSessions.isNotEmpty() && activeTabSessions.all { it.stageState != TabStageState.RUNNING }
            }
            if (allSettled && pendingQuotaCommits.get() <= 0 && !cleanupScheduled) {
                cleanupScheduled = true
                pipelineRunning = false
                currentStage = PipelineStage.IDLE
                fk2faBatchAuthorized = false
                stopBackgroundKeepAlive()
                ui.postDelayed({
                    destroyAllTabSessionsAndProfilesSync()
                    switchTab("setup")
                    setStageIndicator(
                        tvStage3Status,
                        AppLanguageManager.trMeta("🔐 Stage 3: ✅ Batch Complete!", "🔐 ধাপ ৩: ✅ ব্যাচ সম্পন্ন!"),
                        "#4ADE80"
                    )
                    setTicker(
                        AppLanguageManager.trMeta("✅ All tabs completed!", "✅ সব ট্যাবের কাজ শেষ হয়েছে!"),
                        "#4ADE80"
                    )
                    refreshAllUi()
                }, 250L)
            }
        }
    }

    private fun updateMultiTabCountersUi() {
        val sessions = synchronized(activeTabSessions) { activeTabSessions.toList() }
        val running = sessions.count { it.stageState == TabStageState.RUNNING }
        val done = sessions.count { it.stageState == TabStageState.DONE }
        val ready = sessions.count { it.stageState == TabStageState.RUNNING && it.museLoginReady }
        if (::tvWebStatus.isInitialized && sessions.isNotEmpty()) {
            tvWebStatus.text = if (ready > 0 && !fk2faBatchAuthorized) {
                AppLanguageManager.trMeta("✅ $ready Ready • Tap ▶ START FK 2FA", "✅ $ready Ready • ▶ START FK 2FA চাপুন")
            } else {
                AppLanguageManager.trMeta("🔄 $running Active • ✅ $done/${sessions.size} Done", "🔄 $running সক্রিয় • ✅ $done/${sessions.size} শেষ")
            }
        }
        if (pipelineRunning && running > 0) {
            updateBackgroundKeepAlive("🔄 $running Active • ✅ $done/${sessions.size} Done")
        }
        refreshFk2faStartGateUi()
    }

    private fun refreshFk2faStartGateUi() {
        if (::btnStartFk2faControl.isInitialized) {
            btnStartFk2faControl.visibility = View.GONE
        }
        if (::btnStartFk2faWeb.isInitialized) {
            btnStartFk2faWeb.visibility = View.GONE
        }
    }

    private fun reloadAllActiveTabs() {
        val sessions = synchronized(activeTabSessions) { activeTabSessions.toList() }
        val savedLang = getSavedAcceptLanguage()
        var reloaded = 0
        for (s in sessions) {
            if (s.stageState == TabStageState.RUNNING) {
                val wv = s.webView ?: continue
                if (wv.url.isNullOrBlank() || wv.url == "about:blank") {
                    wv.loadUrl(MUSE_START_URL, buildViaBrowserHeaders(savedLang))
                } else {
                    wv.reload()
                }
                reloaded++
            }
        }
        if (reloaded == 0) {
            Toast.makeText(
                this,
                AppLanguageManager.trMeta("No active tab to reload!", "রিলোড করার মতো অ্যাক্টিভ ট্যাব নেই!"),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun stopAllProcesses() {
        stopBackgroundKeepAlive()
        stopRequested = true
        pipelineRunning = false
        fk2faBatchAuthorized = false
        currentStage = PipelineStage.IDLE
        stage3FallbackQueue.clear()
        interruptStage1Workers()
        stage1ProxyConnecting = false
        activeStage1ProxyLabel = ""
        releaseActiveStage1ProxyClient()
        destroyHiddenMuseCookieCollector()
        destroyAllTabSessionsAndProfilesSync()
        mergeExtStorageJson(JSONObject().apply {
            put("active_mode", MODE_IDLE)
            put("twofa_running", false)
            put("auto_step", "1")
        })
        setTicker(
            AppLanguageManager.trMeta("⏹ All processes and tabs stopped.", "⏹ সব প্রসেস ও ট্যাব থামানো হয়েছে।"),
            "#94A3B8"
        )
        refreshAllUi()
    }

    private fun completePipelineEarly(msg: String, colorHex: String) {
        stopBackgroundKeepAlive()
        pipelineRunning = false
        fk2faBatchAuthorized = false
        currentStage = PipelineStage.IDLE
        stage1ProxyConnecting = false
        activeStage1ProxyLabel = ""
        releaseActiveStage1ProxyClient()
        setTicker(msg, colorHex)
        refreshAllUi()
    }

    // ==========================================
    // TAB BRIDGE (@JavascriptInterface)
    // ==========================================
    private inner class TabHorizonBridge(private val session: HorizonTabSession) {

        @JavascriptInterface
        fun storageGet(): String {
            synchronized(session.lock) {
                val active = !stopRequested && pipelineRunning &&
                    currentStage == PipelineStage.STAGE3_MUSE_AND_2FA &&
                    session.stageState == TabStageState.RUNNING
                return JSONObject().apply {
                    put("active_mode", if (active) MODE_SETUP_2FA else MODE_IDLE)
                    put("twofa_running", active)
                    put("fk2fa_authorized", fk2faBatchAuthorized)
                    put("auto_step", session.autoStep)
                    put("saved_pass", session.password)
                    put("email_list", JSONArray().put(session.currentEmail))
                    put("email_index", 0)
                    put("current_2fa_phone", session.current2faPhone)
                    put("captured_secret_key", session.capturedSecretKey)
                    put("auth_otp_submitted_at", session.authOtpSubmittedAtMs)
                    put("saved_device_name", "Meta AI")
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
                    if (obj.has("auth_otp_submitted_at")) {
                        session.authOtpSubmittedAtMs = obj.optLong("auth_otp_submitted_at", 0L)
                        if (session.authOtpSubmittedAtMs > 0L) {
                            session.lastProgressAtMs = System.currentTimeMillis()
                            session.watchdogRecoveryCount = 0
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
                            "auth_otp_submitted_at" -> session.authOtpSubmittedAtMs = 0L
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        @JavascriptInterface
        fun navigate2fa() {
            ui.post {
                if (!stopRequested && pipelineRunning && session.stageState == TabStageState.RUNNING) {
                    fk2faBatchAuthorized = true
                    synchronized(session.lock) {
                        session.museLoginReady = true
                        session.lastProgressAtMs = System.currentTimeMillis()
                    }
                    session.webView?.loadUrl(TWO_FACTOR_URL, buildViaBrowserHeaders(session.acceptLanguage))
                }
            }
        }

        @JavascriptInterface
        fun navigateContactPoints() {
            ui.post {
                if (!stopRequested && pipelineRunning && session.stageState == TabStageState.RUNNING) {
                    session.webView?.loadUrl(CONTACT_POINTS_URL, buildViaBrowserHeaders(session.acceptLanguage))
                }
            }
        }

        @JavascriptInterface
        fun generateRandomPhone(withPlus: Boolean): String {
            val gen = CountryPhoneRegistry.generateRandomPhone(getSelectedPhoneCountryKey())
            return if (withPlus) gen.withPlus else gen.withoutPlus
        }

        @JavascriptInterface
        fun generateTempEmail(): String = MetaCreator.createTempMailAccount(this@HorizonMeta10Activity)?.email.orEmpty()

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
                String.format(Locale.US, "%06d", binary % 1000000)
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
                updateTabHeaderStatus(
                    session,
                    AppLanguageManager.trMeta("Resetting...", "রিসেট হচ্ছে..."),
                    "#C4B5FD"
                )
                ws.deleteAllData()
                cm.removeSessionCookies(null)
                cm.removeAllCookies {
                    cm.flush()
                    synchronized(session.lock) {
                        session.autoStep = "1"
                        session.museLoginReady = false
                        session.current2faPhone = ""
                        session.capturedSecretKey = ""
                        session.authOtpSubmittedAtMs = 0L
                    }
                    refreshFk2faStartGateUi()
                    if (!stopRequested && pipelineRunning && currentStage == PipelineStage.STAGE3_MUSE_AND_2FA &&
                        session.stageState == TabStageState.RUNNING && session.webView === wv
                    ) {
                        wv.loadUrl(MUSE_START_URL, buildViaBrowserHeaders(session.acceptLanguage))
                    }
                }
            }
        }

        @JavascriptInterface
        fun onMuseLoginReady() {
            if (currentStage != PipelineStage.STAGE3_MUSE_AND_2FA) return
            if (!AdminControlManager.hasHorizonSuiteEmailApproval() || AdminControlManager.getHorizonRemainingQuota() <= 0) {
                ui.post {
                    if (isFinishing || isDestroyed) return@post
                    var shouldStop = false
                    synchronized(session.lock) {
                        if (session.stageState == TabStageState.RUNNING) {
                            session.stageState = TabStageState.SKIPPED
                            shouldStop = true
                        }
                    }
                    if (shouldStop) {
                        val lockReason = AdminControlManager.getHorizonLockReasonBangla()
                        handleSingleTabFinished(session, isDone = false, detailLine = "🔒 $lockReason")
                        setTicker("🔒 $lockReason", "#FBBF24")
                    }
                }
                return
            }
            var changed = false
            synchronized(session.lock) {
                if (!session.museLoginReady && session.stageState == TabStageState.RUNNING) {
                    session.museLoginReady = true
                    session.autoStep = "6"
                    session.authOtpSubmittedAtMs = 0L
                    session.lastProgressAtMs = System.currentTimeMillis()
                    session.watchdogRecoveryCount = 0
                    changed = true
                }
            }
            if (changed) {
                fk2faBatchAuthorized = true
                ui.post {
                    if (isFinishing || isDestroyed || stopRequested || !pipelineRunning) return@post
                    if (session.stageState != TabStageState.RUNNING) return@post
                    if (!AdminControlManager.hasHorizonSuiteEmailApproval() || AdminControlManager.getHorizonRemainingQuota() <= 0) {
                        synchronized(session.lock) { session.stageState = TabStageState.SKIPPED }
                        val lockReason = AdminControlManager.getHorizonLockReasonBangla()
                        handleSingleTabFinished(session, isDone = false, detailLine = "🔒 $lockReason")
                        setTicker("🔒 $lockReason", "#FBBF24")
                        return@post
                    }
                    updateTabHeaderStatus(
                        session,
                        AppLanguageManager.trMeta("🔐 Muse OK • Auto FK 2FA...", "🔐 Muse OK • অটো FK 2FA চলছে..."),
                        "#C4B5FD"
                    )
                    session.webView?.loadUrl(TWO_FACTOR_URL, buildViaBrowserHeaders(session.acceptLanguage))
                    updateMultiTabCountersUi()
                    refreshAllUi()
                    setTicker(
                        AppLanguageManager.trMeta(
                            "✅ [T${session.tabIndex + 1}] Muse Login complete! Auto-starting FK 2FA...",
                            "✅ [T${session.tabIndex + 1}] Muse Login সফল! অটোমেটিক FK 2FA শুরু হচ্ছে..."
                        ),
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
                handleSingleTabFinished(
                    session,
                    isDone = false,
                    detailLine = AppLanguageManager.trMeta(
                        "⚠️ SKIPPED\nTimeout / Blocked",
                        "⚠️ স্কিপ হয়েছে\nটাইমআউট / ব্লকড"
                    )
                )
            }
        }

        @JavascriptInterface
        fun finish2faAccountAndNext(processedEmail: String, rawPhone: String, rawSecretKey: String) {
            ui.post {
                if (stopRequested || !pipelineRunning || currentStage != PipelineStage.STAGE3_MUSE_AND_2FA || isFinishing || isDestroyed) return@post
                synchronized(session.lock) {
                    if (session.stageState != TabStageState.RUNNING) return@post
                    session.stageState = TabStageState.DONE
                    session.authOtpSubmittedAtMs = 0L
                }

                val pwd = session.password.ifEmpty {
                    etPassword.text.toString().trim().ifEmpty { "Horizon@2026" }
                }
                val cleanSecret = rawSecretKey.ifBlank { synchronized(session.lock) { session.capturedSecretKey } }
                    .uppercase(Locale.US)
                    .replace(Regex("[^A-Z2-7]"), "")
                val digitsOnly = rawPhone.ifBlank { synchronized(session.lock) { session.current2faPhone } }
                    .trim().replace(Regex("[^0-9]"), "")

                val formattedPhone = if (digitsOnly.isNotEmpty()) "+$digitsOnly" else ""
                val formattedRow = if (formattedPhone.isNotEmpty()) {
                    if (cleanSecret.isNotEmpty()) {
                        "$formattedPhone\t$pwd\t$cleanSecret"
                    } else {
                        "$formattedPhone\t$pwd"
                    }
                } else {
                    ""
                }
                val summary = if (formattedPhone.isNotEmpty()) {
                    formattedPhone
                } else {
                    HorizonPyAutoEngine.maskEmail(processedEmail.ifBlank { session.currentEmail })
                }

                updateTabHeaderStatus(
                    session,
                    AppLanguageManager.trMeta("🔄 Syncing live quota...", "🔄 লাইভ লিমিট সিঙ্ক হচ্ছে..."),
                    "#38BDF8"
                )

                // Atomically reserve +1 on Firestore server FIRST before saving output (prevents multi-device overshoot/desync)
                pendingQuotaCommits.incrementAndGet()
                AdminControlManager.consumeHorizonSuccessSlot(this@HorizonMeta10Activity) { res ->
                    ui.post {
                        pendingQuotaCommits.decrementAndGet().coerceAtLeast(0)
                        if (isFinishing || isDestroyed) return@post
                        if (res.isSuccess) {
                            if (formattedRow.isNotEmpty()) {
                                synchronized(storageLock) {
                                    val st = readExtStorageJson()
                                    val numbersArr = st.optJSONArray("completed_2fa_numbers") ?: JSONArray()
                                    var exists = false
                                    for (k in 0 until numbersArr.length()) {
                                        val existing = numbersArr.optString(k, "").trim()
                                        if (existing == formattedRow || existing.startsWith("$formattedPhone\t")) {
                                            exists = true
                                            break
                                        }
                                    }
                                    if (!exists) {
                                        numbersArr.put(formattedRow)
                                        st.put("completed_2fa_numbers", numbersArr)
                                        prefs.edit().putString(KEY_STORAGE_JSON, st.toString()).commit()
                                    }
                                }
                            }
                            refreshAllUi()
                            val updated = res.getOrNull()
                            val note = if (updated != null && !updated.isHorizonValidToRun()) {
                                synchronized(stage3FallbackQueue) { stage3FallbackQueue.clear() }
                                AppLanguageManager.trMeta(
                                    "🔒 Quota Full! (${updated.accountsUsed}/${updated.accountLimit})\n$summary",
                                    "🔒 লিমিট শেষ! (${updated.accountsUsed}/${updated.accountLimit})\n$summary"
                                )
                            } else {
                                val usedTag = if (updated != null && updated.accountLimit > 0) {
                                    " (${updated.accountsUsed}/${updated.accountLimit})"
                                } else ""
                                AppLanguageManager.trMeta(
                                    "✅ COMPLETE$usedTag\n$summary\n2FA + Mail Del OK",
                                    "✅ সম্পন্ন$usedTag\n$summary\n2FA + মেইল ডিলিট OK"
                                )
                            }
                            handleSingleTabFinished(session, isDone = true, detailLine = note)
                            enforceRealtimeQuotaLimit(updated ?: AdminControlManager.currentHorizonApproval)
                            if (updated != null && !updated.isHorizonValidToRun()) {
                                val lockReason = AdminControlManager.getHorizonLockReasonBangla()
                                setTicker("🔒 $lockReason", "#FBBF24")
                            }
                        } else {
                            synchronized(session.lock) {
                                session.stageState = TabStageState.SKIPPED
                            }
                            refreshAllUi()
                            val err = res.exceptionOrNull()
                            val isQuotaFull = err is AdminControlManager.HorizonQuotaExhaustedException ||
                                !AdminControlManager.hasHorizonSuiteEmailApproval()
                            if (isQuotaFull) {
                                synchronized(stage3FallbackQueue) { stage3FallbackQueue.clear() }
                                val lockReason = err?.message?.takeIf { it.isNotBlank() }
                                    ?: AdminControlManager.getHorizonLockReasonBangla()
                                handleSingleTabFinished(session, isDone = false, detailLine = "🔒 $lockReason")
                                enforceRealtimeQuotaLimit(AdminControlManager.currentHorizonApproval)
                                setTicker("🔒 $lockReason", "#FBBF24")
                            } else {
                                handleSingleTabFinished(
                                    session,
                                    isDone = false,
                                    detailLine = AppLanguageManager.trMeta(
                                        "⚠️ Quota Sync Failed\nCheck Internet",
                                        "⚠️ লিমিট সিঙ্ক ব্যর্থ\nইন্টারনেট চেক করুন"
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ==========================================
    // CLEANUP & STORAGE HELPERS
    // ==========================================
    private fun getTabCookieManager(session: HorizonTabSession): CookieManager {
        val wv = session.webView
        if (wv != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try { return WebViewCompat.getProfile(wv).cookieManager } catch (_: Throwable) {}
        }
        return CookieManager.getInstance()
    }

    private fun getTabWebStorage(session: HorizonTabSession): WebStorage {
        val wv = session.webView
        if (wv != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try { return WebViewCompat.getProfile(wv).webStorage } catch (_: Throwable) {}
        }
        return WebStorage.getInstance()
    }

    private fun expireRemainingMetaCookies(cm: CookieManager) {
        val domains = listOf("https://muse.ai", "https://auth.muse.ai", "https://auth.meta.com", "https://meta.ai", "https://www.meta.ai")
        val names = listOf("datr", "sb", "fr", "c_user", "xs", "meta_csrf", "hatch_native_auth_csrf", "hatch_native_auth_device", "hatch_native_auth_state")
        for (d in domains) {
            for (n in names) {
                try { cm.setCookie(d, "$n=; Max-Age=0; path=/") } catch (_: Exception) {}
            }
        }
    }

    private fun destroyAllTabSessionsAndProfilesSync() {
        val toDestroy = synchronized(activeTabSessions) {
            activeTabSessions.toList().also { activeTabSessions.clear() }
        }
        for (s in toDestroy) {
            WebViewExtensionManager.unregisterTabWebView(s.numericTabId)
            val wv = s.webView
            val prof = s.boundProfileName
            s.webView = null
            s.boundProfileName = null
            if (wv != null) {
                try {
                    getTabWebStorage(s).deleteAllData()
                    val cm = getTabCookieManager(s)
                    expireRemainingMetaCookies(cm)
                    cm.removeSessionCookies(null)
                    cm.removeAllCookies(null)
                    cm.flush()
                } catch (_: Throwable) {}
                try {
                    (wv.parent as? ViewGroup)?.removeView(wv)
                    wv.stopLoading()
                    wv.destroy()
                } catch (_: Throwable) {}
            }
            if (!prof.isNullOrBlank() && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                bgCleanupExecutor.execute {
                    try { ProfileStore.getInstance().deleteProfile(prof) } catch (_: Throwable) {}
                }
            }
        }
        if (::multiTabGridContainer.isInitialized) {
            multiTabGridContainer.removeAllViews()
        }
    }

    private fun clearAllLeftoverWebViewDataBeforeStart(onComplete: () -> Unit) {
        ui.post {
            if (isFinishing || isDestroyed) return@post
            try {
                WebStorage.getInstance().deleteAllData()
                WebViewDatabase.getInstance(applicationContext).clearFormData()
            } catch (_: Exception) {
            }
            val cm = CookieManager.getInstance()
            expireRemainingMetaCookies(cm)
            cm.removeSessionCookies(null)
            cm.removeAllCookies {
                if (isFinishing || isDestroyed) return@removeAllCookies
                cm.flush()
                if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    try {
                        val store = ProfileStore.getInstance()
                        store.allProfileNames.filter { it.startsWith("incog10_") }.forEach { name ->
                            try { store.deleteProfile(name) } catch (_: Throwable) {}
                        }
                    } catch (_: Throwable) {}
                }
                try {
                    val dataDir = applicationInfo.dataDir
                    listOf(File(dataDir, "cache/WebView"), File(dataDir, "app_webview/Default/Cache")).forEach { f ->
                        if (f.exists()) f.deleteRecursively()
                    }
                } catch (_: Throwable) {}
                ui.postDelayed({
                    if (!isFinishing && !isDestroyed) onComplete()
                }, 160L)
            }
        }
    }

    private fun readExtStorageJson(): JSONObject {
        synchronized(storageLock) {
            val raw = prefs.getString(KEY_STORAGE_JSON, "{}") ?: "{}"
            return try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
        }
    }

    private fun mergeExtStorageJson(patch: JSONObject) {
        synchronized(storageLock) {
            val cur = readExtStorageJson()
            val keys = patch.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                cur.put(k, patch.get(k))
            }
            prefs.edit().putString(KEY_STORAGE_JSON, cur.toString()).apply()
        }
    }

    private fun setStageIndicator(view: TextView, text: String, colorHex: String) {
        ui.post {
            view.text = text
            view.setTextColor(Color.parseColor(colorHex))
        }
    }

    private fun setTicker(msg: String, colorHex: String) {
        ui.post {
            if (isFinishing || isDestroyed) return@post
            tvStatusTicker.text = msg
            tvStatusTicker.setTextColor(Color.parseColor(colorHex))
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

    private fun refreshAllUi() {
        val savedMuse = getSavedMuseCookie()
        val museHasKey = savedMuse.isNotBlank() && savedMuse.contains("=")
        val museSet = extractMuseCsrf(savedMuse).isNotEmpty() || museHasKey
        val lang = getSavedAcceptLanguage()
        val region = getSavedJurisdiction()
        val phoneCountry = getSelectedPhoneCountryKey()

        val runExtCount = WebViewExtensionManager.getRunningCount(this)
        if (runExtCount > 0) {
            btnUploadExtensionsTop.text = AppLanguageManager.trMeta(
                "🧩 Upload Extensions • ● $runExtCount RUNNING",
                "🧩 এক্সটেনশন আপলোড • ● $runExtCount চালু"
            )
            btnUploadExtensionsTop.setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            btnUploadExtensionsTop.setTextColor(Color.parseColor("#021A0A"))
            btnUploadExtensionsWeb.text = AppLanguageManager.trMeta("🧩 $runExtCount ON", "🧩 $runExtCount চালু")
            btnUploadExtensionsWeb.setBackgroundResource(R.drawable.bg_btn_selected_emerald)
            btnUploadExtensionsWeb.setTextColor(Color.parseColor("#021A0A"))
        } else {
            btnUploadExtensionsTop.text = AppLanguageManager.trMeta("🧩 Upload Extensions", "🧩 এক্সটেনশন আপলোড")
            btnUploadExtensionsTop.setBackgroundResource(R.drawable.bg_btn_violet_soft)
            btnUploadExtensionsTop.setTextColor(Color.parseColor("#F8FAFC"))
            btnUploadExtensionsWeb.text = AppLanguageManager.trMeta("🧩 Ext", "🧩 এক্সটেনশন")
            btnUploadExtensionsWeb.setBackgroundResource(R.drawable.bg_btn_violet_soft)
            btnUploadExtensionsWeb.setTextColor(Color.parseColor("#F8FAFC"))
        }

        val cookieBadge = if (museSet) {
            AppLanguageManager.trMeta("🍪 Muse Cookie OK", "🍪 Muse Cookie ঠিক আছে")
        } else {
            AppLanguageManager.trMeta("🍪 Muse Cookie Empty (Auto-Fetch)", "🍪 Muse Cookie খালি (Auto-Fetch হবে)")
        }
        val regionLabel = AppLanguageManager.trMeta("Region", "রিজিয়ন")
        val acceptLangLabel = AppLanguageManager.trMeta("Accept-Language", "ভাষা")
        tvStatusSummary.text = "$cookieBadge • 🌍 $regionLabel: $region\n🌐 $acceptLangLabel: $lang"
        btnLanguageDialog.text = "🌐 ${primaryLangTag(lang)} ▼"
        btnJurisdictionDialog.text = "🌍 $regionLabel: $region ▼"
        btnPhoneCountryDialog.text = "📱 ${CountryPhoneRegistry.formatDisplayLabel(phoneCountry)} ▼"

        val horizonRec = AdminControlManager.currentHorizonApproval
        val quotaAllowed = AdminControlManager.hasHorizonSuiteEmailApproval()
        if (::tvQuotaBanner.isInitialized) {
            if (horizonRec == null) {
                tvQuotaBanner.text = AppLanguageManager.trMeta(
                    "⏳ Approval & Quota Checking...",
                    "⏳ অ্যাপ্রুভাল ও লিমিট যাচাই হচ্ছে..."
                )
                tvQuotaBanner.setTextColor(Color.parseColor("#94A3B8"))
                tvQuotaBanner.setBackgroundResource(R.drawable.bg_input_surface)
            } else if (quotaAllowed) {
                val dailyResetHint = if (horizonRec.dailyLimit > 0) {
                    AppLanguageManager.trMeta(" • Daily Reset at 12 AM", " • রাত ১২টায় Daily Reset")
                } else ""
                tvQuotaBanner.text = "✅ ${horizonRec.horizonSummaryLine()}$dailyResetHint"
                tvQuotaBanner.setTextColor(Color.parseColor("#4ADE80"))
                tvQuotaBanner.setBackgroundResource(R.drawable.bg_badge_green)
            } else {
                val lockReason = horizonRec.horizonLockReasonBangla().ifBlank {
                    AppLanguageManager.trMeta("Approval Locked", "অ্যাপ্রুভাল লকড")
                }
                tvQuotaBanner.text = "🔒 $lockReason\n📊 ${horizonRec.horizonSummaryLine()}"
                tvQuotaBanner.setTextColor(Color.parseColor("#FDA4AF"))
                tvQuotaBanner.setBackgroundResource(R.drawable.bg_badge_rose)
            }
        }

        val proxyCfg = loadSavedProxyConfig()
        val proxyReady = proxyCfg.isValid()
        val proxyEnabled = isProxyEnabled() && proxyReady
        val busy = pipelineRunning || isStartingClear || isCollectingMuseCookie
        val directStageActive = (currentStage == PipelineStage.STAGE3_MUSE_AND_2FA) ||
            (!busy && stage2PendingManualStart)

        if (::btnSetProxy.isInitialized) {
            btnSetProxy.isEnabled = !busy && !stage1ProxyConnecting
            btnSetProxy.alpha = if (btnSetProxy.isEnabled) 1f else 0.6f
            when {
                activeStage1ProxyLabel.isNotEmpty() -> {
                    btnSetProxy.text = AppLanguageManager.trMeta(
                        "🟢 Proxy: $activeStage1ProxyLabel",
                        "🟢 Proxy: $activeStage1ProxyLabel"
                    )
                    btnSetProxy.setBackgroundResource(R.drawable.bg_btn_selected_emerald)
                    btnSetProxy.setTextColor(Color.parseColor("#021A0A"))
                }
                stage1ProxyConnecting -> {
                    btnSetProxy.text = AppLanguageManager.trMeta(
                        "🔄 Connecting (${proxyCfg.cleanHost()}:${proxyCfg.port})...",
                        "🔄 কানেক্ট হচ্ছে (${proxyCfg.cleanHost()}:${proxyCfg.port})..."
                    )
                    btnSetProxy.setBackgroundResource(R.drawable.bg_btn_amber_soft)
                    btnSetProxy.setTextColor(Color.parseColor("#FEF08A"))
                }
                proxyReady -> {
                    val countryTag = proxyCfg.lastCountry.ifBlank { "${proxyCfg.cleanHost()}:${proxyCfg.port}" }
                    btnSetProxy.text = AppLanguageManager.trMeta(
                        "🌐 Proxy: $countryTag ▼",
                        "🌐 Proxy: $countryTag ▼"
                    )
                    btnSetProxy.setBackgroundResource(R.drawable.bg_btn_cobalt)
                    btnSetProxy.setTextColor(Color.parseColor("#E0F2FE"))
                }
                else -> {
                    btnSetProxy.text = AppLanguageManager.trMeta(
                        "🌐 Set Proxy (Optional)",
                        "🌐 Set Proxy (ঐচ্ছিক)"
                    )
                    btnSetProxy.setBackgroundResource(R.drawable.bg_btn_cobalt)
                    btnSetProxy.setTextColor(Color.parseColor("#E0F2FE"))
                }
            }
        }

        if (::btnProxyToggle.isInitialized) {
            btnProxyToggle.isEnabled = !busy && !stage1ProxyConnecting
            btnProxyToggle.alpha = if (btnProxyToggle.isEnabled) 1f else 0.6f
            if (proxyEnabled) {
                btnProxyToggle.text = AppLanguageManager.trMeta("🟢 Proxy: ON", "🟢 প্রক্সি: ON")
                btnProxyToggle.setBackgroundResource(R.drawable.bg_btn_selected_emerald)
                btnProxyToggle.setTextColor(Color.parseColor("#021A0A"))
            } else {
                btnProxyToggle.text = AppLanguageManager.trMeta("⚪ Proxy: OFF", "⚪ প্রক্সি: OFF")
                btnProxyToggle.setBackgroundResource(R.drawable.bg_btn_unselected)
                btnProxyToggle.setTextColor(Color.parseColor("#CBD5E1"))
            }
        }

        if (::tvProxyStatus.isInitialized) {
            when {
                activeStage1ProxyLabel.isNotEmpty() -> {
                    tvProxyStatus.text = AppLanguageManager.trMeta(
                        "🟢 Proxy ON ($activeStage1ProxyLabel) — Per-Worker Unique IP Active (Auto OFF on done)",
                        "🟢 Proxy চালু ($activeStage1ProxyLabel) — প্রতি একাউন্টে আলাদা IP চলছে (সাকসেস হলে Auto OFF)"
                    )
                    tvProxyStatus.setTextColor(Color.parseColor("#4ADE80"))
                    tvProxyStatus.setBackgroundResource(R.drawable.bg_badge_green)
                }
                stage1ProxyConnecting -> {
                    tvProxyStatus.text = AppLanguageManager.trMeta(
                        "🔌 Connecting Proxy (${proxyCfg.cleanHost()}:${proxyCfg.port})...",
                        "🔌 Proxy কানেক্ট হচ্ছে (${proxyCfg.cleanHost()}:${proxyCfg.port})..."
                    )
                    tvProxyStatus.setTextColor(Color.parseColor("#FACC15"))
                    tvProxyStatus.setBackgroundResource(R.drawable.bg_badge_amber)
                }
                directStageActive -> {
                    val ipSummaryText = lastStage1ProxyIpsSummary
                    tvProxyStatus.text = if (ipSummaryText.isNotEmpty()) {
                        AppLanguageManager.trMeta(
                            "🔓 Proxy OFF ($ipSummaryText) — Muse Login, FK 2FA & Del Mail run directly",
                            "🔓 Proxy OFF ($ipSummaryText) — Muse Login, FK 2FA ও Del Mail সরাসরি চলবে"
                        )
                    } else {
                        AppLanguageManager.trMeta(
                            "🔓 Proxy Auto OFF — Start Muse Login, FK 2FA & Del Mail run directly",
                            "🔓 Proxy অটো OFF — Muse Login, FK 2FA ও Del Mail সরাসরি চলবে"
                        )
                    }
                    tvProxyStatus.setTextColor(Color.parseColor("#4ADE80"))
                    tvProxyStatus.setBackgroundResource(R.drawable.bg_badge_green)
                }
                proxyEnabled -> {
                    val savedIp = prefs.getString(KEY_PROXY_IP, "")?.trim().orEmpty()
                    val detailParts = listOf(
                        "${proxyCfg.cleanHost()}:${proxyCfg.port}",
                        proxyCfg.lastCountry,
                        savedIp
                    ).filter { it.isNotBlank() }.joinToString(" • ")
                    tvProxyStatus.text = AppLanguageManager.trMeta(
                        "🟢 Proxy ON: $detailParts (Create via Proxy → Muse Login Auto OFF)",
                        "🟢 Proxy ON: $detailParts (Proxy দিয়ে Create হবে → Muse Login এ Auto OFF)"
                    )
                    tvProxyStatus.setTextColor(Color.parseColor("#4ADE80"))
                    tvProxyStatus.setBackgroundResource(R.drawable.bg_badge_green)
                }
                proxyReady -> {
                    val savedIp = prefs.getString(KEY_PROXY_IP, "")?.trim().orEmpty()
                    val detailParts = listOf(
                        "${proxyCfg.cleanHost()}:${proxyCfg.port}",
                        proxyCfg.lastCountry,
                        savedIp
                    ).filter { it.isNotBlank() }.joinToString(" • ")
                    tvProxyStatus.text = AppLanguageManager.trMeta(
                        "📱 Direct IP Mode (Proxy OFF) • Saved: $detailParts",
                        "📱 Direct IP মোড (Proxy OFF) • সেভ করা: $detailParts"
                    )
                    tvProxyStatus.setTextColor(Color.parseColor("#94A3B8"))
                    tvProxyStatus.setBackgroundResource(R.drawable.bg_input_surface)
                }
                else -> {
                    tvProxyStatus.text = AppLanguageManager.trMeta(
                        "📱 Direct IP Mode (Mobile IP) — Set & toggle Proxy ON anytime if needed.",
                        "📱 Direct IP মোড (মোবাইলের নিজস্ব IP) — চাইলে Proxy সেট করে ON করতে পারবেন।"
                    )
                    tvProxyStatus.setTextColor(Color.parseColor("#94A3B8"))
                    tvProxyStatus.setBackgroundResource(R.drawable.bg_input_surface)
                }
            }
        }

        btnStartPipeline.isEnabled = !busy && !stage1ProxyConnecting && quotaAllowed
        btnStartPipeline.alpha = if (btnStartPipeline.isEnabled) 1f else 0.55f
        btnStartPipeline.text = when {
            !busy && !quotaAllowed -> AppLanguageManager.trMeta("🔒 QUOTA / EXPIRY LOCKED", "🔒 লিমিট / মেয়াদ লক")
            else -> AppLanguageManager.trMeta("🚀 START NEW BATCH", "🚀 নতুন ব্যাচ শুরু করুন")
        }
        btnStopAll.visibility = if (busy) View.VISIBLE else View.GONE
        etMuseCookieBox.isEnabled = !busy && !stage1ProxyConnecting
        btnPasteMuseCookie.isEnabled = !busy && !stage1ProxyConnecting
        btnAutoMuseCookie.isEnabled = !busy && !stage1ProxyConnecting
        btnSaveMuseCookie.isEnabled = !busy && !stage1ProxyConnecting
        btnClearMuseCookie.isEnabled = !busy && !stage1ProxyConnecting

        // Gate 1: Stage 2 Ready Card ("▶ START MUSE LOGIN")
        val readyEmailsSnap = synchronized(stage2ConfirmedEmails) { stage2ConfirmedEmails.toList() }
        val showGate1 = !busy && readyEmailsSnap.isNotEmpty() && stage2PendingManualStart
        if (showGate1) {
            val pwd = etPassword.text.toString().trim().ifEmpty { pendingStage2Password }.ifEmpty { "Horizon@2026" }
            stage2ReadyCard.visibility = View.VISIBLE
            tvStage2ReadyTitle.text = AppLanguageManager.trMeta(
                "✅ Batch Created (${readyEmailsSnap.size}) — Tap Start to begin Muse Login",
                "✅ ব্যাচ তৈরি (${readyEmailsSnap.size}) — Start চাপলে Muse Login হবে"
            )
            etStage2ReadyAccounts.setText(readyEmailsSnap.joinToString("\n") { "${HorizonPyAutoEngine.maskEmail(it)}:$pwd" })
            btnStartStage2MuseLogin.isEnabled = quotaAllowed
            btnStartStage2MuseLogin.alpha = if (quotaAllowed) 1f else 0.55f
            btnStartStage2MuseLogin.text = if (quotaAllowed) {
                AppLanguageManager.trMeta("▶ START MUSE LOGIN (${readyEmailsSnap.size})", "▶ Muse Login শুরু (${readyEmailsSnap.size})")
            } else {
                AppLanguageManager.trMeta("🔒 LIMIT / EXPIRY LOCKED", "🔒 লিমিট / মেয়াদ লক")
            }
        } else {
            stage2ReadyCard.visibility = View.GONE
        }

        // Final 2FA Accounts Card
        val st = readExtStorageJson()
        val numbersArr = st.optJSONArray("completed_2fa_numbers") ?: JSONArray()
        val finalNumbers = mutableListOf<String>()
        for (i in 0 until numbersArr.length()) {
            val n = numbersArr.optString(i, "").trim()
            if (n.isNotEmpty()) finalNumbers.add(n)
        }
        if (finalNumbers.isNotEmpty()) {
            final2faCard.visibility = View.VISIBLE
            tvFinal2faTitle.text = AppLanguageManager.trMeta(
                "✅ Completed 2FA Accounts (${finalNumbers.size})",
                "✅ সম্পন্ন 2FA অ্যাকাউন্ট (${finalNumbers.size})"
            )
            etFinal2faNumbers.setText(finalNumbers.joinToString("\n"))
            btnCopyFinalNumbers.text = AppLanguageManager.trMeta(
                "📋 COPY ALL ACCOUNTS (${finalNumbers.size})",
                "📋 সব অ্যাকাউন্ট কপি (${finalNumbers.size})"
            )
        } else {
            final2faCard.visibility = View.GONE
            etFinal2faNumbers.setText("")
        }

        updateViewAllOtpWebButtonUi()
        refreshFk2faStartGateUi()
    }

    private fun getLatestBatchEmailsSnapshot(): List<String> {
        val fromMem = synchronized(latestBatchEmails) { latestBatchEmails.toList() }
        if (fromMem.isNotEmpty()) return fromMem
        val fromConfirmed = synchronized(stage2ConfirmedEmails) { stage2ConfirmedEmails.toList() }
        if (fromConfirmed.isNotEmpty()) return fromConfirmed
        val savedLatest = prefs.getString(KEY_LATEST_BATCH_EMAILS, "").orEmpty()
            .lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (savedLatest.isNotEmpty()) return savedLatest
        return prefs.getString(KEY_READY_EMAILS, "").orEmpty()
            .lines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun updateViewAllOtpWebButtonUi() {
        if (!::btnViewAllOtpWeb.isInitialized) return
        val count = getLatestBatchEmailsSnapshot().size
        btnViewAllOtpWeb.text = AppLanguageManager.trMeta("📥 View All OTP ($count)", "📥 সব OTP দেখুন ($count)")
    }

    private fun showViewAllOtpDialog() {
        val currentEmails = getLatestBatchEmailsSnapshot()
        if (currentEmails.isEmpty()) {
            Toast.makeText(
                this,
                AppLanguageManager.trMeta("⚠️ No created email in this batch!", "⚠️ এই ব্যাচে কোনো তৈরি হওয়া ইমেইল নেই!"),
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val sansFont = ResourcesCompat.getFont(this, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(this, R.font.jetbrains_mono)
        val d = resources.displayMetrics.density

        val dialogLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val titleView = TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "📥 View All OTP (${currentEmails.size} Batch Mails)",
                "📥 সব OTP দেখুন (${currentEmails.size} টি ইমেইল)"
            )
            textSize = 15f
            setTextColor(Color.parseColor("#38BDF8"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (4 * d).toInt() }
        }
        dialogLayout.addView(titleView)

        val subtitleView = TextView(this).apply {
            text = AppLanguageManager.trMeta(
                "All emails and received OTP / SMS in the latest batch (tap 🔄 Refresh for new OTPs):",
                "সর্বশেষ ব্যাচের সব ইমেইল ও আসা সমস্ত OTP / SMS (নতুন OTP এলে 🔄 Refresh দিন):"
            )
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
            typeface = sansFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        dialogLayout.addView(subtitleView)

        val scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (420 * d).toInt()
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

        val refreshEpoch = AtomicInteger(0)
        val loadAllOtps = {
            val epoch = refreshEpoch.incrementAndGet()
            container.removeAllViews()
            for ((idx, email) in currentEmails.withIndex()) {
                val emailCard = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.bg_input_surface)
                    setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = (10 * d).toInt() }
                }

                val headerRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = (6 * d).toInt() }
                }
                val maskedMail = HorizonPyAutoEngine.maskEmail(email)
                val emailHeader = TextView(this).apply {
                    text = "📧 [${idx + 1}] $maskedMail"
                    textSize = 12f
                    setTextColor(Color.parseColor("#E2E8F0"))
                    setTypeface(monoFont, Typeface.BOLD)
                    setTextIsSelectable(false)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                headerRow.addView(emailHeader)
                emailCard.addView(headerRow)

                val statusTv = TextView(this).apply {
                    text = AppLanguageManager.trMeta("⏳ Loading inbox & OTPs...", "⏳ ইনবক্স ও OTP লোড হচ্ছে...")
                    textSize = 11.5f
                    setTextColor(Color.parseColor("#FBBF24"))
                    typeface = sansFont
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                }
                emailCard.addView(statusTv)
                container.addView(emailCard)

                Thread {
                    val (parsedList, err) = MetaCreator.fetchAllParsedMessagesFromTempMail(this@HorizonMeta10Activity, email)
                    runOnUiThread {
                        if (isFinishing || isDestroyed || !dialog.isShowing || epoch != refreshEpoch.get()) {
                            return@runOnUiThread
                        }
                        if (parsedList == null) {
                            statusTv.text = AppLanguageManager.trMeta("❌ Error: $err", "❌ ত্রুটি: $err")
                            statusTv.setTextColor(Color.parseColor("#FDA4AF"))
                        } else if (parsedList.isEmpty()) {
                            statusTv.text = AppLanguageManager.trMeta(
                                "📭 Empty Inbox — No mail or OTP received yet",
                                "📭 কোনো মেইল বা OTP আসেনি (Empty Inbox)"
                            )
                            statusTv.setTextColor(Color.parseColor("#94A3B8"))
                        } else {
                            statusTv.visibility = View.GONE
                            for (msg in parsedList) {
                                val msgBox = LinearLayout(this@HorizonMeta10Activity).apply {
                                    orientation = LinearLayout.VERTICAL
                                    setBackgroundResource(R.drawable.bg_row_item)
                                    setPadding((8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
                                    layoutParams = LinearLayout.LayoutParams(
                                        LinearLayout.LayoutParams.MATCH_PARENT,
                                        LinearLayout.LayoutParams.WRAP_CONTENT
                                    ).apply { topMargin = (6 * d).toInt() }
                                }

                                val safeSubject = msg.subject.replace(email, maskedMail, ignoreCase = true)
                                val safeBody = msg.bodyText.replace(email, maskedMail, ignoreCase = true)
                                val subjTv = TextView(this@HorizonMeta10Activity).apply {
                                    text = "📌 $safeSubject"
                                    textSize = 11.5f
                                    setTextColor(Color.parseColor("#38BDF8"))
                                    setTypeface(sansFont, Typeface.BOLD)
                                }
                                msgBox.addView(subjTv)

                                if (msg.from.isNotEmpty()) {
                                    val fromTv = TextView(this@HorizonMeta10Activity).apply {
                                        text = "${AppLanguageManager.trMeta("From", "প্রেরক")}: ${msg.from}"
                                        textSize = 10f
                                        setTextColor(Color.parseColor("#94A3B8"))
                                        typeface = monoFont
                                    }
                                    msgBox.addView(fromTv)
                                }

                                if (msg.otpCodes.isNotEmpty()) {
                                    val primaryOtp = msg.otpCodes.first()
                                    val allOtpsTxt = msg.otpCodes.joinToString(" | ")
                                    val otpBtn = TextView(this@HorizonMeta10Activity).apply {
                                        text = AppLanguageManager.trMeta(
                                            "🔑 OTP: $allOtpsTxt  (Tap to Copy)",
                                            "🔑 OTP: $allOtpsTxt  (কপি করতে ট্যাপ করুন)"
                                        )
                                        textSize = 12.5f
                                        setTextColor(Color.parseColor("#34D399"))
                                        setBackgroundResource(R.drawable.bg_badge_green)
                                        setTypeface(monoFont, Typeface.BOLD)
                                        setPadding((8 * d).toInt(), (5 * d).toInt(), (8 * d).toInt(), (5 * d).toInt())
                                        isClickable = true
                                        isFocusable = true
                                        layoutParams = LinearLayout.LayoutParams(
                                            LinearLayout.LayoutParams.MATCH_PARENT,
                                            LinearLayout.LayoutParams.WRAP_CONTENT
                                        ).apply {
                                            topMargin = (4 * d).toInt()
                                            bottomMargin = (4 * d).toInt()
                                        }
                                        setOnClickListener {
                                            copyTextToClipboard(
                                                "HorizonBatchOtp",
                                                primaryOtp,
                                                AppLanguageManager.trMeta("✅ OTP Copied: $primaryOtp", "✅ OTP কপি হয়েছে: $primaryOtp")
                                            )
                                        }
                                    }
                                    msgBox.addView(otpBtn)
                                }

                                val bodyTv = TextView(this@HorizonMeta10Activity).apply {
                                    text = "💬 ${AppLanguageManager.trMeta("SMS", "মেসেজ")}: $safeBody"
                                    textSize = 11f
                                    setTextColor(Color.parseColor("#CBD5E1"))
                                    typeface = sansFont
                                    setTextIsSelectable(true)
                                    layoutParams = LinearLayout.LayoutParams(
                                        LinearLayout.LayoutParams.MATCH_PARENT,
                                        LinearLayout.LayoutParams.WRAP_CONTENT
                                    ).apply { topMargin = (3 * d).toInt() }
                                }
                                msgBox.addView(bodyTv)
                                emailCard.addView(msgBox)
                            }
                        }
                    }
                }.start()
            }
        }

        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (10 * d).toInt() }
        }
        val btnRefresh = Button(this).apply {
            text = AppLanguageManager.trMeta("🔄 Refresh All", "🔄 সব রিফ্রেশ")
            contentDescription = AppLanguageManager.trMeta("Refresh OTP inbox for all batch emails", "সব ইমেইলের OTP ইনবক্স রিফ্রেশ করুন")
            textSize = 12f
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
                loadAllOtps()
                Toast.makeText(
                    this@HorizonMeta10Activity,
                    AppLanguageManager.trMeta("🔄 Checking for new OTP...", "🔄 নতুন OTP চেক করা হচ্ছে..."),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        val btnClose = Button(this).apply {
            text = AppLanguageManager.trMeta("❌ Close", "❌ বন্ধ")
            contentDescription = AppLanguageManager.trMeta("Close OTP viewer", "OTP ভিউয়ার বন্ধ করুন")
            textSize = 12f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_btn_rose_soft)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            minimumHeight = (48 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(0, (48 * d).toInt(), 1f)
            setOnClickListener { dialog.dismiss() }
        }
        bottomRow.addView(btnRefresh)
        bottomRow.addView(btnClose)
        dialogLayout.addView(bottomRow)

        dialog.show()
        loadAllOtps()
    }
}
