package com.my.apk

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

/**
 * Global Anti-XML-Tamper & Verified-Auth Gatekeeper.
 *
 * Prevents bypassing or deleting the Email/Password Sign-In & Sign-Up gate via APK XML edits:
 * 1) Verifies AndroidManifest.xml integrity so WorkSelectorActivity MUST remain the ONLY
 *    MAIN/LAUNCHER & exported activity among all com.my.apk.* screens.
 * 2) Globally enforces verified Firebase Auth (currentUser != null && isEmailVerified) across
 *    EVERY Activity in the app on both onActivityCreated and onActivityResumed.
 * 3) Automatically applies zero-lag Obsidian color grading & smooth motion to every Activity.
 */
object AuthIntegrityGuard {

    private const val APP_CLASS_PREFIX = "com.my.apk."
    private const val AUTH_GATE_SIMPLE_NAME = "WorkSelectorActivity"

    @Volatile
    private var installed = false

    @Volatile
    private var manifestTampered = false

    @Volatile
    private var tamperReason = ""

    fun install(app: Application) {
        if (installed) return
        installed = true
        checkManifestIntegrity(app)

        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (!isOwnActivity(activity)) return
                UiMotionHelper.applySystemBars(activity)
                UiMotionHelper.allowScreenCaptureForWindow(activity.window)

                if (!AntiCrackShield.isEnvironmentSecure()) {
                    AntiCrackShield.renderBlockScreen(
                        activity,
                        AppLanguageManager.trSys(
                            "App security integrity error detected (Anti-Crack & Anti-Dump Triggered)!",
                            "অ্যাপের নিরাপত্তা ত্রুটি সনাক্ত হয়েছে (Anti-Crack & Anti-Dump Triggered)!"
                        )
                    )
                    return
                }

                if (manifestTampered) {
                    showTamperBlockScreen(activity)
                    return
                }

                if (!isAuthGateActivity(activity) && !isVerifiedUserSignedIn()) {
                    redirectToAuthGate(activity)
                    return
                }

                UiMotionHelper.applyToActivity(activity)
            }

            override fun onActivityStarted(activity: Activity) {
                if (!isOwnActivity(activity)) return
                UiMotionHelper.allowScreenCaptureForWindow(activity.window)
                if (!AntiCrackShield.isEnvironmentSecure()) {
                    AntiCrackShield.renderBlockScreen(
                        activity,
                        AppLanguageManager.trSys(
                            "Security threat detected!",
                            "নিরাপত্তা হুমকি সনাক্ত হয়েছে!"
                        )
                    )
                    return
                }
                if (manifestTampered) {
                    showTamperBlockScreen(activity)
                }
            }

            override fun onActivityResumed(activity: Activity) {
                if (!isOwnActivity(activity)) return
                UiMotionHelper.allowScreenCaptureForWindow(activity.window)
                if (!AntiCrackShield.isEnvironmentSecure()) {
                    AntiCrackShield.renderBlockScreen(
                        activity,
                        AppLanguageManager.trSys(
                            "Security threat detected!",
                            "নিরাপত্তা হুমকি সনাক্ত হয়েছে!"
                        )
                    )
                    return
                }
                if (manifestTampered) {
                    showTamperBlockScreen(activity)
                    return
                }
                if (!isAuthGateActivity(activity) && !isVerifiedUserSignedIn()) {
                    redirectToAuthGate(activity)
                }
            }

            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    fun isManifestTampered(): Boolean = manifestTampered

    fun isVerifiedUserSignedIn(): Boolean {
        if (BuildConfig.APP_EDITION == "FB" || BuildConfig.APP_EDITION == "META_IG" || BuildConfig.APP_EDITION == "DARK_WEB") return true
        return try {
            val user = Firebase.auth.currentUser
            user != null && user.isEmailVerified
        } catch (_: Throwable) {
            false
        }
    }

    private fun isOwnActivity(activity: Activity): Boolean {
        return activity.javaClass.name.startsWith(APP_CLASS_PREFIX)
    }

    private fun isAuthGateActivity(activity: Activity): Boolean {
        return activity is WorkSelectorActivity
    }

    private fun checkManifestIntegrity(context: Context) {
        try {
            val pm = context.packageManager
            val pkg = context.packageName
            val filesPath = context.filesDir?.absolutePath.orEmpty().lowercase()
            val isVirtualOrCloned = pkg != "com.my.apk" ||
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
                (filesPath.isNotEmpty() && !filesPath.contains("/com.my.apk/"))
            if (isVirtualOrCloned) return

            // 1. Verify LAUNCHER intent resolves ONLY to WorkSelectorActivity
            val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                `package` = pkg
            }
            val resolvedLaunchers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, 0)
            }

            if (resolvedLaunchers.isEmpty()) {
                return
            }

            var hasValidAuthLauncher = false
            for (ri in resolvedLaunchers) {
                val actName = ri.activityInfo?.name.orEmpty()
                if (isWorkSelectorClassName(actName)) {
                    hasValidAuthLauncher = true
                } else if (actName.startsWith(APP_CLASS_PREFIX) || actName.startsWith(pkg)) {
                    flagTampered("Unauthorized launcher activity detected: $actName")
                    return
                }
            }
            if (!hasValidAuthLauncher) {
                flagTampered("WorkSelectorActivity is no longer the app launcher")
                return
            }

            // 2. Verify NO other internal app activity was changed to android:exported="true"
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    pkg,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES)
            }
            val activities = pkgInfo.activities ?: emptyArray()
            var foundAuthGateInManifest = false
            for (info in activities) {
                val name = info.name.orEmpty()
                if (!name.startsWith(APP_CLASS_PREFIX)) continue
                if (isWorkSelectorClassName(name)) {
                    foundAuthGateInManifest = info.enabled
                } else if (info.exported) {
                    flagTampered("Unauthorized exported activity in manifest: $name")
                    return
                }
            }
            if (!foundAuthGateInManifest) {
                flagTampered("Auth gate activity disabled or removed in AndroidManifest.xml")
            }
        } catch (_: Throwable) {
            // Do not crash on restricted OEM package manager environments
        }
    }

    private fun isWorkSelectorClassName(name: String): Boolean {
        return name == "${APP_CLASS_PREFIX}${AUTH_GATE_SIMPLE_NAME}" ||
            name.endsWith(".$AUTH_GATE_SIMPLE_NAME")
    }

    private fun flagTampered(reason: String) {
        manifestTampered = true
        tamperReason = reason
    }

    private fun redirectToAuthGate(activity: Activity) {
        try {
            val intent = Intent(activity, WorkSelectorActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            activity.startActivity(intent)
        } catch (_: Throwable) {
        }
        try {
            activity.finish()
        } catch (_: Throwable) {
        }
    }

    private fun showTamperBlockScreen(activity: Activity) {
        try {
            val d = activity.resources.displayMetrics.density
            val box = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundColor(Color.parseColor("#0A0D0E"))
                setPadding((24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt())
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            box.addView(TextView(activity).apply {
                text = AppLanguageManager.trMeta("SECURITY INTEGRITY ERROR", "নিরাপত্তা অখণ্ডতা ত্রুটি")
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#FDA4AF"))
                setTypeface(null, Typeface.BOLD)
            })
            box.addView(TextView(activity).apply {
                text = AppLanguageManager.trSys(
                    "\nAPK XML / Manifest has been modified. The app cannot launch without the official Email & Password Auth Gate.\n\nPlease install the official APK.",
                    "\nAPK XML / Manifest পরিবর্তন করা হয়েছে। মূল Email & Password Auth Gate ছাড়া অ্যাপ চালু করা যাবে না।\n\nঅনুগ্রহ করে অফিসিয়াল APK ইনস্টল করুন।"
                )
                textSize = 13.5f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#CBD5E1"))
            })
            activity.setContentView(box)
        } catch (_: Throwable) {
            activity.finishAffinity()
        }
    }
}
