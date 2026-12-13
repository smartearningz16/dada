package com.my.apk

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Proxy
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

internal object AntiCaptureShield {

    const val DECOY_BRAND = "Powered By Arafat"

    private val CAPTURE_PACKAGES = listOf(
        "com.guoshi.httpcanary",
        "com.guoshi.httpcanary.premium",
        "com.guoshi.httpcanary.pro",
        "com.reqable.android",
        "app.greyshirts.sslcapture",
        "com.emanuelef.remote_capture",
        "com.minhui.networkcapture",
        "com.minhui.networkcapture.pro",
        "com.vtechnotm.vpacketcapture",
        "com.egorovandreyrm.pcapremote",
        "tech.httptoolkit.android.v1",
        "com.telerik.fiddler",
        "com.xk72.charles",
        "jp.co.taosoftware.android.packetcapture"
    )

    private val MITM_CA_KEYWORDS = listOf(
        "canary", "httpcanary", "reqable", "charles", "fiddler",
        "portswigger", "burp", "mitmproxy", "packetcapture",
        "httptoolkit", "sslcapture", "do_not_trust"
    )

    private val decoyExecutor = Executors.newSingleThreadExecutor()
    private val lastDecoyMs = AtomicLong(0L)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var cachedUserCertPubKeys: List<ByteArray>? = null
    private val lastUserCertScanMs = AtomicLong(0L)

    @Volatile
    private var cachedCaptureAppInstalled: Boolean = false
    private val lastCaptureAppScanMs = AtomicLong(0L)

    @Volatile
    private var cachedStrictSslPair: Pair<SSLSocketFactory, X509TrustManager>? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        decoyExecutor.execute {
            try {
                isCaptureAppInstalled()
                getUserCertPublicKeys()
                getStrictSslPair()
            } catch (_: Throwable) {
            }
        }
    }

    fun applyStrictSslPinning(
        builder: OkHttpClient.Builder,
        allowExplicitUserProxy: Boolean = true
    ): OkHttpClient.Builder {
        builder
            .addInterceptor(AntiCaptureInterceptor(allowExplicitUserProxy))
            .addNetworkInterceptor(AntiCaptureNetworkInterceptor(allowExplicitUserProxy))
        builder.hostnameVerifier(HardenedHostnameVerifier(allowExplicitUserProxy))
        return builder
    }

    fun isCaptureEnvironmentActive(allowExplicitUserProxy: Boolean = true): Boolean {
        return false
    }

    private fun isLoopbackProxy(host: String): Boolean {
        val h = host.trim().lowercase(Locale.US)
        return h == "127.0.0.1" || h == "localhost" || h == "::1" || h == "0.0.0.0"
    }

    private fun isCaptureAppInstalled(): Boolean {
        val ctx = appContext ?: return false
        val now = System.currentTimeMillis()
        if (now - lastCaptureAppScanMs.get() < 60_000L) {
            return cachedCaptureAppInstalled
        }
        var found = false
        val pm = ctx.packageManager
        for (pkg in CAPTURE_PACKAGES) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
                found = true
                break
            } catch (_: Exception) {
            }
        }
        cachedCaptureAppInstalled = found
        lastCaptureAppScanMs.set(now)
        return found
    }

    private fun isVpnTransportActive(): Boolean {
        val ctx = appContext
        if (ctx != null) {
            try {
                val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                if (cm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val active = cm.activeNetwork
                    val caps = if (active != null) cm.getNetworkCapabilities(active) else null
                    if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                        return true
                    }
                    @Suppress("DEPRECATION")
                    for (net in cm.allNetworks) {
                        val netCaps = cm.getNetworkCapabilities(net)
                        if (netCaps != null && netCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                            return true
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        return try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces != null && ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp) continue
                val name = nif.name.lowercase(Locale.US)
                if (name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("tap")) {
                    return true
                }
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun getStrictSslPair(): Pair<SSLSocketFactory, X509TrustManager>? = null

    private fun buildSystemOnlyTrustManager(): X509TrustManager {
        try {
            val androidStore = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
            val systemOnlyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null) }
            val aliases = androidStore.aliases()
            var copiedCount = 0
            while (aliases.hasMoreElements()) {
                val alias = aliases.nextElement()
                if (alias.startsWith("system:", ignoreCase = true)) {
                    val cert = androidStore.getCertificate(alias) as? X509Certificate ?: continue
                    val subject = cert.subjectX500Principal?.name?.lowercase(Locale.US) ?: ""
                    val issuer = cert.issuerX500Principal?.name?.lowercase(Locale.US) ?: ""
                    if (MITM_CA_KEYWORDS.none { subject.contains(it) || issuer.contains(it) }) {
                        systemOnlyStore.setCertificateEntry(alias, cert)
                        copiedCount++
                    }
                }
            }
            if (copiedCount > 0) {
                val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                tmf.init(systemOnlyStore)
                val tm = tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
                if (tm != null) return tm
            }
        } catch (_: Exception) {
        }
        val fallbackTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        fallbackTmf.init(null as KeyStore?)
        return fallbackTmf.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    private fun verifyCertificatesAgainstMitm(certs: List<X509Certificate>) {
        // No-op: user proxies and custom certificates are fully allowed
    }

    fun triggerDecoyOnly() {
        // No-op: avoid interrupting legitimate user proxies
    }

    private fun hasCertificateCause(throwable: Throwable?): Boolean {
        return false
    }

    private class AntiCaptureInterceptor(
        private val allowExplicitUserProxy: Boolean
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            return chain.proceed(chain.request())
        }
    }

    private class AntiCaptureNetworkInterceptor(
        private val allowExplicitUserProxy: Boolean = true
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            return chain.proceed(chain.request())
        }
    }

    private class HardenedHostnameVerifier(
        private val allowExplicitUserProxy: Boolean = true
    ) : HostnameVerifier {
        private val delegate = HttpsURLConnection.getDefaultHostnameVerifier()

        override fun verify(hostname: String?, session: javax.net.ssl.SSLSession?): Boolean {
            if (hostname.isNullOrBlank() || session == null) return false
            return delegate.verify(hostname, session)
        }
    }

    private fun getUserCertPublicKeys(): List<ByteArray> {
        val now = System.currentTimeMillis()
        val cached = cachedUserCertPubKeys
        if (cached != null && now - lastUserCertScanMs.get() < 60_000L) {
            return cached
        }
        val list = mutableListOf<ByteArray>()
        try {
            val ks = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
            val aliases = ks.aliases()
            while (aliases.hasMoreElements()) {
                val alias = aliases.nextElement()
                if (alias.startsWith("user:", ignoreCase = true)) {
                    val cert = ks.getCertificate(alias) as? X509Certificate ?: continue
                    cert.publicKey?.encoded?.let { list.add(it) }
                }
            }
        } catch (_: Exception) {
        }
        cachedUserCertPubKeys = list
        lastUserCertScanMs.set(now)
        return list
    }

    private fun findActiveProxyAddress(): Pair<String, Int>? {
        val sysHost = (System.getProperty("https.proxyHost") ?: System.getProperty("http.proxyHost"))?.trim()
        val sysPort = (System.getProperty("https.proxyPort") ?: System.getProperty("http.proxyPort"))?.trim()?.toIntOrNull()
        if (!sysHost.isNullOrBlank() && sysPort != null && sysPort > 0) {
            return sysHost to sysPort
        }
        val ctx = appContext ?: return null
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val proxy = cm?.defaultProxy
                if (proxy != null && !proxy.host.isNullOrBlank() && proxy.port > 0) {
                    proxy.host!! to proxy.port
                } else {
                    null
                }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }
}
