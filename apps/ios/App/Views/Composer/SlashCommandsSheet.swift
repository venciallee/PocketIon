import SwiftUI
import AntigravityData

/// Commands and skills to start a message with: a sheet of its own, or a page of Add Context with a search field. A tap
/// puts one into the message and closes the sheet.
struct SlashCommandsSheet: View {
    @Bindable var store: AntigravitySessionStore
    var isCloudSession: Bool
    var isNewConversation: Bool
    var workspaceUri = ""
    var instanceUuidOverride: String?
    /// Set when it opens inside another sheet: Back goes there.
    var backIdentifier: String?
    /// Without it the draft of the page behind takes the command.
    var onPick: ((SlashCommandItem) -> Void)?
    var onDismiss: (() -> Void)?

    @Environment(\.dismiss) private var dismiss
    @State private var query = ""

    private struct Item: Identifiable {
        let command: String
        let summary: String
        var source: SlashCommandItem?

        var id: String { command }
        var name: String { String(command.dropFirst()) }
    }

    private var lang: AppLanguage { store.appearancePreferences.language }
    private var typed: String { query.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        let found = store.isVerificationMode ? [] : store.filteredSlashCommands(
            for: "/\(typed)",
            isRemoteOverride: isCloudSession,
            isNewConversation: isNewConversation
        )
        let actions = store.isVerificationMode ? samples(sampleActions) : items(found.filter { !$0.isSkillSection })
        let skills = store.isVerificationMode ? samples(sampleSkills) : items(found.filter(\.isSkillSection))

        PocketIonModalSheet(
            .list,
            header: backIdentifier == nil
                ? .title(lang.t("Actions", "快捷指令"))
                : .search(lang.t("Search actions", "搜索快捷指令"), text: $query, wayOut: .back),
            state: actions.isEmpty && skills.isEmpty
                ? .empty(title: PocketIonWords.noMatches(typed, lang), message: lang.t("Try another word.", "换个词试试。"))
                : .content,
            lastRow: lastRow,
            identifiers: .init(back: backIdentifier ?? "btn-sheet-back", searchField: "context-actions-search-input"),
            onClose: onDismiss
        ) {
            if !actions.isEmpty {
                PocketIonSheetSection {
                    ForEach(actions) { row($0, icon: "slash.circle", slot: .ionBlue, identifier: "slash-item-\($0.name)") }
                }
            }
            if !skills.isEmpty {
                PocketIonSheetSection(lang.t("Skills", "技能")) {
                    ForEach(skills) { row($0, icon: "cube", slot: .cyan, identifier: "slash-skill-\($0.name)") }
                }
            }
        }
        .accessibilityIdentifier("slash-menu-card")
        .task { await refresh(force: false) }
    }

    private func row(_ item: Item, icon: String, slot: PocketIonAccentSlot, identifier: String) -> some View {
        Button {
            pick(item)
        } label: {
            PocketIonListRow(
                leading: .badge(systemName: item.source?.icon.sfSymbolName ?? icon, slot: slot),
                title: item.command,
                subtitle: item.summary
            )
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityIdentifier(identifier)
    }

    private func pick(_ item: Item) {
        if let onPick, let source = item.source { return onPick(source) }
        let ref = item.source.map(ComposerNameRef.fromSlashCommand)
            ?? ComposerNameRef.command(label: item.command)
        if isNewConversation {
            store.homeDraft = store.homeDraft.insertingFromSheet(ref, atAttachmentCursor: nil, wasTouched: false).draft
        } else {
            store.composerDraft = store.composerDraft.insertingFromSheet(ref, atAttachmentCursor: nil, wasTouched: false).draft
        }
        if let onDismiss { onDismiss() } else { dismiss() }
    }

    private func items(_ commands: [SlashCommandItem]) -> [Item] {
        commands.map { Item(command: $0.command, summary: $0.summary, source: $0) }
    }

    // MARK: - Skills come from the computer

    private var lastRow: PocketIonSheetLastRow? {
        guard !isCloudSession, !store.isVerificationMode else { return nil }
        if store.isRefreshingSlashCommands { return .loading }
        guard store.canRetrySlashCommandsDiscovery else { return nil }
        return .failed(PocketIonWords.couldnt(lang.t("load skills", "加载技能"), lang)) {
            Task { await refresh(force: true) }
        }
    }

    private func refresh(force: Bool) async {
        guard !isCloudSession else { return }
        let workspace = workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines)
        await store.refreshSlashCommands(
            workspaceUris: workspace.isEmpty ? [] : [workspace],
            cascadeId: isNewConversation ? nil : store.activeCascadeId,
            instanceUuidOverride: instanceUuidOverride,
            force: force,
            userInitiated: true
        )
    }

    // MARK: - Made up, for pictures

    private func samples(_ items: [Item]) -> [Item] {
        typed.isEmpty ? items : items.filter { $0.command.localizedCaseInsensitiveContains(typed) }
    }

    private var sampleActions: [Item] {
        var items = [
            Item(command: "/plan", summary: lang.t("Explore first, then draft a reviewable plan", "先探索代码，再起草可审查的计划")),
            Item(command: "/goal", summary: lang.t("Keep working until the goal is verified", "持续推进，直到目标验证通过")),
            Item(command: "/schedule", summary: lang.t("Wake this conversation later", "稍后自动唤醒此对话")),
            Item(command: "/automation", summary: lang.t("Set up a recurring automation", "设置周期性自动化"))
        ]
        if store.includeSideQuestionInSlashMenu || store.isSideQuestionSupportedForActiveConversation {
            items.append(Item(command: "/btw", summary: lang.t("Side question in a read-only fork", "在只读分叉中顺便提问")))
        }
        return items
    }

    private var sampleSkills: [Item] {
        [
            Item(command: "/go-testing", summary: lang.t("Table-driven tests with -race", "使用 -race 运行表驱动测试")),
            Item(command: "/api-review", summary: lang.t("Check handlers against API rules", "按 API 规范检查接口处理器"))
        ]
    }
}
