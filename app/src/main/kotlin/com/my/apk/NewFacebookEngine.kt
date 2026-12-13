package com.my.apk

import android.content.Context
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Credentials
import okhttp3.Dns
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

object NewFacebookEngine {

    private val LIMITED_REG_URL get() = SecureApiVault.fbLimitedRegSubmitUrl()
    private val LIMITED_REFERER get() = SecureApiVault.fbLimitedRegReferer()
    private const val LIMITED_UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Mobile Safari/537.36"

    private val GRAPHQL_URL get() = SecureApiVault.fbWwwGraphqlUrl()
    private const val SEARCH_UA =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/148.0.0.0 Safari/537.36"
    private const val SEARCH_LSD = "AdSrL5Ofo-_K7SUpB60P3tXh548"
    private const val SEARCH_JAZOEST = "22101"
    private const val DOC_ID_SEARCH = "29078541985133425"
    private const val CIPHER_TEXT =
        "AdB08Hzv-9jCoDzhFZZOGM-mu7GzZqIrKW2shgrG2EiKQjM65nlFGvfEdSi9HqSbAP0KQBcRcLI-dLGyJYtL5_6sTxWFsJwIzD62rLTeh8BIhxInM4xwO-ofqoCAXf9bv02Q4Q0AL99L4Ni1d9jvD1eOTND9NtgbugxGI1rqdVoihkdYyUWxkVuxYtqKGMQlEDLGb-jtkDXLfOQHjK4-3ePDlZXS4QH0WW5j_3tNwQIVEyexmzVTDNI4PtceU8yh1LQg8hdw2JtJ7w8u4B_sIwDfk9K"

    private val RANDOM_FIRST_NAMES = arrayOf(
        "Arafat", "Tanvir", "Sabbir", "Naim", "Rakib", "Mehedi", "Tariq", "Imran",
        "Mahmud", "Sohel", "Hasan", "Fahim", "Shuvo", "Arman", "Rohan", "Saiful",
        "Nusrat", "Sadia", "Tania", "Sumaiya", "Farzana", "Lamia", "Faria", "Anika",
        "James", "Liam", "Noah", "Lucas", "Mason", "Ethan", "Daniel", "Oliver",
        "Emma", "Sophia", "Olivia", "Mia", "Ava", "Amelia", "Chloe", "Hannah",
        "Zaid", "Omar", "Bilal", "Hamza", "Yusuf", "Amina", "Fatima", "Maryam"
    )

    private val RANDOM_LAST_NAMES = arrayOf(
        "Bhai", "Rahman", "Islam", "Hossain", "Ahmed", "Khan", "Chowdhury", "Sarkar",
        "Hasan", "Uddin", "Mia", "Akter", "Sultana", "Begum", "Ali", "Sheikh",
        "Smith", "Johnson", "Brown", "Miller", "Wilson", "Taylor", "Clark", "Lewis",
        "Walker", "Young", "Hall", "Allen", "King", "Scott", "Adams", "Baker"
    )

    enum class ProxyScheme {
        AUTO, HTTP, SOCKS
    }

    data class ProxyConfig(
        val host: String = "",
        val port: Int = 0,
        val user: String = "",
        val pass: String = "",
        val lastCountry: String = "",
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

        fun isValid(): Boolean = cleanHost().isNotEmpty() && port in 1..65535
    }

    data class ProxyTestResult(
        val ok: Boolean,
        val ip: String = "",
        val countryIso: String = "",
        val countryLabel: String = "",
        val error: String = "",
        val detectedScheme: ProxyScheme = ProxyScheme.HTTP
    )

    data class WorkerProxySession(
        val ok: Boolean,
        val client: OkHttpClient? = null,
        val ip: String = "",
        val countryIso: String = "",
        val countryLabel: String = "",
        val error: String = "",
        val detectedScheme: ProxyScheme = ProxyScheme.HTTP
    ) {
        fun shortBadge(): String {
            val trimmedLabel = countryLabel.trim()
            val firstToken = trimmedLabel.substringBefore(" ")
            val hasFlagPrefix = firstToken.isNotEmpty() && !firstToken[0].isLetterOrDigit()
            return when {
                hasFlagPrefix && ip.isNotEmpty() -> "$firstToken $ip"
                ip.isNotEmpty() -> "🌐 $ip"
                trimmedLabel.isNotEmpty() -> trimmedLabel
                else -> "🌐 Proxy"
            }
        }

        fun close() {
            val c = client ?: return
            try {
                c.dispatcher.cancelAll()
            } catch (_: Exception) {
            }
            try {
                c.connectionPool.evictAll()
            } catch (_: Exception) {
            }
            try {
                c.dispatcher.executorService.shutdown()
            } catch (_: Exception) {
            }
        }
    }

    private val syntheticDnsHostToId = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val syntheticDnsIdToHost = java.util.concurrent.ConcurrentHashMap<Int, String>()
    private val syntheticDnsSeq = java.util.concurrent.atomic.AtomicInteger(1)

    private val socks5RemoteDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val clean = hostname.trim().lowercase(Locale.US)
            // If literal IPv4/IPv6, return directly without local DNS lookup
            val literalV4 = parseIpv4Literal(clean)
            if (literalV4 != null) {
                return listOf(InetAddress.getByAddress(clean, literalV4))
            }
            val id = syntheticDnsHostToId.getOrPut(clean) {
                val next = (syntheticDnsSeq.getAndIncrement() and 0x00FFFFFF).coerceAtLeast(1)
                syntheticDnsIdToHost[next] = clean
                next
            }
            val b1 = ((id ushr 16) and 0xFF).toByte()
            val b2 = ((id ushr 8) and 0xFF).toByte()
            val b3 = (id and 0xFF).toByte()
            return listOf(InetAddress.getByAddress(clean, byteArrayOf(10, b1, b2, b3)))
        }
    }

    private fun parseIpv4Literal(host: String): ByteArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val out = ByteArray(4)
        for (i in 0..3) {
            val n = parts[i].toIntOrNull() ?: return null
            if (n !in 0..255) return null
            out[i] = n.toByte()
        }
        return out
    }

    private fun resolveTargetHostFromSyntheticOrEndpoint(endpoint: InetSocketAddress): String {
        val addr = endpoint.address
        if (addr != null) {
            val raw = addr.address
            if (raw != null && raw.size == 4 && raw[0] == 10.toByte()) {
                val id = ((raw[1].toInt() and 0xFF) shl 16) or
                    ((raw[2].toInt() and 0xFF) shl 8) or
                    (raw[3].toInt() and 0xFF)
                syntheticDnsIdToHost[id]?.let { return it }
            }
        }
        return endpoint.hostString.orEmpty().trim()
    }

    private fun readFullyOrThrow(ins: java.io.InputStream, buf: ByteArray, len: Int) {
        var off = 0
        while (off < len) {
            val r = ins.read(buf, off, len - off)
            if (r < 0) throw java.io.EOFException("SOCKS5 stream closed unexpectedly")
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
            throw IOException("Invalid SOCKS5 version: ${methodReply[0].toInt() and 0xFF}")
        }
        val method = methodReply[1].toInt() and 0xFF
        if (method == 0xFF) {
            throw IOException("SOCKS5 Auth Failed (no acceptable auth method)")
        }
        if (method == 0x02) {
            val uBytes = user.toByteArray(java.nio.charset.StandardCharsets.UTF_8)
            val pBytes = pass.toByteArray(java.nio.charset.StandardCharsets.UTF_8)
            if (uBytes.size > 255 || pBytes.size > 255) {
                throw IOException("Proxy Auth credentials too long")
            }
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
                throw IOException("Proxy Auth Failed (SOCKS5)")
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
            val hostBytes = targetHost.toByteArray(java.nio.charset.StandardCharsets.UTF_8)
            if (hostBytes.isEmpty() || hostBytes.size > 255) {
                throw IOException("Invalid target host for SOCKS5: $targetHost")
            }
            ByteArray(7 + hostBytes.size).also { b ->
                b[0] = 0x05
                b[1] = 0x01
                b[2] = 0x00
                b[3] = 0x03 // DOMAINNAME -> remote DNS via proxy (zero local DNS leak)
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
        if (connHeader[0] != 0x05.toByte()) {
            throw IOException("Invalid SOCKS5 connect reply")
        }
        val rep = connHeader[1].toInt() and 0xFF
        val atyp = connHeader[3].toInt() and 0xFF
        val skipLen = when (atyp) {
            0x01 -> 4 + 2
            0x04 -> 16 + 2
            0x03 -> {
                val lenByte = ByteArray(1)
                readFullyOrThrow(ins, lenByte, 1)
                (lenByte[0].toInt() and 0xFF) + 2
            }
            else -> throw IOException("Unknown SOCKS5 reply ATYP: $atyp")
        }
        val discard = ByteArray(skipLen)
        readFullyOrThrow(ins, discard, skipLen)
        if (rep != 0x00) {
            val reason = when (rep) {
                0x01 -> "General SOCKS failure"
                0x02 -> "Connection not allowed by ruleset"
                0x03 -> "Network unreachable"
                0x04 -> "Host unreachable"
                0x05 -> "Connection refused"
                0x06 -> "TTL expired"
                0x07 -> "Command not supported"
                0x08 -> "Address type not supported"
                else -> "Error code $rep"
            }
            throw IOException("SOCKS5 connect failed ($reason)")
        }
    }

    private class Socks5TunnelSocket(
        private val proxyHost: String,
        private val proxyPort: Int,
        private val proxyUser: String,
        private val proxyPass: String
    ) : Socket() {

        override fun connect(endpoint: java.net.SocketAddress?) {
            connect(endpoint, 0)
        }

        override fun connect(endpoint: java.net.SocketAddress?, timeout: Int) {
            val inetEp = endpoint as? InetSocketAddress
                ?: throw IOException("Unsupported endpoint: $endpoint")
            val targetHost = resolveTargetHostFromSyntheticOrEndpoint(inetEp)
            val targetPort = inetEp.port
            if (targetHost.isEmpty() || targetPort !in 1..65535) {
                throw IOException("Invalid target endpoint: $targetHost:$targetPort")
            }

            val resolvedProxy = ipv4FirstDns.lookup(proxyHost).firstOrNull()
                ?: InetAddress.getByName(proxyHost)
            val ioTimeout = if (timeout > 0) timeout else 15_000
            val savedSoTimeout = try { soTimeout } catch (_: Exception) { 0 }
            super.connect(InetSocketAddress(resolvedProxy, proxyPort), ioTimeout)
            try {
                try { soTimeout = ioTimeout } catch (_: Exception) {}
                performSocks5Handshake(this, targetHost, targetPort, proxyUser, proxyPass)
            } catch (e: Exception) {
                try { close() } catch (_: Exception) {}
                throw e
            } finally {
                try { soTimeout = savedSoTimeout } catch (_: Exception) {}
            }
        }
    }

    private class Socks5SocketFactory(
        private val proxyHost: String,
        private val proxyPort: Int,
        private val proxyUser: String,
        private val proxyPass: String
    ) : javax.net.SocketFactory() {
        override fun createSocket(): Socket =
            Socks5TunnelSocket(proxyHost, proxyPort, proxyUser, proxyPass)

        override fun createSocket(host: String, port: Int): Socket =
            createSocket().apply { connect(InetSocketAddress.createUnresolved(host, port), 15_000) }

        override fun createSocket(host: String, port: Int, localHost: InetAddress?, localPort: Int): Socket =
            createSocket(host, port)

        override fun createSocket(host: InetAddress, port: Int): Socket =
            createSocket().apply { connect(InetSocketAddress(host, port), 15_000) }

        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
            createSocket(address, port)
    }

    /**
     * Local 127.0.0.1 HTTP CONNECT bridge forwarding to either SOCKS5 (with auth + remote DNS)
     * or HTTP proxy (with Basic Proxy-Authorization) so Android WebView can route 100% through proxy.
     */
    class LocalProxyBridge(private val upstream: ProxyConfig) : java.io.Closeable {
        private val closed = java.util.concurrent.atomic.AtomicBoolean(false)
        private val serverSocket = java.net.ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
        private val activeSockets = java.util.Collections.synchronizedSet(HashSet<Socket>())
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
                    val worker = Thread {
                        handleClient(clientSock)
                    }
                    worker.isDaemon = true
                    worker.start()
                }
            }, "LocalProxyBridgeAccept-${serverSocket.localPort}").apply {
                isDaemon = true
                start()
            }
        }

        private fun handleClient(clientSock: Socket) {
            var remoteSock: Socket? = null
            try {
                clientSock.soTimeout = 25_000
                val rawIn = clientSock.getInputStream()
                val headerBytes = java.io.ByteArrayOutputStream()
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
                val headerText = String(headerBytes.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1)
                val firstLine = headerText.lineSequence().firstOrNull().orEmpty().trim()
                val parts = firstLine.split(' ')
                if (parts.size < 2) return
                val method = parts[0].uppercase(Locale.US)
                val target = parts[1].trim()

                val cleanHost = upstream.cleanHost()
                val resolvedProxy = ipv4FirstDns.lookup(cleanHost).firstOrNull()
                    ?: InetAddress.getByName(cleanHost)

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
                    remoteSock = openUpstreamConnection(resolvedProxy, targetHost, targetPort)
                    activeSockets.add(remoteSock)
                    val cOut = clientSock.getOutputStream()
                    cOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(java.nio.charset.StandardCharsets.ISO_8859_1))
                    cOut.flush()
                    clientSock.soTimeout = 0
                    remoteSock.soTimeout = 0
                    relayBidirectional(clientSock, remoteSock)
                } else {
                    val parsedUrl = try {
                        java.net.URL(target)
                    } catch (_: Exception) {
                        null
                    }
                    val targetHost = parsedUrl?.host?.takeIf { it.isNotBlank() }
                        ?: headerText.lines().firstOrNull { it.startsWith("Host:", ignoreCase = true) }
                            ?.substringAfter(":")?.trim()?.substringBefore(":").orEmpty()
                    val targetPort = if (parsedUrl != null && parsedUrl.port > 0) parsedUrl.port else 80
                    if (targetHost.isBlank()) return
                    remoteSock = openUpstreamConnection(resolvedProxy, targetHost, targetPort)
                    activeSockets.add(remoteSock)
                    val pathPart = parsedUrl?.file?.ifEmpty { "/" } ?: target
                    val rewrittenFirst = "$method $pathPart ${parts.getOrElse(2) { "HTTP/1.1" }}"
                    val lines = headerText.split("\r\n")
                    val forwardBuf = StringBuilder(rewrittenFirst).append("\r\n")
                    for (idx in 1 until lines.size) {
                        val ln = lines[idx]
                        if (ln.isEmpty()) break
                        if (ln.startsWith("Proxy-Connection:", ignoreCase = true) ||
                            ln.startsWith("Proxy-Authorization:", ignoreCase = true)
                        ) continue
                        forwardBuf.append(ln).append("\r\n")
                    }
                    forwardBuf.append("Connection: close\r\n\r\n")
                    val rOut = remoteSock.getOutputStream()
                    rOut.write(forwardBuf.toString().toByteArray(java.nio.charset.StandardCharsets.ISO_8859_1))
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

        private fun openUpstreamConnection(resolvedProxy: InetAddress, targetHost: String, targetPort: Int): Socket {
            val rs = Socket()
            rs.connect(InetSocketAddress(resolvedProxy, upstream.port), 15_000)
            rs.soTimeout = 20_000
            if (upstream.scheme == ProxyScheme.SOCKS) {
                performSocks5Handshake(rs, targetHost, targetPort, upstream.user, upstream.pass)
            } else {
                val rOut = rs.getOutputStream()
                val req = buildString {
                    append("CONNECT ").append(targetHost).append(":").append(targetPort).append(" HTTP/1.1\r\n")
                    append("Host: ").append(targetHost).append(":").append(targetPort).append("\r\n")
                    if (upstream.user.isNotEmpty() || upstream.pass.isNotEmpty()) {
                        append("Proxy-Authorization: ").append(Credentials.basic(upstream.user, upstream.pass)).append("\r\n")
                    }
                    append("Proxy-Connection: Keep-Alive\r\n\r\n")
                }
                rOut.write(req.toByteArray(java.nio.charset.StandardCharsets.ISO_8859_1))
                rOut.flush()
                val rIn = rs.getInputStream()
                val respBuf = java.io.ByteArrayOutputStream()
                var match = 0
                while (respBuf.size() < 16384) {
                    val b = rIn.read()
                    if (b < 0) throw java.io.EOFException("Upstream HTTP proxy closed")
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
                val status = String(respBuf.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1)
                    .lineSequence().firstOrNull().orEmpty()
                if (!status.contains(" 200")) {
                    throw IOException("HTTP proxy refused CONNECT: $status")
                }
            }
            return rs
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
            try { t.join(500L) } catch (_: Exception) {}
        }

        private fun copyStreamQuiet(ins: java.io.InputStream, outs: java.io.OutputStream) {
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

    fun parseProxyInput(
        rawHostOrLine: String,
        explicitPort: Int = 0,
        explicitUser: String = "",
        explicitPass: String = "",
        explicitScheme: ProxyScheme = ProxyScheme.AUTO
    ): ProxyConfig {
        val raw = rawHostOrLine.trim()
        val lower = raw.lowercase(Locale.US)
        val detectedScheme = when {
            lower.startsWith("socks5h://") ||
                lower.startsWith("socks5://") ||
                lower.startsWith("socks4://") ||
                lower.startsWith("socks://") -> ProxyScheme.SOCKS
            lower.startsWith("http://") || lower.startsWith("https://") -> ProxyScheme.HTTP
            else -> explicitScheme
        }

        var stripped = raw
            .replace(Regex("^(?:https?|socks5h?|socks4|socks)://", RegexOption.IGNORE_CASE), "")
            .substringBefore("/")
            .substringBefore("?")
            .trim()

        var parsedUser = explicitUser.trim()
        var parsedPass = explicitPass.trim()
        var parsedPort = explicitPort

        if (stripped.contains("@")) {
            val authPart = stripped.substringBeforeLast("@")
            stripped = stripped.substringAfterLast("@").trim()
            val colon = authPart.indexOf(':')
            if (colon > 0) {
                if (parsedUser.isEmpty()) parsedUser = authPart.substring(0, colon).trim()
                if (parsedPass.isEmpty()) parsedPass = authPart.substring(colon + 1).trim()
            } else if (parsedUser.isEmpty()) {
                parsedUser = authPart.trim()
            }
        }

        if (!stripped.startsWith("[")) {
            val segs = stripped.split(":")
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
                    if (parsedPass.isEmpty()) parsedPass = segs[3].trim()
                }
            }
        } else {
            val closeIdx = stripped.indexOf(']')
            if (closeIdx > 0) {
                val inner = stripped.substring(1, closeIdx).trim()
                val rest = stripped.substring(closeIdx + 1).trim()
                if (rest.startsWith(":")) {
                    val p = rest.substring(1).toIntOrNull()
                    if (p != null && p in 1..65535 && parsedPort !in 1..65535) {
                        parsedPort = p
                    }
                }
                stripped = inner
            }
        }

        return ProxyConfig(
            host = stripped.trim(),
            port = parsedPort.coerceAtLeast(0),
            user = parsedUser,
            pass = parsedPass,
            scheme = detectedScheme
        )
    }

    private val ipv4FirstDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            val v4 = all.filterIsInstance<Inet4Address>()
            val v6 = all.filterIsInstance<Inet6Address>()
            return if (v4.isNotEmpty()) v4 + v6 else all
        }
    }

    private val ipv4OnlyDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            val v4 = all.filterIsInstance<Inet4Address>()
            return if (v4.isNotEmpty()) v4 else all
        }
    }

    private val searchBaseClient: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
            .dns(ipv4FirstDns)
            .retryOnConnectionFailure(true)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
        AntiCaptureShield.applyStrictSslPinning(builder, allowExplicitUserProxy = true)
        builder.build()
    }

    private val searchFallbackClient: OkHttpClient by lazy {
        searchBaseClient.newBuilder()
            .dns(ipv4OnlyDns)
            .protocols(listOf(Protocol.HTTP_1_1))
            .build()
    }

    private fun searchClientWithJar(jar: CookieJar, useFallback: Boolean = false): OkHttpClient {
        return (if (useFallback) searchFallbackClient else searchBaseClient)
            .newBuilder()
            .cookieJar(jar)
            .build()
    }

    fun buildClient(jar: CookieJar?, proxyConfig: ProxyConfig?): OkHttpClient {
        val useProxy = proxyConfig != null && proxyConfig.isValid()
        val builder = OkHttpClient.Builder()
            .connectionPool(ConnectionPool(5, 2, TimeUnit.MINUTES))
            .retryOnConnectionFailure(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
        if (!useProxy || proxyConfig?.scheme != ProxyScheme.SOCKS) {
            builder.dns(ipv4FirstDns)
        }
        AntiCaptureShield.applyStrictSslPinning(builder, allowExplicitUserProxy = useProxy)
        if (useProxy && proxyConfig != null) {
            val cleanHost = proxyConfig.cleanHost()
            val effectiveScheme = if (proxyConfig.scheme == ProxyScheme.SOCKS) ProxyScheme.SOCKS else ProxyScheme.HTTP
            if (effectiveScheme == ProxyScheme.SOCKS) {
                // True SOCKS5h: synthetic remote DNS (zero ISP DNS leak) + custom RFC 1928/1929 SocketFactory
                builder.proxy(Proxy.NO_PROXY)
                builder.dns(socks5RemoteDns)
                builder.socketFactory(Socks5SocketFactory(cleanHost, proxyConfig.port, proxyConfig.user, proxyConfig.pass))
            } else {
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
        }
        if (jar != null) builder.cookieJar(jar)
        return builder.build()
    }

    private fun testProxySingleScheme(
        proxyConfig: ProxyConfig,
        schemeToTry: ProxyScheme,
        timeoutSec: Long
    ): ProxyTestResult {
        val client = buildClient(null, proxyConfig.copy(scheme = schemeToTry)).newBuilder()
            .connectTimeout(timeoutSec, TimeUnit.SECONDS)
            .readTimeout(timeoutSec, TimeUnit.SECONDS)
            .writeTimeout(timeoutSec, TimeUnit.SECONDS)
            .build()
        try {
            val endpoints = listOf(
                SecureApiVault.ipinfoUrl(),
                "https://ipwho.is/",
                "https://api.country.is/",
                "https://api.ipify.org?format=json"
            )
            var lastError = "Proxy failed"
            for ((idx, endpointUrl) in endpoints.withIndex()) {
                try {
                    val req = Request.Builder()
                        .url(endpointUrl)
                        .header("Accept", "application/json")
                        .header("User-Agent", LIMITED_UA)
                        .get()
                        .build()
                    client.newCall(req).execute().use { res ->
                        val body = res.body?.string().orEmpty()
                        if (res.code == 200 && body.isNotBlank()) {
                            val js = JSONObject(body)
                            if (endpointUrl.contains("ipwho.is") && !js.optBoolean("success", true)) {
                                lastError = js.optString("message", "ipwho.is error").ifBlank { "Proxy Geo Failed" }
                            } else {
                                val ip = js.optString("ip", "").trim()
                                val rawCountryCode = js.optString("country_code", "")
                                    .ifBlank { js.optString("countryCode", "") }
                                    .trim()
                                val rawCountry = js.optString("country", "").trim()
                                val iso = when {
                                    rawCountryCode.length == 2 -> rawCountryCode.uppercase(Locale.US)
                                    rawCountry.length == 2 -> rawCountry.uppercase(Locale.US)
                                    else -> ""
                                }
                                val rawName = js.optString("country_name", "")
                                    .ifBlank { if (rawCountry.length > 2) rawCountry else "" }
                                    .trim()
                                if (ip.isNotEmpty() || iso.isNotEmpty() || rawName.isNotEmpty()) {
                                    val label = when {
                                        iso.length == 2 -> CountryLookup.isoToCountryLabel(iso)
                                        rawName.isNotEmpty() -> "🌍 $rawName"
                                        proxyConfig.lastCountry.isNotBlank() -> proxyConfig.lastCountry
                                        else -> "🌐 Connected"
                                    }
                                    return ProxyTestResult(
                                        ok = true,
                                        ip = ip,
                                        countryIso = iso,
                                        countryLabel = label,
                                        detectedScheme = schemeToTry
                                    )
                                }
                                lastError = "Empty IP response"
                            }
                        } else {
                            lastError = "HTTP ${res.code}"
                            if (res.code == 407) {
                                return ProxyTestResult(
                                    ok = false,
                                    error = "Proxy Auth Failed (407)",
                                    detectedScheme = schemeToTry
                                )
                            }
                        }
                    }
                } catch (e: Exception) {
                    lastError = e.localizedMessage ?: e.message ?: "Proxy failed"
                    if (lastError == AntiCaptureShield.DECOY_BRAND) {
                        return ProxyTestResult(ok = false, error = lastError, detectedScheme = schemeToTry)
                    }
                    if (lastError.contains("407", ignoreCase = true) ||
                        lastError.contains("Proxy Auth", ignoreCase = true) ||
                        lastError.contains("SOCKS : authentication failed", ignoreCase = true)
                    ) {
                        return ProxyTestResult(ok = false, error = lastError, detectedScheme = schemeToTry)
                    }
                }
                if (idx < endpoints.lastIndex) {
                    try {
                        Thread.sleep(200L)
                    } catch (_: InterruptedException) {
                        return ProxyTestResult(ok = false, error = "Stopped", detectedScheme = schemeToTry)
                    }
                }
            }
            return ProxyTestResult(ok = false, error = lastError, detectedScheme = schemeToTry)
        } finally {
            try {
                client.connectionPool.evictAll()
            } catch (_: Exception) {
            }
            try {
                client.dispatcher.executorService.shutdown()
            } catch (_: Exception) {
            }
        }
    }

    fun testProxy(proxyConfig: ProxyConfig): ProxyTestResult {
        val cleanCfg = if (proxyConfig.host.contains(":") || proxyConfig.host.contains("@") || proxyConfig.host.contains("://")) {
            parseProxyInput(
                rawHostOrLine = proxyConfig.host,
                explicitPort = proxyConfig.port,
                explicitUser = proxyConfig.user,
                explicitPass = proxyConfig.pass,
                explicitScheme = proxyConfig.scheme
            ).copy(lastCountry = proxyConfig.lastCountry)
        } else {
            proxyConfig
        }
        if (!cleanCfg.isValid()) {
            return ProxyTestResult(ok = false, error = "Proxy Server ও Port সঠিকভাবে দিন।")
        }
        return when (cleanCfg.scheme) {
            ProxyScheme.HTTP -> testProxySingleScheme(cleanCfg, ProxyScheme.HTTP, 12L)
            ProxyScheme.SOCKS -> testProxySingleScheme(cleanCfg, ProxyScheme.SOCKS, 12L)
            ProxyScheme.AUTO -> {
                val httpRes = testProxySingleScheme(cleanCfg, ProxyScheme.HTTP, 8L)
                if (httpRes.ok) {
                    httpRes
                } else if (httpRes.error.contains("407", ignoreCase = true)) {
                    httpRes
                } else {
                    val socksRes = testProxySingleScheme(cleanCfg, ProxyScheme.SOCKS, 10L)
                    if (socksRes.ok) socksRes else ProxyTestResult(
                        ok = false,
                        error = socksRes.error.ifBlank { httpRes.error },
                        detectedScheme = ProxyScheme.AUTO
                    )
                }
            }
        }
    }

    private val proxySessionRand = java.security.SecureRandom()
    private val proxySessionTokenRegex =
        Regex("(?i)(^|[-_;:&,])(sessionid|session|sessid|sid|rand)([=:\\-_])([A-Za-z0-9]{2,32})")
    private val proxyPlaceholderRegex =
        Regex("(?i)\\{(random|rand|session|sid)\\}")

    private fun generateProxyToken(length: Int, digitsOnly: Boolean): String {
        val alphabet = if (digitsOnly) "0123456789" else "abcdefghijklmnopqrstuvwxyz0123456789"
        val sb = StringBuilder(length)
        for (i in 0 until length) {
            sb.append(alphabet[proxySessionRand.nextInt(alphabet.length)])
        }
        return sb.toString()
    }

    private fun rotateSessionField(raw: String): String {
        if (raw.isEmpty()) return raw
        var out = proxyPlaceholderRegex.replace(raw) {
            generateProxyToken(8, digitsOnly = false)
        }
        out = proxySessionTokenRegex.replace(out) { m ->
            val prefix = m.groupValues[1]
            val key = m.groupValues[2]
            val sep = m.groupValues[3]
            val oldVal = m.groupValues[4]
            val digitsOnly = oldVal.all { it.isDigit() }
            val newLen = oldVal.length.coerceIn(6, 12)
            "$prefix$key$sep${generateProxyToken(newLen, digitsOnly)}"
        }
        return out
    }

    fun rotateProxySessionForWorker(proxyConfig: ProxyConfig): ProxyConfig {
        val newUser = rotateSessionField(proxyConfig.user)
        val newPass = rotateSessionField(proxyConfig.pass)
        return if (newUser != proxyConfig.user || newPass != proxyConfig.pass) {
            proxyConfig.copy(user = newUser, pass = newPass)
        } else {
            proxyConfig
        }
    }

    private fun probeClientIp(
        baseClient: OkHttpClient,
        fallbackCountry: String,
        scheme: ProxyScheme,
        timeoutSec: Long = 10L
    ): ProxyTestResult {
        val probeClient = baseClient.newBuilder()
            .connectTimeout(timeoutSec, TimeUnit.SECONDS)
            .readTimeout(timeoutSec, TimeUnit.SECONDS)
            .writeTimeout(timeoutSec, TimeUnit.SECONDS)
            .build()
        val endpoints = listOf(
            SecureApiVault.ipinfoUrl(),
            "https://ipwho.is/",
            "https://api.country.is/",
            "https://api.ipify.org?format=json"
        )
        var lastError = "Proxy failed"
        for ((idx, endpointUrl) in endpoints.withIndex()) {
            try {
                val req = Request.Builder()
                    .url(endpointUrl)
                    .header("Accept", "application/json")
                    .header("User-Agent", LIMITED_UA)
                    .get()
                    .build()
                probeClient.newCall(req).execute().use { res ->
                    val body = res.body?.string().orEmpty()
                    if (res.code == 200 && body.isNotBlank()) {
                        val js = JSONObject(body)
                        if (endpointUrl.contains("ipwho.is") && !js.optBoolean("success", true)) {
                            lastError = js.optString("message", "ipwho.is error").ifBlank { "Proxy Geo Failed" }
                        } else {
                            val ip = js.optString("ip", "").trim()
                            val rawCountryCode = js.optString("country_code", "")
                                .ifBlank { js.optString("countryCode", "") }
                                .trim()
                            val rawCountry = js.optString("country", "").trim()
                            val iso = when {
                                rawCountryCode.length == 2 -> rawCountryCode.uppercase(Locale.US)
                                rawCountry.length == 2 -> rawCountry.uppercase(Locale.US)
                                else -> ""
                            }
                            val rawName = js.optString("country_name", "")
                                .ifBlank { if (rawCountry.length > 2) rawCountry else "" }
                                .trim()
                            if (ip.isNotEmpty() || iso.isNotEmpty() || rawName.isNotEmpty()) {
                                val label = when {
                                    iso.length == 2 -> CountryLookup.isoToCountryLabel(iso)
                                    rawName.isNotEmpty() -> "🌍 $rawName"
                                    fallbackCountry.isNotBlank() -> fallbackCountry
                                    else -> "🌐 Connected"
                                }
                                return ProxyTestResult(
                                    ok = true,
                                    ip = ip,
                                    countryIso = iso,
                                    countryLabel = label,
                                    detectedScheme = scheme
                                )
                            }
                            lastError = "Empty IP response"
                        }
                    } else {
                        lastError = "HTTP ${res.code}"
                        if (res.code == 407) {
                            return ProxyTestResult(
                                ok = false,
                                error = "Proxy Auth Failed (407)",
                                detectedScheme = scheme
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                lastError = e.localizedMessage ?: e.message ?: "Proxy failed"
                if (lastError == AntiCaptureShield.DECOY_BRAND ||
                    lastError.contains("407", ignoreCase = true) ||
                    lastError.contains("Proxy Auth", ignoreCase = true) ||
                    lastError.contains("SOCKS : authentication failed", ignoreCase = true)
                ) {
                    return ProxyTestResult(ok = false, error = lastError, detectedScheme = scheme)
                }
            }
            if (idx < endpoints.lastIndex) {
                try {
                    Thread.sleep(150L)
                } catch (_: InterruptedException) {
                    return ProxyTestResult(ok = false, error = "Stopped", detectedScheme = scheme)
                }
            }
        }
        return ProxyTestResult(ok = false, error = lastError, detectedScheme = scheme)
    }

    /**
     * Opens a dedicated, isolated proxy connection for a single worker.
     * - Rotates sticky-session tokens if present in username/password.
     * - Creates a brand-new OkHttpClient + isolated ConnectionPool per worker.
     * - Retries briefly if a rotating proxy returns an IP already used by another worker in this batch.
     */
    fun connectWorkerProxy(
        proxyConfig: ProxyConfig,
        usedIps: MutableSet<String>,
        isStopped: () -> Boolean = { false }
    ): WorkerProxySession {
        val cleanCfg = if (proxyConfig.host.contains(":") || proxyConfig.host.contains("@") || proxyConfig.host.contains("://")) {
            parseProxyInput(
                rawHostOrLine = proxyConfig.host,
                explicitPort = proxyConfig.port,
                explicitUser = proxyConfig.user,
                explicitPass = proxyConfig.pass,
                explicitScheme = proxyConfig.scheme
            ).copy(lastCountry = proxyConfig.lastCountry)
        } else {
            proxyConfig
        }
        if (!cleanCfg.isValid()) {
            return WorkerProxySession(ok = false, error = "Invalid proxy configuration")
        }

        val scheme = if (cleanCfg.scheme == ProxyScheme.SOCKS) ProxyScheme.SOCKS else ProxyScheme.HTTP
        var allowSessionRotation = true
        var lastError = "Proxy connect failed"
        val maxAttempts = 4

        for (attempt in 1..maxAttempts) {
            if (isStopped()) {
                return WorkerProxySession(ok = false, error = "Stopped", detectedScheme = scheme)
            }
            val workerCfg = (if (allowSessionRotation) rotateProxySessionForWorker(cleanCfg) else cleanCfg)
                .copy(scheme = scheme)
            val client = buildClient(null, workerCfg)
            val probe = probeClientIp(client, workerCfg.lastCountry, scheme, timeoutSec = 10L)

            if (probe.ok) {
                val detectedIp = probe.ip.trim()
                if (detectedIp.isEmpty()) {
                    return WorkerProxySession(
                        ok = true,
                        client = client,
                        ip = "",
                        countryIso = probe.countryIso,
                        countryLabel = probe.countryLabel,
                        detectedScheme = scheme
                    )
                }
                val isUnique = synchronized(usedIps) {
                    if (!usedIps.contains(detectedIp)) {
                        usedIps.add(detectedIp)
                        true
                    } else {
                        false
                    }
                }
                if (isUnique || attempt == maxAttempts) {
                    synchronized(usedIps) { usedIps.add(detectedIp) }
                    return WorkerProxySession(
                        ok = true,
                        client = client,
                        ip = detectedIp,
                        countryIso = probe.countryIso,
                        countryLabel = probe.countryLabel,
                        detectedScheme = scheme
                    )
                }
                // Duplicate IP from rotating pool -> close this connection and request a fresh exit IP
                WorkerProxySession(ok = false, client = client).close()
                try {
                    Thread.sleep(220L)
                } catch (_: InterruptedException) {
                    return WorkerProxySession(ok = false, error = "Stopped", detectedScheme = scheme)
                }
            } else {
                WorkerProxySession(ok = false, client = client).close()
                lastError = probe.error.ifBlank { "Proxy connect failed" }
                val isAuthErr = lastError.contains("407", ignoreCase = true) ||
                    lastError.contains("Proxy Auth", ignoreCase = true) ||
                    lastError.contains("SOCKS : authentication failed", ignoreCase = true)
                if (isAuthErr && allowSessionRotation &&
                    (workerCfg.user != cleanCfg.user || workerCfg.pass != cleanCfg.pass)
                ) {
                    // Fallback to exact unrotated credentials if provider rejected rotated token
                    allowSessionRotation = false
                    continue
                }
                if (isAuthErr || lastError == AntiCaptureShield.DECOY_BRAND || lastError == "Stopped") {
                    return WorkerProxySession(ok = false, error = lastError, detectedScheme = scheme)
                }
                if (attempt < maxAttempts) {
                    try {
                        Thread.sleep(300L)
                    } catch (_: InterruptedException) {
                        return WorkerProxySession(ok = false, error = "Stopped", detectedScheme = scheme)
                    }
                }
            }
        }
        return WorkerProxySession(ok = false, error = lastError, detectedScheme = scheme)
    }

    fun fetchLiveNumber(context: Context, rid: String): JSONObject? {
        return try {
            val jsonBody = JSONObject().put("rid", rid)
            val body = jsonBody.toString().toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())
            val req = Request.Builder().url(SecureVault.endpointGetNum(context))
                .addHeader(SecureVault.authHeader(context), SecureVault.apiKey(context))
                .addHeader("Content-Type", "application/json")
                .post(body)
                .build()
            val res = try {
                SecureVault.getStrictApiClient().newCall(req).execute()
            } catch (_: IOException) {
                SecureVault.getStrictApiFallbackClient().newCall(req).execute()
            }
            res.use { r ->
                val str = r.body?.string() ?: return null
                val js = JSONObject(str)
                if (js.optJSONObject("meta")?.optInt("code", 0) == 200) js.optJSONObject("data") else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private data class FbSearchSession(
        val lsd: String,
        val jazoest: String,
        val rev: String,
        val hs: String,
        val hsi: String,
        val spinT: String,
        val cipherText: String,
        val cookieJar: CookieJar,
        val fetchedAtMs: Long
    )

    private data class SearchAttemptResult(
        val needsRefresh: Boolean,
        val result: Pair<String, String>
    )

    private val searchSessionLock = Any()

    @Volatile
    private var cachedSearchSession: FbSearchSession? = null
    private const val SEARCH_SESSION_TTL_MS = 15 * 60 * 1000L

    private fun extractRegexGroup(source: String, pattern: String): String? {
        return Regex(pattern).find(source)?.groupValues?.getOrNull(1)?.takeIf { it.isNotEmpty() }
    }

    private fun computeJazoest(lsd: String): String {
        val sum = lsd.sumOf { it.code }
        return "2$sum"
    }

    private fun getOrRefreshSearchSession(forceRefresh: Boolean): FbSearchSession {
        val existing = cachedSearchSession
        val now = System.currentTimeMillis()
        if (!forceRefresh && existing != null && (now - existing.fetchedAtMs) < SEARCH_SESSION_TTL_MS) {
            return existing
        }
        synchronized(searchSessionLock) {
            val recheck = cachedSearchSession
            val tNow = System.currentTimeMillis()
            if (!forceRefresh && recheck != null && (tNow - recheck.fetchedAtMs) < SEARCH_SESSION_TTL_MS) {
                return recheck
            }

            val jar = object : CookieJar {
                private val cookies = CopyOnWriteArrayList<Cookie>()
                override fun saveFromResponse(url: HttpUrl, newCookies: List<Cookie>) {
                    for (c in newCookies) {
                        cookies.removeAll { it.name == c.name && it.domain == c.domain }
                        cookies.add(c)
                    }
                }

                override fun loadForRequest(url: HttpUrl): List<Cookie> {
                    val cur = System.currentTimeMillis()
                    return cookies.filter { it.expiresAt > cur && it.matches(url) }
                }
            }

            val identifyUrl = "${SecureApiVault.fbWwwOrigin()}/login/identify/"
            var html = ""
            var finalUrl = identifyUrl
            val req = Request.Builder().url(identifyUrl)
                .header("User-Agent", SEARCH_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Sec-Fetch-Site", "none")
                .header("Sec-Fetch-Mode", "navigate")
                .header("Sec-Fetch-Dest", "document")
                .get()
                .build()
            for (useFallback in listOf(false, true)) {
                try {
                    searchClientWithJar(jar, useFallback = useFallback).newCall(req).execute().use { res ->
                        finalUrl = res.request.url.toString()
                        if (res.code == 200) {
                            html = res.body?.string() ?: ""
                        }
                    }
                    if (html.isNotEmpty()) break
                } catch (_: Exception) {
                }
            }

            val lsd = extractRegexGroup(html, "\"LSD\",\\[\\],\\{\"token\":\"([^\"]+)\"")
                ?: extractRegexGroup(html, "name=\"lsd\"[^>]*value=\"([^\"]+)\"")
                ?: extractRegexGroup(html, "\"lsd\":\"([^\"]+)\"")
                ?: SEARCH_LSD
            val jazoest = extractRegexGroup(html, "jazoest[\"=: ]+\"?(\\d{4,6})")
                ?: computeJazoest(lsd)
            val rev = extractRegexGroup(html, "\"client_revision\":(\\d+)")
                ?: extractRegexGroup(html, "\"__spin_r\":(\\d+)")
                ?: "1057393032"
            val hs = extractRegexGroup(html, "\"haste_session\":\"([^\"]+)\"")
                ?: "20791.HYP:comet_loggedout_pkg.2.1...0"
            val hsi = extractRegexGroup(html, "\"hsi\":\"(\\d+)\"")
                ?: "7715514209324270830"
            val spinT = extractRegexGroup(html, "\"__spin_t\":(\\d+)")
                ?: (System.currentTimeMillis() / 1000L).toString()
            val cipherText = extractRegexGroup(html, "\"cipher_text\":\"([^\"]+)\"")
                ?: extractRegexGroup(finalUrl, "[?&]ci=([^&]+)")
                ?: ""

            val fresh = FbSearchSession(
                lsd = lsd,
                jazoest = jazoest,
                rev = rev,
                hs = hs,
                hsi = hsi,
                spinT = spinT,
                cipherText = cipherText,
                cookieJar = jar,
                fetchedAtMs = System.currentTimeMillis()
            )
            if (html.isNotEmpty()) {
                cachedSearchSession = fresh
            }
            return fresh
        }
    }

    private fun executeSearchQuery(
        cleanPhone: String,
        session: FbSearchSession,
        proxyConfig: ProxyConfig? = null
    ): SearchAttemptResult {
        val variables = JSONObject().apply {
            put("params", JSONObject().apply {
                put("cipher_text", session.cipherText)
                put("context", "recover")
                put("event_request_id", UUID.randomUUID().toString())
                put("friend_name", "")
                put("search_query", cleanPhone)
                put("waterfall_id", UUID.randomUUID().toString())
            })
        }
        val form = FormBody.Builder().apply {
            add("av", "0").add("__aaid", "0").add("__user", "0").add("__a", "1").add("__req", "n")
            add("__hs", session.hs).add("dpr", "2").add("__ccg", "EXCELLENT")
            add("__rev", session.rev).add("__hsi", session.hsi)
            add("__comet_req", "15").add("lsd", session.lsd).add("jazoest", session.jazoest)
            add("__spin_r", session.rev).add("__spin_b", "trunk").add("__spin_t", session.spinT)
            add("__crn", "comet.fbweb.CometCAAAccountSearchRoute")
            add("fb_api_caller_class", "RelayModern")
            add("fb_api_req_friendly_name", "CAAFBAccountSearchViewQuery")
            add("server_timestamps", "true")
            add("variables", variables.toString())
            add("doc_id", DOC_ID_SEARCH)
        }.build()

        val referer = if (session.cipherText.isNotEmpty()) {
            "${SecureApiVault.fbWwwIdentifyRefererPrefix()}${session.cipherText}"
        } else {
            "${SecureApiVault.fbWwwOrigin()}/login/identify/"
        }

        val req = Request.Builder().url(GRAPHQL_URL)
            .header("User-Agent", SEARCH_UA)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("x-fb-friendly-name", "CAAFBAccountSearchViewQuery")
            .header("x-asbd-id", "359341")
            .header("x-fb-lsd", session.lsd)
            .header("origin", SecureApiVault.fbWwwOrigin())
            .header("sec-fetch-site", "same-origin")
            .header("sec-fetch-mode", "cors")
            .header("sec-fetch-dest", "empty")
            .header("referer", referer)
            .header("accept-language", "en-US,en;q=0.9")
            .post(form)
            .build()

        val res = try {
            searchClientWithJar(session.cookieJar, useFallback = false).newCall(req).execute()
        } catch (firstErr: IOException) {
            try {
                searchClientWithJar(session.cookieJar, useFallback = true).newCall(req).execute()
            } catch (secondErr: IOException) {
                if (proxyConfig != null && proxyConfig.isValid()) {
                    buildClient(session.cookieJar, proxyConfig).newCall(req).execute()
                } else {
                    throw secondErr
                }
            }
        }
        if (res.code != 200) {
            val code = res.code
            res.body?.close()
            return SearchAttemptResult(needsRefresh = true, result = Pair("error", "HTTP $code"))
        }
        var txt = res.body?.string()?.trim() ?: return SearchAttemptResult(true, Pair("error", "empty"))
        res.body?.close()
        if (txt.startsWith("for (;;);")) txt = txt.substring(9).trim()
        else if (txt.startsWith("for(;;);")) txt = txt.substring(8).trim()
        val firstLine = txt.split("\n").firstOrNull() ?: txt
        val js = try {
            JSONObject(firstLine)
        } catch (_: Exception) {
            return SearchAttemptResult(needsRefresh = true, result = Pair("error", "Parse"))
        }

        val errCode = js.optInt("error", 0)
        if (errCode != 0) {
            val errSummary = js.optString("errorSummary").ifBlank {
                js.optString("errorDescription").ifBlank { "FB error $errCode" }
            }
            return SearchAttemptResult(needsRefresh = true, result = Pair("error", "$errSummary ($errCode)"))
        }

        val errorsArr = js.optJSONArray("errors")
        if (errorsArr != null && errorsArr.length() > 0 && js.optJSONObject("data") == null) {
            val errMsg = errorsArr.optJSONObject(0)?.optString("message").orEmpty().ifBlank { "GraphQL error" }
            return SearchAttemptResult(needsRefresh = true, result = Pair("error", errMsg))
        }

        val search = js.optJSONObject("data")?.optJSONObject("caa_ar_fb_account_search")
            ?: return SearchAttemptResult(needsRefresh = true, result = Pair("error", "No search data"))

        val accounts = search.optJSONArray("accounts") ?: JSONArray()
        val redirectUri = search.optString("redirect_uri", "")
        val redirectCipher = search.optString("redirect_cipher", "")
        val desc = search.optJSONObject("error_content")?.optString("description", "") ?: ""
        val descLower = desc.lowercase(Locale.US)

        if (accounts.length() > 0) {
            return SearchAttemptResult(false, Pair("taken", "${accounts.length()}"))
        }
        if (redirectUri.isNotEmpty() && !redirectUri.equals("null", ignoreCase = true)) {
            return SearchAttemptResult(false, Pair("taken", "Matched"))
        }
        if (redirectCipher.isNotEmpty() && !redirectCipher.equals("null", ignoreCase = true)) {
            return SearchAttemptResult(false, Pair("taken", "Matched"))
        }
        if (descLower.contains("no account found") ||
            descLower.contains("no search results") ||
            descLower.contains("couldn't find")
        ) {
            return SearchAttemptResult(false, Pair("free", "No account"))
        }
        if (descLower.contains("temporarily blocked") ||
            descLower.contains("try again later") ||
            descLower.contains("too many") ||
            descLower.contains("rate limit") ||
            descLower.contains("something went wrong") ||
            descLower.contains("problem with this request")
        ) {
            return SearchAttemptResult(false, Pair("error", desc))
        }
        return if (desc.isNotEmpty()) {
            SearchAttemptResult(false, Pair("taken", desc))
        } else {
            SearchAttemptResult(true, Pair("error", "Empty search result"))
        }
    }

    fun checkNumberGraphql(phoneNumber: String, proxyConfig: ProxyConfig? = null): Pair<String, String> {
        return try {
            val cleanPhone = phoneNumber.replace(Regex("\\D"), "")
            if (cleanPhone.isEmpty()) return Pair("error", "Empty number")

            val session1 = getOrRefreshSearchSession(forceRefresh = false)
            val attempt1 = executeSearchQuery(cleanPhone, session1, proxyConfig)
            if (!attempt1.needsRefresh) {
                return attempt1.result
            }

            val session2 = getOrRefreshSearchSession(forceRefresh = true)
            executeSearchQuery(cleanPhone, session2, proxyConfig).result
        } catch (e: Exception) {
            Pair("error", e.localizedMessage ?: "unknown")
        }
    }

    /**
     * Opens an HTTP CONNECT tunnel to limited.facebook.com:443 through the user's proxy
     * to verify live connectivity and proxy credentials before starting the 1s delay.
     */
    private fun connectProxyTunnel(proxyConfig: ProxyConfig): Pair<Boolean, String> {
        val host = proxyConfig.host.trim()
        val port = proxyConfig.port
        return try {
            Socket().use { sock ->
                sock.connect(InetSocketAddress(host, port), 12_000)
                sock.soTimeout = 12_000
                val sb = StringBuilder()
                    .append("CONNECT limited.facebook.com:443 HTTP/1.1\r\n")
                    .append("Host: limited.facebook.com:443\r\n")
                if (proxyConfig.user.isNotEmpty() && proxyConfig.pass.isNotEmpty()) {
                    sb.append("Proxy-Authorization: ")
                        .append(Credentials.basic(proxyConfig.user, proxyConfig.pass))
                        .append("\r\n")
                }
                sb.append("\r\n")
                val out = sock.getOutputStream()
                out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
                out.flush()
                val statusLine = sock.getInputStream()
                    .bufferedReader(Charsets.ISO_8859_1)
                    .readLine()
                    ?.trim() ?: ""
                if (statusLine.contains(" 200")) {
                    true to "Connected"
                } else if (statusLine.contains(" 407")) {
                    false to "Proxy auth failed (407)"
                } else if (statusLine.isNotEmpty()) {
                    false to "Proxy refused ($statusLine)"
                } else {
                    false to "Proxy closed connection"
                }
            }
        } catch (e: Exception) {
            false to (e.localizedMessage ?: "Proxy connect error")
        }
    }

    /**
     * Creates a Facebook account using the exact limited.facebook.com CURL request.
     * Proxy is MANDATORY:
     * 1) Connect Proxy
     * 2) Wait 1 second (1000ms)
     * 3) Send Create request (national number WITHOUT country code)
     * 4) Automatically disconnect/shut down Proxy client
     */
    fun createLimitedCurlAccount(
        fullNumberDigits: String,
        password: String,
        proxyConfig: ProxyConfig,
        onProxyConnected: (() -> Unit)? = null,
        onSendingRequest: (() -> Unit)? = null,
        onProxyDisconnected: (() -> Unit)? = null
    ): JSONObject {
        val result = JSONObject()
        if (!proxyConfig.isValid()) {
            result.put("ok", false)
            result.put("reason", "PROXY_REQUIRED")
            return result
        }

        val (proxyOk, proxyMsg) = connectProxyTunnel(proxyConfig)
        if (!proxyOk) {
            result.put("ok", false)
            result.put("reason", proxyMsg)
            return result
        }

        onProxyConnected?.invoke()
        try {
            Thread.sleep(1000L)
        } catch (_: InterruptedException) {
            onProxyDisconnected?.invoke()
            result.put("ok", false)
            result.put("reason", "Interrupted")
            return result
        }

        var client: OkHttpClient? = null
        try {
            val sesJar = object : CookieJar {
                val store = mutableMapOf<String, MutableList<Cookie>>()
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                    val list = store.getOrPut(url.host) { mutableListOf() }
                    for (cookie in cookies) {
                        list.removeAll { it.name == cookie.name }
                        list.add(cookie)
                    }
                }
                override fun loadForRequest(url: HttpUrl): List<Cookie> = store[url.host] ?: emptyList()
                fun getDict(): Map<String, String> {
                    val m = mutableMapOf<String, String>()
                    for (list in store.values) {
                        for (c in list) m[c.name] = c.value
                    }
                    return m
                }
            }

            client = buildClient(sesJar, proxyConfig)
            val firstname = RANDOM_FIRST_NAMES.random()
            val lastname = RANDOM_LAST_NAMES.random()
            val (countryCode, nationalNumber) = CountryLookup.stripCountryCode(fullNumberDigits)
            val cleanFull = fullNumberDigits.replace(Regex("\\D"), "")
            val numberForRequest = nationalNumber.ifEmpty { cleanFull }

            val bdDay = (1..28).random()
            val bdMonth = (1..12).random()
            val bdYear = (1995..2006).random()

            val datrVal = "1h0Ea7pEqy3y_UqqmAAfia5k"
            val lsdVal = "AdRspM2qevNSvyV9eUIGd88kinA"
            val jazoestVal = "25107"

            val formBuilder = FormBody.Builder()
                .add("ccp", "2")
                .add("reg_instance", datrVal)
                .add("submission_request", "true")
                .add("helper", "")
                .add("reg_impression_id", UUID.randomUUID().toString())
                .add("ns", "1")
                .add("zero_header_af_client", "")
                .add("app_id", "103")
                .add("logger_id", UUID.randomUUID().toString())
                .add("waterfall_id", UUID.randomUUID().toString())
                .add("field_names[0]", "firstname")
                .add("firstname", firstname)
                .add("lastname", lastname)
                .add("field_names[1]", "birthday_wrapper")
                .add("birthday_day", bdDay.toString())
                .add("birthday_month", bdMonth.toString())
                .add("birthday_year", bdYear.toString())
                .add("age_step_input", "")
                .add("did_use_age", "false")
                .add("field_names[2]", "reg_email__")
                .add("reg_email__", numberForRequest)
                .add("field_names[3]", "sex")
                .add("sex", "2")
                .add("preferred_pronoun", "")
                .add("custom_gender", "")
                .add("field_names[4]", "reg_passwd__")
                .add("reg_passwd__", password)
                .add("was_shown_name_suggestions", "false")
                .add("did_use_suggested_name", "false")
                .add("use_custom_gender", "false")
                .add("guid", "")
                .add("pre_form_step", "")
                .add("submit", "Sign up")
                .add("fb_dtsg", "NAfzP9YS3-ZyTt1UZjvgf7pBMMeayuoQFLUMigJwoGwWnjBGNhKFyAQ:0:0")
                .add("jazoest", jazoestVal)
                .add("lsd", lsdVal)
                .add("__dyn", "0wzpawlEnwm8_Bg9ppoW5UdE4a2i5U4e0C86u7E39x60zU3ex608ewk9E4W0pKq0FE6S0x81vohw73wGwcq1GwqU2YwbK0oi0zE1jU1soG0hi0Lo6-0Co1kU1UU3jwea")
                .add("__csr", "")
                .add("__hsdp", "")
                .add("__hblp", "")
                .add("__sjsp", "")
                .add("__req", "f")
                .add("__fmt", "1")
                .add("__a", "AY1jhDrLLAZGeHtnRbMUzHJ1jz8uy0AMFdvrkM_KWrJsXZrkjNGfdMaeGt5u5B1Gfb0qmLJErBdSQ-T-TFpCrh2fgDAMBtPiwis")
                .add("__user", "0")

            val req = Request.Builder().url(LIMITED_REG_URL)
                .header("User-Agent", LIMITED_UA)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("sec-ch-ua-platform", "\"Android\"")
                .header("sec-ch-ua", "\"Not-A.Brand\";v=\"99\", \"Android WebView\";v=\"157\", \"Chromium\";v=\"157\"")
                .header("x-response-format", "JSONStream")
                .header("sec-ch-ua-mobile", "?1")
                .header("x-asbd-id", "359341")
                .header("x-fb-entry-nonce", "XJH0Vp11")
                .header("x-fb-lsd", lsdVal)
                .header("x-requested-with", "XMLHttpRequest")
                .header("origin", SecureApiVault.fbLimitedOrigin())
                .header("sec-fetch-site", "same-origin")
                .header("sec-fetch-mode", "cors")
                .header("sec-fetch-dest", "empty")
                .header("referer", LIMITED_REFERER)
                .header("accept-language", "en-US,en;q=0.9")
                .header("priority", "u=1, i")
                .header("Cookie", "datr=$datrVal")
                .post(formBuilder.build())
                .build()

            onSendingRequest?.invoke()
            val res = client.newCall(req).execute()
            val resBody = res.body?.string() ?: ""
            res.body?.close()

            val ck = sesJar.getDict()
            val cUser = ck["c_user"] ?: ""
            val datrOut = ck["datr"] ?: datrVal
            val checkpoint = ck["checkpoint"] ?: ""

            var finalUid = cUser
            if (finalUid.isEmpty() || finalUid == "0") {
                Regex("\"(?:c_user|id|account_id|uid)\"\\s*:\\s*\"?(\\d{8,})\"?").find(resBody)?.let {
                    finalUid = it.groupValues[1]
                }
            }

            result.put("countryCode", countryCode)
            result.put("sentNumber", numberForRequest)
            result.put("fullNumber", cleanFull)

            if (finalUid.isNotEmpty() && finalUid != "0") {
                result.put("ok", true)
                result.put("uid", finalUid)
                result.put("name", "$firstname $lastname")
                result.put("number", cleanFull)
                result.put("cookie", buildCookieString(ck, datrOut, finalUid))
            } else if (checkpoint.isNotEmpty() || resBody.lowercase().contains("checkpoint")) {
                result.put("ok", false)
                result.put("reason", "CHECKPOINT")
            } else {
                val errorMsg = Regex("\"description\"\\s*:\\s*\"([^\"]+)\"").find(resBody)?.groupValues?.get(1)
                    ?: Regex("\"error_summary\"\\s*:\\s*\"([^\"]+)\"").find(resBody)?.groupValues?.get(1)
                    ?: Regex("\"errorDescription\"\\s*:\\s*\"([^\"]+)\"").find(resBody)?.groupValues?.get(1)
                    ?: "FAILED / NO c_user"
                result.put("ok", false)
                result.put("reason", errorMsg)
            }
        } catch (e: Exception) {
            result.put("ok", false)
            result.put("reason", e.localizedMessage ?: "exception")
        } finally {
            try {
                client?.connectionPool?.evictAll()
                client?.dispatcher?.executorService?.shutdown()
            } catch (_: Exception) {
            }
            onProxyDisconnected?.invoke()
        }
        return result
    }

    private fun buildCookieString(ck: Map<String, String>, fallbackDatr: String, fallbackUid: String): String {
        val order = listOf("datr", "sb", "m_pixel_ratio", "wd", "locale", "ldu", "c_user", "xs", "fr", "presence")
        val parts = mutableListOf<String>()
        val used = mutableSetOf<String>()
        val map = ck.toMutableMap()
        if (!map.containsKey("datr") && fallbackDatr.isNotEmpty()) map["datr"] = fallbackDatr
        if ((map["c_user"].isNullOrEmpty() || map["c_user"] == "0") && fallbackUid.isNotEmpty()) {
            map["c_user"] = fallbackUid
        }
        for (k in order) {
            val v = map[k]
            if (!v.isNullOrEmpty()) {
                parts.add("$k=$v")
                used.add(k)
            }
        }
        for ((k, v) in map) {
            if (k !in used && v.isNotEmpty()) parts.add("$k=$v")
        }
        return parts.joinToString("; ")
    }

    fun fetchOtps(context: Context): List<JSONObject> {
        return try {
            val req = Request.Builder().url(SecureVault.endpointOtp(context))
                .addHeader(SecureVault.authHeader(context), SecureVault.apiKey(context))
                .get()
                .build()
            val res = try {
                SecureVault.getStrictApiClient().newCall(req).execute()
            } catch (_: IOException) {
                SecureVault.getStrictApiFallbackClient().newCall(req).execute()
            }
            if (res.code != 200) {
                res.body?.close()
                return emptyList()
            }
            val txt = res.body?.string()?.trim() ?: return emptyList()
            res.body?.close()
            val list = mutableListOf<JSONObject>()
            if (txt.startsWith("[")) {
                val arr = JSONArray(txt)
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(it) }
                return list
            }
            val js = JSONObject(txt)
            when (val data = js.opt("data")) {
                is JSONArray -> for (i in 0 until data.length()) data.optJSONObject(i)?.let { list.add(it) }
                is JSONObject -> {
                    val inner = data.optJSONArray("otps") ?: data.optJSONArray("hits")
                    if (inner != null) {
                        for (i in 0 until inner.length()) inner.optJSONObject(i)?.let { list.add(it) }
                    }
                }
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun otpFingerprint(od: JSONObject, phone: String): String? {
        val explicit = od.optString("otp_id", "")
        if (explicit.isNotEmpty()) return explicit
        val msg = od.optString("message").ifEmpty { od.optString("sms").ifEmpty { od.optString("code") } }
        val sid = od.optString("sid").ifEmpty { od.optString("service") }.ifEmpty { "Facebook" }
        return "$phone|$sid|$msg".hashCode().toString()
    }

    fun extractOtp(msg: String, od: JSONObject?): String {
        if (od != null) {
            val direct = od.optString("otp", "").replace(Regex("\\D"), "")
            if (direct.length in 4..8) return direct
        }
        if (msg.isEmpty()) return ""
        Regex("(?:FB[-\\s:]?|code(?:\\s+is|\\s+est\\s+le)?[:\\s]+)(\\d{4,8})\\b", RegexOption.IGNORE_CASE)
            .find(msg)?.let { return it.groupValues[1] }
        Regex("\\b(\\d{3})[\\s-](\\d{3})\\b").find(msg)?.let { return it.groupValues[1] + it.groupValues[2] }
        Regex("\\b(\\d{4,8})\\b").find(msg)?.let { return it.groupValues[1] }
        return ""
    }
}
