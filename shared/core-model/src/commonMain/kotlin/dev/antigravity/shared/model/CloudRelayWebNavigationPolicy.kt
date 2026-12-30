package dev.antigravity.shared.model

/**
 * Cross-platform navigation policy for Cloud Relay sign-in and silent cookie-renewal WebViews.
 *
 * Security posture (zero external-app jump):
 * - Unconditionally blocks ALL non-web URL schemes (`antigravity://`, `intent://`, `market://`,
 *   `itms-apps://`, `tel:`, `mailto:`, etc.) across both main frame and subframes so no page or
 *   redirect can launch an installed external app.
 * - Unconditionally blocks App Store / Play Store redirects.
 * - Keeps all `http`/`https` navigations strictly inside the embedded WebView (Android `WebView`
 *   never launches external App Links when `shouldOverrideUrlLoading` returns `false`).
 * - For Android `intent://` handoffs, only unwraps `S.browser_fallback_url` when it points to an
 *   Antigravity relay or Google auth HTTPS host; all other `intent://` URIs are blocked outright
 *   to prevent open-redirect abuse.
 */
public object CloudRelayWebNavigationPolicy {

    public sealed interface Decision {
        /** Let the embedded WebView load the URL in-place without handing off to an external app. */
        public data object Allow : Decision

        /** Block navigation completely (custom schemes, app-store redirects, external app handoffs). */
        public data object Block : Decision

        /**
         * Block an Android `intent://` handoff and instead load its validated Antigravity/Google
         * `browser_fallback_url` inside the embedded WebView.
         */
        public data class LoadFallbackUrl(public val url: String) : Decision
    }

    public enum class EmbedNavigationDecision {
        /** Allow loading the initial sandboxed document or virtual same-origin anchor inside the WebView. */
        ALLOW_IN_WEBVIEW,

        /** Consume in-WebView navigation and hand the explicit user-clicked link to the system browser/mailer. */
        OPEN_EXTERNALLY,

        /** Block silently (unsolicited JS/meta/form redirects, custom schemes, or non-user external jumps). */
        BLOCK,
    }

    /**
     * Returns `true` when [rawUrl] is an HTTP(S) URL on a trusted Antigravity relay or loopback
     * host authorized to invoke the native Cloud Relay API-key JS bridge.
     */
    public fun isTrustedRelayBridgeUrl(rawUrl: String?): Boolean {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        val parsed = SimpleUriParts.parse(trimmed) ?: return false
        val scheme = parsed.scheme.lowercase()
        if (scheme != "https" && scheme != "http") return false
        val host = parsed.host.lowercase()
        return RemoteHostInstance.isAntigravityRelayHost(host) || RemoteHostInstance.isLoopbackHost(host)
    }

    /**
     * Returns `true` when [rawHost] belongs to a Google/Antigravity domain that may carry live
     * authenticated Cloud Relay cookies in Android's process-wide `CookieManager`.
     */
    public fun isSensitiveAuthCookieHost(rawHost: String): Boolean {
        val host = rawHost.trim().lowercase()
        if (host.isEmpty() || RemoteHostInstance.isLoopbackHost(host)) return false
        if (RemoteHostInstance.isAntigravityRelayHost(host)) return true
        return host == "google.com" ||
            host.endsWith(".google.com") ||
            host == "youtube.com" ||
            host.endsWith(".youtube.com") ||
            host == "googleusercontent.com" ||
            host.endsWith(".googleusercontent.com")
    }

    /**
     * Returns `true` when a sandboxed inline HTML widget / artifact preview subresource request
     * targets a sensitive auth-cookie domain not explicitly authorized by [allowedRemoteUrl].
     */
    public fun shouldBlockSandboxedSubresource(requestUrl: String?, allowedRemoteUrl: String?): Boolean {
        val trimmed = requestUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        val parsed = SimpleUriParts.parse(trimmed) ?: return false
        val scheme = parsed.scheme.lowercase()
        if (scheme != "http" && scheme != "https") return false
        val host = parsed.host.lowercase()
        if (!isSensitiveAuthCookieHost(host)) return false
        val allowedHost = allowedRemoteUrl?.trim()?.let { SimpleUriParts.parse(it)?.host?.lowercase() }
        return allowedHost == null || allowedHost != host
    }

    /**
     * Strict navigation policy for untrusted/AI-generated HTML widgets (`<agent-embed>`) and
     * rich artifact previews (cross-platform parity with iOS `CloudRelaySignInUXPolicy`):
     * - Allows initial virtual origin (`https://antigravity.local/...` via exact host match),
     *   `about:blank`/`about:srcdoc`, and explicit caller-provided [allowedRemoteUrl] (non-tap).
     * - Opens externally ONLY on an explicit main-frame user tap (`isUserLinkTap == true`) with
     *   `http`, `https`, or `mailto`.
     * - Silently blocks unsolicited JS/meta/form redirects and all custom URL schemes.
     */
    public fun decideSandboxedEmbedNavigation(
        rawUrl: String?,
        isMainFrame: Boolean,
        isUserLinkTap: Boolean,
        allowedRemoteUrl: String?,
    ): EmbedNavigationDecision {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return EmbedNavigationDecision.BLOCK

        val lower = trimmed.lowercase()
        if (lower == "about:blank" || lower == "about:srcdoc") {
            return EmbedNavigationDecision.ALLOW_IN_WEBVIEW
        }
        val colonIdx = trimmed.indexOf(':')
        if (colonIdx <= 0) return EmbedNavigationDecision.BLOCK
        val scheme = trimmed.substring(0, colonIdx).lowercase()

        if (!isMainFrame) {
            if (scheme == "data" || scheme == "blob") {
                return EmbedNavigationDecision.ALLOW_IN_WEBVIEW
            }
            if (EmbedSubresourceProxyPolicy.isVirtualPreviewOriginUrl(trimmed)) {
                return EmbedNavigationDecision.ALLOW_IN_WEBVIEW
            }
            if (scheme == "https") {
                val host = SimpleUriParts.parse(trimmed)?.host?.lowercase()
                if (host == "antigravity.local") {
                    return EmbedNavigationDecision.ALLOW_IN_WEBVIEW
                }
            }
            return EmbedNavigationDecision.BLOCK
        }

        if (EmbedSubresourceProxyPolicy.isVirtualPreviewOriginUrl(trimmed)) {
            return EmbedNavigationDecision.ALLOW_IN_WEBVIEW
        }

        if (scheme == "https") {
            val host = SimpleUriParts.parse(trimmed)?.host?.lowercase()
            if (host == "antigravity.local") {
                return EmbedNavigationDecision.ALLOW_IN_WEBVIEW
            }
        }

        if (!isUserLinkTap &&
            (scheme == "http" || scheme == "https") &&
            !allowedRemoteUrl.isNullOrBlank() &&
            trimmed == allowedRemoteUrl.trim()
        ) {
            return EmbedNavigationDecision.ALLOW_IN_WEBVIEW
        }

        if (isUserLinkTap && (scheme == "https" || scheme == "http" || scheme == "mailto")) {
            return EmbedNavigationDecision.OPEN_EXTERNALLY
        }

        return EmbedNavigationDecision.BLOCK
    }

    /**
     * Evaluates a WebView navigation request and returns whether to allow it in-place, block it, or
     * redirect an Android `intent://` URI to its validated Antigravity/Google `browser_fallback_url`.
     */
    public fun decide(rawUrl: String?, isMainFrame: Boolean): Decision {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return Decision.Allow

        val colonIndex = trimmed.indexOf(':')
        if (colonIndex <= 0) return Decision.Allow
        val scheme = trimmed.substring(0, colonIndex).lowercase()

        when (scheme) {
            "http", "https" -> {
                val parsed = SimpleUriParts.parse(trimmed) ?: return Decision.Allow
                val host = parsed.host.lowercase()
                val path = if (parsed.pathSegments.isEmpty()) "" else "/" + parsed.pathSegments.joinToString("/")
                if (isBlockedExternalStoreDestination(host = host, path = path)) {
                    return Decision.Block
                }
                return Decision.Allow
            }

            "about" -> {
                val lower = trimmed.lowercase()
                return if (lower == "about:blank" || lower == "about:srcdoc") {
                    Decision.Allow
                } else {
                    Decision.Block
                }
            }

            "data", "blob" -> {
                return if (isMainFrame) Decision.Block else Decision.Allow
            }

            "intent" -> {
                if (isMainFrame) {
                    val fallback = extractSafeIntentBrowserFallbackUrl(trimmed)
                    if (fallback != null) {
                        return Decision.LoadFallbackUrl(fallback)
                    }
                }
                return Decision.Block
            }

            else -> {
                // Unconditionally block ALL custom app schemes (`antigravity://`, `googleantigravity://`,
                // `com.google.antigravity://`, `market://`, `itms-apps://`, `tel:`, `mailto:`, etc.)
                // across both main frame and subframes.
                return Decision.Block
            }
        }
    }

    /**
     * Returns `true` when [host] + [path] targets an external app store listing (App Store / Play Store)
     * that would break the embedded Google Sign-In flow.
     */
    public fun isBlockedExternalStoreDestination(host: String, path: String): Boolean {
        val lowerHost = host.trim().lowercase()
        val lowerPath = path.trim().lowercase()
        if (lowerHost == "apps.apple.com" ||
            lowerHost == "itunes.apple.com" ||
            lowerHost == "appsto.re" ||
            lowerHost == "market.android.com"
        ) {
            return true
        }
        if (lowerHost == "play.google.com" && (lowerPath == "/store" || lowerPath.startsWith("/store/"))) {
            return true
        }
        return false
    }

    /**
     * Extracts and validates an HTTPS `S.browser_fallback_url` parameter from an Android `intent://`
     * URI, returning `null` unless the fallback stays on an Antigravity relay or Google auth host.
     */
    public fun extractSafeIntentBrowserFallbackUrl(intentUri: String): String? {
        val marker = "#Intent;"
        val markerIdx = intentUri.indexOf(marker)
        if (markerIdx < 0) return null
        val fragment = intentUri.substring(markerIdx + marker.length)
        for (segment in fragment.split(';')) {
            if (segment.startsWith("S.browser_fallback_url=")) {
                val encoded = segment.removePrefix("S.browser_fallback_url=").trim()
                if (encoded.isEmpty()) return null
                val decoded = percentDecodeUtf8(encoded).trim()
                val parsed = SimpleUriParts.parse(decoded) ?: return null
                val scheme = parsed.scheme.lowercase()
                val host = parsed.host.lowercase()
                val path = if (parsed.pathSegments.isEmpty()) "" else "/" + parsed.pathSegments.joinToString("/")
                val isLoopbackHttp = scheme == "http" && RemoteHostInstance.isLoopbackHost(host)
                if (scheme != "https" && !isLoopbackHttp) return null
                if (isBlockedExternalStoreDestination(host, path)) return null
                if (!isTrustedFallbackHost(host)) return null
                return decoded
            }
        }
        return null
    }

    private fun isTrustedFallbackHost(host: String): Boolean {
        if (RemoteHostInstance.isLoopbackHost(host) || RemoteHostInstance.isAntigravityRelayHost(host)) {
            return true
        }
        return host == "accounts.google.com" ||
            host.endsWith(".accounts.google.com") ||
            host == "myaccount.google.com"
    }

    private fun percentDecodeUtf8(input: String): String {
        val bytes = ByteArray(input.length)
        var outLen = 0
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '%' && i + 2 < input.length) {
                val hi = hexDigit(input[i + 1])
                val lo = hexDigit(input[i + 2])
                if (hi >= 0 && lo >= 0) {
                    bytes[outLen++] = ((hi shl 4) or lo).toByte()
                    i += 3
                    continue
                }
            }
            if (ch.code < 0x80) {
                bytes[outLen++] = ch.code.toByte()
            } else {
                val utf8 = ch.toString().encodeToByteArray()
                val expanded = ByteArray(outLen + utf8.size + (input.length - i))
                bytes.copyInto(expanded, 0, 0, outLen)
                utf8.copyInto(expanded, outLen)
                return expanded.copyOf(outLen + utf8.size).decodeToString() +
                    percentDecodeUtf8(input.substring(i + 1))
            }
            i += 1
        }
        return bytes.copyOf(outLen).decodeToString()
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }
}
