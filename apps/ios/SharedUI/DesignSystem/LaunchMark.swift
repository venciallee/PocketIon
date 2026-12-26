import AntigravityData
import SwiftUI

/// Coordinate spaces of the launch.
public enum LaunchSpace {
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

    /// In the window, and only asked for until go, while Home has its full size. A space with a name round all of the app
    /// is not known inside a `NavigationStack`: SwiftUI takes the window's without a word.
    nonisolated private static func middle(in proxy: GeometryProxy) -> CGPoint? {
        let bounds = CGRect(origin: .zero, size: proxy.size)
        if let viewport = proxy.bounds(of: .named(LaunchSpace.viewport)),
           !viewport.contains(CGPoint(x: bounds.midX, y: bounds.midY)) {
            return nil
        }
        let frame = proxy.frame(in: .global)
        return CGPoint(x: frame.midX, y: frame.midY)
    }
}

@MainActor
private final class LaunchMarkPlace {
    let owner = UUID()
    var middle: CGPoint?
}

/// A mark before, while and after its ion turns into it; nothing of it shows before. A geometry effect, not a scale and an
/// opacity in a body: those would be animated once more by themselves, and wait for the main thread with every frame.
nonisolated private struct LaunchMarkEffect: GeometryEffect {
    let flight: LaunchFlight?
    let owner: UUID
    var sinceGo: Double

    var animatableData: Double {
        get { sinceGo }
        set { sinceGo = newValue }
    }

    func effectValue(size: CGSize) -> ProjectionTransform {
        guard let flight else { return ProjectionTransform() }
        return ProjectionTransform(
            LaunchPlan.scaling(
                by: flight.markScale(of: owner, sinceGo: sinceGo),
                around: CGPoint(x: size.width / 2, y: size.height / 2)
            )
        )
    }
}

extension View {
    /// Runs `effect` with the seconds since go, while there is a flight. Without one it is still, at once.
    /// Only for effects without a body: whatever is animated inside of one would be animated twice.
    public func launchAnimated<Effect: GeometryEffect>(
        _ flight: LaunchFlight?,
        effect: @escaping (Double) -> Effect
    ) -> some View {
        animation(flight.map { Animation(LaunchClock(goAt: $0.goAt)) }) { content in
            content.modifier(effect(flight == nil ? 0 : LaunchPlan.done))
        }
    }
}

/// Runs evenly from go to the end, on the clock of the ring. SwiftUI counts from the first frame it has ready, and at a
/// cold start that one comes late: Home would lag behind its ring.
nonisolated private struct LaunchClock: CustomAnimation {
    /// On the clock of Core Animation.
    let goAt: Double

    private struct Began: AnimationStateKey {
        static let defaultValue: Double? = nil
    }

    func animate<V: VectorArithmetic>(value: V, time: TimeInterval, context: inout AnimationContext<V>) -> V? {
        // Asked for once: from then on SwiftUI's own time is that of the frame it draws.
        let began = context.state[Began.self] ?? ProcessInfo.processInfo.systemUptime - time
        context.state[Began.self] = began
        let progress = LaunchPlan.progress(at: began + time, goAt: goAt)
        return progress < 1 ? value.scaled(by: progress) : nil
    }
}
