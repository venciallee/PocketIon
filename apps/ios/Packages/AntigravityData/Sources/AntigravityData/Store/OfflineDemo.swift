import Foundation

/// What the offline demo shows: the made-up data of the pictures, but every conversation has something in it, and files
/// belong to their project. The same as `OfflineDemo.kt`.
enum OfflineDemo {
    private static let shortTurn: TimeInterval = 240
    private static let ledger = "file:///Users/dev/code/ledger-svc" // Only in the offline demo. no-prod-mock-leak: allow
    private static let webConsole = "cloud://acme/web-console"
    private static let tokensFile = "src/theme/tokens.ts"

    private static let prompts = [
        "cas-release-checklist": "Go through the release checklist for v2.3 and write the walkthrough.",
        "cas-upgrade-go": "Upgrade ledger-svc to Go 1.25 and fix whatever breaks.",
        "cas-dark-mode-cloud": "Add dark mode to the settings page.",
        "cas-audit-bundle-size": "Find out what makes the web bundle so big.",
        "cas-idempotency-payouts": "Give payouts idempotency keys, so that a retry never pays twice.",
        "cas-pgx-v5-migration": "Move the settlement store to pgx v5.",
    ]

    private static let ledgerFiles = [
        "ctx-ratelimit": "\(ledger)/internal/middleware/ratelimit.go",
        "ctx-load-folder": "\(ledger)/load",
    ]

    /// Short conversations for the rows that have none on the pictures, where nobody opens them.
    static func steps(
        written: [String: [CascadeStep]],
        summaries: [CascadeSummary]
    ) -> [String: [CascadeStep]] {
        let missing = summaries.filter { written[$0.cascadeId]?.isEmpty ?? true }
        return written.merging(missing.map { ($0.cascadeId, shortConversation($0)) }) { _, short in short }
    }

    static func contextCandidates(_ written: [ContextCandidateItem]) -> [ContextCandidateItem] {
        let unchosen = written.map { item in
            var item = item
            item.isSelected = false
            item.targetUri = ledgerFiles[item.id] ?? item.targetUri
            return item
        }
        return unchosen + [
            webConsoleFile("ctx-dark-mode-toggle", "src/pages/settings/DarkModeToggle.tsx"),
            webConsoleFile("ctx-tokens", tokensFile),
            ContextCandidateItem(
                id: "ctx-theme-folder", category: .folder, title: "theme/", subtitle: "src", chipLabel: "@theme/",
                targetUri: "\(webConsole)/src/theme"
            ),
        ]
    }

    /// Nobody works on a message here. Saying so is better than a message with nothing after it.
    static func replyWords(_ language: AppLanguage) -> String {
        language.t(
            "This is the offline demo, so no agent works on your message.",
            "这里是离线演示，没有 Agent 处理你的消息。"
        )
    }

    static func reply(cascadeId: String, stepIndex: Int, text: String, at time: Date) -> CascadeStep {
        CascadeStep(
            cascadeId: cascadeId, stepIndex: stepIndex, type: .plannerResponse, status: .done, createdAt: time,
            plannerResponse: PlannerResponsePayload(response: text)
        )
    }

    private static func shortConversation(_ summary: CascadeSummary) -> [CascadeStep] {
        let preview = summary.lastMessagePreview ?? ""
        let conversation = [
            CascadeStep(
                cascadeId: summary.cascadeId, stepIndex: 0, type: .userInput, status: .done,
                createdAt: summary.updatedAt.addingTimeInterval(-shortTurn),
                userInput: prompts[summary.cascadeId] ?? summary.title
            ),
            reply(
                cascadeId: summary.cascadeId, stepIndex: 1, text: preview.isEmpty ? summary.title : preview,
                at: summary.updatedAt
            ),
        ]
        guard summary.status == .inProgress else { return conversation }
        return conversation + [
            CascadeStep(
                cascadeId: summary.cascadeId, stepIndex: 2, type: .codeAction, status: .inProgress,
                createdAt: summary.updatedAt,
                codeAction: CodeActionPayload(
                    targetFileUri: "\(summary.workspaceUri)/\(tokensFile)", description: summary.title,
                    additions: summary.totalAdditions, deletions: summary.totalDeletions
                )
            ),
        ]
    }

    private static func webConsoleFile(_ id: String, _ path: String) -> ContextCandidateItem {
        let name = (path as NSString).lastPathComponent
        return ContextCandidateItem(
            id: id, category: .files, title: name, subtitle: (path as NSString).deletingLastPathComponent,
            chipLabel: "@\(name)", targetUri: "\(webConsole)/\(path)"
        )
    }
}

extension AntigravitySessionStore {
    /// The demo says that it is paired, but no computer is there to be asked.
    var hasComputerToAsk: Bool { (hasPairedBackend || isLiveBackendConnected) && !isInteractiveDemoMode }

    /// Where nothing is at work, a message to the demo gets the one answer there is: that nobody reads it.
    func demoReply(to message: CascadeStep, after earlier: [CascadeStep]) -> CascadeStep? {
        guard isInteractiveDemoMode else { return nil }
        let summary = summaries.first { $0.cascadeId == message.cascadeId }
        let isBusy = !earlier.isEmpty && (summary?.isEffectivelyRunning == true || summary?.status == .waiting)
        guard !isBusy else { return nil }
        return OfflineDemo.reply(
            cascadeId: message.cascadeId, stepIndex: message.stepIndex + 1,
            text: OfflineDemo.replyWords(appearancePreferences.language), at: message.createdAt
        )
    }
}
