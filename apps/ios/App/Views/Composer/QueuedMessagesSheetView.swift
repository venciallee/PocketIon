import SwiftUI
import AntigravityData

/// Native bottom sheet for inspecting and managing multiple queued follow-up messages.
/// Supports full multi-line reading, 1-tap Steer / Send promotion, restore-to-composer editing,
/// individual removal, and Clear All without crowding the mobile chat viewport.
public struct QueuedMessagesSheetView: View {
    @Bindable public var store: AntigravitySessionStore
    public var cascadeId: String
    public var onEditItem: ((String) -> Void)?
    public var onDismiss: (() -> Void)?

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public init(
        store: AntigravitySessionStore,
        cascadeId: String,
        onEditItem: ((String) -> Void)? = nil,
        onDismiss: (() -> Void)? = nil
    ) {
        self.store = store
        self.cascadeId = cascadeId
        self.onEditItem = onEditItem
        self.onDismiss = onDismiss
    }

    private var lang: AppLanguage { store.appearancePreferences.language }

    private var items: [QueuedMessageItem] {
        guard !cascadeId.isEmpty else { return [] }
        return store.queuedMessages.filter { $0.cascadeId == cascadeId }
    }

    private var isStreaming: Bool { store.isCascadeStreaming }

    public var body: some View {
        VStack(spacing: 0) {
            PocketIonSheetHeaderBar(
                title: lang.t("Queued · \(items.count)", "排队消息 · \(items.count)"),
                horizontalPadding: PocketIonSpacing.s14,
                leading: {
                    if !items.isEmpty {
                        Button {
                            AntigravityHaptics.lightImpact()
                            let ids = items.map(\.id)
                            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                                for id in ids {
                                    store.removeQueuedMessage(id: id)
                                }
                            }
                            onDismiss?()
                        } label: {
                            Text(lang.t("Clear all", "清空"))
                                .pocketIonFont(.calloutSemibold, maxPointSize: 17)
                                .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                                .padding(.horizontal, PocketIonSpacing.s6)
                                .frame(minHeight: PocketIonMetrics.minTouchTargetPt)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(AntigravityTactileButtonStyle())
                        .accessibilityLabel(lang.t("Clear all queued messages", "清空全部排队消息"))
                        .accessibilityIdentifier("btn-queued-clear-all")
                    }
                },
                trailing: {
                    PocketIonSheetNestedIconButton(
                        systemImage: "checkmark",
                        diameter: 40,
                        iconSize: 15,
                        iconWeight: .bold,
                        accessibilityLabel: lang.t("Done", "完成"),
                        accessibilityIdentifier: "btn-queued-sheet-done"
                    ) {
                        onDismiss?()
                    }
                }
            )
            .padding(.top, PocketIonSpacing.s10)
            .padding(.bottom, PocketIonSpacing.s6)

            Text(
                isStreaming
                    ? lang.t(
                        "Sent in order after this turn. Steer sends one at the next step.",
                        "当前轮结束后按顺序发送。点击引导可在下一步立即插入。"
                    )
                    : lang.t(
                        "Waiting to send in order. Tap Send to dispatch immediately or edit in composer.",
                        "等待按顺序发送。可点击立即发送，或回填到输入框编辑。"
                    )
            )
            .pocketIonFont(.footnote, maxPointSize: 15)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.bottom, PocketIonSpacing.s12)

            if items.isEmpty {
                VStack(spacing: PocketIonSpacing.s8) {
                    AntigravityIconBadge(systemName: "checkmark.circle.fill", slot: .emerald)
                    Text(lang.t("No queued messages", "暂无排队消息"))
                        .pocketIonFont(.subheadSemibold, maxPointSize: 17)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .padding(.bottom, PocketIonSpacing.s32)
            } else {
                ScrollView(.vertical, showsIndicators: false) {
                    VStack(spacing: PocketIonSpacing.s12) {
                        ForEach(Array(items.enumerated()), id: \.element.id) { index, item in
                            queuedItemCard(item: item, index: index)
                        }
                    }
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .padding(.top, PocketIonSpacing.s2)
                    .padding(.bottom, PocketIonSpacing.s24)
                }
                .antigravitySoftVerticalScrollEdges()
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("queued-messages-sheet")
        .onChange(of: items.isEmpty) { _, isEmpty in
            if isEmpty {
                onDismiss?()
            }
        }
    }

    @ViewBuilder
    private func queuedItemCard(item: QueuedMessageItem, index: Int) -> some View {
        let previewBody: String = {
            let trimmed = item.text.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty { return trimmed }
            let count = item.attachments.count
            return count == 1
                ? lang.t("1 attachment", "1 个附件")
                : lang.t("\(count) attachments", "\(count) 个附件")
        }()

        PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.groupInSheet) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s10) {
                HStack(spacing: PocketIonSpacing.s8) {
                    Text(
                        index == 0
                            ? lang.t("NEXT", "下一条")
                            : "#\(index + 1)"
                    )
                    .pocketIonFont(.caption1Bold, maxPointSize: 13)
                    .tracking(0.5)
                    .monospacedDigit()
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                    if !item.attachments.isEmpty {
                        HStack(spacing: PocketIonSpacing.s4) {
                            Image(systemName: "paperclip")
                                .font(.system(size: 10.5, weight: .semibold))
                            Text("\(item.attachments.count)")
                                .pocketIonFont(.caption2, maxPointSize: 13)
                                .monospacedDigit()
                        }
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(.horizontal, PocketIonSpacing.s8)
                        .padding(.vertical, PocketIonSpacing.s2)
                        .pocketIonGlassNestedSurface(.sheetNestedControl, in: Capsule())
                    }

                    Spacer(minLength: 0)
                }

                Text(previewBody)
                    .pocketIonFont(.subhead, maxPointSize: 19)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineSpacing(3)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .fixedSize(horizontal: false, vertical: true)
                    .textSelection(.enabled)

                HStack(spacing: PocketIonSpacing.s8) {
                    PocketIonSheetNestedIconButton(
                        systemImage: "pencil",
                        diameter: 36,
                        iconSize: 14,
                        iconWeight: .semibold,
                        iconTint: AntigravityTheme.inkReading,
                        accessibilityLabel: lang.t("Edit queued message", "编辑排队消息"),
                        accessibilityIdentifier: "btn-sheet-edit-queued-\(item.id)"
                    ) {
                        onEditItem?(item.id)
                    }

                    PocketIonSheetNestedIconButton(
                        systemImage: "trash",
                        diameter: 36,
                        iconSize: 14,
                        iconWeight: .semibold,
                        iconTint: AntigravityTheme.inkSecondary,
                        accessibilityLabel: lang.t("Remove queued message", "删除排队消息"),
                        accessibilityIdentifier: "btn-sheet-remove-queued-\(item.id)"
                    ) {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            store.removeQueuedMessage(id: item.id)
                        }
                    }

                    Spacer(minLength: PocketIonSpacing.s4)

                    PocketIonSheetNestedPillButton(
                        isStreaming ? lang.t("Steer", "引导") : lang.t("Send", "发送"),
                        leadingSystemImage: isStreaming ? "bolt.fill" : "arrow.up",
                        leadingIconColor: isStreaming ? PocketIonAccentSlot.amber.glyphColor : AntigravityTheme.inkReading,
                        foregroundColor: AntigravityTheme.inkReading,
                        height: PocketIonMetrics.Button.compactHeight,
                        accessibilityIdentifier: "btn-sheet-steer-queued-\(item.id)"
                    ) {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            store.steerOrSendQueuedMessage(id: item.id)
                        }
                    }
                    .accessibilityLabel(
                        isStreaming
                            ? lang.t("Steer agent with queued message", "用该消息立即引导代理")
                            : lang.t("Send queued message now", "立即发送该排队消息")
                    )
                }
                .padding(.top, PocketIonSpacing.s2)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s14)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("sheet-queued-row-\(item.id)")
    }
}
