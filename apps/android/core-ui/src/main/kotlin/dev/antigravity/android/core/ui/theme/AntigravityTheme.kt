package dev.antigravity.android.core.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.motion.LocalReducedMotion
import dev.antigravity.android.core.ui.motion.rememberPrefersReducedMotion
import dev.antigravity.shared.model.UeSpec

private val BrandRingStopsLight = listOf(
    0f to Color(0xFF1746C4),
    0.35f to Color(0xFF255CE6),
    0.66f to Color(0xFF6A9DFF),
    0.76f to Color(0xFFF6CF73),
    1f to Color(0xFFE8A81E),
)

private val BrandRingStopsDark = listOf(
    0f to Color(0xFF3F6FF5),
    0.35f to Color(0xFF6F9DFF),
    0.66f to Color(0xFFC3D6FF),
    0.76f to Color(0xFFFBE7B4),
    1f to Color(0xFFF7C750),
)

/**
 * Extended PocketIon v2 semantic design tokens providing 1:1 color & status parity across
 * Obsidian Dark (`#08090A` / `#131416`) and Porcelain Light (`#F4F5F7` / `#FFFFFF`) themes
 * (Board 001 + Board 002), while locking all 4 semantic status hues even when Android 12–15
 * Material You Dynamic Color is enabled.
 *
 * Every text token passes WCAG AA (>= 4.5:1) on its intended surface.
 * Dark surface elevation ladder stays strictly monotonic and pure neutral carbon (`B - R <= 4`):
 * `canvasObsidian (#08090A) < surfaceObsidian (#0E0F11) < surfaceCard (#131416) < surfaceBubble (#18191B) < surfaceElevated (#1B1C1E) < surfaceWell (#1D1E20) < surfacePopover (#222326)`.
 */
@Immutable
data class AntigravityExtendedColors(
    val isDark: Boolean,
    // Surfaces & Borders (Board 001 + Board 002)
    val canvasObsidian: Color,
    val surfaceObsidian: Color,
    val surfaceCard: Color,
    val surfaceSheet: Color,
    val surfacePill: Color,
    val surfaceSubtleBox: Color,
    val surfaceElevated: Color,
    val surfaceRowBox: Color,
    val surfacePopover: Color,
    val surfaceActiveTab: Color,
    val cardBorder: Color,
    val subtleDivider: Color,
    // Brand Accents & CTAs
    val accentPeriwinkle: Color,
    val accentSecondary: Color,
    val inkOnPrimaryCta: Color,
    val inkOnAmberCta: Color,
    val pillActiveBackground: Color,
    val pillActiveForeground: Color,
    // Locked Semantic Status Palette (Cross-Platform Invariant, WCAG AA >= 4.5:1)
    val statusRunning: Color,
    val statusWaiting: Color,
    val statusDone: Color,
    val statusError: Color,
    // Ink & Text Hierarchy (Board 001, WCAG AA >= 4.5:1)
    val inkReading: Color,
    val inkLabel: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    // Extended Component Tokens
    val surfaceSelectionTint: Color,
    val surfaceAmberTint: Color,
    val surfaceCodeBlock: Color,
    val inkInlineCode: Color,
    val surfaceDiffAdd: Color,
    val surfaceDiffRemove: Color,
    val ringTrack: Color,
    // Syntax Highlighting Palette
    val syntaxComment: Color,
    val syntaxKeyword: Color,
    val syntaxString: Color,
    val syntaxNumber: Color,
    val syntaxType: Color,
    val syntaxFunction: Color,
    val syntaxProperty: Color,
    // Additional Rich Markdown & Chrome Tokens
    val surfaceKbd: Color = if (isDark) Color(UeSpec.Palette.WELL_DARK) else Color(UeSpec.Palette.WELL_LIGHT),
    val inkKbd: Color = if (isDark) Color(UeSpec.Palette.INK_DARK) else Color(UeSpec.Palette.INK_LIGHT),
    val surfaceMarkHighlight: Color = if (isDark) Color(UeSpec.Palette.AMBER_DARK).copy(alpha = 0.26f) else Color(0xFFFFE082).copy(alpha = 0.55f),
    val inkMarkHighlight: Color = if (isDark) Color(0xFFFFF3D6) else Color(0xFF4A3000),
    val surfaceInput: Color = if (isDark) Color(UeSpec.Palette.CARD_DARK) else Color(UeSpec.Palette.CARD_LIGHT),
    val surfaceBadge: Color = if (isDark) Color(UeSpec.Palette.WELL_DARK) else Color(UeSpec.Palette.WELL_LIGHT),
    val sheetHandle: Color = if (isDark) Color(UeSpec.Palette.MUTED_DARK) else Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.40f),
    /** The sidebar. In light it is lighter than the page beside it, not the grey of a field. */
    val surfaceDrawer: Color = if (isDark) Color(0xFF17181A) else Color(0xFFF9FAFB),
    val composerStopBackground: Color = if (isDark) Color(UeSpec.Palette.WELL_DARK) else Color(UeSpec.Palette.WELL_LIGHT),
    val composerStopIcon: Color = if (isDark) Color(UeSpec.Palette.CORAL_DARK) else Color(UeSpec.Palette.CORAL_LIGHT),
    val composerOuterRim: Color = if (isDark) Color.White.copy(alpha = 0.09f) else Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.10f),
    val composerUserBubble: Color = if (isDark) Color(UeSpec.Palette.BUBBLE_DARK) else Color(UeSpec.Palette.BUBBLE_LIGHT),
    /** Pure Obsidian Monochrome primary CTA anchor (Porcelain White on Dark, Obsidian Ink on Light). */
    val monochromeCtaBackground: Color = if (isDark) Color(UeSpec.Palette.INK_DARK) else Color(UeSpec.Palette.INK_LIGHT),
    val monochromeCtaForeground: Color = if (isDark) Color(UeSpec.Palette.CANVAS_DARK) else Color(0xFFFFFFFF),
    /** Machined obsidian top/bottom micro-gradient & directional silver specular rim tokens. */
    val composerSurfaceTop: Color = if (isDark) Color(0xFF161719) else Color(0xFFFFFFFF),
    val composerSurfaceBottom: Color = if (isDark) Color(0xFF111214) else Color(0xFFF9FAFB),
    val specularRimTop: Color = if (isDark) Color.White.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.95f),
    val specularRimBottom: Color = if (isDark) Color.White.copy(alpha = 0.04f) else Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.11f),
    val specularRimFocusTop: Color = if (isDark) Color.White.copy(alpha = 0.28f) else Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.22f),
    val specularRimFocusBottom: Color = if (isDark) Color.White.copy(alpha = 0.06f) else Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.15f),
    /** Deep rich cobalt CTA fill for crisp white-label pills (e.g. error card Retry) on tinted surfaces. */
    val accentCobaltCta: Color = if (isDark) Color(0xFF2B63D9) else Color(UeSpec.Palette.BLUE_LIGHT),
    /**
     * Backward-compatible aliases mapped to v2 Violet & Cyan (Board 001):
     * Indigo → Violet (`#B794F6` / `#7C3AED`), Teal → Cyan (`#5FD4E8` / `#0E7490`).
     */
    val capsuleIndigo: Color = if (isDark) Color(0xFFB794F6) else Color(0xFF7C3AED),
    val capsuleTeal: Color = if (isDark) Color(0xFF5FD4E8) else Color(0xFF0E7490),

    // -------------------------------------------------------------------------
    // PocketIon v2 Named Surface & Chrome Tokens (Boards 001, 002, 005)
    // -------------------------------------------------------------------------
    /** User message & selected row fill (Board 001 Bubble: `#18191B` / `#ECEEF1`). */
    val surfaceBubble: Color = if (isDark) Color(UeSpec.Palette.BUBBLE_DARK) else Color(UeSpec.Palette.BUBBLE_LIGHT),
    /** Chips, Deny button, stop well & neutral file capsule fill (Board 001 Well: `#1D1E20` / `#EEF0F3`). */
    val surfaceWell: Color = if (isDark) Color(UeSpec.Palette.WELL_DARK) else Color(UeSpec.Palette.WELL_LIGHT),
    /** Android modal sheet container base (`#141517` dark / `#F9FAFB` light, Boards 099/100). */
    val surfaceSheetContainer: Color = if (isDark) Color(0xFF141517) else Color(0xFFF9FAFB),
    /** Android 16 40×40dp r12 neutral leading icon box (Board 005: `#222326` / `#EEF0F3`). */
    val androidIconBoxNeutral: Color = if (isDark) Color(0xFF222326) else Color(UeSpec.Palette.WELL_LIGHT),
    /** The same box in a sheet, where the row already has that colour (`v2-ds-sheets`). */
    val iconBoxOnSheet: Color = inkReading.copy(alpha = 0.07f),
    /** A button in a sheet that isn't the main one: Retry, Cancel (`v2-ds-sheets`). */
    val buttonOnSheet: Color = inkReading.copy(alpha = if (isDark) 0.12f else 0.08f),
    /** Android M3 Expressive tonal button fill (`v2-ds-standard`: `#2B2C2F` dark / `#E6E8EC` light). */
    val tonalButtonBackground: Color = if (isDark) Color(0xFF2B2C2F) else Color(0xFFE6E8EC),
    /** Android M3 Expressive tonal button foreground (`v2-ds-standard`: `#F4F5F6` dark / `#0C0D10` light). */
    val tonalButtonForeground: Color = if (isDark) Color(UeSpec.Palette.INK_DARK) else Color(UeSpec.Palette.INK_LIGHT),
    /** Fill for a button that cannot be used right now (`v2-ds-standard`: `#141516` dark / `#EBECEE` light). */
    val surfaceOff: Color = if (isDark) Color(UeSpec.Palette.OFF_DARK) else Color(UeSpec.Palette.OFF_LIGHT),
    /** Destructive capsule button background (Board 002: 12% coral wash). */
    val destructiveSurface: Color = if (isDark) Color(UeSpec.Palette.CORAL_DARK).copy(alpha = 0.12f) else Color(UeSpec.Palette.CORAL_LIGHT).copy(alpha = 0.12f),
    /** Destructive capsule button foreground text (Board 002: `#F48A81` dark / `#C2352C` light). */
    val destructiveForeground: Color = if (isDark) Color(UeSpec.Palette.CORAL_TEXT_DARK) else Color(UeSpec.Palette.CORAL_TEXT_LIGHT),
    /** Emerald switch active track (Board 002: `#34C77B`). */
    val switchActiveTrack: Color = Color(0xFF34C77B),
    /** Brand progress ring stroke (`#F0F1F4` dark / `#0C0D10` light, Board 002). */
    val brandRingStroke: Color = if (isDark) Color(0xFFF0F1F4) else Color(UeSpec.Palette.INK_LIGHT),
    /**
     * The ring of the mark, blue and gold at its gap: `mark.ring` in `assets/brand/icon-spec.json`. The gold is in this
     * ring and nowhere else.
     */
    val brandRingStops: List<Pair<Float, Color>> = if (isDark) BrandRingStopsDark else BrandRingStopsLight,
    /** Brand progress ring subtle track (Board 002). */
    val brandRingTrack: Color = if (isDark) Color(0xFFF0F1F4).copy(alpha = 0.16f) else Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.16f),

    // -------------------------------------------------------------------------
    // PocketIon v2 Closed 7-Slot Accent Palette (Board 001 + Board 002)
    // -------------------------------------------------------------------------
    val slotEmerald: Color = if (isDark) Color(UeSpec.Palette.EMERALD_DARK) else Color(UeSpec.Palette.EMERALD_LIGHT),
    val slotEmeraldText: Color = if (isDark) Color(UeSpec.Palette.EMERALD_TEXT_DARK) else Color(UeSpec.Palette.EMERALD_TEXT_LIGHT),
    val slotIonBlue: Color = if (isDark) Color(UeSpec.Palette.BLUE_DARK) else Color(UeSpec.Palette.BLUE_LIGHT),
    val slotIonBlueText: Color = if (isDark) Color(UeSpec.Palette.BLUE_TEXT_DARK) else Color(UeSpec.Palette.BLUE_TEXT_LIGHT),
    val slotViolet: Color = if (isDark) Color(0xFFB794F6) else Color(0xFF7C3AED),
    val slotVioletText: Color = if (isDark) Color(0xFFC4A9F8) else Color(0xFF7C3AED),
    val slotCyan: Color = if (isDark) Color(0xFF5FD4E8) else Color(0xFF0E7490),
    val slotCyanText: Color = if (isDark) Color(0xFF5FD4E8) else Color(0xFF0E7490),
    val slotAmber: Color = if (isDark) Color(UeSpec.Palette.AMBER_DARK) else Color(UeSpec.Palette.AMBER_LIGHT),
    val slotAmberText: Color = if (isDark) Color(UeSpec.Palette.AMBER_TEXT_DARK) else Color(UeSpec.Palette.AMBER_TEXT_LIGHT),
    val slotCoral: Color = if (isDark) Color(UeSpec.Palette.CORAL_DARK) else Color(UeSpec.Palette.CORAL_LIGHT),
    val slotCoralText: Color = if (isDark) Color(UeSpec.Palette.CORAL_TEXT_DARK) else Color(UeSpec.Palette.CORAL_TEXT_LIGHT),
    val slotNeutral: Color = if (isDark) Color(0xFFE8EAEE) else Color(0xFF161B26),
    val slotNeutralText: Color = if (isDark) Color(0xFFE8EAEE) else Color(0xFF161B26),
    /** Steps v4 vertical rail hairline (`rgba(255,255,255,0.14)` dark / `rgba(12,13,16,0.13)` light). */
    val stepsRailLine: Color = if (isDark) Color.White.copy(alpha = 0.14f) else Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.13f),
    /** Steps v4 completed dot fill (`muted` at 0.75 dark / 0.60 light). */
    val stepsRailDoneDot: Color = if (isDark) Color(UeSpec.Palette.MUTED_DARK).copy(alpha = 0.75f) else Color(UeSpec.Palette.MUTED_LIGHT).copy(alpha = 0.60f),

    // -------------------------------------------------------------------------
    // What a reply holds (`v2-ds-chat-render`): text has no frame, what opens has one plain surface
    // -------------------------------------------------------------------------
    /** The one surface for code, files, plugins, sound, diagrams and loading. No border. */
    val surfaceReply: Color = if (isDark) Color(0xFF1B1C1E) else Color(UeSpec.Palette.BUBBLE_LIGHT),
    /** Line under a table head and the bar of a quote. [cardBorder] is the plain hairline. */
    val hairlineStrong: Color = if (isDark) Color.White.copy(alpha = 0.14f) else Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.16f),
    /** Code and keys in a sentence. */
    val surfaceInlineChip: Color = if (isDark) Color.White.copy(alpha = 0.11f) else Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.06f),
    /** The Expand capsule. */
    val surfaceCapsule: Color = if (isDark) Color(UeSpec.Palette.INK_DARK).copy(alpha = 0.11f) else Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.07f),

    // -------------------------------------------------------------------------
    // What can be picked or filled in
    // -------------------------------------------------------------------------
    /** The picked part of a segmented control, and its ink. The ink also names the open conversation in the drawer. */
    val surfaceSegmentSelected: Color = if (isDark) Color(0xFF2E3545) else Color(UeSpec.Palette.BLUE_LIGHT).copy(alpha = 0.14f),
    val inkSelected: Color = if (isDark) Color(0xFFD6E3FF) else Color(UeSpec.Palette.BLUE_LIGHT),
    /** The picked row on a sheet. */
    val surfaceRowSelected: Color = if (isDark) Color(0xFF2B2C2F) else Color(0xFFE8F0FF),
    /** A menu that floats over the page. */
    val surfaceMenu: Color = if (isDark) Color(0xFF2B2C2F) else Color(0xFFFFFFFF),
    /** Around a segmented control and a text field. */
    val outlineControl: Color = if (isDark) Color.White.copy(alpha = 0.12f) else Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.10f),
    val outlineField: Color = if (isDark) Color(0xFF5E6066) else Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.32f),
    /** Line numbers beside code: quieter than any text. */
    val inkLineNumber: Color = if (isDark) Color(0xFF5E6066) else Color(0xFF9A9CA3),
) {
    /** The one button a row can carry, and the bars of a sound still to come. */
    val surfaceRowButton: Color
        get() = inkReading.copy(alpha = 0.08f)

    /** A finished task's box. */
    val surfaceTaskDone: Color
        get() = inkReading.copy(alpha = 0.14f)

    /** Marked words: a wash behind them, the words keep their ink. */
    val surfaceMarkedText: Color
        get() = slotAmber.copy(alpha = 0.28f)

    /** Under what opens. */
    val linkUnderline: Color
        get() = slotIonBlueText.copy(alpha = 0.5f)

    /** Markers of a list. */
    val inkMarker: Color
        get() = inkMuted.copy(alpha = 0.8f)

    /** The scroll indicator of a wide table. */
    val scrollIndicator: Color
        get() = inkReading.copy(alpha = 0.35f)

    /** Behind a video that has no picture yet, in both themes. */
    val videoPosterStart: Color
        get() = Color(0xFF26304A)
    val videoPosterEnd: Color
        get() = Color(0xFF11141C)

    /** An added / a removed line. */
    val surfaceLineAdded: Color
        get() = slotEmerald.copy(alpha = 0.12f)
    val surfaceLineRemoved: Color
        get() = slotCoral.copy(alpha = 0.12f)

    /** Alias for long body text (Board 001 Body: `#D4D6DA` / `#2A2C31`). */
    val inkBody: Color
        get() = inkLabel

    /** High-contrast diff addition counter text (`+128`, Board 002). */
    val diffAdditionText: Color
        get() = slotEmeraldText

    /** High-contrast diff deletion counter text (`−14`, Board 002). */
    val diffDeletionText: Color
        get() = slotCoralText

    /** Subtle coral surface tint for compact terminal error cards (aligned with iOS `surfaceErrorCardTint`). */
    val surfaceErrorCardTint: Color
        get() = slotCoral.copy(alpha = if (isDark) 0.085f else 0.055f)

    /** Hairline coral border for compact terminal error cards (aligned with iOS `borderErrorCard`). */
    val borderErrorCard: Color
        get() = slotCoral.copy(alpha = if (isDark) 0.28f else 0.24f)

    val canvasBackgroundHex: Int
        get() = canvasObsidian.toArgb()

    val accentPeriwinkleHex: Int
        get() = accentPeriwinkle.toArgb()

    val statusRunningHex: Int
        get() = statusRunning.toArgb()

    val statusWaitingHex: Int
        get() = statusWaiting.toArgb()

    val statusDoneHex: Int
        get() = statusDone.toArgb()

    val statusErrorHex: Int
        get() = statusError.toArgb()
}

/**
 * Normative Android Material 3 geometry, typography, spacing & color token factory aligned with
 * PocketIon v2 Boards 001, 002, 005 and `AntigravityTheme.swift`.
 */
object AntigravityDesignTokens {
    const val MIN_TOUCH_TARGET_DP: Int = UeSpec.Button.BAR

    val MinTouchTarget = MIN_TOUCH_TARGET_DP.dp
    val CardCornerRadius = UeSpec.Corner.BOX.dp
    val CompactCardCornerRadius = 18.dp
    val SheetCornerRadius = UeSpec.Corner.SHEET.dp
    val PillCornerRadius = 100.dp
    val ComposerCornerRadius = 22.dp
    val ChipCornerRadius = 8.dp
    val FabCornerRadius = 16.dp
    val FabSize = 56.dp

    /** The middle of the ground behind a camera's picture, dark in both themes. It ends in `surfaceCodeBlock`. */
    val CameraGround = Color(0xFF2A2C31)

    /** Centralized v2 style token tables for fast global adjustments (`v2-ds-standard`). */
    val TypographyScale: PocketIonTypographyScale = PocketIonTypographyScale()
    val IconSizes: PocketIonIconSizes = PocketIonIconSizes()
    val Spacing: PocketIonSpacing = PocketIonSpacing()
    val Radii: PocketIonRadii = PocketIonRadii()
    val Metrics: PocketIonComponentMetrics = PocketIonComponentMetrics()

    // Locked cross-platform semantic status colors (Dark · Obsidian, Board 001)
    private val DarkStatusRunning = Color(UeSpec.Palette.BLUE_DARK)
    private val DarkStatusWaiting = Color(UeSpec.Palette.AMBER_DARK)
    private val DarkStatusDone = Color(UeSpec.Palette.EMERALD_DARK)
    private val DarkStatusError = Color(UeSpec.Palette.CORAL_DARK)

    // Locked cross-platform semantic status colors (Light · Porcelain, WCAG AA >= 4.5:1, Board 001)
    private val LightStatusRunning = Color(UeSpec.Palette.BLUE_LIGHT)
    private val LightStatusWaiting = Color(UeSpec.Palette.AMBER_TEXT_LIGHT)
    private val LightStatusDone = Color(UeSpec.Palette.EMERALD_TEXT_LIGHT)
    private val LightStatusError = Color(UeSpec.Palette.CORAL_TEXT_LIGHT)

    private val ObsidianDark = AntigravityExtendedColors(
        isDark = true,
        canvasObsidian = Color(UeSpec.Palette.CANVAS_DARK),
        surfaceObsidian = Color(0xFF0E0F11),
        surfaceCard = Color(UeSpec.Palette.CARD_DARK),
        surfaceSheet = Color(0xFF0E0F11),
        surfacePill = Color(UeSpec.Palette.BUBBLE_DARK),
        surfaceSubtleBox = Color(0xFF17181A),
        surfaceElevated = Color(0xFF1B1C1E),
        surfaceRowBox = Color(0xFF1B1C1E),
        surfacePopover = Color(0xFF222326),
        surfaceActiveTab = Color(0xFF27282A),
        cardBorder = Color.White.copy(alpha = 0.09f),
        subtleDivider = Color.White.copy(alpha = 0.07f),
        accentPeriwinkle = Color(UeSpec.Palette.BLUE_DARK),
        accentSecondary = Color(0xFF7AA5FF),
        inkOnPrimaryCta = Color(UeSpec.Palette.CANVAS_DARK),
        inkOnAmberCta = Color(UeSpec.Palette.CANVAS_DARK),
        pillActiveBackground = Color(0xFF27282A),
        pillActiveForeground = Color(UeSpec.Palette.INK_DARK),
        statusRunning = DarkStatusRunning,
        statusWaiting = DarkStatusWaiting,
        statusDone = DarkStatusDone,
        statusError = DarkStatusError,
        inkReading = Color(UeSpec.Palette.INK_DARK),
        inkLabel = Color(UeSpec.Palette.BODY_DARK),
        inkSecondary = Color(UeSpec.Palette.SECONDARY_DARK),
        inkMuted = Color(UeSpec.Palette.MUTED_DARK),
        surfaceSelectionTint = Color(0xFF1B1C1E),
        surfaceAmberTint = Color(0xFF221C13),
        surfaceCodeBlock = Color(UeSpec.Palette.CODE_DARK),
        inkInlineCode = Color(0xFFE2E4E9),
        surfaceDiffAdd = DarkStatusDone.copy(alpha = 0.14f),
        surfaceDiffRemove = DarkStatusError.copy(alpha = 0.14f),
        ringTrack = Color(0xFF242527),
        syntaxComment = Color(UeSpec.Palette.MUTED_DARK),
        syntaxKeyword = Color(0xFFC4A9F8),
        syntaxString = Color(UeSpec.Palette.EMERALD_DARK),
        syntaxNumber = Color(UeSpec.Palette.AMBER_DARK),
        syntaxType = Color(UeSpec.Palette.BLUE_DARK),
        syntaxFunction = Color(0xFF5FD4E8),
        syntaxProperty = Color(UeSpec.Palette.CORAL_TEXT_DARK),
    )

    private val ObsidianLight = AntigravityExtendedColors(
        isDark = false,
        canvasObsidian = Color(UeSpec.Palette.CANVAS_LIGHT),
        surfaceObsidian = Color(0xFFF9FAFB),
        surfaceCard = Color(UeSpec.Palette.CARD_LIGHT),
        surfaceSheet = Color(0xFFF9FAFB),
        surfacePill = Color(UeSpec.Palette.BUBBLE_LIGHT),
        surfaceSubtleBox = Color(UeSpec.Palette.WELL_LIGHT),
        surfaceElevated = Color(0xFFEAECEF),
        surfaceRowBox = Color(0xFFFFFFFF),
        surfacePopover = Color(0xFFFFFFFF),
        surfaceActiveTab = Color(0xFFE4E7EC),
        cardBorder = Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.10f),
        subtleDivider = Color(UeSpec.Palette.INK_LIGHT).copy(alpha = 0.08f),
        accentPeriwinkle = Color(UeSpec.Palette.BLUE_LIGHT),
        accentSecondary = Color(0xFF3268EC),
        inkOnPrimaryCta = Color(0xFFFFFFFF),
        inkOnAmberCta = Color(0xFFFFFFFF),
        pillActiveBackground = Color(UeSpec.Palette.INK_LIGHT),
        pillActiveForeground = Color(0xFFFFFFFF),
        statusRunning = LightStatusRunning,
        statusWaiting = LightStatusWaiting,
        statusDone = LightStatusDone,
        statusError = LightStatusError,
        inkReading = Color(UeSpec.Palette.INK_LIGHT),
        inkLabel = Color(UeSpec.Palette.BODY_LIGHT),
        inkSecondary = Color(UeSpec.Palette.SECONDARY_LIGHT),
        inkMuted = Color(UeSpec.Palette.MUTED_LIGHT),
        surfaceSelectionTint = Color(0xFFE8F0FF),
        surfaceAmberTint = Color(UeSpec.Palette.AMBER_LIGHT).copy(alpha = 0.10f),
        surfaceCodeBlock = Color(UeSpec.Palette.CODE_LIGHT),
        inkInlineCode = Color(UeSpec.Palette.INK_LIGHT),
        surfaceDiffAdd = Color(UeSpec.Palette.EMERALD_LIGHT).copy(alpha = 0.12f),
        surfaceDiffRemove = Color(UeSpec.Palette.CORAL_LIGHT).copy(alpha = 0.12f),
        ringTrack = Color(0xFFE1E3E8),
        syntaxComment = Color(UeSpec.Palette.MUTED_LIGHT),
        syntaxKeyword = Color(0xFF7C3AED),
        syntaxString = Color(UeSpec.Palette.EMERALD_TEXT_LIGHT),
        syntaxNumber = Color(UeSpec.Palette.AMBER_TEXT_LIGHT),
        syntaxType = Color(UeSpec.Palette.BLUE_LIGHT),
        syntaxFunction = Color(0xFF0E7490),
        syntaxProperty = Color(UeSpec.Palette.CORAL_TEXT_LIGHT),
    )

    fun extendedColors(
        darkTheme: Boolean = true,
    ): AntigravityExtendedColors = if (darkTheme) ObsidianDark else ObsidianLight

    fun glassTokens(
        darkTheme: Boolean = true,
    ): PocketIonGlassTokens = PocketIonGlassTokens.forTheme(darkTheme = darkTheme)
}

val LocalAntigravityColors = staticCompositionLocalOf {
    AntigravityDesignTokens.extendedColors(darkTheme = true)
}

val MaterialTheme.antigravityColors: AntigravityExtendedColors
    @Composable
    @ReadOnlyComposable
    get() = LocalAntigravityColors.current

/**
 * PocketIon v2 Material 3 Typography aligned 1:1 with `v2-ds-standard` Android M3 type scale:
 * `headlineMedium 28/36·400`, `headlineSmall 24/32·400`, `titleLarge 22/28·400`,
 * `titleMedium 16/24·500`, `titleSmall 14/20·500`, `bodyLarge 16/24·400`,
 * `bodyMedium 14/20·400`, `bodySmall 12/16·400`, `labelLarge 14/20·500`,
 * `labelMedium 12/16·500`, `labelSmall 11/16·500`.
 */
val AntigravityTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = AntigravityDesignTokens.TypographyScale.headlineMedium,
    headlineSmall = AntigravityDesignTokens.TypographyScale.headlineSmall,
    titleLarge = AntigravityDesignTokens.TypographyScale.titleLarge,
    titleMedium = AntigravityDesignTokens.TypographyScale.titleMedium,
    titleSmall = AntigravityDesignTokens.TypographyScale.titleSmall,
    bodyLarge = AntigravityDesignTokens.TypographyScale.bodyLarge,
    bodyMedium = AntigravityDesignTokens.TypographyScale.bodyMedium,
    bodySmall = AntigravityDesignTokens.TypographyScale.bodySmall,
    labelLarge = AntigravityDesignTokens.TypographyScale.labelLarge,
    labelMedium = AntigravityDesignTokens.TypographyScale.labelMedium,
    labelSmall = AntigravityDesignTokens.TypographyScale.labelSmall,
)

val AntigravityShapes = Shapes(
    extraSmall = RoundedCornerShape(AntigravityDesignTokens.Radii.chip),
    small = RoundedCornerShape(AntigravityDesignTokens.Radii.androidIconBox),
    medium = RoundedCornerShape(AntigravityDesignTokens.Radii.card),
    large = RoundedCornerShape(AntigravityDesignTokens.Radii.drawer),
    extraLarge = RoundedCornerShape(AntigravityDesignTokens.Radii.sheet),
)

private fun AntigravityExtendedColors.toMaterialColorScheme(): ColorScheme = if (isDark) {
    darkColorScheme(
        primary = accentPeriwinkle,
        onPrimary = inkOnPrimaryCta,
        primaryContainer = surfaceSelectionTint,
        onPrimaryContainer = accentPeriwinkle,
        secondary = accentSecondary,
        onSecondary = inkOnPrimaryCta,
        secondaryContainer = surfaceElevated,
        onSecondaryContainer = inkLabel,
        tertiary = statusWaiting,
        onTertiary = inkOnAmberCta,
        tertiaryContainer = surfaceAmberTint,
        onTertiaryContainer = statusWaiting,
        error = statusError,
        onError = inkOnPrimaryCta,
        errorContainer = surfaceDiffRemove,
        onErrorContainer = slotCoralText,
        background = canvasObsidian,
        onBackground = inkReading,
        surface = canvasObsidian,
        onSurface = inkReading,
        surfaceVariant = surfaceElevated,
        onSurfaceVariant = inkSecondary,
        surfaceContainerLowest = canvasObsidian,
        surfaceContainerLow = surfaceObsidian,
        surfaceContainer = surfaceCard,
        surfaceContainerHigh = surfaceElevated,
        surfaceContainerHighest = surfacePopover,
        outline = inkMuted,
        outlineVariant = cardBorder,
    )
} else {
    lightColorScheme(
        primary = accentPeriwinkle,
        onPrimary = inkOnPrimaryCta,
        primaryContainer = surfaceSelectionTint,
        onPrimaryContainer = accentPeriwinkle,
        secondary = accentSecondary,
        onSecondary = inkOnPrimaryCta,
        secondaryContainer = surfaceElevated,
        onSecondaryContainer = inkLabel,
        tertiary = statusWaiting,
        onTertiary = inkOnAmberCta,
        tertiaryContainer = surfaceAmberTint,
        onTertiaryContainer = statusWaiting,
        error = statusError,
        onError = inkOnPrimaryCta,
        errorContainer = surfaceDiffRemove,
        onErrorContainer = slotCoralText,
        background = canvasObsidian,
        onBackground = inkReading,
        surface = canvasObsidian,
        onSurface = inkReading,
        surfaceVariant = surfaceElevated,
        onSurfaceVariant = inkSecondary,
        surfaceContainerLowest = surfaceCard,
        surfaceContainerLow = surfaceSheet,
        surfaceContainer = surfaceCard,
        surfaceContainerHigh = surfaceElevated,
        surfaceContainerHighest = surfaceActiveTab,
        outline = inkMuted,
        outlineVariant = cardBorder,
    )
}

@Composable
fun AntigravityTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    useDynamicColor: Boolean = false,
    language: dev.antigravity.shared.model.AppLanguage = dev.antigravity.shared.model.AppLanguage.ENGLISH,
    reducedMotionOverride: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val extendedColors = AntigravityDesignTokens.extendedColors(darkTheme = darkTheme)
    val glassTokens = AntigravityDesignTokens.glassTokens(darkTheme = darkTheme)
    val designProfile = remember { AntigravityDesignProfile.forSdkInt() }
    val systemReducedMotion = rememberPrefersReducedMotion()
    val reducedMotion = reducedMotionOverride ?: systemReducedMotion

    val styleConfig = remember(extendedColors, glassTokens, designProfile, reducedMotion) {
        PocketIonStyleConfig(
            colors = extendedColors,
            typography = AntigravityDesignTokens.TypographyScale,
            iconSizes = AntigravityDesignTokens.IconSizes,
            spacing = AntigravityDesignTokens.Spacing,
            radii = AntigravityDesignTokens.Radii,
            metrics = AntigravityDesignTokens.Metrics,
            glass = glassTokens,
            profile = designProfile,
            reducedMotion = reducedMotion,
        )
    }

    val colorScheme = if (useDynamicColor && designProfile.supportsDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        val dynamicScheme = if (darkTheme) {
            dynamicDarkColorScheme(context)
        } else {
            dynamicLightColorScheme(context)
        }
        // Keep semantic error & waiting roles locked while adopting Material You surfaces/accents.
        // Status tokens (`statusRunning`, `statusWaiting`, `statusDone`, `statusError`) stay locked
        // in `extendedColors` for every surface across Android 12–16.
        dynamicScheme.copy(
            error = extendedColors.statusError,
            onError = extendedColors.inkOnPrimaryCta,
            errorContainer = extendedColors.surfaceDiffRemove,
            onErrorContainer = extendedColors.slotCoralText,
            tertiary = extendedColors.statusWaiting,
            onTertiary = extendedColors.inkOnAmberCta,
            tertiaryContainer = extendedColors.surfaceAmberTint,
            onTertiaryContainer = extendedColors.statusWaiting,
        )
    } else {
        extendedColors.toMaterialColorScheme()
    }

    CompositionLocalProvider(
        LocalAntigravityColors provides extendedColors,
        LocalAntigravityDesignProfile provides designProfile,
        LocalAppLanguage provides language,
        LocalReducedMotion provides reducedMotion,
        LocalPocketIonTypography provides styleConfig.typography,
        LocalPocketIonIconSizes provides styleConfig.iconSizes,
        LocalPocketIonSpacing provides styleConfig.spacing,
        LocalPocketIonRadii provides styleConfig.radii,
        LocalPocketIonMetrics provides styleConfig.metrics,
        LocalPocketIonGlass provides glassTokens,
        LocalPocketIonStyle provides styleConfig,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AntigravityTypography,
            shapes = AntigravityShapes,
            content = content,
        )
    }
}
