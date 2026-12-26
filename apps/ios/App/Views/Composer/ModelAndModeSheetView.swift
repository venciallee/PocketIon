import Accessibility
import AntigravityData
import SwiftUI

/// State `UE09_MODEL_AND_MODE`: which model answers and how long it thinks (`v2-ios-sheet-model`). A tap applies at
/// once and leaves the sheet open, so that a level can follow. The usage and why a model is locked open inside.
public struct ModelAndModeSheetView: View {
    private enum Page: Hashable {
        case usage
        /// The model itself: a refresh may take it out of the list while this page is open.
        case locked(LockedModel)
    }

    @Bindable public var store: AntigravitySessionStore
    public var conversationCascadeId: String?
    public var onSelectConfiguration: ((String, String, String) -> Void)?
    public var onDismiss: (() -> Void)?

    @State private var path: [Page]
    @State private var showMoreModels: Bool

    public init(
        store: AntigravitySessionStore,
        initialShowUsagePage: Bool = false,
        initialLockedModelId: String? = nil,
        conversationCascadeId: String? = nil,
        onSelectConfiguration: ((String, String, String) -> Void)? = nil,
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.conversationCascadeId = conversationCascadeId
        self.onSelectConfiguration = onSelectConfiguration
        self.onDismiss = onDismiss
        let catalog = store.availableModels.isEmpty ? CascadeModelConfig.liveDefaultCatalog : store.availableModels
        let extras = CascadeModelConfig.partitionPrimaryAndExtraModels(catalog).extra
        let selected = store.effectiveModelConfig(for: conversationCascadeId)
        self._showMoreModels = State(initialValue: extras.contains { $0.containsModelId(selected.modelId) })
        self._path = State(
            initialValue: initialShowUsagePage
                ? [.usage]
                : catalog.filter { $0.modelId == initialLockedModelId }.map { Page.locked(LockedModel(model: $0)) }
        )
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var isLivePairedMode: Bool {
        store.hasPairedBackend || store.isLiveBackendConnected
    }

    private var catalog: [CascadeModelConfig] {
        store.availableModels.isEmpty ? CascadeModelConfig.liveDefaultCatalog : store.availableModels
    }

    private var refreshTaskKey: String {
        "\(store.hasPairedBackend)-\(store.isLiveBackendConnected)-\(store.isCloudOnline)-\(store.activeHost.instanceId)"
    }

    public var body: some View {
        PocketIonSheetStack(path: $path) {
            modelPage
        } destination: { page in
            switch page {
            case .usage:
                ModelUsagePage(store: store, isLivePairedMode: isLivePairedMode)
            case .locked(let locked):
                LockedModelPage(model: locked.model, language: lang) {
                    path.removeAll()
                    Task { await ModelListNote.refresh(store) }
                }
            }
        }
        .task(id: refreshTaskKey) {
            guard isLivePairedMode else { return }
            if !store.isVerificationMode {
                // The sheet comes up first: a list that changes on the way makes it stutter.
                do { try await Task.sleep(for: .seconds(PocketIonSpec.Wait.settle)) } catch { return }
            }
            await store.refreshModelCatalog()
            revealExtraModelsIfSelected()
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("model-picker-sheet")
    }

    // MARK: - First page

    private var modelPage: some View {
        let partitioned = CascadeModelConfig.partitionPrimaryAndExtraModels(catalog)
        let orchestrators = catalog.filter { $0.isOrchestrator && !$0.isDisabled }
        let locked = CascadeModelConfig.disabledModels(catalog)

        return PocketIonModalSheet(
            .list,
            header: .title(lang.t("Model", "模型")),
            action: isLivePairedMode ? refresh : nil,
            lastRow: .note(PocketIonWords.modelFromNextMessage(lang)),
            identifiers: .init(close: "btn-close-model", action: "btn-refresh-models"),
            onClose: close
        ) {
            if isLivePairedMode {
                ModelListNote(store: store)
            }
            if !orchestrators.isEmpty {
                ModelOrchestratorBox(
                    store: store,
                    conversationCascadeId: conversationCascadeId,
                    orchestrators: orchestrators,
                    onSelect: select
                )
            }
            ModelListSection(
                store: store,
                conversationCascadeId: conversationCascadeId,
                primaries: partitioned.primary,
                extras: partitioned.extra,
                showsMore: $showMoreModels,
                onSelect: select,
                onSelectEffort: select
            )
            if !locked.isEmpty {
                LockedModelsSection(models: locked, language: lang) { path.append(.locked(LockedModel(model: $0))) }
            }
            ModelQuotaSection(
                store: store,
                conversationCascadeId: conversationCascadeId,
                onOpenUsage: openUsage
            )
        }
    }

    private var refresh: PocketIonSheetAction {
        PocketIonSheetAction(
            lang.t("Refresh models", "刷新模型"),
            systemImage: "arrow.counterclockwise",
            isLoading: store.isRefreshingModels
        ) {
            Task {
                await ModelListNote.refresh(store)
                revealExtraModelsIfSelected()
            }
        }
    }

    // MARK: - Actions

    private var selected: CascadeModelConfig {
        store.effectiveModelConfig(for: conversationCascadeId)
    }

    private func revealExtraModelsIfSelected() {
        let extras = CascadeModelConfig.partitionPrimaryAndExtraModels(catalog).extra
        if extras.contains(where: { $0.containsModelId(selected.modelId) }) {
            showMoreModels = true
        }
    }

    private func select(_ option: CascadeModelConfig) {
        let previous = selected.modelId
        store.selectModel(option, for: conversationCascadeId)
        report(isNew: selected.modelId != previous)
    }

    private func select(_ effort: ThinkingEffortLevel) {
        let previous = selected.effort
        store.selectThinkingEffort(effort, for: conversationCascadeId)
        report(isNew: selected.effort != previous)
    }

    private func report(isNew: Bool) {
        let selected = selected
        if isNew { AntigravityHaptics.selection() }
        onSelectConfiguration?(selected.mode.rawValue, selected.displayName, selected.agentPersona)
    }

    private func openUsage() {
        path.append(.usage)
        if isLivePairedMode {
            Task { await store.refreshModelCatalog() }
        }
    }

    /// A swipe does the same: it empties the binding that shows this sheet, and that is all `onDismiss` does.
    private func close() {
        if let onDismiss {
            onDismiss()
        } else {
            store.presentedSheet = nil
            store.currentRoute = .chatAndComposer
        }
    }
}

// MARK: - Where the list comes from

/// Whose list it is, or why it isn't newer. Nothing when it is the account's own and nothing went wrong. A view of its
/// own, so that only this changes while the list is on its way.
struct ModelListNote: View {
    @Environment(\.appLanguage) private var lang
    let store: AntigravitySessionStore

    var body: some View {
        if let text = Self.text(store, lang) {
            PocketIonSheetSection {
                HStack(spacing: PocketIonSpec.Distance.iconGap) {
                    Image(systemName: "info.circle")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                        .accessibilityHidden(true)
                    Text(text)
                        .pocketIonFont(.footnote)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .pocketIonSheetRow(lines: 1, hasIcon: false)
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("model-sync-status-banner")
        }
    }

    /// Refresh was tapped. What went wrong is read aloud as well: the line can be far from the button.
    static func refresh(_ store: AntigravitySessionStore) async {
        await store.refreshModelCatalog(forceRefresh: true)
        guard store.modelCatalogFailure != nil, let text = text(store, store.appearancePreferences.language) else { return }
        AccessibilityNotification.Announcement(text).post()
    }

    private static func text(_ store: AntigravitySessionStore, _ lang: AppLanguage) -> String? {
        if !store.hasLiveModelCatalog, store.isRefreshingModels || store.isConnectingToBackend {
            return lang.t("Syncing your account's model list…", "正在同步当前账号的模型列表…")
        }
        if let failure = store.modelCatalogFailure {
            let isCloud = store.selectedHostScope == .antigravityCloud || store.isCloudOnlyConnected
            let computer = isCloud
                ? PocketIonWords.cloud(lang)
                : store.resolvedHostName(
                    forInstanceUuid: store.activeHost.instanceId, fallback: store.activeHost.hostname
                )
            let why = failure.why(
                computer: computer,
                isOffline: store.displaySyncState(for: store.selectedHostScope) == .unavailable,
                language: lang
            )
            return "\(PocketIonWords.couldnt(lang.t("refresh models", "刷新模型"), lang)) · \(why)"
        }
        return store.hasLiveModelCatalog ? nil : PocketIonWords.defaultModels(lang)
    }
}
