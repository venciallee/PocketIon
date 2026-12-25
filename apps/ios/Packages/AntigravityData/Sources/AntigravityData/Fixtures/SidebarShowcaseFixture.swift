import Foundation

/// Made-up sidebar with fourteen pinned conversations. Nine of them are behind "9 more".
extension AntigravitySessionStore {
    /// `isOffline`: the computer was lost while conversations ran on it. `isFolded`: Pinned, the project and Recents are closed.
    public static func makeSidebarVerificationStore(isOffline: Bool = false, isFolded: Bool = false) -> AntigravitySessionStore {
        let store = makeESDDVerificationStore()
        store.hasPairedBackend = true
        store.isSidebarPresented = true
        // A scene keeps its preferences in memory. Without the app's language there are no pictures in Chinese.
        if let language = UserDefaultsPreferencesStore().string(forKey: appLanguageDefaultsKey) {
            store.appearancePreferences.language = AppLanguage.fromTag(language)
        }
        let hour: TimeInterval = 3_600, day: TimeInterval = 86_400
        let pinned: [CascadeSummary] = [
            row("token-bucket", "Token bucket for transfers", .inProgress, age: 60, isPinned: true),
            row("ledger-export", "Ledger export as CSV", .waiting, age: 120, isPinned: true),
            row("search-index", "Search index rebuild", age: 2 * hour, isPinned: true),
            row("settings-page", "Move the settings to one page", age: day, isPinned: true),
            row("release-notes", "Release notes for 2.4", age: 4 * day, isPinned: true),
            row("invoice-rounding", "Invoice rounding for refunds", .waiting, age: 4 * day + hour, isPinned: true),
            row("webhook-retries", "Webhook retries with backoff", age: 5 * day, isPinned: true, isUnread: true),
            row("audit-export", "Audit log export for admins", age: 6 * day, isPinned: true, isUnread: true),
            row("pgx-pool", "Migrate the pool to pgx v5", age: 8 * day, isPinned: true),
            row("dark-tables", "Dark colours for tables", age: 9 * day, isPinned: true),
            row("load-test", "Load test for the settlement batch", age: 12 * day, isPinned: true),
            row("feature-flags", "Feature flags in the console", age: 15 * day, isPinned: true),
            row("cache-keys", "Shorter cache keys", age: 20 * day, isPinned: true),
            row("onboarding-copy", "Onboarding copy, second round", age: 40 * day, isPinned: true),
        ]
        let others: [CascadeSummary] = [
            row("rate-limiter", "Rate limiter for transfers", .inProgress, age: 60),
            row("flaky-settlement", "Fix the flaky settlement test", age: 600, isUnread: true),
            row("statement-import", "Import of bank statements", .error, age: 1_800, isUnread: true),
            row("upgrade-go", "Upgrade to Go 1.25", age: hour),
            row("webhook-docs", "Webhook signatures and docs", age: hour + 60),
            row("shell-setup", "Shell setup on a new computer", project: "outside-of-project", age: 3 * hour),
            row("sql-question", "Which index does this query use", project: "outside-of-project", age: 3 * day),
        ]
        store.summaries = (pinned + others).map { summary in
            guard isOffline, summary.isEffectivelyRunning || summary.status == .waiting else { return summary }
            var lost = summary
            lost.status = .unspecified
            lost.wasRunningWhenHostWasLost = true
            return lost
        }
        if isFolded {
            store.appearancePreferences.collapsedProjectIds = [
                pinnedSectionCollapseId, "ledger-svc", AntigravityCloudDetector.noProjectDisplayName,
            ]
        }
        return store
    }

    private static func row(
        _ id: String,
        _ title: String,
        _ status: CortexStepStatus = .done,
        project: String = "ledger-svc",
        age: TimeInterval,
        isPinned: Bool = false,
        isUnread: Bool = false
    ) -> CascadeSummary {
        CascadeSummary(
            cascadeId: id,
            title: title,
            projectSlug: project,
            workspaceUri: project == "ledger-svc" ? "file:///Users/dev/code/ledger-svc" : "",
            status: status,
            stepCount: 4,
            updatedAt: verificationNow.addingTimeInterval(-age),
            isPinned: isPinned,
            isUnread: isUnread,
            originInstanceUuid: "macbook-pro-local",
            originHostName: "MacBook Pro"
        )
    }
}
