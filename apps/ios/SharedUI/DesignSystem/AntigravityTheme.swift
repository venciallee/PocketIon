import AntigravityData
import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

/// Adaptive Light & Dark semantic design tokens aligned 1:1 with the PocketIon v2 Obsidian × Porcelain Design System
/// (`001_v2_Tokens_对比度修正_7_槽位`, `002_v2_Components_三段式输入框_玻璃嵌套`, `005_v2_行间距规范`).
///
/// All raw color hexes, radii, and spacing live in `PocketIonPalette` / `PocketIonRadii` / `PocketIonSpacing` /
/// `PocketIonMetrics` (`PocketIonTokens.swift`) so future theme tweaks happen in ONE place.
///
/// - **Dark Mode (Obsidian)**: Canvas `#08090A`, Drawer/Sheet `#0E0F11`, Card `#131416`, Bubble `#18191B`,
///   Well `#1D1E20`, Code `#0B0C0E`, Ink `#F4F5F6`, Body `#D4D6DA`, Secondary `#8B8D93`, Muted `#808288`.
/// - **Light Mode (Porcelain)**: Canvas `#F4F5F7`, Drawer/Sheet `#F9FAFB`, Card `#FFFFFF`, Bubble `#ECEEF1`,
///   Well `#EEF0F3`, Code `#F6F7F9`, Ink `#0C0D10`, Body `#2A2C31`, Secondary `#55585F`, Muted `#686B72`.
/// - **7 Closed Accent Slots**: Emerald, Ion Blue, Violet, Cyan, Amber, Coral, Neutral — every text color ≥ 4.5:1 WCAG AA.
/// - **Extension-Safe**: Zero `UIApplication.shared` references (compiles cleanly in App, Live Activity, and Share targets).
public enum AntigravityTheme {
    // MARK: - Dynamic Color Builders

    public struct RGB: Sendable, Equatable, Hashable {
        public let r: Double
        public let g: Double
        public let b: Double
        public let a: Double

        public init(_ hex: UInt32, alpha: Double = 1.0) {
            self.r = Double((hex >> 16) & 0xFF) / 255.0
            self.g = Double((hex >> 8) & 0xFF) / 255.0
            self.b = Double(hex & 0xFF) / 255.0
            self.a = alpha
        }

        public init(white: Double, alpha: Double = 1.0) {
            self.r = white
            self.g = white
            self.b = white
            self.a = alpha
        }

        public var swiftUIColor: Color {
            Color(red: r, green: g, blue: b, opacity: a)
        }

        #if canImport(UIKit)
        public var uiColor: UIColor {
            UIColor(red: r, green: g, blue: b, alpha: a)
        }
        #endif
    }

    #if canImport(UIKit)
    public static func dynamicUIColor(dark: RGB, light: RGB) -> UIColor {
        UIColor { traits in
            traits.userInterfaceStyle == .dark ? dark.uiColor : light.uiColor
        }
    }
    #endif

    public static func dynamicColor(dark: RGB, light: RGB) -> Color {
        #if canImport(UIKit)
        return Color(uiColor: dynamicUIColor(dark: dark, light: light))
        #else
        return dark.swiftUIColor
        #endif
    }

    // MARK: - v2 Core Neutral Surfaces (Board 001 — Obsidian Dark × Porcelain Light)

    /// Page root canvas (`#08090A` dark / `#F4F5F7` light).
    public static let canvasObsidian = dynamicColor(dark: PocketIonPalette.canvasDark, light: PocketIonPalette.canvasLight)
    /// Drawer & sheet base surface (`#0E0F11` dark / `#F9FAFB` light).
    public static let surfaceObsidian = dynamicColor(dark: PocketIonPalette.drawerSheetDark, light: PocketIonPalette.drawerSheetLight)
    /// Grouped content card (`#131416` dark / `#FFFFFF` light).
    public static let surfaceCard = dynamicColor(dark: PocketIonPalette.cardDark, light: PocketIonPalette.cardLight)
    /// Modal sheet base (`#0E0F11` dark / `#F9FAFB` light).
    public static let surfaceSheet = dynamicColor(dark: PocketIonPalette.drawerSheetDark, light: PocketIonPalette.drawerSheetLight)
    /// User message bubble & selected row surface (`#18191B` dark / `#ECEEF1` light).
    public static let surfaceBubble = dynamicColor(dark: PocketIonPalette.bubbleDark, light: PocketIonPalette.bubbleLight)
    /// Neutral chip, Deny, and stop-button well (`#1D1E20` dark / `#EEF0F3` light).
    public static let surfaceWell = dynamicColor(dark: PocketIonPalette.wellDark, light: PocketIonPalette.wellLight)
    /// Command & inline code block surface (`#0B0C0E` dark / `#F6F7F9` light).
    public static let surfaceCode = dynamicColor(dark: PocketIonPalette.codeDark, light: PocketIonPalette.codeLight)
    /// Fill for a button that cannot be used right now (`#141516` dark / `#EBECEE` light).
    public static let surfaceOff = dynamicColor(dark: PocketIonPalette.offDark, light: PocketIonPalette.offLight)

    // Backward-compatible surface aliases mapped 1:1 to v2 tiers
    public static let surfacePill = surfaceBubble
    public static let surfaceSubtleBox = surfaceBubble
    public static let surfaceElevated = surfaceWell
    public static let surfaceSheetGroup = surfaceCard
    public static let surfacePopover = dynamicColor(dark: PocketIonPalette.selectedModelCardDark, light: PocketIonPalette.cardLight)
    public static let surfaceActiveTabSlot = dynamicColor(dark: RGB(white: 1.0, alpha: 0.20), light: PocketIonPalette.cardLight)
    public static let surfaceFloatingSheet = dynamicColor(
        dark: PocketIonPalette.floatingSheetDark,
        light: PocketIonPalette.floatingSheetLight
    )

    // MARK: - Floating Glass Control & Hairline Tokens (Board 002 & Board 005)

    public static let composerSurfaceTop = dynamicColor(
        dark: PocketIonPalette.glassFillTopDark,
        light: PocketIonPalette.glassFillTopLight
    )
    public static let composerSurfaceBottom = dynamicColor(
        dark: PocketIonPalette.glassFillBottomDark,
        light: PocketIonPalette.glassFillBottomLight
    )
    public static let specularRimTop = dynamicColor(
        dark: PocketIonPalette.glassSpecularTopDark,
        light: PocketIonPalette.glassSpecularTopLight
    )
    public static let specularRimBottom = dynamicColor(
        dark: RGB(white: 1.0, alpha: 0.04),
        light: RGB(PocketIonSpec.Palette.inkLight, alpha: 0.08)
    )
    public static let specularRimFocusTop = dynamicColor(
        dark: RGB(white: 1.0, alpha: 0.26),
        light: RGB(PocketIonSpec.Palette.inkLight, alpha: 0.20)
    )
    public static let specularRimFocusBottom = dynamicColor(
        dark: RGB(white: 1.0, alpha: 0.06),
        light: RGB(PocketIonSpec.Palette.inkLight, alpha: 0.14)
    )
    /// `.glassProminent` & `.glass` button surface tokens (`v2-ds-standard`).
    public static let glassProminentTop = dynamicColor(
        dark: PocketIonPalette.glassProminentTopDark,
        light: PocketIonPalette.glassProminentTopLight
    )
    public static let glassProminentBottom = dynamicColor(
        dark: PocketIonPalette.glassProminentBottomDark,
        light: PocketIonPalette.glassProminentBottomLight
    )
    public static let glassProminentBorder = dynamicColor(
        dark: PocketIonPalette.glassProminentBorderDark,
        light: PocketIonPalette.glassProminentBorderLight
    )
    public static let glassButtonFill = dynamicColor(
        dark: PocketIonPalette.glassButtonFillDark,
        light: PocketIonPalette.glassButtonFillLight
    )
    public static let glassButtonBorder = dynamicColor(
        dark: PocketIonPalette.glassButtonBorderDark,
        light: PocketIonPalette.glassButtonBorderLight
    )
    public static let glassButtonSpecular = dynamicColor(
        dark: PocketIonPalette.glassButtonSpecularDark,
        light: PocketIonPalette.glassButtonSpecularLight
    )
    /// Standard 1pt hairline border on cards, capsules, and list dividers (`rgba(255,255,255,0.09)` dark / `rgba(12,13,16,0.10)` light).
    public static let glassHairline = dynamicColor(
        dark: PocketIonPalette.hairlineDark,
        light: PocketIonPalette.hairlineLight
    )
    public static let cardBorder = glassHairline
    public static let subtleDivider = dynamicColor(
        dark: RGB(white: 1.0, alpha: 0.08),
        light: RGB(PocketIonSpec.Palette.inkLight, alpha: 0.08)
    )
    /// The stronger 1 pt line in a reply: under a table's head, a quote's bar.
    public static let hairlineStrong = dynamicColor(
        dark: PocketIonPalette.hairlineStrongDark,
        light: PocketIonPalette.hairlineStrongLight
    )
    public static let glassControlBorder = dynamicColor(
        dark: PocketIonPalette.glassBorderDark,
        light: PocketIonPalette.glassBorderLight
    )
    /// Glass-on-glass attachment chip fill & border inside floating composer (Board 002).
    public static let attachmentChipFill = dynamicColor(
        dark: PocketIonPalette.chipFillDark,
        light: PocketIonPalette.chipFillLight
    )
    public static let attachmentChipBorder = dynamicColor(
        dark: PocketIonPalette.chipBorderDark,
        light: PocketIonPalette.chipBorderLight
    )

    // MARK: - Brand Accents & Closed 7-Slot Palette (Board 001 & Board 002)

    /// Slot 2 — Ion Blue (`#8EB4FF` dark / `#255CE6` light): Running agent, progress, Auto, `@mentions`.
    public static let accentPeriwinkle = PocketIonAccentSlot.ionBlue.swatchColor
    public static let accentPrimary = accentPeriwinkle
    public static let accentSecondary = dynamicColor(dark: RGB(0x7AA5FF), light: RGB(0x3268EC))
    /// Deep rich cobalt CTA fill for white-label retry/alert pills.
    public static let accentCobaltCTA = dynamicColor(dark: RGB(0x2B63D9), light: RGB(0x2050CC))

    /// Slot 3 — Violet (`#B794F6` dark / `#7C3AED` light): Plans, rules, merged (replaces v1 Indigo).
    public static let capsuleViolet = PocketIonAccentSlot.violet.swatchColor
    public static let capsuleVioletText = PocketIonAccentSlot.violet.textColor
    /// Backward-compatible alias mapped to v2 Violet.
    public static let capsuleIndigo = capsuleViolet

    /// Slot 4 — Cyan (`#5FD4E8` dark / `#0E7490` light): Plugins, skills, MCP (replaces v1 Teal).
    public static let capsuleCyan = PocketIonAccentSlot.cyan.swatchColor
    public static let capsuleCyanText = PocketIonAccentSlot.cyan.textColor
    /// Backward-compatible alias mapped to v2 Cyan.
    public static let capsuleTeal = capsuleCyan

    /// Slot 7 — Neutral (`#E8EAEE` dark / `#161B26` light): Settings, folders, brand mark.
    public static let capsuleNeutral = PocketIonAccentSlot.neutral.swatchColor

    /// Switch ON accent (`#30D158`, `v2-ios-settings`).
    public static let switchOn = PocketIonPalette.switchOnGreen.swiftUIColor

    /// Subtle coral surface wash & border for compact terminal error cards & destructive `Delete` pills.
    public static let surfaceErrorCardTint = dynamicColor(
        dark: RGB(PocketIonSpec.Palette.coralDark, alpha: 0.12),
        light: RGB(PocketIonSpec.Palette.coralLight, alpha: 0.12)
    )
    public static let borderErrorCard = dynamicColor(
        dark: RGB(PocketIonSpec.Palette.coralDark, alpha: 0.28),
        light: RGB(PocketIonSpec.Palette.coralLight, alpha: 0.24)
    )

    /// High-contrast ink inside filled Ion Blue buttons.
    public static let inkOnPrimaryCTA = dynamicColor(dark: PocketIonPalette.canvasDark, light: RGB(0xFFFFFF))
    /// High-contrast ink inside filled Amber badges/chips (note: v2 Board 001 reserves Amber as signal, not primary CTA fill).
    public static let inkOnAmberCTA = dynamicColor(dark: PocketIonPalette.canvasDark, light: RGB(0xFFFFFF))

    /// Active inverted filter pill background & foreground.
    public static let pillActiveBackground = dynamicColor(dark: PocketIonPalette.inkDark, light: PocketIonPalette.inkLight)
    public static let pillActiveForeground = dynamicColor(dark: PocketIonPalette.canvasDark, light: RGB(0xFFFFFF))
    public static let pillActiveWhite = pillActiveBackground

    /// v2 Primary Monochrome CTA anchor (Porcelain `#F4F5F6` on Dark `#08090A`; Ink `#0C0D10` on Light `#FFFFFF`).
    public static let monochromeCTABackground = dynamicColor(dark: PocketIonPalette.inkDark, light: PocketIonPalette.inkLight)
    public static let monochromeCTAForeground = dynamicColor(dark: PocketIonPalette.canvasDark, light: RGB(0xFFFFFF))

    // MARK: - Semantic Status Palette (Board 001 — Swatch & WCAG AA Text Variants)

    /// Running — Ion Blue (`#8EB4FF` dark / `#255CE6` light).
    public static let statusRunning = PocketIonAccentSlot.ionBlue.swatchColor
    public static let statusRunningText = PocketIonAccentSlot.ionBlue.textColor

    /// Needs you / Waiting Approval — Warm Amber (`#F2B866` dark / `#C27A0E` light swatch; `#8F5600` light text).
    public static let statusWaiting = PocketIonAccentSlot.amber.swatchColor
    public static let statusWaitingText = PocketIonAccentSlot.amber.textColor

    /// Done / Online / Diff Additions — Emerald (`#6FD8A6` dark / `#198754` light swatch; `#157347` light text).
    public static let statusDone = PocketIonAccentSlot.emerald.swatchColor
    public static let statusDoneText = PocketIonAccentSlot.emerald.textColor

    /// Merged / Plans / Rules — Violet (`#B794F6` dark / `#7C3AED` light; `#C4A9F8` dark glyph).
    public static let statusMerged = PocketIonAccentSlot.violet.swatchColor
    public static let statusMergedText = PocketIonAccentSlot.violet.textColor

    /// Stop / Error / Deletions — Coral (`#F07167` dark / `#CF372E` light swatch; `#F48A81` dark / `#C2352C` light text).
    public static let statusError = PocketIonAccentSlot.coral.swatchColor
    public static let statusErrorText = PocketIonAccentSlot.coral.textColor

    // MARK: - Ink & Chrome Text Hierarchy (Board 001 — All WCAG AA ≥ 4.5:1)

    /// Primary ink (`#F4F5F6` dark / `#0C0D10` light — 18:1 contrast).
    public static let inkReading = dynamicColor(dark: PocketIonPalette.inkDark, light: PocketIonPalette.inkLight)
    /// Reading body ink (`#D4D6DA` dark / `#2A2C31` light).
    public static let inkLabel = dynamicColor(dark: PocketIonPalette.bodyDark, light: PocketIonPalette.bodyLight)
    /// Secondary ink (`#8B8D93` dark / `#55585F` light — 5.6:1 / 6.5:1).
    public static let inkSecondary = dynamicColor(dark: PocketIonPalette.secondaryDark, light: PocketIonPalette.secondaryLight)
    /// Contrast-fixed muted ink (`#808288` dark / `#686B72` light — ≥ 4.5:1 WCAG AA).
    public static let inkMuted = dynamicColor(dark: PocketIonPalette.mutedDark, light: PocketIonPalette.mutedLight)

    public static let textPrimary = inkReading
    public static let textBody = inkLabel
    public static let textSecondary = inkSecondary
    public static let textMuted = inkMuted

    // MARK: - Extended Adaptive Component Tokens

    public static let surfaceSelectionTint = surfaceBubble
    /// Subtle neutral highlight for selected rows inside grouped cards & sheets (Boards 094/095).
    public static let surfaceRowSelection = dynamicColor(
        dark: RGB(white: 1.0, alpha: 0.065),
        light: RGB(PocketIonSpec.Palette.inkLight, alpha: 0.042)
    )
    public static let surfaceSheetSelectionWash = dynamicColor(
        dark: RGB(white: 1.0, alpha: 0.065),
        light: RGB(PocketIonSpec.Palette.blueLight, alpha: 0.09)
    )
    public static let surfaceSheetChip = dynamicColor(
        dark: RGB(white: 1.0, alpha: 0.07),
        light: RGB(PocketIonSpec.Palette.inkLight, alpha: 0.055)
    )
    public static let surfaceSegmentedTrack = dynamicColor(
        dark: RGB(white: 0.0, alpha: 0.30),
        light: RGB(PocketIonSpec.Palette.inkLight, alpha: 0.06)
    )
    public static let surfaceSegmentedSelection = dynamicColor(dark: PocketIonPalette.inkDark, light: PocketIonPalette.cardLight)
    public static let surfaceSheetFloatingCard = dynamicColor(
        dark: RGB(0x2B2C2F),
        light: PocketIonPalette.selectedModelCardLight
    )
    public static let borderSheetFloatingCard = dynamicColor(
        dark: RGB(white: 1.0, alpha: 0.14),
        light: PocketIonPalette.hairlineLight
    )
    public static let surfaceSheetMutedTile = dynamicColor(
        dark: RGB(white: 1.0, alpha: 0.045),
        light: RGB(PocketIonSpec.Palette.inkLight, alpha: 0.04)
    )
    public static let surfaceEffortTrack = dynamicColor(
        dark: RGB(white: 0.0, alpha: 0.32),
        light: RGB(PocketIonSpec.Palette.inkLight, alpha: 0.05)
    )
    public static let surfaceEffortSelection = dynamicColor(
        dark: RGB(PocketIonSpec.Palette.blueDark, alpha: 0.20),
        light: RGB(PocketIonSpec.Palette.blueLight, alpha: 0.12)
    )
    public static let borderEffortSelection = dynamicColor(
        dark: RGB(PocketIonSpec.Palette.blueDark, alpha: 0.36),
        light: RGB(PocketIonSpec.Palette.blueLight, alpha: 0.28)
    )
    public static let inkEffortSelection = dynamicColor(dark: RGB(0xC6DCFF), light: RGB(0x1B49C2))

    /// Unfilled track for step progress bars & quota bars (`#242527` dark / `#E1E3E8` light per Board 002).
    public static let surfaceProgressTrack = dynamicColor(
        dark: PocketIonPalette.progressTrackDark,
        light: PocketIonPalette.progressTrackLight
    )
    public static let ringTrack = surfaceProgressTrack

    /// Brand open-ring spinner stroke & track (Board 002 & Board 154).
    public static let brandRingStroke = dynamicColor(
        dark: PocketIonPalette.brandRingStrokeDark,
        light: PocketIonPalette.brandRingStrokeLight
    )
    public static let brandRingTrack = dynamicColor(
        dark: PocketIonPalette.brandRingTrackDark,
        light: PocketIonPalette.brandRingTrackLight
    )

    public static let surfaceAmberTint = dynamicColor(
        dark: RGB(PocketIonSpec.Palette.amberDark, alpha: 0.14),
        light: RGB(PocketIonSpec.Palette.amberLight, alpha: 0.10)
    )
    public static let surfaceCodeBlock = surfaceCode

    /// Steps v4 vertical rail hairline (`rgba(255,255,255,0.14)` dark / `rgba(12,13,16,0.13)` light).
    public static let stepsRailLine = dynamicColor(
        dark: RGB(white: 1.0, alpha: 0.14),
        light: RGB(PocketIonSpec.Palette.inkLight, alpha: 0.13)
    )
    /// Steps v4 completed dot fill (`muted` at 0.75 dark / 0.60 light).
    public static let stepsRailDoneDot = dynamicColor(
        dark: RGB(PocketIonSpec.Palette.mutedDark, alpha: 0.75),
        light: RGB(PocketIonSpec.Palette.mutedLight, alpha: 0.60)
    )
    /// Markdown's grey chip behind code and keys in a sentence. No border.
    public static let surfaceInlineCode = dynamicColor(
        dark: PocketIonPalette.inlineChipDark,
        light: PocketIonPalette.inlineChipLight
    )
    /// Marker behind `<mark>` text; the text keeps its own colour.
    public static let surfaceMarkHighlight = dynamicColor(
        dark: PocketIonPalette.markDark,
        light: PocketIonPalette.markLight
    )
    /// The Expand capsule under a table, a page or a diagram.
    public static let surfaceTonalCapsule = dynamicColor(
        dark: PocketIonPalette.tonalCapsuleDark,
        light: PocketIonPalette.tonalCapsuleLight
    )
    /// A button inside a content surface, such as a plugin's Open.
    public static let surfaceTonalButton = inkReading.opacity(0.08)
    /// Disc of a finished task.
    public static let surfaceTaskDone = inkReading.opacity(0.14)
    /// Bullets of a list, a step lighter than its numbers.
    public static let inkListBullet = inkMuted.opacity(0.8)
    /// The part of a sound that hasn't played yet.
    public static let inkUnplayed = inkReading.opacity(0.25)
    public static let surfaceDiffAdd = dynamicColor(
        dark: RGB(PocketIonSpec.Palette.emeraldDark, alpha: 0.14),
        light: RGB(PocketIonSpec.Palette.emeraldLight, alpha: 0.12)
    )
    public static let surfaceDiffRemove = dynamicColor(
        dark: RGB(PocketIonSpec.Palette.coralDark, alpha: 0.14),
        light: RGB(PocketIonSpec.Palette.coralLight, alpha: 0.12)
    )
    public static let sheetHandle = dynamicColor(
        dark: RGB(white: 1.0, alpha: 0.24),
        light: RGB(PocketIonSpec.Palette.inkLight, alpha: 0.18)
    )
    /// Modal sheet scrim overlay (`0.35` dark / `0.18` light per Motion 01).
    public static let sheetScrimOverlay = dynamicColor(
        dark: RGB(white: 0.0, alpha: 0.35),
        light: RGB(white: 0.0, alpha: 0.18)
    )
    public static let scrimOverlay = dynamicColor(
        dark: RGB(white: 0.0, alpha: 0.55),
        light: RGB(white: 0.0, alpha: 0.28)
    )
    public static let glassShadow = dynamicColor(
        dark: PocketIonPalette.glassShadowDark,
        light: PocketIonPalette.glassShadowLight
    )
    public static let surfaceInput = dynamicColor(dark: PocketIonPalette.cardDark, light: PocketIonPalette.cardLight)
    public static let surfaceBadge = surfaceWell
    /// The grey circle of Stop and its square. The dark well can hardly be seen on the dark box.
    public static let composerStopBackground = dynamicColor(
        dark: RGB(PocketIonSpec.Palette.inkDark, alpha: 0.10),
        light: PocketIonPalette.wellLight
    )
    public static let composerStopIcon = statusError
    public static let composerOuterRim = glassControlBorder
    public static let composerUserBubble = surfaceBubble

    // MARK: - Syntax Highlighting Palette (Dark & Light)

    public static let syntaxComment = dynamicColor(dark: PocketIonPalette.mutedDark, light: PocketIonPalette.mutedLight)
    public static let syntaxKeyword = dynamicColor(dark: PocketIonPalette.violetDarkGlyph, light: PocketIonPalette.violetLight)
    public static let syntaxString = dynamicColor(dark: PocketIonPalette.emeraldDark, light: PocketIonPalette.emeraldLightText)
    public static let syntaxNumber = dynamicColor(dark: PocketIonPalette.amberDark, light: PocketIonPalette.amberLightText)
    public static let syntaxType = dynamicColor(dark: PocketIonPalette.ionBlueDark, light: PocketIonPalette.ionBlueLight)
    public static let syntaxFunction = dynamicColor(dark: PocketIonPalette.cyanDark, light: PocketIonPalette.cyanLight)
    public static let syntaxProperty = dynamicColor(dark: PocketIonPalette.coralDarkGlyph, light: PocketIonPalette.coralLightText)
    public static let syntaxPlain = inkLabel

    // MARK: - UIKit Dynamic Bridge Helpers (for UINavigationController / TextKit 2 / Share Extension)

    #if canImport(UIKit)
    public static var canvasObsidianUIColor: UIColor {
        dynamicUIColor(dark: PocketIonPalette.canvasDark, light: PocketIonPalette.canvasLight)
    }
    public static var surfaceSheetUIColor: UIColor {
        dynamicUIColor(dark: PocketIonPalette.drawerSheetDark, light: PocketIonPalette.drawerSheetLight)
    }
    public static var accentPeriwinkleUIColor: UIColor {
        dynamicUIColor(dark: PocketIonPalette.ionBlueDark, light: PocketIonPalette.ionBlueLight)
    }
    public static var inkReadingUIColor: UIColor {
        dynamicUIColor(dark: PocketIonPalette.inkDark, light: PocketIonPalette.inkLight)
    }
    public static var inkSecondaryUIColor: UIColor {
        dynamicUIColor(dark: PocketIonPalette.secondaryDark, light: PocketIonPalette.secondaryLight)
    }
    public static var surfaceInlineCodeUIColor: UIColor {
        dynamicUIColor(dark: PocketIonPalette.inlineChipDark, light: PocketIonPalette.inlineChipLight)
    }
    public static var surfaceMarkHighlightUIColor: UIColor {
        dynamicUIColor(dark: PocketIonPalette.markDark, light: PocketIonPalette.markLight)
    }
    public static var surfaceCardUIColor: UIColor {
        dynamicUIColor(dark: PocketIonPalette.cardDark, light: PocketIonPalette.cardLight)
    }
    public static var statusWaitingUIColor: UIColor {
        dynamicUIColor(dark: PocketIonPalette.amberDark, light: PocketIonPalette.amberLightText)
    }
    public static var subtleBorderUIColor: UIColor {
        dynamicUIColor(dark: PocketIonPalette.hairlineDark, light: PocketIonPalette.hairlineLight)
    }
    #endif

    // MARK: - HIG Geometry Invariants (Delegated to PocketIonRadii / PocketIonMetrics)

    public static let minTouchTargetPt: CGFloat = PocketIonMetrics.minTouchTargetPt
    public static let cardCornerRadiusPt: CGFloat = PocketIonRadii.card
    public static let sheetCornerRadiusPt: CGFloat = PocketIonRadii.sheet
    public static let floatingSheetCornerRadiusPt: CGFloat = PocketIonRadii.floatingSheet
    public static let chipCornerRadiusPt: CGFloat = PocketIonRadii.chip
    public static let floatingTabBarCornerRadiusPt: CGFloat = PocketIonRadii.floatingTabBar
    public static let fabDiameterPt: CGFloat = 56.0

    // MARK: - Semantic Typography (Backward-Compatible Bridge to PocketIonTypography)

    public enum TypographyTier: Sendable, Equatable {
        case largeTitle
        case headline
        case reading
        case evidence
        case process
        case metadata
        case eyebrow
        case chrome

        public var v2Style: PocketIonTypography.Style {
            switch self {
            case .largeTitle: return .largeTitle
            case .headline: return .headline
            case .reading: return .subhead
            case .evidence: return .calloutSemibold
            case .process: return .footnote
            case .metadata: return .monoRegular
            case .eyebrow: return .footnoteSemibold
            case .chrome: return .subheadSemibold
            }
        }

        public var font: Font {
            v2Style.fixedFont
        }
    }
}
