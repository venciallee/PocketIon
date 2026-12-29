import AntigravityData
import SwiftUI

/// A sheet that goes deeper: tapping something opens it inside the same sheet, with Back at the left, instead of a second
/// sheet on top.
///
///     PocketIonSheetStack(path: $path) {
///         PocketIonModalSheet(.list, header: .title("Artifacts")) { … }
///     } destination: { route in
///         …
///     }
///
/// The first page says how high the sheet opens. The height is set out here, around the stack, because it has to survive
/// a push: as soon as something opens, the sheet goes full. The same goes for what was typed: a swipe doesn't close the
/// sheet while a page that is still open has something in it, also when another page covers it.
///
/// Renders directly in a lightweight `ZStack` instead of `NavigationStack` so opening a sheet on its first page never
/// pays `UINavigationController` / `UINavigationBar` / nested hosting layout cost on Frame 0.
public struct PocketIonSheetStack<Route: Hashable, Frame: View, Destination: View>: View {
    @Environment(\.isPresented) private var isPresented
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.layoutDirection) private var layoutDirection

    @Binding private var path: [Route]
    private let frame: Frame
    private let destination: (Route) -> Destination

    @State private var height: PocketIonSheetHeight
    @State private var swipeDragX: CGFloat = 0

    public init(
        _ kind: PocketIonSheetKind = .list,
        path: Binding<[Route]>,
        @ViewBuilder frame: () -> Frame,
        @ViewBuilder destination: @escaping (Route) -> Destination
    ) {
        self._height = State(initialValue: PocketIonSheetHeight(kind: kind))
        self._path = path
        self.frame = frame()
        self.destination = destination
    }

    public var body: some View {
        ZStack {
            frame
                .environment(\.pocketIonSheetPlace, .first(height, isNativeSheet: isPresented))
                .opacity(path.isEmpty ? 1 : 0)
                .allowsHitTesting(path.isEmpty)
                .accessibilityHidden(!path.isEmpty)

            ForEach(Array(path.enumerated()), id: \.offset) { index, route in
                let isTop = index == path.count - 1
                destination(route)
                    .environment(\.pocketIonSheetPlace, .deeper(height, route: route, isNativeSheet: isPresented))
                    .environment(\.pocketIonSheetPop, { popTop() })
                    .opacity(isTop ? 1 : 0)
                    .allowsHitTesting(isTop)
                    .accessibilityHidden(!isTop)
                    .offset(x: isTop ? swipeDragX : 0)
                    .transition(reduceMotion ? .opacity : .move(edge: .trailing))
                    .simultaneousGesture(isTop ? edgePopGesture : nil)
            }
        }
        .animation(stackAnimation, value: path)
        // Also when it opens on a page deeper inside.
        .onChange(of: path, initial: true) { _, path in
            height.keepPages(path.map(AnyHashable.init))
            if !path.isEmpty { height.openFully() }
        }
        .modifier(PocketIonSheetPresentation(height: height))
    }

    private var stackAnimation: Animation {
        reduceMotion
            ? .easeOut(duration: PocketIonPopupSpec.contentFade)
            : AntigravityMotion.sheetPresent(reduceMotion: false)
    }

    private func popTop() {
        guard !path.isEmpty else { return }
        swipeDragX = 0
        withAnimation(stackAnimation) {
            path.removeLast()
        }
    }

    /// Leading-edge horizontal swipe pops the top deeper page without installing a `UINavigationController`.
    private var edgePopGesture: some Gesture {
        DragGesture(minimumDistance: 14, coordinateSpace: .local)
            .onChanged { value in
                guard layoutDirection == .leftToRight, value.startLocation.x <= 36 else { return }
                let dx = value.translation.width
                guard dx > 0, dx > abs(value.translation.height) * 1.2 else { return }
                swipeDragX = dx
            }
            .onEnded { value in
                let dx = value.translation.width
                let predicted = value.predictedEndTranslation.width
                if swipeDragX > 0 && (dx >= 72 || predicted >= 140) {
                    popTop()
                } else if swipeDragX != 0 {
                    withAnimation(stackAnimation) {
                        swipeDragX = 0
                    }
                }
            }
    }
}
