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

// MARK: - 1. Loading Card & Code Skeleton Rows (Board 109 & Board 154 — Zero GeometryReader)

/// Board 109 **LOADING** card: solid card (`PocketIonRadii.card`) with brand open-ring spinner and shimmering
/// file-card placeholder rows (Board 154, zero `GeometryReader`). It shows no word; VoiceOver says one.
struct DiffLoadingCard: View {
    let lang: AppLanguage
    var rowCount: Int = 3

    private static let titleWidths: [CGFloat] = [184, 148, 168]
    private static let subtitleWidths: [CGFloat] = [118, 86, 102]

    var body: some View {
        PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
            HStack(spacing: PocketIonSpacing.s8) {
                PocketIonRingSpinner(
                    isLoading: true,
                    size: 13,
                    respectsShowDelay: false
                )
                Spacer(minLength: 0)
            }
            .padding(.top, PocketIonSpacing.s10)
            .padding(.horizontal, PocketIonSpacing.s14)
            .padding(.bottom, PocketIonSpacing.s4)

            ForEach(0..<max(1, rowCount), id: \.self) { idx in
                PocketIonSkeletonRow(
                    showsSubtitle: true,
                    titleWidth: Self.titleWidths[idx % Self.titleWidths.count],
                    subtitleWidth: Self.subtitleWidths[idx % Self.subtitleWidths.count]
                )
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(PocketIonWords.loading(lang.t("changed files", "变更文件"), lang))
        .accessibilityIdentifier("diff-loading-skeleton")
    }
}

/// Zero-`GeometryReader` shimmering code-row placeholders for inline file diff loading
/// (`SingleFileDiffSheetView` & expanded per-file loading in `TurnDiffReviewViewController`).
struct DiffSkeletonRows: View {
    var rowCount: Int = 12
    var seed: Int = 0

    private static let lineWidths: [CGFloat] = [210, 128, 250, 184, 268, 152, 232, 114, 258, 196, 166, 240]

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(0..<rowCount, id: \.self) { idx in
                HStack(spacing: PocketIonSpacing.s12) {
                    PocketIonSkeletonBar(width: 18, height: 9, cornerRadius: 4.5)
                    PocketIonSkeletonBar(
                        width: Self.lineWidths[(idx + seed) % Self.lineWidths.count],
                        height: 9,
                        cornerRadius: 4.5
                    )
                    Spacer(minLength: 0)
                }
                .frame(height: 24)
                .padding(.leading, PocketIonSpacing.s16)
                .padding(.trailing, PocketIonSpacing.s14)
            }
        }
        .accessibilityHidden(true)
    }
}

/// The lines of one file are on their way: bars where they will be, and a word only for VoiceOver.
struct DiffLinesLoadingRows: View {
    let lang: AppLanguage

    var body: some View {
        VStack(spacing: 0) {
            DiffSkeletonRows(rowCount: 4, seed: 2)
        }
        .padding(.vertical, PocketIonSpacing.s4)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(PocketIonWords.loading(lang.t("the changes of this file", "此文件的变更"), lang))
        .accessibilityIdentifier("diff-file-lines-loading")
    }
}

// MARK: - 2. Syncing Card (Board 109 — SYNCING)

/// Solid card shown while fresher changes sync behind visible content (`PocketIonRingSpinner`).
struct DiffSyncStrip: View {
    let computerName: String?
    let lang: AppLanguage

    var body: some View {
        PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
            HStack(spacing: PocketIonSpacing.s10) {
                PocketIonRingSpinner(
                    isLoading: true,
                    size: 14,
                    respectsShowDelay: false
                )
                Text(PocketIonComputerWords.fill(
                    lang.t("Syncing changes from {name}", "正在从 {name} 同步变更"),
                    computerName,
                    lang
                ))
                    .pocketIonFont(.footnote, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, PocketIonSpacing.s14)
            .padding(.vertical, PocketIonSpacing.s12)
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("diff-sync-strip")
    }
}

// MARK: - 3. Failure State Card (Board 109 — ERROR 401/403 & OTHER)

/// Solid failure state card with Coral `34×28pt` capsule badge (`lock.fill` for 401/403)
/// and monochrome `.prominent` Retry CTA with refresh glyph.
struct DiffLoadFailureView: View {
    let failure: DiffLoadFailure
    let computerName: String?
    let lang: AppLanguage
    var title: String? = nil
    let onRetry: () -> Void

    var body: some View {
        VStack(spacing: PocketIonSpacing.s10) {
            PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
                VStack(spacing: PocketIonSpacing.s8) {
                    AntigravityIconBadge(
                        systemName: failure.kind == .auth ? "lock.fill" : "exclamationmark.triangle.fill",
                        slot: .coral
                    )

                    Text(title ?? Self.defaultTitle(for: failure, computerName: computerName, lang: lang))
                        .pocketIonFont(.calloutSemibold, maxPointSize: 20)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .multilineTextAlignment(.center)

                    Text(Self.message(for: failure, computerName: computerName, lang: lang))
                        .pocketIonFont(.footnote, maxPointSize: 16)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .multilineTextAlignment(.center)
                        .lineLimit(4)

                    if failure.kind == .auth, !failure.detail.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        Text(failure.detail)
                            .pocketIonFont(.monoSmall, maxPointSize: 14)
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .multilineTextAlignment(.center)
                            .lineLimit(2)
                    }

                    if failure.kind != .unsupported {
                        PocketIonCapsuleButton(
                            PocketIonWords.retry(lang),
                            systemImage: "arrow.clockwise",
                            role: .prominent,
                            size: .regular,
                            accessibilityIdentifier: "btn-diff-retry",
                            action: onRetry
                        )
                        .padding(.top, PocketIonSpacing.s4)
                    }
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 18)
                .padding(.horizontal, PocketIonSpacing.s16)
            }
        }
        .padding(.horizontal, PocketIonSpacing.s12)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .padding(.top, PocketIonSpacing.s16)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("diff-load-failed")
    }

    static func defaultTitle(for failure: DiffLoadFailure, computerName: String?, lang: AppLanguage) -> String {
        switch failure.kind {
        case .auth where !needsGoogleSignIn(failure):
            return PocketIonComputerWords.refusedAccess(computerName, lang)
        case .unsupported:
            return PocketIonComputerWords.fill(
                lang.t("{name} can’t load changes", "{name} 无法加载变更"),
                computerName,
                lang
            )
        case .auth, .other:
            return PocketIonWords.couldnt(lang.t("load changes", "加载变更"), lang)
        }
    }

    /// The Google sign-in has run out, so no computer was asked and none refused anything.
    static func needsGoogleSignIn(_ failure: DiffLoadFailure) -> Bool {
        failure.kind == .auth && failure.listFailure?.isHostRefusal == false
    }

    static func message(for failure: DiffLoadFailure, computerName: String?, lang: AppLanguage) -> String {
        switch failure.kind {
        case .auth:
            return needsGoogleSignIn(failure)
                ? PocketIonWords.googleSignInExpired(lang)
                : PocketIonComputerWords.signInAgain(computerName, lang)
        case .unsupported, .other:
            return failure.detail
        }
    }
}

// MARK: - 4. Stale Refresh Failed & Fallback Banners (Board 109 — STALE & FALLBACK)

/// Card banner shown above still-visible diff content:
/// - `.unsupported` renders Board 109's **neutral FALLBACK** card (`info.circle.fill`, no amber tint).
/// - `.auth` / `.other` renders Board 109's **STALE · REFRESH FAILED** amber-washed card with compact Retry pill.
struct DiffRefreshFailedBanner: View {
    let failure: DiffLoadFailure
    let computerName: String?
    let lang: AppLanguage
    let onRetry: () -> Void

    private var text: String {
        switch failure.kind {
        case .auth where DiffLoadFailureView.needsGoogleSignIn(failure):
            return "\(PocketIonWords.couldntRefresh(lang)) · \(PocketIonWords.googleSignInExpired(lang))"
        case .auth:
            return PocketIonComputerWords.fill(
                lang.t(
                    "{name} refused access · these may not be the latest changes",
                    "{name} 拒绝了访问，当前显示的可能不是最新变更"
                ),
                computerName,
                lang
            )
        case .unsupported:
            return lang.t(
                "Full diff unavailable · showing edits recorded in this conversation",
                "无法显示完整对比，以下是对话中记录的编辑"
            )
        case .other:
            return lang.t(
                "Couldn’t refresh · these may not be the latest changes",
                "无法刷新，当前显示的可能不是最新变更"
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
                            .fixedSize(horizontal: false, vertical: true)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .padding(.horizontal, PocketIonSpacing.s14)
                    .padding(.vertical, PocketIonSpacing.s12)
                }
            } else {
                PocketIonGroupedCard(cornerRadius: PocketIonRadii.card) {
                    HStack(spacing: PocketIonSpacing.s10) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                            .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                            .accessibilityHidden(true)

                        Text(text)
                            .pocketIonFont(.footnote, maxPointSize: 16)
                            .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                            .fixedSize(horizontal: false, vertical: true)
                            .frame(maxWidth: .infinity, alignment: .leading)

                        PocketIonCapsuleButton(
                            PocketIonWords.retry(lang),
                            role: .secondary,
                            size: .compact,
                            accessibilityIdentifier: "btn-diff-banner-retry",
                            action: onRetry
                        )
                    }
                    .padding(.leading, PocketIonSpacing.s14)
                    .padding(.trailing, PocketIonSpacing.s10)
                    .padding(.vertical, PocketIonSpacing.s10)
                    .background(PocketIonAccentSlot.amber.swatchColor.opacity(0.10))
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("diff-refresh-failed-banner")
    }
}

// MARK: - 5. Empty State Card (Board 109 — EMPTY)

/// Board 109 **EMPTY** state card (`34×28pt` neutral doc capsule badge inside a solid card).
struct DiffEmptyStateCard: View {
    let lang: AppLanguage

    var body: some View {
        VStack(spacing: 0) {
            PocketIonStateCard(
                systemImage: "doc.text.fill",
                slot: .neutral,
                title: lang.t("No changed files yet", "暂无变更文件"),
                message: lang.t(
                    "Edits show up here as the agent makes them.",
                    "Agent 修改文件后会显示在这里。"
                )
            )
            .padding(.horizontal, PocketIonSpacing.s12)
            .padding(.top, PocketIonSpacing.s16)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .accessibilityIdentifier("diff-empty-state")
    }
}

// MARK: - 6. Hunk Gap & Hunk Header Rows (Board 107, 108 & 157)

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
                PocketIonRingSpinner(isLoading: true, size: 12, respectsShowDelay: false)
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

// MARK: - 7. Unified Diff Code Line Row (Board 107 & Board 108)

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
