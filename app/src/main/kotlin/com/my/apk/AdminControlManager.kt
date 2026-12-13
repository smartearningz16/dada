package com.my.apk

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.Keep
import androidx.core.app.NotificationCompat
import androidx.core.content.res.ResourcesCompat
import com.google.android.gms.tasks.Tasks
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Source
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object AdminControlManager {

    const val WORK_FACEBOOK = "facebook"
    const val WORK_FB_OLD = "fb_old"
    const val WORK_FB_NEW = "fb_new"
    const val WORK_META = "meta"
    const val WORK_INSTAGRAM = "instagram"
    const val WORK_META_AI = "meta_ai"
    const val WORK_META_CREATOR = "meta_creator"
    const val WORK_META_AI_PAID = "meta_ai_paid"
    const val WORK_NUMBER_META_V165 = "number_meta_v165"
    const val WORK_META_CREATE_7 = "meta_create_7"
    const val WORK_IG_CREATE_8 = "ig_create_8"
    const val WORK_META_CREATE_X68 = "meta_create_x68"
    const val WORK_HORIZON_META_10 = "horizon_meta_10"
    const val WORK_AI_CHAT = "ai_chat"
    const val WORK_META_IG_ANY = "meta_ig_any"

    const val ADMIN_TELEGRAM_ID = "@Arafat_bhai09"
    val TELEGRAM_CHANNEL_URL: String get() = SecureApiVault.telegramChannelUrl()

    private const val COLLECTION_CONFIG = "app_config"
    private const val DOC_CONTROL = "control"
    private const val DOC_NOTICE = "notice"
    private const val DOC_HORIZON_CONFIG = "horizon_config"
    private const val COLLECTION_USERS = "users"
    private const val COLLECTION_META_PAID_APPROVALS = "meta_paid_approvals"
    private const val COLLECTION_META_PAID_TRIALS = "meta_paid_trials"
    private const val COLLECTION_V165_APPROVALS = "number_meta_v165_approvals"
    private const val COLLECTION_HORIZON_APPROVALS = "horizon_suite_approvals"

    const val META_PAID_FREE_TRIAL_LIMIT = 30

    private val EMAIL_DOC_REGEX = Regex("^[a-z0-9._%+\\-]+@[a-z0-9.\\-]+\\.[a-z]{2,}$")
    private const val LIFETIME_EXPIRES_MS = 4102444800000L // 2100-01-01T00:00:00Z

    const val UNIT_MIN = "MIN"
    const val UNIT_HOUR = "HOUR"
    const val UNIT_DAY = "DAY"
    const val UNIT_LIFETIME = "LIFETIME"

    private const val PREFS_NAME = "smart_earning_z_admin_ctl_v2"
    private const val KEY_APP_ENABLED = "app_enabled"
    private const val KEY_APP_OFF_TITLE = "app_off_title"
    private const val KEY_APP_OFF_MSG = "app_off_msg"
    private const val KEY_ALL_WORKS_ENABLED = "all_works_enabled"
    private const val KEY_WORK_FB_ENABLED = "work_fb_enabled"
    private const val KEY_WORK_FB_OLD_ENABLED = "work_fb_old_enabled"
    private const val KEY_WORK_FB_NEW_ENABLED = "work_fb_new_enabled"
    private const val KEY_WORK_META_ENABLED = "work_meta_enabled"
    private const val KEY_WORK_IG_ENABLED = "work_ig_enabled"
    private const val KEY_WORK_META_AI_ENABLED = "work_meta_ai_enabled"
    private const val KEY_WORK_META_CREATOR_ENABLED = "work_meta_creator_enabled"
    private const val KEY_WORK_META_AI_PAID_ENABLED = "work_meta_ai_paid_enabled"
    private const val KEY_WORK_NUMBER_META_V165_ENABLED = "work_number_meta_v165_enabled"
    private const val KEY_WORK_META_CREATE_7_ENABLED = "work_meta_create_7_enabled"
    private const val KEY_WORK_IG_CREATE_8_ENABLED = "work_ig_create_8_enabled"
    private const val KEY_WORK_META_CREATE_X68_ENABLED = "work_meta_create_x68_enabled"
    private const val KEY_WORK_HORIZON_META_10_ENABLED = "work_horizon_meta_10_enabled"
    private const val KEY_WORK_AI_CHAT_ENABLED = "work_ai_chat_enabled"
    private const val KEY_WORK_OFF_MSG = "work_off_msg"
    private const val KEY_MIN_APP_VERSION = "min_app_version"
    private const val KEY_UPDATE_MESSAGE = "update_message"
    private const val KEY_UPDATE_URL = "update_url"
    private const val KEY_HORIZON_PROXY_ENABLED = "horizon_proxy_enabled"
    private const val KEY_HORIZON_PROXY_HOST = "horizon_proxy_host"
    private const val KEY_HORIZON_PROXY_PORT = "horizon_proxy_port"
    private const val KEY_HORIZON_PROXY_USER = "horizon_proxy_user"
    private const val KEY_HORIZON_PROXY_PASS = "horizon_proxy_pass"
    private const val KEY_LAST_NOTICE_ID = "last_delivered_notice_id"
    private const val KEY_SEEN_NOTICE_IDS = "seen_notice_ids_csv"

    const val DEFAULT_MIN_APP_VERSION = "1.0"
    const val DEFAULT_UPDATE_MESSAGE = "অ্যাপের নতুন ভার্সন এসেছে! কাজ চালিয়ে যেতে অনুগ্রহ করে নতুন APK ডাউনলোড করে ইনস্টল করুন।"

    private const val NOTICE_CHANNEL_ID = "smart_earning_z_admin_notices"
    private const val NOTICE_CHANNEL_NAME = "Admin Notices & Updates"

    @Keep
    data class ControlState(
        val appEnabled: Boolean = true,
        val appOffTitle: String = "APP TEMPORARILY OFF",
        val appOffMessage: String = "অ্যাডমিন সাময়িকভাবে অ্যাপটি বন্ধ রেখেছেন। চালু হলে অটোমেটিক খুলে যাবে।",
        val allWorksEnabled: Boolean = true,
        val workFacebookEnabled: Boolean = true,
        val workFbOldEnabled: Boolean = true,
        val workFbNewEnabled: Boolean = true,
        val workMetaEnabled: Boolean = true,
        val workInstagramEnabled: Boolean = true,
        val workMetaAiEnabled: Boolean = true,
        val workMetaCreatorEnabled: Boolean = true,
        val workMetaAiPaidEnabled: Boolean = true,
        val workNumberMetaV165Enabled: Boolean = true,
        val workMetaCreate7Enabled: Boolean = true,
        val workIgCreate8Enabled: Boolean = true,
        val workMetaCreateX68Enabled: Boolean = true,
        val workHorizonMeta10Enabled: Boolean = true,
        val workAiChatEnabled: Boolean = true,
        val workOffMessage: String = "এই কাজটি বর্তমানে অ্যাডমিন বন্ধ রেখেছেন।",
        val minAppVersion: String = DEFAULT_MIN_APP_VERSION,
        val updateMessage: String = DEFAULT_UPDATE_MESSAGE,
        val updateUrl: String = "",
        val horizonProxyEnabled: Boolean = false,
        val horizonProxyHost: String = "",
        val horizonProxyPort: Int = 0,
        val horizonProxyUser: String = "",
        val horizonProxyPass: String = "",
        val updatedAt: Long = 0L
    ) {
        fun getHorizonProxyConfig(): NewFacebookEngine.ProxyConfig? {
            if (BuildConfig.APP_EDITION == "META") return null
            if (!horizonProxyEnabled) return null
            val raw = horizonProxyHost.trim()
            if (raw.isEmpty()) return null

            val lower = raw.lowercase(Locale.US)
            val detectedScheme = when {
                lower.startsWith("socks5h://") ||
                    lower.startsWith("socks5://") ||
                    lower.startsWith("socks4://") ||
                    lower.startsWith("socks://") -> NewFacebookEngine.ProxyScheme.SOCKS
                lower.startsWith("http://") || lower.startsWith("https://") ->
                    NewFacebookEngine.ProxyScheme.HTTP
                else -> NewFacebookEngine.ProxyScheme.AUTO
            }

            var stripped = raw
                .replace(Regex("^(?:https?|socks5h?|socks4|socks)://", RegexOption.IGNORE_CASE), "")
                .substringBefore("/")
                .substringBefore("?")
                .trim()

            var parsedUser = horizonProxyUser.trim()
            var parsedPass = horizonProxyPass
            var parsedPort = horizonProxyPort

            if (stripped.contains("@")) {
                val authPart = stripped.substringBeforeLast("@")
                stripped = stripped.substringAfterLast("@").trim()
                val colon = authPart.indexOf(':')
                if (colon > 0) {
                    if (parsedUser.isEmpty()) parsedUser = authPart.substring(0, colon).trim()
                    if (parsedPass.isEmpty()) parsedPass = authPart.substring(colon + 1)
                } else if (parsedUser.isEmpty()) {
                    parsedUser = authPart.trim()
                }
            }

            if (!stripped.startsWith("[")) {
                val segs = stripped.split(":")
                if (segs.size == 2) {
                    val maybePort = segs[1].trim().toIntOrNull()
                    if (maybePort != null && maybePort in 1..65535) {
                        stripped = segs[0].trim()
                        if (parsedPort !in 1..65535) parsedPort = maybePort
                    }
                } else if (segs.size == 4) {
                    val maybePort = segs[1].trim().toIntOrNull()
                    if (maybePort != null && maybePort in 1..65535) {
                        stripped = segs[0].trim()
                        if (parsedPort !in 1..65535) parsedPort = maybePort
                        if (parsedUser.isEmpty()) parsedUser = segs[2].trim()
                        if (parsedPass.isEmpty()) parsedPass = segs[3]
                    }
                }
            } else {
                val closeIdx = stripped.indexOf(']')
                if (closeIdx > 0) {
                    val hostInner = stripped.substring(1, closeIdx).trim()
                    val rest = stripped.substring(closeIdx + 1).trim()
                    if (rest.startsWith(":")) {
                        val maybePort = rest.substring(1).toIntOrNull()
                        if (maybePort != null && maybePort in 1..65535 && parsedPort !in 1..65535) {
                            parsedPort = maybePort
                        }
                    }
                    stripped = hostInner
                }
            }

            if (stripped.isEmpty() || parsedPort !in 1..65535) {
                return null
            }
            return NewFacebookEngine.ProxyConfig(
                host = stripped,
                port = parsedPort,
                user = parsedUser,
                pass = parsedPass,
                scheme = detectedScheme
            )
        }

        fun isWorkAllowed(workKey: String): Boolean {
            if (!appEnabled || !allWorksEnabled) return false
            return when (workKey) {
                WORK_FACEBOOK -> workFacebookEnabled && (workFbOldEnabled || workFbNewEnabled)
                WORK_FB_OLD -> workFacebookEnabled && workFbOldEnabled
                WORK_FB_NEW -> workFacebookEnabled && workFbNewEnabled
                WORK_META -> workMetaEnabled
                WORK_INSTAGRAM -> workInstagramEnabled
                WORK_META_AI -> workMetaAiEnabled
                WORK_META_CREATOR -> workMetaCreatorEnabled
                WORK_META_AI_PAID -> workMetaAiPaidEnabled
                WORK_NUMBER_META_V165 -> workNumberMetaV165Enabled
                WORK_META_CREATE_7 -> workMetaCreate7Enabled
                WORK_IG_CREATE_8 -> workIgCreate8Enabled
                WORK_META_CREATE_X68 -> workMetaCreateX68Enabled
                WORK_HORIZON_META_10 -> workHorizonMeta10Enabled
                WORK_AI_CHAT -> workAiChatEnabled
                WORK_META_IG_ANY ->
                    workMetaEnabled || workInstagramEnabled || workMetaAiEnabled ||
                        workMetaCreatorEnabled || workMetaAiPaidEnabled ||
                        workNumberMetaV165Enabled || workMetaCreate7Enabled ||
                        workIgCreate8Enabled || workMetaCreateX68Enabled
                else -> true
            }
        }
    }

    @Keep
    data class NoticeData(
        val noticeId: String = "",
        val title: String = "",
        val body: String = "",
        val link: String = "",
        val active: Boolean = false,
        val sentAt: Long = 0L
    )

    @Keep
    @IgnoreExtraProperties
    data class UserRecord(
        val uid: String = "",
        val displayName: String = "",
        val email: String = "",
        val appVersion: String = BuildConfig.VERSION_NAME,
        val deviceId: String = "",
        val boundDeviceId: String = "",
        val banned: Boolean = false,
        val banReason: String = "",
        val lastSeenAt: Long = 0L
    )

    @Keep
    @IgnoreExtraProperties
    data class DeviceLockState(
        val isLoaded: Boolean = false,
        val isAuthorized: Boolean = false,
        val isBanned: Boolean = false,
        val banReason: String = "",
        val boundDeviceId: String = "",
        val currentDeviceId: String = "",
        val bannedDeviceId: String = "",
        val errorMessage: String? = null
    )

    @Keep
    @IgnoreExtraProperties
    data class MetaPaidApprovalRecord(
        val email: String = "",
        val userName: String = "",
        val durationValue: Int = 0,
        val durationUnit: String = UNIT_HOUR,
        val isLifetime: Boolean = false,
        val accountLimit: Int = 0,
        val accountsUsed: Int = 0,
        val approvedAtMs: Long = 0L,
        val expiresAtMs: Long = 0L,
        val active: Boolean = false,
        val dailyLimit: Int = 0,
        val dailyUsed: Int = 0,
        val dailyDateKey: String = ""
    ) {
        fun isTimeValid(nowMs: Long = currentTrustedTimeMs()): Boolean {
            return active && email.isNotBlank() && (isLifetime || expiresAtMs > nowMs)
        }

        fun remainingAccounts(): Int = (accountLimit - accountsUsed).coerceAtLeast(0)

        fun isValidToRun(nowMs: Long = currentTrustedTimeMs()): Boolean {
            return isTimeValid(nowMs) && remainingAccounts() > 0
        }

        fun effectiveDailyUsed(todayBdKey: String = currentBdDateKey()): Int {
            return if (dailyDateKey == todayBdKey) dailyUsed.coerceAtLeast(0) else 0
        }

        fun remainingTotalAccounts(): Int {
            return if (accountLimit <= 0) Int.MAX_VALUE else (accountLimit - accountsUsed).coerceAtLeast(0)
        }

        fun remainingDailyAccounts(todayBdKey: String = currentBdDateKey()): Int {
            return if (dailyLimit <= 0) Int.MAX_VALUE else (dailyLimit - effectiveDailyUsed(todayBdKey)).coerceAtLeast(0)
        }

        fun remainingEffectiveQuota(todayBdKey: String = currentBdDateKey()): Int {
            return minOf(remainingTotalAccounts(), remainingDailyAccounts(todayBdKey))
        }

        fun isHorizonValidToRun(
            nowMs: Long = currentTrustedTimeMs(),
            todayBdKey: String = currentBdDateKey(nowMs)
        ): Boolean {
            return isTimeValid(nowMs) &&
                remainingTotalAccounts() > 0 &&
                remainingDailyAccounts(todayBdKey) > 0
        }

        fun horizonLockReasonBangla(
            nowMs: Long = currentTrustedTimeMs(),
            todayBdKey: String = currentBdDateKey(nowMs)
        ): String {
            if (email.isBlank()) {
                return AppLanguageManager.trSys(
                    "Admin approval not found.",
                    "Admin Approval পাওয়া যায়নি।"
                )
            }
            if (!active) {
                return AppLanguageManager.trSys(
                    "Admin has temporarily paused your approval.",
                    "অ্যাডমিন আপনার Approval সাময়িকভাবে বন্ধ (Paused) রেখেছেন।"
                )
            }
            if (!isLifetime && expiresAtMs <= nowMs) {
                return AppLanguageManager.trSys(
                    "Your approval has expired! Contact Admin to renew.",
                    "আপনার মেয়াদ শেষ (Expired) হয়ে গেছে! অ্যাডমিনের কাছ থেকে রিনিউ করে নিন।"
                )
            }
            if (accountLimit > 0 && accountsUsed >= accountLimit) {
                return AppLanguageManager.trSys(
                    "Your total account limit ($accountsUsed/$accountLimit) has been reached!",
                    "আপনার মোট একাউন্ট লিমিট ($accountsUsed/$accountLimit) পূর্ণ হয়ে গেছে!"
                )
            }
            val usedToday = effectiveDailyUsed(todayBdKey)
            if (dailyLimit > 0 && usedToday >= dailyLimit) {
                return AppLanguageManager.trSys(
                    "Today's daily limit ($usedToday/$dailyLimit) reached! Auto-unlocks after 12:00 AM.",
                    "আজকের ডেইলি লিমিট ($usedToday/$dailyLimit) শেষ! রাত ১২:০০ টার পর অটোমেটিক আনলক হবে।"
                )
            }
            return ""
        }

        fun horizonSummaryLine(
            nowMs: Long = currentTrustedTimeMs(),
            todayBdKey: String = currentBdDateKey(nowMs)
        ): String {
            val timePart = remainingTimeLabel(nowMs)
            val dailyPart = if (dailyLimit > 0) {
                AppLanguageManager.trMeta(
                    "Today ${effectiveDailyUsed(todayBdKey)}/$dailyLimit",
                    "আজ ${effectiveDailyUsed(todayBdKey)}/$dailyLimit"
                )
            } else {
                AppLanguageManager.trMeta("Daily: ∞", "ডেইলি: ∞")
            }
            val totalPart = if (accountLimit > 0) {
                AppLanguageManager.trMeta(
                    "Total $accountsUsed/$accountLimit",
                    "মোট $accountsUsed/$accountLimit"
                )
            } else {
                AppLanguageManager.trMeta(
                    "Total $accountsUsed/∞",
                    "মোট $accountsUsed/∞"
                )
            }
            return "$timePart • $dailyPart • $totalPart"
        }

        fun remainingTimeLabel(nowMs: Long = currentTrustedTimeMs()): String {
            if (!active) return AppLanguageManager.trMeta("⏸️ Paused", "⏸️ পজড")
            if (isLifetime) return AppLanguageManager.trMeta("♾️ Lifetime", "♾️ লাইফটাইম")
            val rem = expiresAtMs - nowMs
            if (rem <= 0L) return AppLanguageManager.trMeta("⌛ Expired", "⌛ মেয়াদ শেষ")
            val totalMinutes = (rem / 60_000L).coerceAtLeast(1L)
            val days = totalMinutes / 1440L
            val hrs = (totalMinutes % 1440L) / 60L
            val mins = totalMinutes % 60L
            return when {
                days > 0 -> "⏳ ${days}d ${hrs}h"
                hrs > 0 -> "⏳ ${hrs}h ${mins}m"
                else -> "⏳ ${mins}m"
            }
        }

        fun grantedDurationLabel(): String {
            return when (durationUnit) {
                UNIT_LIFETIME -> AppLanguageManager.trMeta("Lifetime", "লাইফটাইম")
                UNIT_DAY -> "${durationValue}d"
                UNIT_HOUR -> "${durationValue}h"
                UNIT_MIN -> "${durationValue}m"
                else -> "${durationValue}h"
            }
        }
    }

    @Keep
    @IgnoreExtraProperties
    data class MetaPaidTrialRecord(
        val email: String = "",
        val trialLimit: Int = META_PAID_FREE_TRIAL_LIMIT,
        val trialUsed: Int = 0,
        val createdAtMs: Long = 0L,
        val updatedAtMs: Long = 0L
    ) {
        fun remainingTrialAccounts(): Int = (trialLimit - trialUsed).coerceIn(0, META_PAID_FREE_TRIAL_LIMIT)
        fun isExhausted(): Boolean = remainingTrialAccounts() <= 0
    }

    @Keep
    @IgnoreExtraProperties
    data class V165ApprovalRecord(
        val email: String = "",
        val userName: String = "",
        val durationValue: Int = 0,
        val durationUnit: String = UNIT_HOUR,
        val isLifetime: Boolean = false,
        val accountLimit: Int = 0,
        val accountsUsed: Int = 0,
        val approvedAtMs: Long = 0L,
        val expiresAtMs: Long = 0L,
        val active: Boolean = false
    ) {
        fun isTimeValid(nowMs: Long = currentTrustedTimeMs()): Boolean {
            return active && email.isNotBlank() && (isLifetime || expiresAtMs > nowMs)
        }

        fun remainingAccounts(): Int = (accountLimit - accountsUsed).coerceAtLeast(0)

        fun isValidToRun(nowMs: Long = currentTrustedTimeMs()): Boolean {
            return isTimeValid(nowMs) && remainingAccounts() > 0
        }

        fun remainingTimeLabel(nowMs: Long = currentTrustedTimeMs()): String {
            if (!active) return AppLanguageManager.trMeta("⏸️ Stopped", "⏸️ বন্ধ")
            if (isLifetime) return AppLanguageManager.trMeta("♾️ Lifetime", "♾️ লাইফটাইম")
            val rem = expiresAtMs - nowMs
            if (rem <= 0L) return AppLanguageManager.trMeta("⌛ Expired", "⌛ মেয়াদ শেষ")
            val totalMinutes = (rem / 60_000L).coerceAtLeast(1L)
            val days = totalMinutes / 1440L
            val hrs = (totalMinutes % 1440L) / 60L
            val mins = totalMinutes % 60L
            return when {
                days > 0 -> "${days}d ${hrs}h"
                hrs > 0 -> "${hrs}h ${mins}m"
                else -> "${mins}m"
            }
        }

        fun grantedDurationLabel(): String {
            return when (durationUnit) {
                UNIT_LIFETIME -> AppLanguageManager.trMeta("Lifetime", "লাইফটাইম")
                UNIT_DAY -> "${durationValue}d"
                UNIT_HOUR -> "${durationValue}h"
                UNIT_MIN -> "${durationValue}m"
                else -> "${durationValue}h"
            }
        }
    }

    class GuardHandle internal constructor(
        private val listener: (ControlState) -> Unit,
        private val cleanup: () -> Unit
    ) {
        fun detach() {
            removeListener(listener)
            cleanup()
        }
    }

    fun isMetaIgWorkKey(workKey: String?): Boolean {
        return when (workKey) {
            WORK_META_IG_ANY,
            WORK_META,
            WORK_INSTAGRAM,
            WORK_META_AI,
            WORK_META_CREATOR,
            WORK_META_AI_PAID,
            WORK_NUMBER_META_V165,
            WORK_META_CREATE_7,
            WORK_IG_CREATE_8,
            WORK_META_CREATE_X68 -> true
            else -> false
        }
    }

    fun isHorizonSuiteWorkKey(workKey: String?): Boolean {
        return workKey == WORK_HORIZON_META_10
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<(ControlState) -> Unit>()
    private val paidApprovalListeners = CopyOnWriteArrayList<(MetaPaidApprovalRecord?) -> Unit>()
    private val horizonApprovalListeners = CopyOnWriteArrayList<(MetaPaidApprovalRecord?) -> Unit>()
    private val v165ApprovalListeners = CopyOnWriteArrayList<(V165ApprovalRecord?) -> Unit>()
    private val deviceLockListeners = CopyOnWriteArrayList<(DeviceLockState) -> Unit>()
    private val firestoreErrorListeners = CopyOnWriteArrayList<(String?) -> Unit>()
    private val initialized = AtomicBoolean(false)
    private val syncLock = Any()
    private val banWriteInFlight = AtomicBoolean(false)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var firestoreDb: FirebaseFirestore? = null

    private var controlRegistration: ListenerRegistration? = null
    private var noticeRegistration: ListenerRegistration? = null
    private var userSessionRegistration: ListenerRegistration? = null
    private var paidApprovalRegistration: ListenerRegistration? = null
    private var horizonApprovalRegistration: ListenerRegistration? = null
    private var paidTrialRegistration: ListenerRegistration? = null
    private var v165ApprovalRegistration: ListenerRegistration? = null
    private var activeListeningUid: String? = null
    private var activeListeningEmail: String? = null
    private var syncedSessionUid: String? = null

    @Volatile
    private var serverClockAnchorMs: Long = 0L

    @Volatile
    private var elapsedAtAnchorMs: Long = 0L

    private val authStateListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        val ctx = appContext ?: return@AuthStateListener
        val user = firebaseAuth.currentUser
        if (user != null && user.uid.isNotBlank()) {
            startFirestoreListeners(ctx, user)
        } else {
            stopFirestoreListeners()
        }
    }

    @Volatile
    var currentState: ControlState = ControlState()
        private set

    @Volatile
    var currentDeviceId: String = ""
        private set

    @Volatile
    var currentMetaPaidApproval: MetaPaidApprovalRecord? = null
        private set

    @Volatile
    var isMetaIgApprovalLoaded: Boolean = false
        private set

    class HorizonQuotaExhaustedException(message: String) : IllegalStateException(message)

    private val horizonQuotaExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()

    @Volatile
    var currentHorizonApproval: MetaPaidApprovalRecord? = null
        private set

    @Volatile
    var isHorizonApprovalLoaded: Boolean = false
        private set

    @Volatile
    private var hasHorizonServerSnapshot: Boolean = false

    @Volatile
    var currentDeviceLockState: DeviceLockState = DeviceLockState()
        private set

    @Volatile
    var currentMetaPaidTrial: MetaPaidTrialRecord? = null
        private set

    @Volatile
    var isMetaPaidTrialLoaded: Boolean = false
        private set

    @Volatile
    var currentV165Approval: V165ApprovalRecord? = null
        private set

    private val listenerErrors = java.util.concurrent.ConcurrentHashMap<String, String>()

    @Volatile
    var lastFirestoreError: String? = null
        private set

    fun normalizeEmailKey(rawEmail: String?): String {
        return rawEmail?.trim()?.lowercase(Locale.US).orEmpty()
    }

    fun isValidEmailKey(emailLower: String): Boolean {
        return emailLower.length in 5..254 && EMAIL_DOC_REGEX.matches(emailLower)
    }

    fun formatFirestoreErrorMessage(err: Throwable): String {
        val code = (err as? com.google.firebase.firestore.FirebaseFirestoreException)?.code
        return when (code) {
            com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                AppLanguageManager.trSys(
                    "Firestore Permission Denied: Please publish the updated firestore.rules in Firebase Console.",
                    "Firestore Permission Denied: Firebase Console → Firestore → Rules-এ আপডেটেড firestore.rules Publish করুন।"
                )
            com.google.firebase.firestore.FirebaseFirestoreException.Code.NOT_FOUND,
            com.google.firebase.firestore.FirebaseFirestoreException.Code.FAILED_PRECONDITION ->
                AppLanguageManager.trSys(
                    "Firestore Database not found: Please enable Firestore Database in Firebase Console.",
                    "Firestore Database পাওয়া যায়নি: Firebase Console-এ Firestore Database Enable করুন।"
                )
            com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE ->
                AppLanguageManager.trSys(
                    "Cannot reach Firestore server (please check your internet connection).",
                    "Firestore সার্ভারে সংযোগ পাওয়া যাচ্ছে না (ইন্টারনেট চেক করুন)।"
                )
            else -> err.localizedMessage ?: err.toString()
        }
    }

    private fun setListenerError(sourceKey: String, err: Throwable?) {
        if (err == null) {
            listenerErrors.remove(sourceKey)
        } else {
            listenerErrors[sourceKey] = formatFirestoreErrorMessage(err)
        }
        val next = listenerErrors.values.firstOrNull()
        if (lastFirestoreError != next) {
            lastFirestoreError = next
            mainHandler.post {
                for (l in firestoreErrorListeners) {
                    try { l(next) } catch (_: Exception) {}
                }
            }
        }
    }

    private fun clearAllListenerErrors() {
        listenerErrors.clear()
        if (lastFirestoreError != null) {
            lastFirestoreError = null
            mainHandler.post {
                for (l in firestoreErrorListeners) {
                    try { l(null) } catch (_: Exception) {}
                }
            }
        }
    }

    private fun updateServerClockAnchor(serverTimeMs: Long) {
        if (serverTimeMs <= 0L) return
        if (serverTimeMs > currentTrustedTimeMs()) {
            serverClockAnchorMs = serverTimeMs
            elapsedAtAnchorMs = SystemClock.elapsedRealtime()
        }
    }

    fun currentTrustedTimeMs(): Long {
        val sysNow = System.currentTimeMillis()
        val anchor = serverClockAnchorMs
        if (anchor > 0L) {
            val delta = (SystemClock.elapsedRealtime() - elapsedAtAnchorMs).coerceAtLeast(0L)
            return maxOf(anchor + delta, sysNow)
        }
        return sysNow
    }

    fun currentBdDateKey(nowMs: Long = currentTrustedTimeMs()): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Dhaka")
        }
        return fmt.format(Date(nowMs))
    }

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (BuildConfig.APP_EDITION == "META_IG") {
            initialized.set(true)
            return
        }
        ensureFirebaseInitialized(ctx)
        getDatabase(ctx)
        if (initialized.compareAndSet(false, true)) {
            loadCachedState(ctx)
            ensureNoticeChannel(ctx)
            Firebase.auth.addAuthStateListener(authStateListener)
            val currentUser = Firebase.auth.currentUser
            if (currentUser != null && currentUser.uid.isNotBlank()) {
                startFirestoreListeners(ctx, currentUser)
            }
        }
    }

    // In-app Admin Panel has been removed; admin actions are managed exclusively via external HTML Admin Panel.
    fun isCurrentUserAdmin(): Boolean = false

    fun getDatabase(context: Context): FirebaseFirestore {
        ensureFirebaseInitialized(context)
        return firestoreDb ?: run {
            val dbId = context.applicationContext.getString(R.string.firestore_database_id).trim()
            if (dbId.isEmpty() || dbId == "(default)") {
                FirebaseFirestore.getInstance()
            } else {
                FirebaseFirestore.getInstance(dbId)
            }
        }.also { firestoreDb = it }
    }

    private fun startFirestoreListeners(context: Context, user: FirebaseUser) {
        val uid = user.uid
        if (uid.isBlank()) return
        val emailKey = normalizeEmailKey(user.email)
        val canListenPaidApproval = user.isEmailVerified && isValidEmailKey(emailKey)
        val db = getDatabase(context)

        val myDevId = DeviceIdHelper.getDeviceIdForUser(context, uid)
        currentDeviceId = myDevId

        synchronized(syncLock) {
            val alreadyListening =
                activeListeningUid == uid &&
                controlRegistration != null &&
                noticeRegistration != null &&
                userSessionRegistration != null &&
                (!canListenPaidApproval || (
                    activeListeningEmail == emailKey &&
                        paidApprovalRegistration != null &&
                        horizonApprovalRegistration != null &&
                        paidTrialRegistration != null &&
                        v165ApprovalRegistration != null
                    ))
            if (alreadyListening) {
                return
            }
            stopFirestoreListenersLocked()
            activeListeningUid = uid
            currentDeviceId = myDevId
            updateDeviceLockState(
                DeviceLockState(
                    isLoaded = false,
                    isAuthorized = false,
                    isBanned = false,
                    currentDeviceId = myDevId
                )
            )

            val controlPath = "$COLLECTION_CONFIG/$DOC_CONTROL"
            controlRegistration = db.collection(COLLECTION_CONFIG).document(DOC_CONTROL)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        if (Firebase.auth.currentUser?.uid == uid) {
                            handleFirestoreError(error, OperationType.GET, controlPath)
                            setListenerError("control", error)
                        }
                        return@addSnapshotListener
                    }
                    setListenerError("control", null)
                    if (snapshot != null && snapshot.exists()) {
                        applyControlSnapshot(context, snapshot)
                    }
                }

            val noticePath = "$COLLECTION_CONFIG/$DOC_NOTICE"
            noticeRegistration = db.collection(COLLECTION_CONFIG).document(DOC_NOTICE)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        if (Firebase.auth.currentUser?.uid == uid) {
                            handleFirestoreError(error, OperationType.GET, noticePath)
                            setListenerError("notice", error)
                        }
                        return@addSnapshotListener
                    }
                    setListenerError("notice", null)
                    if (snapshot != null && snapshot.exists()) {
                        applyNoticeSnapshot(context, snapshot)
                    }
                }

            val userPath = "$COLLECTION_USERS/$uid"
            userSessionRegistration = db.collection(COLLECTION_USERS)
                .document(uid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        if (Firebase.auth.currentUser?.uid == uid) {
                            handleFirestoreError(error, OperationType.GET, userPath)
                        }
                        return@addSnapshotListener
                    }
                    if (Firebase.auth.currentUser?.uid == uid && snapshot != null && !snapshot.metadata.isFromCache) {
                        evaluateUserDeviceSnapshot(context, db, user, myDevId, snapshot, allowCreateIfMissing = false)
                    }
                }

            if (canListenPaidApproval) {
                activeListeningEmail = emailKey
                val paidPath = "$COLLECTION_META_PAID_APPROVALS/$emailKey"
                paidApprovalRegistration = db.collection(COLLECTION_META_PAID_APPROVALS)
                    .document(emailKey)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null) {
                            if (Firebase.auth.currentUser?.uid == uid) {
                                handleFirestoreError(error, OperationType.GET, paidPath)
                                currentMetaPaidApproval = null
                                isMetaIgApprovalLoaded = true
                                notifyPaidApprovalListeners(null)
                            }
                            return@addSnapshotListener
                        }
                        applyPaidApprovalSnapshot(snapshot)
                    }

                val horizonPath = "$COLLECTION_HORIZON_APPROVALS/$emailKey"
                horizonApprovalRegistration = db.collection(COLLECTION_HORIZON_APPROVALS)
                    .document(emailKey)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null) {
                            if (Firebase.auth.currentUser?.uid == uid) {
                                handleFirestoreError(error, OperationType.GET, horizonPath)
                                currentHorizonApproval = null
                                isHorizonApprovalLoaded = true
                                notifyHorizonApprovalListeners(null)
                            }
                            return@addSnapshotListener
                        }
                        applyHorizonApprovalSnapshot(snapshot)
                    }

                val trialPath = "$COLLECTION_META_PAID_TRIALS/$emailKey"
                paidTrialRegistration = db.collection(COLLECTION_META_PAID_TRIALS)
                    .document(emailKey)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null) {
                            if (Firebase.auth.currentUser?.uid == uid) {
                                handleFirestoreError(error, OperationType.GET, trialPath)
                            }
                            return@addSnapshotListener
                        }
                        applyPaidTrialSnapshot(snapshot)
                    }

                val v165Path = "$COLLECTION_V165_APPROVALS/$emailKey"
                v165ApprovalRegistration = db.collection(COLLECTION_V165_APPROVALS)
                    .document(emailKey)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null) {
                            if (Firebase.auth.currentUser?.uid == uid) {
                                handleFirestoreError(error, OperationType.GET, v165Path)
                            }
                            return@addSnapshotListener
                        }
                        applyV165ApprovalSnapshot(snapshot)
                    }
            } else {
                activeListeningEmail = null
                currentMetaPaidApproval = null
                isMetaIgApprovalLoaded = false
                currentHorizonApproval = null
                isHorizonApprovalLoaded = false
                hasHorizonServerSnapshot = false
                currentMetaPaidTrial = null
                isMetaPaidTrialLoaded = false
                currentV165Approval = null
                notifyPaidApprovalListeners(null)
                notifyHorizonApprovalListeners(null)
                notifyV165ApprovalListeners(null)
            }

            if (syncedSessionUid != uid) {
                syncUserSession(context, db, user, myDevId)
            }
        }
    }

    fun syncCurrentUserNow(context: Context) {
        if (BuildConfig.APP_EDITION == "META_IG") return
        val ctx = context.applicationContext
        appContext = ctx
        val user = Firebase.auth.currentUser ?: return
        val uid = user.uid
        if (uid.isBlank()) return
        val db = getDatabase(ctx)
        val myDevId = DeviceIdHelper.getDeviceIdForUser(ctx, uid)
        currentDeviceId = myDevId
        syncedSessionUid = null
        syncUserSession(ctx, db, user, myDevId)
    }

    fun restartFirestoreListeners(context: Context) {
        if (BuildConfig.APP_EDITION == "META_IG") return
        val ctx = context.applicationContext
        appContext = ctx
        val user = Firebase.auth.currentUser
        synchronized(syncLock) {
            stopFirestoreListenersLocked()
            if (user != null && user.uid.isNotBlank()) {
                startFirestoreListeners(ctx, user)
            }
        }
        notifyListeners(currentState)
    }

    fun stopFirestoreListeners() {
        synchronized(syncLock) {
            stopFirestoreListenersLocked()
        }
    }

    private fun stopFirestoreListenersLocked() {
        controlRegistration?.remove()
        controlRegistration = null
        noticeRegistration?.remove()
        noticeRegistration = null
        userSessionRegistration?.remove()
        userSessionRegistration = null
        paidApprovalRegistration?.remove()
        paidApprovalRegistration = null
        horizonApprovalRegistration?.remove()
        horizonApprovalRegistration = null
        paidTrialRegistration?.remove()
        paidTrialRegistration = null
        v165ApprovalRegistration?.remove()
        v165ApprovalRegistration = null
        activeListeningUid = null
        activeListeningEmail = null
        syncedSessionUid = null
        banWriteInFlight.set(false)
        currentDeviceId = ""
        currentMetaPaidApproval = null
        isMetaIgApprovalLoaded = false
        currentHorizonApproval = null
        isHorizonApprovalLoaded = false
        hasHorizonServerSnapshot = false
        currentMetaPaidTrial = null
        isMetaPaidTrialLoaded = false
        currentV165Approval = null
        currentDeviceLockState = DeviceLockState()
        clearAllListenerErrors()
        notifyPaidApprovalListeners(null)
        notifyHorizonApprovalListeners(null)
        notifyV165ApprovalListeners(null)
        notifyDeviceLockListeners(currentDeviceLockState)
    }

    private fun getDeviceModelLabel(): String {
        val manu = Build.MANUFACTURER?.trim().orEmpty()
        val model = Build.MODEL?.trim().orEmpty()
        val combined = when {
            manu.isNotEmpty() && model.startsWith(manu, ignoreCase = true) -> model
            manu.isNotEmpty() && model.isNotEmpty() -> "$manu $model"
            model.isNotEmpty() -> model
            else -> "Android Device"
        }
        return combined.take(80)
    }

    private fun updateDeviceLockState(next: DeviceLockState) {
        val changed = next != currentDeviceLockState
        currentDeviceLockState = next
        if (next.isBanned) {
            appContext?.let { stopRunningToolOverlays(it) }
        }
        if (changed) {
            notifyDeviceLockListeners(next)
            notifyListeners(currentState)
            notifyPaidApprovalListeners(currentMetaPaidApproval)
            notifyHorizonApprovalListeners(currentHorizonApproval)
        }
    }

    private fun stopRunningToolOverlays(context: Context) {
        if (BgOverlayService.isRunning) {
            try {
                context.startService(
                    Intent(context, BgOverlayService::class.java).apply {
                        action = BgOverlayService.ACTION_STOP
                    }
                )
            } catch (_: Exception) {
            }
        }
        if (NewFbOverlayService.isRunning) {
            try {
                context.startService(
                    Intent(context, NewFbOverlayService::class.java).apply {
                        action = NewFbOverlayService.ACTION_STOP
                    }
                )
            } catch (_: Exception) {
            }
        }
    }

    private fun evaluateUserDeviceSnapshot(
        context: Context,
        db: FirebaseFirestore,
        user: FirebaseUser,
        myDevId: String,
        snapshot: DocumentSnapshot?,
        allowCreateIfMissing: Boolean
    ) {
        val uid = user.uid
        if (uid.isBlank() || Firebase.auth.currentUser?.uid != uid) return
        val docPath = "$COLLECTION_USERS/$uid"
        val docRef = db.collection(COLLECTION_USERS).document(uid)
        val appVersion = try {
            val pkgInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            (pkgInfo.versionName ?: BuildConfig.VERSION_NAME).take(32)
        } catch (_: Exception) {
            BuildConfig.VERSION_NAME
        }
        val safeName = (user.displayName?.takeIf { it.isNotBlank() }
            ?: user.email?.substringBefore('@')
            ?: "User").take(100)
        val safeEmail = user.email?.takeIf { it.isNotBlank() }?.take(254)
        val safeDeviceId = myDevId.take(64)
        val safeModel = getDeviceModelLabel()

        if (snapshot == null || !snapshot.exists()) {
            if (!allowCreateIfMissing) return
            if (safeDeviceId.length < 6) {
                updateDeviceLockState(
                    DeviceLockState(
                        isLoaded = true,
                        isAuthorized = false,
                        isBanned = false,
                        currentDeviceId = safeDeviceId,
                        errorMessage = AppLanguageManager.trSys(
                            "Device ID not found.",
                            "Device ID পাওয়া যায়নি।"
                        )
                    )
                )
                return
            }
            val createPayload = buildMap<String, Any> {
                put("uid", uid)
                put("displayName", safeName)
                if (safeEmail != null) put("email", safeEmail)
                put("deviceId", safeDeviceId)
                put("boundDeviceId", safeDeviceId)
                put("deviceModel", safeModel)
                put("banned", false)
                put("appVersion", appVersion)
                put("createdAt", FieldValue.serverTimestamp())
                put("lastSeenAt", FieldValue.serverTimestamp())
            }
            docRef.set(createPayload)
                .addOnSuccessListener {
                    if (Firebase.auth.currentUser?.uid == uid) {
                        syncedSessionUid = uid
                        setListenerError("sync", null)
                        updateDeviceLockState(
                            DeviceLockState(
                                isLoaded = true,
                                isAuthorized = true,
                                isBanned = false,
                                boundDeviceId = safeDeviceId,
                                currentDeviceId = safeDeviceId
                            )
                        )
                    }
                }
                .addOnFailureListener { e ->
                    if (Firebase.auth.currentUser?.uid == uid) {
                        syncedSessionUid = null
                        handleFirestoreError(e, OperationType.CREATE, docPath)
                        setListenerError("sync", e)
                        updateDeviceLockState(
                            DeviceLockState(
                                isLoaded = true,
                                isAuthorized = false,
                                isBanned = false,
                                currentDeviceId = safeDeviceId,
                                errorMessage = formatFirestoreErrorMessage(e)
                            )
                        )
                    }
                }
            return
        }

        snapshot.getTimestamp("lastSeenAt")?.toDate()?.time?.let { updateServerClockAnchor(it) }
        val existingBanned = snapshot.getBoolean("banned") == true
        val existingBound = snapshot.getString("boundDeviceId")?.trim().orEmpty()
        val existingBanReason = snapshot.getString("banReason")?.trim().orEmpty()
        val existingBannedDeviceId = snapshot.getString("bannedDeviceId")?.trim().orEmpty()

        // Only block accounts explicitly banned by Admin (manual admin bans have empty bannedDeviceId).
        // Multi-device / Multi Space / Dual Space logins are fully allowed and never auto-ban.
        val isExplicitAdminBan = existingBanned && existingBannedDeviceId.isEmpty()
        if (isExplicitAdminBan) {
            updateDeviceLockState(
                DeviceLockState(
                    isLoaded = true,
                    isAuthorized = false,
                    isBanned = true,
                    banReason = existingBanReason.ifBlank {
                        AppLanguageManager.trSys(
                            "This account has been banned by the admin.",
                            "অ্যাডমিন প্যানেল থেকে এই অ্যাকাউন্টটি ব্যান্ড করা হয়েছে।"
                        )
                    },
                    boundDeviceId = existingBound,
                    currentDeviceId = safeDeviceId,
                    bannedDeviceId = existingBannedDeviceId
                )
            )
            return
        }

        if (existingBound.isEmpty() && !existingBanned) {
            // Legacy doc migration: record first device ID (multi-device login remains allowed)
            val bindPayload = buildMap<String, Any> {
                put("displayName", safeName)
                if (safeEmail != null) put("email", safeEmail)
                put("deviceId", safeDeviceId)
                put("boundDeviceId", safeDeviceId)
                put("deviceModel", safeModel)
                put("banned", false)
                put("appVersion", appVersion)
                put("lastSeenAt", FieldValue.serverTimestamp())
            }
            docRef.update(bindPayload)
                .addOnSuccessListener {
                    if (Firebase.auth.currentUser?.uid == uid) {
                        syncedSessionUid = uid
                        setListenerError("sync", null)
                        updateDeviceLockState(
                            DeviceLockState(
                                isLoaded = true,
                                isAuthorized = true,
                                isBanned = false,
                                boundDeviceId = safeDeviceId,
                                currentDeviceId = safeDeviceId
                            )
                        )
                    }
                }
                .addOnFailureListener { e ->
                    if (Firebase.auth.currentUser?.uid == uid) {
                        syncedSessionUid = null
                        handleFirestoreError(e, OperationType.UPDATE, docPath)
                        setListenerError("sync", e)
                        updateDeviceLockState(
                            DeviceLockState(
                                isLoaded = true,
                                isAuthorized = false,
                                isBanned = false,
                                currentDeviceId = safeDeviceId,
                                errorMessage = formatFirestoreErrorMessage(e)
                            )
                        )
                    }
                }
            return
        }

        // Authorized across any device, Multi Space, Dual Space, or cloned APK
        updateDeviceLockState(
            DeviceLockState(
                isLoaded = true,
                isAuthorized = true,
                isBanned = false,
                boundDeviceId = existingBound.ifBlank { safeDeviceId },
                currentDeviceId = safeDeviceId
            )
        )

        if (allowCreateIfMissing && syncedSessionUid != uid && !existingBanned) {
            val heartbeatPayload = buildMap<String, Any> {
                put("displayName", safeName)
                if (safeEmail != null) put("email", safeEmail)
                put("deviceId", safeDeviceId)
                put("deviceModel", safeModel)
                put("appVersion", appVersion)
                put("lastSeenAt", FieldValue.serverTimestamp())
            }
            docRef.update(heartbeatPayload)
                .addOnSuccessListener {
                    if (Firebase.auth.currentUser?.uid == uid) {
                        syncedSessionUid = uid
                        setListenerError("sync", null)
                    }
                }
                .addOnFailureListener { e ->
                    if (Firebase.auth.currentUser?.uid == uid) {
                        syncedSessionUid = null
                        handleFirestoreError(e, OperationType.UPDATE, docPath)
                        setListenerError("sync", e)
                    }
                }
        }
    }

    private fun isTransientFirestoreError(err: Throwable?): Boolean {
        val code = (err as? FirebaseFirestoreException)?.code ?: return true
        return code == FirebaseFirestoreException.Code.UNAVAILABLE ||
            code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ||
            code == FirebaseFirestoreException.Code.ABORTED ||
            code == FirebaseFirestoreException.Code.INTERNAL ||
            code == FirebaseFirestoreException.Code.UNKNOWN ||
            code == FirebaseFirestoreException.Code.CANCELLED
    }

    private fun syncUserSession(
        context: Context,
        db: FirebaseFirestore,
        user: FirebaseUser,
        deviceId: String,
        attempt: Int = 0
    ) {
        val uid = user.uid
        if (uid.isBlank()) return
        val docPath = "$COLLECTION_USERS/$uid"
        val docRef = db.collection(COLLECTION_USERS).document(uid)

        try {
            db.enableNetwork()
        } catch (_: Exception) {
        }

        docRef.get(Source.SERVER)
            .addOnSuccessListener { snapshot ->
                if (Firebase.auth.currentUser?.uid != uid) return@addOnSuccessListener
                evaluateUserDeviceSnapshot(context, db, user, deviceId, snapshot, allowCreateIfMissing = true)
            }
            .addOnFailureListener { serverErr ->
                if (Firebase.auth.currentUser?.uid != uid) return@addOnFailureListener
                if (attempt < 2 && isTransientFirestoreError(serverErr)) {
                    val delayMs = 900L * (attempt + 1)
                    mainHandler.postDelayed({
                        val activeUser = Firebase.auth.currentUser
                        if (activeUser != null && activeUser.uid == uid) {
                            syncUserSession(context, db, activeUser, deviceId, attempt + 1)
                        }
                    }, delayMs)
                    return@addOnFailureListener
                }
                syncedSessionUid = null
                handleFirestoreError(serverErr, OperationType.GET, docPath)
                setListenerError("sync", serverErr)
                // If not previously authorized in memory on this device, block access until server verifies!
                if (!currentDeviceLockState.isAuthorized) {
                    updateDeviceLockState(
                        currentDeviceLockState.copy(
                            isLoaded = true,
                            isAuthorized = false,
                            currentDeviceId = deviceId,
                            errorMessage = formatFirestoreErrorMessage(serverErr)
                        )
                    )
                }
            }
    }

    fun isCurrentUserBanned(): Boolean = currentDeviceLockState.isBanned

    fun isCurrentDeviceAuthorized(): Boolean =
        if (BuildConfig.APP_EDITION == "FB" || BuildConfig.APP_EDITION == "META_IG") {
            AntiCrackShield.isEnvironmentSecure()
        } else {
            AntiCrackShield.isEnvironmentSecure() &&
                currentDeviceLockState.isLoaded &&
                !currentDeviceLockState.isBanned &&
                currentDeviceLockState.isAuthorized
        }

    // --- Email-Based Approval System ---

    fun consumeMetaPaidSuccessSlot(
        context: Context,
        onComplete: (Result<MetaPaidApprovalRecord?>) -> Unit = {}
    ) {
        onComplete(Result.success(currentMetaPaidApproval))
    }

    fun getOrComputeCurrentDeviceId(context: Context): String {
        val uid = Firebase.auth.currentUser?.uid ?: return ""
        return currentDeviceId.ifBlank {
            DeviceIdHelper.getDeviceIdForUser(context.applicationContext, uid).also {
                currentDeviceId = it
            }
        }
    }

    /**
     * Lifetime Email Approval for 2. META & IG (single bound device only).
     * Active until deleted by Admin from the Admin Panel or banned by multi-device login.
     */
    fun hasMetaIgEmailApproval(): Boolean {
        if (!AntiCrackShield.isEnvironmentSecure()) return false
        if (BuildConfig.APP_EDITION == "META_IG") return true
        if (!isCurrentDeviceAuthorized()) return false
        val user = Firebase.auth.currentUser ?: return false
        if (!user.isEmailVerified) return false
        val userEmail = normalizeEmailKey(user.email)
        if (!isValidEmailKey(userEmail)) return false
        val rec = currentMetaPaidApproval ?: return false
        return rec.active && rec.email == userEmail
    }

    /**
     * Independent Limit + Expiry + Daily Midnight-Reset Email Approval for 3. META AI ULTRA PRO MAX.
     */
    fun hasHorizonSuiteEmailApproval(): Boolean {
        if (BuildConfig.APP_EDITION == "META_IG") return false
        if (!AntiCrackShield.isEnvironmentSecure()) return false
        if (!isCurrentDeviceAuthorized()) return false
        val user = Firebase.auth.currentUser ?: return false
        if (!user.isEmailVerified) return false
        val userEmail = normalizeEmailKey(user.email)
        if (!isValidEmailKey(userEmail)) return false
        val rec = currentHorizonApproval ?: return false
        if (rec.email != userEmail) return false
        return rec.isHorizonValidToRun()
    }

    fun getHorizonRemainingQuota(): Int {
        if (!hasHorizonSuiteEmailApproval()) return 0
        return currentHorizonApproval?.remainingEffectiveQuota() ?: 0
    }

    fun getHorizonLockReasonBangla(): String {
        val rec = currentHorizonApproval ?: return AppLanguageManager.trSys(
            "Admin Email Approval is required to use 3. META AI ULTRA PRO MAX.",
            "3. META AI ULTRA PRO MAX ব্যবহার করতে Admin Email Approval লাগবে।"
        )
        val userEmail = normalizeEmailKey(Firebase.auth.currentUser?.email)
        if (rec.email != userEmail) {
            return AppLanguageManager.trSys(
                "Your Email ($userEmail) is not approved yet.",
                "আপনার Email ($userEmail) এখনো Approve করা হয়নি।"
            )
        }
        return rec.horizonLockReasonBangla().ifBlank {
            AppLanguageManager.trSys(
                "Admin Email Approval is required to use 3. META AI ULTRA PRO MAX.",
                "3. META AI ULTRA PRO MAX ব্যবহার করতে Admin Email Approval লাগবে।"
            )
        }
    }

    private fun fetchHorizonApprovalViaRest(
        context: Context,
        user: FirebaseUser,
        emailKey: String,
        customClient: OkHttpClient
    ): MetaPaidApprovalRecord? {
        return try {
            val ctx = context.applicationContext
            val projectId = SecureApiVault.fbProjectId().trim()
            val apiKey = SecureApiVault.fbApiKey().trim()
            if (projectId.isEmpty()) return null
            val rawDbId = try {
                ctx.getString(R.string.firestore_database_id).trim()
            } catch (_: Exception) {
                ""
            }
            val dbName = if (rawDbId.isEmpty()) "(default)" else rawDbId
            val encKey = android.net.Uri.encode(emailKey)
            val restUrl = buildString {
                append("https://firestore.googleapis.com/v1/projects/")
                append(projectId)
                append("/databases/")
                append(dbName)
                append("/documents/$COLLECTION_HORIZON_APPROVALS/$encKey")
                if (apiKey.isNotEmpty()) append("?key=$apiKey")
            }
            val appCheckHeader: String? = try {
                Tasks.await(FirebaseAppCheck.getInstance().getAppCheckToken(false), 1800L, TimeUnit.MILLISECONDS)
                    ?.token?.takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            }
            for (attempt in 0..1) {
                val tokenResult = Tasks.await(user.getIdToken(attempt > 0), 4000L, TimeUnit.MILLISECONDS)
                val idToken = tokenResult?.token?.takeIf { it.isNotBlank() } ?: continue
                val reqBuilder = Request.Builder()
                    .url(restUrl)
                    .cacheControl(CacheControl.FORCE_NETWORK)
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer $idToken")
                    .get()
                if (appCheckHeader != null) {
                    reqBuilder.header("X-Firebase-AppCheck", appCheckHeader)
                }
                customClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) {
                        if (attempt == 0) return@use
                        return currentHorizonApproval
                    }
                    if (resp.code == 404) {
                        applyHorizonApprovalParsed(null)
                        return null
                    }
                    if (resp.code in 200..299) {
                        val body = resp.body?.string().orEmpty()
                        if (body.isNotBlank()) {
                            val fields = JSONObject(body).optJSONObject("fields") ?: return null
                            fun gBool(k: String, d: Boolean): Boolean =
                                fields.optJSONObject(k)?.let { if (it.has("booleanValue")) it.optBoolean("booleanValue", d) else d } ?: d
                            fun gStr(k: String, d: String): String =
                                fields.optJSONObject(k)?.let { if (it.has("stringValue")) it.optString("stringValue", d) else d } ?: d
                            fun gInt(k: String, d: Int): Int =
                                fields.optJSONObject(k)?.let {
                                    when {
                                        it.has("integerValue") -> it.optString("integerValue").toIntOrNull() ?: d
                                        it.has("doubleValue") -> it.optDouble("doubleValue", d.toDouble()).toInt()
                                        else -> d
                                    }
                                } ?: d
                            fun gTs(k: String): Long =
                                fields.optJSONObject(k)?.let {
                                    when {
                                        it.has("timestampValue") -> parseControlRestTimestampMs(it.optString("timestampValue"))
                                        it.has("integerValue") -> it.optString("integerValue").toLongOrNull() ?: 0L
                                        else -> 0L
                                    }
                                } ?: 0L
                            val email = normalizeEmailKey(gStr("email", emailKey))
                            val rec = if (email.isEmpty()) null else MetaPaidApprovalRecord(
                                email = email,
                                userName = gStr("userName", ""),
                                durationValue = gInt("durationValue", 0).coerceAtLeast(0),
                                durationUnit = gStr("durationUnit", UNIT_HOUR).uppercase(Locale.US),
                                isLifetime = gBool("isLifetime", false),
                                accountLimit = gInt("accountLimit", 0).coerceAtLeast(0),
                                accountsUsed = gInt("accountsUsed", 0).coerceAtLeast(0),
                                approvedAtMs = gTs("approvedAt"),
                                expiresAtMs = gTs("expiresAt"),
                                active = gBool("active", false),
                                dailyLimit = gInt("dailyLimit", 0).coerceAtLeast(0),
                                dailyUsed = gInt("dailyUsed", 0).coerceAtLeast(0),
                                dailyDateKey = gStr("dailyDateKey", "").trim()
                            )
                            applyHorizonApprovalParsed(rec)
                            return rec
                        }
                    }
                }
            }
            currentHorizonApproval
        } catch (_: Exception) {
            currentHorizonApproval
        }
    }

    fun refreshHorizonApprovalBlocking(
        context: Context,
        timeoutMs: Long = 7000L,
        customClient: OkHttpClient? = null
    ): MetaPaidApprovalRecord? {
        val ctx = context.applicationContext
        val user = Firebase.auth.currentUser ?: return currentHorizonApproval
        if (!user.isEmailVerified) return null
        val emailKey = normalizeEmailKey(user.email)
        if (!isValidEmailKey(emailKey)) return null
        if (customClient != null) {
            return fetchHorizonApprovalViaRest(ctx, user, emailKey, customClient)
        }
        val db = getDatabase(ctx)
        return try {
            val snapshot = Tasks.await(
                db.collection(COLLECTION_HORIZON_APPROVALS).document(emailKey).get(Source.SERVER),
                timeoutMs,
                TimeUnit.MILLISECONDS
            )
            applyHorizonApprovalSnapshot(snapshot)
            currentHorizonApproval
        } catch (_: Exception) {
            currentHorizonApproval
        }
    }

    fun refreshHorizonApprovalAsync(
        context: Context,
        onComplete: (MetaPaidApprovalRecord?) -> Unit = {}
    ) {
        val ctx = context.applicationContext
        val user = Firebase.auth.currentUser
        val emailKey = normalizeEmailKey(user?.email)
        if (user == null || !user.isEmailVerified || !isValidEmailKey(emailKey)) {
            mainHandler.post { onComplete(currentHorizonApproval) }
            return
        }
        val db = getDatabase(ctx)
        db.collection(COLLECTION_HORIZON_APPROVALS).document(emailKey)
            .get(Source.SERVER)
            .addOnSuccessListener { snapshot ->
                applyHorizonApprovalSnapshot(snapshot, fromServerOverride = true)
                mainHandler.post { onComplete(currentHorizonApproval) }
            }
            .addOnFailureListener {
                mainHandler.post { onComplete(currentHorizonApproval) }
            }
    }

    private fun isRetryableQuotaError(err: Throwable): Boolean {
        var cur: Throwable? = err
        while (cur != null) {
            if (cur is HorizonQuotaExhaustedException) return false
            if (cur is com.google.firebase.firestore.FirebaseFirestoreException) {
                return when (cur.code) {
                    com.google.firebase.firestore.FirebaseFirestoreException.Code.ABORTED,
                    com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE,
                    com.google.firebase.firestore.FirebaseFirestoreException.Code.DEADLINE_EXCEEDED,
                    com.google.firebase.firestore.FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED,
                    com.google.firebase.firestore.FirebaseFirestoreException.Code.INTERNAL,
                    com.google.firebase.firestore.FirebaseFirestoreException.Code.UNKNOWN -> true
                    else -> false
                }
            }
            if (cur is java.util.concurrent.TimeoutException || cur is java.io.IOException) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    private fun isPermissionDeniedError(err: Throwable): Boolean {
        var cur: Throwable? = err
        while (cur != null) {
            if (cur is com.google.firebase.firestore.FirebaseFirestoreException &&
                cur.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    private fun findExhaustedException(err: Throwable): HorizonQuotaExhaustedException? {
        var cur: Throwable? = err
        while (cur != null) {
            if (cur is HorizonQuotaExhaustedException) return cur
            cur = cur.cause
        }
        return null
    }

    fun consumeHorizonSuccessSlot(
        context: Context,
        onComplete: (Result<MetaPaidApprovalRecord?>) -> Unit = {}
    ) {
        val ctx = context.applicationContext
        val user = Firebase.auth.currentUser
        val emailKey = normalizeEmailKey(user?.email)
        if (user == null || !user.isEmailVerified || !isValidEmailKey(emailKey)) {
            mainHandler.post {
                onComplete(
                    Result.failure(
                        HorizonQuotaExhaustedException(
                            AppLanguageManager.trSys(
                                "Verified Gmail login not found.",
                                "ভেরিফাইড Gmail লগইন পাওয়া যায়নি।"
                            )
                        )
                    )
                )
            }
            return
        }
        val db = getDatabase(ctx)
        val docRef = db.collection(COLLECTION_HORIZON_APPROVALS).document(emailKey)

        horizonQuotaExecutor.execute {
            val maxAttempts = 6
            var dateOffsetDays = 0L
            var lastError: Throwable? = null
            var latestServerRecOnDeny: MetaPaidApprovalRecord? = null

            for (attempt in 1..maxAttempts) {
                try {
                    val updatedRec = Tasks.await(
                        db.runTransaction { transaction ->
                            val snap = transaction.get(docRef)
                            val lastUsedMs = snap.getTimestamp("lastUsedAt")?.toDate()?.time ?: 0L
                            if (lastUsedMs > serverClockAnchorMs) {
                                updateServerClockAnchor(lastUsedMs)
                            }
                            val rec = parsePaidApprovalDoc(snap)
                                ?: throw HorizonQuotaExhaustedException(
                                    AppLanguageManager.trSys(
                                        "Admin Approval not found.",
                                        "Admin Approval পাওয়া যায়নি।"
                                    )
                                )
                            latestServerRecOnDeny = rec
                            val nowMs = currentTrustedTimeMs()
                            val todayBd = currentBdDateKey(nowMs + dateOffsetDays * 86_400_000L)
                            if (!rec.active) {
                                throw HorizonQuotaExhaustedException(
                                    AppLanguageManager.trSys(
                                        "Admin has paused your approval.",
                                        "অ্যাডমিন Approval বন্ধ রেখেছেন।"
                                    )
                                )
                            }
                            if (!rec.isLifetime && rec.expiresAtMs <= nowMs) {
                                throw HorizonQuotaExhaustedException(
                                    AppLanguageManager.trSys(
                                        "Your approval has expired!",
                                        "Approval-এর মেয়াদ শেষ (Expired)!"
                                    )
                                )
                            }
                            if (rec.accountLimit > 0 && rec.accountsUsed >= rec.accountLimit) {
                                throw HorizonQuotaExhaustedException(
                                    AppLanguageManager.trSys(
                                        "Total account limit (${rec.accountsUsed}/${rec.accountLimit}) reached!",
                                        "মোট একাউন্ট লিমিট (${rec.accountsUsed}/${rec.accountLimit}) শেষ!"
                                    )
                                )
                            }
                            val currentDaily = rec.effectiveDailyUsed(todayBd)
                            if (rec.dailyLimit > 0 && currentDaily >= rec.dailyLimit) {
                                throw HorizonQuotaExhaustedException(
                                    AppLanguageManager.trSys(
                                        "Today's daily limit ($currentDaily/${rec.dailyLimit}) reached! Unlocks after 12:00 AM.",
                                        "আজকের ডেইলি লিমিট ($currentDaily/${rec.dailyLimit}) শেষ! রাত ১২টার পর আনলক হবে।"
                                    )
                                )
                            }

                            val nextTotal = rec.accountsUsed + 1
                            val nextDaily = currentDaily + 1
                            transaction.update(
                                docRef,
                                mapOf(
                                    "accountsUsed" to nextTotal,
                                    "dailyUsed" to nextDaily,
                                    "dailyDateKey" to todayBd,
                                    "lastUsedAt" to FieldValue.serverTimestamp()
                                )
                            )
                            rec.copy(
                                accountsUsed = nextTotal,
                                dailyUsed = nextDaily,
                                dailyDateKey = todayBd
                            )
                        },
                        12_000L,
                        TimeUnit.MILLISECONDS
                    )
                    applyHorizonApprovalParsed(updatedRec, fromServer = true)
                    mainHandler.post { onComplete(Result.success(updatedRec)) }
                    return@execute
                } catch (err: Throwable) {
                    val exhausted = findExhaustedException(err)
                    if (exhausted != null) {
                        latestServerRecOnDeny?.let { applyHorizonApprovalParsed(it, fromServer = true) }
                        mainHandler.post { onComplete(Result.failure(exhausted)) }
                        return@execute
                    }
                    lastError = err
                    // Handle BD midnight clock skew against serverBdDateKey() in firestore.rules
                    if (isPermissionDeniedError(err) && latestServerRecOnDeny != null) {
                        val recCheck = latestServerRecOnDeny!!
                        if (recCheck.isHorizonValidToRun() && attempt < maxAttempts) {
                            dateOffsetDays = when (dateOffsetDays) {
                                0L -> 1L
                                1L -> -1L
                                else -> break
                            }
                            continue
                        }
                        break
                    }
                    if (!isRetryableQuotaError(err) || attempt >= maxAttempts) {
                        break
                    }
                    val jitterMs = (Math.random() * 180.0).toLong()
                    val backoffMs = (200L * attempt * attempt).coerceAtMost(1400L) + jitterMs
                    try {
                        Thread.sleep(backoffMs)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }

            try {
                val freshSnap = Tasks.await(docRef.get(Source.SERVER), 6_000L, TimeUnit.MILLISECONDS)
                applyHorizonApprovalSnapshot(freshSnap, fromServerOverride = true)
            } catch (_: Throwable) {
                fetchApprovalWithRetry(db, COLLECTION_HORIZON_APPROVALS, emailKey) { snap ->
                    applyHorizonApprovalSnapshot(snap)
                }
            }
            val finalErr = lastError ?: IllegalStateException("Quota sync failed")
            mainHandler.post { onComplete(Result.failure(finalErr)) }
        }
    }

    fun getRemainingTrialQuota(): Int = Int.MAX_VALUE

    fun getTrialUsedCount(): Int = 0

    fun isPaidApprovalStoppedByAdmin(): Boolean = false

    fun isUsingFreeTrialForMetaPaid(): Boolean = false

    fun hasValidMetaPaidAccess(): Boolean = hasMetaIgEmailApproval()

    fun getRemainingMetaPaidQuota(): Int = Int.MAX_VALUE

    // --- V165 / Meta Create 7 (FREE & UNLIMITED — no admin approval or quota limit) ---

    fun consumeV165SuccessSlot(
        context: Context,
        onComplete: (Result<V165ApprovalRecord?>) -> Unit = {}
    ) {
        onComplete(Result.success(currentV165Approval))
    }

    fun isV165ApprovalStoppedByAdmin(): Boolean = false

    fun hasValidV165Access(): Boolean = true

    fun getRemainingV165Quota(): Int = Int.MAX_VALUE

    fun addListener(listener: (ControlState) -> Unit) {
        if (!listeners.contains(listener)) {
            listeners.add(listener)
        }
        val stateSnapshot = currentState
        mainHandler.post { listener(stateSnapshot) }
    }

    fun removeListener(listener: (ControlState) -> Unit) {
        listeners.remove(listener)
    }

    fun addMetaPaidApprovalListener(listener: (MetaPaidApprovalRecord?) -> Unit) {
        if (!paidApprovalListeners.contains(listener)) {
            paidApprovalListeners.add(listener)
        }
        val snapshot = currentMetaPaidApproval
        mainHandler.post { listener(snapshot) }
    }

    fun removeMetaPaidApprovalListener(listener: (MetaPaidApprovalRecord?) -> Unit) {
        paidApprovalListeners.remove(listener)
    }

    fun addHorizonApprovalListener(listener: (MetaPaidApprovalRecord?) -> Unit) {
        if (!horizonApprovalListeners.contains(listener)) {
            horizonApprovalListeners.add(listener)
        }
        val snapshot = currentHorizonApproval
        mainHandler.post { listener(snapshot) }
    }

    fun removeHorizonApprovalListener(listener: (MetaPaidApprovalRecord?) -> Unit) {
        horizonApprovalListeners.remove(listener)
    }

    fun addDeviceLockListener(listener: (DeviceLockState) -> Unit) {
        if (!deviceLockListeners.contains(listener)) {
            deviceLockListeners.add(listener)
        }
        val snapshot = currentDeviceLockState
        mainHandler.post { listener(snapshot) }
    }

    fun removeDeviceLockListener(listener: (DeviceLockState) -> Unit) {
        deviceLockListeners.remove(listener)
    }

    fun addV165ApprovalListener(listener: (V165ApprovalRecord?) -> Unit) {
        if (!v165ApprovalListeners.contains(listener)) {
            v165ApprovalListeners.add(listener)
        }
        val snapshot = currentV165Approval
        mainHandler.post { listener(snapshot) }
    }

    fun removeV165ApprovalListener(listener: (V165ApprovalRecord?) -> Unit) {
        v165ApprovalListeners.remove(listener)
    }

    fun addFirestoreErrorListener(listener: (String?) -> Unit) {
        if (!firestoreErrorListeners.contains(listener)) {
            firestoreErrorListeners.add(listener)
        }
        val errSnapshot = lastFirestoreError
        mainHandler.post { listener(errSnapshot) }
    }

    fun removeFirestoreErrorListener(listener: (String?) -> Unit) {
        firestoreErrorListeners.remove(listener)
    }

    data class ControlFetchResult(
        val state: ControlState,
        val fromServer: Boolean
    )

    private val restRefreshExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()

    fun refreshNow() {
        if (BuildConfig.APP_EDITION == "META_IG") return
        val ctx = appContext ?: return
        val user = Firebase.auth.currentUser ?: return
        val uid = user.uid
        if (uid.isBlank()) return
        val db = getDatabase(ctx)
        try {
            db.enableNetwork()
        } catch (_: Exception) {
        }

        // Re-attach real-time snapshot listeners if any were missing or dropped
        val emailKey = normalizeEmailKey(user.email)
        val canListenPaid = user.isEmailVerified && isValidEmailKey(emailKey)
        val needsListeners = activeListeningUid != uid ||
            controlRegistration == null ||
            noticeRegistration == null ||
            userSessionRegistration == null ||
            (canListenPaid && (
                activeListeningEmail != emailKey ||
                    paidApprovalRegistration == null ||
                    horizonApprovalRegistration == null
                ))
        if (needsListeners) {
            startFirestoreListeners(ctx, user)
        }

        val myDevId = DeviceIdHelper.getDeviceIdForUser(ctx, uid)
        currentDeviceId = myDevId

        val controlPath = "$COLLECTION_CONFIG/$DOC_CONTROL"
        db.collection(COLLECTION_CONFIG).document(DOC_CONTROL)
            .get(Source.SERVER)
            .addOnSuccessListener { snapshot ->
                setListenerError("control", null)
                if (snapshot.exists()) {
                    applyControlSnapshot(ctx, snapshot)
                }
            }
            .addOnFailureListener { error ->
                if (Firebase.auth.currentUser?.uid == uid) {
                    restRefreshExecutor.execute {
                        val restState = fetchControlStateViaRest(ctx, user)
                        if (restState != null) {
                            setListenerError("control", null)
                        } else {
                            handleFirestoreError(error, OperationType.GET, controlPath)
                            setListenerError("control", error)
                        }
                    }
                }
            }

        val noticePath = "$COLLECTION_CONFIG/$DOC_NOTICE"
        db.collection(COLLECTION_CONFIG).document(DOC_NOTICE)
            .get(Source.SERVER)
            .addOnSuccessListener { snapshot ->
                setListenerError("notice", null)
                if (snapshot.exists()) {
                    applyNoticeSnapshot(ctx, snapshot)
                }
            }
            .addOnFailureListener { error ->
                if (Firebase.auth.currentUser?.uid == uid) {
                    handleFirestoreError(error, OperationType.GET, noticePath)
                    setListenerError("notice", error)
                }
            }

        syncUserSession(ctx, db, user, myDevId, attempt = 0)

        if (canListenPaid) {
            fetchApprovalWithRetry(db, COLLECTION_META_PAID_APPROVALS, emailKey) { snapshot ->
                applyPaidApprovalSnapshot(snapshot)
            }
            fetchApprovalWithRetry(db, COLLECTION_HORIZON_APPROVALS, emailKey) { snapshot ->
                applyHorizonApprovalSnapshot(snapshot)
            }
            db.collection(COLLECTION_META_PAID_TRIALS).document(emailKey)
                .get(Source.SERVER)
                .addOnSuccessListener { snapshot ->
                    applyPaidTrialSnapshot(snapshot)
                }
            db.collection(COLLECTION_V165_APPROVALS).document(emailKey)
                .get(Source.SERVER)
                .addOnSuccessListener { snapshot ->
                    applyV165ApprovalSnapshot(snapshot)
                }
        }
    }

    private fun fetchApprovalWithRetry(
        db: FirebaseFirestore,
        collectionName: String,
        emailKey: String,
        attempt: Int = 0,
        onSuccess: (DocumentSnapshot?) -> Unit
    ) {
        db.collection(collectionName).document(emailKey)
            .get(Source.SERVER)
            .addOnSuccessListener { snapshot ->
                onSuccess(snapshot)
            }
            .addOnFailureListener { err ->
                if (attempt < 2 && isTransientFirestoreError(err)) {
                    mainHandler.postDelayed({
                        fetchApprovalWithRetry(db, collectionName, emailKey, attempt + 1, onSuccess)
                    }, 800L * (attempt + 1))
                }
            }
    }

    private fun parseControlRestTimestampMs(iso: String): Long {
        if (iso.isBlank()) return 0L
        return try {
            val cleaned = iso.replace(Regex("\\.\\d+Z$"), "Z")
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            fmt.parse(cleaned)?.time ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    private fun applyControlRestFields(context: Context, fields: JSONObject) {
        val prev = currentState
        fun getBool(k: String, default: Boolean): Boolean {
            val obj = fields.optJSONObject(k) ?: return default
            return if (obj.has("booleanValue")) obj.optBoolean("booleanValue", default) else default
        }
        fun getStr(k: String, default: String): String {
            val obj = fields.optJSONObject(k) ?: return default
            return if (obj.has("stringValue")) obj.optString("stringValue", default) else default
        }
        fun getInt(k: String, default: Int): Int {
            val obj = fields.optJSONObject(k) ?: return default
            return when {
                obj.has("integerValue") -> obj.optString("integerValue").toIntOrNull() ?: default
                obj.has("doubleValue") -> obj.optDouble("doubleValue", default.toDouble()).toInt()
                else -> default
            }
        }

        val updatedAtMs = fields.optJSONObject("updatedAt")?.let { obj ->
            when {
                obj.has("timestampValue") -> parseControlRestTimestampMs(obj.optString("timestampValue"))
                obj.has("integerValue") -> obj.optString("integerValue").toLongOrNull() ?: 0L
                else -> 0L
            }
        } ?: 0L
        updateServerClockAnchor(updatedAtMs)

        val next = ControlState(
            appEnabled = getBool("appEnabled", true),
            appOffTitle = getStr("appOffTitle", prev.appOffTitle),
            appOffMessage = getStr("appOffMessage", prev.appOffMessage),
            allWorksEnabled = getBool("allWorksEnabled", true),
            workFacebookEnabled = getBool("workFacebookEnabled", true),
            workFbOldEnabled = getBool("workFbOldEnabled", true),
            workFbNewEnabled = getBool("workFbNewEnabled", true),
            workMetaEnabled = getBool("workMetaEnabled", true),
            workInstagramEnabled = getBool("workInstagramEnabled", true),
            workMetaAiEnabled = getBool("workMetaAiEnabled", true),
            workMetaCreatorEnabled = getBool("workMetaCreatorEnabled", true),
            workMetaAiPaidEnabled = getBool("workMetaAiPaidEnabled", true),
            workNumberMetaV165Enabled = getBool("workNumberMetaV165Enabled", true),
            workMetaCreate7Enabled = getBool("workMetaCreate7Enabled", true),
            workIgCreate8Enabled = getBool("workIgCreate8Enabled", true),
            workMetaCreateX68Enabled = getBool("workMetaCreateX68Enabled", true),
            workHorizonMeta10Enabled = getBool("workHorizonMeta10Enabled", true),
            workAiChatEnabled = getBool("workAiChatEnabled", true),
            workOffMessage = getStr("workOffMessage", prev.workOffMessage),
            minAppVersion = getStr("minAppVersion", prev.minAppVersion).takeIf { it.isNotBlank() } ?: prev.minAppVersion,
            updateMessage = getStr("updateMessage", prev.updateMessage),
            updateUrl = getStr("updateUrl", prev.updateUrl),
            horizonProxyEnabled = getBool("horizonProxyEnabled", false),
            horizonProxyHost = getStr("horizonProxyHost", "").trim(),
            horizonProxyPort = getInt("horizonProxyPort", 0).coerceIn(0, 65535),
            horizonProxyUser = getStr("horizonProxyUser", "").trim(),
            horizonProxyPass = getStr("horizonProxyPass", ""),
            updatedAt = updatedAtMs
        )

        if (next != prev) {
            currentState = next
            saveCachedState(context, next)
            enforceOverlayStopIfNeeded(context, next)
            notifyListeners(next)
        } else {
            enforceOverlayStopIfNeeded(context, next)
        }
    }

    private fun fetchControlStateViaRest(context: Context, user: FirebaseUser): ControlState? {
        return try {
            val ctx = context.applicationContext
            val projectId = SecureApiVault.fbProjectId().trim()
            val apiKey = SecureApiVault.fbApiKey().trim()
            if (projectId.isEmpty()) return null
            val rawDbId = try {
                ctx.getString(R.string.firestore_database_id).trim()
            } catch (_: Exception) {
                ""
            }
            val dbName = if (rawDbId.isEmpty()) "(default)" else rawDbId
            val restUrl = buildString {
                append("https://firestore.googleapis.com/v1/projects/")
                append(projectId)
                append("/databases/")
                append(dbName)
                append("/documents/$COLLECTION_CONFIG/$DOC_CONTROL")
                if (apiKey.isNotEmpty()) append("?key=$apiKey")
            }

            val appCheckHeader: String? = try {
                Tasks.await(FirebaseAppCheck.getInstance().getAppCheckToken(false), 1800L, TimeUnit.MILLISECONDS)
                    ?.token?.takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            }

            for (attempt in 0..1) {
                val tokenResult = Tasks.await(user.getIdToken(attempt > 0), 4000L, TimeUnit.MILLISECONDS)
                val idToken = tokenResult?.token?.takeIf { it.isNotBlank() } ?: continue
                val reqBuilder = Request.Builder()
                    .url(restUrl)
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer $idToken")
                    .get()
                if (appCheckHeader != null) {
                    reqBuilder.header("X-Firebase-AppCheck", appCheckHeader)
                }
                SecureVault.getStrictApiClient().newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) {
                        if (attempt == 0) return@use
                        return null
                    }
                    if (resp.code == 404) {
                        val cleared = currentState.copy(
                            horizonProxyEnabled = false,
                            horizonProxyHost = "",
                            horizonProxyPort = 0,
                            horizonProxyUser = "",
                            horizonProxyPass = ""
                        )
                        currentState = cleared
                        saveCachedState(ctx, cleared)
                        return cleared
                    }
                    if (resp.code in 200..299) {
                        val body = resp.body?.string().orEmpty()
                        if (body.isNotBlank()) {
                            val json = JSONObject(body)
                            val fields = json.optJSONObject("fields")
                            if (fields != null) {
                                applyControlRestFields(ctx, fields)
                                return currentState
                            }
                        }
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    fun fetchLatestControlStateResultBlocking(context: Context, timeoutMs: Long = 10000L): ControlFetchResult? {
        if (BuildConfig.APP_EDITION == "META_IG") return null
        val ctx = context.applicationContext
        val user = Firebase.auth.currentUser ?: return null
        if (user.uid.isBlank()) return null
        val db = getDatabase(ctx)
        try {
            db.enableNetwork()
        } catch (_: Exception) {
        }

        val perTryMs = (timeoutMs / 2L).coerceIn(3500L, 6500L)

        // Attempt 1: Firestore SDK Server fetch
        try {
            val snapshot = Tasks.await(
                db.collection(COLLECTION_CONFIG).document(DOC_CONTROL).get(Source.SERVER),
                perTryMs,
                TimeUnit.MILLISECONDS
            )
            setListenerError("control", null)
            if (snapshot != null && snapshot.exists()) {
                applyControlSnapshot(ctx, snapshot)
                return ControlFetchResult(currentState, fromServer = true)
            } else {
                val cleared = currentState.copy(
                    horizonProxyEnabled = false,
                    horizonProxyHost = "",
                    horizonProxyPort = 0,
                    horizonProxyUser = "",
                    horizonProxyPass = ""
                )
                currentState = cleared
                saveCachedState(ctx, cleared)
                return ControlFetchResult(cleared, fromServer = true)
            }
        } catch (_: Exception) {
        }

        // Attempt 2: Direct Firestore HTTPS REST fallback (bypasses stalled gRPC channels)
        fetchControlStateViaRest(ctx, user)?.let { restState ->
            setListenerError("control", null)
            return ControlFetchResult(restState, fromServer = true)
        }

        // Attempt 3: Second Firestore SDK Server attempt after short pause
        try {
            Thread.sleep(250L)
            val snapshot = Tasks.await(
                db.collection(COLLECTION_CONFIG).document(DOC_CONTROL).get(Source.SERVER),
                perTryMs,
                TimeUnit.MILLISECONDS
            )
            setListenerError("control", null)
            if (snapshot != null && snapshot.exists()) {
                applyControlSnapshot(ctx, snapshot)
                return ControlFetchResult(currentState, fromServer = true)
            }
        } catch (_: Exception) {
        }

        // Offline/Timeout fallback: hydrate from local Firestore cache if needed
        if (currentState.updatedAt == 0L) {
            try {
                val cachedSnap = Tasks.await(
                    db.collection(COLLECTION_CONFIG).document(DOC_CONTROL).get(Source.CACHE),
                    1500L,
                    TimeUnit.MILLISECONDS
                )
                if (cachedSnap != null && cachedSnap.exists()) {
                    applyControlSnapshot(ctx, cachedSnap)
                }
            } catch (_: Exception) {
            }
        }

        return ControlFetchResult(currentState, fromServer = false)
    }

    fun fetchLatestControlStateBlocking(context: Context, timeoutMs: Long = 10000L): ControlState? {
        return fetchLatestControlStateResultBlocking(context, timeoutMs)?.state
    }

    private fun fetchHorizonConfigJsonViaRest(
        context: Context,
        user: FirebaseUser,
        customClient: OkHttpClient? = null
    ): Result<String>? {
        return try {
            val ctx = context.applicationContext
            val projectId = SecureApiVault.fbProjectId().trim()
            val apiKey = SecureApiVault.fbApiKey().trim()
            if (projectId.isEmpty()) return null
            val rawDbId = try {
                ctx.getString(R.string.firestore_database_id).trim()
            } catch (_: Exception) {
                ""
            }
            val dbName = if (rawDbId.isEmpty()) "(default)" else rawDbId
            val restUrl = buildString {
                append("https://firestore.googleapis.com/v1/projects/")
                append(projectId)
                append("/databases/")
                append(dbName)
                append("/documents/$COLLECTION_CONFIG/$DOC_HORIZON_CONFIG")
                if (apiKey.isNotEmpty()) append("?key=$apiKey")
            }

            val appCheckHeader: String? = try {
                Tasks.await(FirebaseAppCheck.getInstance().getAppCheckToken(false), 1800L, TimeUnit.MILLISECONDS)
                    ?.token?.takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            }

            val httpClient = customClient ?: SecureVault.getStrictApiClient()
            for (attempt in 0..1) {
                val tokenResult = Tasks.await(user.getIdToken(attempt > 0), 4000L, TimeUnit.MILLISECONDS)
                val idToken = tokenResult?.token?.takeIf { it.isNotBlank() } ?: continue
                val reqBuilder = Request.Builder()
                    .url(restUrl)
                    .cacheControl(CacheControl.FORCE_NETWORK)
                    .header("Accept", "application/json")
                    .header("Cache-Control", "no-cache, no-store, must-revalidate")
                    .header("Pragma", "no-cache")
                    .header("Authorization", "Bearer $idToken")
                    .get()
                if (appCheckHeader != null) {
                    reqBuilder.header("X-Firebase-AppCheck", appCheckHeader)
                }
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) {
                        if (attempt == 0) return@use
                        return Result.failure(
                            IllegalStateException(
                                AppLanguageManager.trMeta(
                                    "Firebase permission denied for config. Publish updated firestore.rules.",
                                    "কনফিগ পড়তে Firebase Permission Denied হয়েছে। আপডেটেড firestore.rules Publish করুন।"
                                )
                            )
                        )
                    }
                    if (resp.code == 404) {
                        return Result.failure(
                            IllegalStateException(
                                AppLanguageManager.trMeta(
                                    "Config not uploaded in Admin Panel yet!",
                                    "অ্যাডমিন প্যানেল থেকে এখনো Config আপলোড করা হয়নি!"
                                )
                            )
                        )
                    }
                    if (resp.code in 200..299) {
                        val body = resp.body?.string().orEmpty()
                        if (body.isNotBlank()) {
                            val fields = JSONObject(body).optJSONObject("fields")
                            val rawJson = fields?.optJSONObject("configJson")
                                ?.optString("stringValue", "")
                                ?.trimStart('\uFEFF')
                                ?.trim()
                                .orEmpty()
                            if (rawJson.isNotEmpty()) {
                                return Result.success(rawJson)
                            }
                            return Result.failure(
                                IllegalStateException(
                                    AppLanguageManager.trMeta("Empty config in Firebase", "Firebase-এ কনফিগ খালি")
                                )
                            )
                        }
                    }
                }
            }
            null
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun fetchHorizonRemoteConfigJsonBlocking(
        context: Context,
        timeoutMs: Long = 12000L,
        customClient: OkHttpClient? = null
    ): Result<String> {
        val ctx = context.applicationContext
        ensureFirebaseInitialized(ctx)
        val user = Firebase.auth.currentUser
            ?: return Result.failure(
                IllegalStateException(
                    AppLanguageManager.trMeta("Please sign in first!", "অনুগ্রহ করে আগে সাইন-ইন করুন!")
                )
            )
        if (user.uid.isBlank()) {
            return Result.failure(
                IllegalStateException(
                    AppLanguageManager.trMeta("Please sign in first!", "অনুগ্রহ করে আগে সাইন-ইন করুন!")
                )
            )
        }

        // When a proxy OkHttpClient is supplied, strictly route config fetch through proxy via Firestore REST!
        if (customClient != null) {
            var restLastErr: Throwable? = null
            for (tryIdx in 1..2) {
                val res = fetchHorizonConfigJsonViaRest(ctx, user, customClient)
                if (res != null) {
                    if (res.isSuccess) return res
                    restLastErr = res.exceptionOrNull() ?: restLastErr
                    val msg = restLastErr?.message.orEmpty()
                    if (msg.contains("Config not uploaded", ignoreCase = true) ||
                        msg.contains("আপলোড করা হয়নি", ignoreCase = true) ||
                        msg.contains("Permission", ignoreCase = true)
                    ) {
                        return Result.failure(restLastErr!!)
                    }
                }
                if (tryIdx == 1) {
                    try { Thread.sleep(250L) } catch (_: InterruptedException) { break }
                }
            }
            val errMsg = restLastErr?.let { formatFirestoreErrorMessage(it) }
                ?: AppLanguageManager.trMeta("Config load via proxy failed!", "Proxy দিয়ে কনফিগ লোড ব্যর্থ হয়েছে!")
            return Result.failure(IllegalStateException(errMsg))
        }

        val db = getDatabase(ctx)
        try {
            db.enableNetwork()
        } catch (_: Exception) {
        }

        val perTryMs = (timeoutMs / 2L).coerceIn(4000L, 7000L)
        var lastError: Throwable? = null

        for (attempt in 1..2) {
            try {
                val snapshot = Tasks.await(
                    db.collection(COLLECTION_CONFIG).document(DOC_HORIZON_CONFIG).get(Source.SERVER),
                    perTryMs,
                    TimeUnit.MILLISECONDS
                )
                if (snapshot == null || !snapshot.exists()) {
                    return Result.failure(
                        IllegalStateException(
                            AppLanguageManager.trMeta(
                                "Config not uploaded in Admin Panel yet!",
                                "অ্যাডমিন প্যানেল থেকে এখনো Config আপলোড করা হয়নি!"
                            )
                        )
                    )
                }
                val rawJson = snapshot.getString("configJson")
                    ?.trimStart('\uFEFF')
                    ?.trim()
                    .orEmpty()
                if (rawJson.isEmpty()) {
                    return Result.failure(
                        IllegalStateException(
                            AppLanguageManager.trMeta("Empty config in Firebase", "Firebase-এ কনফিগ খালি")
                        )
                    )
                }
                return Result.success(rawJson)
            } catch (e: Throwable) {
                lastError = e
                val fsErr = (e.cause as? FirebaseFirestoreException) ?: (e as? FirebaseFirestoreException)
                if (fsErr?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    return Result.failure(
                        IllegalStateException(
                            AppLanguageManager.trMeta(
                                "Firebase permission denied for config. Publish updated firestore.rules.",
                                "কনফিগ পড়তে Firebase Permission Denied হয়েছে। আপডেটেড firestore.rules Publish করুন।"
                            )
                        )
                    )
                }
                if (attempt == 1) {
                    val restRes = fetchHorizonConfigJsonViaRest(ctx, user)
                    if (restRes != null) {
                        if (restRes.isSuccess) return restRes
                        lastError = restRes.exceptionOrNull() ?: lastError
                        val msg = lastError?.message.orEmpty()
                        if (msg.contains("Config not uploaded", ignoreCase = true) ||
                            msg.contains("আপলোড করা হয়নি", ignoreCase = true) ||
                            msg.contains("Permission", ignoreCase = true)
                        ) {
                            return Result.failure(lastError!!)
                        }
                    }
                    try {
                        Thread.sleep(250L)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
        }

        try {
            val cachedSnap = Tasks.await(
                db.collection(COLLECTION_CONFIG).document(DOC_HORIZON_CONFIG).get(Source.CACHE),
                1500L,
                TimeUnit.MILLISECONDS
            )
            val cachedJson = cachedSnap?.getString("configJson")?.trimStart('\uFEFF')?.trim().orEmpty()
            if (cachedJson.isNotEmpty()) {
                return Result.success(cachedJson)
            }
        } catch (_: Throwable) {
        }

        val errMsg = lastError?.let { formatFirestoreErrorMessage(it) }
            ?: AppLanguageManager.trMeta("Firebase config fetch error", "Firebase থেকে কনফিগ আনতে সমস্যা")
        return Result.failure(IllegalStateException(errMsg))
    }

    fun getInstalledAppVersion(context: Context): String {
        val raw = try {
            val pkgInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            pkgInfo.versionName ?: BuildConfig.VERSION_NAME
        } catch (_: Exception) {
            BuildConfig.VERSION_NAME
        }
        return normalizeVersionString(raw).ifEmpty { BuildConfig.VERSION_NAME }
    }

    fun normalizeVersionString(raw: String?): String {
        val cleaned = raw?.trim()?.removePrefix("v")?.removePrefix("V")?.trim().orEmpty()
        if (cleaned.isEmpty()) return ""
        val parts = cleaned.split('.').mapNotNull { seg ->
            val digits = seg.trim().takeWhile { it.isDigit() }
            if (digits.isEmpty()) null else digits.toIntOrNull()?.toString()
        }
        if (parts.isEmpty()) return ""
        return parts.joinToString(".").take(32)
    }

    fun compareVersions(v1: String, v2: String): Int {
        val p1 = normalizeVersionString(v1).split('.').mapNotNull { it.toIntOrNull() }
        val p2 = normalizeVersionString(v2).split('.').mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(p1.size, p2.size)
        for (i in 0 until maxLen) {
            val a = if (i < p1.size) p1[i] else 0
            val b = if (i < p2.size) p2[i] else 0
            if (a != b) return a.compareTo(b)
        }
        return 0
    }

    fun isVersionSupported(installedVersion: String, minRequiredVersion: String): Boolean {
        val req = normalizeVersionString(minRequiredVersion)
        if (req.isEmpty()) return true
        val cur = normalizeVersionString(installedVersion)
        if (cur.isEmpty()) return true
        return compareVersions(cur, req) >= 0
    }

    fun isAppVersionAllowed(context: Context, state: ControlState = currentState): Boolean {
        if (BuildConfig.APP_EDITION == "META_IG") return true
        return isVersionSupported(getInstalledAppVersion(context), state.minAppVersion)
    }

    fun isAppAllowed(): Boolean = currentState.appEnabled

    fun isWorkAllowed(workKey: String): Boolean = currentState.isWorkAllowed(workKey)

    fun attachActivityGuard(
        activity: Activity,
        workKey: String?,
        allowSwitchWork: Boolean,
        allowQuotaExhaustedCopy: (() -> Boolean)? = null
    ): GuardHandle {
        if (BuildConfig.APP_EDITION == "META_IG") {
            return GuardHandle(listener = {}, cleanup = {})
        }
        init(activity)
        val rootContent = activity.findViewById<ViewGroup>(android.R.id.content)
        val d = activity.resources.displayMetrics.density
        val sansFont = ResourcesCompat.getFont(activity, R.font.plus_jakarta_sans)
        val monoFont = ResourcesCompat.getFont(activity, R.font.jetbrains_mono)
        val installedVersion = getInstalledAppVersion(activity)

        val overlay = FrameLayout(activity).apply {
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

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.bg_card_blue)
            setPadding((22 * d).toInt(), (26 * d).toInt(), (22 * d).toInt(), (26 * d).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply {
                marginStart = (22 * d).toInt()
                marginEnd = (22 * d).toInt()
            }
        }

        val tvBadge = TextView(activity).apply {
            text = AppLanguageManager.trMeta("ADMIN CONTROL", "অ্যাডমিন কন্ট্রোল")
            textSize = 11f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_badge_rose)
            setTypeface(monoFont, Typeface.BOLD)
            setPadding((14 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (14 * d).toInt() }
        }
        card.addView(tvBadge)

        val tvTitle = TextView(activity).apply {
            text = AppLanguageManager.trMeta("APP TEMPORARILY OFF", "অ্যাপ সাময়িকভাবে বন্ধ")
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FFFFFF"))
            setTypeface(sansFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        card.addView(tvTitle)

        val tvMessage = TextView(activity).apply {
            text = AppLanguageManager.trSys(
                "Admin has temporarily turned off the app.",
                "অ্যাডমিন সাময়িকভাবে অ্যাপটি বন্ধ রেখেছেন।"
            )
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#CBD5E1"))
            typeface = sansFont
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (18 * d).toInt() }
        }
        card.addView(tvMessage)

        val tvLiveHint = TextView(activity).apply {
            text = AppLanguageManager.trSys(
                "● Firestore Real-time Sync • Opens automatically once enabled",
                "● Firestore Real-time Sync • চালু হলে অটোমেটিক খুলে যাবে"
            )
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#22D3EE"))
            setTypeface(monoFont, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (16 * d).toInt() }
        }
        card.addView(tvLiveHint)

        val btnDownloadUpdate = Button(activity).apply {
            text = AppLanguageManager.trMeta("⬇️ DOWNLOAD UPDATE APK", "⬇️ আপডেট APK ডাউনলোড")
            contentDescription = AppLanguageManager.trMeta("Download updated APK", "নতুন আপডেট APK ডাউনলোড করুন")
            textSize = 13.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply { bottomMargin = (10 * d).toInt() }
            setOnClickListener {
                val url = currentState.updateUrl.trim()
                if (url.startsWith("http://", true) || url.startsWith("https://", true)) {
                    try {
                        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    } catch (_: Exception) {
                        Toast.makeText(
                            activity,
                            AppLanguageManager.trSys(
                                "Could not open download link: $url",
                                "ডাউনলোড লিংক ওপেন করা যায়নি: $url"
                            ),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                } else {
                    Toast.makeText(
                        activity,
                        AppLanguageManager.trSys(
                            "Admin has not set a download link yet.",
                            "অ্যাডমিন এখনো ডাউনলোড লিংক সেট করেননি।"
                        ),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        card.addView(btnDownloadUpdate)

        val btnCopyEmail = Button(activity).apply {
            text = AppLanguageManager.trMeta("📋 COPY MY EMAIL", "📋 আমার Email কপি করুন")
            contentDescription = AppLanguageManager.trMeta(
                "Copy your login email for admin approval",
                "অ্যাডমিন অ্যাপ্রুভালের জন্য আপনার Email কপি করুন"
            )
            textSize = 12.5f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_indigo)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply { bottomMargin = (10 * d).toInt() }
            setOnClickListener {
                val em = normalizeEmailKey(Firebase.auth.currentUser?.email)
                if (em.isNotBlank()) {
                    try {
                        val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("Approval Email", em))
                        Toast.makeText(
                            activity,
                            AppLanguageManager.trSys(
                                "✅ Email copied: $em",
                                "✅ Email কপি হয়েছে: $em"
                            ),
                            Toast.LENGTH_SHORT
                        ).show()
                    } catch (_: Exception) {
                    }
                }
            }
        }
        card.addView(btnCopyEmail)

        val btnSignOut = Button(activity).apply {
            text = AppLanguageManager.trSys("🚪 SIGN OUT / SWITCH ACCOUNT", "🚪 SIGN OUT / অন্য অ্যাকাউন্ট")
            contentDescription = AppLanguageManager.trMeta("Sign out of account", "অ্যাকাউন্ট থেকে লগআউট করুন")
            textSize = 12.5f
            setTextColor(Color.parseColor("#FDA4AF"))
            setBackgroundResource(R.drawable.bg_badge_rose)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply { bottomMargin = (10 * d).toInt() }
            setOnClickListener {
                Firebase.auth.signOut()
                stopFirestoreListeners()
                val intent = Intent(activity, WorkSelectorActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                }
                activity.startActivity(intent)
                activity.finish()
            }
        }
        card.addView(btnSignOut)

        val btnSwitch = Button(activity).apply {
            text = AppLanguageManager.trMeta("⇄ Switch Work", "⇄ কাজ পরিবর্তন")
            textSize = 13f
            setTextColor(Color.parseColor("#FFFFFF"))
            setBackgroundResource(R.drawable.bg_btn_solid_blue)
            setTypeface(sansFont, Typeface.BOLD)
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * d).toInt()
            ).apply { bottomMargin = (10 * d).toInt() }
            setOnClickListener {
                activity.startActivity(
                    Intent(activity, WorkSelectorActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                )
            }
        }
        card.addView(btnSwitch)

        val btnRetry = Button(activity).apply {
            text = AppLanguageManager.trMeta("↻ CHECK STATUS NOW", "↻ এখনই স্ট্যাটাস চেক করুন")
            textSize = 12f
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
            setOnClickListener { refreshNow() }
        }
        card.addView(btnRetry)

        overlay.addView(card)
        rootContent.addView(overlay)

        val needsMetaIgApproval = isMetaIgWorkKey(workKey) && BuildConfig.APP_EDITION != "META_IG"
        val needsHorizonApproval = isHorizonSuiteWorkKey(workKey)
        val evaluateOverlay: (ControlState) -> Unit = { state ->
            if (!activity.isFinishing && !activity.isDestroyed) {
                btnDownloadUpdate.text = AppLanguageManager.trMeta("⬇️ DOWNLOAD UPDATE APK", "⬇️ আপডেট APK ডাউনলোড")
                btnDownloadUpdate.contentDescription = AppLanguageManager.trMeta("Download updated APK", "নতুন আপডেট APK ডাউনলোড করুন")
                btnCopyEmail.text = AppLanguageManager.trMeta("📋 COPY MY EMAIL", "📋 আমার Email কপি করুন")
                btnCopyEmail.contentDescription = AppLanguageManager.trMeta(
                    "Copy your login email for admin approval",
                    "অ্যাডমিন অ্যাপ্রুভালের জন্য আপনার Email কপি করুন"
                )
                btnSignOut.text = AppLanguageManager.trSys("🚪 SIGN OUT / SWITCH ACCOUNT", "🚪 SIGN OUT / অন্য অ্যাকাউন্ট")
                btnSwitch.text = AppLanguageManager.trMeta("⇄ Switch Work", "⇄ কাজ পরিবর্তন")
                btnRetry.text = AppLanguageManager.trMeta("↻ CHECK STATUS NOW", "↻ এখনই স্ট্যাটাস চেক করুন")

                val lockState = currentDeviceLockState
                val versionAllowed = isVersionSupported(installedVersion, state.minAppVersion)
                val metaIgBlocked = needsMetaIgApproval && !hasMetaIgEmailApproval()
                val em = normalizeEmailKey(Firebase.auth.currentUser?.email).ifBlank {
                    AppLanguageManager.trMeta("No Email", "Email নেই")
                }
                val recHorizon = currentHorizonApproval
                val canHoldForCopy = allowQuotaExhaustedCopy?.invoke() == true &&
                    lockState.isAuthorized &&
                    !lockState.isBanned &&
                    Firebase.auth.currentUser?.isEmailVerified == true &&
                    recHorizon != null &&
                    recHorizon.email == em &&
                    recHorizon.active
                val horizonBlocked = needsHorizonApproval && !hasHorizonSuiteEmailApproval() && !canHoldForCopy
                when {
                    lockState.isBanned && BuildConfig.APP_EDITION != "FB" && BuildConfig.APP_EDITION != "META_IG" -> {
                        tvBadge.text = AppLanguageManager.trMeta("ACCOUNT BANNED", "অ্যাকাউন্ট ব্যান্ড")
                        tvTitle.text = AppLanguageManager.trSys(
                            "🚫 ACCOUNT BANNED!",
                            "🚫 অ্যাকাউন্ট ব্যান্ড করা হয়েছে!"
                        )
                        val boundInfo = lockState.boundDeviceId.ifBlank { "Unknown" }
                        val curInfo = lockState.currentDeviceId.ifBlank { "Unknown" }
                        val reason = lockState.banReason.ifBlank {
                            AppLanguageManager.trSys(
                                "This account was banned for attempting to log in on multiple devices with one Gmail.",
                                "একটি Gmail দিয়ে একাধিক মোবাইলে লগইন চেষ্টা করার কারণে এই অ্যাকাউন্টটি ব্যান্ড করা হয়েছে।"
                            )
                        }
                        val emailLabel = AppLanguageManager.trMeta("Email", "ইমেইল")
                        val firstDevLabel = AppLanguageManager.trMeta("First Device", "প্রথম ডিভাইস")
                        val thisDevLabel = AppLanguageManager.trMeta("This Device", "বর্তমান ডিভাইস")
                        tvMessage.text =
                            "$reason\n\n📧 $emailLabel: $em\n🔒 $firstDevLabel: $boundInfo\n📱 $thisDevLabel: $curInfo"
                        tvLiveHint.text = AppLanguageManager.trSys(
                            "● 1 Gmail = 1 Device Policy • This account is locked across all devices",
                            "● 1 Gmail = 1 Device Policy • সব ডিভাইস থেকেই এই অ্যাকাউন্ট লক করা হয়েছে"
                        )
                        btnDownloadUpdate.visibility = View.GONE
                        btnCopyEmail.visibility = View.GONE
                        btnSwitch.visibility = View.GONE
                        btnSignOut.visibility = View.VISIBLE
                        overlay.visibility = View.VISIBLE
                        overlay.bringToFront()
                    }
                    !versionAllowed -> {
                        val minVer = normalizeVersionString(state.minAppVersion).ifEmpty { state.minAppVersion }
                        tvBadge.text = AppLanguageManager.trMeta("UPDATE REQUIRED", "আপডেট প্রয়োজন")
                        tvTitle.text = AppLanguageManager.trSys(
                            "New Update Available (v$minVer)",
                            "নতুন আপডেট এসেছে (v$minVer)"
                        )
                        val rawUpdateMsg = state.updateMessage.trim()
                        val customMsg = if (rawUpdateMsg.isBlank() || rawUpdateMsg == DEFAULT_UPDATE_MESSAGE) {
                            AppLanguageManager.trSys(
                                "A new version of the app is available! Please download and install the new APK to continue.",
                                DEFAULT_UPDATE_MESSAGE
                            )
                        } else {
                            rawUpdateMsg
                        }
                        tvMessage.text = AppLanguageManager.trSys(
                            "$customMsg\n\nYour Version: v$installedVersion  •  New Version: v$minVer",
                            "$customMsg\n\nআপনার ভার্সন: v$installedVersion  •  নতুন ভার্সন: v$minVer"
                        )
                        tvLiveHint.text = AppLanguageManager.trSys(
                            "● Old version disabled • Install the new APK to continue",
                            "● পুরোনো ভার্সন বন্ধ করা হয়েছে • নতুন APK ইনস্টল করলে চালু হবে"
                        )
                        val hasLink = state.updateUrl.trim().let {
                            it.startsWith("http://", true) || it.startsWith("https://", true)
                        }
                        btnDownloadUpdate.visibility = if (hasLink) View.VISIBLE else View.GONE
                        btnCopyEmail.visibility = View.GONE
                        btnSwitch.visibility = View.GONE
                        btnSignOut.visibility = View.GONE
                        overlay.visibility = View.VISIBLE
                        overlay.bringToFront()
                    }
                    !state.appEnabled -> {
                        tvBadge.text = AppLanguageManager.trMeta("FULL APP OFF", "সম্পূর্ণ অ্যাপ বন্ধ")
                        val rawTitle = state.appOffTitle.trim()
                        tvTitle.text = if (rawTitle.isBlank() || rawTitle == "APP TEMPORARILY OFF") {
                            AppLanguageManager.trMeta("APP TEMPORARILY OFF", "অ্যাপ সাময়িকভাবে বন্ধ")
                        } else {
                            rawTitle
                        }
                        val rawAppOff = state.appOffMessage.trim()
                        val defaultBnAppOff = "অ্যাডমিন সাময়িকভাবে অ্যাপটি বন্ধ রেখেছেন। চালু হলে অটোমেটিক খুলে যাবে।"
                        tvMessage.text = if (rawAppOff.isBlank() || rawAppOff == defaultBnAppOff) {
                            AppLanguageManager.trSys(
                                "Admin has temporarily turned off the app. It will open automatically once re-enabled.",
                                defaultBnAppOff
                            )
                        } else {
                            rawAppOff
                        }
                        tvLiveHint.text = AppLanguageManager.trSys(
                            "● Firestore Real-time Sync • Opens automatically once enabled",
                            "● Firestore Real-time Sync • চালু হলে অটোমেটিক খুলে যাবে"
                        )
                        btnDownloadUpdate.visibility = View.GONE
                        btnCopyEmail.visibility = View.GONE
                        btnSwitch.visibility = View.GONE
                        btnSignOut.visibility = View.GONE
                        overlay.visibility = View.VISIBLE
                        overlay.bringToFront()
                    }
                    workKey != null && !state.isWorkAllowed(workKey) -> {
                        tvBadge.text = if (!state.allWorksEnabled) {
                            AppLanguageManager.trMeta("ALL WORK OFF", "সব কাজ বন্ধ")
                        } else {
                            AppLanguageManager.trMeta("WORK OFF", "কাজ বন্ধ")
                        }
                        val workLabel = when (workKey) {
                            WORK_FACEBOOK -> AppLanguageManager.trMeta("WORK FACEBOOK OFF", "ফেসবুক কাজ বন্ধ")
                            WORK_FB_OLD -> AppLanguageManager.trMeta("OLD FACEBOOK OFF", "ওল্ড ফেসবুক বন্ধ")
                            WORK_FB_NEW -> AppLanguageManager.trMeta("NEW FACEBOOK OFF", "নিউ ফেসবুক বন্ধ")
                            WORK_META -> AppLanguageManager.trMeta("META WORK OFF", "মেটা কাজ বন্ধ")
                            WORK_INSTAGRAM -> AppLanguageManager.trMeta("META TO IG OFF", "মেটা টু আইজি বন্ধ")
                            WORK_META_AI -> AppLanguageManager.trMeta("META AI OFF", "মেটা এআই বন্ধ")
                            WORK_META_CREATOR -> AppLanguageManager.trMeta("META CREATOR OFF", "মেটা ক্রিয়েটর বন্ধ")
                            WORK_META_AI_PAID -> AppLanguageManager.trMeta("META AI PAID OFF", "মেটা এআই পেইড বন্ধ")
                            WORK_NUMBER_META_V165 -> AppLanguageManager.trMeta("NUMBER META V165 OFF", "নাম্বার মেটা V165 বন্ধ")
                            WORK_META_CREATE_7 -> AppLanguageManager.trMeta("7. META CREATE OFF", "৭. মেটা ক্রিয়েট বন্ধ")
                            WORK_IG_CREATE_8 -> AppLanguageManager.trMeta("8. IG CREATE OFF", "৮. আইজি ক্রিয়েট বন্ধ")
                            WORK_META_CREATE_X68 -> AppLanguageManager.trMeta("9. META CREATE X68 OFF", "৯. মেটা X68 বন্ধ")
                            WORK_HORIZON_META_10 -> AppLanguageManager.trMeta("3. META AI ULTRA PRO MAX OFF", "৩. মেটা এআই আল্ট্রা প্রো ম্যাক্স বন্ধ")
                            WORK_AI_CHAT -> AppLanguageManager.trMeta("AI CHAT OFF", "এআই চ্যাট বন্ধ")
                            WORK_META_IG_ANY -> AppLanguageManager.trMeta("META & IG OFF", "মেটা ও আইজি বন্ধ")
                            else -> AppLanguageManager.trMeta("WORK TEMPORARILY OFF", "কাজ সাময়িকভাবে বন্ধ")
                        }
                        tvTitle.text = if (!state.allWorksEnabled) {
                            AppLanguageManager.trMeta("ALL WORKS PAUSED", "সব কাজ পজ করা হয়েছে")
                        } else {
                            workLabel
                        }
                        val rawWorkOff = state.workOffMessage.trim()
                        val defaultBnWorkOff = "এই কাজটি বর্তমানে অ্যাডমিন বন্ধ রেখেছেন।"
                        tvMessage.text = if (rawWorkOff.isBlank() || rawWorkOff == defaultBnWorkOff) {
                            AppLanguageManager.trSys(
                                "This work is currently paused by Admin. It will reopen automatically once enabled.",
                                "এই কাজটি বর্তমানে অ্যাডমিন বন্ধ রেখেছেন। চালু হলে অটোমেটিক খুলে যাবে।"
                            )
                        } else {
                            rawWorkOff
                        }
                        tvLiveHint.text = AppLanguageManager.trSys(
                            "● Firestore Real-time Sync • Opens automatically once enabled",
                            "● Firestore Real-time Sync • চালু হলে অটোমেটিক খুলে যাবে"
                        )
                        btnDownloadUpdate.visibility = View.GONE
                        btnCopyEmail.visibility = View.GONE
                        btnSignOut.visibility = View.GONE
                        btnSwitch.visibility = if (allowSwitchWork) View.VISIBLE else View.GONE
                        overlay.visibility = View.VISIBLE
                        overlay.bringToFront()
                    }
                    metaIgBlocked -> {
                        tvBadge.text = AppLanguageManager.trMeta("APPROVAL REQUIRED", "অ্যাপ্রুভাল প্রয়োজন")
                        tvTitle.text = AppLanguageManager.trMeta("🔒 META & IG LOCKED", "🔒 মেটা ও আইজি লক করা")
                        tvMessage.text = when {
                            !lockState.isLoaded || !isMetaIgApprovalLoaded ->
                                AppLanguageManager.trSys(
                                    "Verifying your device and Email Approval...\n\nEmail: $em",
                                    "আপনার ডিভাইস ও Email Approval যাচাই করা হচ্ছে...\n\nEmail: $em"
                                )
                            !lockState.isAuthorized ->
                                AppLanguageManager.trSys(
                                    "Device verification incomplete.\n\n${lockState.errorMessage ?: "Check your internet connection and tap CHECK STATUS NOW."}",
                                    "ডিভাইস যাচাই সম্পন্ন হয়নি।\n\n${lockState.errorMessage ?: "ইন্টারনেট সংযোগ চেক করে CHECK STATUS NOW চাপুন।"}"
                                )
                            else ->
                                AppLanguageManager.trSys(
                                    "Admin Email Approval is required to use 2. META & IG.\n\nYour Email: $em\n\nOnce Admin approves from the Admin Panel, Lifetime access will unlock automatically.",
                                    "2. META & IG ব্যবহার করতে Admin Email Approval লাগবে।\n\nআপনার Email: $em\n\nঅ্যাডমিন প্যানেল থেকে Approve করলে সাথে সাথে Lifetime অ্যাক্সেস চালু হয়ে যাবে।"
                                )
                        }
                        tvLiveHint.text = AppLanguageManager.trSys(
                            "● Lifetime Email Approval • Unlocks automatically once Admin approves",
                            "● Lifetime Email Approval • অ্যাডমিন Approve করলেই অটো আনলক হবে"
                        )
                        btnDownloadUpdate.visibility = View.GONE
                        btnCopyEmail.visibility = View.VISIBLE
                        btnSignOut.visibility = View.GONE
                        btnSwitch.visibility = if (allowSwitchWork) View.VISIBLE else View.GONE
                        overlay.visibility = View.VISIBLE
                        overlay.bringToFront()
                    }
                    horizonBlocked -> {
                        val rec = currentHorizonApproval
                        tvBadge.text = if (rec != null && rec.email == em) {
                            when {
                                !rec.active -> AppLanguageManager.trMeta("APPROVAL PAUSED", "অ্যাপ্রুভাল পজড")
                                !rec.isLifetime && rec.expiresAtMs <= currentTrustedTimeMs() ->
                                    AppLanguageManager.trMeta("EXPIRED", "মেয়াদ শেষ")
                                rec.accountLimit > 0 && rec.accountsUsed >= rec.accountLimit ->
                                    AppLanguageManager.trMeta("LIMIT REACHED", "লিমিট শেষ")
                                rec.dailyLimit > 0 && rec.effectiveDailyUsed() >= rec.dailyLimit ->
                                    AppLanguageManager.trMeta("DAILY LIMIT FULL", "ডেইলি লিমিট শেষ")
                                else -> AppLanguageManager.trMeta("APPROVAL REQUIRED", "অ্যাপ্রুভাল প্রয়োজন")
                            }
                        } else {
                            AppLanguageManager.trMeta("APPROVAL REQUIRED", "অ্যাপ্রুভাল প্রয়োজন")
                        }
                        tvTitle.text = AppLanguageManager.trMeta(
                            "🔒 META AI ULTRA PRO MAX LOCKED",
                            "🔒 মেটা এআই আল্ট্রা প্রো ম্যাক্স লক করা"
                        )
                        tvMessage.text = when {
                            !lockState.isLoaded || !isHorizonApprovalLoaded ->
                                AppLanguageManager.trSys(
                                    "Verifying your device and META AI ULTRA PRO MAX Approval...\n\nEmail: $em",
                                    "আপনার ডিভাইস ও META AI ULTRA PRO MAX Approval যাচাই করা হচ্ছে...\n\nEmail: $em"
                                )
                            !lockState.isAuthorized ->
                                AppLanguageManager.trSys(
                                    "Device verification incomplete.\n\n${lockState.errorMessage ?: "Check your internet connection and tap CHECK STATUS NOW."}",
                                    "ডিভাইস যাচাই সম্পন্ন হয়নি।\n\n${lockState.errorMessage ?: "ইন্টারনেট সংযোগ চেক করে CHECK STATUS NOW চাপুন।"}"
                                )
                            rec != null && rec.email == em -> {
                                val reason = rec.horizonLockReasonBangla().ifBlank {
                                    AppLanguageManager.trSys(
                                        "Admin must enable or renew your Approval from the Admin Panel.",
                                        "অ্যাডমিন প্যানেল থেকে Approval চালু/রিনিউ করতে হবে।"
                                    )
                                }
                                "$reason\n\n📧 Email: $em\n📊 ${rec.horizonSummaryLine()}"
                            }
                            else ->
                                AppLanguageManager.trSys(
                                    "Admin Email Approval is required to use 3. META AI ULTRA PRO MAX.\n\nYour Email: $em\n\nOnce Admin approves from the Admin Panel, it will unlock immediately.",
                                    "3. META AI ULTRA PRO MAX ব্যবহার করতে Admin Email Approval লাগবে।\n\nআপনার Email: $em\n\nঅ্যাডমিন প্যানেল থেকে Approve করলে সাথে সাথে চালু হয়ে যাবে।"
                                )
                        }
                        tvLiveHint.text = if (rec != null && rec.dailyLimit > 0 && rec.effectiveDailyUsed() >= rec.dailyLimit && rec.isTimeValid()) {
                            AppLanguageManager.trSys(
                                "● Daily limit resets automatically after 12:00 AM",
                                "● রাত ১২:০০ টার পর (12:00 AM) ডেইলি লিমিট অটো আনলক হবে"
                            )
                        } else {
                            AppLanguageManager.trSys(
                                "● Live Limit & Expiry Sync • Auto-unlocks when Admin approves/renews",
                                "● Live Limit & Expiry Sync • অ্যাডমিন Approve/Renew করলেই অটো আনলক হবে"
                            )
                        }
                        btnDownloadUpdate.visibility = View.GONE
                        btnCopyEmail.visibility = View.VISIBLE
                        btnSignOut.visibility = View.GONE
                        btnSwitch.visibility = if (allowSwitchWork) View.VISIBLE else View.GONE
                        overlay.visibility = View.VISIBLE
                        overlay.bringToFront()
                    }
                    else -> {
                        btnDownloadUpdate.visibility = View.GONE
                        btnCopyEmail.visibility = View.GONE
                        btnSignOut.visibility = View.GONE
                        overlay.visibility = View.GONE
                    }
                }
            }
        }

        val listener: (ControlState) -> Unit = { state -> evaluateOverlay(state) }
        val approvalListener: (MetaPaidApprovalRecord?) -> Unit = { _ ->
            evaluateOverlay(currentState)
        }
        val horizonListener: (MetaPaidApprovalRecord?) -> Unit = { _ ->
            evaluateOverlay(currentState)
        }
        val lockListener: (DeviceLockState) -> Unit = { _ ->
            evaluateOverlay(currentState)
        }

        addListener(listener)
        addDeviceLockListener(lockListener)
        if (needsMetaIgApproval) {
            addMetaPaidApprovalListener(approvalListener)
        }
        if (needsHorizonApproval) {
            addHorizonApprovalListener(horizonListener)
        }
        return GuardHandle(listener) {
            removeDeviceLockListener(lockListener)
            if (needsMetaIgApproval) {
                removeMetaPaidApprovalListener(approvalListener)
            }
            if (needsHorizonApproval) {
                removeHorizonApprovalListener(horizonListener)
            }
            mainHandler.post {
                try {
                    rootContent.removeView(overlay)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun applyControlSnapshot(context: Context, snapshot: DocumentSnapshot) {
        val prev = currentState
        val updatedAtMillis = snapshot.getTimestamp(
            "updatedAt",
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
        )?.toDate()?.time ?: (snapshot.get("updatedAt") as? Number)?.toLong() ?: 0L
        updateServerClockAnchor(updatedAtMillis)

        val next = ControlState(
            appEnabled = snapshot.getBoolean("appEnabled") ?: true,
            appOffTitle = snapshot.getString("appOffTitle") ?: prev.appOffTitle,
            appOffMessage = snapshot.getString("appOffMessage") ?: prev.appOffMessage,
            allWorksEnabled = snapshot.getBoolean("allWorksEnabled") ?: true,
            workFacebookEnabled = snapshot.getBoolean("workFacebookEnabled") ?: true,
            workFbOldEnabled = snapshot.getBoolean("workFbOldEnabled") ?: true,
            workFbNewEnabled = snapshot.getBoolean("workFbNewEnabled") ?: true,
            workMetaEnabled = snapshot.getBoolean("workMetaEnabled") ?: true,
            workInstagramEnabled = snapshot.getBoolean("workInstagramEnabled") ?: true,
            workMetaAiEnabled = snapshot.getBoolean("workMetaAiEnabled") ?: true,
            workMetaCreatorEnabled = snapshot.getBoolean("workMetaCreatorEnabled") ?: true,
            workMetaAiPaidEnabled = snapshot.getBoolean("workMetaAiPaidEnabled") ?: true,
            workNumberMetaV165Enabled = snapshot.getBoolean("workNumberMetaV165Enabled") ?: true,
            workMetaCreate7Enabled = snapshot.getBoolean("workMetaCreate7Enabled") ?: true,
            workIgCreate8Enabled = snapshot.getBoolean("workIgCreate8Enabled") ?: true,
            workMetaCreateX68Enabled = snapshot.getBoolean("workMetaCreateX68Enabled") ?: true,
            workHorizonMeta10Enabled = snapshot.getBoolean("workHorizonMeta10Enabled") ?: true,
            workAiChatEnabled = snapshot.getBoolean("workAiChatEnabled") ?: true,
            workOffMessage = snapshot.getString("workOffMessage") ?: prev.workOffMessage,
            minAppVersion = snapshot.getString("minAppVersion")?.takeIf { it.isNotBlank() } ?: prev.minAppVersion,
            updateMessage = snapshot.getString("updateMessage") ?: prev.updateMessage,
            updateUrl = snapshot.getString("updateUrl") ?: prev.updateUrl,
            horizonProxyEnabled = snapshot.getBoolean("horizonProxyEnabled") ?: false,
            horizonProxyHost = snapshot.getString("horizonProxyHost")?.trim().orEmpty(),
            horizonProxyPort = (snapshot.get("horizonProxyPort") as? Number)?.toInt()?.coerceIn(0, 65535) ?: 0,
            horizonProxyUser = snapshot.getString("horizonProxyUser")?.trim().orEmpty(),
            horizonProxyPass = snapshot.getString("horizonProxyPass").orEmpty(),
            updatedAt = updatedAtMillis
        )

        if (next != prev) {
            currentState = next
            saveCachedState(context, next)
            enforceOverlayStopIfNeeded(context, next)
            notifyListeners(next)
        } else {
            enforceOverlayStopIfNeeded(context, next)
        }
    }

    private fun applyNoticeSnapshot(context: Context, snapshot: DocumentSnapshot) {
        val sentAtMillis = snapshot.getTimestamp(
            "sentAt",
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
        )?.toDate()?.time ?: (snapshot.get("sentAt") as? Number)?.toLong() ?: 0L
        updateServerClockAnchor(sentAtMillis)

        val notice = NoticeData(
            noticeId = (snapshot.getString("noticeId") ?: "").trim(),
            title = (snapshot.getString("title") ?: "").trim(),
            body = (snapshot.getString("body") ?: "").trim(),
            link = (snapshot.getString("link") ?: "").trim(),
            active = snapshot.getBoolean("active") ?: false,
            sentAt = sentAtMillis
        )

        if (!notice.active || notice.noticeId.isEmpty()) return
        if (notice.title.isEmpty() && notice.body.isEmpty()) return

        deliverNoticeOncePerDevice(context, notice)
    }

    private fun enforceOverlayStopIfNeeded(context: Context, state: ControlState) {
        val versionAllowed = isAppVersionAllowed(context, state)
        if ((!versionAllowed || !state.isWorkAllowed(WORK_FB_OLD)) && BgOverlayService.isRunning) {
            try {
                val stopIntent = Intent(context, BgOverlayService::class.java).apply {
                    action = BgOverlayService.ACTION_STOP
                }
                context.startService(stopIntent)
            } catch (_: Exception) {
            }
        }
        if ((!versionAllowed || !state.isWorkAllowed(WORK_FB_NEW)) && NewFbOverlayService.isRunning) {
            try {
                val stopIntent = Intent(context, NewFbOverlayService::class.java).apply {
                    action = NewFbOverlayService.ACTION_STOP
                }
                context.startService(stopIntent)
            } catch (_: Exception) {
            }
        }
    }

    @Synchronized
    private fun deliverNoticeOncePerDevice(context: Context, notice: NoticeData) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastId = prefs.getString(KEY_LAST_NOTICE_ID, "") ?: ""
        if (lastId == notice.noticeId) return

        val seenCsv = prefs.getString(KEY_SEEN_NOTICE_IDS, "") ?: ""
        val seenList = seenCsv.split(",").filter { it.isNotBlank() }.toMutableList()
        if (seenList.contains(notice.noticeId)) return

        seenList.add(notice.noticeId)
        while (seenList.size > 100) {
            seenList.removeAt(0)
        }
        prefs.edit()
            .putString(KEY_LAST_NOTICE_ID, notice.noticeId)
            .putString(KEY_SEEN_NOTICE_IDS, seenList.joinToString(","))
            .commit()

        showTopBarNotification(context, notice)
    }

    private fun showTopBarNotification(context: Context, notice: NoticeData) {
        try {
            ensureNoticeChannel(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val clickIntent = if (
                notice.link.startsWith("https://", ignoreCase = true) ||
                notice.link.startsWith("http://", ignoreCase = true)
            ) {
                Intent(Intent.ACTION_VIEW, Uri.parse(notice.link)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent(context, WorkSelectorActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                }
            }

            val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
            val reqCode = (notice.noticeId.hashCode() and 0x7FFFFFFF)
            val pendingIntent = PendingIntent.getActivity(context, reqCode, clickIntent, piFlags)

            val largeIcon = try {
                BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher)
            } catch (_: Exception) {
                null
            }

            val title = notice.title.ifBlank { "SMART EARNING Z" }
            val text = notice.body.ifBlank { title }

            val builder = NotificationCompat.Builder(context, NOTICE_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setAutoCancel(true)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setContentIntent(pendingIntent)

            if (largeIcon != null) {
                builder.setLargeIcon(largeIcon)
            }

            val notifId = 9000 + (reqCode % 50000)
            nm.notify(notifId, builder.build())
        } catch (_: Exception) {
        }
    }

    private fun ensureNoticeChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(NOTICE_CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    NOTICE_CHANNEL_ID,
                    NOTICE_CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Important announcements and alerts from Smart Earning Z"
                    enableLights(true)
                    enableVibration(true)
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun parsePaidApprovalDoc(snapshot: DocumentSnapshot?): MetaPaidApprovalRecord? {
        if (snapshot == null || !snapshot.exists()) return null
        val email = normalizeEmailKey(snapshot.getString("email") ?: snapshot.id)
        if (email.isEmpty()) return null
        val approvedAtMs = snapshot.getTimestamp(
            "approvedAt",
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
        )?.toDate()?.time ?: 0L
        val expiresAtMs = snapshot.getTimestamp("expiresAt")?.toDate()?.time ?: 0L
        return MetaPaidApprovalRecord(
            email = email,
            userName = snapshot.getString("userName") ?: "",
            durationValue = (snapshot.get("durationValue") as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
            durationUnit = (snapshot.getString("durationUnit") ?: UNIT_HOUR).uppercase(Locale.US),
            isLifetime = snapshot.getBoolean("isLifetime") ?: false,
            accountLimit = (snapshot.get("accountLimit") as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
            accountsUsed = (snapshot.get("accountsUsed") as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
            approvedAtMs = approvedAtMs,
            expiresAtMs = expiresAtMs,
            active = snapshot.getBoolean("active") ?: false,
            dailyLimit = (snapshot.get("dailyLimit") as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
            dailyUsed = (snapshot.get("dailyUsed") as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
            dailyDateKey = snapshot.getString("dailyDateKey")?.trim().orEmpty()
        )
    }

    private fun applyPaidApprovalSnapshot(snapshot: DocumentSnapshot?) {
        val parsed = parsePaidApprovalDoc(snapshot)
        if (parsed != null && parsed.approvedAtMs > 0L && parsed.approvedAtMs > serverClockAnchorMs) {
            updateServerClockAnchor(parsed.approvedAtMs)
        }
        val changed = parsed != currentMetaPaidApproval || !isMetaIgApprovalLoaded
        currentMetaPaidApproval = parsed
        isMetaIgApprovalLoaded = true
        if (changed) {
            notifyPaidApprovalListeners(parsed)
        }
    }

    private fun applyHorizonApprovalParsed(
        parsed: MetaPaidApprovalRecord?,
        fromServer: Boolean = true
    ) {
        if (parsed != null && parsed.approvedAtMs > 0L && parsed.approvedAtMs > serverClockAnchorMs) {
            updateServerClockAnchor(parsed.approvedAtMs)
        }
        val prev = currentHorizonApproval
        if (!fromServer && hasHorizonServerSnapshot && prev != null && parsed != null &&
            prev.email == parsed.email &&
            prev.approvedAtMs == parsed.approvedAtMs &&
            prev.accountLimit == parsed.accountLimit &&
            prev.dailyLimit == parsed.dailyLimit &&
            parsed.accountsUsed < prev.accountsUsed
        ) {
            // Ignore stale offline cache snapshot trying to roll back a fresher server count
            return
        }
        if (fromServer) {
            hasHorizonServerSnapshot = true
        }
        val changed = parsed != currentHorizonApproval || !isHorizonApprovalLoaded
        currentHorizonApproval = parsed
        isHorizonApprovalLoaded = true
        if (changed) {
            notifyHorizonApprovalListeners(parsed)
        }
    }

    private fun applyHorizonApprovalSnapshot(
        snapshot: DocumentSnapshot?,
        fromServerOverride: Boolean? = null
    ) {
        val lastUsedMs = snapshot?.getTimestamp("lastUsedAt")?.toDate()?.time ?: 0L
        if (lastUsedMs > serverClockAnchorMs) {
            updateServerClockAnchor(lastUsedMs)
        }
        val isFromServer = fromServerOverride ?: (snapshot == null || !snapshot.metadata.isFromCache)
        applyHorizonApprovalParsed(parsePaidApprovalDoc(snapshot), fromServer = isFromServer)
    }

    private fun parsePaidTrialDoc(snapshot: DocumentSnapshot?, fallbackEmail: String = ""): MetaPaidTrialRecord? {
        if (snapshot == null || !snapshot.exists()) return null
        val email = normalizeEmailKey(snapshot.getString("email") ?: snapshot.id.ifBlank { fallbackEmail })
        if (email.isEmpty()) return null
        val createdMs = snapshot.getTimestamp(
            "createdAt",
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
        )?.toDate()?.time ?: 0L
        val updatedMs = snapshot.getTimestamp(
            "updatedAt",
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
        )?.toDate()?.time ?: 0L
        val limit = (snapshot.get("trialLimit") as? Number)?.toInt()?.coerceIn(1, META_PAID_FREE_TRIAL_LIMIT)
            ?: META_PAID_FREE_TRIAL_LIMIT
        val used = (snapshot.get("trialUsed") as? Number)?.toInt()?.coerceIn(0, limit) ?: 0
        return MetaPaidTrialRecord(
            email = email,
            trialLimit = limit,
            trialUsed = used,
            createdAtMs = createdMs,
            updatedAtMs = updatedMs
        )
    }

    private fun applyPaidTrialSnapshot(snapshot: DocumentSnapshot?) {
        val emailKey = normalizeEmailKey(Firebase.auth.currentUser?.email)
        val parsed = parsePaidTrialDoc(snapshot, emailKey)
        if (parsed != null && parsed.updatedAtMs > 0L && parsed.updatedAtMs > serverClockAnchorMs) {
            updateServerClockAnchor(parsed.updatedAtMs)
        }
        val changed = parsed != currentMetaPaidTrial || !isMetaPaidTrialLoaded
        currentMetaPaidTrial = parsed
        isMetaPaidTrialLoaded = true
        if (changed) {
            notifyPaidApprovalListeners(currentMetaPaidApproval)
        }
    }

    private fun parseV165ApprovalDoc(snapshot: DocumentSnapshot?): V165ApprovalRecord? {
        if (snapshot == null || !snapshot.exists()) return null
        val email = normalizeEmailKey(snapshot.getString("email") ?: snapshot.id)
        if (email.isEmpty()) return null
        val approvedAtMs = snapshot.getTimestamp(
            "approvedAt",
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
        )?.toDate()?.time ?: 0L
        val expiresAtMs = snapshot.getTimestamp("expiresAt")?.toDate()?.time ?: 0L
        return V165ApprovalRecord(
            email = email,
            userName = snapshot.getString("userName") ?: "",
            durationValue = (snapshot.get("durationValue") as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
            durationUnit = (snapshot.getString("durationUnit") ?: UNIT_HOUR).uppercase(Locale.US),
            isLifetime = snapshot.getBoolean("isLifetime") ?: false,
            accountLimit = (snapshot.get("accountLimit") as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
            accountsUsed = (snapshot.get("accountsUsed") as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
            approvedAtMs = approvedAtMs,
            expiresAtMs = expiresAtMs,
            active = snapshot.getBoolean("active") ?: false
        )
    }

    private fun applyV165ApprovalSnapshot(snapshot: DocumentSnapshot?) {
        val parsed = parseV165ApprovalDoc(snapshot)
        if (parsed != null && parsed.approvedAtMs > 0L && parsed.approvedAtMs > serverClockAnchorMs) {
            updateServerClockAnchor(parsed.approvedAtMs)
        }
        if (parsed != currentV165Approval) {
            currentV165Approval = parsed
            notifyV165ApprovalListeners(parsed)
        }
    }

    fun notifyUiLanguageChanged() {
        notifyListeners(currentState)
        notifyHorizonApprovalListeners(currentHorizonApproval)
        notifyPaidApprovalListeners(currentMetaPaidApproval)
        notifyDeviceLockListeners(currentDeviceLockState)
    }

    private fun notifyListeners(state: ControlState) {
        mainHandler.post {
            for (listener in listeners) {
                try {
                    listener(state)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun notifyPaidApprovalListeners(record: MetaPaidApprovalRecord?) {
        mainHandler.post {
            for (listener in paidApprovalListeners) {
                try {
                    listener(record)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun notifyHorizonApprovalListeners(record: MetaPaidApprovalRecord?) {
        mainHandler.post {
            for (listener in horizonApprovalListeners) {
                try {
                    listener(record)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun notifyDeviceLockListeners(state: DeviceLockState) {
        mainHandler.post {
            for (listener in deviceLockListeners) {
                try {
                    listener(state)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun notifyV165ApprovalListeners(record: V165ApprovalRecord?) {
        mainHandler.post {
            for (listener in v165ApprovalListeners) {
                try {
                    listener(record)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun loadCachedState(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        currentState = ControlState(
            appEnabled = prefs.getBoolean(KEY_APP_ENABLED, true),
            appOffTitle = prefs.getString(KEY_APP_OFF_TITLE, "APP TEMPORARILY OFF") ?: "APP TEMPORARILY OFF",
            appOffMessage = prefs.getString(
                KEY_APP_OFF_MSG,
                "অ্যাডমিন সাময়িকভাবে অ্যাপটি বন্ধ রেখেছেন। চালু হলে অটোমেটিক খুলে যাবে।"
            ) ?: "অ্যাডমিন সাময়িকভাবে অ্যাপটি বন্ধ রেখেছেন। চালু হলে অটোমেটিক খুলে যাবে।",
            allWorksEnabled = prefs.getBoolean(KEY_ALL_WORKS_ENABLED, true),
            workFacebookEnabled = prefs.getBoolean(KEY_WORK_FB_ENABLED, true),
            workFbOldEnabled = prefs.getBoolean(KEY_WORK_FB_OLD_ENABLED, true),
            workFbNewEnabled = prefs.getBoolean(KEY_WORK_FB_NEW_ENABLED, true),
            workMetaEnabled = prefs.getBoolean(KEY_WORK_META_ENABLED, true),
            workInstagramEnabled = prefs.getBoolean(KEY_WORK_IG_ENABLED, true),
            workMetaAiEnabled = prefs.getBoolean(KEY_WORK_META_AI_ENABLED, true),
            workMetaCreatorEnabled = prefs.getBoolean(KEY_WORK_META_CREATOR_ENABLED, true),
            workMetaAiPaidEnabled = prefs.getBoolean(KEY_WORK_META_AI_PAID_ENABLED, true),
            workNumberMetaV165Enabled = prefs.getBoolean(KEY_WORK_NUMBER_META_V165_ENABLED, true),
            workMetaCreate7Enabled = prefs.getBoolean(KEY_WORK_META_CREATE_7_ENABLED, true),
            workIgCreate8Enabled = prefs.getBoolean(KEY_WORK_IG_CREATE_8_ENABLED, true),
            workMetaCreateX68Enabled = prefs.getBoolean(KEY_WORK_META_CREATE_X68_ENABLED, true),
            workHorizonMeta10Enabled = prefs.getBoolean(KEY_WORK_HORIZON_META_10_ENABLED, true),
            workAiChatEnabled = prefs.getBoolean(KEY_WORK_AI_CHAT_ENABLED, true),
            workOffMessage = prefs.getString(
                KEY_WORK_OFF_MSG,
                "এই কাজটি বর্তমানে অ্যাডমিন বন্ধ রেখেছেন।"
            ) ?: "এই কাজটি বর্তমানে অ্যাডমিন বন্ধ রেখেছেন।",
            minAppVersion = prefs.getString(KEY_MIN_APP_VERSION, DEFAULT_MIN_APP_VERSION)
                ?.takeIf { it.isNotBlank() } ?: DEFAULT_MIN_APP_VERSION,
            updateMessage = prefs.getString(KEY_UPDATE_MESSAGE, DEFAULT_UPDATE_MESSAGE)
                ?: DEFAULT_UPDATE_MESSAGE,
            updateUrl = prefs.getString(KEY_UPDATE_URL, "") ?: "",
            horizonProxyEnabled = prefs.getBoolean(KEY_HORIZON_PROXY_ENABLED, false),
            horizonProxyHost = prefs.getString(KEY_HORIZON_PROXY_HOST, "") ?: "",
            horizonProxyPort = prefs.getInt(KEY_HORIZON_PROXY_PORT, 0).coerceIn(0, 65535),
            horizonProxyUser = prefs.getString(KEY_HORIZON_PROXY_USER, "") ?: "",
            horizonProxyPass = prefs.getString(KEY_HORIZON_PROXY_PASS, "") ?: ""
        )
    }

    private fun saveCachedState(context: Context, state: ControlState) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_APP_ENABLED, state.appEnabled)
            .putString(KEY_APP_OFF_TITLE, state.appOffTitle)
            .putString(KEY_APP_OFF_MSG, state.appOffMessage)
            .putBoolean(KEY_ALL_WORKS_ENABLED, state.allWorksEnabled)
            .putBoolean(KEY_WORK_FB_ENABLED, state.workFacebookEnabled)
            .putBoolean(KEY_WORK_FB_OLD_ENABLED, state.workFbOldEnabled)
            .putBoolean(KEY_WORK_FB_NEW_ENABLED, state.workFbNewEnabled)
            .putBoolean(KEY_WORK_META_ENABLED, state.workMetaEnabled)
            .putBoolean(KEY_WORK_IG_ENABLED, state.workInstagramEnabled)
            .putBoolean(KEY_WORK_META_AI_ENABLED, state.workMetaAiEnabled)
            .putBoolean(KEY_WORK_META_CREATOR_ENABLED, state.workMetaCreatorEnabled)
            .putBoolean(KEY_WORK_META_AI_PAID_ENABLED, state.workMetaAiPaidEnabled)
            .putBoolean(KEY_WORK_NUMBER_META_V165_ENABLED, state.workNumberMetaV165Enabled)
            .putBoolean(KEY_WORK_META_CREATE_7_ENABLED, state.workMetaCreate7Enabled)
            .putBoolean(KEY_WORK_IG_CREATE_8_ENABLED, state.workIgCreate8Enabled)
            .putBoolean(KEY_WORK_META_CREATE_X68_ENABLED, state.workMetaCreateX68Enabled)
            .putBoolean(KEY_WORK_HORIZON_META_10_ENABLED, state.workHorizonMeta10Enabled)
            .putBoolean(KEY_WORK_AI_CHAT_ENABLED, state.workAiChatEnabled)
            .putString(KEY_WORK_OFF_MSG, state.workOffMessage)
            .putString(KEY_MIN_APP_VERSION, state.minAppVersion)
            .putString(KEY_UPDATE_MESSAGE, state.updateMessage)
            .putString(KEY_UPDATE_URL, state.updateUrl)
            .putBoolean(KEY_HORIZON_PROXY_ENABLED, state.horizonProxyEnabled)
            .putString(KEY_HORIZON_PROXY_HOST, state.horizonProxyHost)
            .putInt(KEY_HORIZON_PROXY_PORT, state.horizonProxyPort)
            .putString(KEY_HORIZON_PROXY_USER, state.horizonProxyUser)
            .putString(KEY_HORIZON_PROXY_PASS, state.horizonProxyPass)
            .apply()
    }
}
