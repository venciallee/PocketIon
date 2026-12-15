import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

// MARK: - 1. Centralized v2 Color Palette SSOT (Board 001 & Board 002)

/// Single Source of Truth for every PocketIon v2 Dark (Obsidian) & Light (Porcelain) color value.
///
/// Design budget: **85% Neutrals / 8% Ion Blue Brand Anchor / 7% Closed 7-Slot Accents**.
/// Every text foreground token is calibrated to pass **WCAG AA ≥ 4.5:1** on its host surface.
/// Extension-safe: zero `UIApplication.shared` usage; compiles cleanly in App, Live Activity, and Share targets.
public enum PocketIonPalette {
    public typealias RGB = AntigravityTheme.RGB

    // MARK: Neutrals (Dark = Obsidian / Light = Porcelain)
    public static let canvasDark = RGB(0x08090A)
    public static let canvasLight = RGB(0xF4F5F7)

    public static let drawerSheetDark = RGB(0x0E0F11)
    public static let drawerSheetLight = RGB(0xF9FAFB)

    public static let cardDark = RGB(0x131416)
    public static let cardLight = RGB(0xFFFFFF)

    public static let bubbleDark = RGB(0x18191B)
    public static let bubbleLight = RGB(0xECEEF1)

    public static let wellDark = RGB(0x1D1E20)
    public static let wellLight = RGB(0xEEF0F3)

    public static let codeDark = RGB(0x0B0C0E)
    public static let codeLight = RGB(0xF6F7F9)

    /// Elevated floating sheet & selected card surfaces (Boards 153 & 160).
    public static let floatingSheetDark = RGB(0x1E1F22, alpha: 0.94)
    public static let floatingSheetLight = RGB(0xF9FAFB, alpha: 0.96)
    public static let selectedModelCardDark = RGB(0x232427)
    public static let selectedModelCardLight = RGB(0xFFFFFF)

    // MARK: Text / Ink Hierarchy (All WCAG AA >= 4.5:1)
    public static let inkDark = RGB(0xF4F5F6)       // 18:1 on #08090A
    public static let inkLight = RGB(0x0C0D10)      // 18:1 on #FFFFFF

    public static let bodyDark = RGB(0xD4D6DA)      // long text
    public static let bodyLight = RGB(0x2A2C31)     // long text

    public static let secondaryDark = RGB(0x8B8D93) // 5.6:1
    public static let secondaryLight = RGB(0x55585F)// 6.5:1

    /// Contrast-fixed muted ink (was `#62646B` / `#7C8496` which failed 4.5:1).
    public static let mutedDark = RGB(0x808288)
    public static let mutedLight = RGB(0x686B72)

    // MARK: Borders, Hairlines & Dividers (Board 002 & Board 005)
    public static let hairlineDark = RGB(white: 1.0, alpha: 0.09)
    public static let hairlineLight = RGB(0x0C0D10, alpha: 0.10)

    public static let tableDividerDark = RGB(white: 1.0, alpha: 0.07)
    public static let tableDividerLight = RGB(0x0C0D10, alpha: 0.08)

    public static let glassBorderDark = RGB(white: 1.0, alpha: 0.13)
    public static let glassBorderLight = RGB(0x0C0D10, alpha: 0.11)

    // MARK: Glass Controls (Board 002 — Floating Layer Only)
    public static let glassFillTopDark = RGB(white: 1.0, alpha: 0.10)
    public static let glassFillBottomDark = RGB(white: 1.0, alpha: 0.04)
    public static let glassFillTopLight = RGB(white: 1.0, alpha: 0.92)
    public static let glassFillBottomLight = RGB(white: 1.0, alpha: 0.72)

    public static let glassSpecularTopDark = RGB(white: 1.0, alpha: 0.20)
    public static let glassSpecularTopLight = RGB(white: 1.0, alpha: 0.95)

    public static let glassShadowDark = RGB(white: 0.0, alpha: 0.22)
    public static let glassShadowLight = RGB(0x0C0D10, alpha: 0.07)

    // MARK: Glass-on-Glass Attachment Chip (Board 002)
    public static let chipFillDark = RGB(white: 1.0, alpha: 0.10)
    public static let chipFillLight = RGB(0x0C0D10, alpha: 0.06)
    public static let chipBorderDark = RGB(white: 1.0, alpha: 0.14)
    public static let chipBorderLight = RGB(0x0C0D10, alpha: 0.10)

    // MARK: Progress, Brand Ring & Switch (Board 002)
    public static let progressTrackDark = RGB(0x242527)
    public static let progressTrackLight = RGB(0xE1E3E8)

    public static let brandRingStrokeDark = RGB(0xF0F1F4)
    public static let brandRingStrokeLight = RGB(0x0B0E17)
    public static let brandRingTrackDark = RGB(0xF0F1F4, alpha: 0.16)
    public static let brandRingTrackLight = RGB(0x0B0E17, alpha: 0.16)

    public static let switchOnGreen = RGB(0x34C77B)

    // MARK: Closed 7 Accent Slots (Board 001 & Board 002)
    // 1. Emerald — Online · success · switches · Request Review
    public static let emeraldDark = RGB(0x6FD8A6)
    public static let emeraldLightSwatch = RGB(0x198754)
    public static let emeraldLightText = RGB(0x157347)

    // 2. Ion Blue — Running agent · progress · Auto · @mentions
    public static let ionBlueDark = RGB(0x8EB4FF)
    public static let ionBlueLight = RGB(0x255CE6)

    // 3. Violet (replaces Indigo) — Plans · rules · merged
    public static let violetDarkSwatch = RGB(0xB794F6)
    public static let violetDarkGlyph = RGB(0xC4A9F8)
    public static let violetLight = RGB(0x7C3AED)

    // 4. Cyan (replaces Teal) — Plugins · skills · MCP
    public static let cyanDark = RGB(0x5FD4E8)
    public static let cyanLight = RGB(0x0E7490)

    // 5. Amber — Needs you · Turbo — signal, never a button fill
    public static let amberDark = RGB(0xF2B866)
    public static let amberLightSwatch = RGB(0xC27A0E)
    public static let amberLightText = RGB(0x8F5600)

    // 6. Coral — Stop · errors · deletions
    public static let coralDarkSwatch = RGB(0xF07167)
    public static let coralDarkGlyph = RGB(0xF48A81)
    public static let coralLightSwatch = RGB(0xCF372E)
    public static let coralLightText = RGB(0xC2352C)

    // 7. Neutral — Settings · folders · brand mark
    public static let neutralSlotDark = RGB(0xE8EAEE)
    public static let neutralSlotLight = RGB(0x161B26)
}

// MARK: - 2. Closed 7-Slot Semantic Accent System (Board 001 & Board 002)

/// Closed 7-slot semantic accent palette for `34×28pt` capsule icon badges, status chips,
/// permission ramp, callouts, and progress dots.
///
/// Strictly separates `swatchColor` (graphic dots, bars, capsule tint base) from `textColor`
/// (WCAG AA >= 4.5:1 foreground text and icon glyphs).
public enum PocketIonAccentSlot: String, Sendable, Equatable, Hashable, CaseIterable {
    /// Online · success · switches · Request Review
    case emerald
    /// Running agent · progress · Auto · @mentions
    case ionBlue
    /// Plans · rules · merged (replaces v1 Indigo)
    case violet
    /// Plugins · skills · MCP (replaces v1 Teal)
    case cyan
    /// Needs you · Turbo — signal only, never a primary button fill
    case amber
    /// Stop · errors · deletions
    case coral
    /// Settings · folders · monochrome brand mark
    case neutral

    /// Graphic / dot / progress-segment / capsule-tint base color.
    public var swatchColor: Color {
        switch self {
        case .emerald:
            return AntigravityTheme.dynamicColor(dark: PocketIonPalette.emeraldDark, light: PocketIonPalette.emeraldLightSwatch)
        case .ionBlue:
            return AntigravityTheme.dynamicColor(dark: PocketIonPalette.ionBlueDark, light: PocketIonPalette.ionBlueLight)
        case .violet:
            return AntigravityTheme.dynamicColor(dark: PocketIonPalette.violetDarkSwatch, light: PocketIonPalette.violetLight)
        case .cyan:
            return AntigravityTheme.dynamicColor(dark: PocketIonPalette.cyanDark, light: PocketIonPalette.cyanLight)
        case .amber:
            return AntigravityTheme.dynamicColor(dark: PocketIonPalette.amberDark, light: PocketIonPalette.amberLightSwatch)
        case .coral:
            return AntigravityTheme.dynamicColor(dark: PocketIonPalette.coralDarkSwatch, light: PocketIonPalette.coralLightSwatch)
        case .neutral:
            return AntigravityTheme.dynamicColor(dark: PocketIonPalette.neutralSlotDark, light: PocketIonPalette.neutralSlotLight)
        }
    }

    /// High-contrast foreground color for text labels and glyphs inside tinted badges (WCAG AA ≥ 4.5:1).
    public var textColor: Color {
        switch self {
        case .emerald:
            return AntigravityTheme.dynamicColor(dark: PocketIonPalette.emeraldDark, light: PocketIonPalette.emeraldLightText)
        case .ionBlue:
            return AntigravityTheme.dynamicColor(dark: PocketIonPalette.ionBlueDark, light: PocketIonPalette.ionBlueLight)
        case .violet:
            return AntigravityTheme.dynamicColor(dark: PocketIonPalette.violetDarkGlyph, light: PocketIonPalette.violetLight)
        case .cyan:
            return AntigravityTheme.dynamicColor(dark: PocketIonPalette.cyanDark, light: PocketIonPalette.cyanLight)
        case .amber:
            return AntigravityTheme.dynamicColor(dark: PocketIonPalette.amberDark, light: PocketIonPalette.amberLightText)
        case .coral:
            return AntigravityTheme.dynamicColor(dark: PocketIonPalette.coralDarkGlyph, light: PocketIonPalette.coralLightText)
        case .neutral:
            return AntigravityTheme.dynamicColor(dark: PocketIonPalette.neutralSlotDark, light: PocketIonPalette.neutralSlotLight)
        }
    }

    /// Alias for `textColor` when rendering SF Symbols / glyphs inside `34×28pt` badges.
    public var glyphColor: Color { textColor }

    /// Top stop of the `34×28pt` vertical glass-tint capsule gradient (`24%` dark / `16%` light).
    public func badgeTopFill(for colorScheme: ColorScheme) -> Color {
        swatchColor.opacity(colorScheme == .dark ? 0.24 : 0.16)
    }

    /// Bottom stop of the `34×28pt` vertical glass-tint capsule gradient (`12%` dark / `8%` light).
    public func badgeBottomFill(for colorScheme: ColorScheme) -> Color {
        swatchColor.opacity(colorScheme == .dark ? 0.12 : 0.08)
    }

    /// `1pt` crystal rim stroke around the `34×28pt` capsule (`30%` dark / `26%` light).
    public func badgeBorderColor(for colorScheme: ColorScheme) -> Color {
        swatchColor.opacity(colorScheme == .dark ? 0.30 : 0.26)
    }

    /// Subtle top inner specular highlight (`white 20%` dark / `white 85%` light).
    public func badgeSpecularTopColor(for colorScheme: ColorScheme) -> Color {
        Color.white.opacity(colorScheme == .dark ? 0.20 : 0.85)
    }

    /// Soft 12% translucent carrier fill (e.g. destructive `Delete` button or status chip).
    public var softCarrierFill: Color {
        swatchColor.opacity(0.12)
    }

    /// v2 3-tier Permission Risk Ramp (Board 001: Request Review → Auto → Turbo).
    public static let permissionRiskRamp: [PocketIonAccentSlot] = [.emerald, .ionBlue, .amber]
}

// MARK: - 3. Typography Scale SSOT (Board 001, Dynamic Type Ready)

/// Centralized v2 typography scale (`SF Pro` & `SF Mono` in app) with Dynamic Type support.
public enum PocketIonTypography {
    public enum Style: String, Sendable, Equatable, Hashable, CaseIterable {
        /// `28pt / Bold (700)` — Screen titles ("Pick up?")
        case title
        /// `17pt / Semibold (600)` — Modal/card headlines ("Run this command?")
        case headline
        /// `15pt / Regular (400)` — Primary reading body ("Plan approved with your 2 comments.")
        case body
        /// `15pt / Semibold (600)` — List row titles, button labels, section leads
        case rowTitle
        /// `14pt / Semibold (600)` — Compact pill chrome (host selector, compact badges)
        case chrome
        /// `13pt / Regular (400)` — Subtitles & metadata ("ledger-svc · main · MacBook Pro")
        case secondary
        /// `13pt / Semibold (600)` — Eyebrows, attachment chip labels, section captions ("Documents")
        case eyebrow
        /// `12.5pt / Regular (400)` — Stream card secondary subtitle & compact captions
        case caption
        /// `12.5pt / Regular (400)` monospaced — Commands, paths, diff stats (`vegeta attack -rate=2000/s`)
        case mono
        /// `12pt / Semibold (600)` — Uppercase micro-headers & group eyebrows
        case microHeader
        /// `11.5pt / Bold (700)` — Compact pill tags (`test`, `推荐`)
        case badge

        public var basePointSize: CGFloat {
            switch self {
            case .title: return 28
            case .headline: return 17
            case .body: return 15
            case .rowTitle: return 15
            case .chrome: return 14
            case .secondary: return 13
            case .eyebrow: return 13
            case .caption: return 12.5
            case .mono: return 12.5
            case .microHeader: return 12
            case .badge: return 11.5
            }
        }

        public var weight: Font.Weight {
            switch self {
            case .title: return .bold
            case .headline: return .semibold
            case .body: return .regular
            case .rowTitle: return .semibold
            case .chrome: return .semibold
            case .secondary: return .regular
            case .eyebrow: return .semibold
            case .caption: return .regular
            case .mono: return .regular
            case .microHeader: return .semibold
            case .badge: return .bold
            }
        }

        public var design: Font.Design {
            self == .mono ? .monospaced : .default
        }

        public var relativeTextStyle: Font.TextStyle {
            switch self {
            case .title: return .title
            case .headline: return .headline
            case .body, .rowTitle: return .body
            case .chrome: return .subheadline
            case .secondary, .eyebrow: return .footnote
            case .caption, .mono, .microHeader: return .caption
            case .badge: return .caption2
            }
        }

        /// Recommended line spacing (pt) aligned to Board 001/005 (`1.30–1.45×` line height).
        public var lineSpacing: CGFloat {
            switch self {
            case .title: return 4
            case .headline: return 3
            case .body: return 5
            case .rowTitle: return 3
            case .chrome: return 2
            case .secondary, .eyebrow: return 3
            case .caption, .mono: return 3
            case .microHeader, .badge: return 1
            }
        }

        /// Fixed baseline font for contexts where layout geometry constrains size (e.g. Live Activity / compact chrome).
        public var fixedFont: Font {
            .system(size: basePointSize, weight: weight, design: design)
        }

        /// Dynamic Type–aware scaled font computed against a live `@ScaledMetric` point size.
        public func font(scaledSize: CGFloat) -> Font {
            .system(size: scaledSize, weight: weight, design: design)
        }
    }
}

/// View modifier applying a Dynamic Type–scaling `PocketIonTypography.Style` (with optional max size cap for chrome).
public struct PocketIonFontModifier: ViewModifier {
    public let style: PocketIonTypography.Style
    public let maxPointSize: CGFloat?

    @ScaledMetric private var scaledSize: CGFloat

    public init(style: PocketIonTypography.Style, maxPointSize: CGFloat? = nil) {
        self.style = style
        self.maxPointSize = maxPointSize
        self._scaledSize = ScaledMetric(wrappedValue: style.basePointSize, relativeTo: style.relativeTextStyle)
    }

    public func body(content: Content) -> some View {
        let resolvedSize = maxPointSize.map { min(scaledSize, $0) } ?? scaledSize
        content.font(style.font(scaledSize: resolvedSize))
    }
}

public extension View {
    /// Applies a centralized PocketIon v2 typographic style with live Dynamic Type scaling.
    func pocketIonFont(
        _ style: PocketIonTypography.Style,
        maxPointSize: CGFloat? = nil
    ) -> some View {
        modifier(PocketIonFontModifier(style: style, maxPointSize: maxPointSize))
    }
}

// MARK: - 4. Spacing & Row Rhythm SSOT (Board 005 — iOS 26 pt)

/// Centralized spacing and grouped-list rhythm tokens matching Board 005 (`005_v2_行间距规范`).
///
/// One lead slot (`34pt`) across every iOS row so text leading edges align on a single vertical
/// axis (`x = 62pt = 16 + 34 + 12`) and no icon ever touches a card edge.
public enum PocketIonSpacing {
    // Micro / Base scale
    public static let xxs: CGFloat = 4
    public static let xs: CGFloat = 6
    public static let sm: CGFloat = 8
    public static let md: CGFloat = 12
    public static let lg: CGFloat = 16
    public static let xl: CGFloat = 20
    public static let xxl: CGFloat = 24

    // Board 005 — iOS Grouped List & Stream Card Row Rhythm
    /// Leading card inset (`16pt`) — icon never touches the card edge.
    public static let rowLeadingInset: CGFloat = 16
    /// Fixed lead slot width (`34pt`) — holds `34×28` badge, centered `16–18pt` bare glyph, or `34×28` file icon capsule.
    public static let rowLeadSlotWidth: CGFloat = 34
    /// Standard lead capsule height (`28pt`).
    public static let rowLeadSlotHeight: CGFloat = 28
    /// Gap between lead slot and text column (`12pt`, never less).
    public static let rowLeadToTextGap: CGFloat = 12
    /// Gap between text column and trailing accessory (`12pt`).
    public static let rowTextToTrailingGap: CGFloat = 12
    /// Trailing inset for standard list rows (`14pt`).
    public static let rowTrailingInset: CGFloat = 14
    /// Trailing inset when a card ends in full-width buttons (`16pt`).
    public static let rowTrailingInsetFullButton: CGFloat = 16
    /// Hairline divider leading inset (`62pt = 16 + 34 + 12`), aligned flush with row text leading edge.
    public static let rowDividerInset: CGFloat = rowLeadingInset + rowLeadSlotWidth + rowLeadToTextGap

    // Row & Card Heights (Board 005)
    public static let listRowHeightSingle: CGFloat = 54
    public static let listRowHeightSubtitle: CGFloat = 60
    public static let streamCardMinHeight: CGFloat = 52
    public static let streamCardVerticalPadding: CGFloat = 10
    public static let cardStackGap: CGFloat = 8

    // Screen & Container Insets
    public static let screenHorizontalPadding: CGFloat = 16
    public static let sectionGap: CGFloat = 20
    public static let floatingSheetOuterInset: CGFloat = 8
    public static let drawerWidthPt: CGFloat = 324
}

// MARK: - 5. Corner Radii SSOT (Boards 001, 002, 153, 158)

public enum PocketIonRadii {
    /// Grouped list cards (`18pt` continuous on iOS).
    public static let card: CGFloat = 18
    /// Expanded multi-line composer card (`22pt` per Board 001).
    public static let composer: CGFloat = 22
    /// Collapsed single-line `50pt` pill composer (`25pt` per Board 002 & 158).
    public static let composerPill: CGFloat = 25
    /// Concentric expanded composer with `10pt` inner padding (`29pt` per Board 158).
    public static let composerExpandedConcentric: CGFloat = 29
    /// Floating modal sheet (`40pt` per Board 001).
    public static let sheet: CGFloat = 40
    /// Floating inset glass sheet (`44pt` per Board 153).
    public static let floatingSheet: CGFloat = 44
    /// Attachment chip (`15pt` for `30pt` height per Board 001 & 002).
    public static let chip: CGFloat = 15
    /// `34×28pt` icon capsule (`14pt`).
    public static let iconBadge: CGFloat = 14
    /// Code / command block well (`12pt` per Board 157).
    public static let codeBlock: CGFloat = 12
    /// Stop button inner square (`3pt` per Board 002).
    public static let stopSquare: CGFloat = 3
    /// Step progress bar segment (`4pt` per Board 002).
    public static let progressSegment: CGFloat = 4
    /// Floating tab bar (`30pt`).
    public static let floatingTabBar: CGFloat = 30
}

// MARK: - 6. Component & Chrome Metrics SSOT (Boards 002, 004, 005)

public enum PocketIonMetrics {
    /// Minimum accessible touch target (`44pt` HIG).
    public static let minTouchTargetPt: CGFloat = 44

    /// `34×28pt` 7-slot Liquid Glass Tinted Capsule Icon Badge (Board 002).
    public enum IconBadge {
        public static let width: CGFloat = 34
        public static let height: CGFloat = 28
        public static let cornerRadius: CGFloat = 14
        public static let glyphSize: CGFloat = 15
        public static let borderLineWidth: CGFloat = 1.0
        public static let specularInset: CGFloat = 0.75
        public static let specularLineWidth: CGFloat = 0.75
    }

    /// Bare glyph centered inside the `34pt` lead slot (Board 005).
    public enum BareLeadGlyph {
        public static let size: CGFloat = 16
        public static let maxSize: CGFloat = 18
        public static let slotWidth: CGFloat = PocketIonSpacing.rowLeadSlotWidth
    }

    /// MIT Material Icon Theme file icon metrics (Board 004 & Board 005).
    public enum FileIcon {
        /// Standard bare file icon glyph size (`18pt` per Board 004).
        public static let glyphPt: CGFloat = 18
        /// Inline/compact chip file icon size (`16pt`).
        public static let compactGlyphPt: CGFloat = 16
        /// Neutral capsule carrier width (`34pt`) × height (`28pt`) per Board 004 & 005.
        public static let capsuleWidth: CGFloat = 34
        public static let capsuleHeight: CGFloat = 28
        public static let capsuleCornerRadius: CGFloat = 14
        public static let capsuleBorderWidth: CGFloat = 1.0
    }

    /// Capsule button heights & dimensions (Board 002).
    public enum Button {
        /// Compact capsule pill CTA (`Create`, `Cancel`, `Delete`).
        public static let pillHeight: CGFloat = 44
        public static let pillHorizontalPadding: CGFloat = 20
        /// Approval dock action buttons (`Deny` 96pt + flexible `Allow`).
        public static let approvalHeight: CGFloat = 46
        public static let approvalDenyWidth: CGFloat = 96
        public static let approvalGap: CGFloat = 8
        /// Full-width primary/destructive CTA minimum height.
        public static let fullWidthHeight: CGFloat = 48
    }

    /// Floating glass top-bar & chrome controls (Board 002).
    public enum GlassControl {
        public static let iconButtonSize: CGFloat = 44
        public static let hostPillHeight: CGFloat = 40
        public static let donePillHeight: CGFloat = 38
        public static let diffPillHeight: CGFloat = 36
        public static let pillHorizontalPadding: CGFloat = 14
        public static let pillContentGap: CGFloat = 7
        public static let statusDotDiameter: CGFloat = 8
        public static let borderLineWidth: CGFloat = 1.0
        public static let darkShadowRadius: CGFloat = 14
        public static let darkShadowY: CGFloat = 4
        public static let lightShadowRadius: CGFloat = 12
        public static let lightShadowY: CGFloat = 3
    }

    /// Glass-on-glass attachment chip inside composer (Board 002).
    public enum AttachmentChip {
        public static let height: CGFloat = 30
        public static let cornerRadius: CGFloat = 15
        public static let leadingPadding: CGFloat = 8
        public static let trailingPadding: CGFloat = 6
        public static let contentGap: CGFloat = 5
        public static let removeButtonSize: CGFloat = 20
        public static let removeGlyphSize: CGFloat = 11
    }

    /// 3-part floating glass composer (`+ │ text │ one action`) (Board 002 & Board 158).
    public enum Composer {
        public static let pillHeight: CGFloat = 50
        public static let pillCornerRadius: CGFloat = 25
        public static let expandedCornerRadius: CGFloat = 22
        public static let expandedConcentricCornerRadius: CGFloat = 29
        public static let expandedInnerPadding: CGFloat = 10
        public static let plusSlotWidth: CGFloat = 42
        public static let actionSlotSize: CGFloat = 38
        public static let stopWellSize: CGFloat = 40
        public static let stopSquareSize: CGFloat = 12
        public static let stopSquareCornerRadius: CGFloat = 3
        public static let maxVisibleLines: Int = 6
    }

    /// Progress & loading indicator dimensions (Board 002 & Board 154).
    public enum Progress {
        public static let inlineRingSize: CGFloat = 15
        public static let inlineRingLineWidth: CGFloat = 1.8
        public static let heroRingSize: CGFloat = 30
        public static let heroRingLineWidth: CGFloat = 2.2
        public static let stepSegmentHeight: CGFloat = 4
        public static let stepSegmentGap: CGFloat = 3
        public static let stepSegmentCornerRadius: CGFloat = 4
    }

    /// Toggle switch dimensions (Board 002).
    public enum Switch {
        public static let width: CGFloat = 51
        public static let height: CGFloat = 31
        public static let knobSize: CGFloat = 27
    }
}
