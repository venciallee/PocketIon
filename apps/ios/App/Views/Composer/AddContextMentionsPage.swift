import SwiftUI
import AntigravityData

/// Conversations, rules and plugins to mention, a page of Add Context. They are on the phone, so nothing loads here.
struct AddContextMentionsPage: View {
    @Bindable var store: AntigravitySessionStore
    let isCloudSession: Bool
    let isNewConversation: Bool
    let workspaceUri: String
    @Binding var picks: [ContextCandidateItem]
    let onAdd: () -> Void

    @State private var query = ""

    private static let limit = 50

    private struct Section: Identifiable {
        let category: ContextCategory
        let title: String
        let icon: String
        let slot: PocketIonAccentSlot

        var id: String { category.rawValue }
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var sections: [Section] {
        [
            Section(category: .mentions, title: lang.t("Conversations", "对话"), icon: "bubble.left.fill", slot: .neutral),
            Section(category: .rules, title: lang.t("Rules", "规则"), icon: "doc.text.fill", slot: .neutral),
            Section(category: .plugins, title: lang.t("Plugins", "插件"), icon: "puzzlepiece.extension.fill", slot: .cyan)
        ]
    }

    var body: some View {
        let items = Dictionary(
            grouping: store.filteredMentionCandidates(
                for: query,
                isCloudSession: isCloudSession,
                workspaceUri: workspaceUri,
                // The open conversation can't mention itself. A new one can mention all of them.
                activeCascadeId: isNewConversation ? "" : store.activeCascadeId,
                maxPerSection: Self.limit
            ),
            by: \.category
        )
        let shown = sections.filter { items[$0.category]?.isEmpty == false }

        PocketIonModalSheet(
            .list,
            header: .search(lang.t("Search mentions", "搜索引用"), text: $query, wayOut: .back),
            state: shown.isEmpty ? empty : .content,
            identifiers: .init(back: AddContextSheetView.backIdentifier, searchField: "context-mentions-search-input")
        ) {
            ForEach(shown) { section in
                PocketIonSheetSection(section.title) {
                    ForEach(items[section.category] ?? []) { row($0, in: section) }
                }
            }
        } pinned: {
            AddContextAddButton(count: picks.count, onAdd: onAdd)
        }
        .accessibilityIdentifier("add-context-mentions")
    }

    private var empty: PocketIonSheetState {
        let typed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        return typed.isEmpty
            ? .empty(
                title: lang.t("Nothing to mention yet", "还没有可引用的内容"),
                message: lang.t("Conversations and rules show up here.", "对话和规则会出现在这里。")
            )
            : .empty(title: PocketIonWords.noMatches(typed, lang), message: lang.t("Try another word.", "换个词试试。"))
    }

    private func row(_ item: ContextCandidateItem, in section: Section) -> some View {
        let isPicked = $picks.contains(item)
        return Button {
            $picks.toggle(item)
        } label: {
            PocketIonListRow(
                leading: .badge(systemName: section.icon, slot: section.slot),
                title: item.title,
                titleWeight: isPicked ? .semibold : .regular
            ) {
                AddContextPickMark(isPicked: isPicked)
            }
            .subtitle(item.timedSubtitle(lang))
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityAddTraits(isPicked ? .isSelected : [])
        .accessibilityIdentifier("mention-row-\(item.id)")
    }
}
