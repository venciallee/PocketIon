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

/// On a page the text of a row grows with the text size up to 200 % (`STANDARD.md`, Large text).
enum PocketIonRowText {
    static let largest: CGFloat = 2
    static let title = PocketIonTypography.Style.callout.basePointSize * largest
    static let subtitle = PocketIonTypography.Style.footnote.basePointSize * largest
    static let caption = PocketIonTypography.Style.caption1.basePointSize * largest

    /// Lines of a text that has `lines` at the normal size. Larger text gets one more before it is cut.
    static func lines(_ lines: Int, at size: DynamicTypeSize) -> Int {
        size > .large ? max(lines, 2) : lines
    }
}

extension PocketIonWords {
    /// What a button says that shows a ring in place of its words, when it has no `workingLabel`. It keeps its name;
    /// this is its value.
    static func whileItWorks(_ title: String, _ language: AppLanguage) -> String {
        title == retry(language) ? retrying(language) : working(language)
    }
}

/// The title of a section grows with the text size up to here.
enum PocketIonSectionEyebrowSize {
    static let max = PocketIonTypography.Style.eyebrow.basePointSize * PocketIonRowText.largest
}

/// Section eyebrow label placed above grouped cards (`footnoteSemibold` `13pt`, secondary ink).
/// It starts and ends on the card's own edge (`16pt` from the screen, UE `v2-ds-pages`), never `4pt` inside it.
public struct PocketIonSectionEyebrow<Trailing: View>: View {
    public var title: String
    public var horizontalPadding: CGFloat
    private let trailing: Trailing

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.pocketIonLargestText) private var largestText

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
                .pocketIonFont(
                    .eyebrow,
                    maxPointSize: PocketIonTypography.Style.eyebrow
                        .largestPointSize(largestText, otherwise: PocketIonSectionEyebrowSize.max)
                )
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(dynamicTypeSize > .large ? 3 : 1)
                .fixedSize(horizontal: false, vertical: dynamicTypeSize > .large)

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
///
/// In a sheet a row that can be tapped is the label of a button with `.buttonStyle(.pocketIonRow)`. When it can't be
/// picked, disable that button: the row then draws itself so, and nobody can tap it. `isDisabled` is for a row without a
/// button.
public struct PocketIonListRow<Trailing: View>: View {
    @Environment(\.appLanguage) private var lang
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.pocketIonIsSheetRow) private var isSheetRow
    @Environment(\.isEnabled) private var isEnabled

    public var leading: PocketIonRowLeading?
    public var title: String
    /// The title as it is drawn, in more than one colour or weight. `title` stays what is read aloud.
    public var titleParts: AttributedString?
    public var titleColor: Color
    /// More than one for names that differ only at their end, or where large text must not be cut off.
    public var titleLines: Int
    /// Regular in a list to pick from: there only the picked one is semibold.
    public var titleWeight: Font.Weight
    public var subtitle: String?
    public var subtitleColor: Color
    public var subtitleIsMonospaced: Bool
    public var subtitleLineLimit: Int
    /// The dot of the state the second line starts with ("Needs review" is amber).
    public var subtitleDot: PocketIonAccentSlot?
    /// The words of that state, in its colour. `subtitle` is what comes after them.
    public var subtitleState: String?
    /// A second line in pieces, each with its own colour. Takes the place of `subtitle`.
    public var line: SheetRowLine?
    public var trailingValue: String?
    /// How the value is read aloud: "5 hours ago" for "5h".
    public var trailingValueSpoken: String?
    public var trailingValueStyle: PocketIonTypography.Style
    public var showsChevron: Bool
    /// The one that is picked: semibold, with a check at the right.
    public var isSelected: Bool
    /// Can't be picked, in a row without a button. The second line says why, so it stays readable.
    public var isDisabled: Bool
    public var minHeight: CGFloat?
    public var trailingInset: CGFloat
    private var timedTitle: TimedText?
    private var timedSubtitle: TimedText?
    private var stateColor: Color?
    private var isTrailingWide = false
    private var isWorking = false
    private let trailing: Trailing
    @State private var showsRing = false

    @Environment(\.pocketIonLargestText) private var largestText

    public init(
        leading: PocketIonRowLeading? = nil,
        title: String,
        titleParts: AttributedString? = nil,
        titleColor: Color = AntigravityTheme.inkReading,
        titleLines: Int = 1,
        titleWeight: Font.Weight = .semibold,
        subtitle: String? = nil,
        subtitleColor: Color = AntigravityTheme.inkSecondary,
        subtitleIsMonospaced: Bool = false,
        subtitleLineLimit: Int = 1,
        subtitleDot: PocketIonAccentSlot? = nil,
        subtitleState: String? = nil,
        line: SheetRowLine? = nil,
        trailingValue: String? = nil,
        trailingValueSpoken: String? = nil,
        trailingValueStyle: PocketIonTypography.Style = .subhead,
        showsChevron: Bool = false,
        isSelected: Bool = false,
        isDisabled: Bool = false,
        minHeight: CGFloat? = nil,
        trailingInset: CGFloat = PocketIonSpacing.pageRowTrailingInset,
        @ViewBuilder trailing: () -> Trailing
    ) {
        self.leading = leading
        self.title = title
        self.titleParts = titleParts
        self.titleColor = titleColor
        self.titleLines = titleLines
        self.titleWeight = titleWeight
        self.subtitle = subtitle
        self.subtitleColor = subtitleColor
        self.subtitleIsMonospaced = subtitleIsMonospaced
        self.subtitleLineLimit = subtitleLineLimit
        self.subtitleDot = subtitleDot
        self.subtitleState = subtitleState
        self.line = line
        self.trailingValue = trailingValue
        self.trailingValueSpoken = trailingValueSpoken
        self.trailingValueStyle = trailingValueStyle
        self.showsChevron = showsChevron
        self.isSelected = isSelected
        self.isDisabled = isDisabled
        self.minHeight = minHeight
        self.trailingInset = trailingInset
        self.trailing = trailing()
    }

    public var body: some View {
        if isSheetRow {
            row.pocketIonSheetRowLine(hasIcon: leading != nil)
        } else {
            row
        }
    }

    private var hasSubtitle: Bool {
        if line != nil { return true }
        if let timedSubtitle { return !timedSubtitle.isEmpty }
        return !(subtitle ?? "").isEmpty || !(subtitleState ?? "").isEmpty
    }

    private var cannotBePicked: Bool {
        isDisabled || (isSheetRow && !isEnabled)
    }

    /// Nothing is cut off at large text sizes: the lines wrap, and what stood at the right goes below.
    private var isStacked: Bool {
        dynamicTypeSize.isAccessibilitySize
    }

    private var isLargerText: Bool { dynamicTypeSize > .large }

    private var hasValue: Bool { trailingValue?.isEmpty == false }

    /// A row that opens something has only a label at the right, and that goes below. A switch stays where it is.
    private var isTrailingBelow: Bool {
        (showsChevron || isTrailingWide) && Trailing.self != EmptyView.self
    }

    /// A title that would be cut beside the value gets the whole width, and the value goes below.
    private var valueMayGoBelow: Bool {
        hasValue && (isLargerText || (isSheetRow && titleLines > 1))
    }

    /// Without anything at the right the text goes up to the row's own edge.
    private var hasTrailingGroup: Bool {
        Trailing.self != EmptyView.self || isSelected || showsChevron || (hasValue && !valueMayGoBelow)
    }

    private var resolvedMinHeight: CGFloat {
        if let minHeight { return minHeight }
        if isSheetRow { return hasSubtitle ? PocketIonSpec.Row.two : PocketIonSpec.Row.one }
        return hasSubtitle ? PocketIonSpacing.listRowHeightSubtitle : PocketIonSpacing.listRowHeightSingle
    }

    private var verticalPadding: CGFloat {
        if isSheetRow || isStacked { return PocketIonSpacing.s12 }
        guard hasSubtitle else { return PocketIonSpacing.s6 }
        return subtitleLineLimit > 1 ? PocketIonSpacing.s12 : PocketIonSpacing.s8
    }

    private var row: some View {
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

            if isStacked {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                    texts
                    if hasValue || isTrailingBelow {
                        HStack(spacing: PocketIonSpacing.s6) {
                            trailingValueText
                            if isTrailingBelow { trailing }
                        }
                    }
                }
                HStack(spacing: PocketIonSpacing.s6) {
                    if !isTrailingBelow { trailing }
                    accessories
                }
                .padding(.leading, PocketIonSpacing.rowTextToTrailingGap)
            } else {
                if valueMayGoBelow {
                    PocketIonRowValueLayout {
                        texts
                        trailingValueText
                        // Only measured: whether the whole title fits beside the value.
                        texts(titleLimit: nil).hidden()
                    }
                } else {
                    texts
                }
                if hasTrailingGroup {
                    HStack(spacing: showsChevron ? PocketIonSpacing.s12 : PocketIonSpacing.s6) {
                        if !valueMayGoBelow { trailingValueText }
                        trailing
                        accessories
                    }
                    .padding(.leading, PocketIonSpacing.rowTextToTrailingGap)
                }
            }
        }
        .padding(.leading, PocketIonSpacing.rowLeadingInset)
        .padding(.trailing, trailingInset)
        .padding(.vertical, verticalPadding)
        .frame(minHeight: resolvedMinHeight)
        .contentShape(Rectangle())
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .modifier(PocketIonRowNotAvailable(isDisabled: cannotBePicked, says: PocketIonWords.notAvailable(lang)))
    }

    private var texts: some View {
        texts(titleLimit: isStacked ? nil : PocketIonRowText.lines(titleLines, at: dynamicTypeSize))
    }

    private var secondLineLimit: Int? {
        isStacked ? nil : PocketIonRowText.lines(subtitleLineLimit, at: dynamicTypeSize)
    }

    private func texts(titleLimit: Int?) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
            let titleStyle: PocketIonTypography.Style = isSelected || titleWeight != .regular ? .calloutSemibold : .callout
            Group {
                if let timedTitle {
                    timedTitle
                } else {
                    text(title, drawn: cannotBePicked ? titleParts?.withoutColors : titleParts)
                }
            }
            .pocketIonFont(
                titleStyle,
                maxPointSize: isSheetRow ? nil : titleStyle.largestPointSize(largestText, otherwise: PocketIonRowText.title)
            )
            .foregroundStyle(cannotBePicked ? AntigravityTheme.inkMuted : titleColor)
            .lineLimit(titleLimit)
            .multilineTextAlignment(.leading)
            .truncationMode(.tail)

            if let line {
                PocketIonRowLineText(line: line)
                    .lineLimit(secondLineLimit)
                    .multilineTextAlignment(.leading)
            } else if hasSubtitle {
                HStack(alignment: .firstTextBaseline, spacing: PocketIonSpacing.s6) {
                    if let subtitleDot {
                        PocketIonStatusDot(slot: subtitleDot, diameter: PocketIonSpec.Row.dot)
                            .alignmentGuide(.firstTextBaseline) { $0[.bottom] + PocketIonRowDot.aboveBaseline }
                    }
                    let subtitleStyle: PocketIonTypography.Style = subtitleIsMonospaced ? .monoSmall : .footnote
                    Group {
                        if let timedSubtitle { timedSubtitle } else { secondLine }
                    }
                    .pocketIonFont(
                        subtitleStyle,
                        maxPointSize: isSheetRow ? nil : subtitleStyle.largestPointSize(largestText, otherwise: PocketIonRowText.subtitle)
                    )
                    .foregroundStyle(subtitleColor)
                    .lineSpacing(PocketIonSpacing.s2)
                    .lineLimit(secondLineLimit)
                    .multilineTextAlignment(.leading)
                    .truncationMode(.tail)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// One text, so that it is cut off at its end or wraps as a whole.
    private var secondLine: Text {
        guard let subtitleState, !subtitleState.isEmpty else { return Text(subtitle ?? "") }
        let state = Text(subtitleState).foregroundStyle(stateColor ?? subtitleDot?.textColor ?? subtitleColor)
        guard let subtitle, !subtitle.isEmpty else { return state }
        return Text("\(state) · \(subtitle)")
    }

    @ViewBuilder
    private func text(_ text: String, drawn parts: AttributedString?) -> some View {
        if let parts {
            Text(parts).accessibilityLabel(text)
        } else {
            Text(text)
        }
    }

    @ViewBuilder
    private var trailingValueText: some View {
        if let trailingValue, hasValue {
            Text(trailingValue)
                .pocketIonFont(
                    valueStyle,
                    maxPointSize: isSheetRow
                        ? nil
                        : valueStyle.largestPointSize(largestText, otherwise: valueStyle.basePointSize * PocketIonRowText.largest)
                )
                .monospacedDigit()
                .foregroundStyle(cannotBePicked ? AntigravityTheme.inkMuted : AntigravityTheme.inkSecondary)
                .lineLimit(isStacked ? nil : 1)
                .accessibilityLabel(trailingValueSpoken ?? trailingValue)
        }
    }

    /// In a sheet a time is smaller than a value. It is the one that is read aloud in other words.
    private var valueStyle: PocketIonTypography.Style {
        isSheetRow && trailingValueStyle == .subhead && trailingValueSpoken != nil ? .footnote : trailingValueStyle
    }

    @ViewBuilder
    private var accessories: some View {
        if isSelected {
            PocketIonWorkingLabel(showsRing: showsRing, tint: AntigravityTheme.inkReading) {
                Image(systemName: "checkmark")
                    .font(.system(size: PocketIonMetrics.IconSize.row, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
            }
            .pocketIonWorking(isWorking, showsRing: $showsRing)
            .accessibilityHidden(true)
        }

        if showsChevron {
            Image(systemName: "chevron.right")
                .font(.system(size: PocketIonMetrics.IconSize.inline - 2, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkMuted)
                .flipsForRightToLeftLayoutDirection(true)
                .accessibilityHidden(true)
        }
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

public extension PocketIonListRow {
    /// A title with a time in it, which counts on with the page.
    func title(_ text: TimedText) -> Self {
        var row = self
        row.timedTitle = text
        return row
    }

    /// The same for the subtitle.
    func subtitle(_ text: TimedText) -> Self {
        var row = self
        row.timedSubtitle = text
        return row
    }

    /// For a button at the right with words of its own: at large text sizes it goes below, so that it doesn't break the title.
    func trailingBelowLargeText(_ isWide: Bool) -> Self {
        var row = self
        row.isTrailingWide = isWide
        return row
    }

    /// The choice is on its way: the ring takes the place of the check.
    func working(_ isWorking: Bool) -> Self {
        var row = self
        row.isWorking = isWorking
        return row
    }

    /// The state the second line starts with, in its colour and without a dot. `nil` when it isn't known.
    func state(_ text: String?, color: Color) -> Self {
        var row = self
        row.subtitleState = text
        row.stateColor = color
        return row
    }
}

public extension ButtonStyle where Self == AntigravityTactileButtonStyle {
    /// A row or a box: it stays where it is under a finger. Unlike `.plain` it doesn't fade when it is disabled, so that
    /// the line that says why stays readable.
    static var pocketIonRow: AntigravityTactileButtonStyle {
        .init(.row)
    }
}

/// A second line in pieces with " · " between them. It is one text, so it is cut off at its end or wraps as a whole.
public struct PocketIonRowLineText: View {
    private static let quiet = PocketIonTypography.Style.footnote
    private static let command = PocketIonTypography.Style.monoSmall

    private let line: SheetRowLine

    @ScaledMetric private var quietSize: CGFloat
    @ScaledMetric private var commandSize: CGFloat

    public init(line: SheetRowLine) {
        self.line = line
        self._quietSize = ScaledMetric(
            wrappedValue: Self.quiet.basePointSize,
            relativeTo: Self.quiet.relativeTextStyle
        )
        self._commandSize = ScaledMetric(
            wrappedValue: Self.command.basePointSize,
            relativeTo: Self.command.relativeTextStyle
        )
    }

    public var body: some View {
        Text(pieces)
            .lineSpacing(PocketIonSpacing.s2)
            .truncationMode(.tail)
    }

    private var pieces: AttributedString {
        var all = AttributedString()
        for (index, part) in line.parts.enumerated() {
            if index > 0 { all += piece(SheetRowLine.separator, .quiet) }
            all += piece(part.text, part.tone)
        }
        return all
    }

    private func piece(_ text: String, _ tone: SheetRowLine.Tone) -> AttributedString {
        var piece = AttributedString(text)
        piece.font = tone == .command
            ? Self.command.font(scaledSize: commandSize)
            : Self.quiet.font(scaledSize: quietSize)
        piece.foregroundColor = switch tone {
        case .quiet, .command: AntigravityTheme.inkSecondary
        case .needsYou: PocketIonAccentSlot.amber.textColor
        case .failed: PocketIonAccentSlot.coral.textColor
        }
        return piece
    }
}

/// The dot before a second line stands on the middle of the small letters.
private enum PocketIonRowDot {
    static let aboveBaseline: CGFloat = 1
}

/// A row that can't be picked doesn't take the tap, and VoiceOver says so.
private struct PocketIonRowNotAvailable: ViewModifier {
    let isDisabled: Bool
    let says: String

    func body(content: Content) -> some View {
        if isDisabled {
            content
                .accessibilityElement(children: .combine)
                .accessibilityValue(says)
                .allowsHitTesting(false)
                .disabled(true)
        } else {
            content
        }
    }
}

public extension PocketIonListRow where Trailing == EmptyView {
    init(
        leading: PocketIonRowLeading? = nil,
        title: String,
        titleParts: AttributedString? = nil,
        titleColor: Color = AntigravityTheme.inkReading,
        titleLines: Int = 1,
        titleWeight: Font.Weight = .semibold,
        subtitle: String? = nil,
        subtitleColor: Color = AntigravityTheme.inkSecondary,
        subtitleIsMonospaced: Bool = false,
        subtitleLineLimit: Int = 1,
        subtitleDot: PocketIonAccentSlot? = nil,
        subtitleState: String? = nil,
        line: SheetRowLine? = nil,
        trailingValue: String? = nil,
        trailingValueSpoken: String? = nil,
        trailingValueStyle: PocketIonTypography.Style = .subhead,
        showsChevron: Bool = false,
        isSelected: Bool = false,
        isDisabled: Bool = false,
        minHeight: CGFloat? = nil,
        trailingInset: CGFloat = PocketIonSpacing.pageRowTrailingInset
    ) {
        self.init(
            leading: leading,
            title: title,
            titleParts: titleParts,
            titleColor: titleColor,
            titleLines: titleLines,
            titleWeight: titleWeight,
            subtitle: subtitle,
            subtitleColor: subtitleColor,
            subtitleIsMonospaced: subtitleIsMonospaced,
            subtitleLineLimit: subtitleLineLimit,
            subtitleDot: subtitleDot,
            subtitleState: subtitleState,
            line: line,
            trailingValue: trailingValue,
            trailingValueSpoken: trailingValueSpoken,
            trailingValueStyle: trailingValueStyle,
            showsChevron: showsChevron,
            isSelected: isSelected,
            isDisabled: isDisabled,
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
    /// Only its words, without a shape: what stands beside a button or at the end of a row (`Edit`, `Check status`).
    case quiet
    /// The same in coral (`Delete` beside `Retry`).
    case quietDestructive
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
/// Automatically applies Stage 1 tokens, tactile press spring and accessible touch target.
/// While it works (`isLoading`) a ring takes the place of its words and it keeps its size; `workingLabel` is read aloud.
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
    /// The room on both sides of the words, when it isn't the one of `size`.
    public var horizontalPadding: CGFloat?
    public var isLoading: Bool
    public var workingLabel: String?
    public var accessibilityIdentifier: String?
    public var action: () -> Void

    @State private var showsRing = false

    public init(
        _ title: String,
        systemImage: String? = nil,
        leadingSlotColor: Color? = nil,
        role: PocketIonButtonRole = .prominent,
        size: PocketIonButtonSize = .regular,
        isFullWidth: Bool = false,
        horizontalPadding: CGFloat? = nil,
        isLoading: Bool = false,
        workingLabel: String? = nil,
        accessibilityIdentifier: String? = nil,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.systemImage = systemImage
        self.leadingSlotColor = leadingSlotColor
        self.role = role
        self.size = size
        self.isFullWidth = isFullWidth
        self.horizontalPadding = horizontalPadding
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
                HStack(spacing: PocketIonSpacing.s8) {
                    if let systemImage {
                        Image(systemName: systemImage)
                            .font(.system(size: size == .compact ? PocketIonMetrics.IconSize.inline : PocketIonMetrics.IconSize.badge, weight: .semibold))
                            .foregroundStyle(leadingSlotColor ?? foregroundColor)
                    }

                    Text(title)
                        .pocketIonFont(size.typographyStyle, maxPointSize: size == .compact ? 17 : 20)
                        .foregroundStyle(foregroundColor)
                        .pocketIonButtonTitleLines()
                }
            }
            .padding(.horizontal, horizontalPadding ?? size.horizontalPadding)
            .padding(.vertical, dynamicTypeSize.isAccessibilitySize ? PocketIonSpacing.s8 : 0)
            .frame(maxWidth: isFullWidth ? .infinity : nil)
            .frame(minHeight: size.height)
            .background { buttonBackground }
            .contentShape(touchShape)
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .pocketIonWorking(isLoading, showsRing: $showsRing, saying: workingLabel ?? PocketIonWords.whileItWorks(title, lang), touchShape: touchShape)
        // The title is transparent under the ring, and VoiceOver leaves out what is transparent.
        .accessibilityLabel(title)
        .pocketIonDisabledLook(isWorking: isLoading || showsRing)
        .modifier(OptionalAccessibilityIdentifierModifier(identifier: accessibilityIdentifier))
    }

    private var touchShape: some Shape {
        Capsule().pocketIonTouchTarget(height: size.height)
    }

    private var foregroundColor: Color {
        switch role {
        case .prominent:
            return AntigravityTheme.monochromeCTAForeground
        case .secondary, .glass, .quiet:
            return AntigravityTheme.inkReading
        case .destructive, .quietDestructive:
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

        case .quiet, .quietDestructive:
            EmptyView()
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
        .padding(.horizontal, PocketIonSpacing.s8)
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
            if !isSelected { AntigravityHaptics.changed() }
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
        .buttonStyle(AntigravityTactileButtonStyle())
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .modifier(OptionalAccessibilityIdentifierModifier(identifier: accessibilityIdentifier))
    }
}

/// The quiet chip of a file in the share sheet, the same as in the composer: no border, only its icon has a colour.
public struct PocketIonAttachmentChip: View {
    public var label: String
    public var filePath: String

    public init(label: String, filePath: String) {
        self.label = label
        self.filePath = filePath
    }

    public var body: some View {
        HStack(spacing: PocketIonMetrics.AttachmentChip.contentGap) {
            AntigravityFileIconView(path: filePath, size: PocketIonMetrics.AttachmentChip.glyph)
            Text(label)
                .pocketIonFont(.subhead)
                .fontWeight(.medium)
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(1)
                .truncationMode(.middle)
        }
        .padding(.horizontal, PocketIonMetrics.AttachmentChip.sidePadding)
        .frame(minHeight: PocketIonMetrics.AttachmentChip.height)
        .pocketIonGlassNestedSurface(.composerNestedChip, in: Capsule())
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
            action()
        } label: {
            HStack(spacing: PocketIonSpacing.s4) {
                Text(title)
                    .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                Image(systemName: isExpanded ? "chevron.up" : "chevron.down")
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .bold))
            }
            .foregroundStyle(AntigravityTheme.inkReading)
            .padding(.horizontal, PocketIonSpacing.s12)
            .frame(height: 28)
            .background(Capsule().fill(AntigravityTheme.surfaceWell))
            .overlay(Capsule().strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1))
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .accessibilityLabel(title)
        .accessibilityValue(isExpanded ? "Expanded" : "Collapsed")
    }
}

// MARK: - 6. State Cards (Board 109)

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
    public var actionIdentifier: String?
    public var onAction: (() -> Void)?

    public init(
        systemImage: String? = nil,
        slot: PocketIonAccentSlot = .neutral,
        title: String,
        message: String? = nil,
        actionTitle: String? = nil,
        place: PocketIonStateCardPlace = .page,
        isWorking: Bool = false,
        actionIdentifier: String? = "btn-state-action",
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
                .padding(.horizontal, PocketIonPopupSpec.edge)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        // An identifier set on the card stays on the card and doesn't take the place of the button's.
        .accessibilityElement(children: .contain)
        // Said when it comes, and again when a Retry ends with the same words.
        .task(id: Said(text: spokenText, isWorking: isWorking)) {
            if !isWorking { AccessibilityNotification.Announcement(spokenText).post() }
        }
    }

    private struct Said: Equatable {
        let text: String
        let isWorking: Bool
    }

    private var spokenText: String {
        [title, message ?? ""].filter { !$0.isEmpty }.joined(separator: ". ")
    }

    private var words: some View {
        VStack(spacing: PocketIonSpacing.s16) {
            VStack(spacing: place == .sheet ? PocketIonSpacing.s2 : PocketIonSpacing.s8) {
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

            if let actionTitle, let onAction { button(actionTitle, onAction) }
        }
        .frame(maxWidth: .infinity)
    }

    @ViewBuilder
    private func button(_ title: String, _ action: @escaping () -> Void) -> some View {
        switch place {
        case .page:
            PocketIonCapsuleButton(
                title,
                role: .secondary,
                isLoading: isWorking,
                accessibilityIdentifier: actionIdentifier,
                action: action
            )
        case .sheet:
            PocketIonSheetInkButton(
                title: title,
                size: .bar,
                isLoading: isWorking,
                identifier: actionIdentifier,
                action: action
            )
        }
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
