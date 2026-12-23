import SwiftUI

// MARK: - 1. Standardized Sheet Detents & Presentation Modifier (Board 153 & v2-ds-standard)

/// Standard detent presets for PocketIon v2 modal sheets.
public enum PocketIonSheetDetentPreset: Sendable, Equatable {
    /// Medium → Large adaptive sheet (`[.medium, .large]`).
    case mediumLarge
    /// Tall 80% → Large sheet (`[.fraction(0.80), .large]`, e.g. Model, Permissions, Add Context).
    case tallLarge
    /// Compact 55% → Large sheet (`[.fraction(0.55), .large]`, e.g. Display Options, Queued).
    case compactLarge
    /// Large-only modal sheet (`[.large]`, e.g. Search, Full Artifact Viewer).
    case largeOnly
    /// Custom detent set.
    case custom(Set<PresentationDetent>)

    public var detents: Set<PresentationDetent> {
        switch self {
        case .mediumLarge: return [.medium, .large]
        case .tallLarge: return [.fraction(0.80), .large]
        case .compactLarge: return [.fraction(0.55), .large]
        case .largeOnly: return [.large]
        case .custom(let set): return set
        }
    }
}

public extension View {
    /// Applies PocketIon v2 native floating Liquid Glass sheet presentation (`r=44pt` on iOS 26+,
    /// frosted translucent fallback on iOS 18–25, solid surface on Reduce Transparency).
    func pocketIonModalSheetPresentation(
        preset: PocketIonSheetDetentPreset = .tallLarge,
        dragIndicator: Visibility = .visible,
        disableDuoVerticalBar: Bool = true,
        duoPlacement: AntigravityDuoSheetPlacement = .automatic
    ) -> some View {
        antigravityLiquidGlassSheet(
            detents: preset.detents,
            dragIndicator: dragIndicator,
            disableDuoVerticalBar: disableDuoVerticalBar,
            duoPlacement: duoPlacement
        )
    }
}

// MARK: - 2. Inner-Sheet Nested Controls (Board 045 & Board 091 — Never Double-Glass)

/// Circular `40×40pt` (or `36×36pt`) glass-nested icon button sitting inside a Liquid Glass sheet
/// (`xmark`, `checkmark`, `chevron.left`, `pencil`, `trash`). Uses lightweight nested fill with
/// zero double `.glassEffect()` and guaranteed `44pt` minimum touch target.
public struct PocketIonSheetNestedIconButton: View {
    public var systemImage: String
    public var diameter: CGFloat
    public var iconSize: CGFloat
    public var iconWeight: Font.Weight
    public var iconTint: Color
    public var isLoading: Bool
    public var accessibilityLabel: String
    public var accessibilityIdentifier: String?
    public var action: () -> Void

    public init(
        systemImage: String,
        diameter: CGFloat = 40,
        iconSize: CGFloat = 15,
        iconWeight: Font.Weight = .semibold,
        iconTint: Color = AntigravityTheme.inkReading,
        isLoading: Bool = false,
        accessibilityLabel: String,
        accessibilityIdentifier: String? = nil,
        action: @escaping () -> Void
    ) {
        self.systemImage = systemImage
        self.diameter = diameter
        self.iconSize = iconSize
        self.iconWeight = iconWeight
        self.iconTint = iconTint
        self.isLoading = isLoading
        self.accessibilityLabel = accessibilityLabel
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        Button {
            AntigravityHaptics.selection()
            action()
        } label: {
            Group {
                if isLoading {
                    AntigravityRunningArcIndicatorView(
                        isAnimated: true,
                        size: PocketIonMetrics.Progress.inlineRingSize,
                        tint: iconTint
                    )
                } else {
                    Image(systemName: systemImage)
                        .font(.system(size: iconSize, weight: iconWeight))
                        .foregroundStyle(iconTint)
                }
            }
            .frame(width: diameter, height: diameter)
            .pocketIonGlassNestedSurface(.sheetNestedControl, in: Circle())
            .frame(
                minWidth: PocketIonMetrics.minTouchTargetPt,
                minHeight: PocketIonMetrics.minTouchTargetPt
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.92, pressedOpacity: 0.80))
        .accessibilityLabel(accessibilityLabel)
        .modifier(OptionalAccessibilityIdentifierModifier(identifier: accessibilityIdentifier))
    }
}

/// Compact `36pt` glass-nested capsule pill button inside a sheet card (e.g. `Steer` with amber bolt in Board 045).
public struct PocketIonSheetNestedPillButton: View {
    public var title: String
    public var leadingSystemImage: String?
    public var leadingIconColor: Color?
    public var foregroundColor: Color
    public var height: CGFloat
    public var accessibilityIdentifier: String?
    public var action: () -> Void

    public init(
        _ title: String,
        leadingSystemImage: String? = nil,
        leadingIconColor: Color? = nil,
        foregroundColor: Color = AntigravityTheme.inkReading,
        height: CGFloat = PocketIonMetrics.Button.compactHeight,
        accessibilityIdentifier: String? = nil,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.leadingSystemImage = leadingSystemImage
        self.leadingIconColor = leadingIconColor
        self.foregroundColor = foregroundColor
        self.height = height
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        Button {
            AntigravityHaptics.selection()
            action()
        } label: {
            HStack(spacing: PocketIonSpacing.s6) {
                if let leadingSystemImage {
                    Image(systemName: leadingSystemImage)
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                        .foregroundStyle(leadingIconColor ?? foregroundColor)
                        .accessibilityHidden(true)
                }
                Text(title)
                    .pocketIonFont(.subheadSemibold, maxPointSize: 17)
                    .foregroundStyle(foregroundColor)
                    .lineLimit(1)
            }
            .padding(.horizontal, PocketIonSpacing.s14)
            .frame(height: height)
            .pocketIonGlassNestedSurface(.sheetNestedControl, in: Capsule())
            .contentShape(Capsule())
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.95, pressedOpacity: 0.84))
        .modifier(OptionalAccessibilityIdentifierModifier(identifier: accessibilityIdentifier))
    }
}

// MARK: - 3. 3-Column Sheet Header Bar & Adaptive Modal Sheet Shell

/// Standardized 3-column sheet header (`Leading | Centered Headline Title + Optional Subtitle | Trailing`)
/// matching Board 091 (`minHeight: 44pt`, `headline` `17pt Semibold` title, zero blue-flood).
public struct PocketIonSheetHeaderBar<Leading: View, Trailing: View>: View {
    public var title: String
    public var subtitle: String?
    public var horizontalPadding: CGFloat
    private let leading: Leading
    private let trailing: Trailing

    public init(
        title: String,
        subtitle: String? = nil,
        horizontalPadding: CGFloat = PocketIonSpacing.s14,
        @ViewBuilder leading: () -> Leading,
        @ViewBuilder trailing: () -> Trailing
    ) {
        self.title = title
        self.subtitle = subtitle
        self.horizontalPadding = horizontalPadding
        self.leading = leading()
        self.trailing = trailing()
    }

    public var body: some View {
        ZStack {
            VStack(spacing: PocketIonSpacing.s2) {
                Text(title)
                    .pocketIonFont(.headline, maxPointSize: 21)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)

                if let subtitle, !subtitle.isEmpty {
                    Text(subtitle)
                        .pocketIonFont(.caption1, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }
            }
            .padding(.horizontal, 52)
            .accessibilityAddTraits(.isHeader)

            HStack(spacing: PocketIonSpacing.s8) {
                leading
                Spacer(minLength: PocketIonSpacing.s8)
                trailing
            }
        }
        .frame(minHeight: PocketIonMetrics.minTouchTargetPt)
        .padding(.horizontal, horizontalPadding)
    }
}

public extension PocketIonSheetHeaderBar where Leading == EmptyView, Trailing == PocketIonSheetNestedIconButton {
    /// Standard sheet header with centered title and trailing circular `40×40pt` Close (`xmark`) button.
    init(
        title: String,
        subtitle: String? = nil,
        closeAccessibilityLabel: String = "Close",
        closeAccessibilityIdentifier: String = "btn-sheet-close",
        horizontalPadding: CGFloat = PocketIonSpacing.s14,
        onClose: @escaping () -> Void
    ) {
        self.init(
            title: title,
            subtitle: subtitle,
            horizontalPadding: horizontalPadding,
            leading: { EmptyView() },
            trailing: {
                PocketIonSheetNestedIconButton(
                    systemImage: "xmark",
                    diameter: 40,
                    iconSize: 15,
                    iconWeight: .bold,
                    accessibilityLabel: closeAccessibilityLabel,
                    accessibilityIdentifier: closeAccessibilityIdentifier,
                    action: onClose
                )
            }
        )
    }
}

/// Reusable PocketIon v2 Adaptive Modal Sheet container (Board 091–097, Board 153 & `v2-ds-standard`).
///
/// Performance-guardrail compliant by construction:
/// - Zero `GeometryReader`
/// - Zero `.scrollBounceBehavior(.basedOnSize)` (preserves smooth scroll-to-detent handoff on multi-detent sheets)
/// - Zero offscreen `.shadow(...)` on inner cards
/// - Uses `.antigravityLiquidGlassSheetSurface(isNativeSheet:)` and `.antigravitySoftVerticalScrollEdges()`.
public struct PocketIonModalSheet<Leading: View, Trailing: View, Content: View, Footer: View>: View {
    public var title: String
    public var subtitle: String?
    public var isPresentedAsNativeSheet: Bool
    public var contentHorizontalPadding: CGFloat
    public var contentSpacing: CGFloat
    private let leading: Leading
    private let trailing: Trailing
    private let content: Content
    private let footer: Footer

    public init(
        title: String,
        subtitle: String? = nil,
        isPresentedAsNativeSheet: Bool = true,
        contentHorizontalPadding: CGFloat = PocketIonSpacing.s14,
        contentSpacing: CGFloat = PocketIonSpacing.s14,
        @ViewBuilder leading: () -> Leading,
        @ViewBuilder trailing: () -> Trailing,
        @ViewBuilder content: () -> Content,
        @ViewBuilder footer: () -> Footer
    ) {
        self.title = title
        self.subtitle = subtitle
        self.isPresentedAsNativeSheet = isPresentedAsNativeSheet
        self.contentHorizontalPadding = contentHorizontalPadding
        self.contentSpacing = contentSpacing
        self.leading = leading()
        self.trailing = trailing()
        self.content = content()
        self.footer = footer()
    }

    public var body: some View {
        VStack(spacing: 0) {
            PocketIonSheetHeaderBar(
                title: title,
                subtitle: subtitle,
                horizontalPadding: contentHorizontalPadding,
                leading: { leading },
                trailing: { trailing }
            )
            .padding(.top, PocketIonSpacing.s10)
            .padding(.bottom, PocketIonSpacing.s8)

            ScrollView(.vertical, showsIndicators: true) {
                VStack(alignment: .leading, spacing: contentSpacing) {
                    content
                }
                .padding(.horizontal, contentHorizontalPadding)
                .padding(.top, PocketIonSpacing.s4)
                .padding(.bottom, PocketIonSpacing.s20)
            }
            .antigravitySoftVerticalScrollEdges()

            footer
        }
        .antigravityLiquidGlassSheetSurface(isNativeSheet: isPresentedAsNativeSheet)
    }
}

public extension PocketIonModalSheet where Leading == EmptyView, Trailing == PocketIonSheetNestedIconButton, Footer == EmptyView {
    /// Ergonomic modal sheet with centered title, circular `xmark` close button, and scrollable content.
    init(
        title: String,
        subtitle: String? = nil,
        isPresentedAsNativeSheet: Bool = true,
        contentHorizontalPadding: CGFloat = PocketIonSpacing.s14,
        contentSpacing: CGFloat = PocketIonSpacing.s14,
        closeAccessibilityLabel: String = "Close",
        closeAccessibilityIdentifier: String = "btn-sheet-close",
        onClose: @escaping () -> Void,
        @ViewBuilder content: () -> Content
    ) {
        self.init(
            title: title,
            subtitle: subtitle,
            isPresentedAsNativeSheet: isPresentedAsNativeSheet,
            contentHorizontalPadding: contentHorizontalPadding,
            contentSpacing: contentSpacing,
            leading: { EmptyView() },
            trailing: {
                PocketIonSheetNestedIconButton(
                    systemImage: "xmark",
                    diameter: 40,
                    iconSize: 15,
                    iconWeight: .bold,
                    accessibilityLabel: closeAccessibilityLabel,
                    accessibilityIdentifier: closeAccessibilityIdentifier,
                    action: onClose
                )
            },
            content: content,
            footer: { EmptyView() }
        )
    }
}

// MARK: - 4. Inner-Sheet Nested Cards & Quick Action Tiles (Board 002 & Board 091)

/// Grouped section card sitting inside a Liquid Glass sheet (`r=22pt` per `v2-ds-standard`,
/// lightweight translucent/solid nested fill + hairline rim, zero offscreen shadow).
public struct PocketIonSheetNestedCard<Content: View>: View {
    public var cornerRadius: CGFloat
    public var isHighlighted: Bool
    private let content: Content

    public init(
        cornerRadius: CGFloat = PocketIonRadii.groupInSheet,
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
        .pocketIonGlassNestedSurface(.sheetNestedGroup, in: shape, isHighlighted: isHighlighted)
    }
}

/// Side-by-side quick-action tile inside a Liquid Glass sheet (e.g., `Photos` / `Device Files` in Board 091):
/// `minHeight: 64pt`, `r=22pt` nested surface, `34×28pt` 7-slot icon badge + title + subtitle.
public struct PocketIonSheetActionTile: View {
    public var systemImage: String
    public var slot: PocketIonAccentSlot
    public var title: String
    public var subtitle: String?
    public var accessibilityIdentifier: String?
    public var action: () -> Void

    public init(
        systemImage: String,
        slot: PocketIonAccentSlot,
        title: String,
        subtitle: String? = nil,
        accessibilityIdentifier: String? = nil,
        action: @escaping () -> Void
    ) {
        self.systemImage = systemImage
        self.slot = slot
        self.title = title
        self.subtitle = subtitle
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: PocketIonRadii.groupInSheet, style: .continuous)
        Button {
            AntigravityHaptics.selection()
            action()
        } label: {
            HStack(spacing: PocketIonSpacing.s10) {
                AntigravityIconBadge(systemName: systemImage, slot: slot)

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    Text(title)
                        .pocketIonFont(.subheadSemibold, maxPointSize: 18)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)

                    if let subtitle, !subtitle.isEmpty {
                        Text(subtitle)
                            .pocketIonFont(.caption1, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.horizontal, PocketIonSpacing.s12)
            .frame(maxWidth: .infinity, minHeight: 64)
            .pocketIonGlassNestedSurface(.sheetNestedGroup, in: shape)
            .contentShape(shape)
        }
        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.97, pressedOpacity: 0.86))
        .modifier(OptionalAccessibilityIdentifierModifier(identifier: accessibilityIdentifier))
    }
}
