import SwiftUI

extension View {
    /// Follows a finger beside the button it is on. Tells apart whether it was lifted or the system took it away: a call,
    /// the wrist that goes down.
    func watchTouch(
        onMove: @escaping (DragGesture.Value) -> Void,
        onLift: @escaping (DragGesture.Value) -> Void,
        onLoss: @escaping () -> Void
    ) -> some View {
        modifier(WatchTouchModifier(onMove: onMove, onLift: onLift, onLoss: onLoss))
    }
}

private struct WatchTouchModifier: ViewModifier {
    let onMove: (DragGesture.Value) -> Void
    let onLift: (DragGesture.Value) -> Void
    let onLoss: () -> Void
    @GestureState private var isDown = false
    @State private var isOpen = false

    func body(content: Content) -> some View {
        content
            .simultaneousGesture(
                DragGesture(minimumDistance: 0)
                    .updating($isDown) { _, isDown, _ in isDown = true }
                    .onChanged { value in
                        isOpen = true
                        onMove(value)
                    }
                    .onEnded { value in
                        isOpen = false
                        onLift(value)
                    }
            )
            .onChange(of: isDown) { _, isDown in
                guard !isDown, isOpen else { return }
                isOpen = false
                onLoss()
            }
    }
}
