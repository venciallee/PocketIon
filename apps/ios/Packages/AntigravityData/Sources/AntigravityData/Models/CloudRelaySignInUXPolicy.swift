import Foundation

/// Immutable snapshot of a WebView navigation `NSError` so localized banners can re-render
/// cleanly if the in-app `AppLanguage` changes while an error banner is visible.
public struct CloudRelaySignInErrorSnapshot: Sendable, Equatable {
    public let domain: String
    public let code: Int
    public let rawDescription: String

    public init(domain: String, code: Int, rawDescription: String) {
        self.domain = domain
        self.code = code
        self.rawDescription = rawDescription
    }
}

/// Pure Swift 6 UX, localization, and auto-retry policy for `CloudRelaySignInSheet`.
///
/// Kept free of `UIKit` / `WebKit` imports so it compiles cleanly across all targets and
/// deterministic `AntigravityDataTests` unit tests.
public enum CloudRelaySignInUXPolicy {
    public static let maxAutoRetriesPerFailure: Int = 3
    public static let minAutoRetryIntervalSeconds: TimeInterval = 1.5
    public static let autoRetrySettleDelayNanoseconds: UInt64 = 350_000_000

    /// Bounded provisional-navigation timeout so blackholed/unreachable VPN routes surface an
    /// actionable localized Retry banner instead of hanging on a blank WebView for 60 seconds.
    public static let navigationRequestTimeoutSeconds: TimeInterval = 15.0
    public static let navigationStallTimeoutNanoseconds: UInt64 = 15_000_000_000

    /// WebView capture grace deadlines tuned for high-latency mobile VPNs (~2.5-3.5s RTT) and the
    /// ~2.1MB (~11MB raw) boq-jetski bootstrap bundle while still completing immediately the instant
    /// `apiServiceVerified` (HTTP 2xx) is observed.
    public static let apiKeyVerifyGraceNanoseconds: UInt64 = 2_000_000_000
    public static let domKeyVerifyGraceNanoseconds: UInt64 = 3_800_000_000
    public static let postLoadGraceNanoseconds: UInt64 = 5_500_000_000
    public static let loadingCeilingNanoseconds: UInt64 = 12_000_000_000

    /// Bounded DOM / JS key re-inspection retry cadence while waiting inside a grace window.
    public static let keyInspectRetryIntervalNanoseconds: UInt64 = 900_000_000
    public static let maxKeyInspectRetries: Int = 3

    /// Shows a one-tap direct "Retry" action on the Welcome error card when a Cloud Relay QR/login
    /// handshake failed with a transient error (e.g. 504 timeout / network blip) while Google cookies
    /// are still valid, avoiding an unnecessary re-scan or interactive re-sign-in.
    public static func shouldShowDirectRetryOnWelcome(
        hasLastScannedRelayURL: Bool,
        isSessionExpired: Bool,
        errorText: String?
    ) -> Bool {
        guard hasLastScannedRelayURL, !isSessionExpired else { return false }
        let trimmed = errorText?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return !trimmed.isEmpty
    }

    /// Returns `true` when a direct cookie-reused Cloud Relay connection attempt failed because the
    /// session expired (`401/403`) or the Relay API key could not be verified (`400/403 API_KEY_INVALID`),
    /// so Welcome / Pairing should automatically open the interactive Sign-In sheet (which uses the
    /// cached WebView session to capture a fresh verified `X-Goog-Api-Key`) instead of trapping Retry.
    public static func shouldAutoPresentSignInAfterDirectRetryFailure(
        statusText: String,
        errorText: String?
    ) -> Bool {
        if statusText.contains("Expired") {
            return true
        }
        guard let rawError = errorText, !rawError.isEmpty else {
            return false
        }
        let lower = rawError.lowercased()
        if lower.contains("unauthorized") {
            return true
        }
        return SAPISIDHashGenerator.isInvalidApiKeyError(statusCode: 400, responseBody: rawError)
    }

    /// Benign navigation interruption codes emitted during OAuth redirects that should never
    /// surface a failure banner.
    public static func shouldIgnoreNavigationError(domain: String, code: Int) -> Bool {
        if code == NSURLErrorCancelled {
            return true
        }
        if domain == "WebKitErrorDomain" && (code == 102 || code == 204) {
            return true
        }
        return false
    }

    /// Formats WebKit / `NSURLErrorDomain` navigation failures into actionable bilingual guidance.
    public static func localizedLoadErrorMessage(
        error: CloudRelaySignInErrorSnapshot,
        language: AppLanguage
    ) -> String {
        localizedLoadErrorMessage(
            domain: error.domain,
            code: error.code,
            rawDescription: error.rawDescription,
            language: language
        )
    }

    public static func localizedLoadErrorMessage(
        domain: String,
        code: Int,
        rawDescription: String,
        language: AppLanguage
    ) -> String {
        switch code {
        case NSURLErrorNotConnectedToInternet,
             NSURLErrorDataNotAllowed,
             NSURLErrorInternationalRoamingOff,
             NSURLErrorCallIsActive:
            return language.t(
                "Network unavailable (\(code)). Check Wireless Data permission for PocketIon in iOS Settings and your VPN/proxy connection.",
                "当前无法联网（\(code)）。请检查系统设置中 PocketIon 的「无线数据」联网权限及 VPN / 代理连接。"
            )

        case NSURLErrorTimedOut,
             NSURLErrorCannotFindHost,
             NSURLErrorCannotConnectToHost,
             NSURLErrorNetworkConnectionLost,
             NSURLErrorDNSLookupFailed:
            return language.t(
                "Cannot reach Google Sign-In (\(code)). Check your VPN/proxy route and tap Retry.",
                "无法连接 Google 登录服务（\(code)）。请检查 VPN / 代理线路是否可达后点击重试。"
            )

        case NSURLErrorSecureConnectionFailed,
             NSURLErrorServerCertificateHasBadDate,
             NSURLErrorServerCertificateUntrusted,
             NSURLErrorServerCertificateHasUnknownRoot,
             NSURLErrorServerCertificateNotYetValid,
             NSURLErrorClientCertificateRejected,
             NSURLErrorClientCertificateRequired:
            return language.t(
                "Secure connection to Google failed (\(code)). Check VPN/proxy TLS settings or system time.",
                "Google 安全连接验证失败（\(code)）。请检查 VPN / 代理证书设置或系统时间。"
            )

        default:
            let cleaned = rawDescription.trimmingCharacters(in: .whitespacesAndNewlines)
            let fallbackDetail = cleaned.isEmpty ? language.t("Network error", "网络错误") : cleaned
            return language.t(
                "Failed to load sign-in page (\(code)): \(fallbackDetail)",
                "登录页面加载失败（\(code)）：\(fallbackDetail)"
            )
        }
    }

    /// Controls visibility of the bottom spinning status bar.
    ///
    /// Suppresses the bottom progress spinner whenever navigation has stopped with an active
    /// load error banner so the sheet never displays a contradictory "still loading" spinner
    /// beneath an offline/failure warning.
    public static func shouldShowStatusProgressBar(
        isLoading: Bool,
        loadErrorText: String?,
        statusHintText: String?
    ) -> Bool {
        guard let hint = statusHintText?.trimmingCharacters(in: .whitespacesAndNewlines),
              !hint.isEmpty else {
            return false
        }
        if !isLoading,
           let err = loadErrorText?.trimmingCharacters(in: .whitespacesAndNewlines),
           !err.isEmpty {
            return false
        }
        return true
    }

    /// Computes the localized transient status hint for `evaluateSessionReadiness`, returning `nil`
    /// whenever Google session cookies are not yet present (e.g. while the user is actively typing
    /// credentials / 2FA on `accounts.google.com` or when a load error is active) so the bottom
    /// progress spinner never spins perpetually over an idle sign-in form.
    public static func resolveReadinessStatusHint(
        isLoading: Bool,
        hasCookies: Bool,
        isOnRelayHost: Bool,
        didObserveApiServiceSuccess: Bool,
        loadErrorText: String?,
        language: AppLanguage
    ) -> String? {
        guard hasCookies else {
            return nil
        }
        if !isOnRelayHost {
            return language.t(
                "Finishing Google Sign-In redirect...",
                "正在完成 Google 登录跳转…"
            )
        }
        if didObserveApiServiceSuccess {
            return language.t(
                "Google session verified — pairing host...",
                "Google 登录态已验证 — 正在配对主机…"
            )
        }
        return isLoading
            ? language.t(
                "Loading Remote Control & verifying session...",
                "正在加载远程控制并验证会话…"
            )
            : language.t(
                "Google session detected — capturing Cloud Relay API key...",
                "已检测到 Google 登录态 — 正在获取配对密钥…"
            )
    }

    public static func localizedLoadingHostHint(host: String?, language: AppLanguage) -> String {
        let trimmed = host?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let target = trimmed.isEmpty ? language.t("Google Sign-In", "Google 登录") : trimmed
        return language.t("Loading \(target)...", "正在加载 \(target)…")
    }

    public static func localizedClearingCookiesHint(language: AppLanguage) -> String {
        language.t("Clearing Google cookies...", "正在清除 Google Cookie…")
    }

    public static func localizedWebContentTerminatedMessage(language: AppLanguage) -> String {
        language.t(
            "Sign-in page process restarted unexpectedly. Tap Retry to reload.",
            "登录页面渲染进程意外中断，请点击重试重新加载。"
        )
    }

    /// Builds a deterministic network path signature including interface types, interface names
    /// (such as VPN `utun*` tunnels), and active gateways so VPN activation or tunnel switches
    /// reliably produce a distinct signature even when Wi-Fi/cellular stays up underneath.
    public static func networkPathSignature(
        isSatisfied: Bool,
        usesWifi: Bool,
        usesCellular: Bool,
        usesWired: Bool,
        usesOther: Bool,
        interfaceNames: [String],
        gatewayDescriptions: [String]
    ) -> String {
        var types: [String] = []
        if usesWifi { types.append("wifi") }
        if usesCellular { types.append("cellular") }
        if usesWired { types.append("wired") }
        if usesOther { types.append("other") }
        let sortedNames = interfaceNames
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
            .sorted()
            .joined(separator: ",")
        let sortedGateways = gatewayDescriptions
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
            .sorted()
            .joined(separator: ",")
        return "\(isSatisfied):\(types.joined(separator: "+")):\(sortedNames):\(sortedGateways)"
    }

    /// Bounded, loop-free state machine deciding when `CloudRelaySignInSheet` should automatically
    /// retry a failed page load (or abort and restart a stalled uncommitted initial provisional load)
    /// after network authorization / VPN connection / returning to foreground.
    ///
    /// Guarantees:
    /// - Never reloads an already-committed sign-in form (`hasActiveError == false && !isStalledProvisionalLoad`),
    ///   preserving credential and 2FA entry.
    /// - Immediately restarts an uncommitted pre-VPN provisional load (`isStalledProvisionalLoad == true`)
    ///   when VPN connects or the user returns from a VPN app, avoiding a 15-second dead-socket hang.
    /// - Skips the initial `NWPathMonitor` snapshot so an existing broken route does not immediately loop.
    /// - Coalesces simultaneous `NWPathMonitor` + `didBecomeActive` notifications via a 1.5s cooldown.
    /// - Caps consecutive automatic retries per failure at `maxAutoRetriesPerFailure` (reset on manual Retry or success).
    public struct AutoRetryGate: Sendable, Equatable {
        public private(set) var consecutiveAutoRetries: Int = 0
        public private(set) var lastAutoRetryAt: Date? = nil
        public private(set) var hasObservedInitialNetworkPath: Bool = false
        public private(set) var lastNetworkSignature: String? = nil
        public private(set) var didResignActiveWhilePresented: Bool = false

        public init() {}

        public mutating func resetAfterManualActionOrSuccess() {
            consecutiveAutoRetries = 0
            lastAutoRetryAt = nil
        }

        public mutating func recordAppWillResignActive() {
            didResignActiveWhilePresented = true
        }

        public mutating func shouldAutoRetryOnNetworkPathUpdate(
            isSatisfied: Bool,
            signature: String,
            hasActiveError: Bool,
            isLoading: Bool,
            isStalledProvisionalLoad: Bool = false,
            didCompleteCapture: Bool,
            isReadyForAutoCapture: Bool,
            now: Date = Date()
        ) -> Bool {
            if !hasObservedInitialNetworkPath {
                hasObservedInitialNetworkPath = true
                lastNetworkSignature = signature
                return false
            }
            let previousSignature = lastNetworkSignature
            lastNetworkSignature = signature
            guard isSatisfied, signature != previousSignature else {
                return false
            }
            return tryConsumeAutoRetrySlot(
                hasActiveError: hasActiveError,
                isLoading: isLoading,
                isStalledProvisionalLoad: isStalledProvisionalLoad,
                didCompleteCapture: didCompleteCapture,
                isReadyForAutoCapture: isReadyForAutoCapture,
                now: now
            )
        }

        public mutating func shouldAutoRetryOnDidBecomeActive(
            hasActiveError: Bool,
            isLoading: Bool,
            isStalledProvisionalLoad: Bool = false,
            didCompleteCapture: Bool,
            isReadyForAutoCapture: Bool,
            now: Date = Date()
        ) -> Bool {
            let wasInactive = didResignActiveWhilePresented
            didResignActiveWhilePresented = false
            guard wasInactive else {
                return false
            }
            return tryConsumeAutoRetrySlot(
                hasActiveError: hasActiveError,
                isLoading: isLoading,
                isStalledProvisionalLoad: isStalledProvisionalLoad,
                didCompleteCapture: didCompleteCapture,
                isReadyForAutoCapture: isReadyForAutoCapture,
                now: now
            )
        }

        private mutating func tryConsumeAutoRetrySlot(
            hasActiveError: Bool,
            isLoading: Bool,
            isStalledProvisionalLoad: Bool,
            didCompleteCapture: Bool,
            isReadyForAutoCapture: Bool,
            now: Date
        ) -> Bool {
            let canRetryFailedLoad = hasActiveError && !isLoading
            let canRestartStalledLoad = isStalledProvisionalLoad && isLoading
            guard (canRetryFailedLoad || canRestartStalledLoad),
                  !didCompleteCapture,
                  isReadyForAutoCapture else {
                return false
            }
            guard consecutiveAutoRetries < CloudRelaySignInUXPolicy.maxAutoRetriesPerFailure else {
                return false
            }
            if let last = lastAutoRetryAt,
               now.timeIntervalSince(last) < CloudRelaySignInUXPolicy.minAutoRetryIntervalSeconds {
                return false
            }
            consecutiveAutoRetries += 1
            lastAutoRetryAt = now
            return true
        }
    }

    /// Decision returned by `ExternalAppNavigationGuard` for `WKWebView` navigation actions.
    public enum WebNavigationDecision: Sendable, Equatable {
        /// Proceed with normal in-WebView navigation.
        case allow
        /// Cancel navigation completely (blocks all custom app schemes like `antigravity://`,
        /// `intent://`, `itms-apps://`, App Store / Play Store redirects, and runaway redirect loops).
        case cancel
        /// Cancel a non-programmatic main-frame `GET` navigation (redirect, JS navigation, or link tap)
        /// on any non-loopback `http`/`https` host and immediately re-load that exact request via
        /// `WKWebView.load(_:)` so WebKit uses `ShouldNotAllow` and never hands off any Universal Link
        /// to any installed external iOS app.
        case reloadProgrammaticallyInWebView
    }

    /// Returns `true` when `url` targets an external app store listing (App Store / Play Store)
    /// that would hijack the embedded Google Sign-In flow.
    public static func isBlockedExternalStoreURL(_ url: URL) -> Bool {
        let host = (url.host ?? "").lowercased()
        let path = url.path.lowercased()
        if host == "apps.apple.com"
            || host == "itunes.apple.com"
            || host == "appsto.re"
            || host == "market.android.com" {
            return true
        }
        if host == "play.google.com" && (path == "/store" || path.hasPrefix("/store/")) {
            return true
        }
        return false
    }

    /// Returns `true` when `url` is safe to open via programmatic `loadURL(_:)` (for example from
    /// `createWebViewWith` popup handling), blocking custom app schemes and App Store redirects.
    public static func isAllowedPopupOrMainFrameURL(_ url: URL) -> Bool {
        let scheme = (url.scheme ?? "").lowercased()
        guard scheme == "http" || scheme == "https" else {
            return false
        }
        return !isBlockedExternalStoreURL(url)
    }

    /// Returns `true` when a `WKScriptMessage` sender host is authorized to emit Cloud Relay
    /// API-key / verification signals to the native sign-in or headless-renewal bridge.
    public static func isTrustedRelayBridgeHost(_ rawHost: String) -> Bool {
        let host = rawHost.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !host.isEmpty else { return false }
        return RemoteHostInstance.isAntigravityRelayHost(host)
            || RemoteHostInstance.isLoopbackHost(host)
    }

    /// Decision for sandboxed inline HTML widget and artifact preview `WKWebView` navigations.
    public enum SandboxedEmbedNavigationDecision: Sendable, Equatable {
        /// Allow loading the initial sandboxed document or same-origin virtual anchor inside the WebView.
        case allowInWebView
        /// Cancel in-WebView navigation and hand the explicit user-clicked link to the system browser/mailer.
        case openExternally
        /// Cancel silently (blocks unsolicited JS/meta/form redirects, custom schemes, and non-user external jumps).
        case block
    }

    /// Strict navigation policy for untrusted/AI-generated HTML widgets (`<agent-embed>`) and
    /// rich artifact previews (`SandboxedArtifactWebView`):
    /// - Initial non-user loads are allowed only for `about:blank`, `about:srcdoc`, exact
    ///   `https://antigravity.local/...` virtual origin, or an explicit caller-provided `allowedRemoteURL`.
    /// - External handoff (`openExternally`) requires BOTH an explicit main-frame user tap (`isUserLinkTap`)
    ///   AND an allowed external scheme (`http`, `https`, `mailto`).
    /// - Subframes may only load benign internal schemes (`about:blank`, `about:srcdoc`, `data:`, `blob:`,
    ///   or `https://antigravity.local/...`); custom app schemes are always blocked.
    /// - All unsolicited JS redirects (`window.location`), `<meta refresh>`, form submissions, and
    ///   custom URL schemes (`antigravity://`, `tel:`, `itms-apps://`, `javascript:`, `file:`, etc.)
    ///   are silently blocked.
    public static func decideSandboxedEmbedNavigation(
        url: URL?,
        isMainFrame: Bool,
        isUserLinkTap: Bool,
        allowedRemoteURL: URL?
    ) -> SandboxedEmbedNavigationDecision {
        guard let url else {
            return .block
        }
        let scheme = (url.scheme ?? "").lowercased()
        let absoluteLower = url.absoluteString.lowercased()

        if scheme == "about" {
            return (absoluteLower == "about:blank" || absoluteLower == "about:srcdoc") ? .allowInWebView : .block
        }

        if !isMainFrame {
            if scheme == "data" || scheme == "blob" {
                return .allowInWebView
            }
            if scheme == "https", (url.host ?? "").lowercased() == "antigravity.local" {
                return .allowInWebView
            }
            return .block
        }

        // Main-frame virtual origin (`https://antigravity.local/...`, exact host match — never prefix)
        if scheme == "https", (url.host ?? "").lowercased() == "antigravity.local" {
            return .allowInWebView
        }

        // Main-frame explicit remote URL passed by the native host view (initial non-tap load only)
        if !isUserLinkTap,
           let allowedRemoteURL,
           (scheme == "http" || scheme == "https"),
           url.absoluteString == allowedRemoteURL.absoluteString {
            return .allowInWebView
        }

        // Only explicit main-frame user link clicks with safe browser/mail schemes may open externally
        if isUserLinkTap, (scheme == "https" || scheme == "http" || scheme == "mailto") {
            return .openExternally
        }

        return .block
    }

    /// Pure, deterministic `WKWebView` navigation guard that unconditionally prevents ANY installed
    /// external iOS app (Google Antigravity, YouTube, Google, etc.) from hijacking PocketIon's
    /// interactive sign-in or silent cookie-renewal WebViews via Universal Links or custom schemes.
    ///
    /// Security posture (zero host-whitelist bypass):
    /// - Blocks ALL non-web URL schemes across main frame and subframes.
    /// - Blocks ALL App Store / Play Store redirects.
    /// - Re-dispatches EVERY non-programmatic main-frame `GET` navigation on ANY non-loopback
    ///   `http`/`https` host through programmatic `WKWebView.load(_:)` (`ShouldNotAllow`), so no
    ///   redirect or link tap on any domain can ever trigger a Universal Link handoff.
    /// - Fails closed (`.cancel`) if a tight self-redirect loop or excessive redirect burst occurs.
    /// - Uses 100% public WebKit APIs (no undocumented private enum raw values).
    public struct ExternalAppNavigationGuard: Sendable, Equatable {
        public static let maxProgrammaticReDispatches: Int = 20
        public static let sameURLReDispatchCooldownSeconds: TimeInterval = 1.5

        public private(set) var pendingProgrammaticURL: String? = nil
        public private(set) var reDispatchCount: Int = 0
        public private(set) var lastReDispatchedURL: String? = nil
        public private(set) var lastReDispatchedAt: Date? = nil

        public init() {}

        /// Records an explicit programmatic `WKWebView.load(_:)` call so its matching
        /// `decidePolicyFor` callback is allowed directly without looping.
        public mutating func recordProgrammaticLoad(_ url: URL) {
            pendingProgrammaticURL = url.absoluteString
        }

        /// Resets loop-guard state after page completion or manual reload/cookie reset.
        public mutating func reset() {
            pendingProgrammaticURL = nil
            reDispatchCount = 0
            lastReDispatchedURL = nil
            lastReDispatchedAt = nil
        }

        /// Evaluates a `WKNavigationAction` and decides whether to allow, cancel, or cancel-and-reload
        /// programmatically inside the WebView.
        public mutating func decide(
            url: URL?,
            isMainFrame: Bool,
            httpMethod: String? = "GET",
            isUserLinkOrFormNavigation: Bool = false,
            now: Date = Date()
        ) -> WebNavigationDecision {
            guard let url else {
                return .allow
            }

            let scheme = (url.scheme ?? "").lowercased()
            switch scheme {
            case "http", "https":
                break
            case "about":
                let lower = url.absoluteString.lowercased()
                return (lower == "about:blank" || lower == "about:srcdoc") ? .allow : .cancel
            case "data", "blob":
                return isMainFrame ? .cancel : .allow
            default:
                // Unconditionally block ALL custom app schemes (`antigravity://`,
                // `googleantigravity://`, `com.google.antigravity://`, `itms-apps://`,
                // `intent://`, `market://`, `tel:`, `mailto:`, etc.) in main frame & subframes.
                return .cancel
            }

            if CloudRelaySignInUXPolicy.isBlockedExternalStoreURL(url) {
                return .cancel
            }

            let host = (url.host ?? "").lowercased()
            let method = (httpMethod ?? "GET").uppercased()

            // Subframes, loopback verification servers, and POST form submissions do not trigger
            // iOS Universal Links and stay allowed in-place.
            guard isMainFrame,
                  !RemoteHostInstance.isLoopbackHost(host),
                  method == "GET" else {
                return .allow
            }

            let absoluteString = url.absoluteString
            if !isUserLinkOrFormNavigation, pendingProgrammaticURL == absoluteString {
                pendingProgrammaticURL = nil
                return .allow
            }

            // Fail closed (`.cancel`) on runaway redirect bursts or tight self-redirect loops so
            // a misbehaving page can never bypass Universal Link blocking by forcing a retry loop.
            if reDispatchCount >= Self.maxProgrammaticReDispatches {
                return .cancel
            }
            if lastReDispatchedURL == absoluteString,
               let lastAt = lastReDispatchedAt,
               now.timeIntervalSince(lastAt) < Self.sameURLReDispatchCooldownSeconds {
                return .cancel
            }

            reDispatchCount += 1
            pendingProgrammaticURL = absoluteString
            lastReDispatchedURL = absoluteString
            lastReDispatchedAt = now
            return .reloadProgrammaticallyInWebView
        }
    }
}
