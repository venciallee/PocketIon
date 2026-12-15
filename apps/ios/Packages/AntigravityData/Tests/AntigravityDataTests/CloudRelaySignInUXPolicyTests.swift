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
}
