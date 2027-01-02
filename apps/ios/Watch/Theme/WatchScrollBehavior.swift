import SwiftUI

/// Where a reader is in a long scroll.
public struct WatchScrollPlace: Equatable, Sendable {
    /// Less than one screen is left above.
    public var isNearStart = false
    public var isAtEnd = true

    private static let endTolerance: CGFloat = 24

    public init() {}

    init(offset: CGFloat, screen: CGFloat, height: CGFloat) {
        isNearStart = offset < screen
        isAtEnd = offset + screen >= height - Self.endTolerance
    }
}

/// Makes a `WatchFrame` open where there is something to read, and hold still while content is added
/// at either side.
public struct WatchScrollBehavior {
    /// Coordinates that move with the content.
    static let contentSpace = "watch.frame.content"

    var position: Binding<ScrollPosition>
    /// True until the messages have loaded and are in place. A reader who scrolls before that stays with
    /// the text they are reading.
    var isOpening: Binding<Bool>
    /// The top of what to read first, in `contentSpace`. Nil opens at the end.
    var openingTop: CGFloat?
    /// Names the page that was last added above the reader. Nil when the last change was below.
    var pageAbove: Int?
    /// Called on every scroll or size change, once the reading position is right.
    var onPlaceChange: (WatchScrollPlace) -> Void
    /// Called when scrolling starts and when it has come to rest.
    var onScrollingChange: (Bool) -> Void
}

struct WatchScrollBehaviorModifier: ViewModifier {
    let behavior: WatchScrollBehavior?
    @State private var settledPage: Int?
    @State private var latest = LatestExtent()

    private struct Extent: Equatable {
        var height: CGFloat
        var offset: CGFloat
        var screen: CGFloat
    }

    @MainActor
    private final class LatestExtent {
        var value: Extent?
        /// Asked for once only: moving can change the layout, and asking again each time would never end.
        var openingTarget: CGFloat?
        var readerHasScrolled = false
        var isPlaceReportScheduled = false
    }

    func body(content: Content) -> some View {
        if let behavior {
            content
                .scrollPosition(behavior.position)
                .defaultScrollAnchor(.bottom, for: .initialOffset)
                .onScrollGeometryChange(for: Extent.self) {
                    let extent = Extent(
                        height: $0.contentSize.height,
                        offset: $0.visibleRect.minY,
                        screen: $0.visibleRect.height
                    )
                    latest.value = extent
                    return extent
                } action: { old, new in
                    if behavior.isOpening.wrappedValue {
                        settledPage = behavior.pageAbove
                        if behavior.position.wrappedValue.isPositionedByUser { latest.readerHasScrolled = true }
                        moveToOpeningPlace(behavior)
                        reportSettledPlace(to: behavior)
                    } else if let target = heldOffset(from: old, to: new, pageAbove: behavior.pageAbove) {
                        behavior.position.wrappedValue.scrollTo(y: target)
                    } else {
                        reportSettledPlace(to: behavior)
                    }
                }
                .onScrollPhaseChange { _, phase in behavior.onScrollingChange(phase.isScrolling) }
                .onChange(of: behavior.openingTop) { old, new in
                    guard behavior.isOpening.wrappedValue else { return }
                    if latest.readerHasScrolled, let old, let new, let extent = latest.value {
                        behavior.position.wrappedValue.scrollTo(y: max(0, extent.offset + new - old))
                    } else {
                        moveToOpeningPlace(behavior)
                    }
                }
        } else {
            content
        }
    }

    private func moveToOpeningPlace(_ behavior: WatchScrollBehavior) {
        guard !latest.readerHasScrolled, let extent = latest.value, let top = behavior.openingTop else { return }
        let end = max(0, extent.height - extent.screen)
        let target = min(max(0, top - WatchMetrics.contentStartY), end)
        guard abs(extent.offset - target) > 1, latest.openingTarget != target else { return }
        latest.openingTarget = target
        behavior.position.wrappedValue.scrollTo(y: target)
    }

    /// While a chat opens, watchOS says for a moment that it is at the top, then moves to the end within
    /// the same frame without saying so. The place is read once that frame is done.
    private func reportSettledPlace(to behavior: WatchScrollBehavior) {
        guard !latest.isPlaceReportScheduled else { return }
        latest.isPlaceReportScheduled = true
        Task { @MainActor in
            latest.isPlaceReportScheduled = false
            guard let extent = latest.value else { return }
            behavior.onPlaceChange(
                WatchScrollPlace(offset: extent.offset, screen: extent.screen, height: extent.height)
            )
        }
    }

    /// A scroll view keeps its distance from the top, so a page added above pushes the text being
    /// read down. Returns where to move to undo that, or nil if nothing needs to move.
    private func heldOffset(from old: Extent, to new: Extent, pageAbove: Int?) -> CGFloat? {
        let growth = new.height - old.height
        guard growth != 0 else { return nil }
        guard let pageAbove, pageAbove != settledPage else {
            settledPage = pageAbove
            return nil
        }
        settledPage = pageAbove
        let target = max(0, old.offset + growth)
        let isAlreadyHeld = abs(new.offset - target) <= 0.5 || abs(new.offset - target) < abs(new.offset - old.offset)
        return isAlreadyHeld ? nil : target
    }
}
