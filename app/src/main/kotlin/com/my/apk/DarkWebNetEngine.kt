package com.my.apk

import android.content.Context
import okhttp3.Credentials
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

object DarkWebNetEngine {

    enum class ProxyScheme {
        AUTO, HTTP, SOCKS5
    }

    const val DEFAULT_CLOUDFLARE_DNS = "1.1.1.1, 1.0.0.1"
    const val CLOUDFLARE_MALWARE_DNS = "1.1.1.2, 1.0.0.2"
    const val CLOUDFLARE_FAMILY_DNS = "1.1.1.3, 1.0.0.3"

    data class DarkWebProxyConfig(
        val host: String = "",
        val port: Int = 0,
        val dns: String = DEFAULT_CLOUDFLARE_DNS,
        val user: String = "",
        val pass: String = "",
        val scheme: ProxyScheme = ProxyScheme.AUTO
    ) {
        fun cleanHost(): String = host.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .removePrefix("socks5h://")
            .removePrefix("socks5://")
            .removePrefix("socks4://")
            .removePrefix("socks://")
            .substringAfterLast("@")
            .substringBefore("/")
            .substringBefore("?")
            .trim()

        fun effectiveDnsString(): String = dns.trim().ifEmpty { DEFAULT_CLOUDFLARE_DNS }

        fun cleanDnsList(): List<Pair<String, Int>> {
            return parseDnsTokens(dns.trim())
        }

        fun cleanEffectiveDnsList(): List<Pair<String, Int>> {
            return parseDnsTokens(effectiveDnsString())
        }

        fun isCloudflareDns(): Boolean {
            val list = cleanEffectiveDnsList()
            return list.isNotEmpty() && list.any { (ip, _) ->
                ip == "1.1.1.1" || ip == "1.0.0.1" ||
                    ip == "1.1.1.2" || ip == "1.0.0.2" ||
                    ip == "1.1.1.3" || ip == "1.0.0.3"
            }
        }

        fun dnsOnlyConfig(): DarkWebProxyConfig = DarkWebProxyConfig(
            host = "",
            port = 0,
            dns = effectiveDnsString(),
            user = "",
            pass = "",
            scheme = ProxyScheme.AUTO
        )

        private fun parseDnsTokens(raw: String): List<Pair<String, Int>> {
            if (raw.isEmpty()) return emptyList()
            val out = mutableListOf<Pair<String, Int>>()
            for (token in raw.split(',', ';', ' ')) {
                val t = token.trim()
                if (t.isEmpty()) continue
                if (t.startsWith("[")) {
                    val end = t.indexOf(']')
                    if (end > 1) {
                        val ip = t.substring(1, end).trim()
                        val p = t.substring(end + 1).removePrefix(":").toIntOrNull() ?: 53
                        if (ip.isNotEmpty() && p in 1..65535) out.add(ip to p)
                    }
                } else {
                    val colon = t.lastIndexOf(':')
                    if (colon > 0 && t.indexOf(':') == colon) {
                        val ip = t.substring(0, colon).trim()
                        val p = t.substring(colon + 1).trim().toIntOrNull() ?: 53
                        if (ip.isNotEmpty() && p in 1..65535) out.add(ip to p)
                    } else {
                        out.add(t to 53)
                    }
                }
            }
            return out
        }

        fun hasUpstreamProxy(): Boolean = cleanHost().isNotEmpty() && port in 1..65535
        fun hasCustomDns(): Boolean = cleanDnsList().isNotEmpty()
        fun isConfigured(): Boolean = hasUpstreamProxy() || hasCustomDns()
    }

    data class ProxyTestReport(
        val ok: Boolean,
        val exitIp: String = "",
        val country: String = "",
        val detectedScheme: ProxyScheme = ProxyScheme.HTTP,
        val latencyMs: Long = 0L,
        val dnsStatus: String = "",
        val error: String = ""
    )

    private const val PREFS_NAME = "dark_web_proxy_prefs_v1"
    private const val KEY_HOST = "proxy_host"
    private const val KEY_PORT = "proxy_port"
    private const val KEY_DNS = "proxy_dns"
    private const val KEY_USER = "proxy_user"
    private const val KEY_PASS = "proxy_pass"
    private const val KEY_SCHEME = "proxy_scheme"
    private const val KEY_SAVED = "proxy_saved"
    private const val KEY_ENABLED = "proxy_enabled"
    private const val KEY_CUSTOM_LANG = "custom_browser_lang"
    private const val KEY_DESKTOP_MODE = "desktop_mode_enabled"
    private const val KEY_TRACKER_BLOCK = "tracker_blocker_enabled"
    private const val KEY_HTTPS_UPGRADE = "https_upgrade_enabled"
    private const val KEY_WEBRTC_BLOCK = "webrtc_block_enabled"
    private const val KEY_DOH_ENABLED = "cloudflare_doh_enabled"

    data class LanguageProfile(
        val displayTag: String,
        val acceptHeader: String,
        val jsLanguages: List<String>
    )

    data class GeoLocationInfo(
        val ip: String,
        val country: String,
        val countryCode: String,
        val city: String,
        val timezone: String,
        val rawOffsetSeconds: Int
    )

    const val DEFAULT_CUSTOM_LANGUAGE = "en-US"

    fun resolveCountryLanguage(countryCode: String): LanguageProfile {
        val cc = countryCode.trim().uppercase(Locale.US)
        return when (cc) {
            "AF", "PS", "PS-AF" -> LanguageProfile("ps-AF", "ps-AF,ps;q=0.9,fa;q=0.8,en-US;q=0.7", listOf("ps-AF", "ps", "fa", "en-US", "en"))
            "US" -> LanguageProfile("en-US", "en-US,en;q=0.9", listOf("en-US", "en"))
            "GB", "UK" -> LanguageProfile("en-GB", "en-GB,en;q=0.9,en-US;q=0.8", listOf("en-GB", "en", "en-US"))
            "CA" -> LanguageProfile("en-CA", "en-CA,en;q=0.9,fr-CA;q=0.8,en-US;q=0.7", listOf("en-CA", "en", "fr-CA", "en-US"))
            "AU" -> LanguageProfile("en-AU", "en-AU,en;q=0.9,en-US;q=0.8", listOf("en-AU", "en", "en-US"))
            "BD" -> LanguageProfile("bn-BD", "bn-BD,bn;q=0.9,en-US;q=0.8,en;q=0.7", listOf("bn-BD", "bn", "en-US", "en"))
            "IN" -> LanguageProfile("en-IN", "en-IN,hi;q=0.9,en;q=0.8", listOf("en-IN", "hi", "en-US", "en"))
            "PK" -> LanguageProfile("ur-PK", "ur-PK,ur;q=0.9,en-US;q=0.8,en;q=0.7", listOf("ur-PK", "ur", "en-US", "en"))
            "DE" -> LanguageProfile("de-DE", "de-DE,de;q=0.9,en-US;q=0.8,en;q=0.7", listOf("de-DE", "de", "en-US", "en"))
            "FR" -> LanguageProfile("fr-FR", "fr-FR,fr;q=0.9,en-US;q=0.8,en;q=0.7", listOf("fr-FR", "fr", "en-US", "en"))
            "IT" -> LanguageProfile("it-IT", "it-IT,it;q=0.9,en-US;q=0.8,en;q=0.7", listOf("it-IT", "it", "en-US", "en"))
            "ES" -> LanguageProfile("es-ES", "es-ES,es;q=0.9,en-US;q=0.8,en;q=0.7", listOf("es-ES", "es", "en-US", "en"))
            "NL" -> LanguageProfile("nl-NL", "nl-NL,nl;q=0.9,en-US;q=0.8,en;q=0.7", listOf("nl-NL", "nl", "en-US", "en"))
            "TR" -> LanguageProfile("tr-TR", "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7", listOf("tr-TR", "tr", "en-US", "en"))
            "AE", "SA", "EG", "QA", "KW" -> LanguageProfile("ar", "ar,en;q=0.9,en-US;q=0.8", listOf("ar", "en-US", "en"))
            "SG" -> LanguageProfile("en-SG", "en-SG,en;q=0.9,zh-SG;q=0.8,en-US;q=0.7", listOf("en-SG", "en", "zh-SG", "en-US"))
            "MY" -> LanguageProfile("ms-MY", "ms-MY,ms;q=0.9,en-US;q=0.8,en;q=0.7", listOf("ms-MY", "ms", "en-US", "en"))
            "ID" -> LanguageProfile("id-ID", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7", listOf("id-ID", "id", "en-US", "en"))
            "JP" -> LanguageProfile("ja-JP", "ja-JP,ja;q=0.9,en-US;q=0.8,en;q=0.7", listOf("ja-JP", "ja", "en-US", "en"))
            "KR" -> LanguageProfile("ko-KR", "ko-KR,ko;q=0.9,en-US;q=0.8,en;q=0.7", listOf("ko-KR", "ko", "en-US", "en"))
            "BR" -> LanguageProfile("pt-BR", "pt-BR,pt;q=0.9,en-US;q=0.8,en;q=0.7", listOf("pt-BR", "pt", "en-US", "en"))
            "RU" -> LanguageProfile("ru-RU", "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7", listOf("ru-RU", "ru", "en-US", "en"))
            "PL" -> LanguageProfile("pl-PL", "pl-PL,pl;q=0.9,en-US;q=0.8,en;q=0.7", listOf("pl-PL", "pl", "en-US", "en"))
            "SE" -> LanguageProfile("sv-SE", "sv-SE,sv;q=0.9,en-US;q=0.8,en;q=0.7", listOf("sv-SE", "sv", "en-US", "en"))
            "CH" -> LanguageProfile("de-CH", "de-CH,de;q=0.9,fr-CH;q=0.8,en-US;q=0.7", listOf("de-CH", "de", "fr-CH", "en-US"))
            else -> resolveLanguageProfile(countryCode)
        }
    }

    fun fetchCurrentExitGeo(localBridgePort: Int? = null): GeoLocationInfo? {
        val clientBuilder = OkHttpClient.Builder()
            .connectTimeout(9, TimeUnit.SECONDS)
            .readTimeout(9, TimeUnit.SECONDS)

        if (localBridgePort != null && localBridgePort > 0) {
            clientBuilder.proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", localBridgePort)))
        }

        val client = clientBuilder.build()
        val url = "http://ip-api.com/json/?fields=status,country,countryCode,city,timezone,offset,query"
        return try {
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (res.isSuccessful && body.isNotEmpty()) {
                    val obj = JSONObject(body)
                    if (obj.optString("status") == "success" || obj.has("query")) {
                        val ip = obj.optString("query").trim()
                        val country = obj.optString("country").trim()
                        val countryCode = obj.optString("countryCode").trim()
                        val city = obj.optString("city").trim()
                        val tz = obj.optString("timezone").trim().ifEmpty { "UTC" }
                        val offsetSec = obj.optInt("offset", 0)
                        GeoLocationInfo(
                            ip = ip,
                            country = country,
                            countryCode = countryCode,
                            city = city,
                            timezone = tz,
                            rawOffsetSeconds = offsetSec
                        )
                    } else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun resolveLanguageProfile(raw: String): LanguageProfile {
        val t = raw.trim().lowercase(Locale.US)
        return when {
            t.isEmpty() || t.contains("*") || t.contains("#") || t.contains("@") -> {
                LanguageProfile("en-US", "en-US,en;q=0.9", listOf("en-US", "en"))
            }
            t == "af" || t == "ps" || t == "ps-af" || t == "afghan" || t == "pashto" -> {
                LanguageProfile("ps-AF", "ps-AF,ps;q=0.9,fa;q=0.8,en-US;q=0.7", listOf("ps-AF", "ps", "fa", "en-US", "en"))
            }
            t == "bd" || t == "bn" || t == "bangla" || t == "bengali" || t == "bn-bd" -> {
                LanguageProfile("bn-BD", "bn-BD,bn;q=0.9,en-US;q=0.8,en;q=0.7", listOf("bn-BD", "bn", "en-US", "en"))
            }
            t == "us" || t == "en" || t == "en-us" || t == "english" -> {
                LanguageProfile("en-US", "en-US,en;q=0.9", listOf("en-US", "en"))
            }
            t == "uk" || t == "gb" || t == "en-gb" -> {
                LanguageProfile("en-GB", "en-GB,en;q=0.9,en-US;q=0.8", listOf("en-GB", "en", "en-US"))
            }
            t == "in" || t == "hi" || t == "hi-in" || t == "hindi" -> {
                LanguageProfile("hi-IN", "hi-IN,hi;q=0.9,en-US;q=0.8,en;q=0.7", listOf("hi-IN", "hi", "en-US", "en"))
            }
            t == "ar" || t == "arabic" -> {
                LanguageProfile("ar", "ar,en;q=0.9,en-US;q=0.8", listOf("ar", "en-US", "en"))
            }
            t == "fr" || t == "fr-fr" || t == "french" -> {
                LanguageProfile("fr-FR", "fr-FR,fr;q=0.9,en-US;q=0.8,en;q=0.7", listOf("fr-FR", "fr", "en-US", "en"))
            }
            t == "es" || t == "es-es" || t == "spanish" -> {
                LanguageProfile("es-ES", "es-ES,es;q=0.9,en-US;q=0.8,en;q=0.7", listOf("es-ES", "es", "en-US", "en"))
            }
            t == "de" || t == "de-de" || t == "german" -> {
                LanguageProfile("de-DE", "de-DE,de;q=0.9,en-US;q=0.8,en;q=0.7", listOf("de-DE", "de", "en-US", "en"))
            }
            else -> {
                val clean = t.filter { it in 'a'..'z' || it in 'A'..'Z' || it == '-' || it == '_' }
                    .replace('_', '-')
                if (clean.length in 2..12) {
                    val langPart = clean.substringBefore('-')
                    LanguageProfile(clean, "$clean,$langPart;q=0.9,en-US;q=0.8,en;q=0.7", listOf(clean, langPart, "en-US", "en"))
                } else {
                    LanguageProfile("en-US", "en-US,en;q=0.9", listOf("en-US", "en"))
                }
            }
        }
    }

    fun loadCustomLanguage(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_CUSTOM_LANG, null)?.trim().orEmpty()
        val prof = resolveLanguageProfile(saved)
        if (saved != prof.displayTag) {
            saveCustomLanguage(context, prof.displayTag)
        }
        return prof.displayTag
    }

    fun saveCustomLanguage(context: Context, rawLang: String): String {
        val prof = resolveCountryLanguage(rawLang)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CUSTOM_LANG, prof.displayTag)
            .apply()
        return prof.displayTag
    }

    fun isDesktopModeEnabled(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_DESKTOP_MODE, false)
    }

    fun setDesktopModeEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DESKTOP_MODE, enabled)
            .apply()
    }

    fun isTrackerBlockerEnabled(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_TRACKER_BLOCK, true)
    }

    fun setTrackerBlockerEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_TRACKER_BLOCK, enabled)
            .apply()
    }

    fun isHttpsUpgradeEnabled(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_HTTPS_UPGRADE, true)
    }

    fun setHttpsUpgradeEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HTTPS_UPGRADE, enabled)
            .apply()
    }

    fun isWebRtcBlockEnabled(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_WEBRTC_BLOCK, true)
    }

    fun setWebRtcBlockEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_WEBRTC_BLOCK, enabled)
            .apply()
    }

    fun isCloudflareDohEnabled(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_DOH_ENABLED, true)
    }

    fun setCloudflareDohEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DOH_ENABLED, enabled)
            .apply()
    }

    private val BLOCKED_TRACKER_SUFFIXES = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "google-analytics.com",
        "googletagmanager.com",
        "googletagservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "hotjar.com",
        "hotjar.io",
        "mixpanel.com",
        "segment.io",
        "segment.com",
        "amplitude.com",
        "fullstory.com",
        "mouseflow.com",
        "clarity.ms",
        "fpjs.io",
        "fingerprintjs.com",
        "openfpcdn.io",
        "fpnpmcdn.net",
        "scorecardresearch.com",
        "quantserve.com",
        "taboola.com",
        "outbrain.com",
        "criteo.com",
        "criteo.net",
        "adnxs.com",
        "pubmatic.com",
        "rubiconproject.com",
        "adsrvr.org",
        "mc.yandex.ru",
        "branch.io",
        "app.link",
        "appsflyer.com",
        "adjust.com",
        "kochava.com",
        "onesignal.com",
        "newrelic.com",
        "nr-data.net",
        "bugsnag.com",
        "sentry-cdn.com",
        "omtrdc.net",
        "demdex.net",
        "bluekai.com",
        "krxd.net",
        "exelator.com",
        "rlcdn.com",
        "casalemedia.com",
        "openx.net",
        "amazon-adsystem.com",
        "moatads.com",
        "adsafeprotected.com",
        "bidswitch.net",
        "tapad.com",
        "teads.tv",
        "sharethrough.com",
        "chartbeat.com",
        "chartbeat.net",
        "kissmetrics.com",
        "heapanalytics.com",
        "intercom.io",
        "tiktokw.us",
        "analytics.tiktok.com",
        "ads.twitter.com",
        "analytics.twitter.com",
        "bat.bing.com"
    )

    fun isBlockedTrackerHost(requestHost: String, pageHost: String): Boolean {
        val h = requestHost.trim().lowercase(Locale.US)
        if (h.isEmpty()) return false
        val p = pageHost.trim().lowercase(Locale.US)
        // Never block first-party resources on the site the user intentionally opened
        if (p.isNotEmpty() && (h == p || h.endsWith(".$p") || p.endsWith(".$h"))) {
            return false
        }
        for (suffix in BLOCKED_TRACKER_SUFFIXES) {
            if (h == suffix || h.endsWith(".$suffix")) {
                return true
            }
        }
        return false
    }

    fun sanitizeHeaderValue(raw: String): String {
        return resolveLanguageProfile(raw).acceptHeader
    }

    fun loadConfig(context: Context): Pair<Boolean, DarkWebProxyConfig> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getBoolean(KEY_SAVED, false)
        val schemeName = prefs.getString(KEY_SCHEME, ProxyScheme.AUTO.name).orEmpty()
        val scheme = ProxyScheme.entries.firstOrNull { it.name == schemeName } ?: ProxyScheme.AUTO
        val savedDns = prefs.getString(KEY_DNS, null)?.trim().orEmpty().ifEmpty { DEFAULT_CLOUDFLARE_DNS }
        val cfg = DarkWebProxyConfig(
            host = prefs.getString(KEY_HOST, "").orEmpty(),
            port = prefs.getInt(KEY_PORT, 0),
            dns = savedDns,
            user = prefs.getString(KEY_USER, "").orEmpty(),
            pass = prefs.getString(KEY_PASS, "").orEmpty(),
            scheme = scheme
        )
        return (saved && cfg.hasUpstreamProxy()) to cfg
    }

    fun isSavedEnabled(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_ENABLED, false)
    }

    fun setSavedEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }

    fun saveConfig(context: Context, config: DarkWebProxyConfig) {
        val cleanDns = config.effectiveDnsString()
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_HOST, config.cleanHost())
            .putInt(KEY_PORT, config.port.coerceAtLeast(0))
            .putString(KEY_DNS, cleanDns)
            .putString(KEY_USER, config.user.trim())
            .putString(KEY_PASS, config.pass)
            .putString(KEY_SCHEME, config.scheme.name)
            .putBoolean(KEY_SAVED, config.hasUpstreamProxy())
            .apply()
    }

    fun clearSavedConfig(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_HOST)
            .remove(KEY_PORT)
            .putString(KEY_DNS, DEFAULT_CLOUDFLARE_DNS)
            .remove(KEY_USER)
            .remove(KEY_PASS)
            .remove(KEY_SCHEME)
            .putBoolean(KEY_SAVED, false)
            .putBoolean(KEY_ENABLED, false)
            .apply()
    }

    fun parseServerInput(
        rawServer: String,
        explicitPort: Int,
        explicitDns: String,
        explicitUser: String,
        explicitPass: String,
        explicitScheme: ProxyScheme
    ): DarkWebProxyConfig {
        val raw = rawServer.trim()
        val lower = raw.lowercase(Locale.US)
        val detectedScheme = when {
            lower.startsWith("socks5h://") ||
                lower.startsWith("socks5://") ||
                lower.startsWith("socks4://") ||
                lower.startsWith("socks://") -> ProxyScheme.SOCKS5
            lower.startsWith("http://") || lower.startsWith("https://") -> ProxyScheme.HTTP
            else -> explicitScheme
        }

        var stripped = raw
            .replace(Regex("^(?:https?|socks5h?|socks4|socks)://", RegexOption.IGNORE_CASE), "")
            .substringBefore("/")
            .substringBefore("?")
            .trim()

        var parsedUser = explicitUser.trim()
        var parsedPass = explicitPass
        var parsedPort = explicitPort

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
            val segs = stripped.split(':')
            if (segs.size == 2) {
                val p = segs[1].trim().toIntOrNull()
                if (p != null && p in 1..65535) {
                    stripped = segs[0].trim()
                    if (parsedPort !in 1..65535) parsedPort = p
                }
            } else if (segs.size == 4) {
                val p = segs[1].trim().toIntOrNull()
                if (p != null && p in 1..65535) {
                    stripped = segs[0].trim()
                    if (parsedPort !in 1..65535) parsedPort = p
                    if (parsedUser.isEmpty()) parsedUser = segs[2].trim()
                    if (parsedPass.isEmpty()) parsedPass = segs[3]
                }
            }
        } else {
            val closeIdx = stripped.indexOf(']')
            if (closeIdx > 0) {
                val inner = stripped.substring(1, closeIdx).trim()
                val rest = stripped.substring(closeIdx + 1).trim()
                if (rest.startsWith(":")) {
                    val p = rest.substring(1).toIntOrNull()
                    if (p != null && p in 1..65535 && parsedPort !in 1..65535) parsedPort = p
                }
                stripped = inner
            }
        }

        return DarkWebProxyConfig(
            host = stripped.trim(),
            port = parsedPort.coerceAtLeast(0),
            dns = explicitDns.trim(),
            user = parsedUser,
            pass = parsedPass,
            scheme = detectedScheme
        )
    }

    private fun parseIpv4Literal(host: String): ByteArray? {
        val parts = host.trim().split('.')
        if (parts.size != 4) return null
        val out = ByteArray(4)
        for (i in 0..3) {
            val n = parts[i].toIntOrNull() ?: return null
            if (n !in 0..255) return null
            out[i] = n.toByte()
        }
        return out
    }

    private val dohHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .connectTimeout(3200, TimeUnit.MILLISECONDS)
            .readTimeout(3200, TimeUnit.MILLISECONDS)
            .writeTimeout(3200, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val DNS_MESSAGE_MEDIA_TYPE = "application/dns-message".toMediaType()

    private fun dohEndpointForIp(serverIp: String): String? {
        return when (serverIp.trim()) {
            "1.1.1.1" -> "https://1.1.1.1/dns-query"
            "1.0.0.1" -> "https://1.0.0.1/dns-query"
            "1.1.1.2" -> "https://1.1.1.2/dns-query"
            "1.0.0.2" -> "https://1.0.0.2/dns-query"
            "1.1.1.3" -> "https://1.1.1.3/dns-query"
            "1.0.0.3" -> "https://1.0.0.3/dns-query"
            "8.8.8.8" -> "https://8.8.8.8/dns-query"
            "8.8.4.4" -> "https://8.8.4.4/dns-query"
            "9.9.9.9" -> "https://9.9.9.9/dns-query"
            else -> null
        }
    }

    /**
     * Encrypted RFC-8484 Cloudflare DNS-over-HTTPS (DoH) + RFC-1035 UDP/TCP resolver.
     * Defaults to Cloudflare 1.1.1.1 / 1.0.0.1 over HTTPS (port 443) so mobile ISPs cannot
     * hijack or leak DNS queries on port 53.
     */
    class CustomDnsResolver(
        private val dnsServers: List<Pair<String, Int>>,
        private val useDoh: Boolean = true
    ) : Dns {
        private data class CacheEntry(val addrs: List<InetAddress>, val expiresAtMs: Long)

        private val cache = ConcurrentHashMap<String, CacheEntry>()
        private val txIdGen = AtomicInteger((System.currentTimeMillis() and 0x7FFF).toInt())

        private fun effectiveServers(): List<Pair<String, Int>> {
            return if (dnsServers.isNotEmpty()) dnsServers else listOf("1.1.1.1" to 53, "1.0.0.1" to 53)
        }

        override fun lookup(hostname: String): List<InetAddress> {
            val clean = hostname.trim().lowercase(Locale.US)
            if (clean.isEmpty()) throw IOException("Empty hostname")
            parseIpv4Literal(clean)?.let {
                return listOf(InetAddress.getByAddress(clean, it))
            }
            if (clean == "localhost" || clean == "127.0.0.1" || clean == "::1") {
                return Dns.SYSTEM.lookup(clean)
            }
            val now = System.currentTimeMillis()
            cache[clean]?.let { entry ->
                if (entry.expiresAtMs > now && entry.addrs.isNotEmpty()) {
                    return entry.addrs
                }
            }

            val servers = effectiveServers()
            // 1) Try Encrypted DNS-over-HTTPS (DoH) first for Cloudflare / known DoH IPs
            if (useDoh) {
                for ((serverIp, _) in servers) {
                    val endpoint = dohEndpointForIp(serverIp) ?: continue
                    val (resolved, ttlSec) = queryDohA(clean, endpoint)
                    if (resolved.isNotEmpty()) {
                        val ttlMs = ttlSec.coerceIn(30L, 300L) * 1000L
                        cache[clean] = CacheEntry(resolved, now + ttlMs)
                        return resolved
                    }
                }
            }

            // 2) Try RFC-1035 UDP/TCP port 53 against configured servers
            for ((serverIp, serverPort) in servers) {
                val (resolved, ttlSec) = queryServerA(clean, serverIp, serverPort, timeoutMs = 2200)
                if (resolved.isNotEmpty()) {
                    val ttlMs = ttlSec.coerceIn(30L, 300L) * 1000L
                    cache[clean] = CacheEntry(resolved, now + ttlMs)
                    return resolved
                }
            }

            // 3) If custom DNS failed and wasn't Cloudflare, fallback to Cloudflare DoH before system DNS
            if (useDoh && servers.none { it.first == "1.1.1.1" || it.first == "1.0.0.1" }) {
                for (endpoint in listOf("https://1.1.1.1/dns-query", "https://1.0.0.1/dns-query")) {
                    val (resolved, ttlSec) = queryDohA(clean, endpoint)
                    if (resolved.isNotEmpty()) {
                        val ttlMs = ttlSec.coerceIn(30L, 300L) * 1000L
                        cache[clean] = CacheEntry(resolved, now + ttlMs)
                        return resolved
                    }
                }
            }

            val sys = Dns.SYSTEM.lookup(clean)
            val v4 = sys.filterIsInstance<Inet4Address>()
            return if (v4.isNotEmpty()) v4 else sys
        }

        fun probeDns(hostname: String): Pair<List<InetAddress>, Long> {
            val t0 = System.currentTimeMillis()
            val clean = hostname.trim().lowercase(Locale.US)
            val servers = effectiveServers()
            if (useDoh) {
                for ((serverIp, _) in servers) {
                    val endpoint = dohEndpointForIp(serverIp) ?: continue
                    val (res, _) = queryDohA(clean, endpoint)
                    if (res.isNotEmpty()) {
                        return res to (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                    }
                }
            }
            for ((serverIp, serverPort) in servers) {
                val (res, _) = queryServerA(clean, serverIp, serverPort, timeoutMs = 2600)
                if (res.isNotEmpty()) {
                    return res to (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                }
            }
            return emptyList<InetAddress>() to (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        }

        private fun queryDohA(host: String, endpointUrl: String): Pair<List<InetAddress>, Long> {
            val txId = 0 // RFC 8484 recommends ID=0 for DoH caching
            val queryPacket = buildDnsQueryPacket(txId, host) ?: return emptyList<InetAddress>() to 60L
            return try {
                val req = Request.Builder()
                    .url(endpointUrl)
                    .header("Accept", "application/dns-message")
                    .header("Content-Type", "application/dns-message")
                    .post(queryPacket.toRequestBody(DNS_MESSAGE_MEDIA_TYPE))
                    .build()
                dohHttpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) return emptyList<InetAddress>() to 60L
                    val bytes = res.body?.bytes() ?: return emptyList<InetAddress>() to 60L
                    parseDnsARecords(bytes, bytes.size, expectedTxId = -1, host = host)
                }
            } catch (_: Exception) {
                emptyList<InetAddress>() to 60L
            }
        }

        private fun queryServerA(host: String, serverIp: String, serverPort: Int, timeoutMs: Int): Pair<List<InetAddress>, Long> {
            val txId = txIdGen.incrementAndGet() and 0xFFFF
            val queryPacket = buildDnsQueryPacket(txId, host) ?: return emptyList<InetAddress>() to 60L
            val serverAddr = try {
                InetAddress.getByName(serverIp)
            } catch (_: Exception) {
                return emptyList<InetAddress>() to 60L
            }

            // 1) Try UDP
            var udpTruncated = false
            var sock: DatagramSocket? = null
            try {
                sock = DatagramSocket()
                sock.soTimeout = timeoutMs
                sock.send(DatagramPacket(queryPacket, queryPacket.size, serverAddr, serverPort))
                val rxBuf = ByteArray(1536)
                val rxPkt = DatagramPacket(rxBuf, rxBuf.size)
                sock.receive(rxPkt)
                val len = rxPkt.length
                if (len >= 12) {
                    val flags = ((rxBuf[2].toInt() and 0xFF) shl 8) or (rxBuf[3].toInt() and 0xFF)
                    udpTruncated = (flags and 0x0200) != 0
                    val parsed = parseDnsARecords(rxBuf, len, txId, host)
                    if (parsed.first.isNotEmpty()) return parsed
                }
            } catch (_: Exception) {
            } finally {
                try { sock?.close() } catch (_: Exception) {}
            }

            // 2) Fallback to TCP (always if truncated, or if UDP blocked on network)
            if (udpTruncated || dnsServers.isNotEmpty()) {
                var tcp: Socket? = null
                try {
                    tcp = Socket()
                    tcp.connect(InetSocketAddress(serverAddr, serverPort), timeoutMs)
                    tcp.soTimeout = timeoutMs
                    val out = DataOutputStream(tcp.getOutputStream())
                    out.writeShort(queryPacket.size)
                    out.write(queryPacket)
                    out.flush()
                    val ins = DataInputStream(tcp.getInputStream())
                    val respLen = ins.readUnsignedShort()
                    if (respLen in 12..8192) {
                        val respBuf = ByteArray(respLen)
                        ins.readFully(respBuf)
                        return parseDnsARecords(respBuf, respLen, txId, host)
                    }
                } catch (_: Exception) {
                } finally {
                    try { tcp?.close() } catch (_: Exception) {}
                }
            }
            return emptyList<InetAddress>() to 60L
        }

        private fun buildDnsQueryPacket(txId: Int, host: String): ByteArray? {
            val labels = host.split('.').filter { it.isNotEmpty() }
            if (labels.isEmpty()) return null
            val out = ByteArrayOutputStream(64)
            // Header (12 bytes)
            out.write((txId ushr 8) and 0xFF)
            out.write(txId and 0xFF)
            out.write(0x01) // RD = 1
            out.write(0x00)
            out.write(0x00); out.write(0x01) // QDCOUNT = 1
            out.write(0x00); out.write(0x00) // ANCOUNT = 0
            out.write(0x00); out.write(0x00) // NSCOUNT = 0
            out.write(0x00); out.write(0x00) // ARCOUNT = 0

            for (label in labels) {
                val bytes = label.toByteArray(StandardCharsets.US_ASCII)
                if (bytes.isEmpty() || bytes.size > 63) return null
                out.write(bytes.size)
                out.write(bytes)
            }
            out.write(0x00)
            out.write(0x00); out.write(0x01) // QTYPE = A (1)
            out.write(0x00); out.write(0x01) // QCLASS = IN (1)
            return out.toByteArray()
        }

        private fun parseDnsARecords(buf: ByteArray, len: Int, expectedTxId: Int, host: String): Pair<List<InetAddress>, Long> {
            if (len < 12) return emptyList<InetAddress>() to 60L
            val rxId = ((buf[0].toInt() and 0xFF) shl 8) or (buf[1].toInt() and 0xFF)
            if (expectedTxId >= 0 && rxId != expectedTxId) return emptyList<InetAddress>() to 60L
            val qdCount = ((buf[4].toInt() and 0xFF) shl 8) or (buf[5].toInt() and 0xFF)
            val anCount = ((buf[6].toInt() and 0xFF) shl 8) or (buf[7].toInt() and 0xFF)
            if (anCount <= 0) return emptyList<InetAddress>() to 60L

            var pos = 12
            for (i in 0 until qdCount) {
                pos = skipDnsName(buf, len, pos)
                if (pos < 0 || pos + 4 > len) return emptyList<InetAddress>() to 60L
                pos += 4 // QTYPE + QCLASS
            }

            val results = mutableListOf<InetAddress>()
            var minTtl = 120L
            for (i in 0 until anCount) {
                pos = skipDnsName(buf, len, pos)
                if (pos < 0 || pos + 10 > len) break
                val rType = ((buf[pos].toInt() and 0xFF) shl 8) or (buf[pos + 1].toInt() and 0xFF)
                val rClass = ((buf[pos + 2].toInt() and 0xFF) shl 8) or (buf[pos + 3].toInt() and 0xFF)
                val ttl = ((buf[pos + 4].toLong() and 0xFF) shl 24) or
                    ((buf[pos + 5].toLong() and 0xFF) shl 16) or
                    ((buf[pos + 6].toLong() and 0xFF) shl 8) or
                    (buf[pos + 7].toLong() and 0xFF)
                val rdLen = ((buf[pos + 8].toInt() and 0xFF) shl 8) or (buf[pos + 9].toInt() and 0xFF)
                pos += 10
                if (pos + rdLen > len) break
                if (rType == 1 && rClass == 1 && rdLen == 4) {
                    val ipBytes = byteArrayOf(buf[pos], buf[pos + 1], buf[pos + 2], buf[pos + 3])
                    try {
                        results.add(InetAddress.getByAddress(host, ipBytes))
                        if (ttl in 30L..600L && ttl < minTtl) minTtl = ttl
                    } catch (_: Exception) {
                    }
                }
                pos += rdLen
            }
            return results to minTtl
        }

        private fun skipDnsName(buf: ByteArray, len: Int, start: Int): Int {
            var pos = start
            var steps = 0
            while (pos < len && steps++ < 128) {
                val b = buf[pos].toInt() and 0xFF
                if (b == 0) return pos + 1
                if ((b and 0xC0) == 0xC0) {
                    return if (pos + 2 <= len) pos + 2 else -1
                }
                pos += 1 + b
            }
            return -1
        }
    }

    private fun readFullyOrThrow(ins: InputStream, buf: ByteArray, len: Int) {
        var off = 0
        while (off < len) {
            val r = ins.read(buf, off, len - off)
            if (r < 0) throw EOFException("Stream closed")
            off += r
        }
    }

    private fun performSocks5Handshake(
        sock: Socket,
        targetHost: String,
        targetPort: Int,
        user: String,
        pass: String
    ) {
        val ins = sock.getInputStream()
        val outs = sock.getOutputStream()

        val hasAuth = user.isNotEmpty() || pass.isNotEmpty()
        if (hasAuth) {
            outs.write(byteArrayOf(0x05, 0x02, 0x00, 0x02))
        } else {
            outs.write(byteArrayOf(0x05, 0x01, 0x00))
        }
        outs.flush()

        val methodReply = ByteArray(2)
        readFullyOrThrow(ins, methodReply, 2)
        if (methodReply[0] != 0x05.toByte()) {
            throw IOException("Invalid SOCKS5 version")
        }
        val method = methodReply[1].toInt() and 0xFF
        if (method == 0xFF) {
            throw IOException("SOCKS5 Auth rejected")
        }
        if (method == 0x02) {
            val uBytes = user.toByteArray(StandardCharsets.UTF_8)
            val pBytes = pass.toByteArray(StandardCharsets.UTF_8)
            if (uBytes.size > 255 || pBytes.size > 255) throw IOException("Credentials too long")
            val authPacket = ByteArray(3 + uBytes.size + pBytes.size)
            authPacket[0] = 0x01
            authPacket[1] = uBytes.size.toByte()
            System.arraycopy(uBytes, 0, authPacket, 2, uBytes.size)
            authPacket[2 + uBytes.size] = pBytes.size.toByte()
            System.arraycopy(pBytes, 0, authPacket, 3 + uBytes.size, pBytes.size)
            outs.write(authPacket)
            outs.flush()

            val authReply = ByteArray(2)
            readFullyOrThrow(ins, authReply, 2)
            if (authReply[1] != 0x00.toByte()) {
                throw IOException("SOCKS5 Auth Failed")
            }
        } else if (method != 0x00) {
            throw IOException("Unsupported SOCKS5 auth method: $method")
        }

        val literalV4 = parseIpv4Literal(targetHost)
        val reqBytes: ByteArray = if (literalV4 != null) {
            byteArrayOf(
                0x05, 0x01, 0x00, 0x01,
                literalV4[0], literalV4[1], literalV4[2], literalV4[3],
                ((targetPort ushr 8) and 0xFF).toByte(),
                (targetPort and 0xFF).toByte()
            )
        } else {
            val hostBytes = targetHost.toByteArray(StandardCharsets.UTF_8)
            if (hostBytes.isEmpty() || hostBytes.size > 255) throw IOException("Invalid host: $targetHost")
            ByteArray(7 + hostBytes.size).also { b ->
                b[0] = 0x05
                b[1] = 0x01
                b[2] = 0x00
                b[3] = 0x03
                b[4] = hostBytes.size.toByte()
                System.arraycopy(hostBytes, 0, b, 5, hostBytes.size)
                b[5 + hostBytes.size] = ((targetPort ushr 8) and 0xFF).toByte()
                b[6 + hostBytes.size] = (targetPort and 0xFF).toByte()
            }
        }
        outs.write(reqBytes)
        outs.flush()

        val connHeader = ByteArray(4)
        readFullyOrThrow(ins, connHeader, 4)
        if (connHeader[0] != 0x05.toByte()) throw IOException("Invalid SOCKS5 reply")
        val rep = connHeader[1].toInt() and 0xFF
        val atyp = connHeader[3].toInt() and 0xFF
        val skipLen = when (atyp) {
            0x01 -> 6
            0x04 -> 18
            0x03 -> {
                val lb = ByteArray(1)
                readFullyOrThrow(ins, lb, 1)
                (lb[0].toInt() and 0xFF) + 2
            }
            else -> throw IOException("Unknown SOCKS5 reply ATYP")
        }
        readFullyOrThrow(ins, ByteArray(skipLen), skipLen)
        if (rep != 0x00) {
            throw IOException("SOCKS5 connect error ($rep)")
        }
    }

    private fun openHttpProxyConnect(
        resolvedProxy: InetAddress,
        proxyPort: Int,
        proxyUser: String,
        proxyPass: String,
        targetHost: String,
        targetPort: Int
    ): Socket {
        val rs = Socket()
        rs.connect(InetSocketAddress(resolvedProxy, proxyPort), 14_000)
        rs.soTimeout = 18_000
        try {
            val rOut = rs.getOutputStream()
            val req = buildString {
                append("CONNECT ").append(targetHost).append(':').append(targetPort).append(" HTTP/1.1\r\n")
                append("Host: ").append(targetHost).append(':').append(targetPort).append("\r\n")
                if (proxyUser.isNotEmpty() || proxyPass.isNotEmpty()) {
                    append("Proxy-Authorization: ").append(Credentials.basic(proxyUser, proxyPass)).append("\r\n")
                }
                append("Proxy-Connection: Keep-Alive\r\n\r\n")
            }
            rOut.write(req.toByteArray(StandardCharsets.ISO_8859_1))
            rOut.flush()

            val rIn = rs.getInputStream()
            val respBuf = ByteArrayOutputStream()
            var match = 0
            while (respBuf.size() < 16384) {
                val b = rIn.read()
                if (b < 0) throw EOFException("Upstream HTTP proxy closed")
                respBuf.write(b)
                match = when (match) {
                    0 -> if (b == '\r'.code) 1 else 0
                    1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                    2 -> if (b == '\r'.code) 3 else 0
                    3 -> if (b == '\n'.code) 4 else if (b == '\r'.code) 1 else 0
                    else -> 0
                }
                if (match == 4) break
            }
            val status = String(respBuf.toByteArray(), StandardCharsets.ISO_8859_1)
                .lineSequence().firstOrNull().orEmpty()
            if (!status.contains(" 200")) {
                throw IOException("HTTP proxy refused CONNECT: $status")
            }
            return rs
        } catch (e: Exception) {
            try { rs.close() } catch (_: Exception) {}
            throw e
        }
    }

    /**
     * Local 127.0.0.1 HTTP CONNECT bridge that routes the ENTIRE WebView through:
     * 1) Upstream HTTP / SOCKS5 proxy + Cloudflare DoH / Custom DNS (when Proxy is ON), OR
     * 2) Direct TCP socket resolved via encrypted Cloudflare DoH 1.1.1.1 / 1.0.0.1 (when Proxy is OFF).
     */
    class DarkWebProxyBridge(
        private val config: DarkWebProxyConfig,
        private val useDoh: Boolean = true
    ) : java.io.Closeable {
        private val closed = AtomicBoolean(false)
        private val serverSocket = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
        private val activeSockets = Collections.synchronizedSet(HashSet<Socket>())
        private val dnsResolver = CustomDnsResolver(config.cleanEffectiveDnsList(), useDoh = useDoh)

        @Volatile
        private var resolvedAutoScheme: ProxyScheme? = if (config.scheme != ProxyScheme.AUTO) config.scheme else null

        fun getDetectedScheme(): ProxyScheme? = resolvedAutoScheme

        val localPort: Int get() = serverSocket.localPort

        init {
            Thread({
                while (!closed.get() && !serverSocket.isClosed) {
                    val clientSock = try {
                        serverSocket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    activeSockets.add(clientSock)
                    val worker = Thread { handleClient(clientSock) }
                    worker.isDaemon = true
                    worker.start()
                }
            }, "DarkWebProxyBridge-${serverSocket.localPort}").apply {
                isDaemon = true
                start()
            }
        }

        private fun resolveTargetViaCustomDnsIfSet(targetHost: String): String? {
            if (!config.hasCustomDns()) return null
            if (parseIpv4Literal(targetHost) != null) return targetHost
            return try {
                dnsResolver.probeDns(targetHost).first.firstOrNull()?.hostAddress
            } catch (_: Exception) {
                null
            }
        }

        private fun handleClient(clientSock: Socket) {
            var remoteSock: Socket? = null
            try {
                clientSock.soTimeout = 25_000
                val rawIn = clientSock.getInputStream()
                val headerBytes = ByteArrayOutputStream()
                var match = 0
                while (headerBytes.size() < 65536) {
                    val b = rawIn.read()
                    if (b < 0) return
                    headerBytes.write(b)
                    match = when (match) {
                        0 -> if (b == '\r'.code) 1 else 0
                        1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                        2 -> if (b == '\r'.code) 3 else 0
                        3 -> if (b == '\n'.code) 4 else if (b == '\r'.code) 1 else 0
                        else -> 0
                    }
                    if (match == 4) break
                }
                val headerText = String(headerBytes.toByteArray(), StandardCharsets.ISO_8859_1)
                val firstLine = headerText.lineSequence().firstOrNull().orEmpty().trim()
                val parts = firstLine.split(' ')
                if (parts.size < 2) return
                val method = parts[0].uppercase(Locale.US)
                val target = parts[1].trim()

                if (method == "CONNECT") {
                    val hostPort = target.substringBefore("/")
                    val targetHost: String
                    val targetPort: Int
                    if (hostPort.startsWith("[")) {
                        val endBracket = hostPort.indexOf(']')
                        targetHost = hostPort.substring(1, endBracket)
                        targetPort = hostPort.substring(endBracket + 1).removePrefix(":").toIntOrNull() ?: 443
                    } else {
                        targetHost = hostPort.substringBefore(":")
                        targetPort = hostPort.substringAfter(":", "443").toIntOrNull() ?: 443
                    }
                    remoteSock = openConnection(targetHost, targetPort)
                    activeSockets.add(remoteSock)
                    val cOut = clientSock.getOutputStream()
                    cOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
                    cOut.flush()
                    clientSock.soTimeout = 0
                    remoteSock.soTimeout = 0
                    relayBidirectional(clientSock, remoteSock)
                } else {
                    val parsedUrl = try { URL(target) } catch (_: Exception) { null }
                    val targetHost = parsedUrl?.host?.takeIf { it.isNotBlank() }
                        ?: headerText.lines().firstOrNull { it.startsWith("Host:", ignoreCase = true) }
                            ?.substringAfter(":")?.trim()?.substringBefore(":").orEmpty()
                    val targetPort = if (parsedUrl != null && parsedUrl.port > 0) parsedUrl.port else 80
                    if (targetHost.isBlank()) return
                    remoteSock = openConnection(targetHost, targetPort)
                    activeSockets.add(remoteSock)
                    val pathPart = parsedUrl?.file?.ifEmpty { "/" } ?: target
                    val rewrittenFirst = "$method $pathPart ${parts.getOrElse(2) { "HTTP/1.1" }}"
                    val lines = headerText.split("\r\n")
                    val forwardBuf = StringBuilder(rewrittenFirst).append("\r\n")
                    for (idx in 1 until lines.size) {
                        val ln = lines[idx]
                        if (ln.isEmpty()) break
                        if (ln.startsWith("Proxy-Connection:", ignoreCase = true) ||
                            ln.startsWith("Proxy-Authorization:", ignoreCase = true) ||
                            ln.startsWith("X-Requested-With:", ignoreCase = true)
                        ) continue
                        forwardBuf.append(ln).append("\r\n")
                    }
                    forwardBuf.append("Connection: close\r\n\r\n")
                    val rOut = remoteSock.getOutputStream()
                    rOut.write(forwardBuf.toString().toByteArray(StandardCharsets.ISO_8859_1))
                    rOut.flush()
                    clientSock.soTimeout = 0
                    remoteSock.soTimeout = 0
                    relayBidirectional(clientSock, remoteSock)
                }
            } catch (_: Exception) {
            } finally {
                try { activeSockets.remove(clientSock) } catch (_: Exception) {}
                try { clientSock.close() } catch (_: Exception) {}
                if (remoteSock != null) {
                    try { activeSockets.remove(remoteSock) } catch (_: Exception) {}
                    try { remoteSock.close() } catch (_: Exception) {}
                }
            }
        }

        private fun openConnection(targetHost: String, targetPort: Int): Socket {
            if (!config.hasUpstreamProxy()) {
                // Direct mode using Encrypted Cloudflare DoH / Custom DNS resolver
                val addrs = dnsResolver.lookup(targetHost)
                var lastErr: Exception? = null
                val candidates = if (addrs.isNotEmpty()) addrs.take(2) else listOf(InetAddress.getByName(targetHost))
                for (addr in candidates) {
                    val rs = Socket()
                    try {
                        rs.tcpNoDelay = true
                        rs.connect(InetSocketAddress(addr, targetPort), 12_000)
                        rs.soTimeout = 20_000
                        return rs
                    } catch (e: Exception) {
                        lastErr = e
                        try { rs.close() } catch (_: Exception) {}
                    }
                }
                throw lastErr ?: IOException("Failed to connect to $targetHost:$targetPort")
            }

            val cleanHost = config.cleanHost()
            val resolvedProxy = dnsResolver.lookup(cleanHost).firstOrNull()
                ?: InetAddress.getByName(cleanHost)
            // When using an upstream proxy, pass targetHost directly so the proxy
            // performs remote DNS resolution in its own exit country (zero DNS leak).
            val connectHost = targetHost

            val preferred = resolvedAutoScheme ?: config.scheme
            if (preferred == ProxyScheme.SOCKS5) {
                return openSocks5WithFallback(resolvedProxy, connectHost, targetHost, targetPort)
            }
            if (preferred == ProxyScheme.HTTP) {
                return openHttpWithFallback(resolvedProxy, connectHost, targetHost, targetPort)
            }

            // AUTO: Try HTTP first (unless SOCKS5 succeeds after HTTP fails)
            return try {
                val s = openHttpWithFallback(resolvedProxy, connectHost, targetHost, targetPort)
                resolvedAutoScheme = ProxyScheme.HTTP
                s
            } catch (httpErr: Exception) {
                if (httpErr.message?.contains("407") == true) throw httpErr
                try {
                    val s = openSocks5WithFallback(resolvedProxy, connectHost, targetHost, targetPort)
                    resolvedAutoScheme = ProxyScheme.SOCKS5
                    s
                } catch (_: Exception) {
                    throw httpErr
                }
            }
        }

        private fun openHttpWithFallback(
            resolvedProxy: InetAddress,
            preferredHostOrIp: String,
            originalHost: String,
            targetPort: Int
        ): Socket {
            return try {
                openHttpProxyConnect(
                    resolvedProxy,
                    config.port,
                    config.user,
                    config.pass,
                    preferredHostOrIp,
                    targetPort
                )
            } catch (firstErr: Exception) {
                if (preferredHostOrIp != originalHost &&
                    firstErr.message?.contains("407") != true
                ) {
                    openHttpProxyConnect(
                        resolvedProxy,
                        config.port,
                        config.user,
                        config.pass,
                        originalHost,
                        targetPort
                    )
                } else {
                    throw firstErr
                }
            }
        }

        private fun openSocks5WithFallback(
            resolvedProxy: InetAddress,
            preferredHostOrIp: String,
            originalHost: String,
            targetPort: Int
        ): Socket {
            val rs = Socket()
            rs.connect(InetSocketAddress(resolvedProxy, config.port), 14_000)
            rs.soTimeout = 18_000
            return try {
                performSocks5Handshake(rs, preferredHostOrIp, targetPort, config.user, config.pass)
                rs
            } catch (firstErr: Exception) {
                try { rs.close() } catch (_: Exception) {}
                if (preferredHostOrIp != originalHost &&
                    firstErr.message?.contains("Auth", ignoreCase = true) != true
                ) {
                    val retrySock = Socket()
                    retrySock.connect(InetSocketAddress(resolvedProxy, config.port), 14_000)
                    retrySock.soTimeout = 18_000
                    try {
                        performSocks5Handshake(retrySock, originalHost, targetPort, config.user, config.pass)
                        retrySock
                    } catch (e: Exception) {
                        try { retrySock.close() } catch (_: Exception) {}
                        throw e
                    }
                } else {
                    throw firstErr
                }
            }
        }

        private fun relayBidirectional(a: Socket, b: Socket) {
            val t = Thread {
                copyStreamQuiet(b.getInputStream(), a.getOutputStream())
                try { a.shutdownOutput() } catch (_: Exception) {}
            }
            t.isDaemon = true
            t.start()
            copyStreamQuiet(a.getInputStream(), b.getOutputStream())
            try { b.shutdownOutput() } catch (_: Exception) {}
            try { t.join(400L) } catch (_: Exception) {}
        }

        private fun copyStreamQuiet(ins: InputStream, outs: OutputStream) {
            val buf = ByteArray(8192)
            try {
                while (!closed.get()) {
                    val n = ins.read(buf)
                    if (n <= 0) break
                    outs.write(buf, 0, n)
                    outs.flush()
                }
            } catch (_: Exception) {
            }
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            try { serverSocket.close() } catch (_: Exception) {}
            val snap = synchronized(activeSockets) { activeSockets.toList().also { activeSockets.clear() } }
            for (s in snap) {
                try { s.close() } catch (_: Exception) {}
            }
        }
    }

    fun testProxyAndDns(config: DarkWebProxyConfig, useDoh: Boolean = true): ProxyTestReport {
        val t0 = System.currentTimeMillis()
        val effectiveCfg = config.copy(dns = config.effectiveDnsString())

        val dnsServers = effectiveCfg.cleanEffectiveDnsList()
        val dnsResolver = CustomDnsResolver(dnsServers, useDoh = useDoh)
        val dnsStatus = if (dnsServers.isNotEmpty()) {
            val (addrs, dnsMs) = dnsResolver.probeDns("api.ipify.org")
            val primaryDns = dnsServers.first().let { (ip, p) -> if (p == 53) ip else "$ip:$p" }
            val protoTag = if (useDoh && dohEndpointForIp(dnsServers.first().first) != null) "DoH" else "DNS"
            if (addrs.isNotEmpty()) {
                "$protoTag $primaryDns OK (${addrs.first().hostAddress}, ${dnsMs}ms)"
            } else {
                "$protoTag $primaryDns unreachable (fallback ready)"
            }
        } else {
            "Cloudflare DoH 1.1.1.1"
        }

        if (!effectiveCfg.hasUpstreamProxy()) {
            return try {
                val client = OkHttpClient.Builder()
                    .dns(dnsResolver)
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(10, TimeUnit.SECONDS)
                    .build()
                val req = Request.Builder().url("https://api.ipify.org?format=json").get().build()
                client.newCall(req).execute().use { res ->
                    val body = res.body?.string().orEmpty()
                    val ip = try { JSONObject(body).optString("ip", "") } catch (_: Exception) { "" }
                    if (res.isSuccessful && ip.isNotEmpty()) {
                        ProxyTestReport(
                            ok = true,
                            exitIp = ip,
                            detectedScheme = ProxyScheme.HTTP,
                            latencyMs = System.currentTimeMillis() - t0,
                            dnsStatus = dnsStatus
                        )
                    } else {
                        ProxyTestReport(
                            ok = false,
                            dnsStatus = dnsStatus,
                            error = "Direct test HTTP ${res.code}"
                        )
                    }
                }
            } catch (e: Exception) {
                ProxyTestReport(
                    ok = false,
                    dnsStatus = dnsStatus,
                    error = e.localizedMessage ?: "Connection failed"
                )
            }
        }

        // Route test through a temporary DarkWebProxyBridge so it tests the exact bridge+DNS+Auth path!
        var bridge: DarkWebProxyBridge? = null
        return try {
            bridge = DarkWebProxyBridge(effectiveCfg, useDoh = useDoh)
            val testClient = OkHttpClient.Builder()
                .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", bridge.localPort)))
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .writeTimeout(12, TimeUnit.SECONDS)
                .build()

            val ipJsonReq = Request.Builder().url("https://api.ipify.org?format=json").get().build()
            val exitIp: String
            testClient.newCall(ipJsonReq).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    return ProxyTestReport(
                        ok = false,
                        dnsStatus = dnsStatus,
                        error = "Proxy HTTP ${res.code}"
                    )
                }
                exitIp = try { JSONObject(body).optString("ip", "").trim() } catch (_: Exception) { "" }
            }

            if (exitIp.isEmpty()) {
                return ProxyTestReport(
                    ok = false,
                    dnsStatus = dnsStatus,
                    error = "Empty IP response from proxy"
                )
            }

            val country = try {
                val geoReq = Request.Builder().url("http://ip-api.com/json/$exitIp?fields=country,countryCode").get().build()
                testClient.newCall(geoReq).execute().use { gRes ->
                    if (gRes.isSuccessful) {
                        val js = JSONObject(gRes.body?.string().orEmpty())
                        val cc = js.optString("countryCode", "")
                        val cn = js.optString("country", "")
                        if (cc.isNotEmpty() && cn.isNotEmpty()) "$cn ($cc)" else cn.ifEmpty { cc }
                    } else ""
                }
            } catch (_: Exception) {
                ""
            }

            ProxyTestReport(
                ok = true,
                exitIp = exitIp,
                country = country,
                detectedScheme = bridge.getDetectedScheme() ?: ProxyScheme.HTTP,
                latencyMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                dnsStatus = dnsStatus
            )
        } catch (e: Exception) {
            ProxyTestReport(
                ok = false,
                dnsStatus = dnsStatus,
                error = e.localizedMessage ?: "Proxy test failed"
            )
        } finally {
            try { bridge?.close() } catch (_: Exception) {}
        }
    }
}
