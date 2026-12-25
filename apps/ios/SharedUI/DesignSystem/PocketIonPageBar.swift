import SwiftUI

/// The one bar of the full pages (Settings, Plugins, Automations, Rules & skills — UE `v2-ds-pages`):
/// a 44 round button, the title in 28 bold, a 44 round button. `16` from both edges and `12` between.
///
/// On a wide layout the vertical system bar already carries Back and the page's actions, so only the title stays.
/// A page without such a system bar passes `keepsButtonsBesideSystemBar`.
public struct PocketIonPageBar<Leading: View, Trailing: View>: View {
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout

    private let title: String
    private let titleAccessibilityIdentifier: String?
    private let keepsButtonsBesideSystemBar: Bool
    private let leading: Leading
    private let trailing: Trailing

    public init(
        title: String,
        titleAccessibilityIdentifier: String? = nil,
        keepsButtonsBesideSystemBar: Bool = false,
        @ViewBuilder leading: () -> Leading,
        @ViewBuilder trailing: () -> Trailing = { EmptyView() }
    ) {
        self.title = title
        self.titleAccessibilityIdentifier = titleAccessibilityIdentifier
        self.keepsButtonsBesideSystemBar = keepsButtonsBesideSystemBar
        self.leading = leading()
        self.trailing = trailing()
    }

    private var showsButtons: Bool {
        keepsButtonsBesideSystemBar || !duoLayout.usesVerticalSystemBar
    }

    public var body: some View {
        AntigravityGlassEffectGroup(spacing: PocketIonSpacing.s8) {
            HStack(spacing: PocketIonSpacing.s12) {
                if showsButtons { leading }

                PocketIonPageTitle(title, accessibilityIdentifier: titleAccessibilityIdentifier)
                    .frame(maxWidth: .infinity, alignment: .leading)

                if showsButtons { trailing }
            }
            .frame(minHeight: PocketIonMetrics.GlassControl.iconButtonSize)
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s6)
        .antigravityTopChromeBackdrop(fadeHeight: PocketIonSpacing.s6)
    }
}

/// The page title in the bar: 28 bold on one line.
public struct PocketIonPageTitle: View {
    private let title: String
    private let accessibilityIdentifier: String?

    public init(_ title: String, accessibilityIdentifier: String? = nil) {
        self.title = title
        self.accessibilityIdentifier = accessibilityIdentifier
    }

    public var body: some View {
        Text(title)
            .pocketIonFont(.title1, maxPointSize: 30)
            .foregroundStyle(AntigravityTheme.inkReading)
            .lineLimit(1)
            .minimumScaleFactor(0.85)
            .accessibilityAddTraits(.isHeader)
            .modifier(OptionalAccessibilityIdentifierModifier(identifier: accessibilityIdentifier))
    }
}

/// A section of a page: its title on the card's edge, `8` above what it names.
public struct PocketIonPageSection<Trailing: View, Content: View>: View {
    private let title: String
    private let trailing: Trailing
    private let content: Content

    public init(
        _ title: String,
        @ViewBuilder trailing: () -> Trailing,
        @ViewBuilder content: () -> Content
    ) {
        self.title = title
        self.trailing = trailing()
        self.content = content()
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            PocketIonSectionEyebrow(title) { trailing }
                .frame(minHeight: 18)
            content
        }
    }
}

public extension PocketIonPageSection where Trailing == EmptyView {
    init(_ title: String, @ViewBuilder content: () -> Content) {
        self.init(title, trailing: { EmptyView() }, content: content)
    }
}

/// The one note at the end of a page (`13/18`, secondary ink, on the card's edge).
public struct PocketIonPageNote: View {
    private let text: String

    @Environment(\.pocketIonLargestText) private var largestText

    public init(_ text: String) {
        self.text = text
    }

    public var body: some View {
        Text(text)
            .pocketIonFont(
                .footnote,
                maxPointSize: PocketIonTypography.Style.footnote.largestPointSize(largestText, otherwise: 16)
            )
            .lineSpacing(PocketIonSpacing.s2)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// A computer's name as a plain fact: the status dot and the name, no pill.
/// `isMenu` adds the small arrow when a tap switches to another computer.
public struct PocketIonHostLabel: View {
    private let name: String
    private let slot: PocketIonAccentSlot
    private let isMenu: Bool
    private let maxPointSize: CGFloat?

    /// `maxPointSize`: nil where the row it stands in grows with the text.
    public init(_ name: String, slot: PocketIonAccentSlot = .emerald, isMenu: Bool = false, maxPointSize: CGFloat? = 16) {
        self.name = name
        self.slot = slot
        self.isMenu = isMenu
        self.maxPointSize = maxPointSize
    }

    public var body: some View {
        HStack(spacing: PocketIonSpacing.s6) {
            PocketIonStatusDot(slot: slot, diameter: 7)
            Text(name)
                .pocketIonFont(.footnote, maxPointSize: maxPointSize)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .truncationMode(.middle)
            if isMenu {
                Image(systemName: "chevron.down")
                    .font(.system(size: 10, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .accessibilityHidden(true)
            }
        }
    }
}
