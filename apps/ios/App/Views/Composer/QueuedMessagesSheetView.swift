import SwiftUI
import AntigravityData

/// Native Liquid Glass bottom sheet for inspecting, editing, deleting, and drag-reordering
/// queued follow-up messages (matching `docs/ue/ios/v2-ios-queued.png`).
///
/// Design & interaction contract:
/// - Custom content-fitted height detent + `.large` (no large empty whitespace; single item hugs tightly).
/// - 3-column header: destructive `Clear all` (confirmation alert `Clear N queued messages?` Cancel / Clear),
///   centered `Queued · N`, and circular checkmark `Done` button.
/// - Single grouped `List` with `16│34│12` row rhythm (`minHeight: 60pt`), circular index badge
///   (amber for `#1`), up to 2 lines of message text, subtitle (amber `Next` / `Next · N files` for `#1`,
///   `Queued <relative>` for others), `Steer` / `Send` pill on `#1` only, and permanent `≡` drag handle.
/// - Tap row = restore to composer; swipe left = delete; long-press drag = `.onMove` reorder with
///   selection haptics, lifted `1.03` scale + shadow, and live index/`Next` updates.
/// - VoiceOver custom actions: `Move up` / `Move down` (+ native Delete from `.swipeActions`).
/// - Automatically dismisses when the queue becomes empty.
public struct QueuedMessagesSheetView: View {
    @Bindable public var store: AntigravitySessionStore
    public var cascadeId: String
    public var onEditItem: ((String) -> Void)?
    public var onDismiss: (() -> Void)?

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    @State private var isShowingClearAllConfirm = false
    @State private var measuredChromeHeight: CGFloat = 0
    @State private var measuredRowHeights: [String: CGFloat] = [:]
    @State private var liftedItemId: String?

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

    private var contentFittedDetentHeight: CGFloat {
        Self.preferredDetentHeight(
            for: items,
            measuredChromeHeight: measuredChromeHeight > 0 ? measuredChromeHeight : nil,
            measuredRowHeights: measuredRowHeights
        )
    }

    /// Computes a compact content-hugging partial detent height for the queued sheet so
    /// a single queued item never leaves empty vertical whitespace, while capping large
    /// queues smoothly before handing off to `.large`.
    public static func preferredDetentHeight(
        for items: [QueuedMessageItem],
        measuredChromeHeight: CGFloat? = nil,
        measuredRowHeights: [String: CGFloat] = [:]
    ) -> CGFloat {
        let chromeHeight = measuredChromeHeight ?? 124
        guard !items.isEmpty else { return 216 }
        let rowsHeight: CGFloat = items.reduce(0) { total, item in
            let trimmed = item.text.trimmingCharacters(in: .whitespacesAndNewlines)
            let estimatedRow: CGFloat = (trimmed.count > 26 || trimmed.contains("\n")) ? 76 : 64
            let rowHeight = measuredRowHeights[item.id] ?? estimatedRow
            return total + max(PocketIonSpacing.listRowHeightSubtitle, rowHeight)
        }
        let dividersHeight = CGFloat(max(0, items.count - 1)) * 0.5
        let listMargins: CGFloat = 28
        let raw = chromeHeight + rowsHeight + dividersHeight + listMargins
        return min(max(raw.rounded(.up), 216), 560)
    }

    private var clearAllConfirmTitle: String {
        if items.count == 1 {
            return lang.t("Clear 1 queued message?", "清空 1 条排队消息？")
        }
        return lang.t("Clear \(items.count) queued messages?", "清空 \(items.count) 条排队消息？")
    }

    private var restingRowFill: Color {
        if reduceTransparency {
            return AntigravityTheme.surfaceCard
        }
        return colorScheme == .dark ? Color.white.opacity(0.07) : Color.white.opacity(0.92)
    }

    private var liftedRowFill: Color {
        colorScheme == .dark
            ? AntigravityTheme.dynamicColor(dark: PocketIonPalette.selectedModelCardDark, light: PocketIonPalette.selectedModelCardLight)
            : Color.white
    }

    public var body: some View {
        VStack(spacing: 0) {
            VStack(spacing: 0) {
                PocketIonSheetHeaderBar(
                    title: lang.t("Queued · \(items.count)", "排队消息 · \(items.count)"),
                    horizontalPadding: PocketIonSpacing.s14,
                    leading: {
                        if !items.isEmpty {
                            Button {
                                AntigravityHaptics.lightImpact()
                                isShowingClearAllConfirm = true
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
                    lang.t(
                        "Sent in this order when the turn ends. Steer sends the next one now. Tap to edit, hold to reorder, swipe to delete.",
                        "当前轮结束后按此顺序发送。点击引导立即发送下一条。点按编辑，长按拖动排序，左滑删除。"
                    )
                )
                .pocketIonFont(.footnote, maxPointSize: 15)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .frame(maxWidth: .infinity, alignment: .leading)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.bottom, PocketIonSpacing.s10)
            }
            .onGeometryChange(for: CGFloat.self) { proxy in
                proxy.size.height
            } action: { newHeight in
                guard newHeight > 0, liftedItemId == nil else { return }
                let rounded = newHeight.rounded(.up)
                if abs(rounded - measuredChromeHeight) >= 2 {
                    measuredChromeHeight = rounded
                }
            }

            if !items.isEmpty {
                List {
                    Section {
                        ForEach(Array(items.enumerated()), id: \.element.id) { index, item in
                            queuedMessageRow(item: item, index: index, totalCount: items.count)
                        }
                        .onMove(perform: handleMove)
                    }
                    .listSectionSeparator(.hidden)
                }
                .listStyle(.insetGrouped)
                .scrollContentBackground(.hidden)
                .contentMargins(.top, PocketIonSpacing.s4, for: .scrollContent)
                .contentMargins(.bottom, PocketIonSpacing.s12, for: .scrollContent)
                .contentMargins(.horizontal, PocketIonSpacing.s14, for: .scrollContent)
                .environment(\.defaultMinListRowHeight, PocketIonSpacing.listRowHeightSubtitle)
                .accessibilityIdentifier("queued-messages-list")
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .pocketIonModalSheetPresentation(
            preset: .custom([.height(contentFittedDetentHeight), .large])
        )
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("queued-messages-sheet")
        .alert(clearAllConfirmTitle, isPresented: $isShowingClearAllConfirm) {
            Button(lang.t("Cancel", "取消"), role: .cancel) {}
                .accessibilityIdentifier("btn-queued-clear-all-cancel")
            Button(lang.t("Clear", "清空"), role: .destructive) {
                AntigravityHaptics.lightImpact()
                let ids = items.map(\.id)
                withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                    for id in ids {
                        store.removeQueuedMessage(id: id)
                    }
                }
                onDismiss?()
            }
            .accessibilityIdentifier("btn-queued-clear-all-confirm")
        }
        .onChange(of: items.isEmpty) { _, isEmpty in
            if isEmpty {
                isShowingClearAllConfirm = false
                onDismiss?()
            }
        }
    }

    private func handleMove(fromOffsets source: IndexSet, toOffset destination: Int) {
        AntigravityHaptics.selection()
        liftedItemId = nil
        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
            store.moveQueuedMessages(cascadeId: cascadeId, fromOffsets: source, toOffset: destination)
        }
    }

    private func moveItem(from sourceIndex: Int, to destinationIndex: Int) {
        guard sourceIndex != destinationIndex,
              items.indices.contains(sourceIndex),
              items.indices.contains(destinationIndex) else {
            return
        }
        AntigravityHaptics.selection()
        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
            store.moveQueuedMessage(cascadeId: cascadeId, from: sourceIndex, to: destinationIndex)
        }
    }

    private func previewText(for item: QueuedMessageItem) -> String {
        let trimmed = item.text.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty { return trimmed }
        let labels = item.attachments.map(\.label).filter { !$0.isEmpty }
        if !labels.isEmpty { return labels.joined(separator: ", ") }
        let count = item.attachments.count
        return count == 1
            ? lang.t("1 attachment", "1 个附件")
            : lang.t("\(count) attachments", "\(count) 个附件")
    }

    private func fileCountLabel(for count: Int) -> String {
        count == 1
            ? lang.t("1 file", "1 个文件")
            : lang.t("\(count) files", "\(count) 个文件")
    }

    private func relativeQueuedLabel(for createdAt: Date, now: Date = Date()) -> String {
        let elapsedSeconds = max(0, Int(now.timeIntervalSince(createdAt)))
        if elapsedSeconds < 60 {
            return lang.t("Queued just now", "刚刚排队")
        }
        let minutes = elapsedSeconds / 60
        if minutes < 60 {
            return lang.t("Queued \(minutes)m ago", "\(minutes) 分钟前排队")
        }
        let hours = minutes / 60
        if hours < 24 {
            return lang.t("Queued \(hours)h ago", "\(hours) 小时前排队")
        }
        let days = hours / 24
        return lang.t("Queued \(days)d ago", "\(days) 天前排队")
    }

    private func subtitleText(for item: QueuedMessageItem, index: Int) -> String {
        let attachmentCount = item.attachments.count
        if index == 0 {
            if attachmentCount > 0 {
                return lang.t("Next · \(fileCountLabel(for: attachmentCount))", "下一条 · \(fileCountLabel(for: attachmentCount))")
            }
            return lang.t("Next", "下一条")
        }
        let ago = relativeQueuedLabel(for: item.createdAt)
        if attachmentCount > 0 {
            return "\(ago) · \(fileCountLabel(for: attachmentCount))"
        }
        return ago
    }

    @ViewBuilder
    private func queuedMessageRow(item: QueuedMessageItem, index: Int, totalCount: Int) -> some View {
        let isFirst = (index == 0)
        let isLifted = (liftedItemId == item.id)
        let preview = previewText(for: item)
        let subtitle = subtitleText(for: item, index: index)

        HStack(spacing: 0) {
            // 34pt leading slot with centered circular index badge (amber for #1)
            ZStack {
                Circle()
                    .fill(
                        isFirst
                            ? PocketIonAccentSlot.amber.swatchColor.opacity(colorScheme == .dark ? 0.20 : 0.14)
                            : AntigravityTheme.inkReading.opacity(colorScheme == .dark ? 0.08 : 0.06)
                    )
                    .frame(width: 26, height: 26)

                Text("\(index + 1)")
                    .pocketIonFont(.caption1Bold, maxPointSize: 14)
                    .monospacedDigit()
                    .foregroundStyle(
                        isFirst
                            ? PocketIonAccentSlot.amber.textColor
                            : AntigravityTheme.inkSecondary
                    )
            }
            .frame(width: PocketIonSpacing.rowLeadSlotWidth)
            .accessibilityHidden(true)

            Spacer().frame(width: PocketIonSpacing.rowLeadToTextGap)

            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                Text(preview)
                    .pocketIonFont(.calloutSemibold, maxPointSize: 18)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(2)
                    .truncationMode(.tail)
                    .multilineTextAlignment(.leading)

                Text(subtitle)
                    .pocketIonFont(.footnote, maxPointSize: 15)
                    .foregroundStyle(
                        isFirst
                            ? PocketIonAccentSlot.amber.textColor
                            : AntigravityTheme.inkSecondary
                    )
                    .lineLimit(1)
                    .accessibilityIdentifier("sheet-queued-subtitle-\(item.id)")
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            HStack(spacing: PocketIonSpacing.s10) {
                if isFirst {
                    PocketIonSheetNestedPillButton(
                        isStreaming ? lang.t("Steer", "引导") : lang.t("Send", "发送"),
                        leadingSystemImage: isStreaming ? "bolt.fill" : "arrow.up",
                        leadingIconColor: isStreaming ? PocketIonAccentSlot.amber.glyphColor : AntigravityTheme.inkReading,
                        foregroundColor: AntigravityTheme.inkReading,
                        height: 34,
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

                Image(systemName: "line.3.horizontal")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .frame(width: 22, height: 34)
                    .accessibilityHidden(true)
                    .accessibilityIdentifier("queued-drag-handle-\(item.id)")
            }
            .padding(.leading, PocketIonSpacing.s10)
        }
        .padding(.leading, PocketIonSpacing.rowLeadingInset)
        .padding(.trailing, PocketIonSpacing.s12)
        .padding(.vertical, PocketIonSpacing.s10)
        .frame(minHeight: PocketIonSpacing.listRowHeightSubtitle)
        .contentShape(Rectangle())
        .scaleEffect(isLifted && !reduceMotion ? 1.03 : 1.0)
        .shadow(
            color: isLifted ? Color.black.opacity(colorScheme == .dark ? 0.36 : 0.16) : .clear,
            radius: isLifted ? 12 : 0,
            x: 0,
            y: isLifted ? 6 : 0
        )
        .animation(AntigravityMotion.disclosure(reduceMotion: reduceMotion), value: isLifted)
        .contentShape(.dragPreview, RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
        .onTapGesture {
            liftedItemId = nil
            AntigravityHaptics.selection()
            onEditItem?(item.id)
        }
        .simultaneousGesture(
            LongPressGesture(minimumDuration: 0.28)
                .onEnded { _ in
                    guard totalCount > 1 else { return }
                    AntigravityHaptics.selection()
                    liftedItemId = item.id
                    let capturedId = item.id
                    Task { @MainActor in
                        try? await Task.sleep(for: .milliseconds(900))
                        if liftedItemId == capturedId {
                            liftedItemId = nil
                        }
                    }
                }
        )
        .onGeometryChange(for: CGFloat.self) { proxy in
            proxy.size.height
        } action: { newHeight in
            guard newHeight > 0, liftedItemId == nil else { return }
            let rounded = newHeight.rounded(.up)
            if abs(rounded - (measuredRowHeights[item.id] ?? 0)) >= 2 {
                measuredRowHeights[item.id] = rounded
            }
        }
        .listRowInsets(EdgeInsets(top: 0, leading: 0, bottom: 0, trailing: 0))
        .listRowBackground(
            RoundedRectangle(cornerRadius: isLifted ? PocketIonRadii.card : 0, style: .continuous)
                .fill(isLifted ? liftedRowFill : restingRowFill)
        )
        .listRowSeparatorTint(AntigravityTheme.subtleDivider)
        .alignmentGuide(.listRowSeparatorLeading) { _ in
            PocketIonSpacing.rowDividerInset
        }
        .swipeActions(edge: .trailing, allowsFullSwipe: true) {
            Button(role: .destructive) {
                AntigravityHaptics.lightImpact()
                withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                    store.removeQueuedMessage(id: item.id)
                }
            } label: {
                Label(lang.t("Delete", "删除"), systemImage: "trash")
            }
            .accessibilityIdentifier("btn-sheet-swipe-delete-\(item.id)")
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel(
            lang.t(
                "Queued message \(index + 1) of \(totalCount). \(preview). \(subtitle).",
                "第 \(index + 1) 条排队消息，共 \(totalCount) 条。\(preview)。\(subtitle)。"
            )
        )
        .accessibilityHint(
            lang.t(
                "Tap to edit in composer, hold to reorder, or swipe left to delete.",
                "点按回填到输入框编辑，长按拖动排序，左滑删除。"
            )
        )
        .modifier(
            QueuedRowReorderAccessibilityModifier(
                canMoveUp: index > 0,
                canMoveDown: index + 1 < totalCount,
                moveUpLabel: lang.t("Move up", "上移"),
                moveDownLabel: lang.t("Move down", "下移"),
                onMoveUp: { moveItem(from: index, to: index - 1) },
                onMoveDown: { moveItem(from: index, to: index + 1) }
            )
        )
        .accessibilityIdentifier("sheet-queued-row-\(item.id)")
    }
}

private struct QueuedRowReorderAccessibilityModifier: ViewModifier {
    var canMoveUp: Bool
    var canMoveDown: Bool
    var moveUpLabel: String
    var moveDownLabel: String
    var onMoveUp: () -> Void
    var onMoveDown: () -> Void

    @ViewBuilder
    func body(content: Content) -> some View {
        let withUp = Group {
            if canMoveUp {
                content.accessibilityAction(named: Text(moveUpLabel), onMoveUp)
            } else {
                content
            }
        }
        if canMoveDown {
            withUp.accessibilityAction(named: Text(moveDownLabel), onMoveDown)
        } else {
            withUp
        }
    }
}
