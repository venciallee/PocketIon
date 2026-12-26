import AntigravityData
import SwiftUI

// The sheets of a conversation for pictures and UI tests (UE PR 22), with made-up data.

extension ShowcaseSceneCase {
    var isConversationSheet: Bool {
        switch self {
        case .activity, .activityOffline, .activityFailed, .swarmLoading, .folderMissing,
             .location, .locationOffline, .locationLong, .addContext, .permissions, .displayOptions, .compat,
             .sideQuestion, .agentQuestion, .newQuestion, .feedback, .commandOutput, .fileChanges:
            true
        default:
            false
        }
    }

    @MainActor
    func setUpConversationSheet(in store: AntigravitySessionStore) {
        if self == .appUpdate {
            store.latestAppUpdateResult = AppUpdateCheckResult(
                status: .updateAvailable, currentVersion: "1.0", latestVersion: "1.1", releaseDate: "2026-09-15",
                releaseHighlights: ["Sheets open at half and grow when you scroll"]
            )
        }
        if self == .sideQuestion {
            store.sideQuestionThread = SideQuestionThread(
                parentCascadeId: store.activeCascadeId,
                messages: [
                    SideQuestionMessage(isUser: true, text: "Why a token bucket?"),
                    SideQuestionMessage(isUser: false, text: "It lets short bursts through and still holds the average."),
                ]
            )
        }
        if self == .activityFailed || self == .swarmLoading {
            store.conversationOverview = ConversationOverviewSnapshot()
            store.activeSteps = []
        }
        guard self == .activity || self == .activityOffline else { return }
        // One waits, one runs, five are over.
        store.conversationOverview = ConversationOverviewSnapshot()
        store.activeSteps = ActivityShowcase.steps(of: store.activeCascadeId, now: AntigravitySessionStore.verificationNow)
    }
}

private enum ActivityShowcase {
    private struct Command {
        let title: String
        let line: String
        let minutesAgo: Double
        var exitCode = 0
    }

    private static let folder = "/Users/dev/code/ledger-svc"

    private static let finished = [
        Command(title: "Sync the local branch", line: "git pull --ff-only origin main", minutesAgo: 4),
        Command(title: "Build with bundle analysis", line: "npm run build -- --analyze", minutesAgo: 9, exitCode: 1),
        Command(title: "Add the limits table", line: "psql -f migrations/0042_limits_per_account.sql", minutesAgo: 12),
        Command(title: "Load test staging", line: "vegeta attack -rate=2000 -duration=60s", minutesAgo: 26),
        Command(title: "Format the changed files", line: "gofmt -w internal/limit", minutesAgo: 41),
    ]

    static func steps(of cascadeId: String, now: Date) -> [CascadeStep] {
        let done = finished.reversed().enumerated().map { index, command in
            step(
                cascadeId, index, command.title, command.line,
                status: command.exitCode == 0 ? .done : .error,
                startedAt: now.addingTimeInterval(-command.minutesAgo * 60 - 30),
                completedAt: now.addingTimeInterval(-command.minutesAgo * 60),
                exitCode: command.exitCode
            )
        }
        let running = step(
            cascadeId, done.count, "Run the race tests", "go test ./... -race -count=20",
            status: .inProgress, startedAt: now.addingTimeInterval(-161)
        )
        let waiting = CascadeStep(
            cascadeId: cascadeId, stepIndex: done.count + 1, type: .subagentInvocation, status: .waiting,
            createdAt: now.addingTimeInterval(-90),
            subagent: SubagentPayload(
                subagentId: "limits-docs", role: "Write the limits guide", modelLabel: "", status: .waiting,
                waitingApprovalTitle: "Allow git push?"
            )
        )
        return done + [running, waiting]
    }

    private static func step(
        _ cascadeId: String,
        _ index: Int,
        _ title: String,
        _ line: String,
        status: CortexStepStatus,
        startedAt: Date,
        completedAt: Date? = nil,
        exitCode: Int? = nil
    ) -> CascadeStep {
        CascadeStep(
            cascadeId: cascadeId, stepIndex: index, type: .runCommand, status: status, createdAt: startedAt,
            runCommand: RunCommandPayload(commandId: "showcase-\(index)", commandLine: line, cwd: folder, exitCode: exitCode),
            completedAt: completedAt,
            fallbackSummary: title
        )
    }
}

/// The sheet itself, over a chat or over Home.
struct ConversationSheetShowcase: View {
    let store: AntigravitySessionStore
    let showcaseCase: ShowcaseSceneCase

    /// 60 characters: it must be there in full, at any text size.
    private static let longBranch = "feature/payments-ledger-rate-limiter-with-token-bucket-retry"
    private static let twoHours: TimeInterval = 7_200

    var body: some View {
        SheetShowcaseScene(store: store, isOverHome: showcaseCase == .displayOptions, route: route) {
            switch showcaseCase {
            case .activityOffline:
                ConversationActivitySheetView(store: store, showcase: .offline)
            case .activityFailed:
                ConversationActivitySheetView(store: store, showcase: .failed)
            case .swarmLoading:
                ConversationActivitySheetView(store: store, initialTab: .swarm, showcase: .loading)
            case .folderMissing:
                RemoteFolderPickerPage(
                    store: store,
                    request: RemoteFolderRequest(
                        hostId: nil, hostName: "MacBook Pro", path: "/Users/dev/gone", keepsTypedText: false
                    ),
                    onSelectFolder: { _ in }
                )
            case .location:
                location(.online, branch: "feat/transfer-rate-limiter")
            case .locationOffline:
                location(.offline, branch: "feat/transfer-rate-limiter")
            case .locationLong:
                location(.online, branch: Self.longBranch)
            case .addContext:
                AddContextSheetView(
                    store: store, isNewConversationContext: false, workspaceUri: "file:///Users/dev/code/ledger-svc",
                    onPickPhotos: {}, onPickDeviceFile: {}
                )
            case .permissions:
                PermissionsSheetView(store: store, isRemoteOverride: false, conversationCascadeId: store.activeCascadeId)
            case .displayOptions:
                DisplayOptionsSheetView(store: store)
            case .compat:
                DesktopCompatUpdateGuideSheet(
                    assessment: DesktopCompatibilityAssessment(
                        action: .recommendDesktopUpgrade(
                            serverVersion: "2.31.2", missingCapabilities: [.backgroundTaskList, .sideQuestion]
                        ),
                        serverVersion: "2.31.2", range: .current, dismissKey: nil
                    ),
                    hostName: "MacBook Pro", appVersion: "1.0", lang: store.appearancePreferences.language,
                    onRetryCheck: {},
                    onCopied: {}
                )
            case .sideQuestion:
                SideQuestionSheetView(store: store)
            case .agentQuestion:
                StructuredQuestionCardView(store: store, sheetKind: .list)
            case .newQuestion:
                StructuredQuestionCardView(store: store, sheetKind: .form)
            case .feedback:
                FeedbackIssueSheetView(
                    environment: FeedbackEnvironmentSnapshot(
                        deviceModel: "iPhone", osVersion: "iOS 26.0", appVersion: "1.0", appBuild: "1"
                    ),
                    language: store.appearancePreferences.language,
                    onClose: { store.presentedSheet = nil }
                )
            case .commandOutput:
                CommandOutputFullScreenSheetView(
                    sentence: Self.sentence, commandLine: Self.command, output: Self.output, exitCode: 0, durationMs: 4_200,
                    hostLabel: "MacBook Pro", lang: store.appearancePreferences.language,
                    onDismiss: { store.presentedSheet = nil }
                )
            case .fileChanges:
                SingleFileDiffSheetView(store: store, filePath: changedFile)
            default:
                ConversationActivitySheetView(store: store)
            }
        }
    }

    private static let sentence = "Ran the tests for the limiter"
    private static let command = "go test ./internal/limit/..."
    private static let output = "ok   ledger-svc/internal/limit   1.204s\nok   ledger-svc/internal/limit/store   0.418s"

    private var changedFile: String { store.activeTurnDiffs.first?.filePath ?? "" }

    /// What the app would have open: these sheets close by taking it away.
    private var route: AntigravityModalSheet? {
        switch showcaseCase {
        case .sideQuestion: .sideQuestion
        case .agentQuestion: .askQuestion(stepIndex: 0)
        case .newQuestion: .newCascadeSheet
        case .feedback: .feedbackIssue(initialTitle: nil)
        case .commandOutput:
            .commandOutput(
                sentence: Self.sentence, commandLine: Self.command, output: Self.output, exitCode: 0, durationMs: 4_200,
                hostLabel: "MacBook Pro", isRunning: false
            )
        case .fileChanges: .fileDiffPreview(filePath: changedFile, stepIndex: nil)
        default: nil
        }
    }

    private func location(_ state: ConversationPlace.State, branch: String) -> some View {
        ChatLocationSheet(
            computer: "MacBook Pro",
            place: ConversationPlace(
                state: state, isCloud: false,
                lastSeen: AntigravitySessionStore.verificationNow.addingTimeInterval(-Self.twoHours)
            ),
            project: "ledger-svc",
            path: "/Users/dev/code/ledger-svc",
            branch: branch,
            onReconnect: {},
            onClose: {}
        )
    }
}
