import SwiftUI
import AntigravityData

/// Home's greeting over its lists, large with one list or none and small with two or more.
///
/// One badge and one `Welcome back` travel between the two sizes (`v2-ios-home-greeting-motion`). The
/// whole way hangs on one progress 0…1 with one critically damped spring, so it turns around from
/// wherever it is. The lists only change their place: nothing inside them is measured or drawn again.
struct HomeGreetingStack<Lists: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let isCompact: Bool
    /// False at launch and right after coming back: the first picture already has its size.
    let isMotionOn: Bool
    /// Rows that finished fade first; the greeting grows into the room they leave.
    let delay: Double
    let hello: String
    let title: String
    let counts: String
    @ViewBuilder let lists: Lists

    var body: some View {
        let progress: CGFloat = isCompact ? 1 : 0
        // Reduce Motion: nothing travels, the two pictures cross-fade.
        let picture = reduceMotion && isCompact ? 1 : 0
        let fade: AnyTransition = isMotionOn
            ? .opacity.animation(.easeOut(duration: PocketIonMotionSpec.reduceMotionCrossfadeDuration))
            : .identity

        HomeGreetingLayout(progress: progress, isCompact: isCompact) {
            LaunchedBadge(size: HomeGreetingGeometry.largeBadge, cornerRadius: PocketIonRadii.codeBlock)
                .scaleEffect(
                    isCompact ? HomeGreetingGeometry.smallBadge / HomeGreetingGeometry.largeBadge : 1,
                    anchor: .topLeading
                )
                .accessibilityHidden(true)
                .id(picture)
                .transition(fade)

            Text(hello)
                .pocketIonFont(.subhead, maxPointSize: 18)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .truncationMode(.tail)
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
                .modifier(HomeGreetingFade(progress: progress, part: .title))
                .accessibilityHidden(isCompact)
                .accessibilityIdentifier(PocketIonAccessibilityID.Home.heroGreeting)

            Text(counts.isEmpty ? " " : counts)
                .fontWeight(.bold)
                .monospacedDigit()
                .tracking(-0.17)
                .pocketIonFont(.headline, maxPointSize: 21)
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
                .contentTransition(.opacity)
                .animation(isMotionOn ? HomeListMotion.change(reduceMotion: reduceMotion) : nil, value: counts)
                .modifier(HomeGreetingFade(progress: progress, part: .counts))
                .accessibilityHidden(!isCompact)
                .accessibilityIdentifier(PocketIonAccessibilityID.Home.heroGreeting)

            lists
                .geometryGroup()
        }
        .animation(motion, value: isCompact)
    }

    private var motion: Animation? {
        guard isMotionOn, !reduceMotion else { return nil }
        let spring = Animation.spring(response: 0.4, dampingFraction: 1)
        return delay > 0 ? spring.delay(delay) : spring
    }
}

/// Opacity of the big title and of the counts, from the same progress.
nonisolated struct HomeGreetingFade: ViewModifier, Animatable {
    enum Part: Sendable {
        case title
        case counts
    }

    var progress: CGFloat
    let part: Part

    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }

    @MainActor
    func body(content: Content) -> some View {
        content.opacity(
            Double(
                part == .title
                    ? HomeGreetingGeometry.titleOpacity(at: progress)
                    : HomeGreetingGeometry.countsOpacity(at: progress)
            )
        )
    }
}

/// Places badge, hello, title, counts and lists for one progress. Every position comes from the sizes
/// it measured (`HomeGreetingGeometry`), so larger text and long names keep clear of each other.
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

    /// The path is worked out once per set of sizes, not per frame.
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
        guard subviews.count == 5 else { return .zero }
        let width = resolvedWidth(proposal.width)
        let geometry = resolvedGeometry(width: width, subviews: subviews, cache: &cache)
        let lists = subviews[4].sizeThatFits(ProposedViewSize(width: width, height: nil)).height
        let top = isCompact ? geometry.smallListsTop : geometry.largeListsTop
        return CGSize(width: width, height: top + lists)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout Cache) {
        guard subviews.count == 5 else { return }
        let width = bounds.width
        let geometry = resolvedGeometry(width: width, subviews: subviews, cache: &cache)

        func place(_ index: Int, x: CGFloat, y: CGFloat, _ size: ProposedViewSize) {
            subviews[index].place(
                at: CGPoint(x: bounds.minX + x, y: bounds.minY + y),
                anchor: .topLeading,
                proposal: size
            )
        }

        place(0, x: geometry.badgeLeading(at: progress), y: geometry.badgeTop(at: progress), .unspecified)
        let textSize = ProposedViewSize(width: textWidth(in: width), height: nil)
        let leading = geometry.helloLeading(at: progress)
        place(1, x: leading, y: geometry.helloTop(at: progress), textSize)
        let title = titleSize(in: width, title: subviews[2], cache: &cache)
        subviews[2].place(
            at: CGPoint(x: bounds.midX, y: bounds.minY + geometry.titleTop),
            anchor: .top,
            proposal: title
        )
        place(3, x: leading, y: geometry.countsTop(at: progress), textSize)
        place(4, x: 0, y: geometry.listsTop(at: progress), ProposedViewSize(width: width, height: nil))
    }

    private func resolvedGeometry(width: CGFloat, subviews: Subviews, cache: inout Cache) -> HomeGreetingGeometry {
        let text = ProposedViewSize(width: textWidth(in: width), height: nil)
        let hello = subviews[1].sizeThatFits(text)
        let title = titleSize(in: width, title: subviews[2], cache: &cache)
        let input = HomeGreetingGeometry.Input(
            width: width,
            helloWidth: hello.width,
            helloHeight: hello.height,
            titleHeight: subviews[2].sizeThatFits(title).height,
            countsHeight: subviews[3].sizeThatFits(text).height
        )
        if let known = cache.geometry, known.input == input { return known }
        let geometry = HomeGreetingGeometry(input)
        cache.geometry = geometry
        return geometry
    }

    /// Beside the small badge. The same width all the way, so the text never wraps or shortens anew.
    private func textWidth(in width: CGFloat) -> CGFloat {
        max(0, width - HomeGreetingGeometry.smallTextLeading)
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
