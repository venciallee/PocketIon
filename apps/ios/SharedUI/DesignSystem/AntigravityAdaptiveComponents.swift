import AntigravityData
import SwiftUI

/// How a button answers the finger: it gets a little smaller and fainter and springs back.
/// A row, a card or a picture takes `.buttonStyle(.pocketIonRow)`: it only gets fainter. The values are in `PocketIonSpec.Press`.
public struct AntigravityTactileButtonStyle: ButtonStyle {
    private let feedback: PressFeedback

    public init(_ feedback: PressFeedback = .button) {
        self.feedback = feedback
    }

    /// Only the buttons inside the composer bring numbers of their own.
    public init(pressedScale: CGFloat, pressedOpacity: Double) {
        self.init(PressFeedback(scale: pressedScale, opacity: pressedOpacity))
    }

    public func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .modifier(PocketIonPressLook(feedback: feedback, isPressed: configuration.isPressed))
    }
}

/// Glass of iOS 26 answers the finger by itself. Without it, and with Reduce Transparency, a glass button is pressed
/// like every other one.
struct AntigravityLiquidGlassPressButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    func makeBody(configuration: Configuration) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *), !reduceTransparency {
            configuration.label
        } else {
            pressedLabel(configuration)
        }
        #else
        pressedLabel(configuration)
        #endif
    }

    private func pressedLabel(_ configuration: Configuration) -> some View {
        configuration.label
            .modifier(PocketIonPressLook(feedback: .button, isPressed: configuration.isPressed))
    }
}

private struct PocketIonPressLook: ViewModifier {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.pocketIonHoldsPress) private var holdsPress

    let feedback: PressFeedback
    let isPressed: Bool

    func body(content: Content) -> some View {
        content
            .scaleEffect(feedback.scale(isPressed: isPressed || holdsPress, reduceMotion: reduceMotion))
            .opacity(feedback.opacity(isPressed: isPressed || holdsPress))
            .animation(AntigravityMotion.pressFeedback(reduceMotion: reduceMotion), value: isPressed)
    }
}

extension EnvironmentValues {
    /// A press that stays. Only the gallery of button parts sets it, to show and to measure one.
    @Entry var pocketIonHoldsPress = false
}

/// Version-adaptive modal sheet presentation modifier:
/// - **iOS 26+ (`Liquid Glass`)**: Preserves Apple's native floating inset Liquid Glass sheet
///   background at partial detents (which automatically transitions to opaque at `.large`).
/// - **iOS 18–25 / Reduce Transparency**: Applies clean rounded sheet geometry (`PocketIonRadii.sheet`)
///   with an adaptive frosted or solid fallback surface.
public struct AntigravityAdaptiveSheetModifier: ViewModifier {
    @Environment(\.antigravityDesignProfile) private var profile

    public var detents: Set<PresentationDetent>
    public var cornerRadius: CGFloat
    public var dragIndicator: Visibility
    public var fallbackBackground: Color
    public var disableDuoVerticalBar: Bool
    public var duoPlacement: AntigravityDuoSheetPlacement

    public init(
        detents: Set<PresentationDetent>,
        cornerRadius: CGFloat = PocketIonRadii.sheet,
        dragIndicator: Visibility = .visible,
        fallbackBackground: Color = AntigravityTheme.surfaceSheet,
        disableDuoVerticalBar: Bool = true,
        duoPlacement: AntigravityDuoSheetPlacement = .automatic
    ) {
        self.detents = detents
        self.cornerRadius = cornerRadius
        self.dragIndicator = dragIndicator
        self.fallbackBackground = fallbackBackground
        self.disableDuoVerticalBar = disableDuoVerticalBar
        self.duoPlacement = duoPlacement
    }

    public func body(content: Content) -> some View {
        let base = content
            .presentationDetents(detents)
            .presentationDragIndicator(dragIndicator)
            .presentationCornerRadius(cornerRadius)
            .antigravityDuoSheetBehavior(
                disableVerticalBar: disableDuoVerticalBar,
                placement: duoPlacement
            )

        if profile.usesNativeGlassSheetBackdrop {
            base
        } else if profile.reduceTransparency {
            base.presentationBackground(fallbackBackground)
        } else {
            base.presentationBackground {
                ZStack {
                    Rectangle().fill(.ultraThinMaterial)
                    fallbackBackground.opacity(0.86)
                }
            }
        }
    }
}

public extension View {
    /// Applies PocketIon's version-adaptive native sheet styling (Liquid Glass on iOS 26+,
    /// frosted translucent sheet on iOS 18–25, solid surface when Reduce Transparency is enabled).
    func antigravityAdaptiveSheet(
        detents: Set<PresentationDetent> = [.medium, .large],
        cornerRadius: CGFloat = PocketIonRadii.sheet,
        dragIndicator: Visibility = .visible,
        fallbackBackground: Color = AntigravityTheme.surfaceSheet,
        disableDuoVerticalBar: Bool = true,
        duoPlacement: AntigravityDuoSheetPlacement = .automatic
    ) -> some View {
        modifier(
            AntigravityAdaptiveSheetModifier(
                detents: detents,
                cornerRadius: cornerRadius,
                dragIndicator: dragIndicator,
                fallbackBackground: fallbackBackground,
                disableDuoVerticalBar: disableDuoVerticalBar,
                duoPlacement: duoPlacement
            )
        )
    }

    /// Adaptive inner background for native modal sheets: stays transparent on iOS 26+ so the
    /// system's Liquid Glass sheet surface shines through, and falls back to `fallbackColor`
    /// on iOS 18–25 or non-sheet preview contexts.
    @ViewBuilder
    func antigravitySheetContentBackground(
        isPresentedAsNativeSheet: Bool,
        fallbackColor: Color = AntigravityTheme.surfaceSheet
    ) -> some View {
        modifier(
            AntigravitySheetContentBackgroundModifier(
                isPresentedAsNativeSheet: isPresentedAsNativeSheet,
                fallbackColor: fallbackColor
            )
        )
    }
}

private struct AntigravitySheetContentBackgroundModifier: ViewModifier {
    @Environment(\.antigravityDesignProfile) private var profile
    var isPresentedAsNativeSheet: Bool
    var fallbackColor: Color

    func body(content: Content) -> some View {
        if isPresentedAsNativeSheet && profile.usesNativeGlassSheetBackdrop {
            content.background(Color.clear)
        } else {
            content.background(fallbackColor.ignoresSafeArea())
        }
    }
}

/// Reusable sliding-pill segmented control driven by `matchedGeometryEffect` and
/// `AntigravityMotion.selectionPill`, with automatic haptic selection feedback.
public struct AntigravitySegmentedPill<Option: Hashable>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Namespace private var pillNamespace

    public let options: [Option]
    public let selected: Option
    public let minItemHeight: CGFloat
    public let trackBackground: Color
    public let cornerRadius: CGFloat
    public let label: (Option) -> String
    public let accessibilityId: (Option) -> String
    public let onSelect: (Option) -> Void

    public init(
        options: [Option],
        selected: Option,
        minItemHeight: CGFloat = 34,
        trackBackground: Color = AntigravityTheme.surfaceSegmentedTrack,
        cornerRadius: CGFloat = 13,
        label: @escaping (Option) -> String,
        accessibilityId: @escaping (Option) -> String,
        onSelect: @escaping (Option) -> Void
    ) {
        self.options = options
        self.selected = selected
        self.minItemHeight = minItemHeight
        self.trackBackground = trackBackground
        self.cornerRadius = cornerRadius
        self.label = label
        self.accessibilityId = accessibilityId
        self.onSelect = onSelect
    }

    public var body: some View {
        HStack(spacing: PocketIonSpacing.s2) {
            ForEach(options, id: \.self) { option in
                let isSelected = (option == selected)
                Button {
                    guard option != selected else { return }
                    AntigravityHaptics.selection()
                    withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                        onSelect(option)
                    }
                } label: {
                    Text(label(option))
                        .pocketIonFont(.footnote, maxPointSize: 16)
                        .fontWeight(isSelected ? .semibold : .medium)
                        .foregroundStyle(isSelected ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                        .frame(maxWidth: .infinity, minHeight: minItemHeight)
                        .background {
                            if isSelected {
                                RoundedRectangle(cornerRadius: max(8, cornerRadius - 3), style: .continuous)
                                    .fill(AntigravityTheme.surfaceActiveTabSlot)
                                    .overlay(
                                        RoundedRectangle(cornerRadius: max(8, cornerRadius - 3), style: .continuous)
                                            .strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1)
                                    )
                                    .matchedGeometryEffect(id: "activeSegmentPill", in: pillNamespace)
                            }
                        }
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier(accessibilityId(option))
                .accessibilityAddTraits(isSelected ? .isSelected : [])
            }
        }
        .padding(3)
        .background(
            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                .fill(trackBackground)
        )
    }
}

/// Semantic tone for floating top notice / toast banners.
public enum PocketIonNoticeTone: Sendable, Equatable {
    case warning
    case error
    case info
    case success

    public var accentSlot: PocketIonAccentSlot {
        switch self {
        case .warning: return .amber
        case .error: return .coral
        case .info: return .ionBlue
        case .success: return .emerald
        }
    }

    public var systemImage: String {
        switch self {
        case .warning: return "exclamationmark.triangle.fill"
        case .error: return "xmark.octagon.fill"
        case .info: return "info.circle.fill"
        case .success: return "checkmark.circle.fill"
        }
    }
}

/// Auto-dismissing floating notice toast positioned cleanly below top navigation bars so page
/// titles, back buttons, and header actions remain unobstructed.
///
/// - Uses version-adaptive floating chrome (iOS 26 Liquid Glass, iOS 18–25 frosted material, solid
///   accessible surface when Reduce Transparency is enabled).
/// - Stays visible long enough to read multi-line error/compatibility notices (`6.0s` by default),
///   then auto-dismisses cleanly while still supporting immediate tap-to-close or upward swipe.
public struct AntigravityTopNoticeBanner: View {
    public static let defaultAutoDismissSeconds: Double = 6.0
    public static let defaultTopBarClearancePt: CGFloat = 60.0

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var dragOffsetY: CGFloat = 0

    public var message: String
    public var revision: UInt64
    public var tone: PocketIonNoticeTone
    public var autoDismissSeconds: Double
    public var dismissAccessibilityLabel: String
    public var actionTitle: String?
    public var onAction: (() -> Void)?
    public var onDismiss: () -> Void
    public var onAutoDismiss: (UInt64) -> Void

    public init(
        message: String,
        revision: UInt64,
        tone: PocketIonNoticeTone = .warning,
        autoDismissSeconds: Double = AntigravityTopNoticeBanner.defaultAutoDismissSeconds,
        dismissAccessibilityLabel: String = "Dismiss",
        actionTitle: String? = nil,
        onAction: (() -> Void)? = nil,
        onDismiss: @escaping () -> Void,
        onAutoDismiss: ((UInt64) -> Void)? = nil
    ) {
        self.message = message
        self.revision = revision
        self.tone = tone
        self.autoDismissSeconds = autoDismissSeconds
        self.dismissAccessibilityLabel = dismissAccessibilityLabel
        self.actionTitle = actionTitle
        self.onAction = onAction
        self.onDismiss = onDismiss
        self.onAutoDismiss = onAutoDismiss ?? { _ in onDismiss() }
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
        let borderOpacity: Double = colorScheme == .dark ? 0.36 : 0.42
        let slot = tone.accentSlot

        HStack(alignment: .center, spacing: 10) {
            Image(systemName: tone.systemImage)
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(slot.glyphColor)
                .accessibilityHidden(true)

            Text(message)
                .pocketIonFont(.caption, maxPointSize: 16)
                .fontWeight(.medium)
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(3)
                .fixedSize(horizontal: false, vertical: true)

            Spacer(minLength: PocketIonSpacing.xxs)

            if let actionTitle, let onAction {
                PocketIonCapsuleButton(actionTitle, role: .secondary, size: .compact, action: onAction)
            }

            Button {
                AntigravityHaptics.softImpact()
                onDismiss()
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 12, weight: .bold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(width: 28, height: 28)
                    .contentShape(Circle())
            }
            .buttonStyle(AntigravityTactileButtonStyle())
            .accessibilityLabel(dismissAccessibilityLabel)
            .accessibilityIdentifier("btn-dismiss-compat-notice")
        }
        .padding(.horizontal, PocketIonSpacing.md)
        .padding(.vertical, 10)
        .antigravitySurface(.floatingChrome, in: shape)
        .overlay(
            shape
                .strokeBorder(slot.swatchColor.opacity(borderOpacity), lineWidth: 1)
        )
        .offset(y: dragOffsetY)
        .gesture(
            DragGesture(minimumDistance: 8)
                .onChanged { value in
                    let dy = value.translation.height
                    if dy < 0 {
                        dragOffsetY = dy
                    } else {
                        dragOffsetY = min(12, dy * 0.25)
                    }
                }
                .onEnded { value in
                    let shouldDismiss = value.translation.height < -24
                        || value.predictedEndTranslation.height < -48
                    if shouldDismiss {
                        AntigravityHaptics.softImpact()
                        onDismiss()
                    } else {
                        withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                            dragOffsetY = 0
                        }
                    }
                }
        )
        .onChange(of: revision) { _, _ in
            dragOffsetY = 0
        }
        .task(id: revision) {
            let targetRevision = revision
            guard autoDismissSeconds > 0 else { return }
            try? await Task.sleep(for: .seconds(autoDismissSeconds))
            guard !Task.isCancelled else { return }
            onAutoDismiss(targetRevision)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("banner-compatibility-notice")
    }
}

public typealias PocketIonTopNoticeBanner = AntigravityTopNoticeBanner

// MARK: - PocketIon Unified Icon Standard (iOS 26 Liquid Glass Tinted Capsule — Board 001 & 002)

/// Closed 7-slot semantic tone set for PocketIon's standard `34×28pt` Liquid Glass capsule icon badges.
/// Bridges 1:1 to Stage 1 `PocketIonAccentSlot` while preserving all legacy v1 case names
/// (`.indigo` → `.violet`, `.teal` → `.cyan`, `.obsidian` → `.neutral`).
public enum AntigravityIconTone: Sendable, Equatable, Hashable {
    case emerald
    case indigo
    case teal
    case amber
    case coral
    case ionBlue
    case obsidian

    /// v2 Board 001 canonical aliases (Violet replaces Indigo; Cyan replaces Teal; Neutral replaces Obsidian).
    public static let violet: AntigravityIconTone = .indigo
    public static let cyan: AntigravityIconTone = .teal
    public static let neutral: AntigravityIconTone = .obsidian

    /// Converts from Stage 1 `PocketIonAccentSlot`.
    public init(slot: PocketIonAccentSlot) {
        switch slot {
        case .emerald: self = .emerald
        case .ionBlue: self = .ionBlue
        case .violet: self = .indigo
        case .cyan: self = .teal
        case .amber: self = .amber
        case .coral: self = .coral
        case .neutral: self = .obsidian
        }
    }

    /// Underlying Stage 1 `PocketIonAccentSlot` SSOT.
    public var accentSlot: PocketIonAccentSlot {
        switch self {
        case .emerald: return .emerald
        case .indigo: return .violet
        case .teal: return .cyan
        case .amber: return .amber
        case .coral: return .coral
        case .ionBlue: return .ionBlue
        case .obsidian: return .neutral
        }
    }

    /// WCAG AA ≥ 4.5:1 foreground color for icon glyphs and badge labels.
    public var tintColor: Color {
        accentSlot.glyphColor
    }

    /// Graphic swatch color for capsule gradient fill and crystal rim border.
    public var swatchColor: Color {
        accentSlot.swatchColor
    }
}

/// PocketIon standard `34×28pt` iOS 26 Liquid Glass Tinted Capsule icon carrier (Board 002).
///
/// Consumes Stage 1 `PocketIonAccentSlot` & `PocketIonMetrics.IconBadge` SSOT with translucent
/// vertical glass tint (`24% → 12%` dark / `16% → 8%` light), `1pt` crystal rim (`30%` dark / `26%` light),
/// subtle top specular highlight (`white 20%` dark / `85%` light), and zero offscreen shadow overhead.
/// Extension-safe (compiled into App, Live Activity, and Share targets).
public struct AntigravityIconBadge<Content: View>: View {
    public let tone: AntigravityIconTone
    private let content: Content

    @Environment(\.colorScheme) private var colorScheme

    public init(
        tone: AntigravityIconTone,
        @ViewBuilder content: () -> Content
    ) {
        self.tone = tone
        self.content = content()
    }

    public init(
        slot: PocketIonAccentSlot,
        @ViewBuilder content: () -> Content
    ) {
        self.tone = AntigravityIconTone(slot: slot)
        self.content = content()
    }

    public var body: some View {
        let slot = tone.accentSlot
        ZStack {
            Capsule()
                .fill(
                    LinearGradient(
                        colors: [
                            slot.badgeTopFill(for: colorScheme),
                            slot.badgeBottomFill(for: colorScheme)
                        ],
                        startPoint: .top,
                        endPoint: .bottom
                    )
                )
            Capsule()
                .strokeBorder(
                    slot.badgeBorderColor(for: colorScheme),
                    lineWidth: PocketIonMetrics.IconBadge.borderLineWidth
                )
            Capsule()
                .inset(by: PocketIonMetrics.IconBadge.specularInset)
                .strokeBorder(
                    LinearGradient(
                        colors: [
                            slot.badgeSpecularTopColor(for: colorScheme),
                            Color.white.opacity(0.0)
                        ],
                        startPoint: .top,
                        endPoint: .bottom
                    ),
                    lineWidth: PocketIonMetrics.IconBadge.specularLineWidth
                )
            content
        }
        .frame(
            width: PocketIonMetrics.IconBadge.width,
            height: PocketIonMetrics.IconBadge.height
        )
    }
}

public extension AntigravityIconBadge where Content == AnyView {
    /// Standard single-glyph SF Symbol badge inside the `34×28pt` Liquid Glass Tinted Capsule.
    init(
        systemName: String,
        tone: AntigravityIconTone,
        symbolSize: CGFloat = PocketIonMetrics.IconBadge.glyphSize,
        symbolWeight: Font.Weight = .semibold
    ) {
        self.init(tone: tone) {
            AnyView(
                Image(systemName: systemName)
                    .font(.system(size: symbolSize, weight: symbolWeight))
                    .foregroundStyle(tone.tintColor)
            )
        }
    }

    /// Stage 1 `PocketIonAccentSlot` convenience initializer for `34×28pt` SF Symbol badges.
    init(
        systemName: String,
        slot: PocketIonAccentSlot,
        symbolSize: CGFloat = PocketIonMetrics.IconBadge.glyphSize,
        symbolWeight: Font.Weight = .semibold
    ) {
        self.init(
            systemName: systemName,
            tone: AntigravityIconTone(slot: slot),
            symbolSize: symbolSize,
            symbolWeight: symbolWeight
        )
    }
}

public typealias PocketIonIconBadge = AntigravityIconBadge
