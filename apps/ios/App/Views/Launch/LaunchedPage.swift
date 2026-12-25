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

    let page: LaunchPage
    let isDataReady: Bool

    func body(content: Content) -> some View {
        let flight = launch?.flight

        content
            .coordinateSpace(.named(LaunchSpace.page))
            .onGeometryChange(for: CGRect.self) { proxy in
                let edges = proxy.safeAreaInsets
                return CGRect(
                    x: -edges.leading,
                    y: -edges.top,
                    width: proxy.size.width + edges.leading + edges.trailing,
                    height: proxy.size.height + edges.top + edges.bottom
                )
            } action: { screen in
                launch?.measured(
                    screen: screen,
                    startRadius: LaunchPicture.ringRadius,
                    startLine: LaunchPicture.ringLine
                )
            }
            .launchAnimated(flight) { LaunchedPageScale(flight: flight, sinceGo: $0) }
            .onChange(of: page) { _, page in launch?.pageChanged(to: page) }
            .onChange(of: isDataReady, initial: true) { _, isReady in
                guard isReady, let launch, launch.isWaiting else { return }
                // One frame later Home has its lists, and its marks are where they stay.
                LaunchFrame.next { launch.dataReady() }
            }
    }
}

nonisolated private struct LaunchedPageScale: GeometryEffect {
    let flight: LaunchFlight?
    var sinceGo: Double

    var animatableData: Double {
        get { sinceGo }
        set { sinceGo = newValue }
    }

    func effectValue(size: CGSize) -> ProjectionTransform {
        guard let flight else { return ProjectionTransform() }
        let scale = LaunchPlan.homeScale(sinceGo)
        return ProjectionTransform(
            CGAffineTransform(translationX: flight.middle.x, y: flight.middle.y)
                .scaledBy(x: scale, y: scale)
                .translatedBy(x: -flight.middle.x, y: -flight.middle.y)
        )
    }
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

    var body: some View {
        let isTurning = launch?.flight != nil
        LaunchTurningBadge(size: size, cornerRadius: cornerRadius, isTurning: isTurning, sinceGo: isTurning ? LaunchPlan.done : 0)
            .animation(isTurning ? .linear(duration: LaunchPlan.done) : nil, value: isTurning)
    }
}

nonisolated private struct LaunchTurningBadge: View, Animatable {
    let size: CGFloat
    let cornerRadius: CGFloat
    let isTurning: Bool
    var sinceGo: Double

    var animatableData: Double {
        get { sinceGo }
        set { sinceGo = newValue }
    }

    @MainActor
    var body: some View {
        AntigravityBrandVectorBadge(
            size: size,
            cornerRadius: cornerRadius,
            ringRotation: .degrees(isTurning ? LaunchPlan.badgeTurn(sinceGo) : 0)
        )
    }
}
