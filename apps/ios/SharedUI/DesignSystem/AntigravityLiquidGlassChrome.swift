import AntigravityData
import SwiftUI

/// Groups sibling Liquid Glass controls inside iOS 26 `GlassEffectContainer` so optical lensing
/// and spacing harmonize natively, falling back transparently on iOS 18–25.
public struct AntigravityGlassEffectGroup<Content: View>: View {
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    public var spacing: CGFloat
    private let content: Content

    public init(spacing: CGFloat = 10, @ViewBuilder content: () -> Content) {
        self.spacing = spacing
        self.content = content()
    }

    public var body: some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *), !reduceTransparency {
            GlassEffectContainer(spacing: spacing) {
                content
            }
        } else {
            content
        }
        #else
        content
        #endif
    }
}

public typealias PocketIonGlassEffectGroup = AntigravityGlassEffectGroup

/// Applies native iOS 26 Liquid Glass sheet presentation without painting an opaque slab over the
/// system glass sheet, with an adaptive `.ultraThinMaterial` fallback on iOS 18–25 and a solid
/// surface fallback when Reduce Transparency is enabled.
public struct AntigravityLiquidGlassSheetPresentationModifier: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    public var detents: Set<PresentationDetent>
    /// Where the sheet stands, for a sheet that moves itself (`PocketIonModalSheet`).
    public var selection: Binding<PresentationDetent>?
    public var dragIndicator: Visibility
    public var disableDuoVerticalBar: Bool
    public var duoPlacement: AntigravityDuoSheetPlacement

    public init(
        detents: Set<PresentationDetent> = [.medium, .large],
        selection: Binding<PresentationDetent>? = nil,
        dragIndicator: Visibility = .visible,
        disableDuoVerticalBar: Bool = true,
        duoPlacement: AntigravityDuoSheetPlacement = .automatic
    ) {
        self.detents = detents
        self.selection = selection
        self.dragIndicator = dragIndicator
        self.disableDuoVerticalBar = disableDuoVerticalBar
        self.duoPlacement = duoPlacement
    }

    public func body(content: Content) -> some View {
        let base = content
            .modifier(SheetDetents(detents: detents, selection: selection))
            .presentationDragIndicator(dragIndicator)
            .antigravityDuoSheetBehavior(
                disableVerticalBar: disableDuoVerticalBar,
                placement: duoPlacement
            )

        #if compiler(>=6.2)
        if #available(iOS 26.0, *), !reduceTransparency {
            // Leave presentationBackground & corner radius native so iOS 26 renders true
            // Liquid Glass sheet translucency and concentric display-matched bezels.
            base
        } else if reduceTransparency {
            base
                .presentationCornerRadius(PocketIonRadii.sheet)
                .presentationBackground(AntigravityTheme.surfaceSheet)
        } else {
            base
                .presentationCornerRadius(PocketIonRadii.sheet)
                .presentationBackground {
                    ZStack {
                        Rectangle().fill(.ultraThinMaterial)
                        AntigravityTheme.surfaceFloatingSheet.opacity(colorScheme == .dark ? 0.90 : 0.82)
                    }
                }
        }
        #else
        if reduceTransparency {
            base
                .presentationCornerRadius(PocketIonRadii.sheet)
                .presentationBackground(AntigravityTheme.surfaceSheet)
        } else {
            base
                .presentationCornerRadius(PocketIonRadii.sheet)
                .presentationBackground {
                    ZStack {
                        Rectangle().fill(.ultraThinMaterial)
                        AntigravityTheme.surfaceFloatingSheet.opacity(colorScheme == .dark ? 0.90 : 0.82)
                    }
                }
        }
        #endif
    }
}

private struct SheetDetents: ViewModifier {
    let detents: Set<PresentationDetent>
    let selection: Binding<PresentationDetent>?

    func body(content: Content) -> some View {
        if let selection {
            content.presentationDetents(detents, selection: selection)
        } else {
            content.presentationDetents(detents)
        }
    }
}

/// Harmonizes native Liquid Glass sheet surfaces with Matte OLED Obsidian in Dark Mode (preventing
/// washed-out gray luminance lift and bright background bleed-through) while keeping airy native
/// glass refraction in Light Mode, falling back cleanly when Reduce Transparency is enabled.
public struct AntigravityLiquidGlassSheetSurfaceModifier: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    public var isPresentedAsNativeSheet: Bool

    public init(isPresentedAsNativeSheet: Bool = true) {
        self.isPresentedAsNativeSheet = isPresentedAsNativeSheet
    }

    public func body(content: Content) -> some View {
        if isPresentedAsNativeSheet && !reduceTransparency {
            #if compiler(>=6.2)
            if #available(iOS 26.0, *) {
                content
                    .background(
                        AntigravityTheme.surfaceSheet
                            .opacity(colorScheme == .dark ? 0.84 : 0.24)
                            .ignoresSafeArea()
                    )
            } else {
                content
                    .background(Color.clear)
            }
            #else
            content
                .background(Color.clear)
            #endif
        } else {
            content
                .background(AntigravityTheme.surfaceSheet.ignoresSafeArea())
        }
    }
}

/// Grouped section container designed to sit atop a Liquid Glass sheet (Board 002 / Board 091):
/// crisp translucent/solid nested fill with hairline border and zero offscreen shadow overhead.
public struct AntigravityGlassSheetCardModifier: ViewModifier {
    public var cornerRadius: CGFloat

    public init(cornerRadius: CGFloat = 20) {
        self.cornerRadius = cornerRadius
    }

    public func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        content.pocketIonGlassNestedSurface(.sheetNestedGroup, in: shape)
    }
}

/// Reusable circular Liquid Glass icon action button (`sidebar.left`, `ellipsis`, `xmark`, `checkmark`, `arrow.clockwise`)
/// matching Board 002 & iOS 26 HIG floating chrome (`44×44pt` minimum touch target).
/// While it works (`isLoading`) a ring takes the place of its glyph; `workingLabel` is read aloud.
public struct AntigravityGlassIconButton: View {
    @Environment(\.isEnabled) private var isEnabled

    public var systemImage: String
    public var diameter: CGFloat
    public var iconSize: CGFloat
    public var iconWeight: Font.Weight
    public var iconTint: Color
    public var glassTint: Color?
    public var isLoading: Bool
    public var workingLabel: String?
    public var accessibilityLabel: String
    public var accessibilityIdentifier: String
    public var action: () -> Void

    @State private var showsRing = false

    public init(
        systemImage: String,
        diameter: CGFloat = 36,
        iconSize: CGFloat = 14,
        iconWeight: Font.Weight = .semibold,
        iconTint: Color = AntigravityTheme.inkReading,
        glassTint: Color? = nil,
        isLoading: Bool = false,
        workingLabel: String? = nil,
        accessibilityLabel: String,
        accessibilityIdentifier: String,
        action: @escaping () -> Void
    ) {
        self.systemImage = systemImage
        self.diameter = diameter
        self.iconSize = iconSize
        self.iconWeight = iconWeight
        self.iconTint = iconTint
        self.glassTint = glassTint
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
            .antigravityLiquidGlass(in: Circle(), isInteractive: true, tint: glassTint)
            .frame(
                minWidth: PocketIonMetrics.minTouchTargetPt,
                minHeight: PocketIonMetrics.minTouchTargetPt
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityLiquidGlassPressButtonStyle())
        .pocketIonWorking(isLoading, showsRing: $showsRing, saying: workingLabel, touchShape: Rectangle())
        .pocketIonDisabledLook(isWorking: isLoading || showsRing)
        .accessibilityLabel(accessibilityLabel)
        .accessibilityIdentifier(accessibilityIdentifier)
    }
}

/// Reusable capsule Liquid Glass action pill button for top bars & sheet headers (`Done`, `Reset`, `< Model`)
/// with native iOS 26 Liquid Glass optics and guaranteed `44pt` touch height.
public struct AntigravityGlassCapsuleButton: View {
    public var title: String
    public var leadingSystemImage: String?
    public var foregroundColor: Color
    public var glassTint: Color?
    public var height: CGFloat
    public var accessibilityIdentifier: String
    public var action: () -> Void

    public init(
        title: String,
        leadingSystemImage: String? = nil,
        foregroundColor: Color = AntigravityTheme.inkReading,
        glassTint: Color? = nil,
        height: CGFloat = PocketIonMetrics.GlassControl.diffPillHeight,
        accessibilityIdentifier: String,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.leadingSystemImage = leadingSystemImage
        self.foregroundColor = foregroundColor
        self.glassTint = glassTint
        self.height = height
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        Button(action: action) {
            HStack(spacing: PocketIonSpacing.xxs) {
                if let leadingSystemImage {
                    Image(systemName: leadingSystemImage)
                        .font(.system(size: 13.5, weight: .semibold))
                        .flipsForRightToLeftLayoutDirection(true)
                }
                Text(title)
                    .pocketIonFont(.subheadSemibold, maxPointSize: 17)
                    .lineLimit(1)
            }
            .foregroundStyle(foregroundColor)
            .padding(.leading, leadingSystemImage != nil ? 11 : PocketIonMetrics.GlassControl.pillHorizontalPadding)
            .padding(.trailing, PocketIonMetrics.GlassControl.pillHorizontalPadding)
            .frame(height: height)
            .antigravityLiquidGlass(in: Capsule(), isInteractive: true, tint: glassTint)
            .frame(minHeight: PocketIonMetrics.minTouchTargetPt)
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityLiquidGlassPressButtonStyle())
        .pocketIonDisabledLook()
        .accessibilityIdentifier(accessibilityIdentifier)
    }
}

// MARK: - Board 002 Floating Glass Top-Bar Pills (Host Selector & Diff Counter)

/// `● MacBook Pro · Syncing ⌄` on Liquid Glass: which computer, and how it is. Name and word are two texts: the
/// name never fades, and it is the one that gets shorter.
/// When pairing with a fixed-width center-slot `Menu` anchor, render this view outside the `Menu`
/// `label:` (e.g., in `.background(alignment: .center)` with `isInteractive: false` and
/// `.allowsHitTesting(false)`) so iOS 26+ never stretches the Liquid Glass capsule to fill the anchor.
public struct PocketIonGlassHostPillLabel: View {
    public var name: String
    public var shown: HostStatusShown
    public var isCloud: Bool
    public var showsChevron: Bool
    public var isInteractive: Bool
    public var lang: AppLanguage
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public init(
        name: String,
        shown: HostStatusShown,
        isCloud: Bool = false,
        showsChevron: Bool = true,
        isInteractive: Bool = true,
        lang: AppLanguage
    ) {
        self.name = name
        self.shown = shown
        self.isCloud = isCloud
        self.showsChevron = showsChevron
        self.isInteractive = isInteractive
        self.lang = lang
    }

    public var body: some View {
        let word = shown.hostPillWord(lang)
        HStack(spacing: PocketIonSpec.Distance.inline) {
            #if canImport(UIKit) && os(iOS)
            let slot = shown.hostStatusSlot(cloud: isCloud)
            let isRing = shown.state == .trying
            PocketIonHostMark(shown: shown, slot: slot)
                .launchMark(
                    color: isRing ? nil : slot.swatchColor,
                    order: 0,
                    kind: isRing ? .icon : .dot
                )
            #endif

            HostNameAndWord {
                nameText(shownName, leastScale: 1)
                nameText(shortestName, leastScale: HostNameAndWord.smallestShare)
                HostPillWord(word: word, lang: lang)
                line(shownName).hidden()
            }
            .foregroundStyle(AntigravityTheme.inkReading)

            if showsChevron {
                Image(systemName: "chevron.down")
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .fixedSize()
                    .accessibilityHidden(true)
            }
        }
        .padding(.horizontal, PocketIonSpec.Distance.inset)
        .frame(minHeight: PocketIonSpec.Computer.height)
        .antigravityLiquidGlass(in: Capsule(), isInteractive: isInteractive)
        .contentShape(Capsule())
        .animation(widthChange(to: word), value: word)
        // "No Network" takes the place of the name, and the capsule follows its width as well.
        .animation(reduceMotion ? nil : Self.widthSpring, value: shownName)
    }

    private var shownName: String { shown.reason == .noNetwork ? PocketIonWords.noNetwork(lang) : name }
    private var shortestName: String { shownName.count > 4 ? "\(shownName.prefix(3))…" : shownName }

    private func line(_ text: String) -> some View {
        Text(verbatim: text)
            .pocketIonFont(.subheadSemibold, maxPointSize: Self.largestText)
            .lineLimit(1)
            .truncationMode(.tail)
    }

    private func nameText(_ text: String, leastScale: CGFloat) -> some View {
        line(text)
            .minimumScaleFactor(leastScale)
            .contentTransition(.identity)
            // A name that gets its room back shows as much as there is, not over the word that is leaving.
            .frame(minWidth: 0, maxWidth: .infinity, alignment: .leading)
            .clipped()
    }

    private static let widthSpring = Animation.spring(
        response: PocketIonSpec.Motion.Spring.widthResponse, dampingFraction: PocketIonSpec.Motion.Spring.widthDamping
    )

    private func widthChange(to word: String?) -> Animation? {
        guard reduceMotion else { return Self.widthSpring }
        // Without a word the capsule gets narrower, but only when the old word is gone: it would lie on the arrow.
        return word == nil ? .linear(duration: 0.01).delay(PocketIonSpec.Motion.Base.fade) : nil
    }

    /// The largest text that leaves room for a word, for the start of a name and for both buttons beside the capsule.
    fileprivate static let largestText: CGFloat = 24
}

/// The name, its start, the word, and the name once more only to measure it. The word gets its room first and the name
/// what is left, but no more than a cut name needs, or there would be a hole before the word. If not even the start of
/// the name has room beside the word, the start takes the place of the name and both get smaller by the same share.
private struct HostNameAndWord: Layout {
    /// Only the longest words at the largest text sizes need this.
    static let smallestShare: CGFloat = 0.5

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        CGSize(
            width: widths(in: proposal.width ?? .infinity, subviews).reduce(0, +),
            height: subviews.map { $0.sizeThatFits(.unspecified).height }.max() ?? 0
        )
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX
        // The same room as while measuring: a cut name could lose one more letter in the room it asked for.
        for (part, width) in zip(subviews, widths(in: proposal.width ?? .infinity, subviews)) {
            part.place(
                at: CGPoint(x: x, y: bounds.midY), anchor: .leading, proposal: ProposedViewSize(width: width, height: bounds.height)
            )
            x += width
        }
    }

    private func widths(in room: CGFloat, _ subviews: Subviews) -> [CGFloat] {
        let whole = subviews.map { $0.sizeThatFits(.unspecified).width }
        guard whole.count == 4 else { return whole }
        let (name, start, word) = (whole[0], whole[1], whole[2])
        if name + word <= room { return [name, 0, word, 0] }
        if start + word <= room {
            let cutName = subviews[3].sizeThatFits(ProposedViewSize(width: room - word, height: nil)).width
            return [min(cutName, room - word), 0, word, 0]
        }
        let share = max(Self.smallestShare, room / (start + word))
        return [0, start * share, word * share, 0]
    }
}

/// The room of a word, and above and below it as much as the word moves.
private struct HostWordSlot: Shape {
    func path(in rect: CGRect) -> Path { Path(rect.insetBy(dx: 0, dy: -PocketIonSpec.Motion.Word.rise)) }
}

/// The old word goes up and fades, the new one comes from below.
private struct HostPillWord: View {
    let word: String?
    let lang: AppLanguage
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// The capsule goes to and from these by itself, so it is as wide for one as for the other.
    private var steadyWords: [String] { [PocketIonWords.syncing(lang), PocketIonWords.delayed(lang)] }

    var body: some View {
        ZStack(alignment: .leading) {
            if let word {
                if steadyWords.contains(word) {
                    ForEach(steadyWords, id: \.self) { text($0).hidden() }
                }
                text(word).id(word).transition(change)
            }
        }
        // While the width follows, the arrow is where the room ends and never on the word.
        .clipShape(HostWordSlot())
    }

    private func text(_ word: String) -> some View {
        Text(verbatim: " · \(word)")
            .pocketIonFont(.subheadSemibold, maxPointSize: PocketIonGlassHostPillLabel.largestText)
            .lineLimit(1)
            .minimumScaleFactor(HostNameAndWord.smallestShare)
    }

    private var change: AnyTransition {
        typealias Word = PocketIonSpec.Motion.Word
        guard !reduceMotion else { return .opacity.animation(.linear(duration: PocketIonSpec.Motion.Base.fade)) }
        return .asymmetric(
            insertion: .offset(y: Word.rise).combined(with: .opacity).animation(.easeOut(duration: Word.enter).delay(Word.after)),
            removal: .offset(y: -Word.rise).combined(with: .opacity).animation(.easeOut(duration: Word.leave))
        )
    }
}

/// Reusable `36pt` floating Liquid Glass monospaced diff-counter pill (`+128 −14`) matching Board 002.
public struct PocketIonGlassDiffPill: View {
    public var additions: Int
    public var deletions: Int
    public var accessibilityIdentifier: String
    public var action: () -> Void

    public init(
        additions: Int,
        deletions: Int,
        accessibilityIdentifier: String = "btn-chat-diff-pill",
        action: @escaping () -> Void
    ) {
        self.additions = additions
        self.deletions = deletions
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    public var body: some View {
        Button {
            AntigravityHaptics.selection()
            action()
        } label: {
            HStack(spacing: PocketIonMetrics.GlassControl.pillContentGap) {
                Text("+\(additions)")
                    .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
                Text("−\(deletions)")
                    .foregroundStyle(PocketIonAccentSlot.coral.textColor)
            }
            .pocketIonFont(.mono, maxPointSize: 16)
            .fontWeight(.semibold)
            .padding(.horizontal, PocketIonMetrics.GlassControl.pillHorizontalPadding)
            .frame(height: PocketIonMetrics.GlassControl.diffPillHeight)
            .antigravityLiquidGlass(in: Capsule(), isInteractive: true)
            .frame(minHeight: PocketIonMetrics.minTouchTargetPt)
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Diff changes: \(additions) added, \(deletions) removed")
        .accessibilityIdentifier(accessibilityIdentifier)
    }
}

/// Authentic iOS 26 Capsule Liquid Glass Search Field with clear affordance and optional detached
/// floating circular Liquid Glass dismiss (`xmark`) button inside a unified `GlassEffectContainer`.
public struct AntigravityLiquidGlassSearchField: View {
    @Binding public var text: String
    public var placeholder: String
    /// On a page the field is a solid field like the cards under it; on a glass sheet it is glass.
    public var isOnPage: Bool
    public var inputAccessibilityIdentifier: String
    public var clearAccessibilityLabel: String
    public var dismissAccessibilityLabel: String?
    public var dismissAccessibilityIdentifier: String?
    /// Tells the owner when the field is being typed in.
    public var onFocusChange: ((Bool) -> Void)?
    public var onDismiss: (() -> Void)?

    @FocusState private var isFocused: Bool

    public init(
        text: Binding<String>,
        placeholder: String,
        isOnPage: Bool = false,
        inputAccessibilityIdentifier: String,
        clearAccessibilityLabel: String = "Clear search",
        dismissAccessibilityLabel: String? = nil,
        dismissAccessibilityIdentifier: String? = nil,
        onFocusChange: ((Bool) -> Void)? = nil,
        onDismiss: (() -> Void)? = nil
    ) {
        self._text = text
        self.placeholder = placeholder
        self.onFocusChange = onFocusChange
        self.isOnPage = isOnPage
        self.inputAccessibilityIdentifier = inputAccessibilityIdentifier
        self.clearAccessibilityLabel = clearAccessibilityLabel
        self.dismissAccessibilityLabel = dismissAccessibilityLabel
        self.dismissAccessibilityIdentifier = dismissAccessibilityIdentifier
        self.onDismiss = onDismiss
    }

    public var body: some View {
        AntigravityGlassEffectGroup(spacing: 10) {
            HStack(spacing: 10) {
                HStack(spacing: PocketIonSpacing.s10) {
                    Image(systemName: "magnifyingglass")
                        .font(.system(size: 15.5, weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)

                    TextField(
                        placeholder,
                        text: $text,
                        prompt: Text(placeholder).foregroundStyle(AntigravityTheme.inkMuted)
                    )
                    .font(.system(size: 16))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled(true)
                    .submitLabel(.search)
                    .focused($isFocused)
                    .onChange(of: isFocused) { _, focused in onFocusChange?(focused) }
                    .accessibilityIdentifier(inputAccessibilityIdentifier)

                    if !text.isEmpty {
                        Button {
                            text = ""
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .font(.system(size: 16, weight: .medium))
                                .foregroundStyle(AntigravityTheme.inkMuted)
                                .frame(width: 28, height: 28)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(clearAccessibilityLabel)
                    }
                }
                .padding(.horizontal, PocketIonMetrics.GlassControl.pillHorizontalPadding)
                .frame(height: PocketIonMetrics.GlassControl.iconButtonSize)
                .modifier(SearchFieldSurface(isOnPage: isOnPage))

                if let onDismiss {
                    AntigravityGlassIconButton(
                        systemImage: "xmark",
                        diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                        iconSize: 16,
                        iconWeight: .semibold,
                        iconTint: AntigravityTheme.inkReading,
                        accessibilityLabel: dismissAccessibilityLabel ?? "Close",
                        accessibilityIdentifier: dismissAccessibilityIdentifier ?? "btn-dismiss-search",
                        action: onDismiss
                    )
                }
            }
        }
    }
}

private struct SearchFieldSurface: ViewModifier {
    let isOnPage: Bool

    func body(content: Content) -> some View {
        if isOnPage {
            content.pocketIonGlassNestedSurface(.solidContentCard, in: Capsule())
        } else {
            content.antigravityLiquidGlass(in: Capsule(), isInteractive: true)
        }
    }
}

/// Floating Liquid Glass popover/menu surface anchored to dark obsidian in Dark Mode so bright
/// underlying switches or cards never bleed through menu rows.
public struct AntigravityLiquidGlassPopoverModifier: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme
    public var cornerRadius: CGFloat

    public init(cornerRadius: CGFloat = 24) {
        self.cornerRadius = cornerRadius
    }

    public func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        let popoverTint: Color? = colorScheme == .dark
            ? AntigravityTheme.surfaceFloatingSheet.opacity(0.84)
            : Color.white.opacity(0.65)

        content.antigravityLiquidGlass(
            in: shape,
            isInteractive: false,
            tint: popoverTint
        )
    }
}

public extension View {
    /// Applies native iOS 26 Liquid Glass sheet presentation with iOS 18–25 tinted `.ultraThinMaterial`
    /// fallback and solid fallback when Reduce Transparency is enabled.
    func antigravityLiquidGlassSheet(
        detents: Set<PresentationDetent> = [.medium, .large],
        dragIndicator: Visibility = .visible,
        disableDuoVerticalBar: Bool = true,
        duoPlacement: AntigravityDuoSheetPlacement = .automatic
    ) -> some View {
        modifier(
            AntigravityLiquidGlassSheetPresentationModifier(
                detents: detents,
                dragIndicator: dragIndicator,
                disableDuoVerticalBar: disableDuoVerticalBar,
                duoPlacement: duoPlacement
            )
        )
    }

    /// Harmonizes native Liquid Glass sheet surfaces for both Dark and Light modes.
    func antigravityLiquidGlassSheetSurface(isNativeSheet: Bool = true) -> some View {
        modifier(AntigravityLiquidGlassSheetSurfaceModifier(isPresentedAsNativeSheet: isNativeSheet))
    }

    /// Grouped section surface harmonized for Liquid Glass sheets. Goes away with its last callers, the two boxes in
    /// `AddContextSheetView` (UE PR 22): a box in a sheet is a `PocketIonSheetSection`.
    func antigravityGlassSheetCard(cornerRadius: CGFloat = 20) -> some View {
        modifier(AntigravityGlassSheetCardModifier(cornerRadius: cornerRadius))
    }

    /// Applies floating Liquid Glass styling for anchored popovers and autocomplete menus.
    func antigravityLiquidGlassPopover(cornerRadius: CGFloat = 24) -> some View {
        modifier(AntigravityLiquidGlassPopoverModifier(cornerRadius: cornerRadius))
    }

    /// Applies native iOS 26 Liquid Glass (`glassEffect`) with a crisp zero-shadow frosted fallback
    /// on iOS 18–25 and solid hairline fallback when Reduce Transparency is enabled.
    func antigravityFlatLiquidGlass<S: InsettableShape>(
        in shape: S,
        isInteractive: Bool = true,
        tint: Color? = nil
    ) -> some View {
        modifier(
            AntigravityFlatLiquidGlassModifier(
                shape: shape,
                isInteractive: isInteractive,
                tint: tint
            )
        )
    }

    /// Attaches iOS 26 `glassEffectID(_:in:)` for smooth Liquid Glass morphing across states
    /// (e.g. composer send ↔ stop per Board 158, toolbar pills across pages per Board 155),
    /// cleanly no-oping on iOS 18–25 and Xcode 16.x.
    @ViewBuilder
    func antigravityGlassMorphID<ID: Hashable & Sendable>(
        _ id: ID,
        in namespace: Namespace.ID
    ) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            self.glassEffectID(id, in: namespace)
        } else {
            self
        }
        #else
        self
        #endif
    }

    /// Applies native iOS 26 soft vertical scroll-edge blur beneath floating Liquid Glass headers/footers.
    @ViewBuilder
    func antigravitySoftVerticalScrollEdges() -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            self.scrollEdgeEffectStyle(.soft, for: .vertical)
        } else {
            self
        }
        #else
        self
        #endif
    }
}

/// Zero-shadow Liquid Glass surface modifier for lightweight floating pills that sit directly above
/// flat hairline cards or inside resizable sheet containers.
public struct AntigravityFlatLiquidGlassModifier<GlassShape: InsettableShape>: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    public var shape: GlassShape
    public var isInteractive: Bool
    public var tint: Color?

    public init(shape: GlassShape, isInteractive: Bool = true, tint: Color? = nil) {
        self.shape = shape
        self.isInteractive = isInteractive
        self.tint = tint
    }

    public func body(content: Content) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *), !reduceTransparency {
            let resolvedTint: Color? = tint ?? (
                colorScheme == .dark
                    ? Color(red: 0.10, green: 0.10, blue: 0.12, opacity: 0.52)
                    : Color.white.opacity(0.35)
            )
            if let resolvedTint {
                content
                    .glassEffect(
                        isInteractive ? .regular.tint(resolvedTint).interactive() : .regular.tint(resolvedTint),
                        in: shape
                    )
            } else {
                content
                    .glassEffect(isInteractive ? .regular.interactive() : .regular, in: shape)
            }
        } else {
            fallbackSurface(content)
        }
        #else
        fallbackSurface(content)
        #endif
    }

    @ViewBuilder
    private func fallbackSurface(_ content: Content) -> some View {
        if reduceTransparency {
            content
                .background(shape.fill(AntigravityTheme.surfaceCard))
                .overlay(shape.strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
        } else {
            content
                .background(
                    shape
                        .fill(.ultraThinMaterial)
                        .overlay(
                            shape.fill(
                                LinearGradient(
                                    colors: [
                                        tint ?? AntigravityTheme.composerSurfaceTop,
                                        tint ?? AntigravityTheme.composerSurfaceBottom
                                    ],
                                    startPoint: .top,
                                    endPoint: .bottom
                                )
                            )
                        )
                )
                .overlay(
                    shape.strokeBorder(
                        AntigravityTheme.glassControlBorder,
                        lineWidth: PocketIonMetrics.GlassControl.borderLineWidth
                    )
                )
        }
    }
}
