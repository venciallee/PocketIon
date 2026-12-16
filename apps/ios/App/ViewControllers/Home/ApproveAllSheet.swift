import SwiftUI
import AntigravityData

/// Batch approval review sheet (`v2-ios-review-asks`):
/// - Lists all pending approvals oldest-first with checkboxes, title, and full command preview.
/// - Pre-checks low/standard risk items; leaves `.high` risk items unchecked with coral reason.
/// - Disables question-only items with "Needs your answer — open it" and opens that conversation on tap.
/// - Authenticates once via Face ID / device passcode for the whole batch and resolves sequentially
///   by `(cascadeId, stepIndex)` without changing `activeCascadeId`.
struct ApproveAllSheet: View {
    @Bindable var store: AntigravitySessionStore
    let waitingConversations: [CascadeSummary]
    var onOpenConversation: (String) -> Void
    var onDismiss: () -> Void

    private enum RowExecutionState: Equatable {
        case idle
        case running
        case approved
        case changed
        case failed(String)
    }

    @State private var items: [BatchApprovalItem]
    @State private var selectedIds: Set<String>
    @State private var rowStates: [String: RowExecutionState] = [:]
    @State private var isRunningBatch: Bool = false
    @State private var hasRunBatch: Bool = false
    @State private var completedAllowedCount: Int? = nil

    private var lang: AppLanguage {
        store.appearancePreferences.language
    }

    init(
        store: AntigravitySessionStore,
        waitingConversations: [CascadeSummary],
        onOpenConversation: @escaping (String) -> Void,
        onDismiss: @escaping () -> Void
    ) {
        self.store = store
        self.waitingConversations = waitingConversations
        self.onOpenConversation = onOpenConversation
        self.onDismiss = onDismiss
        let snapshot = store.buildBatchApprovalItems(for: waitingConversations)
        self._items = State(initialValue: snapshot)
        self._selectedIds = State(initialValue: Set(snapshot.filter(\.isPreselected).map(\.cascadeId)))
    }

    private var selectedCheckableItems: [BatchApprovalItem] {
        items.filter { item in
            !item.isQuestionOnly
                && selectedIds.contains(item.cascadeId)
                && rowStates[item.cascadeId] != .approved
        }
    }

    private var selectedCount: Int {
        selectedCheckableItems.count
    }

    var body: some View {
        VStack(spacing: 0) {
            headerBar
                .padding(.top, PocketIonSpacing.s14)
                .padding(.bottom, PocketIonSpacing.s10)

            ScrollView(.vertical, showsIndicators: false) {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                    Text(
                        lang.t(
                            "Check what will run. Risky asks stay off until you turn them on; questions need an answer.",
                            "先核对将要执行的内容。高风险操作默认关闭，需手动勾选；问题类需要进入会话回复。"
                        )
                    )
                    .pocketIonFont(.footnote, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .padding(.horizontal, PocketIonSpacing.s4)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("approve-all-sheet-subtitle")

                    PocketIonSheetNestedCard {
                        LazyVStack(spacing: 0) {
                            ForEach(Array(items.enumerated()), id: \.element.id) { index, item in
                                approveAllRow(item)
                                if index < items.count - 1 {
                                    Rectangle()
                                        .fill(AntigravityTheme.subtleDivider)
                                        .frame(height: 1)
                                        .padding(.leading, 50)
                                }
                            }
                        }
                    }
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.top, PocketIonSpacing.s4)
                .padding(.bottom, PocketIonSpacing.s24)
            }
            .antigravitySoftVerticalScrollEdges()

            footerActionButton
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.top, PocketIonSpacing.s10)
                .padding(.bottom, PocketIonSpacing.s16)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("approve-all-sheet")
    }

    private var headerBar: some View {
        HStack(spacing: PocketIonSpacing.s8) {
            Button {
                AntigravityHaptics.selection()
                onDismiss()
            } label: {
                Text(hasRunBatch ? lang.t("Done", "完成") : lang.t("Cancel", "取消"))
                    .pocketIonFont(.body, maxPointSize: 18)
                    .foregroundStyle(isRunningBatch ? AntigravityTheme.inkMuted : AntigravityTheme.inkReading)
                    .frame(minWidth: 64, minHeight: 44, alignment: .leading)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(isRunningBatch || completedAllowedCount != nil)
            .accessibilityIdentifier("btn-cancel-approve-all")

            Spacer(minLength: 0)

            Text(lang.t("Approve all", "全部批准"))
                .pocketIonFont(.headline, maxPointSize: 20)
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(1)

            Spacer(minLength: 0)

            Color.clear
                .frame(width: 64, height: 44)
                .accessibilityHidden(true)
        }
        .padding(.horizontal, PocketIonSpacing.s16)
    }

    @ViewBuilder
    private func approveAllRow(_ item: BatchApprovalItem) -> some View {
        let state = rowStates[item.cascadeId] ?? .idle
        let isChecked = selectedIds.contains(item.cascadeId)

        if item.isQuestionOnly {
            Button {
                AntigravityHaptics.selection()
                onOpenConversation(item.cascadeId)
            } label: {
                HStack(alignment: .top, spacing: PocketIonSpacing.s12) {
                    Image(systemName: "bubble.left.fill")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .frame(width: 22, height: 22)
                        .padding(.top, 1)

                    VStack(alignment: .leading, spacing: 3) {
                        Text(item.title)
                            .pocketIonFont(.calloutSemibold, maxPointSize: 18)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                            .truncationMode(.tail)

                        if !item.commandPreview.isEmpty {
                            Text(item.commandPreview)
                                .pocketIonFont(.footnote, maxPointSize: 15)
                                .foregroundStyle(AntigravityTheme.inkSecondary)
                                .fixedSize(horizontal: false, vertical: true)
                        }

                        Text(lang.t("Needs your answer — open it", "需要你回复 — 点此打开"))
                            .pocketIonFont(.caption1Bold, maxPointSize: 14)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)

                    Image(systemName: "chevron.right")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .padding(.top, 2)
                        .accessibilityHidden(true)
                }
                .padding(.vertical, PocketIonSpacing.s12)
                .padding(.leading, PocketIonSpacing.s16)
                .padding(.trailing, PocketIonSpacing.s12)
                .contentShape(Rectangle())
            }
            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.84))
            .accessibilityIdentifier("approve-all-question-\(item.cascadeId)")
        } else {
            HStack(alignment: .top, spacing: PocketIonSpacing.s12) {
                Button {
                    toggleSelection(for: item)
                } label: {
                    HStack(alignment: .top, spacing: PocketIonSpacing.s12) {
                        leadingStatusIndicator(state: state, isChecked: isChecked)
                            .padding(.top, 1)

                        VStack(alignment: .leading, spacing: 3) {
                            Text(item.title)
                                .pocketIonFont(.calloutSemibold, maxPointSize: 18)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .lineLimit(1)
                                .truncationMode(.tail)

                            if !item.commandPreview.isEmpty {
                                Text(item.commandPreview)
                                    .font(item.isCommandPreview ? .system(size: 12, weight: .regular, design: .monospaced) : .system(size: 13, weight: .regular))
                                    .foregroundStyle(item.isCommandPreview ? AntigravityTheme.inkReading.opacity(0.86) : AntigravityTheme.inkSecondary)
                                    .fixedSize(horizontal: false, vertical: true)
                            }

                            if let riskReason = item.riskReason, !riskReason.isEmpty {
                                HStack(alignment: .top, spacing: 5) {
                                    Image(systemName: "exclamationmark.triangle.fill")
                                        .font(.system(size: 11, weight: .semibold))
                                        .foregroundStyle(PocketIonAccentSlot.coral.swatchColor)
                                        .padding(.top, 1)
                                    Text(localizedRiskReason(riskReason))
                                        .pocketIonFont(.caption1Bold, maxPointSize: 14)
                                        .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                                        .fixedSize(horizontal: false, vertical: true)
                                }
                                .accessibilityIdentifier("approve-all-risk-\(item.cascadeId)")
                            }

                            if state == .changed {
                                HStack(alignment: .top, spacing: 5) {
                                    Image(systemName: "exclamationmark.triangle.fill")
                                        .font(.system(size: 11, weight: .semibold))
                                        .foregroundStyle(PocketIonAccentSlot.coral.swatchColor)
                                        .padding(.top, 1)
                                    Text(lang.t("Changed — review", "内容已变化 — 请核对"))
                                        .pocketIonFont(.caption1Bold, maxPointSize: 14)
                                        .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                                }
                                .accessibilityIdentifier("approve-all-changed-\(item.cascadeId)")
                            } else if case .failed(let message) = state {
                                Text(message)
                                    .pocketIonFont(.caption1, maxPointSize: 14)
                                    .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                                    .fixedSize(horizontal: false, vertical: true)
                                    .accessibilityIdentifier("approve-all-error-\(item.cascadeId)")
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .disabled(isRunningBatch || state == .approved || state == .running)
                .accessibilityIdentifier("approve-all-row-\(item.cascadeId)")

                trailingAccessory(for: item, state: state)
            }
            .padding(.vertical, PocketIonSpacing.s12)
            .padding(.leading, PocketIonSpacing.s16)
            .padding(.trailing, PocketIonSpacing.s12)
        }
    }

    @ViewBuilder
    private func leadingStatusIndicator(state: RowExecutionState, isChecked: Bool) -> some View {
        switch state {
        case .running:
            ProgressView()
                .controlSize(.small)
                .frame(width: 22, height: 22)
        case .approved:
            ZStack {
                Circle()
                    .fill(PocketIonAccentSlot.emerald.swatchColor)
                Image(systemName: "checkmark")
                    .font(.system(size: 11, weight: .bold))
                    .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
            }
            .frame(width: 22, height: 22)
        case .failed:
            Image(systemName: "exclamationmark.circle.fill")
                .font(.system(size: 20, weight: .semibold))
                .foregroundStyle(PocketIonAccentSlot.coral.swatchColor)
                .frame(width: 22, height: 22)
        case .idle, .changed:
            if isChecked {
                ZStack {
                    Circle()
                        .fill(AntigravityTheme.monochromeCTABackground)
                    Image(systemName: "checkmark")
                        .font(.system(size: 11, weight: .bold))
                        .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
                }
                .frame(width: 22, height: 22)
            } else {
                Circle()
                    .stroke(AntigravityTheme.inkMuted, lineWidth: 2)
                    .frame(width: 22, height: 22)
            }
        }
    }

    @ViewBuilder
    private func trailingAccessory(for item: BatchApprovalItem, state: RowExecutionState) -> some View {
        switch state {
        case .approved:
            Image(systemName: "checkmark")
                .font(.system(size: 13, weight: .bold))
                .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                .padding(.top, 3)
                .accessibilityIdentifier("approve-all-approved-\(item.cascadeId)")
        case .failed:
            Button {
                AntigravityHaptics.selection()
                Task {
                    await retryItem(item)
                }
            } label: {
                Text(lang.t("Retry", "重试"))
                    .pocketIonFont(.caption1Bold, maxPointSize: 14)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(.horizontal, PocketIonSpacing.s10)
                    .padding(.vertical, 5)
                    .background(
                        Capsule()
                            .fill(AntigravityTheme.surfaceElevated)
                    )
                    .overlay(
                        Capsule()
                            .stroke(AntigravityTheme.subtleDivider, lineWidth: 1)
                    )
            }
            .buttonStyle(.plain)
            .disabled(isRunningBatch)
            .accessibilityIdentifier("approve-all-retry-\(item.cascadeId)")
        case .changed:
            Button {
                AntigravityHaptics.selection()
                onOpenConversation(item.cascadeId)
            } label: {
                Image(systemName: "chevron.right")
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .frame(width: 28, height: 28)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("approve-all-inspect-\(item.cascadeId)")
        case .idle, .running:
            if item.riskLevel == .high {
                Button {
                    AntigravityHaptics.selection()
                    onOpenConversation(item.cascadeId)
                } label: {
                    Image(systemName: "chevron.right")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .frame(width: 28, height: 28)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("approve-all-inspect-\(item.cascadeId)")
            }
        }
    }

    private var footerActionButton: some View {
        let isCompleted = completedAllowedCount != nil
        let isDisabled = isRunningBatch || isCompleted || selectedCount == 0
        return Button {
            Task {
                await executeBatchApproval()
            }
        } label: {
            HStack(spacing: PocketIonSpacing.s8) {
                if let allowedCount = completedAllowedCount {
                    Image(systemName: "checkmark")
                        .font(.system(size: 16, weight: .bold))
                    Text(lang.t("Allowed \(allowedCount)", "已允许 \(allowedCount) 项"))
                        .pocketIonFont(.headline, maxPointSize: 20)
                } else {
                    if isRunningBatch {
                        ProgressView()
                            .tint(AntigravityTheme.monochromeCTAForeground)
                    } else {
                        Image(systemName: "faceid")
                            .font(.system(size: 18, weight: .semibold))
                    }
                    Text(lang.t("Allow \(selectedCount)", "允许 \(selectedCount) 项"))
                        .pocketIonFont(.headline, maxPointSize: 20)
                }
            }
            .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
            .frame(maxWidth: .infinity)
            .frame(height: 50)
            .background(
                Capsule()
                    .fill(
                        LinearGradient(
                            colors: [
                                AntigravityTheme.glassProminentTop,
                                AntigravityTheme.glassProminentBottom
                            ],
                            startPoint: .top,
                            endPoint: .bottom
                        )
                    )
                    .opacity(isDisabled && !isCompleted ? 0.35 : 1.0)
            )
            .overlay(
                Capsule()
                    .strokeBorder(
                        AntigravityTheme.glassProminentBorder.opacity(isDisabled && !isCompleted ? 0.35 : 1.0),
                        lineWidth: 1
                    )
            )
            .contentShape(Capsule())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985, pressedOpacity: 0.9))
        .disabled(isDisabled)
        .accessibilityIdentifier("btn-approve-all-submit")
    }

    private func toggleSelection(for item: BatchApprovalItem) {
        guard !item.isQuestionOnly, !isRunningBatch else { return }
        AntigravityHaptics.selection()
        if selectedIds.contains(item.cascadeId) {
            selectedIds.remove(item.cascadeId)
        } else {
            selectedIds.insert(item.cascadeId)
            if rowStates[item.cascadeId] == .changed {
                rowStates[item.cascadeId] = .idle
            }
        }
    }

    private func executeBatchApproval() async {
        let chosen = selectedCheckableItems
        guard !chosen.isEmpty, !isRunningBatch else { return }

        let reason = lang.t(
            "Approve \(chosen.count) pending actions in PocketIon",
            "在 PocketIon 中批准 \(chosen.count) 项待处理操作"
        )
        let authenticated = await BiometricBatchAuthenticator.authenticate(
            localizedReason: reason,
            isVerificationMode: store.isVerificationMode
        )
        guard authenticated else { return }

        isRunningBatch = true
        hasRunBatch = true
        var anyIncomplete = false

        for item in chosen {
            rowStates[item.cascadeId] = .running
            let outcome = await store.resolveBatchApprovalItem(item.toTarget())
            switch outcome {
            case .approved:
                rowStates[item.cascadeId] = .approved
            case .changed:
                selectedIds.remove(item.cascadeId)
                rowStates[item.cascadeId] = .changed
                anyIncomplete = true
            case .skippedQuestion:
                selectedIds.remove(item.cascadeId)
                anyIncomplete = true
            case .failed(let message):
                rowStates[item.cascadeId] = .failed(message)
                anyIncomplete = true
            }
        }

        isRunningBatch = false
        if !anyIncomplete {
            completedAllowedCount = chosen.count
            AntigravityHaptics.successNotification()
            try? await Task.sleep(for: .milliseconds(800))
            onDismiss()
        }
    }

    private func retryItem(_ item: BatchApprovalItem) async {
        guard !isRunningBatch else { return }
        isRunningBatch = true
        rowStates[item.cascadeId] = .running
        let outcome = await store.resolveBatchApprovalItem(item.toTarget())
        switch outcome {
        case .approved:
            rowStates[item.cascadeId] = .approved
            AntigravityHaptics.successNotification()
        case .changed:
            selectedIds.remove(item.cascadeId)
            rowStates[item.cascadeId] = .changed
        case .skippedQuestion:
            selectedIds.remove(item.cascadeId)
        case .failed(let message):
            rowStates[item.cascadeId] = .failed(message)
        }
        isRunningBatch = false
    }

    private func localizedRiskReason(_ englishReason: String) -> String {
        switch englishReason {
        case "Merges into main · deletes the branch":
            return lang.t("Merges into main · deletes the branch", "合并到 main · 删除分支")
        case "Merges a pull request":
            return lang.t("Merges a pull request", "合并 Pull Request")
        case "Destructive, privileged, or external mutation":
            return lang.t("Destructive, privileged, or external mutation", "破坏性、提权或外部变更命令")
        default:
            return englishReason
        }
    }
}
