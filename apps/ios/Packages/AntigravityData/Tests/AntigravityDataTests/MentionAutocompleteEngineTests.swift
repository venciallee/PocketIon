import XCTest
@testable import AntigravityData

final class MentionAutocompleteEngineTests: XCTestCase {

    func testActiveMentionContextTriggersOnBareAtAndKeywordsAndIgnoresEmails() {
        let bare = MentionAutocompleteEngine.activeMentionContext(in: "@")
        XCTAssertNotNil(bare)
        XCTAssertEqual(bare?.query, "")
        XCTAssertTrue(bare?.isBareTrigger == true)

        let mid = MentionAutocompleteEngine.activeMentionContext(in: "check @read")
        XCTAssertNotNil(mid)
        XCTAssertEqual(mid?.query, "read")
        XCTAssertFalse(mid?.isBareTrigger == true)

        XCTAssertNil(MentionAutocompleteEngine.activeMentionContext(in: "dev@example.com"))
        XCTAssertNil(MentionAutocompleteEngine.activeMentionContext(in: "contact dev@example.com"))
        XCTAssertNil(MentionAutocompleteEngine.activeMentionContext(in: "check @read "))
        XCTAssertNil(MentionAutocompleteEngine.activeMentionContext(in: "plain message"))
    }

    func testApplySelectionRemovesOnlyActiveMentionToken() {
        XCTAssertEqual(MentionAutocompleteEngine.applySelection(toDraft: "check @read"), "check ")
        XCTAssertEqual(MentionAutocompleteEngine.applySelection(toDraft: "@"), "")
        XCTAssertEqual(MentionAutocompleteEngine.applySelection(toDraft: "keep this "), "keep this ")
    }

    func testBuildCandidatesSeparatesCloudAndRemoteControl() {
        let hostFiles = [
            WorkspaceFileSearchItem(
                path: "README.md",
                displayName: "README.md",
                uri: "file:///Users/dev/app/README.md",
                isRecent: true
            )
        ]
        let rules = [
            RuleSummary(name: "swift-style", scope: "Workspace", preview: "Strict Swift 6 concurrency")
        ]
        let conversations = [
            CascadeSummary(
                cascadeId: "cas-1",
                title: "Auth refactor",
                projectSlug: "app",
                workspaceUri: "file:///Users/dev/app",
                status: .done,
                stepCount: 3
            )
        ]
        let plugins = [
            PluginCatalogItem(
                id: "chrome-devtools",
                name: "Chrome DevTools",
                provider: "Google",
                description: "Inspect tabs",
                isInstalled: true,
                isEnabled: true
            )
        ]

        let remote = MentionAutocompleteEngine.buildCandidates(
            query: "",
            isCloudSession: false,
            hostSearchFiles: hostFiles,
            rules: rules,
            conversations: conversations,
            plugins: plugins
        )
        XCTAssertTrue(remote.contains(where: { $0.category == .files && $0.isRecent }))
        XCTAssertTrue(remote.contains(where: { $0.category == .rules }))
        XCTAssertTrue(remote.contains(where: { $0.category == .mentions }))
        XCTAssertTrue(remote.contains(where: { $0.category == .plugins }))

        let cloud = MentionAutocompleteEngine.buildCandidates(
            query: "",
            isCloudSession: true,
            hostSearchFiles: hostFiles,
            rules: rules,
            conversations: conversations,
            plugins: plugins
        )
        XCTAssertFalse(cloud.contains(where: { $0.category == .files }))
        XCTAssertFalse(cloud.contains(where: { $0.category == .folder }))
        XCTAssertFalse(cloud.contains(where: { $0.category == .plugins }))
        XCTAssertTrue(cloud.contains(where: { $0.category == .rules }))
        XCTAssertTrue(cloud.contains(where: { $0.category == .mentions }))
    }

    func testToAttachmentChipPreservesTrueKindAndTargetUri() {
        let conv = ContextCandidateItem(
            id: "conv:cas-42",
            category: .mentions,
            title: "Auth refactor",
            subtitle: "Conversation",
            chipLabel: "@Auth refactor",
            targetUri: "cas-42"
        )
        let convChip = MentionAutocompleteEngine.toAttachmentChip(candidate: conv, workspaceUri: "file:///Users/dev/app")
        XCTAssertEqual(convChip.kind, .conversationMention)
        XCTAssertEqual(convChip.targetUri, "cas-42")

        let rule = ContextCandidateItem(
            id: "rule:swift-style",
            category: .rules,
            title: "swift-style",
            subtitle: "Workspace rule",
            chipLabel: "@rule:swift-style",
            targetUri: "rule://workspace/swift-style"
        )
        let ruleChip = MentionAutocompleteEngine.toAttachmentChip(candidate: rule, workspaceUri: "file:///Users/dev/app")
        XCTAssertEqual(ruleChip.kind, .ruleMention)
        XCTAssertEqual(ruleChip.targetUri, "rule://workspace/swift-style")

        let plugin = ContextCandidateItem(
            id: "plugin:swarm",
            category: .plugins,
            title: "Swarm",
            subtitle: "Plugin",
            chipLabel: "@Swarm",
            targetUri: "plugin://swarm"
        )
        let pluginChip = MentionAutocompleteEngine.toAttachmentChip(candidate: plugin, workspaceUri: "file:///Users/dev/app")
        XCTAssertEqual(pluginChip.kind, .pluginMention)
        XCTAssertEqual(pluginChip.targetUri, "plugin://swarm")
    }

    func testHostCapabilityRegistersSearchWorkspaceFiles() {
        XCTAssertEqual(HostCapability.capability(forMethod: "SearchWorkspaceFiles"), .workspaceFileSearch)
        XCTAssertTrue(HostCapability.allRegisteredMethods.contains("SearchWorkspaceFiles"))
        XCTAssertTrue(HostCapability.shouldNegativeCacheOnUnimplemented("SearchWorkspaceFiles"))
    }

    func testAddContextTriggersAndGoogleDrivePluginDetection() {
        XCTAssertEqual(MentionAutocompleteEngine.appendMentionTrigger(toDraft: ""), "@")
        XCTAssertEqual(MentionAutocompleteEngine.appendMentionTrigger(toDraft: "Fix bug"), "Fix bug @")
        XCTAssertEqual(MentionAutocompleteEngine.appendMentionTrigger(toDraft: "Fix bug "), "Fix bug @")
        XCTAssertEqual(MentionAutocompleteEngine.appendMentionTrigger(toDraft: "Fix bug @"), "Fix bug @")
        XCTAssertEqual(MentionAutocompleteEngine.appendMentionTrigger(toDraft: "", token: "@drive:"), "@drive:")
        XCTAssertEqual(MentionAutocompleteEngine.appendMentionTrigger(toDraft: "Check", token: "@drive:"), "Check @drive:")

        XCTAssertEqual(MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: ""), "/")
        XCTAssertEqual(MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: "   "), "/")
        XCTAssertEqual(MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: "/pl"), "/pl")
        XCTAssertEqual(MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: "/plan "), "/plan /")
        XCTAssertNil(MentionAutocompleteEngine.prepareSlashTriggerDraft(forDraft: "Fix auth timeout"))

        let disabledDrive = PluginCatalogItem(
            id: "antigravity-plugins-official/plugin/gdrive",
            name: "Google Drive",
            provider: "Google",
            description: "Search, upload, download, and share files.",
            isInstalled: true,
            isEnabled: false,
            directoryName: "gdrive"
        )
        XCTAssertTrue(MentionAutocompleteEngine.isGoogleDrivePlugin(disabledDrive))
        XCTAssertFalse(MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: [disabledDrive]))

        var enabledDrive = disabledDrive
        enabledDrive.isEnabled = true
        XCTAssertTrue(MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: [enabledDrive]))

        let unrelated = PluginCatalogItem(
            id: "plugin-github",
            name: "GitHub",
            provider: "GitHub",
            description: "PRs and Issues",
            isInstalled: true,
            isEnabled: true
        )
        XCTAssertFalse(MentionAutocompleteEngine.isGoogleDrivePlugin(unrelated))
        XCTAssertFalse(MentionAutocompleteEngine.hasGoogleDrivePluginEnabled(in: [unrelated]))
    }

    func testFormatHostNoticePlainWordsAndNeverLeaksRawHttp() {
        let offlineEn = MentionAutocompleteEngine.formatHostNotice(
            hostDisplayName: "Offline · MacBook Pro.local",
            unsupportedMessage: nil,
            errorMessage: "HTTP 503: Selected Antigravity Desktop host is offline",
            language: .english
        )
        XCTAssertNotNil(offlineEn)
        XCTAssertEqual(offlineEn?.message, "MacBook Pro is offline · files and rules aren’t searchable")
        XCTAssertEqual(offlineEn?.isRetryable, true)
        XCTAssertEqual(offlineEn?.isUnsupported, false)
        XCTAssertFalse(offlineEn?.message.contains("HTTP") == true)
        XCTAssertFalse(offlineEn?.message.contains("503") == true)

        let offlineZh = MentionAutocompleteEngine.formatHostNotice(
            hostDisplayName: "MacBook Pro",
            unsupportedMessage: nil,
            errorMessage: "HTTP 503: Selected Antigravity Desktop host is offline",
            language: .zhHans
        )
        XCTAssertEqual(offlineZh?.message, "MacBook Pro 已离线 · 无法搜索文件和规则")
        XCTAssertEqual(offlineZh?.isRetryable, true)

        let unsupportedEn = MentionAutocompleteEngine.formatHostNotice(
            hostDisplayName: "MacBook Pro",
            unsupportedMessage: "SearchWorkspaceFiles UNIMPLEMENTED (404)",
            errorMessage: nil,
            language: .english
        )
        XCTAssertEqual(unsupportedEn?.message, "Update Antigravity on MacBook Pro to search files")
        XCTAssertEqual(unsupportedEn?.isRetryable, false)
        XCTAssertEqual(unsupportedEn?.isUnsupported, true)

        let genericErr = MentionAutocompleteEngine.formatHostNotice(
            hostDisplayName: "MacBook Pro",
            unsupportedMessage: nil,
            errorMessage: "HTTP 500: internal rpc timeout",
            language: .english
        )
        XCTAssertEqual(genericErr?.message, "Couldn’t search files on MacBook Pro")
        XCTAssertEqual(genericErr?.isRetryable, true)
        XCTAssertFalse(genericErr?.message.contains("500") == true)

        // A computer without a name is "your computer", never a host.
        let unnamed = [
            (nil, "HTTP 503: Selected Antigravity Desktop host is offline", "你的电脑已离线 · 无法搜索文件和规则"),
            (nil, "HTTP 500: internal rpc timeout", "无法搜索你的电脑上的文件"),
            ("SearchWorkspaceFiles UNIMPLEMENTED (404)", nil, "更新你的电脑上的 Antigravity 以搜索文件"),
        ] as [(String?, String?, String)]
        for (unsupported, error, expected) in unnamed {
            let notice = MentionAutocompleteEngine.formatHostNotice(
                hostDisplayName: "Antigravity Desktop",
                unsupportedMessage: unsupported,
                errorMessage: error,
                language: .zhHans
            )
            XCTAssertEqual(notice?.message, expected)
        }

        XCTAssertNil(
            MentionAutocompleteEngine.formatHostNotice(
                hostDisplayName: "MacBook Pro",
                unsupportedMessage: nil,
                errorMessage: nil,
                language: .english
            )
        )
    }

    func testAutocompleteReturnInsertionAndCleanConversationSubtitles() {
        XCTAssertTrue(MentionAutocompleteEngine.isAutocompleteReturnInsertion(previous: "@rate", updated: "@rate\n"))
        XCTAssertTrue(MentionAutocompleteEngine.isAutocompleteReturnInsertion(previous: "/pl", updated: "/pl\n"))
        XCTAssertFalse(MentionAutocompleteEngine.isAutocompleteReturnInsertion(previous: "@rate", updated: "@rate\nmore"))
        XCTAssertFalse(MentionAutocompleteEngine.isAutocompleteReturnInsertion(previous: "@rate", updated: "@rat"))

        let conv = CascadeSummary(
            cascadeId: "cas-sub-1",
            title: "Add rate limiter",
            projectSlug: "ledger-svc",
            workspaceUri: "file:///Users/dev/ledger-svc",
            status: .done,
            stepCount: 4,
            updatedAt: Date(timeIntervalSince1970: 1_773_127_800)
        )
        let built = MentionAutocompleteEngine.buildCandidates(
            query: "",
            isCloudSession: false,
            conversations: [conv]
        )
        let row = built.first(where: { $0.id == "conv:cas-sub-1" })
        XCTAssertEqual(row?.subtitle, "ledger-svc")
        XCTAssertEqual(row?.updatedAt, conv.updatedAt)
        XCTAssertEqual(row?.subtitleText(ago: "2h ago"), "ledger-svc · 2h ago")
        XCTAssertEqual(row?.subtitleText(ago: nil), "ledger-svc")
    }

    func testMentionJsonAndProtobufRoundTripAndCloudOnePlatformEncoding() {
        // 1. JSON step decoder extracts file, mention (rule/conversation/plugin), and codeQuote chips
        let stepJson: JSONValue = .object([
            "stepIndex": .int(0),
            "type": .string("CORTEX_STEP_TYPE_USER_INPUT"),
            "status": .string("CORTEX_STEP_STATUS_DONE"),
            "userInput": .object([
                "userResponse": .string("/plan /grill-me Audit auth"),
                "items": .array([
                    .object(["text": .string("/plan /grill-me Audit auth")]),
                    .object(["item": .object(["file": .object([
                        "absoluteUri": .string("file:///Users/dev/app/README.md"),
                        "label": .string("@README.md")
                    ])])]),
                    .object(["item": .object(["mention": .object([
                        "kind": .string("rule_mention"),
                        "targetUri": .string("rule://workspace/AGENTS.md"),
                        "label": .string("@rule:AGENTS.md")
                    ])])]),
                    .object(["item": .object(["mention": .object([
                        "kind": .string("conversation_mention"),
                        "targetUri": .string("cas-prev-1"),
                        "label": .string("@Auth Refactor")
                    ])])]),
                    .object(["item": .object(["mention": .object([
                        "kind": .string("plugin_mention"),
                        "targetUri": .string("plugin://github"),
                        "label": .string("@GitHub")
                    ])])]),
                    .object(["item": .object(["codeQuote": .object([
                        "uri": .string("file:///Users/dev/app/auth.go#L12"),
                        "label": .string("auth.go:12")
                    ])])])
                ])
            ])
        ])
        let decoded = AntigravityRPCClient.decodeJSONStep(stepJson, cascadeId: "cas-rt", fallbackIndex: 0)
        XCTAssertNotNil(decoded)
        XCTAssertEqual(decoded?.userInput, "/plan /grill-me Audit auth")
        XCTAssertTrue(decoded?.attachedMentions.contains("@README.md") == true)
        XCTAssertTrue(decoded?.attachedMentions.contains("@rule:AGENTS.md") == true)
        XCTAssertTrue(decoded?.attachedMentions.contains("@Auth Refactor") == true)
        XCTAssertTrue(decoded?.attachedMentions.contains("@GitHub") == true)
        XCTAssertTrue(decoded?.attachedMentions.contains("auth.go:12") == true)

        // 2. DirectOnePlatformCodec encodes rule/plugin mentions as explicit text context (never as file URIs)
        let chips = [
            ComposerAttachmentChip(kind: .fileMention, label: "@README.md", targetUri: "file:///Users/dev/app/README.md"),
            ComposerAttachmentChip(kind: .folder, label: "@src/", targetUri: "file:///Users/dev/app/src/"),
            ComposerAttachmentChip(kind: .conversationMention, label: "@Auth Refactor", targetUri: "cas-prev-1"),
            ComposerAttachmentChip(kind: .ruleMention, label: "@rule:AGENTS.md", targetUri: "rule://workspace/AGENTS.md"),
            ComposerAttachmentChip(kind: .pluginMention, label: "@GitHub", targetUri: "plugin://github")
        ]
        let encodedCloud = DirectOnePlatformCodec.encodeSendUserCascadeMessageRequest(
            cascadeId: "cas-cloud-1",
            messageText: "/plan Review cloud context",
            attachments: chips
        )
        let encodedText = String(decoding: encodedCloud, as: UTF8.self)
        XCTAssertTrue(encodedText.contains("[Attached rule: @rule:AGENTS.md]"))
        XCTAssertTrue(encodedText.contains("[Attached plugin: @GitHub]"))
        XCTAssertFalse(encodedText.contains("rule://workspace/AGENTS.md"))
        XCTAssertFalse(encodedText.contains("plugin://github"))

        // 3. ProtobufStepCodec decodes file (field 5), folder (field 2), codeQuote (field 10), and conversation (field 23)
        func protoField(_ fieldNum: Int, _ payload: Data) -> Data {
            var out = Data()
            var tag = (fieldNum << 3) | 2
            while tag >= 0x80 {
                out.append(UInt8((tag & 0x7F) | 0x80))
                tag >>= 7
            }
            out.append(UInt8(tag))
            var len = payload.count
            while len >= 0x80 {
                out.append(UInt8((len & 0x7F) | 0x80))
                len >>= 7
            }
            out.append(UInt8(len))
            out.append(payload)
            return out
        }
        func protoVarintField(_ fieldNum: Int, _ value: Int) -> Data {
            Data([UInt8((fieldNum << 3) | 0), UInt8(value)])
        }

        let fileItem = protoField(2, protoField(1, protoField(5, Data("file:///Users/dev/app/README.md".utf8))))
        let dirItem = protoField(2, protoField(2, protoField(5, Data("file:///Users/dev/app/src/".utf8))))
        let quoteItem = protoField(2, protoField(10, protoField(1, Data("auth.go:12".utf8))))
        let convItem = protoField(
            2,
            protoField(23, protoField(1, Data("cas-prev-1".utf8)) + protoField(2, Data("@Auth Refactor".utf8)))
        )
        let userInput = protoField(2, Data("/plan Review cloud context".utf8))
            + protoField(3, fileItem)
            + protoField(3, dirItem)
            + protoField(3, quoteItem)
            + protoField(3, convItem)
        let stepMsg = protoVarintField(1, 14) + protoVarintField(4, 3) + protoField(19, userInput)
        let respData = protoField(1, stepMsg)
        let protoSteps = ProtobufStepCodec.decodeStepsResponse(respData, cascadeId: "cas-cloud-1")
        XCTAssertEqual(protoSteps.count, 1)
        let mentions = protoSteps[0].attachedMentions
        XCTAssertTrue(mentions.contains("@README.md"), "Expected @README.md in \(mentions)")
        XCTAssertTrue(mentions.contains("@src/"), "Expected @src/ in \(mentions)")
        XCTAssertTrue(mentions.contains("auth.go:12"), "Expected auth.go:12 in \(mentions)")
        XCTAssertTrue(mentions.contains("@Auth Refactor"), "Expected @Auth Refactor in \(mentions)")
    }

    @MainActor
    func testImmediateClientSlashActionsAndModeAliasAndNewClearsAttachments() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let initialAttachment = ComposerAttachmentChip(
            kind: .fileMention,
            label: "@README.md",
            targetUri: "file:///Users/dev/app/README.md"
        )
        store.composerAttachments = [initialAttachment]

        // Typing `/mode` + Send must open Model Picker (alias for `/model`), never silently toggle legacy Planning/Fast
        let modeBefore = store.selectedModelConfig.mode
        store.composerDraftText = "/mode"
        store.sendCurrentDraft()
        XCTAssertEqual(store.presentedSheet, .modelAndMode)
        XCTAssertEqual(store.composerDraftText, "")
        XCTAssertEqual(store.selectedModelConfig.mode, modeBefore)

        // `/permissions` opens Permissions Preset sheet
        store.presentedSheet = nil
        store.composerDraftText = "/permissions"
        store.sendCurrentDraft()
        XCTAssertEqual(store.presentedSheet, .permissionsPreset)

        // `/voice` is no longer a fake local client action
        XCTAssertNil(SlashCommandItem.matchImmediateClientAction(for: "/voice"))

        // `/clear` (alias for `/new`) clears stale composerAttachments before creating fresh thread
        store.presentedSheet = nil
        store.composerAttachments = [initialAttachment]
        store.composerDraftText = "/clear"
        store.sendCurrentDraft()
        XCTAssertTrue(store.composerAttachments.isEmpty, "/new (/clear) must clear stale @ mention chips")
    }

    func testParseSearchWorkspaceFilesResponseHandlesRecentFilesAndDirectories() {
        let resp: [String: JSONValue] = [
            "recentFiles": .array([
                .object([
                    "path": .string("README.md"),
                    "displayName": .string("README.md"),
                    "uri": .string("file:///Users/dev/app/README.md"),
                    "isRecent": .bool(true)
                ])
            ]),
            "files": .array([
                .object([
                    "path": .string("src/"),
                    "displayName": .string("src/"),
                    "isDirectory": .bool(true)
                ]),
                .string("internal/auth.go")
            ])
        ]
        let parsed = AntigravityRPCClient.parseSearchWorkspaceFilesResponse(resp, workspaceUri: "file:///Users/dev/app")
        XCTAssertEqual(parsed.count, 3)
        XCTAssertEqual(parsed[0].displayName, "README.md")
        XCTAssertTrue(parsed[0].isRecent)
        XCTAssertEqual(parsed[1].displayName, "src/")
        XCTAssertTrue(parsed[1].isDirectory)
        XCTAssertEqual(parsed[1].uri, "file:///Users/dev/app/src/")
        XCTAssertEqual(parsed[2].displayName, "auth.go")
        XCTAssertEqual(parsed[2].uri, "file:///Users/dev/app/internal/auth.go")
    }

    @MainActor
    func testSearchWorkspaceFilesRPCAndStoreFallbackAndUnimplementedNegativeCache() async {
        final class CounterBox: @unchecked Sendable {
            private let lock = NSLock()
            var hits = 0
            var returnUnimplemented = false
            func nextMode() -> Bool {
                lock.lock()
                defer { lock.unlock() }
                hits += 1
                return returnUnimplemented
            }
            func setUnimplemented(_ v: Bool) {
                lock.lock()
                returnUnimplemented = v
                lock.unlock()
            }
            func currentHits() -> Int {
                lock.lock()
                defer { lock.unlock() }
                return hits
            }
        }
        let box = CounterBox()
        MentionMockURLProtocol.storage.setHandler { req in
            let url = req.url ?? URL(string: "http://127.0.0.1:8787/")!
            if url.path.hasSuffix("/SearchFiles") {
                let resp = HTTPURLResponse(url: url, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
                return (resp, Data("{\"code\":\"unimplemented\",\"message\":\"SearchFiles not implemented\"}".utf8))
            }
            if url.path.hasSuffix("/SearchWorkspaceFiles") {
                if box.nextMode() {
                    let resp = HTTPURLResponse(url: url, statusCode: 404, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
                    return (resp, Data("{\"code\":\"unimplemented\",\"message\":\"SearchWorkspaceFiles not implemented\"}".utf8))
                }
                let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
                let body = """
                {"recentFiles":[{"path":"README.md","displayName":"README.md","uri":"file:///Users/dev/app/README.md","isRecent":true}],"files":[{"path":"src/auth.swift","displayName":"auth.swift","uri":"file:///Users/dev/app/src/auth.swift"}]}
                """
                return (resp, Data(body.utf8))
            }
            let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
            return (resp, Data("{}".utf8))
        }
        defer { MentionMockURLProtocol.storage.setHandler(nil) }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [MentionMockURLProtocol.self]
        let session = URLSession(configuration: config)
        let host = RemoteHostInstance(
            instanceId: "host-swift-mention",
            hostname: "Dev-Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:8787")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "csrf-test", urlSession: session)

        let liveStore = AntigravitySessionStore.makeLiveStore()
        liveStore.rpcClient = client
        liveStore.kmpEngine = nil

        // 1. Cloud session skips SearchWorkspaceFiles completely (0 hits)
        let cloudRes = await liveStore.searchWorkspaceFilesForMention(
            query: "auth",
            workspaceUri: "cloud://demo/repo",
            isCloudSession: true
        )
        XCTAssertTrue(cloudRes.files.isEmpty)
        XCTAssertEqual(box.currentHits(), 0)

        // 2. Local Desktop session uses pure-Swift RPC fallback when kmpEngine is nil
        let localRes = await liveStore.searchWorkspaceFilesForMention(
            query: "",
            workspaceUri: "file:///Users/dev/app",
            isCloudSession: false
        )
        XCTAssertFalse(localRes.isHostUnsupported)
        XCTAssertEqual(localRes.files.count, 2)
        XCTAssertTrue(localRes.files.contains(where: { $0.displayName == "README.md" && $0.isRecent }))
        XCTAssertTrue(localRes.files.contains(where: { $0.displayName == "auth.swift" }))
        XCTAssertEqual(box.currentHits(), 1)

        // 3. Unsupported host returns explicit unsupportedMessage and negative-caches subsequent searches
        box.setUnimplemented(true)
        let unsupportedFirst = await liveStore.searchWorkspaceFilesForMention(
            query: "auth",
            workspaceUri: "file:///Users/dev/app",
            isCloudSession: false
        )
        XCTAssertTrue(unsupportedFirst.isHostUnsupported)
        XCTAssertNotNil(unsupportedFirst.unsupportedMessage)
        let hitsAfterFirst = box.currentHits()
        let unsupportedCached = await liveStore.searchWorkspaceFilesForMention(
            query: "readme",
            workspaceUri: "file:///Users/dev/app",
            isCloudSession: false
        )
        XCTAssertTrue(unsupportedCached.isHostUnsupported)
        XCTAssertEqual(box.currentHits(), hitsAfterFirst, "Negative-cached SearchWorkspaceFiles must skip redundant RPCs")

        // 4. Home mention filtering with activeCascadeId: "" must NOT exclude store.activeCascadeId
        let convSummary = CascadeSummary(
            cascadeId: "cid-home-mentionable",
            title: "Active Conv Mentionable From Home",
            projectSlug: "app",
            workspaceUri: "file:///Users/dev/app",
            branchName: "main",
            status: .done,
            stepCount: 2
        )
        liveStore.summaries = [convSummary]
        liveStore.activeCascadeId = convSummary.cascadeId
        let chatFiltered = liveStore.filteredMentionCandidates(
            for: "",
            isCloudSession: false,
            workspaceUri: "file:///Users/dev/app"
        )
        XCTAssertFalse(chatFiltered.contains(where: { $0.id == "conv:cid-home-mentionable" }), "Active chat must exclude itself from @ conversations")
        let homeFiltered = liveStore.filteredMentionCandidates(
            for: "",
            isCloudSession: false,
            workspaceUri: "file:///Users/dev/app",
            activeCascadeId: ""
        )
        XCTAssertTrue(homeFiltered.contains(where: { $0.id == "conv:cid-home-mentionable" }), "Home new conversation must allow mentioning all conversations")
    }

    @MainActor
    func testSelectCascadeClearsStaleComposerDraftAndAttachmentsOnConversationSwitch() {
        let liveStore = AntigravitySessionStore.makeLiveStore()
        liveStore.summaries = [
            CascadeSummary(
                cascadeId: "cid-cloud-a",
                title: "Cloud A",
                projectSlug: "repo",
                workspaceUri: "file:///home/antigravity/demo/repo",
                branchName: "main",
                status: .done,
                stepCount: 2
            ),
            CascadeSummary(
                cascadeId: "cid-local-b",
                title: "Local B",
                projectSlug: "app",
                workspaceUri: "file:///Users/dev/app",
                branchName: "main",
                status: .done,
                stepCount: 2
            )
        ]
        liveStore.selectCascade("cid-cloud-a")
        liveStore.composerDraftText = "@"
        liveStore.composerAttachments = [
            ComposerAttachmentChip(kind: .ruleMention, label: "@rule:AGENTS.md", targetUri: "rule://workspace/AGENTS.md")
        ]

        // Re-selecting the same cascade preserves the in-progress draft & chips
        liveStore.selectCascade("cid-cloud-a")
        XCTAssertEqual(liveStore.composerDraftText, "@")
        XCTAssertEqual(liveStore.composerAttachments.count, 1)

        // Switching to a different conversation clears stale draft & chips so they never leak across chats
        liveStore.selectCascade("cid-local-b")
        XCTAssertEqual(liveStore.composerDraftText, "")
        XCTAssertTrue(liveStore.composerAttachments.isEmpty)
    }

    @MainActor
    func testSearchFilesTimeout504FallsBackToReadDirAndHomeEmptyWorkspaceResolvesRootFolders() async {
        final class ModeBox: @unchecked Sendable {
            private let lock = NSLock()
            var searchFilesCalls = 0
            var readDirCalls = 0
            var failReadDir = false
            func recordSearchFiles() {
                lock.lock()
                searchFilesCalls += 1
                lock.unlock()
            }
            func recordReadDir() -> Bool {
                lock.lock()
                defer { lock.unlock() }
                readDirCalls += 1
                return failReadDir
            }
            func setFailReadDir(_ v: Bool) {
                lock.lock()
                failReadDir = v
                lock.unlock()
            }
            func snapshot() -> (searchFiles: Int, readDir: Int) {
                lock.lock()
                defer { lock.unlock() }
                return (searchFilesCalls, readDirCalls)
            }
        }
        let box = ModeBox()
        MentionMockURLProtocol.storage.setHandler { req in
            let url = req.url ?? URL(string: "http://127.0.0.1:8787/")!
            if url.path.hasSuffix("/SearchFiles") {
                box.recordSearchFiles()
                let resp = HTTPURLResponse(url: url, statusCode: 504, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "text/plain"])!
                return (resp, Data("ProxyCommand/SearchFiles timed out".utf8))
            }
            if url.path.hasSuffix("/ReadDir") {
                if box.recordReadDir() {
                    let resp = HTTPURLResponse(url: url, statusCode: 504, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "text/plain"])!
                    return (resp, Data("ProxyCommand/ReadDir timed out".utf8))
                }
                let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
                let body = """
                {"entries":[{"uri":"file:///Users/dev/app/src","fileType":"FILE_TYPE_DIRECTORY"},{"uri":"file:///Users/dev/app/README.md","fileType":"FILE_TYPE_FILE"}]}
                """
                return (resp, Data(body.utf8))
            }
            let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
            return (resp, Data("{}".utf8))
        }
        defer { MentionMockURLProtocol.storage.setHandler(nil) }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [MentionMockURLProtocol.self]
        let session = URLSession(configuration: config)
        let host = RemoteHostInstance(
            instanceId: "host-swift-504",
            hostname: "Dev-Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:8787")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "csrf-test", urlSession: session)

        // 1. SearchFiles 504 falls back transparently to ReadDir WITHOUT marking SearchFiles unsupported
        let fallbackRes = await client.searchWorkspaceFiles(query: "", workspaceUri: "file:///Users/dev/app")
        XCTAssertNil(fallbackRes.errorMessage)
        XCTAssertFalse(fallbackRes.isHostUnsupported)
        XCTAssertTrue(fallbackRes.files.contains(where: { $0.displayName == "src/" && $0.isDirectory }))
        XCTAssertTrue(fallbackRes.files.contains(where: { $0.displayName == "README.md" && !$0.isDirectory }))
        let afterFirst = box.snapshot()
        XCTAssertEqual(afterFirst.searchFiles, 1)
        let profileAfter504 = await client.capabilityProfile()
        XCTAssertFalse(profileAfter504.isMethodKnownUnsupported("SearchFiles"), "Transient 504 must not permanently mark SearchFiles unsupported")

        // 2. Subsequent keystrokes within 60s cooldown filter cached ReadDir entries without re-hitting SearchFiles
        let filteredRes = await client.searchWorkspaceFiles(query: "read", workspaceUri: "file:///Users/dev/app")
        XCTAssertNil(filteredRes.errorMessage)
        XCTAssertEqual(filteredRes.files.map(\.displayName), ["README.md"])
        let afterSecond = box.snapshot()
        XCTAssertEqual(afterSecond.searchFiles, 1, "60s cooldown must skip redundant SearchFiles calls")
        XCTAssertEqual(afterSecond.readDir, afterFirst.readDir, "60s ReadDir cache must serve filtered queries without extra RPCs")

        // 3. When both SearchFiles and ReadDir time out, user sees plain human language (no raw HTTP 504/ProxyCommand)
        box.setFailReadDir(true)
        let failedRes = await client.searchWorkspaceFiles(query: "missing", workspaceUri: "file:///Users/dev/other-app")
        XCTAssertTrue(failedRes.files.isEmpty)
        XCTAssertFalse(failedRes.isHostUnsupported)
        XCTAssertEqual(failedRes.errorMessage, "Workspace search timed out. Check your connection or tap Retry.")
        XCTAssertEqual(failedRes.failure?.kind, .noAnswer)

        // 4. Home empty workspaceUri falls back to known open workspace root folders when SearchFiles times out
        let liveStore = AntigravitySessionStore.makeLiveStore()
        liveStore.rpcClient = client
        liveStore.kmpEngine = nil
        liveStore.workspaces = [
            WorkspaceInfo(workspaceUri: "file:///Users/dev/repo-a", displayName: "repo-a"),
            WorkspaceInfo(workspaceUri: "file:///Users/dev/repo-b", displayName: "repo-b")
        ]
        let homeFolderRes = await liveStore.searchWorkspaceFilesForMention(
            query: "",
            workspaceUri: "",
            isCloudSession: false
        )
        XCTAssertNil(homeFolderRes.errorMessage)
        XCTAssertEqual(homeFolderRes.files.count, 2)
        XCTAssertTrue(homeFolderRes.files.allSatisfy(\.isDirectory))
        XCTAssertTrue(homeFolderRes.files.contains(where: { $0.displayName == "repo-a/" }))
        XCTAssertTrue(homeFolderRes.files.contains(where: { $0.displayName == "repo-b/" }))
    }

    @MainActor
    func testBrowseWorkspaceDirectoryNavigatesNestedSubdirectoriesAndPreservesSearchLimit() async {
        final class CounterBox: @unchecked Sendable {
            private let lock = NSLock()
            var readDirCalls = 0
            var returnEmptyObj = false

            func recordReadDir() -> Bool {
                lock.lock()
                defer { lock.unlock() }
                readDirCalls += 1
                return returnEmptyObj
            }

            func setReturnEmptyObj(_ value: Bool) {
                lock.lock()
                returnEmptyObj = value
                lock.unlock()
            }

            func readDirCount() -> Int {
                lock.lock()
                defer { lock.unlock() }
                return readDirCalls
            }
        }

        let box = CounterBox()
        MentionMockURLProtocol.storage.setHandler { request in
            let url = request.url!
            let path = url.path
            let bodyData = request.httpBody ?? request.httpBodyStream.map { stream -> Data in
                stream.open()
                defer { stream.close() }
                var data = Data()
                let bufferSize = 4096
                let buffer = UnsafeMutablePointer<UInt8>.allocate(capacity: bufferSize)
                defer { buffer.deallocate() }
                while stream.hasBytesAvailable {
                    let read = stream.read(buffer, maxLength: bufferSize)
                    if read <= 0 { break }
                    data.append(buffer, count: read)
                }
                return data
            } ?? Data()
            let bodyJson = (try? JSONSerialization.jsonObject(with: bodyData)) as? [String: Any]
            let requestedUri = (bodyJson?["uri"] as? String) ?? ""
            if path.hasSuffix("/ReadDir") {
                let empty = box.recordReadDir()
                let resp = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"])!
                if empty {
                    return (resp, Data("{}".utf8))
                }
                if requestedUri == "file:///Users/dev/app/apps/ios" {
                    return (resp, Data("""
                    {"entries":[{"uri":"file:///Users/dev/app/apps/ios/AppView.swift","fileType":"FILE_TYPE_FILE"}]}
                    """.utf8))
                }
                if requestedUri == "file:///Users/dev/app/apps" {
                    return (resp, Data("""
                    {"entries":[{"uri":"file:///Users/dev/app/apps/ios","fileType":"FILE_TYPE_DIRECTORY"},{"uri":"file:///Users/dev/app/apps/README.md","fileType":"FILE_TYPE_FILE"}]}
                    """.utf8))
                }
                return (resp, Data("""
                {"entries":[{"uri":"file:///Users/dev/app/apps","fileType":"FILE_TYPE_DIRECTORY"},{"uri":"file:///Users/dev/app/.git","fileType":"FILE_TYPE_DIRECTORY"},{"uri":"file:///Users/dev/app/README.md","fileType":"FILE_TYPE_FILE"}]}
                """.utf8))
            }
            let resp = HTTPURLResponse(url: url, statusCode: 504, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "text/plain"])!
            return (resp, Data("ProxyCommand/SearchFiles timed out".utf8))
        }
        defer { MentionMockURLProtocol.storage.setHandler(nil) }

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [MentionMockURLProtocol.self]
        let session = URLSession(configuration: config)
        let host = RemoteHostInstance(
            instanceId: "host-swift-browse",
            hostname: "Dev-Mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:8787")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(host: host, csrfToken: "csrf-test", urlSession: session)
        let liveStore = AntigravitySessionStore.makeLiveStore()
        liveStore.rpcClient = client
        liveStore.kmpEngine = nil

        // 1. Browse root -> level 2 -> level 3
        let root = await liveStore.browseWorkspaceDirectoryForMention(
            directoryPath: "",
            workspaceRootUri: "file:///Users/dev/app",
            isCloudSession: false
        )
        XCTAssertNotNil(root)
        XCTAssertEqual(root?.files.map(\.path), ["apps/", "README.md"])

        let level2 = await liveStore.browseWorkspaceDirectoryForMention(
            directoryPath: "/Users/dev/app/apps",
            workspaceRootUri: "file:///Users/dev/app",
            isCloudSession: false
        )
        XCTAssertEqual(level2?.files.map(\.path), ["apps/ios/", "apps/README.md"])

        let level3 = await liveStore.browseWorkspaceDirectoryForMention(
            directoryPath: "/Users/dev/app/apps/ios",
            workspaceRootUri: "file:///Users/dev/app",
            isCloudSession: false
        )
        XCTAssertEqual(level3?.files.map(\.path), ["apps/ios/AppView.swift"])
        XCTAssertEqual(level3?.files.first?.displayName, "AppView.swift")

        // 2. Cache hit avoids extra ReadDir RPC; forceRefresh re-fetches
        let beforeCacheHit = box.readDirCount()
        _ = await liveStore.browseWorkspaceDirectoryForMention(
            directoryPath: "",
            workspaceRootUri: "file:///Users/dev/app",
            isCloudSession: false
        )
        XCTAssertEqual(box.readDirCount(), beforeCacheHit)
        _ = await liveStore.browseWorkspaceDirectoryForMention(
            directoryPath: "",
            workspaceRootUri: "file:///Users/dev/app",
            isCloudSession: false,
            forceRefresh: true
        )
        XCTAssertEqual(box.readDirCount(), beforeCacheHit + 1)

        // 3. Previously browsed deep file is searchable during SearchFiles 504 fallback
        let deepSearch = await client.searchWorkspaceFiles(query: "AppView", workspaceUri: "file:///Users/dev/app")
        XCTAssertTrue(deepSearch.files.contains(where: { $0.path == "apps/ios/AppView.swift" }))

        // 4. filteredMentionCandidates respects maxPerSection: 50 (no longer truncated at 12)
        let twentyFiles = (1...20).map { idx in
            WorkspaceFileSearchItem(
                path: "src/sub/File\(idx).swift",
                displayName: "File\(idx).swift",
                uri: "file:///Users/dev/app/src/sub/File\(idx).swift",
                isDirectory: false
            )
        }
        let expanded = liveStore.filteredMentionCandidates(
            for: "",
            isCloudSession: false,
            workspaceUri: "file:///Users/dev/app",
            hostSearchFiles: twentyFiles,
            maxPerSection: 50
        ).filter { $0.category == .files }
        XCTAssertEqual(expanded.count, 20)

        // 5. Missing `entries` key returns nil for graceful flat SearchFiles fallback
        box.setReturnEmptyObj(true)
        let missingEntries = await liveStore.browseWorkspaceDirectoryForMention(
            directoryPath: "/Users/dev/other",
            workspaceRootUri: "file:///Users/dev/other",
            isCloudSession: false
        )
        XCTAssertNil(missingEntries)
    }

    func testAMentionIsFoundByItsNameAndNotByLettersSpreadOverItsPath() {
        func rank(_ query: String) -> Int? {
            MentionAutocompleteEngine.matchRank(
                queryLower: query,
                title: "ratelimit.go",
                subtitle: "internal/middleware/ratelimit.go"
            )
        }
        XCTAssertEqual(rank("rate"), 1)
        XCTAssertEqual(rank("middle"), 3)
        XCTAssertEqual(rank("rlgo"), 4, "The letters of the name in order")
        XCTAssertNil(rank("ilgo"), "These letters are only in the path, one here and one there")
    }

    func testLettersSpreadOverANameCountOnlyWhereNothingHasTheWord() {
        XCTAssertEqual(MentionAutocompleteEngine.withoutGuesses([1, 4, 3], rank: { $0 }), [1, 3])
        XCTAssertEqual(MentionAutocompleteEngine.withoutGuesses([4, 4], rank: { $0 }), [4, 4])
    }
}

private final class MentionMockHandlerBox: @unchecked Sendable {
    private let lock = NSLock()
    private var handler: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?

    func setHandler(_ h: (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))?) {
        lock.lock()
        handler = h
        lock.unlock()
    }

    func currentHandler() -> (@Sendable (URLRequest) throws -> (HTTPURLResponse, Data))? {
        lock.lock()
        defer { lock.unlock() }
        return handler
    }
}

private final class MentionMockURLProtocol: URLProtocol, @unchecked Sendable {
    static let storage = MentionMockHandlerBox()

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let handler = Self.storage.currentHandler() else {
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
}
