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
public struct PocketIonSheetStack<Route: Hashable, Frame: View, Destination: View>: View {
    @Environment(\.isPresented) private var isPresented

    @Binding private var path: [Route]
    private let frame: Frame
    private let destination: (Route) -> Destination

    @State private var height = PocketIonSheetHeight()

    public init(
        path: Binding<[Route]>,
        @ViewBuilder frame: () -> Frame,
        @ViewBuilder destination: @escaping (Route) -> Destination
    ) {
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
