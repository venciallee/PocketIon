@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.antigravity.shared.protocol

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.engine.darwin.DarwinHttpRequestException
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import okio.ByteString.Companion.toByteString
import platform.CoreFoundation.CFArrayGetCount
import platform.CoreFoundation.CFArrayGetValueAtIndex
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFRelease
import platform.Foundation.NSDate
import platform.Foundation.NSURLAuthenticationMethodServerTrust
import platform.Foundation.NSURLCredential
import platform.Foundation.NSURLErrorCannotConnectToHost
import platform.Foundation.NSURLErrorCannotFindHost
import platform.Foundation.NSURLErrorDNSLookupFailed
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLSessionAuthChallengeCancelAuthenticationChallenge
import platform.Foundation.NSURLSessionAuthChallengePerformDefaultHandling
import platform.Foundation.NSURLSessionAuthChallengeUseCredential
import platform.Foundation.credentialForTrust
import platform.Foundation.serverTrust
import platform.Foundation.setHTTPShouldHandleCookies
import platform.Foundation.timeIntervalSince1970
import platform.Security.SecCertificateCopyData
import platform.Security.SecCertificateRef
import platform.Security.SecTrustCopyCertificateChain

public actual fun currentTimeMillis(): Long =
    (NSDate().timeIntervalSince1970 * 1000.0).toLong()

public actual fun platformTransportEngineName(): String = "KMP-Darwin"

public actual fun isPreConnectTransportError(error: Throwable): Boolean {
    var cursor: Throwable? = error
    var depth = 0
    while (cursor != null && depth < 6) {
        if (cursor is DarwinHttpRequestException) {
            val nsErr = cursor.origin
            if (nsErr.domain == NSURLErrorDomain) {
                val code = nsErr.code
                if (code == NSURLErrorCannotFindHost ||
                    code == NSURLErrorDNSLookupFailed ||
                    code == NSURLErrorCannotConnectToHost
                ) {
                    return true
                }
            }
        }
        cursor = cursor.cause
        depth += 1
    }
    return false
}

internal actual fun logProtocolDiagnostic(message: String) {
    // Use pure Kotlin/Native stdout println (captured directly in Xcode Console) instead of
    // C-variadic NSLog("%@", ...), which marshals Kotlin String varargs as `const char *`
    // rather than `NSString *` and triggers EXC_BAD_ACCESS / SIGSEGV on iOS.
    println("[CloudRelay] $message")
}

internal actual fun createManagedPlatformHttpClient(
    endpointHost: String,
    config: TlsEngineConfig,
): ManagedPlatformHttpClient {
    val pinnedHex = config.normalizedPinnedHex
    val isLocalHost = LocalHostClassifier.isPrivateOrTailscaleHost(endpointHost)

    val client = HttpClient(Darwin) {
        expectSuccess = false
        engine {
            configureSession {
                if (config.isStreaming) {
                    // Long-lived server push streams (JetboxSubscribeToSummaries / StreamAgentStateUpdates):
                    // avoid spurious 60-120s idle aborts while bounding silent half-open VPN NAT zombies to
                    // 180s (instead of 600s) and staying bounded to 1h max lifetime.
                    timeoutIntervalForRequest = maxOf(180.0, config.requestTimeoutMs / 1000.0)
                    timeoutIntervalForResource = maxOf(3600.0, (config.requestTimeoutMs * 3) / 1000.0)
                } else {
                    // Allow up to 65s cold Direct Cloud GetConversation hydrations, 45s StartCascade, & 60s photo uploads;
                    // individual RPCs enforce exact tighter deadlines via withSafeTimeoutOrNull.
                    timeoutIntervalForRequest = maxOf(95.0, config.requestTimeoutMs / 1000.0)
                    timeoutIntervalForResource = maxOf(180.0, (config.requestTimeoutMs * 3) / 1000.0)
                }
                HTTPMaximumConnectionsPerHost = 12L
                HTTPShouldSetCookies = false
                HTTPCookieStorage = null
                URLCache = null
                // Fail fast on dead VPN routes instead of silently suspending requests until connectivity callbacks.
                waitsForConnectivity = false
                if (config.bypassProxyForLocalHosts && isLocalHost) {
                    connectionProxyDictionary = emptyMap<Any?, Any>()
                }
            }
            configureRequest {
                setHTTPShouldHandleCookies(false)
                setCachePolicy(NSURLRequestReloadIgnoringLocalCacheData)
                setAssumesHTTP3Capable(false)
            }
            handleChallenge { _, _, challenge, completionHandler ->
                val space = challenge.protectionSpace
                if (space.authenticationMethod != NSURLAuthenticationMethodServerTrust) {
                    completionHandler(NSURLSessionAuthChallengePerformDefaultHandling, null)
                    return@handleChallenge
                }
                val serverTrust = space.serverTrust
                if (serverTrust == null) {
                    completionHandler(NSURLSessionAuthChallengePerformDefaultHandling, null)
                    return@handleChallenge
                }

                if (pinnedHex != null) {
                    val actualHex = extractLeafCertSha256Hex(serverTrust)
                    if (actualHex != null && LocalHostClassifier.matchesSha256Pin(actualHex, pinnedHex)) {
                        completionHandler(
                            NSURLSessionAuthChallengeUseCredential,
                            NSURLCredential.credentialForTrust(serverTrust),
                        )
                    } else {
                        completionHandler(NSURLSessionAuthChallengeCancelAuthenticationChallenge, null)
                    }
                    return@handleChallenge
                }

                val challengeHost = space.host
                if (config.allowLocalSelfSignedTofu && LocalHostClassifier.isPrivateOrTailscaleHost(challengeHost)) {
                    completionHandler(
                        NSURLSessionAuthChallengeUseCredential,
                        NSURLCredential.credentialForTrust(serverTrust),
                    )
                    return@handleChallenge
                }

                completionHandler(NSURLSessionAuthChallengePerformDefaultHandling, null)
            }
        }
    }
    return ManagedPlatformHttpClient(
        client = client,
        onEvictIdleConnections = null,
    )
}

private fun extractLeafCertSha256Hex(serverTrust: platform.Security.SecTrustRef): String? {
    val chain = SecTrustCopyCertificateChain(serverTrust) ?: return null
    return try {
        if (CFArrayGetCount(chain) <= 0L) return null
        val certPtr = CFArrayGetValueAtIndex(chain, 0L) ?: return null
        val certRef: SecCertificateRef = certPtr.reinterpret()
        val cfData = SecCertificateCopyData(certRef) ?: return null
        try {
            val length = CFDataGetLength(cfData).toInt()
            val ptr = CFDataGetBytePtr(cfData) ?: return null
            if (length <= 0) return null
            val bytes = ptr.readBytes(length)
            bytes.toByteString().sha256().hex()
        } finally {
            CFRelease(cfData)
        }
    } finally {
        CFRelease(chain)
    }
}
