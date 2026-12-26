package dev.antigravity.android.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.shared.model.UeSpec

/**
 * Closed 7-slot PocketIon v2 accent & icon carrier palette (Board 001 + Board 002).
 *
 * Replaces v1 Indigo → [VIOLET] (higher perceptual separation ΔE from Ion Blue) and
 * v1 Teal → [CYAN] (clearer separation from Emerald), with paired fill and WCAG AA (>= 4.5:1)
 * text/glyph tokens for both Obsidian Dark and Porcelain Light themes.
 */
enum class PocketIonAccentSlot {
    /** Online · success · switches · Request Review. */
    EMERALD,

    /** Running agent · progress · Auto · @mentions. */
    ION_BLUE,

    /** Plans · rules · merged (v2 replacement for Indigo). */
    VIOLET,

    /** Plugins · skills · MCP (v2 replacement for Teal). */
    CYAN,

    /** Needs you · Turbo — signal only, never a solid button fill. */
    AMBER,

    /** Stop · errors · deletions. */
    CORAL,

    /** Settings · folders · monochrome brand mark. */
    NEUTRAL,
    ;

    /** Base chromatic fill/dot color for this slot. */
    fun fillColor(colors: AntigravityExtendedColors): Color = when (this) {
        EMERALD -> colors.slotEmerald
        ION_BLUE -> colors.slotIonBlue
        VIOLET -> colors.slotViolet
        CYAN -> colors.slotCyan
        AMBER -> colors.slotAmber
        CORAL -> colors.slotCoral
        NEUTRAL -> colors.slotNeutral
    }

    /** WCAG AA (>= 4.5:1) foreground text / badge glyph color for this slot. */
    fun textColor(colors: AntigravityExtendedColors): Color = when (this) {
        EMERALD -> colors.slotEmeraldText
        ION_BLUE -> colors.slotIonBlueText
        VIOLET -> colors.slotVioletText
        CYAN -> colors.slotCyanText
        AMBER -> colors.slotAmberText
        CORAL -> colors.slotCoralText
        NEUTRAL -> colors.slotNeutralText
    }

    /** Top stop of the 34×28dp Liquid Glass tinted capsule gradient (Board 002). */
    fun capsuleTopFill(colors: AntigravityExtendedColors): Color {
        val base = fillColor(colors)
        return base.copy(alpha = if (colors.isDark) 0.24f else 0.16f)
    }

    /** Bottom stop of the 34×28dp Liquid Glass tinted capsule gradient (Board 002). */
    fun capsuleBottomFill(colors: AntigravityExtendedColors): Color {
        val base = fillColor(colors)
        return base.copy(alpha = if (colors.isDark) 0.12f else 0.08f)
    }

    /** 1dp crystal border around the 34×28dp tinted capsule (Board 002). */
    fun capsuleBorderColor(colors: AntigravityExtendedColors): Color {
        val base = fillColor(colors)
        return base.copy(alpha = if (colors.isDark) 0.30f else 0.26f)
    }

    /** Subtle top inner specular highlight on the 34×28dp capsule (Board 002). */
    fun capsuleSpecularColor(colors: AntigravityExtendedColors): Color =
        Color.White.copy(alpha = if (colors.isDark) 0.20f else 0.85f)

    /** Android 16 M3 40×40dp r12 icon container fill (Board 005). */
    fun androidIconBoxFill(colors: AntigravityExtendedColors): Color = when (this) {
        NEUTRAL -> colors.androidIconBoxNeutral
        else -> fillColor(colors).copy(alpha = if (colors.isDark) 0.16f else 0.12f)
    }
}

/**
 * Centralized PocketIon v2 typography scale aligned 1:1 with `v2-ds-standard` (Android M3 type scale)
 * and Boards 001 / 005.
 *
 * Usage contract (`v2-ds-standard`):
 * - Top app bar: [titleLarge] (`22/28 · 400`)
 * - List rows: [bodyLarge] (`16/24 · 400`) + [bodyMedium] (`14/20 · 400`)
 * - Buttons: [labelLarge] (`14/20 · 500`) / [titleMedium] (`16/24 · 500` for M56 buttons)
 * - Chat prose: [bodyLarge] (`16/24 · 400`)
 * - Code / commands: [mono12]..[mono14] (`Roboto Mono 12–14sp`, never below `11sp`)
 */
@Immutable
data class PocketIonTypographyScale(
    // Official 11-tier Android Material 3 type scale (`v2-ds-standard`)
    /** 32sp / 40sp · 400 — M3 headlineLarge (large page titles below the top bar). */
    val headlineLarge: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 32.sp,
        lineHeight = 40.sp,
    ),
    /** 28sp / 36sp · 400 — M3 headlineMedium. */
    val headlineMedium: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 28.sp,
        lineHeight = 36.sp,
    ),
    /** 24sp / 32sp · 400 — M3 headlineSmall. */
    val headlineSmall: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 24.sp,
        lineHeight = 32.sp,
    ),
    /** 22sp / 28sp · 400 — M3 titleLarge (Top app bar). */
    val titleLarge: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    ),
    /** 16sp / 24sp · 500 — M3 titleMedium (M56 buttons, sheet titles, emphasized rows). */
    val titleMedium: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    /** 14sp / 20sp · 500 — M3 titleSmall. */
    val titleSmall: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    /** 16sp / 24sp · 400 — M3 bodyLarge (Rows primary + Chat prose). */
    val bodyLarge: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    /** 14sp / 20sp · 400 — M3 bodyMedium (Rows secondary). */
    val bodyMedium: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    /** 12sp / 16sp · 400 — M3 bodySmall. */
    val bodySmall: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    /** 14sp / 20sp · 500 — M3 labelLarge (S40 buttons & primary interactive chrome). */
    val labelLarge: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    /** 12sp / 16sp · 500 — M3 labelMedium (Section captions & chips). */
    val labelMedium: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    /** 11sp / 16sp · 500 — M3 labelSmall (floor: never below 11sp). */
    val labelSmall: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
    ),

    // Semantic v2 cross-board & Monospace convenience tokens (Boards 001, 002, 005)
    /** 28sp / 700 Bold — hero display title ("Pick up?"). */
    val title: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp,
    ),
    /** 17sp / 600 SemiBold — confirmation headline ("Run this command?"). */
    val headline: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 23.sp,
        letterSpacing = (-0.2).sp,
    ),
    /** 16sp / 400 Normal — Android M3 list row primary label (Board 005 / v2-ds-standard). */
    val rowTitle: TextStyle = bodyLarge,
    /** 14sp / 400 Normal — Android M3 two-line list row subtitle (v2-ds-standard). */
    val rowSubtitle: TextStyle = bodyMedium,
    /** 16sp / 400 Normal — Chat reading prose (v2-ds-standard Android bodyLarge). */
    val body: TextStyle = bodyLarge,
    /** 15sp / 600 SemiBold — emphasized labels & compact rows. */
    val bodyEmphasis: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    ),
    /** 13sp / 400 Normal — compact secondary metadata. */
    val secondary: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    /** 13sp / 600 SemiBold — section eyebrows & filter pills (Board 001 / v2-ds-standard). */
    val eyebrow: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    /** 12sp / 600 SemiBold — uppercase section headers. */
    val sectionCaption: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp,
    ),
    /** 12sp / 400 Monospace — compact code & attachment chip filenames (`Roboto Mono 12–14`). */
    val mono12: TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    /** 13sp / 400 Monospace — default shell commands, file paths, code blocks (`Roboto Mono 12–14`). */
    val mono: TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    /** 14sp / 400 Monospace — expanded command & diff reader (`Roboto Mono 12–14`). */
    val mono14: TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    /** 12.5sp / 600 Monospace — diff +/- counters, step counters, chip filenames (Board 002). */
    val monoEmphasis: TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
    ),
    /** 11sp / 500 Monospace — compact timestamps, risk badges & line numbers (never below 11sp). */
    val monoCompact: TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
    ),
    /** From this text size setting on, the largest before those for accessibility, a title may take a second line. */
    val largeTextFrom: Float = 1.3f,
) {
    /** Hard floor per `v2-ds-standard`: never render UI text below 11sp. */
    val minimumFontSizeSp: Float get() = 11f
}

/**
 * Centralized PocketIon v2 icon size scale (`v2-ds-standard`: 13 / 15 / 18 / 20 / 22 / 24dp).
 * One stroke set on a 24dp grid, 2.0dp stroke (`2.2–2.6` only below `15dp`).
 */
@Immutable
data class PocketIonIconSizes(
    /** 13dp inline metadata / git branch glyph. */
    val inline: Dp = 13.dp,
    /** 15dp filled glyph inside 34×28dp capsule badges. */
    val badge: Dp = 15.dp,
    /** 18dp compact row glyph & neutral-capsule file icon. */
    val row: Dp = 18.dp,
    /** 20dp toolbar glyph & Android 40×40 icon box glyph. */
    val toolbar: Dp = 20.dp,
    /** 22dp brand mark, progress ring and drawer glyph: what stands in no bar and not in the composer. */
    val mark: Dp = 22.dp,
    /** 24dp glyph in the composer (`+` and the microphone are the same) and in a bar. */
    val composer: Dp = UeSpec.Icon.BAR.dp,
    /** 24dp Android top app bar / navigation bar icon. */
    val androidBar: Dp = 24.dp,
    /** Canonical stroke width on 24dp icon grid. */
    val strokeWidth: Dp = 2.dp,
)

/**
 * Centralized PocketIon v2 spacing & row-rhythm specification (`v2-ds-standard` + Board 005).
 *
 * Canonical step scale: `2 · 4 · 6 · 8 · 10 · 12 · 14 · 16 · 20 · 24 · 28 · 32 · 40 · 48 dp`.
 * Guarantees a single consistent leading slot per stack so text edges always align vertically
 * and no icon ever touches a card edge. What `specs/ue/ue-spec.json` has comes from there.
 */
@Immutable
data class PocketIonSpacing(
    // Canonical 14-step scale (`v2-ds-standard`)
    val s2: Dp = 2.dp,
    val s4: Dp = 4.dp,
    val s6: Dp = 6.dp,
    val s8: Dp = 8.dp,
    val s10: Dp = 10.dp,
    val s12: Dp = 12.dp,
    val s14: Dp = 14.dp,
    val s16: Dp = 16.dp,
    val s20: Dp = 20.dp,
    val s24: Dp = 24.dp,
    val s28: Dp = 28.dp,
    val s32: Dp = 32.dp,
    val s40: Dp = 40.dp,
    val s48: Dp = 48.dp,

    // Semantic aliases
    val xxs: Dp = 2.dp,
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 20.dp,
    val xxl: Dp = 24.dp,
    val xxxl: Dp = 32.dp,

    // Screen & section rhythm
    val screenHorizontal: Dp = UeSpec.Distance.EDGE.dp,
    /** Between the titled sections of a page or a sheet. */
    val sectionGap: Dp = UeSpec.Distance.SECTION.dp,
    val cardGap: Dp = 8.dp,
    val cardInnerPadding: Dp = UeSpec.Distance.INSET.dp,
    val cardInnerVerticalPadding: Dp = 12.dp,

    // Android 16 M3 Row Rhythm (`v2-ds-standard`). Least heights: a row with large text grows.
    val androidRowLeadingInset: Dp = UeSpec.Distance.INSET.dp,
    val androidRowLeadSlotWidth: Dp = UeSpec.Row.SLOT.dp,
    val androidRowLeadToTextGap: Dp = UeSpec.Distance.ICON_GAP.dp,
    val androidRowTextToTrailingGap: Dp = 16.dp,
    val androidRowTrailingInset: Dp = UeSpec.Distance.INSET.dp,
    /** Where a row's text starts, from the edge of its box. */
    val androidRowTextStartX: Dp = androidRowLeadingInset + androidRowLeadSlotWidth + androidRowLeadToTextGap,
    val androidRowSingleLineHeight: Dp = UeSpec.Row.ONE.dp,
    val androidRowTwoLineHeight: Dp = UeSpec.Row.TWO.dp,
    /** Segmented M3 list items use 2dp gaps instead of hairline dividers (Board 005). */
    val androidSegmentedRowGap: Dp = 2.dp,

    // Compact Grouped-Card / Capsule Row Rhythm (Board 001 + Board 002 + Board 005)
    val compactRowLeadingInset: Dp = 16.dp,
    val compactRowLeadSlotWidth: Dp = 34.dp,
    val compactRowLeadToTextGap: Dp = 12.dp,
    val compactRowTextToTrailingGap: Dp = 12.dp,
    val compactRowTrailingInset: Dp = 14.dp,
    val compactRowTrailingButtonInset: Dp = 16.dp,
    /** Hairline divider inset = 16 + 34 + 12 = 62dp (Board 002 + Board 005). */
    val compactRowDividerInset: Dp = 62.dp,
    val compactRowSingleLineHeight: Dp = 54.dp,
    val compactRowTwoLineHeight: Dp = 60.dp,
    val streamCardMinHeight: Dp = 52.dp,
    val streamCardVerticalPadding: Dp = 10.dp,
)

/**
 * Centralized PocketIon v2 corner radii aligned 1:1 with `v2-ds-standard` Android M3 shape scale
 * (`4 · 8 · 12 · 16 · 20 · 28 · 32 · full`) + semantic component roles.
 */
@Immutable
data class PocketIonRadii(
    // Official Android M3 Shape Scale (`v2-ds-standard`)
    /** Between the rows of a box. */
    val xs4: Dp = UeSpec.Corner.BETWEEN.dp,
    val sm8: Dp = 8.dp,
    val md12: Dp = 12.dp,
    val lg16: Dp = 16.dp,
    val xl20: Dp = 20.dp,
    val xxl28: Dp = 28.dp,
    val xxxl32: Dp = 32.dp,
    val full: Dp = 100.dp,

    // Semantic component radii
    /** Full capsule pill for controls, CTAs, status pills & chips (`v2-ds-standard`: full). */
    val capsule: Dp = 100.dp,
    /** A box: grouped content cards on Android (`v2-ds-standard`). */
    val card: Dp = UeSpec.Corner.BOX.dp,
    /** Segmented Android M3 list item card corner radius (Board 005: 16dp). */
    val segmentedRow: Dp = 16.dp,
    /** Bottom sheet / floating modal sheet corner radius (`v2-ds-standard`). */
    val sheet: Dp = UeSpec.Corner.SHEET.dp,
    /** Modal navigation drawer trailing corner radius. */
    val drawer: Dp = 24.dp,
    /** The composer's corner, with one line and with more. */
    val composerPill: Dp = UeSpec.Composer.CORNER.dp,
    /** Inline Android chip corner radius (Board 001: 8dp Android). */
    val chip: Dp = 8.dp,
    /** 30dp floating glass-on-glass attachment chip radius (`v2-ds-standard`: 15dp). */
    val attachmentChip: Dp = 15.dp,
    /** Filter pill: half its height. */
    val filterPill: Dp = UeSpec.Button.CHIP.dp / 2,
    /** 36dp toolbar glass pill radius (`v2-ds-standard`: 18dp). */
    val toolbarPill: Dp = 18.dp,
    /** Button in a row or a card: half its height. */
    val buttonSmall: Dp = UeSpec.Button.ROW.dp / 2,
    /** Full-width button: half its height. */
    val buttonMedium: Dp = UeSpec.Button.FULL.dp / 2,
    /** Android 16 40×40dp leading icon container corner radius (`v2-ds-standard` / Board 005: 12dp). */
    val androidIconBox: Dp = 12.dp,
    /** 34×28dp Liquid Glass capsule icon badge corner radius (`v2-ds-standard`: 14dp). */
    val iconCapsule: Dp = 14.dp,
    /** Code / terminal command block, a picture. */
    val codeBlock: Dp = UeSpec.Corner.CONTENT.dp,
    /** Popover / dropdown menu corner radius. */
    val popover: Dp = 18.dp,
    /** Predictive back gesture corner radius (Board 155: 28dp). */
    val predictiveBack: Dp = 28.dp,
    /** Floating Action Button corner radius. */
    val fab: Dp = 16.dp,
)

/**
 * Centralized PocketIon v2 component dimensions & metrics (`v2-ds-standard` + Boards 002, 004, 005).
 */
@Immutable
data class PocketIonComponentMetrics(
    // Accessible touch target baseline (Android Material 3)
    val minTouchTarget: Dp = UeSpec.Button.BAR.dp,

    // Android M3 Expressive Round Buttons (`v2-ds-standard`)
    /** Full-width primary/approval button height (`tonal + filled`, 16sp Medium). */
    val buttonMediumHeight: Dp = UeSpec.Button.FULL.dp,
    val buttonMediumDenyMinWidth: Dp = 120.dp,
    val buttonMediumHorizontalPadding: Dp = 24.dp,
    /** Inline/card action button height (`text / tonal / filled`, 14sp Medium). */
    val buttonSmallHeight: Dp = UeSpec.Button.ROW.dp,
    val buttonSmallHorizontalPadding: Dp = 16.dp,

    // 34×28dp Tinted Capsule Icon Badge (`v2-ds-standard` + Boards 002, 004, 005)
    val iconBadgeWidth: Dp = 34.dp,
    val iconBadgeHeight: Dp = 28.dp,
    val iconBadgeGlyphSize: Dp = 15.dp,
    val iconBadgeFileGlyphSize: Dp = 18.dp,
    val iconBadgeBorderWidth: Dp = 1.dp,

    // Android 16 40×40dp List Leading Icon Box (`v2-ds-standard` + Boards 004, 005)
    val androidIconBoxSize: Dp = 40.dp,
    val androidIconBoxGlyphSize: Dp = 20.dp,
    val androidIconBoxFileGlyphSize: Dp = 22.dp,
    val androidIconBoxWideGlyphSize: Dp = 29.dp,

    // Filter Pill & Floating Glass Controls (`v2-ds-standard` + Board 002)
    /** Filter pill ("All 8" / "Docs 3", `v2-ds-standard`). */
    val filterPillHeight: Dp = UeSpec.Button.CHIP.dp,
    val filterPillHorizontalPadding: Dp = 13.dp,
    /** 36dp floating glass toolbar pill ("MacBook Pro", `+128 −14`, `v2-ds-standard`: height 36, padH 14, r18). */
    val toolbarPillHeight: Dp = 36.dp,
    val glassCircleButtonSize: Dp = 44.dp,
    val glassPillHeight: Dp = 40.dp,
    val glassDiffPillHeight: Dp = 36.dp,
    val glassDonePillHeight: Dp = 38.dp,
    val glassPillHorizontalPadding: Dp = 14.dp,
    val glassBorderWidth: Dp = 1.dp,

    // Legacy / Cross-Platform Capsule CTA Aliases
    val ctaHeight: Dp = 48.dp,
    val compactCtaHeight: Dp = 44.dp,
    val approvalCtaHeight: Dp = 56.dp,
    val approvalDenyMinWidth: Dp = 120.dp,
    val ctaHorizontalPadding: Dp = 20.dp,

    // Attachment Chip (`v2-ds-standard` + Board 002: 30dp height, glass-on-glass fill)
    val attachmentChipHeight: Dp = 30.dp,
    val attachmentChipStartPadding: Dp = 10.dp,
    val attachmentChipEndPadding: Dp = 10.dp,
    val attachmentChipGap: Dp = 6.dp,
    val attachmentChipCloseSize: Dp = 20.dp,

    // Composer: one row that never moves (`v2-ds-composer-model`)
    /** The box with one line. */
    val composerHeight: Dp = UeSpec.Composer.HEIGHT.dp,
    /** The room of `+` and of the one button. */
    val composerButton: Dp = UeSpec.Composer.BUTTON.dp,
    /** From those two to the sides and the bottom of the box. */
    val composerInset: Dp = UeSpec.Composer.INSET.dp,
    /** From `+` to what stands beside it. */
    val composerGap: Dp = UeSpec.Distance.INLINE.dp,
    /** Where the text starts with two lines. */
    val composerTextInset: Dp = UeSpec.Distance.INSET.dp,
    /** The circle inside the button's room. */
    val composerCircle: Dp = UeSpec.Composer.CIRCLE.dp,
    /** The coral square of stop, on the soft circle and on the solid one. */
    val composerStopSquare: Dp = 14.dp,
    val composerMaxVisibleLines: Int = 6,

    // Progress Indicators (Board 002 + Board 154)
    val progressRingInlineSize: Dp = 15.dp,
    val progressRingHeroSize: Dp = 30.dp,
    val progressRingStrokeWidth: Dp = 1.8.dp,
    val progressSegmentHeight: Dp = 4.dp,
    val progressSegmentGap: Dp = 3.dp,
    val wavyProgressAmplitude: Dp = 2.dp,
    val wavyProgressWavelength: Dp = 20.dp,

    // Switch, Sheet Handle & Misc
    val switchWidth: Dp = 51.dp,
    val switchHeight: Dp = 31.dp,
    val switchThumbSize: Dp = 27.dp,
    val sheetHandleWidth: Dp = 32.dp,
    val sheetHandleHeight: Dp = 4.dp,
    val sheetTopInset: Dp = 8.dp,
    val statusDotSize: Dp = 8.dp,
    val dividerThickness: Dp = 1.dp,
    val fabSize: Dp = 56.dp,
)

/**
 * Floating-layer glass & glass-on-glass surface tokens (Board 002).
 *
 * Strictly reserved for floating chrome (top bar pills, floating composer, popovers);
 * content cards stay on solid surfaces for maximum legibility.
 */
@Immutable
data class PocketIonGlassTokens(
    val isDark: Boolean,
    /** Floating control surface top vertical gradient stop. */
    val controlTopFill: Color,
    /** Floating control surface bottom vertical gradient stop. */
    val controlBottomFill: Color,
    /** 1dp crystal rim border around floating controls. */
    val controlBorder: Color,
    /** Subtle top inner specular highlight. */
    val controlSpecularTop: Color,
    /** Glass-on-glass nested chip fill (e.g. attachment chips inside the composer). */
    val nestedChipFill: Color,
    /** Glass-on-glass nested chip 1dp border. */
    val nestedChipBorder: Color,
    /** Modal sheet scrim color + opacity (Board 153: 0.35 dark / 0.18 light). */
    val sheetScrimColor: Color,
    /** Modal navigation drawer scrim color + opacity (Board 155: 0.32 dark / 0.18 light). */
    val drawerScrimColor: Color,
    /** Floating sheet translucent container fill (Boards 153/160). */
    val floatingSheetSurface: Color,
) {
    companion object {
        fun forTheme(darkTheme: Boolean): PocketIonGlassTokens = if (darkTheme) {
            PocketIonGlassTokens(
                isDark = true,
                controlTopFill = Color.White.copy(alpha = 0.10f),
                controlBottomFill = Color.White.copy(alpha = 0.04f),
                controlBorder = Color.White.copy(alpha = 0.13f),
                controlSpecularTop = Color.White.copy(alpha = 0.20f),
                nestedChipFill = Color(UeSpec.Palette.INK_DARK).copy(alpha = 0.10f),
                nestedChipBorder = Color.White.copy(alpha = 0.14f),
                sheetScrimColor = Color.Black.copy(alpha = 0.35f),
                drawerScrimColor = Color.Black.copy(alpha = 0.32f),
                floatingSheetSurface = Color(0xFF1E1F22).copy(alpha = 0.94f),
            )
        } else {
            PocketIonGlassTokens(
                isDark = false,
                controlTopFill = Color.White.copy(alpha = 0.92f),
                controlBottomFill = Color.White.copy(alpha = 0.72f),
                controlBorder = Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.11f),
                controlSpecularTop = Color.White.copy(alpha = 0.95f),
                nestedChipFill = Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.06f),
                nestedChipBorder = Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.10f),
                sheetScrimColor = Color.Black.copy(alpha = 0.18f),
                drawerScrimColor = Color.Black.copy(alpha = 0.18f),
                floatingSheetSurface = Color(0xFFF9FAFB).copy(alpha = 0.96f),
            )
        }
    }
}

/**
 * Single root style configuration object aggregating all PocketIon v2 design tokens.
 * Consumed via [MaterialTheme.pocketIon] or [LocalPocketIonStyle].
 */
@Immutable
data class PocketIonStyleConfig(
    val colors: AntigravityExtendedColors,
    val typography: PocketIonTypographyScale,
    val iconSizes: PocketIonIconSizes,
    val spacing: PocketIonSpacing,
    val radii: PocketIonRadii,
    val metrics: PocketIonComponentMetrics,
    val glass: PocketIonGlassTokens,
    val profile: AntigravityDesignProfile,
    val reducedMotion: Boolean = false,
)

val LocalPocketIonTypography = staticCompositionLocalOf { PocketIonTypographyScale() }
val LocalPocketIonIconSizes = staticCompositionLocalOf { PocketIonIconSizes() }
val LocalPocketIonSpacing = staticCompositionLocalOf { PocketIonSpacing() }
val LocalPocketIonRadii = staticCompositionLocalOf { PocketIonRadii() }
val LocalPocketIonMetrics = staticCompositionLocalOf { PocketIonComponentMetrics() }
val LocalPocketIonGlass = staticCompositionLocalOf { PocketIonGlassTokens.forTheme(darkTheme = true) }

val LocalPocketIonStyle = staticCompositionLocalOf {
    PocketIonStyleConfig(
        colors = AntigravityDesignTokens.extendedColors(darkTheme = true),
        typography = PocketIonTypographyScale(),
        iconSizes = PocketIonIconSizes(),
        spacing = PocketIonSpacing(),
        radii = PocketIonRadii(),
        metrics = PocketIonComponentMetrics(),
        glass = PocketIonGlassTokens.forTheme(darkTheme = true),
        profile = AntigravityDesignProfile.forSdkInt(),
        reducedMotion = false,
    )
}

/** Convenience accessor for the unified PocketIon v2 style configuration. */
val MaterialTheme.pocketIon: PocketIonStyleConfig
    @Composable
    @ReadOnlyComposable
    get() = LocalPocketIonStyle.current

val MaterialTheme.pocketIonTypography: PocketIonTypographyScale
    @Composable
    @ReadOnlyComposable
    get() = LocalPocketIonTypography.current

val MaterialTheme.pocketIonIconSizes: PocketIonIconSizes
    @Composable
    @ReadOnlyComposable
    get() = LocalPocketIonIconSizes.current

val MaterialTheme.pocketIonSpacing: PocketIonSpacing
    @Composable
    @ReadOnlyComposable
    get() = LocalPocketIonSpacing.current

val MaterialTheme.pocketIonRadii: PocketIonRadii
    @Composable
    @ReadOnlyComposable
    get() = LocalPocketIonRadii.current

val MaterialTheme.pocketIonMetrics: PocketIonComponentMetrics
    @Composable
    @ReadOnlyComposable
    get() = LocalPocketIonMetrics.current

val MaterialTheme.pocketIonGlass: PocketIonGlassTokens
    @Composable
    @ReadOnlyComposable
    get() = LocalPocketIonGlass.current

private val WholeLines = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/** Gives a text the full height of its lines, as the boards draw it; without this Compose trims the first and the last. */
fun TextStyle.wholeLines(): TextStyle = copy(lineHeightStyle = WholeLines)
