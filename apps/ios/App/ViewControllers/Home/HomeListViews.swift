import SwiftUI
import AntigravityData

/// Measures of Home's lists (`v2-ds-margins`, `v2-ds-row-spec`): marks without a box stand in a slot of
/// 16 that starts at their own left edge, so titles start at 44 in the card.
enum HomeListMetrics {
    static let edge: CGFloat = PocketIonSpacing.s16
    static let markSlot: CGFloat = 16
    static let markGap: CGFloat = PocketIonSpacing.s12
    static let textLeading: CGFloat = edge + markSlot + markGap
    static let rowHeight: CGFloat = 56
    static let moreRowHeight: CGFloat = 48
    static let headHeight: CGFloat = 30
    static let headTop: CGFloat = PocketIonSpacing.s6
    static let headCountGap: CGFloat = 7
    static let blockGap: CGFloat = PocketIonSpacing.s8
    /// Gap in front of the chevron's visible edge.
    static let chevronGap: CGFloat = 17
}

// MARK: - Glyphs

/// `✓` and `✓✓` of the two buttons on the design's 24 grid. SF Symbols has no double check.
struct HomeCheckGlyph: Shape {
    var isDouble = false

    func path(in rect: CGRect) -> Path {
        let unit = min(rect.width, rect.height) / 24
        func point(_ x: CGFloat, _ y: CGFloat) -> CGPoint {
            CGPoint(x: rect.minX + x * unit, y: rect.minY + y * unit)
        }
        var path = Path()
        if isDouble {
            path.move(to: point(2, 12.5))
            path.addLine(to: point(6.5, 17))
            path.addLine(to: point(15.5, 7.5))
            path.move(to: point(12.2, 16.4))
            path.addLine(to: point(12.8, 17))
            path.addLine(to: point(22, 7.5))
        } else {
            path.move(to: point(5, 12.5))
            path.addLine(to: point(9.5, 17))
            path.addLine(to: point(19, 7.5))
        }
        return path
    }
}

private extension HomeCheckGlyph {
    @MainActor
    func stroked(side: CGFloat, weight: CGFloat) -> some View {
        stroke(style: StrokeStyle(lineWidth: side * weight / 24, lineCap: .round, lineJoin: .round))
            .frame(width: side, height: side)
    }
}

/// The check as a ring that fills with each answer.
private struct HomeAnswerRing: View {
    let fraction: CGFloat
    let side: CGFloat

    var body: some View {
        let style = StrokeStyle(lineWidth: side * 2.2 / 16, lineCap: .round)
        ZStack {
            Circle()
                .stroke(style: style)
                .opacity(0.25)
            Circle()
                .trim(from: 0, to: fraction)
                .stroke(style: style)
                .rotationEffect(.degrees(-90))
                .animation(.easeOut(duration: 0.2), value: fraction)
        }
        .frame(width: side * 12 / 16, height: side * 12 / 16)
        .frame(width: side, height: side)
    }
}

// MARK: - List head

/// `Needs you 2` and the list's one button. VoiceOver reads title and count as one heading.
struct HomeListHead<Action: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let title: String
    let count: Int
    let countColor: Color
    let accessibilityLabel: String
    let accessibilityIdentifier: String
    @ViewBuilder let action: Action

    var body: some View {
        HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
            HStack(alignment: .firstTextBaseline, spacing: HomeListMetrics.headCountGap) {
                Text(title)
                    .tracking(-0.17)
                    .foregroundStyle(AntigravityTheme.inkReading)
                Text(verbatim: "\(count)")
                    .monospacedDigit()
                    .foregroundStyle(countColor)
                    .contentTransition(.opacity)
                    .animation(HomeListMotion.change(reduceMotion: reduceMotion), value: count)
            }
            .pocketIonFont(.headline, maxPointSize: 22)
            .lineLimit(1)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(accessibilityLabel)
            .accessibilityAddTraits([.isHeader, .isStaticText])
            .accessibilityIdentifier(accessibilityIdentifier)

            Spacer(minLength: PocketIonSpacing.s8)

            action
        }
        .frame(minHeight: HomeListMetrics.headHeight)
        .padding(.top, HomeListMetrics.headTop)
    }
}

// MARK: - The two buttons

/// Capsule of a list button: solid ink for Approve, tonal for Mark all read.
private struct HomeListCapsule<Icon: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let text: String
    let isSolid: Bool
    let isWide: Bool
    @ViewBuilder let icon: Icon

    var body: some View {
        HStack(spacing: PocketIonSpacing.s6) {
            icon
            Text(text)
                .monospacedDigit()
                .pocketIonFont(isWide ? .calloutSemibold : .chrome, maxPointSize: isWide ? 20 : 17)
                .lineLimit(1)
                .fixedSize()
                .contentTransition(.opacity)
        }
        .foregroundStyle(isSolid ? AntigravityTheme.inkOnPrimaryCTA : AntigravityTheme.inkReading)
        .padding(.leading, 11)
        .padding(.trailing, 13)
        .frame(maxWidth: isWide ? .infinity : nil)
        .frame(height: isWide ? PocketIonMetrics.minTouchTargetPt : 32)
        .background(isSolid ? AntigravityTheme.inkReading : AntigravityTheme.surfaceTonalCapsule, in: Capsule())
        // 32 high to the eye, 44 to the finger.
        .padding(.vertical, isWide ? 0 : PocketIonSpacing.s6)
        .contentShape(Rectangle())
        .animation(HomeListMotion.change(reduceMotion: reduceMotion), value: text)
    }
}

private extension View {
    /// Gives back the room the larger touch area of a 32 pt capsule takes.
    func homeListButtonOutset(isWide: Bool) -> some View {
        padding(.vertical, isWide ? 0 : -PocketIonSpacing.s6)
    }
}

/// `Approve all` → `1 of 4` with a ring that fills → `Approved`.
struct HomeApproveButton: View {
    let progress: HomeApproveProgress
    /// Home shows a batch right now. A button that leaves keeps its last word.
    let isBatchOnScreen: Bool
    let idleLabel: String
    let isEnabled: Bool
    var isWide = false
    let language: AppLanguage
    let accessibilityIdentifier: String
    let action: () -> Void

    var body: some View {
        let phase = isBatchOnScreen ? progress.phase : nil
        Button {
            AntigravityHaptics.lightImpact()
            action()
        } label: {
            HomeListCapsule(text: label(for: phase), isSolid: true, isWide: isWide) {
                if phase == .busy {
                    HomeAnswerRing(
                        fraction: progress.total > 0 ? CGFloat(progress.done) / CGFloat(progress.total) : 0,
                        side: isWide ? 17 : 15
                    )
                    .transition(.opacity)
                } else {
                    HomeCheckGlyph()
                        .stroked(side: isWide ? 16 : 14, weight: 2.6)
                        .transition(.opacity)
                }
            }
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96, pressedOpacity: 1))
        .disabled(phase != nil || !isEnabled)
        .opacity(phase != nil || isEnabled ? 1 : 0.42)
        .accessibilityIdentifier(accessibilityIdentifier)
        .homeListButtonOutset(isWide: isWide)
    }

    private func label(for phase: HomeApproveProgress.Phase?) -> String {
        switch phase {
        case nil: return idleLabel
        case .busy?: return HomeListActionLabel.busy(done: progress.done, of: progress.total, language: language)
        case .through?: return HomeListActionLabel.through(language: language)
        }
    }
}

/// `Mark all read` → `Read`.
struct HomeMarkReadButton: View {
    let isRead: Bool
    let language: AppLanguage
    let accessibilityIdentifier: String
    let action: () -> Void

    var body: some View {
        Button {
            AntigravityHaptics.lightImpact()
            action()
        } label: {
            HomeListCapsule(
                text: isRead
                    ? HomeListActionLabel.read(language: language)
                    : HomeListActionLabel.markAllRead(language: language),
                isSolid: false,
                isWide: false
            ) {
                HomeCheckGlyph(isDouble: true)
                    .stroked(side: 16, weight: 2.6)
            }
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.96, pressedOpacity: 1))
        .disabled(isRead)
        .accessibilityIdentifier(accessibilityIdentifier)
        .homeListButtonOutset(isWide: false)
    }
}

// MARK: - Marks

/// Dot of an unread or waiting list. Goes out after `Mark all read`, from the top.
struct HomeDotMark: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let color: Color
    var isOut = false
    var index = 0

    var body: some View {
        Circle()
            .fill(color)
            .frame(width: 8, height: 8)
            .scaleEffect(isOut && !reduceMotion ? 0 : 1)
            .opacity(isOut && reduceMotion ? 0 : 1)
            .animation(isOut ? HomeListMotion.dotOut(index: index, reduceMotion: reduceMotion) : nil, value: isOut)
            .accessibilityHidden(true)
    }
}

/// What waits (command, page, question) → ring while the ask is on its way → check when it went through.
struct HomeApprovalMark: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let symbolName: String
    let color: Color
    let approval: HomeApprovalRow?
    let isAnimated: Bool
    let spinnerIdentifier: String
    let launchOrder: Int?

    var body: some View {
        let mark = approval?.mark
        ZStack(alignment: .leading) {
            Image(systemName: symbolName)
                .font(.system(size: symbolName == "terminal.fill" ? 12.5 : 14, weight: .semibold))
                .foregroundStyle(color)
                .launchMark(color: color, order: launchOrder, kind: .icon)
                .opacity(mark == nil ? 1 : 0)
            if mark == .busy {
                AntigravityRunningArcIndicatorView(isAnimated: isAnimated, size: HomeListMetrics.markSlot)
                    .accessibilityIdentifier(spinnerIdentifier)
                    .transition(.opacity)
            }
            if mark == .through {
                HomeCheckGlyph()
                    .stroked(side: 17, weight: 2.8)
                    .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                    .transition(.opacity)
            }
        }
        .animation(HomeListMotion.change(reduceMotion: reduceMotion), value: mark)
    }
}

/// Dot of `N more waiting`: a ring while asks behind it are on their way, a check when all of them went through.
struct HomeHiddenApprovalsMark: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let approvals: [HomeApprovalRow]
    let isAnimated: Bool

    var body: some View {
        let isBusy = approvals.contains { $0.mark == .busy }
        let isThrough = !approvals.isEmpty && !isBusy
        ZStack(alignment: .leading) {
            HomeDotMark(color: PocketIonAccentSlot.amber.swatchColor)
                .opacity(approvals.isEmpty ? 1 : 0)
            if isBusy {
                AntigravityRunningArcIndicatorView(isAnimated: isAnimated, size: HomeListMetrics.markSlot)
                    .transition(.opacity)
            }
            if isThrough {
                HomeCheckGlyph()
                    .stroked(side: 17, weight: 2.8)
                    .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                    .transition(.opacity)
            }
        }
        .animation(HomeListMotion.change(reduceMotion: reduceMotion), value: isBusy)
        .animation(HomeListMotion.change(reduceMotion: reduceMotion), value: isThrough)
        .accessibilityHidden(true)
    }
}

// MARK: - Rows

/// The text of a waiting row: what it asks for, then `Approved`.
private struct HomeApprovalSubtitle: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let text: TimedText
    let color: Color
    let approval: HomeApprovalRow?
    let language: AppLanguage

    var body: some View {
        AtPageNow { page in
            let isThrough = approval?.mark == .through
            let through = HomeListActionLabel.through(language: language)
            let shown = isThrough ? through : text.string(at: page)
            Text(shown)
                .foregroundStyle(isThrough ? PocketIonAccentSlot.emerald.textColor : color)
                .contentTransition(.opacity)
                .animation(HomeListMotion.change(reduceMotion: reduceMotion), value: isThrough)
                .keepsTime(text.time(at: page), in: shown)
                .accessibilityLabel(isThrough ? through : text.string(at: page, .voice))
        }
    }
}

struct HomeChevron: View {
    var body: some View {
        Image(systemName: "chevron.right")
            .font(.system(size: 11, weight: .semibold))
            .foregroundStyle(AntigravityTheme.inkMuted)
            .flipsForRightToLeftLayoutDirection(true)
            .accessibilityHidden(true)
    }
}

/// Mark in its slot, title over subtitle. Both edges of the card keep 16.
struct HomeListRowText<Mark: View, Subtitle: View>: View {
    let title: String
    @ViewBuilder let mark: Mark
    @ViewBuilder let subtitle: Subtitle

    var body: some View {
        HStack(spacing: 0) {
            mark
                .frame(width: HomeListMetrics.markSlot, alignment: .leading)
                .padding(.trailing, HomeListMetrics.markGap)
            VStack(alignment: .leading, spacing: 1) {
                Text(title)
                    .pocketIonFont(.subheadSemibold, maxPointSize: 20)
                    .foregroundStyle(AntigravityTheme.inkReading)
                subtitle
                    .pocketIonFont(.footnote, maxPointSize: 17)
            }
            .lineLimit(1)
            .truncationMode(.tail)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.leading, HomeListMetrics.edge)
    }
}

/// A row of Unread, Running and the `N more …` rows.
struct HomeListRow<Mark: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let title: String
    var subtitle: TimedText?
    var subtitleColor: Color = AntigravityTheme.inkSecondary
    var time: RowTime?
    /// Words instead of a time.
    var note: String?
    var minHeight: CGFloat = HomeListMetrics.rowHeight
    var isChevronVisible = true
    @ViewBuilder let mark: Mark

    var body: some View {
        HStack(spacing: 0) {
            HomeListRowText(title: title) {
                mark
            } subtitle: {
                subtitle?.foregroundStyle(subtitleColor)
            }
            if let time {
                time
            } else if let note {
                Text(note)
                    .pocketIonFont(.caption1, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .lineLimit(1)
                    .fixedSize()
                    .padding(.leading, PocketIonSpacing.s12)
            }
            HomeChevron()
                .opacity(isChevronVisible ? 1 : 0)
                .animation(HomeListMotion.change(reduceMotion: reduceMotion), value: isChevronVisible)
                .padding(.leading, HomeListMetrics.chevronGap)
        }
        .padding(.trailing, HomeListMetrics.edge)
        .padding(.vertical, PocketIonSpacing.s8)
        .frame(minHeight: minHeight)
        .contentShape(Rectangle())
    }
}

/// A row of Needs you. Opens the conversation; `Check status` and `Retry` stand in for the chevron.
struct HomeNeedsYouRow: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    enum Trailing: Equatable {
        case chevron
        case checkStatus
        case checking
        case retry
    }

    let title: String
    let subtitle: TimedText
    let symbolName: String
    let color: Color
    let subtitleColor: Color
    let approval: HomeApprovalRow?
    let trailing: Trailing
    let isAnimated: Bool
    let language: AppLanguage
    let cascadeId: String
    let openIdentifier: String
    /// Its place among the marks an ion of the launch lands on. Nil in a sheet.
    let launchOrder: Int?
    let onOpen: () -> Void
    let onCheck: () -> Void
    let onRetry: () -> Void

    var body: some View {
        HStack(spacing: 0) {
            Button {
                AntigravityHaptics.selection()
                onOpen()
            } label: {
                HomeListRowText(title: title) {
                    HomeApprovalMark(
                        symbolName: symbolName,
                        color: color,
                        approval: approval,
                        isAnimated: isAnimated,
                        spinnerIdentifier: "home-needs-you-spinner-\(cascadeId)",
                        launchOrder: launchOrder
                    )
                } subtitle: {
                    HomeApprovalSubtitle(
                        text: subtitle,
                        color: subtitleColor,
                        approval: approval,
                        language: language
                    )
                }
                .frame(minHeight: HomeListMetrics.rowHeight)
                .contentShape(Rectangle())
            }
            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.99, pressedOpacity: 0.84))
            .accessibilityIdentifier(openIdentifier)

            switch trailing {
            case .chevron:
                HomeChevron()
                    .opacity(approval == nil ? 1 : 0)
                    .animation(AntigravityMotion.fade(0.12, reduceMotion: reduceMotion), value: approval == nil)
                    .padding(.leading, HomeListMetrics.chevronGap)
            case .checkStatus:
                Button {
                    AntigravityHaptics.selection()
                    onCheck()
                } label: {
                    Text(language.t("Check status", "核对状态"))
                        .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .fixedSize()
                        .frame(minHeight: PocketIonMetrics.minTouchTargetPt)
                        .contentShape(Rectangle())
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.95, pressedOpacity: 0.86))
                .padding(.leading, PocketIonSpacing.s8)
                .accessibilityIdentifier("btn-check-approval-\(cascadeId)")
            case .checking:
                AntigravityRunningArcIndicatorView(isAnimated: isAnimated, size: 16)
                    .padding(.leading, HomeListMetrics.chevronGap)
                    .accessibilityIdentifier("home-check-approval-spinner-\(cascadeId)")
            case .retry:
                Button {
                    AntigravityHaptics.selection()
                    onRetry()
                } label: {
                    HStack(spacing: PocketIonSpacing.s4) {
                        Image(systemName: "arrow.clockwise")
                            .font(.system(size: 12, weight: .semibold))
                        Text(language.t("Retry", "重试"))
                            .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                            .fixedSize()
                    }
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(.horizontal, PocketIonSpacing.s12)
                    .frame(height: 30)
                    .antigravityFlatLiquidGlass(in: Capsule(), isInteractive: true)
                    .frame(minHeight: PocketIonMetrics.minTouchTargetPt)
                    .contentShape(Rectangle())
                }
                .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.95, pressedOpacity: 0.86))
                .padding(.leading, PocketIonSpacing.s8)
                .accessibilityIdentifier("btn-retry-approval-\(cascadeId)")
            }
        }
        .padding(.trailing, HomeListMetrics.edge)
        .frame(minHeight: HomeListMetrics.rowHeight)
    }
}
