import SwiftUI
import AntigravityData

/// One permission preset, the same in the sheet and in Settings. What it allows stands in the second line.
struct PermissionPresetRow: View {
    @Environment(\.appLanguage) private var lang

    let preset: AgentPermissionPreset
    let isSelected: Bool
    /// The one that new conversations start with, or in a conversation the one it would have without a choice of its own.
    let isDefault: Bool
    /// The computer hasn't taken it yet.
    var isSaving = false

    var body: some View {
        PocketIonListRow(
            leading: .badge(systemName: preset.semanticIcon.sfSymbolName, slot: Self.slot(for: preset)),
            title: preset.localizedTitle(for: lang),
            titleWeight: .regular,
            subtitleLineLimit: 2,
            line: line,
            isSelected: isSelected,
            minHeight: PocketIonSpec.Row.permission
        )
        .working(isSaving)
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
    /// The choice that is on its way. Until the answer is there, no other one can be picked.
    @State private var saving: AgentPermissionPreset?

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
                isRemote ? PocketIonWords.cloudPermissions(lang) : lang.t("Permissions", "权限"),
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
                            pick(preset)
                        } label: {
                            PermissionPresetRow(
                                preset: preset,
                                isSelected: preset == selectedPreset,
                                isDefault: preset == defaultPreset,
                                isSaving: preset == saving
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
        guard saving == nil else { return }
        guard preset != selectedPreset else { return close() }
        AntigravityHaptics.changed()
        send(preset)
    }

    private func send(_ preset: AgentPermissionPreset) {
        guard saving == nil else { return }
        failed = nil
        saving = preset
        Task {
            let isSaved = await save(preset)
            saving = nil
            guard !isSaved else { return close() }
            failed = preset
            // The toast under this sheet says the same.
            store.feelToastNow()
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
        return .failed(store.permissionSyncError ?? PocketIonWords.couldntSavePermissions(lang)) {
            PocketIonFeel.tryingAgain { send(failed) }
        }
    }

    // MARK: - Words

    private var turboWarning: String {
        if !isGlobalSettings { return PocketIonWords.turboHere(lang) }
        return isRemote ? PocketIonWords.turboCloudDefault(lang) : PocketIonWords.turboDefault(lang)
    }

    private var note: String {
        let applies = if !isGlobalSettings {
            PocketIonWords.permissionHere(lang)
        } else {
            isRemote ? PocketIonWords.permissionCloudDefault(lang) : PocketIonWords.permissionDefault(lang)
        }
        return applies + lang.t(" ", "") + PocketIonWords.autoIsLocal(lang)
    }
}
