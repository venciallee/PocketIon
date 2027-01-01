import AntigravityData
import SwiftUI

// The inner layer of a sheet: the header, what scrolls and what stays at the bottom, and the one place that sets how
// high the sheet is. `PocketIonModalSheet` draws through it.

struct PocketIonSheetMeasures: Equatable {
    /// The header with the margin above it.
    var header: CGFloat = 0
    var rows: CGFloat = 0
    var skeleton: CGFloat = 0
    /// What is pinned, with the margin above it.
    var pinned: CGFloat = 0
}

/// Header, middle and what is pinned, one under the other, on the sheet's surface.
struct PocketIonSheetFrame<Header: View, Middle: View, Pinned: View>: View {
    let isPage: Bool
    var isFull = false
    let isNativeSheet: Bool
    /// What is pinned to the sheet's edge. nil: it stays above the home indicator, as every sheet does that is still to be
    /// moved to `PocketIonModalSheet`.
    var underPinned: CGFloat?
    let measuresHeight: Bool
    let onHeaderHeightChange: (CGFloat) -> Void
    let onPinnedHeightChange: (CGFloat) -> Void
    @ViewBuilder let header: Header
    @ViewBuilder let content: Middle
    @ViewBuilder let pinned: Pinned

    private var hasPinnedContent: Bool { Pinned.self != EmptyView.self }

    var body: some View {
        VStack(spacing: 0) {
            if measuresHeight {
                header
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { onHeaderHeightChange($0) }
            } else {
                header
            }

            content
                .frame(maxWidth: .infinity, maxHeight: .infinity)

            if hasPinnedContent {
                if measuresHeight {
                    VStack(spacing: 0) { pinned }
                        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { onPinnedHeightChange($0) }
                        .padding(.bottom, underPinned ?? 0)
                        .animation(.easeOut(duration: PocketIonPopupSpec.contentFade), value: underPinned)
                } else {
                    VStack(spacing: 0) { pinned }
                        .padding(.bottom, underPinned ?? 0)
                        .animation(.easeOut(duration: PocketIonPopupSpec.contentFade), value: underPinned)
                }
            }
        }
        .ignoresSafeArea(.container, edges: underPinned == nil ? [] : .bottom)
        .modifier(PocketIonSheetSurface(isPage: isPage, isFull: isFull, isNativeSheet: isNativeSheet))
    }
}

/// The part that scrolls, with the margins every sheet has. No `GeometryReader` and no bounce limit in here: a sheet
/// that changes its height while it scrolls stutters with either.
struct PocketIonSheetScroll<Content: View>: View {
    let bottomMargin: CGFloat
    /// The list fades out over this much above what is pinned.
    let fade: CGFloat?
    /// The bottom margin is part of the sheet's height and already clears the home indicator.
    let reachesBottomEdge: Bool
    @ViewBuilder let content: Content

    var body: some View {
        if let fade {
            scroll.mask {
                VStack(spacing: 0) {
                    Rectangle()
                    LinearGradient(colors: [.black, .clear], startPoint: .top, endPoint: .bottom)
                        .frame(height: fade)
                }
            }
        } else {
            scroll
        }
    }

    private var scroll: some View {
        ScrollView(.vertical) {
            content
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, PocketIonPopupSpec.edge)
                .padding(.bottom, bottomMargin)
        }
        // Outside of what scrolls: rows that go up end here and never touch the header.
        .padding(.top, PocketIonPopupSpec.underHeader)
        .ignoresSafeArea(.container, edges: reachesBottomEdge ? .bottom : [])
        .antigravitySoftVerticalScrollEdges()
    }
}

// MARK: - How high the sheet is

/// How high a sheet is right now. One per sheet: a frame that stands alone has its own, the pages of a
/// `PocketIonSheetStack` share the stack's.
@MainActor
@Observable
final class PocketIonSheetHeight {
    /// Where the sheet stands. The grabber writes it too.
    var selection: PresentationDetent {
        didSet {
            if selection != oldValue { syncPublished() }
        }
    }
    /// Published detent derived from `rest` — mutated ONLY when the resolved detent actually changes
    /// so intermediate geometry reads (`header`, `rows`, `room`, `homeIndicatorInset`) never trigger
    /// redundant SwiftUI body invalidations or `UISheetPresentationController` updates.
    private(set) var resting: PresentationDetent
    private(set) var kind: PocketIonSheetKind
    private(set) var isFull: Bool
    private(set) var underPinned: CGFloat
    private(set) var isDirty: Bool = false

    @ObservationIgnored var isKeyboardUp = false {
        didSet {
            if isKeyboardUp != oldValue { syncPublished() }
        }
    }
    /// Where it stands before anything made it go full.
    @ObservationIgnored private var rest: PocketIonSheetRest
    @ObservationIgnored private var dirtyPages: Set<PocketIonSheetPage> = []

    init(kind: PocketIonSheetKind = .list) {
        let initialRest = PocketIonSheetRest(kind: kind)
        self.rest = initialRest
        self.kind = kind
        self.resting = initialRest.height.detent
        let initialSelection: PresentationDetent = kind == .form ? .large : .medium
        self.selection = initialSelection
        self.isFull = kind == .form || initialSelection == .large
        self.underPinned = PocketIonPopupSpec.pinnedBottom
    }

    func setKind(_ newKind: PocketIonSheetKind) {
        guard rest.kind != newKind else { return }
        rest.kind = newKind
        syncPublished()
    }

    var homeIndicatorInset: CGFloat {
        get { rest.homeIndicatorInset }
        set {
            guard abs(rest.homeIndicatorInset - newValue) > 0.5 else { return }
            rest.homeIndicatorInset = newValue
            syncPublished()
        }
    }

    /// Known once the sheet is in its window.
    var room: CGFloat? {
        get { rest.room }
        set {
            guard rest.room != newValue else { return }
            rest.room = newValue
            syncPublished()
        }
    }

    func fit(to fit: PocketIonSheetRest.Fit) {
        let before = rest
        rest.fit(to: fit)
        guard rest != before else { return }
        syncPublished()
    }

    /// For a tap on the search field and for what opens inside. A pull is the system's: the sheet follows the finger.
    func openFully() {
        guard selection != .large else { return }
        if kind == .list {
            selection = .large
        } else {
            rest.openUp()
            syncPublished()
        }
    }

    // MARK: Something typed

    /// Counts until the page says otherwise or is gone. A page that another one covers is still there.
    func setDirty(_ dirty: Bool, page: PocketIonSheetPage) {
        guard dirty != dirtyPages.contains(page) else { return }
        if dirty { dirtyPages.insert(page) } else { dirtyPages.remove(page) }
        let nextDirty = !dirtyPages.isEmpty
        if isDirty != nextDirty { isDirty = nextDirty }
    }

    /// What was typed on a page is dropped when the page goes.
    func keepPages(_ open: [AnyHashable]) {
        let left = dirtyPages.filter { page in
            switch page {
            case .first: true
            case .deeper(let route): open.contains(route)
            }
        }
        if left != dirtyPages {
            dirtyPages = left
            let nextDirty = !dirtyPages.isEmpty
            if isDirty != nextDirty { isDirty = nextDirty }
        }
    }

    private func syncPublished() {
        let nextKind = rest.kind
        if kind != nextKind { kind = nextKind }
        let nextResting = rest.height.detent
        if resting != nextResting { resting = nextResting }
        let nextFull = nextKind == .form || selection == .large
        if isFull != nextFull { isFull = nextFull }
        let nextUnderPinned: CGFloat = (nextFull && !isKeyboardUp)
            ? max(PocketIonPopupSpec.pinnedBottom, rest.homeIndicatorInset)
            : PocketIonPopupSpec.pinnedBottom
        if underPinned != nextUnderPinned { underPinned = nextUnderPinned }
    }
}

extension PocketIonSheetRest.Height {
    var detent: PresentationDetent {
        switch self {
        case .half: .medium
        case .full: .large
        case .points(let points): .height(points)
        }
    }
}

/// A page of a sheet, for as long as it is open.
enum PocketIonSheetPage: Hashable {
    case first
    case deeper(AnyHashable)
}

/// Where a frame stands: alone in its sheet, or as a page of a stack.
enum PocketIonSheetPlace {
    case alone
    case first(PocketIonSheetHeight, isNativeSheet: Bool)
    case deeper(PocketIonSheetHeight, route: AnyHashable, isNativeSheet: Bool)

    var height: PocketIonSheetHeight? {
        switch self {
        case .alone: nil
        case .first(let height, _), .deeper(let height, _, _): height
        }
    }

    var isNativeSheet: Bool? {
        switch self {
        case .alone: nil
        case .first(_, let isNativeSheet), .deeper(_, _, let isNativeSheet): isNativeSheet
        }
    }

    var page: PocketIonSheetPage {
        if case .deeper(_, let route, _) = self { return .deeper(route) }
        return .first
    }

    /// Only the first page decides how high the sheet opens. A page deeper inside finds it full.
    var isFirstPage: Bool { page == .first }
}

extension EnvironmentValues {
    @Entry var pocketIonSheetPlace: PocketIonSheetPlace = .alone
    @Entry var pocketIonSheetPop: (() -> Void)? = nil
}

/// The one place that sets a sheet's height, grabber, background and corner.
struct PocketIonSheetPresentation: ViewModifier {
    @Bindable var height: PocketIonSheetHeight

    private static let keyboardInsetThreshold: CGFloat = 40

    func body(content: Content) -> some View {
        let resting = height.resting
        let isList = height.kind == .list
        content
            .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.bottom } action: { inset in
                // A keyboard counts as an inset too. The home indicator's strip is never this tall.
                let isKeyboardUp = inset > Self.keyboardInsetThreshold
                if height.isKeyboardUp != isKeyboardUp { height.isKeyboardUp = isKeyboardUp }
                if !isKeyboardUp { height.homeIndicatorInset = inset }
            }
            .background {
                if height.kind == .short {
                    PocketIonSheetRoomReader { height.room = $0 }
                        .accessibilityHidden(true)
                }
            }
            .modifier(
                AntigravityLiquidGlassSheetPresentationModifier(
                    detents: isList ? [resting, .large] : [resting],
                    selection: $height.selection,
                    dragIndicator: isList ? .visible : .hidden
                )
            )
            .onChange(of: resting, initial: true) { _, resting in
                // Keep the selection inside the set when the height that fits changes.
                if !isList || height.selection != .large { height.selection = resting }
            }
            .interactiveDismissDisabled(height.isDirty)
    }
}

extension View {
    /// The height of a `.short` sheet for one that keeps a header of its own: as high as its content, and it scrolls when
    /// that is higher than the screen. Every other sheet uses `PocketIonModalSheet`.
    func pocketIonShortSheetHeight() -> some View {
        modifier(PocketIonShortSheetHeight())
    }
}

private struct PocketIonShortSheetHeight: ViewModifier {
    @State private var height = PocketIonSheetHeight(kind: .short)

    func body(content: Content) -> some View {
        ScrollView {
            content.onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height.fit(to: .content($0)) }
        }
        .scrollBounceBehavior(.basedOnSize)
        // The content's own margin clears the home indicator, and it is part of the measured height.
        .ignoresSafeArea(.container, edges: .bottom)
        .modifier(PocketIonSheetPresentation(height: height))
    }
}

/// How tall a full-height sheet gets: the window below the status bar. An app extension has no `UIApplication` to ask,
/// so this asks the window the sheet is in.
private struct PocketIonSheetRoomReader: UIViewRepresentable {
    let onChange: (CGFloat) -> Void

    func makeUIView(context: Context) -> Probe {
        let probe = Probe()
        probe.isUserInteractionEnabled = false
        probe.onChange = onChange
        return probe
    }

    func updateUIView(_ probe: Probe, context: Context) {
        probe.onChange = onChange
    }

    final class Probe: UIView {
        var onChange: ((CGFloat) -> Void)?
        private var reported: CGFloat?

        override func didMoveToWindow() {
            super.didMoveToWindow()
            report()
        }

        override func layoutSubviews() {
            super.layoutSubviews()
            report()
        }

        private func report() {
            guard let window else { return }
            let room = window.bounds.height - window.safeAreaInsets.top
            guard room > 0, room != reported else { return }
            reported = room
            // Not while SwiftUI is still updating the view this sits in.
            Task { @MainActor [weak self] in self?.onChange?(room) }
        }
    }
}
