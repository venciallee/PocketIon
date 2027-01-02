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
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    let title: String
    let count: Int
    let countColor: Color
    let accessibilityLabel: String
    let accessibilityIdentifier: String
    @ViewBuilder let action: Action

    private var titleView: some View {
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
        .lineLimit(dynamicTypeSize.isAccessibilitySize ? 2 : 1)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(accessibilityLabel)
        .accessibilityAddTraits([.isHeader, .isStaticText])
        .accessibilityIdentifier(accessibilityIdentifier)
    }

    var body: some View {
        Group {
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    titleView
                    action
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else {
                HStack(alignment: .center, spacing: PocketIonSpacing.s8) {
                    titleView

                    Spacer(minLength: PocketIonSpacing.s8)

                    action
                }
            }
        }
        .frame(minHeight: HomeListMetrics.headHeight)
        .padding(.top, HomeListMetrics.headTop)
    }
}

// MARK: - The two buttons

/// Capsule of a list button: solid ink for Approve, off (`color.off` + hairline + muted) when
/// none of the asks' computers can be reached, tonal for Mark all read.
private struct HomeListCapsule<Icon: View>: View {
    enum Style: Equatable {
        case solid
        case tonal
        case off
    }

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    let text: String
    let style: Style
    let isWide: Bool
    @ViewBuilder let icon: Icon

    private var fillColor: Color {
        switch style {
        case .solid: return AntigravityTheme.inkReading
        case .tonal: return AntigravityTheme.surfaceTonalCapsule
        case .off: return AntigravityTheme.surfaceOff
        }
    }

    private var foregroundColor: Color {
        switch style {
        case .solid: return AntigravityTheme.inkOnPrimaryCTA
        case .tonal: return AntigravityTheme.inkReading
        case .off: return AntigravityTheme.inkMuted
        }
    }

    private var borderColor: Color {
        style == .off ? AntigravityTheme.glassHairline : .clear
    }

    var body: some View {
        let maxFont: CGFloat = isWide
            ? (dynamicTypeSize.isAccessibilitySize ? 26 : 20)
            : (dynamicTypeSize.isAccessibilitySize ? 22 : 17)
        HStack(spacing: PocketIonSpacing.s6) {
            icon
            Text(text)
                .monospacedDigit()
                .pocketIonFont(isWide ? .calloutSemibold : .subheadSemibold, maxPointSize: maxFont)
                .lineLimit(1)
                .fixedSize()
                .contentTransition(.opacity)
        }
        .foregroundStyle(foregroundColor)
        .padding(.horizontal, PocketIonSpacing.s12)
        .frame(maxWidth: isWide ? .infinity : nil)
        .frame(minHeight: isWide ? PocketIonSpec.Button.full : PocketIonSpec.Button.chip)
        .background(fillColor, in: Capsule())
        .overlay(Capsule().strokeBorder(borderColor, lineWidth: 1))
        // 32 high to the eye, 44 to the finger.
        .padding(.vertical, isWide ? 0 : PocketIonSpacing.s6)
        .contentShape(Rectangle())
        .animation(HomeListMotion.change(reduceMotion: reduceMotion), value: text)
        .animation(.easeInOut(duration: PocketIonSpec.Motion.Base.fade), value: style)
    }
}

private extension View {
    /// Gives back the room the larger touch area of a 32 pt capsule takes.
    func homeListButtonOutset(isWide: Bool) -> some View {
        padding(.vertical, isWide ? 0 : -PocketIonSpacing.s6)
    }
}

/// `Approve all` → `1 of 4` with a ring that fills → `Approved`, or `off` when computers are away.
struct HomeApproveButton: View {
    let progress: HomeApproveProgress
    /// Home shows a batch right now. A button that leaves keeps its last word.
    let isBatchOnScreen: Bool
    let idleLabel: String
    let isEnabled: Bool
    var isOff = false
    /// Read aloud as the accessibility value when the button is `off` (never the hint).
    var offReason: String? = nil
    var isWide = false
    let language: AppLanguage
    let accessibilityIdentifier: String
    let action: () -> Void

    var body: some View {
        let phase = isBatchOnScreen ? progress.phase : nil
        let isCurrentlyOff = phase == nil && isOff
        let buttonLabel = label(for: phase)
        Button {
            action()
        } label: {
            HomeListCapsule(
                text: buttonLabel,
                style: isCurrentlyOff ? .off : .solid,
                isWide: isWide
            ) {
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
        .buttonStyle(AntigravityTactileButtonStyle())
        // Off stays interactive because a tap answers with why and re-probes in silence.
        .disabled(phase != nil || (!isCurrentlyOff && !isEnabled))
        .opacity(phase != nil || isCurrentlyOff || isEnabled ? 1 : 0.42)
        .accessibilityLabel(buttonLabel)
        .accessibilityValue(isCurrentlyOff ? (offReason ?? "") : "")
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
            action()
        } label: {
            HomeListCapsule(
                text: isRead
                    ? HomeListActionLabel.read(language: language)
                    : HomeListActionLabel.markAllRead(language: language),
                style: .tonal,
                isWide: false
            ) {
                HomeCheckGlyph(isDouble: true)
                    .stroked(side: 16, weight: 2.6)
            }
        }
        .buttonStyle(AntigravityTactileButtonStyle())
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

/// Mark of a Running row or `N more running`: a turning ring while it works, a muted dot centered in
/// the ring's room while offline, cross-fading in 200 ms.
struct HomeRunningMark: View {
    let showsRing: Bool
    /// False only for still screenshots / verification mode.
    let isAnimated: Bool
    var size: CGFloat = PocketIonSpec.Ring.row
    var tint: Color? = nil

    var body: some View {
        ZStack {
            if showsRing {
                PocketIonRingSpinner(isAnimated: isAnimated, size: size, tint: tint)
                    .transition(.opacity)
            } else {
                HomeDotMark(color: AntigravityTheme.inkMuted)
                    .transition(.opacity)
            }
        }
        .frame(width: size, height: size)
        .animation(
            isAnimated ? .easeInOut(duration: PocketIonSpec.Motion.Base.fade) : nil,
            value: showsRing
        )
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
                PocketIonRingSpinner(isAnimated: isAnimated)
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
    var dotColor: Color = PocketIonAccentSlot.amber.swatchColor

    var body: some View {
        let isBusy = approvals.contains { $0.mark == .busy }
        let isThrough = !approvals.isEmpty && !isBusy
        ZStack(alignment: .leading) {
            HomeDotMark(color: dotColor)
                .opacity(approvals.isEmpty ? 1 : 0)
            if isBusy {
                PocketIonRingSpinner(isAnimated: isAnimated, size: PocketIonSpec.Ring.inline)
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
    let spokenOverride: String?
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
                .accessibilityLabel(isThrough ? through : (spokenOverride ?? text.string(at: page, .voice)))
        }
    }
}

struct HomeChevron: View {
    var body: some View {
        Image(systemName: "chevron.right")
            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
            .foregroundStyle(AntigravityTheme.inkMuted)
            .flipsForRightToLeftLayoutDirection(true)
            .accessibilityHidden(true)
    }
}

/// Mark in its slot, title over subtitle. Both edges of the card keep 16.
struct HomeListRowText<Mark: View, Subtitle: View>: View {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    let title: String
    var titleSuffix: String? = nil
    @ViewBuilder let mark: Mark
    @ViewBuilder let subtitle: Subtitle

    private static var titleStyle: PocketIonTypography.Style { .subheadSemibold }

    var body: some View {
        HStack(spacing: 0) {
            mark
                .frame(width: HomeListMetrics.markSlot, alignment: .leading)
                .padding(.trailing, HomeListMetrics.markGap)
            VStack(alignment: .leading, spacing: 1) {
                if let titleSuffix, !titleSuffix.isEmpty {
                    Text("\(Text(verbatim: title).foregroundStyle(AntigravityTheme.inkReading))\(Text(verbatim: " · \(titleSuffix)").foregroundStyle(AntigravityTheme.inkMuted))")
                        .pocketIonFont(Self.titleStyle, maxPointSize: Self.titleStyle.basePointSize * PocketIonRowText.largest)
                } else {
                    Text(title)
                        .pocketIonFont(Self.titleStyle, maxPointSize: Self.titleStyle.basePointSize * PocketIonRowText.largest)
                        .foregroundStyle(AntigravityTheme.inkReading)
                }
                subtitle
                    .pocketIonFont(.footnote, maxPointSize: PocketIonRowText.subtitle)
            }
            .lineLimit(PocketIonRowText.lines(1, at: dynamicTypeSize))
            .multilineTextAlignment(.leading)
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
    var titleSuffix: String? = nil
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
            HomeListRowText(title: title, titleSuffix: titleSuffix) {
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
    var spokenSubtitle: String? = nil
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
                        spokenOverride: spokenSubtitle,
                        color: subtitleColor,
                        approval: approval,
                        language: language
                    )
                }
                // Large text keeps its distance from the edges, as in the other rows.
                .padding(.vertical, PocketIonSpacing.s8)
                .frame(minHeight: HomeListMetrics.rowHeight)
                .contentShape(Rectangle())
            }
            .buttonStyle(.pocketIonRow)
            .accessibilityIdentifier(openIdentifier)

            switch trailing {
            case .chevron:
                HomeChevron()
                    .opacity(approval == nil ? 1 : 0)
                    .animation(AntigravityMotion.fade(0.12, reduceMotion: reduceMotion), value: approval == nil)
                    .padding(.leading, HomeListMetrics.chevronGap)
            case .checkStatus, .checking:
                PocketIonCapsuleButton(
                    language.t("Check status", "核对状态"),
                    role: .quiet,
                    size: .compact,
                    horizontalPadding: 0,
                    isLoading: trailing == .checking,
                    accessibilityIdentifier: "btn-check-approval-\(cascadeId)",
                    action: onCheck
                )
                .fixedSize(horizontal: true, vertical: false)
                .padding(.leading, PocketIonSpacing.s8)
            case .retry:
                PocketIonCapsuleButton(
                    PocketIonWords.retry(language),
                    systemImage: "arrow.clockwise",
                    role: .secondary,
                    size: .compact,
                    accessibilityIdentifier: "btn-retry-approval-\(cascadeId)",
                    action: onRetry
                )
                .fixedSize(horizontal: true, vertical: false)
                .padding(.leading, PocketIonSpacing.s8)
            }
        }
        .padding(.trailing, HomeListMetrics.edge)
        .frame(minHeight: HomeListMetrics.rowHeight)
    }
}
