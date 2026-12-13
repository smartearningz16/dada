package com.my.apk

import android.content.Context
import okhttp3.CipherSuite
import okhttp3.ConnectionSpec
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.TlsVersion
import java.net.InetSocketAddress
import java.net.Proxy
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.Random
import java.util.concurrent.TimeUnit

object CloneModeHelper {

    const val BASE_PACKAGE_NAME = "com.my.apk"
    val BASE_PACKAGE_NAMES = setOf("com.my.apk", "com.my.apk.fb", "com.my.apk.meta", "com.my.apk.darkweb")

    private const val PREFS_CLONE_IDENTITY = "clone_device_identity_prefs"
    private const val KEY_IDENTITY_SALT = "clone_identity_salt_v1"

    private const val LETTERS = "abcdefghijklmnopqrstuvwxyz"
    private const val ALNUM = "abcdefghijklmnopqrstuvwxyz0123456789"
    private val random = SecureRandom()

    data class CloneDeviceProfile(
        val identityTag: String,
        val packageName: String,
        val brand: String,
        val model: String,
        val displayName: String,
        val buildId: String,
        val androidVersion: String,
        val chromeMajor: Int,
        val chromeBuild: String,
        val userAgent: String,
        val secChUa: String,
        val secChUaFullVersionList: String,
        val secChUaModel: String,
        val secChUaPlatformVersion: String,
        val screenWidth: Int,
        val screenHeight: Int,
        val dpr: Double,
        val colorDepth: Int,
        val hwConcurrency: Int,
        val deviceMemoryGb: Int,
        val gpuVendor: String,
        val gpuRenderer: String,
        val deviceUuid: String,
        val canvasSeed: Int,
        val webglSeed: Int,
        val audioSeed: Int,
        val cipherOrderSeed: Long,
        val regionCode: String,
        val timeZoneId: String,
        val tzOffsetMinutes: Int,
        val localeTag: String,
        val acceptLanguage: String,
        val jitterMinMs: Long,
        val jitterMaxMs: Long
    )

    private data class VirtualDeviceSpec(
        val brand: String,
        val model: String,
        val displayName: String,
        val androidVersion: String,
        val buildId: String,
        val chromeMajor: Int,
        val chromeBuild: String,
        val screenWidth: Int,
        val screenHeight: Int,
        val dpr: Double,
        val colorDepth: Int,
        val hwConcurrency: Int,
        val deviceMemoryGb: Int,
        val gpuVendor: String,
        val gpuRenderer: String
    )

    private data class RegionLocaleSpec(
        val regionCode: String,
        val timeZoneId: String,
        val tzOffsetMinutes: Int, // JS Date.getTimezoneOffset(): UTC - local (e.g. -360 for UTC+6)
        val localeTag: String,
        val acceptLanguage: String
    )

    private val DEVICE_POOL = listOf(
        VirtualDeviceSpec("Samsung", "SM-S928B", "Galaxy S24 Ultra", "14", "UP1A.231005.007", 132, "0.6834.163", 412, 915, 3.5, 24, 8, 12, "Qualcomm", "Adreno (TM) 750"),
        VirtualDeviceSpec("Samsung", "SM-S918B", "Galaxy S23 Ultra", "14", "UP1A.231005.007", 131, "0.6778.200", 384, 854, 3.0, 24, 8, 8, "Qualcomm", "Adreno (TM) 740"),
        VirtualDeviceSpec("Samsung", "SM-A546E", "Galaxy A54 5G", "14", "UP1A.231005.007", 130, "0.6723.107", 360, 800, 3.0, 24, 8, 8, "ARM", "Mali-G68 MP5"),
        VirtualDeviceSpec("Samsung", "SM-A356E", "Galaxy A35 5G", "14", "UP1A.231005.007", 129, "0.6668.100", 360, 800, 3.0, 24, 8, 6, "ARM", "Mali-G68"),
        VirtualDeviceSpec("Google", "Pixel 8 Pro", "Pixel 8 Pro", "15", "AP3A.241105.007", 133, "0.6943.49", 412, 915, 3.0, 24, 9, 12, "ARM", "Immortalis-G715s MC10"),
        VirtualDeviceSpec("Google", "Pixel 8", "Pixel 8", "14", "AP2A.240905.003", 132, "0.6834.122", 412, 915, 2.625, 24, 9, 8, "ARM", "Immortalis-G715s MC10"),
        VirtualDeviceSpec("Google", "Pixel 7a", "Pixel 7a", "14", "UP1A.231105.003", 128, "0.6613.146", 412, 915, 2.625, 24, 8, 8, "ARM", "Mali-G710 MP7"),
        VirtualDeviceSpec("OnePlus", "CPH2581", "OnePlus 12", "14", "UKQ1.230924.001", 131, "0.6778.135", 412, 919, 3.5, 24, 8, 12, "Qualcomm", "Adreno (TM) 750"),
        VirtualDeviceSpec("OnePlus", "CPH2449", "OnePlus 11", "13", "TP1A.220905.001", 127, "0.6533.103", 412, 915, 3.5, 24, 8, 8, "Qualcomm", "Adreno (TM) 740"),
        VirtualDeviceSpec("Xiaomi", "2311DRK48G", "Xiaomi 14", "14", "UKQ1.231003.002", 132, "0.6834.163", 393, 873, 3.0, 24, 8, 12, "Qualcomm", "Adreno (TM) 750"),
        VirtualDeviceSpec("Xiaomi", "2312DRA50G", "Redmi Note 13 Pro", "14", "UKQ1.231003.002", 129, "0.6668.81", 393, 873, 2.75, 24, 8, 8, "Qualcomm", "Adreno (TM) 710"),
        VirtualDeviceSpec("OPPO", "CPH2585", "OPPO Reno 11 Pro", "14", "UP1A.231005.007", 130, "0.6723.86", 360, 804, 3.0, 24, 8, 12, "ARM", "Mali-G610 MC6"),
        VirtualDeviceSpec("OPPO", "PGFM10", "OPPO Find X6", "13", "TP1A.220905.001", 126, "0.6478.186", 412, 915, 3.0, 24, 8, 8, "ARM", "Immortalis-G715 MC11"),
        VirtualDeviceSpec("vivo", "V2250", "vivo V29 5G", "13", "TP1A.220624.014", 128, "0.6613.127", 384, 854, 2.8125, 24, 8, 8, "Qualcomm", "Adreno (TM) 642L"),
        VirtualDeviceSpec("realme", "RMX3840", "realme GT 5", "14", "UKQ1.230924.001", 131, "0.6778.104", 412, 915, 3.0, 24, 8, 12, "Qualcomm", "Adreno (TM) 740"),
        VirtualDeviceSpec("Nothing", "A065", "Nothing Phone (2)", "14", "UP1A.231005.007", 130, "0.6723.107", 412, 915, 2.625, 24, 8, 12, "Qualcomm", "Adreno (TM) 730"),
        VirtualDeviceSpec("Motorola", "XT2301-4", "Motorola Edge 40 Pro", "14", "U1TR34.8-30", 129, "0.6668.100", 360, 800, 3.0, 24, 8, 12, "Qualcomm", "Adreno (TM) 740"),
        VirtualDeviceSpec("HONOR", "BVL-N49", "HONOR Magic6 Pro", "14", "UP1A.231005.007", 133, "0.6943.49", 412, 915, 3.0, 24, 8, 12, "Qualcomm", "Adreno (TM) 750")
    )

    private val REGION_LOCALES = mapOf(
        "BD" to RegionLocaleSpec("BD", "Asia/Dhaka", -360, "en-US", "en-US,en;q=0.9,bn-BD;q=0.7"),
        "US" to RegionLocaleSpec("US", "America/New_York", 300, "en-US", "en-US,en;q=0.9"),
        "UK" to RegionLocaleSpec("UK", "Europe/London", 0, "en-GB", "en-GB,en-US;q=0.9,en;q=0.8"),
        "GB" to RegionLocaleSpec("UK", "Europe/London", 0, "en-GB", "en-GB,en-US;q=0.9,en;q=0.8"),
        "DE" to RegionLocaleSpec("DE", "Europe/Berlin", -60, "de-DE", "de-DE,de;q=0.9,en-US;q=0.8,en;q=0.7"),
        "CA" to RegionLocaleSpec("CA", "America/Toronto", 300, "en-CA", "en-CA,en-US;q=0.9,en;q=0.8"),
        "DR" to RegionLocaleSpec("DR", "America/Santo_Domingo", 240, "es-DO", "es-DO,es;q=0.9,en-US;q=0.8,en;q=0.7"),
        "DO" to RegionLocaleSpec("DR", "America/Santo_Domingo", 240, "es-DO", "es-DO,es;q=0.9,en-US;q=0.8,en;q=0.7")
    )

    private val DEFAULT_LOCALE_POOL = listOf(
        REGION_LOCALES.getValue("US"),
        REGION_LOCALES.getValue("UK"),
        REGION_LOCALES.getValue("CA"),
        REGION_LOCALES.getValue("DE"),
        REGION_LOCALES.getValue("BD")
    )

    fun isClonedMetaCreateApp(context: Context): Boolean {
        return context.packageName !in BASE_PACKAGE_NAMES
    }

    fun generateRandomPackageName(): String {
        val seg1 = buildSegment(4)
        val seg2 = buildSegment(8)
        return "com.$seg1.$seg2"
    }

    fun shortCloneTag(packageName: String): String {
        return packageName.substringAfterLast('.')
            .uppercase(Locale.US)
            .take(4)
            .ifBlank { "MC" }
    }

    fun getOrCreateCloneDeviceProfile(
        context: Context,
        preferredRegion: String? = null
    ): CloneDeviceProfile? {
        if (!isClonedMetaCreateApp(context)) return null
        val prefs = context.applicationContext.getSharedPreferences(PREFS_CLONE_IDENTITY, Context.MODE_PRIVATE)
        val salt = if (prefs.contains(KEY_IDENTITY_SALT)) {
            prefs.getLong(KEY_IDENTITY_SALT, 0L)
        } else {
            0L
        }
        return buildProfileForSeed(context.packageName, salt, preferredRegion)
    }

    fun rotateCloneDeviceIdentity(
        context: Context,
        preferredRegion: String? = null
    ): CloneDeviceProfile? {
        if (!isClonedMetaCreateApp(context)) return null
        val newSalt = random.nextLong()
        context.applicationContext
            .getSharedPreferences(PREFS_CLONE_IDENTITY, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_IDENTITY_SALT, newSalt)
            .apply()
        return buildProfileForSeed(context.packageName, newSalt, preferredRegion)
    }

    private fun buildProfileForSeed(
        packageName: String,
        salt: Long,
        preferredRegion: String?
    ): CloneDeviceProfile {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$packageName:$salt:v1".toByteArray(StandardCharsets.UTF_8))
        val buf = ByteBuffer.wrap(digest)
        val h1 = buf.long
        val h2 = buf.long
        val h3 = buf.long
        val h4 = buf.long

        val devIdx = ((h1 ushr 1) % DEVICE_POOL.size).toInt()
        val dev = DEVICE_POOL[devIdx]

        val major = dev.chromeMajor
        val ua = "Mozilla/5.0 (Linux; Android ${dev.androidVersion}; ${dev.model} Build/${dev.buildId}) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.${dev.chromeBuild} Mobile Safari/537.36"
        val secChUa = "\"Not(A:Brand\";v=\"99\", \"Google Chrome\";v=\"$major\", \"Chromium\";v=\"$major\""
        val fullVer = "$major.${dev.chromeBuild}"
        val secChUaFullVersionList =
            "\"Not(A:Brand\";v=\"99.0.0.0\", \"Google Chrome\";v=\"$fullVer\", \"Chromium\";v=\"$fullVer\""

        val regUpper = preferredRegion?.trim()?.uppercase(Locale.US).orEmpty()
        val localeSpec = REGION_LOCALES[regUpper]
            ?: DEFAULT_LOCALE_POOL[((h2 ushr 2) % DEFAULT_LOCALE_POOL.size).toInt()]

        val uuidBytes = ByteArray(16)
        System.arraycopy(digest, 0, uuidBytes, 0, 16)
        uuidBytes[6] = ((uuidBytes[6].toInt() and 0x0F) or 0x40).toByte()
        uuidBytes[8] = ((uuidBytes[8].toInt() and 0x3F) or 0x80).toByte()
        val hex = StringBuilder(32)
        for (b in uuidBytes) hex.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
        val uuidStr = "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20, 32)}"

        val tagHex = hex.substring(0, 4).uppercase(Locale.US)
        val canvasSeed = ((h2 and 0x7FFFL).toInt()).coerceAtLeast(17)
        val webglSeed = ((h3 and 0x7FFFL).toInt()).coerceAtLeast(31)
        val audioSeed = ((h4 and 0x7FFFL).toInt()).coerceAtLeast(53)

        val jitterMin = 220L + ((h3 ushr 8) % 280L)
        val jitterMax = jitterMin + 420L + ((h4 ushr 12) % 480L)

        return CloneDeviceProfile(
            identityTag = tagHex,
            packageName = packageName,
            brand = dev.brand,
            model = dev.model,
            displayName = dev.displayName,
            buildId = dev.buildId,
            androidVersion = dev.androidVersion,
            chromeMajor = major,
            chromeBuild = dev.chromeBuild,
            userAgent = ua,
            secChUa = secChUa,
            secChUaFullVersionList = secChUaFullVersionList,
            secChUaModel = "\"${dev.model}\"",
            secChUaPlatformVersion = "\"${dev.androidVersion}.0.0\"",
            screenWidth = dev.screenWidth,
            screenHeight = dev.screenHeight,
            dpr = dev.dpr,
            colorDepth = dev.colorDepth,
            hwConcurrency = dev.hwConcurrency,
            deviceMemoryGb = dev.deviceMemoryGb,
            gpuVendor = dev.gpuVendor,
            gpuRenderer = dev.gpuRenderer,
            deviceUuid = uuidStr,
            canvasSeed = canvasSeed,
            webglSeed = webglSeed,
            audioSeed = audioSeed,
            cipherOrderSeed = h1 xor h4,
            regionCode = localeSpec.regionCode,
            timeZoneId = localeSpec.timeZoneId,
            tzOffsetMinutes = localeSpec.tzOffsetMinutes,
            localeTag = localeSpec.localeTag,
            acceptLanguage = localeSpec.acceptLanguage,
            jitterMinMs = jitterMin,
            jitterMaxMs = jitterMax
        )
    }

    fun buildCloneIsolatedOkHttpClient(
        proxyConfig: NewFacebookEngine.ProxyConfig?,
        cloneProfile: CloneDeviceProfile
    ): OkHttpClient {
        val useProxy = proxyConfig != null && proxyConfig.isValid()
        val tls13 = mutableListOf(
            CipherSuite.TLS_AES_128_GCM_SHA256,
            CipherSuite.TLS_AES_256_GCM_SHA384,
            CipherSuite.TLS_CHACHA20_POLY1305_SHA256
        )
        val tls12 = mutableListOf(
            CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256,
            CipherSuite.TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256,
            CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384,
            CipherSuite.TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384,
            CipherSuite.TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256,
            CipherSuite.TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256
        )
        val seededRng = Random(cloneProfile.cipherOrderSeed)
        tls13.shuffle(seededRng)
        tls12.shuffle(seededRng)
        val cipherList = (tls13 + tls12).toTypedArray()

        val spec = ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
            .tlsVersions(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2)
            .cipherSuites(*cipherList)
            .build()

        val builder = OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(35, TimeUnit.SECONDS)
            .connectionSpecs(listOf(spec, ConnectionSpec.CLEARTEXT))

        AntiCaptureShield.applyStrictSslPinning(builder, allowExplicitUserProxy = useProxy)

        if (useProxy && proxyConfig != null) {
            val cleanHost = proxyConfig.host.trim()
                .removePrefix("http://")
                .removePrefix("https://")
                .substringBefore("/")
            val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(cleanHost, proxyConfig.port))
            builder.proxy(proxy)
            if (proxyConfig.user.isNotEmpty() || proxyConfig.pass.isNotEmpty()) {
                builder.proxyAuthenticator { _, response ->
                    if (response.request.header("Proxy-Authorization") != null) return@proxyAuthenticator null
                    response.request.newBuilder()
                        .header("Proxy-Authorization", Credentials.basic(proxyConfig.user, proxyConfig.pass))
                        .build()
                }
            }
        }
        return builder.build()
    }

    private fun buildSegment(length: Int): String {
        val sb = StringBuilder(length)
        sb.append(LETTERS[random.nextInt(LETTERS.length)])
        for (i in 1 until length) {
            sb.append(ALNUM[random.nextInt(ALNUM.length)])
        }
        return sb.toString()
    }
}
