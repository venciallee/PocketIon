import Foundation
import XCTest
@testable import AntigravityData

private final class DesktopSkillsMockURLProtocol: URLProtocol {
    private static let lock = NSLock()
    nonisolated(unsafe) private static var _handler: ((URLRequest) throws -> (HTTPURLResponse, Data))?

    static func setHandler(_ handler: ((URLRequest) throws -> (HTTPURLResponse, Data))?) {
        lock.lock()
        _handler = handler
        lock.unlock()
    }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        Self.lock.lock()
        let handler = Self._handler
        Self.lock.unlock()
        guard let handler else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        do {
            let (resp, data) = try handler(request)
            client?.urlProtocol(self, didReceive: resp, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: data)
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    override func stopLoading() {}

    static func readBody(from request: URLRequest) -> Data {
        if let body = request.httpBody { return body }
        guard let stream = request.httpBodyStream else { return Data() }
        stream.open()
        defer { stream.close() }
        var data = Data()
        var buf = [UInt8](repeating: 0, count: 4096)
        while stream.hasBytesAvailable {
            let read = stream.read(&buf, maxLength: buf.count)
            if read > 0 { data.append(buf, count: read) } else { break }
        }
        return data
    }
}

private final class SafeRecordedBodies: @unchecked Sendable {
    private let lock = NSLock()
    private var entries: [(method: String, body: [String: Any])] = []

    func append(method: String, body: [String: Any]) {
        lock.lock()
        entries.append((method, body))
        lock.unlock()
    }

    var snapshot: [(method: String, body: [String: Any])] {
        lock.lock()
        defer { lock.unlock() }
        return entries
    }
}

private actor SlashSwitchKmpEngineDouble: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "SlashSwitchKmpEngineDouble" }
    nonisolated var hasActiveBackendClient: Bool { true }
    nonisolated var isSummaryStreamHealthy: Bool { true }
    nonisolated var supportsNativeCustomizations: Bool { true }

    private let commandsByHostId: [String: [SlashCommandItem]]
    private var fetchHistory: [String] = []

    init(commandsByHostId: [String: [SlashCommandItem]]) {
        self.commandsByHostId = commandsByHostId
    }

    func recordedFetchHostIds() -> [String] {
        fetchHistory
    }

    func fetchSlashCommands(
        workspaceUris: [String],
        cascadeId: String?,
        instanceUuidOverride: String?
    ) async throws -> [SlashCommandItem]? {
        let key = instanceUuidOverride ?? "default"
        fetchHistory.append(key)
        return commandsByHostId[key]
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

final class DesktopSkillsAndSlashCommandsTests: XCTestCase {
    private func makeMockSession() -> URLSession {
        let cfg = URLSessionConfiguration.ephemeral
        cfg.protocolClasses = [DesktopSkillsMockURLProtocol.self]
        return URLSession(configuration: cfg)
    }

    private func makeDirectClient(hostId: String = "host-local-1", hostname: String = "DevMac") -> AntigravityRPCClient {
        let host = RemoteHostInstance(
            instanceId: hostId,
            hostname: hostname,
            channel: .directHost,
            endpointURL: URL(string: "https://127.0.0.1:4242")!,
            isOnline: true
        )
        return AntigravityRPCClient(
            host: host,
            csrfToken: "test-csrf",
            urlSession: makeMockSession()
        )
    }

    private func jsonResponse(_ obj: Any, for request: URLRequest, status: Int = 200) throws -> (HTTPURLResponse, Data) {
        let data = try JSONSerialization.data(withJSONObject: obj, options: [])
        let resp = HTTPURLResponse(
            url: request.url ?? URL(string: "https://127.0.0.1:4242")!,
            statusCode: status,
            httpVersion: "HTTP/1.1",
            headerFields: ["Content-Type": "application/json"]
        )!
        return (resp, data)
    }

    override func tearDown() {
        DesktopSkillsMockURLProtocol.setHandler(nil)
        super.tearDown()
    }

    // MARK: - 1. Model Codable Backward Compatibility & Metadata

    func testSkillSummaryAndSlashCommandItemBackwardCompatibleCodable() throws {
        // Legacy persisted SkillSummary JSON without path / disableSlashCommand
        let legacySkillJSON = Data(#"{"name":"legacy-skill","description":"Old desc","scope":"Global","isEnabled":true}"#.utf8)
        let decodedSkill = try JSONDecoder().decode(SkillSummary.self, from: legacySkillJSON)
        XCTAssertEqual(decodedSkill.name, "legacy-skill")
        XCTAssertNil(decodedSkill.path)
        XCTAssertFalse(decodedSkill.disableSlashCommand)

        // New SkillSummary round-trip
        let fullSkill = SkillSummary(
            name: "gemini-app",
            description: "Delegate coding to Gemini Mac App",
            scope: "Global",
            isEnabled: true,
            path: "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md",
            disableSlashCommand: false
        )
        let encodedSkill = try JSONEncoder().encode(fullSkill)
        let roundTrippedSkill = try JSONDecoder().decode(SkillSummary.self, from: encodedSkill)
        XCTAssertEqual(roundTrippedSkill, fullSkill)

        // Legacy SlashCommandItem JSON without new metadata fields
        let legacyCmdJSON = Data(#"{"command":"/plan","title":"Plan","summary":"Draft a plan","icon":"commandPlan"}"#.utf8)
        let decodedCmd = try JSONDecoder().decode(SlashCommandItem.self, from: legacyCmdJSON)
        XCTAssertEqual(decodedCmd.command, "/plan")
        XCTAssertNil(decodedCmd.slashCommandType)
        XCTAssertNil(decodedCmd.definitionPath)
        XCTAssertNil(decodedCmd.modelFacingText)
        XCTAssertNil(decodedCmd.wireName)
        XCTAssertEqual(decodedCmd.resolvedWireName, "plan")
        XCTAssertNil(decodedCmd.resolvedModelFacingText)

        // Skill SlashCommandItem computes fallback <SKILL> modelFacingText
        let skillCmd = SlashCommandItem(
            command: "/gemini-app",
            title: "Gemini App",
            summary: "Delegate coding to Gemini Mac App",
            icon: .commandCustomSkill,
            category: .customSkill,
            slashCommandType: "SLASH_COMMAND_TYPE_SKILL",
            definitionPath: "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md",
            modelFacingText: nil,
            wireName: "gemini-app"
        )
        XCTAssertEqual(
            skillCmd.resolvedModelFacingText,
            "<SKILL>The user requested you read and use the \"gemini-app\" skill. The path to the skill file is:\n/Users/dev/.gemini/config/skills/gemini-app/SKILL.md</SKILL>"
        )

        // Explicit server modelFacingText wins over fallback
        var explicitCmd = skillCmd
        explicitCmd.modelFacingText = "<SKILL>Server override text</SKILL>"
        XCTAssertEqual(explicitCmd.resolvedModelFacingText, "<SKILL>Server override text</SKILL>")

        // Round-trip new SlashCommandItem fields
        let encodedCmd = try JSONEncoder().encode(explicitCmd)
        let roundTrippedCmd = try JSONDecoder().decode(SlashCommandItem.self, from: encodedCmd)
        XCTAssertEqual(roundTrippedCmd, explicitCmd)
    }

    func testCommandsPreservesSkillMetadataAndSkipsDisableSlashCommand() {
        let skills = [
            SkillSummary(
                name: "gemini-app",
                description: "Gemini Mac App delegation",
                scope: "Global",
                isEnabled: true,
                path: "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md",
                disableSlashCommand: false
            ),
            SkillSummary(
                name: "generative_ui",
                description: "Built-in generative UI skill",
                scope: "Built-in",
                isEnabled: true,
                path: "/Users/dev/.gemini/antigravity/builtin/skills/generative_ui/SKILL.md",
                disableSlashCommand: false
            ),
            SkillSummary(
                name: "internal-hidden",
                description: "Hidden from slash menu",
                scope: "Workspace",
                isEnabled: true,
                path: "/Users/dev/repo/.agents/skills/internal-hidden/SKILL.md",
                disableSlashCommand: true
            ),
            SkillSummary(
                name: "switched-off",
                description: "Disabled skill",
                scope: "Workspace",
                isEnabled: false
            )
        ]

        let cmds = SlashCommandItem.commands(isRemoteAgent: false, customSkills: skills)
        let geminiCmd = cmds.first(where: { $0.command == "/gemini-app" })
        XCTAssertNotNil(geminiCmd)
        XCTAssertEqual(geminiCmd?.slashCommandType, "SLASH_COMMAND_TYPE_SKILL")
        XCTAssertEqual(geminiCmd?.definitionPath, "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md")
        XCTAssertEqual(geminiCmd?.wireName, "gemini-app")
        XCTAssertFalse(cmds.contains(where: { $0.command == "/internal-hidden" }))
        XCTAssertFalse(cmds.contains(where: { $0.command == "/switched-off" }))

        // Existing built-in base command (/generative_ui) is enriched with path/type/wireName from customSkills
        let genUiCmd = cmds.first(where: { $0.command == "/generative_ui" })
        XCTAssertEqual(genUiCmd?.definitionPath, "/Users/dev/.gemini/antigravity/builtin/skills/generative_ui/SKILL.md")
        XCTAssertEqual(genUiCmd?.slashCommandType, "SLASH_COMMAND_TYPE_SKILL")
        XCTAssertEqual(genUiCmd?.wireName, "generative_ui")
    }

    // MARK: - 2. Mid-Message `/` Trigger & Path Rejection

    func testMidMessageSlashTriggerAndPathRejection() {
        // Start of draft
        let startCtx = SlashCommandItem.activeSlashContext(in: "/gem")
        XCTAssertEqual(startCtx?.query, "gem")
        XCTAssertEqual(startCtx?.tokenStartIndex, "/gem".startIndex)

        // Mid-message after whitespace
        let midDraft = "check /gem"
        let midCtx = SlashCommandItem.activeSlashContext(in: midDraft)
        XCTAssertNotNil(midCtx)
        XCTAssertEqual(midCtx?.query, "gem")
        XCTAssertEqual(midDraft[midCtx!.tokenStartIndex...], "/gem")

        // Filtering & applySelection mid-message
        let customSkills = [
            SkillSummary(
                name: "gemini-app",
                description: "Gemini App",
                scope: "Global",
                path: "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md"
            )
        ]
        let midMatches = SlashCommandItem.filterForDraft(midDraft, isRemoteAgent: false, customSkills: customSkills)
        XCTAssertEqual(midMatches.first?.command, "/gemini-app")
        XCTAssertEqual(
            SlashCommandItem.applySelection(midMatches[0], toDraft: midDraft),
            "check /gemini-app "
        )

        // Client actions (/new, /model, /permissions, /feedback) must NOT trigger mid-message
        let midClientMatches = SlashCommandItem.filterForDraft("please check /mo", isRemoteAgent: false)
        XCTAssertFalse(midClientMatches.contains(where: { $0.executionKind == .clientAction }))

        // Paths and URLs must NEVER trigger
        XCTAssertNil(SlashCommandItem.activeSlashContext(in: "apps/ios/App"))
        XCTAssertNil(SlashCommandItem.activeSlashContext(in: "fix apps/ios/App"))
        XCTAssertNil(SlashCommandItem.activeSlashContext(in: "/Users/dev/foo"))
        XCTAssertNil(SlashCommandItem.activeSlashContext(in: "open /Users/dev/foo"))
        XCTAssertNil(SlashCommandItem.activeSlashContext(in: "//comment"))
        XCTAssertNil(SlashCommandItem.activeSlashContext(in: "https://example.com/foo"))
        XCTAssertNil(SlashCommandItem.activeSlashContext(in: "check /gem "))
        XCTAssertNil(SlashCommandItem.activeSlashContext(in: "/plan fix auth"))

        // Composable chaining still works and excludes preceding command
        let chainDraft = "please /plan /gr"
        let chainCtx = SlashCommandItem.activeSlashContext(in: chainDraft)
        XCTAssertEqual(chainCtx?.query, "gr")
        XCTAssertEqual(chainCtx?.precedingCommands, ["/plan"])
    }

    // MARK: - 3. Capability Registry, Read Policy & Non-Critical Metadata Registration

    func testGetAllSkillsRegisteredConsistently() {
        XCTAssertTrue(HostCapability.customizationsCatalog.rpcMethods.contains("GetAllSkills"))
        XCTAssertEqual(HostCapability.capability(forMethod: "GetAllSkills"), .customizationsCatalog)
        XCTAssertTrue(HostCapability.allRegisteredMethods.contains("GetAllSkills"))
        XCTAssertTrue(ReadRequestPolicy.isWhitelistedReadOnlyMethod("GetAllSkills"))
        XCTAssertTrue(AntigravityRPCClient.nonCriticalMetadataRpcMethods.contains("GetAllSkills"))
    }

    // MARK: - 4. GetAllSkills & GetSlashCommands Parsing + Parallel RPC Fetching

    func testParseGetAllSkillsAndGetSlashCommandsMetadata() {
        let skillsResp: [String: JSONValue] = [
            "skills": .array([
                .object([
                    "name": .string("gemini-app"),
                    "displayName": .string("Gemini App"),
                    "description": .string("Delegate coding to Gemini Mac App"),
                    "path": .string("/Users/dev/.gemini/config/skills/gemini-app/SKILL.md"),
                    "scope": .string("WORKFLOW_SCOPE_GLOBAL"),
                    "isBuiltin": .bool(false),
                    "disableSlashCommand": .bool(false)
                ]),
                .object([
                    "name": .string("generative_ui"),
                    "description": .string("Render rich interactive HTML widgets"),
                    "path": .string("/Users/dev/.gemini/antigravity/builtin/skills/generative_ui/SKILL.md"),
                    "isBuiltin": .bool(true),
                    "disableSlashCommand": .bool(false)
                ]),
                .object([
                    "name": .string("hidden-internal-skill"),
                    "description": .string("Should stay hidden in slash menu"),
                    "path": .string("/Users/dev/repo/.agents/skills/hidden/SKILL.md"),
                    "disableSlashCommand": .bool(true)
                ])
            ])
        ]

        let parsed = AntigravityRPCClient.parseGetAllSkillsResponse(skillsResp)
        XCTAssertEqual(parsed.skills.count, 3)
        XCTAssertEqual(parsed.skills[0].name, "gemini-app")
        XCTAssertEqual(parsed.skills[0].scope, "Global")
        XCTAssertEqual(parsed.skills[0].path, "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md")
        XCTAssertFalse(parsed.skills[0].disableSlashCommand)
        XCTAssertEqual(parsed.skills[1].scope, "Built-in")
        XCTAssertTrue(parsed.skills[2].disableSlashCommand)

        XCTAssertEqual(parsed.slashCommands.map(\.command), ["/gemini-app", "/generative_ui"])
        XCTAssertEqual(parsed.slashCommands[0].title, "Gemini App")
        XCTAssertEqual(parsed.slashCommands[0].slashCommandType, "SLASH_COMMAND_TYPE_SKILL")
        XCTAssertEqual(parsed.slashCommands[0].wireName, "gemini-app")
        XCTAssertEqual(parsed.slashCommands[0].definitionPath, "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md")
        XCTAssertTrue(parsed.slashCommands[1].isBuiltInSkill)

        let slashResp: [String: JSONValue] = [
            "commands": .array([
                .object([
                    "info": .object([
                        "name": .string("codex-computer-use"),
                        "displayName": .string("Codex Computer Use"),
                        "type": .string("SLASH_COMMAND_TYPE_SKILL"),
                        "definitionPath": .string("/Users/dev/.gemini/config/skills/codex-computer-use/SKILL.md"),
                        "modelFacingText": .string("<SKILL>Custom server model-facing text</SKILL>")
                    ]),
                    "description": .string("Desktop UI automation skill")
                ])
            ])
        ]
        let parsedSlash = AntigravityRPCClient.parseGetSlashCommandsResponse(slashResp)
        XCTAssertEqual(parsedSlash.count, 1)
        XCTAssertEqual(parsedSlash[0].command, "/codex-computer-use")
        XCTAssertEqual(parsedSlash[0].wireName, "codex-computer-use")
        XCTAssertEqual(parsedSlash[0].slashCommandType, "SLASH_COMMAND_TYPE_SKILL")
        XCTAssertEqual(parsedSlash[0].definitionPath, "/Users/dev/.gemini/config/skills/codex-computer-use/SKILL.md")
        XCTAssertEqual(parsedSlash[0].modelFacingText, "<SKILL>Custom server model-facing text</SKILL>")
    }

    func testFetchCustomizationsCatalogMergesStandaloneAndPluginSkills() async throws {
        let client = makeDirectClient()
        DesktopSkillsMockURLProtocol.setHandler { request in
            let path = request.url?.path ?? ""
            if path.hasSuffix("/GetAllCustomAgentConfigs") {
                return try self.jsonResponse(["customAgentConfigs": []], for: request)
            }
            if path.hasSuffix("/GetAllSkills") {
                return try self.jsonResponse([
                    "skills": [
                        [
                            "name": "gemini-app",
                            "description": "Standalone Gemini App skill",
                            "path": "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md",
                            "scope": "GLOBAL"
                        ],
                        [
                            "name": "shared-skill",
                            "description": "Standalone version with path",
                            "path": "/Users/dev/.agents/skills/shared-skill/SKILL.md",
                            "scope": "WORKSPACE"
                        ]
                    ]
                ], for: request)
            }
            if path.hasSuffix("/GetAllPlugins") {
                return try self.jsonResponse([
                    "plugins": [
                        [
                            "id": "demo-plugin",
                            "name": "Demo Plugin",
                            "isEnabled": true,
                            "skills": [
                                [
                                    "name": "shared-skill",
                                    "description": "Plugin version without path"
                                ],
                                [
                                    "name": "plugin-only-skill",
                                    "description": "Only inside plugin",
                                    "path": "/Users/dev/.gemini/plugins/demo/skills/plugin-only/SKILL.md"
                                ]
                            ]
                        ]
                    ]
                ], for: request)
            }
            return try self.jsonResponse([:], for: request, status: 404)
        }

        let catalog = try await client.fetchCustomizationsCatalog(workspaceUris: ["file:///Users/dev/repo"])
        XCTAssertEqual(catalog.skills.map(\.name), ["gemini-app", "shared-skill", "plugin-only-skill"])
        XCTAssertEqual(
            catalog.skills.first(where: { $0.name == "shared-skill" })?.path,
            "/Users/dev/.agents/skills/shared-skill/SKILL.md"
        )
        XCTAssertEqual(
            catalog.skills.first(where: { $0.name == "plugin-only-skill" })?.path,
            "/Users/dev/.gemini/plugins/demo/skills/plugin-only/SKILL.md"
        )
    }

    func testFetchSlashCommandsMergesInExactPriorityOrder() async throws {
        let client = makeDirectClient()
        DesktopSkillsMockURLProtocol.setHandler { request in
            let path = request.url?.path ?? ""
            if path.hasSuffix("/GetSlashCommands") {
                return try self.jsonResponse([
                    "commands": [
                        [
                            "info": [
                                "name": "plan",
                                "type": "SLASH_COMMAND_TYPE_SYSTEM",
                                "displayName": "Implementation Plan"
                            ],
                            "description": "Server plan"
                        ],
                        [
                            "info": [
                                "name": "gemini-app",
                                "type": "SLASH_COMMAND_TYPE_SKILL"
                            ],
                            "description": "From GetSlashCommands without path"
                        ]
                    ]
                ], for: request)
            }
            if path.hasSuffix("/GetAllWorkflows") {
                return try self.jsonResponse([
                    "workflows": [
                        [
                            "name": "release-check",
                            "description": "Run release checks",
                            "disableSlashCommand": false
                        ]
                    ]
                ], for: request)
            }
            if path.hasSuffix("/ListMcpPrompts") {
                return try self.jsonResponse([
                    "prompts": [
                        [
                            "serverName": "docs",
                            "name": "summarize",
                            "title": "Summarize Docs",
                            "description": "Summarize project docs"
                        ]
                    ]
                ], for: request)
            }
            return try self.jsonResponse([:], for: request, status: 404)
        }

        let merged = try await client.fetchSlashCommands(workspaceUris: ["file:///Users/dev/repo"])
        XCTAssertEqual(
            merged?.map(\.command),
            ["/plan", "/gemini-app", "/release-check", "/summarize"]
        )
    }

    func testMergeKeepsTheLightDescriptionAndFillsInTheMissingPath() {
        func item(_ summary: String, path: String?) -> SlashCommandItem {
            SlashCommandItem(
                command: "/gemini-app",
                title: "Gemini App",
                summary: summary,
                icon: .commandCustomSkill,
                category: .customSkill,
                definitionPath: path
            )
        }
        let merged = AntigravityRPCClient.mergeLiveSlashCommands(
            slashCommands: [item("Light", path: nil)],
            skills: [item("Full", path: "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md")],
            workflows: [],
            mcpPrompts: []
        )
        XCTAssertEqual(merged.map(\.summary), ["Light"])
        XCTAssertEqual(merged.first?.definitionPath, "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md")
    }

    /// `GetAllSkills` sends the full text of every skill, so `/` asks for it only when the computer has no light list.
    func testOpeningTheSlashListAsksForTheFullSkillListOnlyWhenTheComputerHasNoLightOne() async throws {
        let cases: [(name: String, status: Int, light: String, full: Int, plugins: Int)] = [
            ("light list", 200, #"{"commands":[{"info":{"name":"shared","type":"SLASH_COMMAND_TYPE_SKILL"}}]}"#, 0, 0),
            ("light list without skills", 200, #"{"commands":[]}"#, 1, 0),
            ("refused", 500, #"{"code":"unknown","message":"plan model not specified"}"#, 1, 0),
            ("not implemented", 501, #"{"code":"unimplemented"}"#, 1, 0),
            ("timeout", 504, "timeout", 0, 0),
            ("unavailable", 503, "unavailable", 0, 0),
            ("refused through the relay", 500, #"[2,"Unknown Error."]"#, 1, 0),
            ("deadline", 500, #"[4,"context deadline exceeded"]"#, 0, 0),
            ("reset", 500, #"{"code":"unknown","message":"read tcp: connection reset by peer"}"#, 0, 0),
            ("cut off", 500, #"{"code":"unknown","message":"unexpected EOF"}"#, 0, 0),
            ("not registered", 400, #"{"error":"INSTANCE_NOT_REGISTERED"}"#, 0, 0)
        ]
        for example in cases {
            let lock = NSLock()
            nonisolated(unsafe) var calls: [String: Int] = [:]
            DesktopSkillsMockURLProtocol.setHandler { request in
                let method = request.url?.lastPathComponent ?? ""
                lock.withLock { calls[method, default: 0] += 1 }
                if method == "GetSlashCommands" {
                    let response = HTTPURLResponse(
                        url: request.url!,
                        statusCode: example.status,
                        httpVersion: nil,
                        headerFields: ["Content-Type": "application/json"]
                    )!
                    return (response, Data(example.light.utf8))
                }
                if method == "GetAllSkills" {
                    return try self.jsonResponse(["skills": [["name": "full", "description": "Full"]]], for: request)
                }
                return try self.jsonResponse([:], for: request)
            }

            let result = try await makeDirectClient().fetchSlashCommandsDetailed(
                workspaceUris: ["file:///Users/dev/repo"],
                userInitiated: true
            )

            let counted = lock.withLock { calls }
            XCTAssertEqual(counted["GetAllSkills", default: 0], example.full, example.name)
            XCTAssertEqual(counted["GetAllPlugins", default: 0], example.plugins, example.name)
            XCTAssertEqual(result.hasPartialPrimaryFailure, example.status != 200, example.name)
        }
    }

    // MARK: - 5. Structured SlashCommandScopeItem Wire Encoding

    func testSlashCommandPromptEncoderAndSendUserCascadeMessageWireFormat() async throws {
        let known: [SlashCommandItem] = [
            SlashCommandItem(
                command: "/gemini-app",
                title: "Gemini App",
                summary: "Delegate coding to Gemini Mac App",
                icon: .commandCustomSkill,
                category: .customSkill,
                slashCommandType: "SLASH_COMMAND_TYPE_SKILL",
                definitionPath: "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md",
                modelFacingText: nil,
                wireName: "gemini-app"
            ),
            SlashCommandItem(
                command: "/generative_ui",
                title: "Generative UI",
                summary: "Render interactive widgets",
                icon: .commandGenerativeUI,
                category: .customSkill,
                isBuiltInSkill: true,
                slashCommandType: "SLASH_COMMAND_TYPE_SKILL",
                definitionPath: "/Users/dev/.gemini/antigravity/builtin/skills/generative_ui/SKILL.md",
                modelFacingText: nil,
                wireName: "generative_ui"
            ),
            SlashCommandItem(
                command: "/codex-computer-use",
                title: "Codex Computer Use",
                summary: "Computer use automation",
                icon: .commandCustomSkill,
                category: .customSkill,
                slashCommandType: "SLASH_COMMAND_TYPE_SKILL",
                definitionPath: "/Users/dev/.gemini/config/skills/codex-computer-use/SKILL.md",
                modelFacingText: "<SKILL>Explicit computer-use text</SKILL>",
                wireName: "codex-computer-use"
            ),
            SlashCommandItem(
                command: "/new",
                title: "New Conversation",
                summary: "Client action",
                icon: .commandNewChat,
                category: .appAndCLI,
                executionKind: .clientAction
            ),
            SlashCommandItem(
                command: "/feedback",
                title: "Report an issue",
                summary: "PocketIon local command",
                icon: .commandFeedback,
                category: .pocketIon,
                executionKind: .clientAction
            )
        ]

        // Plain prompt with no matches (including path & clientAction & pocketIon) emits single text item unchanged
        let plainEncoded = SlashCommandPromptEncoder.encodeMessageItems(
            message: "Inspect /Users/dev/repo and /new and /feedback",
            knownSlashCommands: known
        )
        XCTAssertEqual(
            plainEncoded.items,
            [.object(["text": .string("Inspect /Users/dev/repo and /new and /feedback")])]
        )
        XCTAssertTrue(plainEncoded.matchedCommandNamesLowercased.isEmpty)

        // Multi-skill prompt over real sendUserCascadeMessage wire body + attachment dedup & enrichment
        let recorded = SafeRecordedBodies()
        let client = makeDirectClient()
        DesktopSkillsMockURLProtocol.setHandler { request in
            let bodyData = DesktopSkillsMockURLProtocol.readBody(from: request)
            let jsonObj = (try? JSONSerialization.jsonObject(with: bodyData)) as? [String: Any] ?? [:]
            let method = request.url?.lastPathComponent ?? ""
            recorded.append(method: method, body: jsonObj)
            return try self.jsonResponse([:], for: request)
        }

        let duplicateInlineChip = ComposerAttachmentChip(
            kind: .skill,
            label: "/gemini-app",
            targetUri: "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md"
        )
        let extraSkillChip = ComposerAttachmentChip(
            kind: .skill,
            label: "extra-skill",
            targetUri: "/Users/dev/.agents/skills/extra-skill/SKILL.md"
        )

        try await client.sendUserCascadeMessage(
            cascadeId: "cas-live-1",
            message: "Run /gemini-app /generative_ui /codex-computer-use now",
            attachments: [duplicateInlineChip, extraSkillChip],
            modelId: "MODEL_PLACEHOLDER_M37",
            knownSlashCommands: known
        )

        let sendRecord = try XCTUnwrap(recorded.snapshot.first(where: { $0.method == "SendUserCascadeMessage" }))
        let items = try XCTUnwrap(sendRecord.body["items"] as? [[String: Any]])
        // Expected sequence:
        // 0: {"text": "Run "}
        // 1: slashCommand gemini-app
        // 2: {"text": " "}
        // 3: slashCommand generative_ui
        // 4: {"text": " "}
        // 5: slashCommand codex-computer-use
        // 6: {"text": " now"}
        // 7: slashCommand extra-skill (duplicateInlineChip for gemini-app is deduped!)
        XCTAssertEqual(items.count, 8)
        XCTAssertEqual(items[0]["text"] as? String, "Run ")
        XCTAssertEqual(items[2]["text"] as? String, " ")
        XCTAssertEqual(items[4]["text"] as? String, " ")
        XCTAssertEqual(items[6]["text"] as? String, " now")

        func slashInfo(at index: Int) -> [String: Any]? {
            ((items[index]["item"] as? [String: Any])?["slashCommand"] as? [String: Any])?["info"] as? [String: Any]
        }

        let info1 = try XCTUnwrap(slashInfo(at: 1))
        XCTAssertEqual(info1["name"] as? String, "gemini-app")
        XCTAssertEqual(info1["type"] as? String, "SLASH_COMMAND_TYPE_SKILL")
        XCTAssertEqual(info1["definitionPath"] as? String, "/Users/dev/.gemini/config/skills/gemini-app/SKILL.md")
        XCTAssertEqual(info1["displayName"] as? String, "Gemini App")
        XCTAssertEqual(
            info1["modelFacingText"] as? String,
            "<SKILL>The user requested you read and use the \"gemini-app\" skill. The path to the skill file is:\n/Users/dev/.gemini/config/skills/gemini-app/SKILL.md</SKILL>"
        )

        let info3 = try XCTUnwrap(slashInfo(at: 3))
        XCTAssertEqual(info3["name"] as? String, "generative_ui")
        XCTAssertEqual(info3["type"] as? String, "SLASH_COMMAND_TYPE_SKILL")
        XCTAssertEqual(info3["definitionPath"] as? String, "/Users/dev/.gemini/antigravity/builtin/skills/generative_ui/SKILL.md")

        let info5 = try XCTUnwrap(slashInfo(at: 5))
        XCTAssertEqual(info5["name"] as? String, "codex-computer-use")
        XCTAssertEqual(info5["modelFacingText"] as? String, "<SKILL>Explicit computer-use text</SKILL>")

        let info7 = try XCTUnwrap(slashInfo(at: 7))
        XCTAssertEqual(info7["name"] as? String, "extra-skill")
        XCTAssertEqual(info7["type"] as? String, "SLASH_COMMAND_TYPE_SKILL")
        XCTAssertEqual(info7["definitionPath"] as? String, "/Users/dev/.agents/skills/extra-skill/SKILL.md")
        XCTAssertEqual(
            info7["modelFacingText"] as? String,
            "<SKILL>The user requested you read and use the \"extra-skill\" skill. The path to the skill file is:\n/Users/dev/.agents/skills/extra-skill/SKILL.md</SKILL>"
        )

        // Trailing punctuation parity (`use /gemini-app, please!`) preserves `, please!` in trailing text
        let punctEncoded = SlashCommandPromptEncoder.encodeMessageItems(
            message: "use /gemini-app, please!",
            knownSlashCommands: known
        )
        XCTAssertEqual(punctEncoded.items.count, 3)
        XCTAssertEqual(punctEncoded.items[0], .object(["text": .string("use ")]))
        XCTAssertEqual(
            punctEncoded.items[1].objectValue?["item"]?.objectValue?["slashCommand"]?.objectValue?["info"]?.objectValue?["name"]?.stringValue,
            "gemini-app"
        )
        XCTAssertEqual(punctEncoded.items[2], .object(["text": .string(", please!")]))

        // `file://` URI chip normalization strips `file://` scheme into filesystem path
        let fileUriChip = ComposerAttachmentChip(
            kind: .skill,
            label: "file-uri-skill",
            targetUri: "file:///Users/dev/.agents/skills/file-uri-skill/SKILL.md"
        )
        var emittedSet = Set<String>()
        let fileUriScope = try XCTUnwrap(
            SlashCommandPromptEncoder.makeAttachmentSlashCommandScopeItem(
                chip: fileUriChip,
                knownSlashCommands: [],
                alreadyEmittedLowercased: &emittedSet
            )
        )
        let fileUriInfo = try XCTUnwrap(
            fileUriScope.objectValue?["item"]?.objectValue?["slashCommand"]?.objectValue?["info"]?.objectValue
        )
        XCTAssertEqual(fileUriInfo["definitionPath"]?.stringValue, "/Users/dev/.agents/skills/file-uri-skill/SKILL.md")
        XCTAssertEqual(
            fileUriInfo["modelFacingText"]?.stringValue,
            "<SKILL>The user requested you read and use the \"file-uri-skill\" skill. The path to the skill file is:\n/Users/dev/.agents/skills/file-uri-skill/SKILL.md</SKILL>"
        )

        // buildLookup registers wireName and backfills missing metadata on duplicate keys
        let bareDup = SlashCommandItem(
            command: "/wire-alias-cmd",
            title: "Wire Alias",
            summary: "Bare entry",
            icon: .commandCustomSkill,
            category: .customSkill,
            wireName: "canonical-wire-name"
        )
        let richDup = SlashCommandItem(
            command: "/wire-alias-cmd",
            title: "Wire Alias",
            summary: "Rich entry",
            icon: .commandCustomSkill,
            category: .customSkill,
            slashCommandType: "SLASH_COMMAND_TYPE_SKILL",
            definitionPath: "/Users/dev/.agents/skills/canonical-wire-name/SKILL.md",
            modelFacingText: "<SKILL>Rich text</SKILL>",
            wireName: "canonical-wire-name"
        )
        let lookup = SlashCommandPromptEncoder.buildLookup(from: [bareDup, richDup])
        XCTAssertEqual(lookup["/wire-alias-cmd"]?.definitionPath, "/Users/dev/.agents/skills/canonical-wire-name/SKILL.md")
        XCTAssertEqual(lookup["/wire-alias-cmd"]?.modelFacingText, "<SKILL>Rich text</SKILL>")
        XCTAssertEqual(lookup["/canonical-wire-name"]?.definitionPath, "/Users/dev/.agents/skills/canonical-wire-name/SKILL.md")
    }

    // MARK: - 6. iOS SessionStore Caching, Connect Hydration & Host-Switch Refresh

    @MainActor
    func testRefreshSlashCommandsCachesByHostIdAndHydratesOnConnectAndHostSwitch() async throws {
        let hostA = RemoteHostInstance(
            instanceId: "host-a",
            hostname: "DevMac-A",
            channel: .directHost,
            endpointURL: URL(string: "https://127.0.0.1:4242")!,
            isOnline: true
        )
        let hostB = RemoteHostInstance(
            instanceId: "host-b",
            hostname: "DevMac-B",
            channel: .directHost,
            endpointURL: URL(string: "https://127.0.0.1:4242")!,
            isOnline: true
        )

        let client = makeDirectClient(hostId: "host-a", hostname: "DevMac-A")
        let fetchCountLock = NSLock()
        nonisolated(unsafe) var getAllSkillsCalls = 0

        DesktopSkillsMockURLProtocol.setHandler { request in
            let path = request.url?.path ?? ""
            if path.hasSuffix("/GetAllSkills") {
                fetchCountLock.lock()
                getAllSkillsCalls += 1
                let callNum = getAllSkillsCalls
                fetchCountLock.unlock()
                let skillName = callNum == 1 ? "gemini-app" : "codex-computer-use"
                return try self.jsonResponse([
                    "skills": [
                        [
                            "name": skillName,
                            "description": "Skill #\(callNum)",
                            "path": "/Users/dev/.gemini/config/skills/\(skillName)/SKILL.md"
                        ]
                    ]
                ], for: request)
            }
            if path.hasSuffix("/GetSlashCommands") {
                return try self.jsonResponse(["commands": []], for: request)
            }
            if path.hasSuffix("/GetAllWorkflows") {
                return try self.jsonResponse(["workflows": []], for: request)
            }
            if path.hasSuffix("/ListMcpPrompts") {
                return try self.jsonResponse(["prompts": []], for: request)
            }
            return try self.jsonResponse([:], for: request)
        }

        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.hosts = [hostA, hostB]
        store.activeHost = hostA
        store.rpcClient = client
        store.liveSlashCommands = nil
        store.cachedSlashCommandsByHostId.removeAll()

        // 1. Connecting asks for no skills. Opening `/` does, and caches them for host-a.
        let handshake = BackendHandshakeResult(
            latencyMs: 12,
            workspaces: [WorkspaceInfo(workspaceUri: "file:///Users/dev/repo", displayName: "repo")],
            summaries: [],
            serverVersion: "2.38.0",
            resolvedHostname: hostA.hostname,
            resolvedInstanceUuid: hostA.instanceId,
            isSelectedHostOnline: true,
            initialSyncCompleted: true,
            targetLatencyMs: 12
        )
        store.applyVerifiedLiveConnection(host: hostA, client: client, handshake: handshake)

        try await Task.sleep(nanoseconds: 300_000_000)
        XCTAssertEqual(fetchCountLock.withLock { getAllSkillsCalls }, 0)
        await store.refreshSlashCommands(workspaceUris: ["file:///Users/dev/repo"], userInitiated: true)

        XCTAssertEqual(store.liveSlashCommands?.map(\.command), ["/gemini-app"])
        XCTAssertEqual(store.cachedSlashCommandsByHostId["host-a"]?.map(\.command), ["/gemini-app"])

        // 2. Attach KMP double and switch to host-b (cache miss) -> clears host-a's liveSlashCommands immediately,
        //    and loads host-b only when `/` is opened there.
        let hostBSkill = SlashCommandItem(
            command: "/codex-computer-use",
            title: "Codex Computer Use",
            summary: "Desktop computer use",
            icon: .commandCustomSkill,
            category: .customSkill,
            slashCommandType: "SLASH_COMMAND_TYPE_SKILL",
            definitionPath: "/Users/dev/.gemini/config/skills/codex-computer-use/SKILL.md",
            wireName: "codex-computer-use"
        )
        let kmpDouble = SlashSwitchKmpEngineDouble(commandsByHostId: ["host-b": [hostBSkill]])
        store.kmpEngine = kmpDouble

        store.selectHostScope(.localHost(id: "host-b", name: "DevMac-B"))
        XCTAssertNil(store.liveSlashCommands)
        try await Task.sleep(nanoseconds: 80_000_000)
        let fetchedHostsAfterSwitch = await kmpDouble.recordedFetchHostIds()
        XCTAssertEqual(fetchedHostsAfterSwitch, [])
        await store.refreshSlashCommands(instanceUuidOverride: "host-b", userInitiated: true)

        XCTAssertEqual(store.cachedSlashCommandsByHostId["host-b"]?.map(\.command), ["/codex-computer-use"])
        XCTAssertEqual(store.liveSlashCommands?.map(\.command), ["/codex-computer-use"])
        let fetchedHosts = await kmpDouble.recordedFetchHostIds()
        XCTAssertEqual(fetchedHosts, ["host-b"])

        // 3. Switch back to host-a (cache hit) -> restores host-a's cached slash commands immediately without refetching
        store.selectHostScope(.localHost(id: "host-a", name: "DevMac-A"))
        XCTAssertEqual(store.liveSlashCommands?.map(\.command), ["/gemini-app"])
        try await Task.sleep(nanoseconds: 80_000_000)
        let fetchedHostsAfterCacheHit = await kmpDouble.recordedFetchHostIds()
        XCTAssertEqual(fetchedHostsAfterCacheHit, ["host-b"])
    }

    @MainActor
    func testEmptyAuxiliaryResponsesNeverPoisonLiveSlashCommandsAndWorkspaceSwitchMarksRefreshNeeded() async throws {
        let client = makeDirectClient(hostId: "host-retry", hostname: "DevMac-Retry")
        let lock = NSLock()
        nonisolated(unsafe) var failPrimary = true
        nonisolated(unsafe) var skillCalls = 0

        DesktopSkillsMockURLProtocol.setHandler { request in
            let path = request.url?.path ?? ""
            lock.lock()
            let shouldFail = failPrimary
            lock.unlock()

            if path.hasSuffix("/GetSlashCommands") {
                if shouldFail {
                    let resp = HTTPURLResponse(url: request.url!, statusCode: 504, httpVersion: nil, headerFields: nil)!
                    return (resp, Data("timeout".utf8))
                }
                return try self.jsonResponse(["commands": []], for: request)
            }
            if path.hasSuffix("/GetAllSkills") {
                lock.lock()
                skillCalls += 1
                lock.unlock()
                if shouldFail {
                    let resp = HTTPURLResponse(url: request.url!, statusCode: 503, httpVersion: nil, headerFields: nil)!
                    return (resp, Data("shed".utf8))
                }
                let bodyText = String(data: DesktopSkillsMockURLProtocol.readBody(from: request), encoding: .utf8) ?? ""
                let skillName = bodyText.contains("repo-b") ? "repo-b-skill" : "codex-computer-use"
                return try self.jsonResponse([
                    "skills": [
                        [
                            "name": skillName,
                            "description": "Manual PC skill",
                            "path": "/Users/dev/.gemini/config/skills/\(skillName)/SKILL.md"
                        ]
                    ]
                ], for: request)
            }
            if path.hasSuffix("/GetAllWorkflows") {
                return try self.jsonResponse(["workflows": []], for: request)
            }
            if path.hasSuffix("/ListMcpPrompts") {
                return try self.jsonResponse(["prompts": []], for: request)
            }
            return try self.jsonResponse([:], for: request)
        }

        // 1. Direct RPC returns nil (not []) when primary RPCs fail and auxiliary RPCs return empty.
        let directNil = try await client.fetchSlashCommands(workspaceUris: ["file:///Users/dev/repo-a"])
        XCTAssertNil(directNil)

        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.activeHost = RemoteHostInstance(
            instanceId: "host-retry",
            hostname: "DevMac-Retry",
            channel: .directHost,
            endpointURL: URL(string: "https://127.0.0.1:4242")!,
            isOnline: true
        )
        store.rpcClient = client
        store.liveSlashCommands = nil
        store.cachedSlashCommandsByHostId.removeAll()

        // 2. Store refresh on failed primary must NOT cache [] or lock out needsSlashCommandsRefresh.
        await store.refreshSlashCommands(workspaceUris: ["file:///Users/dev/repo-a"], force: false, userInitiated: true)
        XCTAssertNil(store.liveSlashCommands)
        XCTAssertNil(store.cachedSlashCommandsByHostId["host-retry"])
        XCTAssertTrue(store.needsSlashCommandsRefresh(workspaceUris: ["file:///Users/dev/repo-a"]))

        // 3. Recovery retry hydrates repo-a; repo-a no longer needs refresh, repo-b does.
        lock.withLock { failPrimary = false }
        await store.refreshSlashCommands(workspaceUris: ["file:///Users/dev/repo-a"], force: true, userInitiated: true)
        XCTAssertEqual(store.liveSlashCommands?.map(\.command), ["/codex-computer-use"])
        XCTAssertFalse(store.needsSlashCommandsRefresh(workspaceUris: ["file:///Users/dev/repo-a"]))
        XCTAssertTrue(store.needsSlashCommandsRefresh(workspaceUris: ["file:///Users/dev/repo-b"]))

        // 4. Switching workspace triggers lazy refresh for repo-b without force.
        await store.refreshSlashCommands(workspaceUris: ["file:///Users/dev/repo-b"], force: false, userInitiated: true)
        XCTAssertEqual(store.liveSlashCommands?.map(\.command), ["/repo-b-skill"])
        XCTAssertFalse(store.needsSlashCommandsRefresh(workspaceUris: ["file:///Users/dev/repo-b"]))
    }

    func testUserInitiatedSlashFetchBypassesMetadataSheddingWhileBackgroundRespectsIt() async throws {
        let hostUuid = "inst-swift-shed-1"
        let relayHost = RemoteHostInstance(
            instanceId: hostUuid,
            hostname: "DevMac-Relay",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com")!,
            isOnline: true
        )
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [DesktopSkillsMockURLProtocol.self]
        let session = URLSession(configuration: config)
        let client = AntigravityRPCClient(
            host: relayHost,
            sessionCookie: "SAPISID=test-sapisid",
            resolvedInstanceUuid: hostUuid,
            relayApiKey: "test-api-key",
            urlSession: session
        )
        let lock = NSLock()
        nonisolated(unsafe) var proxyCalls = 0
        DesktopSkillsMockURLProtocol.setHandler { request in
            let path = request.url?.path ?? ""
            if path.hasSuffix("/ListInstances") {
                let body = """
                [[["\(hostUuid)",["DevMac-Relay","2.38.0",true],1,[1740000000,0]]],5]
                """
                let resp = HTTPURLResponse(
                    url: request.url!,
                    statusCode: 200,
                    httpVersion: nil,
                    headerFields: ["Content-Type": "application/json+protobuf"]
                )!
                return (resp, Data(body.utf8))
            }
            if path.hasSuffix("/ProxyCommand") {
                lock.lock()
                proxyCalls += 1
                lock.unlock()
                let bodyData = DesktopSkillsMockURLProtocol.readBody(from: request)
                let bodyText = String(data: bodyData, encoding: .utf8) ?? ""
                let innerJson: String
                if bodyText.contains("/GetAllSkills") {
                    innerJson = #"{"skills":[{"name":"codex-computer-use","description":"Manual PC skill","path":"/Users/dev/.gemini/config/skills/codex-computer-use/SKILL.md"}]}"#
                } else if bodyText.contains("/GetSlashCommands") {
                    innerJson = #"{"commands":[]}"#
                } else if bodyText.contains("/GetAllWorkflows") {
                    innerJson = #"{"workflows":[]}"#
                } else {
                    innerJson = #"{"prompts":[]}"#
                }
                let b64 = Data(innerJson.utf8).base64EncodedString()
                let jspb = #"["\#(b64)",[["content-type","application/json"]]]"#
                let resp = HTTPURLResponse(
                    url: request.url!,
                    statusCode: 200,
                    httpVersion: nil,
                    headerFields: ["Content-Type": "application/json+protobuf"]
                )!
                return (resp, Data(jspb.utf8))
            }
            return try self.jsonResponse([:], for: request)
        }

        // Trip weak-network metadata shedding gate.
        await client.recordRateLimitOrOverloadHint(retryAfterSeconds: 30.0)
        let isShedding = await client.isMetadataSheddingActive()
        XCTAssertTrue(isShedding)

        // Background fetch is shed cleanly with 0 ProxyCommand calls.
        let bg = try await client.fetchSlashCommands(
            workspaceUris: ["file:///Users/dev/repo"],
            instanceUuidOverride: hostUuid,
            userInitiated: false
        )
        XCTAssertNil(bg)
        let callsAfterBg = lock.withLock { proxyCalls }
        XCTAssertEqual(callsAfterBg, 0)

        // Interactive `/` fetch bypasses shedding and hydrates PC skills.
        let interactive = try await client.fetchSlashCommands(
            workspaceUris: ["file:///Users/dev/repo"],
            instanceUuidOverride: hostUuid,
            userInitiated: true
        )
        XCTAssertEqual(interactive?.map(\.command), ["/codex-computer-use"])
        let callsAfterInteractive = lock.withLock { proxyCalls }
        XCTAssertGreaterThanOrEqual(callsAfterInteractive, 1)
    }

    @MainActor
    func testProgressiveSlashDiscoveryPluginFallbackAndPartialFailureRetry() async throws {
        let client = makeDirectClient(hostId: "host-partial", hostname: "DevMac-Partial")
        let lock = NSLock()
        nonisolated(unsafe) var failSkills = true
        nonisolated(unsafe) var capturedSlashBody: String? = nil
        nonisolated(unsafe) var partialSnapshots: [[String]] = []

        DesktopSkillsMockURLProtocol.setHandler { request in
            let path = request.url?.path ?? ""
            lock.lock()
            let shouldFailSkills = failSkills
            lock.unlock()

            if path.hasSuffix("/GetSlashCommands") {
                let bodyText = String(data: DesktopSkillsMockURLProtocol.readBody(from: request), encoding: .utf8) ?? ""
                lock.lock()
                capturedSlashBody = bodyText
                lock.unlock()
                return try self.jsonResponse([
                    "commands": [
                        [
                            "info": ["name": "plan", "type": "SLASH_COMMAND_TYPE_SYSTEM"],
                            "description": "Draft plan"
                        ]
                    ]
                ], for: request)
            }
            if path.hasSuffix("/GetAllSkills") {
                if shouldFailSkills {
                    let resp = HTTPURLResponse(url: request.url!, statusCode: 504, httpVersion: nil, headerFields: nil)!
                    return (resp, Data("timeout".utf8))
                }
                return try self.jsonResponse([
                    "skills": [
                        [
                            "name": "mobile-use",
                            "description": "Operate iOS and Android simulators",
                            "path": "/Users/dev/.gemini/config/plugins/mobile-use/skills/mobile-use/SKILL.md"
                        ]
                    ]
                ], for: request)
            }
            if path.hasSuffix("/GetAllPlugins") {
                return try self.jsonResponse([
                    "plugins": [
                        [
                            "id": "mobile-use",
                            "name": "mobile-use",
                            "isEnabled": true,
                            "skills": [
                                [
                                    "name": "mobile-use",
                                    "description": "Operate iOS and Android simulators",
                                    "path": "/Users/dev/.gemini/config/plugins/mobile-use/skills/mobile-use/SKILL.md"
                                ]
                            ]
                        ]
                    ]
                ], for: request)
            }
            if path.hasSuffix("/GetAllWorkflows") {
                return try self.jsonResponse(["workflows": []], for: request)
            }
            if path.hasSuffix("/ListMcpPrompts") {
                return try self.jsonResponse(["prompts": []], for: request)
            }
            return try self.jsonResponse([:], for: request)
        }

        // 1. Direct detailed fetch strips temp `cas-...` ID, sends `cascadeConfig`, emits partial `/plan`,
        //    falls back to `GetAllPlugins` for `/mobile-use`, and flags `hasPartialPrimaryFailure = true`.
        let partialCallback: @Sendable ([SlashCommandItem]) -> Void = { partial in
            lock.lock()
            partialSnapshots.append(partial.map(\.command))
            lock.unlock()
        }
        let detailed = try await client.fetchSlashCommandsDetailed(
            workspaceUris: ["file:///Users/dev/repo"],
            cascadeId: "cas-local-temp-1",
            userInitiated: true,
            onPartialCommands: partialCallback
        )
        let slashBody = lock.withLock { capturedSlashBody ?? "" }
        let observedPartials = lock.withLock { partialSnapshots }
        XCTAssertFalse(slashBody.contains("cas-local-temp-1"))
        XCTAssertTrue(slashBody.contains("cascadeConfig"))
        XCTAssertTrue(observedPartials.contains { $0.contains("/plan") })
        XCTAssertTrue(detailed.hasPartialPrimaryFailure)
        XCTAssertTrue(detailed.commands?.contains(where: { $0.command == "/mobile-use" }) == true)

        // 2. Store partial failure keeps `needsSlashCommandsRefresh == true`, and Retry does not wait for the
        //    failure cooldown.
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.activeHost = RemoteHostInstance(
            instanceId: "host-partial",
            hostname: "DevMac-Partial",
            channel: .directHost,
            endpointURL: URL(string: "https://127.0.0.1:4242")!,
            isOnline: true
        )
        store.rpcClient = client
        store.liveSlashCommands = nil
        store.cachedSlashCommandsByHostId.removeAll()

        await store.refreshSlashCommands(workspaceUris: ["file:///Users/dev/repo"], force: false, userInitiated: true)
        // Without a model the computer answers every request with "plan model not specified".
        let storeSlashBody = lock.withLock { capturedSlashBody ?? "" }
        XCTAssertTrue(storeSlashBody.contains("requestedModel"), storeSlashBody)
        XCTAssertTrue(storeSlashBody.contains(store.selectedModelConfig.modelId), storeSlashBody)
        XCTAssertTrue(store.lastSlashCommandsIncomplete)
        XCTAssertTrue(store.needsSlashCommandsRefresh(workspaceUris: ["file:///Users/dev/repo"]))
        XCTAssertFalse(store.isRefreshingSlashCommands)

        lock.withLock { failSkills = false }
        await store.refreshSlashCommands(workspaceUris: ["file:///Users/dev/repo"], force: true, userInitiated: true)
        XCTAssertFalse(store.lastSlashCommandsIncomplete)
        XCTAssertFalse(store.needsSlashCommandsRefresh(workspaceUris: ["file:///Users/dev/repo"]))
        XCTAssertTrue(store.liveSlashCommands?.contains(where: { $0.command == "/mobile-use" }) == true)
        XCTAssertFalse(store.isRefreshingSlashCommands)
    }
}
