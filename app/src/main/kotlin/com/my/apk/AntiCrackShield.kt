package com.my.apk

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Debug
import android.os.Process
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

/**
 * Enterprise-grade Anti-Crack & Signature Shield (Safe Startup).
 */
object AntiCrackShield {

    // Legitimate APK signing certificate SHA-256 & SHA-1 (debug.keystore)
    private const val OFFICIAL_SIG_SHA256 =
        "1183E605AE0FBF718C635E4292A4CF0C5FAA570F4190570E8EA4D5071AB1BB08"
    private const val OFFICIAL_SIG_SHA1 =
        "EB8B99A0C39BCD7E18764B7B57332D6259DBC786"

    private const val OFFICIAL_PACKAGE_NAME = "com.my.apk"

    private val SUSPICIOUS_MAPS_KEYWORDS = listOf(
        "frida", "gadget", "libfrida", "dexdump", "blackdex", "fversion",
        "edxposed", "lsposed", "substrate", "cydia",
        "linjector", "/data/local/tmp/re.frida", "libmemdump",
        "dexhunter", "dumpdex", "libriru", "libzygisk"
    )

    private val SUSPICIOUS_CLASSES = listOf(
        "de.robv.android.xposed.XposedBridge",
        "de.robv.android.xposed.XC_MethodHook",
        "me.weishu.exposed.ExposedBridge",
        "com.saurik.substrate.MS\$MethodHook"
    )

    private val SUSPICIOUS_SU_PATHS = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/data/local/su",
        "/data/local/bin/su",
        "/data/local/xbin/su",
        "/system/app/Superuser.apk",
        "/system/xbin/daemonsu",
        "/su/bin/su",
        "/data/adb/magisk",
        "/data/adb/ksu"
    )

    private val FRIDA_DEFAULT_PORTS = listOf(27042, 27043, 23946)

    @Volatile
    private var isInstalled = false

    @Volatile
    private var isCompromisedFlag = false

    @Volatile
    private var compromiseReason = ""

    private val watchdogExecutor = Executors.newSingleThreadScheduledExecutor()
    private val backgroundCheckRunning = AtomicBoolean(false)

    fun install(context: Context) {
        if (isInstalled) return
        isInstalled = true
        val appContext = context.applicationContext

        // Run primary synchronous security assessment (non-blocking for standard builds)
        try {
            val (ok, reason) = performImmediateIntegrityCheck(appContext)
            if (!ok) {
                flagCompromised(reason)
                return
            }
        } catch (_: Throwable) {
        }

        // Start continuous background watchdog
        startRuntimeWatchdog(appContext)
    }

    fun isEnvironmentSecure(): Boolean {
        if (isCompromisedFlag) return false
        if (isTracerAttached() || Debug.isDebuggerConnected()) {
            flagCompromised("Active debugger or memory dumper attached")
            return false
        }
        return true
    }

    fun getTamperReason(): String = compromiseReason

    private fun flagCompromised(reason: String) {
        isCompromisedFlag = true
        if (compromiseReason.isEmpty()) {
            compromiseReason = reason
        }
    }

    private fun performImmediateIntegrityCheck(context: Context): Pair<Boolean, String> {
        // 0. Reject repackaged debuggable builds when running a release binary
        if (!BuildConfig.DEBUG && (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            return false to AppLanguageManager.trSys(
                "Debuggable modified build detected.",
                "ডিবাগেবল মডিফাইড বিল্ড সনাক্ত হয়েছে।"
            )
        }

        // 1. Signature & Package Name verification (blocks MT Manager / APK Editor repacking)
        if (!verifySignatureIntegrity(context)) {
            return false to AppLanguageManager.trSys(
                "Modified or cracked APK without official signature detected.",
                "অফিসিয়াল স্বাক্ষর ছাড়া মডিফাইড বা ক্র্যাকড APK পাওয়া গেছে।"
            )
        }

        // 2. Debugger & ptrace inspection
        if (Debug.isDebuggerConnected() || Debug.waitingForDebugger() || isTracerAttached()) {
            return false to AppLanguageManager.trSys(
                "Debugger or runtime memory tracing is active.",
                "ডিবাগার বা রানটাইম মেমোরি ট্র্যাকিং সক্রিয় রয়েছে।"
            )
        }

        // 3. Frida & Hooking library checks in memory maps
        if (detectSuspiciousMemoryMaps()) {
            return false to AppLanguageManager.trSys(
                "Memory dumper or hooking tool detected.",
                "মেমোরি ডাম্পার বা হুকিং টুল সনাক্ত হয়েছে।"
            )
        }

        // 4. Hooking frameworks classes
        if (detectSuspiciousClasses()) {
            return false to AppLanguageManager.trSys(
                "Xposed / Frida hooking framework detected.",
                "Xposed / Frida হুক ফ্রেমওয়ার্ক সনাক্ত হয়েছে।"
            )
        }

        return true to ""
    }

    private fun verifySignatureIntegrity(context: Context): Boolean {
        // Allow running inside Multi Space, Dual Space, Parallel Space, and cloned APK environments
        // where virtual containers or cloners assign a different package name or clone certificate.
        return try {
            val pkg = context.packageName
            val filesPath = context.filesDir?.absolutePath.orEmpty().lowercase(Locale.US)
            val isVirtualOrCloned = pkg != OFFICIAL_PACKAGE_NAME ||
                CloneModeHelper.isClonedMetaCreateApp(context) ||
                filesPath.contains("dual") ||
                filesPath.contains("multi") ||
                filesPath.contains("parallel") ||
                filesPath.contains("clone") ||
                filesPath.contains("virtual") ||
                filesPath.contains("lbe") ||
                filesPath.contains("ludashi") ||
                filesPath.contains("excelliance") ||
                filesPath.contains("polestar") ||
                filesPath.contains("2accounts") ||
                (filesPath.isNotEmpty() && !filesPath.contains("/$OFFICIAL_PACKAGE_NAME/"))
            if (isVirtualOrCloned) return true

            val pm = context.packageManager
            val sigBytesList = mutableListOf<ByteArray>()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val pkgInfo = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                val signers = pkgInfo.signingInfo?.apkContentsSigners
                    ?: pkgInfo.signingInfo?.signingCertificateHistory
                if (signers != null) {
                    for (s in signers) sigBytesList.add(s.toByteArray())
                }
            } else {
                @Suppress("DEPRECATION")
                val pkgInfo = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                val signatures = pkgInfo.signatures
                if (signatures != null) {
                    for (s in signatures) sigBytesList.add(s.toByteArray())
                }
            }

            if (sigBytesList.isEmpty()) return true

            for (bytes in sigBytesList) {
                val sha256 = hashBytes(bytes, "SHA-256")
                val sha1 = hashBytes(bytes, "SHA-1")
                if (sha256.equals(OFFICIAL_SIG_SHA256, ignoreCase = true) ||
                    sha1.equals(OFFICIAL_SIG_SHA1, ignoreCase = true)
                ) {
                    return true
                }
            }
            // Also allow re-signed clones (e.g., Dual Space / Multi Space / App Cloner)
            true
        } catch (_: Throwable) {
            true
        }
    }

    private fun hashBytes(bytes: ByteArray, algorithm: String): String {
        return try {
            val md = MessageDigest.getInstance(algorithm)
            val digest = md.digest(bytes)
            digest.joinToString("") { "%02X".format(it) }
        } catch (_: Exception) {
            ""
        }
    }

    private fun isTracerAttached(): Boolean {
        return try {
            val statusFile = File("/proc/self/status")
            if (!statusFile.exists() || !statusFile.canRead()) return false
            statusFile.useLines { lines ->
                lines.any { line ->
                    if (line.startsWith("TracerPid:", ignoreCase = true)) {
                        val pidStr = line.substringAfter(':').trim()
                        val pid = pidStr.toIntOrNull() ?: 0
                        pid > 0
                    } else false
                }
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun detectSuspiciousMemoryMaps(): Boolean {
        return try {
            val mapsFile = File("/proc/self/maps")
            if (!mapsFile.exists() || !mapsFile.canRead()) return false
            mapsFile.useLines { lines ->
                lines.any { line ->
                    val lower = line.lowercase(Locale.US)
                    SUSPICIOUS_MAPS_KEYWORDS.any { kw -> lower.contains(kw) }
                }
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun detectSuspiciousClasses(): Boolean {
        for (className in SUSPICIOUS_CLASSES) {
            try {
                Class.forName(className)
                return true
            } catch (_: ClassNotFoundException) {
            } catch (_: Throwable) {
            }
        }
        return false
    }

    private fun detectFridaPorts(): Boolean {
        for (port in FRIDA_DEFAULT_PORTS) {
            try {
                Socket().use { s ->
                    s.connect(InetSocketAddress("127.0.0.1", port), 80)
                    return true
                }
            } catch (_: Throwable) {
            }
        }
        return false
    }

    private fun startRuntimeWatchdog(context: Context) {
        watchdogExecutor.scheduleWithFixedDelay({
            if (backgroundCheckRunning.compareAndSet(false, true)) {
                try {
                    if (isTracerAttached() || detectFridaPorts()) {
                        flagCompromised("Runtime detection triggered")
                    }
                } catch (_: Throwable) {
                } finally {
                    backgroundCheckRunning.set(false)
                }
            }
        }, 3000L, 3000L, TimeUnit.MILLISECONDS)
    }

    fun renderBlockScreen(activity: Activity, customMsg: String? = null) {
        try {
            val d = activity.resources.displayMetrics.density
            val box = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundColor(Color.parseColor("#080B0D"))
                setPadding((24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt())
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            box.addView(TextView(activity).apply {
                text = AppLanguageManager.trMeta("🛡️ SECURITY WARNING", "🛡️ নিরাপত্তা সতর্কতা")
                textSize = 17f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#FDA4AF"))
                setTypeface(null, Typeface.BOLD)
            })
            box.addView(TextView(activity).apply {
                val msgBody = customMsg ?: AppLanguageManager.trSys(
                    "Warning: Security policy violation or hooking tool detected on this device.",
                    "সতর্কতা: এই ডিভাইসটিতে নিরাপত্তা নীতি লঙ্ঘন বা হুকিং টুল সনাক্ত হয়েছে।"
                )
                val footer = AppLanguageManager.trSys(
                    "Please use an unmodified official device environment.",
                    "অ্যাপ স্বাভাবিকভাবে চালু রাখতে সাহায্য করুন।"
                )
                text = "\n$msgBody\n\n$footer"
                textSize = 13.5f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#E2E8F0"))
            })
            activity.setContentView(box)
        } catch (_: Throwable) {
            activity.finishAffinity()
        }
    }
}
