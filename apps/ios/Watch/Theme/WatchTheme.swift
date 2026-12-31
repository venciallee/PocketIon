import AntigravityData
import SwiftUI
#if os(watchOS)
import WatchKit
#endif

// MARK: - Semantic Tone Mapping (Strictly Built on the 9 Watch Kit Colours)

/// Semantic tones for Watch marks, status dots, and file/device tiles.
/// Every tone resolves strictly onto the 9 canonical `WatchTheme` tokens.
public enum WatchIconTone: String, CaseIterable, Sendable {
    /// Connected, done, allowed, added files (`A`).
    case emerald
    /// Syncing, modified/code files (`M`).
    case blue
    /// Needs you, approval required, warnings.
    case amber
    /// Offline, broken, failed, not sent, deletions (`D`).
    case coral
    /// Neutral ink for Cloud, general files, and brand marks.
    case neutral

    public var color: Color {
        switch self {
        case .emerald: return WatchTheme.emerald
        case .blue: return WatchTheme.blue
        case .amber: return WatchTheme.amber
        case .coral: return WatchTheme.coral
        case .neutral: return WatchTheme.ink
        }
    }

    public var tileFill: Color {
        switch self {
        case .neutral: return WatchTheme.platter
        default: return color.opacity(0.18)
        }
    }

    public var tileBorder: Color {
        color.opacity(0.28)
    }
}

// MARK: - Watch v4 Colour Kit (`v2-ds-watch-standard`)

/// Single-source-of-truth Watch v4 colour tokens:
/// 9 canonical colours (`ink`, `soft`, `platter`, `glass`, `backdrop`, `amber`, `emerald`, `coral`, `blue`)
/// plus `v2InkOnPrimaryCTA` for white primary action capsules.
public enum WatchTheme {
    private static func hex(_ value: UInt32, alpha: Double = 1.0) -> Color {
        Color(
            red: Double((value >> 16) & 0xFF) / 255.0,
            green: Double((value >> 8) & 0xFF) / 255.0,
            blue: Double(value & 0xFF) / 255.0,
            opacity: alpha
        )
    }

    // 1. Ink — titles, replies, icons, and the one white action
    public static let ink = hex(0xF4F5F6)

    // 2. Soft — second lines, page names, captions
    public static let soft = hex(0x9A9CA2)

    // 3. Platter — rows, cards, commands (pressed: 16%)
    public static let platter = Color.white.opacity(0.11)
    public static let platterPressed = Color.white.opacity(0.16)
    /// A button that can't be pressed now, and says why.
    static let locked = Color.white.opacity(0.08)
    /// Behind the glyph of a computer or a file.
    public static let tile = Color.white.opacity(WatchKitTokenSpec.tileOpacity)

    // 4. Glass — the control row and Deny (10% -> 4% gradient + crisp border/specular)
    public static let glass = LinearGradient(
        colors: [Color.white.opacity(0.10), Color.white.opacity(0.04)],
        startPoint: .top,
        endPoint: .bottom
    )
    public static let glassBorder = Color.white.opacity(0.13)
    public static let glassSpecular = Color.white.opacity(0.20)

    /// The backdrop behind the control row: the ring around a dot is cut out of it.
    static let backdropEdge = hex(0x1B1E26)
    /// The dot of a state nobody knows yet.
    static let greyDot = hex(0x808288)

    // 5. Backdrop — one gradient, pure black from the middle down (#1E2433 -> #0B0D12 -> #000000)
    public static let backdrop = RadialGradient(
        gradient: Gradient(stops: [
            .init(color: hex(0x1E2433), location: 0.0),
            .init(color: hex(0x0B0D12), location: 0.55),
            .init(color: Color.black, location: 1.0),
        ]),
        center: UnitPoint(x: 0.5, y: 0.0),
        startRadius: 0,
        endRadius: 178
    )

    // 6. Amber — it needs you, only that
    public static let amber = hex(0xF2B866)

    // 7. Emerald — connected, done, allowed
    public static let emerald = hex(0x6FD8A6)

    // 8. Coral — broken, failed, not sent
    public static let coral = hex(0xF48A81)

    // The mark — the same on every platform: its failed dot, and all of it without a connection
    static let markFailedDot = hex(PocketIonSpec.Palette.coralDark)
    static let markGrey = hex(PocketIonSpec.Palette.secondaryDark)

    // 9. Blue — syncing
    public static let blue = hex(0x8EB4FF)

    // Ink on primary white CTA capsules
    public static let v2InkOnPrimaryCTA = hex(0x08090A)
}

// MARK: - Watch v4 Dynamic Type Scale (`WatchTypography`)

/// Three semantic Watch text sizes plus monospace at the smallest size.
/// Every style is >= 12 pt at default on both 44 mm+ and 40–42 mm and scales with Dynamic Type.
public enum WatchTypeStyle: String, CaseIterable, Sendable {
    /// 17 pt (44 mm+) / 16 pt (40–42 mm), scales with `.body`.
    case read
    /// 15 pt (44 mm+) / 14 pt (40–42 mm), scales with `.caption2`.
    case act
    /// 13 pt (44 mm+) / 12 pt (40–42 mm), scales with `.footnote`.
    case glance
    /// 13 pt (44 mm+) / 12 pt (40–42 mm), scales with `.footnote` in monospaced design.
    case mono

    public func baseSize(compact: Bool) -> CGFloat {
        switch self {
        case .read: return compact ? 16 : 17
        case .act: return compact ? 14 : 15
        case .glance, .mono: return compact ? 12 : 13
        }
    }

    public var relativeTextStyle: Font.TextStyle {
        switch self {
        case .read: return .body
        case .act: return .caption2
        case .glance, .mono: return .footnote
        }
    }

    public var defaultWeight: Font.Weight {
        switch self {
        case .read, .act, .glance, .mono: return .regular
        }
    }

    public var design: Font.Design {
        self == .mono ? .monospaced : .default
    }
}

public enum WatchTypography {
    public static var screenWidth: CGFloat {
        #if os(watchOS)
        WKInterfaceDevice.current().screenBounds.width
        #else
        208
        #endif
    }

    /// True on 40–42 mm Apple Watch displays (< 184 pt wide).
    public static var isCompactWatch: Bool { screenWidth < 184 }

    /// How far words may shrink before they are cut. On 40 mm those of 14 pt are then still 12.
    public static let shrink: CGFloat = 0.86

    /// System Dynamic Type fonts for inline `Text` concatenation where a view modifier cannot be applied.
    public static let read = Font.body
    public static let readSemibold = Font.body.weight(.semibold)
    public static let act = Font.caption2
    public static let actSemibold = Font.caption2.weight(.semibold)
    public static let glance = Font.footnote
    public static let glanceSemibold = Font.footnote.weight(.semibold)
    public static let mono = Font.footnote.monospaced()
}

/// Applies one of the 3+mono Watch kit text styles scaled dynamically via `@ScaledMetric(relativeTo:)`.
public struct WatchFontModifier: ViewModifier {
    @ScaledMetric private var scaledSize: CGFloat
    private let weight: Font.Weight
    private let design: Font.Design

    public init(
        _ style: WatchTypeStyle,
        weight: Font.Weight? = nil,
        scale: CGFloat = 1,
        compact: Bool = WatchTypography.isCompactWatch
    ) {
        let base = style.baseSize(compact: compact) * scale
        self._scaledSize = ScaledMetric(wrappedValue: base, relativeTo: style.relativeTextStyle)
        self.weight = weight ?? style.defaultWeight
        self.design = style.design
    }

    public func body(content: Content) -> some View {
        if design == .monospaced {
            content
                .font(.system(size: scaledSize, weight: weight, design: design))
                .tracking(-0.04 * scaledSize)
        } else {
            content.font(.system(size: scaledSize, weight: weight, design: design))
        }
    }
}

/// Where room is short, on the smallest Watches and with large text, a name shrinks a little before it is cut.
private struct WatchShrinkingName: ViewModifier {
    @Environment(\.dynamicTypeSize) private var textSize
    @ScaledMetric(relativeTo: .footnote) private var percent: CGFloat = 100
    /// For a name that has no second line: what is whole at the normal text size is whole at every size.
    let toNormalSize: Bool

    func body(content: Content) -> some View {
        let isShort = WatchTypography.isCompactWatch || textSize.isAccessibilitySize
        let least = isShort ? WatchTypography.shrink : 1
        content.minimumScaleFactor(toNormalSize ? min(least, 100 / max(100, percent)) : least)
    }
}

public extension Image {
    /// A sign in the size the boards draw it. The 12 pt floor is for words.
    func watchSign(_ size: CGFloat, weight: Font.Weight = .semibold) -> some View {
        font(.system(size: size, weight: weight))
    }
}

public extension View {
    func watchShrinkingName(toNormalSize: Bool = false) -> some View { modifier(WatchShrinkingName(toNormalSize: toNormalSize)) }

    /// Applies a Dynamic Type Watch v4 kit text style (`read`, `act`, `glance`, `mono`).
    func watchFont(_ style: WatchTypeStyle, weight: Font.Weight? = nil, scale: CGFloat = 1) -> some View {
        modifier(WatchFontModifier(style, weight: weight, scale: scale))
    }
}

// MARK: - Watch v4 Space & Geometry (`WatchMetrics`)

/// Closed Watch v4 spacing and geometry kit:
/// 4 gaps (`pair`, `sibling`, `padding`, `group`), 2 horizontal edges (`shapeEdge`, `wordEdge`),
/// 3 heights (`control`, `button`, `rowMinHeight`), 2 corners (`platter`, `command`),
/// and pinned frame coordinates (`clockBandY`, `controlRowY`, `contentStartY`).
public enum WatchMetrics {
    // Four gaps
    public static let pair: CGFloat = 4
    public static let sibling: CGFloat = 8
    public static let padding: CGFloat = 12
    public static let group: CGFloat = 16

    // Two horizontal edges
    public static let shapeEdge: CGFloat = 10
    public static let wordEdge: CGFloat = 16

    // Heights
    public static let control: CGFloat = 32
    /// Minimum finger hit target (44x44 pt) for top-row controls while keeping the visual glass 32 pt tall.
    public static let touchTarget: CGFloat = 44
    public static let button: CGFloat = 40
    public static let rowMinHeight: CGFloat = 54

    // Corners (controls & buttons use Capsule)
    public static let platterCorner: CGFloat = 18
    public static let commandCorner: CGFloat = 12

    // Frame band coordinates
    public static let clockBandY = CGFloat(WatchKitTokenSpec.clockBandY)
    public static let controlRowY = CGFloat(WatchKitTokenSpec.controlRowY)
    public static let contentStartY = CGFloat(WatchKitTokenSpec.contentStartY)
    public static let pageNameMaxWidth = CGFloat(WatchKitTokenSpec.pageNameMaxWidth)
    public static let rowMarkGap = CGFloat(WatchKitTokenSpec.rowMarkGap)
    /// Between the two lines of a row. The system's lines are a little taller than the boards'.
    public static let rowLineGap: CGFloat = 1
}

// MARK: - Watch v4 Motion (`WatchMotion`)

/// Closed Watch v4 motion kit: 3 curves (`move`, `leave`, `fade`) + 4 loop/press constants.
public enum WatchMotion {
    public static let move = Animation.spring(response: 0.35, dampingFraction: 0.86)
    public static let leave = Animation.spring(response: 0.24, dampingFraction: 1.0)
    public static let fade = Animation.easeOut(duration: 0.20)

    public static let pressScale: CGFloat = 0.965
    public static let ringSpinDuration: Double = PocketIonSpec.Motion.Ring.turn
    public static let waveformFPS: Double = 30.0
    public static let holdToAllowDuration: TimeInterval = 0.85

    /// Every move degrades cleanly to `fade` when Reduce Motion is enabled.
    public static func adaptive(_ animation: Animation, reduceMotion: Bool) -> Animation {
        reduceMotion ? fade : animation
    }
}

// MARK: - Watch v4 Haptics (`WatchHaptics`)

/// Semantic watchOS haptics:
/// - `notification`: something needs you
/// - `start` / `stop`: recording starts / stops
/// - `click`: progress ticks while holding to allow; finger leaving or re-entering Hold to speak; a switch
/// - `success` / `failure`: allowed, sent / not sent
/// Never on ordinary taps or navigation, and not for a tap that can't work now: that one says why. One per act.
public enum WatchHaptics {
    public static func notification() {
        #if os(watchOS)
        WKInterfaceDevice.current().play(.notification)
        #endif
    }

    public static func start() {
        #if os(watchOS)
        WKInterfaceDevice.current().play(.start)
        #endif
    }

    public static func stop() {
        #if os(watchOS)
        WKInterfaceDevice.current().play(.stop)
        #endif
    }

    public static func click() {
        #if os(watchOS)
        WKInterfaceDevice.current().play(.click)
        #endif
    }

    public static func success() {
        #if os(watchOS)
        WKInterfaceDevice.current().play(.success)
        #endif
    }

    public static func failure() {
        #if os(watchOS)
        WKInterfaceDevice.current().play(.failure)
        #endif
    }
}

// MARK: - WatchOS Double Tap Primary Action Modifier

/// watchOS 11+ Double Tap primary action shortcut modifier.
public struct WatchPrimaryDoubleTapModifier: ViewModifier {
    public var enabled: Bool

    public init(enabled: Bool = true) {
        self.enabled = enabled
    }

    public func body(content: Content) -> some View {
        #if os(watchOS)
        // One view for both states: two would take the button away from under a finger that holds it.
        content.handGestureShortcut(.primaryAction, isEnabled: enabled)
        #else
        content
        #endif
    }
}

public extension View {
    func watchPrimaryDoubleTap(enabled: Bool = true) -> some View {
        modifier(WatchPrimaryDoubleTapModifier(enabled: enabled))
    }
}
