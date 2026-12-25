import AntigravityData
import SwiftUI

// MARK: - 1. Grouped Content Card & Board 005 Inset Hairline Divider

/// Solid content-layer grouped card container (`PocketIonRadii.card`, continuous corners, `#131416` dark / `#FFFFFF` light,
/// `1pt` hairline border, zero offscreen shadow — Board 002, Board 005 & `v2-ds-standard`).
public struct PocketIonGroupedCard<Content: View>: View {
    public var cornerRadius: CGFloat
    public var isHighlighted: Bool
    private let content: Content

    public init(
        cornerRadius: CGFloat = PocketIonRadii.card,
        isHighlighted: Bool = false,
        @ViewBuilder content: () -> Content
    ) {
        self.cornerRadius = cornerRadius
        self.isHighlighted = isHighlighted
        self.content = content()
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        VStack(alignment: .leading, spacing: 0) {
            content
        }
        .clipShape(shape)
        .pocketIonGlassNestedSurface(.solidContentCard, in: shape, isHighlighted: isHighlighted)
    }
}

/// Standard Retina hairline row divider (`1 / displayScale` — `0.5pt` @2x / `0.33pt` @3x) aligned
/// flush with row text leading edge (`x = 62pt = 16 + 34 + 12` per Board 005, or `16pt` for text-only rows).
/// Pass `isHidden: true` when adjacent to a selected row so the divider fades cleanly with zero vertical layout jump.
public struct PocketIonInsetDivider: View {
    @Environment(\.displayScale) private var displayScale

    public var leadingInset: CGFloat
    public var trailingInset: CGFloat
    public var isHidden: Bool

    public init(
        leadingInset: CGFloat = PocketIonSpacing.rowDividerInset,
        trailingInset: CGFloat = 0,
        isHidden: Bool = false
    ) {
        self.leadingInset = leadingInset
        self.trailingInset = trailingInset
        self.isHidden = isHidden
    }

    public var body: some View {
        Rectangle()
            .fill(AntigravityTheme.subtleDivider)
            .frame(height: 1.0 / max(displayScale, 2.0))
            .padding(.leading, leadingInset)
            .padding(.trailing, trailingInset)
            .opacity(isHidden ? 0 : 1)
            .accessibilityHidden(true)
    }
}

public extension View {
    /// Tints the whole selected row of a grouped card; the card's own shape rounds the ends (`v2-ios-sheet-permissions`).
    func pocketIonSelectableRowBackground(
        isSelected: Bool,
        tintSlot: PocketIonAccentSlot? = nil
    ) -> some View {
        let fill: Color = {
            guard isSelected else { return .clear }
            if tintSlot == .amber {
                return AntigravityTheme.statusWaiting.opacity(0.085)
            }
            return AntigravityTheme.surfaceRowSelection
        }()
        return background(fill)
    }
}

/// Section eyebrow label placed above grouped cards (`footnoteSemibold` `13pt`, secondary ink).
/// It starts and ends on the card's own edge (`16pt` from the screen, UE `v2-ds-pages`), never `4pt` inside it.
public struct PocketIonSectionEyebrow<Trailing: View>: View {
    public var title: String
    public var horizontalPadding: CGFloat
    private let trailing: Trailing

    public init(
        _ title: String,
        horizontalPadding: CGFloat = 0,
        @ViewBuilder trailing: () -> Trailing
    ) {
        self.title = title
        self.horizontalPadding = horizontalPadding
        self.trailing = trailing()
    }

    public var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: PocketIonSpacing.s8) {
            Text(title)
                .pocketIonFont(.eyebrow, maxPointSize: 16)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)

            Spacer(minLength: PocketIonSpacing.s8)

            trailing
        }
        .padding(.horizontal, horizontalPadding)
    }
}

public extension PocketIonSectionEyebrow where Trailing == EmptyView {
    init(_ title: String, horizontalPadding: CGFloat = 0) {
        self.init(title, horizontalPadding: horizontalPadding) { EmptyView() }
    }
}

// MARK: - 2. Aligned List Row (`16 | 34 | 12 | text (x=62) | 12 | trail | 16`)

/// Leading visual slot for `PocketIonListRow`, always occupying the exact `34pt` Board 005 axis
/// so text edges align down every stack and no icon ever touches a card edge.
public enum PocketIonRowLeading {
    /// `34×28pt` 7-slot Liquid Glass tinted capsule badge (`15pt` filled SF Symbol).
    case badge(systemName: String, slot: PocketIonAccentSlot)
    /// Bare rounded glyph (`16–18pt`) centered inside the `34pt` slot (e.g. "Thought for 12s").
    case bareSymbol(systemName: String, color: Color = AntigravityTheme.inkSecondary, size: CGFloat = PocketIonMetrics.BareLeadGlyph.size)
    /// MIT Material Icon Theme file icon centered inside a neutral `34×28pt` well capsule (Board 004 & 005).
    case fileIcon(path: String, isDirectory: Bool = false)
    /// Compact status dot centered inside the `34pt` slot.
    case statusDot(slot: PocketIonAccentSlot, diameter: CGFloat = 9)
    /// Brand open-ring spinner centered inside the `34pt` slot.
    case spinner(isAnimated: Bool = true, tint: Color? = nil)
    /// Custom view centered inside the `34×28pt` slot.
    case custom(AnyView)
}

/// Standardized iOS grouped-list and stream-card row implementing Board 005 spacing 1:1:
/// - Leading inset: `16pt`
/// - Lead slot: `34pt` wide (always)
/// - Lead → text gap: `12pt` (text starts at `x = 62pt`)
/// - Text → trailing gap: `12pt`
/// - Trailing inset: `16pt`, the same as the leading one (`v2-ds-standard`)
/// - Least height: `listRowHeightSingle`, `listRowHeightSubtitle` with subtitle
public struct PocketIonListRow<Trailing: View>: View {
    public var leading: PocketIonRowLeading?
    public var title: String
    public var titleColor: Color
    public var subtitle: String?
    public var subtitleColor: Color
    public var subtitleIsMonospaced: Bool
    public var subtitleLineLimit: Int
    public var trailingValue: String?
    public var trailingValueStyle: PocketIonTypography.Style
    public var showsChevron: Bool
    public var minHeight: CGFloat?
    public var trailingInset: CGFloat
    private let trailing: Trailing

    public init(
        leading: PocketIonRowLeading? = nil,
        title: String,
        titleColor: Color = AntigravityTheme.inkReading,
        subtitle: String? = nil,
        subtitleColor: Color = AntigravityTheme.inkSecondary,
        subtitleIsMonospaced: Bool = false,
        subtitleLineLimit: Int = 1,
        trailingValue: String? = nil,
        trailingValueStyle: PocketIonTypography.Style = .subhead,
        showsChevron: Bool = false,
        minHeight: CGFloat? = nil,
        trailingInset: CGFloat = PocketIonSpacing.pageRowTrailingInset,
        @ViewBuilder trailing: () -> Trailing
    ) {
        self.leading = leading
        self.title = title
        self.titleColor = titleColor
        self.subtitle = subtitle
        self.subtitleColor = subtitleColor
        self.subtitleIsMonospaced = subtitleIsMonospaced
        self.subtitleLineLimit = subtitleLineLimit
        self.trailingValue = trailingValue
        self.trailingValueStyle = trailingValueStyle
        self.showsChevron = showsChevron
        self.minHeight = minHeight
        self.trailingInset = trailingInset
        self.trailing = trailing()
    }

    public var body: some View {
        let hasSubtitle = subtitle.map { !$0.isEmpty } ?? false
        let resolvedMinHeight = minHeight ?? (
            hasSubtitle
                ? PocketIonSpacing.listRowHeightSubtitle
                : PocketIonSpacing.listRowHeightSingle
        )

        HStack(spacing: 0) {
            if let leading {
                leadingView(for: leading)
                    .frame(
                        width: PocketIonSpacing.rowLeadSlotWidth,
                        height: PocketIonSpacing.rowLeadSlotHeight,
                        alignment: .center
                    )
                    .padding(.trailing, PocketIonSpacing.rowLeadToTextGap)
            }

            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                Text(title)
                    .pocketIonFont(.calloutSemibold, maxPointSize: 20)
                    .foregroundStyle(titleColor)
                    .lineLimit(1)
                    .truncationMode(.tail)

                if let subtitle, !subtitle.isEmpty {
                    Text(subtitle)
                        .pocketIonFont(subtitleIsMonospaced ? .monoSmall : .footnote, maxPointSize: 16)
                        .foregroundStyle(subtitleColor)
                        .lineSpacing(PocketIonSpacing.s2)
                        .lineLimit(subtitleLineLimit)
                        .multilineTextAlignment(.leading)
                        .truncationMode(.tail)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            HStack(spacing: showsChevron ? PocketIonSpacing.s14 : PocketIonSpacing.s6) {
                if let trailingValue, !trailingValue.isEmpty {
                    Text(trailingValue)
                        .pocketIonFont(trailingValueStyle, maxPointSize: 18)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }

                trailing

                if showsChevron {
                    Image(systemName: "chevron.right")
                        .font(.system(size: PocketIonMetrics.IconSize.inline - 2, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .flipsForRightToLeftLayoutDirection(true)
                        .accessibilityHidden(true)
                }
            }
            .padding(.leading, PocketIonSpacing.rowTextToTrailingGap)
        }
        .padding(.leading, PocketIonSpacing.rowLeadingInset)
        .padding(.trailing, trailingInset)
        .padding(
            .vertical,
            hasSubtitle
                ? (subtitleLineLimit > 1 ? PocketIonSpacing.s12 : PocketIonSpacing.s8)
                : PocketIonSpacing.s6
        )
        .frame(minHeight: resolvedMinHeight)
        .contentShape(Rectangle())
    }

    @ViewBuilder
    private func leadingView(for slot: PocketIonRowLeading) -> some View {
        switch slot {
        case .badge(let systemName, let accent):
            AntigravityIconBadge(systemName: systemName, slot: accent)
        case .bareSymbol(let systemName, let color, let size):
            Image(systemName: systemName)
                .font(.system(size: size, weight: .medium))
                .foregroundStyle(color)
                .accessibilityHidden(true)
        case .fileIcon(let path, let isDirectory):
            PocketIonFileIconCapsule(path: path, isDirectory: isDirectory)
        case .statusDot(let accent, let diameter):
            Circle()
                .fill(accent.swatchColor)
                .frame(width: diameter, height: diameter)
                .accessibilityHidden(true)
        case .spinner(let isAnimated, let tint):
            PocketIonRingSpinner(isAnimated: isAnimated, tint: tint)
        case .custom(let view):
            view
        }
    }
}

public extension PocketIonListRow where Trailing == EmptyView {
    init(
        leading: PocketIonRowLeading? = nil,
        title: String,
        titleColor: Color = AntigravityTheme.inkReading,
        subtitle: String? = nil,
        subtitleColor: Color = AntigravityTheme.inkSecondary,
        subtitleIsMonospaced: Bool = false,
        subtitleLineLimit: Int = 1,
        trailingValue: String? = nil,
        trailingValueStyle: PocketIonTypography.Style = .subhead,
        showsChevron: Bool = false,
        minHeight: CGFloat? = nil,
        trailingInset: CGFloat = PocketIonSpacing.pageRowTrailingInset
    ) {
        self.init(
            leading: leading,
            title: title,
            titleColor: titleColor,
            subtitle: subtitle,
            subtitleColor: subtitleColor,
            subtitleIsMonospaced: subtitleIsMonospaced,
            subtitleLineLimit: subtitleLineLimit,
            trailingValue: trailingValue,
            trailingValueStyle: trailingValueStyle,
            showsChevron: showsChevron,
            minHeight: minHeight,
            trailingInset: trailingInset,
            trailing: { EmptyView() }
        )
    }
}

// MARK: - 3. iOS 26 Capsule CTA Buttons (`v2-ds-standard` & Board 002)

/// Visual role for `PocketIonCapsuleButton` (strictly ONE `.prominent` per view per `v2-ds-standard`).
public enum PocketIonButtonRole: Sendable, Equatable {
    /// Monochrome `.glassProminent` primary anchor (`#F4F5F6/#08090A` dark, `#0C0D10/#FFFFFF` light).
    case prominent
    /// Neutral well / `.glass` secondary pill (`Cancel`, `Deny`, `Retry`, `Steer`).
    case secondary
    /// Floating Liquid Glass pill (`AntigravityTheme.glassButtonFill` + specular rim).
    case glass
    /// The same glass pill with contrast-fixed coral ink (`Delete`, `Revert file`).
    case destructive
    /// Ion Blue / Cobalt accent CTA (reserved strictly for brand/flow CTAs, never blue-flooded).
    case accent
}

/// Height tiers from `v2-ds-standard` (`50 large · 44 regular · 36 compact` — compact only inside cards).
public enum PocketIonButtonSize: Sendable, Equatable {
    /// `50pt` height (`headline` `17pt Semibold`) — primary modal/approval CTAs (`Allow`, `Deny`, `Open in PocketIon`).
    case large
    /// `44pt` height (`headline` / `calloutSemibold`) — standard actions (`Run Now`, `Create`, `Cancel`, `Delete`).
    case regular
    /// `36pt` height (`subheadSemibold` `15pt`) — compact card-only actions (`Steer`, `Retry`).
    case compact

    public var height: CGFloat {
        switch self {
        case .large: return PocketIonMetrics.Button.largeHeight
        case .regular: return PocketIonMetrics.Button.regularHeight
        case .compact: return PocketIonMetrics.Button.compactHeight
        }
    }

    public var typographyStyle: PocketIonTypography.Style {
        switch self {
        case .large: return .headline
        case .regular: return .calloutSemibold
        case .compact: return .subheadSemibold
        }
    }

    public var horizontalPadding: CGFloat {
        switch self {
        case .large: return PocketIonMetrics.Button.pillHorizontalPadding
        case .regular: return PocketIonMetrics.Button.pillHorizontalPadding
        case .compact: return PocketIonSpacing.s16
        }
    }
}

/// Centralized PocketIon v2 Capsule CTA Button (`50 large · 44 regular · 36 compact`).
/// Automatically applies Stage 1 tokens, tactile press spring, accessible touch target, and optional loading ring.
public struct PocketIonCapsuleButton: View {
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.isEnabled) private var isEnabled

    public var title: String
    public var systemImage: String?
    public var leadingSlotColor: Color?
    public var role: PocketIonButtonRole
    public var size: PocketIonButtonSize
    public var isFullWidth: Bool
    public var isLoading: Bool
    public var accessibilityIdentifier: String?
    public var action: () -> Void

    public init(
        _ title: String,
        systemImage: String? = nil,
        leadingSlotColor: Color? = nil,
        role: PocketIonButtonRole = .prominent,
        size: PocketIonButtonSize = .regular,
        isFullWidth: Bool = false,
        isLoading: Bool = false,
        accessibilityIdentifier: String? = nil,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.systemImage = systemImage
        self.leadingSlotColor = leadingSlotColor
        self.role = role
        self.size = size
        self.isFullWidth = isFullWidth
        self.isLoading = isLoading
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        Button {
            guard !isLoading else { return }
            switch role {
            case .destructive:
                AntigravityHaptics.softImpact()
            case .prominent, .accent:
                AntigravityHaptics.lightImpact()
            case .secondary, .glass:
                AntigravityHaptics.selection()
            }
            action()
        } label: {
            HStack(spacing: PocketIonSpacing.s8) {
                if let systemImage {
                    Image(systemName: systemImage)
                        .font(.system(size: size == .compact ? PocketIonMetrics.IconSize.inline : PocketIonMetrics.IconSize.badge, weight: .semibold))
                        .foregroundStyle(leadingSlotColor ?? foregroundColor)
                }

                Text(title)
                    .pocketIonFont(size.typographyStyle, maxPointSize: size == .compact ? 17 : 20)
                    .foregroundStyle(foregroundColor)
                    .lineLimit(dynamicTypeSize.isAccessibilitySize ? 2 : 1)
            }
            // The words keep their room under the ring, so the button keeps its size.
            .opacity(isLoading ? 0 : 1)
            .overlay {
                if isLoading { PocketIonRingSpinner(tint: foregroundColor) }
            }
            .padding(.horizontal, size.horizontalPadding)
            .frame(maxWidth: isFullWidth ? .infinity : nil)
            .frame(minHeight: size.height)
            .background { buttonBackground }
            .frame(minHeight: size == .compact ? size.height : PocketIonMetrics.minTouchTargetPt)
            .contentShape(Capsule())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.97, pressedOpacity: 0.86))
        .allowsHitTesting(!isLoading)
        // VoiceOver leaves out words that are transparent.
        .accessibilityLabel(title)
        .accessibilityValue(isLoading ? PocketIonWords.loading(title, lang) : "")
        .opacity(isEnabled ? 1.0 : 0.45)
        .modifier(OptionalAccessibilityIdentifierModifier(identifier: accessibilityIdentifier))
    }

    private var foregroundColor: Color {
        switch role {
        case .prominent:
            return AntigravityTheme.monochromeCTAForeground
        case .secondary, .glass:
            return AntigravityTheme.inkReading
        case .destructive:
            return PocketIonAccentSlot.coral.textColor
        case .accent:
            return AntigravityTheme.inkOnPrimaryCTA
        }
    }

    @ViewBuilder
    private var buttonBackground: some View {
        switch role {
        case .prominent:
            Capsule()
                .fill(
                    LinearGradient(
                        colors: [
                            AntigravityTheme.glassProminentTop,
                            AntigravityTheme.glassProminentBottom
                        ],
                        startPoint: .top,
                        endPoint: .bottom
                    )
                )
                .overlay(
                    Capsule()
                        .strokeBorder(AntigravityTheme.glassProminentBorder, lineWidth: 1)
                )

        case .secondary:
            Capsule()
                .fill(AntigravityTheme.surfaceWell)
                .overlay(
                    Capsule()
                        .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                )

        case .glass, .destructive:
            if reduceTransparency {
                Capsule()
                    .fill(AntigravityTheme.surfaceWell)
                    .overlay(Capsule().strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1))
            } else {
                Capsule()
                    .fill(AntigravityTheme.glassButtonFill)
                    .overlay(
                        Capsule()
                            .strokeBorder(AntigravityTheme.glassButtonBorder, lineWidth: 1)
                    )
                    .overlay(
                        Capsule()
                            .inset(by: 0.75)
                            .strokeBorder(
                                LinearGradient(
                                    colors: [AntigravityTheme.glassButtonSpecular, Color.clear],
                                    startPoint: .top,
                                    endPoint: .bottom
                                ),
                                lineWidth: 0.75
                            )
                    )
            }

        case .accent:
            Capsule()
                .fill(AntigravityTheme.accentPeriwinkle)
        }
    }
}

// MARK: - 4. Status Dots, Status Chips, Filter Pills & Glass-on-Glass Attachment Chip

/// Compact semantic status dot (`7–9pt`) consuming Stage 1 `PocketIonAccentSlot`.
public struct PocketIonStatusDot: View {
    public var slot: PocketIonAccentSlot
    public var diameter: CGFloat

    public init(
        slot: PocketIonAccentSlot,
        diameter: CGFloat = PocketIonMetrics.GlassControl.statusDotDiameter
    ) {
        self.slot = slot
        self.diameter = diameter
    }

    public var body: some View {
        Circle()
            .fill(slot.swatchColor)
            .frame(width: diameter, height: diameter)
            .accessibilityHidden(true)
    }
}

/// Compact 7-slot semantic status chip (`26pt` default height, `12%` soft carrier fill + WCAG AA text).
/// Follows the 85/8/7 anti-blue-flood budget.
public struct PocketIonStatusChip: View {
    public var title: String
    public var slot: PocketIonAccentSlot
    public var systemImage: String?
    public var showsDot: Bool
    public var isOutlinedNeutral: Bool

    public init(
        _ title: String,
        slot: PocketIonAccentSlot = .neutral,
        systemImage: String? = nil,
        showsDot: Bool = false,
        isOutlinedNeutral: Bool = false
    ) {
        self.title = title
        self.slot = slot
        self.systemImage = systemImage
        self.showsDot = showsDot
        self.isOutlinedNeutral = isOutlinedNeutral
    }

    public var body: some View {
        HStack(spacing: PocketIonSpacing.s6) {
            if showsDot {
                PocketIonStatusDot(slot: slot, diameter: 7)
            } else if let systemImage {
                Image(systemName: systemImage)
                    .font(.system(size: PocketIonMetrics.IconSize.inline - 1, weight: .semibold))
                    .foregroundStyle(isOutlinedNeutral ? AntigravityTheme.inkSecondary : slot.textColor)
                    .accessibilityHidden(true)
            }

            Text(title)
                .pocketIonFont(.caption1Bold, maxPointSize: 15)
                .foregroundStyle(isOutlinedNeutral ? AntigravityTheme.inkSecondary : slot.textColor)
                .lineLimit(1)
        }
        .padding(.horizontal, 9)
        .frame(height: 24)
        .background {
            if isOutlinedNeutral {
                Capsule()
                    .strokeBorder(AntigravityTheme.glassControlBorder, lineWidth: 1)
            } else {
                Capsule()
                    .fill(slot.softCarrierFill)
            }
        }
        .fixedSize(horizontal: true, vertical: false)
    }
}

/// Filter pill capsule (`32pt` height per `v2-ds-standard`, e.g., `All 8`, `Docs 3`).
/// Active pill uses high-contrast inverted monochrome fill; inactive uses calm neutral well.
public struct PocketIonFilterPill: View {
    public var title: String
    public var count: Int?
    public var isSelected: Bool
    public var accessibilityIdentifier: String?
    public var action: () -> Void

    public init(
        _ title: String,
        count: Int? = nil,
        isSelected: Bool,
        accessibilityIdentifier: String? = nil,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.count = count
        self.isSelected = isSelected
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        Button {
            AntigravityHaptics.selection()
            action()
        } label: {
            HStack(spacing: PocketIonSpacing.s4) {
                Text(title)
                    .pocketIonFont(.footnoteSemibold, maxPointSize: 16)
                    .foregroundStyle(
                        isSelected
                            ? AntigravityTheme.pillActiveForeground
                            : AntigravityTheme.inkReading
                    )
                if let count {
                    Text("\(count)")
                        .pocketIonFont(.footnote, maxPointSize: 15)
                        .foregroundStyle(
                            isSelected
                                ? AntigravityTheme.pillActiveForeground.opacity(0.72)
                                : AntigravityTheme.inkSecondary
                        )
                        .monospacedDigit()
                }
            }
            .lineLimit(1)
            .padding(.horizontal, PocketIonMetrics.FilterPill.horizontalPadding)
            .frame(height: PocketIonMetrics.FilterPill.height)
            .background(
                Capsule()
                    .fill(
                        isSelected
                            ? AntigravityTheme.pillActiveBackground
                            : AntigravityTheme.surfaceWell
                    )
            )
            .contentShape(Capsule())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.95, pressedOpacity: 0.85))
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .modifier(OptionalAccessibilityIdentifierModifier(identifier: accessibilityIdentifier))
    }
}

/// Glass-on-glass attachment chip (`30pt` high, `r=15pt`) for the floating composer and share sheet (Board 002 & `v2-ds-standard`).
public struct PocketIonAttachmentChip: View {
    public var label: String
    public var filePath: String?
    public var systemImage: String?
    public var isMonospaced: Bool
    public var removeAccessibilityLabel: String?
    public var onRemove: (() -> Void)?

    public init(
        label: String,
        filePath: String? = nil,
        systemImage: String? = nil,
        isMonospaced: Bool = true,
        removeAccessibilityLabel: String? = nil,
        onRemove: (() -> Void)? = nil
    ) {
        self.label = label
        self.filePath = filePath
        self.systemImage = systemImage
        self.isMonospaced = isMonospaced
        self.removeAccessibilityLabel = removeAccessibilityLabel
        self.onRemove = onRemove
    }

    public var body: some View {
        HStack(spacing: PocketIonMetrics.AttachmentChip.contentGap) {
            if let filePath {
                AntigravityFileIconView(
                    path: filePath,
                    size: PocketIonMetrics.FileIcon.compactGlyphPt
                )
            } else if let systemImage {
                Image(systemName: systemImage)
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .accessibilityHidden(true)
            }

            Text(label)
                .pocketIonFont(isMonospaced ? .monoSmall : .footnoteSemibold, maxPointSize: 15)
                .fontWeight(.semibold)
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(1)

            if let onRemove {
                Button {
                    AntigravityHaptics.softImpact()
                    onRemove()
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: PocketIonMetrics.AttachmentChip.removeGlyphSize, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .frame(
                            width: PocketIonMetrics.AttachmentChip.removeButtonSize,
                            height: PocketIonMetrics.AttachmentChip.removeButtonSize
                        )
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(removeAccessibilityLabel ?? "Remove \(label)")
            }
        }
        .padding(.leading, PocketIonMetrics.AttachmentChip.leadingPadding)
        .padding(.trailing, onRemove != nil ? PocketIonMetrics.AttachmentChip.trailingPadding : PocketIonMetrics.AttachmentChip.leadingPadding)
        .frame(height: PocketIonMetrics.AttachmentChip.height)
        .pocketIonGlassNestedSurface(.composerNestedChip, in: Capsule())
        .fixedSize(horizontal: true, vertical: false)
    }
}

// MARK: - 5. Collapsible Disclosure Card (Board 157 — Motion 05)

/// Reusable collapsible disclosure card matching Board 157 (`157_动效_展开_折叠`):
/// - Header stays anchored; chevron rotates `180°` (`chevronRotate`: `200ms ease-in-out`).
/// - Expand springs (`expandHeight`); collapse returns cleanly (`collapseHeight`).
/// - Optional always-visible header strip (e.g., risk token pills `rm -rf`, `sudo` per Board 157)
///   and optional collapsed preview fade mask with `"Show all N lines"` pill.
/// - Reduce Motion snaps height and takes the one fade.
public struct PocketIonDisclosureCard<Header: View, ExpandedContent: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @Binding public var isExpanded: Bool
    public var cornerRadius: CGFloat
    public var usesSheetNesting: Bool
    public var expandToggleAccessibilityLabel: String?
    private let header: Header
    private let expandedContent: ExpandedContent

    public init(
        isExpanded: Binding<Bool>,
        cornerRadius: CGFloat = PocketIonRadii.card,
        usesSheetNesting: Bool = false,
        expandToggleAccessibilityLabel: String? = nil,
        @ViewBuilder header: () -> Header,
        @ViewBuilder expandedContent: () -> ExpandedContent
    ) {
        self._isExpanded = isExpanded
        self.cornerRadius = cornerRadius
        self.usesSheetNesting = usesSheetNesting
        self.expandToggleAccessibilityLabel = expandToggleAccessibilityLabel
        self.header = header()
        self.expandedContent = expandedContent()
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        VStack(alignment: .leading, spacing: 0) {
            Button {
                AntigravityHaptics.selection()
                let anim = isExpanded
                    ? AntigravityMotion.collapseHeight(reduceMotion: reduceMotion)
                    : AntigravityMotion.expandHeight(reduceMotion: reduceMotion)
                withAnimation(anim) {
                    isExpanded.toggle()
                }
            } label: {
                HStack(spacing: PocketIonSpacing.s8) {
                    header
                        .frame(maxWidth: .infinity, alignment: .leading)

                    Image(systemName: "chevron.down")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .rotationEffect(.degrees(isExpanded ? 180 : 0))
                        .animation(AntigravityMotion.chevronRotate(reduceMotion: reduceMotion), value: isExpanded)
                        .frame(width: 28, height: 28)
                        .accessibilityHidden(true)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityAddTraits(.isButton)
            .accessibilityValue(isExpanded ? "Expanded" : "Collapsed")
            .modifier(OptionalAccessibilityLabelModifier(label: expandToggleAccessibilityLabel))

            if isExpanded {
                expandedContent
                    .transition(.opacity)
            }
        }
        .clipShape(shape)
        .pocketIonGlassNestedSurface(
            usesSheetNesting ? .sheetNestedGroup : .solidContentCard,
            in: shape
        )
    }
}

/// Reusable bottom-gradient fade pill for collapsed multi-line code/command blocks (Board 038 & Board 157:
/// 3 lines + bottom fade + `"Show all N lines"` pill).
public struct PocketIonCollapsedCodeFadePill: View {
    public var title: String
    public var isExpanded: Bool
    public var action: () -> Void

    public init(
        title: String,
        isExpanded: Bool = false,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.isExpanded = isExpanded
        self.action = action
    }

    public var body: some View {
        Button {
            AntigravityHaptics.selection()
            action()
        } label: {
            HStack(spacing: PocketIonSpacing.s4) {
                Text(title)
                    .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                Image(systemName: isExpanded ? "chevron.up" : "chevron.down")
                    .font(.system(size: 10.5, weight: .bold))
            }
            .foregroundStyle(AntigravityTheme.inkReading)
            .padding(.horizontal, PocketIonSpacing.s12)
            .frame(height: 28)
            .background(Capsule().fill(AntigravityTheme.surfaceWell))
            .overlay(Capsule().strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1))
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.95, pressedOpacity: 0.85))
        .accessibilityLabel(title)
        .accessibilityValue(isExpanded ? "Expanded" : "Collapsed")
    }
}

// MARK: - 6. Offline Banner & State Cards (Board 049 & Board 109)

/// Floating Liquid Glass offline / reconnecting banner matching Board 049 (`049_iOS_主机离线`):
/// `PocketIonRadii.card`, leading `PocketIonRingSpinner`, `14pt` semibold title + `12pt` secondary subtitle,
/// and compact secondary `Retry` pill.
public struct PocketIonOfflineBanner: View {
    public var title: String
    public var subtitle: String
    public var isReconnecting: Bool
    public var retryTitle: String?
    public var onRetry: (() -> Void)?

    public init(
        title: String,
        subtitle: String,
        isReconnecting: Bool = true,
        retryTitle: String? = "Retry",
        onRetry: (() -> Void)? = nil
    ) {
        self.title = title
        self.subtitle = subtitle
        self.isReconnecting = isReconnecting
        self.retryTitle = retryTitle
        self.onRetry = onRetry
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
        HStack(spacing: PocketIonSpacing.s10) {
            if isReconnecting {
                PocketIonRingSpinner()
            } else {
                Image(systemName: "wifi.slash")
                    .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                    .foregroundStyle(PocketIonAccentSlot.amber.glyphColor)
                    .accessibilityHidden(true)
            }

            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                Text(title)
                    .pocketIonFont(.chrome, maxPointSize: 17)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                Text(subtitle)
                    .pocketIonFont(.caption1, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(2)
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            if let retryTitle, let onRetry {
                PocketIonCapsuleButton(
                    retryTitle,
                    role: .secondary,
                    size: .compact,
                    accessibilityIdentifier: "btn-offline-banner-retry",
                    action: onRetry
                )
            }
        }
        .padding(.leading, PocketIonSpacing.s14)
        .padding(.trailing, PocketIonSpacing.s12)
        .padding(.vertical, PocketIonSpacing.s10)
        .antigravityLiquidGlass(in: shape, isInteractive: false)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("banner-host-offline")
    }
}

/// Where a `PocketIonStateCard` stands.
public enum PocketIonStateCardPlace: Sendable, Equatable {
    /// On a page: in a box, with its badge.
    case page
    /// In a sheet: the words alone, in the middle of the free room.
    case sheet
}

/// Nothing here, or it failed: what it is, one line why or what comes here, and at most one quiet button.
/// Its words come from `PocketIonWords` and from the place it stands for.
public struct PocketIonStateCard: View {
    /// The badge on a page. A sheet shows none.
    public var systemImage: String?
    public var slot: PocketIonAccentSlot
    public var title: String
    public var message: String?
    public var actionTitle: String?
    public var place: PocketIonStateCardPlace
    /// It is tried again: the card stays, a ring takes the place of the button's words.
    public var isWorking: Bool
    public var actionIdentifier: String
    public var onAction: (() -> Void)?

    public init(
        systemImage: String? = nil,
        slot: PocketIonAccentSlot = .neutral,
        title: String,
        message: String? = nil,
        actionTitle: String? = nil,
        place: PocketIonStateCardPlace = .page,
        isWorking: Bool = false,
        actionIdentifier: String = "btn-state-action",
        onAction: (() -> Void)? = nil
    ) {
        self.systemImage = systemImage
        self.slot = slot
        self.title = title
        self.message = message
        self.actionTitle = actionTitle
        self.place = place
        self.isWorking = isWorking
        self.actionIdentifier = actionIdentifier
        self.onAction = onAction
    }

    public var body: some View {
        Group {
            switch place {
            case .page:
                PocketIonGroupedCard {
                    VStack(spacing: PocketIonSpacing.s8) {
                        if let systemImage {
                            AntigravityIconBadge(systemName: systemImage, slot: slot)
                                .accessibilityHidden(true)
                        }
                        words
                    }
                    .frame(maxWidth: .infinity)
                    .padding(PocketIonSpec.Distance.inset)
                }
            case .sheet:
                // With large text it may be higher than the sheet.
                ViewThatFits(in: .vertical) {
                    words
                    ScrollView { words }
                }
                .padding(.horizontal, PocketIonSpec.Distance.edge)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        // An identifier set on the card stays on the card and doesn't take the place of the button's.
        .accessibilityElement(children: .contain)
        .task(id: spokenText) {
            AccessibilityNotification.Announcement(spokenText).post()
        }
    }

    private var spokenText: String {
        [title, message].compactMap { $0 }.joined(separator: ". ")
    }

    private var words: some View {
        VStack(spacing: PocketIonSpacing.s16) {
            VStack(spacing: PocketIonSpacing.s8) {
                Text(title)
                    .pocketIonFont(.calloutSemibold)
                    .foregroundStyle(AntigravityTheme.inkReading)
                if let message, !message.isEmpty {
                    Text(message)
                        .pocketIonFont(.footnote)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }
            }
            .multilineTextAlignment(.center)
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityElement(children: .combine)

            if let actionTitle, let onAction {
                PocketIonCapsuleButton(
                    actionTitle,
                    role: .secondary,
                    isLoading: isWorking,
                    accessibilityIdentifier: actionIdentifier,
                    action: onAction
                )
            }
        }
        .frame(maxWidth: .infinity)
    }
}

// MARK: - Internal Accessibility Helpers

internal struct OptionalAccessibilityIdentifierModifier: ViewModifier {
    let identifier: String?

    func body(content: Content) -> some View {
        if let identifier, !identifier.isEmpty {
            content.accessibilityIdentifier(identifier)
        } else {
            content
        }
    }
}

internal struct OptionalAccessibilityLabelModifier: ViewModifier {
    let label: String?

    func body(content: Content) -> some View {
        if let label, !label.isEmpty {
            content.accessibilityLabel(label)
        } else {
            content
        }
    }
}
