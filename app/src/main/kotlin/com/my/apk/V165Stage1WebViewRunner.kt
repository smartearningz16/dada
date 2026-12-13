package com.my.apk

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.net.http.SslError
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.HttpAuthHandler
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.webkit.ProfileStore
import androidx.webkit.ProxyConfig as WebKitProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

object V165WebViewShared {

    const val INCOG_PROFILE_PREFIX = "incog_v165_"

    data class IncognitoSessionProfile(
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

    @Volatile
    private var cachedPatched2faScript: String? = null

    fun randomHexId(bytesLen: Int = 32): String {
        val bytes = ByteArray(bytesLen)
        secureRandom.nextBytes(bytes)
        val sb = StringBuilder(bytesLen * 2)
        for (b in bytes) {
            sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
        }
        return sb.toString()
    }

    fun createRandomIncognitoProfile(
        tabSlot: Int = 0,
        overrideUserAgent: String? = null,
        prefix: String = INCOG_PROFILE_PREFIX,
        cloneProfile: CloneModeHelper.CloneDeviceProfile? = null
    ): IncognitoSessionProfile {
        val coreOptions = intArrayOf(4, 6, 8)
        val memOptions = intArrayOf(4, 6, 8)
        val charging = secureRandom.nextBoolean()
        val batteryPct = (32 + secureRandom.nextInt(63)) / 100.0
        val dischargingSec = if (charging) -1 else (4200 + secureRandom.nextInt(14400))
        val quotaMb = 256L + secureRandom.nextInt(320)
        val suffix = randomHexId(6)
        val finalUa = overrideUserAgent?.takeIf { it.isNotBlank() }
            ?: cloneProfile?.userAgent
            ?: MetaCreator.randomV165UserAgentString()
        val hwCores = cloneProfile?.hwConcurrency ?: coreOptions[secureRandom.nextInt(coreOptions.size)]
        val memGb = cloneProfile?.deviceMemoryGb ?: memOptions[secureRandom.nextInt(memOptions.size)]
        val seedVal = if (cloneProfile != null) {
            ((cloneProfile.cipherOrderSeed xor (tabSlot.toLong() * 0x9E3779B9L)) and 0x7FFFFFFFL).coerceAtLeast(1L)
        } else {
            secureRandom.nextLong() and 0x7FFFFFFFL
        }
        return IncognitoSessionProfile(
            profileName = "${prefix}t${tabSlot}_${System.currentTimeMillis()}_$suffix",
            userAgent = finalUa,
            sessionSeed = seedVal,
            hwConcurrency = hwCores,
            deviceMemoryGb = memGb,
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

    fun buildViaBrowserHeaders(
        cloneProfile: CloneModeHelper.CloneDeviceProfile? = null
    ): Map<String, String> {
        if (cloneProfile == null) {
            return mapOf(
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/jxl,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7",
                "Accept-Language" to "en-US,en;q=0.9",
                "DNT" to "1",
                "DPR" to "2",
                "Upgrade-Insecure-Requests" to "1",
                "Sec-CH-Prefers-Color-Scheme" to "light",
                "X-Requested-With" to "mark.via.gp"
            )
        }
        val dprClean = cloneProfile.dpr.toString().removeSuffix(".0")
        return mapOf(
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7",
            "Accept-Language" to cloneProfile.acceptLanguage,
            "DNT" to "1",
            "DPR" to dprClean,
            "Upgrade-Insecure-Requests" to "1",
            "Sec-CH-Prefers-Color-Scheme" to "light"
        )
    }

    fun buildIncognitoStealthJs(
        profile: IncognitoSessionProfile,
        cloneProfile: CloneModeHelper.CloneDeviceProfile? = null
    ): String {
        val dischargingExpr = if (profile.batteryDischargingSec < 0) "Infinity" else profile.batteryDischargingSec.toString()
        val chargingTimeExpr = if (profile.batteryCharging) (900 + (profile.sessionSeed % 2400L)).toString() else "Infinity"
        val primaryLang = cloneProfile?.localeTag ?: "en-US"
        val baseLang = primaryLang.substringBefore('-').ifBlank { "en" }
        val langList = linkedSetOf(primaryLang, baseLang, "en-US", "en").toList()
        val langsJson = langList.joinToString(",") { JSONObject.quote(it) }
        val cloneFingerprintJs = if (cloneProfile == null) {
            ""
        } else {
            val qModel = JSONObject.quote(cloneProfile.model)
            val qAndroidVer = JSONObject.quote("${cloneProfile.androidVersion}.0.0")
            val qFullVer = JSONObject.quote("${cloneProfile.chromeMajor}.${cloneProfile.chromeBuild}")
            val qMajor = JSONObject.quote(cloneProfile.chromeMajor.toString())
            val qGpuVendor = JSONObject.quote(cloneProfile.gpuVendor)
            val qGpuRenderer = JSONObject.quote(cloneProfile.gpuRenderer)
            val qTzId = JSONObject.quote(cloneProfile.timeZoneId)
            val qLocale = JSONObject.quote(cloneProfile.localeTag)
            """
            try {
                var uaBrands = [
                    { brand: 'Not(A:Brand', version: '99' },
                    { brand: 'Google Chrome', version: $qMajor },
                    { brand: 'Chromium', version: $qMajor }
                ];
                var uaFullBrands = [
                    { brand: 'Not(A:Brand', version: '99.0.0.0' },
                    { brand: 'Google Chrome', version: $qFullVer },
                    { brand: 'Chromium', version: $qFullVer }
                ];
                var fakeUaData = {
                    brands: uaBrands,
                    mobile: true,
                    platform: 'Android',
                    getHighEntropyValues: function(hints) {
                        return Promise.resolve({
                            architecture: '',
                            bitness: '',
                            brands: uaBrands,
                            fullVersionList: uaFullBrands,
                            mobile: true,
                            model: $qModel,
                            platform: 'Android',
                            platformVersion: $qAndroidVer,
                            uaFullVersion: $qFullVer,
                            wow64: false
                        });
                    },
                    toJSON: function() {
                        return { brands: uaBrands, mobile: true, platform: 'Android' };
                    }
                };
                Object.defineProperty(navigator, 'userAgentData', {
                    get: function() { return fakeUaData; },
                    configurable: true
                });
            } catch (e) {}
            try {
                var spW = ${cloneProfile.screenWidth};
                var spH = ${cloneProfile.screenHeight};
                var spDpr = ${cloneProfile.dpr};
                var spDepth = ${cloneProfile.colorDepth};
                if (window.screen) {
                    Object.defineProperty(window.screen, 'width', { get: function() { return spW; }, configurable: true });
                    Object.defineProperty(window.screen, 'height', { get: function() { return spH; }, configurable: true });
                    Object.defineProperty(window.screen, 'availWidth', { get: function() { return spW; }, configurable: true });
                    Object.defineProperty(window.screen, 'availHeight', { get: function() { return spH; }, configurable: true });
                    Object.defineProperty(window.screen, 'colorDepth', { get: function() { return spDepth; }, configurable: true });
                    Object.defineProperty(window.screen, 'pixelDepth', { get: function() { return spDepth; }, configurable: true });
                }
                Object.defineProperty(window, 'devicePixelRatio', { get: function() { return spDpr; }, configurable: true });
                Object.defineProperty(window, 'outerWidth', { get: function() { return spW; }, configurable: true });
                Object.defineProperty(window, 'outerHeight', { get: function() { return spH; }, configurable: true });
            } catch (e) {}
            try {
                var cSeed = ${cloneProfile.canvasSeed};
                if (typeof CanvasRenderingContext2D !== 'undefined' && CanvasRenderingContext2D.prototype.getImageData && !window.__cloneCanvasPatched) {
                    window.__cloneCanvasPatched = true;
                    var origGetImageData = CanvasRenderingContext2D.prototype.getImageData;
                    var origToDataURL = HTMLCanvasElement.prototype.toDataURL;
                    var origToBlob = HTMLCanvasElement.prototype.toBlob;
                    var perturbPixels = function(imgData, seedVal) {
                        try {
                            var d = imgData && imgData.data;
                            if (!d || d.length < 4) return imgData;
                            var step = Math.max(4, Math.floor(d.length / 24));
                            for (var idx = 0; idx < d.length; idx += step) {
                                var delta = ((seedVal + idx) % 3) - 1;
                                var nv = d[idx] + delta;
                                if (nv >= 0 && nv <= 255) d[idx] = nv;
                            }
                        } catch (ex) {}
                        return imgData;
                    };
                    CanvasRenderingContext2D.prototype.getImageData = function(sx, sy, sw, sh) {
                        var res = origGetImageData.apply(this, arguments);
                        return perturbPixels(res, cSeed);
                    };
                    HTMLCanvasElement.prototype.toDataURL = function() {
                        try {
                            var ctx = this.getContext && this.getContext('2d');
                            if (ctx && this.width > 0 && this.height > 0 && this.width <= 1024 && this.height <= 1024) {
                                var tmp = document.createElement('canvas');
                                tmp.width = this.width;
                                tmp.height = this.height;
                                var tctx = tmp.getContext('2d');
                                if (tctx) {
                                    tctx.drawImage(this, 0, 0);
                                    var px = origGetImageData.call(tctx, 0, 0, 1, 1);
                                    if (px && px.data && px.data.length >= 4) {
                                        px.data[0] = (px.data[0] ^ (cSeed & 3)) & 255;
                                        px.data[1] = (px.data[1] ^ ((cSeed >> 2) & 3)) & 255;
                                        tctx.putImageData(px, 0, 0);
                                        return origToDataURL.apply(tmp, arguments);
                                    }
                                }
                            }
                        } catch (ex) {}
                        return origToDataURL.apply(this, arguments);
                    };
                    if (typeof origToBlob === 'function') {
                        HTMLCanvasElement.prototype.toBlob = function(cb, type, quality) {
                            try {
                                var ctx = this.getContext && this.getContext('2d');
                                if (ctx && this.width > 0 && this.height > 0 && this.width <= 1024 && this.height <= 1024) {
                                    var tmp = document.createElement('canvas');
                                    tmp.width = this.width;
                                    tmp.height = this.height;
                                    var tctx = tmp.getContext('2d');
                                    if (tctx) {
                                        tctx.drawImage(this, 0, 0);
                                        var px = origGetImageData.call(tctx, 0, 0, 1, 1);
                                        if (px && px.data && px.data.length >= 4) {
                                            px.data[0] = (px.data[0] ^ (cSeed & 3)) & 255;
                                            tctx.putImageData(px, 0, 0);
                                            return origToBlob.call(tmp, cb, type, quality);
                                        }
                                    }
                                }
                            } catch (ex) {}
                            return origToBlob.apply(this, arguments);
                        };
                    }
                }
            } catch (e) {}
            try {
                if (!window.__cloneWebGlPatched) {
                    window.__cloneWebGlPatched = true;
                    var patchGlProto = function(proto) {
                        if (!proto || typeof proto.getParameter !== 'function') return;
                        var origGetParam = proto.getParameter;
                        proto.getParameter = function(pname) {
                            if (pname === 37445) return $qGpuVendor;
                            if (pname === 37446) return $qGpuRenderer;
                            return origGetParam.apply(this, arguments);
                        };
                    };
                    if (typeof WebGLRenderingContext !== 'undefined') patchGlProto(WebGLRenderingContext.prototype);
                    if (typeof WebGL2RenderingContext !== 'undefined') patchGlProto(WebGL2RenderingContext.prototype);
                }
            } catch (e) {}
            try {
                var aSeed = ${cloneProfile.audioSeed};
                if (!window.__cloneAudioPatched) {
                    window.__cloneAudioPatched = true;
                    if (typeof AudioBuffer !== 'undefined' && AudioBuffer.prototype.getChannelData) {
                        var origGetChan = AudioBuffer.prototype.getChannelData;
                        AudioBuffer.prototype.getChannelData = function() {
                            var arr = origGetChan.apply(this, arguments);
                            try {
                                if (arr && arr.length > 0 && !arr.__cloneTainted) {
                                    arr.__cloneTainted = true;
                                    var eps = ((aSeed % 97) + 1) * 1e-7;
                                    arr[0] = arr[0] + eps;
                                    if (arr.length > 7) arr[7] = arr[7] - eps;
                                }
                            } catch (ex) {}
                            return arr;
                        };
                    }
                    if (typeof AnalyserNode !== 'undefined' && AnalyserNode.prototype.getFloatFrequencyData) {
                        var origFreq = AnalyserNode.prototype.getFloatFrequencyData;
                        AnalyserNode.prototype.getFloatFrequencyData = function(arr) {
                            origFreq.apply(this, arguments);
                            try {
                                if (arr && arr.length > 0) arr[0] = arr[0] + (((aSeed % 53) + 1) * 1e-5);
                            } catch (ex) {}
                        };
                    }
                }
            } catch (e) {}
            try {
                if (!window.__cloneTzPatched) {
                    window.__cloneTzPatched = true;
                    var tzOff = ${cloneProfile.tzOffsetMinutes};
                    Date.prototype.getTimezoneOffset = function() { return tzOff; };
                    if (typeof Intl !== 'undefined' && Intl.DateTimeFormat && Intl.DateTimeFormat.prototype.resolvedOptions) {
                        var origResolved = Intl.DateTimeFormat.prototype.resolvedOptions;
                        Intl.DateTimeFormat.prototype.resolvedOptions = function() {
                            var out = origResolved.apply(this, arguments) || {};
                            try {
                                out.timeZone = $qTzId;
                                if (!out.locale) out.locale = $qLocale;
                            } catch (ex) {}
                            return out;
                        };
                    }
                }
            } catch (e) {}
            try {
                if (!window.__cloneRtcGuarded) {
                    window.__cloneRtcGuarded = true;
                    var wrapRtc = function(Ctor) {
                        if (typeof Ctor !== 'function') return Ctor;
                        return function(cfg, constraints) {
                            var safeCfg = cfg ? Object.assign({}, cfg) : {};
                            safeCfg.iceTransportPolicy = 'relay';
                            return new Ctor(safeCfg, constraints);
                        };
                    };
                    if (typeof window.RTCPeerConnection === 'function') {
                        window.RTCPeerConnection = wrapRtc(window.RTCPeerConnection);
                    }
                    if (typeof window.webkitRTCPeerConnection === 'function') {
                        window.webkitRTCPeerConnection = wrapRtc(window.webkitRTCPeerConnection);
                    }
                }
            } catch (e) {}
            """.trimIndent()
        }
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
                    get: function() { return [$langsJson]; },
                    configurable: true
                });
                Object.defineProperty(navigator, 'language', {
                    get: function() { return ${JSONObject.quote(primaryLang)}; },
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
            $cloneFingerprintJs
        })();
        """.trimIndent()
    }

    fun expireRemainingMetaCookies(cm: CookieManager) {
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

    fun deleteIncogProfiles(prefix: String = INCOG_PROFILE_PREFIX) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
        try {
            val store = ProfileStore.getInstance()
            val names = try {
                store.allProfileNames.toList()
            } catch (_: Throwable) {
                emptyList()
            }
            for (name in names) {
                if (name.startsWith(prefix)) {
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

    fun clearWebViewCacheDirsOnly(appContext: Context, executor: ExecutorService, prefix: String = INCOG_PROFILE_PREFIX) {
        try {
            executor.execute {
                try {
                    val dataRoot = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        appContext.dataDir
                    } else {
                        appContext.filesDir.parentFile
                    }
                    val appWebViewDir = if (dataRoot != null) File(dataRoot, "app_webview") else null
                    if (appWebViewDir != null && appWebViewDir.exists()) {
                        appWebViewDir.listFiles()?.forEach { child ->
                            if (child.name.lowercase(Locale.US).contains(prefix)) {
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

    fun loadPatched2faAssetScript(): String {
        cachedPatched2faScript?.let { return it }
        val patched = patchFast2faScript(EmbeddedDexScripts.getRawMetaAi2faScript())
        cachedPatched2faScript = patched
        return patched
    }

    fun patchFast2faScript(raw: String): String {
        var out = raw

        out = out.replace(
            "(Date.now() - processingStartedAt) > 10000",
            "(Date.now() - processingStartedAt) > 7000"
        )
        out = out.replace(
            """    let step5WaitCount = 0;
    let step15ClickedContinueAt = 0;""",
            """    let step5WaitCount = 0;
    let step15ClickedContinueAt = 0;
    let step11SubmitCount = 0;"""
        )
        out = out.replace(
            """    function setStep(s) {
        step = s;
        checkCount = 0;
        chrome.storage.local.set({ 'auto_step': s.toString() });
    }""",
            """    function setStep(s) {
        step = s;
        checkCount = 0;
        if (s !== 11) step11SubmitCount = 0;
        chrome.storage.local.set({ 'auto_step': s.toString() });
    }"""
        )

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
            """        else if (step === 9) {
            const bodyLow = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
            if (bodyLow.includes("add mobile number")) {
                setStep(10);
                checkCount = 0;
                return;
            }
            if (window.location.href.includes("contact_points") || bodyLow.includes("contact info")) {
                const addContactBtn = findClickableByText("add new contact info") || findClickableByText("add a new contact");
                if (addContactBtn) {
                    isProcessing = true;
                    notify2faStatus(9, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Clicking 'Add new contact info'...`);
                    normalClick(addContactBtn);
                    setTimeout(() => {
                        const afterTxt = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
                        if (!afterTxt.includes("add mobile number")) {
                            normalClick(addContactBtn);
                        }
                        setStep(10);
                        isProcessing = false;
                        checkCount = 0;
                    }, 700);
                }
            }
        }
        else if (step === 10) {
            const addMobileBtn = findClickableByText("add mobile number");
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
                const retryAddContact = findClickableByText("add new contact info") || findClickableByText("add a new contact");
                if (retryAddContact) {
                    notify2faStatus(9, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Retrying 'Add new contact info'...`);
                    normalClick(retryAddContact);
                }
            }
        }
        else if (step === 11) {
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
            """        else if (step === 9) {
            const bodyLow = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
            const pass9 = Array.from(document.querySelectorAll('input[type="password"]')).find(isElementVisible);
            if (pass9) {
                isProcessing = true;
                processingStartedAt = Date.now();
                if (pass9.value !== savedPassword) {
                    notify2faStatus(9, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Re-entering password...`);
                    setReactInputValue(pass9, savedPassword);
                }
                setTimeout(() => {
                    const cBtn = findContinueButton() || findNextButton() || findConfirmOrContinueButton();
                    if (cBtn) normalClick(cBtn);
                    setTimeout(() => { isProcessing = false; processingStartedAt = 0; }, 850);
                }, 400);
                return;
            }
            if (Array.from(document.querySelectorAll('input[type="tel"], input[name="phone_number"], input[autocomplete="tel"], input[inputmode="tel"]')).some(isElementVisible)) {
                setStep(11);
                return;
            }
            if (bodyLow.includes("add mobile number") || bodyLow.includes("add a mobile number") || bodyLow.includes("add phone number") || bodyLow.includes("add a phone number")) {
                setStep(10);
                return;
            }
            if (window.location.href.includes("contact_points") || bodyLow.includes("contact info")) {
                const addContactBtn = findClickableByText("add new contact info") ||
                    findClickableByText("add a new contact") ||
                    findClickableByText("add new contact") ||
                    findClickableByText("add contact info") ||
                    findClickableByText("add contact");
                if (addContactBtn) {
                    isProcessing = true;
                    processingStartedAt = Date.now();
                    notify2faStatus(9, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Clicking 'Add new contact info'...`);
                    normalClick(addContactBtn);
                    setTimeout(() => {
                        const afterTxt = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
                        if (!afterTxt.includes("add mobile") && !afterTxt.includes("add phone") && !afterTxt.includes("add a mobile")) {
                            normalClick(addContactBtn);
                        }
                        setStep(10);
                        isProcessing = false;
                        processingStartedAt = 0;
                    }, 700);
                }
            } else if (!bodyLow.includes("loading") && !document.querySelector('[role="progressbar"]') && checkCount >= 10) {
                checkCount = 0;
                chrome.runtime.sendMessage({ action: "NAVIGATE_CONTACT_POINTS" });
            }
        }
        else if (step === 10) {
            const bodyTxt10 = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
            const pass10 = Array.from(document.querySelectorAll('input[type="password"]')).find(isElementVisible);
            if (pass10) {
                isProcessing = true;
                processingStartedAt = Date.now();
                if (pass10.value !== savedPassword) {
                    notify2faStatus(10, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Re-entering password...`);
                    setReactInputValue(pass10, savedPassword);
                }
                setTimeout(() => {
                    const cBtn = findContinueButton() || findNextButton() || findConfirmOrContinueButton();
                    if (cBtn) normalClick(cBtn);
                    setTimeout(() => { isProcessing = false; processingStartedAt = 0; }, 850);
                }, 400);
                return;
            }
            if (Array.from(document.querySelectorAll('input[type="tel"], input[name="phone_number"], input[autocomplete="tel"], input[inputmode="tel"]')).some(isElementVisible)) {
                setStep(11);
                return;
            }
            const addMobileBtn = findClickableByText("add mobile number") ||
                findClickableByText("add a mobile number") ||
                findClickableByText("add phone number") ||
                findClickableByText("add a phone number");
            if (addMobileBtn) {
                isProcessing = true;
                processingStartedAt = Date.now();
                notify2faStatus(10, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Clicking 'Add mobile number'...`);
                normalClick(addMobileBtn);
                setTimeout(() => {
                    setStep(11);
                    isProcessing = false;
                    processingStartedAt = 0;
                }, 600);
            } else if (bodyTxt10.includes("choose account") || bodyTxt10.includes("select account")) {
                setStep(11);
            } else if (checkCount % 4 === 0) {
                const retryAddContact = findClickableByText("add new contact info") ||
                    findClickableByText("add a new contact") ||
                    findClickableByText("add new contact") ||
                    findClickableByText("add contact info") ||
                    findClickableByText("add contact");
                if (retryAddContact) {
                    notify2faStatus(10, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Retrying 'Add new contact info'...`);
                    normalClick(retryAddContact);
                }
            }
        }
        else if (step === 11) {
            const bodyTxt11 = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
            if (bodyTxt11.includes("enter confirmation code") ||
                bodyTxt11.includes("enter the code") ||
                bodyTxt11.includes("we sent a code") ||
                bodyTxt11.includes("check your messages") ||
                bodyTxt11.includes("you added")) {
                notify2faStatus(11, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Number Added -> Starting Auth App 2FA...`);
                capturedSecretKey = '';
                authAppOtpSubmittedAt = 0;
                chrome.storage.local.set({ 'captured_secret_key': '' });
                setStep(12);
                chrome.runtime.sendMessage({ action: "NAVIGATE_2FA" });
                return;
            }
            const pass11 = Array.from(document.querySelectorAll('input[type="password"]')).find(isElementVisible);
            if (pass11) {
                isProcessing = true;
                processingStartedAt = Date.now();
                if (pass11.value !== savedPassword) {
                    notify2faStatus(11, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Password re-auth (Add Number)...`);
                    setReactInputValue(pass11, savedPassword);
                }
                setTimeout(() => {
                    const cBtn = findContinueButton() || findNextButton() || findConfirmOrContinueButton();
                    if (cBtn) normalClick(cBtn);
                    setTimeout(() => { isProcessing = false; processingStartedAt = 0; }, 900);
                }, 400);
                return;
            }
            const checkboxes11 = Array.from(document.querySelectorAll('[role="checkbox"], input[type="checkbox"]')).filter(cb => {
                if (!isElementVisible(cb)) return false;
                if (cb.disabled || cb.getAttribute('aria-disabled') === 'true') return false;
                const isChecked = cb.tagName === 'INPUT' ? !!cb.checked : (cb.getAttribute('aria-checked') === 'true');
                return !isChecked;
            });
            if (checkboxes11.length > 0) {
                isProcessing = true;
                processingStartedAt = Date.now();
                notify2faStatus(11, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Selecting account for Mobile...`);
                checkboxes11.forEach(cb => normalClick(cb));
                setTimeout(() => { isProcessing = false; processingStartedAt = 0; }, 450);
                return;
            }
            const phoneInput = Array.from(document.querySelectorAll('input[type="tel"], input[name="phone_number"], input[autocomplete="tel"], input[inputmode="tel"]')).find(isElementVisible) ||
                Array.from(document.querySelectorAll('input[type="text"], input:not([type])')).find(inp => {
                    if (!isElementVisible(inp)) return false;
                    const ph = (inp.getAttribute('placeholder') || inp.getAttribute('aria-label') || '').toLowerCase();
                    return ph.includes('phone') || ph.includes('mobile') || ph.includes('number') || bodyTxt11.includes("add mobile") || bodyTxt11.includes("add a mobile") || bodyTxt11.includes("add phone");
                });
            if (phoneInput) {
                isProcessing = true;
                processingStartedAt = Date.now();
                const hasErr11 = bodyTxt11.includes("valid phone") || bodyTxt11.includes("invalid") || bodyTxt11.includes("try another") || bodyTxt11.includes("couldn't") || bodyTxt11.includes("something went wrong") || bodyTxt11.includes("unable") || bodyTxt11.includes("already");
                if (hasErr11) {
                    step11SubmitCount++;
                    if (step11SubmitCount === 1 && current2FAPhone && !current2FAPhone.startsWith('+')) {
                        const withPlus = '+' + current2FAPhone.replace(/^\+/, '');
                        current2FAPhone = withPlus;
                        chrome.storage.local.set({ 'current_2fa_phone': withPlus });
                        notify2faStatus(11, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Retrying Mobile (+): ${'$'}{withPlus}`);
                        setReactInputValue(phoneInput, withPlus);
                    } else {
                        const fresh11 = generateRandomCountryNumber().replace(/^\+/, '');
                        const finalRetry = (step11SubmitCount % 2 === 1) ? ('+' + fresh11) : fresh11;
                        current2FAPhone = finalRetry;
                        chrome.storage.local.set({ 'current_2fa_phone': finalRetry });
                        notify2faStatus(11, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Retrying New Mobile: ${'$'}{finalRetry}`);
                        setReactInputValue(phoneInput, finalRetry);
                    }
                } else {
                    const numToUse = (current2FAPhone || generateRandomCountryNumber()).replace(/^\+/, '');
                    const displayNum = (current2FAPhone && current2FAPhone.startsWith('+')) ? current2FAPhone : numToUse;
                    current2FAPhone = displayNum;
                    chrome.storage.local.set({ 'current_2fa_phone': displayNum });
                    if (!phoneInput.value || phoneInput.value.trim() !== displayNum) {
                        notify2faStatus(11, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Adding Mobile: ${'$'}{displayNum}`);
                        setReactInputValue(phoneInput, displayNum);
                    }
                }
                setTimeout(() => {
                    const nextBtn = findNextButton() || findConfirmOrContinueButton() || findContinueButton();
                    if (nextBtn && !nextBtn.disabled && nextBtn.getAttribute('aria-disabled') !== 'true') {
                        step11SubmitCount++;
                        normalClick(nextBtn);
                        setTimeout(() => {
                            const afterLow11 = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
                            const confirmed11 = afterLow11.includes("enter confirmation code") ||
                                afterLow11.includes("enter the code") ||
                                afterLow11.includes("we sent a code") ||
                                afterLow11.includes("check your messages") ||
                                afterLow11.includes("you added");
                            const stillTel11 = Array.from(document.querySelectorAll('input[type="tel"], input[name="phone_number"], input[autocomplete="tel"], input[inputmode="tel"]')).some(isElementVisible);
                            if (confirmed11 || (!stillTel11 && afterLow11.includes("contact info") && /\+\d{6,}/.test(afterLow11))) {
                                notify2faStatus(11, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Mobile Added -> Starting Auth App 2FA...`);
                                capturedSecretKey = '';
                                authAppOtpSubmittedAt = 0;
                                chrome.storage.local.set({ 'captured_secret_key': '' });
                                setStep(12);
                                chrome.runtime.sendMessage({ action: "NAVIGATE_2FA" });
                            } else if (step11SubmitCount >= 6) {
                                notify2faStatus(11, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Starting Auth App 2FA...`);
                                capturedSecretKey = '';
                                authAppOtpSubmittedAt = 0;
                                chrome.storage.local.set({ 'captured_secret_key': '' });
                                setStep(12);
                                chrome.runtime.sendMessage({ action: "NAVIGATE_2FA" });
                            }
                            isProcessing = false;
                            processingStartedAt = 0;
                        }, 1800);
                    } else {
                        isProcessing = false;
                        processingStartedAt = 0;
                    }
                }, 650);
            } else {
                const subNextBtn = findNextButton() || findContinueButton() || findConfirmOrContinueButton() || findClickableByText("confirm") || findClickableByText("done") || findClickableByText("close");
                if (subNextBtn && !subNextBtn.disabled && subNextBtn.getAttribute('aria-disabled') !== 'true') {
                    isProcessing = true;
                    processingStartedAt = Date.now();
                    notify2faStatus(11, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Confirming Mobile Step...`);
                    normalClick(subNextBtn);
                    setTimeout(() => { isProcessing = false; processingStartedAt = 0; }, 1100);
                } else if (checkCount >= 10 && bodyTxt11.includes("contact info") && !bodyTxt11.includes("add mobile") && !bodyTxt11.includes("add a mobile")) {
                    if (/\+\d{6,}/.test(bodyTxt11)) {
                        capturedSecretKey = '';
                        authAppOtpSubmittedAt = 0;
                        chrome.storage.local.set({ 'captured_secret_key': '' });
                        setStep(12);
                        chrome.runtime.sendMessage({ action: "NAVIGATE_2FA" });
                    } else {
                        setStep(9);
                    }
                }
            }
        }"""
        )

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

        out = out.replace(
            """const exactTargets = ['delete', 'delete email', 'yes, delete', 'remove'];""",
            """const exactTargets = ['delete', 'delete email', 'delete email address', 'yes, delete', 'remove', 'remove email', 'remove email address', 'yes, remove', 'confirm delete'];"""
        )
        out = out.replace(
            """        else if (step === 13) {
            removeSecretBanner();
            const bodyTxt13 = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
            if (Array.from(document.querySelectorAll('input[type="password"]')).some(isElementVisible)) {
                setStep(16);
                return;
            }
            if (findDeleteConfirmButton()) {
                setStep(15);
                return;
            }
            const existingDelBtn = findClickableByText("delete email address") || findClickableByText("delete email");
            if (existingDelBtn && !existingDelBtn.closest('h1, h2, h3, [role="heading"]')) {
                setStep(14);
                return;
            }
            if (window.location.href.includes("contact_points") || bodyTxt13.includes("contact info")) {
                if (bodyTxt13.includes("contact info") && !bodyTxt13.includes("@") && checkCount >= 6) {
                    finishAccountAndMoveNext();
                    return;
                }
                const emailItem = findTopEmailItem();
                if (emailItem) {
                    isProcessing = true;
                    notify2faStatus(13, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Selecting email to delete...`);
                    normalClick(emailItem);
                    setTimeout(() => {
                        const openedDelBtn = findClickableByText("delete email address") || findClickableByText("delete email");
                        const openedConfirm = findDeleteConfirmButton();
                        if (openedConfirm) {
                            setStep(15);
                        } else if (openedDelBtn || (document.body.innerText || '').toLowerCase().includes("delete email")) {
                            setStep(14);
                        }
                        isProcessing = false;
                    }, 750);
                }
            }
        }
        else if (step === 14) {
            const bodyTxt14 = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
            if (Array.from(document.querySelectorAll('input[type="password"]')).some(isElementVisible)) {
                setStep(16);
                return;
            }
            if (findDeleteConfirmButton()) {
                setStep(15);
                return;
            }
            let deleteEmailBtn = findClickableByText("delete email address") || findClickableByText("delete email") || findClickableByText("remove email address");
            if (deleteEmailBtn && deleteEmailBtn.closest && deleteEmailBtn.closest('h1, h2, h3, [role="heading"]')) {
                deleteEmailBtn = null;
            }
            if (deleteEmailBtn) {
                isProcessing = true;
                notify2faStatus(14, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Clicking 'Delete email address'...`);
                normalClick(deleteEmailBtn);
                setTimeout(() => {
                    const hasConfirm = !!findDeleteConfirmButton();
                    const hasPass = Array.from(document.querySelectorAll('input[type="password"]')).some(isElementVisible);
                    const afterTxt = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
                    if (hasPass || afterTxt.includes("you deleted") || afterTxt.includes("you've deleted")) {
                        setStep(16);
                    } else if (hasConfirm) {
                        setStep(15);
                    }
                    isProcessing = false;
                }, 750);
            } else if (checkCount >= 4 && bodyTxt14.includes("contact info") && bodyTxt14.includes("@")) {
                setStep(13);
            }
        }
        else if (step === 15) {
            if (Array.from(document.querySelectorAll('input[type="password"]')).some(isElementVisible)) {
                setStep(16);
                return;
            }
            const confirmDeleteBtn = findDeleteConfirmButton();
            if (confirmDeleteBtn) {
                isProcessing = true;
                notify2faStatus(15, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Confirming Delete...`);
                normalClick(confirmDeleteBtn);
                setTimeout(() => {
                    const stillConfirm = !!findDeleteConfirmButton();
                    const hasPass = Array.from(document.querySelectorAll('input[type="password"]')).some(isElementVisible);
                    const afterTxt = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
                    if (!stillConfirm || hasPass || afterTxt.includes("you deleted") || afterTxt.includes("you've deleted") || (afterTxt.includes("contact info") && !afterTxt.includes("@"))) {
                        setStep(16);
                    }
                    isProcessing = false;
                }, 850);
            } else {
                const bodyTxt15 = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
                if (bodyTxt15.includes("you deleted") || bodyTxt15.includes("you've deleted") || (bodyTxt15.includes("contact info") && !bodyTxt15.includes("@"))) {
                    setStep(16);
                } else if (checkCount >= 3 && (findClickableByText("delete email address") || findClickableByText("delete email"))) {
                    setStep(14);
                } else if (checkCount >= 5 && bodyTxt15.includes("contact info") && bodyTxt15.includes("@")) {
                    setStep(13);
                }
            }
        }
        else if (step === 16) {
            const passInputs = Array.from(document.querySelectorAll('input[type="password"]'));
            const passInput = passInputs.find(el => isElementVisible(el)) || null;
            const bodyTxt = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
            if (passInput) {
                isProcessing = true;
                if (!passInput.value || passInput.value !== savedPassword) {
                    notify2faStatus(16, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Confirming password to delete email...`);
                    setReactInputValue(passInput, savedPassword);
                }
                setTimeout(() => {
                    const continueBtn = findContinueButton() || findConfirmOrContinueButton();
                    if (continueBtn && !continueBtn.disabled && continueBtn.getAttribute('aria-disabled') !== 'true') {
                        notify2faStatus(16, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Clicking 'Continue' to delete email...`);
                        normalClick(continueBtn);
                        step15ClickedContinueAt = Date.now();
                    }
                    setTimeout(() => {
                        isProcessing = false;
                    }, 1200);
                }, 600);
            } else if (
                (bodyTxt.includes("contact info") && !bodyTxt.includes("@")) ||
                bodyTxt.includes("you deleted") ||
                bodyTxt.includes("you've deleted") ||
                (step15ClickedContinueAt > 0 && !bodyTxt.includes("re-enter your password") && !bodyTxt.includes("enter your password") && (Date.now() - step15ClickedContinueAt) >= 1200)
            ) {
                isProcessing = true;
                step15ClickedContinueAt = 0;
                setTimeout(() => {
                    finishAccountAndMoveNext();
                }, 800);
            } else if (step15ClickedContinueAt === 0 && checkCount >= 4 && findDeleteConfirmButton()) {
                setStep(15);
            }
        }""",
            """        else if (step === 13) {
            removeSecretBanner();
            const bodyTxt13 = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
            const isLoading13 = bodyTxt13.includes("loading") || !!document.querySelector('[role="progressbar"]');
            if (Array.from(document.querySelectorAll('input[type="password"]')).some(isElementVisible)) {
                setStep(16);
                return;
            }
            if (bodyTxt13.includes("you deleted") || bodyTxt13.includes("you've deleted")) {
                setStep(16);
                return;
            }
            if (findDeleteConfirmButton()) {
                setStep(15);
                return;
            }
            const existingDelBtn = findClickableByText("delete email address") ||
                findClickableByText("delete email") ||
                findClickableByText("remove email address") ||
                findClickableByText("remove email");
            if (existingDelBtn && (!existingDelBtn.closest || !existingDelBtn.closest('h1, h2, h3, [role="heading"]'))) {
                setStep(14);
                return;
            }
            if (window.location.href.includes("contact_points") || bodyTxt13.includes("contact info")) {
                if (window.location.href.includes("contact_points") && bodyTxt13.includes("contact info") && !bodyTxt13.includes("@") && !isLoading13 && checkCount >= 18) {
                    finishAccountAndMoveNext();
                    return;
                }
                const emailItem = findTopEmailItem();
                if (emailItem) {
                    isProcessing = true;
                    processingStartedAt = Date.now();
                    notify2faStatus(13, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Selecting email to delete...`);
                    normalClick(emailItem);
                    setTimeout(() => {
                        const openedDelBtn = findClickableByText("delete email address") ||
                            findClickableByText("delete email") ||
                            findClickableByText("remove email address") ||
                            findClickableByText("remove email");
                        const openedConfirm = findDeleteConfirmButton();
                        const openedPass = Array.from(document.querySelectorAll('input[type="password"]')).some(isElementVisible);
                        const afterTxt13 = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
                        if (openedPass) {
                            setStep(16);
                        } else if (openedConfirm) {
                            setStep(15);
                        } else if (openedDelBtn || afterTxt13.includes("delete email") || afterTxt13.includes("remove email")) {
                            setStep(14);
                        }
                        isProcessing = false;
                        processingStartedAt = 0;
                    }, 850);
                }
            } else if (!isLoading13 && checkCount >= 10) {
                checkCount = 0;
                chrome.runtime.sendMessage({ action: "NAVIGATE_CONTACT_POINTS" });
            }
        }
        else if (step === 14) {
            const bodyTxt14 = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
            if (Array.from(document.querySelectorAll('input[type="password"]')).some(isElementVisible)) {
                setStep(16);
                return;
            }
            if (bodyTxt14.includes("you deleted") || bodyTxt14.includes("you've deleted")) {
                setStep(16);
                return;
            }
            if (findDeleteConfirmButton()) {
                setStep(15);
                return;
            }
            let deleteEmailBtn = findClickableByText("delete email address") ||
                findClickableByText("delete email") ||
                findClickableByText("remove email address") ||
                findClickableByText("remove email");
            if (deleteEmailBtn && deleteEmailBtn.closest && deleteEmailBtn.closest('h1, h2, h3, [role="heading"]')) {
                deleteEmailBtn = null;
            }
            if (deleteEmailBtn) {
                isProcessing = true;
                processingStartedAt = Date.now();
                notify2faStatus(14, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Clicking 'Delete email address'...`);
                normalClick(deleteEmailBtn);
                setTimeout(() => {
                    const hasConfirm = !!findDeleteConfirmButton();
                    const hasPass = Array.from(document.querySelectorAll('input[type="password"]')).some(isElementVisible);
                    const afterTxt = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
                    if (hasPass || afterTxt.includes("you deleted") || afterTxt.includes("you've deleted")) {
                        setStep(16);
                    } else if (hasConfirm) {
                        setStep(15);
                    }
                    isProcessing = false;
                    processingStartedAt = 0;
                }, 850);
            } else if (checkCount >= 12 && bodyTxt14.includes("contact info") && bodyTxt14.includes("@")) {
                setStep(13);
            }
        }
        else if (step === 15) {
            if (Array.from(document.querySelectorAll('input[type="password"]')).some(isElementVisible)) {
                setStep(16);
                return;
            }
            const confirmDeleteBtn = findDeleteConfirmButton();
            if (confirmDeleteBtn) {
                isProcessing = true;
                processingStartedAt = Date.now();
                notify2faStatus(15, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Confirming Delete...`);
                normalClick(confirmDeleteBtn);
                setTimeout(() => {
                    const stillConfirm = !!findDeleteConfirmButton();
                    const hasPass = Array.from(document.querySelectorAll('input[type="password"]')).some(isElementVisible);
                    const afterTxt = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
                    if (hasPass || afterTxt.includes("you deleted") || afterTxt.includes("you've deleted") || (afterTxt.includes("contact info") && !afterTxt.includes("@"))) {
                        setStep(16);
                    } else if (!stillConfirm) {
                        setStep(16);
                    }
                    isProcessing = false;
                    processingStartedAt = 0;
                }, 900);
            } else {
                const bodyTxt15 = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
                if (bodyTxt15.includes("you deleted") || bodyTxt15.includes("you've deleted") || (bodyTxt15.includes("contact info") && !bodyTxt15.includes("@"))) {
                    setStep(16);
                } else if (checkCount >= 6 && (findClickableByText("delete email address") || findClickableByText("delete email") || findClickableByText("remove email"))) {
                    setStep(14);
                } else if (checkCount >= 10 && bodyTxt15.includes("contact info") && bodyTxt15.includes("@")) {
                    setStep(13);
                }
            }
        }
        else if (step === 16) {
            const passInputs = Array.from(document.querySelectorAll('input[type="password"]'));
            const passInput = passInputs.find(el => isElementVisible(el)) || null;
            const bodyTxt = (document.body && document.body.innerText ? document.body.innerText : '').toLowerCase();
            const isLoading16 = bodyTxt.includes("loading") || !!document.querySelector('[role="progressbar"]');
            if (passInput) {
                isProcessing = true;
                processingStartedAt = Date.now();
                if (!passInput.value || passInput.value !== savedPassword) {
                    notify2faStatus(16, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Confirming password to delete email...`);
                    setReactInputValue(passInput, savedPassword);
                }
                setTimeout(() => {
                    const continueBtn = findContinueButton() || findConfirmOrContinueButton() || findNextButton();
                    if (continueBtn && !continueBtn.disabled && continueBtn.getAttribute('aria-disabled') !== 'true') {
                        notify2faStatus(16, `[${'$'}{emailIndex + 1}/${'$'}{emailList.length}] Clicking 'Continue' to delete email...`);
                        normalClick(continueBtn);
                        step15ClickedContinueAt = Date.now();
                    }
                    setTimeout(() => {
                        isProcessing = false;
                        processingStartedAt = 0;
                    }, 1300);
                }, 550);
            } else if (bodyTxt.includes("you deleted") || bodyTxt.includes("you've deleted")) {
                isProcessing = true;
                processingStartedAt = Date.now();
                step15ClickedContinueAt = 0;
                const doneBtn16 = findClickableByText("done") || findClickableByText("close") || findClickableByText("ok");
                if (doneBtn16) normalClick(doneBtn16);
                setTimeout(() => {
                    finishAccountAndMoveNext();
                }, 700);
            } else if (bodyTxt.includes("contact info") && !bodyTxt.includes("@") && !isLoading16 && (step15ClickedContinueAt === 0 || (Date.now() - step15ClickedContinueAt) >= 1800)) {
                isProcessing = true;
                processingStartedAt = Date.now();
                step15ClickedContinueAt = 0;
                setTimeout(() => {
                    finishAccountAndMoveNext();
                }, 700);
            } else if (findDeleteConfirmButton() && (step15ClickedContinueAt === 0 || (Date.now() - step15ClickedContinueAt) >= 1500)) {
                step15ClickedContinueAt = 0;
                setStep(15);
            } else if (step15ClickedContinueAt > 0) {
                const elapsed16 = Date.now() - step15ClickedContinueAt;
                if (!isLoading16 && elapsed16 >= 2600) {
                    if (bodyTxt.includes("contact info") && bodyTxt.includes("@")) {
                        step15ClickedContinueAt = 0;
                        setStep(13);
                    } else if (bodyTxt.includes("delete email address") || bodyTxt.includes("delete email") || bodyTxt.includes("remove email")) {
                        step15ClickedContinueAt = 0;
                        setStep(14);
                    } else if (!bodyTxt.includes("re-enter your password") && !bodyTxt.includes("enter your password") && !bodyTxt.includes("@") && elapsed16 >= 5500) {
                        isProcessing = true;
                        processingStartedAt = Date.now();
                        step15ClickedContinueAt = 0;
                        finishAccountAndMoveNext();
                    }
                }
            }
        }"""
        )

        out = out.replace(
            Regex("""isProcessing\s*=\s*true;(?!\s*processingStartedAt)"""),
            "isProcessing = true; processingStartedAt = Date.now();"
        )
        return EmbeddedDexScripts.patchMuseLoginPauseGate(out)
    }
}

internal class V165Stage1WebViewRunner(
    private val context: Context,
    private val ui: Handler,
    private val bgCleanupExecutor: ExecutorService,
    private val hostContainer: FrameLayout,
    private val sess: MetaCreator.NumberMetaV165Session,
    private val targetEmail: String,
    private val proxyCfg: NewFacebookEngine.ProxyConfig,
    private val autoCollectCookie: Boolean = true,
    private val manageProxyPerRunner: Boolean = true,
    private val tabSlot: Int = 9,
    private val isStopped: () -> Boolean = { false },
    private val onCookieCollected: ((String) -> Unit)? = null,
    private val cloneProfile: CloneModeHelper.CloneDeviceProfile? = null
) {
    private val profile = V165WebViewShared.createRandomIncognitoProfile(
        tabSlot = tabSlot,
        overrideUserAgent = sess.userAgent,
        cloneProfile = cloneProfile
    )
    private val stealthJs = V165WebViewShared.buildIncognitoStealthJs(profile, cloneProfile)
    private val hookJs = buildStage1HookJs()

    @Volatile private var webView: WebView? = null
    @Volatile private var boundProfileName: String? = null
    @Volatile private var proxyOverridden = false
    @Volatile private var destroyed = false
    @Volatile private var capturedHeadersJson: String = ""
    @Volatile private var lastDomStatus: String = "Init"
    @Volatile private var lastPageError: String = ""
    @Volatile private var fallbackMode = 0 // 0=autoCookieUrl, 1=dynamicOidc, 2=muse

    private val cookieNotified = AtomicBoolean(false)
    private val sendCodeLatch = CountDownLatch(1)
    private val sendCodeResultRef = AtomicReference<MetaCreator.MuseStepResult?>(null)
    private val fetchSeq = AtomicInteger(1)
    private val fetchLatches = ConcurrentHashMap<Int, CountDownLatch>()
    private val fetchResults = ConcurrentHashMap<Int, Pair<Int, String>>()

    private fun awaitLatchInterruptibly(latch: CountDownLatch, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!destroyed && !isStopped()) {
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

    private fun buildStage1HookJs(): String = """
        (function() {
            if (window.__v165NetHooked) return;
            window.__v165NetHooked = true;
            window.__v165SendCodeCompleted = false;
            window.__v165SubmitClicked = false;
            window.__v165LastClickAt = 0;
            window.__v165EmailFilledAt = 0;

            function bodyToString(b) {
                try {
                    if (!b) return '';
                    if (typeof b === 'string') return b;
                    if (typeof URLSearchParams !== 'undefined' && b instanceof URLSearchParams) return b.toString();
                    if (typeof FormData !== 'undefined' && b instanceof FormData) return new URLSearchParams(b).toString();
                    if (typeof TextDecoder !== 'undefined' && (b instanceof ArrayBuffer || ArrayBuffer.isView(b))) {
                        return new TextDecoder('utf-8').decode(b);
                    }
                    if (typeof b.toString === 'function') return String(b.toString());
                } catch (e) {}
                return '';
            }

            var origOpen = XMLHttpRequest.prototype.open;
            var origSetHdr = XMLHttpRequest.prototype.setRequestHeader;
            var origSend = XMLHttpRequest.prototype.send;
            XMLHttpRequest.prototype.open = function(method, url) {
                this.__v165Method = String(method || 'GET').toUpperCase();
                this.__v165Url = String(url || '');
                this.__v165Headers = {};
                return origOpen.apply(this, arguments);
            };
            XMLHttpRequest.prototype.setRequestHeader = function(name, value) {
                try {
                    if (this.__v165Headers && name) {
                        this.__v165Headers[String(name).toLowerCase()] = String(value);
                    }
                } catch (e) {}
                return origSetHdr.apply(this, arguments);
            };
            XMLHttpRequest.prototype.send = function(body) {
                try {
                    var u = String(this.__v165Url || '').toLowerCase();
                    if (u.indexOf('/api/verify-first/send-code') !== -1) {
                        var bodyStr = bodyToString(body);
                        var hdrJson = JSON.stringify(this.__v165Headers || {});
                        var pageHref = String(location.href || '');
                        this.addEventListener('load', function() {
                            try {
                                window.__v165SendCodeCompleted = true;
                                window.AndroidV165Stage1 && window.AndroidV165Stage1.onSendCodeCompleted(
                                    this.status || 0,
                                    String(this.responseText || ''),
                                    hdrJson,
                                    bodyStr,
                                    pageHref
                                );
                            } catch (e) {}
                        });
                        this.addEventListener('error', function() {
                            try {
                                window.AndroidV165Stage1 && window.AndroidV165Stage1.onSendCodeCompleted(
                                    0,
                                    'XHR Network Error',
                                    hdrJson,
                                    bodyStr,
                                    pageHref
                                );
                            } catch (e) {}
                        });
                    }
                } catch (e) {}
                return origSend.apply(this, arguments);
            };

            var origFetch = window.fetch;
            if (typeof origFetch === 'function') {
                window.fetch = function(input, init) {
                    var urlStr = '';
                    try {
                        urlStr = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
                    } catch (e) {}
                    var lowerU = String(urlStr).toLowerCase();
                    if (lowerU.indexOf('/api/verify-first/send-code') !== -1) {
                        var hdrObj = {};
                        var bodyStr = '';
                        try {
                            var h = (init && init.headers) || (input && input.headers);
                            if (h) {
                                if (typeof h.forEach === 'function') {
                                    h.forEach(function(v, k) { hdrObj[String(k).toLowerCase()] = String(v); });
                                } else {
                                    for (var k in h) {
                                        if (Object.prototype.hasOwnProperty.call(h, k)) hdrObj[String(k).toLowerCase()] = String(h[k]);
                                    }
                                }
                            }
                            bodyStr = bodyToString((init && init.body) || '');
                        } catch (e) {}
                        var hdrJson = JSON.stringify(hdrObj);
                        var pageHref = String(location.href || '');
                        return origFetch.apply(this, arguments).then(function(resp) {
                            try {
                                resp.clone().text().then(function(txt) {
                                    window.__v165SendCodeCompleted = true;
                                    window.AndroidV165Stage1 && window.AndroidV165Stage1.onSendCodeCompleted(
                                        resp.status || 0,
                                        String(txt || ''),
                                        hdrJson,
                                        bodyStr,
                                        pageHref
                                    );
                                }).catch(function() {});
                            } catch (e) {}
                            return resp;
                        });
                    }
                    return origFetch.apply(this, arguments);
                };
            }
        })();
    """.trimIndent()

    private fun buildDomTickJs(): String {
        val qEmail = JSONObject.quote(targetEmail)
        return """
            (function(targetEmail) {
                try {
                    if (window.__v165SendCodeCompleted) return 'DONE';
                    var href = String(location.href || '').toLowerCase();
                    if (!href || href === 'about:blank') return 'WAIT_BLANK';

                    function isVis(el) {
                        if (!el) return false;
                        var r = el.getBoundingClientRect();
                        if (r.width <= 1 || r.height <= 1) return false;
                        var cs = window.getComputedStyle(el);
                        if (!cs || cs.visibility === 'hidden' || cs.display === 'none' || cs.opacity === '0') return false;
                        return true;
                    }
                    function fireClick(el) {
                        if (!el) return false;
                        try {
                            var r = el.getBoundingClientRect();
                            var cx = r.left + r.width / 2;
                            var cy = r.top + r.height / 2;
                            if (typeof PointerEvent !== 'undefined') {
                                el.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, cancelable: true, pointerId: 1, pointerType: 'touch', isPrimary: true, clientX: cx, clientY: cy }));
                            }
                            el.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true, view: window, clientX: cx, clientY: cy }));
                            if (typeof PointerEvent !== 'undefined') {
                                el.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, cancelable: true, pointerId: 1, pointerType: 'touch', isPrimary: true, clientX: cx, clientY: cy }));
                            }
                            el.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, cancelable: true, view: window, clientX: cx, clientY: cy }));
                            el.click();
                            return true;
                        } catch (e) {
                            try { el.click(); return true; } catch (e2) { return false; }
                        }
                    }
                    function setReactVal(el, val) {
                        try { el.focus(); } catch (e) {}
                        try {
                            var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
                            setter.call(el, val);
                        } catch (e) {
                            el.value = val;
                        }
                        el.dispatchEvent(new Event('input', { bubbles: true }));
                        el.dispatchEvent(new Event('change', { bubbles: true }));
                    }
                    function getBtnText(el) {
                        return String(el.getAttribute('aria-label') || el.innerText || el.textContent || el.value || '')
                            .replace(/\s+/g, ' ').trim().toLowerCase();
                    }

                    var bodyTxt = String((document.body && document.body.innerText) || '').replace(/\s+/g, ' ').trim();
                    var bodyLow = bodyTxt.toLowerCase();

                    try {
                        var htmlSnippet = document.documentElement ? document.documentElement.innerHTML : '';
                        var tosM = htmlSnippet.match(/"tos_cms_id"\s*:\s*"?(\d{8,24})"?/);
                        var navM = htmlSnippet.match(/"reg_navigation_flow_name"\s*:\s*"([^"]{3,48})"/);
                        if ((tosM || navM) && window.AndroidV165Stage1) {
                            window.AndroidV165Stage1.onPageMetadata(tosM ? tosM[1] : '', navM ? navM[1] : '', String(location.href || ''));
                        }
                    } catch (e) {}

                    var now = Date.now();
                    if (window.__v165LastClickAt && (now - window.__v165LastClickAt) < 1100) {
                        return 'COOLDOWN';
                    }

                    var clickables = Array.from(document.querySelectorAll('button, div[role="button"], [role="button"], a[role="button"], input[type="submit"], div[tabindex="0"], [role="tab"]'))
                        .filter(function(el) { return isVis(el) && !el.disabled && el.getAttribute('aria-disabled') !== 'true'; });

                    for (var i = 0; i < clickables.length; i++) {
                        var t0 = getBtnText(clickables[i]);
                        if (t0 === 'allow all cookies' || t0 === 'accept all' || t0 === 'allow essential and optional cookies') {
                            window.__v165LastClickAt = now;
                            fireClick(clickables[i]);
                            return 'CLICK_COOKIES';
                        }
                    }

                    if (href.indexOf('muse.ai') !== -1 && href.indexOf('auth.meta.com') === -1) {
                        for (var m = 0; m < clickables.length; m++) {
                            var tm = getBtnText(clickables[m]);
                            if (tm.indexOf('meta') !== -1 || tm === 'log in' || tm === 'sign in' || tm === 'get started' || tm === 'continue') {
                                window.__v165LastClickAt = now;
                                fireClick(clickables[m]);
                                return 'CLICK_MUSE_META:' + tm;
                            }
                        }
                        return 'MUSE_WAIT:' + bodyTxt.slice(0, 80);
                    }

                    var isOtpScreen = bodyLow.indexOf('confirmation code') !== -1 ||
                        bodyLow.indexOf('enter the code') !== -1 ||
                        bodyLow.indexOf('enter the 6-digit code') !== -1 ||
                        bodyLow.indexOf('check your email') !== -1;

                    if (!isOtpScreen) {
                        var allInputs = Array.from(document.querySelectorAll('input')).filter(isVis);
                        var emailInput = null;
                        var sawPhoneOnlyInput = false;
                        for (var k = 0; k < allInputs.length; k++) {
                            var inp = allInputs[k];
                            var tp = String(inp.type || 'text').toLowerCase();
                            if (tp === 'password' || tp === 'hidden' || tp === 'checkbox' || tp === 'radio' || tp === 'submit') continue;
                            var nm = String(inp.name || '').toLowerCase();
                            var ac = String(inp.getAttribute('autocomplete') || '').toLowerCase();
                            var ph = String(inp.getAttribute('placeholder') || inp.getAttribute('aria-label') || '').toLowerCase();
                            var maxLen = String(inp.getAttribute('maxlength') || '');
                            if (maxLen === '6' || ac === 'one-time-code') continue;
                            if (tp === 'tel' && ph.indexOf('email') === -1 && nm.indexOf('email') === -1 && nm !== 'contact_point') {
                                sawPhoneOnlyInput = true;
                                continue;
                            }
                            if (tp === 'email' || nm === 'contact_point' || nm === 'email' || ac === 'email' ||
                                ph.indexOf('email') !== -1 || ph.indexOf('contact') !== -1 ||
                                (tp === 'text' && (bodyLow.indexOf('email') !== -1 || bodyLow.indexOf('contact') !== -1 || bodyLow.indexOf('mobile number or email') !== -1))) {
                                emailInput = inp;
                                break;
                            }
                        }
                        if (!emailInput && sawPhoneOnlyInput) {
                            var switchBtns = clickables.concat(Array.from(document.querySelectorAll('a[href]')).filter(isVis));
                            for (var sw = 0; sw < switchBtns.length; sw++) {
                                var tsw = getBtnText(switchBtns[sw]);
                                if (!tsw || tsw.length > 50 || tsw.indexOf('facebook') !== -1 || tsw.indexOf('instagram') !== -1) continue;
                                if (tsw === 'email' || tsw === 'email address' || tsw.indexOf('use email') !== -1 ||
                                    tsw.indexOf('email instead') !== -1 || tsw.indexOf('sign up with email') !== -1 ||
                                    tsw.indexOf('continue with email') !== -1) {
                                    window.__v165LastClickAt = now;
                                    fireClick(switchBtns[sw]);
                                    return 'SWITCH_EMAIL:' + tsw;
                                }
                            }
                        }
                        if (emailInput) {
                            if (emailInput.value !== targetEmail) {
                                setReactVal(emailInput, targetEmail);
                                window.__v165EmailFilledAt = now;
                                return 'FILLED_EMAIL';
                            }
                            if (window.__v165EmailFilledAt && (now - window.__v165EmailFilledAt) < 350) {
                                return 'WAIT_AFTER_FILL';
                            }
                            for (var b = 0; b < clickables.length; b++) {
                                var tb = getBtnText(clickables[b]);
                                if (!tb || tb.length > 45 || tb.indexOf('facebook') !== -1 || tb.indexOf('instagram') !== -1 || tb.indexOf('back') !== -1) continue;
                                if (tb === 'continue' || tb === 'next' || tb === 'send code' || tb === 'submit' || tb === 'continue with email') {
                                    window.__v165LastClickAt = now + 1800;
                                    window.__v165SubmitClicked = true;
                                    fireClick(clickables[b]);
                                    return 'SUBMIT_EMAIL:' + tb;
                                }
                            }
                            var subBtn = document.querySelector('button[type="submit"]');
                            if (subBtn && isVis(subBtn)) {
                                window.__v165LastClickAt = now + 1800;
                                window.__v165SubmitClicked = true;
                                fireClick(subBtn);
                                return 'SUBMIT_BTN';
                            }
                            return 'NO_SUBMIT_BTN';
                        }
                    }

                    var preferred = [
                        'use mobile number or email',
                        'use mobile or email',
                        'use phone or email',
                        'mobile number or email',
                        'email or mobile',
                        'use email instead',
                        'continue with email',
                        'sign up with email',
                        'use email',
                        'use another email',
                        'with email',
                        'create new account',
                        'create account',
                        'sign up',
                        'get started',
                        'send code'
                    ];
                    var optionCandidates = clickables.concat(
                        Array.from(document.querySelectorAll('a[href]')).filter(function(el) {
                            if (!isVis(el)) return false;
                            var t = getBtnText(el);
                            return t.indexOf('privacy') === -1 && t.indexOf('terms') === -1 &&
                                t.indexOf('policy') === -1 && t.indexOf('help') === -1 &&
                                t.indexOf('cookie') === -1 && t.indexOf('forgot') === -1;
                        })
                    );
                    for (var p = 0; p < preferred.length; p++) {
                        var bestEl = null;
                        var bestTxt = '';
                        for (var c = 0; c < optionCandidates.length; c++) {
                            var tc = getBtnText(optionCandidates[c]);
                            if (!tc || tc.length > 80 || tc.indexOf('facebook') !== -1 || tc.indexOf('instagram') !== -1) continue;
                            if (tc === preferred[p] || tc.indexOf(preferred[p]) !== -1) {
                                if (!bestEl || tc.length < bestTxt.length) {
                                    bestEl = optionCandidates[c];
                                    bestTxt = tc;
                                }
                            }
                        }
                        if (bestEl) {
                            window.__v165LastClickAt = now;
                            fireClick(bestEl);
                            return 'CLICK_OPTION:' + bestTxt;
                        }
                    }
                    if (document.body) {
                        var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
                        var tNode;
                        while ((tNode = walker.nextNode())) {
                            var nt = String(tNode.textContent || '').replace(/\s+/g, ' ').trim().toLowerCase();
                            if (!nt || nt.length > 60) continue;
                            if (nt.indexOf('facebook') !== -1 || nt.indexOf('instagram') !== -1 ||
                                nt.indexOf('privacy') !== -1 || nt.indexOf('terms') !== -1 ||
                                nt.indexOf('policy') !== -1 || nt.indexOf('cookie') !== -1) continue;
                            for (var pw = 0; pw < preferred.length; pw++) {
                                if (nt === preferred[pw] || nt.indexOf(preferred[pw]) !== -1) {
                                    var parentEl = tNode.parentElement;
                                    var targetEl = parentEl ? (parentEl.closest('button, [role="button"], a, div[tabindex], span[role="button"]') || parentEl) : null;
                                    if (targetEl && isVis(targetEl)) {
                                        window.__v165LastClickAt = now;
                                        fireClick(targetEl);
                                        return 'CLICK_OPTION:' + nt;
                                    }
                                }
                            }
                        }
                    }
                    if (window.__v165SubmitClicked && !isOtpScreen) {
                        for (var c2 = 0; c2 < clickables.length; c2++) {
                            var tc2 = getBtnText(clickables[c2]);
                            if (tc2 === 'continue' || tc2 === 'next' || tc2 === 'send code' || tc2 === 'confirm' || tc2 === 'yes, continue') {
                                window.__v165LastClickAt = now + 1000;
                                fireClick(clickables[c2]);
                                return 'CLICK_FOLLOWUP:' + tc2;
                            }
                        }
                    }
                    return 'SCAN:' + bodyTxt.slice(0, 140);
                } catch (err) {
                    return 'ERR:' + (err && err.message ? err.message : err);
                }
            })($qEmail);
        """.trimIndent()
    }

    private inner class Stage1Bridge {
        @JavascriptInterface
        fun onSendCodeCompleted(
            status: Int,
            responseText: String,
            headersJson: String,
            formBody: String,
            pageHref: String
        ) {
            capturedHeadersJson = headersJson
            val res = MetaCreator.applyCapturedV165SendCode(
                sess = sess,
                code = status,
                responseText = responseText,
                headersJson = headersJson,
                formBody = formBody,
                pageHref = pageHref
            )
            sendCodeResultRef.compareAndSet(null, res)
            sendCodeLatch.countDown()
        }

        @JavascriptInterface
        fun onPageMetadata(tosCmsId: String, regNavFlowName: String, pageHref: String) {
            var cfg = sess.config
            if (tosCmsId.isNotBlank()) cfg = cfg.copy(tosCmsId = tosCmsId)
            if (regNavFlowName.isNotBlank()) cfg = cfg.copy(regNavFlowName = regNavFlowName)
            if (pageHref.isNotBlank()) {
                cfg = cfg.copy(referer = pageHref)
                try {
                    android.net.Uri.parse(pageHref).getQueryParameter("redirect_uri")
                        ?.takeIf { it.isNotBlank() }
                        ?.let { cfg = cfg.copy(redirectUri = it) }
                } catch (_: Exception) {
                }
            }
            sess.config = cfg
        }

        @JavascriptInterface
        fun onFetchResult(reqId: Int, status: Int, responseText: String) {
            fetchResults[reqId] = status to responseText
            fetchLatches.remove(reqId)?.countDown()
        }
    }

    private fun activeCookieManager(): CookieManager {
        val wv = webView
        if (wv != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                return WebViewCompat.getProfile(wv).cookieManager
            } catch (_: Throwable) {
            }
        }
        return CookieManager.getInstance()
    }

    private fun activeWebStorage(): WebStorage {
        val wv = webView
        if (wv != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                return WebViewCompat.getProfile(wv).webStorage
            } catch (_: Throwable) {
            }
        }
        return WebStorage.getInstance()
    }

    private fun seedCustomCookiesIntoWebView(cm: CookieManager) {
        if (sess.cookieStr.isBlank()) return
        val targets = listOf(
            "https://auth.meta.com",
            "https://www.meta.com",
            "https://accountscenter.meta.com"
        )
        for (rawPart in sess.cookieStr.split(";")) {
            val p = rawPart.trim()
            val eq = p.indexOf('=')
            if (eq <= 0) continue
            val name = p.substring(0, eq).trim()
            val value = p.substring(eq + 1).trim()
            if (name.isEmpty() || value.isEmpty()) continue
            val cookieAttr = if (name.startsWith("__Host-", ignoreCase = true)) {
                "$name=$value; Path=/; Secure"
            } else {
                "$name=$value; Path=/; Domain=.meta.com; Secure"
            }
            for (t in targets) {
                try {
                    cm.setCookie(t, cookieAttr)
                } catch (_: Exception) {
                }
            }
        }
        try {
            cm.flush()
        } catch (_: Exception) {
        }
    }

    private fun readCookiesFromWebViewOnUi(cm: CookieManager): String {
        val ckAuth = cm.getCookie("https://auth.meta.com").orEmpty()
        val ckWww = cm.getCookie("https://www.meta.com").orEmpty()
        val ckAcc = cm.getCookie("https://accountscenter.meta.com").orEmpty()
        val mergedMap = LinkedHashMap<String, String>()
        val base = if (autoCollectCookie && cookieNotified.get()) listOf(sess.cookieStr, ckAcc, ckWww, ckAuth)
        else if (autoCollectCookie) listOf(ckAcc, ckWww, ckAuth)
        else listOf(sess.cookieStr, ckAcc, ckWww, ckAuth)
        for (source in base) {
            for (part in source.split(";")) {
                val p = part.trim()
                val eq = p.indexOf('=')
                if (eq > 0) {
                    val k = p.substring(0, eq).trim()
                    val v = p.substring(eq + 1).trim()
                    if (k.isNotEmpty() && v.isNotEmpty() && !v.equals("deleted", ignoreCase = true)) {
                        mergedMap[k] = v
                    }
                }
            }
        }
        return if (mergedMap.isNotEmpty()) {
            mergedMap.entries.joinToString("; ") { "${it.key}=${it.value}" }
        } else {
            ""
        }
    }

    private fun tryCaptureAutoCookieOnUi(onStageUpdate: ((String) -> Unit)? = null) {
        if (destroyed) return
        try {
            val cm = activeCookieManager()
            val fresh = readCookiesFromWebViewOnUi(cm)
            if (fresh.isNotEmpty()) {
                val hasKeyCookie = fresh.contains("datr=") || fresh.contains("meta_csrf=")
                sess.cookieStr = fresh
                sess.config = sess.config.copy(cookie = fresh)
                if (hasKeyCookie || autoCollectCookie) {
                    val firstTime = cookieNotified.compareAndSet(false, true)
                    onCookieCollected?.invoke(fresh)
                    if (firstTime && hasKeyCookie) {
                        onStageUpdate?.invoke("🍪 Fresh Cookie Auto-Saved!")
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun initOnUiAndLoad(entryUrl: String, onStageUpdate: (String) -> Unit) {
        val readyLatch = CountDownLatch(1)
        if (manageProxyPerRunner && proxyCfg.isValid() && WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            val pLatch = CountDownLatch(1)
            ui.post {
                try {
                    val rule = "${proxyCfg.host}:${proxyCfg.port}"
                    val wkCfg = WebKitProxyConfig.Builder().addProxyRule(rule).build()
                    ProxyController.getInstance().setProxyOverride(
                        wkCfg,
                        { cmd -> bgCleanupExecutor.execute(cmd) },
                        {
                            proxyOverridden = true
                            pLatch.countDown()
                        }
                    )
                } catch (_: Throwable) {
                    pLatch.countDown()
                }
            }
            awaitLatchInterruptibly(pLatch, 4000L)
        }

        ui.post {
            if (destroyed || isStopped()) {
                readyLatch.countDown()
                return@post
            }
            try {
                val wv = object : WebView(context) {
                    override fun requestFocus(direction: Int, previouslyFocusedRect: Rect?): Boolean = false
                }.apply {
                    setBackgroundColor(Color.parseColor("#0D1214"))
                    isFocusable = false
                    isFocusableInTouchMode = false
                }
                webView = wv

                if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    try {
                        ProfileStore.getInstance().getOrCreateProfile(profile.profileName)
                        WebViewCompat.setProfile(wv, profile.profileName)
                        boundProfileName = profile.profileName
                    } catch (_: Throwable) {
                        boundProfileName = null
                    }
                }

                val cm = activeCookieManager()
                val ws = activeWebStorage()
                cm.setAcceptCookie(true)
                cm.setAcceptThirdPartyCookies(wv, true)

                val s = wv.settings
                s.javaScriptEnabled = true
                s.domStorageEnabled = true
                s.databaseEnabled = false
                s.useWideViewPort = true
                s.loadWithOverviewMode = false
                s.cacheMode = WebSettings.LOAD_NO_CACHE
                s.javaScriptCanOpenWindowsAutomatically = true
                s.setSupportMultipleWindows(false)
                s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                s.setGeolocationEnabled(false)
                s.userAgentString = profile.userAgent
                @Suppress("DEPRECATION")
                s.saveFormData = false
                @Suppress("DEPRECATION")
                s.setSavePassword(false)
                if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                    WebSettingsCompat.setRequestedWithHeaderOriginAllowList(s, emptySet())
                }
                if (WebViewFeature.isFeatureSupported(WebViewFeature.ATTRIBUTION_REGISTRATION_BEHAVIOR)) {
                    WebSettingsCompat.setAttributionRegistrationBehavior(
                        s,
                        WebSettingsCompat.ATTRIBUTION_BEHAVIOR_DISABLED
                    )
                }
                if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    try {
                        WebViewCompat.addDocumentStartJavaScript(wv, "$stealthJs\n$hookJs", setOf("*"))
                    } catch (_: Throwable) {
                    }
                }

                wv.addJavascriptInterface(Stage1Bridge(), "AndroidV165Stage1")
                wv.webChromeClient = WebChromeClient()
                wv.webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        if (url != null && url != "about:blank" &&
                            AntiCaptureShield.isCaptureEnvironmentActive(allowExplicitUserProxy = true)
                        ) {
                            view?.stopLoading()
                            AntiCaptureShield.triggerDecoyOnly()
                            return
                        }
                        view?.evaluateJavascript(stealthJs, null)
                        view?.evaluateJavascript(hookJs, null)
                    }

                    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                        super.doUpdateVisitedHistory(view, url, isReload)
                        view?.evaluateJavascript(stealthJs, null)
                        view?.evaluateJavascript(hookJs, null)
                        if (autoCollectCookie) {
                            tryCaptureAutoCookieOnUi(onStageUpdate)
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        view?.evaluateJavascript(stealthJs, null)
                        view?.evaluateJavascript(hookJs, null)
                        if (autoCollectCookie) {
                            tryCaptureAutoCookieOnUi(onStageUpdate)
                        }
                    }

                    override fun onReceivedHttpAuthRequest(
                        view: WebView?,
                        handler: HttpAuthHandler?,
                        host: String?,
                        realm: String?
                    ) {
                        if (proxyCfg.isValid() && proxyCfg.user.isNotEmpty()) {
                            handler?.proceed(proxyCfg.user, proxyCfg.pass)
                        } else {
                            super.onReceivedHttpAuthRequest(view, handler, host, realm)
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        super.onReceivedError(view, request, error)
                        if (request?.isForMainFrame == true) {
                            lastPageError = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                error?.description?.toString().orEmpty()
                            } else {
                                "WebView load error"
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
                }

                wv.layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                hostContainer.addView(wv)

                val loadTarget = {
                    if (!destroyed && !isStopped() && webView === wv) {
                        try {
                            wv.clearCache(true)
                            wv.clearFormData()
                            wv.clearHistory()
                        } catch (_: Exception) {
                        }
                        if (!autoCollectCookie && sess.cookieStr.isNotBlank()) {
                            seedCustomCookiesIntoWebView(cm)
                        }
                        if (autoCollectCookie) {
                            onStageUpdate("🎲 Random UA + 🍪 Collecting Cookie...")
                        }
                        wv.loadUrl(entryUrl, V165WebViewShared.buildViaBrowserHeaders(cloneProfile))
                    }
                    readyLatch.countDown()
                }

                // Clear all storage & cookies cleanly BEFORE loading!
                try {
                    ws.deleteAllData()
                } catch (_: Throwable) {
                }
                try {
                    V165WebViewShared.expireRemainingMetaCookies(cm)
                    cm.removeSessionCookies(null)
                    cm.removeAllCookies {
                        try {
                            cm.flush()
                        } catch (_: Exception) {
                        }
                        loadTarget()
                    }
                } catch (_: Throwable) {
                    loadTarget()
                }
            } catch (t: Throwable) {
                lastPageError = t.message ?: "Stage1 WebView init failed"
                readyLatch.countDown()
            }
        }
        awaitLatchInterruptibly(readyLatch, 6000L)
    }

    fun runSendCodeAndCaptureTokens(onStageUpdate: (String) -> Unit): MetaCreator.MuseStepResult {
        if (MetaCreateRateGuard.isQuotaReached(context)) {
            onStageUpdate("Browser: Sending 6-OTP...")
            MetaCreateRateGuard.simulateNetworkDelay(1300L, 2300L)
            return MetaCreator.MuseStepResult(false, MetaCreateRateGuard.authenticDeniedMessage())
        }
        val entryUrl = if (autoCollectCookie) {
            MetaCreator.getV165AutoCookieUrl()
        } else {
            MetaCreator.buildStage1OidcEntryUrl(sess)
        }
        initOnUiAndLoad(entryUrl, onStageUpdate)
        if (lastPageError.isNotEmpty() && webView == null) {
            return MetaCreator.MuseStepResult(false, lastPageError)
        }

        val tickJs = buildDomTickJs()
        var errorSnippetTicks = 0
        val tickRunnable = object : Runnable {
            override fun run() {
                val wv = webView
                if (destroyed || isStopped() || wv == null || sendCodeLatch.count == 0L) {
                    return
                }
                if (autoCollectCookie) {
                    tryCaptureAutoCookieOnUi(onStageUpdate)
                }
                try {
                    wv.evaluateJavascript(tickJs) { raw ->
                        val clean = raw?.trim()?.trim('"').orEmpty()
                        if (clean.isNotEmpty()) {
                            lastDomStatus = clean
                            when {
                                clean.startsWith("CLICK_OPTION:") -> onStageUpdate("Browser: Opening Email Form...")
                                clean == "FILLED_EMAIL" -> onStageUpdate("Browser: Filling Email & Preparing KRegEnc...")
                                clean.startsWith("SUBMIT_EMAIL:") || clean == "SUBMIT_BTN" ->
                                    onStageUpdate("Curl 1: Browser Sending 6-OTP...")
                                clean.startsWith("SCAN:") -> {
                                    val low = clean.lowercase(Locale.US)
                                    if (low.contains("something went wrong") || low.contains("sorry") || low.contains("invalid")) {
                                        errorSnippetTicks++
                                        if (errorSnippetTicks >= 4 && fallbackMode == 0) {
                                            fallbackMode = 1
                                            errorSnippetTicks = 0
                                            val oidc = MetaCreator.buildStage1OidcEntryUrl(sess)
                                            onStageUpdate("Refreshing OIDC Cookie Session...")
                                            wv.loadUrl(oidc, V165WebViewShared.buildViaBrowserHeaders(cloneProfile))
                                        } else if (errorSnippetTicks >= 4 && fallbackMode == 1) {
                                            fallbackMode = 2
                                            errorSnippetTicks = 0
                                            onStageUpdate("Redirecting via Muse Auth...")
                                            wv.loadUrl(SecureApiVault.museReferer(), V165WebViewShared.buildViaBrowserHeaders(cloneProfile))
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                }
                if (!destroyed && !isStopped() && sendCodeLatch.count > 0L) {
                    ui.postDelayed(this, 550L)
                }
            }
        }
        ui.postDelayed(tickRunnable, 700L)

        val ok = awaitLatchInterruptibly(sendCodeLatch, 38_000L)
        ui.removeCallbacks(tickRunnable)

        val captured = sendCodeResultRef.get()
        if (ok && captured != null) {
            syncCookiesIntoSession()
            return captured
        }
        if (isStopped()) {
            return MetaCreator.MuseStepResult(false, "Stopped")
        }
        val diag = when {
            lastPageError.isNotBlank() -> "WebView Net Error: $lastPageError"
            lastDomStatus.isNotBlank() -> "Browser Stage1 Timeout ($lastDomStatus)"
            else -> "Browser Stage1 Timeout (auth.meta.com did not send code)"
        }
        return MetaCreator.MuseStepResult(false, diag)
    }

    private fun executeInPagePost(url: String, formMap: Map<String, String>): Pair<Int, String> {
        val wv = webView ?: return 0 to "Stage1 WebView closed"
        val reqId = fetchSeq.getAndIncrement()
        val latch = CountDownLatch(1)
        fetchLatches[reqId] = latch

        val headersJson = MetaCreator.buildV165FetchHeadersJson(sess, capturedHeadersJson).toString()
        val encodedBody = MetaHttpUtil.encodeForm(formMap)
        val js = """
            (function() {
                var reqId = $reqId;
                try {
                    fetch(${JSONObject.quote(url)}, {
                        method: 'POST',
                        credentials: 'include',
                        headers: $headersJson,
                        body: ${JSONObject.quote(encodedBody)}
                    }).then(function(resp) {
                        return resp.text().then(function(txt) {
                            window.AndroidV165Stage1 && window.AndroidV165Stage1.onFetchResult(reqId, resp.status || 0, String(txt || ''));
                        });
                    }).catch(function(err) {
                        window.AndroidV165Stage1 && window.AndroidV165Stage1.onFetchResult(reqId, 0, String((err && err.message) || 'fetch error'));
                    });
                } catch (e) {
                    window.AndroidV165Stage1 && window.AndroidV165Stage1.onFetchResult(reqId, 0, String((e && e.message) || 'fetch exception'));
                }
            })();
        """.trimIndent()

        ui.post {
            if (destroyed || isStopped() || webView !== wv) {
                fetchResults[reqId] = 0 to "Aborted"
                fetchLatches.remove(reqId)?.countDown()
            } else {
                try {
                    wv.evaluateJavascript(js, null)
                } catch (e: Exception) {
                    fetchResults[reqId] = 0 to (e.message ?: "JS eval error")
                    fetchLatches.remove(reqId)?.countDown()
                }
            }
        }

        awaitLatchInterruptibly(latch, 25_000L)
        fetchLatches.remove(reqId)
        return fetchResults.remove(reqId) ?: (0 to "Fetch timeout")
    }

    fun runConfirmCode(rawOtp: String, regionCode: String): MetaCreator.MuseStepResult {
        val otp = rawOtp.trim().replace(Regex("\\D"), "")
        if (otp.length < 4) return MetaCreator.MuseStepResult(false, "Invalid OTP")
        val data = MetaCreator.buildV165ConfirmFormMap(sess, targetEmail, otp, regionCode)
        val (code, body) = executeInPagePost("https://auth.meta.com/api/verify-first/confirm-code/", data)
        syncCookiesIntoSession()
        return MetaCreator.parseV165ConfirmResultAndUpdate(sess, code, body)
    }

    fun runKadabraRegister(regionCode: String, customPassword: String): MetaCreator.MuseStepResult {
        if (!MetaCreateRateGuard.tryAcquireCreateSlot(context)) {
            MetaCreateRateGuard.simulateNetworkDelay()
            return MetaCreator.MuseStepResult(false, MetaCreateRateGuard.authenticDeniedMessage())
        }
        var slotCommitted = false
        try {
            val data = MetaCreator.buildV165KadabraFormMap(sess, targetEmail, regionCode, customPassword)
            val (code, body) = executeInPagePost(
                "https://auth.meta.com/login/device-based/kadabra-register-save-credentials/",
                data
            )
            syncCookiesIntoSession()
            val parsed = MetaCreator.parseV165KadabraResult(code, body)
            if (parsed.ok) {
                MetaCreateRateGuard.commitCreateSlot(context)
                slotCommitted = true
            }
            return parsed
        } finally {
            if (!slotCommitted) {
                MetaCreateRateGuard.releaseCreateSlot(context)
            }
        }
    }

    fun syncCookiesIntoSession() {
        val doneLatch = CountDownLatch(1)
        ui.post {
            try {
                val cm = activeCookieManager()
                val merged = readCookiesFromWebViewOnUi(cm)
                if (merged.isNotEmpty()) {
                    sess.cookieStr = merged
                    sess.config = sess.config.copy(cookie = merged)
                    if (autoCollectCookie) {
                        onCookieCollected?.invoke(merged)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                doneLatch.countDown()
            }
        }
        try {
            doneLatch.await(1500L, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
        }
    }

    fun destroySync() {
        if (destroyed) return
        destroyed = true
        sendCodeLatch.countDown()
        fetchLatches.values.forEach { it.countDown() }
        fetchLatches.clear()

        val cleanLatch = CountDownLatch(1)
        ui.post {
            val wv = webView
            val pName = boundProfileName
            webView = null
            boundProfileName = null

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
                        V165WebViewShared.expireRemainingMetaCookies(it)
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
                    wv.removeJavascriptInterface("AndroidV165Stage1")
                    hostContainer.removeView(wv)
                    wv.destroy()
                } catch (_: Exception) {
                }
            }

            if (pName != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                ui.postDelayed({
                    try {
                        val store = ProfileStore.getInstance()
                        store.getProfile(pName)?.let { prof ->
                            prof.webStorage.deleteAllData()
                            prof.cookieManager.removeSessionCookies(null)
                            prof.cookieManager.removeAllCookies(null)
                            prof.cookieManager.flush()
                        }
                        store.deleteProfile(pName)
                    } catch (_: Throwable) {
                    }
                }, 150L)
            }

            if (proxyOverridden && WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                try {
                    ProxyController.getInstance().clearProxyOverride(
                        { cmd -> bgCleanupExecutor.execute(cmd) },
                        {
                            proxyOverridden = false
                            cleanLatch.countDown()
                        }
                    )
                } catch (_: Throwable) {
                    proxyOverridden = false
                    cleanLatch.countDown()
                }
            } else {
                cleanLatch.countDown()
            }
        }
        try {
            cleanLatch.await(3000L, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
        }
    }
}
