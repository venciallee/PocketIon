import AntigravityData
import SwiftUI

// MARK: - 1. The ring

/// The one ring for something that works. Pick `size` by use from `PocketIonSpec.Ring`.
///
/// - Core Animation turns it, so a busy main thread doesn't stop it and nothing is drawn per frame here.
/// - It goes on turning under Reduce Motion: standing still would say that nothing happens. Only its arc keeps its length.
/// - `respectsShowDelay` waits `PocketIonSpec.Wait.show` first and then stays for `PocketIonSpec.Wait.hold`.
/// - `isCompleted` turns it into a check mark.
/// - Extension-safe (no `UIApplication.shared`, no `GeometryReader`).
public struct PocketIonRingSpinner: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public var isLoading: Bool
    public var isCompleted: Bool
    /// false: the same ring, standing still, for something that waits its turn.
    public var isAnimated: Bool
    public var size: CGFloat
    /// nil: it goes with the size.
    public var lineWidth: CGFloat?
    public var tint: Color?
    public var completedTint: Color
    public var respectsShowDelay: Bool
    /// What VoiceOver reads. A ring that stands alone needs one: `PocketIonWords.loading`. Next to words it stays silent.
    public var label: String?

    @State private var isVisible: Bool
    @State private var shownAt: Date?
    @State private var checkTrim: CGFloat

    public init(
        isLoading: Bool = true,
        isCompleted: Bool = false,
        isAnimated: Bool = true,
        size: CGFloat = PocketIonSpec.Ring.row,
        lineWidth: CGFloat? = nil,
        tint: Color? = nil,
        completedTint: Color = PocketIonAccentSlot.emerald.swatchColor,
        respectsShowDelay: Bool = false,
        label: String? = nil
    ) {
        self.isLoading = isLoading
        self.isCompleted = isCompleted
        self.isAnimated = isAnimated
        self.size = size
        self.lineWidth = lineWidth
        self.tint = tint
        self.completedTint = completedTint
        self.respectsShowDelay = respectsShowDelay
        self.label = label
        self._isVisible = State(initialValue: !respectsShowDelay && (isLoading || isCompleted))
        self._checkTrim = State(initialValue: isCompleted ? 1.0 : 0.0)
    }

    public var body: some View {
        ZStack {
            if isCompleted {
                checkMark
                    .transition(.opacity)
            } else if isVisible {
                PocketIonRingDrawing(isAnimated: isAnimated, size: size, lineWidth: lineWidth, tint: tint)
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
        .task(id: isLoading) { await followLoading() }
        .modifier(RingAccessibilityModifier(label: label))
    }

    /// The line lies inside the `size` box, whether the ring turns, stands still or is done.
    static func lineWidth(size: CGFloat) -> CGFloat {
        max(1.4, size * (PocketIonMetrics.Progress.inlineRingLineWidth / PocketIonMetrics.Progress.inlineRingSize))
    }

    private var checkMark: some View {
        let strokeWidth = Self.lineWidth(size: size)
        return ZStack {
            Circle()
                .strokeBorder(completedTint.opacity(0.28), lineWidth: strokeWidth)
            PocketIonCheckmarkShape()
                .trim(from: 0, to: checkTrim)
                .stroke(
                    completedTint,
                    style: StrokeStyle(lineWidth: strokeWidth, lineCap: .round, lineJoin: .round)
                )
                .padding(size * 0.24)
        }
    }

    private func followLoading() async {
        guard respectsShowDelay else {
            fade(to: isLoading || isCompleted)
            return
        }
        if isLoading {
            guard !isVisible else { return }
            try? await Task.sleep(for: .seconds(PocketIonSpec.Wait.show))
            guard !Task.isCancelled, isLoading else { return }
            shownAt = Date()
            fade(to: true)
        } else if isVisible && !isCompleted {
            let rest = LoadingPhase.hold(shown: shownAt.map { Date().timeIntervalSince($0) })
            if rest > 0 {
                try? await Task.sleep(for: .seconds(rest))
                guard !Task.isCancelled, !isLoading else { return }
            }
            fade(to: false)
            shownAt = nil
        }
    }

    private func fade(to visible: Bool) {
        guard isVisible != visible else { return }
        withAnimation(AntigravityMotion.loadingFadeIn(reduceMotion: reduceMotion)) {
            isVisible = visible
        }
    }
}

private struct RingAccessibilityModifier: ViewModifier {
    let label: String?

    func body(content: Content) -> some View {
        if let label {
            content
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(label)
                .accessibilityAddTraits(.updatesFrequently)
        } else {
            content.accessibilityHidden(true)
        }
    }
}

/// The drawing inside `PocketIonRingSpinner`: a faint circle and an arc on it. Pages use the spinner, never this.
internal struct PocketIonRingDrawing: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var isAnimated: Bool
    var size: CGFloat
    var lineWidth: CGFloat?
    var tint: Color?

    /// How much of the circle the arc covers when its length stands still.
    private static let stillArcFraction: CGFloat = 0.28

    var body: some View {
        let stroke = tint ?? AntigravityTheme.brandRingStroke
        let track = tint.map { $0.opacity(0.16) } ?? AntigravityTheme.brandRingTrack
        let lineWidth = self.lineWidth ?? PocketIonRingSpinner.lineWidth(size: size)

        if isAnimated {
            CoreAnimationRotatingArcView(
                size: size,
                trackColor: track,
                trackWidth: lineWidth,
                arcColor: stroke,
                arcWidth: lineWidth,
                arcFraction: reduceMotion ? Self.stillArcFraction : CGFloat(PocketIonMotionSpec.ringArcMaxFraction),
                startAngleDegrees: -90.0,
                duration: PocketIonSpec.Motion.Ring.turn,
                variableSweep: !reduceMotion
            )
            .frame(width: size, height: size)
        } else {
            ZStack {
                Circle()
                    .stroke(track, lineWidth: lineWidth)
                Circle()
                    .trim(from: 0, to: Self.stillArcFraction)
                    .stroke(stroke, style: StrokeStyle(lineWidth: lineWidth, lineCap: .round))
                    .rotationEffect(.degrees(-85))
            }
            .padding(lineWidth / 2)
            .frame(width: size, height: size)
        }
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
    let tint: Color
    @State private var shownAt: Date?

    func body(content: Content) -> some View {
        content
            .opacity(shownAt == nil ? 1 : 0)
            .overlay {
                if shownAt != nil {
                    PocketIonRingSpinner(tint: tint)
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
    func pocketIonRingInPlace(isLoading: Bool, tint: Color = AntigravityTheme.inkReading) -> some View {
        modifier(PocketIonRingInPlace(isLoading: isLoading, tint: tint))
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
                    PocketIonRingSpinner(size: PocketIonSpec.Ring.inline)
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

// MARK: - 3. Grey bars & Streaming Caret

/// One grey bar where a line of text will be. A light runs over it, except under Reduce Motion.
/// No `GeometryReader`, so it is safe inside resizable sheets and lazy lists.
public struct PocketIonSkeletonBar: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public var width: CGFloat?
    public var height: CGFloat

    /// `width` nil: all the room there is.
    public init(width: CGFloat? = nil, height: CGFloat = PocketIonSpec.Bars.title) {
        self.width = width
        self.height = height
    }

    public var body: some View {
        let opacity = colorScheme == .dark ? PocketIonSpec.Bars.dark : PocketIonSpec.Bars.light
        let ink = AntigravityTheme.inkReading.opacity(opacity)
        let light = AntigravityTheme.inkReading.opacity(opacity + PocketIonMotionSpec.skeletonShimmerHighlightOpacity)

        Group {
            if reduceMotion {
                Capsule().fill(ink)
            } else {
                TimelineView(.animation(minimumInterval: 1.0 / 30.0)) { context in
                    let phase = (context.date.timeIntervalSinceReferenceDate / PocketIonMotionSpec.skeletonShimmerDuration)
                        .truncatingRemainder(dividingBy: 1.0)
                    let center = -0.35 + phase * 1.70
                    let startStop = max(0.0, min(1.0, center - 0.25))
                    let midStop = max(0.0, min(1.0, center))
                    let endStop = max(0.0, min(1.0, center + 0.25))

                    Capsule().fill(
                        LinearGradient(
                            stops: [
                                .init(color: ink, location: startStop),
                                .init(color: light, location: midStop),
                                .init(color: ink, location: endStop)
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

/// One row of grey bars, as high as the row it stands for. `index` picks how wide its bars are.
///
/// Without `fixedHeight` that row is a `PocketIonListRow`: the same lines of text, unseen, give it its height, so it
/// grows with the text exactly as far as the real one, on a page and in a sheet.
public struct PocketIonSkeletonRow: View {
    @Environment(\.pocketIonIsSheetRow) private var isSheetRow
    @Environment(\.pocketIonLargestText) private var largestText
    /// 1 at the normal text size.
    @ScaledMetric(relativeTo: .callout) private var textScale: CGFloat = 1

    public var index: Int
    public var lines: Int
    public var hasLead: Bool
    public var minHeight: CGFloat?
    /// For rows whose text doesn't grow either.
    public var fixedHeight: CGFloat?

    public init(
        index: Int = 0,
        lines: Int = 2,
        hasLead: Bool = true,
        minHeight: CGFloat? = nil,
        fixedHeight: CGFloat? = nil
    ) {
        self.index = index
        self.lines = lines
        self.hasLead = hasLead
        self.minHeight = minHeight
        self.fixedHeight = fixedHeight
    }

    public var body: some View {
        HStack(spacing: PocketIonSpec.Distance.iconGap) {
            if hasLead {
                PocketIonSkeletonBar(width: PocketIonSpec.Row.slot, height: PocketIonSpec.Icon.state)
            }
            if let fixedHeight {
                bars(scale: 1)
                    .frame(height: fixedHeight)
            } else {
                texts
                    .hidden()
                    .overlay(alignment: .leading) { bars(scale: barScale) }
                    .padding(.vertical, verticalPadding)
                    .frame(minHeight: minHeight ?? (lines > 1 ? PocketIonSpec.Row.two : PocketIonSpec.Row.one))
            }
        }
        .padding(.horizontal, PocketIonSpec.Distance.inset)
        .accessibilityHidden(true)
    }

    private var verticalPadding: CGFloat {
        if isSheetRow { return PocketIonSpacing.s10 }
        return lines > 1 ? PocketIonSpacing.s8 : PocketIonSpacing.s6
    }

    private var titleLimit: CGFloat? {
        isSheetRow ? nil : PocketIonTypography.Style.callout.largestPointSize(largestText, otherwise: PocketIonRowText.title)
    }

    private var texts: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
            Text(verbatim: " ")
                .pocketIonFont(.callout, maxPointSize: titleLimit)
            if lines > 1 {
                Text(verbatim: " ")
                    .pocketIonFont(
                        .footnote,
                        maxPointSize: isSheetRow
                            ? nil
                            : PocketIonTypography.Style.footnote
                                .largestPointSize(largestText, otherwise: PocketIonRowText.subtitle)
                    )
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// The bars grow with the title they stand for.
    private var barScale: CGFloat {
        let limit = titleLimit.map { $0 / PocketIonTypography.Style.callout.basePointSize } ?? .infinity
        return max(1, min(textScale, limit))
    }

    @ViewBuilder
    private func bars(scale: CGFloat) -> some View {
        if lines > 1 {
            VStack(alignment: .leading, spacing: PocketIonSpec.Bars.gap * scale) {
                bar(PocketIonSpec.Bars.titleWidths, height: PocketIonSpec.Bars.title * scale)
                bar(PocketIonSpec.Bars.lineWidths, height: PocketIonSpec.Bars.line * scale)
            }
        } else {
            bar(PocketIonSpec.Bars.oneWidths, height: PocketIonSpec.Bars.title * scale)
        }
    }

    private func bar(_ widths: [CGFloat], height: CGFloat) -> some View {
        WidthShareLayout(share: widths[index % widths.count]) {
            PocketIonSkeletonBar(height: height)
        }
    }
}

/// Takes all the width there is and gives its one child a share of it.
internal struct WidthShareLayout: Layout {
    var share: CGFloat
    var isTrailing = false

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard let child = subviews.first else { return .zero }
        guard let width = proposal.width, width.isFinite else { return child.sizeThatFits(proposal) }
        let size = child.sizeThatFits(ProposedViewSize(width: width * share, height: proposal.height))
        return CGSize(width: width, height: size.height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let width = bounds.width * share
        subviews.first?.place(
            at: CGPoint(x: isTrailing ? bounds.maxX - width : bounds.minX, y: bounds.minY),
            proposal: ProposedViewSize(width: width, height: bounds.height)
        )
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
