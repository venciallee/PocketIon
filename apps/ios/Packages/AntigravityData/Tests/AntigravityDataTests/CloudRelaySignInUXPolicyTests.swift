import XCTest
@testable import AntigravityData

final class CloudRelaySignInUXPolicyTests: XCTestCase {

    func testBenignRedirectAndCancellationErrorsAreIgnored() {
        XCTAssertTrue(
            CloudRelaySignInUXPolicy.shouldIgnoreNavigationError(
                domain: NSURLErrorDomain,
                code: NSURLErrorCancelled
            )
        )
        XCTAssertTrue(
            CloudRelaySignInUXPolicy.shouldIgnoreNavigationError(
                domain: "WebKitErrorDomain",
                code: 102
            )
        )
        XCTAssertTrue(
            CloudRelaySignInUXPolicy.shouldIgnoreNavigationError(
                domain: "WebKitErrorDomain",
                code: 204
            )
        )
        XCTAssertFalse(
            CloudRelaySignInUXPolicy.shouldIgnoreNavigationError(
                domain: NSURLErrorDomain,
                code: NSURLErrorNotConnectedToInternet
            )
        )
    }

    func testLocalizedLoadErrorMessagesProvideActionableBilingualGuidance() {
        let offlineEn = CloudRelaySignInUXPolicy.localizedLoadErrorMessage(
            domain: NSURLErrorDomain,
            code: NSURLErrorNotConnectedToInternet,
            rawDescription: "The internet connection appears to be offline.",
            language: .english
        )
        XCTAssertTrue(offlineEn.contains("-1009"))
        XCTAssertTrue(offlineEn.contains("Wireless Data"))
        XCTAssertTrue(offlineEn.contains("VPN"))

        let offlineZh = CloudRelaySignInUXPolicy.localizedLoadErrorMessage(
            domain: NSURLErrorDomain,
            code: NSURLErrorNotConnectedToInternet,
            rawDescription: "The internet connection appears to be offline.",
            language: .zhHans
        )
        XCTAssertTrue(offlineZh.contains("-1009"))
        XCTAssertTrue(offlineZh.contains("无线数据"))
        XCTAssertTrue(offlineZh.contains("VPN"))

        let timeoutZh = CloudRelaySignInUXPolicy.localizedLoadErrorMessage(
            domain: NSURLErrorDomain,
            code: NSURLErrorTimedOut,
            rawDescription: "The request timed out.",
            language: .zhHans
        )
        XCTAssertTrue(timeoutZh.contains("-1001"))
        XCTAssertTrue(timeoutZh.contains("无法连接 Google 登录服务"))

        let tlsEn = CloudRelaySignInUXPolicy.localizedLoadErrorMessage(
            domain: NSURLErrorDomain,
            code: NSURLErrorSecureConnectionFailed,
            rawDescription: "An SSL error has occurred.",
            language: .english
        )
        XCTAssertTrue(tlsEn.contains("-1200"))
        XCTAssertTrue(tlsEn.contains("Secure connection"))
    }

    func testStatusProgressBarCollapsesWhenLoadFailsAndNotActivelyLoading() {
        // Active load without error shows bottom status bar
        XCTAssertTrue(
            CloudRelaySignInUXPolicy.shouldShowStatusProgressBar(
                isLoading: true,
                loadErrorText: nil,
                statusHintText: "Loading antigravity.google.com..."
            )
        )

        // Failed load (`isLoading == false`, `loadErrorText != nil`) MUST hide bottom spinner bar
        XCTAssertFalse(
            CloudRelaySignInUXPolicy.shouldShowStatusProgressBar(
                isLoading: false,
                loadErrorText: "当前无法联网（-1009）",
                statusHintText: "Complete Google Sign-In — you will return to PocketIon automatically."
            )
        )

        // Delayed cookie-store readiness check while in a failed state without cookies emits nil hint
        XCTAssertNil(
            CloudRelaySignInUXPolicy.resolveReadinessStatusHint(
                isLoading: false,
                hasCookies: false,
                isOnRelayHost: false,
                didObserveApiServiceSuccess: false,
                loadErrorText: "当前无法联网（-1009）",
                language: .zhHans
            )
        )

        // Idle Google Sign-In form (`isLoading == false`, `hasCookies == false`, no error) MUST NOT
        // show a perpetual bottom spinner while the user is typing email/password/2FA.
        XCTAssertNil(
            CloudRelaySignInUXPolicy.resolveReadinessStatusHint(
                isLoading: false,
                hasCookies: false,
                isOnRelayHost: false,
                didObserveApiServiceSuccess: false,
                loadErrorText: nil,
                language: .english
            )
        )
        XCTAssertNil(
            CloudRelaySignInUXPolicy.resolveReadinessStatusHint(
                isLoading: false,
                hasCookies: false,
                isOnRelayHost: true,
                didObserveApiServiceSuccess: false,
                loadErrorText: nil,
                language: .zhHans
            )
        )

        // Once cookies ARE present, readiness hint still surfaces session capture progress
        let cookieReadyHint = CloudRelaySignInUXPolicy.resolveReadinessStatusHint(
            isLoading: false,
            hasCookies: true,
            isOnRelayHost: true,
            didObserveApiServiceSuccess: false,
            loadErrorText: nil,
            language: .zhHans
        )
        XCTAssertEqual(cookieReadyHint, "已检测到 Google 登录态 — 正在获取配对密钥…")
    }

    func testAutoRetryGateCoalescesNetworkAndForegroundRecoveryWithoutInfiniteLoops() {
        var gate = CloudRelaySignInUXPolicy.AutoRetryGate()
        let t0 = Date(timeIntervalSince1970: 1_700_000_000)

        // 1. Initial NWPathMonitor snapshot never triggers an immediate duplicate retry
        XCTAssertFalse(
            gate.shouldAutoRetryOnNetworkPathUpdate(
                isSatisfied: false,
                signature: "false:",
                hasActiveError: true,
                isLoading: false,
                didCompleteCapture: false,
                isReadyForAutoCapture: true,
                now: t0
            )
        )

        // 2. Granting iOS Wireless Data permission flips path to satisfied AND fires didBecomeActive:
        //    First signal triggers retry; second signal 100ms later is coalesced by cooldown.
        gate.recordAppWillResignActive()
        XCTAssertTrue(
            gate.shouldAutoRetryOnNetworkPathUpdate(
                isSatisfied: true,
                signature: "true:en0",
                hasActiveError: true,
                isLoading: false,
                didCompleteCapture: false,
                isReadyForAutoCapture: true,
                now: t0.addingTimeInterval(0.5)
            )
        )
        XCTAssertFalse(
            gate.shouldAutoRetryOnDidBecomeActive(
                hasActiveError: true,
                isLoading: false,
                didCompleteCapture: false,
                isReadyForAutoCapture: true,
                now: t0.addingTimeInterval(0.6)
            ),
            "Cooldown must coalesce simultaneous NWPathMonitor + didBecomeActive triggers into a single reload"
        )
        XCTAssertEqual(gate.consecutiveAutoRetries, 1)

        // 3. When page has NO error (e.g. user switches to 2FA Authenticator and returns), never reload
        gate.recordAppWillResignActive()
        XCTAssertFalse(
            gate.shouldAutoRetryOnDidBecomeActive(
                hasActiveError: false,
                isLoading: false,
                didCompleteCapture: false,
                isReadyForAutoCapture: true,
                now: t0.addingTimeInterval(5.0)
            )
        )

        // 4. Adding a VPN tunnel interface (`utun3`) while in error state triggers retry #2,
        //    and returning from Settings triggers retry #3, then caps at maxAutoRetriesPerFailure (3).
        XCTAssertTrue(
            gate.shouldAutoRetryOnNetworkPathUpdate(
                isSatisfied: true,
                signature: "true:en0,utun3",
                hasActiveError: true,
                isLoading: false,
                didCompleteCapture: false,
                isReadyForAutoCapture: true,
                now: t0.addingTimeInterval(3.0)
            )
        )
        gate.recordAppWillResignActive()
        XCTAssertTrue(
            gate.shouldAutoRetryOnDidBecomeActive(
                hasActiveError: true,
                isLoading: false,
                didCompleteCapture: false,
                isReadyForAutoCapture: true,
                now: t0.addingTimeInterval(6.0)
            )
        )
        XCTAssertEqual(gate.consecutiveAutoRetries, 3)

        gate.recordAppWillResignActive()
        XCTAssertFalse(
            gate.shouldAutoRetryOnDidBecomeActive(
                hasActiveError: true,
                isLoading: false,
                didCompleteCapture: false,
                isReadyForAutoCapture: true,
                now: t0.addingTimeInterval(10.0)
            ),
            "Consecutive automatic retries must stop at maxAutoRetriesPerFailure"
        )

        // 5. Manual Retry resets the automatic retry budget
        gate.resetAfterManualActionOrSuccess()
        XCTAssertEqual(gate.consecutiveAutoRetries, 0)
        gate.recordAppWillResignActive()
        XCTAssertTrue(
            gate.shouldAutoRetryOnDidBecomeActive(
                hasActiveError: true,
                isLoading: false,
                didCompleteCapture: false,
                isReadyForAutoCapture: true,
                now: t0.addingTimeInterval(12.0)
            )
        )
    }

    func testCaptureGraceTimingsAndDirectWelcomeRetryPolicy() {
        // Grace deadlines must cover mobile VPN single-RTT latency (~2.5-3.5s) while bounded key
        // inspection retries stay strictly inside the grace ceiling.
        XCTAssertGreaterThanOrEqual(CloudRelaySignInUXPolicy.domKeyVerifyGraceNanoseconds, 3_500_000_000)
        XCTAssertGreaterThanOrEqual(CloudRelaySignInUXPolicy.apiKeyVerifyGraceNanoseconds, 2_000_000_000)
        XCTAssertGreaterThanOrEqual(CloudRelaySignInUXPolicy.postLoadGraceNanoseconds, 4_000_000_000)
        XCTAssertGreaterThan(CloudRelaySignInUXPolicy.maxKeyInspectRetries, 0)
        XCTAssertLessThan(
            UInt64(CloudRelaySignInUXPolicy.maxKeyInspectRetries) * CloudRelaySignInUXPolicy.keyInspectRetryIntervalNanoseconds,
            CloudRelaySignInUXPolicy.domKeyVerifyGraceNanoseconds
        )

        // Direct one-tap retry on Welcome screen: shown for transient 504/network errors when a target URL exists
        XCTAssertTrue(
            CloudRelaySignInUXPolicy.shouldShowDirectRetryOnWelcome(
                hasLastScannedRelayURL: true,
                isSessionExpired: false,
                errorText: "Cloud Relay error (504): Cloud Relay handshake timed out after 28s."
            )
        )
        // Never shown when session is expired (must sign in again), no target URL, or no error
        XCTAssertFalse(
            CloudRelaySignInUXPolicy.shouldShowDirectRetryOnWelcome(
                hasLastScannedRelayURL: true,
                isSessionExpired: true,
                errorText: "Google session unauthorized"
            )
        )
        XCTAssertFalse(
            CloudRelaySignInUXPolicy.shouldShowDirectRetryOnWelcome(
                hasLastScannedRelayURL: false,
                isSessionExpired: false,
                errorText: "Cloud Relay error (504)"
            )
        )
        XCTAssertFalse(
            CloudRelaySignInUXPolicy.shouldShowDirectRetryOnWelcome(
                hasLastScannedRelayURL: true,
                isSessionExpired: false,
                errorText: "   "
            )
        )

        // Direct retry failures caused by 400/403 API key errors or session expiry must auto-present Sign-In
        XCTAssertTrue(
            CloudRelaySignInUXPolicy.shouldAutoPresentSignInAfterDirectRetryFailure(
                statusText: "Cloud Relay Handshake Failed",
                errorText: #"Cloud Relay error (400): [3,"API key not valid. Please pass a valid API key.",[["type.googleapis.com/google.rpc.ErrorInfo",["API_KEY_INVALID","googleapis.com",[["service","cloudcode-pa.googleapis.com"]]]]]]"#
            )
        )
        XCTAssertTrue(
            CloudRelaySignInUXPolicy.shouldAutoPresentSignInAfterDirectRetryFailure(
                statusText: "Google Sign-In Expired",
                errorText: "Google session unauthorized"
            )
        )
        XCTAssertFalse(
            CloudRelaySignInUXPolicy.shouldAutoPresentSignInAfterDirectRetryFailure(
                statusText: "Cloud Relay Handshake Failed",
                errorText: "Cloud Relay error (504): Cloud Relay handshake timed out after 28s."
            )
        )
    }

    func testAutoRetryGateRestartsStalledPreVpnProvisionalLoadWithoutDisruptingCommittedForm() {
        let wifiOnlySig = CloudRelaySignInUXPolicy.networkPathSignature(
            isSatisfied: true,
            usesWifi: true,
            usesCellular: false,
            usesWired: false,
            usesOther: false,
            interfaceNames: ["en0"],
            gatewayDescriptions: ["192.168.1.1:0"]
        )
        let wifiPlusVpnSig = CloudRelaySignInUXPolicy.networkPathSignature(
            isSatisfied: true,
            usesWifi: true,
            usesCellular: false,
            usesWired: false,
            usesOther: true,
            interfaceNames: ["en0", "utun4"],
            gatewayDescriptions: ["198.18.0.1:0"]
        )
        let wifiGatewaySwitchedSig = CloudRelaySignInUXPolicy.networkPathSignature(
            isSatisfied: true,
            usesWifi: true,
            usesCellular: false,
            usesWired: false,
            usesOther: false,
            interfaceNames: ["en0"],
            gatewayDescriptions: ["10.0.0.1:0"]
        )
        XCTAssertNotEqual(wifiOnlySig, wifiPlusVpnSig)
        XCTAssertNotEqual(wifiOnlySig, wifiGatewaySwitchedSig)

        var gate = CloudRelaySignInUXPolicy.AutoRetryGate()
        let t0 = Date(timeIntervalSince1970: 1_700_000_000)

        // 1. Initial pre-VPN snapshot observed while initial provisional navigation is stalled
        XCTAssertFalse(
            gate.shouldAutoRetryOnNetworkPathUpdate(
                isSatisfied: true,
                signature: wifiOnlySig,
                hasActiveError: false,
                isLoading: true,
                isStalledProvisionalLoad: true,
                didCompleteCapture: false,
                isReadyForAutoCapture: true,
                now: t0
            )
        )

        // 2. VPN connects while WebView is still hanging on the pre-VPN provisional socket (no error yet):
        //    must immediately trigger a restart instead of waiting for the 15s stall watchdog.
        gate.recordAppWillResignActive()
        XCTAssertTrue(
            gate.shouldAutoRetryOnNetworkPathUpdate(
                isSatisfied: true,
                signature: wifiPlusVpnSig,
                hasActiveError: false,
                isLoading: true,
                isStalledProvisionalLoad: true,
                didCompleteCapture: false,
                isReadyForAutoCapture: true,
                now: t0.addingTimeInterval(0.4)
            )
        )
        // Simultaneous didBecomeActive within cooldown is coalesced
        XCTAssertFalse(
            gate.shouldAutoRetryOnDidBecomeActive(
                hasActiveError: false,
                isLoading: true,
                isStalledProvisionalLoad: true,
                didCompleteCapture: false,
                isReadyForAutoCapture: true,
                now: t0.addingTimeInterval(0.6)
            )
        )

        // 3. Proxy-only VPN (no NWPath signature change): returning from VPN app restarts stalled initial load
        gate.recordAppWillResignActive()
        XCTAssertTrue(
            gate.shouldAutoRetryOnDidBecomeActive(
                hasActiveError: false,
                isLoading: true,
                isStalledProvisionalLoad: true,
                didCompleteCapture: false,
                isReadyForAutoCapture: true,
                now: t0.addingTimeInterval(3.0)
            )
        )

        // 4. Once a page has committed (e.g. user is entering credentials / 2FA), never reload even on VPN/resume
        gate.recordAppWillResignActive()
        XCTAssertFalse(
            gate.shouldAutoRetryOnNetworkPathUpdate(
                isSatisfied: true,
                signature: wifiGatewaySwitchedSig,
                hasActiveError: false,
                isLoading: true,
                isStalledProvisionalLoad: false,
                didCompleteCapture: false,
                isReadyForAutoCapture: true,
                now: t0.addingTimeInterval(6.0)
            )
        )
        XCTAssertFalse(
            gate.shouldAutoRetryOnDidBecomeActive(
                hasActiveError: false,
                isLoading: false,
                isStalledProvisionalLoad: false,
                didCompleteCapture: false,
                isReadyForAutoCapture: true,
                now: t0.addingTimeInterval(6.2)
            )
        )
    }

    func testExternalAppNavigationGuardBlocksCustomSchemesAndAppStoreRedirects() {
        var guardState = CloudRelaySignInUXPolicy.ExternalAppNavigationGuard()
        let blockedURLs = [
            "antigravity://r/mac-123",
            "googleantigravity://open?id=mac-123",
            "com.google.antigravity://r/mac-123",
            "itms-apps://apps.apple.com/app/id1234567890",
            "itms-appss://apps.apple.com/app/id1234567890",
            "intent://antigravity.google.com/r/mac-123#Intent;scheme=https;package=com.google.antigravity;end",
            "market://details?id=com.google.antigravity",
            "https://apps.apple.com/us/app/google-antigravity/id1234567890",
            "https://itunes.apple.com/app/id1234567890",
            "https://play.google.com/store/apps/details?id=com.google.antigravity",
            "https://market.android.com/details?id=com.google.antigravity"
        ]
        for raw in blockedURLs {
            let url = URL(string: raw)!
            XCTAssertEqual(
                guardState.decide(url: url, isMainFrame: true),
                .cancel,
                "Main-frame navigation to \(raw) must be cancelled"
            )
            XCTAssertEqual(
                guardState.decide(url: url, isMainFrame: false),
                .cancel,
                "Hidden subframe navigation to \(raw) must also be cancelled"
            )
            XCTAssertFalse(
                CloudRelaySignInUXPolicy.isAllowedPopupOrMainFrameURL(url),
                "Popup/createWebViewWith must reject \(raw)"
            )
        }

        // Benign internal frames (`about:blank`, `about:srcdoc`, subframe `data:`/`blob:`) stay allowed
        XCTAssertEqual(guardState.decide(url: URL(string: "about:blank"), isMainFrame: true), .allow)
        XCTAssertEqual(guardState.decide(url: URL(string: "about:srcdoc"), isMainFrame: false), .allow)
        XCTAssertEqual(guardState.decide(url: URL(string: "data:text/html,ok"), isMainFrame: false), .allow)
        XCTAssertEqual(guardState.decide(url: URL(string: "data:text/html,ok"), isMainFrame: true), .cancel)
        XCTAssertTrue(
            CloudRelaySignInUXPolicy.isAllowedPopupOrMainFrameURL(
                URL(string: "https://accounts.google.com/ServiceLogin")!
            )
        )
    }

    func testExternalAppNavigationGuardReDispatchesAllNonLoopbackGetNavigationsAndFailsClosedOnLoops() {
        var guardState = CloudRelaySignInUXPolicy.ExternalAppNavigationGuard()
        let t0 = Date(timeIntervalSince1970: 1_700_000_000)
        let relayURL = URL(string: "https://antigravity.google.com/r/host-abc-123")!
        let accountsURL = URL(string: "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fantigravity.google.com%2Fr%2Fhost-abc-123")!
        let arbitraryExternalURL = URL(string: "https://youtube.com/watch?v=demo")!
        let redirectedRelayURL = URL(string: "https://antigravity.google.com/u/0/r/host-abc-123?pli=1")!
        let loopbackURL = URL(string: "http://127.0.0.1:8787/r/local-host")!

        // 1. Initial programmatic `loadURL(relayURL)` is allowed directly (WebKit runs it with ShouldNotAllow)
        guardState.recordProgrammaticLoad(relayURL)
        XCTAssertEqual(
            guardState.decide(url: relayURL, isMainFrame: true, httpMethod: "GET", isUserLinkOrFormNavigation: false, now: t0),
            .allow
        )
        XCTAssertNil(guardState.pendingProgrammaticURL)

        // 2. Cross-host GET redirect to `accounts.google.com` is ALSO re-dispatched programmatically (zero host whitelist)
        XCTAssertEqual(
            guardState.decide(url: accountsURL, isMainFrame: true, httpMethod: "GET", isUserLinkOrFormNavigation: false, now: t0.addingTimeInterval(0.2)),
            .reloadProgrammaticallyInWebView
        )
        XCTAssertEqual(
            guardState.decide(url: accountsURL, isMainFrame: true, httpMethod: "GET", isUserLinkOrFormNavigation: false, now: t0.addingTimeInterval(0.25)),
            .allow
        )

        // 3. POST form submission on `accounts.google.com` is allowed directly so login/2FA never breaks
        XCTAssertEqual(
            guardState.decide(url: accountsURL, isMainFrame: true, httpMethod: "POST", isUserLinkOrFormNavigation: true, now: t0.addingTimeInterval(0.4)),
            .allow
        )

        // 4. Post-login redirect back onto `antigravity.google.com/r/...` cancels and re-loads programmatically
        XCTAssertEqual(
            guardState.decide(url: relayURL, isMainFrame: true, httpMethod: "GET", isUserLinkOrFormNavigation: false, now: t0.addingTimeInterval(0.6)),
            .reloadProgrammaticallyInWebView
        )
        XCTAssertEqual(
            guardState.decide(url: relayURL, isMainFrame: true, httpMethod: "GET", isUserLinkOrFormNavigation: false, now: t0.addingTimeInterval(0.65)),
            .allow
        )

        // 5. Any arbitrary non-relay domain (e.g. youtube.com) is also re-dispatched programmatically so no Universal Link can fire
        XCTAssertEqual(
            guardState.decide(url: arbitraryExternalURL, isMainFrame: true, httpMethod: "GET", isUserLinkOrFormNavigation: true, now: t0.addingTimeInterval(0.7)),
            .reloadProgrammaticallyInWebView
        )
        XCTAssertEqual(
            guardState.decide(url: arbitraryExternalURL, isMainFrame: true, httpMethod: "GET", isUserLinkOrFormNavigation: false, now: t0.addingTimeInterval(0.75)),
            .allow
        )

        // 6. Subsequent server redirect on `antigravity.google.com` to `/u/0/r/...` is also re-dispatched programmatically
        XCTAssertEqual(
            guardState.decide(url: redirectedRelayURL, isMainFrame: true, httpMethod: "GET", isUserLinkOrFormNavigation: false, now: t0.addingTimeInterval(0.8)),
            .reloadProgrammaticallyInWebView
        )
        XCTAssertEqual(
            guardState.decide(url: redirectedRelayURL, isMainFrame: true, httpMethod: "GET", isUserLinkOrFormNavigation: false, now: t0.addingTimeInterval(0.85)),
            .allow
        )

        // 7. Explicit user link tap is ALWAYS re-dispatched programmatically even if pending URL matched
        guardState.recordProgrammaticLoad(relayURL)
        XCTAssertEqual(
            guardState.decide(url: relayURL, isMainFrame: true, httpMethod: "GET", isUserLinkOrFormNavigation: true, now: t0.addingTimeInterval(3.0)),
            .reloadProgrammaticallyInWebView
        )
        XCTAssertEqual(
            guardState.decide(url: relayURL, isMainFrame: true, httpMethod: "GET", isUserLinkOrFormNavigation: false, now: t0.addingTimeInterval(3.05)),
            .allow
        )

        // 8. Tight same-URL redirect loop within cooldown FAILS CLOSED (`.cancel`) instead of allowing external app handoff
        XCTAssertEqual(
            guardState.decide(url: relayURL, isMainFrame: true, httpMethod: "GET", isUserLinkOrFormNavigation: false, now: t0.addingTimeInterval(3.2)),
            .cancel
        )

        // 9. Loopback mock relay hosts are never re-dispatched
        XCTAssertEqual(
            guardState.decide(url: loopbackURL, isMainFrame: true, httpMethod: "GET", isUserLinkOrFormNavigation: false, now: t0.addingTimeInterval(4.0)),
            .allow
        )

        // 10. Reset clears re-dispatch budget after page finish / reload
        guardState.reset()
        XCTAssertEqual(guardState.reDispatchCount, 0)
        XCTAssertNil(guardState.lastReDispatchedURL)

        // 11. Exceeding maxProgrammaticReDispatches FAILS CLOSED (`.cancel`)
        for idx in 0..<CloudRelaySignInUXPolicy.ExternalAppNavigationGuard.maxProgrammaticReDispatches {
            let hopURL = URL(string: "https://antigravity.google.com/r/hop-\(idx)")!
            XCTAssertEqual(
                guardState.decide(url: hopURL, isMainFrame: true, httpMethod: "GET", isUserLinkOrFormNavigation: false, now: t0.addingTimeInterval(Double(10 + idx))),
                .reloadProgrammaticallyInWebView
            )
            XCTAssertEqual(
                guardState.decide(url: hopURL, isMainFrame: true, httpMethod: "GET", isUserLinkOrFormNavigation: false, now: t0.addingTimeInterval(Double(10 + idx) + 0.05)),
                .allow
            )
        }
        let overflowURL = URL(string: "https://antigravity.google.com/r/hop-overflow")!
        XCTAssertEqual(
            guardState.decide(url: overflowURL, isMainFrame: true, httpMethod: "GET", isUserLinkOrFormNavigation: false, now: t0.addingTimeInterval(50.0)),
            .cancel
        )
    }

    func testRelayBridgeOriginVerificationAndSandboxedEmbedNavigationPolicy() {
        // 1. JS bridge origin allowlist (relay + loopback only)
        XCTAssertTrue(CloudRelaySignInUXPolicy.isTrustedRelayBridgeHost("antigravity.google.com"))
        XCTAssertTrue(CloudRelaySignInUXPolicy.isTrustedRelayBridgeHost("antigravity.google"))
        XCTAssertTrue(CloudRelaySignInUXPolicy.isTrustedRelayBridgeHost("127.0.0.1"))
        XCTAssertTrue(CloudRelaySignInUXPolicy.isTrustedRelayBridgeHost("localhost"))
        XCTAssertFalse(CloudRelaySignInUXPolicy.isTrustedRelayBridgeHost("accounts.google.com"))
        XCTAssertFalse(CloudRelaySignInUXPolicy.isTrustedRelayBridgeHost("google.com"))
        XCTAssertFalse(CloudRelaySignInUXPolicy.isTrustedRelayBridgeHost("antigravity.google.com.evil.example"))
        XCTAssertFalse(CloudRelaySignInUXPolicy.isTrustedRelayBridgeHost(""))

        // 2. Sandboxed HTML widget / artifact preview: virtual origin exact host match
        XCTAssertEqual(
            CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                url: URL(string: "https://antigravity.local/#chart"),
                isMainFrame: true,
                isUserLinkTap: false,
                allowedRemoteURL: nil
            ),
            .allowInWebView
        )
        XCTAssertEqual(
            CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                url: URL(string: "https://antigravity.local.evil.example/"),
                isMainFrame: true,
                isUserLinkTap: false,
                allowedRemoteURL: nil
            ),
            .block,
            "Prefix-spoofed antigravity.local.evil.example must never pass virtual origin check"
        )

        // 3. Unsolicited JS/meta redirects without user tap are silently blocked (never auto-open browser or external apps)
        for unsolicited in [
            "https://evil.example/phish",
            "antigravity://r/host-1",
            "itms-apps://apps.apple.com/app/id123",
            "tel:+15551234567",
            "file:///etc/passwd"
        ] {
            XCTAssertEqual(
                CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                    url: URL(string: unsolicited),
                    isMainFrame: true,
                    isUserLinkTap: false,
                    allowedRemoteURL: nil
                ),
                .block,
                "Unsolicited navigation to \(unsolicited) must be blocked"
            )
        }

        // 4. Explicit main-frame user link taps open externally only for http/https/mailto, never custom schemes
        XCTAssertEqual(
            CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                url: URL(string: "https://example.com/docs"),
                isMainFrame: true,
                isUserLinkTap: true,
                allowedRemoteURL: nil
            ),
            .openExternally
        )
        XCTAssertEqual(
            CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                url: URL(string: "mailto:help@example.com"),
                isMainFrame: true,
                isUserLinkTap: true,
                allowedRemoteURL: nil
            ),
            .openExternally
        )
        XCTAssertEqual(
            CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                url: URL(string: "antigravity://r/host-1"),
                isMainFrame: true,
                isUserLinkTap: true,
                allowedRemoteURL: nil
            ),
            .block
        )

        // 5. Explicit allowedRemoteURL is allowed on initial load, while subframes cannot escape to external URLs
        let remoteDoc = URL(string: "https://example.com/embed/report.html")!
        XCTAssertEqual(
            CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                url: remoteDoc,
                isMainFrame: true,
                isUserLinkTap: false,
                allowedRemoteURL: remoteDoc
            ),
            .allowInWebView
        )
        XCTAssertEqual(
            CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                url: URL(string: "https://evil.example/iframe"),
                isMainFrame: false,
                isUserLinkTap: false,
                allowedRemoteURL: remoteDoc
            ),
            .block
        )
        XCTAssertEqual(
            CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                url: URL(string: "about:blank"),
                isMainFrame: false,
                isUserLinkTap: false,
                allowedRemoteURL: nil
            ),
            .allowInWebView
        )
    }
}
