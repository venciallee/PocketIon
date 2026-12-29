import AntigravityData
import SwiftUI
import UIKit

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
public struct PocketIonSheetStack<Route: Hashable, Frame: View, Destination: View>: View {
    @Environment(\.isPresented) private var isPresented

    @Binding private var path: [Route]
    private let frame: Frame
    private let destination: (Route) -> Destination

    @State private var height: PocketIonSheetHeight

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
        NavigationStack(path: $path) {
            frame
                .toolbar(.hidden, for: .navigationBar)
                .environment(\.pocketIonSheetPlace, .first(height, isNativeSheet: isPresented))
                .navigationDestination(for: Route.self) { route in
                    destination(route)
                        // Every page brings its own Back. Without this the system puts a second one above it.
                        .toolbar(.hidden, for: .navigationBar)
                        .background { SheetSwipeBack().accessibilityHidden(true) }
                        .environment(\.pocketIonSheetPlace, .deeper(height, route: route, isNativeSheet: isPresented))
                }
        }
        // Also when it opens on a page deeper inside.
        .onChange(of: path, initial: true) { _, path in
            height.keepPages(path.map(AnyHashable.init))
            if !path.isEmpty { height.openFully() }
        }
        .modifier(PocketIonSheetPresentation(height: height))
    }
}

/// Without its bar the system also turns off the swipe from the edge. This keeps it for as long as the page is there.
private struct SheetSwipeBack: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> Controller { Controller() }

    func updateUIViewController(_ controller: Controller, context: Context) {}

    final class Controller: UIViewController, UIGestureRecognizerDelegate {
        private weak var systemsDelegate: UIGestureRecognizerDelegate?

        override func viewDidAppear(_ animated: Bool) {
            super.viewDidAppear(animated)
            guard let swipe = navigationController?.interactivePopGestureRecognizer, swipe.delegate !== self else { return }
            systemsDelegate = swipe.delegate
            swipe.delegate = self
            swipe.isEnabled = true
        }

        override func viewWillDisappear(_ animated: Bool) {
            super.viewWillDisappear(animated)
            guard let swipe = navigationController?.interactivePopGestureRecognizer, swipe.delegate === self else { return }
            swipe.delegate = systemsDelegate
        }

        /// On the first page a swipe would have nowhere to go, and the stack would hang.
        func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
            (navigationController?.viewControllers.count ?? 0) > 1
        }
    }
}
