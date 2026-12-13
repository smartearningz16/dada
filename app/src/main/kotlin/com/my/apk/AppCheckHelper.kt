package com.my.apk

import android.content.Context
import android.content.Intent
import android.util.Base64
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import kotlinx.coroutines.tasks.await
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

private const val LOCAL_APPCHECK_PREFS = "smart_earning_z_appcheck_debug_prefs"
private const val KEY_MANUAL_DEBUG_MODE = "manual_debug_mode"
private const val KEY_MANUAL_DEBUG_UUID = "manual_debug_uuid"
private const val PLACEHOLDER_DEBUG_TOKEN = "APPCHECK_DEBUG_TOKEN_DEFAULT_VALUE"

private val appCheckInstalled = AtomicBoolean(false)

data class AppCheckDiagnostic(
    val isValidJwt: Boolean,
    val providerMode: String,
    val detail: String
)

fun getSecretsPanelDebugToken(): String? {
    if (!BuildConfig.DEBUG) return null
    val raw = BuildConfig.APPCHECK_DEBUG_TOKEN.trim()
    if (raw.isEmpty() || raw == "null" || raw == PLACEHOLDER_DEBUG_TOKEN) return null
    return raw
}

private val firebaseInitLock = Any()

fun ensureFirebaseInitialized(context: Context): FirebaseApp {
    val appCtx = context.applicationContext
    FirebaseApp.getApps(appCtx).firstOrNull()?.let { return it }
    synchronized(firebaseInitLock) {
        FirebaseApp.getApps(appCtx).firstOrNull()?.let { return it }
        val options = FirebaseOptions.Builder()
            .setApiKey(SecureApiVault.fbApiKey())
            .setApplicationId(SecureApiVault.fbAppId())
            .setProjectId(SecureApiVault.fbProjectId())
            .setDatabaseUrl(SecureApiVault.fbDatabaseUrl())
            .setStorageBucket(SecureApiVault.fbStorageBucket())
            .setGcmSenderId(SecureApiVault.fbSenderId())
            .build()
        return FirebaseApp.initializeApp(appCtx, options)
    }
}

fun configureAppCheck(context: Context, intent: Intent?) {
    if (BuildConfig.APP_EDITION == "META_IG" || BuildConfig.APP_EDITION == "DARK_WEB") return
    try {
        ensureFirebaseInitialized(context)

        val debugToken = if (BuildConfig.DEBUG) intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.trim() else null

        if (BuildConfig.DEBUG && !debugToken.isNullOrEmpty()) {
            persistDebugSecretSync(context, debugToken)
            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            appCheckInstalled.set(true)
            Log.d(TAG, "DebugAppCheckProviderFactory installed with intent token.")
            return
        }

        if (!appCheckInstalled.compareAndSet(false, true)) {
            return
        }

        if (BuildConfig.DEBUG) {
            val localPrefs = context.getSharedPreferences(LOCAL_APPCHECK_PREFS, Context.MODE_PRIVATE)
            if (localPrefs.getBoolean(KEY_MANUAL_DEBUG_MODE, false)) {
                val savedUuid = getOrCreateLocalDebugToken(context)
                persistDebugSecretSync(context, savedUuid)
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                Log.d(TAG, "DebugAppCheckProviderFactory installed with saved local debug token.")
                return
            }

            val secretPanelToken = getSecretsPanelDebugToken()
            if (secretPanelToken != null) {
                persistDebugSecretSync(context, secretPanelToken)
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                Log.d(TAG, "DebugAppCheckProviderFactory installed with Secrets Panel token.")
                return
            }
        }

        installRecaptchaProvider(context)
    } catch (e: Exception) {
        appCheckInstalled.set(false)
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

private fun installRecaptchaProvider(context: Context) {
    val resId = context.resources.getIdentifier(
        RECAPTCHA_SITE_KEY_RES,
        "string",
        context.packageName
    )
    val siteKey = if (resId != 0) context.getString(resId).trim() else ""

    if (siteKey.isNotEmpty()) {
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
            RecaptchaAppCheckProviderFactory.getInstance(siteKey)
        )
        Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
    } else if (BuildConfig.DEBUG) {
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
            DebugAppCheckProviderFactory.getInstance()
        )
        Log.w(TAG, "recaptcha_site_key missing; fallback to DebugAppCheckProviderFactory.")
    } else {
        appCheckInstalled.set(false)
        Log.e(TAG, "recaptcha_site_key string resource missing or blank.")
    }
}

private fun persistDebugSecretSync(context: Context, secret: String) {
    val persistenceKey = FirebaseApp.getInstance().persistenceKey
    val prefs = context.getSharedPreferences(
        "$DEBUG_STORE_PREFIX$persistenceKey",
        Context.MODE_PRIVATE
    )
    // Synchronous commit() before DebugAppCheckProviderFactory reads the secret.
    prefs.edit()
        .putString(DEBUG_SECRET_KEY, secret)
        .commit()
}

fun getOrCreateLocalDebugToken(context: Context): String {
    val localPrefs = context.getSharedPreferences(LOCAL_APPCHECK_PREFS, Context.MODE_PRIVATE)
    val existingLocal = localPrefs.getString(KEY_MANUAL_DEBUG_UUID, null)?.trim()
    if (!existingLocal.isNullOrEmpty()) return existingLocal

    val secretPanelToken = getSecretsPanelDebugToken()
    if (secretPanelToken != null) return secretPanelToken

    val persistenceKey = try {
        ensureFirebaseInitialized(context).persistenceKey
    } catch (_: Exception) {
        ""
    }
    if (persistenceKey.isNotEmpty()) {
        val sdkPrefs = context.getSharedPreferences(
            "$DEBUG_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE
        )
        val existingSdkSecret = sdkPrefs.getString(DEBUG_SECRET_KEY, null)?.trim()
        if (!existingSdkSecret.isNullOrEmpty()) {
            return existingSdkSecret
        }
    }

    val generated = UUID.randomUUID().toString()
    localPrefs.edit().putString(KEY_MANUAL_DEBUG_UUID, generated).commit()
    return generated
}

fun activateLocalDebugProvider(context: Context): String {
    val secret = getOrCreateLocalDebugToken(context)
    return activateCustomDebugToken(context, secret) ?: secret
}

fun activateCustomDebugToken(context: Context, rawToken: String): String? {
    val clean = rawToken.trim()
    if (clean.isEmpty()) return null
    if (BuildConfig.DEBUG) {
        context.getSharedPreferences(LOCAL_APPCHECK_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_MANUAL_DEBUG_MODE, true)
            .putString(KEY_MANUAL_DEBUG_UUID, clean)
            .commit()
        ensureFirebaseInitialized(context)
        persistDebugSecretSync(context, clean)
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
            DebugAppCheckProviderFactory.getInstance()
        )
        appCheckInstalled.set(true)
    }
    return clean
}

fun switchToRecaptchaProvider(context: Context) {
    context.getSharedPreferences(LOCAL_APPCHECK_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_MANUAL_DEBUG_MODE, false)
        .commit()
    ensureFirebaseInitialized(context)
    installRecaptchaProvider(context)
    appCheckInstalled.set(true)
}

fun isManualDebugProviderActive(context: Context): Boolean {
    if (!BuildConfig.DEBUG) return false
    return context.getSharedPreferences(LOCAL_APPCHECK_PREFS, Context.MODE_PRIVATE)
        .getBoolean(KEY_MANUAL_DEBUG_MODE, false)
}

fun isDebugProviderActive(context: Context): Boolean {
    if (!BuildConfig.DEBUG) return false
    return isManualDebugProviderActive(context) || getSecretsPanelDebugToken() != null
}

suspend fun inspectAppCheckToken(context: Context, forceRefresh: Boolean = false): AppCheckDiagnostic {
    val mode = if (isDebugProviderActive(context)) "Debug Provider" else "Fraud Defense (reCAPTCHA)"
    return try {
        val result = FirebaseAppCheck.getInstance().getAppCheckToken(forceRefresh).await()
        val raw = result.token
        val parts = raw.split('.')
        if (parts.size == 3 && raw.length > 100) {
            AppCheckDiagnostic(
                isValidJwt = true,
                providerMode = mode,
                detail = "Token generated (${raw.length} chars)"
            )
        } else {
            val decoded = try {
                String(Base64.decode(raw, Base64.DEFAULT), StandardCharsets.UTF_8)
            } catch (_: Exception) {
                raw
            }
            AppCheckDiagnostic(
                isValidJwt = false,
                providerMode = mode,
                detail = decoded
            )
        }
    } catch (e: Exception) {
        AppCheckDiagnostic(
            isValidJwt = false,
            providerMode = mode,
            detail = e.localizedMessage ?: e.javaClass.simpleName
        )
    }
}
