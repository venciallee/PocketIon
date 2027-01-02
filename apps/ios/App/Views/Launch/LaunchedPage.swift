import AntigravityData
import SwiftUI
import UIKit

extension View {
    /// The first page of the app under the launch picture: tells the launch what it has to know, and grows out of the
    /// middle of the screen when the ring opens it. Nothing inside it moves.
    func launchedPage(_ page: LaunchPage, isDataReady: Bool) -> some View {
        modifier(LaunchedPageModifier(page: page, isDataReady: isDataReady))
    }
}

private struct LaunchedPageModifier: ViewModifier {
    @Environment(LaunchMotion.self) private var launch: LaunchMotion?
    @State private var scale: CGFloat = 1
    @State private var anchor: UnitPoint = .center
    @State private var pageSizeBox = LaunchedPageSizeBox()

    let page: LaunchPage
    let isDataReady: Bool

    nonisolated private struct Place: Equatable, Sendable {
        let screen: CGRect
        let origin: CGPoint
        let size: CGSize
    }

    func body(content: Content) -> some View {
        let flight = launch?.flight
        // In the window, like the marks, and like them only until go: from then on the page is scaled.
        let isMeasured = launch?.isWaiting == true

        content
            .onGeometryChange(for: Place?.self) { proxy in
                guard isMeasured else { return nil }
                let page = proxy.frame(in: .global)
                let edges = proxy.safeAreaInsets
                return Place(
                    screen: CGRect(
                        x: page.minX - edges.leading,
                        y: page.minY - edges.top,
                        width: page.width + edges.leading + edges.trailing,
                        height: page.height + edges.top + edges.bottom
                    ),
                    origin: page.origin,
                    size: page.size
                )
            } action: { place in
                guard let place else { return }
                pageSizeBox.size = place.size
                launch?.measured(
                    screen: place.screen,
                    origin: place.origin,
                    startRadius: LaunchPicture.ringRadius,
                    startLine: LaunchPicture.ringLine
                )
            }
            .scaleEffect(scale, anchor: anchor)
            .task(id: flight?.goAt) { await animateHomeScale(flight: flight) }
            .onChange(of: page) { _, page in launch?.pageChanged(to: page) }
            .onChange(of: isDataReady, initial: true) { _, isReady in
                guard isReady, let launch, launch.isWaiting else { return }
                // One frame later Home has its lists, and its marks are where they stay.
                LaunchFrame.next { launch.dataReady() }
            }
    }

    /// Runs the Home scale-in via native Core Animation spring so the main thread does zero work per frame.
    @MainActor
    private func animateHomeScale(flight: LaunchFlight?) async {
        guard let flight else {
            if scale != 1 {
                var tx = Transaction()
                tx.disablesAnimations = true
                withTransaction(tx) { scale = 1 }
            }
            return
        }
        let size = pageSizeBox.size
        let nextAnchor = size.width > 0 && size.height > 0
            ? UnitPoint(x: flight.middle.x / size.width, y: flight.middle.y / size.height)
            : .center
        var snap = Transaction()
        snap.disablesAnimations = true
        withTransaction(snap) {
            anchor = nextAnchor
            scale = CGFloat(PocketIonSpec.Motion.Launch.homeScale)
        }
        await Task.yield()
        guard !Task.isCancelled else { return }
        let delay = max(0, (flight.goAt + PocketIonSpec.Motion.Launch.homeAfter) - ProcessInfo.processInfo.systemUptime)
        withAnimation(
            .spring(
                response: PocketIonSpec.Motion.Spring.homeResponse,
                dampingFraction: PocketIonSpec.Motion.Spring.homeDamping
            )
            .delay(delay)
        ) {
            scale = 1
        }
    }
}

@MainActor
private final class LaunchedPageSizeBox {
    var size: CGSize = .zero
}

/// Calls once, with the next frame.
@MainActor
final class LaunchFrame: NSObject {
    private let call: @MainActor () -> Void

    static func next(_ call: @escaping @MainActor () -> Void) {
        let frame = LaunchFrame(call)
        // The link holds its target until it is stopped.
        CADisplayLink(target: frame, selector: #selector(tick)).add(to: .main, forMode: .common)
    }

    private init(_ call: @escaping @MainActor () -> Void) {
        self.call = call
    }

    @objc private func tick(_ link: CADisplayLink) {
        link.invalidate()
        call()
    }
}

/// The mark over Home's greeting. Its ring comes round into its place while the launch's ring opens the page.
struct LaunchedBadge: View {
    @Environment(LaunchMotion.self) private var launch: LaunchMotion?

    let size: CGFloat
    let cornerRadius: CGFloat
    var isTurnEnabled: Bool = true

    var body: some View {
        // One whole round: where it begins and ends it looks the same, so it can stop at any time.
        let flight = isTurnEnabled ? launch?.flight : nil
        let isTurning = flight != nil
        AntigravityBrandVectorBadge(
            size: size,
            cornerRadius: cornerRadius,
            ringRotation: .degrees(isTurning ? 360 : 0)
        )
        .animation(flight.map(Animation.launchBadge), value: isTurning)
    }
}
