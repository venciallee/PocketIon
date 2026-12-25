import AntigravityData
import SwiftUI

/// Coordinate spaces of the launch.
public enum LaunchSpace {
    /// The first page, before it is scaled.
    public static let page = "launch-page"
    /// The part of a list that can be seen. Marks outside of it get no ion.
    public static let viewport = "launch-viewport"
}

extension View {
    /// A mark on Home that an ion of the launch turns into: it is not there until its ion has arrived.
    /// `order`: 0 is the computer's, then the rows from the top; nil never gets an ion, like a row in a sheet.
    public func launchMark(color: Color, order: Int?, kind: LaunchMarkKind) -> some View {
        modifier(LaunchMarkModifier(color: color, order: order, kind: kind))
    }
}

private struct LaunchMarkModifier: ViewModifier {
    @Environment(LaunchMotion.self) private var launch: LaunchMotion?
    @Environment(\.colorScheme) private var colorScheme
    @State private var place = LaunchMarkPlace()

    let color: Color
    let order: Int?
    let kind: LaunchMarkKind

    private struct Look: Equatable {
        let order: Int?
        let kind: LaunchMarkKind
        let tint: LaunchTint
    }

    func body(content: Content) -> some View {
        let isMeasured = order != nil && launch?.isWaiting == true
        let flight = order == nil ? nil : launch?.flight
        let look = Look(order: order, kind: kind, tint: tint)

        content
            .launchAnimated(flight) { LaunchMarkEffect(flight: flight, owner: place.owner, sinceGo: $0) }
            .onGeometryChange(for: CGPoint?.self) { proxy in
                isMeasured ? Self.middle(in: proxy) : nil
            } action: { middle in
                place.middle = middle
                report(look)
            }
            .onChange(of: look) { _, look in report(look) }
            .onDisappear { launch?.withdraw(owner: place.owner) }
    }

    private func report(_ look: Look) {
        guard let launch else { return }
        guard let order = look.order, let middle = place.middle else {
            launch.withdraw(owner: place.owner)
            return
        }
        launch.report(
            LaunchMark(order: order, x: middle.x, y: middle.y, kind: look.kind),
            tint: look.tint,
            owner: place.owner
        )
    }

    private var tint: LaunchTint {
        var environment = EnvironmentValues()
        environment.colorScheme = colorScheme
        let color = color.resolve(in: environment)
        return LaunchTint(
            red: Double(color.red),
            green: Double(color.green),
            blue: Double(color.blue),
            opacity: Double(color.opacity)
        )
    }

    nonisolated private static func middle(in proxy: GeometryProxy) -> CGPoint? {
        let bounds = CGRect(origin: .zero, size: proxy.size)
        if let viewport = proxy.bounds(of: .named(LaunchSpace.viewport)),
           !viewport.contains(CGPoint(x: bounds.midX, y: bounds.midY)) {
            return nil
        }
        let frame = proxy.frame(in: .named(LaunchSpace.page))
        return CGPoint(x: frame.midX, y: frame.midY)
    }
}

@MainActor
private final class LaunchMarkPlace {
    let owner = UUID()
    var middle: CGPoint?
}

nonisolated private struct LaunchMarkEffect: ViewModifier, Animatable {
    let flight: LaunchFlight?
    let owner: UUID
    var sinceGo: Double

    var animatableData: Double {
        get { sinceGo }
        set { sinceGo = newValue }
    }

    @MainActor
    func body(content: Content) -> some View {
        let scale = flight?.markScale(of: owner, sinceGo: sinceGo) ?? 1
        content
            .scaleEffect(scale)
            .opacity(scale > 0 ? 1 : 0)
    }
}

extension View {
    /// Runs `effect` with the seconds since go, while there is a flight. Without one it is still, at once.
    public func launchAnimated<Effect: ViewModifier>(
        _ flight: LaunchFlight?,
        effect: @escaping (Double) -> Effect
    ) -> some View {
        animation(flight == nil ? nil : .linear(duration: LaunchPlan.done)) { content in
            content.modifier(effect(flight == nil ? 0 : LaunchPlan.done))
        }
    }
}
