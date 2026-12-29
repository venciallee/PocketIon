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

public extension View {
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
                    AntigravityHaptics.changed()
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
                                RoundedRectangle(cornerRadius: max(8, cornerRadius - PocketIonSpacing.s2), style: .continuous)
                                    .fill(AntigravityTheme.surfaceActiveTabSlot)
                                    .overlay(
                                        RoundedRectangle(cornerRadius: max(8, cornerRadius - PocketIonSpacing.s2), style: .continuous)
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
        .padding(PocketIonSpacing.s2)
        .background(
            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                .fill(trackBackground)
        )
    }
}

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
