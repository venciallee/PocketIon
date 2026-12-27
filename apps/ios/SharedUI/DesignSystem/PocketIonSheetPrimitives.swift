import AntigravityData
import SwiftUI

// MARK: - 1. Standardized Sheet Detents & Presentation Modifier (Board 153 & v2-ds-standard)

/// Standard detent presets for PocketIon v2 modal sheets. Goes away with its last caller (UE PRs 21 to 23):
/// `PocketIonModalSheet` sets its own height.
public enum PocketIonSheetDetentPreset: Sendable, Equatable {
    /// Medium → Large adaptive sheet (`[.medium, .large]`).
    case mediumLarge
    /// Tall 80% → Large sheet (`[.fraction(0.80), .large]`, e.g. Model, Permissions, Add Context).
    case tallLarge
    /// Large-only modal sheet (`[.large]`, e.g. Search, Full Artifact Viewer).
    case largeOnly
    /// Custom detent set.
    case custom(Set<PresentationDetent>)

    public var detents: Set<PresentationDetent> {
        switch self {
        case .mediumLarge: return [.medium, .large]
        case .tallLarge: return [.fraction(0.80), .large]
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

/// Circular `44×44pt` glass-nested icon button sitting inside a Liquid Glass sheet
/// (`xmark`, `checkmark`, `chevron.left`, `pencil`, `trash`). Uses lightweight nested fill with
/// zero double `.glassEffect()` and guaranteed `44pt` minimum touch target.
/// While it works (`isLoading`) a ring takes the place of its glyph; `workingLabel` is read aloud.
public struct PocketIonSheetNestedIconButton: View {
    @Environment(\.isEnabled) private var isEnabled

    public var systemImage: String
    public var diameter: CGFloat
    public var iconSize: CGFloat
    public var iconWeight: Font.Weight
    public var iconTint: Color
    public var isLoading: Bool
    public var workingLabel: String?
    public var accessibilityLabel: String
    public var accessibilityIdentifier: String?
    public var action: () -> Void

    @State private var showsRing = false

    public init(
        systemImage: String,
        diameter: CGFloat = PocketIonMetrics.GlassControl.iconButtonSize,
        iconSize: CGFloat = PocketIonMetrics.IconSize.badge,
        iconWeight: Font.Weight = .semibold,
        iconTint: Color = AntigravityTheme.inkReading,
        isLoading: Bool = false,
        workingLabel: String? = nil,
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
        self.workingLabel = workingLabel
        self.accessibilityLabel = accessibilityLabel
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        Button {
            guard WorkingButton.takesTaps(isEnabled: isEnabled, isWorking: isLoading) else { return }
            action()
        } label: {
            PocketIonWorkingLabel(showsRing: showsRing, tint: iconTint) {
                Image(systemName: systemImage)
                    .font(.system(size: iconSize, weight: iconWeight))
                    .foregroundStyle(iconTint)
            }
            .frame(width: diameter, height: diameter)
            .pocketIonGlassNestedSurface(.sheetNestedControl, in: Circle())
            .frame(
                minWidth: PocketIonMetrics.minTouchTargetPt,
                minHeight: PocketIonMetrics.minTouchTargetPt
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .pocketIonWorking(isLoading, showsRing: $showsRing, saying: workingLabel, touchShape: Rectangle())
        .accessibilityLabel(accessibilityLabel)
        .modifier(OptionalAccessibilityIdentifierModifier(identifier: accessibilityIdentifier))
    }
}

/// Compact `36pt` glass-nested capsule pill button inside a sheet card (e.g. `Steer` with amber bolt in Board 045).
/// While it works (`isLoading`) a ring takes the place of its words and it keeps its size; `workingLabel` is read aloud.
public struct PocketIonSheetNestedPillButton: View {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.isEnabled) private var isEnabled

    public var title: String
    public var leadingSystemImage: String?
    public var leadingIconColor: Color?
    public var foregroundColor: Color
    /// The sheet's one main action once it can run: solid ink instead of a quiet well.
    public var isProminent: Bool
    public var textStyle: PocketIonTypography.Style
    public var maxPointSize: CGFloat
    public var horizontalPadding: CGFloat
    public var height: CGFloat
    public var isLoading: Bool
    public var workingLabel: String?
    public var accessibilityIdentifier: String?
    public var action: () -> Void

    @State private var showsRing = false

    public init(
        _ title: String,
        leadingSystemImage: String? = nil,
        leadingIconColor: Color? = nil,
        foregroundColor: Color = AntigravityTheme.inkReading,
        isProminent: Bool = false,
        textStyle: PocketIonTypography.Style = .subheadSemibold,
        maxPointSize: CGFloat = 17,
        horizontalPadding: CGFloat = PocketIonSpacing.s16,
        height: CGFloat = PocketIonMetrics.Button.compactHeight,
        isLoading: Bool = false,
        workingLabel: String? = nil,
        accessibilityIdentifier: String? = nil,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.leadingSystemImage = leadingSystemImage
        self.leadingIconColor = leadingIconColor
        self.foregroundColor = foregroundColor
        self.isProminent = isProminent
        self.textStyle = textStyle
        self.maxPointSize = maxPointSize
        self.horizontalPadding = horizontalPadding
        self.height = height
        self.isLoading = isLoading
        self.workingLabel = workingLabel
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        Button {
            guard WorkingButton.takesTaps(isEnabled: isEnabled, isWorking: isLoading) else { return }
            action()
        } label: {
            PocketIonWorkingLabel(showsRing: showsRing, tint: foregroundColor) {
                HStack(spacing: PocketIonSpacing.s6) {
                    if let leadingSystemImage {
                        Image(systemName: leadingSystemImage)
                            .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                            .foregroundStyle(leadingIconColor ?? foregroundColor)
                            .accessibilityHidden(true)
                    }
                    Text(title)
                        .pocketIonFont(textStyle, maxPointSize: maxPointSize)
                        .foregroundStyle(foregroundColor)
                        .pocketIonButtonTitleLines()
                }
            }
            .padding(.horizontal, horizontalPadding)
            .padding(.vertical, dynamicTypeSize.isAccessibilitySize ? PocketIonSpacing.s8 : 0)
            .frame(minHeight: height)
            .background {
                if isProminent {
                    Capsule().fill(AntigravityTheme.monochromeCTABackground)
                } else {
                    Color.clear.pocketIonGlassNestedSurface(.sheetNestedControl, in: Capsule())
                }
            }
            .contentShape(touchShape)
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .pocketIonWorking(isLoading, showsRing: $showsRing, saying: workingLabel, touchShape: touchShape)
        // The title is transparent under the ring, and VoiceOver leaves out what is transparent.
        .accessibilityLabel(title)
        .modifier(OptionalAccessibilityIdentifierModifier(identifier: accessibilityIdentifier))
    }

    private var touchShape: some Shape {
        Capsule().pocketIonTouchTarget(height: height)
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

    private static var titleHorizontalClearance: CGFloat {
        PocketIonMetrics.GlassControl.iconButtonSize + PocketIonSpacing.s8
    }

    public init(
        title: String,
        subtitle: String? = nil,
        horizontalPadding: CGFloat = PocketIonSpacing.s16,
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
            .padding(.horizontal, Self.titleHorizontalClearance)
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
    /// Standard sheet header with centered title and trailing circular `44×44pt` Close (`xmark`) button.
    init(
        title: String,
        subtitle: String? = nil,
        closeAccessibilityLabel: String = "Close",
        closeAccessibilityIdentifier: String = "btn-sheet-close",
        horizontalPadding: CGFloat = PocketIonSpacing.s16,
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
                    diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                    iconSize: PocketIonMetrics.IconSize.badge,
                    iconWeight: .bold,
                    accessibilityLabel: closeAccessibilityLabel,
                    accessibilityIdentifier: closeAccessibilityIdentifier,
                    action: onClose
                )
            }
        )
    }
}

/// A sheet as tall as what it shows, up to the full height. While `expandedDetents` is set the sheet uses those
/// instead, for a state that needs the room (typing, browsing files).
/// The system insets a sheet below full height and draws it smaller. With `fullHeight` known, content that
/// almost fills the screen gets the whole page instead.
/// Let the scrolling content ignore the bottom container inset: its own margin already clears the home indicator.
public struct PocketIonFittedSheetPresentation: ViewModifier {
    public var contentHeight: CGFloat
    public var expandedDetents: Set<PresentationDetent>?
    public var fullHeight: CGFloat?

    /// The system adds the home indicator's strip to a sheet's height.
    @State private var homeIndicatorInset: CGFloat = 0

    public init(
        contentHeight: CGFloat,
        expandedDetents: Set<PresentationDetent>? = nil,
        fullHeight: CGFloat? = nil
    ) {
        self.contentHeight = contentHeight
        self.expandedDetents = expandedDetents
        self.fullHeight = fullHeight
    }

    private var detents: Set<PresentationDetent> {
        if let expandedDetents { return expandedDetents }
        return [
            Self.detent(contentHeight: contentHeight, homeIndicatorInset: homeIndicatorInset, fullHeight: fullHeight),
            .large
        ]
    }

    /// The height for content as tall as this, down to the screen's edge.
    static func detent(contentHeight: CGFloat, homeIndicatorInset: CGFloat, fullHeight: CGFloat?) -> PresentationDetent {
        PocketIonSheetRest.short(content: contentHeight, homeIndicatorInset: homeIndicatorInset, room: fullHeight).detent
    }

    private static let maxHomeIndicatorInset: CGFloat = 40

    public func body(content: Content) -> some View {
        content
            .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.bottom } action: { inset in
                // A keyboard counts as an inset too; only the home indicator's strip belongs here.
                guard expandedDetents == nil, inset <= Self.maxHomeIndicatorInset else { return }
                homeIndicatorInset = inset
            }
            .pocketIonModalSheetPresentation(preset: .custom(detents))
    }
}

/// The page colour for a sheet that is a page (Search, New Automation, Edit Automation), glass for every other sheet.
/// At full height the system draws no glass in light mode but plain white, on which the white groups are lost: there the
/// sheet has its own colour.
public struct PocketIonSheetSurface: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme

    public var isPage: Bool
    public var isFull: Bool
    public var isNativeSheet: Bool

    public init(isPage: Bool, isFull: Bool = false, isNativeSheet: Bool = true) {
        self.isPage = isPage
        self.isFull = isFull
        self.isNativeSheet = isNativeSheet
    }

    private var isSolid: Bool { isFull && colorScheme == .light }

    public func body(content: Content) -> some View {
        if isPage {
            content.background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        } else {
            content
                .background {
                    AntigravityTheme.surfaceSheet
                        .ignoresSafeArea()
                        .opacity(isSolid ? 1 : 0)
                        .animation(.easeOut(duration: PocketIonPopupSpec.contentFade), value: isSolid)
                }
                .antigravityLiquidGlassSheetSurface(isNativeSheet: isNativeSheet)
        }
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
        .pocketIonGlassNestedSurface(.sheetNestedGroup, in: shape, isHighlighted: isHighlighted)
    }
}

/// Side-by-side quick-action tile inside a Liquid Glass sheet (`Photos` / `Device Files` in Add Context):
/// `52` high, radius `22`, the `34×28` icon badge and one title. The name says it, so there is no second line.
public struct PocketIonSheetActionTile: View {
    public var systemImage: String
    public var slot: PocketIonAccentSlot
    public var title: String
    public var accessibilityIdentifier: String?
    public var action: () -> Void

    public init(
        systemImage: String,
        slot: PocketIonAccentSlot,
        title: String,
        accessibilityIdentifier: String? = nil,
        action: @escaping () -> Void
    ) {
        self.systemImage = systemImage
        self.slot = slot
        self.title = title
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
        Button {
            action()
        } label: {
            HStack(spacing: PocketIonSpacing.s12) {
                AntigravityIconBadge(systemName: systemImage, slot: slot)

                Text(title)
                    .pocketIonFont(.calloutSemibold, maxPointSize: 19)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .frame(maxWidth: .infinity, minHeight: PocketIonSpacing.streamCardMinHeight)
            .pocketIonGlassNestedSurface(.sheetNestedGroup, in: shape)
            .contentShape(shape)
        }
        .buttonStyle(.pocketIonRow)
        .modifier(OptionalAccessibilityIdentifierModifier(identifier: accessibilityIdentifier))
    }
}
