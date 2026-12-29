package dev.antigravity.shared.protocol

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.Protocol
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import javax.net.ssl.SSLException
import okhttp3.ConnectionPool
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.Dns
import okio.ByteString.Companion.toByteString
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NoRouteToHostException
import java.net.Proxy
import java.net.UnknownHostException
import java.nio.channels.UnresolvedAddressException
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

public actual fun currentTimeMillis(): Long = System.currentTimeMillis()

public actual fun platformTransportEngineName(): String = "KMP-OkHttp"

public actual fun isPreConnectTransportError(error: Throwable): Boolean {
    var cursor: Throwable? = error
    var depth = 0
    while (cursor != null && depth < 6) {
        if (cursor is UnknownHostException ||
            cursor is ConnectException ||
            cursor is NoRouteToHostException ||
            cursor is UnresolvedAddressException
        ) {
            return true
        }
        cursor = cursor.cause
        depth += 1
    }
    return false
}

public actual fun platformUrlErrorCode(error: Throwable): Long? = null

internal actual fun relayTransportFailure(error: Throwable): String {
    for (cause in generateSequence(error) { it.cause }.take(6)) {
        when (cause) {
            is UnknownHostException, is UnresolvedAddressException -> return "dns"
            is SSLException -> return "tls"
            is ConnectException, is NoRouteToHostException -> return "connect"
            is SocketTimeoutException -> return "socket-timeout"
            is java.net.SocketException -> return "socket"
            is java.io.EOFException -> return "eof"
        }
    }
    return "transport"
}

/** Installed only on an isolated, single-request OkHttp pool. */
private class ComparisonListener(private val watch: RelayStopwatch) : EventListener() {
    private var dnsStart = 0L
    private var connectStart = 0L
    private var tlsStart = 0L
    private var metrics = RelayConnectionTiming()

    override fun requestBodyEnd(call: Call, byteCount: Long) { watch.sent() }
    override fun dnsStart(call: Call, domainName: String) { dnsStart = watch.elapsed() }
    override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) {
        metrics = metrics.copy(dnsMs = watch.elapsed() - dnsStart)
        watch.connection = metrics
    }
    override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
        connectStart = watch.elapsed()
        metrics = metrics.copy(reused = false, connectMs = null, tlsMs = null)
        watch.connection = metrics
    }
    override fun secureConnectStart(call: Call) { tlsStart = watch.elapsed() }
    override fun secureConnectEnd(call: Call, handshake: Handshake?) {
        metrics = metrics.copy(tlsMs = watch.elapsed() - tlsStart)
        watch.connection = metrics
    }
    override fun connectEnd(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?) {
        metrics = metrics.copy(connectMs = watch.elapsed() - connectStart)
        watch.connection = metrics
    }
}

internal actual fun logProtocolDiagnostic(message: String) {
    println("[CloudRelay] $message")
}

internal actual fun createManagedPlatformHttpClient(
    endpointHost: String,
    config: TlsEngineConfig,
    comparison: RelayStopwatch?,
): ManagedPlatformHttpClient {
    val pinnedHex = config.normalizedPinnedHex
    val isLocalHost = LocalHostClassifier.isPrivateOrTailscaleHost(endpointHost)
    val pool = ConnectionPool(5, 5, TimeUnit.MINUTES)
    val fallbackDns = VpnSafeFallbackDns()

    val client = HttpClient(OkHttp) {
        expectSuccess = false
        if (comparison != null) followRedirects = false
        engine {
            config {
                if (comparison != null) eventListener(ComparisonListener(comparison))
                connectionPool(pool)
                dns(fallbackDns)
                dispatcher(
                    Dispatcher().apply {
                        maxRequests = 64
                        maxRequestsPerHost = 16
                    }
                )
                cookieJar(CookieJar.NO_COOKIES)
                // Disable OkHttp silent connection-failure retries so mutating writes are never
                // replayed underneath the single-owner domain retry layer.
                retryOnConnectionFailure(false)
                connectTimeout(config.connectTimeoutMs, TimeUnit.MILLISECONDS)
                // Keep HTTP/2 sockets alive across aggressive 5G/5GA CG-NAT timers and detect silent dead flows.
                pingInterval(30_000L, TimeUnit.MILLISECONDS)
                if (config.isStreaming) {
                    // Long-lived server push streams must not self-abort on idle read or fixed call duration.
                    readTimeout(0L, TimeUnit.MILLISECONDS)
                    writeTimeout(maxOf(95_000L, config.requestTimeoutMs), TimeUnit.MILLISECONDS)
                    callTimeout(0L, TimeUnit.MILLISECONDS)
                } else {
                    // Allow up to 65s cold Direct Cloud GetConversation hydrations, 45s StartCascade, & 60s photo uploads;
                    // individual RPCs enforce exact tighter deadlines via withSafeTimeoutOrNull.
                    readTimeout(maxOf(95_000L, config.requestTimeoutMs), TimeUnit.MILLISECONDS)
                    writeTimeout(maxOf(95_000L, config.requestTimeoutMs), TimeUnit.MILLISECONDS)
                    callTimeout(maxOf(180_000L, config.requestTimeoutMs * 3), TimeUnit.MILLISECONDS)
                }
                if (config.bypassProxyForLocalHosts && isLocalHost) {
                    proxy(Proxy.NO_PROXY)
                }

                if (pinnedHex != null || (config.allowLocalSelfSignedTofu && isLocalHost)) {
                    val defaultTm = defaultSystemTrustManager()
                    val customTm = AntigravityX509TrustManager(
                        delegate = defaultTm,
                        pinnedHex = pinnedHex,
                        allowLocalTofu = config.allowLocalSelfSignedTofu && isLocalHost,
                    )
                    val sslContext = SSLContext.getInstance("TLS").apply {
                        init(null, arrayOf(customTm), SecureRandom())
                    }
                    sslSocketFactory(sslContext.socketFactory, customTm)
                    hostnameVerifier(
                        HostnameVerifier { hostname, session ->
                            if (pinnedHex != null ||
                                (config.allowLocalSelfSignedTofu && LocalHostClassifier.isPrivateOrTailscaleHost(hostname))
                            ) {
                                true
                            } else {
                                okhttp3.internal.tls.OkHostnameVerifier.verify(hostname, session)
                            }
                        }
                    )
                }
            }
        }
    }
    return ManagedPlatformHttpClient(
        client = client,
        onEvictIdleConnections = {
            pool.evictAll()
            fallbackDns.clearCache()
        },
        detectsSilentConnections = true,
    )
}

/**
 * VPN-safe OkHttp [Dns] wrapper:
 * 1. Always queries [delegate] (`Dns.SYSTEM`) first so VPN domain rules & FakeIP routing stay intact.
 * 2. Orders IPv4 ahead of IPv6 (without dropping IPv6) to avoid broken IPv6 blackholes on flaky VPN/cellular links.
 * 3. Keeps a short-TTL (60s) stale-on-error fallback cache for non-FakeIP (`!198.18.0.0/15`) answers only,
 *    and purges immediately on [clearCache] (invoked whenever the connection pool resets on VPN/network switches).
 */
internal class VpnSafeFallbackDns(
    private val delegate: Dns = Dns.SYSTEM,
    private val fallbackTtlMs: Long = DEFAULT_FALLBACK_TTL_MS,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) : Dns {
    private data class CacheEntry(
        val addresses: List<InetAddress>,
        val resolvedAtMs: Long,
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    override fun lookup(hostname: String): List<InetAddress> {
        val key = hostname.trim().lowercase()
        return try {
            val resolved = orderIpv4First(delegate.lookup(hostname))
            if (resolved.isNotEmpty() && resolved.none(::isFakeIpAddress)) {
                if (cache.size >= maxEntries && !cache.containsKey(key)) {
                    cache.clear()
                }
                cache[key] = CacheEntry(
                    addresses = resolved,
                    resolvedAtMs = clockMs(),
                )
            } else {
                // Never retain a pre-VPN real IP if the hostname now resolves to a FakeIP range.
                cache.remove(key)
            }
            resolved
        } catch (err: UnknownHostException) {
            val cached = cache[key]
            if (cached != null) {
                val ageMs = clockMs() - cached.resolvedAtMs
                if (ageMs in 0..fallbackTtlMs) {
                    return cached.addresses
                }
                cache.remove(key)
            }
            throw err
        }
    }

    fun clearCache() {
        cache.clear()
    }

    internal fun cachedHostCount(): Int = cache.size

    internal companion object {
        internal const val DEFAULT_FALLBACK_TTL_MS: Long = 60_000L
        internal const val DEFAULT_MAX_ENTRIES: Int = 64

        internal fun orderIpv4First(addresses: List<InetAddress>): List<InetAddress> {
            if (addresses.size <= 1) return addresses
            val ipv4 = addresses.filterIsInstance<Inet4Address>()
            if (ipv4.isEmpty() || ipv4.size == addresses.size) return addresses
            val others = addresses.filterNot { it is Inet4Address }
            return ipv4 + others
        }

        internal fun isFakeIpAddress(address: InetAddress): Boolean {
            val ipv4 = address as? Inet4Address ?: return false
            val raw = ipv4.address
            if (raw.size != 4) return false
            val b0 = raw[0].toInt() and 0xFF
            val b1 = raw[1].toInt() and 0xFF
            // RFC 2544 benchmark range (198.18.0.0/15), widely used as FakeIP by Clash/Surge/Shadowrocket/Sing-box.
            return b0 == 198 && (b1 == 18 || b1 == 19)
        }
    }
}

private fun defaultSystemTrustManager(): X509TrustManager {
    val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
    tmf.init(null as KeyStore?)
    return tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
}

private class AntigravityX509TrustManager(
    private val delegate: X509TrustManager,
    private val pinnedHex: String?,
    private val allowLocalTofu: Boolean,
) : X509TrustManager {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        delegate.checkClientTrusted(chain, authType)
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull()
        if (pinnedHex != null) {
            if (leaf == null) throw CertificateException("Missing server certificate for SHA-256 pin verification")
            val actualHex = leaf.encoded.toByteString().sha256().hex()
            if (!LocalHostClassifier.matchesSha256Pin(actualHex, pinnedHex)) {
                throw CertificateException("TLS SHA-256 pin mismatch: actual=$actualHex expected=$pinnedHex")
            }
            return
        }
        if (allowLocalTofu) {
            return
        }
        delegate.checkServerTrusted(chain, authType)
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers
}
