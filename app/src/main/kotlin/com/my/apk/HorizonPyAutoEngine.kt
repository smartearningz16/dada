package com.my.apk

import android.content.Context
import okhttp3.CacheControl
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.Proxy
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Collections
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream

/**
 * Muse Multi-Auto v8 (Android port matching cp.py).
 * All endpoint URLs, headers, UAs, worker limits, and names are fetched
 * fresh from Firebase Firestore (app_config/horizon_config) on every batch start (zero hardcoded config).
 */
object HorizonPyAutoEngine {

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val rng = SecureRandom()

    data class MuseConfig(
        val sendOtp: String,
        val confirmOtp: String,
        val register: String,
        val origin: String,
        val referer: String,
        val tosFallback: String,
        val xCaaEntry: String,
        val xRequestedWith: String,
        val cookieDomain: String,
        val csrfCookie: String,
        val ua: String,
        val secChUa: String,
        val secChPlatform: String
    )

    data class MetaConfig(
        val home: String,
        val forgotPage: String,
        val handleForgot: String,
        val sendNonce: String,
        val validateNonce: String,
        val updatePassword: String,
        val ua: String,
        val secChUa: String,
        val secChPlatform: String,
        val xAsbdId: String,
        val xRequestedWith: String,
        val copyCookies: Set<String>,
        val cookieDomains: List<String>,
        val pwdPrefix: String
    )

    data class MailConfig(
        val api: String,
        val origin: String,
        val referer: String,
        val ua: String
    )

    data class WorkersConfig(
        val min: Int,
        val max: Int,
        val staggerSec: Double,
        val otpTimeoutSec: Int,
        val propagationWaitSec: Double
    )

    data class NamesConfig(
        val first: List<String>,
        val last: List<String>
    )

    data class RemoteBatchConfig(
        val muse: MuseConfig,
        val meta: MetaConfig,
        val mail: MailConfig,
        val workers: WorkersConfig,
        val names: NamesConfig
    )

    fun maskEmailLocal(raw: String): String {
        val local = raw.trim().substringBefore("@")
        if (local.isEmpty()) return ""
        return when {
            local.length <= 2 -> "${local.take(1)}***"
            local.length <= 4 -> "${local.take(2)}***${local.takeLast(1)}"
            local.length <= 6 -> "${local.take(3)}***${local.takeLast(1)}"
            else -> "${local.take(4)}***${local.takeLast(2)}"
        }
    }

    fun maskEmail(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return ""
        val atIdx = clean.indexOf('@')
        if (atIdx <= 0) return maskEmailLocal(clean)
        val localMasked = maskEmailLocal(clean)
        val domain = clean.substring(atIdx + 1)
        return "$localMasked@$domain"
    }

    data class WorkerResult(
        val index: Int,
        val success: Boolean,
        val phase: String,
        val message: String,
        val email: String,
        val password: String,
        val uid: String
    )

    private fun JSONObject.optNonNullString(key: String, fallback: String = ""): String {
        if (!has(key) || isNull(key)) return fallback
        return optString(key, fallback)
    }

    private fun JSONObject.reqNonEmpty(key: String, section: String): String {
        val v = optNonNullString(key, "").trim()
        if (v.isEmpty()) throw IllegalStateException("Config missing $section.$key")
        return v
    }

    private fun JSONArray?.toNonEmptyList(section: String, key: String): List<String> {
        if (this == null || length() == 0) {
            throw IllegalStateException("Config missing $section.$key")
        }
        val out = ArrayList<String>(length())
        for (i in 0 until length()) {
            if (!isNull(i)) {
                val s = optString(i, "").trim()
                if (s.isNotEmpty()) out.add(s)
            }
        }
        if (out.isEmpty()) throw IllegalStateException("Config empty $section.$key")
        return out
    }

    fun fetchFreshRemoteConfig(
        context: Context,
        proxyClient: OkHttpClient? = null
    ): Result<RemoteBatchConfig> {
        return try {
            if (!AntiCrackShield.isEnvironmentSecure()) {
                return Result.failure(IllegalStateException(AppLanguageManager.trMeta("Security integrity error", "নিরাপত্তা ত্রুটি")))
            }

            val cfgRes = AdminControlManager.fetchHorizonRemoteConfigJsonBlocking(
                context = context,
                customClient = proxyClient
            )
            val body = cfgRes.getOrElse { err ->
                return Result.failure(err)
            }.trimStart('\uFEFF').trim()
            if (body.isEmpty()) {
                return Result.failure(IllegalStateException(AppLanguageManager.trMeta("Empty config response", "কনফিগ রেসপন্স খালি")))
            }
            val root = JSONObject(body)

            val museObj = root.optJSONObject("muse")
                ?: return Result.failure(IllegalStateException("Config missing muse"))
            val metaObj = root.optJSONObject("meta")
                ?: return Result.failure(IllegalStateException("Config missing meta"))
            val mailObj = root.optJSONObject("mail")
                ?: return Result.failure(IllegalStateException("Config missing mail"))
            val wkObj = root.optJSONObject("workers")
                ?: return Result.failure(IllegalStateException("Config missing workers"))
            val namesObj = root.optJSONObject("names")
                ?: return Result.failure(IllegalStateException("Config missing names"))

            val muse = MuseConfig(
                sendOtp = museObj.reqNonEmpty("send_otp", "muse"),
                confirmOtp = museObj.reqNonEmpty("confirm_otp", "muse"),
                register = museObj.reqNonEmpty("register", "muse"),
                origin = museObj.reqNonEmpty("origin", "muse"),
                referer = museObj.reqNonEmpty("referer", "muse"),
                tosFallback = museObj.reqNonEmpty("tos_fallback", "muse"),
                xCaaEntry = museObj.reqNonEmpty("x_caa_entry", "muse"),
                xRequestedWith = museObj.reqNonEmpty("x_requested_with", "muse"),
                cookieDomain = museObj.reqNonEmpty("cookie_domain", "muse"),
                csrfCookie = museObj.reqNonEmpty("csrf_cookie", "muse"),
                ua = museObj.reqNonEmpty("ua", "muse"),
                secChUa = museObj.reqNonEmpty("sec_ch_ua", "muse"),
                secChPlatform = museObj.reqNonEmpty("sec_ch_platform", "muse")
            )

            val meta = MetaConfig(
                home = metaObj.reqNonEmpty("home", "meta"),
                forgotPage = metaObj.reqNonEmpty("forgot_page", "meta"),
                handleForgot = metaObj.reqNonEmpty("handle_forgot", "meta"),
                sendNonce = metaObj.reqNonEmpty("send_nonce", "meta"),
                validateNonce = metaObj.reqNonEmpty("validate_nonce", "meta"),
                updatePassword = metaObj.reqNonEmpty("update_password", "meta"),
                ua = metaObj.reqNonEmpty("ua", "meta"),
                secChUa = metaObj.reqNonEmpty("sec_ch_ua", "meta"),
                secChPlatform = metaObj.reqNonEmpty("sec_ch_platform", "meta"),
                xAsbdId = metaObj.reqNonEmpty("x_asbd_id", "meta"),
                xRequestedWith = metaObj.reqNonEmpty("x_requested_with", "meta"),
                copyCookies = metaObj.optJSONArray("copy_cookies").toNonEmptyList("meta", "copy_cookies").toSet(),
                cookieDomains = metaObj.optJSONArray("cookie_domains").toNonEmptyList("meta", "cookie_domains"),
                pwdPrefix = metaObj.reqNonEmpty("pwd_prefix", "meta")
            )

            val mail = MailConfig(
                api = mailObj.reqNonEmpty("api", "mail").trimEnd('/'),
                origin = mailObj.reqNonEmpty("origin", "mail"),
                referer = mailObj.reqNonEmpty("referer", "mail"),
                ua = mailObj.reqNonEmpty("ua", "mail")
            )

            val minW = wkObj.optInt("min", -1)
            val maxW = wkObj.optInt("max", -1)
            val stagger = wkObj.optDouble("stagger_sec", Double.NaN)
            val otpTimeout = wkObj.optInt("otp_timeout", -1)
            val propWait = wkObj.optDouble("propagation_wait", Double.NaN)
            if (minW < 1 || maxW < minW || stagger.isNaN() || otpTimeout < 5 || propWait.isNaN()) {
                return Result.failure(IllegalStateException("Invalid workers config"))
            }
            val clampedMin = minW.coerceIn(1, 6)
            val clampedMax = maxOf(maxW, 6).coerceIn(clampedMin, 6)
            val workers = WorkersConfig(
                min = clampedMin,
                max = clampedMax,
                staggerSec = stagger.coerceAtLeast(0.0),
                otpTimeoutSec = otpTimeout,
                propagationWaitSec = propWait.coerceAtLeast(0.0)
            )

            val names = NamesConfig(
                first = namesObj.optJSONArray("first").toNonEmptyList("names", "first"),
                last = namesObj.optJSONArray("last").toNonEmptyList("names", "last")
            )

            Result.success(
                RemoteBatchConfig(
                    muse = muse,
                    meta = meta,
                    mail = mail,
                    workers = workers,
                    names = names
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private class SessionCookieJar : CookieJar {
        private val store = ArrayList<Cookie>()

        private fun domainsOverlap(a: String, b: String): Boolean {
            val x = a.trim().trimStart('.').lowercase(Locale.US)
            val y = b.trim().trimStart('.').lowercase(Locale.US)
            if (x.isEmpty() || y.isEmpty()) return false
            return x == y || x.endsWith(".$y") || y.endsWith(".$x")
        }

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val now = System.currentTimeMillis()
            synchronized(store) {
                for (c in cookies) {
                    store.removeAll {
                        it.name == c.name &&
                            domainsOverlap(it.domain, c.domain) &&
                            it.path == c.path
                    }
                    val expired = c.expiresAt <= now ||
                        c.value.isEmpty() ||
                        c.value.equals("deleted", ignoreCase = true)
                    if (!expired) {
                        store.add(c)
                    }
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            synchronized(store) {
                val it = store.iterator()
                val matched = ArrayList<Cookie>()
                while (it.hasNext()) {
                    val c = it.next()
                    if (c.expiresAt <= now) {
                        it.remove()
                    } else if (c.matches(url)) {
                        matched.add(c)
                    }
                }
                return matched
            }
        }

        fun setCookie(name: String, value: String, domain: String, path: String = "/") {
            val cleanDom = domain.trim().trimStart('.')
            val n = name.trim()
            val v = value.trim()
            if (cleanDom.isEmpty() || n.isEmpty() || v.isEmpty() || v.equals("deleted", ignoreCase = true)) return
            val exp = System.currentTimeMillis() + 30L * 24L * 60L * 60L * 1000L
            val cookie = try {
                Cookie.Builder()
                    .name(n)
                    .value(v)
                    .domain(cleanDom)
                    .path(path)
                    .expiresAt(exp)
                    .build()
            } catch (_: Exception) {
                return
            }
            synchronized(store) {
                store.removeAll {
                    it.name == cookie.name &&
                        it.domain.equals(cookie.domain, ignoreCase = true) &&
                        it.path == cookie.path
                }
                store.add(cookie)
            }
        }

        fun getFirstValue(name: String): String {
            synchronized(store) {
                return store.lastOrNull { it.name == name }?.value.orEmpty()
            }
        }

        fun toCookieHeaderString(): String {
            synchronized(store) {
                val map = LinkedHashMap<String, String>()
                for (c in store) {
                    map[c.name] = c.value
                }
                return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
            }
        }
    }

    private fun buildSessionClient(
        cookieJar: CookieJar,
        followRedirects: Boolean = true,
        baseClient: OkHttpClient? = null,
        forceHttp11: Boolean = false
    ): OkHttpClient {
        val builder = (baseClient ?: MetaHttpUtil.client).newBuilder()
            .cookieJar(cookieJar)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(followRedirects)
            .followSslRedirects(followRedirects)
        if (forceHttp11) {
            builder.protocols(listOf(Protocol.HTTP_1_1))
        }
        return builder.build()
    }

    private fun randHex(n: Int): String {
        val hex = "0123456789abcdef"
        val sb = StringBuilder(n)
        for (i in 0 until n) sb.append(hex[rng.nextInt(16)])
        return sb.toString()
    }

    private fun randIdentity(names: NamesConfig): Triple<String, String, String> {
        val fn = names.first[rng.nextInt(names.first.size)]
        val ln = names.last[rng.nextInt(names.last.size)]
        val year = 1990 + rng.nextInt(2003 - 1990 + 1)
        val month = 1 + rng.nextInt(12)
        val day = 1 + rng.nextInt(28)
        return Triple(fn, ln, String.format(Locale.US, "%04d-%02d-%02d", year, month, day))
    }

    // ═══════════════════════════════════════════════════════
    //   TEMP MAIL (matching cp.py, hardened against burst 429 & proxy hiccups)
    // ═══════════════════════════════════════════════════════
    private val mailSlotLock = Any()
    private var lastMailReqAtMs = 0L

    private val mailPrimaryClient: OkHttpClient by lazy {
        MetaHttpUtil.client.newBuilder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val mailHttp11Client: OkHttpClient by lazy {
        MetaHttpUtil.client.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private fun awaitMailSlot(minGapMs: Long, isStopped: () -> Boolean): Boolean {
        val waitMs = synchronized(mailSlotLock) {
            val now = System.currentTimeMillis()
            val next = maxOf(now, lastMailReqAtMs + minGapMs)
            lastMailReqAtMs = next
            (next - now).coerceAtLeast(0L)
        }
        return if (waitMs > 0L) sleepInterruptibly(waitMs, isStopped) else !isStopped()
    }

    private val mailProxyCacheLock = Any()
    private val cachedMailProxyClients =
        java.util.WeakHashMap<OkHttpClient, Pair<OkHttpClient, OkHttpClient>>()

    private fun resolveProxiedMailClients(proxyClient: OkHttpClient): Pair<OkHttpClient, OkHttpClient> {
        synchronized(mailProxyCacheLock) {
            cachedMailProxyClients[proxyClient]?.let { return it }
            val primary = proxyClient.newBuilder()
                .connectTimeout(25, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(25, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
            val h11 = proxyClient.newBuilder()
                .protocols(listOf(Protocol.HTTP_1_1))
                .connectTimeout(25, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(25, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
            val pair = primary to h11
            cachedMailProxyClients[proxyClient] = pair
            return pair
        }
    }

    private fun mailRequest(
        cfg: MailConfig,
        url: String,
        isPost: Boolean,
        preferHttp11: Boolean = false,
        proxyClient: OkHttpClient? = null,
        isStopped: () -> Boolean = { false }
    ): Pair<Int, String> {
        var lastErr: IOException? = null
        var lastResult: Pair<Int, String> = 0 to ""
        val proxiedPair = proxyClient?.let { resolveProxiedMailClients(it) }
        val proxiedPrimary = proxiedPair?.first
        val proxiedHttp11 = proxiedPair?.second
        for (subAttempt in 1..2) {
            if (isStopped()) return 0 to ""
            val builder = Request.Builder()
                .url(url)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("User-Agent", cfg.ua)
                .header("Accept", "application/json, text/plain, */*")
                .header("Origin", cfg.origin)
                .header("Referer", cfg.referer)
                .header("X-Requested-With", "mark.via.gp")
                .header("Sec-Fetch-Site", "same-origin")
                .header("Sec-Fetch-Mode", "cors")
                .header("Sec-Fetch-Dest", "empty")
                .header("Accept-Language", "en-US,en;q=0.9")
            if (isPost) {
                builder.post("".toRequestBody(null))
            } else {
                builder.get()
            }
            val useH11 = preferHttp11 || subAttempt > 1
            val client = if (proxyClient != null) {
                if (useH11) proxiedHttp11!! else proxiedPrimary!!
            } else {
                if (useH11) mailHttp11Client else mailPrimaryClient
            }
            try {
                client.newCall(builder.build()).execute().use { r ->
                    val body = r.body?.string().orEmpty()
                    lastResult = r.code to body
                    val retryableHttp = r.code == 408 || r.code == 425 || r.code == 429 || r.code >= 500
                    if (!retryableHttp || subAttempt == 2) {
                        return lastResult
                    }
                }
            } catch (e: IOException) {
                lastErr = e
                if (subAttempt == 2) throw e
            }
            if (!sleepInterruptibly(350L + rng.nextInt(250), isStopped)) {
                return lastResult
            }
        }
        if (lastErr != null && lastResult.first == 0) throw lastErr
        return lastResult
    }

    private fun mailCreateBox(
        context: Context,
        cfg: MailConfig,
        proxyClient: OkHttpClient? = null,
        isStopped: () -> Boolean = { false }
    ): Pair<String, String>? {
        val boxUrl = "${cfg.api.trimEnd('/')}/email-box"
        for (attempt in 1..4) {
            if (isStopped()) return null
            if (!awaitMailSlot(350L, isStopped)) return null
            try {
                val (code, body) = mailRequest(
                    cfg = cfg,
                    url = boxUrl,
                    isPost = true,
                    preferHttp11 = (attempt >= 2),
                    proxyClient = proxyClient,
                    isStopped = isStopped
                )
                if ((code == 200 || code == 201) && body.isNotBlank()) {
                    val trimmed = body.trim()
                    if (trimmed.startsWith("{")) {
                        val d = JSONObject(trimmed)
                        val email = d.optNonNullString("email").trim()
                        val uuid = d.optNonNullString("uuid").trim()
                        if (email.isNotEmpty() && email.contains("@") && uuid.isNotEmpty()) {
                            MetaCreator.registerTempFastMailBox(context, email, uuid)
                            return email to uuid
                        }
                    }
                }
            } catch (_: Exception) {
            }
            if (attempt < 4) {
                val waitMs = 550L * attempt + rng.nextInt(350)
                if (!sleepInterruptibly(waitMs, isStopped)) return null
            }
        }
        return null
    }

    private fun mailFetch(
        cfg: MailConfig,
        boxUuid: String,
        proxyClient: OkHttpClient? = null,
        isStopped: () -> Boolean = { false }
    ): List<JSONObject> {
        val url = "${cfg.api.trimEnd('/')}/email-box/$boxUuid/emails"
        val clientsToTry: List<OkHttpClient?> = if (proxyClient != null) {
            listOf(proxyClient, null)
        } else {
            listOf(null)
        }
        for ((idx, client) in clientsToTry.withIndex()) {
            if (isStopped()) return emptyList()
            if (!awaitMailSlot(160L, isStopped)) return emptyList()
            try {
                val (code, body) = mailRequest(
                    cfg = cfg,
                    url = url,
                    isPost = false,
                    preferHttp11 = (idx > 0),
                    proxyClient = client,
                    isStopped = isStopped
                )
                if (code != 200 || body.isBlank()) continue
                val trimmed = body.trim()
                val arr: JSONArray? = when {
                    trimmed.startsWith("[") -> JSONArray(trimmed)
                    trimmed.startsWith("{") -> {
                        val obj = JSONObject(trimmed)
                        obj.optJSONArray("emails")
                            ?: obj.optJSONArray("messages")
                            ?: obj.optJSONArray("data")
                    }
                    else -> null
                }
                if (arr != null) {
                    val out = ArrayList<JSONObject>(arr.length())
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { out.add(it) }
                    }
                    return out
                }
            } catch (_: Exception) {
            }
        }
        return emptyList()
    }

    private fun mailDetail(
        cfg: MailConfig,
        boxUuid: String,
        msgUuid: String,
        proxyClient: OkHttpClient? = null,
        isStopped: () -> Boolean = { false }
    ): JSONObject? {
        val url = "${cfg.api.trimEnd('/')}/email-box/$boxUuid/email/$msgUuid"
        val clientsToTry: List<OkHttpClient?> = if (proxyClient != null) {
            listOf(proxyClient, null)
        } else {
            listOf(null)
        }
        for ((idx, client) in clientsToTry.withIndex()) {
            if (isStopped()) return null
            if (!awaitMailSlot(140L, isStopped)) return null
            try {
                val (code, body) = mailRequest(
                    cfg = cfg,
                    url = url,
                    isPost = false,
                    preferHttp11 = (idx > 0),
                    proxyClient = client,
                    isStopped = isStopped
                )
                if (code == 200 && body.isNotBlank()) {
                    val trimmed = body.trim()
                    if (trimmed.startsWith("{")) {
                        return JSONObject(trimmed)
                    }
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private val BLOCKED_OTP_CODES = setOf(
        "141823", "141822", "141824", "141821", "141825",
        "141818", "141819", "141820", "141826", "141827",
        "000000", "111111", "222222", "123456", "999999", "123123",
        "00000", "0000", "94025"
    )

    private val RESET_CODE_STOPWORDS = setOf(
        "meta", "facebook", "instagram", "whatsapp", "android", "chrome", "iphone",
        "mozilla", "applewebkit", "safari", "chromium", "webview",
        "optimistic", "helvetica", "lucida", "grande", "tahoma", "verdana", "arial",
        "roboto", "menlo", "california", "attention", "community", "support", "platforms",
        "please", "confirm", "account", "password", "reset", "learn", "more", "security",
        "privacy", "policy", "terms", "disregard", "message", "request", "requested",
        "following", "entering", "address", "email", "below", "above", "button", "click",
        "enter", "never", "share", "anyone", "create", "update", "change", "login",
        "signin", "sign", "code", "your", "this", "that", "with", "from", "into",
        "here", "profile", "forward", "help", "center", "html", "utf", "http", "https",
        "none", "null", "true", "false", "border", "padding", "margin", "width",
        "height", "color", "background", "middle", "table", "style", "class"
    )

    private val HTML_HEAD_STYLE_SCRIPT_REGEX = Regex("<(head|style|script)[^>]*>[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE)
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val HTML_ENTITY_REGEX = Regex("&(?:#\\d+|#x[0-9a-fA-F]+|[a-zA-Z]+);")

    private fun cleanEmailText(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(HTML_HEAD_STYLE_SCRIPT_REGEX, " ")
            .replace(HTML_TAG_REGEX, " ")
            .replace(HTML_ENTITY_REGEX, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private val OTP_PATTERNS = listOf(
        Regex("(?:code|otp|verification|nonce|pin|password|reset)[^\\d]{0,30}(\\d{6,8})\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(\\d{4})[\\s-](\\d{4})\\b"),
        Regex("\\b(\\d{3})[\\s-](\\d{3})\\b"),
        Regex("\\b(\\d{6,8})\\b"),
        Regex("(?:code|otp|verification|nonce)[^\\d]{0,25}(\\d{4,5})\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(\\d{4,8})\\b")
    )

    private fun isValidAlnumResetCandidate(raw: String, excludeOtps: Set<String>): Boolean {
        val tok = raw.trim()
        if (tok.length !in 5..12) return false
        if (!tok.matches(Regex("^[A-Za-z0-9]+$"))) return false
        if (tok in excludeOtps || tok in BLOCKED_OTP_CODES) return false
        val lower = tok.lowercase(Locale.US)
        if (lower in RESET_CODE_STOPWORDS) return false
        if (lower.startsWith("http") || lower.startsWith("meta") || lower.startsWith("font")) return false
        if (tok.length == 4 && (tok.startsWith("19") || tok.startsWith("20"))) return false
        return true
    }

    private fun extractAlnumResetCode(text: String, excludeOtps: Set<String>): String? {
        if (text.isBlank()) return null
        val ctxRegex = Regex(
            "(?i)(?:password\\s+reset\\s+code|reset\\s+code|confirmation\\s+code|recovery\\s+code|security\\s+code|verification\\s+code|following\\s+code|enter\\s+(?:the\\s+|this\\s+)?code(?:\\s+below)?|use\\s+(?:the\\s+|this\\s+)?code|one[\\s-]+time\\s+(?:code|passcode)|reset\\s+your\\s+password\\s+code)\\s*[:\\-]?\\s*([A-Za-z0-9]{5,12})\\b"
        )
        for (m in ctxRegex.findAll(text)) {
            val cand = m.groupValues[1].trim()
            if (isValidAlnumResetCandidate(cand, excludeOtps)) return cand
        }
        val shortRegex = Regex("(?i)\\bcode\\s*(?:is|:|-)\\s*([A-Za-z0-9]{5,12})\\b")
        for (m in shortRegex.findAll(text)) {
            val cand = m.groupValues[1].trim()
            if (isValidAlnumResetCandidate(cand, excludeOtps)) return cand
        }
        return null
    }

    private fun extractOtp(text: String, excludeOtps: Set<String> = emptySet()): String? {
        if (text.isBlank()) return null
        val cleaned = cleanEmailText(text)
        if (cleaned.isBlank()) return null
        for ((patIdx, pat) in OTP_PATTERNS.withIndex()) {
            for (m in pat.findAll(cleaned)) {
                val g1 = m.groupValues.getOrNull(1).orEmpty()
                val g2 = if (m.groupValues.size >= 3) m.groupValues[2] else ""
                val clean = (g1 + g2).replace(Regex("[\\s-]"), "")
                if (clean.isEmpty() || clean in excludeOtps || clean in BLOCKED_OTP_CODES) continue
                // Avoid matching calendar years like 2025/2026 in the generic fallback pattern
                if (patIdx == OTP_PATTERNS.lastIndex && clean.length == 4 && (clean.startsWith("19") || clean.startsWith("20"))) {
                    continue
                }
                return clean
            }
        }
        return null
    }

    private fun extractOtpFromMailObject(
        d: JSONObject,
        excludeOtps: Set<String>,
        isResetOtp: Boolean = false
    ): Pair<String?, Boolean> {
        val subj = d.optNonNullString("subject")
        val codeExtracted = d.optNonNullString("code_extracted")
            .ifEmpty { d.optNonNullString("code") }
            .trim()
        val plain = d.optNonNullString("text")
            .ifEmpty { d.optNonNullString("body_text") }
            .ifEmpty { d.optNonNullString("content") }
            .ifEmpty { d.optNonNullString("snippet") }
            .ifEmpty { d.optNonNullString("message") }
        val html = d.optNonNullString("html")
            .ifEmpty { d.optNonNullString("body_html") }
            .ifEmpty { d.optNonNullString("body") }
        val hasBody = plain.isNotBlank() || html.isNotBlank() || codeExtracted.isNotBlank()

        val htmlPlain = cleanEmailText(html)
        val combinedLow = "$subj $plain $htmlPlain".lowercase(Locale.US)

        if (isResetOtp) {
            // Skip Meta checkpoint or Muse account-create confirmation emails when waiting for Reset OTP
            if (combinedLow.contains("action needed") ||
                combinedLow.contains("confirm that you're human") ||
                combinedLow.contains("30 days to take action") ||
                combinedLow.contains("confirm your email address for your new meta account") ||
                subj.lowercase(Locale.US).contains("confirm your email")
            ) {
                return null to true
            }

            if (codeExtracted.isNotEmpty() && isValidAlnumResetCandidate(codeExtracted, excludeOtps)) {
                return codeExtracted to true
            }

            // Priority 1: 8-digit numeric reset OTP (e.g. 92838392 or 9283 8392)
            val sources = listOf(subj, plain, htmlPlain)
            val p8a = Regex("\\b(\\d{8})\\b")
            val p8b = Regex("\\b(\\d{4})[\\s-](\\d{4})\\b")
            for (src in sources) {
                if (src.isBlank()) continue
                for (m in p8a.findAll(src)) {
                    val c = m.groupValues[1]
                    if (c !in excludeOtps && c !in BLOCKED_OTP_CODES) return c to true
                }
                for (m in p8b.findAll(src)) {
                    val c = m.groupValues[1] + m.groupValues[2]
                    if (c !in excludeOtps && c !in BLOCKED_OTP_CODES) return c to true
                }
            }

            // Priority 2: Styled HTML code box (catches both numeric and alphanumeric codes like JJshsk)
            if (html.isNotBlank()) {
                val cleanHtml = html.replace(HTML_HEAD_STYLE_SCRIPT_REGEX, " ")
                val styledBoxRegex = Regex(
                    "(?is)<(?:div|span|td|p|b|strong)[^>]+(?:letter-spacing|background|font-size\\s*:\\s*(?:1[89]|2[0-9]|3[0-9])px|font-weight\\s*:\\s*(?:600|700|bold))[^>]*>\\s*([A-Za-z0-9]{5,12})\\s*</(?:div|span|td|p|b|strong)>"
                )
                for (m in styledBoxRegex.findAll(cleanHtml)) {
                    val cand = m.groupValues[1].trim()
                    if (isValidAlnumResetCandidate(cand, excludeOtps)) return cand to true
                }
            }

            // Priority 3: Contextual phrase with alphanumeric or numeric code
            for (src in sources) {
                extractAlnumResetCode(src, excludeOtps)?.let { return it to true }
            }

            // Priority 4: 6-7 digit numeric code
            val p67 = Regex("\\b(\\d{6,7})\\b")
            val p33 = Regex("\\b(\\d{3})[\\s-](\\d{3})\\b")
            for (src in sources) {
                if (src.isBlank()) continue
                for (m in p67.findAll(src)) {
                    val c = m.groupValues[1]
                    if (c !in excludeOtps && c !in BLOCKED_OTP_CODES) return c to true
                }
                for (m in p33.findAll(src)) {
                    val c = m.groupValues[1] + m.groupValues[2]
                    if (c !in excludeOtps && c !in BLOCKED_OTP_CODES) return c to true
                }
            }

            // Priority 5: Standalone leaf tag in HTML with mixed-case / alphanumeric token (e.g. JJshsk, A9k2M1)
            if (html.isNotBlank()) {
                val cleanHtml = html.replace(HTML_HEAD_STYLE_SCRIPT_REGEX, " ")
                for (m in Regex(">\\s*([A-Za-z0-9]{5,12})\\s*<").findAll(cleanHtml)) {
                    val cand = m.groupValues[1].trim()
                    if (isValidAlnumResetCandidate(cand, excludeOtps)) {
                        val hasUpper = cand.any { it in 'A'..'Z' }
                        val hasLower = cand.any { it in 'a'..'z' }
                        val hasDigit = cand.any { it in '0'..'9' }
                        if (hasDigit || (hasUpper && hasLower) || (hasUpper && !hasLower && cand.length >= 5)) {
                            return cand to true
                        }
                    }
                }
            }
        }

        if (codeExtracted.matches(Regex("^\\d{5,8}$")) && codeExtracted !in excludeOtps && codeExtracted !in BLOCKED_OTP_CODES) {
            return codeExtracted to true
        }
        if (plain.isNotBlank()) {
            extractOtp("$subj $plain", excludeOtps)?.let { return it to true }
        }
        if (subj.isNotBlank()) {
            extractOtp(subj, excludeOtps)?.let { return it to hasBody }
        }
        if (html.isNotBlank()) {
            extractOtp("$subj $html", excludeOtps)?.let { return it to true }
        }
        return null to hasBody
    }

    private fun sleepInterruptibly(ms: Long, isStopped: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (isStopped()) return false
            val step = minOf(250L, end - System.currentTimeMillis()).coerceAtLeast(1L)
            try {
                Thread.sleep(step)
            } catch (_: InterruptedException) {
                return false
            }
        }
        return !isStopped()
    }

    private fun waitForOtp(
        cfg: MailConfig,
        boxUuid: String,
        seenIds: MutableSet<String>,
        timeoutSec: Int,
        proxyClient: OkHttpClient? = null,
        isStopped: () -> Boolean,
        excludeOtps: Set<String> = emptySet(),
        isResetOtp: Boolean = false,
        resendAfterSec: Int = 0,
        resendIntervalSec: Int = 18,
        maxResends: Int = 0,
        onResend: ((attempt: Int) -> Boolean)? = null
    ): String? {
        val startMs = System.currentTimeMillis()
        var lastCheckMs = 0L
        var lastResendAtMs = startMs
        var resendCount = 0
        val emptyDetailTries = HashMap<String, Int>()
        val timeoutMs = timeoutSec * 1000L
        while (System.currentTimeMillis() - startMs < timeoutMs) {
            if (isStopped()) return null
            val now = System.currentTimeMillis()

            if (onResend != null && resendCount < maxResends && resendAfterSec > 0) {
                val neededMs = if (resendCount == 0) resendAfterSec * 1000L else resendIntervalSec * 1000L
                val remainingMs = timeoutMs - (now - startMs)
                if (now - lastResendAtMs >= neededMs && remainingMs >= 10_000L) {
                    resendCount++
                    lastResendAtMs = System.currentTimeMillis()
                    try {
                        onResend(resendCount)
                    } catch (_: Exception) {
                    }
                    lastCheckMs = 0L
                }
            }

            if (now - lastCheckMs < 2000L) {
                if (!sleepInterruptibly(750L, isStopped)) return null
                continue
            }
            lastCheckMs = System.currentTimeMillis()
            val msgs = mailFetch(cfg, boxUuid, proxyClient, isStopped)
            for (m in msgs) {
                if (isStopped()) return null
                val mid = m.optNonNullString("uuid").ifEmpty { m.optNonNullString("id") }
                if (mid.isEmpty() || mid in seenIds) continue
                val detail = mailDetail(cfg, boxUuid, mid, proxyClient, isStopped)
                if (detail != null) {
                    val (otp, hasBody) = extractOtpFromMailObject(detail, excludeOtps, isResetOtp = isResetOtp)
                    if (!otp.isNullOrEmpty()) {
                        seenIds.add(mid)
                        return otp
                    }
                    if (hasBody) {
                        seenIds.add(mid)
                    } else {
                        val tries = (emptyDetailTries[mid] ?: 0) + 1
                        emptyDetailTries[mid] = tries
                        if (tries >= 3) seenIds.add(mid)
                    }
                } else {
                    // Fallback check on summary object without permanently skipping mid if no OTP yet
                    val (summaryOtp, _) = extractOtpFromMailObject(m, excludeOtps, isResetOtp = isResetOtp)
                    if (!summaryOtp.isNullOrEmpty()) {
                        seenIds.add(mid)
                        return summaryOtp
                    }
                }
            }
            if (!sleepInterruptibly(750L, isStopped)) return null
        }
        return null
    }

    // ═══════════════════════════════════════════════════════
    //   MUSE (matching cp.py)
    // ═══════════════════════════════════════════════════════
    private val museRegisterLock = Any()
    private var lastMuseRegisterAtMs = 0L

    private class MuseClient(
        private val cfg: MuseConfig,
        cookieStr: String,
        proxyClient: OkHttpClient? = null
    ) {
        val jar = SessionCookieJar()
        private val client = buildSessionClient(jar, followRedirects = true, baseClient = proxyClient)
        private val clientHttp11 = buildSessionClient(jar, followRedirects = true, baseClient = proxyClient, forceHttp11 = true)
        private val waterfall = UUID.randomUUID().toString()

        init {
            for (part in cookieStr.split(";")) {
                val p = part.trim()
                val eq = p.indexOf('=')
                if (eq > 0) {
                    val k = p.substring(0, eq).trim()
                    val v = p.substring(eq + 1).trim()
                    jar.setCookie(k, v, cfg.cookieDomain, "/")
                }
            }
        }

        fun getCsrf(): String {
            return jar.getFirstValue(cfg.csrfCookie).substringBefore(".").trim()
        }

        fun cookieHeaderString(): String = jar.toCookieHeaderString()

        private fun formatHttpError(code: Int, raw: String): String {
            val p = try { JSONObject(raw.trim()) } catch (_: Exception) { null }
            if (p != null) {
                val type = p.optNonNullString("type").trim()
                val detail = p.optNonNullString("detail").trim()
                val msg = p.optNonNullString("message").trim()
                val err = p.optNonNullString("error").trim()
                val desc = detail.ifEmpty { msg.ifEmpty { err } }
                val combined = listOf(type, desc).filter { it.isNotEmpty() }.distinct().joinToString(" — ")
                if (combined.isNotEmpty()) {
                    return "HTTP $code: $combined".take(180)
                }
            }
            return "HTTP $code"
        }

        private fun postJson(url: String, payload: JSONObject): Triple<Int, String, String?> {
            var lastErr: String? = null
            for (attempt in 1..2) {
                val csrf = getCsrf()
                if (csrf.isEmpty()) return Triple(0, "", "No CSRF")
                try {
                    val reqBuilder = Request.Builder()
                        .url(url)
                        .header("User-Agent", cfg.ua)
                        .header("Accept", "*/*")
                        .header("Accept-Language", "en-US,en;q=0.9")
                        .header("x-hatch-waterfall-id", waterfall)
                        .header("x-hatch-csrf-token", csrf)
                        .header("x-hatch-caa-reg-entry-point", cfg.xCaaEntry)
                        .header("sec-ch-ua", cfg.secChUa)
                        .header("sec-ch-ua-mobile", "?1")
                        .header("sec-ch-ua-platform", cfg.secChPlatform)
                        .header("Origin", cfg.origin)
                        .header("Referer", cfg.referer)
                        .header("Sec-Fetch-Site", "same-origin")
                        .header("Sec-Fetch-Mode", "cors")
                        .header("Sec-Fetch-Dest", "empty")
                    if (cfg.xRequestedWith.isNotEmpty()) {
                        reqBuilder.header("X-Requested-With", cfg.xRequestedWith)
                    }
                    val req = reqBuilder
                        .post(payload.toString().toRequestBody(JSON_MEDIA))
                        .build()
                    val c = if (attempt == 1) client else clientHttp11
                    return c.newCall(req).execute().use { resp ->
                        Triple(resp.code, resp.body?.string().orEmpty(), null)
                    }
                } catch (e: Exception) {
                    lastErr = e.message ?: "Request error"
                    if (attempt < 2) {
                        try { Thread.sleep(700L) } catch (_: Exception) {}
                    }
                }
            }
            return Triple(0, "", lastErr ?: "Request error")
        }

        fun sendOtp(email: String, region: String): Pair<Boolean, String> {
            val body = JSONObject().apply {
                put("contact_point", email)
                put("region", region)
            }
            val (code, raw, err) = postJson(cfg.sendOtp, body)
            if (err != null) return false to err
            if (code >= 400) return false to formatHttpError(code, raw)
            val p = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
            if (p.optBoolean("has_muse_account", false)) return false to "ALREADY_EXISTS"
            val st = p.optNonNullString("registration_state", "otp_sent").ifEmpty { "otp_sent" }
            if (st == "otp_sent" || st == "logged_in") return true to st
            val e2 = listOf("error", "message", "detail").firstNotNullOfOrNull { key ->
                if (p.has(key) && !p.isNull(key)) p.opt(key)?.toString()?.takeIf { it.isNotBlank() } else null
            }
            return if (e2 == null) {
                true to st
            } else {
                false to e2.take(200)
            }
        }

        data class ConfirmResult(
            val ok: Boolean,
            val message: String,
            val tosVersion: String?,
            val already: Boolean
        )

        fun confirmOtp(otp: String): ConfirmResult {
            val cleanOtp = otp.replace(Regex("\\D"), "")
            val body = JSONObject().apply {
                put("otp_code", cleanOtp)
                put("remember_device", true)
                put("supports_muse_link_transparency", true)
                put("security_key_related_origins", true)
            }
            val (code, raw, err) = postJson(cfg.confirmOtp, body)
            if (err != null) return ConfirmResult(false, err, null, false)
            if (code >= 400) return ConfirmResult(false, formatHttpError(code, raw), null, false)
            val p = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
            val st = p.optNonNullString("registration_state").ifEmpty { p.optNonNullString("state") }
            val tos = p.optJSONObject("tos")?.optNonNullString("content_version")?.takeIf { it.isNotEmpty() }
            val already = st == "logged_in" || st == "existing_user" || p.optNonNullString("access_token").isNotEmpty()
            return ConfirmResult(true, st.ifEmpty { "completion_required" }, tos, already)
        }

        fun register(fn: String, ln: String, dob: String, tos: String?): Triple<Boolean, String, String> {
            var activeTos = tos?.takeIf { it.isNotEmpty() } ?: cfg.tosFallback
            fun executeRegisterOnce(): Triple<Int, String, String?> {
                synchronized(museRegisterLock) {
                    val now = System.currentTimeMillis()
                    val waitMs = 700L - (now - lastMuseRegisterAtMs)
                    if (waitMs > 0L) {
                        try {
                            Thread.sleep(waitMs)
                        } catch (_: InterruptedException) {
                        }
                    }
                    val body = JSONObject().apply {
                        put("date_of_birth", dob)
                        put("first_name", fn)
                        put("last_name", ln)
                        put("tos_content_version", activeTos)
                        put("remember_device", true)
                    }
                    val res = postJson(cfg.register, body)
                    lastMuseRegisterAtMs = System.currentTimeMillis()
                    return res
                }
            }

            var (code, raw, err) = executeRegisterOnce()
            if (err != null) return Triple(false, err, "")
            if (code == 403 || code == 400) {
                val parsedErr = try { JSONObject(raw.trim()) } catch (_: Exception) { null }
                if (parsedErr?.optNonNullString("type") == "tosContentVersionMismatch") {
                    val newVer = parsedErr.optJSONObject("tos")?.optNonNullString("content_version")?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?: parsedErr.optNonNullString("tos_content_version").trim()
                    if (newVer.isNotEmpty() && newVer != activeTos) {
                        activeTos = newVer
                        val retry = executeRegisterOnce()
                        code = retry.first
                        raw = retry.second
                        err = retry.third
                        if (err != null) return Triple(false, err, "")
                    }
                }
            }
            if (code >= 400) return Triple(false, formatHttpError(code, raw), "")
            val p = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
            val ams = p.optJSONObject("auth_meta_session")
            val uid = ams?.optNonNullString("frl_account_id").orEmpty()
            return Triple(true, "created", uid)
        }
    }

    // ═══════════════════════════════════════════════════════
    //   META RESET (matching cp.py MetaSession)
    // ═══════════════════════════════════════════════════════
    private class MetaClient(
        private val cfg: MetaConfig,
        museCookie: String,
        proxyClient: OkHttpClient? = null
    ) {
        private val jar = SessionCookieJar()
        private val followClient = buildSessionClient(jar, followRedirects = true, baseClient = proxyClient)
        private val followClientHttp11 = buildSessionClient(jar, followRedirects = true, baseClient = proxyClient, forceHttp11 = true)
        private val noRedirectClient = buildSessionClient(jar, followRedirects = false, baseClient = proxyClient)
        private val noRedirectClientHttp11 = buildSessionClient(jar, followRedirects = false, baseClient = proxyClient, forceHttp11 = true)
        private val waterfall = UUID.randomUUID().toString()

        private var lsd: String = ""
        private var jazoest: String = ""
        private var rev: String = "1049721894"
        private var hsi: String = ""
        var encryptedCp: String = ""

        init {
            if (museCookie.isNotBlank()) {
                for (part in museCookie.split(";")) {
                    val p = part.trim()
                    val eq = p.indexOf('=')
                    if (eq > 0) {
                        val k = p.substring(0, eq).trim()
                        val v = p.substring(eq + 1).trim()
                        if (cfg.copyCookies.contains(k)) {
                            for (dom in cfg.cookieDomains) {
                                jar.setCookie(k, v, dom, "/")
                            }
                        }
                    }
                }
            }
        }

        private fun readDecodedBody(resp: okhttp3.Response): String {
            val rawBytes = resp.body?.bytes() ?: ByteArray(0)
            if (rawBytes.isEmpty()) return ""
            val enc = resp.header("Content-Encoding")?.lowercase(Locale.US).orEmpty()
            val isGzipMagic = rawBytes.size >= 2 &&
                rawBytes[0] == 0x1f.toByte() &&
                rawBytes[1] == 0x8b.toByte()
            val decodedBytes = when {
                (enc.contains("gzip") || isGzipMagic) -> {
                    try {
                        GZIPInputStream(ByteArrayInputStream(rawBytes)).use { gis ->
                            val out = ByteArrayOutputStream()
                            val buf = ByteArray(4096)
                            var n: Int
                            while (gis.read(buf).also { n = it } != -1) out.write(buf, 0, n)
                            out.toByteArray()
                        }
                    } catch (_: Exception) {
                        rawBytes
                    }
                }
                enc.contains("deflate") -> {
                    try {
                        InflaterInputStream(ByteArrayInputStream(rawBytes)).use { iis ->
                            val out = ByteArrayOutputStream()
                            val buf = ByteArray(4096)
                            var n: Int
                            while (iis.read(buf).also { n = it } != -1) out.write(buf, 0, n)
                            out.toByteArray()
                        }
                    } catch (_: Exception) {
                        rawBytes
                    }
                }
                else -> rawBytes
            }
            return String(decodedBytes, StandardCharsets.UTF_8)
        }

        private fun extractLsd(html: String): String? {
            val pats = listOf(
                Regex("\"LSD\",\\[],\\{\"token\":\"([^\"]+)\"\\}"),
                Regex("name=\"lsd\"\\s+value=\"([^\"]+)\""),
                Regex("\"lsd\"\\s*:\\s*\"([^\"]+)\""),
                Regex("\\[\"LSD\",\\s*\\[],\\s*\\{\"token\"\\s*:\\s*\"([^\"]+)\"\\}]"),
                Regex("name=[\"']lsd[\"'][^>]*?value=[\"']([^\"']+)[\"']"),
                Regex("value=[\"']([^\"']+)[\"'][^>]*?name=[\"']lsd[\"']")
            )
            for (pat in pats) {
                val m = pat.find(html)?.groupValues?.getOrNull(1)
                if (!m.isNullOrEmpty()) return m
            }
            return null
        }

        private fun extractRev(html: String): String {
            for (pat in listOf(Regex("\"__spin_r\":(\\d+)"), Regex("\"server_revision\":(\\d+)"))) {
                val m = pat.find(html)?.groupValues?.getOrNull(1)
                if (!m.isNullOrEmpty()) return m
            }
            return "1049721894"
        }

        private fun extractHsi(html: String): String {
            for (pat in listOf(Regex("\"hsi\":\"(\\d+)\""), Regex("\"__hsi\":\"(\\d+)\""))) {
                val m = pat.find(html)?.groupValues?.getOrNull(1)
                if (!m.isNullOrEmpty()) return m
            }
            val n = 7_000_000_000_000_000_000L + (rng.nextDouble() * 999_999_999_999_999_999L).toLong()
            return n.toString()
        }

        private fun safeJson(raw: String): JSONObject? {
            var s = raw.trim()
            if (s.isEmpty()) return null
            if (s.startsWith("for (;;);")) s = s.substring("for (;;);".length).trimStart()
            if (s.startsWith("<")) return null
            return try {
                JSONObject(s)
            } catch (_: Exception) {
                null
            }
        }

        fun init() {
            val req = Request.Builder()
                .url(cfg.forgotPage)
                .header("User-Agent", cfg.ua)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Encoding", "gzip, deflate")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("sec-ch-ua-platform", cfg.secChPlatform)
                .header("sec-ch-ua", cfg.secChUa)
                .header("sec-ch-ua-mobile", "?1")
                .header("sec-ch-prefers-color-scheme", "light")
                .header("upgrade-insecure-requests", "1")
                .header("sec-fetch-site", "none")
                .header("sec-fetch-mode", "navigate")
                .header("sec-fetch-user", "?1")
                .header("sec-fetch-dest", "document")
                .get()
                .build()

            var lastEx: Exception? = null
            var initSuccess = false
            for (attempt in 1..2) {
                try {
                    val c = if (attempt == 1) followClient else followClientHttp11
                    val (statusCode, body) = c.newCall(req).execute().use { resp ->
                        resp.code to readDecodedBody(resp)
                    }
                    val foundLsd = extractLsd(body) ?: throw IllegalStateException("LSD not found (HTTP $statusCode)")
                    lsd = foundLsd
                    jazoest = "2" + foundLsd.sumOf { it.code }
                    rev = extractRev(body)
                    hsi = extractHsi(body)
                    initSuccess = true
                    break
                } catch (e: Exception) {
                    lastEx = e
                    if (attempt < 2) {
                        try { Thread.sleep(700L) } catch (_: Exception) {}
                    }
                }
            }
            if (!initSuccess && lastEx != null) {
                throw lastEx
            }
        }

        private fun baseForm(reqTag: String): LinkedHashMap<String, String> {
            val nowMs = System.currentTimeMillis()
            val nowSecStr = String.format(Locale.US, "%.3f", nowMs / 1000.0)
            val nowSecInt = (nowMs / 1000L).toString()
            return linkedMapOf(
                "qpl_join_id" to "",
                "caa_event_flow" to "account_recovery",
                "csi" to "",
                "event_client_time" to nowSecStr,
                "waterfall_id" to waterfall,
                "__user" to "0",
                "__a" to "1",
                "__req" to reqTag,
                "__hs" to "20534.HYP:comet_loggedout_pkg.2.1...0",
                "dpr" to "2",
                "__ccg" to "EXCELLENT",
                "__rev" to rev,
                "__s" to "55u774:37f57i:h5h98p",
                "__hsi" to hsi,
                "__dyn" to "7xe6E5q5U5ObwKBAg5S1Dxu13w8CewSwMwNw9G2S0lW4o0B-q1ew2io2awpUO0n24o5-0Bo7O2l0Fwqo31w9O0H8-U2zxe2GewbS361qw8Xwn82Lw6OyES1Tw8W0Lo6-1FwCwe-1Iwqo5u1qwUw8S1Tw4-w3C8doW",
                "__csr" to "hYbi8z5hlhYlaTlXuJqJv9ikBbuZuKDQaHLPLRZd4EGPlp-BRAWbpdHVSfXC_h8OaJeOkXF5gB997_QpVKFkhypp9Al2AalyqVEoajXDhFEKjxei4VA7EJ1q2a5EB1PBhGwm8jxqcAG4EvG5Eeo4iE4-0zo2Qxe5E2mwIwmU2Zws8564Utzo1q8gwxwiU3owa60C86y363eu0um0pm1gw6hwc-0b4w0Fwxu014Yw0jf80P60a7w2E801-oGo1AWGE0YK0iG0hC0ajw18OU0atU_g041a0b3G05XobC0bHg",
                "__hsdp" to "gbWf44su2iKdUhwUx22-0N81zU0Z208Mg2Pw91N0022cw7kw0rbE0c9818U0X-05-E0ryw1Jm0jq03oe4o1qQ1MUW",
                "__hblp" to "01F208yw2eo0zi02Fi1-w0AHw29UbE0v9w7kw2yE0vXCws80pqwfa062E0Jq02Sq0Lo1Eo0PGq0fGw7AwkE0_m0O808Qo1dE1ro0msw1EG0mJ1O",
                "__sjsp" to "gbWf44iNE9aUTx619wLwci0o-0fgw2c40IU2gsg",
                "__comet_req" to "1",
                "lsd" to lsd,
                "jazoest" to jazoest,
                "__spin_r" to rev,
                "__spin_b" to "trunk",
                "__spin_t" to nowSecInt,
                "__jssesw" to "1"
            )
        }

        private fun post(url: String, reqTag: String, extra: Map<String, String>): Pair<Int, String> {
            val formMap = baseForm(reqTag)
            formMap.putAll(extra)
            val formBuilder = FormBody.Builder()
            for ((k, v) in formMap) {
                formBuilder.add(k, v)
            }
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", cfg.ua)
                .header("Accept", "*/*")
                .header("Accept-Encoding", "gzip, deflate")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("sec-ch-ua-platform", cfg.secChPlatform)
                .header("sec-ch-ua", cfg.secChUa)
                .header("sec-ch-ua-mobile", "?1")
                .header("x-asbd-id", cfg.xAsbdId)
                .header("x-fb-lsd", lsd)
                .header("sec-ch-prefers-color-scheme", "light")
                .header("Origin", cfg.home)
                .header("Sec-Fetch-Site", "same-origin")
                .header("Sec-Fetch-Mode", "cors")
                .header("Sec-Fetch-Dest", "empty")
                .header("Referer", cfg.forgotPage)
            if (cfg.xRequestedWith.isNotEmpty()) {
                reqBuilder.header("X-Requested-With", cfg.xRequestedWith)
            }
            val req = reqBuilder
                .post(formBuilder.build())
                .build()

            var lastErr: String = "POST error"
            for (attempt in 1..2) {
                try {
                    val c = if (attempt == 1) noRedirectClient else noRedirectClientHttp11
                    return c.newCall(req).execute().use { resp ->
                        resp.code to readDecodedBody(resp)
                    }
                } catch (e: Exception) {
                    lastErr = e.message ?: "POST error"
                    if (attempt < 2) {
                        try { Thread.sleep(700L) } catch (_: Exception) {}
                    }
                }
            }
            return 0 to lastErr
        }

        fun handleForgot(email: String): Pair<Boolean, String> {
            val (st, body) = post(cfg.handleForgot, "8", mapOf("contact_point" to email))
            val parsed = safeJson(body) ?: return false to "HTML/bad JSON ($st)"
            val payload = parsed.optJSONObject("payload")
            val cps = payload?.optJSONObject("initiate_view_data")?.optJSONArray("all_cps")
            if (cps == null || cps.length() == 0) {
                val err = parsed.opt("error")?.takeIf { it != JSONObject.NULL }?.toString() ?: "not found"
                return false to err.take(200)
            }
            val first = cps.optJSONObject(0)
            val enc = first?.optNonNullString("encrypted_cp").orEmpty()
            val disp = first?.optNonNullString("display_cp", email).orEmpty().ifEmpty { email }
            if (enc.isEmpty()) return false to "No encrypted_cp"
            encryptedCp = enc
            return true to disp
        }

        fun sendNonce(): Pair<Boolean, String> {
            val enc = encryptedCp
            if (enc.isEmpty()) return false to "No encrypted_cp"
            val (st, body) = post(
                cfg.sendNonce,
                "h",
                mapOf(
                    "contact_point" to enc,
                    "is_contact_point_encrypted" to "true"
                )
            )
            if (st != 200) return false to "HTTP $st: ${body.take(180)}"
            val parsed = safeJson(body) ?: return false to "Bad JSON ($st)"
            val rootErr = parsed.opt("error")
            if (rootErr != null && rootErr != JSONObject.NULL && rootErr.toString() != "0" && rootErr.toString().isNotBlank()) {
                val desc = parsed.optNonNullString("errorDescription")
                    .ifEmpty { parsed.optNonNullString("errorSummary") }
                    .ifEmpty { rootErr.toString() }
                return false to desc.take(200)
            }
            val pl = parsed.optJSONObject("payload")
            val plErr = pl?.opt("error")
            if (plErr != null && plErr != JSONObject.NULL && plErr.toString() != "0" && plErr.toString().isNotBlank()) {
                return false to plErr.toString().take(200)
            }
            return true to "ok"
        }

        fun validateNonce(otp: String): Triple<Boolean, String, String> {
            val enc = encryptedCp
            val cleanOtp = otp.trim().replace(Regex("[^A-Za-z0-9]"), "")
            if (enc.isEmpty() || cleanOtp.length < 4) return Triple(false, "Bad input", "")
            val (st, body) = post(
                cfg.validateNonce,
                "p",
                mapOf(
                    "contact_point" to enc,
                    "is_contact_point_encrypted" to "true",
                    "nonce" to cleanOtp
                )
            )
            val parsed = safeJson(body) ?: return Triple(false, "Bad JSON ($st)", "")
            val payload = parsed.optJSONObject("payload")
            val acc = payload?.optNonNullString("account_id").orEmpty()
            val sel = payload?.optJSONArray("account_selector_data")
            val encAcc = if (sel != null && sel.length() > 0) {
                sel.optJSONObject(0)?.optNonNullString("encrypted_account_id").orEmpty()
            } else ""
            if (acc.isEmpty() || encAcc.isEmpty()) {
                val err = parsed.opt("error")?.takeIf { it != JSONObject.NULL }?.toString() ?: "OTP wrong"
                return Triple(false, err.take(200), "")
            }
            return Triple(true, "ok", encAcc)
        }

        fun updatePassword(encAcc: String, otp: String, pwd: String): Pair<Boolean, String> {
            val enc = encryptedCp
            if (enc.isEmpty() || encAcc.isEmpty() || otp.isEmpty()) {
                return false to "Missing fields"
            }
            val ts = System.currentTimeMillis() / 1000L
            val encoded = "${cfg.pwdPrefix}:0:$ts:$pwd"
            val (st, body) = post(
                cfg.updatePassword,
                "w",
                mapOf(
                    "contact_point" to enc,
                    "csi" to "",
                    "encrypted_account_id" to encAcc,
                    "is_contact_point_encrypted" to "true",
                    "is_parental_consent_flow" to "false",
                    "native_sso_etoken" to "",
                    "new_password" to encoded,
                    "nonce" to otp,
                    "stay_logged_in" to "true"
                )
            )
            val parsed = safeJson(body) ?: return false to "Bad JSON ($st)"
            val rootErr = parsed.opt("error")
            if (rootErr != null && rootErr != JSONObject.NULL && rootErr.toString() != "0" && rootErr.toString().isNotBlank()) {
                return false to rootErr.toString().take(200)
            }
            val pl = parsed.optJSONObject("payload")
            val plErr = pl?.opt("error")
            if (plErr != null && plErr != JSONObject.NULL && plErr.toString() != "0" && plErr.toString().isNotBlank()) {
                return false to plErr.toString().take(200)
            }
            return if (st == 200) true to "ok" else false to body.take(200)
        }
    }

    private val metaResetLock = Any()
    private var lastMetaResetAtMs = 0L

    private fun awaitMetaResetSlot(minGapMs: Long, isStopped: () -> Boolean): Boolean {
        val waitMs = synchronized(metaResetLock) {
            val now = System.currentTimeMillis()
            val next = maxOf(now, lastMetaResetAtMs + minGapMs)
            lastMetaResetAtMs = next
            (next - now).coerceAtLeast(0L)
        }
        return if (waitMs > 0L) sleepInterruptibly(waitMs, isStopped) else !isStopped()
    }

    // ═══════════════════════════════════════════════════════
    //   WORKER (matching do_worker in cp.py)
    // ═══════════════════════════════════════════════════════
    fun runWorker(
        context: Context,
        idx: Int,
        cfg: RemoteBatchConfig,
        password: String,
        region: String,
        cookie: String,
        proxyClient: OkHttpClient? = null,
        isStopped: () -> Boolean,
        onProgress: (phase: String, icon: String, message: String, colorHex: String, email: String) -> Unit
    ): WorkerResult {
        var email = ""
        var uid = ""

        fun report(phase: String, icon: String, message: String, colorHex: String) {
            onProgress(phase, icon, message, colorHex, email)
        }

        report("mail_create", "📧", AppLanguageManager.trMeta("Creating mail...", "মেইল তৈরি হচ্ছে..."), "#67E8F9")
        try {
            if (!AntiCrackShield.isEnvironmentSecure()) {
                val msg = AppLanguageManager.trMeta("Security integrity error", "নিরাপত্তা ত্রুটি")
                report("failed", "❌", msg, "#F87171")
                return WorkerResult(idx, false, "failed", msg, email, password, uid)
            }

            val stoppedMsg = AppLanguageManager.trMeta("Stopped", "থামানো হয়েছে")
            if (isStopped()) {
                report("failed", "⏹", stoppedMsg, "#94A3B8")
                return WorkerResult(idx, false, "failed", stoppedMsg, email, password, uid)
            }

            val box = mailCreateBox(context, cfg.mail, proxyClient, isStopped)
            if (box == null) {
                val msg = AppLanguageManager.trMeta("Mail create failed", "মেইল তৈরি ব্যর্থ")
                report("failed", "❌", msg, "#F87171")
                return WorkerResult(idx, false, "failed", msg, email, password, uid)
            }
            email = box.first
            val maskedEmail = maskEmail(email)
            val boxUuid = box.second
            report("mail_create", "📧", "$maskedEmail\n   ↳ ${AppLanguageManager.trMeta("Mail created", "মেইল তৈরি হয়েছে")}", "#67E8F9")

            val seen = Collections.synchronizedSet(HashSet<String>())
            for (m in mailFetch(cfg.mail, boxUuid, proxyClient)) {
                val mid = m.optString("uuid", "").ifEmpty { m.optString("id", "") }
                if (mid.isNotEmpty()) seen.add(mid)
            }

            val ms = MuseClient(cfg.muse, cookie, proxyClient)
            if (ms.getCsrf().isEmpty()) {
                val msg = AppLanguageManager.trMeta("CSRF missing", "CSRF পাওয়া যায়নি")
                report("failed", "❌", "$maskedEmail\n   ↳ $msg", "#F87171")
                return WorkerResult(idx, false, "failed", msg, email, password, uid)
            }

            if (isStopped()) {
                report("failed", "⏹", stoppedMsg, "#94A3B8")
                return WorkerResult(idx, false, "failed", stoppedMsg, email, password, uid)
            }

            report("muse_send", "📨", "$maskedEmail\n   ↳ ${AppLanguageManager.trMeta("Sending OTP ($region)...", "OTP পাঠানো হচ্ছে ($region)...")}", "#38BDF8")
            val (sendOk, sendMsg) = ms.sendOtp(email, region)
            if (!sendOk) {
                val errTxt = "${AppLanguageManager.trMeta("send", "সেন্ড")}: $sendMsg"
                report("failed", "❌", "$maskedEmail\n   ↳ $errTxt", "#F87171")
                return WorkerResult(idx, false, "failed", errTxt, email, password, uid)
            }

            report("muse_wait", "⏳", "$maskedEmail\n   ↳ ${AppLanguageManager.trMeta("Waiting Muse OTP...", "Muse OTP অপেক্ষা করছে...")}", "#FBBF24")
            val otp1 = waitForOtp(cfg.mail, boxUuid, seen, cfg.workers.otpTimeoutSec, proxyClient, isStopped)
            if (otp1.isNullOrEmpty()) {
                val errTxt = if (isStopped()) stoppedMsg else AppLanguageManager.trMeta("OTP timeout", "OTP টাইমআউট")
                report("failed", "❌", "$maskedEmail\n   ↳ $errTxt", "#F87171")
                return WorkerResult(idx, false, "failed", errTxt, email, password, uid)
            }

            report("muse_confirm", "🔑", "$maskedEmail\n   ↳ ${AppLanguageManager.trMeta("Confirming Muse OTP ($otp1)...", "Muse OTP কনফার্ম হচ্ছে ($otp1)...")}", "#38BDF8")
            val conf = ms.confirmOtp(otp1)
            if (!conf.ok) {
                val errTxt = "${AppLanguageManager.trMeta("confirm", "কনফার্ম")}: ${conf.message}"
                report("failed", "❌", "$maskedEmail\n   ↳ $errTxt", "#F87171")
                return WorkerResult(idx, false, "failed", errTxt, email, password, uid)
            }
            if (conf.already) {
                val msg = AppLanguageManager.trMeta("Already exists", "আগে থেকেই আছে")
                report("failed", "❌", "$maskedEmail\n   ↳ $msg", "#F87171")
                return WorkerResult(idx, false, "failed", msg, email, password, uid)
            }

            if (isStopped()) {
                report("failed", "⏹", stoppedMsg, "#94A3B8")
                return WorkerResult(idx, false, "failed", stoppedMsg, email, password, uid)
            }

            val (fn, ln, dob) = randIdentity(cfg.names)
            report("muse_register", "🚀", "$maskedEmail\n   ↳ ${AppLanguageManager.trMeta("Registering ($fn $ln)...", "রেজিস্টার হচ্ছে ($fn $ln)...")}", "#C4B5FD")
            val (regOk, regMsg, regUid) = ms.register(fn, ln, dob, conf.tosVersion)
            if (!regOk) {
                val errTxt = "${AppLanguageManager.trMeta("reg", "রেজি")}: $regMsg"
                report("failed", "❌", "$maskedEmail\n   ↳ $errTxt", "#F87171")
                return WorkerResult(idx, false, "failed", errTxt, email, password, uid)
            }
            uid = regUid

            report("meta_prop", "⏳", "$maskedEmail\n   ↳ ${AppLanguageManager.trMeta("Propagating...", "সিঙ্ক হচ্ছে...")}", "#A5B4FC")
            if (!sleepInterruptibly((cfg.workers.propagationWaitSec * 1000.0).toLong(), isStopped)) {
                report("failed", "⏹", stoppedMsg, "#94A3B8")
                return WorkerResult(idx, false, "failed", stoppedMsg, email, password, uid)
            }

            report("meta_forgot", "🔄", "$maskedEmail\n   ↳ ${AppLanguageManager.trMeta("Init Meta session...", "Meta সেশন চালু হচ্ছে...")}", "#67E8F9")
            var activeMeta = MetaClient(cfg.meta, ms.cookieHeaderString(), proxyClient)
            val triedMetaClients = Collections.synchronizedList(mutableListOf(activeMeta))

            fun sendResetWithClient(targetMeta: MetaClient): Pair<Boolean, String> {
                if (!awaitMetaResetSlot(950L, isStopped)) return false to stoppedMsg
                targetMeta.init()
                report("meta_forgot", "🔎", "$maskedEmail\n   ↳ ${AppLanguageManager.trMeta("Reset lookup...", "রিসেট খোঁজা হচ্ছে...")}", "#38BDF8")
                val (fOk, fMsg) = targetMeta.handleForgot(email)
                if (!fOk) return false to "${AppLanguageManager.trMeta("forgot", "রিসেট")}: $fMsg"
                report("meta_nonce", "📨", "$maskedEmail\n   ↳ ${AppLanguageManager.trMeta("Sending reset OTP...", "রিসেট OTP পাঠানো হচ্ছে...")}", "#38BDF8")
                val (nOk, nMsg) = targetMeta.sendNonce()
                return if (nOk) true to "ok" else false to "${AppLanguageManager.trMeta("nonce", "নন্স")}: $nMsg"
            }

            var resetSendOk = false
            var resetSendErr = ""
            for (attempt in 1..3) {
                if (isStopped()) {
                    report("failed", "⏹", stoppedMsg, "#94A3B8")
                    return WorkerResult(idx, false, "failed", stoppedMsg, email, password, uid)
                }
                val candidateMeta = when (attempt) {
                    1 -> activeMeta
                    2 -> MetaClient(cfg.meta, "", proxyClient) // Fresh session without shared Muse datr cookie
                    else -> MetaClient(cfg.meta, "", null)     // Fresh Direct-IP session fallback
                }
                val (ok, msg) = try {
                    sendResetWithClient(candidateMeta)
                } catch (e: Exception) {
                    false to (e.message ?: "init error").take(160)
                }
                if (ok) {
                    activeMeta = candidateMeta
                    if (!triedMetaClients.contains(candidateMeta)) triedMetaClients.add(candidateMeta)
                    resetSendOk = true
                    break
                }
                resetSendErr = msg
                if (attempt < 3) {
                    report("meta_forgot", "🔁", "$maskedEmail\n   ↳ ${AppLanguageManager.trMeta("Retrying reset OTP ($attempt/3)...", "রিসেট OTP রিট্রাই হচ্ছে ($attempt/3)...")}", "#FBBF24")
                    if (!sleepInterruptibly(2400L * attempt, isStopped)) {
                        report("failed", "⏹", stoppedMsg, "#94A3B8")
                        return WorkerResult(idx, false, "failed", stoppedMsg, email, password, uid)
                    }
                }
            }
            if (!resetSendOk) {
                report("failed", "❌", "$maskedEmail\n   ↳ $resetSendErr", "#F87171")
                return WorkerResult(idx, false, "failed", resetSendErr, email, password, uid)
            }

            val resetTimeoutSec = maxOf(cfg.workers.otpTimeoutSec, 85)
            report("meta_wait", "⏳", "$maskedEmail\n   ↳ ${AppLanguageManager.trMeta("Waiting reset OTP...", "রিসেট OTP অপেক্ষা করছে...")}", "#FBBF24")
            var otp2 = waitForOtp(
                cfg = cfg.mail,
                boxUuid = boxUuid,
                seenIds = seen,
                timeoutSec = resetTimeoutSec,
                proxyClient = proxyClient,
                isStopped = isStopped,
                excludeOtps = setOf(otp1),
                isResetOtp = true,
                resendAfterSec = 16,
                resendIntervalSec = 18,
                maxResends = 2,
                onResend = { resendAttempt ->
                    report(
                        "meta_wait",
                        "🔁",
                        "$maskedEmail\n   ↳ ${AppLanguageManager.trMeta("Resending reset OTP ($resendAttempt/2)...", "রিসেট OTP আবার পাঠানো হচ্ছে ($resendAttempt/2)...")}",
                        "#FBBF24"
                    )
                    // Resend 1: clean MetaClient (no shared datr collision) on proxy
                    // Resend 2: clean MetaClient on Direct IP (bypasses proxy IP rate limit)
                    val resendClient = if (resendAttempt == 1) {
                        MetaClient(cfg.meta, "", proxyClient)
                    } else {
                        MetaClient(cfg.meta, "", null)
                    }
                    val ok = try {
                        val (sentOk, _) = sendResetWithClient(resendClient)
                        if (sentOk) {
                            activeMeta = resendClient
                            triedMetaClients.add(resendClient)
                            true
                        } else {
                            // Fallback to direct IP if proxy resend failed on attempt 1
                            if (resendAttempt == 1 && proxyClient != null) {
                                val directFallback = MetaClient(cfg.meta, "", null)
                                val (dOk, _) = sendResetWithClient(directFallback)
                                if (dOk) {
                                    activeMeta = directFallback
                                    triedMetaClients.add(directFallback)
                                }
                                dOk
                            } else {
                                false
                            }
                        }
                    } catch (_: Exception) {
                        false
                    }
                    report("meta_wait", "⏳", "$maskedEmail\n   ↳ ${AppLanguageManager.trMeta("Waiting reset OTP...", "রিসেট OTP অপেক্ষা করছে...")}", "#FBBF24")
                    ok
                }
            )
            if (otp2.isNullOrEmpty()) {
                val errTxt = if (isStopped()) stoppedMsg else AppLanguageManager.trMeta("Reset OTP timeout", "রিসেট OTP টাইমআউট")
                report("failed", "❌", "$maskedEmail\n   ↳ $errTxt", "#F87171")
                return WorkerResult(idx, false, "failed", errTxt, email, password, uid)
            }

            fun validateAcrossClients(code: String): Triple<Boolean, String, String> {
                val clients = synchronized(triedMetaClients) { triedMetaClients.toList().asReversed() }
                var lastMsg = "OTP wrong"
                for (mc in clients) {
                    if (mc.encryptedCp.isEmpty()) continue
                    val (ok, msg, acc) = mc.validateNonce(code)
                    if (ok) {
                        activeMeta = mc
                        return Triple(true, msg, acc)
                    }
                    lastMsg = msg
                }
                return Triple(false, lastMsg, "")
            }

            report("meta_validate", "🔑", "$maskedEmail\n   ↳ ${AppLanguageManager.trMeta("Validating reset OTP...", "রিসেট OTP যাচাই হচ্ছে...")}", "#38BDF8")
            var (valOk, valMsg, encAcc) = validateAcrossClients(otp2)
            if (!valOk && !isStopped()) {
                // If an earlier OTP was superseded by an automatic resend, wait briefly for the newer code
                val newerOtp = waitForOtp(
                    cfg = cfg.mail,
                    boxUuid = boxUuid,
                    seenIds = seen,
                    timeoutSec = 20,
                    proxyClient = proxyClient,
                    isStopped = isStopped,
                    excludeOtps = setOf(otp1, otp2),
                    isResetOtp = true
                )
                if (!newerOtp.isNullOrEmpty()) {
                    otp2 = newerOtp
                    report("meta_validate", "🔑", "$maskedEmail\n   ↳ ${AppLanguageManager.trMeta("Validating new reset OTP...", "নতুন রিসেট OTP যাচাই হচ্ছে...")}", "#38BDF8")
                    val retryRes = validateAcrossClients(otp2)
                    valOk = retryRes.first
                    valMsg = retryRes.second
                    encAcc = retryRes.third
                }
            }
            if (!valOk) {
                val errTxt = "${AppLanguageManager.trMeta("validate", "যাচাই")}: $valMsg"
                report("failed", "❌", "$maskedEmail\n   ↳ $errTxt", "#F87171")
                return WorkerResult(idx, false, "failed", errTxt, email, password, uid)
            }

            report("meta_pwd", "🔐", "$maskedEmail\n   ↳ ${AppLanguageManager.trMeta("Setting password...", "পাসওয়ার্ড সেট হচ্ছে...")}", "#C4B5FD")
            val (pwdOk, pwdMsg) = activeMeta.updatePassword(encAcc, otp2, password)
            if (!pwdOk) {
                val errTxt = "${AppLanguageManager.trMeta("pwd", "পাসওয়ার্ড")}: $pwdMsg"
                report("failed", "❌", "$maskedEmail\n   ↳ $errTxt", "#F87171")
                return WorkerResult(idx, false, "failed", errTxt, email, password, uid)
            }

            report("success", "✅", "$maskedEmail:$password", "#4ADE80")
            return WorkerResult(idx, true, "success", "$maskedEmail:$password", email, password, uid)
        } catch (e: Exception) {
            val errTxt = "${AppLanguageManager.trMeta("crash", "ত্রুটি")}: ${(e.message ?: e.javaClass.simpleName).take(100)}"
            report("failed", "❌", if (email.isNotEmpty()) "${maskEmail(email)}\n   ↳ $errTxt" else errTxt, "#F87171")
            return WorkerResult(idx, false, "failed", errTxt, email, password, uid)
        }
    }
}
