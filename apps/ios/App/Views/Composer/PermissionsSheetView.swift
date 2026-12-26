import SwiftUI
import AntigravityData

/// One permission preset, the same in the sheet and in Settings. What it allows stands in the second line.
struct PermissionPresetRow: View {
    @Environment(\.appLanguage) private var lang

    let preset: AgentPermissionPreset
    let isSelected: Bool
    /// The one that new conversations start with, or in a conversation the one it would have without a choice of its own.
    let isDefault: Bool

    private static let height: CGFloat = 70

    var body: some View {
        PocketIonListRow(
            leading: .badge(systemName: preset.semanticIcon.sfSymbolName, slot: Self.slot(for: preset)),
            title: preset.localizedTitle(for: lang),
            titleWeight: .regular,
            subtitleLineLimit: 2,
            line: line,
            isSelected: isSelected,
            minHeight: Self.height
        )
    }

    private var line: SheetRowLine {
        var parts: [SheetRowLine.Part] = []
        if isDefault { parts.append(.init(lang.t("Default", "默认"), tone: .quiet)) }
        if preset == .turbo { parts.append(.init(lang.t("Unrestricted", "无限制"), tone: .needsYou)) }
        parts.append(.init(summary, tone: .quiet))
        return SheetRowLine(parts)
    }

    private var summary: String {
        switch preset {
        case .requestReview: lang.t("Every command requires approval.", "每条命令都需要你的确认。")
        case .auto: lang.t("Sandboxed, agent decides the rest.", "沙箱隔离，其余由 Agent 判断。")
        case .turbo: lang.t("Run all commands without restrictions.", "直接运行所有命令。")
        case .defaultPolicy, .inheritGlobal: preset.localizedSummaryDescription(for: lang)
        }
    }

    /// The more it may do on its own, the warmer.
    static func slot(for preset: AgentPermissionPreset) -> PocketIonAccentSlot {
        switch preset {
        case .requestReview, .defaultPolicy: .emerald
        case .auto: .ionBlue
        case .turbo: .amber
        case .inheritGlobal: .neutral
        }
    }
}

/// What the agent may do without asking (`v2-ios-sheet-permissions`). A tap applies at once and closes the sheet. If the
/// computer doesn't take it, the old choice comes back and the sheet stays and says why.
public struct PermissionsSheetView: View {
    @Bindable public var store: AntigravitySessionStore
    public var isRemoteOverride: Bool?
    public var isGlobalSettings: Bool
    public var conversationCascadeId: String?
    public var onDismiss: (() -> Void)?
    /// Set when it opens inside another sheet: Back goes there.
    private let backIdentifier: String?

    @Environment(\.dismiss) private var dismiss
    /// The choice that couldn't be saved.
    @State private var failed: AgentPermissionPreset?

    public init(
        store: AntigravitySessionStore,
        isRemoteOverride: Bool? = nil,
        isGlobalSettings: Bool = false,
        conversationCascadeId: String? = nil,
        backIdentifier: String? = nil,
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.isRemoteOverride = isRemoteOverride
        self.isGlobalSettings = isGlobalSettings
        self.conversationCascadeId = conversationCascadeId
        self.backIdentifier = backIdentifier
        self.onDismiss = onDismiss
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var isRemote: Bool {
        isRemoteOverride ?? store.isActiveSessionCloud
    }

    private var cascadeId: String {
        if let conversationCascadeId { return conversationCascadeId }
        return store.activeRoute == .tabRoot ? "" : store.activeCascadeId
    }

    private var globalPreset: AgentPermissionPreset {
        store.permissionPreset(isRemote: isRemote)
    }

    private var selectedPreset: AgentPermissionPreset {
        isGlobalSettings ? globalPreset : store.effectivePermissionPreset(for: cascadeId, isRemoteOverride: isRemote)
    }

    private var defaultPreset: AgentPermissionPreset {
        isGlobalSettings ? AgentPermissionPreset.defaultPreset(isRemote: isRemote) : globalPreset
    }

    public var body: some View {
        PocketIonModalSheet(
            .short,
            header: .title(
                isRemote ? lang.t("Remote Permissions", "远程权限") : lang.t("Permissions", "权限"),
                wayOut: backIdentifier == nil ? .close : .back
            ),
            lastRow: failure,
            identifiers: .init(
                close: "btn-permissions-done",
                back: backIdentifier ?? "btn-sheet-back",
                lastRow: "permissions-sheet-sync-error"
            ),
            onClose: onDismiss
        ) {
            VStack(alignment: .leading, spacing: PocketIonPopupSpec.underTitle) {
                PocketIonSheetSection {
                    ForEach(AgentPermissionPreset.availablePresets(isRemote: isRemote)) { preset in
                        Button {
                            AntigravityHaptics.selection()
                            pick(preset)
                        } label: {
                            PermissionPresetRow(
                                preset: preset,
                                isSelected: preset == selectedPreset,
                                isDefault: preset == defaultPreset
                            )
                        }
                        .buttonStyle(.pocketIonRow)
                        .accessibilityIdentifier("preset-option-\(preset.rawValue)")
                    }
                }
                Text(selectedPreset == .turbo ? turboWarning : note)
                    .pocketIonFont(.footnote)
                    .foregroundStyle(
                        selectedPreset == .turbo ? PocketIonAccentSlot.amber.textColor : AntigravityTheme.inkSecondary
                    )
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, PocketIonSpec.Distance.inset)
                    .accessibilityIdentifier("permissions-note")
            }
        }
        .accessibilityIdentifier("permissions-preset-popover")
    }

    // MARK: - Picking

    private func pick(_ preset: AgentPermissionPreset) {
        failed = nil
        guard preset != selectedPreset else { return close() }
        Task {
            if await save(preset) { close() } else { failed = preset }
        }
    }

    private func save(_ preset: AgentPermissionPreset) async -> Bool {
        if isGlobalSettings {
            return await store.updateGlobalPermissionPreset(preset, isRemote: isRemote)
        }
        return await store.updateConversationPermissionPreset(preset, for: cascadeId, isRemoteOverride: isRemote)
    }

    private func close() {
        if let onDismiss { onDismiss() } else { dismiss() }
    }

    private var failure: PocketIonSheetLastRow? {
        guard let failed else { return nil }
        let reason = store.permissionSyncError ?? ""
        return .failed(reason.isEmpty ? lang.t("Couldn’t save the permission", "无法保存权限") : reason) { pick(failed) }
    }

    // MARK: - Words

    private var turboWarning: String {
        if !isGlobalSettings {
            return lang.t(
                "Turbo skips command confirmations for this conversation only. The settings on your computer stay unchanged.",
                "Turbo 只跳过当前对话的命令确认，电脑上的设置不变。"
            )
        }
        return isRemote
            ? lang.t(
                "Turbo skips command confirmations for new Cloud conversations.",
                "Turbo 会跳过新云端对话的所有命令确认。"
            )
            : lang.t(
                "Turbo skips command confirmations everywhere on this computer.",
                "Turbo 会跳过这台电脑上的所有命令确认。"
            )
    }

    private var note: String {
        switch (isGlobalSettings, isRemote) {
        case (true, true):
            lang.t(
                "Default for new Cloud conversations. Syncs with Settings › Permissions.",
                "新云端对话的默认权限，与「设置 › 权限」同步。"
            )
        case (true, false):
            lang.t(
                "Default for new conversations on this computer. Syncs with Settings › Permissions and with Antigravity on the computer.",
                "这台电脑上新对话的默认权限，与「设置 › 权限」和电脑上的 Antigravity 同步。"
            )
        case (false, true):
            lang.t(
                "Applies to this conversation. Auto is local-only: Cloud conversations offer Request Review or Turbo.",
                "只对当前对话生效。Auto 仅限本机：云端对话提供 Request Review 或 Turbo。"
            )
        case (false, false):
            lang.t(
                "Applies to this conversation without changing the settings on your computer. Auto is local-only: Cloud conversations offer Request Review or Turbo.",
                "只对当前对话生效，不会更改电脑上的设置。Auto 仅限本机：云端对话提供 Request Review 或 Turbo。"
            )
        }
    }
}
