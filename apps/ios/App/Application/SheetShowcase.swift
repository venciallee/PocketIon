import AntigravityData
import SwiftUI

// Sheets for pictures and UI tests: real ones, over a chat, with made-up data.

extension ShowcaseSceneCase {
    var isSheet: Bool {
        switch self {
        case .conversationOverview, .artifactsLoading, .artifactsEmpty, .artifactsFailed, .artifactsOffline,
             .sheetSearch, .sheetForm, .sheetFormTyped, .sheetFormPages, .sheetFew, .sheetFewLoads, .sheetShort,
             .sheetShortPinned:
            true
        default:
            false
        }
    }

    private static let pullRequest = GitHubPullRequestInfo(
        ownerRepo: "example/ledger-svc",
        number: 42,
        title: "Limit transfers per account",
        url: "https://github.com/example/ledger-svc/pull/42"
    )

    static let webPage = ArtifactSnapshot(
        artifactPath: "/brain/latency_report.html",
        title: "Latency report",
        summary: "p99 per endpoint",
        kind: .generativeUIHTML,
        content: "<h1>Latency report</h1><p>p99 of POST /transfers went from 48 ms to 41 ms.</p>"
    )

    /// Adds a pull request to the made-up artifacts, and takes all of them away again where the picture is about having
    /// none.
    @MainActor
    func setUpArtifacts(in store: AntigravitySessionStore) {
        if self == .conversationOverview { store.conversationOverview.pullRequests = [Self.pullRequest] }
        if self == .artifactPage { store.activeArtifacts = [Self.webPage] }
        guard self == .artifactsLoading || self == .artifactsEmpty || self == .artifactsFailed else { return }
        store.activeArtifacts = []
        store.activeTurnDiffs = []
        store.conversationOverview = ConversationOverviewSnapshot()
        if self == .artifactsFailed { store.artifactsLoadFailure = SheetListFailure(kind: .noAnswer) }
    }
}

struct SheetShowcaseScene<Sheet: View>: View {
    let store: AntigravitySessionStore
    var isOverHome = false
    /// For a sheet that closes itself through the store.
    var route: AntigravityModalSheet?
    @ViewBuilder let sheet: () -> Sheet

    @State private var isPresented = false

    var body: some View {
        Group {
            if isOverHome {
                AgentsHomeViewController(store: store)
            } else {
                CascadeChatViewController(store: store)
            }
        }
        .sheet(isPresented: $isPresented, content: sheet)
        .task {
            if let route { store.presentedSheet = route }
            isPresented = true
        }
        .onChange(of: store.presentedSheet) { _, new in
            if route != nil, new == nil { isPresented = false }
        }
    }
}

/// A long list with a search field and a switch pinned below it.
struct SheetShowcaseSearch: View {
    @Environment(\.appLanguage) private var lang
    @State private var query = ""
    @State private var picked = "main"
    @State private var newWorktree = true

    private static let openHere = "feat/transfer-rate-limiter"
    private static let openElsewhere = "fix/settlement-clock"
    private static let branches = ["main", openHere, openElsewhere] + (1...40).map { "feat/ledger-export-\($0)" }

    private var found: [String] {
        query.isEmpty ? Self.branches : Self.branches.filter { $0.localizedCaseInsensitiveContains(query) }
    }

    private func secondLine(_ branch: String) -> String? {
        switch branch {
        case Self.openHere: lang.t("In this worktree", "在此工作树中")
        case Self.openElsewhere: lang.t("In another worktree · ~/code/ledger-svc-wt", "已在其他 Worktree · ~/code/ledger-svc-wt")
        default: nil
        }
    }

    var body: some View {
        PocketIonModalSheet(
            .list,
            header: .search(lang.t("Search 43 branches", "搜索 43 个分支"), text: $query),
            state: found.isEmpty
                ? .empty(title: lang.t("No branches found", "没有找到分支"), message: "“\(query)”")
                : .content
        ) {
            PocketIonSheetSection("ledger-svc") {
                ForEach(found, id: \.self) { branch in
                    Button {
                        picked = branch
                    } label: {
                        PocketIonListRow(
                            title: branch,
                            titleWeight: .regular,
                            subtitle: secondLine(branch),
                            isSelected: branch == picked
                        )
                    }
                    .buttonStyle(.pocketIonRow)
                    .disabled(branch == Self.openElsewhere)
                }
            }
        } pinned: {
            PocketIonSheetSection {
                Toggle(PocketIonWords.newWorktree(lang), isOn: $newWorktree)
                    .pocketIonFont(.callout)
                    .pocketIonSheetRow(lines: 1, hasIcon: false)
            }
        }
        .accessibilityIdentifier("sheet_showcase_search")
    }
}

struct SheetShowcaseForm: View {
    @Environment(\.appLanguage) private var lang
    @Environment(\.dismiss) private var dismiss
    @State var name: String
    /// Opens the list to pick from, in the same sheet.
    var pickFrom: (() -> Void)?

    var body: some View {
        PocketIonModalSheet(
            .form,
            header: .title(lang.t("New branch", "新建分支"), subtitle: "ledger-svc", wayOut: .cancel),
            action: .init(lang.t("Create", "创建"), isEnabled: !name.isEmpty) { dismiss() },
            isDirty: !name.isEmpty
        ) {
            PocketIonSheetSection(lang.t("Name", "名称")) {
                TextField("feat/…", text: $name)
                    .pocketIonFont(.callout)
                    .accessibilityIdentifier("sheet-showcase-name")
                    .pocketIonSheetRow(lines: 1, hasIcon: false)
            }
            PocketIonSheetSection(lang.t("From", "来自")) {
                if let pickFrom {
                    Button(action: pickFrom) {
                        PocketIonListRow(title: "main", trailingValue: "MacBook Pro", showsChevron: true)
                    }
                    .buttonStyle(.pocketIonRow)
                    .accessibilityIdentifier("sheet-showcase-from")
                } else {
                    PocketIonListRow(title: "main", trailingValue: "MacBook Pro")
                }
            }
        }
        .accessibilityIdentifier("sheet_showcase_form")
    }
}

/// The form with something typed, and a page that covers it.
struct SheetShowcaseFormPages: View {
    private enum Page: Hashable { case from }

    @Environment(\.appLanguage) private var lang
    @State private var path: [Page] = []

    var body: some View {
        PocketIonSheetStack(path: $path) {
            SheetShowcaseForm(name: "feat/rate-limit") { path.append(.from) }
        } destination: { _ in
            PocketIonModalSheet(.list, header: .title(lang.t("From", "来自"), wayOut: .back)) {
                PocketIonSheetSection {
                    PocketIonListRow(title: "main", titleWeight: .regular, isSelected: true)
                    PocketIonListRow(title: "fix/settlement-clock", titleWeight: .regular)
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("sheet_showcase_form_pages")
    }
}

/// A list with two rows: there from the start, or after a wait.
struct SheetShowcaseFew: View {
    private static let wait: Duration = .seconds(4)

    @Environment(\.appLanguage) private var lang
    let loads: Bool
    @State private var isLoaded = false

    var body: some View {
        PocketIonModalSheet(
            .list,
            header: .title(lang.t("Worktrees", "工作树")),
            state: loads && !isLoaded ? .loading : .content,
            skeleton: .init(lang.t("worktrees", "工作树"), showsIcon: false)
        ) {
            PocketIonSheetSection {
                ForEach(["ledger-svc", "ledger-svc-wt"], id: \.self) { name in
                    PocketIonListRow(title: name, titleWeight: .regular, subtitle: "~/code/\(name)")
                }
            }
        }
        .accessibilityIdentifier("sheet_showcase_few")
        .task {
            do {
                try await Task.sleep(for: Self.wait)
                isLoaded = true
            } catch {
                return // Closed before the rows came.
            }
        }
    }
}

struct SheetShowcaseShort: View {
    @Environment(\.appLanguage) private var lang
    let hasPinned: Bool
    @State private var picked = 0

    var body: some View {
        PocketIonModalSheet(.short, header: header, showsPinned: hasPinned) {
            rows
        } pinned: {
            PocketIonSheetPinnedButton(lang.t("Compare", "比较")) {}
        }
        .accessibilityIdentifier("sheet_showcase_short")
    }

    private var header: PocketIonSheetHeader {
        .title(lang.t("Compare with", "比较对象"))
    }

    private var rows: some View {
        PocketIonSheetSection {
            ForEach(Array(["main", "feat/ratelimit", "fix/settlement-clock"].enumerated()), id: \.offset) { index, branch in
                Button {
                    picked = index
                } label: {
                    PocketIonListRow(
                        title: branch,
                        titleWeight: .regular,
                        subtitle: index == 1 ? lang.t("4 files changed", "4 个文件有变更") : nil,
                        subtitleDot: index == 1 ? .amber : nil,
                        subtitleState: index == 1 ? PocketIonWords.needsReview(lang) : nil,
                        isSelected: index == picked
                    )
                }
                .buttonStyle(.pocketIonRow)
            }
        }
    }
}
