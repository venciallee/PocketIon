import Foundation
import XCTest
@testable import AntigravityData

/// Engine whose answers wait until the test releases them, so each loading stage can be inspected.
private actor GatedComposerEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "GatedComposerEngineDouble" }
    nonisolated let hasActiveBackendClient: Bool
    nonisolated var isSummaryStreamHealthy: Bool { true }
    nonisolated var supportsNativeCustomizations: Bool { true }

    struct SlashFetch: Equatable, Sendable {
        let workspaceUris: [String]
        let force: Bool
    }

    private(set) var slashFetches: [SlashFetch] = []
    private(set) var skillReads: [SkillRead] = []
    private var savedCommands: [SlashCommandItem]?
    private var partialCatalog: CustomizationsCatalog = .empty
    private var finalCatalog: CustomizationsCatalog = .empty
    private(set) var browseCount = 0
    private var partialCommands: [SlashCommandItem] = []
    private var finalCommands: Result<[SlashCommandItem], AntigravityRPCError> = .success([])
    private var cachedFiles: WorkspaceFileSearchResult?
    private var finalFiles: Result<WorkspaceFileSearchResult, AntigravityRPCError> = .success(.empty)
    private var isGateOpen = false
    private var waiters: [CheckedContinuation<Void, Never>] = []

    init(isConnected: Bool = true) { hasActiveBackendClient = isConnected }

    func setSaved(_ commands: [SlashCommandItem]) { savedCommands = commands }

    func setCatalog(partial: CustomizationsCatalog, final: CustomizationsCatalog) {
        partialCatalog = partial
        finalCatalog = final
    }

    func savedSlashCommands(workspaceUris: [String], instanceUuidOverride: String?) async -> [SlashCommandItem]? {
        savedCommands
    }

    func fetchCustomizationsCatalog(
        workspaceUris: [String],
        instanceUuidOverride: String?,
        skillRead: SkillRead,
        onPartialCatalog: (@Sendable (CustomizationsCatalog) -> Void)?
    ) async throws -> CustomizationsCatalog {
        skillReads.append(skillRead)
        let answer = finalCatalog
        onPartialCatalog?(partialCatalog)
        // What is saved on the phone needs no answer from the computer.
        if skillRead != .savedOnly { await waitForGate() }
        return answer
    }

    func setSlash(partial: [SlashCommandItem], final: Result<[SlashCommandItem], AntigravityRPCError>) {
        partialCommands = partial
        finalCommands = final
    }

    func setFiles(cached: WorkspaceFileSearchResult?, final: Result<WorkspaceFileSearchResult, AntigravityRPCError>) {
        cachedFiles = cached
        finalFiles = final
    }

    func closeGate() { isGateOpen = false }

    func openGate() {
        isGateOpen = true
        waiters.forEach { $0.resume() }
        waiters.removeAll()
    }

    private func waitForGate() async {
        guard !isGateOpen else { return }
        await withCheckedContinuation { waiters.append($0) }
    }

    func fetchSlashCommandsDetailed(
        workspaceUris: [String],
        cascadeId: String?,
        instanceUuidOverride: String?,
        force: Bool,
        userInitiated: Bool,
        onPartialCommands: (@Sendable ([SlashCommandItem]) -> Void)?
    ) async throws -> AntigravityRPCClient.SlashCommandDiscoveryResult {
        slashFetches.append(SlashFetch(workspaceUris: workspaceUris, force: force))
        let answer = finalCommands
        onPartialCommands?(partialCommands)
        await waitForGate()
        return AntigravityRPCClient.SlashCommandDiscoveryResult(
            commands: try answer.get(),
            hasPartialPrimaryFailure: false
        )
    }

    func searchWorkspaceFilesWithProgress(
        query: String,
        workspaceUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        limit: Int,
        previousFiles: [WorkspaceFileSearchItem],
        typingDebounceMs: Int,
        onPartialResult: @escaping @Sendable (WorkspaceFileSearchResult) -> Void
    ) async throws -> WorkspaceFileSearchResult {
        if let cachedFiles { onPartialResult(cachedFiles) }
        await waitForGate()
        return try finalFiles.get()
    }

    func browseWorkspaceDirectory(
        directoryPath: String,
        workspaceRootUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        forceRefresh: Bool
    ) async throws -> WorkspaceFileSearchResult? {
        browseCount += 1
        return try finalFiles.get()
    }

    func browseWorkspaceDirectoryWithProgress(
        directoryPath: String,
        workspaceRootUri: String?,
        isCloudSession: Bool,
        instanceUuidOverride: String?,
        forceRefresh: Bool,
        onCachedResult: @escaping @Sendable (WorkspaceFileSearchResult) -> Void
    ) async throws -> WorkspaceFileSearchResult? {
        if let cachedFiles { onCachedResult(cachedFiles) }
        await waitForGate()
        return try finalFiles.get()
    }

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.httpError(statusCode: 501, body: "unused")
    }

    func connectCloudRelay(
        relayURLString: String,
        sessionCookie: String,
        authUser: String?,
        resolvedInstanceUuid: String?,
        relayApiKey: String?,
        hostName: String,
        isRestoringSavedSession: Bool,
        strictTargetMatch: Bool
    ) async throws -> BackendHandshakeResult {
        throw AntigravityRPCError.httpError(statusCode: 501, body: "unused")
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [], availableRelayInstances: [])
    }

    func startConversation(
        workspaceUri: String,
        initialPrompt: String,
        modelId: String,
        cloudProjectId: String?,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> String {
        "cascade-mock"
    }

    func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [ComposerAttachmentChip],
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool
    ) async throws -> KmpSendMessageResult {
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }

    func syncSteps(
        cascadeId: String,
        knownStepCount: Int,
        isCloud: Bool,
        instanceUuidOverride: String?
    ) async throws -> [CascadeStep] {
        []
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
        throw AntigravityRPCError.httpError(statusCode: 501, body: "unused")
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}

    func replayPendingOutbox(
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode
    ) async -> Int {
        0
    }

    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}

    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> {
        AsyncStream { $0.finish() }
    }

    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(
            latencyMs: 12,
            availableRelayInstances: [],
            isSelectedHostOnline: true,
            isCloudReachable: true
        )
    }
}

@MainActor
final class ComposerLazyLoadingTests: XCTestCase {
    private let workspaceUri = "file:///Users/dev/repo"
    private let offline = AntigravityRPCError.httpError(statusCode: 504, body: "timeout")

    private func command(
        _ command: String,
        scopeLabel: String? = nil,
        definitionPath: String? = nil,
        summary: String = ""
    ) -> SlashCommandItem {
        SlashCommandItem(
            command: command,
            title: String(command.dropFirst()),
            summary: summary,
            icon: .commandCustomSkill,
            category: .customSkill,
            scopeLabel: scopeLabel,
            definitionPath: definitionPath
        )
    }

    private func file(_ path: String) -> WorkspaceFileSearchItem {
        WorkspaceFileSearchItem(path: path, displayName: path, uri: "\(workspaceUri)/\(path)")
    }

    private func makeStore(engine: GatedComposerEngineDouble) -> AntigravitySessionStore {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let host = RemoteHostInstance(
            instanceId: "host-a",
            hostname: "DevMac-A",
            channel: .directHost,
            endpointURL: URL(string: "https://127.0.0.1:4242")!,
            isOnline: true
        )
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.hosts = [host]
        store.activeHost = host
        store.selectedHostScope = .localHost(id: "host-a", name: "DevMac-A")
        store.kmpEngine = engine
        store.liveSlashCommands = nil
        store.cachedSlashCommandsByHostId.removeAll()
        return store
    }

    private func waitUntil(
        _ what: String,
        file: StaticString = #filePath,
        line: UInt = #line,
        _ condition: () async -> Bool
    ) async {
        let deadline = Date().addingTimeInterval(5)
        while !(await condition()) {
            guard Date() < deadline else {
                XCTFail("Timed out waiting until \(what)", file: file, line: line)
                return
            }
            await Task.yield()
        }
    }

    // MARK: - Slash catalog rules

    func testPartialResultKeepsRowsInPlaceAndAppendsNewOnes() {
        let base = [command("/a", definitionPath: "/x/a/SKILL.md"), command("/b"), command("/c")]
        let merged = SlashCommandCatalog.mergePartial(
            base: base,
            partial: [command("/new"), command("/A", summary: "fresh")]
        )
        XCTAssertEqual(merged.map(\.command), ["/A", "/b", "/c", "/new"])
        XCTAssertEqual(merged[0].summary, "fresh")
        XCTAssertEqual(merged[0].definitionPath, "/x/a/SKILL.md", "An early result without a path must not drop the known one")
        XCTAssertEqual(SlashCommandCatalog.mergePartial(base: base, partial: []), base)
        XCTAssertEqual(SlashCommandCatalog.mergePartial(base: [], partial: base), base)
    }

    func testOtherWorkspaceReusesOnlyEntriesThatDoNotLiveInARepository() {
        let commands = [
            command("/plan"),
            command("/global", scopeLabel: "Global", definitionPath: "/Users/dev/.gemini/config/skills/global/SKILL.md"),
            command("/plugin", scopeLabel: "mobile-use", definitionPath: "/Users/dev/plugins/mobile-use/SKILL.md"),
            command("/builtin", scopeLabel: "Skill", definitionPath: "/opt/app/builtin/skills/x/SKILL.md"),
            command("/prompt", scopeLabel: "MCP"),
            command("/repo", scopeLabel: "Workspace", definitionPath: "/Users/dev/repo-a/.agents/skills/repo/SKILL.md"),
            command("/repo-untyped", scopeLabel: "Skill", definitionPath: "/Users/dev/repo-a/.agents/skills/u/SKILL.md"),
            command("/repo-flow", scopeLabel: "Workflow", definitionPath: "/Users/dev/repo-a/.agents/workflows/f.md")
        ]
        XCTAssertEqual(
            SlashCommandCatalog.reusableInOtherWorkspace(commands).map(\.command),
            ["/plan", "/global", "/plugin", "/builtin", "/prompt"]
        )
    }

    func testLoadingRowKeepsThePopupOpenOnlyForATypedQueryWithoutMatches() {
        func awaiting(_ draft: String, hasMatches: Bool = false, isRefreshing: Bool = true) -> Bool {
            SlashCommandCatalog.isAwaitingMatches(draft: draft, hasMatches: hasMatches, isRefreshing: isRefreshing)
        }
        XCTAssertTrue(awaiting("/my-skill"))
        XCTAssertTrue(awaiting("please run /my-skill"))
        XCTAssertFalse(awaiting("/my-skill", hasMatches: true))
        XCTAssertFalse(awaiting("/my-skill", isRefreshing: false))
        XCTAssertFalse(awaiting("/"))
        XCTAssertFalse(awaiting("/Users/dev"))
        XCTAssertFalse(awaiting("/my-skill "))
        XCTAssertFalse(awaiting("hello"))
    }

    func testTheListOfCommandsStaysAsLongAsACommandIsBeingTyped() {
        XCTAssertEqual(SlashCommandItem.typedQuery(in: "/"), "")
        XCTAssertEqual(SlashCommandItem.typedQuery(in: "/zzz"), "zzz", "Nothing matches it, and the list says so")
        XCTAssertEqual(SlashCommandItem.typedQuery(in: "please run /My-Skill"), "My-Skill", "Just as it was typed")
        XCTAssertNil(SlashCommandItem.typedQuery(in: ""))
        XCTAssertNil(SlashCommandItem.typedQuery(in: "hello"))
        XCTAssertNil(SlashCommandItem.typedQuery(in: "/plan "), "A command that was picked is no longer being typed")
        XCTAssertNil(SlashCommandItem.typedQuery(in: "/Users/dev"), "That is a path")
    }

    // MARK: - Slash refresh

    func testRefreshAddsPartialResultsAndOnlyTheFinishedCatalogRemovesRows() async {
        let engine = GatedComposerEngineDouble()
        let store = makeStore(engine: engine)
        await engine.openGate()
        await engine.setSlash(partial: [], final: .success([command("/a"), command("/b"), command("/c")]))
        await store.refreshSlashCommands(workspaceUris: [workspaceUri], userInitiated: true)
        XCTAssertEqual(store.liveSlashCommands?.map(\.command), ["/a", "/b", "/c"])

        await engine.closeGate()
        await engine.setSlash(partial: [command("/new")], final: .success([command("/a"), command("/new")]))
        let refresh = Task { await store.refreshSlashCommands(workspaceUris: [workspaceUri], force: true, userInitiated: true) }
        await waitUntil("the partial result is shown") { store.liveSlashCommands?.count == 4 }
        XCTAssertEqual(store.liveSlashCommands?.map(\.command), ["/a", "/b", "/c", "/new"])
        XCTAssertTrue(store.isRefreshingSlashCommands)
        XCTAssertTrue(store.isAwaitingSlashMatches(draft: "/zzz", hasMatches: false, isRemoteAgent: false))
        XCTAssertEqual(store.cachedSlashCommandsByHostId["host-a"]?.count, 3, "Only a finished catalog is cached")

        await engine.openGate()
        await refresh.value
        XCTAssertEqual(store.liveSlashCommands?.map(\.command), ["/a", "/new"])
        XCTAssertFalse(store.isRefreshingSlashCommands)
        XCTAssertFalse(store.isAwaitingSlashMatches(draft: "/zzz", hasMatches: false, isRemoteAgent: false))
        let fetches = await engine.slashFetches
        XCTAssertEqual(fetches.map(\.force), [false, true], "The caller's force choice reaches the engine")
    }

    func testFirstPartialResultExtendsTheStaticListInsteadOfReplacingIt() async {
        let engine = GatedComposerEngineDouble()
        let store = makeStore(engine: engine)
        await engine.setSlash(partial: [command("/only-early")], final: .success([command("/a")]))
        let refresh = Task { await store.refreshSlashCommands(workspaceUris: [workspaceUri], userInitiated: true) }
        await waitUntil("the partial result is shown") { store.liveSlashCommands != nil }
        XCTAssertEqual(
            store.liveSlashCommands?.map(\.command),
            SlashCommandCatalog.coldStartBase.map(\.command) + ["/only-early"]
        )
        await engine.openGate()
        await refresh.value
        XCTAssertEqual(store.liveSlashCommands?.map(\.command), ["/a"])
    }

    func testRepeatedOpensShareOneFetchAndAClosedPopupDoesNotStopIt() async {
        let engine = GatedComposerEngineDouble()
        let store = makeStore(engine: engine)
        await engine.setSlash(partial: [], final: .success([command("/a")]))
        let first = Task { await store.refreshSlashCommands(workspaceUris: [workspaceUri], userInitiated: true) }
        await waitUntil("the first open asks the engine") { await engine.slashFetches.count == 1 }
        first.cancel()
        let second = Task { await store.refreshSlashCommands(workspaceUris: [workspaceUri], userInitiated: true) }
        for _ in 0..<50 { await Task.yield() }

        await engine.openGate()
        await first.value
        await second.value
        let fetchCount = await engine.slashFetches.count
        XCTAssertEqual(fetchCount, 1)
        XCTAssertEqual(store.liveSlashCommands?.map(\.command), ["/a"])
    }

    func testFailedRefreshKeepsTheRowsAndOffersRetry() async {
        let engine = GatedComposerEngineDouble()
        let store = makeStore(engine: engine)
        await engine.openGate()
        await engine.setSlash(partial: [], final: .success([command("/a"), command("/b")]))
        await store.refreshSlashCommands(workspaceUris: [workspaceUri], userInitiated: true)

        await engine.setSlash(partial: [], final: .failure(offline))
        await store.refreshSlashCommands(workspaceUris: [workspaceUri], force: true, userInitiated: true)
        XCTAssertEqual(store.liveSlashCommands?.map(\.command), ["/a", "/b"])
        XCTAssertFalse(store.isRefreshingSlashCommands)
        XCTAssertTrue(store.canRetrySlashCommandsDiscovery)
    }

    func testLateResultOfAnotherWorkspaceDoesNotReplaceTheOpenList() async {
        let engine = GatedComposerEngineDouble()
        let store = makeStore(engine: engine)
        let otherWorkspace = "file:///Users/dev/other"
        await engine.setSlash(partial: [], final: .success([command("/old")]))
        let old = Task { await store.refreshSlashCommands(workspaceUris: [otherWorkspace], userInitiated: true) }
        await waitUntil("the first workspace asks the engine") { await engine.slashFetches.count == 1 }
        await engine.setSlash(partial: [], final: .success([command("/current")]))
        let current = Task { await store.refreshSlashCommands(workspaceUris: [workspaceUri], userInitiated: true) }
        await waitUntil("the second workspace asks the engine") { await engine.slashFetches.count == 2 }

        await engine.openGate()
        await current.value
        await old.value
        XCTAssertEqual(store.liveSlashCommands?.map(\.command), ["/current"])
    }

    func testNothingIsAskedOfTheComputerUntilTheUserOpensTheList() async {
        let engine = GatedComposerEngineDouble()
        let store = makeStore(engine: engine)
        await engine.openGate()
        await engine.setSaved([command("/saved")])
        await engine.setSlash(partial: [], final: .success([command("/a")]))
        await engine.setFiles(cached: nil, final: .success(WorkspaceFileSearchResult(files: [file("README.md")])))

        await store.prewarmComposerContext(workspaceUri: workspaceUri, isCloudSession: false, instanceUuidOverride: "host-a")
        await store.refreshSlashCommands(workspaceUris: [workspaceUri], instanceUuidOverride: "host-a")
        await store.prewarmComposerContext(workspaceUri: workspaceUri, isCloudSession: true, instanceUuidOverride: "host-a")

        var fetchCount = await engine.slashFetches.count
        let browseCount = await engine.browseCount
        XCTAssertEqual(fetchCount, 0, "Skill lists can be several MB")
        XCTAssertEqual(browseCount, 1, "The files for `@` are small and still load early")
        XCTAssertEqual(store.liveSlashCommands?.last?.command, "/saved")
        XCTAssertFalse(store.isRefreshingSlashCommands)

        await store.refreshSlashCommands(workspaceUris: [workspaceUri], instanceUuidOverride: "host-a", userInitiated: true)
        fetchCount = await engine.slashFetches.count
        XCTAssertEqual(fetchCount, 1)
        XCTAssertEqual(store.liveSlashCommands?.map(\.command), ["/a"])
    }

    func testEnteringAnotherWorkspaceHidesTheSkillsOfTheFirst() async {
        let engine = GatedComposerEngineDouble()
        let store = makeStore(engine: engine)
        await engine.openGate()
        await engine.setSlash(partial: [], final: .success([command("/only-a")]))
        await store.refreshSlashCommands(workspaceUris: [workspaceUri], userInitiated: true)
        store.cachedSlashCommandsByHostId.removeAll()
        await engine.setSaved([command("/saved-for-b")])

        await store.refreshSlashCommands(workspaceUris: ["file:///Users/dev/other"])

        XCTAssertEqual(store.liveSlashCommands?.last?.command, "/saved-for-b")
        XCTAssertFalse(store.liveSlashCommands?.contains { $0.command == "/only-a" } ?? true)
        let fetchCount = await engine.slashFetches.count
        XCTAssertEqual(fetchCount, 1)
    }

    // MARK: - Saved skills

    func testSavedSkillsFillTheListBeforeTheConnectionIsThere() async {
        let engine = GatedComposerEngineDouble(isConnected: false)
        let store = makeStore(engine: engine)
        store.isLiveBackendConnected = false
        store.rpcClient = nil
        await engine.setSaved([command("/saved")])
        await store.refreshSlashCommands(workspaceUris: [workspaceUri], userInitiated: true)
        XCTAssertEqual(store.liveSlashCommands?.last?.command, "/saved")
        XCTAssertFalse(store.isRefreshingSlashCommands)
        let fetchCount = await engine.slashFetches.count
        XCTAssertEqual(fetchCount, 0)
    }

    func testPluginsAreShownWhileSkillsStillLoad() async {
        let engine = GatedComposerEngineDouble()
        let store = makeStore(engine: engine)
        let plugin = PluginCatalogItem(
            id: "demo", name: "demo", provider: "Demo", description: "", isInstalled: true, isEnabled: true
        )
        func catalog(skills: [SkillSummary]) -> CustomizationsCatalog {
            CustomizationsCatalog(skills: skills, rules: [], customAgents: [], mcpServers: [], plugins: [plugin])
        }
        await engine.setCatalog(
            partial: catalog(skills: []),
            final: catalog(skills: [SkillSummary(name: "demo-skill", description: "Demo", scope: "Global")])
        )
        let refresh = Task { await store.refreshCustomizations(scope: .global) }
        await waitUntil("the plugins are shown") { store.customizations.plugins.map(\.id) == ["demo"] }
        XCTAssertTrue(store.customizations.skills.isEmpty)
        XCTAssertTrue(store.isRefreshingCustomizations)

        await engine.openGate()
        await refresh.value
        XCTAssertEqual(store.customizations.skills.map(\.name), ["demo-skill"])
        XCTAssertFalse(store.isRefreshingCustomizations)
    }

    func testConnectingDoesNotEndTheDownloadThePluginsPageWaitsFor() async {
        let engine = GatedComposerEngineDouble()
        let store = makeStore(engine: engine)
        let page = Task { await store.refreshCustomizations(scope: .global) }
        await waitUntil("the page asks the engine") { await engine.skillReads.count == 1 }

        await store.refreshCustomizations(scope: .global, skillRead: .savedOnly)
        XCTAssertTrue(store.isRefreshingCustomizations, "Without skills the page would look empty")
        XCTAssertEqual(store.customizationsLoadPhase, .loading)

        await engine.openGate()
        await page.value
        XCTAssertFalse(store.isRefreshingCustomizations)
        XCTAssertEqual(store.customizationsLoadPhase, .loaded)
    }

    func testConnectingWithoutTheEngineAsksForNothing() async {
        let store = makeStore(engine: GatedComposerEngineDouble())
        store.kmpEngine = nil
        store.rpcClient = nil
        store.customizationsLoadPhase = .loaded
        await store.refreshCustomizations(scope: .global, skillRead: .savedOnly)
        XCTAssertEqual(store.customizationsLoadPhase, .loaded, "Only the engine has a saved list")
    }

    func testOnlyTheRefreshButtonAlwaysAsksForTheSkillList() async {
        let engine = GatedComposerEngineDouble()
        let store = makeStore(engine: engine)
        await engine.openGate()
        await store.refreshCustomizations(scope: .global)
        await store.refreshCustomizations(scope: .global, probeIfOffline: true)
        await store.refreshCustomizations(scope: .global, skillRead: .savedOnly)
        let reads = await engine.skillReads
        XCTAssertEqual(reads, [.opened, .refresh, .savedOnly])
    }

    func testARefusedOptionalRequestIsRememberedAlsoThroughTheRelay() {
        let refusal = AntigravityRPCError.httpError(statusCode: 500, body: #"[2,"Unknown Error."]"#)
        XCTAssertTrue(ProtocolCompatibilityEngine.isMethodMissingOnHost("GetAllCustomAgentConfigs", error: refusal))
        XCTAssertFalse(ProtocolCompatibilityEngine.isMethodMissingOnHost("GetSlashCommands", error: refusal))
        XCTAssertTrue(HostCapability.shouldNegativeCacheOnUnimplemented("GetAllCustomAgentConfigs"))
        XCTAssertTrue(HostCapability.allRegisteredMethods.contains("GetAllCustomAgentConfigs"))
    }

    // MARK: - Mentions, Files, Folders

    func testLateFilesGoToTheEndOfTheBareMentionList() {
        func candidate(_ id: String, _ category: ContextCategory, isRecent: Bool = false, late: Bool = false) -> ContextCandidateItem {
            ContextCandidateItem(
                id: id, category: category, title: id, subtitle: "", chipLabel: id, isRecent: isRecent, arrivedLate: late
            )
        }
        let ordered = MentionAutocompleteEngine.orderForBrowse([
            candidate("rule", .rules),
            candidate("late", .files, late: true),
            candidate("chat", .mentions),
            candidate("file", .files),
            candidate("plugin", .plugins),
            candidate("folder", .folder),
            candidate("recent", .files, isRecent: true)
        ])
        XCTAssertEqual(ordered.map(\.id), ["recent", "file", "folder", "chat", "rule", "plugin", "late"])
    }

    func testMergedSearchFilesKeepShownRowsFirst() {
        let merged = MentionAutocompleteEngine.mergeSearchFiles(
            shown: [file("b.swift"), file("a.swift")],
            incoming: [file("A.swift"), file("c.swift")]
        )
        XCTAssertEqual(merged.map(\.path), ["b.swift", "a.swift", "c.swift"])
    }

    func testFolderShowsTheLastKnownListingWhileItRefreshes() async {
        let engine = GatedComposerEngineDouble()
        let store = makeStore(engine: engine)
        await engine.setFiles(
            cached: WorkspaceFileSearchResult(files: [file("old.swift")]),
            final: .success(WorkspaceFileSearchResult(files: [file("old.swift"), file("new.swift")]))
        )
        var shown: [[String]] = []
        let browse = Task {
            await store.browseWorkspaceDirectoryForMention(workspaceRootUri: workspaceUri) { cached in
                shown.append(cached.files.map(\.path))
            }
        }
        await waitUntil("the last known listing is shown") { !shown.isEmpty }
        XCTAssertEqual(shown, [["old.swift"]])
        await engine.openGate()
        let refreshed = await browse.value
        XCTAssertEqual(refreshed?.files.map(\.path), ["old.swift", "new.swift"])
        XCTAssertNil(refreshed?.errorMessage)
    }

    func testFailedFolderRefreshKeepsTheRowsNextToTheError() async {
        let engine = GatedComposerEngineDouble()
        let store = makeStore(engine: engine)
        await engine.openGate()
        await engine.setFiles(cached: WorkspaceFileSearchResult(files: [file("old.swift")]), final: .failure(offline))
        let refreshed = await store.browseWorkspaceDirectoryForMention(workspaceRootUri: workspaceUri) { _ in }
        XCTAssertEqual(refreshed?.files.map(\.path), ["old.swift"])
        XCTAssertNotNil(refreshed?.errorMessage)
    }

    func testMentionSearchShowsKnownFilesBeforeTheHostAnswers() async {
        let engine = GatedComposerEngineDouble()
        let store = makeStore(engine: engine)
        await engine.setFiles(
            cached: WorkspaceFileSearchResult(files: [file("known.swift")]),
            final: .success(WorkspaceFileSearchResult(files: [file("known.swift"), file("found.swift")]))
        )
        var shown: [[String]] = []
        let search = Task {
            await store.searchWorkspaceFilesForMention(query: "", workspaceUri: workspaceUri, isCloudSession: false) { partial in
                shown.append(partial.files.map(\.path))
            }
        }
        await waitUntil("known files are shown") { !shown.isEmpty }
        XCTAssertEqual(shown.first, ["known.swift"])
        await engine.openGate()
        let result = await search.value
        XCTAssertEqual(result.files.map(\.path), ["known.swift", "found.swift"])
    }

    func testWithoutAWorkspaceTheProjectFoldersComeFirst() async {
        let engine = GatedComposerEngineDouble()
        let store = makeStore(engine: engine)
        store.workspaces = [
            WorkspaceInfo(workspaceUri: "file:///Users/dev/repo-a", displayName: "repo-a"),
            WorkspaceInfo(workspaceUri: "file:///Users/dev/repo-b", displayName: "repo-b")
        ]
        await engine.openGate()
        await engine.setFiles(cached: nil, final: .success(WorkspaceFileSearchResult(files: [file("found.swift")])))
        var firstRows: [WorkspaceFileSearchItem] = []
        let found = await store.searchWorkspaceFilesForMention(query: "", workspaceUri: "", isCloudSession: false) { partial in
            if firstRows.isEmpty { firstRows = partial.files }
        }
        XCTAssertTrue(firstRows.contains { $0.displayName == "repo-a/" })
        XCTAssertTrue(firstRows.allSatisfy(\.isDirectory))
        XCTAssertEqual(found.files.map(\.path), firstRows.map(\.path) + ["found.swift"])

        await engine.setFiles(cached: nil, final: .failure(offline))
        let failed = await store.searchWorkspaceFilesForMention(query: "", workspaceUri: "", isCloudSession: false) { _ in }
        XCTAssertEqual(failed.files, firstRows)
        XCTAssertNil(failed.errorMessage)
    }

    func testClosedMentionListGetsNoMoreRows() async {
        let engine = GatedComposerEngineDouble()
        let store = makeStore(engine: engine)
        await engine.setFiles(cached: nil, final: .success(WorkspaceFileSearchResult(files: [file("late.swift")])))
        var shown: [[String]] = []
        let search = Task {
            await store.searchWorkspaceFilesForMention(query: "", workspaceUri: workspaceUri, isCloudSession: false) { partial in
                shown.append(partial.files.map(\.path))
            }
        }
        for _ in 0..<20 { await Task.yield() }
        search.cancel()
        await engine.openGate()
        _ = await search.value
        XCTAssertEqual(shown, [])
    }
}
