package dev.antigravity.shared.protocol

import io.ktor.client.HttpClient

/**
 * TLS certificate pinning & local self-signed TOFU configuration shared by
 * Ktor OkHttp (Android/JVM) and Ktor Darwin (iOS).
 */
public data class TlsEngineConfig(
    public val pinnedFingerprintSha256: String? = null,
    public val allowLocalSelfSignedTofu: Boolean = true,
    public val bypassProxyForLocalHosts: Boolean = true,
    public val requestTimeoutMs: Long = 20_000L,
    public val connectTimeoutMs: Long = 8_000L,
    public val isStreaming: Boolean = false,
) {
    public val normalizedPinnedHex: String?
        get() = pinnedFingerprintSha256
            ?.replace("SHA256:", "", ignoreCase = true)
            ?.replace(":", "")
            ?.trim()
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() }
}

/**
 * Shared private LAN / loopback / Tailscale host classifier used by both OkHttp and Darwin TLS handlers.
 */
public object LocalHostClassifier {
    public fun isPrivateOrTailscaleHost(rawHost: String): Boolean {
        val host = rawHost.trim().lowercase()
        return host == "localhost" ||
            host == "127.0.0.1" ||
            host == "::1" ||
            host == "[::1]" ||
            host.endsWith(".local") ||
            host.endsWith(".ts.net") ||
            host.startsWith("192.168.") ||
            host.startsWith("10.") ||
            host.startsWith("100.") ||
            host.startsWith("172.")
    }

    public fun matchesSha256Pin(actualHex: String, expectedHex: String): Boolean {
        val a = actualHex.lowercase()
        val e = expectedHex.lowercase()
        return a.startsWith(e) || e.startsWith(a)
    }
}

public object PlatformRelayUserAgentRegistry {
    @kotlin.concurrent.Volatile
    public var overrideUserAgent: String? = null

    public fun effectiveUserAgent(defaultUserAgent: String): String =
        overrideUserAgent?.trim()?.takeIf { it.isNotEmpty() } ?: defaultUserAgent
}

public expect fun currentTimeMillis(): Long

public expect fun platformTransportEngineName(): String

/**
 * Returns `true` ONLY when [error] is strictly confirmed to have failed BEFORE a TCP connection
 * was established (DNS failure or TCP connect refusal / unreachable route — 0 bytes of the HTTP
 * request body ever left the device). Strictly returns `false` for post-send / ambiguous failures
 * such as socket read timeouts, connection-reset-after-send, EOF, or HTTP 5xx responses.
 */
public expect fun isPreConnectTransportError(error: Throwable): Boolean

/**
 * Returns the Apple `NSURLErrorDomain` integer error code when [error] (or one of its causes)
 * originated from Ktor's Darwin URLSession engine, or `null` on non-Darwin targets / other errors.
 */
public expect fun platformUrlErrorCode(error: Throwable): Long?

internal expect fun logProtocolDiagnostic(message: String)

internal class ManagedPlatformHttpClient(
    public val client: HttpClient,
    private val onEvictIdleConnections: (() -> Unit)? = null,
    /** True when the engine itself fails a connection that stops answering. */
    public val detectsSilentConnections: Boolean = false,
) {
    public val canEvictInPlace: Boolean
        get() = onEvictIdleConnections != null

    public fun evictIdleConnections() {
        onEvictIdleConnections?.invoke()
    }
}

internal expect fun createManagedPlatformHttpClient(
    endpointHost: String,
    config: TlsEngineConfig,
    comparison: RelayStopwatch? = null,
): ManagedPlatformHttpClient

internal fun createPlatformHttpClient(
    endpointHost: String,
    config: TlsEngineConfig,
): HttpClient = createManagedPlatformHttpClient(endpointHost, config).client
