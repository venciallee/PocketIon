import SwiftUI
#if canImport(UIKit) && os(iOS)
import UIKit
#endif

#if canImport(UIKit) && os(iOS)
/// Render-Server GPU-driven rotating arc backed by `CAShapeLayer` + `CABasicAnimation`.
/// Eliminates continuous 60/120Hz SwiftUI `AttributeGraph` / `GeometryEffectDisplayList<_RotationEffect>`
/// main-thread churn while keeping animations automatically paused whenever detached from a window.
/// Pure `UIKit` + `QuartzCore` (no `UIApplication.shared`) so it stays 100% extension-safe.
internal struct CoreAnimationRotatingArcView: UIViewRepresentable {
    let size: CGFloat
    let trackColor: Color?
    let trackWidth: CGFloat
    let arcColor: Color
    let arcWidth: CGFloat
    let arcFraction: CGFloat
    let startAngleDegrees: Double
    let duration: CFTimeInterval
    var variableSweep: Bool = false
    var breatheDuration: CFTimeInterval = PocketIonMotionSpec.ringArcBreatheDuration
    var minArcFraction: CGFloat = CGFloat(PocketIonMotionSpec.ringArcMinFraction)
    var maxArcFraction: CGFloat = CGFloat(PocketIonMotionSpec.ringArcMaxFraction)

    @Environment(\.colorScheme) private var colorScheme

    func makeUIView(context: Context) -> RotatingArcLayerView {
        let view = RotatingArcLayerView()
        view.configure(
            size: size,
            trackColor: trackColor.map { UIColor($0) },
            trackWidth: trackWidth,
            arcColor: UIColor(arcColor),
            arcWidth: arcWidth,
            arcFraction: arcFraction,
            startAngleDegrees: startAngleDegrees,
            duration: duration,
            variableSweep: variableSweep,
            breatheDuration: breatheDuration,
            minArcFraction: minArcFraction,
            maxArcFraction: maxArcFraction
        )
        return view
    }

    func updateUIView(_ uiView: RotatingArcLayerView, context: Context) {
        _ = colorScheme
        uiView.configure(
            size: size,
            trackColor: trackColor.map { UIColor($0) },
            trackWidth: trackWidth,
            arcColor: UIColor(arcColor),
            arcWidth: arcWidth,
            arcFraction: arcFraction,
            startAngleDegrees: startAngleDegrees,
            duration: duration,
            variableSweep: variableSweep,
            breatheDuration: breatheDuration,
            minArcFraction: minArcFraction,
            maxArcFraction: maxArcFraction
        )
    }

    final class RotatingArcLayerView: UIView {
        private let trackLayer = CAShapeLayer()
        private let arcLayer = CAShapeLayer()
        private var configuredSize: CGFloat = 0
        private var configuredStartRadians: Double = -.pi / 2
        private var configuredDuration: CFTimeInterval = PocketIonMotionSpec.ringRotateDuration
        private var configuredVariableSweep: Bool = false
        private var configuredBreatheDuration: CFTimeInterval = PocketIonMotionSpec.ringArcBreatheDuration
        private var configuredMinArcFraction: CGFloat = CGFloat(PocketIonMotionSpec.ringArcMinFraction)
        private var configuredMaxArcFraction: CGFloat = CGFloat(PocketIonMotionSpec.ringArcMaxFraction)
        private var currentTrackColor: UIColor?
        private var currentArcColor: UIColor = .label
        private var lastLaidOutBounds: CGRect = .zero

        override init(frame: CGRect) {
            super.init(frame: frame)
            isUserInteractionEnabled = false
            backgroundColor = .clear
            trackLayer.fillColor = nil
            arcLayer.fillColor = nil
            arcLayer.lineCap = .round
            layer.addSublayer(trackLayer)
            layer.addSublayer(arcLayer)
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) {
            fatalError("init(coder:) has not been implemented")
        }

        override var intrinsicContentSize: CGSize {
            CGSize(width: configuredSize, height: configuredSize)
        }

        func configure(
            size: CGFloat,
            trackColor: UIColor?,
            trackWidth: CGFloat,
            arcColor: UIColor,
            arcWidth: CGFloat,
            arcFraction: CGFloat,
            startAngleDegrees: Double,
            duration: CFTimeInterval,
            variableSweep: Bool = false,
            breatheDuration: CFTimeInterval = PocketIonMotionSpec.ringArcBreatheDuration,
            minArcFraction: CGFloat = CGFloat(PocketIonMotionSpec.ringArcMinFraction),
            maxArcFraction: CGFloat = CGFloat(PocketIonMotionSpec.ringArcMaxFraction)
        ) {
            let sizeChanged = configuredSize != size
            configuredSize = size
            currentTrackColor = trackColor
            currentArcColor = arcColor
            trackLayer.isHidden = (trackColor == nil)
            trackLayer.lineWidth = trackWidth
            arcLayer.lineWidth = arcWidth
            arcLayer.strokeStart = 0
            arcLayer.strokeEnd = arcFraction
            let nextStartRadians = startAngleDegrees * .pi / 180.0
            let timingChanged = configuredStartRadians != nextStartRadians
                || configuredDuration != duration
                || configuredVariableSweep != variableSweep
                || configuredBreatheDuration != breatheDuration
                || configuredMinArcFraction != minArcFraction
                || configuredMaxArcFraction != maxArcFraction
            configuredStartRadians = nextStartRadians
            configuredDuration = duration
            configuredVariableSweep = variableSweep
            configuredBreatheDuration = breatheDuration
            configuredMinArcFraction = minArcFraction
            configuredMaxArcFraction = maxArcFraction
            applyResolvedColors()
            if sizeChanged {
                lastLaidOutBounds = .zero
                invalidateIntrinsicContentSize()
                setNeedsLayout()
            }
            if timingChanged && window != nil {
                arcLayer.removeAnimation(forKey: "spin")
                arcLayer.removeAnimation(forKey: "sweepMorph")
                startSpinAnimationIfNeeded()
            }
        }

        override func layoutSubviews() {
            super.layoutSubviews()
            let rect = bounds.isEmpty
                ? CGRect(x: 0, y: 0, width: configuredSize, height: configuredSize)
                : bounds
            guard rect != lastLaidOutBounds else { return }
            lastLaidOutBounds = rect
            let center = CGPoint(x: rect.midX, y: rect.midY)
            let radius = max(1, (min(rect.width, rect.height) - max(trackLayer.lineWidth, arcLayer.lineWidth)) * 0.5)
            let circlePath = UIBezierPath(
                arcCenter: center,
                radius: radius,
                startAngle: 0,
                endAngle: .pi * 2,
                clockwise: true
            ).cgPath
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            trackLayer.frame = rect
            trackLayer.path = circlePath
            arcLayer.bounds = rect
            arcLayer.position = center
            arcLayer.path = circlePath
            CATransaction.commit()
        }

        override func didMoveToWindow() {
            super.didMoveToWindow()
            if window != nil {
                applyResolvedColors()
                startSpinAnimationIfNeeded()
            } else {
                arcLayer.removeAnimation(forKey: "spin")
                arcLayer.removeAnimation(forKey: "sweepMorph")
            }
        }

        private func applyResolvedColors() {
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            trackLayer.strokeColor = currentTrackColor?.resolvedColor(with: traitCollection).cgColor
            arcLayer.strokeColor = currentArcColor.resolvedColor(with: traitCollection).cgColor
            CATransaction.commit()
        }

        private func startSpinAnimationIfNeeded() {
            if arcLayer.animation(forKey: "spin") == nil {
                let anim = CABasicAnimation(keyPath: "transform.rotation.z")
                anim.fromValue = configuredStartRadians
                anim.toValue = configuredStartRadians + (.pi * 2.0)
                anim.duration = configuredDuration
                anim.repeatCount = .infinity
                anim.isRemovedOnCompletion = false
                arcLayer.add(anim, forKey: "spin")
            }
            if configuredVariableSweep && arcLayer.animation(forKey: "sweepMorph") == nil {
                let morph = CAKeyframeAnimation(keyPath: "strokeEnd")
                morph.values = [configuredMinArcFraction, configuredMaxArcFraction, configuredMinArcFraction]
                morph.keyTimes = [0.0, 0.5, 1.0]
                let ease = CAMediaTimingFunction(controlPoints: 0.45, 0.0, 0.25, 1.0)
                morph.timingFunctions = [ease, ease]
                morph.duration = configuredBreatheDuration
                morph.repeatCount = .infinity
                morph.isRemovedOnCompletion = false
                arcLayer.add(morph, forKey: "sweepMorph")
            }
        }
    }
}
#endif

// MARK: - Glass Nesting Surfaces (Board 002 — Outer Glass, Inner Solid / Glass-on-Glass Fill)

/// Semantic surface tiers inside floating Liquid Glass containers (Board 002 & Board 091):
/// - **Rule**: Never stack a second `.glassEffect()` inside an outer glass sheet or composer.
///   Inner content uses lightweight solid/translucent elevated fills with crisp `1pt` hairlines and
///   zero offscreen shadows so resizing sheets stay at 120fps.
public enum PocketIonGlassNestingRole: Sendable, Equatable {
    /// Grouped card / action tile inside a Liquid Glass sheet (`r=22pt`, `white 7%` dark / `white 92%` light).
    case sheetNestedGroup
    /// Interactive circular or capsule control inside a Liquid Glass sheet (`white 8%` dark / `#0C0D10 6%` light).
    case sheetNestedControl
    /// Glass-on-glass attachment chip inside the floating glass composer (`white 10%` dark / `#0C0D10 6%` light).
    case composerNestedChip
    /// Solid content card on the page canvas (`#131416` dark / `#FFFFFF` light, `1pt` hairline, zero shadow).
    case solidContentCard
}

public struct PocketIonGlassNestedSurfaceModifier<SurfaceShape: InsettableShape>: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    public var role: PocketIonGlassNestingRole
    public var shape: SurfaceShape
    public var isHighlighted: Bool

    public init(
        role: PocketIonGlassNestingRole,
        shape: SurfaceShape,
        isHighlighted: Bool = false
    ) {
        self.role = role
        self.shape = shape
        self.isHighlighted = isHighlighted
    }

    public func body(content: Content) -> some View {
        let isDark = (colorScheme == .dark)
        switch role {
        case .sheetNestedGroup:
            let fill: Color = reduceTransparency
                ? AntigravityTheme.surfaceCard
                : (isDark ? Color.white.opacity(0.07) : Color.white.opacity(0.92))
            let border: Color = isHighlighted
                ? AntigravityTheme.accentPeriwinkle.opacity(isDark ? 0.50 : 0.55)
                : (isDark ? Color.white.opacity(0.08) : AntigravityTheme.glassHairline)
            content
                .background(shape.fill(fill))
                .overlay(shape.strokeBorder(border, lineWidth: isHighlighted ? 1.25 : 1))

        case .sheetNestedControl:
            let fill: Color = reduceTransparency
                ? AntigravityTheme.surfaceWell
                : (isDark ? Color.white.opacity(0.08) : AntigravityTheme.attachmentChipFill)
            let border: Color = isDark ? Color.white.opacity(0.10) : AntigravityTheme.attachmentChipBorder
            content
                .background(shape.fill(fill))
                .overlay(shape.strokeBorder(border, lineWidth: 1))
                .overlay {
                    if isDark && !reduceTransparency {
                        shape
                            .inset(by: 0.75)
                            .strokeBorder(
                                LinearGradient(
                                    colors: [Color.white.opacity(0.08), Color.clear],
                                    startPoint: .top,
                                    endPoint: .bottom
                                ),
                                lineWidth: 0.75
                            )
                    }
                }

        case .composerNestedChip:
            content
                .background(
                    shape.fill(
                        reduceTransparency
                            ? AntigravityTheme.surfaceWell
                            : AntigravityTheme.attachmentChipFill
                    )
                )
                .overlay(
                    shape.strokeBorder(
                        AntigravityTheme.attachmentChipBorder,
                        lineWidth: 1
                    )
                )

        case .solidContentCard:
            // A focused field gets a stronger edge in the text colour; the blue stays with the cursor.
            let border = isHighlighted
                ? AntigravityTheme.inkReading.opacity(0.28)
                : AntigravityTheme.cardBorder
            content
                .background(shape.fill(AntigravityTheme.surfaceCard))
                .overlay(shape.strokeBorder(border, lineWidth: 1))
        }
    }
}

public extension View {
    /// Applies PocketIon v2 Glass Nesting rules (outer floating glass -> inner solid/elevated surface,
    /// zero offscreen shadow overhead for 120fps resizing sheets).
    func pocketIonGlassNestedSurface<S: InsettableShape>(
        _ role: PocketIonGlassNestingRole,
        in shape: S,
        isHighlighted: Bool = false
    ) -> some View {
        modifier(PocketIonGlassNestedSurfaceModifier(role: role, shape: shape, isHighlighted: isHighlighted))
    }
}

/// Content-layer card & Amber Approval card modifier aligned to v2 Obsidian × Porcelain tokens.
/// Uses zero offscreen shadow so cards inside scrolling timelines and resizable sheets stay 120fps.
public struct AntigravityGlassModifier: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme
    public var cornerRadius: CGFloat
    public var isHighlighted: Bool
    public var isAmberWarning: Bool

    public init(
        cornerRadius: CGFloat = PocketIonRadii.card,
        isHighlighted: Bool = false,
        isAmberWarning: Bool = false
    ) {
        self.cornerRadius = cornerRadius
        self.isHighlighted = isHighlighted
        self.isAmberWarning = isAmberWarning
    }

    public func body(content: Content) -> some View {
        let strokeColor: Color = {
            if isAmberWarning {
                return PocketIonAccentSlot.amber.swatchColor.opacity(colorScheme == .dark ? 0.36 : 0.42)
            } else if isHighlighted {
                return PocketIonAccentSlot.ionBlue.swatchColor.opacity(colorScheme == .dark ? 0.45 : 0.55)
            } else {
                return AntigravityTheme.glassHairline
            }
        }()

        let fillOverlay: Color = isAmberWarning
            ? PocketIonAccentSlot.amber.swatchColor.opacity(colorScheme == .dark ? 0.07 : 0.08)
            : Color.clear

        content
            .background(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(AntigravityTheme.surfaceCard)
                    .overlay(
                        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                            .fill(fillOverlay)
                    )
            )
            .overlay(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .strokeBorder(strokeColor, lineWidth: 1)
            )
    }
}

public extension View {
    func antigravityGlass(
        cornerRadius: CGFloat = PocketIonRadii.card,
        isHighlighted: Bool = false,
        isAmberWarning: Bool = false
    ) -> some View {
        modifier(
            AntigravityGlassModifier(
                cornerRadius: cornerRadius,
                isHighlighted: isHighlighted,
                isAmberWarning: isAmberWarning
            )
        )
    }
}

/// Legacy 2×2 four-dot pulsing loading indicator preserved for backward compatibility.
/// New v2 screens should prefer `PocketIonRingSpinner` (Board 154: one brand ring spinner everywhere).
public struct AntigravityFourDotLoadingView: View {
    public var isAnimated: Bool
    public var dotSize: CGFloat
    public var spacing: CGFloat
    public var tint: Color

    private static let phaseOpacities: [[Double]] = [
        [0.36, 0.64, 0.28, 0.92],
        [0.92, 0.36, 0.64, 0.28],
        [0.28, 0.92, 0.36, 0.64],
        [0.64, 0.28, 0.92, 0.36]
    ]

    public init(
        isAnimated: Bool = true,
        dotSize: CGFloat = 4.5,
        spacing: CGFloat = 3.5,
        tint: Color = AntigravityTheme.inkReading
    ) {
        self.isAnimated = isAnimated
        self.dotSize = dotSize
        self.spacing = spacing
        self.tint = tint
    }

    public var body: some View {
        if isAnimated {
            TimelineView(.periodic(from: .now, by: 0.05)) { context in
                let t = context.date.timeIntervalSinceReferenceDate * 5.2
                let phaseOffsets: [Double] = [0.0, .pi * 0.5, .pi * 1.5, .pi]
                let waves = phaseOffsets.map { offset in
                    0.5 + 0.5 * sin(t - offset)
                }
                let opacities = waves.map { 0.18 + 0.82 * $0 }
                let scales = waves.map { CGFloat(0.80 + 0.36 * $0) }
                fourDotGrid(opacities: opacities, scales: scales)
            }
        } else {
            fourDotGrid(opacities: Self.phaseOpacities[0], scales: [1.0, 1.0, 1.0, 1.0])
        }
    }

    private func fourDotGrid(opacities: [Double], scales: [CGFloat]) -> some View {
        VStack(spacing: spacing) {
            HStack(spacing: spacing) {
                Circle()
                    .fill(tint.opacity(opacities[0]))
                    .frame(width: dotSize, height: dotSize)
                    .scaleEffect(scales[0])
                Circle()
                    .fill(tint.opacity(opacities[1]))
                    .frame(width: dotSize, height: dotSize)
                    .scaleEffect(scales[1])
            }
            HStack(spacing: spacing) {
                Circle()
                    .fill(tint.opacity(opacities[2]))
                    .frame(width: dotSize, height: dotSize)
                    .scaleEffect(scales[2])
                Circle()
                    .fill(tint.opacity(opacities[3]))
                    .frame(width: dotSize, height: dotSize)
                    .scaleEffect(scales[3])
            }
        }
        .frame(width: dotSize * 2 + spacing + 2, height: dotSize * 2 + spacing + 2)
    }
}

/// PocketIon v2 Brand Open-Ring Spinner (`ion-arc` — Board 002 & Board 154).
/// Rotates `1000ms` linear while breathing arc length `5/60 ↔ 24/60` (`1400ms ease-in-out`) on the GPU.
/// Under Reduce Motion, stops rotating and softly pulses opacity.
public struct AntigravityRunningArcIndicatorView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    public var isAnimated: Bool
    public var size: CGFloat
    public var tint: Color?

    public init(
        isAnimated: Bool = false,
        size: CGFloat = PocketIonMetrics.Progress.inlineRingSize,
        tint: Color? = nil
    ) {
        self.isAnimated = isAnimated
        self.size = size
        self.tint = tint
    }

    /// The line lies on the edge of the `size` box: half of it is outside.
    public static func lineWidth(size: CGFloat) -> CGFloat {
        max(1.4, size * (PocketIonMetrics.Progress.inlineRingLineWidth / PocketIonMetrics.Progress.inlineRingSize))
    }

    public var body: some View {
        let resolvedStroke = tint ?? AntigravityTheme.brandRingStroke
        let resolvedTrack = tint.map { $0.opacity(0.16) } ?? AntigravityTheme.brandRingTrack
        let strokeWidth = Self.lineWidth(size: size)

        if isAnimated && !reduceMotion {
            AnimatedArcRing(
                size: size,
                trackColor: resolvedTrack,
                arcColor: resolvedStroke,
                strokeWidth: strokeWidth
            )
        } else if isAnimated && reduceMotion {
            ReduceMotionPulsingArcRing(
                size: size,
                trackColor: resolvedTrack,
                arcColor: resolvedStroke,
                strokeWidth: strokeWidth
            )
        } else {
            staticArcRing(
                trackColor: resolvedTrack,
                arcColor: resolvedStroke,
                strokeWidth: strokeWidth,
                angleDegrees: -85.0
            )
        }
    }

    private struct AnimatedArcRing: View {
        let size: CGFloat
        let trackColor: Color
        let arcColor: Color
        let strokeWidth: CGFloat
        @State private var isSpinning: Bool = false

        var body: some View {
            #if canImport(UIKit) && os(iOS)
            CoreAnimationRotatingArcView(
                size: size,
                trackColor: trackColor,
                trackWidth: strokeWidth,
                arcColor: arcColor,
                arcWidth: strokeWidth,
                arcFraction: CGFloat(PocketIonMotionSpec.ringArcMaxFraction),
                startAngleDegrees: -90.0,
                duration: PocketIonMotionSpec.ringRotateDuration,
                variableSweep: true,
                breatheDuration: PocketIonMotionSpec.ringArcBreatheDuration,
                minArcFraction: CGFloat(PocketIonMotionSpec.ringArcMinFraction),
                maxArcFraction: CGFloat(PocketIonMotionSpec.ringArcMaxFraction)
            )
            .frame(width: size, height: size)
            #else
            ZStack {
                Circle()
                    .stroke(trackColor, lineWidth: strokeWidth)
                    .frame(width: size, height: size)
                Circle()
                    .trim(from: 0.0, to: CGFloat(PocketIonMotionSpec.ringArcMaxFraction))
                    .stroke(
                        arcColor,
                        style: StrokeStyle(lineWidth: strokeWidth, lineCap: .round)
                    )
                    .frame(width: size, height: size)
                    .animation(AntigravityMotion.ringRotate(reduceMotion: false)) { content in
                        content.rotationEffect(.degrees(isSpinning ? 270.0 : -90.0))
                    }
            }
            .task {
                isSpinning = true
            }
            #endif
        }
    }

    private struct ReduceMotionPulsingArcRing: View {
        let size: CGFloat
        let trackColor: Color
        let arcColor: Color
        let strokeWidth: CGFloat
        @State private var isDimmed: Bool = false

        var body: some View {
            ZStack {
                Circle()
                    .stroke(trackColor, lineWidth: strokeWidth)
                    .frame(width: size, height: size)
                Circle()
                    .trim(from: 0.0, to: 0.30)
                    .stroke(
                        arcColor,
                        style: StrokeStyle(lineWidth: strokeWidth, lineCap: .round)
                    )
                    .frame(width: size, height: size)
                    .rotationEffect(.degrees(-85.0))
                    .opacity(isDimmed ? PocketIonMotionSpec.stepSegmentPulseMinOpacity : 1.0)
            }
            .onAppear {
                withAnimation(AntigravityMotion.ringRotate(reduceMotion: true)) {
                    isDimmed = true
                }
            }
        }
    }

    private func staticArcRing(
        trackColor: Color,
        arcColor: Color,
        strokeWidth: CGFloat,
        angleDegrees: Double
    ) -> some View {
        ZStack {
            Circle()
                .stroke(trackColor, lineWidth: strokeWidth)
                .frame(width: size, height: size)
            Circle()
                .trim(from: 0.0, to: 0.28)
                .stroke(
                    arcColor,
                    style: StrokeStyle(lineWidth: strokeWidth, lineCap: .round)
                )
                .frame(width: size, height: size)
                .rotationEffect(.degrees(angleDegrees))
        }
    }
}

/// Minimal open-arc rotating spinner aligned with Board 154's brand ring timing.
public struct AntigravityThinSpinnerView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    public var isAnimated: Bool
    public var size: CGFloat
    public var lineWidth: CGFloat
    public var tint: Color

    public init(
        isAnimated: Bool = true,
        size: CGFloat = PocketIonMetrics.Progress.inlineRingSize,
        lineWidth: CGFloat = PocketIonMetrics.Progress.inlineRingLineWidth,
        tint: Color = AntigravityTheme.brandRingStroke
    ) {
        self.isAnimated = isAnimated
        self.size = size
        self.lineWidth = lineWidth
        self.tint = tint
    }

    public var body: some View {
        if isAnimated && !reduceMotion {
            AnimatedSpinnerArc(size: size, lineWidth: lineWidth, tint: tint)
        } else {
            spinnerArc(angleDegrees: -90.0)
        }
    }

    private struct AnimatedSpinnerArc: View {
        let size: CGFloat
        let lineWidth: CGFloat
        let tint: Color
        @State private var isSpinning: Bool = false

        var body: some View {
            #if canImport(UIKit) && os(iOS)
            CoreAnimationRotatingArcView(
                size: size,
                trackColor: tint.opacity(0.16),
                trackWidth: lineWidth,
                arcColor: tint,
                arcWidth: lineWidth,
                arcFraction: CGFloat(PocketIonMotionSpec.ringArcMaxFraction),
                startAngleDegrees: -90.0,
                duration: PocketIonMotionSpec.ringRotateDuration,
                variableSweep: true,
                breatheDuration: PocketIonMotionSpec.ringArcBreatheDuration,
                minArcFraction: CGFloat(PocketIonMotionSpec.ringArcMinFraction),
                maxArcFraction: CGFloat(PocketIonMotionSpec.ringArcMaxFraction)
            )
            .frame(width: size, height: size)
            #else
            ZStack {
                Circle()
                    .stroke(tint.opacity(0.16), lineWidth: lineWidth)
                    .frame(width: size, height: size)
                Circle()
                    .trim(from: 0.0, to: CGFloat(PocketIonMotionSpec.ringArcMaxFraction))
                    .stroke(
                        tint,
                        style: StrokeStyle(lineWidth: lineWidth, lineCap: .round)
                    )
                    .frame(width: size, height: size)
                    .animation(AntigravityMotion.ringRotate(reduceMotion: false)) { content in
                        content.rotationEffect(.degrees(isSpinning ? 270.0 : -90.0))
                    }
            }
            .task {
                isSpinning = true
            }
            #endif
        }
    }

    private func spinnerArc(angleDegrees: Double) -> some View {
        ZStack {
            Circle()
                .stroke(tint.opacity(0.16), lineWidth: lineWidth)
                .frame(width: size, height: size)
            Circle()
                .trim(from: 0.0, to: 0.34)
                .stroke(
                    tint,
                    style: StrokeStyle(lineWidth: lineWidth, lineCap: .round)
                )
                .frame(width: size, height: size)
                .rotationEffect(.degrees(angleDegrees))
        }
    }
}

/// Floating top-center capsule pill overlaid over the chat viewport while loading historical or older messages.
/// First only a ring, then `title`, and Retry (`onRetry`) once it takes very long.
public struct AntigravityFloatingLoadingPill: View {
    public var title: String?
    public var isAnimated: Bool
    public var retryTitle: String
    public var onRetry: (() -> Void)?

    public init(
        title: String?,
        isAnimated: Bool = true,
        retryTitle: String = "",
        onRetry: (() -> Void)? = nil
    ) {
        self.title = title
        self.isAnimated = isAnimated
        self.retryTitle = retryTitle
        self.onRetry = onRetry
    }

    public var body: some View {
        HStack(spacing: PocketIonSpacing.sm) {
            AntigravityRunningArcIndicatorView(
                isAnimated: isAnimated,
                size: PocketIonMetrics.Progress.inlineRingSize
            )
            if let title {
                Text(title)
                    .pocketIonFont(.chrome, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkLabel)
                    .lineLimit(1)
            }
            if let onRetry {
                Button(action: onRetry) {
                    Text(retryTitle)
                        .pocketIonFont(.chrome, maxPointSize: 16)
                        .fontWeight(.semibold)
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .frame(minHeight: PocketIonMetrics.minTouchTargetPt)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-pill-retry")
            }
        }
        .padding(.horizontal, title == nil ? PocketIonSpacing.s8 : PocketIonMetrics.GlassControl.pillHorizontalPadding)
        .frame(height: PocketIonMetrics.GlassControl.diffPillHeight)
        .antigravityLiquidGlass(in: Capsule(), isInteractive: false)
        .fixedSize()
        .accessibilityElement(children: onRetry == nil ? .combine : .contain)
    }
}

/// Minimal leading-aligned shimmering `Working…` indicator paired with the brand open-ring spinner,
/// shared by standalone chat progress rows and live evidence group headers.
public struct AntigravityWorkingIndicatorView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    public var title: String
    public var isAnimated: Bool
    public var showsLeadingIndicator: Bool
    public var fontSize: CGFloat

    public init(
        title: String = "Working…",
        isAnimated: Bool = true,
        showsLeadingIndicator: Bool = true,
        fontSize: CGFloat = 13.5
    ) {
        self.title = title
        self.isAnimated = isAnimated
        self.showsLeadingIndicator = showsLeadingIndicator
        self.fontSize = fontSize
    }

    public var body: some View {
        let baseColor = AntigravityTheme.inkSecondary
        let highlightColor = AntigravityTheme.inkReading
        let effectiveAnimated = isAnimated && !reduceMotion

        HStack(spacing: PocketIonSpacing.xs) {
            if showsLeadingIndicator {
                AntigravityRunningArcIndicatorView(
                    isAnimated: isAnimated,
                    size: PocketIonMetrics.Progress.inlineRingSize
                )
            }
            if effectiveAnimated {
                TimelineView(.periodic(from: .now, by: 0.033)) { context in
                    let cycle = (context.date.timeIntervalSinceReferenceDate / PocketIonMotionSpec.skeletonShimmerDuration)
                        .truncatingRemainder(dividingBy: 1.0)
                    let center = -0.35 + cycle * 1.70
                    let leading = max(0.0, min(1.0, center - 0.28))
                    let middle = max(0.0, min(1.0, center))
                    let trailing = max(0.0, min(1.0, center + 0.28))

                    Text(title)
                        .font(.system(size: fontSize, weight: .regular))
                        .foregroundStyle(baseColor)
                        .overlay {
                            LinearGradient(
                                stops: [
                                    .init(color: baseColor, location: leading),
                                    .init(color: highlightColor, location: middle),
                                    .init(color: baseColor, location: trailing)
                                ],
                                startPoint: .leading,
                                endPoint: .trailing
                            )
                            .mask(
                                Text(title)
                                    .font(.system(size: fontSize, weight: .regular))
                            )
                        }
                        .lineLimit(1)
                        .truncationMode(.tail)
                }
            } else {
                Text(title)
                    .font(.system(size: fontSize, weight: .regular))
                    .foregroundStyle(baseColor)
                    .lineLimit(1)
                    .truncationMode(.tail)
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel(title)
    }
}
