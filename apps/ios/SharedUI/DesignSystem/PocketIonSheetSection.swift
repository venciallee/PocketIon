import AntigravityData
import SwiftUI

/// A title and one box with rows. The box is as wide as the sheet allows, the rows draw the lines between them.
///
///     PocketIonSheetSection("ledger-svc") { rows } trailing: { Text("214") }
///
/// Without a title it is only the box. Every row in it is a `PocketIonListRow`; anything else takes
/// `.pocketIonSheetRow()`, so that it gets its height and its line.
///
/// With `isOpen` the whole line of the title opens and closes the box:
///
///     PocketIonSheetSection("Finished · 5", isOpen: $showsFinished, toggleIdentifier: "…") { rows }
public struct PocketIonSheetSection<Rows: View, Trailing: View>: View {
    private let title: String?
    private let isLazy: Bool
    private let rows: Rows
    private let trailing: Trailing
    private var isOpen: Binding<Bool>?
    private var toggleIdentifier: String?

    public init(
        _ title: String? = nil,
        isLazy: Bool = true,
        @ViewBuilder rows: () -> Rows,
        @ViewBuilder trailing: () -> Trailing
    ) {
        self.title = title
        self.isLazy = isLazy
        self.rows = rows()
        self.trailing = trailing()
    }

    public var body: some View {
        PocketIonSheetBoxes(title, isOpen: isOpen, toggleIdentifier: toggleIdentifier) {
            PocketIonGroupedCard(cornerRadius: PocketIonRadii.groupInSheet) {
                Group {
                    if isLazy {
                        LazyVStack(alignment: .leading, spacing: 0) { rows }
                    } else {
                        VStack(alignment: .leading, spacing: 0) { rows }
                    }
                }
                .environment(\.pocketIonIsSheetRow, true)
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("sheet-section-box")
        } trailing: {
            trailing
        }
    }
}

public extension PocketIonSheetSection where Trailing == EmptyView {
    init(_ title: String? = nil, isLazy: Bool = true, @ViewBuilder rows: () -> Rows) {
        self.init(title, isLazy: isLazy, rows: rows, trailing: { EmptyView() })
    }

    init(_ title: String, isOpen: Binding<Bool>, toggleIdentifier: String, isLazy: Bool = true, @ViewBuilder rows: () -> Rows) {
        self.init(title, isLazy: isLazy, rows: rows, trailing: { EmptyView() })
        self.isOpen = isOpen
        self.toggleIdentifier = toggleIdentifier
    }
}

/// Several boxes under one title. `PocketIonSheetSection` is the usual case with one box.
public struct PocketIonSheetBoxes<Boxes: View, Trailing: View>: View {
    private let title: String?
    private let isOpen: Binding<Bool>?
    private let toggleIdentifier: String?
    private let boxes: Boxes
    private let trailing: Trailing

    public init(
        _ title: String? = nil,
        @ViewBuilder boxes: () -> Boxes,
        @ViewBuilder trailing: () -> Trailing
    ) {
        self.init(title, isOpen: nil, toggleIdentifier: nil, boxes: boxes, trailing: trailing)
    }

    /// With `isOpen` the title opens and closes what is under it, and its arrow stands where `trailing` would.
    fileprivate init(
        _ title: String?,
        isOpen: Binding<Bool>?,
        toggleIdentifier: String?,
        @ViewBuilder boxes: () -> Boxes,
        @ViewBuilder trailing: () -> Trailing
    ) {
        self.title = title
        self.isOpen = isOpen
        self.toggleIdentifier = toggleIdentifier
        self.boxes = boxes()
        self.trailing = trailing()
    }

    /// One line of the title, also when it is empty at the right.
    private static var titleMinHeight: CGFloat { PocketIonTypography.Style.eyebrow.lineHeight }

    public var body: some View {
        VStack(alignment: .leading, spacing: PocketIonPopupSpec.underTitle) {
            if let title, !title.isEmpty {
                if let isOpen {
                    PocketIonSheetSectionToggle(title: title, isOpen: isOpen, identifier: toggleIdentifier, minHeight: Self.titleMinHeight)
                } else {
                    PocketIonSectionEyebrow(title) { trailing }
                        .frame(minHeight: Self.titleMinHeight)
                        .accessibilityAddTraits(.isHeader)
                }
            }

            if isOpen?.wrappedValue ?? true {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s12) { boxes }
                    .transition(.opacity)
            }
        }
    }
}

public extension PocketIonSheetBoxes where Trailing == EmptyView {
    init(_ title: String? = nil, @ViewBuilder boxes: () -> Boxes) {
        self.init(title, boxes: boxes, trailing: { EmptyView() })
    }
}

/// The title of a section that opens and closes. The whole line can be tapped.
private struct PocketIonSheetSectionToggle: View {
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.layoutDirection) private var layoutDirection

    let title: String
    @Binding var isOpen: Bool
    let identifier: String?
    let minHeight: CGFloat

    private static let chevron: CGFloat = 14

    /// The line is lower than a finger needs. This much more above and below takes the tap, and nothing moves for it.
    private var touchMargin: CGFloat {
        max(0, (PocketIonMetrics.minTouchTargetPt - minHeight) / 2)
    }

    /// Closed, the chevron points the way the text runs.
    private var closedTurn: Double {
        layoutDirection == .rightToLeft ? 90 : -90
    }

    var body: some View {
        Button {
            withAnimation(
                reduceMotion ? .easeOut(duration: PocketIonPopupSpec.contentFade) : AntigravityMotion.disclosure()
            ) {
                isOpen.toggle()
            }
        } label: {
            PocketIonSectionEyebrow(title) {
                Image(systemName: "chevron.down")
                    .font(.system(size: Self.chevron, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .rotationEffect(.degrees(isOpen ? 0 : closedTurn))
                    .transaction { if reduceMotion { $0.animation = nil } }
            }
            .frame(minHeight: minHeight)
            .padding(.vertical, touchMargin)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .padding(.vertical, -touchMargin)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(title)
        .accessibilityValue(isOpen ? lang.t("Expanded", "已展开") : lang.t("Collapsed", "已收起"))
        .accessibilityAddTraits([.isButton, .isHeader])
        .accessibilityAction { isOpen.toggle() }
        .modifier(OptionalAccessibilityIdentifierModifier(identifier: identifier))
    }
}

extension EnvironmentValues {
    /// Set by `PocketIonSheetSection` and by the grey rows. A row in a sheet follows `v2-ds-standard` and `v2-ds-sheets`
    /// to the point; rows on pages keep their own numbers until their page is done.
    @Entry var pocketIonIsSheetRow: Bool = false
}

public extension View {
    /// For a row in a `PocketIonSheetSection` that isn't a `PocketIonListRow`: its margins, its least height, and the
    /// line above it.
    func pocketIonSheetRow(lines: Int = 2, hasIcon: Bool = true, hasLine: Bool = true) -> some View {
        padding(.horizontal, PocketIonSpec.Distance.inset)
            .padding(.vertical, PocketIonSpacing.s10)
            .frame(maxWidth: .infinity, minHeight: lines > 1 ? PocketIonSpec.Row.two : PocketIonSpec.Row.one)
            .contentShape(Rectangle())
            .pocketIonSheetRowLine(hasIcon: hasIcon, isHidden: !hasLine)
    }

    /// For the rows of a list that a search narrows: they fade, and the ones that stay jump to their place. Rows that
    /// travel under the fingers of someone who types are hard to follow, so this doesn't wait for Reduce Motion.
    func pocketIonSheetRowFades() -> some View {
        transition(.opacity.animation(.easeOut(duration: PocketIonPopupSpec.contentFade)))
    }

    /// The line sits on top of the row above. The one of the first row is outside the box, which cuts it off, so there is
    /// no first or last row to know about, and a long list can stay lazy.
    internal func pocketIonSheetRowLine(hasIcon: Bool, isHidden: Bool = false) -> some View {
        modifier(PocketIonSheetRowLine(hasIcon: hasIcon, isHidden: isHidden))
    }
}

private struct PocketIonSheetRowLine: ViewModifier {
    @Environment(\.displayScale) private var displayScale
    let hasIcon: Bool
    let isHidden: Bool

    func body(content: Content) -> some View {
        content.overlay(alignment: .top) {
            PocketIonInsetDivider(
                leadingInset: hasIcon ? PocketIonSpacing.rowDividerInset : PocketIonSpacing.rowLeadingInset,
                isHidden: isHidden
            )
            .offset(y: -1 / max(displayScale, 2))
        }
    }
}

// MARK: - Grey rows

/// What a sheet's rows look like before they are there, so that nothing jumps when they come.
public struct PocketIonSheetSkeleton: View {
    @Environment(\.appLanguage) private var lang

    /// What is loading, for VoiceOver: "artifacts" · "产物".
    private let what: String
    private let tabs: Bool
    private let titleText: String?
    private let sectionTitle: Bool
    private let showsIcon: Bool
    private let showsSecondLine: Bool

    /// - Parameter titleText: a title that is known before the rows are. `sectionTitle` draws a bar for one that isn't.
    public init(
        _ what: String = "",
        titleText: String? = nil,
        tabs: Bool = false,
        sectionTitle: Bool = false,
        showsIcon: Bool = true,
        showsSecondLine: Bool = true
    ) {
        self.what = what
        self.titleText = titleText
        self.tabs = tabs
        self.sectionTitle = sectionTitle
        self.showsIcon = showsIcon
        self.showsSecondLine = showsSecondLine
    }

    private enum Bar {
        static let tabs = PocketIonSpec.Sheet.tabs
        static let titleHeight: CGFloat = 11
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: PocketIonPopupSpec.section) {
            if tabs {
                PocketIonSkeletonBar(height: Bar.tabs)
            }

            VStack(alignment: .leading, spacing: PocketIonPopupSpec.underTitle) {
                if let titleText {
                    PocketIonSectionEyebrow(titleText)
                        .frame(minHeight: PocketIonTypography.Style.eyebrow.lineHeight)
                } else if sectionTitle {
                    PocketIonSkeletonBar(width: PocketIonSpec.Sheet.greyTitle, height: Bar.titleHeight)
                        .pocketIonStandsForText(.eyebrow, maxPointSize: PocketIonSectionEyebrowSize.max)
                        .frame(minHeight: PocketIonTypography.Style.eyebrow.lineHeight)
                }

                PocketIonGroupedCard(cornerRadius: PocketIonRadii.groupInSheet) {
                    ForEach(0..<PocketIonPopupSpec.skeletonRows, id: \.self) { index in
                        PocketIonSkeletonRow(index: index, lines: showsSecondLine ? 2 : 1, hasLead: showsIcon)
                            .pocketIonSheetRowLine(hasIcon: showsIcon)
                    }
                }
            }
        }
        .environment(\.pocketIonIsSheetRow, true)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(PocketIonWords.loading(what, lang).trimmingCharacters(in: .whitespaces))
    }
}

// MARK: - Empty and failed

/// In the middle of the free space: what is or isn't here, and one button: Retry if something failed.
struct PocketIonSheetMessage: View {
    @Environment(\.appLanguage) private var lang

    let message: PocketIonSheetState.Message
    let identifiers: PocketIonSheetIdentifiers
    let retry: (() -> Void) -> Void

    /// Lifts the text a little above the middle, where the eye looks for it.
    private static var underText: CGFloat { 60 }

    var body: some View {
        ScrollView(.vertical) {
            PocketIonStateCard(
                title: message.title,
                message: message.text,
                actionTitle: actionTitle,
                place: .sheet,
                isWorking: message.isRetrying,
                actionIdentifier: message.retry == nil ? identifiers.emptyAction : identifiers.retry,
                onAction: message.signIn ?? message.retry.map { action in { retry(action) } } ?? message.action?.run
            )
            .padding(.bottom, Self.underText)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier(message.retry == nil ? identifiers.empty : identifiers.failed)
        }
        .defaultScrollAnchor(.center, for: .alignment)
        // The middle of the sheet, also when the home indicator is in it.
        .ignoresSafeArea(.container, edges: .bottom)
    }

    private var actionTitle: String? {
        if message.signIn != nil { return PocketIonWords.signInToGoogle(lang) }
        return message.retry == nil ? message.action?.title : PocketIonWords.retry(lang)
    }
}

// MARK: - Under the last box

/// The ring comes after 300 ms and stays for 500, so a quick answer shows none. Until it comes, the row says what it said.
struct PocketIonSheetLastRowView: View {
    @Environment(\.appLanguage) private var lang

    let row: PocketIonSheetLastRow?
    let identifiers: PocketIonSheetIdentifiers

    @State private var before: PocketIonSheetLastRow?
    @State private var ringSince: Date?

    private struct Said: Equatable {
        let text: String?
        let isLoading: Bool
    }

    private var isLoading: Bool { row?.isLoading == true }

    private var drawn: PocketIonSheetLastRow? {
        if ringSince != nil { return .loading }
        return isLoading ? before : row
    }

    var body: some View {
        VStack(spacing: 0) {
            if let drawn { content(drawn) }
        }
        .onChange(of: Said(text: row?.text, isLoading: isLoading), initial: true) {
            if !isLoading { before = row }
        }
        .task(id: isLoading) { await followRing() }
    }

    private func followRing() async {
        if isLoading, ringSince == nil {
            let isRetry = if case .failed = before { true } else { false }
            // After Retry the ring is the answer to the tap.
            if !isRetry {
                do { try await Task.sleep(for: .seconds(PocketIonSpec.Wait.show)) } catch { return }
            }
            turnRing(on: true)
        } else if !isLoading, let ringSince {
            let left = LoadingPhase.hold(shown: Date.now.timeIntervalSince(ringSince))
            if left > 0 {
                do { try await Task.sleep(for: .seconds(left)) } catch { return }
            }
            turnRing(on: false)
        }
    }

    private func turnRing(on isOn: Bool) {
        withAnimation(.easeOut(duration: PocketIonPopupSpec.contentFade)) { ringSince = isOn ? .now : nil }
    }

    private func content(_ row: PocketIonSheetLastRow) -> some View {
        Group {
            switch row {
            case .loading:
                PocketIonRingSpinner(
                    size: PocketIonSpec.Ring.row,
                    tint: AntigravityTheme.inkSecondary,
                    label: PocketIonWords.loading("", lang).trimmingCharacters(in: .whitespaces)
                )
                .frame(maxWidth: .infinity)
            case .note(let text):
                Text(text)
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity)
            case .failed(let text, let signIn, let retry):
                PocketIonSheetFailedLine(text, signIn: signIn, identifier: identifiers.lastRowRetry, retry: retry)
            }
        }
        .padding(.horizontal, PocketIonSpec.Distance.inset)
        .frame(minHeight: PocketIonSpec.Row.one)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(identifiers.lastRow)
    }
}

/// What went wrong while the rows stay, and at the right Retry, or the Google sign-in if only that helps.
struct PocketIonSheetFailedLine: View {
    @Environment(\.appLanguage) private var lang

    private let text: String
    private let isRetrying: Bool
    private let signIn: (() -> Void)?
    private let identifier: String
    private let retry: () -> Void

    init(
        _ text: String,
        isRetrying: Bool = false,
        signIn: (() -> Void)? = nil,
        identifier: String,
        retry: @escaping () -> Void
    ) {
        self.text = text
        self.isRetrying = isRetrying
        self.signIn = signIn
        self.identifier = identifier
        self.retry = retry
    }

    var body: some View {
        HStack(spacing: PocketIonSpec.Distance.iconGap) {
            Text(text)
                .pocketIonFont(.footnote)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .frame(maxWidth: .infinity, alignment: .leading)
            PocketIonSheetInkButton(
                title: signIn == nil ? PocketIonWords.retry(lang) : PocketIonWords.signInToGoogle(lang),
                size: .row,
                isLoading: isRetrying,
                identifier: identifier,
                action: signIn ?? retry
            )
        }
    }
}

// MARK: - Pinned

/// Holds what is pinned. The frame sets how far it is from the sheet's edge. Nothing pinned takes no room.
struct PocketIonSheetPinned<Content: View>: View {
    let identifier: String
    @ViewBuilder let content: Content

    var body: some View {
        content
            .frame(maxWidth: .infinity)
            .padding(.horizontal, PocketIonPopupSpec.edge)
            .padding(.top, PocketIonPopupSpec.pinnedTop)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier(identifier)
    }
}

/// The one button at the bottom of a sheet. For a switch, pin a `PocketIonSheetSection` with one row instead.
///
/// `isFilled` where the sheet is about this button: "Add 3 to message", "Use this folder".
public struct PocketIonSheetPinnedButton: View {
    private let title: String
    private let systemImage: String?
    private let isFilled: Bool
    private let isLoading: Bool
    private let workingLabel: String?
    private let accessibilityIdentifier: String?
    private let action: () -> Void

    public init(
        _ title: String,
        systemImage: String? = nil,
        isFilled: Bool = false,
        isLoading: Bool = false,
        workingLabel: String? = nil,
        accessibilityIdentifier: String? = nil,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.systemImage = systemImage
        self.isFilled = isFilled
        self.isLoading = isLoading
        self.workingLabel = workingLabel
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        PocketIonSheetInkButton(
            title: title,
            systemImage: systemImage,
            size: .full,
            isFilled: isFilled,
            isLoading: isLoading,
            workingLabel: workingLabel,
            identifier: accessibilityIdentifier,
            action: action
        )
    }
}

/// The one button in a quiet row that says what isn't here.
public struct PocketIonSheetRowButton: View {
    private let title: String
    private let accessibilityIdentifier: String?
    private let action: () -> Void

    public init(_ title: String, accessibilityIdentifier: String? = nil, action: @escaping () -> Void) {
        self.title = title
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        PocketIonSheetInkButton(title: title, size: .row, identifier: accessibilityIdentifier, action: action)
    }
}

/// A quiet capsule in a wash of the text colour: what is pinned, and Retry. Filled where it is what the sheet is for.
struct PocketIonSheetInkButton: View {
    enum Size {
        /// Pinned, as wide as the sheet.
        case full
        /// In the middle of a sheet.
        case bar
        /// In a row.
        case row

        var height: CGFloat {
            switch self {
            case .full: PocketIonSpec.Button.full
            case .bar: PocketIonSpec.Button.bar
            case .row: PocketIonSpec.Button.row
            }
        }

        var style: PocketIonTypography.Style {
            switch self {
            case .full: .headline
            case .bar: .calloutSemibold
            case .row: .subhead
            }
        }

        var sides: CGFloat {
            switch self {
            case .full, .bar: PocketIonMetrics.Button.pillHorizontalPadding
            case .row: PocketIonSpec.Distance.inset
            }
        }
    }

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.isEnabled) private var isEnabled
    @Environment(\.appLanguage) private var lang

    let title: String
    let systemImage: String?
    let size: Size
    let isFilled: Bool
    /// As wide as the box above it. A `full` one always is.
    let isWide: Bool
    /// It works on it: the ring takes the place of the words, and the button keeps its size.
    let isLoading: Bool
    let workingLabel: String?
    let identifier: String?
    let action: () -> Void

    @State private var showsRing = false

    init(
        title: String,
        systemImage: String? = nil,
        size: Size,
        isFilled: Bool = false,
        isWide: Bool = false,
        isLoading: Bool = false,
        workingLabel: String? = nil,
        identifier: String? = nil,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.systemImage = systemImage
        self.size = size
        self.isFilled = isFilled
        self.isWide = isWide
        self.isLoading = isLoading
        self.workingLabel = workingLabel
        self.identifier = identifier
        self.action = action
    }

    var body: some View {
        Button {
            guard !isLoading else { return }
            action()
        } label: {
            PocketIonWorkingLabel(showsRing: showsRing, tint: ink) {
                HStack(spacing: PocketIonSpec.Distance.inline) {
                    if let systemImage {
                        Image(systemName: systemImage)
                            .font(.system(size: PocketIonSpec.Icon.bar, weight: .semibold))
                            .accessibilityHidden(true)
                    }
                    Text(title)
                        .pocketIonFont(size.style)
                        .fontWeight(size == .row ? .medium : nil)
                        .multilineTextAlignment(.center)
                }
                .foregroundStyle(ink)
            }
            .padding(.horizontal, size.sides)
            .frame(maxWidth: size == .full || isWide ? .infinity : nil, minHeight: size.height)
            .background(fill, in: shape)
            .frame(minHeight: PocketIonMetrics.minTouchTargetPt)
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .pocketIonWorking(isLoading, showsRing: $showsRing, saying: workingLabel ?? PocketIonWords.whileItWorks(title, lang))
        // The title is transparent under the ring, and VoiceOver leaves out what is transparent.
        .accessibilityLabel(title)
        .modifier(OptionalAccessibilityIdentifierModifier(identifier: identifier))
    }

    private var ink: Color {
        guard isEnabled else { return AntigravityTheme.inkMuted }
        return isFilled ? AntigravityTheme.monochromeCTAForeground : AntigravityTheme.inkReading
    }

    private var fill: Color {
        if isFilled && isEnabled { return AntigravityTheme.monochromeCTABackground }
        return AntigravityTheme.inkReading.opacity(colorScheme == .dark ? 0.12 : 0.08)
    }

    private var shape: some Shape {
        RoundedRectangle(cornerRadius: size.height / 2, style: .continuous)
    }
}
