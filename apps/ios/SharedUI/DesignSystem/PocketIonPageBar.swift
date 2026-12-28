import SwiftUI
import AntigravityData

/// The one bar of every page (`STANDARD.md`, "Top bar"): a 44 round button, the title in 28 bold, one or two
/// 44 round buttons. `16` from both edges and `12` between. Two buttons at the right stand in an `HStack` with
/// `PocketIonSpec.Distance.inline` between them.
///
/// Mount it with `.safeAreaInset(edge: .top, spacing: 0)` and give the first thing on the page
/// `.padding(.top, TopBarPolicy.contentTop())`.
///
/// `titleContent` takes the place of the title: the two lines of a conversation, or the computer's capsule on Home.
/// With very large text the title goes under the buttons; `titleStaysInBar` is for a control, which doesn't.
///
/// On a wide layout the vertical system bar already carries Back and the page's actions, so only the title stays.
/// A page without such a system bar passes `keepsButtonsBesideSystemBar`.
public struct PocketIonPageBar<Leading: View, Trailing: View, TitleContent: View>: View {
    @Environment(\.antigravityDuoLayoutProfile) private var duoLayout
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    private let title: String
    private let subtitle: String?
    private let titleAccessibilityIdentifier: String
    private let titleTruncationMode: Text.TruncationMode
    private let titleStaysInBar: Bool
    private let keepsButtonsBesideSystemBar: Bool
    private let backdropFadeHeight: CGFloat
    private let leading: Leading
    private let trailing: Trailing
    private let titleContent: TitleContent

    /// A bar whose title is a view of the page's own.
    public init(
        titleStaysInBar: Bool = false,
        keepsButtonsBesideSystemBar: Bool = false,
        backdropFadeHeight: CGFloat = PocketIonSpacing.s6,
        @ViewBuilder titleContent: () -> TitleContent,
        @ViewBuilder leading: () -> Leading,
        @ViewBuilder trailing: () -> Trailing = { EmptyView() }
    ) {
        self.title = ""
        self.subtitle = nil
        self.titleAccessibilityIdentifier = PocketIonPageTitle.defaultAccessibilityIdentifier
        self.titleTruncationMode = .tail
        self.titleStaysInBar = titleStaysInBar
        self.keepsButtonsBesideSystemBar = keepsButtonsBesideSystemBar
        self.backdropFadeHeight = backdropFadeHeight
        self.titleContent = titleContent()
        self.leading = leading()
        self.trailing = trailing()
    }

    private var hasTitleContent: Bool { TitleContent.self != EmptyView.self }

    private var shownSubtitle: String? {
        subtitle.flatMap { $0.isEmpty ? nil : $0 }
    }

    private var hasTitle: Bool {
        hasTitleContent || !title.isEmpty || shownSubtitle != nil
    }

    private var hasButtons: Bool {
        (keepsButtonsBesideSystemBar || !duoLayout.usesVerticalSystemBar)
            && !(Leading.self == EmptyView.self && Trailing.self == EmptyView.self)
    }

    private var titlePlace: TopBarPolicy.TitlePlace {
        titleStaysInBar ? .inBar : TopBarPolicy.titlePlace(isAccessibilitySize: dynamicTypeSize.isAccessibilitySize)
    }

    public var body: some View {
        if hasTitle || hasButtons {
            VStack(alignment: .leading, spacing: PocketIonSpec.Distance.inline) {
                if hasButtons || titlePlace == .inBar {
                    buttonRow
                }
                if hasTitle, titlePlace == .underBar {
                    titleBlock
                }
            }
            .padding(.horizontal, PocketIonSpec.Distance.edge)
            .padding(.vertical, (PocketIonSpec.Bar.height - PocketIonSpec.Button.bar) / 2)
            .antigravityTopChromeBackdrop(fadeHeight: backdropFadeHeight)
            // No identifier here: it would replace those of the buttons.
            .accessibilityElement(children: .contain)
        }
    }

    /// The buttons keep their place in the tree wherever the title is, so an open menu stays open.
    private var buttonRow: some View {
        AntigravityGlassEffectGroup(spacing: PocketIonSpec.Distance.inline) {
            HStack(spacing: PocketIonSpec.Bar.gap) {
                if hasButtons {
                    leading
                        .fixedSize()
                        .layoutPriority(1)
                        .accessibilitySortPriority(3)
                }

                if hasTitle, titlePlace == .inBar {
                    titleBlock
                } else {
                    Spacer(minLength: 0)
                }

                if hasButtons {
                    trailing
                        .fixedSize()
                        .layoutPriority(1)
                        .accessibilitySortPriority(1)
                }
            }
            // One height for every bar: a title with a second line reaches into the room above and below.
            .frame(height: PocketIonSpec.Button.bar)
        }
    }

    private var titleBlock: some View {
        Group {
            if hasTitleContent {
                titleContent
            } else {
                VStack(alignment: .leading, spacing: PocketIonSpec.Distance.lines) {
                    if !title.isEmpty {
                        PocketIonPageTitle(
                            title,
                            accessibilityIdentifier: titleAccessibilityIdentifier,
                            place: titlePlace,
                            truncationMode: titleTruncationMode
                        )
                    }
                    if let shownSubtitle {
                        PocketIonPageSubtitle(shownSubtitle, place: titlePlace, truncationMode: titleTruncationMode)
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilitySortPriority(2)
    }
}

public extension PocketIonPageBar where TitleContent == EmptyView {
    /// The usual bar. An empty title leaves the buttons where they are and shows nothing between them.
    /// `titleTruncationMode` is `.middle` for a file's name, whose end says what it is.
    init(
        title: String,
        subtitle: String? = nil,
        titleAccessibilityIdentifier: String = PocketIonPageTitle.defaultAccessibilityIdentifier,
        titleTruncationMode: Text.TruncationMode = .tail,
        keepsButtonsBesideSystemBar: Bool = false,
        backdropFadeHeight: CGFloat = PocketIonSpacing.s6,
        @ViewBuilder leading: () -> Leading,
        @ViewBuilder trailing: () -> Trailing = { EmptyView() }
    ) {
        self.title = title
        self.subtitle = subtitle
        self.titleAccessibilityIdentifier = titleAccessibilityIdentifier
        self.titleTruncationMode = titleTruncationMode
        self.titleStaysInBar = false
        self.keepsButtonsBesideSystemBar = keepsButtonsBesideSystemBar
        self.backdropFadeHeight = backdropFadeHeight
        self.titleContent = EmptyView()
        self.leading = leading()
        self.trailing = trailing()
    }
}

/// The page title, 28 bold. In the bar it is one line that gets smaller before it is cut, under it up to three.
public struct PocketIonPageTitle: View {
    public static let defaultAccessibilityIdentifier = "page-bar-title"

    private let title: String
    private let accessibilityIdentifier: String
    private let place: TopBarPolicy.TitlePlace
    private let truncationMode: Text.TruncationMode

    public init(
        _ title: String,
        accessibilityIdentifier: String = Self.defaultAccessibilityIdentifier,
        place: TopBarPolicy.TitlePlace = .inBar,
        truncationMode: Text.TruncationMode = .tail
    ) {
        self.title = title
        self.accessibilityIdentifier = accessibilityIdentifier
        self.place = place
        self.truncationMode = truncationMode
    }

    public var body: some View {
        Text(title)
            .pocketIonFont(.title1, maxPointSize: place == .inBar ? 30 : nil)
            .foregroundStyle(AntigravityTheme.inkReading)
            .lineLimit(place == .inBar ? 1 : Int(PocketIonSpec.Bar.titleLines))
            .truncationMode(truncationMode)
            .minimumScaleFactor(TopBarPolicy.leastTitleScale)
            .fixedSize(horizontal: false, vertical: place == .underBar)
            .accessibilityAddTraits(.isHeader)
            .accessibilityIdentifier(accessibilityIdentifier)
    }
}

/// The line under the title: a plan's conversation, a text's size. It is cut, it doesn't get smaller.
private struct PocketIonPageSubtitle: View {
    private let text: String
    private let place: TopBarPolicy.TitlePlace
    private let truncationMode: Text.TruncationMode

    init(_ text: String, place: TopBarPolicy.TitlePlace, truncationMode: Text.TruncationMode) {
        self.text = text
        self.place = place
        self.truncationMode = truncationMode
    }

    var body: some View {
        Text(text)
            // Under the bar it has the whole width: 17 there cuts no more than 12 between the buttons.
            .pocketIonFont(.caption1, maxPointSize: place == .inBar ? 15 : 17)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .lineLimit(place == .inBar ? 1 : Int(PocketIonSpec.Bar.subtitleLines))
            .truncationMode(truncationMode)
            .accessibilityIdentifier("page-bar-subtitle")
    }
}

/// The first of the two lines that take the title's place in a conversation: its name, 16 semibold. It is cut, it
/// doesn't get smaller, because most names are too long and it would always be small.
public struct PocketIonPageBarName: View {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    private let name: String
    private let accessibilityIdentifier: String

    public init(_ name: String, accessibilityIdentifier: String = PocketIonPageTitle.defaultAccessibilityIdentifier) {
        self.name = name
        self.accessibilityIdentifier = accessibilityIdentifier
    }

    public var body: some View {
        let isUnderBar = TopBarPolicy.titlePlace(isAccessibilitySize: dynamicTypeSize.isAccessibilitySize) == .underBar
        Text(name)
            .pocketIonFont(.calloutSemibold, maxPointSize: isUnderBar ? nil : 19)
            .foregroundStyle(AntigravityTheme.inkReading)
            .lineLimit(isUnderBar ? Int(PocketIonSpec.Bar.nameLines) : 1)
            .truncationMode(.tail)
            .fixedSize(horizontal: false, vertical: isUnderBar)
            .accessibilityAddTraits(.isHeader)
            .accessibilityIdentifier(accessibilityIdentifier)
    }
}

private struct PocketIonPageBarDetailFont: ViewModifier {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    func body(content: Content) -> some View {
        // Under the buttons the line has the whole width, so it may grow further.
        content.pocketIonFont(.caption1, maxPointSize: dynamicTypeSize.isAccessibilitySize ? 17 : 14)
    }
}

public extension View {
    /// The second of the two lines in a conversation's bar, 12.
    func pocketIonPageBarDetailFont() -> some View {
        modifier(PocketIonPageBarDetailFont())
    }
}

/// The face of a button in the bar that isn't a plain `Button`: a `Menu` or a `ShareLink`. It looks like
/// `AntigravityGlassIconButton`.
public struct PocketIonPageBarButtonFace: View {
    private let systemImage: String
    private let tint: Color

    public init(systemImage: String, tint: Color = AntigravityTheme.inkReading) {
        self.systemImage = systemImage
        self.tint = tint
    }

    public var body: some View {
        Image(systemName: systemImage)
            .font(.system(size: PocketIonMetrics.GlassControl.iconGlyphSize, weight: .semibold))
            .foregroundStyle(tint)
            .frame(
                width: PocketIonMetrics.GlassControl.iconButtonSize,
                height: PocketIonMetrics.GlassControl.iconButtonSize
            )
            .antigravityLiquidGlass(in: Circle(), isInteractive: true)
            .contentShape(Circle())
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
                maxPointSize: PocketIonTypography.Style.footnote.largestPointSize(largestText, otherwise: PocketIonRowText.subtitle)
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
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .accessibilityHidden(true)
            }
        }
    }
}
