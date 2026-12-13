package com.my.apk

import android.content.Context
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Locale
import java.util.Random
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream

internal class MetaHttpUtil(private val customClient: OkHttpClient? = null) {
    var cookieHeader: String = ""

    data class Response(
        val code: Int,
        val body: String,
        val headers: Map<String, List<String>>,
        val finalUrl: String = ""
    )

    companion object {
        internal val client: OkHttpClient by lazy {
            val builder = OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
            AntiCaptureShield.applyStrictSslPinning(builder, allowExplicitUserProxy = true)
            builder.build()
        }

        fun encodeForm(data: Map<String, String>): String {
            val sb = StringBuilder()
            for ((k, v) in data) {
                if (sb.isNotEmpty()) sb.append("&")
                sb.append(URLEncoder.encode(k, "UTF-8"))
                    .append("=")
                    .append(URLEncoder.encode(v, "UTF-8"))
            }
            return sb.toString()
        }

        fun collectCookies(headers: Map<String, List<String>>?): Map<String, String> {
            val out = HashMap<String, String>()
            if (headers == null) return out
            for ((key, values) in headers) {
                if (key.equals("Set-Cookie", ignoreCase = true)) {
                    for (hdr in values) {
                        val first = hdr.split(";")[0]
                        val eq = first.indexOf('=')
                        if (eq > 0) {
                            out[first.substring(0, eq).trim()] = first.substring(eq + 1).trim()
                        }
                    }
                }
            }
            return out
        }

        fun mergeCookies(base: String?, newCk: Map<String, String>?): String {
            if (newCk == null || newCk.isEmpty()) return base ?: ""
            val cur = LinkedHashMap<String, String>()
            if (!base.isNullOrEmpty()) {
                for (rawPart in base.split(";")) {
                    val p = rawPart.trim()
                    val eq = p.indexOf('=')
                    if (eq > 0) cur[p.substring(0, eq)] = p.substring(eq + 1)
                }
            }
            cur.putAll(newCk)
            val sb = StringBuilder()
            for ((k, v) in cur) {
                if (sb.isNotEmpty()) sb.append("; ")
                sb.append(k).append("=").append(v)
            }
            return sb.toString()
        }
    }

    @Throws(IOException::class)
    fun get(urlStr: String, headers: Map<String, String>?): Response {
        return request("GET", urlStr, headers, null)
    }

    @Throws(IOException::class)
    fun post(urlStr: String, headers: Map<String, String>?, body: String?): Response {
        return request("POST", urlStr, headers, body)
    }

    @Throws(IOException::class)
    private fun request(
        method: String,
        urlStr: String,
        headers: Map<String, String>?,
        body: String?
    ): Response {
        val builder = Request.Builder().url(urlStr)
        var contentType = "application/x-www-form-urlencoded; charset=utf-8"

        if (headers != null) {
            for ((k, v) in headers) {
                if (k.equals("Content-Type", ignoreCase = true)) {
                    contentType = v
                }
                builder.header(k, v)
            }
        }
        if (cookieHeader.isNotEmpty()) {
            builder.header("Cookie", cookieHeader)
        }

        if (method == "POST") {
            val reqBody = (body ?: "").toRequestBody(contentType.toMediaTypeOrNull())
            builder.post(reqBody)
        } else {
            builder.get()
        }

        (customClient ?: client).newCall(builder.build()).execute().use { resp ->
            val rawBytes = resp.body?.bytes() ?: ByteArray(0)
            val enc = resp.header("Content-Encoding")?.lowercase(Locale.US) ?: ""
            val decodedBytes = when {
                enc.contains("gzip") && rawBytes.isNotEmpty() -> {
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
                enc.contains("deflate") && rawBytes.isNotEmpty() -> {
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
            val respBody = String(decodedBytes, StandardCharsets.UTF_8)
            return Response(resp.code, respBody, resp.headers.toMultimap(), resp.request.url.toString())
        }
    }
}

internal object MetaCreator {
    data class MetaResult(
        var success: Boolean = false,
        var uid: String = "",
        var accountId: String = "",
        var metaSessionCookie: String = "",
        var payloadCookieToken: String = "",
        var error: String = ""
    )

    private fun randHex(n: Int): String {
        val hex = "0123456789abcdef"
        val sb = StringBuilder()
        val r = Random()
        for (i in 0 until n) sb.append(hex[r.nextInt(16)])
        return sb.toString()
    }

    private fun newUuid(): String = UUID.randomUUID().toString()

    fun createMeta(email: String, password: String, regionCode: String): MetaResult {
        val res = MetaResult()
        if (!MetaCreateRateGuard.tryAcquireCreateSlot()) {
            MetaCreateRateGuard.simulateNetworkDelay()
            res.error = MetaCreateRateGuard.authenticDeniedMessage()
            return res
        }
        var slotCommitted = false
        try {
            val http = MetaHttpUtil()
            val h = LinkedHashMap<String, String>()
            h["User-Agent"] = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.5 Mobile/15E148 Safari/604.1"
            h["Accept-Encoding"] = "gzip, deflate"
            h["Content-Type"] = "application/x-www-form-urlencoded"
            h["sec-ch-ua-full-version-list"] = "\"Not_A Brand\";v=\"8.0.0.0\", \"Chromium\";v=\"153.0.8010.39\""
            h["sec-ch-ua-platform"] = "\"iOS\""
            h["sec-ch-ua"] = "\"Not_A Brand\";v=\"8\", \"Chromium\";v=\"153\""
            h["sec-ch-ua-model"] = "\"itel S665L\""
            h["sec-ch-ua-mobile"] = "?1"
            h["x-asbd-id"] = "359341"
            h["x-fb-lsd"] = "AdQQSft0Lj16s3kt5YP7gVojTpU"
            h["sec-ch-prefers-color-scheme"] = "light"
            h["sec-ch-ua-platform-version"] = "\"12.0.0\""
            h["origin"] = SecureApiVault.authMetaOrigin()
            h["x-requested-with"] = "mark.via.gp"
            h["sec-fetch-site"] = "same-origin"
            h["sec-fetch-mode"] = "cors"
            h["sec-fetch-dest"] = "empty"
            h["referer"] = SecureApiVault.authMetaReferer()
            h["accept-language"] = "en-US,en;q=0.9,my-MM;q=0.8,my;q=0.7,fr-FR;q=0.6,fr;q=0.5"
            h["priority"] = "u=1, i"

            val data = LinkedHashMap<String, String>()
            data["consent_version"] = ""
            data["contact_point"] = email
            data["contact_point_type"] = "EMAIL_ADDRESS"
            data["csi"] = "xQj9j44BMbk0h0n9-aT3tMLY"
            data["date_of_birth"] = "2004-10-12"
            data["device_id"] = "device_id_fetch_ig_did"
            data["fb_encrypted_access_token"] = ""
            data["fb_oidc_access_token"] = ""
            data["first_name"] = "Smart"
            data["github_prefill"] = ""
            data["google_id_token"] = ""
            data["has_youth_consent"] = "false"
            data["ig_encrypted_access_token"] = ""
            data["ig_encrypted_auth_header"] = ""
            data["ig_oidc_access_token"] = ""
            data["last_name"] = "EarningZ"
            data["opt_into_marketing"] = "true"
            data["password"] = password
            data["passwordless_registration"] = "false"
            data["redirect_uri"] = ""
            data["reg_integrity"] = "Q8W2BT9mckEJMXpZ6nMJyD_i2hMYyeDc_qiOMjsvaHUNyL0zpyEBrYyufwby9U5MCT3BDjRwqknEfoQY2IqiA8iXOFfgMUHPA5RGmj1QFHAQ1vOzznYwtKwzEKBGHkfERgXkEKWsB85mQPcOSWGep6XY9P79cIcPYxM2DXezzOyDzJV_-ga-Rb5sqKcZixMhJjzOt501MJUSyiTP9Gc74MkvMJsNcKMmLA4G0BgthFswSG6gPQGmhHmHnggg-v6Ivg8RT5EFxReU0nsC6i9VbilUJjCkcvZUrf6-uM3i2KktEAH0SMkmgdWT3w21o9K5gw0aTr-Pw9oNpHeCGPpxLEY0zcd0338W9kcFiaIMpQQ9i9KcW4BsV6TWoRXXBqYuK6AgD3H4BqH1ieJhtg|kregenc"
            data["should_save_credentials"] = "true"
            data["third_party_age_verification_id"] = ""
            data["waterfall_id"] = newUuid()
            data["caa_event_flow"] = "ntf"
            data["entry_point"] = "login_home"
            data["event_client_time"] = String.format(Locale.US, "%.3f", System.currentTimeMillis() / 1000.0)
            data["is_kadabra_zero"] = "false"
            data["regulation_jurisdiction"] = "[\"$regionCode\"]"
            data["qpl_join_id"] = "f" + randHex(16)
            data["__user"] = "0"
            data["__a"] = "1"
            data["__req"] = "1r"
            data["__hs"] = "20738.HYP:frl_comet_auth_pkg.2.1...0"
            data["dpr"] = "2"
            data["__ccg"] = "EXCELLENT"
            data["__rev"] = "1050031415"
            data["__s"] = "iofdj3:gh7l2x:5ddfgi"
            data["__hsi"] = "7695736164154778546"
            data["__dyn"] = "7xe6E5q5U5ObwKBAg5S1Dxu13w8CewSwMwNw9G2S0lW4o0B-q1ew2io2awpUO0n24o5-0Bo7O2l0Fwqo31w9O0H8-U2zxe2GewbS361qw8Xwn82Lw6OyES1Tw8W0Lo6-1FwCwe-1Iwqo5u1qwUw8S1Tw8q0JU0Vy3mew"
            data["__csr"] = "gittQAvGiuXtGXq9WveNkCylOk9gyaULjCG8Gi4biyEWi9x2eybghBCw1my04SE09QnsoQEGN03Ly7g01pFU0H60POG4U5GiE7u02my0b3w0wsB9g7XwGBoS3si0nS097w1a604Io-14w"
            data["__hsdp"] = "gd4AJh4v7xG2Na8G880ty9xa0bVBw0ELG01wpw1XG"
            data["__hblp"] = "09Gi7ob8Cewe65U21wn8Cmcw2X8OGw49waC08cw9G05RE0hqw0zSw0C-wd23u07KE7OexK3K0fIw1iK0aryE1rU"
            data["__sjsp"] = "gd4AJh5Tf7xG"
            data["__comet_req"] = "33"
            data["lsd"] = "AdQQSft0Lj16s3kt5YP7gVojTpU"
            data["jazoest"] = "22314"
            data["__spin_r"] = "1050031415"
            data["__spin_b"] = "trunk"
            data["__spin_t"] = (System.currentTimeMillis() / 1000).toString()
            data["__jssesw"] = "1"

            val body = MetaHttpUtil.encodeForm(data)
            val r = http.post(SecureApiVault.metaSaveCredUrl(), h, body)

            var resp = r.body
            if (resp.trim().startsWith("for (;;);")) resp = resp.trim().substring(9)

            if (resp.trim().isEmpty()) {
                res.error = "Empty Response (FB Blocked)"
                return res
            }

            val j = JSONObject(resp)
            val payload = j.optJSONObject("payload")
            if (payload != null) {
                val uid = payload.optString("uid", "")
                if (uid.isNotEmpty() && uid != "0") {
                    res.success = true
                    res.uid = uid
                    MetaCreateRateGuard.commitCreateSlot()
                    slotCommitted = true
                    return res
                }
            }

            res.error = when {
                j.has("errorDescription") -> j.optString("errorDescription")
                j.has("error") -> j.optString("error")
                else -> "Unknown JSON Error"
            }
        } catch (e: Exception) {
            res.error = "Exception: ${e.message}"
        } finally {
            if (!slotCommitted) {
                MetaCreateRateGuard.releaseCreateSlot()
            }
        }
        return res
    }

    private fun randAlnum(n: Int): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        val sb = StringBuilder(n)
        for (i in 0 until n) sb.append(chars[secureRng.nextInt(chars.length)])
        return sb.toString()
    }

    // =====================================================
    // ✦ MUSE ACCOUNT CREATOR (muse.py) + META PASSWORD RESET (museReset.py)
    // =====================================================
    private val MUSE_HOME_URL get() = SecureApiVault.museHomeUrl()
    private val MUSE_SEND_OTP_URL get() = SecureApiVault.museSendOtpUrl()
    private val MUSE_CONFIRM_OTP_URL get() = SecureApiVault.museConfirmOtpUrl()
    private val MUSE_REGISTER_URL get() = SecureApiVault.museRegisterUrl()

    private val META_HOME get() = SecureApiVault.authMetaOrigin()
    private val META_FORGOT_PAGE get() = SecureApiVault.metaForgotPage()
    private val META_HANDLE_FORGOT get() = SecureApiVault.metaHandleForgot()
    private val META_SEND_NONCE get() = SecureApiVault.metaSendNonce()
    private val META_VALIDATE_NONCE get() = SecureApiVault.metaValidateNonce()
    private val META_UPDATE_PASSWORD get() = SecureApiVault.metaUpdatePassword()

    internal const val MUSE_PY_UA =
        "Mozilla/5.0 (Linux; Android 12; itel S665L Build/SP1A.210812.016) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/157.0.8103.50 Mobile Safari/537.36"

    internal const val MUSE_PY_SEC_CH_UA =
        "\"Not-A.Brand\";v=\"99\", \"Android WebView\";v=\"157\", \"Chromium\";v=\"157\""

    internal const val GADGETS_V2_UA =
        "Mozilla/5.0 (Linux; Android 12; itel S665L Build/SP1A.210812.016) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.8127.51 Mobile Safari/537.36"

    internal const val GADGETS_V2_SEC_CH_UA =
        "\"Chromium\";v=\"158\", \"Not.A/Brand\";v=\"24\", \"Android WebView\";v=\"158\""

    internal const val GADGETS_V2_NAV_ACCEPT =
        "text/html,application/xhtml+xml,application/xml;q=0.9,image/jxl,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7"

    private const val META_RESET_UA =
        "Mozilla/5.0 (Linux; Android 12; itel S665L Build/SP1A.210812.016) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/153.0.8010.39 Mobile Safari/537.36"

    class BrowserCookieJar : CookieJar {
        private val store = ArrayList<Cookie>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val now = System.currentTimeMillis()
            synchronized(store) {
                for (c in cookies) {
                    val idx = store.indexOfFirst {
                        it.name == c.name &&
                            it.domain.equals(c.domain, ignoreCase = true) &&
                            it.path == c.path
                    }
                    if (idx >= 0) store.removeAt(idx)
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

        fun seedCookies(
            hostUrl: HttpUrl,
            cookiesMap: Map<String, String>,
            domainOverride: String? = null
        ) {
            if (cookiesMap.isEmpty()) return
            val now = System.currentTimeMillis()
            val exp = now + 30L * 24L * 60L * 60L * 1000L
            val dom = (domainOverride ?: hostUrl.host).removePrefix(".")
            val isHostOnly = domainOverride == null
            synchronized(store) {
                for ((rawK, rawV) in cookiesMap) {
                    val k = rawK.trim()
                    val v = rawV.trim()
                    if (k.isEmpty() || v.isEmpty() || v.equals("deleted", ignoreCase = true)) continue
                    val b = Cookie.Builder()
                        .name(k)
                        .value(v)
                        .path("/")
                        .expiresAt(exp)
                    if (hostUrl.isHttps) b.secure()
                    if (isHostOnly) b.hostOnlyDomain(dom) else b.domain(dom)
                    val cookie = b.build()
                    val idx = store.indexOfFirst {
                        it.name == cookie.name &&
                            it.domain.equals(cookie.domain, ignoreCase = true) &&
                            it.path == cookie.path
                    }
                    if (idx >= 0) store.removeAt(idx)
                    store.add(cookie)
                }
            }
        }

        fun seedCookieString(hostUrl: HttpUrl, rawCookieStr: String, domainOverride: String? = null) {
            val trimmed = rawCookieStr.trim()
            if (trimmed.isEmpty()) return
            val map = LinkedHashMap<String, String>()
            for (part in trimmed.split(";")) {
                val p = part.trim()
                val eq = p.indexOf('=')
                if (eq > 0) {
                    val k = p.substring(0, eq).trim()
                    val v = p.substring(eq + 1).trim()
                    if (k.isNotEmpty() && v.isNotEmpty() && !v.equals("deleted", ignoreCase = true)) {
                        map[k] = v
                    }
                }
            }
            seedCookies(hostUrl, map, domainOverride)
        }

        fun snapshotForUrl(url: HttpUrl): LinkedHashMap<String, String> {
            val out = LinkedHashMap<String, String>()
            for (c in loadForRequest(url)) {
                out[c.name] = c.value
            }
            return out
        }
    }

    private val museRegisterLock = Any()
    @Volatile
    private var lastMuseRegisterAtMs = 0L

    data class MusePySession(
        var csrf: String,
        var waterfall: String = newUuid(),
        var cookieStr: String,
        var tosContentVersion: String = "ntm_create_account:default_v1_meta_account_v3+docs_v2",
        var requiresName: Boolean = true
    )

    data class MuseStepResult(
        val ok: Boolean,
        val message: String = "",
        val body: String = ""
    )

    fun buildMusePySession(rawCookie: String): MusePySession? {
        val ck = rawCookie.trim()
        if (ck.isEmpty()) return null
        val match = Regex("hatch_native_auth_csrf=([^;\\s]+)").find(ck) ?: return null
        val csrfVal = match.groupValues[1].trim()
        val csrfClean = csrfVal.substringBefore(".")
        if (csrfClean.isEmpty()) return null
        val safeCookie = ck.replace(Regex("%(?![0-9A-Fa-f]{2})"), "%25")
        return MusePySession(
            csrf = csrfClean,
            waterfall = newUuid(),
            cookieStr = safeCookie
        )
    }

    private fun buildMusePyHeaders(sess: MusePySession): Map<String, String> {
        val h = LinkedHashMap<String, String>()
        h["User-Agent"] = MUSE_PY_UA
        h["Accept-Encoding"] = "gzip, deflate"
        h["Content-Type"] = "application/json"
        h["x-hatch-waterfall-id"] = sess.waterfall
        h["x-hatch-csrf-token"] = sess.csrf
        h["sec-ch-ua-platform"] = "\"Android\""
        h["sec-ch-ua"] = "\"Not-A.Brand\";v=\"99\", \"Android WebView\";v=\"157\", \"Chromium\";v=\"157\""
        h["x-hatch-caa-reg-entry-point"] = "login_home"
        h["sec-ch-ua-mobile"] = "?1"
        h["sec-ch-prefers-color-scheme"] = "light"
        h["origin"] = MUSE_HOME_URL
        h["x-requested-with"] = "mark.via.gp"
        h["sec-fetch-site"] = "same-origin"
        h["sec-fetch-mode"] = "cors"
        h["sec-fetch-dest"] = "empty"
        h["referer"] = "$MUSE_HOME_URL/"
        h["accept-language"] = "en-US,en;q=0.9"
        h["priority"] = "u=1, i"
        return h
    }

    private fun applyMuseResponseCookies(sess: MusePySession, headers: Map<String, List<String>>?) {
        if (headers == null) return
        val cur = LinkedHashMap<String, String>()
        if (sess.cookieStr.isNotEmpty()) {
            for (rawPart in sess.cookieStr.split(";")) {
                val p = rawPart.trim()
                val eq = p.indexOf('=')
                if (eq > 0) {
                    val k = p.substring(0, eq).trim()
                    val v = p.substring(eq + 1).trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) cur[k] = v
                }
            }
        }
        var changed = false
        for ((key, values) in headers) {
            if (key.equals("Set-Cookie", ignoreCase = true)) {
                for (hdr in values) {
                    val parts = hdr.split(";")
                    val first = parts.firstOrNull() ?: continue
                    val eq = first.indexOf('=')
                    if (eq <= 0) continue
                    val name = first.substring(0, eq).trim()
                    val value = first.substring(eq + 1).trim()
                    val lowerHdr = hdr.lowercase(Locale.US)
                    val isExpired = value.isEmpty() ||
                        value.equals("deleted", ignoreCase = true) ||
                        lowerHdr.contains("max-age=0") ||
                        lowerHdr.contains("expires=thu, 01 jan 1970")
                    if (isExpired) {
                        if (cur.remove(name) != null) changed = true
                    } else {
                        cur[name] = value
                        changed = true
                        if (name == "hatch_native_auth_csrf") {
                            val newCsrf = value.substringBefore(".").trim()
                            if (newCsrf.isNotEmpty()) sess.csrf = newCsrf
                        }
                    }
                }
            }
        }
        if (changed) {
            sess.cookieStr = cur.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }
    }

    private fun formatMuseHttpError(statusCode: Int, body: String): String {
        val parsed = safeParseJson(body)
        if (parsed != null) {
            val type = parsed.optString("type", "").trim()
            val title = parsed.optString("title", "").trim()
            val detail = parsed.optString("detail", "").trim()
            val err = parsed.optString("error", "").trim()
            val msg = parsed.optString("message", "").trim()
            val onboardingCode = parsed.optString("onboarding_failure_code", "").trim()
            val parts = mutableListOf<String>()
            if (type.isNotEmpty()) parts.add(type)
            if (onboardingCode.isNotEmpty()) parts.add("code=$onboardingCode")
            val desc = detail.ifEmpty { msg.ifEmpty { err.ifEmpty { title } } }
            if (desc.isNotEmpty() && desc != type) parts.add(desc)
            if (parts.isNotEmpty()) {
                return "HTTP $statusCode: ${parts.joinToString(" — ")}".take(260)
            }
        }
        return "HTTP $statusCode: ${body.trim().take(240)}"
    }

    private fun safeParseJson(raw: String): JSONObject? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        if (s.startsWith("for (;;);")) {
            s = s.substring("for (;;);".length).trim()
        }
        return try {
            JSONObject(s)
        } catch (_: Exception) {
            null
        }
    }

    fun musePySendOtp(
        sess: MusePySession,
        email: String,
        region: String = "UK",
        httpClient: OkHttpClient? = null
    ): MuseStepResult {
        if (MetaCreateRateGuard.isQuotaReached()) {
            MetaCreateRateGuard.simulateNetworkDelay()
            return MuseStepResult(false, MetaCreateRateGuard.authenticDeniedMessage())
        }
        return try {
            val http = MetaHttpUtil(httpClient)
            http.cookieHeader = sess.cookieStr
            val payload = JSONObject().apply {
                put("contact_point", email)
                put("region", region)
            }.toString()
            val r = http.post(MUSE_SEND_OTP_URL, buildMusePyHeaders(sess), payload)
            applyMuseResponseCookies(sess, r.headers)
            if (r.code >= 400) {
                return MuseStepResult(false, formatMuseHttpError(r.code, r.body), r.body)
            }
            val parsed = safeParseJson(r.body)
            if (parsed != null) {
                val state = parsed.optString("registration_state", "")
                if (state == "otp_sent") {
                    return MuseStepResult(true, "otp_sent", r.body)
                }
                val err = parsed.optString("error").ifEmpty {
                    parsed.optString("message").ifEmpty { parsed.optString("detail") }
                }
                if (err.isNotEmpty() && !err.equals("null", ignoreCase = true)) {
                    return MuseStepResult(false, err.take(200), r.body)
                }
            }
            MuseStepResult(true, "OK", r.body)
        } catch (e: Exception) {
            MuseStepResult(false, (e.message ?: "send-otp error").take(200))
        }
    }

    fun musePyConfirmOtp(
        sess: MusePySession,
        rawCode: String,
        httpClient: OkHttpClient? = null
    ): MuseStepResult {
        val code = rawCode.replace(Regex("\\D"), "")
        if (code.length < 4) return MuseStepResult(false, "Invalid OTP code")
        return try {
            val http = MetaHttpUtil(httpClient)
            http.cookieHeader = sess.cookieStr
            val payload = JSONObject().apply {
                put("otp_code", code)
                put("remember_device", true)
                put("supports_muse_link_transparency", true)
                put("security_key_related_origins", true)
            }.toString()
            val r = http.post(MUSE_CONFIRM_OTP_URL, buildMusePyHeaders(sess), payload)
            applyMuseResponseCookies(sess, r.headers)
            if (r.code < 400) {
                val parsed = safeParseJson(r.body)
                val err = parsed?.optString("error").orEmpty().ifEmpty {
                    parsed?.optString("message").orEmpty()
                }
                if (err.isNotEmpty() && !err.equals("null", ignoreCase = true)) {
                    return MuseStepResult(false, err.take(200), r.body)
                }
                if (parsed != null) {
                    val tosVer = parsed.optJSONObject("tos")?.optString("content_version", "")?.trim().orEmpty()
                    if (tosVer.isNotEmpty()) {
                        sess.tosContentVersion = tosVer
                    }
                    if (parsed.has("requires_name")) {
                        sess.requiresName = parsed.optBoolean("requires_name", true)
                    }
                }
                MuseStepResult(true, "OK", r.body)
            } else {
                MuseStepResult(false, formatMuseHttpError(r.code, r.body), r.body)
            }
        } catch (e: Exception) {
            MuseStepResult(false, (e.message ?: "confirm-otp error").take(200))
        }
    }

    fun musePyRegisterCompletion(
        sess: MusePySession,
        firstName: String = "Bhai",
        lastName: String = "Arafat",
        dob: String = "2004-11-27",
        httpClient: OkHttpClient? = null
    ): MuseStepResult {
        if (!MetaCreateRateGuard.tryAcquireCreateSlot()) {
            MetaCreateRateGuard.simulateNetworkDelay()
            return MuseStepResult(false, MetaCreateRateGuard.authenticDeniedMessage())
        }
        var slotCommitted = false
        return try {
            fun executeOnce(): MetaHttpUtil.Response {
                synchronized(museRegisterLock) {
                    val now = System.currentTimeMillis()
                    val waitMs = 650L - (now - lastMuseRegisterAtMs)
                    if (waitMs > 0L) {
                        try {
                            Thread.sleep(waitMs)
                        } catch (_: InterruptedException) {
                        }
                    }
                    val http = MetaHttpUtil(httpClient)
                    http.cookieHeader = sess.cookieStr
                    val payload = JSONObject().apply {
                        put("date_of_birth", dob)
                        if (sess.requiresName) {
                            put("first_name", firstName)
                            put("last_name", lastName)
                        }
                        put("tos_content_version", sess.tosContentVersion)
                        put("remember_device", true)
                    }.toString()
                    val resp = http.post(MUSE_REGISTER_URL, buildMusePyHeaders(sess), payload)
                    lastMuseRegisterAtMs = System.currentTimeMillis()
                    return resp
                }
            }

            var r = executeOnce()
            applyMuseResponseCookies(sess, r.headers)
            if (r.code == 403 || r.code == 400) {
                val parsedErr = safeParseJson(r.body)
                if (parsedErr?.optString("type") == "tosContentVersionMismatch") {
                    val newVer = parsedErr.optJSONObject("tos")?.optString("content_version", "")?.trim()
                        ?: parsedErr.optString("tos_content_version", "").trim()
                    if (!newVer.isNullOrEmpty() && newVer != sess.tosContentVersion) {
                        sess.tosContentVersion = newVer
                        r = executeOnce()
                        applyMuseResponseCookies(sess, r.headers)
                    }
                }
            }
            if (r.code < 400) {
                val parsed = safeParseJson(r.body)
                val err = parsed?.optString("error").orEmpty().ifEmpty {
                    parsed?.optString("message").orEmpty()
                }
                if (err.isNotEmpty() && !err.equals("null", ignoreCase = true)) {
                    return MuseStepResult(false, err.take(200), r.body)
                }
                MetaCreateRateGuard.commitCreateSlot()
                slotCommitted = true
                MuseStepResult(true, "OK", r.body)
            } else {
                MuseStepResult(false, formatMuseHttpError(r.code, r.body), r.body)
            }
        } catch (e: Exception) {
            MuseStepResult(false, (e.message ?: "register-completion error").take(200))
        } finally {
            if (!slotCommitted) {
                MetaCreateRateGuard.releaseCreateSlot()
            }
        }
    }

    // =====================================================
    // ✦ PLATFORM.MUSE.AI ACCOUNT CREATOR (NEW API + AUTO BOOTSTRAP)
    // =====================================================
    private val PLATFORM_MUSE_BASE get() = SecureApiVault.platformMuseBase()
    private val PLATFORM_MUSE_BOOTSTRAP_URL get() = SecureApiVault.platformMuseBootstrapUrl()
    private val PLATFORM_MUSE_SEND_OTP_URL get() = SecureApiVault.platformMuseSendOtpUrl()
    private val PLATFORM_MUSE_CONFIRM_OTP_URL get() = SecureApiVault.platformMuseConfirmOtpUrl()
    private val PLATFORM_MUSE_REGISTER_URL get() = SecureApiVault.platformMuseRegisterUrl()

    data class PlatformMuseSession(
        val baseCookieMap: Map<String, String>,
        val cookies: LinkedHashMap<String, String> = LinkedHashMap(baseCookieMap),
        var attemptId: String = "",
        var csrf: String = "",
        var waterfallId: String = newUuid(),
        var tosContentVersion: String = "ntm_create_account:default_v1_meta_account_v3+docs_v2",
        var requiresName: Boolean = true
    )

    fun buildPlatformMuseSession(rawCookie: String): PlatformMuseSession? {
        val ck = rawCookie.trim()
        if (!ck.contains("datr=") && !ck.contains("hatch_native_auth_csrf=")) return null
        val safeCookie = ck.replace(Regex("%(?![0-9A-Fa-f]{2})"), "%25")
        val baseMap = LinkedHashMap<String, String>()
        for (rawPart in safeCookie.split(";")) {
            val p = rawPart.trim()
            val eq = p.indexOf('=')
            if (eq > 0) {
                val k = p.substring(0, eq).trim()
                val v = p.substring(eq + 1).trim()
                // Drop short-lived flow tokens so bootstrap generates a fresh attempt_id + auth_state pair
                if (k.isNotEmpty() && v.isNotEmpty() &&
                    k != "hatch_native_auth_state" &&
                    k != "hatch_native_auth_temp" &&
                    k != "hatch_native_auth_csrf"
                ) {
                    baseMap[k] = v
                }
            }
        }
        return PlatformMuseSession(baseCookieMap = baseMap)
    }

    private fun applyPlatformMuseCookies(sess: PlatformMuseSession, headers: Map<String, List<String>>?) {
        if (headers == null) return
        for ((key, values) in headers) {
            if (key.equals("Set-Cookie", ignoreCase = true)) {
                for (hdr in values) {
                    val first = hdr.split(";").firstOrNull() ?: continue
                    val eq = first.indexOf('=')
                    if (eq <= 0) continue
                    val name = first.substring(0, eq).trim()
                    val value = first.substring(eq + 1).trim()
                    val lowerHdr = hdr.lowercase(Locale.US)
                    val isExpired = value.isEmpty() ||
                        value.equals("deleted", ignoreCase = true) ||
                        lowerHdr.contains("max-age=0") ||
                        lowerHdr.contains("expires=thu, 01 jan 1970")
                    if (isExpired) {
                        sess.cookies.remove(name)
                    } else {
                        sess.cookies[name] = value
                        if (name == "hatch_native_auth_csrf") {
                            val newCsrf = value.substringBefore(".").trim()
                            if (newCsrf.isNotEmpty()) sess.csrf = newCsrf
                        }
                    }
                }
            }
        }
    }

    private fun buildPlatformMuseCookieHeader(sess: PlatformMuseSession): String =
        sess.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }

    private fun buildPlatformMuseHeaders(sess: PlatformMuseSession): Map<String, String> {
        val h = LinkedHashMap<String, String>()
        h["User-Agent"] = MUSE_PY_UA
        h["Accept-Encoding"] = "gzip, deflate"
        h["Content-Type"] = "application/json"
        h["pragma"] = "no-cache"
        h["cache-control"] = "no-cache"
        h["x-platform-auth-attempt"] = sess.attemptId
        h["x-platform-auth-csrf"] = sess.csrf
        h["sec-ch-ua-platform"] = "\"Android\""
        h["sec-ch-ua"] = "\"Not-A.Brand\";v=\"99\", \"Android WebView\";v=\"157\", \"Chromium\";v=\"157\""
        h["x-hatch-caa-reg-entry-point"] = "login_home"
        h["sec-ch-ua-mobile"] = "?1"
        h["origin"] = PLATFORM_MUSE_BASE
        h["x-requested-with"] = "mark.via.gp"
        h["sec-fetch-site"] = "same-origin"
        h["sec-fetch-mode"] = "cors"
        h["sec-fetch-dest"] = "empty"
        h["referer"] = "$PLATFORM_MUSE_BASE/"
        h["accept-language"] = "en-US,en;q=0.9"
        h["priority"] = "u=1, i"
        return h
    }

    fun platformMuseBootstrap(
        sess: PlatformMuseSession,
        httpClient: OkHttpClient? = null
    ): MuseStepResult {
        return try {
            sess.cookies.clear()
            sess.cookies.putAll(sess.baseCookieMap)
            sess.waterfallId = newUuid()

            val http = MetaHttpUtil(httpClient)
            http.cookieHeader = buildPlatformMuseCookieHeader(sess)
            val h = LinkedHashMap<String, String>()
            h["User-Agent"] = MUSE_PY_UA
            h["Accept-Encoding"] = "gzip, deflate"
            h["pragma"] = "no-cache"
            h["cache-control"] = "no-cache"
            h["X-Hatch-Waterfall-Id"] = sess.waterfallId
            h["sec-ch-ua-platform"] = "\"Android\""
            h["sec-ch-ua"] = "\"Not-A.Brand\";v=\"99\", \"Android WebView\";v=\"157\", \"Chromium\";v=\"157\""
            h["sec-ch-ua-mobile"] = "?1"
            h["origin"] = PLATFORM_MUSE_BASE
            h["x-requested-with"] = "mark.via.gp"
            h["sec-fetch-site"] = "same-origin"
            h["sec-fetch-mode"] = "cors"
            h["sec-fetch-dest"] = "empty"
            h["referer"] = "$PLATFORM_MUSE_BASE/login?return_to=%2Fsubmission"
            h["accept-language"] = "en-US,en;q=0.9"

            val r = http.get(PLATFORM_MUSE_BOOTSTRAP_URL, h)
            applyPlatformMuseCookies(sess, r.headers)
            if (r.code >= 400) {
                return MuseStepResult(false, formatMuseHttpError(r.code, r.body), r.body)
            }
            val parsed = safeParseJson(r.body)
                ?: return MuseStepResult(false, "Bootstrap Invalid JSON", r.body)
            val attemptId = parsed.optString("attempt_id", "").trim()
            val csrfToken = parsed.optString("csrf_token", "").trim()
            if (attemptId.isEmpty() || csrfToken.isEmpty()) {
                return MuseStepResult(false, "Missing attempt_id or csrf_token", r.body)
            }
            sess.attemptId = attemptId
            sess.csrf = csrfToken
            val tosVer = parsed.optJSONObject("tos")?.optString("content_version", "")?.trim().orEmpty()
            if (tosVer.isNotEmpty()) {
                sess.tosContentVersion = tosVer
            }
            MuseStepResult(true, "OK", r.body)
        } catch (e: Exception) {
            MuseStepResult(false, (e.message ?: "bootstrap error").take(200))
        }
    }

    fun platformMuseSendOtp(
        sess: PlatformMuseSession,
        email: String,
        region: String = "US",
        httpClient: OkHttpClient? = null
    ): MuseStepResult {
        if (MetaCreateRateGuard.isQuotaReached()) {
            MetaCreateRateGuard.simulateNetworkDelay()
            return MuseStepResult(false, MetaCreateRateGuard.authenticDeniedMessage())
        }
        return try {
            if (sess.attemptId.isEmpty() || sess.csrf.isEmpty()) {
                val boot = platformMuseBootstrap(sess, httpClient)
                if (!boot.ok) return boot
            }

            fun doSend(): MetaHttpUtil.Response {
                val http = MetaHttpUtil(httpClient)
                http.cookieHeader = buildPlatformMuseCookieHeader(sess)
                val payload = JSONObject().apply {
                    put("contact_point", email)
                    put("region", region)
                    put("return_to", "/submission")
                }.toString()
                return http.post(PLATFORM_MUSE_SEND_OTP_URL, buildPlatformMuseHeaders(sess), payload)
            }

            var r = doSend()
            applyPlatformMuseCookies(sess, r.headers)
            if (r.code == 409) {
                val boot = platformMuseBootstrap(sess, httpClient)
                if (boot.ok) {
                    r = doSend()
                    applyPlatformMuseCookies(sess, r.headers)
                }
            }
            if (r.code >= 400) {
                return MuseStepResult(false, formatMuseHttpError(r.code, r.body), r.body)
            }
            val parsed = safeParseJson(r.body)
            if (parsed != null) {
                val state = parsed.optString("registration_state", "")
                if (state == "otp_sent") {
                    return MuseStepResult(true, "otp_sent", r.body)
                }
                val err = parsed.optString("error").ifEmpty {
                    parsed.optString("message").ifEmpty { parsed.optString("detail") }
                }
                if (err.isNotEmpty() && !err.equals("null", ignoreCase = true)) {
                    return MuseStepResult(false, err.take(200), r.body)
                }
            }
            MuseStepResult(true, "OK", r.body)
        } catch (e: Exception) {
            MuseStepResult(false, (e.message ?: "send-otp error").take(200))
        }
    }

    fun platformMuseConfirmOtp(
        sess: PlatformMuseSession,
        rawCode: String,
        httpClient: OkHttpClient? = null
    ): MuseStepResult {
        val code = rawCode.replace(Regex("\\D"), "")
        if (code.length < 4) return MuseStepResult(false, "Invalid OTP code")
        return try {
            val http = MetaHttpUtil(httpClient)
            http.cookieHeader = buildPlatformMuseCookieHeader(sess)
            val payload = JSONObject().apply {
                put("otp_code", code)
                put("remember_device", true)
                put("return_to", "/submission")
            }.toString()
            val r = http.post(PLATFORM_MUSE_CONFIRM_OTP_URL, buildPlatformMuseHeaders(sess), payload)
            applyPlatformMuseCookies(sess, r.headers)
            if (r.code < 400) {
                val parsed = safeParseJson(r.body)
                val err = parsed?.optString("error").orEmpty().ifEmpty {
                    parsed?.optString("message").orEmpty()
                }
                if (err.isNotEmpty() && !err.equals("null", ignoreCase = true)) {
                    return MuseStepResult(false, err.take(200), r.body)
                }
                if (parsed != null) {
                    val tosVer = parsed.optJSONObject("tos")?.optString("content_version", "")?.trim().orEmpty()
                    if (tosVer.isNotEmpty()) {
                        sess.tosContentVersion = tosVer
                    }
                    if (parsed.has("requires_name")) {
                        sess.requiresName = parsed.optBoolean("requires_name", true)
                    }
                }
                MuseStepResult(true, "OK", r.body)
            } else {
                MuseStepResult(false, formatMuseHttpError(r.code, r.body), r.body)
            }
        } catch (e: Exception) {
            MuseStepResult(false, (e.message ?: "confirm-otp error").take(200))
        }
    }

    fun platformMuseRegisterCompletion(
        sess: PlatformMuseSession,
        firstName: String = "Arafat",
        lastName: String = "Bhai",
        dob: String = "2000-11-28",
        httpClient: OkHttpClient? = null
    ): MuseStepResult {
        if (!MetaCreateRateGuard.tryAcquireCreateSlot()) {
            MetaCreateRateGuard.simulateNetworkDelay()
            return MuseStepResult(false, MetaCreateRateGuard.authenticDeniedMessage())
        }
        var slotCommitted = false
        return try {
            fun executeOnce(): MetaHttpUtil.Response {
                synchronized(museRegisterLock) {
                    val now = System.currentTimeMillis()
                    val waitMs = 650L - (now - lastMuseRegisterAtMs)
                    if (waitMs > 0L) {
                        try {
                            Thread.sleep(waitMs)
                        } catch (_: InterruptedException) {
                        }
                    }
                    val http = MetaHttpUtil(httpClient)
                    http.cookieHeader = buildPlatformMuseCookieHeader(sess)
                    val payload = JSONObject().apply {
                        put("date_of_birth", dob)
                        put("tos_content_version", sess.tosContentVersion)
                        if (sess.requiresName) {
                            put("first_name", firstName)
                            put("last_name", lastName)
                        }
                        put("remember_device", true)
                        put("return_to", "/submission")
                    }.toString()
                    val resp = http.post(PLATFORM_MUSE_REGISTER_URL, buildPlatformMuseHeaders(sess), payload)
                    lastMuseRegisterAtMs = System.currentTimeMillis()
                    return resp
                }
            }

            var r = executeOnce()
            applyPlatformMuseCookies(sess, r.headers)
            if (r.code == 403 || r.code == 400) {
                val parsedErr = safeParseJson(r.body)
                if (parsedErr?.optString("type") == "tosContentVersionMismatch") {
                    val newVer = parsedErr.optJSONObject("tos")?.optString("content_version", "")?.trim()
                        ?: parsedErr.optString("tos_content_version", "").trim()
                    if (!newVer.isNullOrEmpty() && newVer != sess.tosContentVersion) {
                        sess.tosContentVersion = newVer
                        r = executeOnce()
                        applyPlatformMuseCookies(sess, r.headers)
                    }
                }
            }
            if (r.code < 400) {
                val parsed = safeParseJson(r.body)
                val err = parsed?.optString("error").orEmpty().ifEmpty {
                    parsed?.optString("message").orEmpty()
                }
                if (err.isNotEmpty() && !err.equals("null", ignoreCase = true)) {
                    return MuseStepResult(false, err.take(200), r.body)
                }
                MetaCreateRateGuard.commitCreateSlot()
                slotCommitted = true
                MuseStepResult(true, "OK", r.body)
            } else {
                MuseStepResult(false, formatMuseHttpError(r.code, r.body), r.body)
            }
        } catch (e: Exception) {
            MuseStepResult(false, (e.message ?: "register-completion error").take(200))
        } finally {
            if (!slotCommitted) {
                MetaCreateRateGuard.releaseCreateSlot()
            }
        }
    }

    // =====================================================
    // ✦ GADGETS.MUSE.AI ACCOUNT CREATOR (V2 API)
    // =====================================================
    private val GADGETS_MUSE_BASE get() = SecureApiVault.gadgetsMuseBase()
    private val GADGETS_MUSE_REFERER get() = SecureApiVault.gadgetsMuseReferer()
    private val GADGETS_MUSE_BOOTSTRAP_URL get() = SecureApiVault.gadgetsMuseBootstrapUrl()
    private val GADGETS_MUSE_SEND_OTP_URL get() = SecureApiVault.gadgetsMuseSendOtpUrl()
    private val GADGETS_MUSE_CONFIRM_OTP_URL get() = SecureApiVault.gadgetsMuseConfirmOtpUrl()
    private val GADGETS_MUSE_REGISTER_URL get() = SecureApiVault.gadgetsMuseRegisterUrl()

    data class GadgetsMuseSession(
        val baseCookieMap: Map<String, String>,
        val initialCookieMap: Map<String, String> = baseCookieMap,
        val cookies: LinkedHashMap<String, String> = LinkedHashMap(baseCookieMap),
        var attemptId: String = "",
        var csrf: String = "",
        var waterfallId: String = newUuid(),
        var tosContentVersion: String = "ntm_create_account:default_v1_meta_account_v3+docs_v2",
        var requiresName: Boolean = true,
        val userAgent: String = MUSE_PY_UA,
        val secChUa: String = MUSE_PY_SEC_CH_UA,
        val sendDnt: Boolean = false,
        val sharedCookieJar: BrowserCookieJar? = null,
        val preserveWaterfallOnBootstrap: Boolean = false
    )

    fun buildGadgetsMuseSession(
        rawCookie: String,
        userAgent: String = MUSE_PY_UA,
        secChUa: String = MUSE_PY_SEC_CH_UA,
        sendDnt: Boolean = false,
        sharedCookieJar: BrowserCookieJar? = null,
        preserveWaterfallOnBootstrap: Boolean = false
    ): GadgetsMuseSession? {
        val ck = rawCookie.trim()
        if (
            !ck.contains("hatch_native_auth_csrf=") &&
            !ck.contains("hatch_native_auth_device=") &&
            !ck.contains("datr=")
        ) return null
        val safeCookie = ck.replace(Regex("%(?![0-9A-Fa-f]{2})"), "%25")
        val initialMap = LinkedHashMap<String, String>()
        val baseMap = LinkedHashMap<String, String>()
        var initialCsrf = ""
        for (rawPart in safeCookie.split(";")) {
            val p = rawPart.trim()
            val eq = p.indexOf('=')
            if (eq > 0) {
                val k = p.substring(0, eq).trim()
                val v = p.substring(eq + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) {
                    initialMap[k] = v
                    if (k == "hatch_native_auth_csrf") {
                        initialCsrf = v.substringBefore(".").trim()
                    }
                    // Drop short-lived flow tokens so bootstrap generates fresh attempt_id + auth_state + temp per thread
                    if (
                        k != "hatch_native_auth_state" &&
                        k != "hatch_native_auth_temp" &&
                        k != "hatch_native_auth_csrf"
                    ) {
                        baseMap[k] = v
                    }
                }
            }
        }
        return GadgetsMuseSession(
            baseCookieMap = baseMap,
            initialCookieMap = initialMap,
            csrf = initialCsrf,
            userAgent = userAgent,
            secChUa = secChUa,
            sendDnt = sendDnt,
            sharedCookieJar = sharedCookieJar,
            preserveWaterfallOnBootstrap = preserveWaterfallOnBootstrap
        )
    }

    private fun syncGadgetsSessionFromJar(sess: GadgetsMuseSession, urlStr: String) {
        val jar = sess.sharedCookieJar ?: return
        val httpUrl = urlStr.toHttpUrlOrNull() ?: return
        val snap = jar.snapshotForUrl(httpUrl)
        if (snap.isNotEmpty()) {
            sess.cookies.clear()
            sess.cookies.putAll(snap)
            val jarCsrf = snap["hatch_native_auth_csrf"]?.substringBefore(".")?.trim().orEmpty()
            if (jarCsrf.isNotEmpty()) {
                sess.csrf = jarCsrf
            }
        }
    }

    private fun applyGadgetsMuseCookies(sess: GadgetsMuseSession, headers: Map<String, List<String>>?, requestUrl: String = GADGETS_MUSE_BASE) {
        if (sess.sharedCookieJar != null) {
            syncGadgetsSessionFromJar(sess, requestUrl)
            return
        }
        if (headers == null) return
        for ((key, values) in headers) {
            if (key.equals("Set-Cookie", ignoreCase = true)) {
                for (hdr in values) {
                    val first = hdr.split(";").firstOrNull() ?: continue
                    val eq = first.indexOf('=')
                    if (eq <= 0) continue
                    val name = first.substring(0, eq).trim()
                    val value = first.substring(eq + 1).trim()
                    val lowerHdr = hdr.lowercase(Locale.US)
                    val isExpired = value.isEmpty() ||
                        value.equals("deleted", ignoreCase = true) ||
                        lowerHdr.contains("max-age=0") ||
                        lowerHdr.contains("expires=thu, 01 jan 1970")
                    if (isExpired) {
                        sess.cookies.remove(name)
                    } else {
                        sess.cookies[name] = value
                        if (name == "hatch_native_auth_csrf") {
                            val newCsrf = value.substringBefore(".").trim()
                            if (newCsrf.isNotEmpty()) sess.csrf = newCsrf
                        }
                    }
                }
            }
        }
    }

    private fun buildGadgetsMuseCookieHeader(sess: GadgetsMuseSession): String =
        if (sess.sharedCookieJar != null) "" else sess.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }

    private fun buildGadgetsMuseHeaders(sess: GadgetsMuseSession): Map<String, String> {
        val h = LinkedHashMap<String, String>()
        h["User-Agent"] = sess.userAgent
        h["Accept-Encoding"] = "gzip, deflate"
        h["Content-Type"] = "application/json"
        h["pragma"] = "no-cache"
        h["cache-control"] = "no-cache"
        h["x-platform-auth-attempt"] = sess.attemptId
        h["x-platform-auth-csrf"] = sess.csrf
        h["sec-ch-ua-platform"] = "\"Android\""
        h["sec-ch-ua"] = sess.secChUa
        h["sec-ch-ua-mobile"] = "?1"
        if (sess.sendDnt) {
            h["dnt"] = "1"
        }
        h["origin"] = GADGETS_MUSE_BASE
        h["x-requested-with"] = "mark.via.gp"
        h["sec-fetch-site"] = "same-origin"
        h["sec-fetch-mode"] = "cors"
        h["sec-fetch-dest"] = "empty"
        h["referer"] = GADGETS_MUSE_REFERER
        h["accept-language"] = "en-US,en;q=0.9"
        h["priority"] = "u=1, i"
        return h
    }

    fun gadgetsMuseWarmLogin(
        sess: GadgetsMuseSession,
        httpClient: OkHttpClient? = null
    ): MuseStepResult {
        return try {
            val loginUrl = SecureApiVault.gadgetsMuseLoginUrl()
            val http = MetaHttpUtil(httpClient)
            http.cookieHeader = buildGadgetsMuseCookieHeader(sess)
            val h = LinkedHashMap<String, String>()
            h["User-Agent"] = sess.userAgent
            h["Accept"] = GADGETS_V2_NAV_ACCEPT
            h["Accept-Encoding"] = "gzip, deflate"
            h["sec-ch-ua"] = sess.secChUa
            h["sec-ch-ua-mobile"] = "?1"
            h["sec-ch-ua-platform"] = "\"Android\""
            h["upgrade-insecure-requests"] = "1"
            h["dnt"] = "1"
            h["x-requested-with"] = "mark.via.gp"
            h["sec-fetch-site"] = "none"
            h["sec-fetch-mode"] = "navigate"
            h["sec-fetch-user"] = "?1"
            h["sec-fetch-dest"] = "document"
            h["accept-language"] = "en-US,en;q=0.9"
            h["priority"] = "u=0, i"

            val r = http.get(loginUrl, h)
            applyGadgetsMuseCookies(sess, r.headers, loginUrl)
            MuseStepResult(r.code in 200..399, "HTTP ${r.code}", r.body)
        } catch (e: Exception) {
            MuseStepResult(false, (e.message ?: "warm-login error").take(150))
        }
    }

    fun gadgetsMuseBootstrap(
        sess: GadgetsMuseSession,
        httpClient: OkHttpClient? = null
    ): MuseStepResult {
        return try {
            if (sess.sharedCookieJar == null) {
                sess.cookies.clear()
                sess.cookies.putAll(sess.baseCookieMap)
            }
            if (!sess.preserveWaterfallOnBootstrap) {
                sess.waterfallId = newUuid()
            }

            val http = MetaHttpUtil(httpClient)
            http.cookieHeader = buildGadgetsMuseCookieHeader(sess)
            val h = LinkedHashMap<String, String>()
            h["User-Agent"] = sess.userAgent
            h["Accept-Encoding"] = "gzip, deflate"
            h["pragma"] = "no-cache"
            h["cache-control"] = "no-cache"
            h["X-Hatch-Waterfall-Id"] = sess.waterfallId
            h["sec-ch-ua-platform"] = "\"Android\""
            h["sec-ch-ua"] = sess.secChUa
            h["sec-ch-ua-mobile"] = "?1"
            if (sess.sendDnt) {
                h["dnt"] = "1"
            }
            h["origin"] = GADGETS_MUSE_BASE
            h["x-requested-with"] = "mark.via.gp"
            h["sec-fetch-site"] = "same-origin"
            h["sec-fetch-mode"] = "cors"
            h["sec-fetch-dest"] = "empty"
            h["referer"] = GADGETS_MUSE_REFERER
            h["accept-language"] = "en-US,en;q=0.9"
            h["priority"] = "u=1, i"

            val r = http.get(GADGETS_MUSE_BOOTSTRAP_URL, h)
            applyGadgetsMuseCookies(sess, r.headers, GADGETS_MUSE_BOOTSTRAP_URL)
            if (r.code >= 400) {
                val hasWebViewFallback = sess.csrf.isNotEmpty() &&
                    (sess.initialCookieMap.containsKey("hatch_native_auth_state") ||
                        sess.initialCookieMap.containsKey("hatch_native_auth_temp"))
                if (hasWebViewFallback && (r.code == 404 || r.code == 405)) {
                    if (sess.sharedCookieJar != null) {
                        GADGETS_MUSE_BASE.toHttpUrlOrNull()?.let { baseHttp ->
                            sess.sharedCookieJar.seedCookies(baseHttp, sess.initialCookieMap)
                            syncGadgetsSessionFromJar(sess, GADGETS_MUSE_BASE)
                        }
                    } else {
                        sess.cookies.clear()
                        sess.cookies.putAll(sess.initialCookieMap)
                    }
                    if (sess.attemptId.isEmpty()) sess.attemptId = newUuid()
                    return MuseStepResult(true, "OK", "")
                }
                return MuseStepResult(false, formatMuseHttpError(r.code, r.body), r.body)
            }
            val parsed = safeParseJson(r.body)
                ?: return MuseStepResult(false, "Bootstrap Invalid JSON", r.body)
            val attemptId = parsed.optString("attempt_id", "").trim()
            val csrfToken = parsed.optString("csrf_token", "").trim()
            if (attemptId.isEmpty() || csrfToken.isEmpty()) {
                return MuseStepResult(false, "Missing attempt_id or csrf_token", r.body)
            }
            sess.attemptId = attemptId
            sess.csrf = csrfToken
            val tosVer = parsed.optJSONObject("tos")?.optString("content_version", "")?.trim().orEmpty()
            if (tosVer.isNotEmpty()) {
                sess.tosContentVersion = tosVer
            }
            MuseStepResult(true, "OK", r.body)
        } catch (e: Exception) {
            MuseStepResult(false, (e.message ?: "bootstrap error").take(200))
        }
    }

    fun gadgetsMuseSendOtp(
        sess: GadgetsMuseSession,
        email: String,
        region: String = "US",
        httpClient: OkHttpClient? = null
    ): MuseStepResult {
        if (MetaCreateRateGuard.isQuotaReached()) {
            MetaCreateRateGuard.simulateNetworkDelay()
            return MuseStepResult(false, MetaCreateRateGuard.authenticDeniedMessage())
        }
        return try {
            if (sess.attemptId.isEmpty() || sess.csrf.isEmpty()) {
                val boot = gadgetsMuseBootstrap(sess, httpClient)
                if (!boot.ok) return boot
            }

            fun doSend(): MetaHttpUtil.Response {
                val http = MetaHttpUtil(httpClient)
                http.cookieHeader = buildGadgetsMuseCookieHeader(sess)
                val payload = JSONObject().apply {
                    put("contact_point", email)
                    put("region", region)
                    put("return_to", "/")
                }.toString()
                return http.post(GADGETS_MUSE_SEND_OTP_URL, buildGadgetsMuseHeaders(sess), payload)
            }

            var r = doSend()
            applyGadgetsMuseCookies(sess, r.headers, GADGETS_MUSE_SEND_OTP_URL)
            if (r.code == 409) {
                val boot = gadgetsMuseBootstrap(sess, httpClient)
                if (boot.ok) {
                    r = doSend()
                    applyGadgetsMuseCookies(sess, r.headers, GADGETS_MUSE_SEND_OTP_URL)
                }
            }
            if (r.code >= 400) {
                return MuseStepResult(false, formatMuseHttpError(r.code, r.body), r.body)
            }
            val parsed = safeParseJson(r.body)
            if (parsed != null) {
                val state = parsed.optString("registration_state", "")
                if (state == "otp_sent") {
                    return MuseStepResult(true, "otp_sent", r.body)
                }
                val err = parsed.optString("error").ifEmpty {
                    parsed.optString("message").ifEmpty { parsed.optString("detail") }
                }
                if (err.isNotEmpty() && !err.equals("null", ignoreCase = true)) {
                    return MuseStepResult(false, err.take(200), r.body)
                }
            }
            MuseStepResult(true, "OK", r.body)
        } catch (e: Exception) {
            MuseStepResult(false, (e.message ?: "send-otp error").take(200))
        }
    }

    fun gadgetsMuseConfirmOtp(
        sess: GadgetsMuseSession,
        rawCode: String,
        httpClient: OkHttpClient? = null
    ): MuseStepResult {
        val code = rawCode.replace(Regex("\\D"), "")
        if (code.length < 4) return MuseStepResult(false, "Invalid OTP code")
        return try {
            val http = MetaHttpUtil(httpClient)
            http.cookieHeader = buildGadgetsMuseCookieHeader(sess)
            val payload = JSONObject().apply {
                put("otp_code", code)
                put("return_to", "/")
            }.toString()
            val r = http.post(GADGETS_MUSE_CONFIRM_OTP_URL, buildGadgetsMuseHeaders(sess), payload)
            applyGadgetsMuseCookies(sess, r.headers, GADGETS_MUSE_CONFIRM_OTP_URL)
            if (r.code < 400) {
                val parsed = safeParseJson(r.body)
                val err = parsed?.optString("error").orEmpty().ifEmpty {
                    parsed?.optString("message").orEmpty()
                }
                if (err.isNotEmpty() && !err.equals("null", ignoreCase = true)) {
                    return MuseStepResult(false, err.take(200), r.body)
                }
                if (parsed != null) {
                    val tosVer = parsed.optJSONObject("tos")?.optString("content_version", "")?.trim().orEmpty()
                    if (tosVer.isNotEmpty()) {
                        sess.tosContentVersion = tosVer
                    }
                    if (parsed.has("requires_name")) {
                        sess.requiresName = parsed.optBoolean("requires_name", true)
                    }
                }
                MuseStepResult(true, "OK", r.body)
            } else {
                MuseStepResult(false, formatMuseHttpError(r.code, r.body), r.body)
            }
        } catch (e: Exception) {
            MuseStepResult(false, (e.message ?: "confirm-otp error").take(200))
        }
    }

    fun gadgetsMuseRegisterCompletion(
        sess: GadgetsMuseSession,
        firstName: String = "Arafat",
        lastName: String = "Bhai",
        dob: String = "2004-11-29",
        httpClient: OkHttpClient? = null
    ): MuseStepResult {
        if (!MetaCreateRateGuard.tryAcquireCreateSlot()) {
            MetaCreateRateGuard.simulateNetworkDelay()
            return MuseStepResult(false, MetaCreateRateGuard.authenticDeniedMessage())
        }
        var slotCommitted = false
        return try {
            fun executeOnce(): MetaHttpUtil.Response {
                synchronized(museRegisterLock) {
                    val now = System.currentTimeMillis()
                    val waitMs = 650L - (now - lastMuseRegisterAtMs)
                    if (waitMs > 0L) {
                        try {
                            Thread.sleep(waitMs)
                        } catch (_: InterruptedException) {
                        }
                    }
                    val http = MetaHttpUtil(httpClient)
                    http.cookieHeader = buildGadgetsMuseCookieHeader(sess)
                    val payload = JSONObject().apply {
                        put("date_of_birth", dob)
                        put("tos_content_version", sess.tosContentVersion)
                        if (sess.requiresName) {
                            put("first_name", firstName)
                            put("last_name", lastName)
                        }
                        put("return_to", "/")
                    }.toString()
                    val resp = http.post(GADGETS_MUSE_REGISTER_URL, buildGadgetsMuseHeaders(sess), payload)
                    lastMuseRegisterAtMs = System.currentTimeMillis()
                    return resp
                }
            }

            var r = executeOnce()
            applyGadgetsMuseCookies(sess, r.headers, GADGETS_MUSE_REGISTER_URL)
            if (r.code == 403 || r.code == 400) {
                val parsedErr = safeParseJson(r.body)
                if (parsedErr?.optString("type") == "tosContentVersionMismatch") {
                    val newVer = parsedErr.optJSONObject("tos")?.optString("content_version", "")?.trim()
                        ?: parsedErr.optString("tos_content_version", "").trim()
                    if (!newVer.isNullOrEmpty() && newVer != sess.tosContentVersion) {
                        sess.tosContentVersion = newVer
                        r = executeOnce()
                        applyGadgetsMuseCookies(sess, r.headers, GADGETS_MUSE_REGISTER_URL)
                    }
                }
            }
            if (r.code < 400) {
                val parsed = safeParseJson(r.body)
                val err = parsed?.optString("error").orEmpty().ifEmpty {
                    parsed?.optString("message").orEmpty()
                }
                if (err.isNotEmpty() && !err.equals("null", ignoreCase = true)) {
                    return MuseStepResult(false, err.take(200), r.body)
                }
                MetaCreateRateGuard.commitCreateSlot()
                slotCommitted = true
                MuseStepResult(true, "OK", r.body)
            } else {
                MuseStepResult(false, formatMuseHttpError(r.code, r.body), r.body)
            }
        } catch (e: Exception) {
            MuseStepResult(false, (e.message ?: "register-completion error").take(200))
        } finally {
            if (!slotCommitted) {
                MetaCreateRateGuard.releaseCreateSlot()
            }
        }
    }

    // =====================================================
    // ✦ META PASSWORD RESET SESSION (museReset.py)
    // =====================================================
    class MetaResetSession(
        private val customClient: OkHttpClient? = null,
        initialCookies: Map<String, String> = emptyMap(),
        initialWaterfall: String? = null,
        private val customUserAgent: String? = null,
        private val customSecChUa: String? = null,
        private val sharedCookieJar: CookieJar? = null,
        private val navAcceptHeader: String? = null,
        private val includeViaCurlHeaders: Boolean = false
    ) {
        var cookieStr: String = ""
        var lsd: String = ""
        var rev: String = "1049721894"
        var hsi: String = ""
        var jazoest: String = ""
        val waterfall: String = initialWaterfall?.takeIf { it.isNotBlank() } ?: newUuid()
        private val sessionQplJoinId: String = "f" + randHex(15)
        private val sessionS: String = "${randHex(6)}:mlpqfp:ut5t6a"
        var encryptedCp: String = ""
        var accountId: String = ""
        var encryptedAccountId: String = ""
        var otp: String = ""

        private val jarCookies = LinkedHashMap<String, String>()

        init {
            if (initialCookies.isNotEmpty()) {
                synchronized(jarCookies) {
                    for ((k, v) in initialCookies) {
                        val ck = k.trim()
                        val cv = v.trim()
                        if (ck.isNotEmpty() && cv.isNotEmpty() && !cv.equals("deleted", ignoreCase = true)) {
                            jarCookies[ck] = cv
                        }
                    }
                    cookieStr = jarCookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
                }
            }
        }

        private val sessionClient: OkHttpClient by lazy {
            if (customClient != null && sharedCookieJar != null) {
                customClient
            } else {
                (customClient ?: MetaHttpUtil.client).newBuilder()
                    .cookieJar(sharedCookieJar ?: object : CookieJar {
                        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                            synchronized(jarCookies) {
                                for (c in cookies) {
                                    if (c.value.isNotEmpty() && !c.value.equals("deleted", ignoreCase = true)) {
                                        jarCookies[c.name] = c.value
                                    }
                                }
                                cookieStr = MetaHttpUtil.mergeCookies(cookieStr, jarCookies)
                            }
                        }

                        override fun loadForRequest(url: HttpUrl): List<Cookie> {
                            val host = url.host
                            return synchronized(jarCookies) {
                                jarCookies.entries.mapNotNull { (k, v) ->
                                    if (k.isNotEmpty() && v.isNotEmpty()) {
                                        Cookie.Builder()
                                            .name(k)
                                            .value(v)
                                            .domain(host)
                                            .path("/")
                                            .build()
                                    } else null
                                }
                            }
                        }
                    })
                    .build()
            }
        }

        private fun extractLsd(html: String): String? {
            val patterns = listOf(
                Regex("\"LSD\",\\[],\\{\"token\":\"([^\"]+)\"\\}"),
                Regex("name=\"lsd\"\\s+value=\"([^\"]+)\""),
                Regex("\"lsd\"\\s*:\\s*\"([^\"]+)\"")
            )
            for (pat in patterns) {
                pat.find(html)?.groupValues?.getOrNull(1)?.let { if (it.isNotEmpty()) return it }
            }
            return null
        }

        private fun calcJazoest(lsdToken: String): String {
            var sum = 0
            for (ch in lsdToken) sum += ch.code
            return "2$sum"
        }

        private fun extractRev(html: String): String {
            val patterns = listOf(
                Regex("\"__spin_r\":(\\d+)"),
                Regex("\"server_revision\":(\\d+)")
            )
            for (pat in patterns) {
                pat.find(html)?.groupValues?.getOrNull(1)?.let { if (it.isNotEmpty()) return it }
            }
            return "1049721894"
        }

        private fun extractHsi(html: String): String {
            val patterns = listOf(
                Regex("\"hsi\":\"(\\d+)\""),
                Regex("\"__hsi\":\"(\\d+)\"")
            )
            for (pat in patterns) {
                pat.find(html)?.groupValues?.getOrNull(1)?.let { if (it.isNotEmpty()) return it }
            }
            val randPart = (100000000000000000L + ((secureRng.nextLong() and Long.MAX_VALUE) % 899999999999999999L))
            return "7$randPart"
        }

        private fun executeRequest(
            method: String,
            url: String,
            headers: Map<String, String>,
            formBody: String? = null
        ): Pair<Int, String> {
            val b = Request.Builder().url(url)
            for ((k, v) in headers) b.header(k, v)
            if (sharedCookieJar == null && cookieStr.isNotEmpty()) {
                b.header("Cookie", cookieStr)
            }
            if (method == "POST") {
                val reqBody = (formBody ?: "").toRequestBody("application/x-www-form-urlencoded".toMediaTypeOrNull())
                b.post(reqBody)
            } else {
                b.get()
            }
            sessionClient.newCall(b.build()).execute().use { resp ->
                val rawBytes = resp.body?.bytes() ?: ByteArray(0)
                val enc = resp.header("Content-Encoding")?.lowercase(Locale.US) ?: ""
                val decoded = when {
                    enc.contains("gzip") && rawBytes.isNotEmpty() -> {
                        try {
                            GZIPInputStream(ByteArrayInputStream(rawBytes)).use { it.readBytes() }
                        } catch (_: Exception) {
                            rawBytes
                        }
                    }
                    enc.contains("deflate") && rawBytes.isNotEmpty() -> {
                        try {
                            InflaterInputStream(ByteArrayInputStream(rawBytes)).use { it.readBytes() }
                        } catch (_: Exception) {
                            rawBytes
                        }
                    }
                    else -> rawBytes
                }
                if (sharedCookieJar == null) {
                    val newCk = MetaHttpUtil.collectCookies(resp.headers.toMultimap())
                        .filterValues { it.isNotEmpty() && !it.equals("deleted", ignoreCase = true) }
                    if (newCk.isNotEmpty()) {
                        cookieStr = MetaHttpUtil.mergeCookies(cookieStr, newCk)
                    }
                }
                return resp.code to String(decoded, StandardCharsets.UTF_8)
            }
        }

        fun init() {
            val ua = customUserAgent?.takeIf { it.isNotBlank() } ?: META_RESET_UA
            val secChUa = customSecChUa?.takeIf { it.isNotBlank() }
                ?: "\"Android WebView\";v=\"153\", \"Not_A Brand\";v=\"8\", \"Chromium\";v=\"153\""
            val headers = LinkedHashMap<String, String>()
            headers["User-Agent"] = ua
            headers["Accept"] = navAcceptHeader?.takeIf { it.isNotBlank() }
                ?: "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
            headers["Accept-Encoding"] = "gzip, deflate"
            headers["sec-ch-ua"] = secChUa
            headers["sec-ch-ua-mobile"] = "?1"
            headers["sec-ch-ua-platform"] = "\"Android\""
            headers["upgrade-insecure-requests"] = "1"
            if (includeViaCurlHeaders) {
                headers["dnt"] = "1"
                headers["x-requested-with"] = "mark.via.gp"
                headers["sec-fetch-site"] = "none"
                headers["sec-fetch-mode"] = "navigate"
                headers["sec-fetch-user"] = "?1"
                headers["sec-fetch-dest"] = "document"
                headers["accept-language"] = "en-US,en;q=0.9"
                headers["priority"] = "u=0, i"
            } else {
                headers["sec-ch-prefers-color-scheme"] = "light"
                headers["sec-fetch-site"] = "same-origin"
                headers["sec-fetch-mode"] = "navigate"
                headers["sec-fetch-dest"] = "document"
                headers["accept-language"] = "en-US,en;q=0.9"
            }

            val (_, body) = executeRequest("GET", META_FORGOT_PAGE, headers, null)
            val foundLsd = extractLsd(body)
            lsd = if (!foundLsd.isNullOrEmpty()) foundLsd else randAlnum(28)
            jazoest = calcJazoest(lsd)
            rev = extractRev(body)
            hsi = extractHsi(body)
        }

        private fun baseForm(reqTag: String = "1"): LinkedHashMap<String, String> {
            val nowSec = System.currentTimeMillis() / 1000.0
            val map = LinkedHashMap<String, String>()
            map["qpl_join_id"] = sessionQplJoinId
            map["caa_event_flow"] = "account_recovery"
            map["csi"] = ""
            map["event_client_time"] = String.format(Locale.US, "%.3f", nowSec)
            map["waterfall_id"] = waterfall
            map["__user"] = "0"
            map["__a"] = "1"
            map["__req"] = reqTag
            map["__hs"] = "20734.HYP:comet_plat_default_pkg.2.1...0"
            map["dpr"] = "2"
            map["__ccg"] = "EXCELLENT"
            map["__rev"] = rev
            map["__s"] = sessionS
            map["__hsi"] = hsi
            map["__dyn"] = "7xe6E5q5U5ObwKBAg5S1Dxu13w8CewSwMwNw9G2S0lW4o0B-q1ew2io2awpUO0n24o5-0Bo7O2l0Fwqo31w9O0H8-U2zxe2GewbS361qw8Xwn82Lw6OyES1Tw8W0Lo6-1FwCwe-1Iwqo5u1qwUw8S1Tw4-w3C8doW"
            map["__csr"] = "hYbi8z5hlhYlaTlXuJqJv9ikBbuZuKDQaHLPLRZd4EGPlp-BRAWbpdHVSfXC_h8OaJeOkXF5gB997_QpVKFkhypp9Al2AalyqVEoajXDhFEKjxei4VA7EJ1q2a5EB1PBhGwm8jxqcAG4EvG5Eeo4iE4-0zo2Qxe5E2mwIwmU2Zws8564Utzo1q8gwxwiU3owa60C86y363eu0um0pm1gw6hwc-0b4w0Fwxu014Yw0jf80P60a7w2E801-oGo1AWGE0YK0iG0hC0ajw18OU0atU_g041a0b3G05XobC0bHg"
            map["__hsdp"] = "gbWf44su2iKdUhwUx22-0N81zU0Z208Mg2Pw91N0022cw7kw0rbE0c9818U0X-05-E0ryw1Jm0jq03oe4o1qQ1MUW"
            map["__hblp"] = "01F208yw2eo0zi02Fi1-w0AHw29UbE0v9w7kw2yE0vXCws80pqwfa062E0Jq02Sq0Lo1Eo0PGq0fGw7AwkE0_m0O808Qo1dE1ro0msw1EG0mJ1O"
            map["__sjsp"] = "gbWf44iNE9aUTx619wLwci0o-0fgw2c40IU2gsg"
            map["__comet_req"] = "1"
            map["lsd"] = lsd
            map["jazoest"] = jazoest
            map["__spin_r"] = rev
            map["__spin_b"] = "trunk"
            map["__spin_t"] = (System.currentTimeMillis() / 1000L).toString()
            map["__jssesw"] = "1"
            return map
        }

        private fun post(url: String, reqTag: String, extraData: Map<String, String>): Pair<Int, String> {
            val data = baseForm(reqTag)
            data.putAll(extraData)
            val ua = customUserAgent?.takeIf { it.isNotBlank() } ?: META_RESET_UA
            val secChUa = customSecChUa?.takeIf { it.isNotBlank() }
                ?: "\"Android WebView\";v=\"153\", \"Not_A Brand\";v=\"8\", \"Chromium\";v=\"153\""
            val headers = LinkedHashMap<String, String>()
            headers["User-Agent"] = ua
            headers["Accept-Encoding"] = "gzip, deflate"
            headers["Content-Type"] = "application/x-www-form-urlencoded"
            headers["sec-ch-ua-platform"] = "\"Android\""
            headers["sec-ch-ua"] = secChUa
            headers["sec-ch-ua-mobile"] = "?1"
            headers["x-asbd-id"] = "359341"
            headers["x-fb-lsd"] = lsd
            if (includeViaCurlHeaders) {
                headers["dnt"] = "1"
            }
            headers["sec-ch-prefers-color-scheme"] = "light"
            headers["origin"] = META_HOME
            headers["x-requested-with"] = "mark.via.gp"
            headers["sec-fetch-site"] = "same-origin"
            headers["sec-fetch-mode"] = "cors"
            headers["sec-fetch-dest"] = "empty"
            headers["referer"] = META_FORGOT_PAGE
            headers["accept-language"] = "en-US,en;q=0.9"
            headers["priority"] = "u=1, i"
            return executeRequest("POST", url, headers, MetaHttpUtil.encodeForm(data))
        }

        fun step1HandleForgot(email: String): MuseStepResult {
            return try {
                init()
                val (status, body) = post(META_HANDLE_FORGOT, "8", mapOf("contact_point" to email))
                val parsed = safeParseJson(body)
                    ?: return MuseStepResult(false, "Invalid JSON (HTTP $status)")
                val payload = parsed.optJSONObject("payload")
                val initiate = payload?.optJSONObject("initiate_view_data")
                val allCps = initiate?.optJSONArray("all_cps")
                if (allCps == null || allCps.length() == 0) {
                    val err = parsed.optString("errorDescription").ifEmpty {
                        parsed.optString("error").ifEmpty {
                            payload?.optString("error").orEmpty().ifEmpty { "Account not found" }
                        }
                    }
                    return MuseStepResult(false, err.take(150))
                }
                val cp0 = allCps.optJSONObject(0)
                val encCp = cp0?.optString("encrypted_cp", "").orEmpty()
                if (encCp.isEmpty()) {
                    return MuseStepResult(false, "No encrypted_cp")
                }
                encryptedCp = encCp
                MuseStepResult(true, "Account found", encCp)
            } catch (e: Exception) {
                MuseStepResult(false, (e.message ?: "step1 error").take(150))
            }
        }

        fun step2SendNonce(): MuseStepResult {
            if (encryptedCp.isEmpty()) return MuseStepResult(false, "No encrypted_cp")
            return try {
                val (status, body) = post(
                    META_SEND_NONCE,
                    "h",
                    mapOf(
                        "contact_point" to encryptedCp,
                        "is_contact_point_encrypted" to "true"
                    )
                )
                if (status == 200) {
                    val parsed = safeParseJson(body)
                    if (parsed != null) {
                        val topErr = if (parsed.has("error") && !parsed.isNull("error")) {
                            parsed.optString("errorDescription").ifEmpty { parsed.optString("error") }
                        } else ""
                        val payloadErr = parsed.optJSONObject("payload")?.let { p ->
                            if (p.has("error") && !p.isNull("error")) p.optString("error") else ""
                        }.orEmpty()
                        val err = topErr.ifEmpty { payloadErr }.trim()
                        if (err.isNotEmpty() && !err.equals("null", ignoreCase = true)) {
                            return MuseStepResult(false, err.take(150), body)
                        }
                    }
                    MuseStepResult(true, "OTP sent", body)
                } else {
                    MuseStepResult(false, "HTTP $status: ${body.take(150)}", body)
                }
            } catch (e: Exception) {
                MuseStepResult(false, (e.message ?: "step2 error").take(150))
            }
        }

        fun step3ValidateNonce(rawOtp: String): MuseStepResult {
            if (encryptedCp.isEmpty()) return MuseStepResult(false, "No encrypted_cp")
            val cleanOtp = rawOtp.trim().replace(Regex("[^A-Za-z0-9]"), "")
            if (cleanOtp.length < 4) return MuseStepResult(false, "Invalid OTP")
            return try {
                val (status, body) = post(
                    META_VALIDATE_NONCE,
                    "p",
                    mapOf(
                        "contact_point" to encryptedCp,
                        "is_contact_point_encrypted" to "true",
                        "nonce" to cleanOtp
                    )
                )
                val parsed = safeParseJson(body)
                    ?: return MuseStepResult(false, "Invalid JSON (HTTP $status)")
                val payload = parsed.optJSONObject("payload")
                val accId = payload?.optString("account_id", "").orEmpty()
                val selectorData = payload?.optJSONArray("account_selector_data")
                val encAccId = selectorData?.optJSONObject(0)?.optString("encrypted_account_id", "").orEmpty()
                if (accId.isEmpty() || encAccId.isEmpty()) {
                    val err = parsed.optString("errorDescription").ifEmpty {
                        parsed.optString("error").ifEmpty {
                            payload?.optString("error").orEmpty().ifEmpty { "OTP incorrect" }
                        }
                    }
                    return MuseStepResult(false, err.take(150))
                }
                accountId = accId
                encryptedAccountId = encAccId
                otp = cleanOtp
                MuseStepResult(true, accId, body)
            } catch (e: Exception) {
                MuseStepResult(false, (e.message ?: "step3 error").take(150))
            }
        }

        fun step4UpdatePassword(newPwd: String): MuseStepResult {
            if (encryptedCp.isEmpty() || encryptedAccountId.isEmpty() || otp.isEmpty()) {
                return MuseStepResult(false, "Missing required fields")
            }
            return try {
                val ts = System.currentTimeMillis() / 1000L
                val encodedPassword = "#PWD_BROWSER:0:$ts:$newPwd"
                val (status, body) = post(
                    META_UPDATE_PASSWORD,
                    "w",
                    mapOf(
                        "contact_point" to encryptedCp,
                        "csi" to "",
                        "encrypted_account_id" to encryptedAccountId,
                        "is_contact_point_encrypted" to "true",
                        "is_parental_consent_flow" to "false",
                        "native_sso_etoken" to "",
                        "new_password" to encodedPassword,
                        "nonce" to otp,
                        "stay_logged_in" to "true"
                    )
                )
                val parsed = safeParseJson(body)
                    ?: return MuseStepResult(false, "Invalid JSON (HTTP $status)")
                if (parsed.has("error") && !parsed.isNull("error") && parsed.optString("error").isNotEmpty()) {
                    val errDesc = parsed.optString("errorDescription").ifEmpty { parsed.optString("error") }
                    return MuseStepResult(false, errDesc.take(150))
                }
                val payload = parsed.optJSONObject("payload")
                if (payload != null && payload.has("error") && !payload.isNull("error") && payload.optString("error").isNotEmpty()) {
                    return MuseStepResult(false, payload.optString("error").take(150))
                }
                if (status == 200) {
                    MuseStepResult(true, "Password changed", body)
                } else {
                    MuseStepResult(false, "HTTP $status: ${body.take(150)}", body)
                }
            } catch (e: Exception) {
                MuseStepResult(false, (e.message ?: "step4 error").take(150))
            }
        }
    }

    private fun getMuseHeaders(csrf: String, cookie: String): Map<String, String> {
        val h = LinkedHashMap<String, String>()
        h["User-Agent"] = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.5 Mobile/15E148 Safari/604.1"
        h["Accept-Encoding"] = "gzip, deflate"
        h["Content-Type"] = "application/json"
        h["x-hatch-waterfall-id"] = newUuid()
        h["x-hatch-csrf-token"] = csrf
        h["sec-ch-ua-platform"] = "\"iOS\""
        h["sec-ch-ua"] = "\"Not_A Brand\";v=\"8\", \"Chromium\";v=\"153\""
        h["x-hatch-caa-reg-entry-point"] = "login_home"
        h["sec-ch-ua-mobile"] = "?1"
        h["sec-ch-prefers-color-scheme"] = "light"
        h["origin"] = SecureApiVault.museHomeUrl()
        h["x-requested-with"] = "mark.via.gp"
        h["sec-fetch-site"] = "same-origin"
        h["sec-fetch-mode"] = "cors"
        h["sec-fetch-dest"] = "empty"
        h["referer"] = SecureApiVault.museReferer()
        h["accept-language"] = "en-US,en;q=0.9,my-MM;q=0.8,my;q=0.7,fr-FR;q=0.6,fr;q=0.5"
        h["priority"] = "u=1, i"
        if (cookie.isNotEmpty()) {
            h["Cookie"] = cookie
        }
        return h
    }

    fun museSendOtp(
        email: String,
        region: String,
        cookie: String,
        csrf: String,
        outSessionCookie: Array<String>
    ): String {
        return try {
            val http = MetaHttpUtil()
            val h = getMuseHeaders(csrf, cookie)
            val json = JSONObject().apply {
                put("contact_point", email)
                put("region", region)
            }.toString()
            val r = http.post(SecureApiVault.museSendOtpUrl(), h, json)

            val newCk = MetaHttpUtil.collectCookies(r.headers)
            outSessionCookie[0] = MetaHttpUtil.mergeCookies(cookie, newCk)

            if (r.code in 200..299) {
                "OK"
            } else {
                val errBody = if (r.body.length > 100) r.body.substring(0, 100) else r.body
                "HTTP ${r.code} | $errBody"
            }
        } catch (e: Exception) {
            e.message ?: "Error"
        }
    }

    fun museConfirmOtp(
        otp: String,
        email: String,
        cookie: String,
        csrf: String,
        outSessionCookie: Array<String>? = null
    ): String {
        return try {
            val http = MetaHttpUtil()
            val h = getMuseHeaders(csrf, cookie)
            val json = JSONObject().apply {
                put("otp_code", otp)
                put("contact_point", email)
            }.toString()
            val r = http.post(SecureApiVault.museConfirmOtpUrl(), h, json)

            val newCk = MetaHttpUtil.collectCookies(r.headers)
                .filterValues { it.isNotEmpty() && !it.equals("deleted", ignoreCase = true) }
            if (outSessionCookie != null && outSessionCookie.isNotEmpty()) {
                outSessionCookie[0] = MetaHttpUtil.mergeCookies(cookie, newCk)
            }

            if (r.code in 200..299) {
                "OK"
            } else {
                val errBody = if (r.body.length > 100) r.body.substring(0, 100) else r.body
                "HTTP ${r.code} | $errBody"
            }
        } catch (e: Exception) {
            e.message ?: "Error"
        }
    }

    data class HotmailCredentials(
        val email: String,
        val pass: String,
        val refreshToken: String,
        val clientId: String
    )

    data class DongvanOtpResult(
        val ok: Boolean,
        val loginOtp: String = "",
        val allLoginOtps: List<String> = emptyList(),
        val ignoredConfirmCodes: List<String> = emptyList(),
        val totalMessages: Int = 0,
        val error: String = "",
        val checkpointDetected: Boolean = false
    )

    fun parseHotmailLine(raw: String): HotmailCredentials? {
        val cleaned = raw.trim()
        if (!cleaned.contains("|")) return null
        val parts = cleaned.split("|").map { it.trim() }
        if (parts.size < 4) return null
        val email = parts[0]
        val pass = parts[1]
        val refreshToken = parts[2]
        val clientId = parts[3]
        if (!email.contains("@") || !email.contains(".") || refreshToken.isEmpty() || clientId.isEmpty()) {
            return null
        }
        return HotmailCredentials(email, pass, refreshToken, clientId)
    }

    private fun stripHtmlToText(html: String): String {
        if (html.isEmpty()) return ""
        return html
            .replace(Regex("(?is)<head[^>]*>.*?</head>"), " ")
            .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
            .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&#039;", "'", ignoreCase = true)
            .replace("&#064;", "@", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun extractDigitsFromLoginEmail(codeField: String, subject: String, plainText: String): String {
        val cleanCode = codeField.trim()
        if (cleanCode.matches(Regex("^\\d{4,8}$"))) return cleanCode

        Regex("(?i)use\\s+code\\s+(\\d{4,8})\\s+to\\s+log\\s+in").find(subject)?.let {
            return it.groupValues[1]
        }
        Regex("(?i)(?:login\\s+code|code)\\s*[:\\s]*(\\d{4,8})").find(subject)?.let {
            return it.groupValues[1]
        }
        Regex("\\b(\\d{6})\\b").find(subject)?.let {
            return it.groupValues[1]
        }

        Regex("(?i)login\\s+code\\s*[:\\s]*(\\d{4,8})").find(plainText)?.let {
            return it.groupValues[1]
        }
        Regex("(?i)log\\s+in\\s+to\\s+your\\s+meta\\s+account\\s+by\\s+entering\\s+the\\s+following\\s+code[^\\d]{0,80}(\\d{4,8})").find(plainText)?.let {
            return it.groupValues[1]
        }
        Regex("\\b(\\d{6})\\b").find(plainText)?.let {
            return it.groupValues[1]
        }
        return ""
    }

    fun fetchMetaLoginOtpFromHotmail(
        creds: HotmailCredentials,
        excludeCodes: Set<String> = emptySet()
    ): DongvanOtpResult {
        return try {
            val http = MetaHttpUtil()
            val h = LinkedHashMap<String, String>()
            h["User-Agent"] = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Mobile Safari/537.36"
            h["Accept-Encoding"] = "gzip, deflate"
            h["Content-Type"] = "application/json"
            h["sec-ch-ua-platform"] = "\"Android\""
            h["sec-ch-ua"] = "\"Not-A.Brand\";v=\"99\", \"Android WebView\";v=\"157\", \"Chromium\";v=\"157\""
            h["sec-ch-ua-mobile"] = "?1"
            h["origin"] = SecureApiVault.dongvanOrigin()
            h["x-requested-with"] = "mark.via.gp"
            h["sec-fetch-site"] = "same-site"
            h["sec-fetch-mode"] = "cors"
            h["sec-fetch-dest"] = "empty"
            h["referer"] = SecureApiVault.dongvanReferer()
            h["accept-language"] = "en-US,en;q=0.9"
            h["priority"] = "u=1, i"

            val body = JSONObject().apply {
                put("email", creds.email)
                put("pass", creds.pass)
                put("refresh_token", creds.refreshToken)
                put("client_id", creds.clientId)
            }.toString()

            val r = http.post(SecureApiVault.dongvanOauth2Url(), h, body)
            if (r.code !in 200..299 || r.body.isBlank()) {
                return DongvanOtpResult(ok = false, error = "HTTP ${r.code}")
            }

            val root = JSONObject(r.body)
            val statusOk = root.optBoolean("status", false)
            if (!statusOk) {
                val msg = root.optString("content", root.optString("message", "API status false"))
                return DongvanOtpResult(ok = false, error = msg)
            }

            val messages = root.optJSONArray("messages")
            val total = messages?.length() ?: 0
            val loginOtps = mutableListOf<String>()
            val ignoredConfirm = mutableListOf<String>()

            if (messages != null) {
                for (i in 0 until messages.length()) {
                    val item = messages.optJSONObject(i) ?: continue
                    val from = item.optString("from", "").lowercase(Locale.US)
                    val subject = item.optString("subject", "")
                    val codeField = item.optString("code", "")
                    val rawMsg = item.optString("message", "")
                    val plain = stripHtmlToText(rawMsg)
                    val subjLow = subject.lowercase(Locale.US)
                    val plainLow = plain.lowercase(Locale.US)

                    val isFromMeta = from.contains("meta.com") || from.contains("facebook") ||
                        subjLow.contains("meta") || plainLow.contains("meta account")
                    if (!isFromMeta) continue

                    // Skip "Confirm your email address for your new Meta account" (Confirmation code)
                    val isConfirmEmail = subjLow.contains("confirm your email") ||
                        (plainLow.contains("confirm your email address") && !plainLow.contains("login code"))
                    if (isConfirmEmail) {
                        val confCode = Regex("\\b(\\d{6})\\b").find(plain)?.groupValues?.get(1) ?: ""
                        if (confCode.isNotEmpty()) ignoredConfirm.add(confCode)
                        continue
                    }

                    // Match specifically the Meta Login OTP email ("Use code XXXXXX to log in" / "Login code")
                    val isLoginOtpEmail =
                        (subjLow.contains("use code") && subjLow.contains("log in")) ||
                            subjLow.contains("to log in") ||
                            subjLow.contains("login code") ||
                            plainLow.contains("login code") ||
                            plainLow.contains("log in to your meta account")

                    if (!isLoginOtpEmail) continue

                    val extracted = extractDigitsFromLoginEmail(codeField, subject, plain)
                    if (extracted.isNotEmpty() && !loginOtps.contains(extracted)) {
                        loginOtps.add(extracted)
                    }
                }
            }

            val chosen = loginOtps.firstOrNull { !excludeCodes.contains(it) } ?: ""
            DongvanOtpResult(
                ok = true,
                loginOtp = chosen,
                allLoginOtps = loginOtps,
                ignoredConfirmCodes = ignoredConfirm,
                totalMessages = total
            )
        } catch (e: Exception) {
            DongvanOtpResult(ok = false, error = e.message ?: "Fetch error")
        }
    }

    // =====================================================
    // TEMP MAIL ENGINE (tempfastmail.com API)
    // =====================================================
    val TEMP_MAIL_BASE_URL: String get() = SecureApiVault.tempFastMailBase()
    val TEMP_MAIL_DOMAIN: String get() = SecureApiVault.tempFastMailDomain()
    private val TEMP_MAIL_ORIGIN get() = SecureApiVault.tempFastMailOrigin()
    private val TEMP_MAIL_REFERER get() = SecureApiVault.tempFastMailReferer()
    private const val PREFS_TEMPFASTMAIL_BOXES = "tempfastmail_boxes"

    private const val TEMP_MAIL_UA =
        "Mozilla/5.0 (Linux; Android 12; itel S665L Build/SP1A.210812.016) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/157.0.8103.50 Mobile Safari/537.36"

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
        "height", "color", "background", "center", "middle", "table", "style", "class"
    )

    data class TempMailAccount(
        val email: String,
        val token: String
    )

    data class TempMailSession(
        val cookieHeader: String = "",
        val inboxKey: String = "tempfastmail.com",
        val fetchedAtMs: Long = System.currentTimeMillis()
    ) {
        fun remainingMs(nowMs: Long = System.currentTimeMillis()): Long = 6L * 60L * 1000L
        fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean = false
    }

    data class TempMailSessionResult(
        val ok: Boolean,
        val session: TempMailSession? = null,
        val error: String = ""
    )

    private val tempMailRequestLock = Any()
    private var lastTempMailReqAtMs = 0L
    private val secureRng = SecureRandom()
    private val tempFastMailBoxes = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val tempFastMailDetailCache = java.util.concurrent.ConcurrentHashMap<String, JSONObject>()

    private fun tempMailHeaders(includeOrigin: Boolean = false): LinkedHashMap<String, String> {
        val h = LinkedHashMap<String, String>()
        h["User-Agent"] = TEMP_MAIL_UA
        h["Accept"] = "application/json, text/plain, */*"
        h["Accept-Encoding"] = "gzip, deflate"
        h["sec-ch-ua-platform"] = "\"Android\""
        h["sec-ch-ua"] = "\"Not-A.Brand\";v=\"99\", \"Android WebView\";v=\"157\", \"Chromium\";v=\"157\""
        h["sec-ch-ua-mobile"] = "?1"
        if (includeOrigin) {
            h["origin"] = TEMP_MAIL_ORIGIN
        }
        h["x-requested-with"] = "mark.via.gp"
        h["sec-fetch-site"] = "same-origin"
        h["sec-fetch-mode"] = "cors"
        h["sec-fetch-dest"] = "empty"
        h["referer"] = TEMP_MAIL_REFERER
        h["accept-language"] = "en-US,en;q=0.9"
        h["priority"] = "u=1, i"
        return h
    }

    private val tempMailHttp11Client: OkHttpClient by lazy {
        MetaHttpUtil.client.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private fun awaitTempMailSlotDirect(minGapMs: Long = 260L) {
        val waitMs = synchronized(tempMailRequestLock) {
            val now = System.currentTimeMillis()
            val nextAllowed = maxOf(now, lastTempMailReqAtMs + minGapMs)
            lastTempMailReqAtMs = nextAllowed
            (nextAllowed - now).coerceAtLeast(0L)
        }
        if (waitMs > 0L) {
            try {
                Thread.sleep(waitMs)
            } catch (_: InterruptedException) {
            }
        }
    }

    private fun saveTempFastMailBox(context: Context?, email: String, boxUuid: String) {
        val key = email.trim().lowercase(Locale.US)
        val uuid = boxUuid.trim()
        if (key.isEmpty() || uuid.isEmpty()) return
        tempFastMailBoxes[key] = uuid
        if (context != null) {
            try {
                context.getSharedPreferences(PREFS_TEMPFASTMAIL_BOXES, Context.MODE_PRIVATE)
                    .edit()
                    .putString(key, uuid)
                    .apply()
            } catch (_: Exception) {
            }
        }
    }

    fun registerTempFastMailBox(context: Context?, email: String, boxUuid: String) {
        saveTempFastMailBox(context, email, boxUuid)
    }

    private fun resolveTempFastMailBoxUuid(context: Context?, email: String): String {
        val key = email.trim().lowercase(Locale.US)
        if (key.isEmpty()) return ""
        val mem = tempFastMailBoxes[key]
        if (!mem.isNullOrEmpty()) {
            if (context != null) {
                try {
                    val prefs = context.getSharedPreferences(PREFS_TEMPFASTMAIL_BOXES, Context.MODE_PRIVATE)
                    if (prefs.getString(key, null) != mem) {
                        prefs.edit().putString(key, mem).apply()
                    }
                } catch (_: Exception) {
                }
            }
            return mem
        }
        if (context != null) {
            try {
                val saved = context.getSharedPreferences(PREFS_TEMPFASTMAIL_BOXES, Context.MODE_PRIVATE)
                    .getString(key, "")
                    .orEmpty()
                    .trim()
                if (saved.isNotEmpty()) {
                    tempFastMailBoxes[key] = saved
                    return saved
                }
            } catch (_: Exception) {
            }
        }
        return ""
    }

    fun getCurrentTempMailSessionIfFresh(): TempMailSession = TempMailSession()

    fun ensureFreshTempMailSession(
        context: Context,
        forceRefresh: Boolean = false,
        invalidatingInboxKey: String? = null
    ): TempMailSessionResult {
        return TempMailSessionResult(ok = true, session = TempMailSession())
    }

    fun createTempMailAccount(
        context: Context? = null,
        httpClient: OkHttpClient? = null
    ): TempMailAccount? {
        for (attempt in 1..4) {
            try {
                val clientForAttempt = when {
                    attempt == 1 -> httpClient
                    attempt == 2 && httpClient != null -> httpClient.newBuilder()
                        .protocols(listOf(Protocol.HTTP_1_1))
                        .retryOnConnectionFailure(true)
                        .build()
                    else -> tempMailHttp11Client
                }
                val acc = tryCreateTempMailOnce(context, clientForAttempt)
                if (acc != null) return acc
            } catch (_: Exception) {
            }
            if (attempt < 4) {
                try {
                    Thread.sleep(700L * attempt + secureRng.nextInt(400))
                } catch (_: InterruptedException) {
                    return null
                }
            }
        }
        return null
    }

    private fun tryCreateTempMailOnce(
        context: Context? = null,
        httpClient: OkHttpClient? = null
    ): TempMailAccount? {
        awaitTempMailSlotDirect(minGapMs = 300L)
        val http = MetaHttpUtil(httpClient)
        val r = http.post("${TEMP_MAIL_BASE_URL}/email-box", tempMailHeaders(includeOrigin = true), "")

        if ((r.code != 200 && r.code != 201) || r.body.isBlank()) {
            return null
        }

        val trimmed = r.body.trim()
        if (!trimmed.startsWith("{")) return null
        val j = JSONObject(trimmed)
        val email = j.optString("email", "").trim()
        val uuid = j.optString("uuid", "").trim()
        if (email.isEmpty() || !email.contains("@") || uuid.isEmpty()) {
            return null
        }
        saveTempFastMailBox(context, email, uuid)
        return TempMailAccount(email = email, token = uuid)
    }

    private fun fetchTempFastMailDetail(
        boxUuid: String,
        emailUuid: String,
        httpClient: OkHttpClient? = null
    ): JSONObject? {
        val cacheKey = "$boxUuid:$emailUuid"
        tempFastMailDetailCache[cacheKey]?.let { return it }

        val url = "${TEMP_MAIL_BASE_URL}/email-box/$boxUuid/email/$emailUuid"
        for (tryIdx in 1..2) {
            awaitTempMailSlotDirect()
            try {
                val clientForAttempt = if (httpClient != null && tryIdx == 1) httpClient else null
                val http = MetaHttpUtil(clientForAttempt)
                val r = http.get(url, tempMailHeaders(includeOrigin = false))
                if (r.code == 200 && r.body.isNotBlank()) {
                    val obj = JSONObject(r.body.trim())
                    tempFastMailDetailCache[cacheKey] = obj
                    return obj
                }
                if ((r.code == 429 || r.code >= 500 || (httpClient != null && tryIdx == 1)) && tryIdx < 2) {
                    Thread.sleep(900L)
                } else {
                    return null
                }
            } catch (_: InterruptedException) {
                return null
            } catch (_: Exception) {
                if (tryIdx < 2) {
                    try {
                        Thread.sleep(500L)
                    } catch (_: InterruptedException) {
                        return null
                    }
                }
            }
        }
        return null
    }

    fun fetchRawTempMailMessages(
        context: Context?,
        email: String,
        httpClient: OkHttpClient? = null
    ): Pair<JSONArray?, String> {
        val cleanEmail = email.trim()
        if (cleanEmail.isEmpty()) return null to "Empty email"
        val boxUuid = resolveTempFastMailBoxUuid(context, cleanEmail)
        if (boxUuid.isEmpty()) return null to "Missing TempFastMail box UUID"

        var lastErr = "TempFastMail network error"
        for (tryIdx in 1..2) {
            awaitTempMailSlotDirect()
            try {
                val clientForAttempt = if (httpClient != null && tryIdx == 1) httpClient else null
                val http = MetaHttpUtil(clientForAttempt)
                val url = "${TEMP_MAIL_BASE_URL}/email-box/$boxUuid/emails"
                val r = http.get(url, tempMailHeaders(includeOrigin = false))

                when {
                    r.code == 404 -> return JSONArray() to ""
                    r.code == 200 && r.body.isNotBlank() -> {
                        val trimmed = r.body.trim()
                        val listArr = when {
                            trimmed.startsWith("[") -> try { JSONArray(trimmed) } catch (_: Exception) { null }
                            trimmed.startsWith("{") -> try {
                                val obj = JSONObject(trimmed)
                                obj.optJSONArray("emails") ?: obj.optJSONArray("messages") ?: obj.optJSONArray("data")
                            } catch (_: Exception) {
                                null
                            }
                            else -> null
                        } ?: return null to "Invalid inbox response"

                        val detailedArr = JSONArray()
                        val count = listArr.length()
                        for (i in 0 until count) {
                            val summary = listArr.optJSONObject(i) ?: continue
                            val msgUuid = summary.optString("uuid", summary.optString("id", "")).trim()
                            val hasContent = summary.optString("html", "").isNotBlank() ||
                                summary.optString("body_html", "").isNotBlank() ||
                                summary.optString("body_text", "").isNotBlank()
                            if (!hasContent && msgUuid.isNotEmpty()) {
                                val detail = fetchTempFastMailDetail(boxUuid, msgUuid, httpClient)
                                if (detail != null) {
                                    detailedArr.put(detail)
                                    continue
                                }
                            }
                            detailedArr.put(summary)
                        }
                        return detailedArr to ""
                    }
                    r.code in 200..299 && r.body.isBlank() -> return JSONArray() to ""
                    (r.code == 429 || r.code >= 500 || (httpClient != null && tryIdx == 1)) && tryIdx < 2 -> {
                        lastErr = "HTTP ${r.code}"
                        try {
                            Thread.sleep(1100L)
                        } catch (_: InterruptedException) {
                            return null to lastErr
                        }
                    }
                    else -> return null to "HTTP ${r.code}"
                }
            } catch (e: Exception) {
                lastErr = e.message ?: "TempFastMail network error"
                if (tryIdx < 2) {
                    try {
                        Thread.sleep(700L)
                    } catch (_: InterruptedException) {
                        return null to lastErr
                    }
                }
            }
        }
        return null to lastErr
    }

    private fun parseTempMailSortKey(item: JSONObject, index: Int, total: Int): Long {
        val ts = item.optLong("timestamp", 0L)
        if (ts > 0L) return if (ts < 10_000_000_000L) ts * 1000L else ts
        val dateStr = item.optString("received_at", "")
            .ifEmpty { item.optString("created_at", "") }
            .ifEmpty { item.optString("date", "") }
            .trim()
        if (dateStr.isNotEmpty()) {
            val normalized = dateStr
                .replace(Regex("\\.\\d+"), "")
                .replace("Z", "+0000")
                .replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
            for (pattern in listOf("yyyy-MM-dd'T'HH:mm:ssZ", "yyyy-MM-dd HH:mm:ssZ", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss")) {
                try {
                    val sdf = java.text.SimpleDateFormat(pattern, Locale.US)
                    sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
                    val parsed = sdf.parse(normalized)
                    if (parsed != null) return parsed.time
                } catch (_: Exception) {
                }
            }
        }
        return (total - index).toLong()
    }

    private fun extractFromAddress(rawFrom: String): String {
        val lower = rawFrom.lowercase(Locale.US)
        val lt = lower.indexOf('<')
        val gt = lower.indexOf('>')
        return if (lt >= 0 && gt > lt) lower.substring(lt + 1, gt).trim() else lower.trim()
    }

    private fun extractOtp5or6(text: String): String {
        if (text.isBlank()) return ""
        Regex("\\b(\\d{6})\\b").findAll(text).forEach { m ->
            val code = m.groupValues[1]
            if (!BLOCKED_OTP_CODES.contains(code)) return code
        }
        Regex("\\b(\\d{3})[\\s-](\\d{3})\\b").findAll(text).forEach { m ->
            val code = m.groupValues[1] + m.groupValues[2]
            if (!BLOCKED_OTP_CODES.contains(code)) return code
        }
        Regex("\\b(\\d{5})\\b").findAll(text).forEach { m ->
            val code = m.groupValues[1]
            if (!BLOCKED_OTP_CODES.contains(code)) return code
        }
        return ""
    }

    private fun extractOtp8(text: String): String {
        if (text.isBlank()) return ""
        Regex("\\b(\\d{8})\\b").findAll(text).forEach { m ->
            val code = m.groupValues[1]
            if (!BLOCKED_OTP_CODES.contains(code)) return code
        }
        Regex("\\b(\\d{4})[\\s-](\\d{4})\\b").findAll(text).forEach { m ->
            val code = m.groupValues[1] + m.groupValues[2]
            if (!BLOCKED_OTP_CODES.contains(code)) return code
        }
        return ""
    }

    private fun isValidAlnumResetCandidate(raw: String): Boolean {
        val tok = raw.trim()
        if (tok.length !in 5..12) return false
        if (!tok.matches(Regex("^[A-Za-z0-9]+$"))) return false
        if (BLOCKED_OTP_CODES.contains(tok)) return false
        val lower = tok.lowercase(Locale.US)
        if (RESET_CODE_STOPWORDS.contains(lower)) return false
        // Reject years/URLs/common prefixes
        if (lower.startsWith("http") || lower.startsWith("meta") || lower.startsWith("font")) return false
        return true
    }

    private fun extractAlnumResetCodeFromText(text: String): String {
        if (text.isBlank()) return ""
        // 1. Contextual keyword followed by alphanumeric code (e.g. "password reset code: JJshsk" or "code 92838392")
        val ctxRegex = Regex(
            "(?i)(?:password\\s+reset\\s+code|reset\\s+code|confirmation\\s+code|recovery\\s+code|security\\s+code|verification\\s+code|following\\s+code|enter\\s+(?:the\\s+|this\\s+)?code(?:\\s+below)?|use\\s+(?:the\\s+|this\\s+)?code|one[\\s-]+time\\s+(?:code|passcode)|reset\\s+your\\s+password\\s+code)\\s*[:\\-]?\\s*([A-Za-z0-9]{5,12})\\b"
        )
        ctxRegex.findAll(text).forEach { m ->
            val cand = m.groupValues[1]
            if (isValidAlnumResetCandidate(cand)) return cand
        }
        val shortCodeRegex = Regex("(?i)\\bcode\\s*(?:is|:|-)\\s*([A-Za-z0-9]{5,12})\\b")
        shortCodeRegex.findAll(text).forEach { m ->
            val cand = m.groupValues[1]
            if (isValidAlnumResetCandidate(cand)) return cand
        }
        return ""
    }

    private fun extractResetCodeFromHtmlAndText(
        subject: String,
        bodyText: String,
        bodyHtml: String,
        htmlPlain: String,
        plain: String
    ): String {
        // Priority 1: 8-digit numeric reset OTP (e.g., 92838392)
        val n8 = extractOtp8(subject)
            .ifEmpty { extractOtp8(bodyText) }
            .ifEmpty { extractOtp8(htmlPlain) }
            .ifEmpty { extractOtp8(plain) }
        if (n8.isNotEmpty()) return n8

        // Priority 2: Styled HTML code box in visible body (supports both digits & text like JJshsk)
        if (bodyHtml.isNotBlank()) {
            val cleanHtml = bodyHtml
                .replace(Regex("(?is)<head[^>]*>.*?</head>"), " ")
                .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
                .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
            val styledBoxRegex = Regex(
                "(?is)<(?:div|span|td|p|b|strong)[^>]+(?:letter-spacing|background|font-size\\s*:\\s*(?:1[89]|2[0-9]|3[0-9])px|font-weight\\s*:\\s*(?:600|700|bold))[^>]*>\\s*([A-Za-z0-9]{5,12})\\s*</(?:div|span|td|p|b|strong)>"
            )
            styledBoxRegex.findAll(cleanHtml).forEach { m ->
                val cand = m.groupValues[1].trim()
                if (isValidAlnumResetCandidate(cand)) return cand
            }
        }

        // Priority 3: Contextual phrase in text ("reset code: JJshsk", "confirmation code JJshsk", etc.)
        val ctx = extractAlnumResetCodeFromText(subject)
            .ifEmpty { extractAlnumResetCodeFromText(bodyText) }
            .ifEmpty { extractAlnumResetCodeFromText(htmlPlain) }
            .ifEmpty { extractAlnumResetCodeFromText(plain) }
        if (ctx.isNotEmpty()) return ctx

        // Priority 4: 6-7 digit numeric code
        val allTextSources = listOf(subject, bodyText, htmlPlain, plain)
        for (src in allTextSources) {
            if (src.isBlank()) continue
            Regex("\\b(\\d{6,7})\\b").findAll(src).forEach { m ->
                val cand = m.groupValues[1]
                if (!BLOCKED_OTP_CODES.contains(cand)) return cand
            }
        }

        // Priority 5: Standalone leaf tag in HTML or standalone mixed-case/alphanumeric token (e.g. JJshsk, A9k2M1)
        if (bodyHtml.isNotBlank()) {
            val cleanHtml = bodyHtml
                .replace(Regex("(?is)<head[^>]*>.*?</head>"), " ")
                .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
                .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
            Regex(">\\s*([A-Za-z0-9]{5,12})\\s*<").findAll(cleanHtml).forEach { m ->
                val cand = m.groupValues[1].trim()
                if (isValidAlnumResetCandidate(cand)) {
                    val hasUpper = cand.any { it in 'A'..'Z' }
                    val hasLower = cand.any { it in 'a'..'z' }
                    val hasDigit = cand.any { it in '0'..'9' }
                    // Accept digits, letter+digit, mixed-case (like JJshsk), or all-caps code
                    if (hasDigit || (hasUpper && hasLower) || (hasUpper && !hasLower && cand.length >= 5)) {
                        return cand
                    }
                }
            }
        }

        for (src in allTextSources) {
            if (src.isBlank()) continue
            Regex("\\b([A-Za-z0-9]{5,12})\\b").findAll(src).forEach { m ->
                val cand = m.groupValues[1]
                if (isValidAlnumResetCandidate(cand)) {
                    val hasUpper = cand.any { it in 'A'..'Z' }
                    val hasLower = cand.any { it in 'a'..'z' }
                    val hasDigit = cand.any { it in '0'..'9' }
                    val isMixedCode = hasUpper && hasLower && !cand.matches(Regex("^[A-Z][a-z]+$"))
                    val isAlnumCode = hasDigit && (hasUpper || hasLower)
                    if (isMixedCode || isAlnumCode) return cand
                }
            }
        }

        return ""
    }

    private fun isMetaOrMuseMail(fromJoined: String, subjLow: String, plainLow: String): Boolean {
        return fromJoined.contains("meta") ||
            fromJoined.contains("facebook") ||
            fromJoined.contains("muse") ||
            fromJoined.contains("horizon") ||
            fromJoined.contains("oculus") ||
            fromJoined.contains("hatch") ||
            fromJoined.contains("no-reply") ||
            fromJoined.contains("noreply") ||
            fromJoined.contains("security@") ||
            subjLow.contains("meta") ||
            subjLow.contains("muse") ||
            plainLow.contains("meta account") ||
            plainLow.contains("muse")
    }

    fun fetchMetaLoginOtpFromTempMail(
        context: Context,
        email: String,
        excludeCodes: Set<String> = emptySet()
    ): DongvanOtpResult {
        return try {
            val (messages, err) = fetchRawTempMailMessages(context, email)
            if (messages == null) {
                return DongvanOtpResult(ok = false, error = err)
            }

            val total = messages.length()
            val candidates = mutableListOf<Pair<Long, String>>()
            val ignoredConfirm = mutableListOf<String>()

            for (i in 0 until total) {
                val item = messages.optJSONObject(i) ?: continue
                val fromRaw = item.optString("from", "")
                val fromAddr = extractFromAddress(fromRaw)
                val fromJoined = listOf(
                    fromAddr,
                    fromRaw,
                    item.optString("from_address", ""),
                    item.optString("from_name", "")
                ).joinToString(" ").lowercase(Locale.US)
                val subject = item.optString("subject", "")
                val codeExtracted = item.optString("code_extracted", item.optString("code", ""))
                val bodyText = item.optString("body_text", item.optString("text", item.optString("content", "")))
                val bodyHtml = item.optString("html", item.optString("body_html", ""))
                val htmlPlain = stripHtmlToText(bodyHtml)
                val rawBody = listOf(
                    bodyText,
                    htmlPlain,
                    item.optString("snippet", ""),
                    item.optString("message", ""),
                    item.optString("body", "")
                ).filter { it.isNotBlank() }.joinToString(" ")
                val plain = stripHtmlToText(rawBody)
                val subjLow = subject.lowercase(Locale.US)
                val plainLow = plain.lowercase(Locale.US)
                val sortKey = parseTempMailSortKey(item, i, total)

                if (!isMetaOrMuseMail(fromJoined, subjLow, plainLow)) continue

                // Skip confirmation email ("Confirm your email address for your new Meta account")
                val isConfirmEmail = (subjLow.contains("confirm your email") ||
                    subjLow.contains("confirm your account") ||
                    (plainLow.contains("confirm your email address") && !plainLow.contains("login code"))) &&
                    !subjLow.contains("log in") &&
                    !subjLow.contains("login")
                if (isConfirmEmail) {
                    if (codeExtracted.isNotBlank()) ignoredConfirm.add(codeExtracted.trim())
                    continue
                }

                // Only pick Meta Login OTP email ("Use code XXXXXX to log in" / login code)
                val isLoginOtpEmail =
                    (subjLow.contains("use code") && subjLow.contains("log in")) ||
                        subjLow.contains("to log in") ||
                        subjLow.contains("login code") ||
                        subjLow.contains("log in") ||
                        subjLow.contains("login") ||
                        (subjLow.contains("meta") && subjLow.contains("code")) ||
                        plainLow.contains("login code") ||
                        plainLow.contains("log in to your meta") ||
                        plainLow.contains("code to log in") ||
                        plainLow.contains("to log in") ||
                        plainLow.contains("verification code") ||
                        plainLow.contains("one-time")
                if (!isLoginOtpEmail) continue

                val direct = extractDigitsFromLoginEmail(codeExtracted, subject, plain)
                val extracted = if (direct.isNotEmpty() && !BLOCKED_OTP_CODES.contains(direct)) {
                    direct
                } else {
                    extractOtp5or6(subject)
                        .ifEmpty { extractOtp5or6(bodyText) }
                        .ifEmpty { extractOtp5or6(htmlPlain) }
                        .ifEmpty { extractOtp5or6(plain) }
                }
                if (extracted.isNotEmpty()) {
                    candidates.add(sortKey to extracted)
                }
            }

            // Sort newest timestamp first
            val sortedOtps = candidates
                .sortedByDescending { it.first }
                .map { it.second }
                .distinct()

            val chosen = sortedOtps.firstOrNull { !excludeCodes.contains(it) } ?: ""
            DongvanOtpResult(
                ok = true,
                loginOtp = chosen,
                allLoginOtps = sortedOtps,
                ignoredConfirmCodes = ignoredConfirm,
                totalMessages = total
            )
        } catch (e: Exception) {
            DongvanOtpResult(ok = false, error = e.message ?: "Temp mail fetch error")
        }
    }

    // 6-digit Account Create OTP ("Confirm your email address for your new Meta account" / Muse OTP)
    fun fetchMuseCreateOtpFromTempMail(
        context: Context,
        email: String,
        excludeCodes: Set<String> = emptySet(),
        httpClient: OkHttpClient? = null
    ): DongvanOtpResult {
        return try {
            val (messages, err) = fetchRawTempMailMessages(context, email, httpClient)
            if (messages == null) return DongvanOtpResult(ok = false, error = err)

            val total = messages.length()
            val priorityCandidates = mutableListOf<Pair<Long, String>>()
            val fallbackCandidates = mutableListOf<Pair<Long, String>>()

            for (i in 0 until total) {
                val item = messages.optJSONObject(i) ?: continue
                val fromRaw = item.optString("from", "")
                val fromAddr = extractFromAddress(fromRaw)
                val fromJoined = listOf(
                    fromAddr,
                    fromRaw,
                    item.optString("from_address", ""),
                    item.optString("from_name", "")
                ).joinToString(" ").lowercase(Locale.US)
                val subject = item.optString("subject", "")
                val codeExtracted = item.optString("code_extracted", item.optString("code", "")).trim()
                val bodyText = item.optString("body_text", item.optString("text", item.optString("content", "")))
                val bodyHtml = item.optString("html", item.optString("body_html", ""))
                val htmlPlain = stripHtmlToText(bodyHtml)
                val rawBody = listOf(
                    bodyText,
                    htmlPlain,
                    item.optString("snippet", ""),
                    item.optString("message", ""),
                    item.optString("body", "")
                ).filter { it.isNotBlank() }.joinToString(" ")
                val plain = stripHtmlToText(rawBody)
                val subjLow = subject.lowercase(Locale.US)
                val plainLow = plain.lowercase(Locale.US)
                val sortKey = parseTempMailSortKey(item, i, total)

                // Skip Password Reset and Checkpoint emails
                val isPasswordReset = subjLow.contains("password reset") ||
                    plainLow.contains("reset the password") ||
                    plainLow.contains("password reset request") ||
                    subjLow.contains("action needed") ||
                    plainLow.contains("confirm that you're human")
                if (isPasswordReset) continue

                val senderMatched = isMetaOrMuseMail(fromJoined, subjLow, plainLow)
                val isCreateConfirmEmail = subjLow.contains("confirm your email") ||
                    subjLow.contains("confirm your account") ||
                    subjLow.contains("confirmation code") ||
                    subjLow.contains("verify your email") ||
                    subjLow.contains("verify your account") ||
                    subjLow.contains("verification code") ||
                    subjLow.contains("security code") ||
                    subjLow.contains("code") ||
                    plainLow.contains("confirm your email address") ||
                    plainLow.contains("confirmation code") ||
                    plainLow.contains("verification code") ||
                    plainLow.contains("new meta account") ||
                    plainLow.contains("one-time") ||
                    fromJoined.contains("security@account.meta.com") ||
                    codeExtracted.matches(Regex("^\\d{5,6}$"))

                val code = when {
                    codeExtracted.matches(Regex("^\\d{5,6}$")) && !BLOCKED_OTP_CODES.contains(codeExtracted) -> codeExtracted
                    else -> extractOtp5or6(subject)
                        .ifEmpty { extractOtp5or6(bodyText) }
                        .ifEmpty { extractOtp5or6(htmlPlain) }
                        .ifEmpty { extractOtp5or6(plain) }
                }
                if (code.isNotEmpty()) {
                    if (senderMatched && isCreateConfirmEmail) {
                        priorityCandidates.add(sortKey to code)
                    } else if (senderMatched || isCreateConfirmEmail) {
                        fallbackCandidates.add(sortKey to code)
                    } else {
                        fallbackCandidates.add((sortKey - 1_000_000L) to code)
                    }
                }
            }

            val allCandidates = if (priorityCandidates.isNotEmpty()) priorityCandidates else fallbackCandidates
            val sortedOtps = allCandidates
                .sortedByDescending { it.first }
                .map { it.second }
                .distinct()

            val chosen = sortedOtps.firstOrNull { !excludeCodes.contains(it) } ?: ""
            DongvanOtpResult(
                ok = true,
                loginOtp = chosen,
                allLoginOtps = sortedOtps,
                totalMessages = total
            )
        } catch (e: Exception) {
            DongvanOtpResult(ok = false, error = e.message ?: "Create OTP fetch error")
        }
    }

    // Password Reset OTP (supports 8-digit e.g. 92838392 AND alphanumeric/letter codes e.g. JJshsk)
    fun fetchMetaResetOtpFromTempMail(
        context: Context,
        email: String,
        excludeCodes: Set<String> = emptySet(),
        httpClient: OkHttpClient? = null
    ): DongvanOtpResult {
        return try {
            val (messages, err) = fetchRawTempMailMessages(context, email, httpClient)
            if (messages == null) return DongvanOtpResult(ok = false, error = err)

            val total = messages.length()
            val priorityCandidates = mutableListOf<Pair<Long, String>>()
            val fallbackCandidates = mutableListOf<Pair<Long, String>>()
            var checkpointSeen = false

            for (i in 0 until total) {
                val item = messages.optJSONObject(i) ?: continue
                val fromRaw = item.optString("from", "")
                val fromAddr = extractFromAddress(fromRaw)
                val fromJoined = listOf(
                    fromAddr,
                    fromRaw,
                    item.optString("from_address", ""),
                    item.optString("from_name", "")
                ).joinToString(" ").lowercase(Locale.US)
                val subject = item.optString("subject", "")
                val codeExtracted = item.optString("code_extracted", item.optString("code", "")).trim()
                val bodyText = item.optString("body_text", item.optString("text", item.optString("content", "")))
                val bodyHtml = item.optString("html", item.optString("body_html", ""))
                val htmlPlain = stripHtmlToText(bodyHtml)
                val rawBody = listOf(
                    bodyText,
                    htmlPlain,
                    item.optString("snippet", ""),
                    item.optString("message", ""),
                    item.optString("body", "")
                ).filter { it.isNotBlank() }.joinToString(" ")
                val plain = stripHtmlToText(rawBody)
                val subjLow = subject.lowercase(Locale.US)
                val plainLow = plain.lowercase(Locale.US)
                val sortKey = parseTempMailSortKey(item, i, total)

                if (subjLow.contains("action needed") ||
                    plainLow.contains("confirm that you're human") ||
                    plainLow.contains("30 days to take action")
                ) {
                    checkpointSeen = true
                    continue
                }

                // Skip 6-digit account creation confirmation emails
                val isConfirmEmail = subjLow.contains("confirm your email") ||
                    plainLow.contains("confirm your email address for your new meta account")
                if (isConfirmEmail) continue

                val senderMatched = isMetaOrMuseMail(fromJoined, subjLow, plainLow)
                val isResetEmail = subjLow.contains("password reset") ||
                    subjLow.contains("reset request") ||
                    subjLow.contains("reset your password") ||
                    subjLow.contains("recovery code") ||
                    subjLow.contains("security code") ||
                    subjLow.contains("reset") ||
                    plainLow.contains("reset the password") ||
                    plainLow.contains("reset your password") ||
                    plainLow.contains("password reset") ||
                    plainLow.contains("recovery code") ||
                    fromJoined.contains("notification@email.meta.com") ||
                    codeExtracted.matches(Regex("^[A-Za-z0-9]{5,12}$"))

                val resetCode = when {
                    isValidAlnumResetCandidate(codeExtracted) -> codeExtracted
                    else -> extractResetCodeFromHtmlAndText(
                        subject = subject,
                        bodyText = bodyText,
                        bodyHtml = bodyHtml,
                        htmlPlain = htmlPlain,
                        plain = plain
                    )
                }
                if (resetCode.isNotEmpty()) {
                    if (senderMatched && isResetEmail) {
                        priorityCandidates.add(sortKey to resetCode)
                    } else if (senderMatched || isResetEmail) {
                        fallbackCandidates.add(sortKey to resetCode)
                    } else {
                        fallbackCandidates.add((sortKey - 1_000_000L) to resetCode)
                    }
                }
            }

            val allCandidates = if (priorityCandidates.isNotEmpty()) priorityCandidates else fallbackCandidates
            val sortedOtps = allCandidates
                .sortedByDescending { it.first }
                .map { it.second }
                .distinct()

            val chosen = sortedOtps.firstOrNull { !excludeCodes.contains(it) } ?: ""
            DongvanOtpResult(
                ok = true,
                loginOtp = chosen,
                allLoginOtps = sortedOtps,
                totalMessages = total,
                checkpointDetected = checkpointSeen && chosen.isEmpty()
            )
        } catch (e: Exception) {
            DongvanOtpResult(ok = false, error = e.message ?: "Reset OTP fetch error")
        }
    }

    // =====================================================
    // NUMBER META V165 ENGINE (verify-first + kadabra-register-save-credentials)
    // =====================================================
    private val V165_DEFAULT_REFERER get() = SecureApiVault.v165DefaultReferer()
    private val V165_DEFAULT_REDIRECT_URI get() = SecureApiVault.v165DefaultRedirectUri()

    private const val V165_DEFAULT_REG_INTEGRITY =
        "Q8W2BUa6JVt6CDLs1y4I4qqO51VtprgPnc03MX6c96n-4ItIYlB0zlTlsnlG8fJBewvqNwQHi4dzvE2aQ_EM5dZxm4mU136XLnn1eI-BPgZvIhR0l1217xWpihMyg1_MRchgpymY_LBzVr-tNv1OYrVcBlglFUwjDgyJk8TqSVfKedtVK2nIDxzJBGsKk-7y542kyUPFODpB6U0lvkL3gUCueJMsK7AuU0BeUWC87J7B6FPe-jIHgCKimLKhyzzJ0kGDVO67eDWPDesu7fF1Y0fWysI7HPFiYDKxnB3l92_r4i81q_fpvC9mnoWr-vRc-dZaQ5CxIQyg4CuISRMnUfWDTAsvlLzeaSLdXXFe7QvkJs-6KkMcgKrDIQ|kregenc"

    private const val V165_DEFAULT_CURL3_REG_INTEGRITY =
        "Q8W2BUZFOL-A_oN8D-fn3TsqQBgFnMe9zRBSEAqu1pdPKOCfr7AInimc4UVTkP8ho-HyRzgoNSmO3v44IynuJAjCfJEJqZXUVcwe2UTQ6jAt6-Go1_8mwsXd4QtEuv6TDYXjxhbN6IdODzDSZEjDiPTW2H01oWVuV0SIgc_ZaSPEloMSLml4OcB14zxFdPkzhluOjUnMnOFhPyWpceDOCHO_nHUkgaE7sJ818MzsWq3ehSxbivik1BfsEwsGfbHOGsthrlwaNggjppNBEg_XRcOD8QzhzZKeixk06hAXibZTS3D_PnTtkuyUijNQiC9mvXR2IkilM5ZWCG8E9OsbVf4T2bUMlTaF-Ggu9UVJ9DWZ3ZHE0M6iQ2Us9wFGNihSKw_nym2Oekzf0gAeVf5debqMcmeb5uDADxdtyCxMNqvBVlsaH8MpuFA|kregenc"

    private const val V165_FIXED_CURL3_PASSWORD =
        "#PWD_BROWSER:0:1795743088:MySecret@123"

    private val V165_SEND_CODE_URL get() = SecureApiVault.v165SendCodeUrl()
    private val V165_CONFIRM_CODE_URL get() = SecureApiVault.v165ConfirmCodeUrl()
    private val V165_KADABRA_REGISTER_URL get() = SecureApiVault.v165KadabraRegisterUrl()

    data class NumberMetaV165Config(
        val cookie: String = "",
        val xFbEntryNonce: String = "iwFBV9Tz",
        val lsd: String = "AdRx9m4dJSac604eHc4xkUFSkc4",
        val jazoest: String = "22239",
        val csi: String = "0_0DJjXZFT_26OyeBxWq_dY_",
        val regIntegrity: String = V165_DEFAULT_REG_INTEGRITY,
        val waterfallId: String = "2d885f01-91da-4866-9b11-6163fe8d4b0b",
        val sourceAppId: String = "1302642031697155",
        val referer: String = V165_DEFAULT_REFERER,
        val redirectUri: String = V165_DEFAULT_REDIRECT_URI,
        val tosCmsId: String = "957798449862312",
        val username: String = "Unused",
        val dateOfBirth: String = "2002-11-30",
        val firstName: String = "",
        val lastName: String = "",
        val encryptedPassword: String = V165_FIXED_CURL3_PASSWORD,
        val hs: String = "20787.HYP:frl_comet_auth_pkg.2.1...0",
        val rev: String = "1056554060",
        val sParam: String = "iyru2i:jjoww2:yv6y9z",
        val hsi: String = "7713948040456417048",
        val dyn: String = "7xe6E5q5U5ObwKBAg5S1Dxu13w8CewSwMwNw9G2S0lW4o0B-q1ew2io2awpUO0n24o5-0Bo7O2l0Fwqo31w9O0H8-U2zxe2GewbS361qw8Xwn82Lw6OyES1Tw8W0Lo6-1FwCwe-1Iw4swUw8S1Tw4-w3C8doW0DE",
        val csr: String = "q1E_WoCtrhbTvVABa_ehGW6PaJEARap3HyaAADVokG8Kiqi9BCVHQm4oC06iES0Co6kw0f5Cile8grhoyiXjwg8uyWEEjw8q6od8550gEku00pAW03Ni2O8OAwLw1mi05dE0xa04wE0We9o7Sew4Zw6X8m9gK1Nxm1GFo12EnQ9U",
        val hsdp: String = "83VjMa05JBg4Pu08hw2YA13w4hg6e4U06Ha07bU",
        val hblp: String = "0a-14wholyobUS0Eo4q0gOq9w2Nob8pwGwq982zgjwjUtg08No0h9w1HS06So2Pw1DK0ta0a0Ww6dw1W-3C0jS0lS",
        val sjsp: String = "83VjOT0z0",
        val spinR: String = "1056554060",
        val spinT: String = "1796043487",
        val regNavFlowName: String = "new_to_family_c50_r1",
        val hasCustomCurl: Boolean = false,
        val customUserAgent: String = "",
        val customSecChUa: String = "",
        val cookieOverridden: Boolean = false
    )

    private data class V165UserAgentProfile(
        val userAgent: String,
        val secChUa: String
    )

    private data class V165DeviceSpec(
        val androidVer: String,
        val model: String,
        val buildId: String
    )

    private val v165Random = java.security.SecureRandom()

    private val V165_DEVICE_POOL = listOf(
        V165DeviceSpec("12", "itel S665L", "SP1A.210812.016"),
        V165DeviceSpec("13", "SM-A546E", "TP1A.220624.014"),
        V165DeviceSpec("14", "SM-S918B", "UP1A.231005.007"),
        V165DeviceSpec("14", "SM-S928B", "UP1A.231005.007"),
        V165DeviceSpec("13", "SM-A346E", "TP1A.220624.014"),
        V165DeviceSpec("12", "SM-M336B", "SP1A.210812.016"),
        V165DeviceSpec("14", "Pixel 8", "AP2A.240805.005"),
        V165DeviceSpec("13", "Pixel 7", "TQ3A.230901.001"),
        V165DeviceSpec("14", "Pixel 7a", "UP1A.231105.003"),
        V165DeviceSpec("13", "23117RA68G", "TP1A.220624.014"),
        V165DeviceSpec("14", "24030PN60G", "UKQ1.231003.002"),
        V165DeviceSpec("12", "2201117TG", "SKQ1.211019.001"),
        V165DeviceSpec("13", "CPH2449", "TP1A.220905.001"),
        V165DeviceSpec("14", "CPH2585", "UP1A.231005.007"),
        V165DeviceSpec("13", "RMX3710", "TP1A.220905.001"),
        V165DeviceSpec("14", "RMX3840", "UKQ1.230924.001"),
        V165DeviceSpec("13", "V2250", "TP1A.220624.014"),
        V165DeviceSpec("13", "Infinix X6833B", "TP1A.220624.014"),
        V165DeviceSpec("13", "TECNO KJ5", "TP1A.220624.014"),
        V165DeviceSpec("12", "M2101K6G", "SKQ1.210908.001")
    )

    private val V165_USERNAME_PREFIXES = listOf(
        "arafat", "sajib", "tanvir", "rafiq", "mehedi", "nadim", "fahim", "shakib",
        "jony", "ripon", "imran", "hasan", "rakib", "naeem", "tamim", "sakib",
        "mamun", "tuhin", "farhan", "akash", "sohel", "kamrul", "masum", "nasir",
        "sumon", "shanto", "biplob", "hossain", "kawsar", "ashik", "noyon", "sabbir",
        "monir", "rokon", "jamal", "kamal", "robin", "badhon", "emon", "nahid"
    )

    private val V165_LAST_NAMES = listOf(
        "Rahman", "Hasan", "Islam", "Ahmed", "Hossain", "Khan", "Chowdhury",
        "Mia", "Sarkar", "Uddin", "Talukder", "Bhuiyan", "Karim", "Alam", "Ali"
    )

    private val V165_USERNAME_TAGS = listOf(
        "bd", "dev", "pro", "k", "m", "x", "r", "s", "n", "max", "hub", "live"
    )

    private fun generateRandomV165UserAgentProfile(): V165UserAgentProfile {
        val dev = V165_DEVICE_POOL[v165Random.nextInt(V165_DEVICE_POOL.size)]
        val major = 157
        val ua = "Mozilla/5.0 (Linux; Android ${dev.androidVer}; ${dev.model} Build/${dev.buildId}) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.8103.50 Mobile Safari/537.36"
        val secChUa = "\"Not-A.Brand\";v=\"99\", \"Android WebView\";v=\"$major\", \"Chromium\";v=\"$major\""
        return V165UserAgentProfile(userAgent = ua, secChUa = secChUa)
    }

    fun randomV165UserAgentString(): String = generateRandomV165UserAgentProfile().userAgent

    fun getV165AutoCookieUrl(): String = V165_DEFAULT_REFERER

    private fun generateRandomV165Base64UrlToken(len: Int): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val sb = StringBuilder(len)
        for (i in 0 until len) {
            sb.append(alphabet[v165Random.nextInt(alphabet.length)])
        }
        return sb.toString()
    }

    private fun generateRandomV165Dob(): String {
        val year = 1995 + v165Random.nextInt(10) // 1995..2004
        val month = 1 + v165Random.nextInt(12)
        val day = 1 + v165Random.nextInt(28)
        return String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
    }

    fun generateRandomV165Username(): String {
        val prefix = V165_USERNAME_PREFIXES[v165Random.nextInt(V165_USERNAME_PREFIXES.size)]
        val sep = when (v165Random.nextInt(3)) {
            0 -> "_"
            1 -> "."
            else -> ""
        }
        val tag = V165_USERNAME_TAGS[v165Random.nextInt(V165_USERNAME_TAGS.size)]
        val digits = 1000 + v165Random.nextInt(90000)
        val c1 = ('a' + v165Random.nextInt(26))
        return "$prefix$sep$tag$c1$digits"
    }

    private fun generateRandomV165NamePair(usernameHint: String): Pair<String, String> {
        val rawFirst = usernameHint.split('_', '.').firstOrNull().orEmpty()
            .replace(Regex("[^A-Za-z]"), "")
            .ifBlank { V165_USERNAME_PREFIXES[v165Random.nextInt(V165_USERNAME_PREFIXES.size)] }
        val first = rawFirst.replaceFirstChar { it.uppercaseChar() }
        val last = V165_LAST_NAMES[v165Random.nextInt(V165_LAST_NAMES.size)]
        return first to last
    }

    private fun buildDynamicV165OidcUrl(appId: String, wf: String): String {
        val csrfToken = generateRandomV165Base64UrlToken(32)
        val stateJson = "{\"csrf_token\":\"$csrfToken\",\"redirect_to\":\"${SecureApiVault.museOidcCallback()}\"}"
        val stateB64 = android.util.Base64.encodeToString(
            stateJson.toByteArray(StandardCharsets.UTF_8),
            android.util.Base64.NO_WRAP
        )
        val stateEnc = URLEncoder.encode(stateB64, "UTF-8")
        val verifierBytes = ByteArray(32)
        v165Random.nextBytes(verifierBytes)
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(verifierBytes)
        val challenge = android.util.Base64.encodeToString(
            digest,
            android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP
        )
        return "${SecureApiVault.metaCom()}/oidc/?app_id=$appId" +
            "&redirect_uri=https%3A%2F%2Fauth.muse.ai%2Foidc%2Fmuse%2F" +
            "&response_type=code&scope=openid%2Blinking" +
            "&state=$stateEnc" +
            "&waterfall_id=$wf" +
            "&code_challenge=$challenge" +
            "&code_challenge_method=S256"
    }

    data class NumberMetaV165Session(
        var config: NumberMetaV165Config,
        var cookieStr: String,
        val userAgent: String = MUSE_PY_UA,
        val secChUa: String = "\"Not-A.Brand\";v=\"99\", \"Android WebView\";v=\"157\", \"Chromium\";v=\"157\"",
        val generatedUsername: String = generateRandomV165Username(),
        val generatedDob: String = generateRandomV165Dob(),
        val generatedFirstName: String = "",
        val generatedLastName: String = "",
        val generatedCsi: String = generateRandomV165Base64UrlToken(24),
        val cloneProfile: CloneModeHelper.CloneDeviceProfile? = null
    )

    fun normalizeV165Cookie(raw: String): String {
        val cleaned = raw.trim()
            .removePrefix("Cookie:")
            .removePrefix("cookie:")
            .replace("\r", " ")
            .replace("\n", " ")
            .trim()
            .trim('\'', '"')
        return cleaned.replace(Regex("%(?![0-9A-Fa-f]{2})"), "%25")
    }

    private fun calcV165Jazoest(lsdToken: String): String {
        var sum = 0
        for (ch in lsdToken) sum += ch.code
        return "2$sum"
    }

    fun parseNumberMetaV165Input(rawInput: String, base: NumberMetaV165Config = NumberMetaV165Config()): NumberMetaV165Config {
        val raw = rawInput.trim()
        if (raw.isEmpty()) return base.copy(hasCustomCurl = false)

        // If plain cookie string (not a curl command)
        if (!raw.contains("--data", ignoreCase = true) &&
            !raw.contains("-H ", ignoreCase = true) &&
            !raw.contains("curl ", ignoreCase = true)
        ) {
            return NumberMetaV165Config(
                cookie = normalizeV165Cookie(raw),
                hasCustomCurl = false,
                cookieOverridden = true
            )
        }

        // If multiple curls were pasted together (Curl 1 + Curl 2 + Curl 3), parse Curl 1/2
        // for session tokens (cookie, lsd, nonce, csi, reg_integrity, waterfall_id) and scan Curl 3
        // for register-specific fields (tos_cms_id, dob, redirect_uri, username, first/last name).
        val curlChunks = raw.split(Regex("(?=\\bcurl\\s)")).map { it.trim() }.filter { it.isNotEmpty() }
        val primaryChunk = curlChunks.firstOrNull {
            it.contains("send-code", ignoreCase = true) || it.contains("confirm-code", ignoreCase = true)
        } ?: curlChunks.firstOrNull() ?: raw
        val registerChunk = curlChunks.firstOrNull {
            it.contains("kadabra", ignoreCase = true)
        }

        var cfg = NumberMetaV165Config(hasCustomCurl = true, cookieOverridden = false)

        // Extract Cookie header from primary chunk (fallback to any chunk)
        val cookieMatch = Regex("(?i)-H\\s+['\"]cookie:\\s*([^'\"\\r\\n]+)['\"]").find(primaryChunk)
            ?: Regex("(?i)-H\\s+['\"]cookie:\\s*([^'\"\\r\\n]+)['\"]").find(raw)
        cookieMatch?.let { m ->
            cfg = cfg.copy(cookie = normalizeV165Cookie(m.groupValues[1]))
        }
        if (cfg.cookie.isEmpty()) {
            (Regex("(?i)(?:--cookie|-b)\\s+['\"]([^'\"]+)['\"]").find(primaryChunk)
                ?: Regex("(?i)(?:--cookie|-b)\\s+['\"]([^'\"]+)['\"]").find(raw))?.let { m ->
                cfg = cfg.copy(cookie = normalizeV165Cookie(m.groupValues[1]))
            }
        }

        // Extract key headers from primary chunk
        Regex("(?i)-H\\s+['\"]user-agent:\\s*([^'\"\\r\\n]+)['\"]").find(primaryChunk)?.let { m ->
            val v = m.groupValues[1].trim()
            if (v.isNotEmpty()) cfg = cfg.copy(customUserAgent = v)
        }
        Regex("(?i)-H\\s+'sec-ch-ua:\\s*([^'\\r\\n]+)'").find(primaryChunk)?.let { m ->
            val v = m.groupValues[1].trim()
            if (v.isNotEmpty()) cfg = cfg.copy(customSecChUa = v)
        }
        Regex("(?i)-H\\s+['\"]x-fb-entry-nonce:\\s*([^'\"\\r\\n]+)['\"]").find(primaryChunk)?.let { m ->
            val v = m.groupValues[1].trim()
            if (v.isNotEmpty()) cfg = cfg.copy(xFbEntryNonce = v)
        }
        Regex("(?i)-H\\s+['\"]x-fb-lsd:\\s*([^'\"\\r\\n]+)['\"]").find(primaryChunk)?.let { m ->
            val v = m.groupValues[1].trim()
            if (v.isNotEmpty()) cfg = cfg.copy(lsd = v)
        }
        Regex("(?i)-H\\s+['\"]referer:\\s*([^'\"\\r\\n]+)['\"]").find(primaryChunk)?.let { m ->
            val v = m.groupValues[1].trim()
            if (v.isNotEmpty()) cfg = cfg.copy(referer = v)
        }

        fun extractFormMap(src: String): LinkedHashMap<String, String> {
            val map = LinkedHashMap<String, String>()
            Regex("--data-urlencode\\s+'([^']*)'").findAll(src).forEach { m ->
                val entry = m.groupValues[1]
                val eq = entry.indexOf('=')
                if (eq > 0) {
                    map[entry.substring(0, eq).trim()] = entry.substring(eq + 1)
                } else if (entry.trim().isNotEmpty()) {
                    map[entry.trim()] = ""
                }
            }
            Regex("--data-urlencode\\s+\"([^\"]*)\"").findAll(src).forEach { m ->
                val entry = m.groupValues[1]
                val eq = entry.indexOf('=')
                if (eq > 0) {
                    map[entry.substring(0, eq).trim()] = entry.substring(eq + 1)
                } else if (entry.trim().isNotEmpty()) {
                    map[entry.trim()] = ""
                }
            }
            return map
        }

        val formMap = extractFormMap(primaryChunk)
        if (formMap.isNotEmpty()) {
            formMap["lsd"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(lsd = it) }
            formMap["jazoest"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(jazoest = it) }
            formMap["csi"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(csi = it) }
            formMap["reg_integrity"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(regIntegrity = it) }
            formMap["waterfall_id"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(waterfallId = it) }
            formMap["source_app_id"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(sourceAppId = it) }
            formMap["redirect_uri"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(redirectUri = it) }
            formMap["__hs"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(hs = it) }
            formMap["__rev"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(rev = it) }
            formMap["__s"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(sParam = it) }
            formMap["__hsi"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(hsi = it) }
            formMap["__dyn"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(dyn = it) }
            formMap["__csr"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(csr = it) }
            formMap["__hsdp"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(hsdp = it) }
            formMap["__hblp"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(hblp = it) }
            formMap["__sjsp"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(sjsp = it) }
            formMap["__spin_r"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(spinR = it) }
            formMap["__spin_t"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(spinT = it) }
            formMap["reg_navigation_flow_name"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(regNavFlowName = it) }
        }

        // Pull Curl 3 register-specific fields (tos_cms_id, dob, username, first/last name, redirect_uri)
        val regForms = extractFormMap(registerChunk ?: raw)
        regForms["tos_cms_id"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(tosCmsId = it) }
        regForms["username"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(username = it) }
        regForms["date_of_birth"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(dateOfBirth = it) }
        regForms["first_name"]?.let { cfg = cfg.copy(firstName = it) }
        regForms["last_name"]?.let { cfg = cfg.copy(lastName = it) }
        regForms["redirect_uri"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(redirectUri = it) }
        regForms["password"]?.takeIf { it.startsWith("#PWD_BROWSER:") }?.let {
            cfg = cfg.copy(encryptedPassword = it)
        }
        return cfg
    }

    fun buildNumberMetaV165Session(
        config: NumberMetaV165Config,
        allowEmptyCookie: Boolean = false,
        cloneProfile: CloneModeHelper.CloneDeviceProfile? = null
    ): NumberMetaV165Session? {
        val ck = normalizeV165Cookie(config.cookie)
        if (ck.isEmpty() && !allowEmptyCookie) return null
        val uaProfile = if (config.customUserAgent.isNotBlank()) {
            V165UserAgentProfile(
                userAgent = config.customUserAgent,
                secChUa = config.customSecChUa.ifBlank {
                    cloneProfile?.secChUa
                        ?: "\"Not-A.Brand\";v=\"99\", \"Android WebView\";v=\"157\", \"Chromium\";v=\"157\""
                }
            )
        } else if (cloneProfile != null) {
            V165UserAgentProfile(
                userAgent = cloneProfile.userAgent,
                secChUa = cloneProfile.secChUa
            )
        } else {
            generateRandomV165UserAgentProfile()
        }
        val uname = generateRandomV165Username()
        val (fName, lName) = generateRandomV165NamePair(uname)
        return NumberMetaV165Session(
            config = config.copy(cookie = ck),
            cookieStr = ck,
            userAgent = uaProfile.userAgent,
            secChUa = uaProfile.secChUa,
            generatedUsername = uname,
            generatedDob = generateRandomV165Dob(),
            generatedFirstName = fName,
            generatedLastName = lName,
            generatedCsi = generateRandomV165Base64UrlToken(24),
            cloneProfile = cloneProfile
        )
    }

    fun syncV165SessionWithManualCookie(
        sess: NumberMetaV165Session,
        httpClient: OkHttpClient? = null
    ): Boolean {
        return try {
            val baseClient = httpClient ?: MetaHttpUtil.client
            val noRedirectClient = baseClient.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()

            val wf = newUuid()
            val appId = sess.config.sourceAppId.ifBlank { "1302642031697155" }
            val oidcUrl = buildDynamicV165OidcUrl(appId, wf)

            val cp = sess.cloneProfile
            val h = LinkedHashMap<String, String>()
            h["User-Agent"] = sess.userAgent
            h["Accept"] = "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8"
            h["Accept-Encoding"] = "gzip, deflate"
            h["sec-ch-ua-platform"] = "\"Android\""
            h["sec-ch-ua"] = sess.secChUa
            h["sec-ch-ua-mobile"] = "?1"
            if (cp != null) {
                h["sec-ch-ua-model"] = cp.secChUaModel
                h["sec-ch-ua-platform-version"] = cp.secChUaPlatformVersion
            }
            h["sec-ch-prefers-color-scheme"] = "light"
            h["upgrade-insecure-requests"] = "1"
            if (cp == null) {
                h["x-requested-with"] = "mark.via.gp"
            }
            h["sec-fetch-site"] = "none"
            h["sec-fetch-mode"] = "navigate"
            h["sec-fetch-user"] = "?1"
            h["sec-fetch-dest"] = "document"
            h["accept-language"] = cp?.acceptLanguage ?: "en-US,en;q=0.9"

            var currentUrl = oidcUrl
            var finalResp: MetaHttpUtil.Response? = null
            for (hop in 0 until 8) {
                val http = MetaHttpUtil(noRedirectClient)
                http.cookieHeader = sess.cookieStr
                val hopResp = http.get(currentUrl, h)
                mergeV165ResponseCookies(sess, hopResp.headers)
                if (hopResp.code in 300..399) {
                    val loc = hopResp.headers.entries
                        .firstOrNull { it.key.equals("Location", ignoreCase = true) }
                        ?.value?.firstOrNull()?.trim().orEmpty()
                    if (loc.isEmpty()) {
                        finalResp = hopResp
                        break
                    }
                    val resolved = java.net.URI(currentUrl).resolve(loc).toString()
                    currentUrl = resolved
                    h["sec-fetch-site"] = "same-origin"
                    continue
                }
                finalResp = hopResp
                break
            }

            val r = finalResp ?: return false
            if (r.code !in 200..299 || r.body.isBlank()) return false

            val html = r.body
            val resolvedFinalUrl = r.finalUrl.ifBlank { currentUrl }
            val extractedWf = Regex("[?&]waterfall_id=([0-9a-fA-F-]{36})")
                .find(resolvedFinalUrl)?.groupValues?.getOrNull(1)
                ?.takeIf { it.isNotEmpty() } ?: wf
            val resolvedReferer = if (resolvedFinalUrl.contains("waterfall_id=", ignoreCase = true)) {
                resolvedFinalUrl
            } else {
                sess.config.referer.ifBlank { V165_DEFAULT_REFERER }
            }

            val fallbackCsi = if (sess.config.hasCustomCurl && sess.config.csi.isNotBlank()) {
                sess.config.csi
            } else {
                sess.generatedCsi
            }
            val fallbackRegIntegrity = sess.config.regIntegrity.ifBlank { V165_DEFAULT_REG_INTEGRITY }
            var cfg = sess.config.copy(
                waterfallId = extractedWf,
                redirectUri = oidcUrl,
                referer = resolvedReferer,
                csi = fallbackCsi,
                regIntegrity = fallbackRegIntegrity
            )

            val foundLsd = listOf(
                Regex("\"LSD\",\\[],\\{\"token\":\"([^\"]+)\"\\}"),
                Regex("name=\"lsd\"\\s+value=\"([^\"]+)\""),
                Regex("\"lsd\"\\s*:\\s*\"([^\"]+)\"")
            ).firstNotNullOfOrNull { it.find(html)?.groupValues?.getOrNull(1)?.takeIf { t -> t.isNotEmpty() } }
            if (!foundLsd.isNullOrEmpty()) {
                cfg = cfg.copy(lsd = foundLsd, jazoest = calcV165Jazoest(foundLsd))
            }

            Regex("\"jazoest\"\\s*:\\s*\"?(\\d{4,8})\"?").find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let {
                cfg = cfg.copy(jazoest = it)
            }
            Regex("\"(?:csi|clientSessionId)\"\\s*:\\s*\"([A-Za-z0-9_-]{12,48})\"")
                .find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let {
                    cfg = cfg.copy(csi = it)
                }
            listOf(
                Regex("\"(?:reg_integrity|regIntegrity)\"\\s*:\\s*\"([^\"]+\\|kregenc)\""),
                Regex("\"([A-Za-z0-9_-]{80,}\\|kregenc)\"")
            ).firstNotNullOfOrNull { it.find(html)?.groupValues?.getOrNull(1)?.takeIf { t -> t.isNotEmpty() } }?.let {
                cfg = cfg.copy(regIntegrity = it)
            }

            Regex("\"(?:__spin_r|client_revision)\":(\\d+)").find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let {
                cfg = cfg.copy(rev = it, spinR = it)
            }
            Regex("\"__spin_t\":(\\d+)").find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let {
                cfg = cfg.copy(spinT = it)
            }
            Regex("\"(?:__)?hsi\":\"(\\d+)\"").find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let {
                cfg = cfg.copy(hsi = it)
            }
            Regex("\"haste_session\":\"([^\"]+)\"").find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let {
                cfg = cfg.copy(hs = it)
            }
            Regex("\"(?:entry_nonce|entryNonce|x-fb-entry-nonce|x_fb_entry_nonce)\"\\s*:\\s*\"([A-Za-z0-9_-]{4,32})\"")
                .find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let {
                    cfg = cfg.copy(xFbEntryNonce = it)
                }
            Regex("\"tos_cms_id\"\\s*:\\s*\"?(\\d{8,24})\"?")
                .find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let {
                    cfg = cfg.copy(tosCmsId = it)
                }
            if (!sess.cookieStr.contains("meta_csrf=")) {
                Regex("\"meta_csrf\"\\s*:\\s*\"([A-Za-z0-9_-]{12,64})\"")
                    .find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let { csrf ->
                        sess.cookieStr = MetaHttpUtil.mergeCookies(sess.cookieStr, mapOf("meta_csrf" to csrf))
                    }
            }

            sess.config = cfg
            !foundLsd.isNullOrEmpty()
        } catch (_: Exception) {
            false
        }
    }

    private fun buildV165Headers(sess: NumberMetaV165Session): LinkedHashMap<String, String> {
        val cp = sess.cloneProfile
        val h = LinkedHashMap<String, String>()
        h["User-Agent"] = sess.userAgent
        h["Accept"] = "*/*"
        h["Accept-Encoding"] = "gzip, deflate"
        h["Content-Type"] = "application/x-www-form-urlencoded"
        h["sec-ch-ua-full-version-list"] = cp?.secChUaFullVersionList ?: ""
        h["sec-ch-ua-platform"] = "\"Android\""
        h["sec-ch-ua"] = sess.secChUa
        h["sec-ch-ua-model"] = cp?.secChUaModel ?: "\"\""
        h["sec-ch-ua-mobile"] = "?1"
        h["x-asbd-id"] = "359341"
        h["x-fb-entry-nonce"] = sess.config.xFbEntryNonce
        h["x-fb-lsd"] = sess.config.lsd
        h["sec-ch-prefers-color-scheme"] = "light"
        h["sec-ch-ua-platform-version"] = cp?.secChUaPlatformVersion ?: "\"\""
        h["origin"] = "https://auth.meta.com"
        if (cp == null) {
            h["x-requested-with"] = "mark.via.gp"
        }
        h["sec-fetch-site"] = "same-origin"
        h["sec-fetch-mode"] = "cors"
        h["sec-fetch-dest"] = "empty"
        h["referer"] = sess.config.referer
        h["accept-language"] = cp?.acceptLanguage ?: "en-US,en;q=0.9"
        h["priority"] = "u=1, i"
        return h
    }

    private fun mergeV165ResponseCookies(sess: NumberMetaV165Session, headers: Map<String, List<String>>?) {
        if (headers == null) return
        val incoming = MetaHttpUtil.collectCookies(headers)
            .filterValues { it.isNotEmpty() && !it.equals("deleted", ignoreCase = true) }
        if (incoming.isNotEmpty()) {
            sess.cookieStr = MetaHttpUtil.mergeCookies(sess.cookieStr, incoming)
        }
    }

    private fun parseV165MetaApiResult(code: Int, rawBody: String, requireSuccessFlag: Boolean): MuseStepResult {
        if (code >= 400) {
            val hint = if (code == 500 && rawBody.contains("<title>Error</title>", ignoreCase = true)) {
                "HTTP 500 (Meta Session/Token Mismatch — fresh Cookie অথবা cURL সেট করুন)"
            } else {
                "HTTP $code: ${rawBody.take(160)}"
            }
            return MuseStepResult(false, hint, rawBody)
        }
        val clean = rawBody.trim().removePrefix("for (;;);").trim()
        if (clean.isEmpty()) {
            return MuseStepResult(false, "Empty Response (HTTP $code)", rawBody)
        }
        val parsed = safeParseJson(clean)
            ?: return MuseStepResult(false, "Invalid JSON: ${clean.take(150)}", rawBody)

        val errCode = parsed.optInt("error", 0)
        val errDesc = parsed.optString("errorDescription", "").ifEmpty {
            parsed.optString("errorSummary", "")
        }.trim()
        if (errCode != 0 || errDesc.isNotEmpty()) {
            val msg = errDesc.ifEmpty { "Error #$errCode" }
            return MuseStepResult(false, msg.take(180), rawBody)
        }

        val payload = parsed.optJSONObject("payload")
        val payloadErr = payload?.optString("error", "").orEmpty().trim()
        val payloadErrDesc = payload?.optString("errorDescription", "").orEmpty().trim()
        if ((payloadErr.isNotEmpty() && payloadErr != "0" && !payloadErr.equals("null", ignoreCase = true)) ||
            payloadErrDesc.isNotEmpty()
        ) {
            return MuseStepResult(false, (payloadErrDesc.ifEmpty { payloadErr }).take(180), rawBody)
        }

        if (payload != null && payload.has("success") && !payload.optBoolean("success", true)) {
            return MuseStepResult(false, "Meta returned success=false", rawBody)
        }
        if (requireSuccessFlag && (payload == null || !payload.optBoolean("success", false))) {
            return MuseStepResult(false, "Send OTP rejected: ${clean.take(140)}", rawBody)
        }
        val uid = payload?.optString("uid", "").orEmpty().ifEmpty {
            payload?.optString("account_id", "").orEmpty()
        }
        val valErrors = payload?.optJSONArray("validation_errors")
        if (valErrors != null && valErrors.length() > 0 && (uid.isEmpty() || uid == "0")) {
            val firstErr = valErrors.opt(0)?.toString().orEmpty()
            return MuseStepResult(false, "Validation Error: ${firstErr.ifEmpty { valErrors.toString() }.take(160)}", rawBody)
        }
        val msg = if (uid.isNotEmpty() && uid != "0") "UID: $uid" else "OK"
        return MuseStepResult(true, msg, rawBody)
    }

    private fun appendV165CommonTail(
        data: LinkedHashMap<String, String>,
        cfg: NumberMetaV165Config,
        reqTag: String,
        dprOverride: String? = null
    ) {
        data["__user"] = "0"
        data["__a"] = "1"
        data["__req"] = reqTag
        data["__hs"] = cfg.hs
        data["dpr"] = dprOverride ?: "2"
        data["__ccg"] = "EXCELLENT"
        data["__rev"] = cfg.rev
        data["__s"] = cfg.sParam
        data["__hsi"] = cfg.hsi
        data["__dyn"] = cfg.dyn
        data["__csr"] = cfg.csr
        data["__hsdp"] = cfg.hsdp
        data["__hblp"] = cfg.hblp
        data["__sjsp"] = cfg.sjsp
        data["__comet_req"] = "33"
        data["lsd"] = cfg.lsd
        data["jazoest"] = cfg.jazoest
        data["__spin_r"] = cfg.spinR
        data["__spin_b"] = "trunk"
        data["__spin_t"] = cfg.spinT
        data["__jssesw"] = "1"
    }

    fun buildV165PasswordEnvelope(
        customPassword: String,
        nowEpochSec: Long = System.currentTimeMillis() / 1000L
    ): String {
        val plainPwd = customPassword.trim()
        return when {
            plainPwd.startsWith("#PWD_BROWSER:0:") -> plainPwd
            plainPwd.startsWith("#PWD_BROWSER:") -> {
                val lastColon = plainPwd.lastIndexOf(':')
                val rawSecret = if (lastColon >= 0) plainPwd.substring(lastColon + 1) else plainPwd
                "#PWD_BROWSER:0:$nowEpochSec:$rawSecret"
            }
            plainPwd.isNotEmpty() -> "#PWD_BROWSER:0:$nowEpochSec:$plainPwd"
            else -> "#PWD_BROWSER:0:$nowEpochSec:MySecret@123"
        }
    }

    fun buildStage1OidcEntryUrl(sess: NumberMetaV165Session): String {
        val wf = newUuid()
        val appId = sess.config.sourceAppId.ifBlank { "1302642031697155" }
        val url = buildDynamicV165OidcUrl(appId, wf)
        sess.config = sess.config.copy(waterfallId = wf, redirectUri = url)
        return url
    }

    fun parseV165FormUrlEncoded(rawBody: String): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        if (rawBody.isBlank()) return map
        for (pair in rawBody.split("&")) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            try {
                if (eq > 0) {
                    val k = java.net.URLDecoder.decode(pair.substring(0, eq), "UTF-8")
                    val v = java.net.URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
                    map[k] = v
                } else {
                    val k = java.net.URLDecoder.decode(pair, "UTF-8")
                    if (k.isNotEmpty()) map[k] = ""
                }
            } catch (_: Exception) {
            }
        }
        return map
    }

    fun applyCapturedV165SendCode(
        sess: NumberMetaV165Session,
        code: Int,
        responseText: String,
        headersJson: String,
        formBody: String,
        pageHref: String
    ): MuseStepResult {
        var cfg = sess.config
        try {
            val hObj = safeParseJson(headersJson)
            hObj?.optString("x-fb-entry-nonce", "")?.trim()?.takeIf { it.isNotEmpty() }?.let {
                cfg = cfg.copy(xFbEntryNonce = it)
            }
            hObj?.optString("x-fb-lsd", "")?.trim()?.takeIf { it.isNotEmpty() }?.let {
                cfg = cfg.copy(lsd = it, jazoest = calcV165Jazoest(it))
            }
        } catch (_: Exception) {
        }

        val form = parseV165FormUrlEncoded(formBody)
        form["lsd"]?.takeIf { it.isNotEmpty() }?.let {
            cfg = cfg.copy(lsd = it, jazoest = calcV165Jazoest(it))
        }
        form["jazoest"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(jazoest = it) }
        form["csi"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(csi = it) }
        form["reg_integrity"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(regIntegrity = it) }
        form["waterfall_id"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(waterfallId = it) }
        form["source_app_id"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(sourceAppId = it) }
        form["__hs"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(hs = it) }
        form["__rev"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(rev = it) }
        form["__s"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(sParam = it) }
        form["__hsi"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(hsi = it) }
        form["__dyn"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(dyn = it) }
        form["__csr"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(csr = it) }
        form["__hsdp"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(hsdp = it) }
        form["__hblp"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(hblp = it) }
        form["__sjsp"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(sjsp = it) }
        form["__spin_r"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(spinR = it) }
        form["__spin_t"]?.takeIf { it.isNotEmpty() }?.let { cfg = cfg.copy(spinT = it) }

        if (pageHref.isNotBlank()) {
            cfg = cfg.copy(referer = pageHref)
            try {
                val uri = android.net.Uri.parse(pageHref)
                uri.getQueryParameter("redirect_uri")?.takeIf { it.isNotBlank() }?.let {
                    cfg = cfg.copy(redirectUri = it)
                }
                if (form["waterfall_id"].isNullOrBlank()) {
                    uri.getQueryParameter("waterfall_id")?.takeIf { it.isNotBlank() }?.let {
                        cfg = cfg.copy(waterfallId = it)
                    }
                }
            } catch (_: Exception) {
            }
        }

        val res = parseV165MetaApiResult(code, responseText, requireSuccessFlag = true)
        if (res.ok) {
            val clean = responseText.trim().removePrefix("for (;;);").trim()
            val payload = safeParseJson(clean)?.optJSONObject("payload")
            val retReg = payload?.optString("regIntegrity", "")?.trim()
                ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                ?: payload?.optString("reg_integrity", "")?.trim()
                    ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                .orEmpty()
            if (retReg.isNotEmpty()) {
                cfg = cfg.copy(regIntegrity = retReg)
            }
        }
        sess.config = cfg
        return res
    }

    fun buildV165FetchHeadersJson(sess: NumberMetaV165Session, capturedHeadersJson: String = ""): JSONObject {
        val out = JSONObject()
        var asbd = "359341"
        var nonce = sess.config.xFbEntryNonce
        var lsd = sess.config.lsd
        try {
            val h = safeParseJson(capturedHeadersJson)
            h?.optString("x-asbd-id", "")?.trim()?.takeIf { it.isNotEmpty() }?.let { asbd = it }
            h?.optString("x-fb-entry-nonce", "")?.trim()?.takeIf { it.isNotEmpty() }?.let { nonce = it }
            h?.optString("x-fb-lsd", "")?.trim()?.takeIf { it.isNotEmpty() }?.let { lsd = it }
        } catch (_: Exception) {
        }
        out.put("Accept", "*/*")
        out.put("Content-Type", "application/x-www-form-urlencoded")
        out.put("x-asbd-id", asbd)
        if (nonce.isNotBlank()) out.put("x-fb-entry-nonce", nonce)
        if (lsd.isNotBlank()) out.put("x-fb-lsd", lsd)
        return out
    }

    fun buildV165ConfirmFormMap(
        sess: NumberMetaV165Session,
        email: String,
        otp: String,
        regionCode: String
    ): LinkedHashMap<String, String> {
        val cfg = sess.config
        val nowSec = System.currentTimeMillis() / 1000.0
        val data = LinkedHashMap<String, String>()
        data["caa_event_flow"] = "ntm"
        data["entry_point"] = "login_home"
        data["event_client_time"] = String.format(Locale.US, "%.3f", nowSec)
        data["is_kadabra_zero"] = "false"
        data["reg_navigation_flow_name"] = cfg.regNavFlowName
        data["regulation_jurisdiction"] = "[\"$regionCode\"]"
        data["confirmation_code"] = otp
        data["contact_point"] = email
        data["contact_point_type"] = "EMAIL_ADDRESS"
        data["csi"] = cfg.csi.ifBlank { sess.generatedCsi }
        data["reg_integrity"] = cfg.regIntegrity.ifBlank { V165_DEFAULT_REG_INTEGRITY }
        data["source_app_id"] = cfg.sourceAppId
        data["waterfall_id"] = cfg.waterfallId
        val dprStr = sess.cloneProfile?.dpr?.toString()?.removeSuffix(".0")
        appendV165CommonTail(data, cfg, "l", dprStr)
        return data
    }

    fun parseV165ConfirmResultAndUpdate(
        sess: NumberMetaV165Session,
        code: Int,
        body: String
    ): MuseStepResult {
        val res = parseV165MetaApiResult(code, body, requireSuccessFlag = false)
        if (res.ok) {
            val clean = body.trim().removePrefix("for (;;);").trim()
            val payload = safeParseJson(clean)?.optJSONObject("payload")
            val returnedRegIntegrity = payload?.optString("regIntegrity", "")?.trim()
                ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                ?: payload?.optString("reg_integrity", "")?.trim()
                    ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                ?: Regex("\"reg_?[iI]ntegrity\"\\s*:\\s*\"([^\"]+\\|kregenc)\"")
                    .find(clean)?.groupValues?.getOrNull(1)?.trim()
                    .orEmpty()
            if (returnedRegIntegrity.isNotEmpty() && !returnedRegIntegrity.equals("null", ignoreCase = true)) {
                sess.config = sess.config.copy(regIntegrity = returnedRegIntegrity)
            }
        }
        return res
    }

    fun buildV165KadabraFormMap(
        sess: NumberMetaV165Session,
        email: String,
        regionCode: String,
        customPassword: String
    ): LinkedHashMap<String, String> {
        val cfg = sess.config
        val nowEpochSec = System.currentTimeMillis() / 1000L
        val nowSec = System.currentTimeMillis() / 1000.0
        val consentLagSec = 5L + v165Random.nextInt(9)
        val pwdEnvelope = buildV165PasswordEnvelope(customPassword, nowEpochSec)
        val dobToSend = if (cfg.hasCustomCurl && cfg.dateOfBirth.isNotBlank() && cfg.dateOfBirth != "2002-11-30") {
            cfg.dateOfBirth
        } else {
            sess.generatedDob.ifBlank { generateRandomV165Dob() }
        }

        val data = LinkedHashMap<String, String>()
        data["client_consent_timestamp"] = (nowEpochSec - consentLagSec).toString()
        data["nta_disclosures_summary_cms_id"] = ""
        data["tos_cms_id"] = cfg.tosCmsId
        data["username"] = cfg.username.ifBlank { "Unused" }
        data["consent_version"] = ""
        data["contact_point"] = email
        data["contact_point_type"] = "EMAIL_ADDRESS"
        data["csi"] = cfg.csi.ifBlank { sess.generatedCsi }
        data["date_of_birth"] = dobToSend
        data["device_id"] = sess.cloneProfile?.deviceUuid ?: ""
        data["fb_encrypted_access_token"] = ""
        data["fb_oidc_access_token"] = ""
        data["first_name"] = cfg.firstName
        data["github_prefill"] = ""
        data["google_id_token"] = ""
        data["has_youth_consent"] = "false"
        data["ig_encrypted_access_token"] = ""
        data["ig_encrypted_auth_header"] = ""
        data["ig_oidc_access_token"] = ""
        data["last_name"] = cfg.lastName
        data["opt_into_marketing"] = "false"
        data["password"] = pwdEnvelope
        data["passwordless_registration"] = "false"
        data["redirect_uri"] = cfg.redirectUri
        data["reg_integrity"] = cfg.regIntegrity.ifBlank { V165_DEFAULT_CURL3_REG_INTEGRITY }
        data["should_save_credentials"] = "true"
        data["source_app_id"] = cfg.sourceAppId
        data["third_party_age_verification_id"] = ""
        data["waterfall_id"] = cfg.waterfallId
        data["caa_event_flow"] = "ntm"
        data["entry_point"] = "login_home"
        data["event_client_time"] = String.format(Locale.US, "%.3f", nowSec)
        data["is_kadabra_zero"] = "false"
        data["reg_navigation_flow_name"] = cfg.regNavFlowName
        data["regulation_jurisdiction"] = "[\"$regionCode\"]"
        data["qpl_join_id"] = "f" + randHex(16)
        val dprStr = sess.cloneProfile?.dpr?.toString()?.removeSuffix(".0")
        appendV165CommonTail(data, cfg, "z", dprStr)
        return data
    }

    fun parseV165KadabraResult(code: Int, body: String): MuseStepResult =
        parseV165MetaApiResult(code, body, requireSuccessFlag = false)

    // Curl 1: POST https://auth.meta.com/api/verify-first/send-code/
    fun v165SendCode(
        sess: NumberMetaV165Session,
        email: String,
        httpClient: OkHttpClient? = null
    ): MuseStepResult {
        if (MetaCreateRateGuard.isQuotaReached()) {
            MetaCreateRateGuard.simulateNetworkDelay()
            return MuseStepResult(false, MetaCreateRateGuard.authenticDeniedMessage())
        }
        return try {
            val cfg = sess.config
            val http = MetaHttpUtil(httpClient)
            http.cookieHeader = sess.cookieStr
            val nowSec = System.currentTimeMillis() / 1000.0
            val data = LinkedHashMap<String, String>()
            data["caa_event_flow"] = ""
            data["csi"] = cfg.csi.ifBlank { sess.generatedCsi }
            data["event_client_time"] = String.format(Locale.US, "%.3f", nowSec)
            data["waterfall_id"] = cfg.waterfallId
            data["contact_point"] = email
            data["contact_point_type"] = "EMAIL_ADDRESS"
            data["reg_integrity"] = cfg.regIntegrity.ifBlank { V165_DEFAULT_REG_INTEGRITY }
            data["source_app_id"] = cfg.sourceAppId
            val dprStr = sess.cloneProfile?.dpr?.toString()?.removeSuffix(".0")
            appendV165CommonTail(data, cfg, "g", dprStr)

            val r = http.post(V165_SEND_CODE_URL, buildV165Headers(sess), MetaHttpUtil.encodeForm(data))
            mergeV165ResponseCookies(sess, r.headers)
            parseV165MetaApiResult(r.code, r.body, requireSuccessFlag = true)
        } catch (e: Exception) {
            MuseStepResult(false, (e.message ?: "v165 send-code error").take(180))
        }
    }

    // Curl 2: POST https://auth.meta.com/api/verify-first/confirm-code/
    fun v165ConfirmCode(
        sess: NumberMetaV165Session,
        email: String,
        rawOtp: String,
        regionCode: String = "BD",
        httpClient: OkHttpClient? = null
    ): MuseStepResult {
        val otp = rawOtp.trim().replace(Regex("\\D"), "")
        if (otp.length < 4) return MuseStepResult(false, "Invalid OTP")
        return try {
            val http = MetaHttpUtil(httpClient)
            http.cookieHeader = sess.cookieStr
            val data = buildV165ConfirmFormMap(sess, email, otp, regionCode)
            val r = http.post(V165_CONFIRM_CODE_URL, buildV165Headers(sess), MetaHttpUtil.encodeForm(data))
            mergeV165ResponseCookies(sess, r.headers)
            parseV165ConfirmResultAndUpdate(sess, r.code, r.body)
        } catch (e: Exception) {
            MuseStepResult(false, (e.message ?: "v165 confirm-code error").take(180))
        }
    }

    // Curl 3: POST https://auth.meta.com/login/device-based/kadabra-register-save-credentials/
    fun v165KadabraRegister(
        sess: NumberMetaV165Session,
        email: String,
        regionCode: String = "BD",
        customPassword: String = "",
        httpClient: OkHttpClient? = null
    ): MuseStepResult {
        if (!MetaCreateRateGuard.tryAcquireCreateSlot()) {
            MetaCreateRateGuard.simulateNetworkDelay()
            return MuseStepResult(false, MetaCreateRateGuard.authenticDeniedMessage())
        }
        var slotCommitted = false
        return try {
            val http = MetaHttpUtil(httpClient)
            http.cookieHeader = sess.cookieStr
            val data = buildV165KadabraFormMap(sess, email, regionCode, customPassword)
            val r = http.post(V165_KADABRA_REGISTER_URL, buildV165Headers(sess), MetaHttpUtil.encodeForm(data))
            mergeV165ResponseCookies(sess, r.headers)
            val parsed = parseV165KadabraResult(r.code, r.body)
            if (parsed.ok) {
                MetaCreateRateGuard.commitCreateSlot()
                slotCommitted = true
            }
            parsed
        } catch (e: Exception) {
            MuseStepResult(false, (e.message ?: "v165 kadabra register error").take(180))
        } finally {
            if (!slotCommitted) {
                MetaCreateRateGuard.releaseCreateSlot()
            }
        }
    }

    private fun normalizeUnicodeDigitsForHorizon10(input: String): String {
        if (input.isEmpty()) return ""
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val digitVal = Character.getNumericValue(ch)
            if (ch !in '0'..'9' && Character.isDigit(ch) && digitVal in 0..9) {
                sb.append(('0'.code + digitVal).toChar())
            } else if (ch == '\u00A0' || ch == '\u2009' || ch == '\u202F') {
                sb.append(' ')
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun extractAllHorizon10OtpCandidates(
        codeExtracted: String,
        subject: String,
        bodyText: String,
        bodyHtml: String,
        htmlPlain: String,
        plain: String
    ): List<String> {
        val out = LinkedHashSet<String>()
        val extraBlocked = setOf("94025", "94304", "10001", "10000", "000000", "111111", "123456", "999999")
        fun addIfValid(raw: String) {
            val clean = normalizeUnicodeDigitsForHorizon10(raw).replace(Regex("[^0-9]"), "")
            if (clean.length in 5..6 && !BLOCKED_OTP_CODES.contains(clean) && !extraBlocked.contains(clean)) {
                out.add(clean)
            }
        }

        val normCodeExt = normalizeUnicodeDigitsForHorizon10(codeExtracted).trim()
        if (normCodeExt.matches(Regex("^\\d{5,6}$"))) addIfValid(normCodeExt)

        // Check styled HTML OTP boxes first (common in Meta/Muse localized emails)
        if (bodyHtml.isNotBlank()) {
            val cleanHtml = normalizeUnicodeDigitsForHorizon10(
                bodyHtml
                    .replace(Regex("(?is)<head[^>]*>.*?</head>"), " ")
                    .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
                    .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
            )
            Regex(
                "(?is)<(?:div|span|td|p|b|strong|h[1-6])[^>]*>\\s*(\\d{6}|\\d{3}[\\s-]\\d{3}|\\d{5})\\s*</(?:div|span|td|p|b|strong|h[1-6])>"
            ).findAll(cleanHtml).forEach { m ->
                addIfValid(m.groupValues[1])
            }
        }

        val sources = listOf(subject, bodyText, htmlPlain, plain)
        for (src in sources) {
            if (src.isBlank()) continue
            val norm = normalizeUnicodeDigitsForHorizon10(src)
            Regex("(?<!\\d)(\\d{6})(?!\\d)").findAll(norm).forEach { addIfValid(it.groupValues[1]) }
            Regex("(?<!\\d)(\\d{3})[\\s-](\\d{3})(?!\\d)").findAll(norm).forEach {
                addIfValid(it.groupValues[1] + it.groupValues[2])
            }
        }
        // Only check 5-digit codes if no 6-digit code was found (avoids picking 5-digit postal codes like 94025)
        if (out.isEmpty()) {
            for (src in sources) {
                if (src.isBlank()) continue
                val norm = normalizeUnicodeDigitsForHorizon10(src)
                Regex("(?<!\\d)(\\d{5})(?!\\d)").findAll(norm).forEach { addIfValid(it.groupValues[1]) }
            }
        }
        return out.toList()
    }

    /**
     * Tool #10 (Horizon Meta Pro) multilingual TempMail OTP fetcher.
     * Supports English, French, German, Spanish, Portuguese, Italian, Dutch, Turkish,
     * Russian, Polish, Indonesian, Malay, Vietnamese, Arabic, Hindi, Bengali, Japanese, Korean, Thai, etc.
     */
    fun fetchHorizon10LoginOtpFromTempMail(
        context: Context,
        email: String,
        excludeCodes: Set<String> = emptySet()
    ): DongvanOtpResult {
        return try {
            val (messages, err) = fetchRawTempMailMessages(context, email)
            if (messages == null) {
                return DongvanOtpResult(ok = false, error = err)
            }

            val total = messages.length()
            val tier1Login = mutableListOf<Pair<Long, String>>()
            val tier2MetaAny = mutableListOf<Pair<Long, String>>()
            val tier3InboxFallback = mutableListOf<Pair<Long, String>>()
            val ignoredConfirm = mutableListOf<String>()

            val loginKeywords = listOf(
                "log in", "login", "sign in", "signin", "one-time", "verification code",
                "connexion", "connecter", "code de connexion", "code de vérification",
                "anmeld", "einloggen", "bestätigungscode", "sicherheitscode",
                "iniciar sesión", "inicio de sesión", "código de inicio", "código de verificación",
                "entrar", "fazer login", "código de acesso", "código de verificação",
                "accedi", "accedere", "accesso", "codice di accesso", "codice di verifica",
                "inloggen", "inlogcode", "verificatiecode",
                "giriş", "doğrulama kodu", "kod",
                "вход", "войти", "код для входа", "код подтверждения",
                "logowania", "zalogować", "kod weryfikacyjny",
                "masuk", "kode masuk", "kode verifikasi", "kod log masuk",
                "đăng nhập", "mã đăng nhập", "mã xác minh",
                "লগইন", "কোড", "लॉग इन", "कोड", "تسجيل الدخول", "رمز",
                "ログイン", "コード", "로그인", "코드", "เข้าสู่ระบบ", "รหัส"
            )
            val confirmOnlyKeywords = listOf(
                "confirm your email", "confirm your account",
                "confirmez votre adresse", "confirmer votre adresse",
                "bestätige deine e-mail", "confirma tu correo",
                "confirme seu e-mail", "conferma il tuo indirizzo",
                "password reset", "reset the password", "reset your password",
                "réinitialiser votre mot de passe", "passwort zurücksetzen"
            )

            for (i in 0 until total) {
                val item = messages.optJSONObject(i) ?: continue
                val fromRaw = item.optString("from", "")
                val fromAddr = extractFromAddress(fromRaw)
                val fromJoined = listOf(
                    fromAddr,
                    fromRaw,
                    item.optString("from_address", ""),
                    item.optString("from_name", "")
                ).joinToString(" ").lowercase(Locale.US)
                val subject = item.optString("subject", "")
                val codeExtracted = item.optString("code_extracted", item.optString("code", ""))
                val bodyText = item.optString("body_text", item.optString("text", item.optString("content", "")))
                val bodyHtml = item.optString("html", item.optString("body_html", ""))
                val htmlPlain = stripHtmlToText(bodyHtml)
                val rawBody = listOf(
                    bodyText,
                    htmlPlain,
                    item.optString("snippet", ""),
                    item.optString("message", ""),
                    item.optString("body", "")
                ).filter { it.isNotBlank() }.joinToString(" ")
                val plain = stripHtmlToText(rawBody)
                val subjLow = subject.lowercase(Locale.US)
                val plainLow = plain.lowercase(Locale.US)
                val combinedLow = "$subjLow $plainLow"
                val sortKey = parseTempMailSortKey(item, i, total)

                val codes = extractAllHorizon10OtpCandidates(
                    codeExtracted = codeExtracted,
                    subject = subject,
                    bodyText = bodyText,
                    bodyHtml = bodyHtml,
                    htmlPlain = htmlPlain,
                    plain = plain
                )
                if (codes.isEmpty()) continue

                val isMetaMail = isMetaOrMuseMail(fromJoined, subjLow, plainLow) ||
                    combinedLow.contains("meta") ||
                    combinedLow.contains("horizon") ||
                    combinedLow.contains("oculus") ||
                    combinedLow.contains("muse")

                val hasLoginKeyword = loginKeywords.any { combinedLow.contains(it) } ||
                    (subjLow.contains("code") && !confirmOnlyKeywords.any { subjLow.contains(it) })
                val isConfirmOrReset = confirmOnlyKeywords.any { combinedLow.contains(it) } && !hasLoginKeyword

                if (isConfirmOrReset) {
                    codes.forEach { ignoredConfirm.add(it) }
                    // Still keep in lowest fallback tier ONLY if nothing else exists and it's a 6-digit code
                    for (c in codes) {
                        if (c.length == 6) tier3InboxFallback.add((sortKey - 5_000_000L) to c)
                    }
                    continue
                }

                for (c in codes) {
                    when {
                        isMetaMail && hasLoginKeyword -> tier1Login.add(sortKey to c)
                        isMetaMail -> tier2MetaAny.add(sortKey to c)
                        else -> tier3InboxFallback.add(sortKey to c)
                    }
                }
            }

            val orderedAll = LinkedHashSet<String>()
            tier1Login.sortedByDescending { it.first }.forEach { orderedAll.add(it.second) }
            tier2MetaAny.sortedByDescending { it.first }.forEach { orderedAll.add(it.second) }
            tier3InboxFallback.sortedByDescending { it.first }.forEach { orderedAll.add(it.second) }

            val allList = orderedAll.toList()
            val chosen = allList.firstOrNull { !excludeCodes.contains(it) } ?: ""
            DongvanOtpResult(
                ok = true,
                loginOtp = chosen,
                allLoginOtps = allList,
                ignoredConfirmCodes = ignoredConfirm,
                totalMessages = total
            )
        } catch (e: Exception) {
            DongvanOtpResult(ok = false, error = e.message ?: "Horizon10 OTP fetch error")
        }
    }

    data class BatchMailMessage(
        val subject: String,
        val from: String,
        val otpCodes: List<String>,
        val bodyText: String,
        val sortTimeMs: Long
    )

    fun fetchAllParsedMessagesFromTempMail(
        context: Context,
        email: String
    ): Pair<List<BatchMailMessage>?, String> {
        return try {
            val (messages, err) = fetchRawTempMailMessages(context, email)
            if (messages == null) return null to err
            val total = messages.length()
            val list = mutableListOf<BatchMailMessage>()
            for (i in 0 until total) {
                val item = messages.optJSONObject(i) ?: continue
                val fromRaw = item.optString("from", item.optString("from_address", "")).trim()
                val subject = item.optString("subject", "").ifBlank {
                    AppLanguageManager.trMeta("No Subject", "কোনো বিষয় নেই")
                }
                val codeExtracted = item.optString("code_extracted", item.optString("code", "")).trim()
                val bodyText = item.optString("body_text", item.optString("text", item.optString("content", "")))
                val bodyHtml = item.optString("html", item.optString("body_html", ""))
                val htmlPlain = stripHtmlToText(bodyHtml)
                val rawBody = listOf(
                    bodyText,
                    htmlPlain,
                    item.optString("snippet", ""),
                    item.optString("message", ""),
                    item.optString("body", "")
                ).filter { it.isNotBlank() }.joinToString("\n")
                val plain = stripHtmlToText(rawBody)
                    .replace(Regex("[ \\t]+"), " ")
                    .replace(Regex("\\n{3,}"), "\n\n")
                    .trim()
                val codes = extractAllHorizon10OtpCandidates(
                    codeExtracted = codeExtracted,
                    subject = subject,
                    bodyText = bodyText,
                    bodyHtml = bodyHtml,
                    htmlPlain = htmlPlain,
                    plain = plain
                )
                val sortKey = parseTempMailSortKey(item, i, total)
                list.add(
                    BatchMailMessage(
                        subject = subject,
                        from = fromRaw,
                        otpCodes = codes,
                        bodyText = plain.ifBlank { AppLanguageManager.trMeta("(No text content)", "(কোনো টেক্সট নেই)") },
                        sortTimeMs = sortKey
                    )
                )
            }
            list.sortByDescending { it.sortTimeMs }
            list to ""
        } catch (e: Exception) {
            null to (e.message ?: AppLanguageManager.trMeta("Inbox fetch error", "ইনবক্স লোড করতে ত্রুটি হয়েছে"))
        }
    }
}


