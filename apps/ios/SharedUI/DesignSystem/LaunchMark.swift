import AntigravityData
import SwiftUI

/// Coordinate spaces of the launch.
public enum LaunchSpace {
    /// The part of a list that can be seen. Marks outside of it get no ion.
    public static let viewport = "launch-viewport"
}

extension View {
    /// A mark on Home that an ion of the launch turns into: it is not there until its ion has arrived.
    /// `color`: nil for the ring of a computer that the phone still tries.
    /// `order`: 0 is the computer's, then the rows from the top; nil never gets an ion, like a row in a sheet.
    public func launchMark(color: Color?, order: Int?, kind: LaunchMarkKind) -> some View {
        modifier(LaunchMarkModifier(color: color, order: order, kind: kind))
    }
}

private struct LaunchMarkModifier: ViewModifier {
    @Environment(LaunchMotion.self) private var launch: LaunchMotion?
    @Environment(\.colorScheme) private var colorScheme
    @State private var place = LaunchMarkPlace()
    @State private var scale: CGFloat = 1

    let color: Color?
    let order: Int?
    let kind: LaunchMarkKind

    private struct Look: Equatable {
        let order: Int
        let kind: LaunchMarkKind
        let tint: LaunchTint
    }

    func body(content: Content) -> some View {
        let isMeasured = order != nil && launch?.isWaiting == true
        let flight = order == nil ? nil : launch?.flight
        let ion = flight?.ions.first(where: { $0.owner == place.owner })
        // Rows are drawn again and again, and only the launch asks for their colors.
        let look = isMeasured || ion != nil ? order.map { Look(order: $0, kind: kind, tint: tint) } : nil

        content
            .scaleEffect(scale)
            .task(id: ion?.landsAt) { await animateLanding(ion: ion, flight: flight) }
            .onGeometryChange(for: CGPoint?.self) { proxy in
                isMeasured ? Self.middle(in: proxy) : nil
            } action: { middle in
                // From go on the page is scaled, and the mark belongs where it was.
                guard isMeasured else { return }
                place.middle = middle
                report(look)
            }
            .onChange(of: look) { _, look in report(look) }
            .onDisappear { launch?.withdraw(owner: place.owner) }
    }

    /// Drives the mark's landing with standard Core Animation springs/curves so zero main-thread work runs per frame.
    @MainActor
    private func animateLanding(ion: LaunchFlight.Ion?, flight: LaunchFlight?) async {
        guard let ion, let flight else {
            if scale != 1 {
                var tx = Transaction()
                tx.disablesAnimations = true
                withTransaction(tx) { scale = 1 }
            }
            return
        }
        let targetAt = flight.goAt + (ion.landsAt - flight.go)
        let delay = targetAt - ProcessInfo.processInfo.systemUptime
        if delay > 0 {
            var tx = Transaction()
            tx.disablesAnimations = true
            withTransaction(tx) { scale = 0.001 }
            do {
                try await Task.sleep(for: .seconds(delay))
            } catch {
                var reset = Transaction()
                reset.disablesAnimations = true
                withTransaction(reset) { scale = 1 }
                return
            }
        }
        guard !Task.isCancelled else { return }
        switch ion.kind {
        case .icon:
            var snap = Transaction()
            snap.disablesAnimations = true
            withTransaction(snap) { scale = CGFloat(PocketIonSpec.Motion.Launch.iconScale) }
            await Task.yield()
            guard !Task.isCancelled else { return }
            withAnimation(
                .spring(
                    response: PocketIonSpec.Motion.Spring.iconResponse,
                    dampingFraction: PocketIonSpec.Motion.Spring.iconDamping
                )
            ) {
                scale = 1
            }
        case .dot:
            var snap = Transaction()
            snap.disablesAnimations = true
            withTransaction(snap) { scale = 1 }
            await Task.yield()
            guard !Task.isCancelled else { return }
            let half = PocketIonSpec.Motion.Launch.swellTime / 2
            withAnimation(.easeOut(duration: half)) {
                scale = CGFloat(PocketIonSpec.Motion.Launch.swell)
            }
            try? await Task.sleep(for: .seconds(half))
            guard !Task.isCancelled else { return }
            withAnimation(.easeIn(duration: half)) {
                scale = 1
            }
        }
    }

    private func report(_ look: Look?) {
        guard let launch else { return }
        guard let look, let middle = place.middle else {
            launch.withdraw(owner: place.owner)
            return
        }
        launch.report(
            LaunchMark(order: look.order, x: middle.x, y: middle.y, kind: look.kind),
            tint: look.tint,
            owner: place.owner
        )
    }

    private var tint: LaunchTint {
        guard let color else { return .ring }
        var environment = EnvironmentValues()
        environment.colorScheme = colorScheme
        let shown = color.resolve(in: environment)
        return .own(
            red: Double(shown.red),
            green: Double(shown.green),
            blue: Double(shown.blue),
            opacity: Double(shown.opacity)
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

extension Animation {
    /// `LaunchPlan.badgeTurn`, for a turn of one round, run off-main by Core Animation.
    public static func launchBadge(_ flight: LaunchFlight) -> Animation {
        let c = PocketIonSpec.Motion.Curve.settle
        let delay = max(0, (flight.goAt + PocketIonSpec.Motion.Launch.badgeAfter) - ProcessInfo.processInfo.systemUptime)
        return Animation.timingCurve(c[0], c[1], c[2], c[3], duration: PocketIonSpec.Motion.Launch.badge)
            .delay(delay)
    }
}
