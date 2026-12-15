import SwiftUI
#if os(watchOS)
import WatchKit
#endif

// MARK: - Closed 7-Slot v2 Accent System (`001_v2_Tokens`)

/// Closed 7-slot chromatic accent palette shared across PocketIon v2 (`001_v2_Tokens`, `002_v2_Components`,
/// and Apple Watch Boards `144`–`152`). Every Watch icon badge, status pill, and file badge draws strictly
/// from these 7 semantic slots — zero ad-hoc inline hexes.
public enum WatchIconTone: String, CaseIterable, Sendable {
    /// Online, success, Done ring, Hold-to-Allow fill, added files (`A`), Request Review.
    case emerald
    /// Running agent, progress, Auto, `@mentions`, modified files (`M`).
    case ionBlue
    /// Plans (`Plan v2`), rules, merged, renamed files (`R`).
    case violet
    /// Plugins, skills, MCP.
    case cyan
    /// Needs you, Needs approval, Run command?, Worth a look, Turbo (signal only — never a full button fill).
    case amber
    /// Offline host, Stop, errors, deletions (`D`, `−N`).
    case coral
    /// Cloud (`Always on`), settings, folders, brand mark.
    case neutral

    /// Primary dark-mode surface/accent tint hex (`001_v2_Tokens`).
    public var accentColor: Color {
        switch self {
        case .emerald: return WatchTheme.slotEmerald
        case .ionBlue: return WatchTheme.slotIonBlue
        case .violet: return WatchTheme.slotViolet
        case .cyan: return WatchTheme.slotCyan
        case .amber: return WatchTheme.slotAmber
        case .coral: return WatchTheme.slotCoral
        case .neutral: return WatchTheme.slotNeutral
        }
    }

    /// High-contrast dark-mode glyph & label color (`>= 4.5:1` on dark OLED surfaces).
    public var glyphColor: Color {
        switch self {
        case .emerald: return WatchTheme.slotEmerald
        case .ionBlue: return WatchTheme.slotIonBlue
        case .violet: return WatchTheme.slotVioletGlyph
        case .cyan: return WatchTheme.slotCyan
        case .amber: return WatchTheme.slotAmber
        case .coral: return WatchTheme.slotCoralGlyph
        case .neutral: return WatchTheme.slotNeutral
        }
    }

    public var badgeGradientTop: Color {
        accentColor.opacity(WatchTheme.badgeTintTopOpacity)
    }

    public var badgeGradientBottom: Color {
        accentColor.opacity(WatchTheme.badgeTintBottomOpacity)
    }

    public var badgeBorderColor: Color {
        accentColor.opacity(WatchTheme.badgeBorderOpacity)
    }

    public var pillFillColor: Color {
        accentColor.opacity(WatchTheme.fileBadgeFillOpacity)
    }
}

// MARK: - Centralized Style Configuration SSOT (`WatchTheme`)

/// Single-source-of-truth OLED watchOS v2 design tokens (`001_v2_Tokens`, `002_v2_Components`,
/// `003_v2_App_Icon`, `005_v2_RowSpacing`, and Boards `144`–`152`), preserving legacy IR hex tokens
/// verified by `verification/verify_watch_esdd.py`.
public enum WatchTheme {
    private static func hex(_ value: UInt32, alpha: Double = 1.0) -> Color {
        Color(
            red: Double((value >> 16) & 0xFF) / 255.0,
            green: Double((value >> 8) & 0xFF) / 255.0,
            blue: Double(value & 0xFF) / 255.0,
            opacity: alpha
        )
    }

    // MARK: - v2 Ambient OLED Backdrop (`144`–`152`)
    public static let backdropTop = hex(0x1E2433)
    public static let backdropMid = hex(0x0B0D12)
    public static let canvas = Color.black

    // MARK: - v2 Obsidian Neutrals (`001_v2_Tokens` Dark)
    public static let obsidianCanvas = hex(0x08090A)
    public static let obsidianSurfaceTop = hex(0x1A1B1D)
    public static let obsidianSurface = hex(0x0E0F11)
    public static let obsidianCard = hex(0x131416)
    public static let obsidianBubble = hex(0x18191B)
    public static let obsidianWell = hex(0x1D1E20)
    public static let obsidianCode = hex(0x0B0C0E)

    // MARK: - v2 Watch Translucent Platters & Liquid Glass Chrome (`144`–`152`)
    public static let platterFill = Color.white.opacity(0.11)
    public static let platterFillSubtle = Color.white.opacity(0.08)
    public static let platterFillPressed = Color.white.opacity(0.16)
    public static let platterBorderSubtle = Color.white.opacity(0.09)

    public static let glassTop = Color.white.opacity(0.10)
    public static let glassBottom = Color.white.opacity(0.04)
    public static let glassBorder = Color.white.opacity(0.13)
    public static let glassSpecular = Color.white.opacity(0.20)
    public static let appIconBorder = Color.white.opacity(0.12)
    public static let appIconSpecular = Color.white.opacity(0.14)

    public static let badgeTintTopOpacity: Double = 0.24
    public static let badgeTintBottomOpacity: Double = 0.12
    public static let badgeBorderOpacity: Double = 0.30
    public static let badgeSpecularOpacity: Double = 0.20
    public static let fileBadgeFillOpacity: Double = 0.18

    // MARK: - v2 Closed 7-Slot Accents (`001_v2_Tokens` Dark)
    public static let slotEmerald = hex(0x6FD8A6)
    public static let slotIonBlue = hex(0x8EB4FF)
    public static let slotViolet = hex(0xB794F6)
    public static let slotVioletGlyph = hex(0xC4A9F8)
    public static let slotCyan = hex(0x5FD4E8)
    public static let slotAmber = hex(0xF2B866)
    public static let slotCoral = hex(0xF07167)
    public static let slotCoralGlyph = hex(0xF48A81)
    public static let slotNeutral = hex(0xE8EAEE)

    // MARK: - v2 Text Hierarchy (`001_v2_Tokens`, >= 4.5:1 Contrast Verified)
    public static let v2InkPrimary = hex(0xF4F5F6)
    public static let v2InkGlyph = hex(0xF0F1F4)
    public static let v2InkBody = hex(0xD4D6DA)
    public static let v2InkSecondary = hex(0x9A9CA2)
    public static let v2InkTertiary = hex(0x8B8D93)
    public static let v2InkMuted = hex(0x808288)
    public static let v2InkOnPrimaryCTA = hex(0x08090A)
    public static let v2RingTrack = Color(red: 240.0 / 255.0, green: 241.0 / 255.0, blue: 244.0 / 255.0, opacity: 0.16)

    // MARK: - Legacy ESDD IR Tokens (Retained 1:1 for `verify_watch_esdd.py` & Phase 2 compatibility)
    public static let card = hex(0x1C1C1F)
    public static let cardOffline = hex(0x121214)
    public static let cardSelectedDevice = hex(0x1A2435)
    public static let cardWorthALook = hex(0x1E1A14)
    public static let elevatedButton = hex(0x26262B)
    public static let topChromeCircle = hex(0x292929)
    public static let iconTileBlue = hex(0x1F2735)
    public static let iconTileGreen = hex(0x12261C)
    public static let iconTileRed = hex(0x2C1719)
    public static let countTile = hex(0x2E2E34)

    public static let accentPeriwinkle = hex(0x8DB8FF)
    public static let inkOnPeriwinkle = hex(0x0A1A33)
    public static let amber = hex(0xF2B866)
    public static let amberHalo = hex(0x473B2D)
    public static let amberSubtitle = hex(0xE3CFA8)
    public static let inkOnAmber = hex(0x2A1A00)
    public static let emerald = hex(0x6FD8A6)
    public static let coralRed = hex(0xF59595)
    public static let ringTrack = hex(0x2A3244)

    public static let inkPrimary = hex(0xF1F1F3)
    public static let inkBody = hex(0xE2E2E6)
    public static let inkSecondary = hex(0xA0A0AA)
    public static let inkMuted = hex(0x8E8E98)
    public static let inkSubtlePill = hex(0xC2C2CA)

    // MARK: - Legacy Geometry Aliases (Forward to `WatchMetrics`)
    public static let horizontalInset: CGFloat = WatchMetrics.legacyHorizontalInset
    public static let topChromeDiameter: CGFloat = WatchMetrics.legacyTopChromeDiameter
    public static let bottomControlHeight: CGFloat = WatchMetrics.legacyBottomControlHeight
    public static let cardCornerRadius: CGFloat = WatchMetrics.legacyCardCornerRadius
    public static let topSafeInsetCompact: CGFloat = WatchMetrics.topSafeInsetCompact
    public static let topSafeInsetWithRightChrome: CGFloat = WatchMetrics.topSafeInsetWithRightChrome
    public static let bottomBezelInset: CGFloat = WatchMetrics.bottomBezelInset
}

// MARK: - Centralized Typography Scale (`WatchTypography`)

/// Fast-to-tweak watchOS v2 typography SSOT matching `001_v2_Tokens` and Watch Boards `144`–`152`.
public enum WatchTypography {
    public static let navTitle = Font.system(size: 15, weight: .semibold)
    public static let screenTitle = Font.system(size: 15, weight: .bold)
    public static let pageEyebrow = Font.system(size: 12.5, weight: .semibold)
    public static let rowTitle = Font.system(size: 14.5, weight: .semibold)
    public static let rowSubtitle = Font.system(size: 12.5, weight: .regular)
    public static let cardTitle = Font.system(size: 14.5, weight: .bold)
    public static let cardHeader = Font.system(size: 13, weight: .semibold)
    public static let body = Font.system(size: 13.5, weight: .regular)
    public static let bullet = Font.system(size: 13, weight: .regular)
    public static let cta = Font.system(size: 14, weight: .semibold)
    public static let secondaryAction = Font.system(size: 13, weight: .semibold)
    public static let glassPill = Font.system(size: 13, weight: .semibold)
    public static let meta = Font.system(size: 12.5, weight: .regular)
    public static let metaCompact = Font.system(size: 12, weight: .regular)
    public static let voiceTargetCaption = Font.system(size: 11.5, weight: .regular)
    public static let voiceTargetTitle = Font.system(size: 13.5, weight: .semibold)
    public static let voiceTranscript = Font.system(size: 14, weight: .regular)
    public static let groupRow = Font.system(size: 13, weight: .regular)
    public static let groupRowBold = Font.system(size: 13, weight: .semibold)
    public static let groupCount = Font.system(size: 13, weight: .medium)
    public static let toast = Font.system(size: 11.5, weight: .semibold)

    public static let monoCommand = Font.system(size: 11.5, weight: .regular, design: .monospaced)
    public static let monoFileName = Font.system(size: 12, weight: .regular, design: .monospaced)
    public static let monoStats = Font.system(size: 12.5, weight: .regular, design: .monospaced)
    public static let monoDelta = Font.system(size: 11, weight: .regular, design: .monospaced)
    public static let monoComplication = Font.system(size: 13, weight: .semibold, design: .monospaced)
    public static let fileLetter = Font.system(size: 10.5, weight: .bold)

    public static let bodyLineSpacing: CGFloat = 2.0
    public static let codeLineSpacing: CGFloat = 2.0
}

// MARK: - Centralized Geometry, Spacing & Row Rhythm SSOT (`WatchMetrics`)

/// Unified spacing, capsule, icon badge, and row rhythm metrics (`002_v2_Components`, `003_v2_App_Icon`,
/// `005_v2_RowSpacing`, and Watch Boards `144`–`152`). Baseline: Apple Watch Series 10 46mm (`208×248pt`).
public enum WatchMetrics {
    // Baseline viewport
    public static let baselineWidth: CGFloat = 208
    public static let baselineHeight: CGFloat = 248

    // Horizontal & vertical insets
    public static let listHorizontalInset: CGFloat = 8
    public static let contentHorizontalInset: CGFloat = 12
    public static let chromeHorizontalInset: CGFloat = 14
    public static let topBarTopOffset: CGFloat = 10
    public static let topSafeInsetCompact: CGFloat = 22
    public static let topSafeInsetWithRightChrome: CGFloat = 34
    public static let bottomBezelInset: CGFloat = 12

    // Vertical stack rhythm
    public static let listStackGap: CGFloat = 6
    public static let contentStackGap: CGFloat = 8
    public static let detailStackGap: CGFloat = 10
    public static let bottomActionGap: CGFloat = 6
    public static let bulletGap: CGFloat = 3
    public static let scrollBottomClearanceWithCTA: CGFloat = 60
    public static let scrollBottomClearanceList: CGFloat = 14

    // Top bar & Liquid Glass chrome (`144`–`151`)
    public static let topBarHeight: CGFloat = 32
    public static let glassCircleDiameter: CGFloat = 32
    public static let glassCircleIconSize: CGFloat = 16
    public static let glassPillHeight: CGFloat = 30
    public static let glassPillHorizontalPadding: CGFloat = 10
    public static let glassPillDotSize: CGFloat = 7
    public static let glassPillSpacing: CGFloat = 7
    public static let navTitleLeadingGap: CGFloat = 10

    // Capsule Icon Badges (`002`, `145`, `146`, `149`)
    public static let badgeStandardWidth: CGFloat = 30
    public static let badgeStandardHeight: CGFloat = 26
    public static let badgeStandardIconSize: CGFloat = 14
    public static let badgeCompactWidth: CGFloat = 26
    public static let badgeCompactHeight: CGFloat = 22
    public static let badgeCompactIconSize: CGFloat = 12

    // Cross-platform 005 Row Rhythm reference (iOS 34pt lead slot / 62pt divider)
    public static let sharedRowLeadSlotWidth: CGFloat = 34
    public static let sharedRowLeadGap: CGFloat = 12
    public static let sharedRowDividerInset: CGFloat = 62

    // Watch Row & Platter Geometry (`144`, `145`, `146`, `150`, `151`)
    public static let sessionRowMinHeight: CGFloat = 54
    public static let deviceRowMinHeight: CGFloat = 52
    public static let compactFileRowMinHeight: CGFloat = 30
    public static let platterCornerRadius: CGFloat = 18
    public static let contentCardCornerRadius: CGFloat = 16
    public static let codeWellCornerRadius: CGFloat = 10
    public static let sessionRowHorizontalPadding: CGFloat = 10
    public static let sessionRowVerticalPadding: CGFloat = 8
    public static let deviceRowLeadingPadding: CGFloat = 8
    public static let deviceRowTrailingPadding: CGFloat = 12
    public static let rowLeadGap: CGFloat = 9
    public static let compactRowGap: CGFloat = 8
    public static let inlineCardHorizontalPadding: CGFloat = 12
    public static let inlineCardVerticalPadding: CGFloat = 10
    public static let fileGroupHorizontalPadding: CGFloat = 10
    public static let fileGroupVerticalPadding: CGFloat = 4
    public static let codeWellHorizontalPadding: CGFloat = 8
    public static let codeWellVerticalPadding: CGFloat = 6

    // Badges, dots & checkmarks
    public static let fileLetterDiameter: CGFloat = 18
    public static let worthALookDotSize: CGFloat = 6
    public static let trailingCheckmarkSize: CGFloat = 14
    public static let trailingChevronSize: CGFloat = 12

    // Buttons & CTAs (`146`–`152`)
    public static let primaryCTAHeight: CGFloat = 40
    public static let compactCTAHeight: CGFloat = 34
    public static let primaryCTAIconSize: CGFloat = 14
    public static let secondaryTextButtonHeight: CGFloat = 28
    public static let secondaryTextButtonPaddingH: CGFloat = 6
    public static let secondaryActionGap: CGFloat = 22
    public static let voiceActionDiameter: CGFloat = 42
    public static let voiceActionGap: CGFloat = 18
    public static let voiceCancelIconSize: CGFloat = 16
    public static let voiceSendIconSize: CGFloat = 18
    public static let holdConfirmDuration: TimeInterval = 0.85

    // Voice Waveform (`152`)
    public static let voiceWaveformHeight: CGFloat = 40
    public static let voiceBarWidth: CGFloat = 4
    public static let voiceBarGap: CGFloat = 4
    public static let voiceBarCornerRadius: CGFloat = 2
    public static let voiceWaveformBaselineHeights: [CGFloat] = [8, 16, 26, 34, 22, 30, 14, 24, 10, 18, 6]
    public static let voiceWaveformBaselineOpacities: [Double] = [0.5, 0.7, 1.0, 1.0, 0.9, 1.0, 0.7, 0.9, 0.6, 0.8, 0.5]

    // Brand Mark & watchOS Icon (`003`, `144`, `146`, `147`, `148`)
    public static let markListSize: CGFloat = 24
    public static let markHeaderRingSize: CGFloat = 18
    public static let markStrokeRatio: CGFloat = 2.2 / 24.0
    public static let watchAppIconGlyphRatio: CGFloat = 0.56
    public static let appIconTileSize: CGFloat = 20
    public static let appIconTileCornerRadius: CGFloat = 6

    // Legacy geometry constants (used by unmigrated views during Stage 1/2)
    public static let legacyHorizontalInset: CGFloat = 6
    public static let legacyTopChromeDiameter: CGFloat = 30
    public static let legacyBottomControlHeight: CGFloat = 34
    public static let legacyCardCornerRadius: CGFloat = 14
}

// MARK: - Canonical Spacing Scale (`v2-ds-standard`)

/// Canonical v2 spacing scale (`2 · 4 · 6 · 8 · 10 · 12 · 14 · 16 · 20 · 24 · 28 · 32 · 40 · 48 pt`).
public enum WatchSpacing {
    public static let xxs: CGFloat = 2
    public static let xs: CGFloat = 4
    public static let sm: CGFloat = 6
    public static let md: CGFloat = 8
    public static let mdPlus: CGFloat = 10
    public static let lg: CGFloat = 12
    public static let lgPlus: CGFloat = 14
    public static let xl: CGFloat = 16
    public static let xxl: CGFloat = 20
    public static let xxxl: CGFloat = 24
    public static let section: CGFloat = 28
    public static let bar: CGFloat = 32
    public static let cta: CGFloat = 40
    public static let touch: CGFloat = 48
}

// MARK: - Centralized Motion Curves & Timings SSOT (`WatchMotion`, `v2-ds-standard` & Boards `153`–`160`)

/// All v2 Apple spring curves and Reduce Motion fallbacks aligned 1:1 to `v2-ds-standard` & Boards `153`–`160`.
public enum WatchMotion {
    // v2-ds-standard · Sheets & Popovers (`153`)
    public static let sheetSpring = Animation.spring(response: 0.35, dampingFraction: 0.86)
    public static let popoverSpring = Animation.spring(response: 0.30, dampingFraction: 0.82)
    public static let scrimFadeDuration: Double = 0.25
    public static let rowStaggerDelay: Double = 0.03
    public static let rowRiseOffset: CGFloat = 8

    // 154 · Loading & Progress
    public static let loadingShowDelay: Double = 0.30
    public static let loadingMinVisibleDuration: Double = 0.50
    public static let ringSpinDuration: Double = 1.0
    public static let ringBreatheDuration: Double = 1.4
    public static let skeletonShimmerDuration: Double = 1.2
    public static let stepSegmentPulseDuration: Double = 1.6
    public static let doneCheckDrawDuration: Double = 0.22

    // 155 · Page Transitions
    public static let pagePushSpring = Animation.spring(response: 0.35, dampingFraction: 1.0)
    public static let drawerSpring = Animation.spring(response: 0.32, dampingFraction: 0.90)

    // v2-ds-standard · Live Status & Alert Expansion (`156`)
    public static let alertExpandSpring = Animation.spring(response: 0.45, dampingFraction: 0.78)
    public static let statusDotFadeDuration: Double = 0.15
    public static let numericRollDuration: Double = 0.25

    // v2-ds-standard · Expand & Collapse (`157`)
    public static let expandSpring = Animation.spring(response: 0.32, dampingFraction: 0.90)
    public static let collapseSpring = Animation.spring(response: 0.24, dampingFraction: 1.0)
    public static let chevronRotateDuration: Double = 0.20
    public static let revealedContentFadeDuration: Double = 0.18

    // v2-ds-standard · Composer & Action Morphs (`158`)
    public static let composerHeightSpring = Animation.spring(response: 0.25, dampingFraction: 1.0)
    public static let chipInsertSpring = Animation.spring(response: 0.30, dampingFraction: 0.80)
    public static let sendLiftSpring = Animation.spring(response: 0.35, dampingFraction: 0.85)
    public static let actionMorphDuration: Double = 0.16

    // 159 · Voice Input
    public static let voiceMorphSpring = Animation.spring(response: 0.30, dampingFraction: 0.85)
    public static let voiceStopSpring = Animation.spring(response: 0.25, dampingFraction: 1.0)
    public static let voiceWordFadeDuration: Double = 0.12
    public static let voiceWaveformFPS: Double = 30.0

    // v2-ds-standard · Selection & Tactile Press (`160`)
    public static let selectionMoveSpring = Animation.spring(response: 0.35, dampingFraction: 0.86)
    public static let pressSpring = Animation.spring(response: 0.20, dampingFraction: 1.0)
    public static let pressScale: CGFloat = 0.965
    public static let checkDrawDuration: Double = 0.17

    // v2-ds-standard · Reduce Motion fallback (cross-fade 0.2s, no scale or slide)
    public static let reduceMotionFadeDuration: Double = 0.20
    public static let reduceMotionCrossfade = Animation.easeOut(duration: reduceMotionFadeDuration)

    public static func adaptive(_ animation: Animation, reduceMotion: Bool) -> Animation {
        reduceMotion ? reduceMotionCrossfade : animation
    }
}

// MARK: - watchOS Haptics Helper

public enum WatchHaptics {
    public static func click() {
        #if os(watchOS)
        WKInterfaceDevice.current().play(.click)
        #endif
    }

    public static func start() {
        #if os(watchOS)
        WKInterfaceDevice.current().play(.start)
        #endif
    }

    public static func directionUp() {
        #if os(watchOS)
        WKInterfaceDevice.current().play(.directionUp)
        #endif
    }

    public static func success() {
        #if os(watchOS)
        WKInterfaceDevice.current().play(.success)
        #endif
    }

    public static func notification() {
        #if os(watchOS)
        WKInterfaceDevice.current().play(.notification)
        #endif
    }

    public static func failure() {
        #if os(watchOS)
        WKInterfaceDevice.current().play(.failure)
        #endif
    }
}

// MARK: - Shared Watch Chrome Components (Preserved Public API)

/// Circular top-bar button (`#292929` dark chrome or `#8DB8FF` periwinkle CTA).
public struct WatchCircleChromeButton: View {
    public let systemName: String
    public var foreground: Color = WatchTheme.inkPrimary
    public var background: Color = WatchTheme.topChromeCircle
    public var diameter: CGFloat = WatchTheme.topChromeDiameter
    public var iconSize: CGFloat = 13.5
    public var accessibilityId: String? = nil
    public var action: () -> Void

    public init(
        systemName: String,
        foreground: Color = WatchTheme.inkPrimary,
        background: Color = WatchTheme.topChromeCircle,
        diameter: CGFloat = WatchTheme.topChromeDiameter,
        iconSize: CGFloat = 13.5,
        accessibilityId: String? = nil,
        action: @escaping () -> Void
    ) {
        self.systemName = systemName
        self.foreground = foreground
        self.background = background
        self.diameter = diameter
        self.iconSize = iconSize
        self.accessibilityId = accessibilityId
        self.action = action
    }

    public var body: some View {
        Button(action: {
            WatchHaptics.click()
            action()
        }) {
            Image(systemName: systemName)
                .font(.system(size: iconSize, weight: .semibold))
                .foregroundStyle(foreground)
                .frame(width: diameter, height: diameter)
                .background(Circle().fill(background))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(accessibilityId ?? systemName)
    }
}

/// Top navigation bar with circular `<` back button and aligned bold title (`W03`, `W04`, `W05`, `W06`).
public struct WatchNavigationHeader: View {
    public let title: String
    public var onBack: () -> Void

    public init(title: String, onBack: @escaping () -> Void) {
        self.title = title
        self.onBack = onBack
    }

    public var body: some View {
        HStack(spacing: WatchMetrics.contentStackGap) {
            WatchCircleChromeButton(
                systemName: "chevron.left",
                accessibilityId: "watch.nav.back",
                action: onBack
            )
            Text(title)
                .font(WatchTypography.navTitle)
                .foregroundStyle(WatchTheme.v2InkPrimary)
                .lineLimit(1)
                .truncationMode(.tail)
            Spacer(minLength: 0)
        }
        .padding(.leading, WatchMetrics.listHorizontalInset)
        .padding(.trailing, 46)
        .padding(.top, WatchTheme.topSafeInsetCompact)
        .padding(.bottom, 2)
    }
}

/// Animated running-arc progress ring respecting Reduce Motion (`154_Loading`).
public struct WatchRunningArcView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    public var size: CGFloat = 15
    public var lineWidth: CGFloat = 2.2
    public var isAnimated: Bool = true
    public var tint: Color = WatchTheme.accentPeriwinkle
    public var trackColor: Color = WatchTheme.ringTrack

    public init(
        size: CGFloat = 15,
        lineWidth: CGFloat = 2.2,
        isAnimated: Bool = true,
        tint: Color = WatchTheme.accentPeriwinkle,
        trackColor: Color = WatchTheme.ringTrack
    ) {
        self.size = size
        self.lineWidth = lineWidth
        self.isAnimated = isAnimated
        self.tint = tint
        self.trackColor = trackColor
    }

    public var body: some View {
        if isAnimated && !reduceMotion {
            TimelineView(.periodic(from: .now, by: 1.0 / 30.0)) { context in
                let t = context.date.timeIntervalSinceReferenceDate
                let angle = (t / WatchMotion.ringSpinDuration * 360.0)
                    .truncatingRemainder(dividingBy: 360.0)
                let breathePhase = (sin(t * 2.0 * .pi / WatchMotion.ringBreatheDuration) + 1.0) * 0.5
                let trimEnd = 0.14 + breathePhase * 0.28
                ring(degrees: angle - 135.0, trimEnd: trimEnd, opacity: 1.0)
            }
        } else if isAnimated && reduceMotion {
            TimelineView(.periodic(from: .now, by: 0.1)) { context in
                let t = context.date.timeIntervalSinceReferenceDate
                let pulse = 0.55 + 0.45 * ((sin(t * 2.0 * .pi / WatchMotion.stepSegmentPulseDuration) + 1.0) * 0.5)
                ring(degrees: -135.0, trimEnd: 0.34, opacity: pulse)
            }
        } else {
            ring(degrees: -135.0, trimEnd: 0.34, opacity: 1.0)
        }
    }

    private func ring(degrees: Double, trimEnd: CGFloat, opacity: Double) -> some View {
        ZStack {
            Circle()
                .stroke(trackColor, lineWidth: lineWidth)
                .frame(width: size, height: size)
            Circle()
                .trim(from: 0.0, to: trimEnd)
                .stroke(
                    tint,
                    style: StrokeStyle(lineWidth: lineWidth, lineCap: .round)
                )
                .frame(width: size, height: size)
                .rotationEffect(.degrees(degrees))
                .opacity(opacity)
        }
    }
}

/// Amber glowing approval dot (`#F2B866` inside `#473B2D` halo).
public struct WatchAmberHaloDot: View {
    public init() {}

    public var body: some View {
        ZStack {
            Circle()
                .fill(WatchTheme.amberHalo)
                .frame(width: 16, height: 16)
            Circle()
                .fill(WatchTheme.amber)
                .frame(width: 8.5, height: 8.5)
        }
    }
}

/// Compact PocketIon brand badge rendered in Watch notification headers (`147`, `148`, `003`).
public struct WatchBrandGlyphView: View {
    public var size: CGFloat = WatchMetrics.appIconTileSize

    public init(size: CGFloat = WatchMetrics.appIconTileSize) {
        self.size = size
    }

    public var body: some View {
        WatchAppIconTile(size: size)
    }
}

/// WatchOS 11+ Double Tap primary action shortcut modifier (safe across watchOS versions).
public struct WatchPrimaryDoubleTapModifier: ViewModifier {
    public var enabled: Bool

    public init(enabled: Bool = true) {
        self.enabled = enabled
    }

    public func body(content: Content) -> some View {
        #if os(watchOS)
        if enabled {
            content.handGestureShortcut(.primaryAction)
        } else {
            content
        }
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
