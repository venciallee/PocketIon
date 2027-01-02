import SwiftUI
import AntigravityData

/// Home's greeting over its lists, large with one list or none and small with two or more.
///
/// Getting small: the logo (scaling to `Motion.Greeting.scale`) and the big line fade where they
/// stand in `Motion.Greeting.out`. `Motion.Greeting.moveAfter` after that began, `Welcome back`
/// and the lists travel in a straight line on `Motion.Spring.greeting`. Getting large reverses the
/// order: `Welcome back` and the lists move first, and `Motion.Greeting.inAfter` later the logo and
/// big line fade back in over `Motion.Greeting.in`. What moves and what fades are two animations;
/// each turns around from where it is when interrupted mid-flight without waiting for the rest delay.
struct HomeGreetingStack<Lists: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let isCompact: Bool
    /// False at launch and right after coming back: the first picture already has its size.
    let isMotionOn: Bool
    /// Rows that finished fade first; the greeting grows into the room they leave.
    let delay: Double
    let hello: String
    let title: String
    @ViewBuilder let lists: Lists

    @State private var moveProgress: CGFloat
    @State private var largeVisibility: CGFloat
    @State private var motionModel: HomeGreetingMotionModel
    @State private var moveTask: Task<Void, Never>?
    @State private var fadeTask: Task<Void, Never>?

    init(
        isCompact: Bool,
        isMotionOn: Bool,
        delay: Double,
        hello: String,
        title: String,
        @ViewBuilder lists: () -> Lists
    ) {
        self.isCompact = isCompact
        self.isMotionOn = isMotionOn
        self.delay = delay
        self.hello = hello
        self.title = title
        self.lists = lists()
        _moveProgress = State(initialValue: isCompact ? 1 : 0)
        _largeVisibility = State(initialValue: isCompact ? 0 : 1)
        _motionModel = State(initialValue: HomeGreetingMotionModel(isCompact: isCompact))
    }

    var body: some View {
        // Reduce Motion: nothing travels, the two pictures cross-fade in 200 ms.
        let picture = reduceMotion && isCompact ? 1 : 0
        let fade: AnyTransition = isMotionOn
            ? .opacity.animation(.easeOut(duration: PocketIonSpec.Motion.Base.fade))
            : .identity

        HomeGreetingLayout(progress: moveProgress, isCompact: isCompact) {
            LaunchedBadge(
                size: HomeGreetingGeometry.largeBadge,
                cornerRadius: PocketIonRadii.codeBlock,
                isTurnEnabled: !isCompact
            )
            .scaleEffect(HomeGreetingGeometry.logoScale(for: largeVisibility))
            .opacity(Double(largeVisibility))
            .accessibilityHidden(true)
            .id(picture)
            .transition(fade)

            Text(hello)
                .pocketIonFont(.subhead)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .multilineTextAlignment(isCompact ? .leading : .center)
                .accessibilityIdentifier(PocketIonAccessibilityID.Home.heroSubtitle)
                .id(picture)
                .transition(fade)

            Text(title)
                .pocketIonFont(.title1)
                .tracking(-0.54)
                .lineSpacing(3)
                .multilineTextAlignment(.center)
                .minimumScaleFactor(0.76)
                .foregroundStyle(AntigravityTheme.inkReading)
                .opacity(Double(largeVisibility))
                .accessibilityHidden(isCompact)
                .accessibilityIdentifier(PocketIonAccessibilityID.Home.heroGreeting)
                .id(picture)
                .transition(fade)

            lists
                .geometryGroup()
        }
        .onChange(of: isCompact) { _, compact in
            applyTransition(toCompact: compact)
        }
        .onDisappear {
            cancelPendingTasks()
        }
    }

    private func applyTransition(toCompact compact: Bool) {
        cancelPendingTasks()
        let targetMove: CGFloat = compact ? 1 : 0
        let targetLarge: CGFloat = compact ? 0 : 1

        guard isMotionOn, !reduceMotion else {
            motionModel = HomeGreetingMotionModel(isCompact: compact)
            moveProgress = targetMove
            largeVisibility = targetLarge
            return
        }

        let now = ProcessInfo.processInfo.systemUptime
        let schedule = motionModel.transition(toCompact: compact, at: now, extraDelay: delay)
        let spring = Animation.spring(
            response: PocketIonSpec.Motion.Spring.greetingResponse,
            dampingFraction: PocketIonSpec.Motion.Spring.greetingDamping
        )

        if schedule.moveDelay > 0 {
            let waitNs = UInt64((schedule.moveDelay * 1_000_000_000).rounded())
            moveTask = Task { @MainActor in
                try? await Task.sleep(nanoseconds: waitNs)
                guard !Task.isCancelled else { return }
                withAnimation(spring) {
                    moveProgress = targetMove
                }
            }
        } else {
            withAnimation(spring) {
                moveProgress = targetMove
            }
        }

        let fadeAnimation: Animation? = schedule.fadeDuration > 0
            ? .linear(duration: schedule.fadeDuration)
            : nil

        if schedule.fadeDelay > 0 {
            let waitNs = UInt64((schedule.fadeDelay * 1_000_000_000).rounded())
            fadeTask = Task { @MainActor in
                try? await Task.sleep(nanoseconds: waitNs)
                guard !Task.isCancelled else { return }
                withAnimation(fadeAnimation) {
                    largeVisibility = targetLarge
                }
            }
        } else {
            withAnimation(fadeAnimation) {
                largeVisibility = targetLarge
            }
        }
    }

    private func cancelPendingTasks() {
        moveTask?.cancel()
        moveTask = nil
        fadeTask?.cancel()
        fadeTask = nil
    }
}

/// Places logo, hello, title and lists for one move progress. Every position comes from the sizes
/// it measured (`HomeGreetingGeometry`), so larger text wraps cleanly and lists follow its height.
///
/// Its own height belongs to the size it goes to, not to the way there: the scroll view gets one new
/// content size instead of one per frame.
private struct HomeGreetingLayout: Layout {
    var progress: CGFloat
    let isCompact: Bool

    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }

    struct Cache {
        var geometry: HomeGreetingGeometry?
        var title: BalancedTitle?
    }

    /// The narrowest width that keeps the title's number of lines, so that they come out about equally long.
    struct BalancedTitle {
        let room: CGFloat
        let ideal: CGSize
        let width: CGFloat
    }

    func makeCache(subviews: Subviews) -> Cache { Cache() }

    /// Keyed by the sizes themselves, so there is nothing to throw away here.
    func updateCache(_ cache: inout Cache, subviews: Subviews) {}

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout Cache) -> CGSize {
        guard subviews.count == 4 else { return .zero }
        let width = resolvedWidth(proposal.width)
        let geometry = resolvedGeometry(width: width, subviews: subviews, cache: &cache)
        let lists = subviews[3].sizeThatFits(ProposedViewSize(width: width, height: nil)).height
        let top = isCompact ? geometry.smallListsTop : geometry.largeListsTop
        return CGSize(width: width, height: top + lists)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout Cache) {
        guard subviews.count == 4 else { return }
        let width = bounds.width
        let geometry = resolvedGeometry(width: width, subviews: subviews, cache: &cache)

        func place(_ index: Int, x: CGFloat, y: CGFloat, _ size: ProposedViewSize) {
            subviews[index].place(
                at: CGPoint(x: bounds.minX + x, y: bounds.minY + y),
                anchor: .topLeading,
                proposal: size
            )
        }

        place(0, x: geometry.badgeLeading, y: geometry.badgeTop, .unspecified)
        place(
            1,
            x: geometry.helloLeading(at: progress),
            y: geometry.helloTop(at: progress),
            ProposedViewSize(width: width, height: nil)
        )
        let title = titleSize(in: width, title: subviews[2], cache: &cache)
        subviews[2].place(
            at: CGPoint(x: bounds.midX, y: bounds.minY + geometry.titleTop),
            anchor: .top,
            proposal: title
        )
        place(3, x: 0, y: geometry.listsTop(at: progress), ProposedViewSize(width: width, height: nil))
    }

    private func resolvedGeometry(width: CGFloat, subviews: Subviews, cache: inout Cache) -> HomeGreetingGeometry {
        let hello = subviews[1].sizeThatFits(ProposedViewSize(width: width, height: nil))
        let title = titleSize(in: width, title: subviews[2], cache: &cache)
        let input = HomeGreetingGeometry.Input(
            width: width,
            helloWidth: hello.width,
            helloHeight: hello.height,
            titleHeight: subviews[2].sizeThatFits(title).height
        )
        if let known = cache.geometry, known.input == input { return known }
        let geometry = HomeGreetingGeometry(input)
        cache.geometry = geometry
        return geometry
    }

    private func titleSize(in width: CGFloat, title: LayoutSubview, cache: inout Cache) -> ProposedViewSize {
        let room = max(0, width - 2 * PocketIonSpacing.s12)
        let ideal = title.sizeThatFits(.unspecified)
        if let known = cache.title, known.room == room, known.ideal == ideal {
            return ProposedViewSize(width: known.width, height: nil)
        }
        let balanced = balancedWidth(of: title, in: room)
        cache.title = BalancedTitle(room: room, ideal: ideal, width: balanced)
        return ProposedViewSize(width: balanced, height: nil)
    }

    private func balancedWidth(of title: LayoutSubview, in room: CGFloat) -> CGFloat {
        func height(at width: CGFloat) -> CGFloat {
            title.sizeThatFits(ProposedViewSize(width: width, height: nil)).height
        }
        let target = height(at: room)
        var tooNarrow = room / 2
        var fits = room
        while fits - tooNarrow > 2 {
            let middle = (tooNarrow + fits) / 2
            if height(at: middle) > target { tooNarrow = middle } else { fits = middle }
        }
        return fits.rounded(.up)
    }

    private func resolvedWidth(_ proposed: CGFloat?) -> CGFloat {
        guard let proposed, proposed.isFinite else { return 358 }
        return max(0, proposed)
    }
}
