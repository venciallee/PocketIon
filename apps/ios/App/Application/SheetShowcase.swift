import AntigravityData
import SwiftUI

// Sheets for pictures and UI tests: real ones, over a chat, with made-up data.

extension ShowcaseSceneCase {
    var isSheet: Bool {
        switch self {
        case .conversationOverview, .artifactsLoading, .artifactsEmpty, .artifactsFailed, .artifactsOffline,
             .sheetSearch, .sheetForm, .sheetFormTyped, .sheetShort, .sheetShortPinned:
            true
        default:
            false
        }
    }

    /// Takes the made-up artifacts away again where the picture is about having none.
    @MainActor
    func setUpArtifacts(in store: AntigravitySessionStore) {
        guard self == .artifactsLoading || self == .artifactsEmpty || self == .artifactsFailed else { return }
        store.activeArtifacts = []
        store.activeTurnDiffs = []
        store.conversationOverview = ConversationOverviewSnapshot()
        if self == .artifactsFailed { store.artifactsLoadFailure = SheetListFailure(kind: .noAnswer) }
    }
}

struct SheetShowcaseScene<Sheet: View>: View {
    let store: AntigravitySessionStore
    @ViewBuilder let sheet: () -> Sheet

    @State private var isPresented = false

    var body: some View {
        CascadeChatViewController(store: store)
            .sheet(isPresented: $isPresented, content: sheet)
            .task { isPresented = true }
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
                            isSelected: branch == picked,
                            isDisabled: branch == Self.openElsewhere
                        )
                    }
                    .buttonStyle(.plain)
                }
            }
        } pinned: {
            PocketIonSheetSection {
                Toggle(lang.t("New worktree", "新建工作树"), isOn: $newWorktree)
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
                PocketIonListRow(title: "main", trailingValue: "MacBook Pro")
            }
        }
        .accessibilityIdentifier("sheet_showcase_form")
    }
}

struct SheetShowcaseShort: View {
    @Environment(\.appLanguage) private var lang
    let hasPinned: Bool
    @State private var picked = 0

    var body: some View {
        Group {
            if hasPinned {
                PocketIonModalSheet(.short, header: header) {
                    rows
                } pinned: {
                    PocketIonSheetPinnedButton(lang.t("Compare", "比较")) {}
                }
            } else {
                PocketIonModalSheet(.short, header: header) { rows }
            }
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
                        isSelected: index == picked
                    )
                }
                .buttonStyle(.plain)
            }
        }
    }
}
