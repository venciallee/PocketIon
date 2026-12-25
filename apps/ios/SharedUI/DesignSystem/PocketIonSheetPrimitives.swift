import AntigravityData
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

    @State private var showsRing: Bool

    public init(
        systemImage: String,
        diameter: CGFloat = 40,
        iconSize: CGFloat = 15,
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
        self._showsRing = State(initialValue: isLoading)
    }

    public var body: some View {
        Button {
            guard WorkingButton.takesTaps(isEnabled: isEnabled, isWorking: isLoading) else { return }
            AntigravityHaptics.selection()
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
    public var horizontalPadding: CGFloat
    public var height: CGFloat
    public var isLoading: Bool
    public var workingLabel: String?
    public var accessibilityIdentifier: String?
    public var action: () -> Void

    @State private var showsRing: Bool

    public init(
        _ title: String,
        leadingSystemImage: String? = nil,
        leadingIconColor: Color? = nil,
        foregroundColor: Color = AntigravityTheme.inkReading,
        isProminent: Bool = false,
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
        self.horizontalPadding = horizontalPadding
        self.height = height
        self.isLoading = isLoading
        self.workingLabel = workingLabel
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
        self._showsRing = State(initialValue: isLoading)
    }

    public var body: some View {
        Button {
            guard WorkingButton.takesTaps(isEnabled: isEnabled, isWorking: isLoading) else { return }
            AntigravityHaptics.selection()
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
                        .pocketIonFont(.subheadSemibold, maxPointSize: 17)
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
    /// A full-height sheet that is a page of its own: the page colour behind the same solid cards as the tabs.
    public var isPage: Bool
    /// The sheet is as tall as its content and sets its own presentation height.
    public var fitsContent: Bool
    private let leading: Leading
    private let trailing: Trailing
    private let content: Content
    private let footer: Footer

    @State private var headerHeight: CGFloat = 0
    @State private var bodyHeight: CGFloat = 0
    @State private var footerHeight: CGFloat = 0

    /// Only until the first measurement, which comes before the sheet is on screen.
    private static var estimatedHeight: CGFloat { 400 }

    public init(
        title: String,
        subtitle: String? = nil,
        isPresentedAsNativeSheet: Bool = true,
        contentHorizontalPadding: CGFloat = PocketIonSpacing.s14,
        contentSpacing: CGFloat = PocketIonSpacing.s14,
        isPage: Bool = false,
        fitsContent: Bool = false,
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
        self.isPage = isPage
        self.fitsContent = fitsContent
        self.leading = leading()
        self.trailing = trailing()
        self.content = content()
        self.footer = footer()
    }

    public var body: some View {
        if fitsContent {
            let measured = headerHeight + bodyHeight + footerHeight
            sheet.modifier(
                PocketIonFittedSheetPresentation(contentHeight: bodyHeight > 0 ? measured : Self.estimatedHeight)
            )
        } else {
            sheet
        }
    }

    private var sheet: some View {
        VStack(spacing: 0) {
            PocketIonSheetHeaderBar(
                title: title,
                subtitle: subtitle,
                horizontalPadding: contentHorizontalPadding,
                leading: { leading },
                trailing: { trailing }
            )
            .padding(.top, isPage ? PocketIonSpacing.pageSheetHeaderTop : PocketIonSpacing.s10)
            .padding(.bottom, isPage ? PocketIonSpacing.s10 : PocketIonSpacing.s8)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { headerHeight = $0 }

            ScrollView(.vertical, showsIndicators: true) {
                VStack(alignment: .leading, spacing: contentSpacing) {
                    content
                }
                .padding(.horizontal, contentHorizontalPadding)
                .padding(.top, PocketIonSpacing.s4)
                .padding(.bottom, PocketIonSpacing.s20)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { bodyHeight = $0 }
            }
            // The bottom margin above already clears the home indicator, and it is part of the measured height.
            .ignoresSafeArea(.container, edges: fitsContent ? .bottom : [])
            .antigravitySoftVerticalScrollEdges()

            footer
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { footerHeight = $0 }
        }
        .modifier(PocketIonSheetSurface(isPage: isPage, isNativeSheet: isPresentedAsNativeSheet))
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

    private static let nearlyFull: CGFloat = 0.9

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
        if let fullHeight, fullHeight > 0, contentHeight > fullHeight * Self.nearlyFull { return [.large] }
        return [.height(max(1, contentHeight - homeIndicatorInset).rounded(.up)), .large]
    }

    public func body(content: Content) -> some View {
        content
            .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.bottom } action: { inset in
                // A keyboard counts as an inset too; only the home indicator's strip belongs here.
                guard expandedDetents == nil, inset <= PocketIonSpacing.s40 else { return }
                homeIndicatorInset = inset
            }
            .pocketIonModalSheetPresentation(preset: .custom(detents))
    }
}

/// The page colour for a sheet that is a page (Search, New Automation, Edit Automation), glass for every other sheet.
public struct PocketIonSheetSurface: ViewModifier {
    public var isPage: Bool
    public var isNativeSheet: Bool

    public init(isPage: Bool, isNativeSheet: Bool = true) {
        self.isPage = isPage
        self.isNativeSheet = isNativeSheet
    }

    public func body(content: Content) -> some View {
        if isPage {
            content.background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        } else {
            content.antigravityLiquidGlassSheetSurface(isNativeSheet: isNativeSheet)
        }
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
        fitsContent: Bool = false,
        onClose: @escaping () -> Void,
        @ViewBuilder content: () -> Content
    ) {
        self.init(
            title: title,
            subtitle: subtitle,
            isPresentedAsNativeSheet: isPresentedAsNativeSheet,
            contentHorizontalPadding: contentHorizontalPadding,
            contentSpacing: contentSpacing,
            fitsContent: fitsContent,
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
        let shape = RoundedRectangle(cornerRadius: PocketIonRadii.groupInSheet, style: .continuous)
        Button {
            AntigravityHaptics.selection()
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
        .buttonStyle(.row)
        .modifier(OptionalAccessibilityIdentifierModifier(identifier: accessibilityIdentifier))
    }
}
