import AntigravityData
import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

// MARK: - 1. Centralized v2 Color Palette SSOT (Board 001, Board 002 & v2-ds-standard)

/// Single Source of Truth for every PocketIon v2 Dark (Obsidian) & Light (Porcelain) color value.
///
/// Design budget: **85% Neutrals / 8% Ion Blue Brand Anchor / 7% Closed 7-Slot Accents**.
/// Every text foreground token is calibrated to pass **WCAG AA ≥ 4.5:1** on its host surface.
/// Extension-safe: zero `UIApplication.shared` usage; compiles cleanly in App, Live Activity, and Share targets.
public enum PocketIonPalette {
    public typealias RGB = AntigravityTheme.RGB

    // MARK: Neutrals (Dark = Obsidian / Light = Porcelain)
    public static let canvasDark = RGB(PocketIonSpec.Palette.canvasDark)
    public static let canvasLight = RGB(PocketIonSpec.Palette.canvasLight)

    public static let drawerSheetDark = RGB(0x0E0F11)
    public static let drawerSheetLight = RGB(0xF9FAFB)

    public static let cardDark = RGB(PocketIonSpec.Palette.cardDark)
    public static let cardLight = RGB(PocketIonSpec.Palette.cardLight)

    public static let bubbleDark = RGB(PocketIonSpec.Palette.bubbleDark)
    public static let bubbleLight = RGB(PocketIonSpec.Palette.bubbleLight)

    public static let wellDark = RGB(PocketIonSpec.Palette.wellDark)
    public static let wellLight = RGB(PocketIonSpec.Palette.wellLight)

    public static let codeDark = RGB(PocketIonSpec.Palette.codeDark)
    public static let codeLight = RGB(PocketIonSpec.Palette.codeLight)

    /// Elevated floating sheet & selected card surfaces (Boards 153 & 160).
    public static let floatingSheetDark = RGB(0x1E1F22, alpha: 0.94)
    public static let floatingSheetLight = RGB(0xF9FAFB, alpha: 0.96)
    public static let selectedModelCardDark = RGB(0x232427)
    public static let selectedModelCardLight = RGB(0xFFFFFF)

    /// The middle of the ground behind a camera's picture, dark in both themes. It ends in `codeDark`.
    public static let cameraGround = RGB(0x2A2C31)

    // MARK: Text / Ink Hierarchy (All WCAG AA >= 4.5:1)
    public static let inkDark = RGB(PocketIonSpec.Palette.inkDark) // 18:1 on #08090A
    public static let inkLight = RGB(PocketIonSpec.Palette.inkLight) // 18:1 on #FFFFFF

    public static let bodyDark = RGB(PocketIonSpec.Palette.bodyDark) // long text
    public static let bodyLight = RGB(PocketIonSpec.Palette.bodyLight) // long text

    public static let secondaryDark = RGB(PocketIonSpec.Palette.secondaryDark) // 5.6:1
    public static let secondaryLight = RGB(PocketIonSpec.Palette.secondaryLight) // 6.5:1

    /// Contrast-fixed muted ink (was `#62646B` / `#7C8496` which failed 4.5:1).
    public static let mutedDark = RGB(PocketIonSpec.Palette.mutedDark)
    public static let mutedLight = RGB(PocketIonSpec.Palette.mutedLight)

    /// Fill for a button that cannot be used right now (`#141516` dark / `#EBECEE` light), with hairline + muted ink.
    public static let offDark = RGB(PocketIonSpec.Palette.offDark)
    public static let offLight = RGB(PocketIonSpec.Palette.offLight)

    // MARK: Borders, Hairlines & Dividers (Board 002, Board 005 & v2-ds-standard)
    public static let hairlineDark = RGB(white: 1.0, alpha: 0.09)
    public static let hairlineLight = RGB(PocketIonSpec.Palette.inkLight, alpha: 0.10)

    /// The stronger line in a reply (a table's head, a quote's bar).
    public static let hairlineStrongDark = RGB(white: 1.0, alpha: 0.14)
    public static let hairlineStrongLight = RGB(PocketIonSpec.Palette.inkLight, alpha: 0.16)

    public static let tableDividerDark = RGB(white: 1.0, alpha: 0.07)
    public static let tableDividerLight = RGB(PocketIonSpec.Palette.inkLight, alpha: 0.08)

    public static let glassBorderDark = RGB(white: 1.0, alpha: 0.13)
    public static let glassBorderLight = RGB(PocketIonSpec.Palette.inkLight, alpha: 0.11)

    // MARK: Glass Controls & iOS 26 Liquid Glass Buttons (Board 002 & v2-ds-standard)
    public static let glassFillTopDark = RGB(white: 1.0, alpha: 0.10)
    public static let glassFillBottomDark = RGB(white: 1.0, alpha: 0.04)
    public static let glassFillTopLight = RGB(white: 1.0, alpha: 0.92)
    public static let glassFillBottomLight = RGB(white: 1.0, alpha: 0.72)

    /// `.glassProminent` monochrome capsule button fill (`#FFFFFF → #ECEDF0` dark / `#0C0D10` light).
    public static let glassProminentTopDark = RGB(0xFFFFFF)
    public static let glassProminentBottomDark = RGB(0xECEDF0)
    public static let glassProminentBorderDark = RGB(white: 1.0, alpha: 0.60)
    public static let glassProminentTopLight = RGB(0x16181D)
    public static let glassProminentBottomLight = RGB(PocketIonSpec.Palette.inkLight)
    public static let glassProminentBorderLight = RGB(PocketIonSpec.Palette.inkLight, alpha: 0.20)

    /// `.glass` secondary/destructive capsule button surface (`white 12%` fill, `white 16%` border, `white 22%` specular).
    public static let glassButtonFillDark = RGB(white: 1.0, alpha: 0.12)
    public static let glassButtonBorderDark = RGB(white: 1.0, alpha: 0.16)
    public static let glassButtonSpecularDark = RGB(white: 1.0, alpha: 0.22)
    public static let glassButtonFillLight = RGB(PocketIonSpec.Palette.inkLight, alpha: 0.06)
    public static let glassButtonBorderLight = RGB(PocketIonSpec.Palette.inkLight, alpha: 0.11)
    public static let glassButtonSpecularLight = RGB(white: 1.0, alpha: 0.90)

    public static let glassSpecularTopDark = RGB(white: 1.0, alpha: 0.20)
    public static let glassSpecularTopLight = RGB(white: 1.0, alpha: 0.95)

    public static let glassShadowDark = RGB(white: 0.0, alpha: 0.22)
    public static let glassShadowLight = RGB(PocketIonSpec.Palette.inkLight, alpha: 0.07)

    // MARK: Glass-on-Glass Attachment Chip (Board 002 & v2-ds-standard)
    public static let chipFillDark = RGB(white: 1.0, alpha: 0.10)
    public static let chipFillLight = RGB(PocketIonSpec.Palette.inkLight, alpha: 0.06)
    public static let chipBorderDark = RGB(white: 1.0, alpha: 0.14)
    public static let chipBorderLight = RGB(PocketIonSpec.Palette.inkLight, alpha: 0.10)

    // MARK: Reply Content (v2 chat rendering)
    /// Grey chip behind code in a sentence.
    public static let inlineChipDark = RGB(white: 1.0, alpha: 0.11)
    public static let inlineChipLight = RGB(PocketIonSpec.Palette.inkLight, alpha: 0.06)
    /// Marker behind `<mark>`: the amber swatch at 28 %.
    public static let markDark = RGB(PocketIonSpec.Palette.amberDark, alpha: 0.28)
    public static let markLight = RGB(PocketIonSpec.Palette.amberLight, alpha: 0.28)
    /// Expand capsule: ink at 11 % on dark, 7 % on light.
    public static let tonalCapsuleDark = RGB(PocketIonSpec.Palette.inkDark, alpha: 0.11)
    public static let tonalCapsuleLight = RGB(PocketIonSpec.Palette.inkLight, alpha: 0.07)

    // MARK: Progress, Brand Ring & Switch (Board 002)
    public static let progressTrackDark = RGB(0x242527)
    public static let progressTrackLight = RGB(0xE1E3E8)

    public static let brandRingStrokeDark = RGB(0xF0F1F4)
    public static let brandRingStrokeLight = RGB(0x0B0E17)
    public static let brandRingTrackDark = RGB(0xF0F1F4, alpha: 0.16)
    public static let brandRingTrackLight = RGB(0x0B0E17, alpha: 0.16)

    public static let switchOnGreen = RGB(0x30D158)

    // MARK: Closed 7 Accent Slots (Board 001 & Board 002)
    // 1. Emerald — Online · success · switches · Request Review
    public static let emeraldDark = RGB(PocketIonSpec.Palette.emeraldDark)
    public static let emeraldLightSwatch = RGB(PocketIonSpec.Palette.emeraldLight)
    public static let emeraldLightText = RGB(PocketIonSpec.Palette.emeraldTextLight)

    // 2. Ion Blue — Running agent · progress · Auto · @mentions
    public static let ionBlueDark = RGB(PocketIonSpec.Palette.blueDark)
    public static let ionBlueLight = RGB(PocketIonSpec.Palette.blueLight)

    // 3. Violet (replaces Indigo) — Plans · rules · merged
    public static let violetDarkSwatch = RGB(0xB794F6)
    public static let violetDarkGlyph = RGB(0xC4A9F8)
    public static let violetLight = RGB(0x7C3AED)

    // 4. Cyan (replaces Teal) — Plugins · skills · MCP
    public static let cyanDark = RGB(0x5FD4E8)
    public static let cyanLight = RGB(0x0E7490)

    // 5. Amber — Needs you · Turbo — signal, never a button fill
    public static let amberDark = RGB(PocketIonSpec.Palette.amberDark)
    public static let amberLightSwatch = RGB(PocketIonSpec.Palette.amberLight)
    public static let amberLightText = RGB(PocketIonSpec.Palette.amberTextLight)

    // 6. Coral — Stop · errors · deletions
    public static let coralDarkSwatch = RGB(PocketIonSpec.Palette.coralDark)
    public static let coralDarkGlyph = RGB(PocketIonSpec.Palette.coralTextDark)
    public static let coralLightSwatch = RGB(PocketIonSpec.Palette.coralLight)
    public static let coralLightText = RGB(PocketIonSpec.Palette.coralTextLight)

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
            return AntigravityTheme.dynamicColor(dark: AntigravityTheme.RGB(PocketIonSpec.Palette.emeraldTextDark), light: PocketIonPalette.emeraldLightText)
        case .ionBlue:
            return AntigravityTheme.dynamicColor(dark: AntigravityTheme.RGB(PocketIonSpec.Palette.blueTextDark), light: AntigravityTheme.RGB(PocketIonSpec.Palette.blueTextLight))
        case .violet:
            return AntigravityTheme.dynamicColor(dark: PocketIonPalette.violetDarkGlyph, light: PocketIonPalette.violetLight)
        case .cyan:
            return AntigravityTheme.dynamicColor(dark: PocketIonPalette.cyanDark, light: PocketIonPalette.cyanLight)
        case .amber:
            return AntigravityTheme.dynamicColor(dark: AntigravityTheme.RGB(PocketIonSpec.Palette.amberTextDark), light: PocketIonPalette.amberLightText)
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

// MARK: - 3. Typography Scale SSOT (`v2-ds-standard` Apple HIG Large Default + Semantic Roles)

/// Centralized v2 iOS typography scale aligned 1:1 with `v2-ds-standard` (Apple HIG Large default, Dynamic Type ready).
///
/// Guidance from `v2-ds-standard`:
/// - Screen titles: `.largeTitle` (pages) / `.headline` (sheets, nav)
/// - List rows: `.calloutSemibold` (`.rowTitle`) + `.footnote` (`.secondary`)
/// - Chat prose: `.subhead` (`15/20`)
/// - Code: `SF Mono` `12–13pt` (`.monoSmall`, `.monoRegular`)
/// - **Never below `11pt`** (`.caption2`).
public enum PocketIonTypography {
    /// Minimum allowed font size across all iOS screens (`11pt` per `v2-ds-standard`).
    public static let minimumPointSize: CGFloat = 11

    public enum Style: String, Sendable, Equatable, Hashable, CaseIterable {
        // MARK: Full 11-Tier Apple HIG iOS Scale (`v2-ds-standard`)
        /// `34/41 · 700` (Bold) — Page screen titles
        case largeTitle
        /// `28/34 · 700` (Bold) — Hero / compact page titles ("Pick up?")
        case title1
        /// `22/28 · 700` (Bold)
        case title2
        /// `20/25 · 600` (Semibold)
        case title3
        /// `17/22 · 600` (Semibold) — Sheet/nav titles, Large/Regular button labels ("Run this command?")
        case headline
        /// `17/22 · 400` (Regular) — HIG standard body
        case body
        /// `16/21 · 400` (Regular) — Callout text
        case callout
        /// `16/21 · 600` (Semibold) — Primary list row titles (`callout semibold`)
        case calloutSemibold
        /// `15/20 · 400` (Regular) — Chat prose & reading text (`subhead`)
        case subhead
        /// `15/20 · 600` (Semibold) — Compact card button labels (`Steer`, `Retry`) & card titles
        case subheadSemibold
        /// `13/18 · 400` (Regular) — Row subtitles & metadata (`footnote`)
        case footnote
        /// `13/18 · 600` (Semibold) — Eyebrows, filter pills, chip labels
        case footnoteSemibold
        /// `12/16 · 400` (Regular) — Small captions (`caption1`)
        case caption1
        /// `12/16 · 700` (Bold) — Uppercase section eyebrows (`caption1 bold`)
        case caption1Bold
        /// `11/13 · 400` (Regular) — Smallest permitted label (`caption2`, never below 11)
        case caption2
        /// `11/13 · 700` (Bold) — Compact micro-badges (`test`, `推荐`)
        case caption2Bold

        // MARK: Monospace Code Scale (`SF Mono 12–13` per `v2-ds-standard`)
        /// `12/16 · 400` monospaced — Compact chips & inline badges (`ratelimit.go`)
        case monoSmall
        /// `13/18 · 400` monospaced — Standard & expanded code, commands, and diff lines
        case monoRegular

        // Static semantic aliases mapping to the canonical HIG tiers above
        public static let title: Style = .title1
        public static let rowTitle: Style = .calloutSemibold
        public static let chatProse: Style = .subhead
        public static let secondary: Style = .footnote
        public static let eyebrow: Style = .footnoteSemibold
        public static let caption: Style = .caption1
        public static let microHeader: Style = .caption1Bold
        public static let badge: Style = .caption2Bold

        public var basePointSize: CGFloat {
            switch self {
            case .largeTitle: return 34
            case .title1: return 28
            case .title2: return 22
            case .title3: return 20
            case .headline, .body: return 17
            case .callout, .calloutSemibold: return 16
            case .subhead, .subheadSemibold: return 15
            case .footnote, .footnoteSemibold, .monoRegular: return 13
            case .caption1, .caption1Bold, .monoSmall: return 12
            case .caption2, .caption2Bold: return 11
            }
        }

        /// Target line height (pt) from `v2-ds-standard`.
        public var lineHeight: CGFloat {
            switch self {
            case .largeTitle: return 41
            case .title1: return 34
            case .title2: return 28
            case .title3: return 25
            case .headline, .body: return 22
            case .callout, .calloutSemibold: return 21
            case .subhead, .subheadSemibold: return 20
            case .footnote, .footnoteSemibold, .monoRegular: return 18
            case .caption1, .caption1Bold, .monoSmall: return 16
            case .caption2, .caption2Bold: return 13
            }
        }

        public var weight: Font.Weight {
            switch self {
            case .largeTitle, .title1, .title2, .caption1Bold, .caption2Bold:
                return .bold
            case .title3, .headline, .calloutSemibold, .subheadSemibold, .footnoteSemibold:
                return .semibold
            case .body, .callout, .subhead, .footnote, .caption1, .caption2, .monoSmall, .monoRegular:
                return .regular
            }
        }

        public var design: Font.Design {
            switch self {
            case .monoSmall, .monoRegular:
                return .monospaced
            default:
                return .default
            }
        }

        public var relativeTextStyle: Font.TextStyle {
            switch self {
            case .largeTitle: return .largeTitle
            case .title1: return .title
            case .title2: return .title2
            case .title3: return .title3
            case .headline: return .headline
            case .body: return .body
            case .callout, .calloutSemibold: return .callout
            case .subhead, .subheadSemibold: return .subheadline
            case .footnote, .footnoteSemibold, .monoRegular: return .footnote
            case .caption1, .caption1Bold, .monoSmall: return .caption
            case .caption2, .caption2Bold: return .caption2
            }
        }

        /// Extra inter-line spacing approximating `v2-ds-standard` `lineHeight` on SF Pro / SF Mono.
        public var lineSpacing: CGFloat {
            max(0, (lineHeight - basePointSize) * 0.6)
        }

        /// Fixed baseline font for constrained chrome (e.g., Live Activity / Dynamic Island).
        public var fixedFont: Font {
            .system(size: basePointSize, weight: weight, design: design)
        }

        /// Dynamic Type–aware scaled font computed against a live `@ScaledMetric` point size.
        public func font(scaledSize: CGFloat) -> Font {
            .system(size: max(PocketIonTypography.minimumPointSize, scaledSize), weight: weight, design: design)
        }

        #if canImport(UIKit) && os(iOS)
        /// UIKit `UIFont.TextStyle` counterpart of `relativeTextStyle`.
        public var uiTextStyle: UIFont.TextStyle {
            switch self {
            case .largeTitle: return .largeTitle
            case .title1: return .title1
            case .title2: return .title2
            case .title3: return .title3
            case .headline: return .headline
            case .body: return .body
            case .callout, .calloutSemibold: return .callout
            case .subhead, .subheadSemibold: return .subheadline
            case .footnote, .footnoteSemibold, .monoRegular: return .footnote
            case .caption1, .caption1Bold, .monoSmall: return .caption1
            case .caption2, .caption2Bold: return .caption2
            }
        }

        /// UIKit `UIFont.Weight` counterpart of `weight`.
        public var uiWeight: UIFont.Weight {
            switch self {
            case .largeTitle, .title1, .title2, .caption1Bold, .caption2Bold:
                return .bold
            case .title3, .headline, .calloutSemibold, .subheadSemibold, .footnoteSemibold:
                return .semibold
            case .body, .callout, .subhead, .footnote, .caption1, .caption2, .monoSmall, .monoRegular:
                return .regular
            }
        }

        /// Dynamic Type–aware `UIFont` sharing the exact `PocketIonTypography.Style` scale & weight SSOT.
        public func uiFont(
            compatibleWith traitCollection: UITraitCollection?,
            monospacedDigits: Bool = false,
            maxPointSize: CGFloat? = nil
        ) -> UIFont {
            let metrics = UIFontMetrics(forTextStyle: uiTextStyle)
            let scaled = metrics.scaledValue(for: basePointSize, compatibleWith: traitCollection)
            let clamped = max(
                PocketIonTypography.minimumPointSize,
                maxPointSize.map { min(scaled, $0) } ?? scaled
            )
            if design == .monospaced {
                return .monospacedSystemFont(ofSize: clamped, weight: uiWeight)
            }
            if monospacedDigits {
                return .monospacedDigitSystemFont(ofSize: clamped, weight: uiWeight)
            }
            return .systemFont(ofSize: clamped, weight: uiWeight)
        }
        #endif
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

private struct PocketIonLargestTextKey: EnvironmentKey {
    static let defaultValue: CGFloat? = nil
}

public extension EnvironmentValues {
    /// How far the text of rows, section titles and notes grows on a page that has room for it: 2 is 200 %.
    /// nil: each of these parts stops at its own size.
    var pocketIonLargestText: CGFloat? {
        get { self[PocketIonLargestTextKey.self] }
        set { self[PocketIonLargestTextKey.self] = newValue }
    }
}

public extension PocketIonTypography.Style {
    func largestPointSize(_ largestText: CGFloat?, otherwise ownLimit: CGFloat) -> CGFloat {
        largestText.map { basePointSize * $0 } ?? ownLimit
    }
}

// MARK: - 4. Spacing & Row Rhythm SSOT (`v2-ds-standard` + Board 005 — iOS 26 pt)

/// Centralized spacing scale (`2·4·6·8·12·16·20·24·32`) and grouped-list rhythm tokens
/// matching `v2-ds-standard` and Board 005 (`005_v2_行间距规范`).
///
/// One lead slot across every iOS row so text leading edges align on a single vertical
/// axis (`rowDividerInset`) and no icon ever touches a card edge. What `specs/ue/ue-spec.json` has comes from there.
public enum PocketIonSpacing {
    // Canonical v2-ds-standard numeric scale (pt)
    public static let s2: CGFloat = 2
    public static let s4: CGFloat = 4
    public static let s6: CGFloat = 6
    public static let s8: CGFloat = 8
    public static let s12: CGFloat = 12
    public static let s16: CGFloat = 16
    public static let s20: CGFloat = 20
    public static let s24: CGFloat = 24
    public static let s32: CGFloat = 32

    // Semantic scale aliases
    public static let xxs: CGFloat = s4
    public static let xs: CGFloat = s6
    public static let sm: CGFloat = s8
    public static let md: CGFloat = s12
    public static let lg: CGFloat = s16
    public static let xl: CGFloat = s20
    public static let xxl: CGFloat = s24

    // Board 005 — iOS Grouped List & Stream Card Row Rhythm
    /// Leading card inset — icon never touches the card edge.
    public static let rowLeadingInset: CGFloat = PocketIonSpec.Distance.inset
    /// Fixed lead slot width — holds `34×28` badge, centered `16–18pt` bare glyph, or `34×28` file icon capsule.
    public static let rowLeadSlotWidth: CGFloat = PocketIonSpec.Row.slot
    /// Standard lead capsule height (`28pt`).
    public static let rowLeadSlotHeight: CGFloat = PocketIonSpec.Row.badge
    /// Gap between lead slot and text column, never less.
    public static let rowLeadToTextGap: CGFloat = PocketIonSpec.Distance.iconGap
    /// Gap between text column and trailing accessory (`12pt`).
    public static let rowTextToTrailingGap: CGFloat = s12
    /// From the edge of the screen to everything that starts a page: bars, titles, cards, messages, the composer.
    public static let pageMargin: CGFloat = PocketIonSpec.Distance.edge
    /// Trailing inset of a row, the same as its leading one: both sides of a box match.
    public static let rowTrailingInset: CGFloat = PocketIonSpec.Distance.inset
    /// The same for the rows of a page or a sheet (UE `v2-ds-pages`).
    public static let pageRowTrailingInset: CGFloat = rowTrailingInset
    /// Hairline divider leading inset, aligned flush with row text leading edge.
    public static let rowDividerInset: CGFloat = rowLeadingInset + rowLeadSlotWidth + rowLeadToTextGap

    // Row & Card Heights (`v2-ds-standard`). Least heights: a row with large text grows.
    public static let listRowHeightSingle: CGFloat = PocketIonSpec.Row.one
    public static let listRowHeightSubtitle: CGFloat = PocketIonSpec.Row.two
    /// Cards in a conversation and the rows of Settings: a row with one line too.
    public static let streamCardMinHeight: CGFloat = listRowHeightSingle
    public static let streamCardVerticalPadding: CGFloat = s12
    public static let cardStackGap: CGFloat = s8

    // Screen & Container Insets
    public static let screenHorizontalPadding: CGFloat = PocketIonSpec.Distance.edge
    /// Between the titled sections of a page or a sheet.
    public static let sectionGap: CGFloat = PocketIonSpec.Distance.section
    public static let floatingSheetOuterInset: CGFloat = s8
    public static let drawerWidthPt: CGFloat = 320
}

// MARK: - 5. Corner Radii SSOT (`v2-ds-standard` + Boards 001, 002, 153, 158)

/// Canonical iOS corner radius scale (`v2-ds-standard`): the corners of a box, of content, of code in a sentence and of a
/// sheet come from `specs/ue/ue-spec.json`; `badge 14 · dock 26 · controls capsule` are set here.
public enum PocketIonRadii {
    /// `34×28pt` icon badge & file icon capsule (`14pt`).
    public static let iconBadge: CGFloat = 14
    /// Attachment chip: half its height (`16pt` for `32pt` height).
    public static let chip: CGFloat = PocketIonSpec.Button.chip / 2
    /// Filter pill: half its height.
    public static let filterPill: CGFloat = PocketIonSpec.Button.chip / 2
    /// A box: grouped list cards, continuous on iOS.
    public static let card: CGFloat = PocketIonSpec.Corner.box
    /// Bottom docked approval/action card (`26pt` per `v2-ds-standard`).
    public static let dock: CGFloat = 26
    /// Floating glass sheet (`v2-ds-standard`).
    public static let sheet: CGFloat = PocketIonSpec.Corner.sheet
    /// Alias for `sheet`.
    public static let floatingSheet: CGFloat = sheet
    /// Grey chip behind code in a sentence.
    public static let inlineChip: CGFloat = PocketIonSpec.Corner.inText
    /// Code / command block well, pictures, tables, and embedded reply surfaces.
    public static let codeBlock: CGFloat = PocketIonSpec.Corner.content
    /// Stop button inner square (`3pt` per Board 002).
    public static let stopSquare: CGFloat = 3
    /// Step progress bar segment (`4pt` per Board 002).
    public static let progressSegment: CGFloat = 4
    /// Floating tab bar (`30pt`).
    public static let floatingTabBar: CGFloat = 30
}

// MARK: - 6. Component & Chrome Metrics SSOT (`v2-ds-standard`, Boards 002, 004, 005)

public enum PocketIonMetrics {
    /// Minimum accessible touch target (`44pt` HIG).
    public static let minTouchTargetPt: CGFloat = 44

    /// Canonical iOS icon glyph sizes (`v2-ds-standard`).
    /// Filled glyphs are used ONLY inside `34×28` badges; bare icons use `2.0` stroke (`2.2–2.6` only below `15pt`).
    public enum IconSize {
        public static let inline: CGFloat = PocketIonSpec.Icon.inline
        public static let badge: CGFloat = PocketIonSpec.Icon.badge
        public static let row: CGFloat = PocketIonSpec.Icon.row
        public static let toolbar: CGFloat = PocketIonSpec.Icon.bar
    }

    /// `34×28pt` 7-slot Liquid Glass Tinted Capsule Icon Badge (Board 002 & `v2-ds-standard`).
    public enum IconBadge {
        public static let width: CGFloat = 34
        public static let height: CGFloat = 28
        public static let cornerRadius: CGFloat = PocketIonRadii.iconBadge
        /// SF Symbols fill their point size, the boards' `15` box holds a `12pt` shape.
        public static let glyphSize: CGFloat = 12
        public static let borderLineWidth: CGFloat = 1.0
        public static let specularInset: CGFloat = 0.75
        public static let specularLineWidth: CGFloat = 0.75
    }

    /// Bare glyph centered inside the `34pt` lead slot (Board 005 & `v2-ds-standard`).
    public enum BareLeadGlyph {
        public static let size: CGFloat = 16
        public static let maxSize: CGFloat = IconSize.row
        public static let slotWidth: CGFloat = PocketIonSpacing.rowLeadSlotWidth
    }

    /// MIT Material Icon Theme file icon metrics (Board 004, Board 005 & `v2-ds-standard`).
    public enum FileIcon {
        /// Standard bare file icon glyph size (`18pt` per Board 004).
        public static let glyphPt: CGFloat = IconSize.row
        /// Inline/compact chip file icon size (`16pt`).
        public static let compactGlyphPt: CGFloat = 16
        /// Neutral capsule carrier width (`34pt`) × height (`28pt`) per Board 004 & 005.
        public static let capsuleWidth: CGFloat = 34
        public static let capsuleHeight: CGFloat = 28
        public static let capsuleCornerRadius: CGFloat = PocketIonRadii.iconBadge
        public static let capsuleBorderWidth: CGFloat = 1.0
    }

    /// iOS 26 Liquid Glass Capsule Button scale (`v2-ds-standard`): full width, in a bar, in a row. Corners are half the height.
    /// Strictly ONE `.glassProminent` primary button per view!
    public enum Button {
        /// Large primary/approval capsule (`17pt Semibold`, `.glassProminent` / `.glass`, e.g. `Allow` / `Deny`).
        public static let largeHeight: CGFloat = PocketIonSpec.Button.full
        public static let largeCornerRadius: CGFloat = largeHeight / 2
        /// Regular capsule CTA (`17pt Semibold`, `20pt` horizontal padding, e.g. `Run Now` / `Cancel` / `Delete`).
        public static let regularHeight: CGFloat = PocketIonSpec.Button.bar
        public static let regularCornerRadius: CGFloat = regularHeight / 2
        public static let pillHeight: CGFloat = regularHeight
        public static let pillHorizontalPadding: CGFloat = 20
        /// Compact capsule CTA (`15pt Semibold`, `20pt` horizontal padding, ONLY inside cards, e.g. `Steer` / `Retry`).
        public static let compactHeight: CGFloat = PocketIonSpec.Button.row
        public static let compactCornerRadius: CGFloat = compactHeight / 2
        /// Approval dock action dimensions (`Deny` 96pt + flexible `Allow`, large per `v2-ds-standard`).
        public static let approvalHeight: CGFloat = largeHeight
        public static let approvalDenyWidth: CGFloat = 96
        public static let approvalGap: CGFloat = PocketIonSpacing.s8
        /// Full-width primary/destructive CTA minimum height.
        public static let fullWidthHeight: CGFloat = largeHeight
    }

    /// Filter pill capsule (`v2-ds-standard`, e.g. `All 8`, `Docs 3`).
    public enum FilterPill {
        public static let height: CGFloat = PocketIonSpec.Button.chip
        public static let cornerRadius: CGFloat = PocketIonRadii.filterPill
        public static let horizontalPadding: CGFloat = PocketIonSpacing.s12
    }

    /// Floating glass top-bar & chrome controls (Board 002 & `v2-ds-standard`).
    public enum GlassControl {
        public static let iconButtonSize: CGFloat = 44
        /// Every glyph in a page's bar. SF Symbols fill their point size, the boards' `20` box holds a shape of about `15`.
        public static let iconGlyphSize: CGFloat = 15
        public static let pillHorizontalPadding: CGFloat = PocketIonSpacing.s16
        public static let pillContentGap: CGFloat = PocketIonSpacing.s8
        public static let statusDotDiameter: CGFloat = 8
        public static let borderLineWidth: CGFloat = 1.0
        public static let darkShadowRadius: CGFloat = 14
        public static let darkShadowY: CGFloat = 4
        public static let lightShadowRadius: CGFloat = 12
        public static let lightShadowY: CGFloat = 3
    }

    /// The quiet chip of what is added to a message, for parts that the app and its extensions share.
    public enum AttachmentChip {
        public static let height: CGFloat = PocketIonSpec.Button.chip
        public static let sidePadding: CGFloat = PocketIonSpec.Chip.before
        public static let contentGap: CGFloat = PocketIonSpec.Chip.between
        public static let glyph: CGFloat = PocketIonSpec.Chip.glyph
    }

    /// The composer: one row that never moves, `+ │ text │ one button` (`v2-ds-composer-model`).
    public enum Composer {
        public static let pillHeight: CGFloat = PocketIonSpec.Composer.height
        /// With one line and with more.
        public static let pillCornerRadius: CGFloat = PocketIonSpec.Composer.corner
        /// The + and the one button, each.
        public static let button: CGFloat = PocketIonSpec.Composer.button
        /// From those two to the sides and the bottom of the box, in every state.
        public static let inset: CGFloat = PocketIonSpec.Composer.inset
        /// Between things side by side in the row.
        public static let gap: CGFloat = PocketIonSpec.Distance.inline
        /// Where the text and everything above it start when they have the width to themselves.
        public static let textInset: CGFloat = PocketIonSpec.Distance.inset
        /// Where the thing next to the + starts. The row takes as much from the bottom of the box.
        public static let besideButton: CGFloat = inset + button + gap
        /// Over the first line when the text stands above the row.
        public static let topPadding: CGFloat = 10
        public static let stopSquareSize: CGFloat = 12
        public static let stopSquareCornerRadius: CGFloat = PocketIonRadii.stopSquare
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
        public static let stepSegmentCornerRadius: CGFloat = PocketIonRadii.progressSegment
    }

    /// Toggle switch dimensions (Board 002).
    public enum Switch {
        public static let width: CGFloat = 51
        public static let height: CGFloat = 31
        public static let knobSize: CGFloat = 27
    }
}
