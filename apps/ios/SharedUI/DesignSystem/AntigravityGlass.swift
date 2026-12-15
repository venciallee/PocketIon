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
            variableSweep: variableSweep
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
            variableSweep: variableSweep
        )
    }

    final class RotatingArcLayerView: UIView {
        private let trackLayer = CAShapeLayer()
        private let arcLayer = CAShapeLayer()
        private var configuredSize: CGFloat = 0
        private var configuredStartRadians: Double = -.pi / 2
        private var configuredDuration: CFTimeInterval = 1.0
        private var configuredVariableSweep: Bool = false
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
            variableSweep: Bool = false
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
            configuredStartRadians = nextStartRadians
            configuredDuration = duration
            configuredVariableSweep = variableSweep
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
                morph.values = [0.14, 0.62, 0.14]
                morph.keyTimes = [0.0, 0.5, 1.0]
                let ease = CAMediaTimingFunction(controlPoints: 0.45, 0.05, 0.55, 0.95)
                morph.timingFunctions = [ease, ease]
                morph.duration = configuredDuration
                morph.repeatCount = .infinity
                morph.isRemovedOnCompletion = false
                arcLayer.add(morph, forKey: "sweepMorph")
            }
        }
    }
}
#endif

/// Liquid Glass container & Amber Approval card modifiers matching the 13 official iOS UE screens.
public struct AntigravityGlassModifier: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme
    public var cornerRadius: CGFloat
    public var isHighlighted: Bool
    public var isAmberWarning: Bool

    public init(cornerRadius: CGFloat = 24, isHighlighted: Bool = false, isAmberWarning: Bool = false) {
        self.cornerRadius = cornerRadius
        self.isHighlighted = isHighlighted
        self.isAmberWarning = isAmberWarning
    }

    public func body(content: Content) -> some View {
        let strokeColor: Color = {
            if isAmberWarning {
                return AntigravityTheme.statusWaiting.opacity(colorScheme == .dark ? 0.36 : 0.45)
            } else if isHighlighted {
                return AntigravityTheme.accentPeriwinkle.opacity(colorScheme == .dark ? 0.45 : 0.55)
            } else {
                return AntigravityTheme.glassHairline
            }
        }()

        let fillOverlay: Color = isAmberWarning
            ? AntigravityTheme.statusWaiting.opacity(colorScheme == .dark ? 0.07 : 0.08)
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
            .shadow(
                color: colorScheme == .light ? AntigravityTheme.glassShadow : .clear,
                radius: colorScheme == .light ? 8 : 0,
                x: 0,
                y: colorScheme == .light ? 2 : 0
            )
    }
}

public extension View {
    func antigravityGlass(
        cornerRadius: CGFloat = 24,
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

/// Authentic Antigravity Desktop 2×2 four-dot pulsing loading indicator (`::`) shown on active/running
/// conversation rows and streaming status bars.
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
                // Clockwise 2x2 order: top-left (0), top-right (1), bottom-right (3), bottom-left (2)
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

/// Precision monochrome variable-length silver arc indicator (Pure Obsidian Monochrome).
public struct AntigravityRunningArcIndicatorView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    public var isAnimated: Bool
    public var size: CGFloat

    public init(isAnimated: Bool = false, size: CGFloat = 14) {
        self.isAnimated = isAnimated
        self.size = size
    }

    public var body: some View {
        if isAnimated && !reduceMotion {
            AnimatedArcRing(size: size)
        } else {
            arcRing(angleDegrees: -85.0)
        }
    }

    private struct AnimatedArcRing: View {
        let size: CGFloat
        @State private var isSpinning: Bool = false

        var body: some View {
            let trackWidth = max(1.3, size * (1.45 / 14.0))
            let arcWidth = max(1.45, size * (1.55 / 14.0))
            #if canImport(UIKit) && os(iOS)
            CoreAnimationRotatingArcView(
                size: size,
                trackColor: AntigravityTheme.ringTrack,
                trackWidth: trackWidth,
                arcColor: AntigravityTheme.inkReading.opacity(0.92),
                arcWidth: arcWidth,
                arcFraction: 0.34,
                startAngleDegrees: -85.0,
                duration: 1.35,
                variableSweep: true
            )
            .frame(width: size, height: size)
            #else
            ZStack {
                Circle()
                    .stroke(AntigravityTheme.ringTrack, lineWidth: trackWidth)
                    .frame(width: size, height: size)
                Circle()
                    .trim(from: 0.0, to: 0.34)
                    .stroke(
                        AntigravityTheme.inkReading.opacity(0.92),
                        style: StrokeStyle(lineWidth: arcWidth, lineCap: .round)
                    )
                    .frame(width: size, height: size)
                    .animation(.linear(duration: 1.35).repeatForever(autoreverses: false)) { content in
                        content.rotationEffect(.degrees(isSpinning ? 275.0 : -85.0))
                    }
            }
            .task {
                isSpinning = true
            }
            #endif
        }
    }

    private func arcRing(angleDegrees: Double) -> some View {
        let trackWidth = max(1.3, size * (1.45 / 14.0))
        let arcWidth = max(1.45, size * (1.55 / 14.0))
        return ZStack {
            Circle()
                .stroke(AntigravityTheme.ringTrack, lineWidth: trackWidth)
                .frame(width: size, height: size)
            Circle()
                .trim(from: 0.0, to: 0.34)
                .stroke(
                    AntigravityTheme.inkReading.opacity(0.92),
                    style: StrokeStyle(lineWidth: arcWidth, lineCap: .round)
                )
                .frame(width: size, height: size)
                .rotationEffect(.degrees(angleDegrees))
        }
    }
}

/// Minimal open-arc rotating spinner matching the official Antigravity mobile history loading pill.
public struct AntigravityThinSpinnerView: View {
    public var isAnimated: Bool
    public var size: CGFloat
    public var lineWidth: CGFloat
    public var tint: Color

    public init(
        isAnimated: Bool = true,
        size: CGFloat = 13.5,
        lineWidth: CGFloat = 1.6,
        tint: Color = AntigravityTheme.inkSecondary
    ) {
        self.isAnimated = isAnimated
        self.size = size
        self.lineWidth = lineWidth
        self.tint = tint
    }

    public var body: some View {
        if isAnimated {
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
                trackColor: nil,
                trackWidth: lineWidth,
                arcColor: tint,
                arcWidth: lineWidth,
                arcFraction: 0.68,
                startAngleDegrees: -90.0,
                duration: 0.95
            )
            .frame(width: size, height: size)
            #else
            Circle()
                .trim(from: 0.0, to: 0.68)
                .stroke(
                    tint,
                    style: StrokeStyle(lineWidth: lineWidth, lineCap: .round)
                )
                .frame(width: size, height: size)
                .animation(.linear(duration: 0.95).repeatForever(autoreverses: false)) { content in
                    content.rotationEffect(.degrees(isSpinning ? 270.0 : -90.0))
                }
                .task {
                    isSpinning = true
                }
            #endif
        }
    }

    private func spinnerArc(angleDegrees: Double) -> some View {
        Circle()
            .trim(from: 0.0, to: 0.68)
            .stroke(
                tint,
                style: StrokeStyle(lineWidth: lineWidth, lineCap: .round)
            )
            .frame(width: size, height: size)
            .rotationEffect(.degrees(angleDegrees))
    }
}

/// Floating top-center capsule pill overlaid over the chat viewport while loading historical or older messages.
public struct AntigravityFloatingLoadingPill: View {
    @Environment(\.colorScheme) private var colorScheme
    public var title: String
    public var isAnimated: Bool

    public init(
        title: String,
        isAnimated: Bool = true
    ) {
        self.title = title
        self.isAnimated = isAnimated
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: 14, style: .continuous)
        let fill = colorScheme == .dark
            ? AntigravityTheme.surfacePill.opacity(0.96)
            : AntigravityTheme.surfaceCard.opacity(0.97)
        let stroke = colorScheme == .dark
            ? Color.white.opacity(0.12)
            : Color.black.opacity(0.10)
        let shadowColor = colorScheme == .dark
            ? Color.black.opacity(0.36)
            : Color.black.opacity(0.10)

        HStack(spacing: 8) {
            AntigravityThinSpinnerView(
                isAnimated: isAnimated,
                size: 13.5,
                lineWidth: 1.6,
                tint: AntigravityTheme.inkSecondary
            )
            Text(title)
                .font(.system(size: 13.5, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkLabel.opacity(0.86))
                .lineLimit(1)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 8)
        .background(shape.fill(fill))
        .overlay(shape.strokeBorder(stroke, lineWidth: 1))
        .shadow(
            color: shadowColor,
            radius: colorScheme == .dark ? 10 : 8,
            x: 0,
            y: colorScheme == .dark ? 4 : 3
        )
        .fixedSize()
        .accessibilityElement(children: .combine)
    }
}

/// Minimal leading-aligned shimmering `Working…` indicator paired with the periwinkle running arc,
/// shared by standalone chat progress rows and live evidence group headers.
public struct AntigravityWorkingIndicatorView: View {
    @Environment(\.colorScheme) private var colorScheme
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
        let baseColor = colorScheme == .dark
            ? Color(red: 0.54, green: 0.55, blue: 0.58)
            : Color(red: 0.44, green: 0.46, blue: 0.50)
        let highlightColor = colorScheme == .dark
            ? Color(red: 0.96, green: 0.96, blue: 0.97)
            : Color(red: 0.04, green: 0.05, blue: 0.09)
        let effectiveAnimated = isAnimated && !reduceMotion

        HStack(spacing: 6) {
            if showsLeadingIndicator {
                AntigravityRunningArcIndicatorView(isAnimated: effectiveAnimated, size: 14)
            }
            if effectiveAnimated {
                TimelineView(.periodic(from: .now, by: 0.033)) { context in
                    let cycle = (context.date.timeIntervalSinceReferenceDate / 1.5)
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


