import Foundation
import Testing
@testable import AntigravityData

/// Whose name the sign-in page and Welcome say. The Kotlin twin is `SignInComputerNameTest.kt`.
@MainActor
struct SignInComputerNameTests {
    private let relay = "https://antigravity.google.com"
    private let store = AntigravitySessionStore.makeESDDVerificationStore()

    @Test func theOpenComputerHasItsName() {
        #expect(store.activeHost.hostname == "MacBook Pro")
        #expect(store.signInComputerName(relayURL: "\(relay)/r/\(store.activeHost.instanceId)") == "MacBook Pro")
    }

    @Test func aSignInWithoutAComputerIsForTheOpenOne() {
        store.hasPairedBackend = true
        #expect(store.signInComputerName(relayURL: relay) == "MacBook Pro")
        #expect(store.signInComputerName(relayURL: "") == "MacBook Pro")
    }

    @Test func whatAnAttemptBeforeLeftBehindIsNoOpenComputer() {
        store.hasPairedBackend = false
        #expect(store.signInComputerName(relayURL: relay) == nil)
        #expect(store.signInComputerName(relayURL: "") == nil)
    }

    @Test func aShortLinkCanLeadToAnyComputer() {
        store.hasPairedBackend = true
        for link in [
            "https://g.co/desk", "g.co/desk", "https://c.gle/desk", "https://goo.gl/desk", "https://desk.page.link/a",
            "https://accounts.google.com/signin?service=antigravity",
        ] {
            #expect(store.signInComputerName(relayURL: link) == nil, "\(link)")
        }
    }

    @Test func anotherKnownComputerHasItsOwnName() {
        store.availableRelayInstances = [officeIMac]
        #expect(store.signInComputerName(relayURL: "\(relay)/r/office-imac") == "Office iMac")
    }

    @Test func anUnknownComputerNeverHasTheNameOfTheOpenOne() {
        #expect(store.signInComputerName(relayURL: "\(relay)/r/0f0f0f0f-1a1a-2b2b-3c3c-4d4d4d4d4d4d") == nil)
    }

    /// What stands in for a name while it connects gives way to the name another list has.
    @Test func aPlaceholderIsNoName() {
        var connecting = store.activeHost
        connecting.instanceId = "office-imac"
        connecting.hostname = "Antigravity Desktop"
        store.activeHost = connecting
        #expect(store.signInComputerName(relayURL: "\(relay)/r/office-imac") == nil)
        store.availableRelayInstances = [officeIMac]
        #expect(store.signInComputerName(relayURL: "\(relay)/r/office-imac") == "Office iMac")
    }

    // MARK: While it connects

    /// The first computer was reached and then didn't answer, so Welcome is back and `activeHost` is still that one.
    @Test func whileItConnectsItNamesTheScannedComputerAndNotTheOneBefore() async {
        let names = await namesWhileConnecting(to: "\(relay)/r/office-imac")
        #expect(names.before == nil)
        #expect(names.after == "Office iMac")
    }

    @Test func aLinkWithoutAComputerGetsItsNameFromTheRelay() async {
        let names = await namesWhileConnecting(to: relay)
        #expect(names.before == nil)
        #expect(names.after == "Office iMac")
    }

    @Test func afterSigningInItNamesTheScannedComputerToo() {
        let store = afterAnAttemptThatFailed(engine: nil)
        store.beginCloudRelayReauthReconnect(targetRelayURLString: "\(relay)/r/office-imac")
        #expect(store.isConnectingToBackend)
        #expect(store.connectingComputerName == nil)
    }

    @Test func aDirectConnectionHasTheNameFromItsCode() {
        let store = afterAnAttemptThatFailed(engine: nil)
        store.beginCloudRelayReauthReconnect(targetRelayURLString: "\(relay)/r/office-imac")
        store.beginOptimisticConnectingSession(
            hostName: "Studio Mac", channel: .directHost, endpointURLString: "https://192.0.2.7:8443"
        )
        #expect(store.connectingComputerName == "Studio Mac")
    }

    private let officeIMac = RelayInstanceInfo(
        uuid: "office-imac", name: "Office iMac", version: "2.35.0", supportsChunking: true, status: .connected
    )

    private func afterAnAttemptThatFailed(engine: (any AntigravityKmpEnginePort)?) -> AntigravitySessionStore {
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(
                storageDirectory: FileManager.default.temporaryDirectory.appendingPathComponent("sign-in-name-\(UUID().uuidString)")
            ),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore(),
            kmpEngine: engine
        )
        store.hasPairedBackend = false
        store.activeHost = RemoteHostInstance(
            instanceId: "first-mac",
            hostname: "MacBook Pro",
            channel: .cloudRelay,
            endpointURL: URL(string: "\(relay)/r/first-mac")!,
            isOnline: false
        )
        return store
    }

    /// The name before the relay has answered, and right after.
    private func namesWhileConnecting(to link: String) async -> (before: String?, after: String?) {
        let engine = NeverConnectingEngineDouble()
        let store = afterAnAttemptThatFailed(engine: engine)
        defer { store.suspendNetworkingForBackground() }
        var names: [String?] = []
        await engine.whileConnecting { [officeIMac] in
            #expect(store.isConnectingToBackend)
            names.append(store.connectingComputerName)
            store.applyKmpConnectionStateSnapshot(
                KmpConnectionStateSnapshot(
                    hasPairedBackend: true,
                    isConnected: false,
                    isCloudOnline: false,
                    isConnecting: true,
                    requiresCloudSignIn: false,
                    statusText: "Syncing · Office iMac...",
                    errorText: nil,
                    activeHostInstanceId: officeIMac.uuid,
                    activeHostName: officeIMac.name,
                    activeHostIsOnline: true,
                    isCloudRelay: true,
                    availableRelayInstances: [officeIMac]
                )
            )
            names.append(store.connectingComputerName)
        }
        let connected = await store.connectCloudRelay(relayURLString: link, sessionCookie: "SAPISID=test; SID=test")
        #expect(!connected)
        #expect(names.count == 2, "The engine was asked once")
        return (names.first ?? nil, names.last ?? nil)
    }
}

/// Lets a test look while it connects, then gives up. Nothing goes over a network.
private actor NeverConnectingEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "NeverConnectingEngineDouble" }
    private var look: (@MainActor @Sendable () -> Void)?

    func whileConnecting(_ look: @escaping @MainActor @Sendable () -> Void) { self.look = look }

    func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult {
        await look?()
        throw AntigravityRPCError.invalidEndpoint
    }
    func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.invalidEndpoint
    }
    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 0, isSelectedHostOnline: false)
    }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async throws {}
    func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [])
    }
    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "" }
    func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
        throw AntigravityRPCError.invalidEndpoint
    }
    func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.interactionRejected
    }
    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}
