import AntigravityData
import SwiftUI

// MARK: - 1. Brand Open-Ring Spinner (Board 002 & Board 154)

/// PocketIon v2 unified loading spinner (`ion-arc` — Board 154: "One spinner — the brand ring").
///
/// Features:
/// - GPU-driven `1000ms` linear rotation + `1400ms` ease-in-out breathing arc (`5/60 ↔ 24/60`).
/// - Optional anti-flash show delay (`respectsShowDelay: true`): waits `300ms` before fading in (`150ms`),
///   then stays visible for at least `500ms` once shown so fast loads never flicker.
/// - Optional completion morph (`isCompleted: true`): smoothly closes the open ring into an emerald checkmark
///   (`220ms ease-out` stroke draw per Board 154).
/// - Reduce Motion: stops rotating and pulses opacity (`60% ↔ 100%`).
/// - Extension-safe (zero `UIApplication.shared`, zero `GeometryReader`).
public struct PocketIonRingSpinner: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public var isLoading: Bool
    public var isCompleted: Bool
    public var size: CGFloat
    public var tint: Color?
    public var completedTint: Color
    public var respectsShowDelay: Bool

    @State private var isVisible: Bool
    @State private var shownAt: Date?
    @State private var checkTrim: CGFloat

    public init(
        isLoading: Bool = true,
        isCompleted: Bool = false,
        size: CGFloat = PocketIonMetrics.Progress.inlineRingSize,
        tint: Color? = nil,
        completedTint: Color = PocketIonAccentSlot.emerald.swatchColor,
        respectsShowDelay: Bool = false
    ) {
        self.isLoading = isLoading
        self.isCompleted = isCompleted
        self.size = size
        self.tint = tint
        self.completedTint = completedTint
        self.respectsShowDelay = respectsShowDelay
        self._isVisible = State(initialValue: !respectsShowDelay && (isLoading || isCompleted))
        self._checkTrim = State(initialValue: isCompleted ? 1.0 : 0.0)
    }

    public var body: some View {
        let strokeWidth = max(
            1.4,
            size * (PocketIonMetrics.Progress.inlineRingLineWidth / PocketIonMetrics.Progress.inlineRingSize)
        )

        ZStack {
            if isCompleted {
                ZStack {
                    Circle()
                        .stroke(completedTint.opacity(0.28), lineWidth: strokeWidth)
                    PocketIonCheckmarkShape()
                        .trim(from: 0, to: checkTrim)
                        .stroke(
                            completedTint,
                            style: StrokeStyle(lineWidth: strokeWidth, lineCap: .round, lineJoin: .round)
                        )
                        .padding(size * 0.24)
                }
                .transition(.opacity)
            } else if isVisible {
                AntigravityRunningArcIndicatorView(
                    isAnimated: isLoading,
                    size: size,
                    tint: tint
                )
                .transition(.opacity)
            }
        }
        .frame(width: size, height: size)
        .onChange(of: isCompleted) { _, completed in
            if completed {
                isVisible = true
                checkTrim = 0
                withAnimation(AntigravityMotion.doneCheckDraw(reduceMotion: reduceMotion)) {
                    checkTrim = 1.0
                }
            } else {
                checkTrim = 0
            }
        }
        .task(id: isLoading) {
            guard respectsShowDelay else {
                let target = isLoading || isCompleted
                guard isVisible != target else { return }
                withAnimation(AntigravityMotion.loadingFadeIn(reduceMotion: reduceMotion)) {
                    isVisible = target
                }
                return
            }

            if isLoading {
                guard !isVisible else { return }
                try? await Task.sleep(for: .seconds(PocketIonMotionSpec.loadingShowDelaySeconds))
                guard !Task.isCancelled, isLoading else { return }
                shownAt = Date()
                withAnimation(AntigravityMotion.loadingFadeIn(reduceMotion: reduceMotion)) {
                    isVisible = true
                }
            } else if isVisible && !isCompleted {
                if let shownAt {
                    let elapsed = Date().timeIntervalSince(shownAt)
                    let remaining = PocketIonMotionSpec.loadingMinVisibleSeconds - elapsed
                    if remaining > 0 {
                        try? await Task.sleep(for: .seconds(remaining))
                        guard !Task.isCancelled, !isLoading else { return }
                    }
                }
                withAnimation(AntigravityMotion.loadingFadeIn(reduceMotion: reduceMotion)) {
                    isVisible = false
                }
                shownAt = nil
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(isCompleted ? "Completed" : "Loading")
    }
}

/// The usual ring under a mark that would turn (`TurningBrandRing`) but stands still. Nothing unless Reduce Motion is on.
public struct UsualRingUnderStillMark: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public init() {}

    public var body: some View {
        if reduceMotion {
            PocketIonRingSpinner(size: PocketIonSpec.SignIn.ring)
        }
    }
}

/// The ring takes the place of a button's words, and the button keeps its size. Nothing changes for the first 300 ms,
/// and a ring that shows stays for 500 ms.
struct PocketIonRingInPlace: ViewModifier {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let isLoading: Bool
    @State private var shownAt: Date?

    func body(content: Content) -> some View {
        content
            .opacity(shownAt == nil ? 1 : 0)
            .overlay {
                if shownAt != nil {
                    PocketIonRingSpinner(tint: AntigravityTheme.inkReading)
                        .accessibilityHidden(true)
                }
            }
            .task(id: isLoading) { await follow() }
    }

    private func follow() async {
        if isLoading, shownAt == nil {
            try? await Task.sleep(for: .seconds(PocketIonMotionSpec.loadingShowDelaySeconds))
            guard !Task.isCancelled else { return }
            withAnimation(AntigravityMotion.loadingFadeIn(reduceMotion: reduceMotion)) { shownAt = Date() }
        } else if !isLoading, let shownAt {
            let left = PocketIonMotionSpec.loadingMinVisibleSeconds - Date().timeIntervalSince(shownAt)
            if left > 0 { try? await Task.sleep(for: .seconds(left)) }
            guard !Task.isCancelled else { return }
            withAnimation(AntigravityMotion.loadingFadeIn(reduceMotion: reduceMotion)) { self.shownAt = nil }
        }
    }
}

extension View {
    func pocketIonRingInPlace(isLoading: Bool) -> some View {
        modifier(PocketIonRingInPlace(isLoading: isLoading))
    }
}

/// Reusable crisp checkmark stroke shape for `PocketIonRingSpinner` completion and Model Switch (Board 154 & 160).
public struct PocketIonCheckmarkShape: Shape {
    public init() {}

    public func path(in rect: CGRect) -> Path {
        var path = Path()
        path.move(to: CGPoint(x: rect.minX + rect.width * 0.12, y: rect.minY + rect.height * 0.54))
        path.addLine(to: CGPoint(x: rect.minX + rect.width * 0.40, y: rect.minY + rect.height * 0.82))
        path.addLine(to: CGPoint(x: rect.minX + rect.width * 0.88, y: rect.minY + rect.height * 0.20))
        return path
    }
}

// MARK: - 2. Step Progress Ring & Multi-Segment Progress Bar (Board 002, 034 & 154)

/// Determinate circular progress ring (`30pt` default per Board 002) with smooth `stepSegmentFill` animation
/// and an optional centered glyph/label.
public struct PocketIonStepRingProgress<CenterContent: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public var progress: Double
    public var size: CGFloat
    public var lineWidth: CGFloat
    public var tint: Color
    public var trackColor: Color
    private let centerContent: CenterContent

    public init(
        progress: Double,
        size: CGFloat = PocketIonMetrics.Progress.heroRingSize,
        lineWidth: CGFloat = PocketIonMetrics.Progress.heroRingLineWidth,
        tint: Color = AntigravityTheme.brandRingStroke,
        trackColor: Color = AntigravityTheme.brandRingTrack,
        @ViewBuilder centerContent: () -> CenterContent
    ) {
        self.progress = min(max(progress, 0.0), 1.0)
        self.size = size
        self.lineWidth = lineWidth
        self.tint = tint
        self.trackColor = trackColor
        self.centerContent = centerContent()
    }

    public var body: some View {
        ZStack {
            Circle()
                .stroke(trackColor, lineWidth: lineWidth)
            Circle()
                .trim(from: 0, to: CGFloat(progress))
                .stroke(
                    tint,
                    style: StrokeStyle(lineWidth: lineWidth, lineCap: .round)
                )
                .rotationEffect(.degrees(-90))
                .animation(AntigravityMotion.stepSegmentFill(reduceMotion: reduceMotion), value: progress)

            centerContent
        }
        .frame(width: size, height: size)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Step progress \(Int((progress * 100).rounded())) percent")
    }
}

public extension PocketIonStepRingProgress where CenterContent == EmptyView {
    init(
        progress: Double,
        size: CGFloat = PocketIonMetrics.Progress.heroRingSize,
        lineWidth: CGFloat = PocketIonMetrics.Progress.heroRingLineWidth,
        tint: Color = AntigravityTheme.brandRingStroke,
        trackColor: Color = AntigravityTheme.brandRingTrack
    ) {
        self.init(
            progress: progress,
            size: size,
            lineWidth: lineWidth,
            tint: tint,
            trackColor: trackColor,
            centerContent: { EmptyView() }
        )
    }
}

/// Multi-step horizontal segmented progress bar (Board 002, Board 034, Board 154).
///
/// - Completed segments fill in `completedSlot.swatchColor` (default `.ionBlue`).
/// - The current active segment fills in `activeSlot.swatchColor` (`.ionBlue` while running, `.amber` when waiting
///   for approval) and pulses smoothly `60% ↔ 100%` over `1600ms` (static when Reduce Motion is enabled).
/// - Remaining segments render in `AntigravityTheme.surfaceProgressTrack`.
public struct PocketIonSegmentedProgressBar: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public var completedCount: Int
    public var totalCount: Int
    public var completedSlot: PocketIonAccentSlot
    public var activeSlot: PocketIonAccentSlot
    public var isActivePulsing: Bool
    public var height: CGFloat
    public var gap: CGFloat

    @State private var pulseDimmed: Bool = false

    public init(
        completedCount: Int,
        totalCount: Int,
        completedSlot: PocketIonAccentSlot = .ionBlue,
        activeSlot: PocketIonAccentSlot = .ionBlue,
        isActivePulsing: Bool = true,
        height: CGFloat = PocketIonMetrics.Progress.stepSegmentHeight,
        gap: CGFloat = PocketIonMetrics.Progress.stepSegmentGap
    ) {
        self.completedCount = max(0, completedCount)
        self.totalCount = max(1, totalCount)
        self.completedSlot = completedSlot
        self.activeSlot = activeSlot
        self.isActivePulsing = isActivePulsing
        self.height = height
        self.gap = gap
    }

    public var body: some View {
        let clampedTotal = min(totalCount, 24)
        let clampedCompleted = min(completedCount, clampedTotal)
        let activeIndex = clampedCompleted < clampedTotal ? clampedCompleted : -1
        let cornerRadius = min(height, PocketIonMetrics.Progress.stepSegmentCornerRadius)

        HStack(spacing: gap) {
            ForEach(0..<clampedTotal, id: \.self) { index in
                let isDone = index < clampedCompleted
                let isCurrent = index == activeIndex
                let fill: Color = {
                    if isDone { return completedSlot.swatchColor }
                    if isCurrent { return activeSlot.swatchColor }
                    return AntigravityTheme.surfaceProgressTrack
                }()

                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(fill)
                    .opacity(
                        isCurrent && isActivePulsing && !reduceMotion && pulseDimmed
                            ? PocketIonMotionSpec.stepSegmentPulseMinOpacity
                            : 1.0
                    )
                    .frame(height: height)
                    .animation(AntigravityMotion.stepSegmentFill(reduceMotion: reduceMotion), value: clampedCompleted)
            }
        }
        .onAppear {
            if isActivePulsing && !reduceMotion {
                withAnimation(AntigravityMotion.stepSegmentPulse(reduceMotion: false)) {
                    pulseDimmed = true
                }
            }
        }
        .onChange(of: isActivePulsing) { _, pulsing in
            if pulsing && !reduceMotion {
                pulseDimmed = false
                withAnimation(AntigravityMotion.stepSegmentPulse(reduceMotion: false)) {
                    pulseDimmed = true
                }
            } else {
                pulseDimmed = false
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Step \(min(clampedCompleted + 1, clampedTotal)) of \(clampedTotal)")
        .accessibilityValue("\(clampedCompleted) of \(clampedTotal) done")
    }
}

/// Floating Liquid Glass top-of-chat progress status strip (Board 034 & Board 036).
/// Leaf-isolated so timer/progress updates never invalidate parent chat timelines.
public struct PocketIonFloatingProgressStrip: View {
    public var statusTitle: String
    public var statusDetail: String?
    public var elapsedText: String?
    public var statusSlot: PocketIonAccentSlot
    public var showsSpinner: Bool
    public var completedSteps: Int?
    public var totalSteps: Int?
    public var isPulsing: Bool
    public var onTap: (() -> Void)?

    public init(
        statusTitle: String,
        statusDetail: String? = nil,
        elapsedText: String? = nil,
        statusSlot: PocketIonAccentSlot = .ionBlue,
        showsSpinner: Bool = false,
        completedSteps: Int? = nil,
        totalSteps: Int? = nil,
        isPulsing: Bool = true,
        onTap: (() -> Void)? = nil
    ) {
        self.statusTitle = statusTitle
        self.statusDetail = statusDetail
        self.elapsedText = elapsedText
        self.statusSlot = statusSlot
        self.showsSpinner = showsSpinner
        self.completedSteps = completedSteps
        self.totalSteps = totalSteps
        self.isPulsing = isPulsing
        self.onTap = onTap
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
        let cardContent = VStack(alignment: .leading, spacing: 7) {
            HStack(spacing: PocketIonSpacing.sm) {
                if showsSpinner {
                    AntigravityRunningArcIndicatorView(
                        isAnimated: true,
                        size: PocketIonMetrics.Progress.inlineRingSize
                    )
                } else {
                    Circle()
                        .fill(statusSlot.swatchColor)
                        .frame(
                            width: PocketIonMetrics.GlassControl.statusDotDiameter,
                            height: PocketIonMetrics.GlassControl.statusDotDiameter
                        )
                        .accessibilityHidden(true)
                }

                HStack(spacing: 0) {
                    Text(statusTitle)
                        .pocketIonFont(.eyebrow, maxPointSize: 16)
                        .foregroundStyle(statusSlot == .neutral ? AntigravityTheme.inkReading : statusSlot.textColor)
                    if let statusDetail, !statusDetail.isEmpty {
                        Text(" · \(statusDetail)")
                            .pocketIonFont(.secondary, maxPointSize: 16)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                }
                .lineLimit(1)

                Spacer(minLength: PocketIonSpacing.sm)

                if let elapsedText, !elapsedText.isEmpty {
                    Text(elapsedText)
                        .pocketIonFont(.mono, maxPointSize: 14)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .monospacedDigit()
                        .contentTransition(.numericText())
                }
            }

            if let completedSteps, let totalSteps, totalSteps > 0 {
                PocketIonSegmentedProgressBar(
                    completedCount: completedSteps,
                    totalCount: totalSteps,
                    completedSlot: .ionBlue,
                    activeSlot: statusSlot,
                    isActivePulsing: isPulsing,
                    height: 3,
                    gap: PocketIonMetrics.Progress.stepSegmentGap
                )
            }
        }
        .padding(.horizontal, PocketIonMetrics.GlassControl.pillHorizontalPadding)
        .padding(.top, 9)
        .padding(.bottom, 10)
        .antigravityLiquidGlass(in: shape, isInteractive: onTap != nil)

        if let onTap {
            Button {
                AntigravityHaptics.selection()
                onTap()
            } label: {
                cardContent
            }
            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.985, pressedOpacity: 0.92))
        } else {
            cardContent
        }
    }
}

// MARK: - 3. Shimmer Skeleton & Streaming Caret (Board 154)

/// Zero-`GeometryReader` shimmering skeleton bar (Board 154: `+6%` angled band sweeping `1200ms linear ∞`).
/// Degrades to a static `4%` tint when Reduce Motion is enabled. Safe inside resizable sheets and lazy lists.
public struct PocketIonSkeletonBar: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.pocketIonIsSheetRow) private var isOnSheet

    public var width: CGFloat?
    public var height: CGFloat
    public var cornerRadius: CGFloat

    public init(
        width: CGFloat? = nil,
        height: CGFloat = 12,
        cornerRadius: CGFloat = 6
    ) {
        self.width = width
        self.height = height
        self.cornerRadius = cornerRadius
    }

    private var baseFill: Color {
        if isOnSheet {
            return AntigravityTheme.inkReading.opacity(
                colorScheme == .dark
                    ? PocketIonMotionSpec.skeletonOnSheetDarkOpacity
                    : PocketIonMotionSpec.skeletonOnSheetLightOpacity
            )
        }
        return colorScheme == .dark
            ? Color.white.opacity(PocketIonMotionSpec.skeletonReduceMotionTintOpacity)
            : AntigravityTheme.surfaceWell
    }

    private var highlightFill: Color {
        let highlight = PocketIonMotionSpec.skeletonShimmerHighlightOpacity
        if isOnSheet {
            // Lighter in both: more of a white ink, less of a black one.
            return AntigravityTheme.inkReading.opacity(
                colorScheme == .dark
                    ? PocketIonMotionSpec.skeletonOnSheetDarkOpacity + highlight
                    : PocketIonMotionSpec.skeletonOnSheetLightOpacity / 2
            )
        }
        return colorScheme == .dark
            ? Color.white.opacity(highlight + PocketIonMotionSpec.skeletonReduceMotionTintOpacity)
            : Color.white.opacity(0.75)
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)

        Group {
            if reduceMotion {
                shape.fill(baseFill)
            } else {
                TimelineView(.animation(minimumInterval: 1.0 / 30.0)) { context in
                    let phase = (context.date.timeIntervalSinceReferenceDate / PocketIonMotionSpec.skeletonShimmerDuration)
                        .truncatingRemainder(dividingBy: 1.0)
                    let center = -0.35 + phase * 1.70
                    let startStop = max(0.0, min(1.0, center - 0.25))
                    let midStop = max(0.0, min(1.0, center))
                    let endStop = max(0.0, min(1.0, center + 0.25))

                    shape.fill(
                        LinearGradient(
                            stops: [
                                .init(color: baseFill, location: startStop),
                                .init(color: highlightFill, location: midStop),
                                .init(color: baseFill, location: endStop)
                            ],
                            startPoint: UnitPoint(x: 0.0, y: 0.2),
                            endPoint: UnitPoint(x: 1.0, y: 0.8)
                        )
                    )
                }
            }
        }
        .frame(width: width, height: height)
        .accessibilityHidden(true)
    }
}

/// Standard Board 005 aligned skeleton list row (`34×28pt` capsule placeholder + title/subtitle bars).
public struct PocketIonSkeletonRow: View {
    public var showsSubtitle: Bool
    public var titleWidth: CGFloat?
    public var subtitleWidth: CGFloat
    public var showsIcon: Bool = true
    /// In a sheet the bars are a share of the text's room, and the row is as high as the row that comes.
    private var shares: (title: CGFloat, subtitle: CGFloat?)?

    private enum SheetBar {
        static let title: CGFloat = 12
        static let titleCorner: CGFloat = 6
        static let subtitle: CGFloat = 10
        static let subtitleCorner: CGFloat = 5
    }

    public init(
        showsSubtitle: Bool = true,
        titleWidth: CGFloat? = 176,
        subtitleWidth: CGFloat = 112
    ) {
        self.showsSubtitle = showsSubtitle
        self.titleWidth = titleWidth
        self.subtitleWidth = subtitleWidth
    }

    /// A row of a sheet. Shares of 1 of the room for text; without a second one the row has one line.
    public init(titleShare: CGFloat, subtitleShare: CGFloat? = nil, showsIcon: Bool = true) {
        self.init(showsSubtitle: subtitleShare != nil)
        self.showsIcon = showsIcon
        self.shares = (titleShare, subtitleShare)
    }

    public var body: some View {
        if let shares {
            sheetRow(shares.title, shares.subtitle)
        } else {
            pageRow
        }
    }

    private func sheetRow(_ title: CGFloat, _ subtitle: CGFloat?) -> some View {
        HStack(spacing: PocketIonSpec.Distance.iconGap) {
            if showsIcon { icon }

            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                ShareOfWidth(share: title) {
                    PocketIonSkeletonBar(height: SheetBar.title, cornerRadius: SheetBar.titleCorner)
                }
                .pocketIonStandsForText(.calloutSemibold)
                if let subtitle {
                    ShareOfWidth(share: subtitle) {
                        PocketIonSkeletonBar(height: SheetBar.subtitle, cornerRadius: SheetBar.subtitleCorner)
                    }
                    .pocketIonStandsForText(.footnote)
                }
            }
        }
        .padding(.horizontal, PocketIonSpec.Distance.inset)
        .padding(.vertical, PocketIonSpacing.s10)
        .frame(minHeight: subtitle == nil ? PocketIonSpec.Row.one : PocketIonSpec.Row.two)
        .accessibilityHidden(true)
    }

    private var icon: some View {
        PocketIonSkeletonBar(
            width: PocketIonMetrics.IconBadge.width,
            height: PocketIonMetrics.IconBadge.height,
            cornerRadius: PocketIonMetrics.IconBadge.cornerRadius
        )
    }

    private var pageRow: some View {
        HStack(spacing: PocketIonSpacing.rowLeadToTextGap) {
            icon

            VStack(alignment: .leading, spacing: PocketIonSpacing.xs) {
                PocketIonSkeletonBar(width: titleWidth, height: 13, cornerRadius: 6)
                if showsSubtitle {
                    PocketIonSkeletonBar(width: subtitleWidth, height: 10, cornerRadius: 5)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.leading, PocketIonSpacing.rowLeadingInset)
        .padding(.trailing, PocketIonSpacing.rowTrailingInset)
        .frame(
            minHeight: showsSubtitle
                ? PocketIonSpacing.listRowHeightSubtitle
                : PocketIonSpacing.listRowHeightSingle
        )
        .accessibilityHidden(true)
    }
}

extension View {
    /// Gives a grey bar the height of the line it stands for, at every text size, so that nothing jumps when the text comes.
    func pocketIonStandsForText(_ style: PocketIonTypography.Style, maxPointSize: CGFloat? = nil) -> some View {
        Text(verbatim: " ")
            .pocketIonFont(style, maxPointSize: maxPointSize)
            .frame(maxWidth: .infinity, alignment: .leading)
            .hidden()
            .overlay(alignment: .leading) { self }
    }
}

/// Takes the whole width and gives its one child a share of it.
private struct ShareOfWidth: Layout {
    let share: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? 0
        let height = subviews.first?.sizeThatFits(.init(width: width * share, height: nil)).height ?? 0
        return CGSize(width: width, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews.first?.place(at: bounds.origin, proposal: .init(width: bounds.width * share, height: bounds.height))
    }
}

/// Streaming text caret (`steps(2)` 1000ms blink; solid when Reduce Motion is enabled — Board 154).
public struct PocketIonStreamingCaret: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public var width: CGFloat
    public var height: CGFloat
    public var color: Color

    public init(
        width: CGFloat = 2,
        height: CGFloat = 16,
        color: Color = PocketIonAccentSlot.ionBlue.swatchColor
    ) {
        self.width = width
        self.height = height
        self.color = color
    }

    public var body: some View {
        if reduceMotion {
            Capsule()
                .fill(color)
                .frame(width: width, height: height)
                .accessibilityHidden(true)
        } else {
            TimelineView(.periodic(from: .now, by: PocketIonMotionSpec.caretBlinkPeriodSeconds * 0.5)) { context in
                let step = Int((context.date.timeIntervalSinceReferenceDate / (PocketIonMotionSpec.caretBlinkPeriodSeconds * 0.5)).rounded(.down))
                Capsule()
                    .fill(color)
                    .frame(width: width, height: height)
                    .opacity(step.isMultiple(of: 2) ? 1.0 : 0.0)
                    .accessibilityHidden(true)
            }
        }
    }
}
