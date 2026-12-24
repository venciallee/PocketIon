import SwiftUI
#if canImport(UIKit) && os(iOS)
import UIKit
#endif

/// Pure geometry and animation metrics for the version-adaptive pull-to-refresh orb.
/// Kept deterministic and side-effect-free for unit testing and zero-jank scroll updates.
public enum AntigravityPullToRefreshMetrics {
    /// Pull distance (in pt) at which the indicator reaches full threshold tension (`progress == 1.0`).
    public static let triggerHeight: CGFloat = 60.0

    /// Maximum rubber-band over-pull normalized progress.
    public static let maxProgress: CGFloat = 1.35

    /// Room a running refresh keeps open above the content.
    public static let restingHeight: CGFloat = 60.0

    /// Centre of the orb in the coordinates of the list: the middle of the room that a refresh opens above the
    /// content. A list that keeps more room than that above its content gives `visibleTop`, the edge its header
    /// ends at; the orb then stays under the header instead of next to the content.
    public static func orbCenterY(contentTop: CGFloat, visibleTop: CGFloat?) -> CGFloat {
        let aboveContent = contentTop - restingHeight / 2
        guard let visibleTop else { return aboveContent }
        return min(aboveContent, visibleTop + restingHeight / 2)
    }

    /// Normalizes a raw pull distance (in pt) into `[0, maxProgress]`.
    public static func progress(forPullDistance distance: CGFloat) -> CGFloat {
        guard distance > 0 else { return 0 }
        return min(max(distance / triggerHeight, 0), maxProgress)
    }

    /// Smooth opacity ramp so the orb emerges gracefully without popping at 1pt overscroll.
    public static func orbOpacity(progress: CGFloat, isRefreshing: Bool) -> Double {
        if isRefreshing { return 1.0 }
        let clamped = min(max((progress - 0.06) / 0.34, 0), 1)
        return Double(clamped)
    }

    /// Elastic scale curve: grows smoothly to `1.0`, pops gently to `1.06` past threshold.
    public static func orbScale(
        progress: CGFloat,
        isRefreshing: Bool,
        reduceMotion: Bool
    ) -> CGFloat {
        if reduceMotion { return 1.0 }
        if isRefreshing { return 1.0 }
        let clamped = min(max(progress, 0), maxProgress)
        if clamped < 1.0 {
            return 0.72 + 0.28 * clamped
        }
        let overPull = min(clamped - 1.0, 0.35) / 0.35
        return 1.0 + 0.06 * overPull
    }

    /// Leading arc sweep fraction (`0...1`) while pulling vs refreshing.
    public static func arcSweep(progress: CGFloat, isRefreshing: Bool) -> CGFloat {
        if isRefreshing { return 0.68 }
        let clamped = min(max(progress, 0), 1.0)
        return 0.10 + 0.68 * clamped
    }

    /// Organic rotation angle (in degrees) driven by pull distance.
    public static func pullRotationDegrees(progress: CGFloat) -> Double {
        -90.0 + Double(min(max(progress, 0), maxProgress)) * 210.0
    }
}

/// Platform-native circular pull-to-refresh orb matching PocketAntigravity's floating chrome language
/// (`AntigravityBackButton` & `AntigravityScrollToBottomButton`):
/// - **iOS 26+**: Native Liquid Glass (`glassEffect(.regular.tint(...), in: Circle())`) with smoked
///   obsidian dark-mode anchoring and airy light-mode refraction.
/// - **iOS 18–25**: Frosted `.ultraThinMaterial` orb with specular top-to-bottom hairline rim and soft shadow.
/// - **Reduce Transparency / Reduce Motion**: Clean solid elevated surface and static arc fallback.
public struct AntigravityPullToRefreshOrbView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public var progress: CGFloat
    public var isRefreshing: Bool
    public var isAnimated: Bool
    public var diameter: CGFloat

    public init(
        progress: CGFloat,
        isRefreshing: Bool,
        isAnimated: Bool = true,
        diameter: CGFloat = 40
    ) {
        self.progress = progress
        self.isRefreshing = isRefreshing
        self.isAnimated = isAnimated
        self.diameter = diameter
    }

    private var isThresholdReached: Bool {
        isRefreshing || progress >= 0.92
    }

    private var activeStrokeColor: Color {
        isThresholdReached ? AntigravityTheme.brandRingStroke : AntigravityTheme.inkSecondary
    }

    public var body: some View {
        let opacity = AntigravityPullToRefreshMetrics.orbOpacity(
            progress: progress,
            isRefreshing: isRefreshing
        )
        let scale = AntigravityPullToRefreshMetrics.orbScale(
            progress: progress,
            isRefreshing: isRefreshing,
            reduceMotion: reduceMotion
        )

        ZStack {
            if isRefreshing {
                refreshingArc
            } else {
                pullingArc
            }
        }
        .frame(width: diameter, height: diameter)
        .antigravityLiquidGlass(in: Circle(), isInteractive: false)
        .scaleEffect(scale)
        .opacity(opacity)
        .animation(AntigravityMotion.pressFeedback(reduceMotion: reduceMotion), value: isRefreshing)
        .animation(AntigravityMotion.stateTint(reduceMotion: reduceMotion), value: isThresholdReached)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(isRefreshing ? "Refreshing" : "Pull to refresh")
        .accessibilityIdentifier("antigravity-pull-refresh-orb")
    }

    private var pullingArc: some View {
        let sweep = AntigravityPullToRefreshMetrics.arcSweep(progress: progress, isRefreshing: false)
        let angle = AntigravityPullToRefreshMetrics.pullRotationDegrees(progress: progress)
        return ZStack {
            Circle()
                .stroke(AntigravityTheme.ringTrack, lineWidth: 2.0)
                .frame(width: 18, height: 18)

            Circle()
                .trim(from: 0.0, to: sweep)
                .stroke(
                    activeStrokeColor,
                    style: StrokeStyle(lineWidth: 2.1, lineCap: .round)
                )
                .frame(width: 18, height: 18)
                .rotationEffect(.degrees(angle))
        }
    }

    @ViewBuilder
    private var refreshingArc: some View {
        if isAnimated && !reduceMotion {
            AntigravitySpinningRefreshArcView()
        } else {
            AntigravityRunningArcIndicatorView(
                isAnimated: isAnimated,
                size: 18,
                tint: AntigravityTheme.brandRingStroke
            )
        }
    }
}

/// GPU-driven repeating brand-ring rotation + breathing arc for the pull-to-refresh orb (Board 154).
/// Avoids 60Hz `TimelineView` SwiftUI graph & Liquid Glass relayout churn on the Main Thread.
private struct AntigravitySpinningRefreshArcView: View {
    @State private var isSpinning: Bool = false

    var body: some View {
        #if canImport(UIKit) && os(iOS)
        CoreAnimationRotatingArcView(
            size: 18,
            trackColor: AntigravityTheme.brandRingTrack,
            trackWidth: 2.0,
            arcColor: AntigravityTheme.brandRingStroke,
            arcWidth: 2.0,
            arcFraction: CGFloat(PocketIonMotionSpec.ringArcMaxFraction),
            startAngleDegrees: -90.0,
            duration: PocketIonMotionSpec.ringRotateDuration,
            variableSweep: true,
            breatheDuration: PocketIonMotionSpec.ringArcBreatheDuration,
            minArcFraction: CGFloat(PocketIonMotionSpec.ringArcMinFraction),
            maxArcFraction: CGFloat(PocketIonMotionSpec.ringArcMaxFraction)
        )
        .frame(width: 18, height: 18)
        #else
        ZStack {
            Circle()
                .stroke(AntigravityTheme.brandRingTrack, lineWidth: 2.0)
                .frame(width: 18, height: 18)

            Circle()
                .trim(from: 0.0, to: CGFloat(PocketIonMotionSpec.ringArcMaxFraction))
                .stroke(
                    AntigravityTheme.brandRingStroke,
                    style: StrokeStyle(lineWidth: 2.0, lineCap: .round)
                )
                .frame(width: 18, height: 18)
                .animation(AntigravityMotion.ringRotate(reduceMotion: false)) { content in
                    content.rotationEffect(.degrees(isSpinning ? 270.0 : -90.0))
                }
        }
        .task {
            isSpinning = true
        }
        #endif
    }
}

#if canImport(UIKit) && os(iOS)
@MainActor
@Observable
private final class AntigravityRefreshVisualState {
    var progress: CGFloat = 0
    var isRefreshing: Bool = false
    var isVisible: Bool = false
}

private struct AntigravityPullToRefreshOrbHostView: View {
    var state: AntigravityRefreshVisualState

    var body: some View {
        if state.isVisible || state.isRefreshing {
            AntigravityPullToRefreshOrbView(
                progress: state.progress,
                isRefreshing: state.isRefreshing
            )
        } else {
            Color.clear
                .frame(width: 40, height: 40)
        }
    }
}

/// Shows the orb of one list and keeps it above the content.
///
/// The orb is a subview of the scroll view, not of the `UIRefreshControl`. The control changes its own height while
/// it is pulled and let go, and does not report every change: an orb placed in it stayed where the pull had ended,
/// half under the content. Above the content its place is fixed.
@MainActor
private final class AntigravityRefreshOrbPresenter {
    /// Where the content starts, for a list that keeps the room of its header inside the content.
    var contentTop: CGFloat = 0 {
        didSet { if contentTop != oldValue { update() } }
    }

    /// Room of the header above a list whose content may start lower than right under it.
    var visibleTopInset: CGFloat? {
        didSet { if visibleTopInset != oldValue { update() } }
    }

    /// The list can be pulled, but nothing would be refreshed.
    var isSuppressed: Bool = false {
        didSet { if isSuppressed != oldValue { update() } }
    }

    private static let canvasSize: CGFloat = 56

    private let visualState = AntigravityRefreshVisualState()
    private var host: UIHostingController<AntigravityPullToRefreshOrbHostView>?
    private weak var scrollView: UIScrollView?
    private weak var refreshControl: UIRefreshControl?
    private var offsetObservation: NSKeyValueObservation?
    private var hasTriggeredThresholdHaptic = false
    private var isSettledReadScheduled = false

    func attach(to scrollView: UIScrollView, refreshControl: UIRefreshControl) {
        if self.scrollView === scrollView, self.refreshControl === refreshControl {
            update()
            return
        }
        detach()
        self.scrollView = scrollView
        self.refreshControl = refreshControl
        refreshControl.tintColor = .clear
        refreshControl.backgroundColor = .clear

        let host = UIHostingController(rootView: AntigravityPullToRefreshOrbHostView(state: visualState))
        host.view.backgroundColor = .clear
        host.view.isOpaque = false
        host.view.isUserInteractionEnabled = false
        host.view.clipsToBounds = false
        host.safeAreaRegions = []
        scrollView.insertSubview(host.view, at: 0)
        self.host = host

        offsetObservation = scrollView.observe(\.contentOffset, options: [.new]) { [weak self] _, _ in
            guard let self else { return }
            MainActor.assumeIsolated { self.offsetDidChange() }
        }
        place()
        hideNativeSpinner()
        update()
    }

    func detach() {
        offsetObservation?.invalidate()
        offsetObservation = nil
        host?.view.removeFromSuperview()
        host = nil
        scrollView = nil
        refreshControl = nil
        visualState.isRefreshing = false
        visualState.isVisible = false
        visualState.progress = 0
        hasTriggeredThresholdHaptic = false
    }

    private func offsetDidChange() {
        update()
        // The control may still say that it refreshes while the list already goes back.
        guard visualState.isVisible, !isSettledReadScheduled else { return }
        isSettledReadScheduled = true
        Task { @MainActor [weak self] in
            guard let self else { return }
            self.isSettledReadScheduled = false
            self.update()
        }
    }

    func update() {
        guard let scrollView, let refreshControl, host != nil else { return }
        let isRefreshing = refreshControl.isRefreshing && !isSuppressed
        let pullDistance = isRefreshing
            ? AntigravityPullToRefreshMetrics.restingHeight
            : max(0, -(scrollView.contentOffset.y + scrollView.adjustedContentInset.top))
        let isVisible = isRefreshing || (pullDistance > 2 && !isSuppressed)
        // Ordinary scrolling ends here.
        guard isVisible || visualState.isVisible else { return }

        let progress = AntigravityPullToRefreshMetrics.progress(forPullDistance: isVisible ? pullDistance : 0)
        if isVisible {
            hideNativeSpinner()
            place()
        }
        if !isRefreshing, isVisible, progress >= 1, !hasTriggeredThresholdHaptic {
            hasTriggeredThresholdHaptic = true
            AntigravityHaptics.lightImpact()
        } else if !isRefreshing, pullDistance <= 4 {
            hasTriggeredThresholdHaptic = false
        }

        if visualState.isRefreshing != isRefreshing {
            visualState.isRefreshing = isRefreshing
        }
        if visualState.isVisible != isVisible {
            visualState.isVisible = isVisible
        }
        if abs(visualState.progress - progress) > 0.005 {
            visualState.progress = progress
        }
    }

    private func place() {
        guard let scrollView, let view = host?.view else { return }
        let size = Self.canvasSize
        let centerY = AntigravityPullToRefreshMetrics.orbCenterY(
            contentTop: contentTop,
            visibleTop: visibleTopInset.map { scrollView.contentOffset.y + $0 }
        )
        let frame = CGRect(
            x: scrollView.bounds.width / 2 - size / 2,
            y: centerY - size / 2,
            width: size,
            height: size
        )
        if view.frame != frame {
            view.frame = frame
        }
    }

    private func hideNativeSpinner() {
        for subview in refreshControl?.subviews ?? [] where !subview.isHidden || subview.alpha != 0 {
            subview.isHidden = true
            subview.alpha = 0
        }
    }
}

/// Drop-in `UIRefreshControl` subclass that preserves 100% of UIKit's native scroll rubber-banding,
/// contentInset pinning, and collapse physics while replacing the legacy system spinner with
/// `AntigravityPullToRefreshOrbView` (Liquid Glass on iOS 26+, frosted material on iOS 18–25).
@MainActor
public final class AntigravityRefreshControl: UIRefreshControl {
    private let orb = AntigravityRefreshOrbPresenter()

    /// Where the content starts, for a list that keeps the room of its header inside the content.
    public var contentTop: CGFloat {
        get { orb.contentTop }
        set { orb.contentTop = newValue }
    }

    /// Room of the header above a list whose content may start lower than right under it.
    public var visibleTopInset: CGFloat? {
        get { orb.visibleTopInset }
        set { orb.visibleTopInset = newValue }
    }

    /// The list can be pulled, but nothing would be refreshed: no orb.
    public var isOrbSuppressed: Bool {
        get { orb.isSuppressed }
        set { orb.isSuppressed = newValue }
    }

    public override init() {
        super.init()
        configure()
    }

    public required init?(coder: NSCoder) {
        super.init(coder: coder)
        configure()
    }

    private func configure() {
        tintColor = .clear
        backgroundColor = .clear
        addTarget(self, action: #selector(handleNativeValueChanged), for: .valueChanged)
    }

    public override func didMoveToSuperview() {
        super.didMoveToSuperview()
        if let scrollView = superview as? UIScrollView {
            orb.attach(to: scrollView, refreshControl: self)
        } else {
            orb.detach()
        }
    }

    public override func layoutSubviews() {
        super.layoutSubviews()
        orb.update()
    }

    @objc private func handleNativeValueChanged() {
        orb.update()
    }

    public override func beginRefreshing() {
        super.beginRefreshing()
        orb.update()
    }

    public override func endRefreshing() {
        super.endRefreshing()
        orb.update()
    }
}

/// Skins SwiftUI's native `.refreshable` `UIRefreshControl` on the enclosing `UIScrollView` with
/// `AntigravityPullToRefreshOrbView` without replacing `scrollView.refreshControl` (which iOS 18–26
/// `HostingScrollView` resets whenever SwiftUI updates `ScrollView` configuration).
private struct AntigravityScrollViewRefreshSkinBridge: UIViewRepresentable {
    let isEnabled: Bool

    final class ProbeView: UIView {
        var onHierarchyChanged: (() -> Void)?

        override func didMoveToSuperview() {
            super.didMoveToSuperview()
            onHierarchyChanged?()
        }

        override func didMoveToWindow() {
            super.didMoveToWindow()
            onHierarchyChanged?()
        }
    }

    @MainActor
    final class Coordinator: NSObject {
        var isEnabled: Bool
        private let orb = AntigravityRefreshOrbPresenter()
        private weak var observedScrollView: UIScrollView?
        private weak var skinnedRefreshControl: UIRefreshControl?
        private var scrollViewRefreshControlObs: NSKeyValueObservation?

        init(isEnabled: Bool) {
            self.isEnabled = isEnabled
            super.init()
        }

        func sync(from probeView: UIView) {
            if let resolvedScrollView = findEnclosingScrollView(from: probeView),
               observedScrollView !== resolvedScrollView {
                scrollViewRefreshControlObs?.invalidate()
                scrollViewRefreshControlObs = nil
                detachSkinFromRefreshControl()
                observedScrollView = resolvedScrollView
                scrollViewRefreshControlObs = resolvedScrollView.observe(\.refreshControl, options: [.initial, .new]) { [weak self] _, _ in
                    Task { @MainActor [weak self] in
                        self?.attachSkinToCurrentRefreshControl()
                    }
                }
            }
            attachSkinToCurrentRefreshControl()
        }

        func detach() {
            scrollViewRefreshControlObs?.invalidate()
            scrollViewRefreshControlObs = nil
            observedScrollView = nil
            detachSkinFromRefreshControl()
        }

        private func detachSkinFromRefreshControl() {
            skinnedRefreshControl?.removeTarget(self, action: #selector(handleValueChanged), for: .valueChanged)
            skinnedRefreshControl = nil
            orb.detach()
        }

        private func attachSkinToCurrentRefreshControl() {
            guard let scrollView = observedScrollView else { return }
            guard isEnabled, let refreshControl = scrollView.refreshControl else {
                detachSkinFromRefreshControl()
                return
            }
            if refreshControl is AntigravityRefreshControl {
                return
            }
            if skinnedRefreshControl !== refreshControl {
                detachSkinFromRefreshControl()
                skinnedRefreshControl = refreshControl
                refreshControl.addTarget(self, action: #selector(handleValueChanged), for: .valueChanged)
            }
            orb.attach(to: scrollView, refreshControl: refreshControl)
        }

        @objc private func handleValueChanged() {
            orb.update()
        }

        private func findEnclosingScrollView(from view: UIView) -> UIScrollView? {
            var current: UIView? = view.superview
            while let candidate = current {
                if let scrollView = candidate as? UIScrollView {
                    return scrollView
                }
                current = candidate.superview
            }
            return nil
        }
    }

    func makeCoordinator() -> Coordinator {
        Coordinator(isEnabled: isEnabled)
    }

    func makeUIView(context: Context) -> ProbeView {
        let view = ProbeView(frame: .zero)
        view.isHidden = true
        view.isUserInteractionEnabled = false
        let coordinator = context.coordinator
        view.onHierarchyChanged = { [weak view] in
            guard let view else { return }
            coordinator.sync(from: view)
        }
        return view
    }

    func updateUIView(_ uiView: ProbeView, context: Context) {
        context.coordinator.isEnabled = isEnabled
        context.coordinator.sync(from: uiView)
    }

    static func dismantleUIView(_ uiView: ProbeView, coordinator: Coordinator) {
        uiView.onHierarchyChanged = nil
        coordinator.detach()
    }
}
#endif

public extension View {
    /// Applies SwiftUI's native `.refreshable` trigger directly onto a `ScrollView` when `isEnabled`
    /// is true so iOS 18–26 `HostingScrollView` owns the `UIRefreshControl` lifecycle reliably.
    /// Pair with `.antigravityPullToRefreshStyle(isEnabled:)` inside the `ScrollView` content to
    /// skin the native `UIRefreshControl` with `AntigravityPullToRefreshOrbView`.
    @ViewBuilder
    func antigravityRefreshable(
        isEnabled: Bool = true,
        action: @escaping @MainActor () async -> Void
    ) -> some View {
        if isEnabled {
            self.refreshable {
                await action()
            }
        } else {
            self
        }
    }

    /// Skins the enclosing `ScrollView`'s native `.refreshable` `UIRefreshControl` with
    /// `AntigravityPullToRefreshOrbView` (Liquid Glass on iOS 26+, frosted material on iOS 18–25).
    /// Apply inside the `ScrollView`'s content container.
    @ViewBuilder
    func antigravityPullToRefreshStyle(isEnabled: Bool = true) -> some View {
        #if canImport(UIKit) && os(iOS)
        self.background(
            AntigravityScrollViewRefreshSkinBridge(isEnabled: isEnabled)
        )
        #else
        self
        #endif
    }
}
