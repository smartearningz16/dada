package com.my.apk

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Locale
import java.util.TimeZone

/**
 * Generates randomized browser identities per session so websites (including Meta, Instagram,
 * Whoer, BrowserLeaks, CreepJS, PixelScan) cannot fingerprint or recognize the user's real
 * phone hardware, GPU, screen, timezone, locale, TTS voices, sensors, canvas, WebGL, audio,
 * storage quota, battery, iframes, workers, or WebRTC interfaces.
 *
 * Implements native function toString cloaking and ICU-backed full timezone virtualization
 * so all overridden methods verify as authentic native browser code ([native code]) and
 * Date / Intl / DST offsets agree 100% with the spoofed timezone.
 */
object DarkWebFingerprintEngine {

    data class TabIdentity(
        val idTag: String,
        val noiseSeed: Int,
        val mobileUa: String,
        val mobileManufacturer: String,
        val mobileModel: String,
        val mobileAndroidVer: String,
        val mobileChromeVer: String,
        val desktopUa: String,
        val desktopPlatform: String,
        val desktopPlatformVer: String,
        val desktopArch: String,
        val desktopChromeVer: String,
        val cores: Int,
        val ramGb: Int,
        val mobileWidth: Int,
        val mobileHeight: Int,
        val mobileDpr: Double,
        val desktopWidth: Int,
        val desktopHeight: Int,
        val desktopDpr: Double,
        val desktopTaskbarPx: Int,
        val mobileGpuVendor: String,
        val mobileGpuRenderer: String,
        val desktopGpuVendor: String,
        val desktopGpuRenderer: String,
        val timeZoneId: String,
        val tzOffsetMinutes: Int,
        val rawOffsetSeconds: Int = -(tzOffsetMinutes * 60),
        val batteryLevel: Double,
        val batteryCharging: Boolean,
        val audioSampleRate: Int = 48000,
        val storageQuotaBytes: Long = 128L * 1024L * 1024L * 1024L,
        val jsHeapLimitBytes: Long = 2172649472L,
        val refreshRateHz: Int = 60,
        val prefersDarkScheme: Boolean = false
    )

    private data class CoherentMobileProfile(
        val manufacturer: String,
        val model: String,
        val androidVer: String,
        val chromeVer: String,
        val cores: Int,
        val ramGb: Int, // Chrome Device Memory spec caps at 8
        val width: Int,
        val height: Int,
        val dpr: Double,
        val gpuVendor: String,
        val gpuRenderer: String
    )

    private data class CoherentDesktopProfile(
        val osUaToken: String,
        val navigatorPlatform: String,
        val chPlatform: String,
        val arch: String,
        val width: Int,
        val height: Int,
        val dpr: Double,
        val taskbarPx: Int,
        val cores: Int,
        val ramGb: Int,
        val gpuVendor: String,
        val gpuRenderer: String
    )

    private val rnd = SecureRandom()

    // 100% hardware-coherent mobile profiles (Manufacturer + Model + OS + GPU + Screen + RAM + Cores match!)
    private val coherentMobileProfiles = listOf(
        CoherentMobileProfile("Samsung", "SM-S921B", "15", "133.0.6943.89", 8, 8, 360, 780, 3.0, "Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 750, OpenGL ES 3.2)"),
        CoherentMobileProfile("Samsung", "SM-S918B", "14", "133.0.6943.49", 8, 8, 384, 824, 3.0, "Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 740, OpenGL ES 3.2)"),
        CoherentMobileProfile("Samsung", "SM-A556B", "14", "132.0.6834.122", 8, 8, 384, 854, 2.8125, "Google Inc. (ARM)", "ANGLE (ARM, Mali-G68 MC4, OpenGL ES 3.2)"),
        CoherentMobileProfile("Samsung", "SM-A546B", "14", "131.0.6778.135", 8, 6, 360, 800, 3.0, "Google Inc. (ARM)", "ANGLE (ARM, Mali-G68 MC5, OpenGL ES 3.2)"),
        CoherentMobileProfile("Samsung", "SM-A346E", "14", "131.0.6778.104", 8, 6, 360, 800, 3.0, "Google Inc. (ARM)", "ANGLE (ARM, Mali-G68 MC4, OpenGL ES 3.2)"),
        CoherentMobileProfile("Google", "Pixel 8", "15", "133.0.6943.89", 8, 8, 412, 915, 2.625, "Google Inc. (ARM)", "ANGLE (ARM, Immortalis-G715, OpenGL ES 3.2)"),
        CoherentMobileProfile("Google", "Pixel 8a", "15", "133.0.6943.49", 8, 8, 412, 915, 2.625, "Google Inc. (ARM)", "ANGLE (ARM, Immortalis-G715, OpenGL ES 3.2)"),
        CoherentMobileProfile("Google", "Pixel 7a", "14", "132.0.6834.122", 8, 8, 412, 915, 2.625, "Google Inc. (ARM)", "ANGLE (ARM, Mali-G710 MC10, OpenGL ES 3.2)"),
        CoherentMobileProfile("Xiaomi", "2312DRA50G", "14", "132.0.6834.88", 8, 8, 393, 873, 2.75, "Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 710, OpenGL ES 3.2)"),
        CoherentMobileProfile("Xiaomi", "2311DRK48G", "14", "131.0.6778.135", 8, 8, 393, 873, 2.75, "Google Inc. (ARM)", "ANGLE (ARM, Mali-G615 MC6, OpenGL ES 3.2)"),
        CoherentMobileProfile("OnePlus", "CPH2573", "14", "133.0.6943.49", 8, 8, 412, 919, 3.0, "Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 750, OpenGL ES 3.2)"),
        CoherentMobileProfile("OPPO", "CPH2581", "14", "132.0.6834.122", 8, 8, 360, 800, 3.0, "Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 730, OpenGL ES 3.2)"),
        CoherentMobileProfile("OPPO", "CPH2609", "14", "133.0.6943.49", 8, 8, 360, 800, 3.0, "Google Inc. (ARM)", "ANGLE (ARM, Mali-G68 MC4, OpenGL ES 3.2)"),
        CoherentMobileProfile("Vivo", "V2307", "14", "131.0.6778.135", 8, 8, 384, 854, 2.8125, "Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 720, OpenGL ES 3.2)"),
        CoherentMobileProfile("Vivo", "V2324", "14", "132.0.6834.88", 8, 8, 384, 854, 2.8125, "Google Inc. (ARM)", "ANGLE (ARM, Mali-G610 MC6, OpenGL ES 3.2)"),
        CoherentMobileProfile("Realme", "RMX3840", "14", "132.0.6834.122", 8, 8, 384, 854, 2.8125, "Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 710, OpenGL ES 3.2)"),
        CoherentMobileProfile("Realme", "RMX3851", "14", "133.0.6943.49", 8, 8, 384, 854, 2.8125, "Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 732, OpenGL ES 3.2)"),
        CoherentMobileProfile("Motorola", "moto g84 5G", "14", "131.0.6778.104", 8, 8, 412, 915, 2.625, "Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 619, OpenGL ES 3.2)"),
        CoherentMobileProfile("Motorola", "moto edge 50", "14", "132.0.6834.122", 8, 8, 412, 915, 2.625, "Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 644, OpenGL ES 3.2)"),
        CoherentMobileProfile("Nothing", "A065", "14", "132.0.6834.88", 8, 8, 412, 915, 2.625, "Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 730, OpenGL ES 3.2)")
    )

    private val desktopChromeVersions = listOf(
        "131.0.6778.109",
        "131.0.6778.205",
        "132.0.6834.83",
        "132.0.6834.160",
        "133.0.6943.54",
        "133.0.6943.98"
    )

    // 100% hardware-coherent desktop profiles (OS + Platform + Arch + GPU + Screen + Taskbar match!)
    private val coherentDesktopProfiles = listOf(
        CoherentDesktopProfile("Windows NT 10.0; Win64; x64", "Win32", "Windows", "x86", 1920, 1080, 1.0, 40, 8, 8, "Google Inc. (NVIDIA)", "ANGLE (NVIDIA, NVIDIA GeForce RTX 3060 Direct3D11 vs_5_0 ps_5_0, D3D11)"),
        CoherentDesktopProfile("Windows NT 10.0; Win64; x64", "Win32", "Windows", "x86", 1920, 1080, 1.0, 40, 12, 8, "Google Inc. (NVIDIA)", "ANGLE (NVIDIA, NVIDIA GeForce RTX 4060 Direct3D11 vs_5_0 ps_5_0, D3D11)"),
        CoherentDesktopProfile("Windows NT 10.0; Win64; x64", "Win32", "Windows", "x86", 1536, 864, 1.25, 40, 8, 8, "Google Inc. (Intel)", "ANGLE (Intel, Intel(R) Iris(R) Xe Graphics Direct3D11 vs_5_0 ps_5_0, D3D11)"),
        CoherentDesktopProfile("Windows NT 10.0; Win64; x64", "Win32", "Windows", "x86", 1366, 768, 1.0, 40, 4, 8, "Google Inc. (Intel)", "ANGLE (Intel, Intel(R) UHD Graphics 770 Direct3D11 vs_5_0 ps_5_0, D3D11)"),
        CoherentDesktopProfile("Windows NT 10.0; Win64; x64", "Win32", "Windows", "x86", 1600, 900, 1.0, 40, 8, 8, "Google Inc. (AMD)", "ANGLE (AMD, AMD Radeon RX 6600 Direct3D11 vs_5_0 ps_5_0, D3D11)"),
        CoherentDesktopProfile("Macintosh; Intel Mac OS X 10_15_7", "MacIntel", "macOS", "arm", 1440, 900, 2.0, 28, 8, 8, "Google Inc. (Apple)", "ANGLE (Apple, Apple M2, OpenGL 4.1)"),
        CoherentDesktopProfile("X11; Linux x86_64", "Linux x86_64", "Linux", "x86", 1920, 1080, 1.0, 32, 8, 8, "Google Inc. (Intel)", "ANGLE (Intel, Mesa Intel(R) UHD Graphics 630 (CFL GT2), OpenGL 4.6)")
    )

    // Global non-local timezones (real device timezone is automatically excluded when randomizing)
    private val globalTimeZones = listOf(
        "America/New_York",
        "America/Chicago",
        "America/Los_Angeles",
        "America/Toronto",
        "Europe/London",
        "Europe/Berlin",
        "Europe/Paris",
        "Europe/Amsterdam",
        "Europe/Madrid",
        "Europe/Stockholm",
        "Asia/Singapore",
        "Asia/Tokyo",
        "Asia/Seoul",
        "Asia/Dubai",
        "Australia/Sydney"
    )

    private fun resolveOffsetSecondsForTz(tzId: String): Int {
        return try {
            val tz = TimeZone.getTimeZone(tzId)
            tz.getOffset(System.currentTimeMillis()) / 1000
        } catch (_: Throwable) {
            0
        }
    }

    fun generateRandomIdentity(): TabIdentity {
        val mob = coherentMobileProfiles[rnd.nextInt(coherentMobileProfiles.size)]
        val desk = coherentDesktopProfiles[rnd.nextInt(coherentDesktopProfiles.size)]
        val deskVer = desktopChromeVersions[rnd.nextInt(desktopChromeVersions.size)]

        // Never accidentally pick the real phone's own system timezone
        val realPhoneTz = try { TimeZone.getDefault().id } catch (_: Throwable) { "" }
        val realPhoneOffsetSec = try { TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000 } catch (_: Throwable) { Int.MIN_VALUE }
        val filteredTz = globalTimeZones.filter { tzId ->
            !tzId.equals(realPhoneTz, ignoreCase = true) &&
                resolveOffsetSecondsForTz(tzId) != realPhoneOffsetSec
        }.ifEmpty { globalTimeZones }

        val tzId = filteredTz[rnd.nextInt(filteredTz.size)]
        val rawSec = resolveOffsetSecondsForTz(tzId)
        val tzOffMins = -(rawSec / 60)

        val seed = (rnd.nextInt(8999999) + 1000000)
        val hexTag = String.format("%04X", rnd.nextInt(0xFFFF))
        val batPct = (58 + rnd.nextInt(39)) / 100.0
        val batCharging = rnd.nextBoolean()
        val sampleRate = if (rnd.nextInt(4) == 0) 44100 else 48000
        val quotaGb = listOf(64L, 128L, 128L, 256L)[rnd.nextInt(4)]
        val storageQuota = quotaGb * 1024L * 1024L * 1024L + (rnd.nextInt(512) * 1024L * 1024L)
        val heapLimit = listOf(1073741824L, 2172649472L, 4294705152L)[rnd.nextInt(3)]
        val prefersDark = rnd.nextBoolean()

        val mobileUa = "Mozilla/5.0 (Linux; Android ${mob.androidVer}; ${mob.model}) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${mob.chromeVer} Mobile Safari/537.36"
        val desktopUa = "Mozilla/5.0 (${desk.osUaToken}) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$deskVer Safari/537.36"

        return TabIdentity(
            idTag = "#$hexTag",
            noiseSeed = seed,
            mobileUa = mobileUa,
            mobileManufacturer = mob.manufacturer,
            mobileModel = mob.model,
            mobileAndroidVer = mob.androidVer,
            mobileChromeVer = mob.chromeVer,
            desktopUa = desktopUa,
            desktopPlatform = desk.navigatorPlatform,
            desktopPlatformVer = desk.chPlatform,
            desktopArch = desk.arch,
            desktopChromeVer = deskVer,
            cores = mob.cores,
            ramGb = mob.ramGb,
            mobileWidth = mob.width,
            mobileHeight = mob.height,
            mobileDpr = mob.dpr,
            desktopWidth = desk.width,
            desktopHeight = desk.height,
            desktopDpr = desk.dpr,
            desktopTaskbarPx = desk.taskbarPx,
            mobileGpuVendor = mob.gpuVendor,
            mobileGpuRenderer = mob.gpuRenderer,
            desktopGpuVendor = desk.gpuVendor,
            desktopGpuRenderer = desk.gpuRenderer,
            timeZoneId = tzId,
            tzOffsetMinutes = tzOffMins,
            rawOffsetSeconds = rawSec,
            batteryLevel = batPct,
            batteryCharging = batCharging,
            audioSampleRate = sampleRate,
            storageQuotaBytes = storageQuota,
            jsHeapLimitBytes = heapLimit,
            refreshRateHz = 60,
            prefersDarkScheme = prefersDark
        )
    }

    fun generateIdentityForGeo(geo: DarkWebNetEngine.GeoLocationInfo): TabIdentity {
        val base = generateRandomIdentity()
        val tzId = geo.timezone.trim().ifEmpty { base.timeZoneId }
        val rawSec = if (geo.rawOffsetSeconds != 0 || tzId.equals("UTC", ignoreCase = true) || tzId.equals("Europe/London", ignoreCase = true)) {
            geo.rawOffsetSeconds
        } else {
            resolveOffsetSecondsForTz(tzId)
        }
        val tzOffMins = -(rawSec / 60)
        return base.copy(
            timeZoneId = tzId,
            tzOffsetMinutes = tzOffMins,
            rawOffsetSeconds = rawSec
        )
    }

    fun formatGmtOffset(offsetSec: Int): String {
        val sign = if (offsetSec >= 0) "+" else "-"
        val absSec = Math.abs(offsetSec)
        val hrs = absSec / 3600
        val mins = (absSec % 3600) / 60
        return String.format(Locale.US, "GMT%s%02d%02d", sign, hrs, mins)
    }

    fun resolveUserAgent(identity: TabIdentity, isDesktopMode: Boolean): String {
        return if (isDesktopMode) identity.desktopUa else identity.mobileUa
    }

    fun buildClientHintsHeaders(identity: TabIdentity, isDesktopMode: Boolean): Map<String, String> {
        val chromeFull = if (isDesktopMode) identity.desktopChromeVer else identity.mobileChromeVer
        val major = chromeFull.substringBefore('.')
        val platformName = if (isDesktopMode) identity.desktopPlatformVer else "Android"
        val mobFlag = if (isDesktopMode) "?0" else "?1"
        return mapOf(
            "Sec-CH-UA" to "\"Chromium\";v=\"$major\", \"Google Chrome\";v=\"$major\", \"Not?A_Brand\";v=\"24\"",
            "Sec-CH-UA-Mobile" to mobFlag,
            "Sec-CH-UA-Platform" to "\"$platformName\""
        )
    }

    fun buildAntiFingerprintJs(
        identity: TabIdentity,
        isDesktopMode: Boolean,
        langProfile: DarkWebNetEngine.LanguageProfile = DarkWebNetEngine.resolveCountryLanguage(DarkWebNetEngine.DEFAULT_CUSTOM_LANGUAGE),
        blockWebRtc: Boolean = true,
        blockTrackers: Boolean = true
    ): String {
        val ua = JSONObject.quote(resolveUserAgent(identity, isDesktopMode))
        val platform = JSONObject.quote(if (isDesktopMode) identity.desktopPlatform else "Linux armv8l")
        val platformName = JSONObject.quote(if (isDesktopMode) identity.desktopPlatformVer else "Android")
        val model = JSONObject.quote(if (isDesktopMode) "" else identity.mobileModel)
        val chromeFull = if (isDesktopMode) identity.desktopChromeVer else identity.mobileChromeVer
        val chromeMajor = chromeFull.substringBefore('.')
        val uaMajorQuoted = JSONObject.quote(chromeMajor)
        val uaFullQuoted = JSONObject.quote(chromeFull)
        val gpuVendor = JSONObject.quote(if (isDesktopMode) identity.desktopGpuVendor else identity.mobileGpuVendor)
        val gpuRenderer = JSONObject.quote(if (isDesktopMode) identity.desktopGpuRenderer else identity.mobileGpuRenderer)
        val tzQuoted = JSONObject.quote(identity.timeZoneId)
        val gmtString = formatGmtOffset(identity.rawOffsetSeconds)
        val gmtStrQuoted = JSONObject.quote(gmtString)
        val primaryLangQuoted = JSONObject.quote(langProfile.displayTag)
        val langListJson = JSONArray(langProfile.jsLanguages).toString()

        val scrW = if (isDesktopMode) identity.desktopWidth else identity.mobileWidth
        val scrH = if (isDesktopMode) identity.desktopHeight else identity.mobileHeight
        val availH = if (isDesktopMode) (identity.desktopHeight - identity.desktopTaskbarPx).coerceAtLeast(480) else identity.mobileHeight
        val dpr = if (isDesktopMode) identity.desktopDpr else identity.mobileDpr
        val archQuoted = JSONObject.quote(if (isDesktopMode) identity.desktopArch else "arm")
        val manufQuoted = JSONObject.quote(if (isDesktopMode) "" else identity.mobileManufacturer)
        val touchPts = if (isDesktopMode) 0 else 5
        val mobileBool = if (isDesktopMode) "false" else "true"
        val batChargingBool = if (identity.batteryCharging) "true" else "false"
        val darkSchemeBool = if (identity.prefersDarkScheme) "true" else "false"
        val blockWebRtcBool = if (blockWebRtc) "true" else "false"
        val blockTrackersBool = if (blockTrackers) "true" else "false"

        return """
            (function(){
              var CFG = {
                SEED: ${identity.noiseSeed},
                UA: $ua,
                PLAT: $platform,
                PLAT_NAME: $platformName,
                ARCH: $archQuoted,
                MANUF: $manufQuoted,
                MODEL: $model,
                MAJ: $uaMajorQuoted,
                FULL: $uaFullQuoted,
                AND_VER: ${JSONObject.quote(identity.mobileAndroidVer)},
                CORES: ${identity.cores},
                RAM: ${identity.ramGb},
                SW: $scrW,
                SH: $scrH,
                AVAIL_H: $availH,
                DPR: $dpr,
                REFRESH_HZ: ${identity.refreshRateHz},
                DARK_SCHEME: $darkSchemeBool,
                TOUCH: $touchPts,
                IS_MOB: $mobileBool,
                GPU_V: $gpuVendor,
                GPU_R: $gpuRenderer,
                TZ_ID: $tzQuoted,
                TZ_OFF: ${identity.tzOffsetMinutes},
                RAW_SEC: ${identity.rawOffsetSeconds},
                GMT_STR: $gmtStrQuoted,
                BAT_LVL: ${identity.batteryLevel},
                BAT_CHG: $batChargingBool,
                LANG: $primaryLangQuoted,
                LANGS: $langListJson,
                SAMPLE_RATE: ${identity.audioSampleRate},
                STORAGE_QUOTA: ${identity.storageQuotaBytes},
                HEAP_LIMIT: ${identity.jsHeapLimitBytes},
                BLOCK_WEBRTC: $blockWebRtcBool,
                BLOCK_TRACKERS: $blockTrackersBool
              };

              function applyStealthToWindow(win) {
                if (!win) return;
                try {
                  if (win.__dw_stealth_v3) return;
                  Object.defineProperty(win, '__dw_stealth_v3', {
                    value: CFG.SEED + '|' + CFG.TZ_ID + '|' + CFG.LANG,
                    enumerable: false,
                    configurable: true,
                    writable: true
                  });
                } catch(e) { return; }

                try {
                  var _Object = win.Object;
                  var _Function = win.Function;
                  var _WeakMap = win.WeakMap;
                  var _WeakSet = win.WeakSet;
                  var _Date = win.Date;
                  var _Intl = win.Intl;
                  var _Promise = win.Promise;

                  // 0. Native Function toString Cloaking
                  var _fnToString = _Function.prototype.toString;
                  var _nativeMap = (typeof _WeakMap !== 'undefined') ? new _WeakMap() : null;
                  function makeNative(fn, name) {
                    if (typeof fn === 'function') {
                      var n = (name !== undefined && name !== null) ? String(name) : (fn.name || '');
                      var str = 'function ' + n + '() { [native code] }';
                      if (_nativeMap) _nativeMap.set(fn, str);
                      try { _Object.defineProperty(fn, 'name', { value: n, configurable: true }); } catch(e){}
                    }
                    return fn;
                  }
                  if (!_Function.prototype.__dw_ts_patched) {
                    var patchedToString = function toString() {
                      if (_nativeMap && _nativeMap.has(this)) return _nativeMap.get(this);
                      return _fnToString.apply(this, arguments);
                    };
                    makeNative(patchedToString, 'toString');
                    try {
                      _Object.defineProperty(_Function.prototype, '__dw_ts_patched', { value: true, enumerable: false, configurable: true });
                      _Function.prototype.toString = patchedToString;
                    } catch(e){}
                  }

                  function defProp(obj, prop, val, isGetter) {
                    if (!obj) return;
                    try {
                      if (isGetter) {
                        var getter = makeNative(function(){ return val; }, 'get ' + prop);
                        _Object.defineProperty(obj, prop, { get: getter, enumerable: false, configurable: true });
                      } else {
                        _Object.defineProperty(obj, prop, { value: val, writable: true, enumerable: false, configurable: true });
                      }
                    } catch(e){}
                  }

                  // Deterministic fast PRNG for consistent per-session noise
                  function seededHash(x) {
                    var h = (CFG.SEED ^ (x | 0)) >>> 0;
                    h = Math.imul(h ^ (h >>> 16), 2246822507) >>> 0;
                    h = Math.imul(h ^ (h >>> 13), 3266489909) >>> 0;
                    return ((h ^ (h >>> 16)) >>> 0) / 4294967296;
                  }

                  // 1. Genuine Google Chrome Object (Hides Android WebView runtime)
                  if (!win.chrome) {
                    win.chrome = {
                      app: {
                        isInstalled: false,
                        InstallState: { DISABLED: 'disabled', INSTALLED: 'installed', NOT_INSTALLED: 'not_installed' },
                        RunningState: { CANNOT_RUN: 'cannot_run', READY_TO_RUN: 'ready_to_run', RUNNING: 'running' },
                        getDetails: makeNative(function(){ return null; }, 'getDetails'),
                        getIsInstalled: makeNative(function(){ return false; }, 'getIsInstalled'),
                        installState: makeNative(function(cb){ if(cb) cb('not_installed'); }, 'installState'),
                        runningState: makeNative(function(){ return 'cannot_run'; }, 'runningState')
                      },
                      csi: makeNative(function(){
                        var now = _Date.now();
                        return { onloadT: now, pageT: win.performance ? win.performance.now() : 120, startE: now - 420, tran: 15 };
                      }, 'csi'),
                      loadTimes: makeNative(function(){
                        var now = _Date.now() / 1000;
                        return {
                          requestTime: now - 0.4,
                          startLoadTime: now - 0.4,
                          commitLoadTime: now - 0.2,
                          finishDocumentLoadTime: now - 0.05,
                          finishLoadTime: now,
                          firstPaintTime: now - 0.1,
                          firstPaintAfterLoadTime: 0,
                          navigationType: 'Other',
                          wasFetchedViaSpdy: true,
                          wasNpnNegotiated: true,
                          npnNegotiatedProtocol: 'h2',
                          wasAlternateProtocolAvailable: false,
                          connectionInfo: 'h2'
                        };
                      }, 'loadTimes')
                    };
                  }

                  // 2. Navigator Identity, Hardware, Locale & Anti-Peripheral Cloak
                  var NavProto = win.Navigator ? win.Navigator.prototype : null;
                  var nav = win.navigator;
                  var frozenLangs = _Object.freeze(CFG.LANGS.slice());

                  defProp(NavProto, 'userAgent', CFG.UA, true);
                  defProp(nav, 'userAgent', CFG.UA, true);
                  defProp(NavProto, 'appName', 'Netscape', true);
                  defProp(NavProto, 'appCodeName', 'Mozilla', true);
                  defProp(NavProto, 'appVersion', CFG.UA.replace(/^Mozilla\//, ''), true);
                  defProp(NavProto, 'product', 'Gecko', true);
                  defProp(NavProto, 'productSub', '20030107', true);
                  defProp(NavProto, 'vendor', 'Google Inc.', true);
                  defProp(NavProto, 'vendorSub', '', true);
                  defProp(NavProto, 'platform', CFG.PLAT, true);
                  defProp(nav, 'platform', CFG.PLAT, true);
                  defProp(NavProto, 'hardwareConcurrency', CFG.CORES, true);
                  defProp(nav, 'hardwareConcurrency', CFG.CORES, true);
                  defProp(NavProto, 'deviceMemory', CFG.RAM, true);
                  defProp(nav, 'deviceMemory', CFG.RAM, true);
                  defProp(NavProto, 'maxTouchPoints', CFG.TOUCH, true);
                  defProp(nav, 'maxTouchPoints', CFG.TOUCH, true);
                  defProp(NavProto, 'webdriver', false, true);
                  defProp(nav, 'webdriver', false, true);
                  defProp(NavProto, 'cookieEnabled', true, true);
                  defProp(NavProto, 'onLine', true, true);
                  defProp(nav, 'onLine', true, true);
                  defProp(NavProto, 'doNotTrack', '1', true);
                  defProp(NavProto, 'globalPrivacyControl', true, true);
                  defProp(nav, 'globalPrivacyControl', true, true);
                  defProp(NavProto, 'oscpu', undefined, true);
                  defProp(NavProto, 'pdfViewerEnabled', !CFG.IS_MOB, true);
                  defProp(NavProto, 'language', CFG.LANG, true);
                  defProp(nav, 'language', CFG.LANG, true);
                  defProp(NavProto, 'languages', frozenLangs, true);
                  defProp(nav, 'languages', frozenLangs, true);

                  // Strip WebDriver / Selenium / Headless Automation Signals (#104, #105)
                  var autoGlobals = [
                    '__webdriver_evaluate', '__selenium_evaluate', '__webdriver_script_function',
                    '__webdriver_script_func', '__webdriver_script_fn', '__fxdriver_evaluate',
                    '__driver_unwrapped', '__webdriver_unwrapped', '__driver_evaluate',
                    '__selenium_unwrapped', '__fxdriver_unwrapped', '_phantom', 'callPhantom',
                    '__nightmare', 'domAutomation', 'domAutomationController', '_Selenium_IDE_Recorder'
                  ];
                  for (var ai = 0; ai < autoGlobals.length; ai++) {
                    try { delete win[autoGlobals[ai]]; } catch(e){}
                    try { if (win.document) delete win.document[autoGlobals[ai]]; } catch(e){}
                  }
                  try {
                    if (win.document) {
                      defProp(win.document, 'visibilityState', 'visible', true);
                      defProp(win.document, 'hidden', false, true);
                      win.document.hasFocus = makeNative(function hasFocus(){ return true; }, 'hasFocus');
                    }
                  } catch(e){}

                  // Hide hardware peripherals/APIs that expose exact phone chipset/model
                  var hiddenApis = [
                    'bluetooth', 'usb', 'hid', 'serial', 'nfc', 'devicePosture',
                    'keyboard', 'managed', 'xr', 'ink', 'windowControlsOverlay',
                    'virtualKeyboard', 'scheduling', 'getInstalledRelatedApps',
                    'contacts', 'wakeLock', 'presentation'
                  ];
                  for (var hi = 0; hi < hiddenApis.length; hi++) {
                    defProp(NavProto, hiddenApis[hi], undefined, true);
                  }
                  var hiddenWinApis = ['queryLocalFonts', 'getScreenDetails', 'IdleDetector', 'EyeDropper'];
                  for (var hwi = 0; hwi < hiddenWinApis.length; hwi++) {
                    defProp(win, hiddenWinApis[hwi], undefined, true);
                  }
                  if (NavProto && typeof NavProto.getGamepads === 'function') {
                    NavProto.getGamepads = makeNative(function getGamepads(){ return [null, null, null, null]; }, 'getGamepads');
                  }
                  if (!CFG.IS_MOB) {
                    try { delete win.ontouchstart; } catch(e){}
                    try { delete win.TouchEvent; } catch(e){}
                    defProp(win, 'ontouchstart', undefined, true);
                    defProp(win, 'TouchEvent', undefined, true);
                  }
                  if (nav && typeof nav.vibrate === 'function') {
                    nav.vibrate = makeNative(function(){ return false; }, 'vibrate');
                  }

                  // Realistic Chrome Plugins & MimeTypes (Desktop 5 standard PDF plugins vs Mobile empty) (#105, #106)
                  try {
                    if (CFG.IS_MOB) {
                      var emptyPlg = { length: 0, item: makeNative(function(){ return null; }, 'item'), namedItem: makeNative(function(){ return null; }, 'namedItem'), refresh: makeNative(function(){}, 'refresh') };
                      defProp(NavProto, 'plugins', emptyPlg, true);
                      defProp(NavProto, 'mimeTypes', emptyPlg, true);
                    } else {
                      var pdfNames = ['PDF Viewer', 'Chrome PDF Viewer', 'Chromium PDF Viewer', 'Microsoft Edge PDF Viewer', 'WebKit built-in PDF'];
                      var deskPlugins = {
                        length: pdfNames.length,
                        item: makeNative(function item(idx){ return deskPlugins[idx] || null; }, 'item'),
                        namedItem: makeNative(function namedItem(nm){
                          for (var pi = 0; pi < pdfNames.length; pi++) { if (pdfNames[pi] === nm) return deskPlugins[pi]; }
                          return null;
                        }, 'namedItem'),
                        refresh: makeNative(function refresh(){}, 'refresh')
                      };
                      var pdfMime = { type: 'application/pdf', suffixes: 'pdf', description: 'Portable Document Format' };
                      var textPdfMime = { type: 'text/pdf', suffixes: 'pdf', description: 'Portable Document Format' };
                      for (var pdi = 0; pdi < pdfNames.length; pdi++) {
                        deskPlugins[pdi] = {
                          name: pdfNames[pdi],
                          filename: 'internal-pdf-viewer',
                          description: 'Portable Document Format',
                          length: 2,
                          0: pdfMime,
                          1: textPdfMime
                        };
                      }
                      var deskMimes = {
                        length: 2,
                        0: pdfMime,
                        1: textPdfMime,
                        item: makeNative(function item(idx){ return deskMimes[idx] || null; }, 'item'),
                        namedItem: makeNative(function namedItem(nm){ return nm === 'application/pdf' ? pdfMime : (nm === 'text/pdf' ? textPdfMime : null); }, 'namedItem')
                      };
                      defProp(NavProto, 'plugins', deskPlugins, true);
                      defProp(NavProto, 'mimeTypes', deskMimes, true);
                    }
                  } catch(e){}

                  // 3. Network Information Cloak (#9, #90-#95)
                  var fakeConn = {
                    effectiveType: '4g',
                    rtt: 50 + (CFG.SEED % 4) * 25,
                    downlink: 8.5 + (CFG.SEED % 4) * 0.5,
                    downlinkMax: CFG.IS_MOB ? 10 : Infinity,
                    saveData: false,
                    type: CFG.IS_MOB ? 'cellular' : 'ethernet',
                    onchange: null,
                    addEventListener: makeNative(function(){}, 'addEventListener'),
                    removeEventListener: makeNative(function(){}, 'removeEventListener')
                  };
                  defProp(NavProto, 'connection', fakeConn, true);
                  defProp(nav, 'connection', fakeConn, true);
                  defProp(NavProto, 'webkitConnection', fakeConn, true);
                  defProp(NavProto, 'mozConnection', fakeConn, true);

                  // 4. Chromium Client Hints (Full High-Entropy Cohesion) (#24-#29, #36-#40, #106)
                  var brands = [
                    { brand: 'Chromium', version: CFG.MAJ },
                    { brand: 'Google Chrome', version: CFG.MAJ },
                    { brand: 'Not?A_Brand', version: '24' }
                  ];
                  var fullBrands = [
                    { brand: 'Chromium', version: CFG.FULL },
                    { brand: 'Google Chrome', version: CFG.FULL },
                    { brand: 'Not?A_Brand', version: '24.0.0.0' }
                  ];
                  var uad = {
                    brands: brands,
                    mobile: CFG.IS_MOB,
                    platform: CFG.PLAT_NAME,
                    getHighEntropyValues: makeNative(function(hints) {
                      return _Promise.resolve({
                        architecture: CFG.ARCH,
                        bitness: '64',
                        brands: brands,
                        formFactors: [CFG.IS_MOB ? 'Mobile' : 'Desktop'],
                        fullVersionList: fullBrands,
                        mobile: CFG.IS_MOB,
                        model: CFG.MODEL,
                        platform: CFG.PLAT_NAME,
                        platformVersion: CFG.IS_MOB ? (CFG.AND_VER + '.0.0') : (CFG.PLAT_NAME === 'macOS' ? '14.5.0' : '15.0.0'),
                        uaFullVersion: CFG.FULL,
                        wow64: false
                      });
                    }, 'getHighEntropyValues'),
                    toJSON: makeNative(function() { return { brands: brands, mobile: CFG.IS_MOB, platform: CFG.PLAT_NAME }; }, 'toJSON')
                  };
                  defProp(NavProto, 'userAgentData', uad, true);
                  defProp(nav, 'userAgentData', uad, true);

                  // 5. Storage Quota & Performance Memory/Timing Cloak (Hides real phone RAM & 64/128/256GB storage)
                  try {
                    if (nav && nav.storage && typeof nav.storage.estimate === 'function') {
                      var fakeUsage = Math.floor((CFG.SEED % 40 + 5) * 1024 * 1024);
                      nav.storage.estimate = makeNative(function() {
                        return _Promise.resolve({ quota: CFG.STORAGE_QUOTA, usage: fakeUsage });
                      }, 'estimate');
                    }
                  } catch(e){}
                  try {
                    if (win.performance) {
                      var fakeMem = {
                        jsHeapSizeLimit: CFG.HEAP_LIMIT,
                        totalJSHeapSize: Math.floor(CFG.HEAP_LIMIT * 0.04) + ((CFG.SEED % 1000) * 4096),
                        usedJSHeapSize: Math.floor(CFG.HEAP_LIMIT * 0.025) + ((CFG.SEED % 700) * 4096)
                      };
                      defProp(win.performance, 'memory', fakeMem, true);
                      if (typeof win.performance.now === 'function' && !win.performance.__dw_now_patched) {
                        var _origPerfNow = win.performance.now.bind(win.performance);
                        win.performance.now = makeNative(function() {
                          return Math.round(_origPerfNow() * 10) / 10;
                        }, 'now');
                        win.performance.__dw_now_patched = true;
                      }
                    }
                  } catch(e){}

                  // 6. FULL ICU-BACKED TIMEZONE & LOCALE VIRTUALIZATION
                  // Completely hides the real phone timezone across Date, Date(), getTimezoneOffset(),
                  // Jan/Jul DST probes, getHours/getMinutes/getDate/getDay/getMonth/getFullYear,
                  // toString/toTimeString/toDateString, toLocale*String, and ALL Intl.* APIs!
                  var _OrigDTF = (_Intl && _Intl.DateTimeFormat) ? _Intl.DateTimeFormat : null;
                  var _OrigDate = _Date;
                  var _origGetTime = _OrigDate.prototype.getTime;
                  var _daysShort = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];
                  var _monthsShort = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
                  function _pad2(n) { return (n < 10 ? '0' : '') + n; }

                  var _icuPartsFmt = null;
                  var _icuLongNameFmt = null;
                  var _icuValid = false;
                  if (_OrigDTF) {
                    try {
                      _icuPartsFmt = new _OrigDTF('en-US', {
                        timeZone: CFG.TZ_ID,
                        year: 'numeric',
                        month: '2-digit',
                        day: '2-digit',
                        weekday: 'short',
                        hour: '2-digit',
                        minute: '2-digit',
                        second: '2-digit',
                        hourCycle: 'h23'
                      });
                      _icuLongNameFmt = new _OrigDTF('en-US', {
                        timeZone: CFG.TZ_ID,
                        timeZoneName: 'long'
                      });
                      _icuPartsFmt.formatToParts(new _OrigDate(0));
                      _icuValid = true;
                    } catch(e) { _icuValid = false; }
                  }

                  function _computeTzParts(ms) {
                    if (typeof ms !== 'number' || !isFinite(ms)) return null;
                    if (_icuValid && _icuPartsFmt) {
                      try {
                        var parts = _icuPartsFmt.formatToParts(new _OrigDate(ms));
                        var y = 1970, mo = 1, da = 1, ho = 0, mi = 0, se = 0, wdStr = 'Thu';
                        for (var pi = 0; pi < parts.length; pi++) {
                          var pt = parts[pi];
                          if (pt.type === 'year') y = parseInt(pt.value, 10);
                          else if (pt.type === 'month') mo = parseInt(pt.value, 10);
                          else if (pt.type === 'day') da = parseInt(pt.value, 10);
                          else if (pt.type === 'hour') ho = parseInt(pt.value, 10) % 24;
                          else if (pt.type === 'minute') mi = parseInt(pt.value, 10);
                          else if (pt.type === 'second') se = parseInt(pt.value, 10);
                          else if (pt.type === 'weekday') wdStr = pt.value;
                        }
                        var wdIdx = _daysShort.indexOf(wdStr);
                        if (wdIdx < 0) wdIdx = new _OrigDate(_OrigDate.UTC(y, mo - 1, da)).getUTCDay();
                        var localAsUtcMs = _OrigDate.UTC(y, mo - 1, da, ho, mi, se, ((ms % 1000) + 1000) % 1000);
                        var offsetMinFromUtc = Math.round((localAsUtcMs - ms) / 60000);
                        var jsTzOffset = -offsetMinFromUtc; // JS getTimezoneOffset = UTC - local
                        var sign = offsetMinFromUtc >= 0 ? '+' : '-';
                        var absM = Math.abs(offsetMinFromUtc);
                        var gmtStr = 'GMT' + sign + _pad2(Math.floor(absM / 60)) + _pad2(absM % 60);
                        var longName = CFG.TZ_ID;
                        try {
                          var lp = _icuLongNameFmt.formatToParts(new _OrigDate(ms));
                          for (var li = 0; li < lp.length; li++) {
                            if (lp[li].type === 'timeZoneName' && lp[li].value) {
                              longName = lp[li].value;
                              break;
                            }
                          }
                        } catch(e){}
                        return {
                          year: y, month: mo - 1, date: da, day: wdIdx,
                          hours: ho, minutes: mi, seconds: se,
                          ms: ((ms % 1000) + 1000) % 1000,
                          dayName: _daysShort[wdIdx],
                          monthName: _monthsShort[mo - 1],
                          tzOffset: jsTzOffset,
                          gmtStr: gmtStr,
                          tzLongName: longName
                        };
                      } catch(e){}
                    }
                    // Fallback using static RAW_SEC
                    var target = new _OrigDate(ms + (CFG.RAW_SEC * 1000));
                    return {
                      year: target.getUTCFullYear(),
                      month: target.getUTCMonth(),
                      date: target.getUTCDate(),
                      day: target.getUTCDay(),
                      hours: target.getUTCHours(),
                      minutes: target.getUTCMinutes(),
                      seconds: target.getUTCSeconds(),
                      ms: target.getUTCMilliseconds(),
                      dayName: _daysShort[target.getUTCDay()],
                      monthName: _monthsShort[target.getUTCMonth()],
                      tzOffset: CFG.TZ_OFF,
                      gmtStr: CFG.GMT_STR,
                      tzLongName: CFG.TZ_ID
                    };
                  }

                  function _partsOf(d) {
                    try { return _computeTzParts(_origGetTime.call(d)); } catch(e) { return null; }
                  }

                  // Patch Date.prototype local getters & stringifiers
                  var dp = _OrigDate.prototype;
                  dp.getTimezoneOffset = makeNative(function getTimezoneOffset() {
                    var p = _partsOf(this);
                    return p ? p.tzOffset : CFG.TZ_OFF;
                  }, 'getTimezoneOffset');
                  dp.getFullYear = makeNative(function getFullYear() {
                    var p = _partsOf(this);
                    return p ? p.year : NaN;
                  }, 'getFullYear');
                  dp.getYear = makeNative(function getYear() {
                    var p = _partsOf(this);
                    return p ? (p.year - 1900) : NaN;
                  }, 'getYear');
                  dp.getMonth = makeNative(function getMonth() {
                    var p = _partsOf(this);
                    return p ? p.month : NaN;
                  }, 'getMonth');
                  dp.getDate = makeNative(function getDate() {
                    var p = _partsOf(this);
                    return p ? p.date : NaN;
                  }, 'getDate');
                  dp.getDay = makeNative(function getDay() {
                    var p = _partsOf(this);
                    return p ? p.day : NaN;
                  }, 'getDay');
                  dp.getHours = makeNative(function getHours() {
                    var p = _partsOf(this);
                    return p ? p.hours : NaN;
                  }, 'getHours');
                  dp.getMinutes = makeNative(function getMinutes() {
                    var p = _partsOf(this);
                    return p ? p.minutes : NaN;
                  }, 'getMinutes');
                  dp.getSeconds = makeNative(function getSeconds() {
                    var p = _partsOf(this);
                    return p ? p.seconds : NaN;
                  }, 'getSeconds');

                  dp.toString = makeNative(function toString() {
                    var p = _partsOf(this);
                    if (!p) return 'Invalid Date';
                    return p.dayName + ' ' + p.monthName + ' ' + _pad2(p.date) + ' ' + p.year + ' ' +
                           _pad2(p.hours) + ':' + _pad2(p.minutes) + ':' + _pad2(p.seconds) + ' ' +
                           p.gmtStr + ' (' + p.tzLongName + ')';
                  }, 'toString');

                  dp.toTimeString = makeNative(function toTimeString() {
                    var p = _partsOf(this);
                    if (!p) return 'Invalid Date';
                    return _pad2(p.hours) + ':' + _pad2(p.minutes) + ':' + _pad2(p.seconds) + ' ' +
                           p.gmtStr + ' (' + p.tzLongName + ')';
                  }, 'toTimeString');

                  dp.toDateString = makeNative(function toDateString() {
                    var p = _partsOf(this);
                    if (!p) return 'Invalid Date';
                    return p.dayName + ' ' + p.monthName + ' ' + _pad2(p.date) + ' ' + p.year;
                  }, 'toDateString');

                  dp.toLocaleString = makeNative(function toLocaleString(locales, options) {
                    var t = _origGetTime.call(this);
                    if (!isFinite(t)) return 'Invalid Date';
                    var loc = (locales === undefined) ? CFG.LANG : locales;
                    var opts = _Object.assign({
                      year: 'numeric', month: 'numeric', day: 'numeric',
                      hour: 'numeric', minute: '2-digit', second: '2-digit'
                    }, options || {});
                    if (!opts.timeZone) opts.timeZone = CFG.TZ_ID;
                    try { return new _OrigDTF(loc, opts).format(this); } catch(e) { return this.toString(); }
                  }, 'toLocaleString');

                  dp.toLocaleDateString = makeNative(function toLocaleDateString(locales, options) {
                    var t = _origGetTime.call(this);
                    if (!isFinite(t)) return 'Invalid Date';
                    var loc = (locales === undefined) ? CFG.LANG : locales;
                    var opts = _Object.assign({
                      year: 'numeric', month: 'numeric', day: 'numeric'
                    }, options || {});
                    if (!opts.timeZone) opts.timeZone = CFG.TZ_ID;
                    try { return new _OrigDTF(loc, opts).format(this); } catch(e) { return this.toDateString(); }
                  }, 'toLocaleDateString');

                  dp.toLocaleTimeString = makeNative(function toLocaleTimeString(locales, options) {
                    var t = _origGetTime.call(this);
                    if (!isFinite(t)) return 'Invalid Date';
                    var loc = (locales === undefined) ? CFG.LANG : locales;
                    var opts = _Object.assign({
                      hour: 'numeric', minute: '2-digit', second: '2-digit'
                    }, options || {});
                    if (!opts.timeZone) opts.timeZone = CFG.TZ_ID;
                    try { return new _OrigDTF(loc, opts).format(this); } catch(e) { return this.toTimeString(); }
                  }, 'toLocaleTimeString');

                  // Wrap window.Date so Date() without `new` and new Date(y, m, d, ...) use spoofed TZ
                  try {
                    var PatchedDate = function Date() {
                      if (!(this instanceof PatchedDate)) {
                        return new _OrigDate().toString();
                      }
                      var a = arguments;
                      if (a.length === 0) return new _OrigDate();
                      if (a.length === 1) return new _OrigDate(a[0]);
                      var y = Number(a[0]);
                      if (y >= 0 && y <= 99) y += 1900;
                      var mo = Number(a[1]);
                      var da = a.length > 2 ? Number(a[2]) : 1;
                      var ho = a.length > 3 ? Number(a[3]) : 0;
                      var mi = a.length > 4 ? Number(a[4]) : 0;
                      var se = a.length > 5 ? Number(a[5]) : 0;
                      var ms = a.length > 6 ? Number(a[6]) : 0;
                      var approxUtc = _OrigDate.UTC(y, mo, da, ho, mi, se, ms);
                      var p1 = _computeTzParts(approxUtc);
                      var offMin = p1 ? p1.tzOffset : CFG.TZ_OFF;
                      var adjusted = approxUtc + (offMin * 60000);
                      var p2 = _computeTzParts(adjusted);
                      if (p2 && p2.tzOffset !== offMin) {
                        adjusted = approxUtc + (p2.tzOffset * 60000);
                      }
                      return new _OrigDate(adjusted);
                    };
                    PatchedDate.prototype = _OrigDate.prototype;
                    PatchedDate.now = _OrigDate.now;
                    PatchedDate.parse = _OrigDate.parse;
                    PatchedDate.UTC = _OrigDate.UTC;
                    _Object.defineProperty(PatchedDate, 'length', { value: 7, configurable: true });
                    makeNative(PatchedDate, 'Date');
                    win.Date = PatchedDate;
                  } catch(e){}

                  // Patch ALL Intl constructors & resolvedOptions for unified spoofed TZ + Locale
                  if (_Intl && _OrigDTF) {
                    try {
                      var PatchedDTF = function DateTimeFormat(locales, options) {
                        var loc = (locales === undefined) ? CFG.LANG : locales;
                        var opts = options ? _Object.assign({}, options) : {};
                        if (!opts.timeZone) opts.timeZone = CFG.TZ_ID;
                        return new _OrigDTF(loc, opts);
                      };
                      PatchedDTF.prototype = _OrigDTF.prototype;
                      PatchedDTF.supportedLocalesOf = _OrigDTF.supportedLocalesOf;
                      makeNative(PatchedDTF, 'DateTimeFormat');
                      _Intl.DateTimeFormat = PatchedDTF;

                      var _origDtfResolved = _OrigDTF.prototype.resolvedOptions;
                      _OrigDTF.prototype.resolvedOptions = makeNative(function resolvedOptions() {
                        var res = _origDtfResolved.apply(this, arguments);
                        try {
                          return _Object.assign({}, res, {
                            timeZone: res.timeZone || CFG.TZ_ID,
                            locale: res.locale || CFG.LANG
                          });
                        } catch(e) { return res; }
                      }, 'resolvedOptions');
                    } catch(e){}

                    var intlNames = ['NumberFormat', 'Collator', 'PluralRules', 'RelativeTimeFormat', 'ListFormat', 'DisplayNames', 'Segmenter'];
                    for (var ii = 0; ii < intlNames.length; ii++) {
                      (function(name) {
                        try {
                          var OrigCtor = _Intl[name];
                          if (typeof OrigCtor !== 'function') return;
                          var Wrapped = function(locales, options) {
                            var loc = (locales === undefined) ? CFG.LANG : locales;
                            return new OrigCtor(loc, options);
                          };
                          Wrapped.prototype = OrigCtor.prototype;
                          if (OrigCtor.supportedLocalesOf) Wrapped.supportedLocalesOf = OrigCtor.supportedLocalesOf;
                          makeNative(Wrapped, name);
                          _Intl[name] = Wrapped;
                        } catch(e){}
                      })(intlNames[ii]);
                    }
                  }

                  // 7. Screen, Viewport, Orientation, Refresh Rate & CSS matchMedia Cohesion (#46-#55, #96-#102)
                  if (win.Screen && win.Screen.prototype) {
                    defProp(win.Screen.prototype, 'width', CFG.SW, true);
                    defProp(win.Screen.prototype, 'height', CFG.SH, true);
                    defProp(win.Screen.prototype, 'availWidth', CFG.SW, true);
                    defProp(win.Screen.prototype, 'availHeight', CFG.AVAIL_H, true);
                    defProp(win.Screen.prototype, 'availLeft', 0, true);
                    defProp(win.Screen.prototype, 'availTop', 0, true);
                    defProp(win.Screen.prototype, 'colorDepth', 24, true);
                    defProp(win.Screen.prototype, 'pixelDepth', 24, true);
                    defProp(win.Screen.prototype, 'orientation', {
                      type: CFG.IS_MOB ? 'portrait-primary' : 'landscape-primary',
                      angle: 0,
                      onchange: null,
                      lock: makeNative(function(){ return _Promise.resolve(); }, 'lock'),
                      unlock: makeNative(function(){}, 'unlock'),
                      addEventListener: makeNative(function(){}, 'addEventListener'),
                      removeEventListener: makeNative(function(){}, 'removeEventListener')
                    }, true);
                  }
                  defProp(win, 'devicePixelRatio', CFG.DPR, true);
                  defProp(win, 'outerWidth', CFG.SW, true);
                  defProp(win, 'outerHeight', CFG.SH, true);
                  defProp(win, 'screenX', 0, true);
                  defProp(win, 'screenY', 0, true);
                  defProp(win, 'screenLeft', 0, true);
                  defProp(win, 'screenTop', 0, true);

                  // Normalize Refresh Rate (#55): snap requestAnimationFrame timestamps to a clean 60Hz grid
                  try {
                    if (typeof win.requestAnimationFrame === 'function' && !win.__dw_raf_patched) {
                      var _origRaf = win.requestAnimationFrame.bind(win);
                      var _frameMs = 1000 / (CFG.REFRESH_HZ || 60);
                      win.requestAnimationFrame = makeNative(function requestAnimationFrame(cb) {
                        if (typeof cb !== 'function') return _origRaf(cb);
                        return _origRaf(function(ts) {
                          var snapped = Math.round(ts / _frameMs) * _frameMs;
                          return cb(snapped);
                        });
                      }, 'requestAnimationFrame');
                      win.__dw_raf_patched = true;
                    }
                  } catch(e){}

                  // Intercept CSS matchMedia hardware, pointer, accessibility & color-scheme probes (#96-#102)
                  if (typeof win.matchMedia === 'function') {
                    var _origMatchMedia = win.matchMedia.bind(win);
                    win.matchMedia = makeNative(function matchMedia(query) {
                      var mql = _origMatchMedia(query);
                      try {
                        var q = String(query || '').toLowerCase();
                        var forced = null;
                        if (q.indexOf('pointer') !== -1 && q.indexOf('coarse') !== -1) forced = CFG.IS_MOB;
                        else if (q.indexOf('pointer') !== -1 && q.indexOf('fine') !== -1) forced = !CFG.IS_MOB;
                        else if (q.indexOf('hover') !== -1 && q.indexOf('none') !== -1) forced = CFG.IS_MOB;
                        else if (q.indexOf('hover') !== -1 && q.indexOf('hover') !== -1) forced = !CFG.IS_MOB;
                        else if (q.indexOf('prefers-color-scheme') !== -1) {
                          if (q.indexOf('dark') !== -1) forced = !!CFG.DARK_SCHEME;
                          else if (q.indexOf('light') !== -1) forced = !CFG.DARK_SCHEME;
                        } else if (q.indexOf('prefers-reduced-motion') !== -1) {
                          forced = q.indexOf('no-preference') !== -1;
                        } else if (q.indexOf('prefers-contrast') !== -1) {
                          forced = q.indexOf('no-preference') !== -1;
                        } else if (q.indexOf('forced-colors') !== -1) {
                          forced = q.indexOf('none') !== -1;
                        } else if (q.indexOf('inverted-colors') !== -1) {
                          forced = q.indexOf('none') !== -1;
                        } else if (q.indexOf('prefers-reduced-transparency') !== -1) {
                          forced = q.indexOf('no-preference') !== -1;
                        } else if (q.indexOf('color-gamut') !== -1) {
                          forced = q.indexOf('srgb') !== -1;
                        } else if (q.indexOf('dynamic-range') !== -1) {
                          forced = q.indexOf('standard') !== -1;
                        } else {
                          var mDw = q.match(/(min-|max-)?device-width\s*:\s*(\d+(?:\.\d+)?)px/);
                          if (mDw) {
                            var vW = parseFloat(mDw[2]);
                            if (mDw[1] === 'min-') forced = CFG.SW >= vW;
                            else if (mDw[1] === 'max-') forced = CFG.SW <= vW;
                            else forced = Math.abs(CFG.SW - vW) < 1;
                          }
                          var mDh = q.match(/(min-|max-)?device-height\s*:\s*(\d+(?:\.\d+)?)px/);
                          if (mDh) {
                            var vH = parseFloat(mDh[2]);
                            if (mDh[1] === 'min-') forced = CFG.SH >= vH;
                            else if (mDh[1] === 'max-') forced = CFG.SH <= vH;
                            else forced = Math.abs(CFG.SH - vH) < 1;
                          }
                          var mRes = q.match(/(min-|max-)?resolution\s*:\s*(\d+(?:\.\d+)?)dppx/);
                          if (mRes) {
                            var vR = parseFloat(mRes[2]);
                            if (mRes[1] === 'min-') forced = CFG.DPR >= vR;
                            else if (mRes[1] === 'max-') forced = CFG.DPR <= vR;
                            else forced = Math.abs(CFG.DPR - vR) < 0.05;
                          }
                        }
                        if (forced !== null) {
                          return {
                            matches: forced,
                            media: mql.media,
                            onchange: null,
                            addListener: makeNative(function(){}, 'addListener'),
                            removeListener: makeNative(function(){}, 'removeListener'),
                            addEventListener: makeNative(function(){}, 'addEventListener'),
                            removeEventListener: makeNative(function(){}, 'removeEventListener'),
                            dispatchEvent: makeNative(function(){ return false; }, 'dispatchEvent')
                          };
                        }
                      } catch(e){}
                      return mql;
                    }, 'matchMedia');
                  }

                  // 8. SpeechSynthesis Voices Cloak (Hides Samsung/Xiaomi/Google Bangla TTS list!)
                  try {
                    if (win.speechSynthesis && typeof win.speechSynthesis.getVoices === 'function') {
                      var fakeVoices = [
                        { voiceURI: 'Google ' + CFG.LANG, name: 'Google ' + CFG.LANG, lang: CFG.LANG, localService: false, default: true },
                        { voiceURI: 'Google US English', name: 'Google US English', lang: 'en-US', localService: false, default: CFG.LANG === 'en-US' }
                      ];
                      win.speechSynthesis.getVoices = makeNative(function getVoices() {
                        return fakeVoices.slice();
                      }, 'getVoices');
                    }
                  } catch(e){}

                  // 9. Battery, Permissions, MediaDevices, Clipboard & Geolocation (#23, #35, #83-#88)
                  if (nav && typeof nav.getBattery === 'function') {
                    var fakeBat = {
                      charging: CFG.BAT_CHG,
                      chargingTime: CFG.BAT_CHG ? 1400 : Infinity,
                      dischargingTime: CFG.BAT_CHG ? Infinity : 19200,
                      level: CFG.BAT_LVL,
                      onchargingchange: null,
                      onchargingtimechange: null,
                      ondischargingtimechange: null,
                      onlevelchange: null,
                      addEventListener: makeNative(function(){}, 'addEventListener'),
                      removeEventListener: makeNative(function(){}, 'removeEventListener')
                    };
                    nav.getBattery = makeNative(function getBattery(){ return _Promise.resolve(fakeBat); }, 'getBattery');
                  }
                  if (nav && nav.geolocation) {
                    var denyGeo = makeNative(function(ok, err){
                      if (typeof err === 'function') {
                        try { err({ code: 1, message: 'User denied Geolocation', PERMISSION_DENIED: 1 }); } catch(e){}
                      }
                    }, 'getCurrentPosition');
                    nav.geolocation.getCurrentPosition = denyGeo;
                    nav.geolocation.watchPosition = makeNative(function(ok, err){
                      if (typeof err === 'function') {
                        try { err({ code: 1, message: 'User denied Geolocation', PERMISSION_DENIED: 1 }); } catch(e){}
                      }
                      return 0;
                    }, 'watchPosition');
                  }
                  if (nav && nav.mediaDevices && typeof nav.mediaDevices.enumerateDevices === 'function') {
                    nav.mediaDevices.enumerateDevices = makeNative(function enumerateDevices(){
                      return _Promise.resolve([]);
                    }, 'enumerateDevices');
                  }
                  if (nav && nav.clipboard) {
                    if (typeof nav.clipboard.readText === 'function') {
                      nav.clipboard.readText = makeNative(function readText(){
                        return _Promise.reject(new win.DOMException('Read permission denied.', 'NotAllowedError'));
                      }, 'readText');
                    }
                    if (typeof nav.clipboard.read === 'function') {
                      nav.clipboard.read = makeNative(function read(){
                        return _Promise.reject(new win.DOMException('Read permission denied.', 'NotAllowedError'));
                      }, 'read');
                    }
                  }
                  if (nav && nav.permissions && typeof nav.permissions.query === 'function') {
                    var _origPermQuery = nav.permissions.query.bind(nav.permissions);
                    var _promptPerms = {
                      notifications: 1, geolocation: 1, camera: 1, microphone: 1,
                      'clipboard-read': 1, 'clipboard-write': 1, midi: 1, push: 1,
                      'persistent-storage': 1, accelerometer: 1, gyroscope: 1, magnetometer: 1
                    };
                    nav.permissions.query = makeNative(function query(desc) {
                      try {
                        var nm = desc && desc.name ? String(desc.name).toLowerCase() : '';
                        if (_promptPerms[nm]) {
                          return _Promise.resolve({ state: 'prompt', onchange: null, addEventListener: makeNative(function(){}, 'addEventListener'), removeEventListener: makeNative(function(){}, 'removeEventListener') });
                        }
                      } catch(e){}
                      return _origPermQuery(desc);
                    }, 'query');
                  }

                  // 10. Hardware Motion / Orientation / Generic Sensor & Network Change Blocking (#95)
                  var sensorCtors = [
                    'Accelerometer', 'Gyroscope', 'Magnetometer', 'LinearAccelerationSensor',
                    'GravitySensor', 'AbsoluteOrientationSensor', 'RelativeOrientationSensor',
                    'AmbientLightSensor', 'Sensor'
                  ];
                  for (var si = 0; si < sensorCtors.length; si++) {
                    defProp(win, sensorCtors[si], undefined, true);
                  }
                  try {
                    var _origWinAddEv = win.addEventListener;
                    if (typeof _origWinAddEv === 'function' && !win.__dw_ev_patched) {
                      win.addEventListener = makeNative(function addEventListener(type, listener, opts) {
                        var t = String(type || '').toLowerCase();
                        if (t === 'devicemotion' || t === 'deviceorientation' || t === 'deviceorientationabsolute' || t === 'online' || t === 'offline') {
                          return; // neutralize phone hardware sensors & network-switch tracking
                        }
                        return _origWinAddEv.apply(this, arguments);
                      }, 'addEventListener');
                      win.__dw_ev_patched = true;
                    }
                  } catch(e){}

                  // 11. WebRTC COMPLETE Zero-Leak Protection (Blocks STUN/TURN UDP Proxy Bypass + SDP + Stats + ICE)
                  function sanitizeSdp(sdp) {
                    if (!sdp || typeof sdp !== 'string') return sdp;
                    var lines = sdp.split(/\r?\n/);
                    var out = [];
                    for (var li = 0; li < lines.length; li++) {
                      var ln = lines[li];
                      if (/^a=candidate:/i.test(ln)) continue;
                      if (/^c=IN IP[46] /i.test(ln)) {
                        out.push('c=IN IP4 0.0.0.0');
                        continue;
                      }
                      out.push(ln);
                    }
                    return out.join('\r\n');
                  }
                  function isLeakyCandidate(candStr) {
                    if (!candStr) return false;
                    return /typ (host|srflx|prflx)|192\.168\.|10\.|172\.(1[6-9]|2[0-9]|3[01])|\.local|:[0-9a-f]{1,4}:/i.test(candStr);
                  }
                  function wrapRtc(CtorName) {
                    try {
                      var Orig = win[CtorName];
                      if (typeof Orig !== 'function') return;
                      var Patched = function(cfg, constraints) {
                        // Strip STUN/TURN iceServers so WebRTC never leaks real IP over UDP outside HTTP proxy
                        var cleanCfg = cfg ? _Object.assign({}, cfg, { iceServers: [], iceTransportPolicy: 'relay' }) : { iceServers: [], iceTransportPolicy: 'relay' };
                        var pc = new Orig(cleanCfg, constraints);
                        var _userOnIce = null;
                        try {
                          var iceDesc = _Object.getOwnPropertyDescriptor(Orig.prototype, 'onicecandidate');
                          _Object.defineProperty(pc, 'onicecandidate', {
                            get: makeNative(function() { return _userOnIce; }, 'get onicecandidate'),
                            set: makeNative(function(h) {
                              if (typeof h !== 'function') {
                                _userOnIce = null;
                                if (iceDesc && iceDesc.set) try { iceDesc.set.call(pc, null); } catch(e){}
                                return;
                              }
                              _userOnIce = h;
                              var wrappedH = makeNative(function(ev) {
                                try {
                                  if (ev && ev.candidate && ev.candidate.candidate && isLeakyCandidate(ev.candidate.candidate)) {
                                    return;
                                  }
                                } catch(e){}
                                return h.apply(pc, arguments);
                              }, 'onicecandidate');
                              if (iceDesc && iceDesc.set) try { iceDesc.set.call(pc, wrappedH); } catch(e){}
                            }, 'set onicecandidate'),
                            configurable: true,
                            enumerable: true
                          });
                        } catch(e){}

                        var origAdd = pc.addEventListener;
                        pc.addEventListener = makeNative(function addEventListener(type, listener, opts) {
                          if (type === 'icecandidate' && typeof listener === 'function') {
                            var wrappedL = makeNative(function(ev) {
                              try {
                                if (ev && ev.candidate && ev.candidate.candidate && isLeakyCandidate(ev.candidate.candidate)) {
                                  return;
                                }
                              } catch(e){}
                              return listener.apply(this, arguments);
                            }, listener.name || 'listener');
                            return origAdd.call(this, type, wrappedL, opts);
                          }
                          return origAdd.apply(this, arguments);
                        }, 'addEventListener');

                        // Sanitize SDP offers/answers & localDescription
                        if (typeof pc.createOffer === 'function') {
                          var origOffer = pc.createOffer.bind(pc);
                          pc.createOffer = makeNative(function createOffer() {
                            return origOffer.apply(null, arguments).then(function(desc) {
                              if (desc && desc.sdp) return { type: desc.type, sdp: sanitizeSdp(desc.sdp) };
                              return desc;
                            });
                          }, 'createOffer');
                        }
                        if (typeof pc.createAnswer === 'function') {
                          var origAnswer = pc.createAnswer.bind(pc);
                          pc.createAnswer = makeNative(function createAnswer() {
                            return origAnswer.apply(null, arguments).then(function(desc) {
                              if (desc && desc.sdp) return { type: desc.type, sdp: sanitizeSdp(desc.sdp) };
                              return desc;
                            });
                          }, 'createAnswer');
                        }
                        if (typeof pc.getStats === 'function') {
                          var origStats = pc.getStats.bind(pc);
                          pc.getStats = makeNative(function getStats() {
                            return origStats.apply(null, arguments).then(function(report) {
                              try {
                                if (report && typeof report.forEach === 'function') {
                                  var safeMap = new Map();
                                  report.forEach(function(val, key) {
                                    if (val && (val.type === 'local-candidate' || val.type === 'remote-candidate' || val.type === 'candidate-pair')) return;
                                    safeMap.set(key, val);
                                  });
                                  return safeMap;
                                }
                              } catch(e){}
                              return report;
                            });
                          }, 'getStats');
                        }
                        var descNames = ['localDescription', 'currentLocalDescription', 'pendingLocalDescription'];
                        for (var di = 0; di < descNames.length; di++) {
                          (function(dn) {
                            try {
                              var dpd = _Object.getOwnPropertyDescriptor(Orig.prototype, dn);
                              if (dpd && dpd.get) {
                                _Object.defineProperty(pc, dn, {
                                  get: makeNative(function() {
                                    var v = dpd.get.call(pc);
                                    if (v && v.sdp) return { type: v.type, sdp: sanitizeSdp(v.sdp) };
                                    return v;
                                  }, 'get ' + dn),
                                  configurable: true
                                });
                              }
                            } catch(e){}
                          })(descNames[di]);
                        }
                        return pc;
                      };
                      Patched.prototype = Orig.prototype;
                      makeNative(Patched, CtorName);
                      win[CtorName] = Patched;
                    } catch(e){}
                  }
                  if (CFG.BLOCK_WEBRTC) {
                    wrapRtc('RTCPeerConnection');
                    wrapRtc('webkitRTCPeerConnection');
                    try {
                      if (nav && nav.mediaDevices && typeof nav.mediaDevices.getDisplayMedia === 'function') {
                        nav.mediaDevices.getDisplayMedia = makeNative(function getDisplayMedia() {
                          return _Promise.reject(new win.DOMException('Permission denied', 'NotAllowedError'));
                        }, 'getDisplayMedia');
                      }
                    } catch(e){}
                  }

                  // 12. Canvas 2D, Emoji Rendering & TextMetrics Seeded Anti-Fingerprint (#56, #66, #67)
                  function perturbImageData(img) {
                    try {
                      if (!img || !img.data || img.data.length < 64) return;
                      var d = img.data;
                      var step = Math.max(4, Math.floor(d.length / 64) & ~3);
                      for (var p = (CFG.SEED % 7) * 4; p < d.length - 4; p += step) {
                        if (d[p + 3] > 20) {
                          var delta = ((seededHash(p) > 0.5) ? 1 : -1);
                          d[p] = Math.max(0, Math.min(255, d[p] + delta));
                        }
                      }
                    } catch(e){}
                  }

                  if (win.CanvasRenderingContext2D && win.CanvasRenderingContext2D.prototype) {
                    var origMeasure = win.CanvasRenderingContext2D.prototype.measureText;
                    win.CanvasRenderingContext2D.prototype.measureText = makeNative(function measureText(txt) {
                      var m = origMeasure.apply(this, arguments);
                      try {
                        var s = String(txt || '');
                        if (s.length > 0 && m && typeof m.width === 'number') {
                          var seedKey = s.length * 31 + s.charCodeAt(0) + (s.length > 1 ? s.charCodeAt(s.length - 1) * 7 : 0);
                          var jitter = (seededHash(seedKey) - 0.5) * 0.0002;
                          _Object.defineProperty(m, 'width', { value: m.width + jitter, configurable: true });
                          var tmProps = ['actualBoundingBoxLeft', 'actualBoundingBoxRight', 'actualBoundingBoxAscent', 'actualBoundingBoxDescent'];
                          for (var ti = 0; ti < tmProps.length; ti++) {
                            var tp = tmProps[ti];
                            if (typeof m[tp] === 'number') {
                              _Object.defineProperty(m, tp, { value: m[tp] + jitter * 0.5, configurable: true });
                            }
                          }
                        }
                      } catch(e){}
                      return m;
                    }, 'measureText');

                    var origGetImage = win.CanvasRenderingContext2D.prototype.getImageData;
                    win.CanvasRenderingContext2D.prototype.getImageData = makeNative(function getImageData(sx, sy, sw, sh) {
                      var img = origGetImage.apply(this, arguments);
                      if ((sw * sh) >= 16) perturbImageData(img);
                      return img;
                    }, 'getImageData');
                  }

                  if (win.HTMLCanvasElement && win.HTMLCanvasElement.prototype) {
                    var origToDataUrl = win.HTMLCanvasElement.prototype.toDataURL;
                    var origToBlob = win.HTMLCanvasElement.prototype.toBlob;

                    function makeNoisedClone(canvas) {
                      if (!canvas || (canvas.width * canvas.height) < 16) return null;
                      try {
                        var clone = win.document.createElement('canvas');
                        clone.width = canvas.width;
                        clone.height = canvas.height;
                        var c2d = clone.getContext('2d');
                        if (!c2d) return null;
                        c2d.drawImage(canvas, 0, 0);
                        var raw = win.CanvasRenderingContext2D.prototype.getImageData.call(c2d, 0, 0, clone.width, clone.height);
                        c2d.putImageData(raw, 0, 0);
                        return clone;
                      } catch(e) { return null; }
                    }

                    win.HTMLCanvasElement.prototype.toDataURL = makeNative(function toDataURL() {
                      var cl = makeNoisedClone(this);
                      return origToDataUrl.apply(cl || this, arguments);
                    }, 'toDataURL');

                    win.HTMLCanvasElement.prototype.toBlob = makeNative(function toBlob() {
                      var cl = makeNoisedClone(this);
                      return origToBlob.apply(cl || this, arguments);
                    }, 'toBlob');
                  }

                  if (win.OffscreenCanvas && win.OffscreenCanvas.prototype) {
                    var origConvert = win.OffscreenCanvas.prototype.convertToBlob;
                    if (typeof origConvert === 'function') {
                      win.OffscreenCanvas.prototype.convertToBlob = makeNative(function convertToBlob() {
                        try {
                          if ((this.width * this.height) >= 16) {
                            var ctx = this.getContext('2d');
                            if (ctx && typeof ctx.getImageData === 'function') {
                              var img = ctx.getImageData(0, 0, Math.min(this.width, 64), Math.min(this.height, 64));
                              perturbImageData(img);
                              ctx.putImageData(img, 0, 0);
                            }
                          }
                        } catch(e){}
                        return origConvert.apply(this, arguments);
                      }, 'convertToBlob');
                    }
                  }

                  // 13. WebGL & WebGL2 Deep Hardware GPU + Shader + Extensions + readPixels Spoofing (#57, #61-#64)
                  var glMaxTex = CFG.IS_MOB ? 8192 : 16384;
                  function patchWebGL(Ctor) {
                    try {
                      if (!Ctor || !Ctor.prototype || !Ctor.prototype.getParameter) return;
                      var origGetParam = Ctor.prototype.getParameter;
                      Ctor.prototype.getParameter = makeNative(function getParameter(param) {
                        if (param === 37445) return CFG.GPU_V;
                        if (param === 37446) return CFG.GPU_R;
                        if (param === 7936) return 'WebKit';
                        if (param === 7937) return 'WebKit WebGL';
                        if (param === 7938) return 'WebGL 1.0 (OpenGL ES 2.0 Chromium)';
                        if (param === 35724) return 'WebGL GLSL ES 1.0 (OpenGL ES GLSL ES 1.0 Chromium)';
                        if (param === 3379) return glMaxTex;
                        if (param === 34024) return glMaxTex;
                        if (param === 34921) return 16;
                        if (param === 35661) return 32;
                        if (param === 36347) return CFG.IS_MOB ? 256 : 1024;
                        if (param === 36349) return CFG.IS_MOB ? 256 : 1024;
                        if (param === 36348) return 16;
                        if (param === 33902) return new Float32Array([1, 1]);
                        if (param === 33901) return new Float32Array([1, CFG.IS_MOB ? 256 : 1024]);
                        if (param === 3386) return new Int32Array([glMaxTex, glMaxTex]);
                        return origGetParam.apply(this, arguments);
                      }, 'getParameter');

                      if (typeof Ctor.prototype.getSupportedExtensions === 'function') {
                        var origExts = Ctor.prototype.getSupportedExtensions;
                        Ctor.prototype.getSupportedExtensions = makeNative(function getSupportedExtensions() {
                          var exts = origExts.apply(this, arguments);
                          try {
                            if (Array.isArray(exts)) {
                              return exts.filter(function(ext) {
                                var e = String(ext || '');
                                if (!CFG.IS_MOB && /astc|etc1|etc|pvrtc/i.test(e)) return false;
                                if (CFG.IS_MOB && /bptc|rgtc|s3tc/i.test(e)) return false;
                                return true;
                              });
                            }
                          } catch(e){}
                          return exts;
                        }, 'getSupportedExtensions');
                      }

                      if (typeof Ctor.prototype.getShaderPrecisionFormat === 'function') {
                        var origPrec = Ctor.prototype.getShaderPrecisionFormat;
                        Ctor.prototype.getShaderPrecisionFormat = makeNative(function getShaderPrecisionFormat(shaderType, precisionType) {
                          var res = origPrec.apply(this, arguments);
                          try {
                            if (res && precisionType === 36338) {
                              return { rangeMin: 127, rangeMax: 127, precision: 23 };
                            }
                          } catch(e){}
                          return res;
                        }, 'getShaderPrecisionFormat');
                      }

                      if (typeof Ctor.prototype.readPixels === 'function') {
                        var origReadPx = Ctor.prototype.readPixels;
                        Ctor.prototype.readPixels = makeNative(function readPixels(x, y, w, h, fmt, type, pixels) {
                          origReadPx.apply(this, arguments);
                          try {
                            if (pixels && pixels.length >= 64 && (w * h) >= 16) {
                              var idx = ((CFG.SEED % 11) * 4);
                              if (idx < pixels.length - 4 && pixels[idx + 3] > 0) {
                                pixels[idx] = pixels[idx] ^ 1;
                              }
                            }
                          } catch(e){}
                        }, 'readPixels');
                      }
                    } catch(e){}
                  }
                  if (win.WebGLRenderingContext) patchWebGL(win.WebGLRenderingContext);
                  if (win.WebGL2RenderingContext) patchWebGL(win.WebGL2RenderingContext);

                  // 14. AudioContext & AnalyserNode REAL Seeded Anti-Fingerprint (#58, #82)
                  var patchedAudioBufs = (typeof _WeakSet !== 'undefined') ? new _WeakSet() : null;
                  if (win.BaseAudioContext && win.BaseAudioContext.prototype) {
                    defProp(win.BaseAudioContext.prototype, 'sampleRate', CFG.SAMPLE_RATE, true);
                  }
                  if (win.AudioContext && win.AudioContext.prototype) {
                    defProp(win.AudioContext.prototype, 'baseLatency', 0.01 + (CFG.SEED % 5) * 0.001, true);
                  }
                  if (win.AudioBuffer && win.AudioBuffer.prototype) {
                    var origChan = win.AudioBuffer.prototype.getChannelData;
                    win.AudioBuffer.prototype.getChannelData = makeNative(function getChannelData(ch) {
                      var data = origChan.apply(this, arguments);
                      try {
                        if (data && data.length > 0 && (!patchedAudioBufs || !patchedAudioBufs.has(data))) {
                          if (patchedAudioBufs) patchedAudioBufs.add(data);
                          var step = Math.max(1, Math.floor(data.length / 96));
                          for (var ai = 0; ai < data.length; ai += step) {
                            data[ai] = data[ai] + ((seededHash(ai + (ch || 0) * 997) - 0.5) * 2e-7);
                          }
                        }
                      } catch(e){}
                      return data;
                    }, 'getChannelData');

                    if (typeof win.AudioBuffer.prototype.copyFromChannel === 'function') {
                      var origCopy = win.AudioBuffer.prototype.copyFromChannel;
                      win.AudioBuffer.prototype.copyFromChannel = makeNative(function copyFromChannel(dest, ch, start) {
                        origCopy.apply(this, arguments);
                        try {
                          if (dest && dest.length > 0) {
                            var step = Math.max(1, Math.floor(dest.length / 96));
                            for (var ai = 0; ai < dest.length; ai += step) {
                              dest[ai] = dest[ai] + ((seededHash(ai + (ch || 0) * 997) - 0.5) * 2e-7);
                            }
                          }
                        } catch(e){}
                      }, 'copyFromChannel');
                    }
                  }
                  if (win.AnalyserNode && win.AnalyserNode.prototype) {
                    if (typeof win.AnalyserNode.prototype.getFloatFrequencyData === 'function') {
                      var origFreq = win.AnalyserNode.prototype.getFloatFrequencyData;
                      win.AnalyserNode.prototype.getFloatFrequencyData = makeNative(function getFloatFrequencyData(arr) {
                        origFreq.apply(this, arguments);
                        try {
                          if (arr && arr.length > 0) {
                            for (var fi = 0; fi < arr.length; fi += 8) {
                              if (isFinite(arr[fi])) arr[fi] += (seededHash(fi + 17) - 0.5) * 0.0005;
                            }
                          }
                        } catch(e){}
                      }, 'getFloatFrequencyData');
                    }
                    if (typeof win.AnalyserNode.prototype.getByteFrequencyData === 'function') {
                      var origByteFreq = win.AnalyserNode.prototype.getByteFrequencyData;
                      win.AnalyserNode.prototype.getByteFrequencyData = makeNative(function getByteFrequencyData(arr) {
                        origByteFreq.apply(this, arguments);
                        try {
                          if (arr && arr.length > 0) {
                            for (var bfi = (CFG.SEED % 5); bfi < arr.length; bfi += 16) {
                              if (arr[bfi] > 1 && arr[bfi] < 254) arr[bfi] += (seededHash(bfi + 29) > 0.5 ? 1 : -1);
                            }
                          }
                        } catch(e){}
                      }, 'getByteFrequencyData');
                    }
                    if (typeof win.AnalyserNode.prototype.getFloatTimeDomainData === 'function') {
                      var origTimeDom = win.AnalyserNode.prototype.getFloatTimeDomainData;
                      win.AnalyserNode.prototype.getFloatTimeDomainData = makeNative(function getFloatTimeDomainData(arr) {
                        origTimeDom.apply(this, arguments);
                        try {
                          if (arr && arr.length > 0) {
                            for (var tdi = 0; tdi < arr.length; tdi += 16) {
                              if (isFinite(arr[tdi])) arr[tdi] += (seededHash(tdi + 43) - 0.5) * 1e-6;
                            }
                          }
                        } catch(e){}
                      }, 'getFloatTimeDomainData');
                    }
                  }

                  // 15. DOMRect / ClientRects Sub-Pixel Anti-Font Fingerprinting
                  var rectDelta = (seededHash(4242) - 0.5) * 0.00008;
                  function jitterRect(r) {
                    if (!r || typeof r.width !== 'number') return r;
                    try {
                      if (r.width === 0 && r.height === 0) return r;
                      var w = r.width + rectDelta;
                      var h = r.height + rectDelta;
                      if (typeof win.DOMRect === 'function') {
                        return new win.DOMRect(r.x, r.y, w, h);
                      }
                      return {
                        x: r.x, y: r.y, top: r.top, left: r.left,
                        right: r.left + w, bottom: r.top + h,
                        width: w, height: h,
                        toJSON: makeNative(function(){ return { x: r.x, y: r.y, top: r.top, left: r.left, right: r.left + w, bottom: r.top + h, width: w, height: h }; }, 'toJSON')
                      };
                    } catch(e) { return r; }
                  }
                  if (win.Element && win.Element.prototype && win.Element.prototype.getBoundingClientRect) {
                    var origBcr = win.Element.prototype.getBoundingClientRect;
                    win.Element.prototype.getBoundingClientRect = makeNative(function getBoundingClientRect() {
                      return jitterRect(origBcr.apply(this, arguments));
                    }, 'getBoundingClientRect');
                  }
                  if (win.Element && win.Element.prototype && win.Element.prototype.getClientRects) {
                    var origElRects = win.Element.prototype.getClientRects;
                    win.Element.prototype.getClientRects = makeNative(function getClientRects() {
                      var list = origElRects.apply(this, arguments);
                      try {
                        if (list && list.length > 0) {
                          var arr = [];
                          for (var ri = 0; ri < list.length; ri++) arr.push(jitterRect(list[ri]));
                          arr.item = makeNative(function item(idx) { return arr[idx] || null; }, 'item');
                          return arr;
                        }
                      } catch(e){}
                      return list;
                    }, 'getClientRects');
                  }
                  if (win.Range && win.Range.prototype && win.Range.prototype.getBoundingClientRect) {
                    var origRangeBcr = win.Range.prototype.getBoundingClientRect;
                    win.Range.prototype.getBoundingClientRect = makeNative(function getBoundingClientRect() {
                      return jitterRect(origRangeBcr.apply(this, arguments));
                    }, 'getBoundingClientRect');
                  }
                  if (win.Range && win.Range.prototype && win.Range.prototype.getClientRects) {
                    var origRangeRects = win.Range.prototype.getClientRects;
                    win.Range.prototype.getClientRects = makeNative(function getClientRects() {
                      var list = origRangeRects.apply(this, arguments);
                      try {
                        if (list && list.length > 0) {
                          var arr = [];
                          for (var rri = 0; rri < list.length; rri++) arr.push(jitterRect(list[rri]));
                          arr.item = makeNative(function item(idx) { return arr[idx] || null; }, 'item');
                          return arr;
                        }
                      } catch(e){}
                      return list;
                    }, 'getClientRects');
                  }

                  // 16. Same-Origin / about:blank Iframe Stealth Propagation (Defeats CreepJS / Meta Signals iframe probes!)
                  try {
                    if (win.HTMLIFrameElement && win.HTMLIFrameElement.prototype) {
                      var cwDesc = _Object.getOwnPropertyDescriptor(win.HTMLIFrameElement.prototype, 'contentWindow');
                      if (cwDesc && cwDesc.get) {
                        _Object.defineProperty(win.HTMLIFrameElement.prototype, 'contentWindow', {
                          get: makeNative(function() {
                            var cw = cwDesc.get.call(this);
                            try { if (cw && cw !== win) applyStealthToWindow(cw); } catch(e){}
                            return cw;
                          }, 'get contentWindow'),
                          configurable: true
                        });
                      }
                      var cdDesc = _Object.getOwnPropertyDescriptor(win.HTMLIFrameElement.prototype, 'contentDocument');
                      if (cdDesc && cdDesc.get) {
                        _Object.defineProperty(win.HTMLIFrameElement.prototype, 'contentDocument', {
                          get: makeNative(function() {
                            try {
                              var cw = cwDesc && cwDesc.get ? cwDesc.get.call(this) : null;
                              if (cw && cw !== win) applyStealthToWindow(cw);
                            } catch(e){}
                            return cdDesc.get.call(this);
                          }, 'get contentDocument'),
                          configurable: true
                        });
                      }
                    }
                  } catch(e){}

                  // 17. Blob Web Worker Timezone & Navigator Stealth Injection
                  try {
                    if (win.URL && typeof win.URL.createObjectURL === 'function' && !win.URL.__dw_blob_patched) {
                      var _origCreateUrl = win.URL.createObjectURL.bind(win.URL);
                      var workerPrelude = '(function(){try{' +
                        'var TZ=' + JSON.stringify(CFG.TZ_ID) + ',OFF=' + CFG.TZ_OFF + ',LG=' + JSON.stringify(CFG.LANG) + ',LGS=' + JSON.stringify(CFG.LANGS) + ';' +
                        'if(typeof Date!=="undefined"){Date.prototype.getTimezoneOffset=function(){return OFF;};}' +
                        'if(typeof Intl!=="undefined"&&Intl.DateTimeFormat){var _O=Intl.DateTimeFormat;var _R=_O.prototype.resolvedOptions;_O.prototype.resolvedOptions=function(){var r=_R.apply(this,arguments);try{return Object.assign({},r,{timeZone:TZ,locale:LG});}catch(e){return r;}};var _W=function(l,o){var op=o?Object.assign({},o):{};if(!op.timeZone)op.timeZone=TZ;return new _O(l===undefined?LG:l,op);};_W.prototype=_O.prototype;Intl.DateTimeFormat=_W;}' +
                        'if(typeof navigator!=="undefined"){try{Object.defineProperty(navigator,"userAgent",{get:function(){return ' + JSON.stringify(CFG.UA) + ';},configurable:true});Object.defineProperty(navigator,"hardwareConcurrency",{get:function(){return ' + CFG.CORES + ';},configurable:true});Object.defineProperty(navigator,"deviceMemory",{get:function(){return ' + CFG.RAM + ';},configurable:true});Object.defineProperty(navigator,"platform",{get:function(){return ' + JSON.stringify(CFG.PLAT) + ';},configurable:true});Object.defineProperty(navigator,"language",{get:function(){return LG;},configurable:true});Object.defineProperty(navigator,"languages",{get:function(){return Object.freeze(LGS);},configurable:true});}catch(e){}}' +
                        '}catch(e){}})();\n';
                      win.URL.createObjectURL = makeNative(function createObjectURL(obj) {
                        try {
                          if (obj && typeof win.Blob !== 'undefined' && obj instanceof win.Blob) {
                            var tp = String(obj.type || '').toLowerCase();
                            if (tp.indexOf('javascript') !== -1) {
                              var patchedBlob = new win.Blob([workerPrelude, obj], { type: obj.type });
                              return _origCreateUrl(patchedBlob);
                            }
                          }
                        } catch(e){}
                        return _origCreateUrl(obj);
                      }, 'createObjectURL');
                      win.URL.__dw_blob_patched = true;
                    }
                  } catch(e){}

                  // 18. WebGPU (navigator.gpu) Hardware Adapter Fingerprinting Shield
                  try {
                    if (nav && nav.gpu && typeof nav.gpu.requestAdapter === 'function') {
                      var gpuVendorLower = String(CFG.GPU_V || '').toLowerCase();
                      var spoofVendor = gpuVendorLower.indexOf('nvidia') !== -1 ? 'nvidia'
                        : (gpuVendorLower.indexOf('intel') !== -1 ? 'intel'
                        : (gpuVendorLower.indexOf('amd') !== -1 ? 'amd'
                        : (gpuVendorLower.indexOf('qualcomm') !== -1 ? 'qualcomm'
                        : (gpuVendorLower.indexOf('apple') !== -1 ? 'apple' : 'arm'))));
                      var fakeAdapterInfo = {
                        vendor: spoofVendor,
                        architecture: CFG.IS_MOB ? 'common-3' : 'd3d11',
                        device: '',
                        description: CFG.GPU_R
                      };
                      var origReqAdapter = nav.gpu.requestAdapter.bind(nav.gpu);
                      nav.gpu.requestAdapter = makeNative(function requestAdapter(opts) {
                        return origReqAdapter(opts).then(function(adapter) {
                          if (!adapter) return null;
                          try {
                            defProp(adapter, 'info', fakeAdapterInfo, true);
                            if (typeof adapter.requestAdapterInfo === 'function') {
                              adapter.requestAdapterInfo = makeNative(function requestAdapterInfo() {
                                return _Promise.resolve(fakeAdapterInfo);
                              }, 'requestAdapterInfo');
                            }
                          } catch(e){}
                          return adapter;
                        }).catch(function(){ return null; });
                      }, 'requestAdapter');
                    }
                  } catch(e){}

                  // 19. OEM & Regional Font Enumeration Shield (document.fonts.check)
                  try {
                    if (win.document && win.document.fonts && typeof win.document.fonts.check === 'function') {
                      var origFontCheck = win.document.fonts.check.bind(win.document.fonts);
                      var blockedFontRe = /samsung|misans|oneplus|oppo|realme|vivo|xiaomi|miui|bengali|bangla|siliguri|solaiman|kalpurush|rupali|lohit|devanagari|tamil|telugu|urdu|nastaliq/i;
                      win.document.fonts.check = makeNative(function check(fontSpec, text) {
                        try {
                          if (blockedFontRe.test(String(fontSpec || ''))) return false;
                        } catch(e){}
                        return origFontCheck(fontSpec, text);
                      }, 'check');
                    }
                  } catch(e){}

                  // 20. MediaCapabilities Hardware Codec & Notification Permission Cloak
                  try {
                    if (nav && nav.mediaCapabilities && typeof nav.mediaCapabilities.decodingInfo === 'function') {
                      var origDecInfo = nav.mediaCapabilities.decodingInfo.bind(nav.mediaCapabilities);
                      nav.mediaCapabilities.decodingInfo = makeNative(function decodingInfo(cfg) {
                        return origDecInfo(cfg).then(function(info) {
                          if (!info) return info;
                          return {
                            supported: !!info.supported,
                            smooth: !!info.supported,
                            powerEfficient: !!info.supported,
                            keySystemAccess: info.keySystemAccess || null
                          };
                        });
                      }, 'decodingInfo');
                    }
                    if (win.Notification) {
                      defProp(win.Notification, 'permission', 'default', true);
                    }
                  } catch(e){}

                  // 21. Telemetry & Tracker sendBeacon Neutralizer
                  try {
                    if (CFG.BLOCK_TRACKERS && nav && typeof nav.sendBeacon === 'function') {
                      var origBeacon = nav.sendBeacon.bind(nav);
                      var trackerBeaconRe = /(google-analytics|googletagmanager|doubleclick|hotjar|clarity\.ms|fpjs\.io|fingerprintjs|mixpanel|segment\.(io|com)|amplitude\.com|fullstory|mouseflow|newrelic|nr-data|sentry|mc\.yandex|appsflyer|adjust\.com|branch\.io)/i;
                      nav.sendBeacon = makeNative(function sendBeacon(url, data) {
                        try {
                          if (trackerBeaconRe.test(String(url || ''))) return true;
                        } catch(e){}
                        return origBeacon(url, data);
                      }, 'sendBeacon');
                    }
                  } catch(e){}
                } catch(e){}
              }

              applyStealthToWindow(window);
            })();
        """.trimIndent()
    }
}
