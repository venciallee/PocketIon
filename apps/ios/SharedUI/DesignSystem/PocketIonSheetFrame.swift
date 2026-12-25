import SwiftUI

// The inner layer of a sheet: the header, what scrolls and what stays at the bottom, and the one place that sets how
// high the sheet is. `PocketIonModalSheet` and `PocketIonTitledSheet` draw through it.

struct PocketIonSheetMeasures: Equatable {
    /// The header with the margin above it.
    var header: CGFloat = 0
    var rows: CGFloat = 0
    var skeleton: CGFloat = 0
    /// What is pinned, with its margins.
    var pinned: CGFloat = 0
}

/// Header, middle and what is pinned, one under the other, on the sheet's surface.
struct PocketIonSheetFrame<Header: View, Middle: View, Pinned: View>: View {
    let isPage: Bool
    let isNativeSheet: Bool
    @Binding var measured: PocketIonSheetMeasures
    @ViewBuilder let header: Header
    @ViewBuilder let content: Middle
    @ViewBuilder let pinned: Pinned

    var body: some View {
        VStack(spacing: 0) {
            header
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { measured.header = $0 }

            content
                .frame(maxWidth: .infinity, maxHeight: .infinity)

            VStack(spacing: 0) { pinned }
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { measured.pinned = $0 }
        }
        .modifier(PocketIonSheetSurface(isPage: isPage, isNativeSheet: isNativeSheet))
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
                .padding(.top, PocketIonPopupSpec.underHeader)
                .padding(.bottom, bottomMargin)
        }
        .ignoresSafeArea(.container, edges: reachesBottomEdge ? .bottom : [])
        .antigravitySoftVerticalScrollEdges()
    }
}

// MARK: - How high the sheet is

enum PocketIonSheetFit: Equatable {
    case half
    /// Header, rows and what is pinned, together.
    case content(CGFloat)
    /// Empty and failed: the sheet stays as high as it was.
    case keep
}

/// How high a sheet is right now. One per sheet: a frame that stands alone has its own, the pages of a
/// `PocketIonSheetStack` share the stack's.
@MainActor
@Observable
final class PocketIonSheetHeight {
    var kind: PocketIonSheetKind
    /// Where the sheet stands. The grabber writes it too.
    var selection: PresentationDetent
    /// The system adds the home indicator's strip to a sheet's height.
    var homeIndicatorInset: CGFloat = 0
    /// Known once the sheet is in its window.
    var fullHeight: CGFloat?

    private var fit: PocketIonSheetFit = .half
    private var dirtyPages: Set<UUID> = []
    /// Something opened inside a sheet that doesn't grow by itself.
    private var isOpenedUp = false

    init(kind: PocketIonSheetKind = .list) {
        self.kind = kind
        self.selection = kind == .form ? .large : .medium
    }

    var isDirty: Bool { !dirtyPages.isEmpty }

    var isFull: Bool { kind == .form || selection == .large }

    func setDirty(_ isDirty: Bool, page: UUID) {
        guard isDirty != dirtyPages.contains(page) else { return }
        if isDirty { dirtyPages.insert(page) } else { dirtyPages.remove(page) }
    }

    func fit(to fit: PocketIonSheetFit) {
        guard fit != .keep, fit != self.fit else { return }
        self.fit = fit
    }

    func openFully() {
        guard selection != .large else { return }
        if kind == .list { selection = .large } else { isOpenedUp = true }
    }

    /// Where the sheet stands before anything made it go full.
    func resting(_ kind: PocketIonSheetKind) -> PresentationDetent {
        switch (kind, fit) {
        case (.form, _):
            .large
        case (.short, _) where isOpenedUp:
            .large
        case (.list, .content(let height)) where height < PocketIonPopupSpec.fittedMax:
            .height(height.rounded(.up))
        case (.short, .content(let height)):
            PocketIonFittedSheetPresentation.detent(
                contentHeight: height,
                homeIndicatorInset: homeIndicatorInset,
                fullHeight: fullHeight
            )
        default:
            .medium
        }
    }
}

/// Where a frame stands: alone in its sheet, or as a page of a stack.
enum PocketIonSheetPlace {
    case alone
    case first(PocketIonSheetHeight, isNativeSheet: Bool)
    case deeper(PocketIonSheetHeight, isNativeSheet: Bool)

    var height: PocketIonSheetHeight? {
        switch self {
        case .alone: nil
        case .first(let height, _), .deeper(let height, _): height
        }
    }

    var isNativeSheet: Bool? {
        switch self {
        case .alone: nil
        case .first(_, let isNativeSheet), .deeper(_, let isNativeSheet): isNativeSheet
        }
    }

    /// Only the first page decides how high the sheet opens. A page deeper inside finds it full.
    var isFirstPage: Bool {
        if case .deeper = self { return false }
        return true
    }
}

extension EnvironmentValues {
    @Entry var pocketIonSheetPlace: PocketIonSheetPlace = .alone
}

/// The one place that sets a sheet's height, grabber, background and corner.
struct PocketIonSheetPresentation: ViewModifier {
    @Bindable var height: PocketIonSheetHeight
    let kind: PocketIonSheetKind

    func body(content: Content) -> some View {
        let resting = height.resting(kind)
        content
            .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.bottom } action: { inset in
                // A keyboard counts as an inset too; only the home indicator's strip belongs here.
                guard inset <= PocketIonSpacing.s40 else { return }
                height.homeIndicatorInset = inset
            }
            .background {
                PocketIonSheetRoomReader { height.fullHeight = $0 }
                    .accessibilityHidden(true)
            }
            .modifier(
                AntigravityLiquidGlassSheetPresentationModifier(
                    detents: kind == .list ? [resting, .large] : [resting],
                    selection: $height.selection,
                    dragIndicator: kind == .list ? .visible : .hidden
                )
            )
            .onChange(of: resting, initial: true) { _, resting in
                // Keep the selection inside the set when the height that fits changes.
                if kind != .list || height.selection != .large { height.selection = resting }
            }
            .interactiveDismissDisabled(height.isDirty)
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
