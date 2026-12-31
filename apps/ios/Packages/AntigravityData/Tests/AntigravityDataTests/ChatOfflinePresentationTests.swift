import XCTest
@testable import AntigravityData

/// Mirrors `ChatOfflinePresentationTest.kt` and verifies iOS `isCloudOnline` preservation.
final class ChatOfflinePresentationTests: XCTestCase {
    func testCloudRelaySessionWithInternetNeverFlashesOfflineWhileConnectingOrUnprobed() {
        let connecting = ChatOfflinePresentation.evaluate(
            isVerificationMode: false,
            hasPairedBackend: true,
            isDeviceNetworkReachable: true,
            isCloudConversation: true,
            isCloudRelayChannel: true,
            isActiveSessionHostOnline: false,
            isBackendConnecting: true,
            needsGoogleSignIn: false
        )
        XCTAssertTrue(connecting.isConnecting)
        XCTAssertFalse(connecting.isOfflineShown)
        XCTAssertFalse(connecting.isNoInternet)
        XCTAssertFalse(connecting.isGoogleSignInExpired)

        let unprobedCloud = ChatOfflinePresentation.evaluate(
            isVerificationMode: false,
            hasPairedBackend: true,
            isDeviceNetworkReachable: true,
            isCloudConversation: true,
            isCloudRelayChannel: true,
            isActiveSessionHostOnline: false,
            isBackendConnecting: false,
            needsGoogleSignIn: false
        )
        XCTAssertFalse(unprobedCloud.isConnecting)
        XCTAssertFalse(unprobedCloud.isOfflineShown)
    }

    func testLocalHostDoesNotShowOfflineWhileActivelyConnectingThenShowsOfflineOnceSettled() {
        let connecting = ChatOfflinePresentation.evaluate(
            isVerificationMode: false,
            hasPairedBackend: true,
            isDeviceNetworkReachable: true,
            isCloudConversation: false,
            isCloudRelayChannel: true,
            isActiveSessionHostOnline: false,
            isBackendConnecting: true,
            needsGoogleSignIn: false
        )
        XCTAssertTrue(connecting.isConnecting)
        XCTAssertFalse(connecting.isOfflineShown)

        let offline = ChatOfflinePresentation.evaluate(
            isVerificationMode: false,
            hasPairedBackend: true,
            isDeviceNetworkReachable: true,
            isCloudConversation: false,
            isCloudRelayChannel: true,
            isActiveSessionHostOnline: false,
            isBackendConnecting: false,
            needsGoogleSignIn: false
        )
        XCTAssertFalse(offline.isConnecting)
        XCTAssertTrue(offline.isOfflineShown)
        XCTAssertFalse(offline.isNoInternet)
        XCTAssertFalse(offline.isGoogleSignInExpired)
    }

    func testExpiredGoogleSignInSurfacesAsOfflineReauthEvenForCloudConversations() {
        let expired = ChatOfflinePresentation.evaluate(
            isVerificationMode: false,
            hasPairedBackend: true,
            isDeviceNetworkReachable: true,
            isCloudConversation: true,
            isCloudRelayChannel: true,
            isActiveSessionHostOnline: false,
            isBackendConnecting: true,
            needsGoogleSignIn: true
        )
        XCTAssertTrue(expired.isGoogleSignInExpired)
        XCTAssertTrue(expired.isOfflineShown)
        XCTAssertFalse(expired.isConnecting)
        XCTAssertFalse(expired.isNoInternet)
    }

    func testNoInternetAlwaysShowsOfflineForCloudAndLocal() {
        let cloudNoNet = ChatOfflinePresentation.evaluate(
            isVerificationMode: false,
            hasPairedBackend: true,
            isDeviceNetworkReachable: false,
            isCloudConversation: true,
            isCloudRelayChannel: true,
            isActiveSessionHostOnline: false,
            isBackendConnecting: true,
            needsGoogleSignIn: false
        )
        XCTAssertTrue(cloudNoNet.isNoInternet)
        XCTAssertTrue(cloudNoNet.isOfflineShown)
        XCTAssertFalse(cloudNoNet.isConnecting)
    }

    func testDirectHostCloudConversationShowsOfflineWhenDirectHostIsOffline() {
        let directOffline = ChatOfflinePresentation.evaluate(
            isVerificationMode: false,
            hasPairedBackend: true,
            isDeviceNetworkReachable: true,
            isCloudConversation: true,
            isCloudRelayChannel: false,
            isActiveSessionHostOnline: false,
            isBackendConnecting: false,
            needsGoogleSignIn: false
        )
        XCTAssertTrue(directOffline.isOfflineShown)
        XCTAssertFalse(directOffline.isNoInternet)
        XCTAssertFalse(directOffline.isGoogleSignInExpired)
    }

    @MainActor
    func testApplyRelayProbeMetadataPreservesCloudOnlineWhenNonE2eProbeOmitsCloud() {
        let host = RemoteHostInstance(
            instanceId: "demo-mac-1",
            hostname: "Demo Mac",
            version: "2.40.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://example.invalid/r/demo-mac-1")!,
            isOnline: false,
            latencyMs: 0
        )
        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.isLiveBackendConnected = false
        store.isCloudOnline = true
        store.isCloudReauthRequired = false

        // Non-E2E probe reports local Mac offline and isCloudReachable=false (not probed / >120s window).
        let disconnectedInst = RelayInstanceInfo(uuid: "demo-mac-1", name: "Demo Mac", status: .disconnected)
        let probe = HostReachabilityProbeResult(
            latencyMs: 25,
            availableRelayInstances: [disconnectedInst],
            activeRelayInstance: disconnectedInst,
            relayTopologyChanged: false,
            relayMetadataChanged: false,
            isSelectedHostOnline: false,
            isCloudReachable: false
        )
        store.applyRelayProbeMetadata(probe, allowCrossHostFallback: true)

        XCTAssertTrue(store.isCloudOnline, "Unprobed non-E2E relay probe must not wipe an already-online Cloud Relay")
        XCTAssertFalse(store.isLiveBackendConnected)

        // When device loses internet, Cloud must flip offline.
        store.isDeviceNetworkReachable = false
        store.applyRelayProbeMetadata(probe, allowCrossHostFallback: true)
        XCTAssertFalse(store.isCloudOnline)
    }

    @MainActor
    func testOpenConversationOfflineAndEarlierMessagesStayAvailableForCloudRelayWhenUnprobedOrConnecting() {
        let host = RemoteHostInstance(
            instanceId: "demo-mac-2",
            hostname: "Demo Mac",
            version: "2.40.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://example.invalid/r/demo-mac-2")!,
            isOnline: false,
            latencyMs: 0
        )
        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            createInitialRPCClient: false
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isDeviceNetworkReachable = true
        store.isLiveBackendConnected = false
        store.isCloudOnline = false
        store.isCloudReauthRequired = false
        store.isConnectingToBackend = false

        let cloudId = "v1/default/jetski_remote_agents/cloud-session-open-1"
        store.summaries = [
            CascadeSummary(
                cascadeId: cloudId,
                title: "Cloud Review",
                workspaceUri: "cloud://demo/PocketIon",
                status: .done,
                stepCount: 20,
                isCloud: true,
                originHostName: "Antigravity"
            )
        ]
        store.activeCascadeId = cloudId

        XCTAssertFalse(store.isOpenConversationOffline, "Unprobed Cloud Relay with internet and valid auth must not mark sheets or earlier paging offline")
        XCTAssertTrue(store.canAskForEarlierMessages(of: cloudId))

        // Expired Google sign-in must surface as offline and block earlier-message requests.
        store.isCloudReauthRequired = true
        XCTAssertTrue(store.isOpenConversationOffline)
        XCTAssertFalse(store.canAskForEarlierMessages(of: cloudId))

        // Losing device internet must surface as offline even when Google sign-in is valid.
        store.isCloudReauthRequired = false
        store.isDeviceNetworkReachable = false
        XCTAssertTrue(store.isOpenConversationOffline)
        XCTAssertFalse(store.canAskForEarlierMessages(of: cloudId))
    }
}
