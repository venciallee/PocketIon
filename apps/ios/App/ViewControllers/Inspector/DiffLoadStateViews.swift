import SwiftUI
import AntigravityData

// Loading, refresh, fallback, failure, empty states, and shared v2 diff primitives used by
// `TurnDiffReviewViewController`, `SingleFileDiffSheetView`, and `ConversationOverviewSheetView`
// (Boards 103, 104, 107, 108, 109, 154, 157).
// Android parity: `ui/review/DiffLoadStates.kt`.

// MARK: - Proportional Diff Ratio Bar (Boards 103, 104 & 107 — Zero GeometryReader)

/// Proportional emerald/coral 4pt diff ratio bar (`gap: 2pt, r: 2pt`) rendered with a custom `Layout`
/// so it never uses `GeometryReader` inside resizable sheets or scrolling lists.
struct PocketIonDiffRatioBar: View {
    let additions: Int
    let deletions: Int

    private var safeAdd: Int { max(0, additions) }
    private var safeDel: Int { max(0, deletions) }
    private var total: Int { safeAdd + safeDel }

    var body: some View {
        if total > 0 {
            DiffRatioBarLayout(
                firstFraction: Double(safeAdd) / Double(total),
                gap: safeAdd > 0 && safeDel > 0 ? PocketIonSpacing.s2 : 0
            ) {
                RoundedRectangle(cornerRadius: 2, style: .continuous)
                    .fill(PocketIonAccentSlot.emerald.swatchColor)
                RoundedRectangle(cornerRadius: 2, style: .continuous)
                    .fill(PocketIonAccentSlot.coral.swatchColor)
            }
            .frame(height: 4)
            .clipShape(RoundedRectangle(cornerRadius: 2, style: .continuous))
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\(safeAdd) added, \(safeDel) removed")
        }
    }
}

private struct DiffRatioBarLayout: Layout {
    let firstFraction: Double
    let gap: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        CGSize(width: proposal.width ?? 0, height: proposal.height ?? 4)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard subviews.count == 2 else { return }
        let clamped = min(max(firstFraction, 0), 1)
        let usable = max(0, bounds.width - gap)
        let firstWidth: CGFloat
        let secondWidth: CGFloat
        if clamped <= 0 {
            firstWidth = 0
            secondWidth = bounds.width
        } else if clamped >= 1 {
            firstWidth = bounds.width
            secondWidth = 0
        } else {
            let minSegment = min(4, usable * 0.25)
            firstWidth = max(minSegment, min(usable - minSegment, usable * CGFloat(clamped)))
            secondWidth = max(0, usable - firstWidth)
        }

        subviews[0].place(
            at: CGPoint(x: bounds.minX, y: bounds.minY),
            proposal: ProposedViewSize(width: firstWidth, height: bounds.height)
        )
        let secondX = bounds.minX + firstWidth + (firstWidth > 0 && secondWidth > 0 ? gap : 0)
        subviews[1].place(
            at: CGPoint(x: secondX, y: bounds.minY),
            proposal: ProposedViewSize(width: secondWidth, height: bounds.height)
        )
    }
}

// MARK: - 1. Grey rows of code

/// Grey bars where the lines of one file will be (`SingleFileDiffSheetView`, and an open file in
/// `TurnDiffReviewViewController`). The whole list of files waits with `PocketIonSkeletonListCard`.
struct DiffSkeletonRows: View {
    @ScaledMetric(relativeTo: .footnote) private var textScale: CGFloat = 1

    var body: some View {
        let height = PocketIonSpec.Bars.line * max(1, textScale)
        VStack(alignment: .leading, spacing: 0) {
            ForEach(0..<PocketIonSpec.Limit.skeletonRows, id: \.self) { index in
                HStack(spacing: PocketIonSpacing.s12) {
                    PocketIonSkeletonBar(width: 18, height: height)
                    WidthShareLayout(share: PocketIonSpec.Bars.oneWidths[index % PocketIonSpec.Bars.oneWidths.count]) {
                        PocketIonSkeletonBar(height: height)
                    }
                }
                .frame(minHeight: 24 * max(1, textScale))
                .padding(.leading, PocketIonSpacing.s16)
                .padding(.trailing, PocketIonSpacing.s14)
            }
        }
        .accessibilityHidden(true)
    }
}

/// Grey bars while the lines of one open file are fetched. The lines are rows of their own and wait for `isShowing`.
struct DiffLinesLoadingRows: View {
    let isLoading: Bool
    let computer: String
    let lang: AppLanguage
    @Binding var isShowing: Bool
    let onRetry: () -> Void

    var body: some View {
        PocketIonLoadingContent(
            isLoading: isLoading,
            says: PocketIonWords.connectingTo(computer, lang),
            wayOut: (PocketIonWords.retry(lang), onRetry),
            isShowing: $isShowing
        ) {
            DiffSkeletonRows()
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(PocketIonWords.loading(lang.t("line changes", "逐行变更"), lang))
                .accessibilityAddTraits(.updatesFrequently)
                .accessibilityIdentifier("diff-file-lines-loading")
        } content: {
            EmptyView()
        }
        .padding(.vertical, PocketIonSpacing.s8)
    }
}

// MARK: - 2. Syncing Card (Board 109 — SYNCING)

/// Solid card shown while fresher changes sync behind visible content (`PocketIonRingSpinner`).
struct DiffSyncStrip: View {
    let computer: String
    let lang: AppLanguage

    var body: some View {
        PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
            HStack(spacing: PocketIonSpacing.s10) {
                PocketIonRingSpinner(size: PocketIonSpec.Ring.inline)
                Text(lang.t("Syncing changes from \(computer)", "正在从 \(computer) 同步变更"))
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(2)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, PocketIonSpacing.s14)
            .padding(.vertical, PocketIonSpacing.s12)
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("diff-sync-strip")
    }
}

// MARK: - 3. They could not be loaded

/// Why the changes are not here. A host that can't do it at all gets no Retry: it would fail the same way again.
struct DiffLoadFailureView: View {
    let store: AntigravitySessionStore
    /// `nil`: the computer can't be reached.
    let failure: DiffLoadFailure?
    let computer: String
    let lang: AppLanguage
    /// “load this file’s changes”
    var what: String? = nil
    var place: PocketIonStateCardPlace = .page
    var isWorking: Bool = false
    let onRetry: () -> Void

    var body: some View {
        Group {
            if let failure, failure.kind == .unsupported {
                PocketIonStateCard(
                    systemImage: "exclamationmark.triangle.fill",
                    slot: .neutral,
                    title: lang.t("This computer can’t load changes", "这台电脑不支持加载变更"),
                    message: failure.detail,
                    place: place
                )
            } else {
                LoadFailedCard(
                    store: store,
                    content: content,
                    computer: computer,
                    what: what ?? lang.t("load changes", "加载变更"),
                    failure: failure?.listFailure,
                    place: place,
                    isWorking: isWorking,
                    retryIdentifier: "btn-diff-retry",
                    onRetry: onRetry
                )
            }
        }
        .accessibilityIdentifier("diff-load-failed")
    }

    private var content: PageContent {
        guard let failure else { return .offline }
        return failure.isRefusal ? .refused : .failed
    }
}

// MARK: - 4. Stale Refresh Failed & Fallback Banners (Board 109 — STALE & FALLBACK)

/// Card banner shown above still-visible diff content:
/// - `.unsupported` renders Board 109's **neutral FALLBACK** card (`info.circle.fill`, no amber tint).
/// - `.auth` / `.other` renders Board 109's **STALE · REFRESH FAILED** amber-washed card with compact Retry pill.
struct DiffRefreshFailedBanner: View {
    let failure: DiffLoadFailure
    let computer: String
    let lang: AppLanguage
    var isWorking = false
    let onRetry: () -> Void

    private var text: String {
        switch failure.kind {
        case .auth where !failure.isRefusal:
            return PocketIonWords.googleSignInExpired(lang)
        case .auth:
            let refused = PocketIonWords.refusedAccess(computer, lang)
            return lang.t(
                "\(refused) · these may not be the latest changes",
                "\(refused)，当前显示的可能不是最新变更"
            )
        case .unsupported:
            return lang.t(
                "Full diff unavailable · showing edits recorded in this conversation",
                "这台电脑不支持完整对比，以下是对话中记录的编辑"
            )
        case .other:
            return lang.t(
                "Couldn’t refresh · these may not be the latest changes",
                "未能刷新，当前显示的可能不是最新变更"
            )
        }
    }

    var body: some View {
        Group {
            if failure.kind == .unsupported {
                PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
                    HStack(spacing: PocketIonSpacing.s10) {
                        Image(systemName: "info.circle.fill")
                            .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .accessibilityHidden(true)

                        Text(text)
                            .pocketIonFont(.footnote, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkLabel)
                            .lineLimit(3)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .padding(.vertical, PocketIonSpacing.s12)
                }
            } else {
                LoadFailedLine(
                    text: text,
                    isWorking: isWorking,
                    retryIdentifier: "btn-diff-banner-retry",
                    onRetry: onRetry
                )
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("diff-refresh-failed-banner")
    }
}

// MARK: - 5. Hunk Gap & Hunk Header Rows (Board 107, 108 & 157)

/// Separator between hunks:
/// - When `hiddenLineCount > 0`, renders Board 107's centered `⌄ N unchanged lines` row (expandable when `onExpand != nil`).
/// - Also renders Board 107/108's italic monospace `@@ ... @@` hunk header line.
struct DiffHunkGapRow: View {
    let header: String
    let hiddenLineCount: Int?
    let lang: AppLanguage
    var showsRawHunkHeader: Bool = true
    var isExpanding: Bool = false
    var onExpand: (() -> Void)? = nil

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let count = hiddenLineCount, count > 0 {
                unchangedGapControl(count: count)
            }

            if showsRawHunkHeader, !header.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                HStack(alignment: .firstTextBaseline, spacing: 0) {
                    Spacer()
                        .frame(width: 60)
                    Text(header)
                        .font(.system(size: 12, design: .monospaced).italic())
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                    Spacer(minLength: 0)
                }
                .padding(.trailing, PocketIonSpacing.s12)
                .frame(minHeight: 24)
                .background(AntigravityTheme.surfaceCode)
            }
        }
    }

    @ViewBuilder
    private func unchangedGapControl(count: Int) -> some View {
        let labelText = count == 1
            ? lang.t("1 unchanged line", "1 行未改动")
            : lang.t("\(count) unchanged lines", "\(count) 行未改动")

        let rowLabel = HStack(spacing: PocketIonSpacing.s6) {
            if isExpanding {
                PocketIonRingSpinner(size: PocketIonSpec.Ring.inline)
            } else {
                Image(systemName: "chevron.down")
                    .font(.system(size: 11, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            Text(labelText)
                .pocketIonFont(.caption1, maxPointSize: 15)
                .foregroundStyle(AntigravityTheme.inkSecondary)
        }
        .frame(maxWidth: .infinity)
        .frame(height: 30)
        .background(AntigravityTheme.surfaceCode)

        if let onExpand {
            Button {
                AntigravityHaptics.selection()
                onExpand()
            } label: {
                rowLabel
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(isExpanding)
            .accessibilityLabel(labelText)
            .accessibilityIdentifier("diff-hunk-gap")
        } else {
            rowLabel
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("diff-hunk-gap")
        }
    }
}

// MARK: - 6. Unified Diff Code Line Row (Board 107 & Board 108)

/// Pixel-exact unified diff row (`minHeight: 24pt`, `2pt` leading emerald/coral bar,
/// `36pt` right-aligned line number, `14pt` `+`/`−` sign, `13pt` monospaced code).
struct DiffUnifiedCodeLineRow: View {
    enum LineTone {
        case context
        case addition
        case deletion
    }

    @Environment(\.colorScheme) private var colorScheme

    let lineNumberLabel: String
    let tone: LineTone
    let code: AttributedString

    private var rowBackground: Color {
        switch tone {
        case .addition:
            return PocketIonAccentSlot.emerald.swatchColor.opacity(colorScheme == .dark ? 0.09 : 0.10)
        case .deletion:
            return PocketIonAccentSlot.coral.swatchColor.opacity(colorScheme == .dark ? 0.10 : 0.10)
        case .context:
            return Color.clear
        }
    }

    private var leadingAccentColor: Color {
        switch tone {
        case .addition:
            return PocketIonAccentSlot.emerald.swatchColor
        case .deletion:
            return PocketIonAccentSlot.coral.swatchColor
        case .context:
            return Color.clear
        }
    }

    private var signSymbol: String {
        switch tone {
        case .addition: return "+"
        case .deletion: return "−"
        case .context: return ""
        }
    }

    private var signColor: Color {
        switch tone {
        case .addition: return PocketIonAccentSlot.emerald.textColor
        case .deletion: return PocketIonAccentSlot.coral.textColor
        case .context: return Color.clear
        }
    }

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 0) {
            Text(lineNumberLabel)
                .font(.system(size: 11, design: .monospaced))
                .foregroundStyle(AntigravityTheme.inkMuted.opacity(0.7))
                .frame(width: 36, alignment: .trailing)
                .padding(.trailing, PocketIonSpacing.s10)

            Text(signSymbol)
                .font(.system(size: 13, design: .monospaced))
                .foregroundStyle(signColor)
                .frame(width: 14, alignment: .leading)

            Text(code)
                .font(.system(size: 13, design: .monospaced))
                .foregroundStyle(AntigravityTheme.inkLabel)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.trailing, PocketIonSpacing.s12)
        .padding(.vertical, 3)
        .frame(minHeight: 24)
        .background(rowBackground)
        .overlay(alignment: .leading) {
            Rectangle()
                .fill(leadingAccentColor)
                .frame(width: 2)
        }
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}
