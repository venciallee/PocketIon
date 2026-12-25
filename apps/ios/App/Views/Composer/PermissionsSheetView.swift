import SwiftUI
import AntigravityData

/// Reusable PocketIon v2 Local & Remote Permissions preset card (Boards `094`, `095`).
/// Presents `Request Review` (Emerald), `Auto` (Ion Blue), and `Turbo` (Amber) locally,
/// and `Request Review` / `Turbo` on remote Cloud sessions with monochrome check circles.
public struct PermissionsPresetListCard: View {
    @Bindable public var store: AntigravitySessionStore
    public var isRemoteOverride: Bool?
    public var isGlobalSettings: Bool
    public var conversationCascadeId: String?
    public var accessibilityIdPrefix: String
    public var footerTextOverride: String?
    public var isInsideGlassSheet: Bool
    public var onSelectPreset: ((AgentPermissionPreset) -> Void)?

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public init(
        store: AntigravitySessionStore,
        isRemoteOverride: Bool? = nil,
        isGlobalSettings: Bool = false,
        conversationCascadeId: String? = nil,
        accessibilityIdPrefix: String = "permission-row",
        footerTextOverride: String? = nil,
        isInsideGlassSheet: Bool = false,
        onSelectPreset: ((AgentPermissionPreset) -> Void)? = nil
    ) {
        self.store = store
        self.isRemoteOverride = isRemoteOverride
        self.isGlobalSettings = isGlobalSettings
        self.conversationCascadeId = conversationCascadeId
        self.accessibilityIdPrefix = accessibilityIdPrefix
        self.footerTextOverride = footerTextOverride
        self.isInsideGlassSheet = isInsideGlassSheet
        self.onSelectPreset = onSelectPreset
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var isRemote: Bool {
        isRemoteOverride ?? store.isActiveSessionCloud
    }

    private var globalSettingsPreset: AgentPermissionPreset {
        store.permissionPreset(isRemote: isRemote)
    }

    private var selectedPreset: AgentPermissionPreset {
        if isGlobalSettings {
            return globalSettingsPreset
        }
        return store.effectivePermissionPreset(
            for: conversationCascadeId,
            isRemoteOverride: isRemote
        )
    }

    private var presets: [AgentPermissionPreset] {
        AgentPermissionPreset.availablePresets(isRemote: isRemote)
    }

    private var defaultPreset: AgentPermissionPreset {
        AgentPermissionPreset.defaultPreset(isRemote: isRemote)
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
            Group {
                if isInsideGlassSheet {
                    PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.groupInSheet) {
                        presetListStack
                    }
                } else {
                    PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
                        presetListStack
                    }
                }
            }

            if isGlobalSettings, let syncError = store.permissionSyncError, !syncError.isEmpty {
                HStack(alignment: .top, spacing: PocketIonSpacing.s8) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .font(.system(size: PocketIonMetrics.IconSize.inline))
                        .foregroundStyle(PocketIonAccentSlot.amber.glyphColor)
                        .padding(.top, 1)
                    Text(syncError)
                        .pocketIonFont(.caption1, maxPointSize: 15)
                        .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .padding(.vertical, PocketIonSpacing.s10)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(
                    RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                        .fill(PocketIonAccentSlot.amber.softCarrierFill)
                )
                .accessibilityIdentifier("permissions-sheet-sync-error")
            }

            if selectedPreset == .turbo && footerTextOverride == nil {
                HStack(alignment: .top, spacing: PocketIonSpacing.s8) {
                    Image(systemName: "exclamationmark.shield.fill")
                        .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                        .padding(.top, 1)
                    Text(
                        isGlobalSettings
                            ? (
                                isRemote
                                    ? lang.t("Turbo skips command confirmations for Cloud conversations by default.", "Turbo 默认会跳过云端对话的所有命令确认。")
                                    : lang.t("Turbo skips command confirmations for every conversation on this computer.", "Turbo 会跳过这台电脑上所有对话的命令确认。")
                            )
                            : lang.t("Turbo skips command confirmations for this conversation only. The settings on your computer stay unchanged.", "Turbo 只会跳过当前对话的命令确认，不会更改电脑上的设置。")
                    )
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .fixedSize(horizontal: false, vertical: true)
                }
                .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                .padding(.horizontal, PocketIonSpacing.s14)
                .padding(.vertical, PocketIonSpacing.s10)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(
                    RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                        .fill(AntigravityTheme.statusWaiting.opacity(0.10))
                )
                .overlay(
                    RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                        .strokeBorder(AntigravityTheme.statusWaiting.opacity(0.24), lineWidth: 1)
                )
            } else {
                HStack(alignment: .top, spacing: PocketIonSpacing.s8) {
                    Image(systemName: "info.circle.fill")
                        .font(.system(size: 16, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .padding(.top, 1)
                    Text(
                        footerTextOverride ?? (
                            isGlobalSettings
                                ? (
                                    isRemote
                                        ? lang.t(
                                            "Default for new Cloud conversations. Syncs with Settings › Permissions.",
                                            "新云端对话的默认权限，将与「设置 › 权限」同步。"
                                        )
                                        : lang.t(
                                            "Default for new conversations on this computer. Syncs with Settings › Permissions and Antigravity.",
                                            "这台电脑上新对话的默认权限，会与「设置 › 权限」和 Antigravity 同步。"
                                        )
                                )
                                : (
                                    isRemote
                                        ? lang.t(
                                            "Applies to this conversation. Auto is local-only: Cloud conversations offer Request Review or Turbo.",
                                            "仅作用于当前对话。Auto 仅限本机：云端对话提供 Request Review 或 Turbo。"
                                        )
                                        : lang.t(
                                            "Applies to this conversation without changing the settings on your computer. Auto is local-only: Cloud conversations offer Request Review or Turbo.",
                                            "仅作用于当前对话，不会更改电脑上的设置。Auto 仅限本机：云端对话提供 Request Review 或 Turbo。"
                                        )
                                )
                        )
                    )
                    .font(.system(size: 13))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineSpacing(2)
                    .fixedSize(horizontal: false, vertical: true)
                }
                .padding(.horizontal, PocketIonSpacing.s6)
            }
        }
    }

    private var presetListStack: some View {
        VStack(spacing: 0) {
            ForEach(Array(presets.enumerated()), id: \.element.id) { idx, preset in
                let isSelected = (selectedPreset == preset)
                let nextIsSelected = (idx + 1 < presets.count) && (selectedPreset == presets[idx + 1])
                let showsDefaultBadge = isGlobalSettings ? (preset == defaultPreset) : (preset == globalSettingsPreset)
                PermissionsPresetRowView(
                    preset: preset,
                    isSelected: isSelected,
                    showsDefaultBadge: showsDefaultBadge,
                    isGlobalSettings: isGlobalSettings,
                    lang: lang,
                    accessibilityId: "\(accessibilityIdPrefix)-\(preset.rawValue)",
                    onSelect: { selectPreset(preset) }
                )
                .equatable()

                if idx < presets.count - 1 {
                    PocketIonInsetDivider(isHidden: isSelected || nextIsSelected)
                }
            }
        }
        .animation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion), value: selectedPreset)
    }

    private func selectPreset(_ preset: AgentPermissionPreset) {
        if selectedPreset != preset {
            AntigravityHaptics.selection()
        }
        Task {
            if isGlobalSettings {
                _ = await store.updateGlobalPermissionPreset(preset, isRemote: isRemote)
            } else {
                _ = await store.updateConversationPermissionPreset(
                    preset,
                    for: conversationCascadeId,
                    isRemoteOverride: isRemote
                )
            }
        }
        onSelectPreset?(preset)
    }

    /// Closed 7-slot semantic Risk Ramp (Board 001 / Boards 094 & 095):
    /// Request Review = Emerald, Auto = Ion Blue, Turbo = Amber.
    static func semanticSlot(for preset: AgentPermissionPreset) -> PocketIonAccentSlot {
        switch preset {
        case .requestReview:
            return .emerald
        case .defaultPolicy:
            return .violet
        case .auto:
            return .ionBlue
        case .turbo:
            return .amber
        case .inheritGlobal:
            return .neutral
        }
    }

    static func localizedSubtitle(for preset: AgentPermissionPreset, language: AppLanguage) -> String {
        switch preset {
        case .auto:
            return language.t(
                "Sandboxed, agent decides the rest.",
                "沙箱隔离，由 Agent 判断其余命令。"
            )
        default:
            return preset.localizedSummaryDescription(for: language)
        }
    }
}

/// Equatable permission preset row conforming to Board 005 (`16 | 34 | 12 | x=62`) and Boards 094/095
/// monochrome `26×26pt` solid selection circle.
private struct PermissionsPresetRowView: View, Equatable {
    let preset: AgentPermissionPreset
    let isSelected: Bool
    let showsDefaultBadge: Bool
    let isGlobalSettings: Bool
    let lang: AppLanguage
    let accessibilityId: String
    let onSelect: () -> Void

    nonisolated static func == (lhs: PermissionsPresetRowView, rhs: PermissionsPresetRowView) -> Bool {
        lhs.preset == rhs.preset
            && lhs.isSelected == rhs.isSelected
            && lhs.showsDefaultBadge == rhs.showsDefaultBadge
            && lhs.isGlobalSettings == rhs.isGlobalSettings
            && lhs.lang == rhs.lang
            && lhs.accessibilityId == rhs.accessibilityId
    }

    var body: some View {
        let slot = PermissionsPresetListCard.semanticSlot(for: preset)

        Button(action: onSelect) {
            HStack(alignment: .center, spacing: PocketIonSpacing.rowLeadToTextGap) {
                AntigravityIconBadge(
                    systemName: preset.semanticIcon.sfSymbolName,
                    slot: slot
                )

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    HStack(spacing: PocketIonSpacing.s8) {
                        Text(preset.localizedTitle(for: lang))
                            .font(.system(size: 17, weight: .bold))
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)

                        if showsDefaultBadge {
                            HStack(spacing: 3) {
                                Text(lang.t("Default", "默认"))
                                if isGlobalSettings {
                                    Image(systemName: "info.circle")
                                        .font(.system(size: 10, weight: .medium))
                                }
                            }
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                            .padding(.horizontal, PocketIonSpacing.s8)
                            .frame(height: 22)
                            .background(AntigravityTheme.surfaceWell, in: Capsule())
                        }

                        if preset == .turbo {
                            Text(lang.t("Unrestricted", "无限制"))
                                .font(.system(size: 12, weight: .bold))
                                .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                                .lineLimit(1)
                                .fixedSize(horizontal: true, vertical: false)
                                .padding(.horizontal, PocketIonSpacing.s8)
                                .frame(height: 22)
                                .background(AntigravityTheme.statusWaiting.opacity(0.14), in: Capsule())
                        }
                    }

                    Text(PermissionsPresetListCard.localizedSubtitle(for: preset, language: lang))
                        .font(.system(size: 13))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineSpacing(2)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                ZStack {
                    if isSelected {
                        Circle()
                            .fill(AntigravityTheme.monochromeCTABackground)
                            .frame(width: 26, height: 26)
                            .overlay {
                                Image(systemName: "checkmark")
                                    .font(.system(size: 12.5, weight: .bold))
                                    .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
                            }
                    }
                }
                .frame(width: 26, height: 26)
            }
            .padding(.leading, PocketIonSpacing.rowLeadingInset)
            .padding(.trailing, PocketIonSpacing.rowTrailingInset)
            .padding(.vertical, PocketIonSpacing.s8)
            .frame(maxWidth: .infinity, minHeight: 70, alignment: .leading)
            .pocketIonSelectableRowBackground(
                isSelected: isSelected,
                tintSlot: preset == .turbo ? .amber : nil
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(accessibilityId)
        .accessibilityAddTraits(isSelected ? [.isSelected] : [])
        .accessibilityValue(isSelected ? "selected" : "unselected")
    }
}

/// Native iOS sheet for selecting `Permissions` / `Remote Permissions` (Boards `094`, `095`).
public struct PermissionsSheetView: View {
    @Bindable public var store: AntigravitySessionStore
    public var isRemoteOverride: Bool?
    public var isGlobalSettings: Bool
    public var conversationCascadeId: String?
    public var onDismiss: (() -> Void)?

    public static let sheetSurfaceColor = AntigravityTheme.surfaceSheet

    public init(
        store: AntigravitySessionStore,
        isRemoteOverride: Bool? = nil,
        isGlobalSettings: Bool = false,
        conversationCascadeId: String? = nil,
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.isRemoteOverride = isRemoteOverride
        self.isGlobalSettings = isGlobalSettings
        self.conversationCascadeId = conversationCascadeId
        self.onDismiss = onDismiss
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var resolvedIsRemote: Bool {
        isRemoteOverride ?? store.isActiveSessionCloud
    }

    private var resolvedCascadeId: String {
        if let conversationCascadeId {
            return conversationCascadeId
        }
        if store.activeRoute == .tabRoot {
            return ""
        }
        return store.activeCascadeId
    }

    private var headerTitle: String {
        if resolvedIsRemote {
            return lang.t("Remote Permissions", "远程权限")
        }
        return lang.t("Permissions", "权限设置")
    }

    public var body: some View {
        VStack(spacing: 0) {
            PocketIonSheetHeaderBar(
                title: headerTitle,
                horizontalPadding: PocketIonSpacing.s16
            ) {
                EmptyView()
            } trailing: {
                PocketIonSheetNestedPillButton(
                    PocketIonWords.done(lang),
                    foregroundColor: AntigravityTheme.inkReading,
                    height: 40,
                    accessibilityIdentifier: "btn-permissions-done"
                ) {
                    onDismiss?()
                }
            }
            .padding(.top, PocketIonSpacing.s14)
            .padding(.bottom, PocketIonSpacing.s10)

            ScrollView(.vertical, showsIndicators: false) {
                PermissionsPresetListCard(
                    store: store,
                    isRemoteOverride: resolvedIsRemote,
                    isGlobalSettings: isGlobalSettings,
                    conversationCascadeId: isGlobalSettings ? nil : resolvedCascadeId,
                    isInsideGlassSheet: true
                )
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.top, PocketIonSpacing.s4)
                .padding(.bottom, PocketIonSpacing.s24)
            }
            .antigravitySoftVerticalScrollEdges()
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
    }
}

/// State `UE07B_PERMISSIONS_PRESET`: Anchored composer Permissions Preset popover (`docs/ue/ios/ios-preset.png`).
public struct PermissionsPresetPopoverView: View {
    @Bindable public var store: AntigravitySessionStore
    public var isRemoteOverride: Bool?
    public var showHomeBackdrop: Bool
    public var onDismiss: (() -> Void)?
    public var onOpenSettings: (() -> Void)?

    public init(
        store: AntigravitySessionStore,
        isRemoteOverride: Bool? = nil,
        showHomeBackdrop: Bool = true,
        onDismiss: (() -> Void)? = nil,
        onOpenSettings: (() -> Void)? = nil
    ) {
        self.store = store
        self.isRemoteOverride = isRemoteOverride
        self.showHomeBackdrop = showHomeBackdrop
        self.onDismiss = onDismiss
        self.onOpenSettings = onOpenSettings
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var resolvedIsRemote: Bool {
        isRemoteOverride ?? store.isActiveSessionCloud
    }

    private var presets: [AgentPermissionPreset] {
        AgentPermissionPreset.availablePresets(isRemote: resolvedIsRemote)
    }

    private var isGlobalScope: Bool {
        showHomeBackdrop || store.activeRoute == .tabRoot
    }

    private var targetCascadeId: String {
        if isGlobalScope {
            return ""
        }
        return store.activeCascadeId
    }

    private var globalPreset: AgentPermissionPreset {
        store.permissionPreset(isRemote: resolvedIsRemote)
    }

    private var selectedPreset: AgentPermissionPreset {
        if isGlobalScope {
            return globalPreset
        }
        return store.effectivePermissionPreset(
            for: targetCascadeId,
            isRemoteOverride: resolvedIsRemote
        )
    }

    public var body: some View {
        ZStack(alignment: .bottom) {
            Group {
                if showHomeBackdrop {
                    VStack {
                        Spacer()
                        Text(store.homeCompactBackdropGreetingText)
                            .font(.system(size: 30, weight: .bold))
                            .foregroundStyle(AntigravityTheme.textPrimary.opacity(0.32))
                            .padding(.bottom, 120)
                        Spacer()
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
                } else {
                    AntigravityTheme.sheetScrimOverlay.ignoresSafeArea()
                }
            }
            .contentShape(Rectangle())
            .onTapGesture {
                onDismiss?()
            }

            VStack(spacing: PocketIonSpacing.s12) {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
                    Text(
                        resolvedIsRemote
                            ? lang.t("Remote Permissions", "远程权限")
                            : (
                                isGlobalScope
                                    ? lang.t("Default permissions", "默认权限")
                                    : lang.t("Permissions for this conversation", "当前对话权限")
                            )
                    )
                    .pocketIonFont(.footnoteSemibold, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, PocketIonSpacing.s14)
                    .padding(.bottom, PocketIonSpacing.s4)

                    ForEach(presets) { preset in
                        let isSelected = (selectedPreset == preset)
                        let isDefault = isGlobalScope
                            ? (preset == AgentPermissionPreset.defaultPreset(isRemote: resolvedIsRemote))
                            : (preset == globalPreset)
                        let slot = PermissionsPresetListCard.semanticSlot(for: preset)
                        Button {
                            AntigravityHaptics.selection()
                            Task {
                                if isGlobalScope {
                                    _ = await store.updateGlobalPermissionPreset(
                                        preset,
                                        isRemote: resolvedIsRemote
                                    )
                                } else {
                                    _ = await store.updateConversationPermissionPreset(
                                        preset,
                                        for: targetCascadeId,
                                        isRemoteOverride: resolvedIsRemote
                                    )
                                }
                            }
                            onDismiss?()
                        } label: {
                            HStack(alignment: .center, spacing: PocketIonSpacing.s12) {
                                AntigravityIconBadge(
                                    systemName: preset.semanticIcon.sfSymbolName,
                                    slot: slot
                                )

                                VStack(alignment: .leading, spacing: 3) {
                                    HStack(spacing: PocketIonSpacing.s6) {
                                        Text(preset.localizedTitle(for: lang))
                                            .font(.system(size: 16, weight: .semibold))
                                            .foregroundStyle(AntigravityTheme.inkReading)
                                        if isDefault {
                                            Text(lang.t("Default", "默认"))
                                                .font(.system(size: 10.5, weight: .semibold))
                                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                                .padding(.horizontal, PocketIonSpacing.s6)
                                                .padding(.vertical, 2)
                                                .background(AntigravityTheme.surfaceWell, in: Capsule())
                                        }
                                        if preset == .turbo {
                                            Text(lang.t("Unrestricted", "无限制"))
                                                .font(.system(size: 10.5, weight: .semibold))
                                                .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                                                .padding(.horizontal, PocketIonSpacing.s6)
                                                .padding(.vertical, 2)
                                                .background(AntigravityTheme.statusWaiting.opacity(0.14), in: Capsule())
                                        }
                                    }
                                    Text(PermissionsPresetListCard.localizedSubtitle(for: preset, language: lang))
                                        .font(.system(size: 13))
                                        .foregroundStyle(AntigravityTheme.inkSecondary)
                                        .fixedSize(horizontal: false, vertical: true)
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)

                                if isSelected {
                                    Circle()
                                        .fill(AntigravityTheme.monochromeCTABackground)
                                        .frame(width: 24, height: 24)
                                        .overlay {
                                            Image(systemName: "checkmark")
                                                .font(.system(size: 11.5, weight: .bold))
                                                .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
                                        }
                                }
                            }
                            .padding(.horizontal, PocketIonSpacing.s14)
                            .padding(.vertical, PocketIonSpacing.s12)
                            .background(
                                RoundedRectangle(cornerRadius: PocketIonRadii.iconBadge, style: .continuous)
                                    .fill(
                                        isSelected
                                            ? (preset == .turbo
                                                ? AntigravityTheme.statusWaiting.opacity(0.10)
                                                : AntigravityTheme.surfaceBubble)
                                            : Color.clear
                                    )
                            )
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .padding(.horizontal, PocketIonSpacing.s8)
                        .accessibilityIdentifier("preset-option-\(preset.rawValue)")
                    }

                    PocketIonInsetDivider(leadingInset: 0)
                        .padding(.top, PocketIonSpacing.s4)

                    Button {
                        AntigravityHaptics.selection()
                        if let onOpenSettings {
                            onOpenSettings()
                        } else {
                            store.activeRoute = .pairingSettings
                        }
                        onDismiss?()
                    } label: {
                        HStack {
                            Text(lang.t("Default for new turns: Settings › Permissions", "新对话默认权限：设置 › 权限"))
                                .font(.system(size: 13.5, weight: .regular))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .multilineTextAlignment(.leading)
                            Spacer()
                            Image(systemName: "chevron.right")
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                        }
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .padding(.vertical, PocketIonSpacing.s12)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("preset-settings-footer")
                }
                .frame(maxWidth: PocketIonSpacing.drawerWidthPt)
                .antigravityLiquidGlassPopover(cornerRadius: PocketIonRadii.popover)
                .frame(maxWidth: .infinity, alignment: .trailing)
                .padding(.horizontal, PocketIonSpacing.s14)
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("permissions-preset-popover")

                if showHomeBackdrop {
                    dockedBackdropComposerBar(
                        highlightPermissions: true,
                        highlightAdd: false,
                        draftText: nil,
                        language: lang,
                        permissionPreset: selectedPreset
                    )
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .padding(.bottom, PocketIonSpacing.s10)
                }
            }
        }
        .background((showHomeBackdrop ? AntigravityTheme.canvasObsidian : Color.clear).ignoresSafeArea())
    }
}

/// State `UE08B_SLASH_MENU`: Categorized Slash Actions & Skills menu (`docs/ue/ios/ios-slash.png`).
public struct SlashCommandMenuOverlayView: View {
    @Bindable public var store: AntigravitySessionStore
    public var showHomeBackdrop: Bool
    public var onSelectCommand: ((String) -> Void)?
    public var onDismiss: (() -> Void)?

    public init(
        store: AntigravitySessionStore,
        showHomeBackdrop: Bool = true,
        onSelectCommand: ((String) -> Void)? = nil,
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.showHomeBackdrop = showHomeBackdrop
        self.onSelectCommand = onSelectCommand
        self.onDismiss = onDismiss
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var actionItems: [(cmd: String, desc: String)] {
        if store.isVerificationMode {
            var items: [(String, String)] = [
                ("/plan", lang.t("Explore first, then draft a reviewable plan", "先探索代码库，再起草可审查的方案")),
                ("/goal", lang.t("Keep working until the goal is verified", "持续执行直至目标验证通过")),
                ("/schedule", lang.t("Wake this conversation later", "稍后自动唤醒此对话")),
                ("/automation", lang.t("Set up a recurring automation", "配置定时循环自动化任务"))
            ]
            if store.includeSideQuestionInSlashMenu {
                items.append(("/btw", lang.t("Side question in a read-only fork", "在只读分支中提出临时旁路问题")))
            }
            return items
        }
        let isRemote = store.activeRoute == .tabRoot
            ? store.isHomeSelectedProjectCloud
            : store.isActiveSessionCloud
        return SlashCommandItem.commands(
            isRemoteAgent: isRemote,
            customSkills: store.effectiveCustomSkillsForSlashMenu,
            isNewConversation: store.activeRoute == .tabRoot,
            liveCommands: (isRemote || store.isVerificationMode) ? nil : store.liveSlashCommands
        )
        .filter { !$0.isSkillSection }
        .map { ($0.command, $0.summary) }
    }

    private var skillItems: [(cmd: String, desc: String)] {
        if store.isVerificationMode {
            return [
                ("/go-testing", lang.t("Table-driven tests with -race", "带 -race 检测的表驱动测试")),
                ("/api-review", lang.t("Check handlers against API rules", "按 API 规范检查接口处理器"))
            ]
        }
        let isRemote = store.activeRoute == .tabRoot
            ? store.isHomeSelectedProjectCloud
            : store.isActiveSessionCloud
        return SlashCommandItem.commands(
            isRemoteAgent: isRemote,
            customSkills: store.effectiveCustomSkillsForSlashMenu,
            isNewConversation: store.activeRoute == .tabRoot,
            liveCommands: (isRemote || store.isVerificationMode) ? nil : store.liveSlashCommands
        )
        .filter { $0.isSkillSection }
        .map { ($0.command, $0.summary) }
    }

    public var body: some View {
        ZStack(alignment: .bottom) {
            Group {
                if showHomeBackdrop {
                    AntigravityTheme.canvasObsidian.ignoresSafeArea()
                } else {
                    AntigravityTheme.sheetScrimOverlay.ignoresSafeArea()
                }
            }
            .contentShape(Rectangle())
            .onTapGesture {
                onDismiss?()
            }

            VStack(spacing: PocketIonSpacing.s12) {
                Group {
                    if store.isVerificationMode {
                        slashMenuCardContent
                    } else {
                        ScrollView(.vertical, showsIndicators: true) {
                            slashMenuCardContent
                        }
                        .frame(maxHeight: 460)
                    }
                }
                .antigravityLiquidGlassPopover(cornerRadius: PocketIonRadii.menu)
                .padding(.horizontal, PocketIonSpacing.s14)
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("slash-menu-card")

                if showHomeBackdrop {
                    dockedBackdropComposerBar(
                        highlightPermissions: false,
                        highlightAdd: false,
                        draftText: "/",
                        language: lang
                    )
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .padding(.bottom, PocketIonSpacing.s10)
                }
            }
        }
        .background((showHomeBackdrop ? AntigravityTheme.canvasObsidian : Color.clear).ignoresSafeArea())
    }

    private var slashMenuCardContent: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            Text(lang.t("Actions", "快捷指令"))
                .pocketIonFont(.footnoteSemibold, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.top, PocketIonSpacing.s14)

            ForEach(Array(actionItems.enumerated()), id: \.element.cmd) { idx, item in
                let isHighlighted = (idx == 0)
                Button {
                    AntigravityHaptics.selection()
                    if let onSelectCommand {
                        onSelectCommand(item.cmd)
                    } else if store.activeRoute == .tabRoot {
                        store.homeDraftText = "\(item.cmd) "
                    } else {
                        store.composerDraftText = "\(item.cmd) "
                    }
                    onDismiss?()
                } label: {
                    HStack(spacing: PocketIonSpacing.s12) {
                        AntigravityIconBadge(
                            systemName: "slash.circle",
                            slot: isHighlighted ? .ionBlue : .neutral
                        )
                        VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                            Text(item.cmd)
                                .font(.system(size: 15.5, weight: .semibold, design: .monospaced))
                                .foregroundStyle(AntigravityTheme.inkReading)
                            Text(item.desc)
                                .font(.system(size: 13))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .lineLimit(1)
                        }
                        Spacer()
                    }
                    .padding(.horizontal, PocketIonSpacing.s12)
                    .padding(.vertical, 9)
                    .background(
                        RoundedRectangle(cornerRadius: PocketIonRadii.iconBadge, style: .continuous)
                            .fill(isHighlighted ? AntigravityTheme.surfaceBubble : Color.clear)
                    )
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .padding(.horizontal, PocketIonSpacing.s8)
                .accessibilityIdentifier("slash-item-\(item.cmd.dropFirst())")
            }

            if !skillItems.isEmpty {
                Text(lang.t("Skills", "技能"))
                    .pocketIonFont(.footnoteSemibold, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, PocketIonSpacing.s6)

                ForEach(skillItems, id: \.cmd) { item in
                    Button {
                        AntigravityHaptics.selection()
                        if let onSelectCommand {
                            onSelectCommand(item.cmd)
                        } else if store.activeRoute == .tabRoot {
                            store.homeDraftText = "\(item.cmd) "
                        } else {
                            store.composerDraftText = "\(item.cmd) "
                        }
                        onDismiss?()
                    } label: {
                        HStack(spacing: PocketIonSpacing.s12) {
                            AntigravityIconBadge(
                                systemName: "cube",
                                slot: .cyan
                            )
                            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                                Text(item.cmd)
                                    .font(.system(size: 15.5, weight: .semibold, design: .monospaced))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                Text(item.desc)
                                    .font(.system(size: 13))
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                    .lineLimit(1)
                            }
                            Spacer()
                        }
                        .padding(.horizontal, PocketIonSpacing.s12)
                        .padding(.vertical, 9)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .padding(.horizontal, PocketIonSpacing.s8)
                    .accessibilityIdentifier("slash-skill-\(item.cmd.dropFirst())")
                }
            }
        }
        .padding(.bottom, PocketIonSpacing.s10)
    }
}

/// Shared dimmed docked composer backdrop used by anchored overlays (`UE07B`, `UE08`, `UE08B`).
@ViewBuilder
func dockedBackdropComposerBar(
    highlightPermissions: Bool,
    highlightAdd: Bool,
    draftText: String?,
    language: AppLanguage = .english,
    permissionPreset: AgentPermissionPreset = .requestReview
) -> some View {
    VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
        HStack(spacing: PocketIonSpacing.s14) {
            Text("ledger-svc")
                .font(.system(size: 13.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
            Text("main")
                .font(.system(size: 13.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
            Spacer()
        }
        .padding(.horizontal, PocketIonSpacing.s6)

        VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
            Text(draftText ?? language.t("Ask anything, @ to mention, / for actions", "输入任何问题，@ 引用上下文，/ 使用快捷指令"))
                .font(.system(size: 16, weight: draftText != nil ? .medium : .regular))
                .foregroundStyle(draftText != nil ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary.opacity(0.65))
                .padding(.horizontal, PocketIonSpacing.s4)

            HStack(spacing: PocketIonSpacing.s10) {
                Image(systemName: "plus")
                    .font(.system(size: 17, weight: .medium))
                    .foregroundStyle(highlightAdd ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                    .frame(width: 34, height: 34)
                    .background(Circle().fill(highlightAdd ? AntigravityTheme.surfaceWell : Color.clear))

                HStack(spacing: PocketIonSpacing.s4) {
                    Text("Gemini 4 Neon")
                        .font(.system(size: 14, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkLabel)
                        .lineLimit(1)
                    Image(systemName: "chevron.down")
                        .font(.system(size: 9.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }

                Spacer()

                HStack(spacing: 5) {
                    if highlightPermissions {
                        Image(systemName: permissionPreset.semanticIcon.sfSymbolName)
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(
                                permissionPreset == .turbo
                                    ? PocketIonAccentSlot.amber.textColor
                                    : AntigravityTheme.inkReading
                            )
                    }
                    Text(permissionPreset.localizedTitle(for: language))
                        .font(.system(size: 13.5, weight: .medium))
                    if highlightPermissions {
                        Image(systemName: "chevron.down")
                            .font(.system(size: 10, weight: .semibold))
                    }
                }
                .foregroundStyle(highlightPermissions ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                .padding(.horizontal, highlightPermissions ? PocketIonSpacing.s12 : PocketIonSpacing.s4)
                .frame(height: 34)
                .background(
                    Capsule()
                        .fill(highlightPermissions ? AntigravityTheme.surfaceWell : Color.clear)
                )

                Circle()
                    .fill(draftText != nil ? AntigravityTheme.monochromeCTABackground : AntigravityTheme.surfaceWell)
                    .frame(width: 36, height: 36)
                    .overlay(
                        Group {
                            if draftText != nil {
                                Image(systemName: "arrow.right")
                                    .font(.system(size: 15, weight: .bold))
                                    .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
                            }
                        }
                    )
            }
        }
        .padding(PocketIonSpacing.s12)
        .background(
            RoundedRectangle(cornerRadius: PocketIonRadii.composer, style: .continuous)
                .fill(AntigravityTheme.surfaceObsidian)
        )
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.composer, style: .continuous)
                .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
        )
    }
    .padding(PocketIonSpacing.s10)
    .background(
        RoundedRectangle(cornerRadius: PocketIonRadii.dock, style: .continuous)
            .fill(AntigravityTheme.surfaceCard)
    )
    .overlay(
        RoundedRectangle(cornerRadius: PocketIonRadii.dock, style: .continuous)
            .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
    )
}
