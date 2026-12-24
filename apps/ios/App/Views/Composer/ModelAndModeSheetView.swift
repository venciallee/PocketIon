import SwiftUI
import AntigravityData

/// State `UE09_MODEL_AND_MODE`: PocketIon v2 Model Picker sheet (Boards `092`, `093`, `160`).
/// Neutral Obsidian × Porcelain floating-sheet layout:
/// - 3-column header with neutral circular Refresh button, centered `Model` title, and neutral `Done` pill
/// - Standalone neutral `r=22` `Orchestrator` card with `34×28` Ion Blue `sparkles` capsule badge
/// - Active model floats in an elevated `r=22` card with monochrome checkmark and full-label Capsule Thinking effort bar
/// - Unselected models sit cleanly inside `r=22` nested cards with `16pt` inset hairline dividers and zero leading dots
/// - Active-pool-aware 2-column quota strip (`5h limit` / `Weekly`) with monochrome fill and neutral `View usage ›` link.
public struct ModelAndModeSheetView: View {
    @Bindable public var store: AntigravitySessionStore
    public var isPresentedAsNativeSheet: Bool
    public var conversationCascadeId: String?
    public var onSelectConfiguration: ((String, String, String) -> Void)?
    public var onDismiss: (() -> Void)?

    public static let sheetSurfaceColor = AntigravityTheme.surfaceSheet

    @Environment(\.openURL) private var openURL
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @State private var showMoreModels: Bool = false
    @State private var showUsagePage: Bool = false
    @State private var selectedLockedModelForNotice: CascadeModelConfig? = nil

    public init(
        store: AntigravitySessionStore,
        isPresentedAsNativeSheet: Bool = false,
        initialShowUsagePage: Bool = false,
        conversationCascadeId: String? = nil,
        onSelectConfiguration: ((String, String, String) -> Void)? = nil,
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.isPresentedAsNativeSheet = isPresentedAsNativeSheet
        self.conversationCascadeId = conversationCascadeId
        let catalog = store.availableModels.isEmpty ? CascadeModelConfig.liveDefaultCatalog : store.availableModels
        let extras = CascadeModelConfig.partitionPrimaryAndExtraModels(catalog).extra
        let effectiveConfig = store.effectiveModelConfig(for: conversationCascadeId)
        let initialShowMore = extras.contains(where: { $0.containsModelId(effectiveConfig.modelId) })
        self._showMoreModels = State(initialValue: initialShowMore)
        self._showUsagePage = State(initialValue: initialShowUsagePage)
        self.onSelectConfiguration = onSelectConfiguration
        self.onDismiss = onDismiss
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var isLivePairedMode: Bool {
        store.hasPairedBackend || store.isLiveBackendConnected
    }

    private var catalogModels: [CascadeModelConfig] {
        store.availableModels.isEmpty ? CascadeModelConfig.liveDefaultCatalog : store.availableModels
    }

    private var orchestratorModels: [CascadeModelConfig] {
        catalogModels.filter { $0.isOrchestrator && !$0.isDisabled }
    }

    private var partitionedModels: (primary: [CascadeModelConfig], extra: [CascadeModelConfig]) {
        CascadeModelConfig.partitionPrimaryAndExtraModels(catalogModels)
    }

    private var extraModels: [CascadeModelConfig] {
        partitionedModels.extra
    }

    private var disabledModels: [CascadeModelConfig] {
        CascadeModelConfig.disabledModels(catalogModels)
    }

    private var refreshTaskKey: String {
        "\(store.hasPairedBackend)-\(store.isLiveBackendConnected)-\(store.isCloudOnline)-\(store.activeHost.instanceId)"
    }

    public var body: some View {
        Group {
            if isPresentedAsNativeSheet {
                sheetInnerContent
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                    .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
            } else {
                ZStack(alignment: .bottom) {
                    AntigravityTheme.canvasObsidian.ignoresSafeArea()
                        .contentShape(Rectangle())
                        .onTapGesture { applyAndDismiss() }

                    sheetInnerContent
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                        .background(
                            UnevenRoundedRectangle(
                                topLeadingRadius: PocketIonRadii.compactSheet,
                                bottomLeadingRadius: 0,
                                bottomTrailingRadius: 0,
                                topTrailingRadius: PocketIonRadii.compactSheet,
                                style: .continuous
                            )
                            .fill(Self.sheetSurfaceColor)
                        )
                        .overlay(
                            UnevenRoundedRectangle(
                                topLeadingRadius: PocketIonRadii.compactSheet,
                                bottomLeadingRadius: 0,
                                bottomTrailingRadius: 0,
                                topTrailingRadius: PocketIonRadii.compactSheet,
                                style: .continuous
                            )
                            .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                        )
                        .padding(.top, 118)
                        .ignoresSafeArea(edges: .bottom)
                }
            }
        }
        .task(id: refreshTaskKey) {
            guard isLivePairedMode else { return }
            if !store.isVerificationMode {
                try? await Task.sleep(for: .milliseconds(450))
                guard !Task.isCancelled else { return }
            }
            await store.refreshModelCatalog()
            revealExtraModelsIfSelected()
        }
        .sheet(item: $selectedLockedModelForNotice) { lockedModel in
            thirdPartySubscriptionSheet(for: lockedModel)
                .pocketIonModalSheetPresentation(preset: .mediumLarge, dragIndicator: .visible)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("model-picker-sheet")
    }

    // MARK: - Sheet Inner Content

    private var sheetInnerContent: some View {
        VStack(spacing: 0) {
            if !isPresentedAsNativeSheet {
                Capsule()
                    .fill(AntigravityTheme.sheetHandle)
                    .frame(width: 38, height: 4.5)
                    .padding(.top, PocketIonSpacing.s10)
            }

            PocketIonSheetHeaderBar(
                title: showUsagePage ? lang.t("Usage", "用量") : lang.t("Model", "模型"),
                horizontalPadding: PocketIonSpacing.s16
            ) {
                if showUsagePage {
                    PocketIonSheetNestedPillButton(
                        lang.t("Model", "模型"),
                        leadingSystemImage: "chevron.left",
                        foregroundColor: AntigravityTheme.inkReading,
                        height: 40,
                        accessibilityIdentifier: "btn-usage-back"
                    ) {
                        withAnimation(AntigravityMotion.sheetSubpage(reduceMotion: reduceMotion)) {
                            showUsagePage = false
                        }
                    }
                } else if isLivePairedMode {
                    ModelPickerRefreshButton(
                        store: store,
                        lang: lang,
                        onRefreshCompleted: { revealExtraModelsIfSelected() }
                    )
                }
            } trailing: {
                PocketIonSheetNestedPillButton(
                    lang.t("Done", "完成"),
                    foregroundColor: AntigravityTheme.inkReading,
                    height: 40,
                    accessibilityIdentifier: "btn-model-done"
                ) {
                    applyAndDismiss()
                }
            }
            .padding(.top, isPresentedAsNativeSheet ? PocketIonSpacing.s14 : PocketIonSpacing.s6)
            .padding(.bottom, PocketIonSpacing.s10)

            if showUsagePage {
                ScrollView(.vertical, showsIndicators: false) {
                    usageDetailPage
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .padding(.top, PocketIonSpacing.s6)
                        .padding(.bottom, PocketIonSpacing.s28)
                }
                .antigravitySoftVerticalScrollEdges()
                .transition(.asymmetric(
                    insertion: .move(edge: .trailing).combined(with: .opacity),
                    removal: .move(edge: .trailing).combined(with: .opacity)
                ))
            } else {
                let partitioned = partitionedModels
                let lockedModels = disabledModels
                ScrollView(.vertical, showsIndicators: false) {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
                        if isLivePairedMode {
                            ModelPickerSyncStatusBanner(store: store, lang: lang)
                        }
                        let orchModels = orchestratorModels
                        if !orchModels.isEmpty {
                            ModelPickerOrchestratorSection(
                                store: store,
                                conversationCascadeId: conversationCascadeId,
                                orchestratorModels: orchModels,
                                lang: lang,
                                reduceMotion: reduceMotion,
                                onSelectModel: { selectModelOption($0) }
                            )
                            PocketIonSectionEyebrow(lang.t("Models", "模型"))
                        }
                        ModelPickerListSection(
                            store: store,
                            conversationCascadeId: conversationCascadeId,
                            primaries: partitioned.primary,
                            extras: partitioned.extra,
                            showMoreModels: $showMoreModels,
                            lang: lang,
                            colorScheme: colorScheme,
                            reduceMotion: reduceMotion,
                            onSelectModel: { selectModelOption($0) },
                            onSelectEffort: { selectEffortOption($0) }
                        )
                        if !lockedModels.isEmpty {
                            disabledModelsCard(locked: lockedModels)
                        }
                        ModelPickerQuotaFooter(
                            store: store,
                            conversationCascadeId: conversationCascadeId,
                            isLivePairedMode: isLivePairedMode,
                            lang: lang,
                            reduceMotion: reduceMotion,
                            onOpenUsage: { openUsageSubpage() }
                        )
                        Text(
                            lang.t(
                                "Applies from your next message, in this conversation.",
                                "将从本会话的下一条消息开始生效。"
                            )
                        )
                        .pocketIonFont(.footnote, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(.horizontal, PocketIonSpacing.s4)
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.top, PocketIonSpacing.s4)
                    .padding(.bottom, PocketIonSpacing.s28)
                }
                .antigravitySoftVerticalScrollEdges()
                .transition(.asymmetric(
                    insertion: .move(edge: .leading).combined(with: .opacity),
                    removal: .move(edge: .leading).combined(with: .opacity)
                ))
            }
        }
    }

    // MARK: - Unavailable Models & Third-Party Info Sheet

    private func disabledModelsCard(locked: [CascadeModelConfig]) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
            PocketIonSectionEyebrow(
                OfficialGoogleSubscriptionLinks.paidModelsSectionHeader(language: lang),
                horizontalPadding: PocketIonSpacing.s4
            )

            PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.groupInSheet) {
                ForEach(Array(locked.enumerated()), id: \.element.modelId) { idx, model in
                    HStack(spacing: PocketIonSpacing.s10) {
                        Image(systemName: "lock.fill")
                            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkMuted)

                        Text(model.canonicalDisplayName)
                            .pocketIonFont(.subhead, maxPointSize: 18)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)

                        Text(model.resolvedDisabledBadge(language: lang))
                            .pocketIonFont(.caption2, maxPointSize: 13)
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .padding(.horizontal, PocketIonSpacing.s8)
                            .padding(.vertical, 3)
                            .overlay(
                                Capsule()
                                    .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 0.75)
                            )

                        Spacer(minLength: PocketIonSpacing.s8)

                        Button {
                            AntigravityHaptics.selection()
                            selectedLockedModelForNotice = model
                        } label: {
                            Image(systemName: "info.circle")
                                .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .regular))
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .frame(width: 32, height: 32)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(lang.t("Why unavailable", "查看不可用说明"))
                        .accessibilityIdentifier("btn-disabled-model-info-\(model.modelId)")
                    }
                    .padding(.leading, PocketIonSpacing.s16)
                    .padding(.trailing, PocketIonSpacing.s10)
                    .frame(minHeight: 48)
                    .contentShape(Rectangle())
                    .onTapGesture {
                        AntigravityHaptics.selection()
                        selectedLockedModelForNotice = model
                    }
                    .accessibilityIdentifier("model-row-disabled-\(model.modelId)")

                    if idx < locked.count - 1 {
                        PocketIonInsetDivider(leadingInset: PocketIonSpacing.s16)
                    }
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("disabled-models-section")
    }

    private func thirdPartySubscriptionSheet(for lockedModel: CascadeModelConfig) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s16) {
            PocketIonSheetHeaderBar(
                title: lockedModel.canonicalDisplayName,
                subtitle: lockedModel.resolvedDisabledBadge(language: lang),
                horizontalPadding: 0
            ) {
                AntigravityIconBadge(systemName: "info.circle.fill", slot: .ionBlue)
            } trailing: {
                PocketIonSheetNestedIconButton(
                    systemImage: "xmark",
                    diameter: 40,
                    iconSize: 15,
                    iconWeight: .bold,
                    accessibilityLabel: lang.t("Close", "关闭"),
                    accessibilityIdentifier: "btn-close-subscription-notice"
                ) {
                    selectedLockedModelForNotice = nil
                }
            }

            PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.groupInSheet) {
                Text(OfficialGoogleSubscriptionLinks.thirdPartyPurchaseNotice(language: lang))
                    .pocketIonFont(.subhead, maxPointSize: 17)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(PocketIonSpacing.s16)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }

            VStack(spacing: PocketIonSpacing.s10) {
                PocketIonCapsuleButton(
                    lang.t("Get Google App on App Store", "前往 App Store 下载 Google"),
                    systemImage: "arrow.up.right.square.fill",
                    role: .prominent,
                    size: .large,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-sheet-google-app"
                ) {
                    if let url = OfficialGoogleSubscriptionLinks.iosGoogleAppStoreURL {
                        openURL(url)
                    }
                }

                PocketIonCapsuleButton(
                    lang.t("Already subscribed? Refresh models", "已购买？刷新模型列表"),
                    role: .secondary,
                    size: .regular,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-sheet-refresh-models"
                ) {
                    selectedLockedModelForNotice = nil
                    Task {
                        await store.refreshModelCatalog(forceRefresh: true)
                    }
                }
            }

            Spacer(minLength: 0)
        }
        .padding(PocketIonSpacing.s20)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("third-party-subscription-sheet")
    }

    private func openUsageSubpage() {
        withAnimation(AntigravityMotion.sheetSubpage(reduceMotion: reduceMotion)) {
            showUsagePage = true
        }
        if isLivePairedMode {
            Task {
                await store.refreshModelCatalog()
            }
        }
    }

    // MARK: - In-Sheet `Usage` Sub-Page (Dual-Pool Circular Quota Rings)

    private var usageDetailPage: some View {
        let quota = store.usageQuota
        let resolvedPlanName = store.accountPlanDisplayName ?? quota.planDisplayName

        return VStack(alignment: .leading, spacing: PocketIonSpacing.s16) {
            usagePoolCard(
                title: lang.t("Gemini Models", "Gemini 模型"),
                weeklyPercent: quota.geminiWeeklyPercent,
                weeklyFraction: quota.geminiWeeklyRemaining,
                weeklyResetText: quota.resolvedGeminiWeeklyResetText(for: lang),
                fiveHourPercent: quota.geminiFiveHourPercent,
                fiveHourFraction: quota.geminiFiveHourRemaining,
                fiveHourResetText: quota.resolvedGeminiFiveHourResetText(for: lang),
                idPrefix: "usage-gemini"
            )

            usagePoolCard(
                title: lang.t("Claude and GPT models", "Claude 与 GPT 模型"),
                weeklyPercent: quota.partnerWeeklyPercent,
                weeklyFraction: quota.partnerWeeklyRemaining,
                weeklyResetText: quota.resolvedPartnerWeeklyResetText(for: lang),
                fiveHourPercent: quota.partnerFiveHourPercent,
                fiveHourFraction: quota.partnerFiveHourRemaining,
                fiveHourResetText: quota.resolvedPartnerFiveHourResetText(for: lang),
                idPrefix: "usage-partner"
            )

            HStack {
                Text(lang.t("Plan: \(resolvedPlanName)", "套餐：\(resolvedPlanName)"))
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkMuted)
                Spacer()
                if isLivePairedMode {
                    ModelUsageInlineRefreshButton(store: store, lang: lang)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s6)
            .padding(.top, PocketIonSpacing.s2)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("model-usage-page")
    }

    private func usagePoolCard(
        title: String,
        weeklyPercent: Int,
        weeklyFraction: Double,
        weeklyResetText: String?,
        fiveHourPercent: Int,
        fiveHourFraction: Double,
        fiveHourResetText: String?,
        idPrefix: String
    ) -> some View {
        PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.groupInSheet) {
            Text(title)
                .pocketIonFont(.calloutSemibold, maxPointSize: 19)
                .foregroundStyle(AntigravityTheme.inkReading)
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.top, PocketIonSpacing.s16)
                .padding(.bottom, PocketIonSpacing.s12)

            PocketIonInsetDivider(leadingInset: 0)

            usageLimitRow(
                label: lang.t("Weekly limit", "每周额度"),
                resetText: weeklyResetText,
                percent: weeklyPercent,
                fraction: weeklyFraction,
                accessibilityId: "\(idPrefix)-weekly"
            )

            PocketIonInsetDivider(leadingInset: PocketIonSpacing.s16)

            usageLimitRow(
                label: lang.t("5h limit", "5 小时额度"),
                resetText: fiveHourResetText,
                percent: fiveHourPercent,
                fraction: fiveHourFraction,
                accessibilityId: "\(idPrefix)-5h"
            )
        }
    }

    private func usageLimitRow(
        label: String,
        resetText: String?,
        percent: Int,
        fraction: Double,
        accessibilityId: String
    ) -> some View {
        let clampedPct = max(0, min(100, percent))
        return HStack(alignment: .center, spacing: PocketIonSpacing.s12) {
            VStack(alignment: .leading, spacing: 3) {
                Text(label)
                    .pocketIonFont(.subhead, maxPointSize: 18)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                if let resetText, !resetText.isEmpty {
                    Text(resetText)
                        .pocketIonFont(.footnote, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .lineLimit(1)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            HStack(spacing: PocketIonSpacing.s10) {
                Text(lang.t("\(clampedPct)% left", "剩余 \(clampedPct)%"))
                    .font(.system(size: 14.5, weight: .medium).monospacedDigit())
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)

                QuotaCircularProgressRing(fraction: fraction, size: 24, lineWidth: 2.8)
            }
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s14)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier(accessibilityId)
    }

    fileprivate static func formattedPlanQuotaLabel(plan: String, language: AppLanguage) -> String {
        let trimmed = plan.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        let lower = trimmed.lowercased()
        switch language {
        case .english:
            return lower.hasSuffix("quota") ? trimmed : "\(trimmed) quota"
        case .zhHans:
            if trimmed.hasSuffix("额度") {
                return trimmed
            }
            if lower.hasSuffix(" quota") {
                return "\(trimmed.dropLast(6)) 额度"
            }
            return "\(trimmed) 额度"
        }
    }

    fileprivate static func accessibilityId(for option: CascadeModelConfig) -> String {
        let lower = option.canonicalDisplayName.lowercased()
        if lower.contains("gemini 4 neon") { return "model-row-gemini-4-neon" }
        if lower.contains("gemini 4 carbon") { return "model-row-gemini-4-carbon" }
        if lower.contains("opus") { return "model-row-claude-opus" }
        if lower.contains("3.8 flash") { return "model-row-gemini-flash" }
        let slug = lower
            .components(separatedBy: CharacterSet.alphanumerics.inverted)
            .filter { !$0.isEmpty }
            .joined(separator: "-")
        return slug.isEmpty ? "model-row-\(option.modelId)" : "model-row-\(slug)"
    }

    // MARK: - Actions

    private var effectiveSelectedConfig: CascadeModelConfig {
        store.effectiveModelConfig(for: conversationCascadeId)
    }

    private func revealExtraModelsIfSelected() {
        if extraModels.contains(where: { $0.containsModelId(effectiveSelectedConfig.modelId) }) {
            showMoreModels = true
        }
    }

    private func selectModelOption(_ option: CascadeModelConfig) {
        let previousModelId = effectiveSelectedConfig.modelId
        store.selectModel(option, for: conversationCascadeId)
        let updated = effectiveSelectedConfig
        if updated.modelId != previousModelId {
            AntigravityHaptics.selection()
        }
        onSelectConfiguration?(
            updated.mode.rawValue,
            updated.displayName,
            updated.agentPersona
        )
    }

    private func selectEffortOption(_ effort: ThinkingEffortLevel) {
        let previousEffort = effectiveSelectedConfig.effort
        store.selectThinkingEffort(effort, for: conversationCascadeId)
        let updated = effectiveSelectedConfig
        if updated.effort != previousEffort {
            AntigravityHaptics.selection()
        }
        onSelectConfiguration?(
            updated.mode.rawValue,
            updated.displayName,
            updated.agentPersona
        )
    }

    private func applyAndDismiss() {
        let effective = effectiveSelectedConfig
        onSelectConfiguration?(
            effective.mode.rawValue,
            effective.displayName,
            effective.agentPersona
        )
        if let onDismiss {
            onDismiss()
        } else {
            store.presentedSheet = nil
            store.currentRoute = .chatAndComposer
        }
    }
}

// MARK: - Isolated Orchestrator Card (Boards 092 & 093 — Neutral r=22 Nested Card)

/// Isolated orchestrator card observing `store.selectedModelConfig` locally so switching
/// models never invalidates the parent `ModelAndModeSheetView` body.
private struct ModelPickerOrchestratorSection: View {
    let store: AntigravitySessionStore
    let conversationCascadeId: String?
    let orchestratorModels: [CascadeModelConfig]
    let lang: AppLanguage
    let reduceMotion: Bool
    let onSelectModel: (CascadeModelConfig) -> Void

    @Namespace private var orchestratorPillNamespace

    var body: some View {
        let selectedConfig = store.effectiveModelConfig(for: conversationCascadeId)
        if let orch = orchestratorModels.first(where: { $0.containsModelId(selectedConfig.modelId) }) ?? orchestratorModels.first {
            let isOrchSelected = selectedConfig.isOrchestrator

            PocketIonSheetNestedCard(
                cornerRadius: PocketIonRadii.groupInSheet,
                isHighlighted: isOrchSelected
            ) {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                    Button {
                        withAnimation(AntigravityMotion.modelCardMove(reduceMotion: reduceMotion)) {
                            onSelectModel(orch)
                        }
                    } label: {
                        HStack(spacing: PocketIonSpacing.s12) {
                            AntigravityIconBadge(systemName: "sparkles", slot: .ionBlue)

                            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                                Text(lang.t("Orchestrator", "编排器"))
                                    .pocketIonFont(.calloutSemibold, maxPointSize: 19)
                                    .foregroundStyle(AntigravityTheme.inkReading)
                                    .lineLimit(1)
                                Text(orch.orchestratorSubtitle)
                                    .pocketIonFont(.footnote, maxPointSize: 16)
                                    .foregroundStyle(AntigravityTheme.inkSecondary)
                                    .lineLimit(1)
                            }

                            Spacer(minLength: PocketIonSpacing.s8)

                            if isOrchSelected {
                                Image(systemName: "checkmark")
                                    .font(.system(size: 16, weight: .bold))
                                    .foregroundStyle(AntigravityTheme.inkReading)
                            } else {
                                Image(systemName: "chevron.right")
                                    .font(.system(size: 11, weight: .semibold))
                                    .foregroundStyle(AntigravityTheme.inkMuted)
                            }
                        }
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .padding(.vertical, PocketIonSpacing.s12)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(AntigravityTactileButtonStyle(pressedScale: PocketIonMotionSpec.modelPressScale, pressedOpacity: 0.90))
                    .accessibilityIdentifier("model-row-orchestrator")
                    .accessibilityAddTraits(isOrchSelected ? [.isSelected] : [])

                    if isOrchSelected && orchestratorModels.count > 1 {
                        HStack(spacing: PocketIonSpacing.s2) {
                            ForEach(orchestratorModels, id: \.modelId) { preset in
                                let isPresetSelected = preset.containsModelId(selectedConfig.modelId)
                                Button {
                                    withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                                        onSelectModel(preset)
                                    }
                                } label: {
                                    Text(preset.shortOrchestratorRoleLabel)
                                        .font(.system(size: 13, weight: isPresetSelected ? .semibold : .medium))
                                        .foregroundStyle(
                                            isPresetSelected
                                                ? AntigravityTheme.inkReading
                                                : AntigravityTheme.inkSecondary
                                        )
                                        .lineLimit(1)
                                        .minimumScaleFactor(0.82)
                                        .frame(maxWidth: .infinity, minHeight: 32)
                                        .background {
                                            if isPresetSelected {
                                                Capsule()
                                                    .fill(AntigravityTheme.surfaceActiveTabSlot)
                                                    .overlay(
                                                        Capsule()
                                                            .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                                                    )
                                                    .matchedGeometryEffect(id: "activeOrchestratorPill", in: orchestratorPillNamespace)
                                            }
                                        }
                                        .contentShape(Capsule())
                                }
                                .buttonStyle(.plain)
                                .accessibilityIdentifier("orchestrator-chip-\(preset.shortOrchestratorRoleLabel.lowercased())")
                                .accessibilityAddTraits(isPresetSelected ? [.isSelected] : [])
                            }
                        }
                        .padding(3)
                        .background(
                            Capsule()
                                .fill(AntigravityTheme.surfaceEffortTrack)
                        )
                        .padding(.horizontal, PocketIonSpacing.s14)
                        .padding(.bottom, PocketIonSpacing.s14)
                        .transition(.opacity.combined(with: .scale(scale: 0.98, anchor: .top)))
                    }
                }
            }
        }
    }
}

// MARK: - Isolated Model List Section (Boards 092, 093, 160 — Floating Active Card + Grouped Unselected Card)

/// Isolated leaf observer reading `store.selectedModelConfig` locally.
/// Renders the currently selected model as a standalone elevated `r=22` card (`surfaceSheetFloatingCard`)
/// and groups contiguous unselected models (+ the `More models` toggle) into crisp `r=22` nested cards
/// with `16pt` inset dividers and zero leading dots.
private struct ModelPickerListSection: View {
    let store: AntigravitySessionStore
    let conversationCascadeId: String?
    let primaries: [CascadeModelConfig]
    let extras: [CascadeModelConfig]
    @Binding var showMoreModels: Bool
    let lang: AppLanguage
    let colorScheme: ColorScheme
    let reduceMotion: Bool
    let onSelectModel: (CascadeModelConfig) -> Void
    let onSelectEffort: (ThinkingEffortLevel) -> Void

    private enum ListSegment: Identifiable {
        case selected(CascadeModelConfig)
        case unselectedGroup(id: String, models: [CascadeModelConfig], includesMoreToggle: Bool)
        case standaloneMoreToggle

        var id: String {
            switch self {
            case .selected(let model): return "selected-\(model.modelId)"
            case .unselectedGroup(let id, _, _): return id
            case .standaloneMoreToggle: return "standalone-more-toggle"
            }
        }
    }

    var body: some View {
        let selectedConfig = store.effectiveModelConfig(for: conversationCascadeId)
        let visibleModels = showMoreModels ? (primaries + extras) : primaries
        let segments = buildSegments(
            visibleModels: visibleModels,
            selectedModelId: selectedConfig.modelId,
            hasExtras: !extras.isEmpty
        )

        VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
            ForEach(segments) { segment in
                switch segment {
                case .selected(let model):
                    ModelPickerSelectedCardView(
                        model: model,
                        selectedEffort: selectedConfig.effort,
                        lang: lang,
                        colorScheme: colorScheme,
                        reduceMotion: reduceMotion,
                        accessibilityId: ModelAndModeSheetView.accessibilityId(for: model),
                        onSelectModel: {
                            withAnimation(AntigravityMotion.modelCardMove(reduceMotion: reduceMotion)) {
                                onSelectModel(model)
                            }
                        },
                        onSelectEffort: { nextEffort in
                            withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                                onSelectEffort(nextEffort)
                            }
                        }
                    )
                    .equatable()

                case .unselectedGroup(_, let groupModels, let includesMoreToggle):
                    PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.groupInSheet) {
                        ForEach(Array(groupModels.enumerated()), id: \.element.modelId) { idx, model in
                            ModelPickerUnselectedRowView(
                                model: model,
                                lang: lang,
                                accessibilityId: ModelAndModeSheetView.accessibilityId(for: model),
                                onSelectModel: {
                                    withAnimation(AntigravityMotion.modelCardMove(reduceMotion: reduceMotion)) {
                                        onSelectModel(model)
                                    }
                                }
                            )
                            .equatable()

                            if idx < groupModels.count - 1 || includesMoreToggle {
                                PocketIonInsetDivider(leadingInset: PocketIonSpacing.s16)
                            }
                        }

                        if includesMoreToggle {
                            moreModelsToggleRow
                        }
                    }

                case .standaloneMoreToggle:
                    PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.groupInSheet) {
                        moreModelsToggleRow
                    }
                }
            }
        }
    }

    private func buildSegments(
        visibleModels: [CascadeModelConfig],
        selectedModelId: String,
        hasExtras: Bool
    ) -> [ListSegment] {
        var result: [ListSegment] = []
        var buffer: [CascadeModelConfig] = []

        func flushBuffer(includeMoreToggle: Bool) {
            guard !buffer.isEmpty else { return }
            let groupId = "group-\(buffer.first?.modelId ?? "empty")-\(buffer.count)"
            result.append(.unselectedGroup(id: groupId, models: buffer, includesMoreToggle: includeMoreToggle))
            buffer.removeAll(keepingCapacity: true)
        }

        for model in visibleModels {
            if model.containsModelId(selectedModelId) {
                flushBuffer(includeMoreToggle: false)
                result.append(.selected(model))
            } else {
                buffer.append(model)
            }
        }

        if !buffer.isEmpty {
            flushBuffer(includeMoreToggle: hasExtras)
        } else if hasExtras {
            result.append(.standaloneMoreToggle)
        }

        return result
    }

    private var moreModelsToggleRow: some View {
        Button {
            AntigravityHaptics.selection()
            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                showMoreModels.toggle()
            }
        } label: {
            HStack(spacing: PocketIonSpacing.s6) {
                Text(showMoreModels ? lang.t("Fewer models", "收起更多模型") : lang.t("More models", "更多模型"))
                    .pocketIonFont(.subhead, maxPointSize: 18)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                Spacer()
                Image(systemName: showMoreModels ? "chevron.up" : "chevron.down")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .frame(minHeight: 48)
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: PocketIonMotionSpec.modelPressScale, pressedOpacity: 0.86))
        .accessibilityIdentifier("btn-more-models")
    }
}

/// Standalone floating active model card (`r=22`, monochrome checkmark, full-label Capsule Thinking effort bar).
/// Uses a local `@Namespace` so `matchedGeometryEffect` only animates within the active model's effort bar.
private struct ModelPickerSelectedCardView: View, Equatable {
    let model: CascadeModelConfig
    let selectedEffort: ThinkingEffortLevel
    let lang: AppLanguage
    let colorScheme: ColorScheme
    let reduceMotion: Bool
    let accessibilityId: String
    let onSelectModel: () -> Void
    let onSelectEffort: (ThinkingEffortLevel) -> Void

    @Namespace private var effortPillNamespace

    nonisolated static func == (lhs: ModelPickerSelectedCardView, rhs: ModelPickerSelectedCardView) -> Bool {
        lhs.model.modelId == rhs.model.modelId
            && lhs.model.displayName == rhs.model.displayName
            && lhs.model.badgeTitle == rhs.model.badgeTitle
            && lhs.model.supportedEfforts == rhs.model.supportedEfforts
            && lhs.selectedEffort == rhs.selectedEffort
            && lhs.lang == rhs.lang
            && lhs.colorScheme == rhs.colorScheme
            && lhs.reduceMotion == rhs.reduceMotion
            && lhs.accessibilityId == rhs.accessibilityId
    }

    var body: some View {
        let cleanName = model.canonicalDisplayName
        let supportsEfforts = model.supportsEffortAdjustment
        let cardShape = RoundedRectangle(cornerRadius: PocketIonRadii.groupInSheet, style: .continuous)
        let nonNewStatusTag: String? = {
            guard let tag = model.badgeTitle,
                  !tag.isEmpty,
                  tag.caseInsensitiveCompare("New") != .orderedSame else {
                return nil
            }
            return tag
        }()

        VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
            Button(action: onSelectModel) {
                HStack(spacing: PocketIonSpacing.s8) {
                    Text(cleanName)
                        .font(.system(size: 17, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)

                    if model.isNewBadge && !model.isDisabled {
                        modelNewBadge(lang: lang)
                    } else if let statusTag = nonNewStatusTag {
                        modelStatusTag(statusTag)
                    }

                    Spacer(minLength: PocketIonSpacing.s8)

                    Image(systemName: "checkmark")
                        .font(.system(size: 17, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                }
                .frame(minHeight: 26)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier(accessibilityId)
            .accessibilityAddTraits([.isSelected])

            if supportsEfforts {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                    HStack(spacing: PocketIonSpacing.s8) {
                        Text(lang.t("Thinking", "思考深度"))
                            .pocketIonFont(.footnote, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkSecondary)

                        Spacer(minLength: PocketIonSpacing.s8)

                        if let hint = effortQuotaHint(selectedEffort) {
                            Text(hint)
                                .pocketIonFont(.footnote, maxPointSize: 15)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .lineLimit(1)
                        }
                    }

                    HStack(spacing: PocketIonSpacing.s2) {
                        ForEach(model.supportedEfforts, id: \.self) { effort in
                            let isEffortSelected = (selectedEffort == effort)
                            Button {
                                onSelectEffort(effort)
                            } label: {
                                Text(effortDisplayLabel(effort))
                                    .font(.system(size: 13, weight: isEffortSelected ? .semibold : .medium))
                                    .foregroundStyle(
                                        isEffortSelected
                                            ? AntigravityTheme.inkReading
                                            : AntigravityTheme.inkSecondary
                                    )
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.80)
                                    .padding(.horizontal, PocketIonSpacing.s6)
                                    .frame(maxWidth: .infinity, minHeight: 32)
                                    .background {
                                        if isEffortSelected {
                                            Capsule()
                                                .fill(AntigravityTheme.surfaceActiveTabSlot)
                                                .overlay(
                                                    Capsule()
                                                        .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                                                )
                                                .matchedGeometryEffect(id: "activeEffortPill", in: effortPillNamespace)
                                        }
                                    }
                                    .contentShape(Capsule())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(effortDisplayLabel(effort))
                            .accessibilityIdentifier("effort-chip-\(effort.rawValue.lowercased())")
                            .accessibilityAddTraits(isEffortSelected ? [.isSelected] : [])
                        }
                    }
                    .padding(3)
                    .background(
                        Capsule()
                            .fill(AntigravityTheme.surfaceEffortTrack)
                    )
                }
                .transition(.opacity)
            }
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s14)
        .background(
            cardShape
                .fill(AntigravityTheme.surfaceSheetFloatingCard)
                .overlay(cardShape.strokeBorder(AntigravityTheme.borderSheetFloatingCard, lineWidth: 1))
        )
    }

    private func effortDisplayLabel(_ level: ThinkingEffortLevel) -> String {
        switch level {
        case .low: return lang.t("Low", "低")
        case .medium: return lang.t("Medium", "中")
        case .high: return lang.t("High", "高")
        case .extra: return lang.t("Extra High", "极高")
        }
    }

    private func effortQuotaHint(_ level: ThinkingEffortLevel) -> String? {
        switch level {
        case .high, .extra:
            return lang.t("Uses more quota", "消耗更多额度")
        case .low:
            return lang.t("Faster responses", "更快响应")
        case .medium:
            return nil
        }
    }
}

/// Borderless unselected model row sitting inside a grouped `PocketIonSheetNestedCard(r=22)`.
private struct ModelPickerUnselectedRowView: View, Equatable {
    let model: CascadeModelConfig
    let lang: AppLanguage
    let accessibilityId: String
    let onSelectModel: () -> Void

    nonisolated static func == (lhs: ModelPickerUnselectedRowView, rhs: ModelPickerUnselectedRowView) -> Bool {
        lhs.model.modelId == rhs.model.modelId
            && lhs.model.displayName == rhs.model.displayName
            && lhs.model.badgeTitle == rhs.model.badgeTitle
            && lhs.model.isNewBadge == rhs.model.isNewBadge
            && lhs.lang == rhs.lang
            && lhs.accessibilityId == rhs.accessibilityId
    }

    var body: some View {
        let nonNewStatusTag: String? = {
            guard let tag = model.badgeTitle,
                  !tag.isEmpty,
                  tag.caseInsensitiveCompare("New") != .orderedSame else {
                return nil
            }
            return tag
        }()

        Button(action: onSelectModel) {
            HStack(spacing: PocketIonSpacing.s8) {
                Text(model.canonicalDisplayName)
                    .pocketIonFont(.callout, maxPointSize: 19)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)

                if model.isNewBadge && !model.isDisabled {
                    modelNewBadge(lang: lang)
                } else if let statusTag = nonNewStatusTag {
                    modelStatusTag(statusTag)
                }

                Spacer(minLength: PocketIonSpacing.s8)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: PocketIonMotionSpec.modelPressScale, pressedOpacity: 0.88))
        .accessibilityIdentifier(accessibilityId)
    }
}

private func modelNewBadge(lang: AppLanguage) -> some View {
    Text(lang.t("New", "新"))
        .font(.system(size: 12, weight: .semibold))
        .foregroundStyle(AntigravityTheme.inkSecondary)
        .padding(.horizontal, 7)
        .frame(height: 20)
        .overlay(
            Capsule()
                .strokeBorder(AntigravityTheme.hairlineStrong, lineWidth: 1)
        )
}

private func modelStatusTag(_ tag: String) -> some View {
    Text(tag)
        .font(.system(size: 12, weight: .semibold))
        .foregroundStyle(AntigravityTheme.inkSecondary)
        .padding(.horizontal, 7)
        .frame(height: 20)
        .background(
            Capsule()
                .fill(AntigravityTheme.surfaceWell)
        )
}

// MARK: - Isolated Header / Banner / Quota Leaf Observers

/// Isolated header refresh button observing `store.isRefreshingModels` locally.
private struct ModelPickerRefreshButton: View {
    let store: AntigravitySessionStore
    let lang: AppLanguage
    let onRefreshCompleted: () -> Void

    var body: some View {
        PocketIonSheetNestedIconButton(
            systemImage: "arrow.counterclockwise",
            diameter: 40,
            iconSize: 15,
            iconWeight: .semibold,
            iconTint: AntigravityTheme.inkReading,
            isLoading: store.isRefreshingModels,
            accessibilityLabel: lang.t("Refresh models", "刷新模型列表"),
            accessibilityIdentifier: "btn-refresh-models"
        ) {
            Task {
                await store.refreshModelCatalog(forceRefresh: true)
                onRefreshCompleted()
            }
        }
        .disabled(store.isRefreshingModels)
    }
}

/// Isolated inline refresh button on the `Usage` sub-page so `store.isRefreshingModels` stays leaf-scoped.
private struct ModelUsageInlineRefreshButton: View {
    let store: AntigravitySessionStore
    let lang: AppLanguage

    var body: some View {
        Button {
            AntigravityHaptics.selection()
            Task {
                await store.refreshModelCatalog(forceRefresh: true)
            }
        } label: {
            HStack(spacing: PocketIonSpacing.s6) {
                if store.isRefreshingModels {
                    AntigravityRunningArcIndicatorView(
                        isAnimated: true,
                        size: PocketIonMetrics.Progress.inlineRingSize,
                        tint: AntigravityTheme.inkReading
                    )
                } else {
                    Image(systemName: "arrow.counterclockwise")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                }
                Text(lang.t("Refresh", "刷新"))
                    .pocketIonFont(.footnoteSemibold, maxPointSize: 16)
            }
            .foregroundStyle(AntigravityTheme.inkReading)
        }
        .buttonStyle(.plain)
        .disabled(store.isRefreshingModels)
        .accessibilityIdentifier("btn-usage-refresh")
    }
}

/// Isolated sync status banner observing `hasLiveModelCatalog` / `isRefreshingModels` locally.
private struct ModelPickerSyncStatusBanner: View {
    let store: AntigravitySessionStore
    let lang: AppLanguage

    var body: some View {
        if !store.hasLiveModelCatalog {
            PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.card) {
                HStack(spacing: PocketIonSpacing.s10) {
                    if store.isRefreshingModels || store.isConnectingToBackend {
                        AntigravityRunningArcIndicatorView(
                            isAnimated: true,
                            size: PocketIonMetrics.Progress.inlineRingSize,
                            tint: AntigravityTheme.inkReading
                        )
                        Text(lang.t("Syncing your account's model list...", "正在同步当前账号的模型列表…"))
                            .pocketIonFont(.footnote, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    } else {
                        Image(systemName: "arrow.triangle.2.circlepath")
                            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Text(lang.t("Showing default catalog · Connect a host and tap Refresh to sync account models", "当前为默认列表 · 连接在线主机后点击刷新以同步账号模型"))
                            .pocketIonFont(.footnote, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                    Spacer(minLength: PocketIonSpacing.s4)
                }
                .padding(.horizontal, PocketIonSpacing.s14)
                .padding(.vertical, PocketIonSpacing.s10)
            }
            .accessibilityIdentifier("model-sync-status-banner")
        }
    }
}

/// Isolated compact 2-column quota footer observing `store.usageQuota`, `accountPlanDisplayName`,
/// and `store.selectedModelConfig` (for Gemini vs Partner pool) locally, using a zero-`GeometryReader`
/// progress bar animated with `AntigravityMotion.quotaBarFill`.
private struct ModelPickerQuotaFooter: View {
    let store: AntigravitySessionStore
    let conversationCascadeId: String?
    let isLivePairedMode: Bool
    let lang: AppLanguage
    let reduceMotion: Bool
    let onOpenUsage: () -> Void

    private var isPartnerPoolSelected: Bool {
        let lower = store.effectiveModelConfig(for: conversationCascadeId).canonicalDisplayName.lowercased()
        return lower.contains("claude") || lower.contains("gpt") || lower.contains("o1") || lower.contains("o3")
    }

    var body: some View {
        let quota = store.usageQuota
        let rawFiveHour = isPartnerPoolSelected ? quota.partnerFiveHourPercent : quota.geminiFiveHourPercent
        let rawWeekly = isPartnerPoolSelected ? quota.partnerWeeklyPercent : quota.geminiWeeklyPercent
        let fiveHourPct = max(0, min(100, rawFiveHour))
        let weeklyPct = max(0, min(100, rawWeekly))
        let headerTitle: String = {
            if isLivePairedMode, let plan = store.accountPlanDisplayName, !plan.isEmpty {
                return ModelAndModeSheetView.formattedPlanQuotaLabel(plan: plan, language: lang)
            }
            return lang.t("Usage quota", "用量额度")
        }()

        VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
            PocketIonSectionEyebrow(headerTitle, horizontalPadding: PocketIonSpacing.s4) {
                Button {
                    AntigravityHaptics.selection()
                    onOpenUsage()
                } label: {
                    HStack(spacing: 3) {
                        Text(lang.t("View usage", "查看用量"))
                            .font(.system(size: 13, weight: .semibold))
                        Image(systemName: "chevron.right")
                            .font(.system(size: 11, weight: .bold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(.vertical, PocketIonSpacing.s4)
                    .contentShape(Rectangle())
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96, pressedOpacity: 0.78))
                .accessibilityIdentifier("btn-view-usage")
            }

            HStack(spacing: PocketIonSpacing.s10) {
                quotaCompactTile(
                    title: lang.t("5h limit", "5 小时额度"),
                    percent: fiveHourPct,
                    fraction: Double(fiveHourPct) / 100.0
                )
                quotaCompactTile(
                    title: lang.t("Weekly", "每周额度"),
                    percent: weeklyPct,
                    fraction: Double(weeklyPct) / 100.0
                )
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("model-usage-quota-card")
    }

    private func quotaCompactTile(title: String, percent: Int, fraction: Double) -> some View {
        let clamped = min(1.0, max(0.0, fraction))
        let fillColor: Color = {
            if clamped < 0.15 { return AntigravityTheme.statusError }
            if clamped < 0.30 { return AntigravityTheme.statusWaiting }
            return AntigravityTheme.inkReading.opacity(0.85)
        }()

        return Button {
            AntigravityHaptics.selection()
            onOpenUsage()
        } label: {
            PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.card) {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                    HStack(spacing: PocketIonSpacing.s4) {
                        Text(title)
                            .pocketIonFont(.subhead, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                        Spacer(minLength: PocketIonSpacing.s4)
                        Text("\(percent)%")
                            .font(.system(size: 15, weight: .semibold).monospacedDigit())
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .contentTransition(.numericText())
                            .lineLimit(1)
                    }

                    Capsule()
                        .fill(AntigravityTheme.surfaceProgressTrack)
                        .overlay(alignment: .leading) {
                            Capsule()
                                .fill(fillColor)
                                .scaleEffect(x: clamped, y: 1.0, anchor: .leading)
                                .animation(
                                    AntigravityMotion.quotaBarFill(reduceMotion: reduceMotion),
                                    value: clamped
                                )
                        }
                        .clipShape(Capsule())
                        .frame(height: 5)
                }
                .padding(.horizontal, PocketIonSpacing.s14)
                .padding(.vertical, PocketIonSpacing.s12)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.98, pressedOpacity: 0.85))
    }
}

/// Circular progress ring rendered inside the Model sheet's `Usage` sub-page (`87% left ◯`).
public struct QuotaCircularProgressRing: View {
    public var fraction: Double
    public var size: CGFloat
    public var lineWidth: CGFloat

    public init(fraction: Double, size: CGFloat = 24, lineWidth: CGFloat = 2.8) {
        self.fraction = min(1.0, max(0.0, fraction))
        self.size = size
        self.lineWidth = lineWidth
    }

    private var strokeColor: Color {
        if fraction < 0.15 { return AntigravityTheme.statusError }
        if fraction < 0.30 { return AntigravityTheme.statusWaiting }
        return AntigravityTheme.statusDone
    }

    public var body: some View {
        ZStack {
            Circle()
                .stroke(AntigravityTheme.ringTrack, lineWidth: lineWidth)
            if fraction > 0 {
                Circle()
                    .trim(from: 0, to: CGFloat(fraction))
                    .stroke(
                        strokeColor,
                        style: StrokeStyle(lineWidth: lineWidth, lineCap: .round)
                    )
                    .rotationEffect(.degrees(-90))
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}
