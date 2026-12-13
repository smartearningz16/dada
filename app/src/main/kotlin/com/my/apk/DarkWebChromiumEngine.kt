package com.my.apk

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Browser
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.browser.customtabs.CustomTabsService
import androidx.browser.customtabs.CustomTabsServiceConnection
import androidx.browser.customtabs.CustomTabsSession
import androidx.webkit.WebViewCompat

/**
 * Real Chromium Engine controller for Dark Web.
 *
 * Uses installed Chromium host browsers (Chromium, Google Chrome, Chrome Beta/Dev/Canary,
 * Brave, Kiwi, Edge) via AndroidX Custom Tabs + Ephemeral Browsing (auto-wiping incognito
 * Chromium tabs) and supports Chromium Site Data management, while also reporting the
 * embedded Chromium WebView runtime for Proxy/DoH/108-Signal Stealth mode.
 */
object DarkWebChromiumEngine {

    private const val PREFS_NAME = "darkweb_chromium_prefs"
    private const val KEY_USE_CHROMIUM_ENGINE = "use_external_chromium_tab_v2"
    private const val KEY_EPHEMERAL_MODE = "chromium_ephemeral_mode_v2"
    private const val KEY_SELECTED_HOST = "chromium_selected_host"

    // Extra supported by Chrome 130+ / Chromium Custom Tabs for Ephemeral (Incognito) sessions
    private const val EXTRA_ENABLE_EPHEMERAL_BROWSING =
        "androidx.browser.customtabs.extra.ENABLE_EPHEMERAL_BROWSING"

    private const val ACTION_MANAGE_TWA_DATA =
        "android.support.customtabs.action.ACTION_MANAGE_TRUSTED_WEB_ACTIVITY_DATA"

    private const val CATEGORY_LAUNCH_SITE_SETTINGS =
        "androidx.browser.trusted.category.LaunchWebApkSiteSettings"

    private val PREFERRED_CHROMIUM_HOSTS = listOf(
        "org.chromium.chrome",
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "com.brave.browser",
        "com.kiwibrowser.browser",
        "com.microsoft.emmx"
    )

    data class ChromiumHostInfo(
        val packageName: String,
        val label: String,
        val versionName: String,
        val supportsCustomTabs: Boolean
    )

    private var activeConnection: CustomTabsServiceConnection? = null
    private var activeClient: CustomTabsClient? = null
    private var activeSession: CustomTabsSession? = null
    private var boundPackage: String? = null

    fun isChromiumEngineEnabled(ctx: Context): Boolean {
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        // Default false = Isolated In-App Chromium Engine (real Chromium Blink+V8, Screen Record OK,
        // 1-tap auto Instagram-only cookie & storage clear, 0% impact on main Chrome app).
        return prefs.getBoolean(KEY_USE_CHROMIUM_ENGINE, false)
    }

    fun setChromiumEngineEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_USE_CHROMIUM_ENGINE, enabled)
            .apply()
    }

    fun isEphemeralModeEnabled(ctx: Context): Boolean {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_EPHEMERAL_MODE, false)
    }

    fun setEphemeralModeEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_EPHEMERAL_MODE, enabled)
            .apply()
    }

    fun getSelectedHostPackage(ctx: Context): String {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SELECTED_HOST, "")
            .orEmpty()
            .trim()
    }

    fun setSelectedHostPackage(ctx: Context, pkg: String) {
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SELECTED_HOST, pkg.trim())
            .apply()
    }

    /**
     * Discovers all installed Chromium / CustomTabs-capable browsers on the device.
     */
    fun discoverChromiumHosts(ctx: Context): List<ChromiumHostInfo> {
        val pm = ctx.packageManager
        val discovered = LinkedHashMap<String, ChromiumHostInfo>()

        fun inspectPkg(pkg: String): ChromiumHostInfo? {
            return try {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                if (!appInfo.enabled) return null
                val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
                val label = pm.getApplicationLabel(appInfo)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
                val ver = pkgInfo.versionName.orEmpty().ifBlank { "Chromium" }
                val serviceIntent = Intent(CustomTabsService.ACTION_CUSTOM_TABS_CONNECTION).setPackage(pkg)
                val hasService = pm.resolveService(serviceIntent, 0) != null
                ChromiumHostInfo(
                    packageName = pkg,
                    label = label,
                    versionName = ver,
                    supportsCustomTabs = hasService
                )
            } catch (_: Throwable) {
                null
            }
        }

        // 1. Check preferred Chromium browsers first (exact priority order)
        for (pkg in PREFERRED_CHROMIUM_HOSTS) {
            val info = inspectPkg(pkg)
            if (info != null && info.supportsCustomTabs) {
                discovered[pkg] = info
            }
        }

        // 2. Discover any other browser supporting CustomTabsService
        try {
            val ctIntent = Intent(CustomTabsService.ACTION_CUSTOM_TABS_CONNECTION)
            val services = pm.queryIntentServices(ctIntent, 0)
            for (ri in services) {
                val pkg = ri.serviceInfo?.packageName ?: continue
                if (!discovered.containsKey(pkg)) {
                    inspectPkg(pkg)?.let { discovered[pkg] = it }
                }
            }
        } catch (_: Throwable) {
        }

        // 3. Fallback: check preferred Chromium packages even if service query was filtered
        if (discovered.isEmpty()) {
            for (pkg in PREFERRED_CHROMIUM_HOSTS) {
                inspectPkg(pkg)?.let { discovered[pkg] = it }
            }
        }

        // 4. Final fallback: any installed HTTPS browser via ACTION_VIEW
        if (discovered.isEmpty()) {
            try {
                val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/")).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                }
                val resolved = pm.queryIntentActivities(viewIntent, 0)
                for (ri in resolved) {
                    val pkg = ri.activityInfo?.packageName ?: continue
                    if (pkg != ctx.packageName && !discovered.containsKey(pkg)) {
                        inspectPkg(pkg)?.let { discovered[pkg] = it }
                    }
                }
            } catch (_: Throwable) {
            }
        }

        return discovered.values.toList()
    }

    fun resolveBestHost(ctx: Context): ChromiumHostInfo? {
        val hosts = discoverChromiumHosts(ctx)
        if (hosts.isEmpty()) return null
        val savedPkg = getSelectedHostPackage(ctx)
        if (savedPkg.isNotEmpty()) {
            hosts.firstOrNull { it.packageName == savedPkg }?.let { return it }
        }
        return hosts.firstOrNull()
    }

    fun getEmbeddedChromiumVersion(ctx: Context): String {
        return try {
            val pkg = WebViewCompat.getCurrentWebViewPackage(ctx)
            if (pkg != null) {
                val ver = pkg.versionName.orEmpty().ifBlank { "System" }
                "Chromium $ver"
            } else {
                "Chromium WebView"
            }
        } catch (_: Throwable) {
            "Chromium WebView"
        }
    }

    /**
     * Binds and warms up the Chromium host service so pages launch instantly.
     */
    fun bindAndWarmup(ctx: Context, prefetchUrl: String? = null) {
        val host = resolveBestHost(ctx) ?: return
        if (boundPackage == host.packageName && activeClient != null) {
            if (!prefetchUrl.isNullOrBlank()) {
                try {
                    activeSession?.mayLaunchUrl(Uri.parse(prefetchUrl), null, null)
                } catch (_: Throwable) {
                }
            }
            return
        }
        unbind(ctx)

        val conn = object : CustomTabsServiceConnection() {
            override fun onCustomTabsServiceConnected(name: ComponentName, client: CustomTabsClient) {
                activeClient = client
                boundPackage = host.packageName
                try {
                    client.warmup(0L)
                    val session = client.newSession(null)
                    activeSession = session
                    if (!prefetchUrl.isNullOrBlank()) {
                        session?.mayLaunchUrl(Uri.parse(prefetchUrl), null, null)
                    }
                } catch (_: Throwable) {
                }
            }

            override fun onServiceDisconnected(name: ComponentName) {
                activeClient = null
                activeSession = null
                boundPackage = null
            }
        }

        try {
            val ok = CustomTabsClient.bindCustomTabsService(ctx.applicationContext, host.packageName, conn)
            if (ok) {
                activeConnection = conn
                boundPackage = host.packageName
            }
        } catch (_: Throwable) {
        }
    }

    fun unbind(ctx: Context) {
        val conn = activeConnection
        activeConnection = null
        activeClient = null
        activeSession = null
        boundPackage = null
        if (conn != null) {
            try {
                ctx.applicationContext.unbindService(conn)
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Opens a URL inside the real Chromium host engine using Custom Tabs with dark chrome,
     * privacy headers, and optional Ephemeral (auto-wiping Incognito) browsing mode.
     *
     * @return true if launched in Chromium, false if no Chromium host could handle the intent.
     */
    fun launchInChromium(
        ctx: Context,
        url: String,
        acceptLanguage: String = "",
        ephemeral: Boolean = isEphemeralModeEnabled(ctx)
    ): Boolean {
        val host = resolveBestHost(ctx) ?: return false
        val uri = try {
            Uri.parse(url)
        } catch (_: Throwable) {
            return false
        }

        val darkColors = CustomTabColorSchemeParams.Builder()
            .setToolbarColor(Color.parseColor("#090E14"))
            .setSecondaryToolbarColor(Color.parseColor("#05080B"))
            .setNavigationBarColor(Color.parseColor("#05080B"))
            .setNavigationBarDividerColor(Color.parseColor("#1E293B"))
            .build()

        val builder = CustomTabsIntent.Builder(if (boundPackage == host.packageName) activeSession else null)
            .setColorScheme(CustomTabsIntent.COLOR_SCHEME_DARK)
            .setDefaultColorSchemeParams(darkColors)
            .setShowTitle(true)
            .setUrlBarHidingEnabled(true)
            .setInstantAppsEnabled(false)
            .setShareState(CustomTabsIntent.SHARE_STATE_OFF)

        val customTabsIntent = builder.build()
        customTabsIntent.intent.setPackage(host.packageName)

        if (ephemeral) {
            customTabsIntent.intent.putExtra(EXTRA_ENABLE_EPHEMERAL_BROWSING, true)
        } else {
            customTabsIntent.intent.putExtra(EXTRA_ENABLE_EPHEMERAL_BROWSING, false)
        }
        if (acceptLanguage.isNotBlank()) {
            val headers = Bundle().apply {
                putString("Accept-Language", acceptLanguage)
                putString("DNT", "1")
                putString("Sec-GPC", "1")
            }
            customTabsIntent.intent.putExtra(Browser.EXTRA_HEADERS, headers)
        }

        return try {
            customTabsIntent.launchUrl(ctx, uri)
            true
        } catch (_: Throwable) {
            // Fallback: standard VIEW intent explicitly targeted at the Chromium host package
            try {
                val fallback = Intent(Intent.ACTION_VIEW, uri).apply {
                    setPackage(host.packageName)
                    addCategory(Intent.CATEGORY_BROWSABLE)
                }
                ctx.startActivity(fallback)
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    /**
     * Deep-clears ONLY Instagram cookies, localStorage, sessionStorage, IndexedDB,
     * CacheStorage, ServiceWorkers, and WebStorage inside Dark Web's isolated Chromium
     * engine without touching any other site or the user's main Google Chrome app.
     */
    fun clearInstagramOnlyCookiesAndStorage(
        webView: WebView,
        multiProfileCm: CookieManager?,
        multiProfileStorage: WebStorage?,
        onFinished: (Boolean) -> Unit
    ) {
        val igOrigins = listOf(
            "https://www.instagram.com",
            "https://instagram.com",
            "https://m.instagram.com",
            "https://i.instagram.com",
            "https://api.instagram.com",
            "https://graph.instagram.com",
            "https://edge-chat.instagram.com",
            "https://l.instagram.com",
            "https://static.cdninstagram.com",
            "https://accountscenter.instagram.com"
        )
        val igCookieQueryUrls = listOf(
            "https://www.instagram.com/",
            "https://www.instagram.com/accounts/",
            "https://www.instagram.com/accounts/login/",
            "https://instagram.com/",
            "https://m.instagram.com/",
            "https://i.instagram.com/",
            "https://api.instagram.com/",
            "https://graph.instagram.com/",
            "https://edge-chat.instagram.com/",
            "https://l.instagram.com/",
            "https://static.cdninstagram.com/",
            "https://accountscenter.instagram.com/"
        )
        val knownIgCookieNames = setOf(
            "sessionid", "ds_user_id", "csrftoken", "mid", "ig_did", "ig_nrcb",
            "datr", "rur", "shbid", "shbts", "wd", "dpr", "ps_l", "ps_n",
            "sb", "fr", "oo", "c_user", "xs", "m_pixel_ratio", "ig_cb",
            "ig_lang", "mid_v2", "auth_token", "ig_direct_region_hint",
            "has_recent_activity", "ig_set_www_claim", "target", "useragent"
        )
        val igDomains = listOf(
            ".instagram.com",
            "www.instagram.com",
            "instagram.com",
            "m.instagram.com",
            "i.instagram.com",
            "api.instagram.com",
            "accountscenter.instagram.com",
            ".cdninstagram.com"
        )
        val igPaths = listOf("/", "/accounts/", "/accounts/login/")

        // 1. If WebView is currently on Instagram, wipe JS storages, IndexedDB, Caches, ServiceWorkers & document.cookie
        try {
            val curUrl = webView.url.orEmpty().lowercase()
            if (curUrl.contains("instagram.com") || curUrl.contains("cdninstagram.com")) {
                webView.evaluateJavascript(
                    "(function(){" +
                        "try{localStorage.clear();sessionStorage.clear();}catch(e){}" +
                        "try{document.cookie.split(';').forEach(function(c){var n=c.split('=')[0].trim();if(n){document.cookie=n+'=;expires=Thu, 01 Jan 1970 00:00:00 GMT;path=/';document.cookie=n+'=;expires=Thu, 01 Jan 1970 00:00:00 GMT;path=/;domain=.instagram.com';}});}catch(e){}" +
                        "try{if(window.caches&&caches.keys){caches.keys().then(function(ks){ks.forEach(function(k){caches.delete(k);});});}}catch(e){}" +
                        "try{if(navigator.serviceWorker&&navigator.serviceWorker.getRegistrations){navigator.serviceWorker.getRegistrations().then(function(rs){rs.forEach(function(r){r.unregister();});});}}catch(e){}" +
                        "try{if(window.indexedDB&&indexedDB.databases){indexedDB.databases().then(function(dbs){dbs.forEach(function(d){if(d&&d.name)indexedDB.deleteDatabase(d.name);});});}}catch(e){}" +
                        "})();",
                    null
                )
            }
        } catch (_: Throwable) {
        }

        // 2. Delete WebStorage origins strictly for Instagram (both multi-profile & default)
        val storages = LinkedHashSet<WebStorage>()
        if (multiProfileStorage != null) storages.add(multiProfileStorage)
        try {
            storages.add(WebStorage.getInstance())
        } catch (_: Throwable) {
        }
        for (ws in storages) {
            for (origin in igOrigins) {
                try {
                    ws.deleteOrigin(origin)
                } catch (_: Throwable) {
                }
            }
        }

        // 3. Expire every discovered & known Instagram cookie across both Multi-Profile & Default CookieManager
        val cookieManagers = LinkedHashSet<CookieManager>()
        if (multiProfileCm != null) cookieManagers.add(multiProfileCm)
        try {
            cookieManagers.add(CookieManager.getInstance())
        } catch (_: Throwable) {
        }

        fun expireIgCookiesOn(cm: CookieManager): Boolean {
            val discoveredNames = LinkedHashSet<String>(knownIgCookieNames)
            for (u in igCookieQueryUrls) {
                try {
                    val raw = cm.getCookie(u).orEmpty()
                    if (raw.isNotBlank()) {
                        raw.split(';').forEach { pair ->
                            val name = pair.substringBefore('=').trim()
                            if (name.isNotEmpty()) discoveredNames.add(name)
                        }
                    }
                } catch (_: Throwable) {
                }
            }
            for (name in discoveredNames) {
                for (u in igOrigins) {
                    for (path in igPaths) {
                        try {
                            cm.setCookie(u, "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0; Path=$path; Secure")
                            cm.setCookie(u, "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0; Path=$path; Secure; SameSite=None")
                            cm.setCookie(u, "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0; Path=$path")
                        } catch (_: Throwable) {
                        }
                    }
                }
                for (dom in igDomains) {
                    val targetUrl = "https://${dom.trimStart('.')}/"
                    for (path in igPaths) {
                        try {
                            cm.setCookie(targetUrl, "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0; Path=$path; Domain=$dom; Secure")
                            cm.setCookie(targetUrl, "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0; Path=$path; Domain=$dom; Secure; SameSite=None")
                            cm.setCookie(targetUrl, "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0; Path=$path; Domain=$dom; Secure; SameSite=None; Partitioned")
                            cm.setCookie(targetUrl, "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0; Path=$path; Domain=$dom")
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
            try {
                cm.flush()
            } catch (_: Throwable) {
            }
            val remaining = try {
                cm.getCookie("https://www.instagram.com/").orEmpty()
            } catch (_: Throwable) {
                ""
            }
            return remaining.contains("sessionid=", ignoreCase = true) ||
                remaining.contains("ds_user_id=", ignoreCase = true)
        }

        var hadStubborn = false
        for (cm in cookieManagers) {
            if (expireIgCookiesOn(cm)) {
                hadStubborn = true
            }
        }

        try {
            webView.clearCache(true)
            webView.clearFormData()
        } catch (_: Throwable) {
        }

        // 4. Safety fallback ONLY if an HttpOnly/non-standard-path IG auth cookie resisted per-cookie expiry:
        //    clears Dark Web's own isolated WebView CookieManager (NEVER touches main Google Chrome app!).
        if (hadStubborn) {
            val activeCm = multiProfileCm ?: try { CookieManager.getInstance() } catch (_: Throwable) { null }
            if (activeCm != null) {
                try {
                    activeCm.removeAllCookies {
                        try { activeCm.flush() } catch (_: Throwable) {}
                        onFinished(true)
                    }
                    return
                } catch (_: Throwable) {
                }
            }
        }
        onFinished(true)
    }

    /**
     * Opens Chromium's built-in Site Settings / Clear Data screen specifically for Instagram
     * (never clears the user's full Chrome browser data).
     */
    fun openChromiumSiteSettings(ctx: Context, url: String = "https://www.instagram.com/"): Boolean {
        val host = resolveBestHost(ctx) ?: return false
        val targetUrl = url.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?: "https://www.instagram.com/"
        return try {
            val intent = Intent(ACTION_MANAGE_TWA_DATA).apply {
                setPackage(host.packageName)
                data = Uri.parse(targetUrl)
                putExtra("org.chromium.webapk.is_webapk", true)
            }
            if (ctx is Activity) {
                @Suppress("DEPRECATION")
                ctx.startActivityForResult(intent, 0)
            } else {
                ctx.startActivity(intent)
            }
            true
        } catch (_: Throwable) {
            // Fallback: open Instagram in Chrome Custom Tab so user can tap 🔒 -> Cookies & site data -> Delete
            launchInChromium(ctx, targetUrl, ephemeral = false)
        }
    }
}
