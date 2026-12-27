import Foundation

/// Deterministic Apple Watch verification fixtures aligned 1:1 with the 8 reference Watch UE mockups:
/// - `W01_SESSIONS`: Watch · 会话列表
/// - `W02_DEVICES`: Watch · 在线设备
/// - `W03_CHAT_STREAM`: Watch · 对话流
/// - `W04_ARTIFACT_SUMMARY`: Watch · 产物摘要
/// - `W05_CHANGED_FILES_COMPACT`: Watch · 改动文件（少量）
/// - `W06_CHANGED_FILES_GROUPED`: Watch · 改动文件（大量，按意图分组）
/// - `W07_VOICE_INPUT`: Watch · 语音输入
/// - `W08_APPROVAL_NOTIFICATION`: Watch · 通知（待批准）
public enum WatchVerificationFixtures {
    public static let rateLimiterCascadeId = "cas-rate-limiter"
    public static let darkModeCascadeId = "cas-dark-mode-settings"
    public static let upgradeGoCascadeId = "cas-upgrade-go-125"
    public static let readCascadeId = "cas-config-keys"
    public static let failedCascadeId = "cas-flaky-test"
    public static let openedFailureCascadeId = "cas-ledger-migration"

    public static func makeDevices() -> [WatchDeviceSnapshot] {
        [
            WatchDeviceSnapshot(
                id: "macbook-pro",
                name: "MacBook Pro",
                kind: .laptop,
                isOnline: true,
                runningCount: 1,
                lastSeenLabel: nil,
                isSelected: true
            ),
            WatchDeviceSnapshot(
                id: "mac-mini",
                name: "Mac mini",
                kind: .desktop,
                isOnline: true,
                runningCount: 1,
                lastSeenLabel: nil,
                isSelected: false
            ),
            WatchDeviceSnapshot(
                id: "cloud",
                name: "Cloud",
                kind: .cloud,
                isOnline: true,
                runningCount: 1,
                lastSeenLabel: nil,
                isSelected: false
            ),
        ]
    }

    /// `--watch-offline-computer`: one more, which can't be reached.
    public static func makeOfflineDevice() -> WatchDeviceSnapshot {
        WatchDeviceSnapshot(
            id: "office-imac",
            name: "Office iMac",
            kind: .desktop,
            isOnline: false,
            runningCount: 0,
            lastSeenLabel: nil,
            isSelected: false
        )
    }

    public static func makeWalkthroughSummary() -> WatchArtifactSummarySnapshot {
        WatchArtifactSummarySnapshot(
            id: "walkthrough-rate-limiter",
            title: "Walkthrough",
            headline: "Per-tenant token bucket",
            artifactPath: "/brain/walkthrough.md",
            points: [
                WatchArtifactPoint(
                    index: 1,
                    spans: [
                        WatchStyledTextSpan(text: "Limiter in ", kind: .plain),
                        WatchStyledTextSpan(text: "ratelimit.go", kind: .code),
                        WatchStyledTextSpan(text: ", keyed by tenant", kind: .plain),
                    ]
                ),
                WatchArtifactPoint(
                    index: 2,
                    spans: [
                        WatchStyledTextSpan(text: "Rate, burst and TTL come from config", kind: .plain),
                    ]
                ),
                WatchArtifactPoint(
                    index: 3,
                    spans: [
                        WatchStyledTextSpan(text: "p99 ", kind: .plain),
                        WatchStyledTextSpan(text: "3.8 ms", kind: .metricHighlight),
                        WatchStyledTextSpan(text: " at 1000/s", kind: .plain),
                    ]
                ),
            ]
        )
    }

    public static func makeCompactChanges() -> WatchChangesSnapshot {
        WatchChangesSnapshot(
            totalFiles: 4,
            totalAdditions: 128,
            totalDeletions: 14,
            compactFiles: [
                WatchChangedFileItem(
                    filePath: "ratelimit.go",
                    statusLetter: .added,
                    summary: "Per-tenant token bucket",
                    additions: 96,
                    deletions: 0
                ),
                WatchChangedFileItem(
                    filePath: "router.go",
                    statusLetter: .modified,
                    summary: "Limiter on POST /transfers",
                    additions: 12,
                    deletions: 6
                ),
                WatchChangedFileItem(
                    filePath: "config.go",
                    statusLetter: .modified,
                    summary: "Rate, burst, TTL settings",
                    additions: 14,
                    deletions: 2
                ),
                WatchChangedFileItem(
                    filePath: "ratelimit_test.go",
                    statusLetter: .added,
                    summary: "Burst & eviction unit tests",
                    additions: 6,
                    deletions: 6
                ),
            ],
            worthALookFiles: [],
            intentGroups: [],
            isGroupedMode: false
        )
    }

    public static func makeGroupedChanges() -> WatchChangesSnapshot {
        WatchChangesSnapshot(
            totalFiles: 23,
            totalAdditions: 412,
            totalDeletions: 198,
            compactFiles: [],
            worthALookFiles: [
                WatchChangedFileItem(
                    filePath: "audit/writer.go",
                    statusLetter: .modified,
                    summary: "Log field names change",
                    additions: 34,
                    deletions: 18,
                    isWorthALook: true
                ),
                WatchChangedFileItem(
                    filePath: "go.mod",
                    statusLetter: .modified,
                    summary: "Removes a dependency",
                    additions: 2,
                    deletions: 14,
                    isWorthALook: true
                ),
            ],
            intentGroups: [
                WatchFileIntentGroup(
                    id: "grp-callsites",
                    count: 16,
                    title: "Call sites → updated",
                    subtitle: "Mechanical · 9 dirs",
                    filePaths: (1...16).map { "internal/svc\($0)/handler.go" }
                ),
                WatchFileIntentGroup(
                    id: "grp-tests",
                    count: 5,
                    title: "Test fixtures",
                    subtitle: "Mechanical · 3 dirs",
                    filePaths: (1...5).map { "tests/suite\($0)_test.go" }
                ),
            ],
            isGroupedMode: true
        )
    }

    public static func makePendingApproval() -> WatchPendingApproval {
        WatchPendingApproval(
            id: "approval-vegeta-step5",
            cascadeId: rateLimiterCascadeId,
            cascadeTitle: "Add rate limiter",
            stepIndex: 5,
            totalSteps: 7,
            promptTitle: "Run this command?",
            commandLine: "vegeta attack \\\n  -rate=2000/s",
            workingDirectory: "/Users/dev/ledger-svc",
            detailSummary: "Load-test staging POST /transfers at 2,000 requests a second.",
            isWholeCommand: true,
            hostName: "MacBook Pro"
        )
    }

    /// Low-risk read-only / test command approval fixture.
    public static func makeLowRiskPendingApproval() -> WatchPendingApproval {
        WatchPendingApproval(
            id: "approval-pytest-step4",
            cascadeId: rateLimiterCascadeId,
            cascadeTitle: "Add rate limiter",
            stepIndex: 4,
            totalSteps: 7,
            promptTitle: "Run this command?",
            commandLine: "pytest tests/test_ratelimit.py -q",
            workingDirectory: "/Users/dev/ledger-svc",
            detailSummary: "Run local unit tests for token bucket burst & TTL behavior.",
            isWholeCommand: true,
            hostName: "MacBook Pro"
        )
    }

    /// High-risk destructive command approval fixture.
    public static func makeHighRiskPendingApproval() -> WatchPendingApproval {
        WatchPendingApproval(
            id: "approval-delete-cache-step6",
            cascadeId: rateLimiterCascadeId,
            cascadeTitle: "Add rate limiter",
            stepIndex: 6,
            totalSteps: 7,
            promptTitle: "Run this command?",
            commandLine: "rm -rf build/cache",
            workingDirectory: "/Users/dev/ledger-svc",
            detailSummary: "Deletes the build cache.",
            isWholeCommand: true,
            hostName: "MacBook Pro"
        )
    }

    /// 4-line whole command fixture that fits above the bottom dock on 46 mm (and overflows on 40–42 mm).
    public static func makeFourLinePendingApproval() -> WatchPendingApproval {
        WatchPendingApproval(
            id: "approval-four-line-step5",
            cascadeId: rateLimiterCascadeId,
            cascadeTitle: "Add rate limiter",
            stepIndex: 5,
            totalSteps: 7,
            promptTitle: "Run this command?",
            commandLine: "vegeta attack \\\n  -rate=2000/s \\\n  -duration=30s \\\n  -targets=api.txt",
            workingDirectory: "/Users/dev/ledger-svc",
            isWholeCommand: true,
            hostName: "MacBook Pro"
        )
    }

    /// A command of 8 lines, too long for every Watch -> Deny + On iPhone only.
    public static func makeLongPendingApproval() -> WatchPendingApproval {
        WatchPendingApproval(
            id: "approval-long-step5",
            cascadeId: upgradeGoCascadeId,
            cascadeTitle: "Upgrade Go",
            stepIndex: 5,
            totalSteps: 7,
            promptTitle: "Run this command?",
            commandLine: "cd ledger-svc &&\n  go test ./... -race\n  && docker compose up\n  --build --wait\n  && ./scripts/seed.sh\n  && go test ./e2e/...\n  && docker compose\n  down --volumes",
            workingDirectory: "/Users/dev/ledger-svc",
            isWholeCommand: true,
            hostName: "Mac mini"
        )
    }

    /// A tool, whose arguments the Watch doesn't show -> never offers Allow on Watch.
    public static func makeNonCommandPendingApproval() -> WatchPendingApproval {
        WatchPendingApproval(
            id: "approval-non-command-step5",
            cascadeId: rateLimiterCascadeId,
            cascadeTitle: "Add rate limiter",
            stepIndex: 5,
            totalSteps: 7,
            promptTitle: "Approval required",
            commandLine: "create_issue",
            isWholeCommand: false,
            hostName: "MacBook Pro",
            subject: WatchAskSubject(kind: .tool)
        )
    }

    /// What can be allowed on the Watch besides a command, because all of it is on the screen.
    public static func makeWholeAsk(_ kind: WatchAskKind) -> WatchPendingApproval {
        let (text, name): (String, String?) = switch kind {
        case .folder: ("~/code/shared-lib", nil)
        case .webPage: ("docs.github.com/rest", nil)
        case .download: ("staging.test\n→ ~/Downloads", "trace.zip")
        default: ("~/.config/app.yaml", nil)
        }
        return WatchPendingApproval(
            id: "approval-\(kind.rawValue)-step5",
            cascadeId: rateLimiterCascadeId,
            cascadeTitle: "Add rate limiter",
            stepIndex: 5,
            totalSteps: 7,
            promptTitle: "Approval required",
            commandLine: text,
            isWholeCommand: false,
            hostName: "MacBook Pro",
            subject: WatchAskSubject(kind: kind, name: name, isWhole: true)
        )
    }

    /// Canonical Watch snapshot matching the 8 reference mockups (`W01`..`W08`).
    public static func makeSnapshot(
        for scene: WatchVerifySceneCase = .sessions,
        ageMinutes: Int = 8,
        now: Date = Date()
    ) -> WatchCompanionSnapshot {
        // While it asks to be allowed, its page offers Review and not Hold to reply.
        let canReply = scene == .chatStream || scene == .voiceInput
        let rateLimiterStatus: WatchSessionStatus = canReply ? .running : .waitingApproval
        let rateLimiterChanges = (scene == .changedFilesGrouped) ? makeGroupedChanges() : makeCompactChanges()
        let approval = makePendingApproval()

        let sessions: [WatchSessionSnapshot] = [
            WatchSessionSnapshot(
                cascadeId: rateLimiterCascadeId,
                title: "Add rate limiter",
                status: rateLimiterStatus,
                isCloud: false,
                currentStepIndex: 6,
                totalSteps: 7,
                statusSubtitle: "Approve command",
                additions: rateLimiterChanges.totalAdditions,
                deletions: rateLimiterChanges.totalDeletions,
                hasUnread: true,
                hostId: "macbook-pro",
                hostName: "MacBook Pro",
                recentMessages: [
                    WatchChatBubbleItem(
                        id: "msg-user-voice-1",
                        isUser: true,
                        isVoiceInput: true,
                        text: "Use 1000/s on staging"
                    ),
                    WatchChatBubbleItem(
                        id: "msg-agent-1",
                        isUser: false,
                        isVoiceInput: false,
                        text: "Load test passed. p99 is 3.8 ms at 1000/s."
                    ),
                ],
                artifactSummary: makeWalkthroughSummary(),
                changes: rateLimiterChanges,
                pendingApproval: canReply ? nil : approval
            ),
            WatchSessionSnapshot(
                cascadeId: darkModeCascadeId,
                title: "Dark mode",
                status: .running,
                isCloud: true,
                currentStepIndex: 2,
                totalSteps: 5,
                statusSubtitle: "2 of 5",
                additions: 54,
                deletions: 12,
                hasUnread: false,
                hostId: "cloud",
                hostName: "Cloud",
                recentMessages: [
                    WatchChatBubbleItem(
                        id: "msg-dm-1",
                        isUser: true,
                        isVoiceInput: false,
                        text: "Sync system appearance across tabs"
                    ),
                    WatchChatBubbleItem(
                        id: "msg-dm-2",
                        isUser: false,
                        isVoiceInput: false,
                        text: "Updating theme tokens and verifying WCAG contrast."
                    ),
                ],
                artifactSummary: nil,
                changes: nil,
                pendingApproval: nil
            ),
            WatchSessionSnapshot(
                cascadeId: upgradeGoCascadeId,
                title: "Upgrade Go",
                status: .done,
                isCloud: false,
                currentStepIndex: 4,
                totalSteps: 4,
                statusSubtitle: "Done",
                additions: 42,
                deletions: 31,
                hasUnread: true,
                hostId: "macbook-pro",
                hostName: "MacBook Pro",
                recentMessages: [
                    WatchChatBubbleItem(
                        id: "msg-go-1",
                        isUser: false,
                        isVoiceInput: false,
                        text: "Updated go.mod and CI toolchain to Go 1.25. All tests pass."
                    ),
                ],
                artifactSummary: nil,
                changes: makeGroupedChanges(),
                pendingApproval: nil
            ),
        ]

        return WatchCompanionSnapshot(
            // Whole seconds, so it is the same after it was sent as JSON.
            generatedAt: Date(timeIntervalSince1970: now.timeIntervalSince1970.rounded(.down) - Double(ageMinutes * 60)),
            activeDeviceId: "macbook-pro",
            activeDeviceName: "MacBook Pro",
            activeDeviceKind: .laptop,
            activeDeviceOnline: true,
            devices: makeDevices(),
            sessions: sessions,
            activeApproval: approval
        )
    }

    /// `--watch-finished`: one that was read, one that failed and a failure that was opened, next to the unread one of
    /// `makeSnapshot`.
    public static func makeFinishedSessions() -> [WatchSessionSnapshot] {
        let items: [(id: String, title: String, status: WatchSessionStatus, subtitle: String, hasUnread: Bool)] = [
            (readCascadeId, "Ledger metrics", .done, "Done", false),
            (failedCascadeId, "Fix flaky test", .error, "Failed", true),
            (openedFailureCascadeId, "Retry budget", .error, "Failed", false),
        ]
        return items.map { item in
            WatchSessionSnapshot(
                cascadeId: item.id,
                title: item.title,
                status: item.status,
                isCloud: false,
                currentStepIndex: 3,
                totalSteps: 3,
                statusSubtitle: item.subtitle,
                hasUnread: item.hasUnread,
                hostId: "macbook-pro",
                hostName: "MacBook Pro"
            )
        }
    }

    /// Sample Implementation Plan summary demonstrating `<= 3` points + `Proceed` primary CTA (Double Tap + wrist-unlock gated).
    public static func makeImplementationPlanSummary() -> WatchArtifactSummarySnapshot {
        WatchArtifactSummarySnapshot(
            id: "plan-rate-limiter",
            title: "Plan",
            headline: "Per-tenant rate limiter",
            artifactPath: "/brain/implementation_plan.md",
            points: [
                WatchArtifactPoint(
                    index: 1,
                    spans: [
                        WatchStyledTextSpan(text: "Add token bucket in ", kind: .plain),
                        WatchStyledTextSpan(text: "ratelimit.go", kind: .code),
                    ]
                ),
                WatchArtifactPoint(
                    index: 2,
                    spans: [
                        WatchStyledTextSpan(text: "Wire middleware on ", kind: .plain),
                        WatchStyledTextSpan(text: "POST /transfers", kind: .code),
                    ]
                ),
                WatchArtifactPoint(
                    index: 3,
                    spans: [
                        WatchStyledTextSpan(text: "Target p99 under ", kind: .plain),
                        WatchStyledTextSpan(text: "5 ms", kind: .metricHighlight),
                    ]
                ),
            ],
            primaryAction: .proceed
        )
    }

    /// What the microphone hears in samples.
    public static let sampleReplyWords = "Use one thousand per second"
    public static let sampleNewTaskWords = "Health check"
}
