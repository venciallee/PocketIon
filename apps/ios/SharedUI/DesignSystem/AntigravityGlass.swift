import AntigravityData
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
        internal let arcLayer = CAShapeLayer()
        private var configuredSize: CGFloat = 0
        private var configuredStartRadians: Double = -.pi / 2
        private var configuredDuration: CFTimeInterval = PocketIonMotionSpec.ringRotateDuration
        private var configuredVariableSweep: Bool = false
        private var configuredBreatheDuration: CFTimeInterval = PocketIonMotionSpec.ringArcBreatheDuration
        private var configuredMinArcFraction: CGFloat = CGFloat(PocketIonMotionSpec.ringArcMinFraction)
        private var configuredMaxArcFraction: CGFloat = CGFloat(PocketIonMotionSpec.ringArcMaxFraction)
        private var configuredIsAnimated: Bool = true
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
            registerForTraitChanges([UITraitUserInterfaceStyle.self]) { (self: Self, _) in
                self.applyResolvedColors()
            }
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
            maxArcFraction: CGFloat = CGFloat(PocketIonMotionSpec.ringArcMaxFraction),
            isAnimated: Bool = true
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
                || configuredIsAnimated != isAnimated
            configuredStartRadians = nextStartRadians
            configuredDuration = duration
            configuredVariableSweep = variableSweep
            configuredBreatheDuration = breatheDuration
            configuredMinArcFraction = minArcFraction
            configuredMaxArcFraction = maxArcFraction
            configuredIsAnimated = isAnimated
            applyResolvedColors()
            if sizeChanged {
                lastLaidOutBounds = .zero
                invalidateIntrinsicContentSize()
                setNeedsLayout()
            }
            if !isAnimated {
                stopAnimations()
                CATransaction.begin()
                CATransaction.setDisableActions(true)
                arcLayer.transform = CATransform3DMakeRotation(CGFloat(nextStartRadians), 0, 0, 1)
                CATransaction.commit()
            } else {
                if timingChanged {
                    stopAnimations()
                    CATransaction.begin()
                    CATransaction.setDisableActions(true)
                    arcLayer.transform = CATransform3DIdentity
                    CATransaction.commit()
                }
                if window != nil {
                    startSpinAnimationIfNeeded()
                }
            }
        }

        func stopAnimations() {
            arcLayer.removeAnimation(forKey: "spin")
            arcLayer.removeAnimation(forKey: "sweepMorph")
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
                if configuredIsAnimated {
                    startSpinAnimationIfNeeded()
                }
            } else {
                stopAnimations()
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
    /// What is added to a message, inside the glass composer (`white 10%` dark / `#0C0D10 6%` light, no border).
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
        let shownTitle = title.flatMap { $0.isEmpty ? nil : $0 }
        let isRingOnly = shownTitle == nil && onRetry == nil
        let minSize = PocketIonMetrics.Button.compactHeight

        HStack(spacing: PocketIonSpacing.sm) {
            PocketIonRingSpinner(isAnimated: isAnimated, size: PocketIonSpec.Ring.inline)
            if let shownTitle {
                Text(shownTitle)
                    .pocketIonFont(.subheadSemibold, maxPointSize: 16)
                    .foregroundStyle(AntigravityTheme.inkLabel)
                    .lineLimit(1)
                    // The name of a computer can be long. Its end tells two of them apart, and Retry keeps its place.
                    .truncationMode(.middle)
            }
            if let onRetry {
                Button(action: onRetry) {
                    Text(retryTitle)
                        .pocketIonFont(.subheadSemibold, maxPointSize: 16)
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .lineLimit(1)
                        .frame(
                            minWidth: PocketIonMetrics.minTouchTargetPt,
                            minHeight: PocketIonMetrics.minTouchTargetPt
                        )
                        .contentShape(Rectangle())
                }
                .buttonStyle(AntigravityTactileButtonStyle())
                .fixedSize()
                .accessibilityIdentifier("btn-pill-retry")
            }
        }
        .padding(.horizontal, isRingOnly ? 0 : PocketIonMetrics.GlassControl.pillHorizontalPadding)
        .frame(minWidth: minSize, minHeight: minSize)
        .antigravityLiquidGlass(in: Capsule(), isInteractive: false)
        .accessibilityElement(children: onRetry == nil ? .combine : .contain)
    }
}
