import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// What a full-screen view looks like.
public enum PocketIonFullScreenLook: Sendable {
    /// The app's own ground, with the title between the buttons.
    case page
    /// Black in both themes. The name goes under the picture instead, in the bottom bar.
    case picture
}

/// Where a swipe down closes a full-screen view. The button always does.
public enum PocketIonSwipeToClose: Sendable {
    /// Everywhere, once what is under the finger is at its top and not zoomed in.
    case everywhere
    /// Only on the bar, because the content is moved around with one finger.
    case bar
    /// The sheet or the page around it has a swipe of its own.
    case never
}

/// The one frame for looking at one thing closely: a table, a diagram, a page, a picture, a long text. Close at the left,
/// what it is in the middle, Share at the right.
///
/// Its bar is as high as `PocketIonPageBar`, so give the first thing in it `.padding(.top, TopBarPolicy.contentTop())` too.
///
/// It covers the app, so it shows the app's toast itself.
public struct PocketIonFullScreenFrame<Extra: View, MoreMenu: View, BottomBar: View, Content: View>: View {
    private let title: String
    private let subtitle: String
    private let look: PocketIonFullScreenLook
    private let isPushed: Bool
    private let standsBelowBar: Bool
    private let swipeToClose: PocketIonSwipeToClose
    private let closeIdentifier: String
    private let shareIdentifier: String
    private let accessibilityIdentifier: String?
    private let onClose: (() -> Void)?
    private let onShare: (() -> Void)?
    private let extra: Extra
    private let menu: MoreMenu
    private let bottomBar: BottomBar
    private let content: Content

    @Environment(\.dismiss) private var dismiss
    @Environment(\.appLanguage) private var lang
    @Environment(\.layoutDirection) private var layoutDirection
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.pocketIonToastStore) private var toastStore
    @Environment(\.pocketIonHasSystemZoomDismiss) private var hasSystemZoomDismiss
    @State private var pulledDown: CGFloat = 0
    @State private var edgeSwiped: CGFloat = 0
    @State private var barBottom: CGFloat = 0
    @State private var bottomBarHeight: CGFloat = 0
    @State private var buttonsWidth: CGFloat = PocketIonSpec.Button.bar

    /// - Parameters:
    ///   - isPushed: opened from a list inside a sheet, so its button goes back instead of closing.
    ///   - standsBelowBar: content with a pinned head of its own stands between the bars instead of running on under them.
    ///   - onClose: only if closing is more than leaving the view.
    ///   - onShare: `nil` if there is nothing to share, or not yet.
    ///   - extra: buttons left of Share, 44 high.
    ///   - menu: the more menu, right of Share. `PocketIonPageBarButtonFace` is its face.
    ///   - bottomBar: Copy and Edit, or the name of a picture.
    public init(
        title: String,
        subtitle: String = "",
        look: PocketIonFullScreenLook = .page,
        isPushed: Bool = false,
        standsBelowBar: Bool = false,
        swipeToClose: PocketIonSwipeToClose = .everywhere,
        closeIdentifier: String,
        shareIdentifier: String,
        accessibilityIdentifier: String? = nil,
        onClose: (() -> Void)? = nil,
        onShare: (() -> Void)?,
        @ViewBuilder extra: () -> Extra = { EmptyView() },
        @ViewBuilder menu: () -> MoreMenu = { EmptyView() },
        @ViewBuilder bottomBar: () -> BottomBar = { EmptyView() },
        @ViewBuilder content: () -> Content
    ) {
        self.title = title
        self.subtitle = subtitle
        self.look = look
        self.isPushed = isPushed
        self.standsBelowBar = standsBelowBar
        self.swipeToClose = swipeToClose
        self.closeIdentifier = closeIdentifier
        self.shareIdentifier = shareIdentifier
        self.accessibilityIdentifier = accessibilityIdentifier
        self.onClose = onClose
        self.onShare = onShare
        self.extra = extra()
        self.menu = menu()
        self.bottomBar = bottomBar()
        self.content = content()
    }

    public var body: some View {
        let horizontalOffset = layoutDirection == .rightToLeft ? -edgeSwiped : edgeSwiped
        framed
            .offset(x: horizontalOffset)
            .background(canvas.ignoresSafeArea())
            .overlay(alignment: .bottom) {
                if let toastStore {
                    PocketIonToastLayer(
                        store: toastStore,
                        bottomPadding: bottomBarHeight + PocketIonToastLayer.restingBottomPadding
                    )
                }
            }
            #if os(iOS)
            .gesture(
                PocketIonPullDownGesture(
                    area: swipeToClose,
                    barBottom: barBottom,
                    onPull: { pulledDown = $0 },
                    onEnd: finishPull
                )
            )
            .gesture(
                PocketIonEdgeSwipeCloseGesture(
                    isEnabled: edgeSwipeEnabled,
                    isRTL: layoutDirection == .rightToLeft,
                    onSwipe: { edgeSwiped = $0 },
                    onEnd: finishEdgeSwipe
                )
            )
            .toolbar(.hidden, for: .navigationBar)
            #endif
            // Without `.contain` its own id would replace the ids of the buttons.
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier(accessibilityIdentifier ?? "")
            .accessibilityAction(.escape, close)
            .preferredColorScheme(look == .picture ? .dark : nil)
    }

    @ViewBuilder
    private var framed: some View {
        let moving = content
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .offset(y: pulledDown)
        switch look {
        case .page where standsBelowBar:
            VStack(spacing: 0) {
                bar
                moving
                bottom
            }
        case .page:
            // The text runs on under the bar and the buttons, and stops clear of both.
            moving
                .safeAreaInset(edge: .top, spacing: 0) { bar.antigravityTopChromeBackdrop() }
                .safeAreaInset(edge: .bottom, spacing: 0) { bottom }
        case .picture:
            // The picture has the whole screen.
            moving
                .overlay(alignment: .top) { bar }
                .overlay(alignment: .bottom) { bottom }
        }
    }

    private var canvas: Color { look == .picture ? .black : AntigravityTheme.canvasObsidian }
    private var ink: Color { look == .picture ? .white : AntigravityTheme.inkReading }

    /// Leading-edge swipe-to-close is active for all standalone full-screen covers that do not already
    /// receive iOS 18+ `.navigationTransition(.zoom)` interactive edge dismissal.
    private var edgeSwipeEnabled: Bool {
        !isPushed && swipeToClose != .never && !hasSystemZoomDismiss
    }

    /// Fades the buttons while the page follows the finger.
    private var chromeOpacity: Double { max(0, 1 - Double(pulledDown) / 140) }

    // MARK: Closing

    private func close() {
        if let onClose { onClose() } else { dismiss() }
    }

    private func finishPull(closes: Bool) {
        if closes {
            // Stays where the finger left it: the view slides away from there.
            close()
        } else if reduceMotion {
            pulledDown = 0
        } else {
            withAnimation(.spring(duration: 0.28, bounce: 0.12)) { pulledDown = 0 }
        }
    }

    private func finishEdgeSwipe(closes: Bool) {
        if closes {
            close()
        } else if reduceMotion {
            edgeSwiped = 0
        } else {
            withAnimation(.spring(duration: 0.28, bounce: 0.12)) { edgeSwiped = 0 }
        }
    }

    // MARK: Bars

    private var bar: some View {
        AntigravityGlassEffectGroup(spacing: PocketIonSpec.Distance.inline) {
            HStack(spacing: 0) {
                AntigravityGlassIconButton(
                    systemImage: isPushed ? "chevron.left" : "xmark",
                    diameter: PocketIonSpec.Button.bar,
                    iconSize: PocketIonMetrics.GlassControl.iconGlyphSize,
                    iconTint: ink,
                    accessibilityLabel: isPushed ? PocketIonWords.back(lang) : PocketIonWords.close(lang),
                    accessibilityIdentifier: closeIdentifier,
                    action: close
                )
                .accessibilitySortPriority(3)
                Spacer(minLength: 0)
                HStack(spacing: PocketIonSpec.Distance.inline) {
                    extra
                    shareButton
                    menu
                }
                .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { buttonsWidth = $0 }
                .accessibilitySortPriority(1)
            }
        }
        .overlay {
            if look == .page {
                titles.accessibilitySortPriority(2)
            }
        }
        .padding(.horizontal, PocketIonSpec.Distance.edge)
        // As high as a page's bar, so the buttons are where they are on every page.
        .padding(.vertical, (PocketIonSpec.Bar.height - PocketIonSpec.Button.bar) / 2)
        .opacity(chromeOpacity)
        .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).maxY } action: { barBottom = $0 }
        .accessibilityElement(children: .contain)
    }

    @ViewBuilder
    private var shareButton: some View {
        if let onShare {
            AntigravityGlassIconButton(
                systemImage: "square.and.arrow.up",
                diameter: PocketIonSpec.Button.bar,
                iconSize: PocketIonMetrics.GlassControl.iconGlyphSize,
                iconTint: ink,
                accessibilityLabel: lang.t("Share", "分享"),
                accessibilityIdentifier: shareIdentifier,
                action: onShare
            )
        }
    }

    /// Centered on screen whenever it fits without truncating; if trailing buttons are wider than the
    /// leading button and a long title would truncate, centers within the actual space between buttons.
    private var titles: some View {
        let leadingClearance = PocketIonSpec.Button.bar + PocketIonSpec.Distance.inline
        let trailingClearance = buttonsWidth > 0 ? buttonsWidth + PocketIonSpec.Distance.inline : 0
        let symmetricClearance = max(leadingClearance, trailingClearance)

        return ViewThatFits(in: .horizontal) {
            titleStack
                .fixedSize(horizontal: true, vertical: false)
                .padding(.horizontal, symmetricClearance)
            titleStack
                .frame(maxWidth: .infinity)
                .padding(.leading, leadingClearance)
                .padding(.trailing, trailingClearance)
        }
        .accessibilityElement(children: .contain)
    }

    private var titleStack: some View {
        VStack(alignment: .center, spacing: 0) {
            Text(verbatim: title)
                .pocketIonFont(.headline, maxPointSize: 22)
                .foregroundStyle(ink)
                .accessibilityAddTraits(.isHeader)
            if !subtitle.isEmpty {
                Text(verbatim: subtitle)
                    .pocketIonFont(.footnote, maxPointSize: 17)
                    .monospacedDigit()
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
        }
        .multilineTextAlignment(.center)
        .lineLimit(1)
        .truncationMode(.middle)
    }

    private var bottom: some View {
        // Without the stack no bar at all would take the whole height, and leave none for the content.
        VStack(spacing: 0) { bottomBar }
            .frame(maxWidth: .infinity, alignment: .trailing)
            .opacity(chromeOpacity)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { bottomBarHeight = $0 }
    }
}

/// The floating buttons at the bottom right of a full-screen text: Edit, if it can be edited, and Copy.
public struct PocketIonFullScreenTextActions: View {
    private let language: AppLanguage
    private let didCopy: Bool
    private let copyIdentifier: String
    private let onCopy: () -> Void
    private let editIdentifier: String
    private let onEdit: (() -> Void)?

    public init(
        language: AppLanguage,
        didCopy: Bool,
        copyIdentifier: String,
        onCopy: @escaping () -> Void,
        editIdentifier: String = "",
        onEdit: (() -> Void)? = nil
    ) {
        self.language = language
        self.didCopy = didCopy
        self.copyIdentifier = copyIdentifier
        self.onCopy = onCopy
        self.editIdentifier = editIdentifier
        self.onEdit = onEdit
    }

    public var body: some View {
        HStack(spacing: PocketIonSpacing.s4) {
            if let onEdit {
                button("pencil", label: PocketIonWords.edit(language), identifier: editIdentifier, action: onEdit)
            }
            button(
                didCopy ? "checkmark" : "doc.on.doc",
                tint: didCopy ? PocketIonAccentSlot.emerald.textColor : AntigravityTheme.inkReading,
                label: didCopy ? language.t("Copied", "已复制") : language.t("Copy", "复制"),
                identifier: copyIdentifier,
                action: onCopy
            )
        }
        .padding(.horizontal, PocketIonSpacing.s6)
        .frame(height: 52)
        .antigravityLiquidGlass(in: Capsule(), isInteractive: true)
        .padding(.trailing, PocketIonSpec.Distance.edge)
        .padding(.bottom, PocketIonSpacing.s8)
    }

    private func button(
        _ systemImage: String,
        tint: Color = AntigravityTheme.inkReading,
        label: String,
        identifier: String,
        action: @escaping () -> Void
    ) -> some View {
        PocketIonSheetNestedIconButton(
            systemImage: systemImage,
            diameter: PocketIonMetrics.GlassControl.iconButtonSize,
            iconSize: PocketIonMetrics.IconSize.badge,
            iconWeight: .medium,
            iconTint: tint,
            accessibilityLabel: label,
            accessibilityIdentifier: identifier,
            action: action
        )
    }
}

#if os(iOS)
/// A pull down with one finger. It gives way to everything that can still be scrolled or was zoomed in, and only then
/// scrolling waits for it.
private struct PocketIonPullDownGesture: UIGestureRecognizerRepresentable {
    let area: PocketIonSwipeToClose
    let barBottom: CGFloat
    let onPull: (CGFloat) -> Void
    let onEnd: (Bool) -> Void

    func makeCoordinator(converter: CoordinateSpaceConverter) -> Coordinator { Coordinator() }

    func makeUIGestureRecognizer(context: Context) -> UIPanGestureRecognizer {
        let pan = UIPanGestureRecognizer()
        pan.maximumNumberOfTouches = 1
        pan.delegate = context.coordinator
        update(context.coordinator)
        return pan
    }

    func updateUIGestureRecognizer(_ pan: UIPanGestureRecognizer, context: Context) {
        update(context.coordinator)
    }

    private func update(_ coordinator: Coordinator) {
        coordinator.area = area
        coordinator.barBottom = barBottom
    }

    func handleUIGestureRecognizerAction(_ pan: UIPanGestureRecognizer, context: Context) {
        let pulled = max(0, pan.translation(in: pan.view).y)
        switch pan.state {
        case .began, .changed:
            onPull(pulled)
        case .ended:
            onEnd(pulled > Self.farEnough || pan.velocity(in: pan.view).y > Self.fastEnough)
        case .cancelled, .failed:
            onEnd(false)
        default:
            break
        }
    }

    private static let farEnough: CGFloat = 110
    private static let fastEnough: CGFloat = 700

    @MainActor
    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        var area: PocketIonSwipeToClose = .everywhere
        var barBottom: CGFloat = 0

        func gestureRecognizerShouldBegin(_ recognizer: UIGestureRecognizer) -> Bool {
            guard area != .never, let pan = recognizer as? UIPanGestureRecognizer, let host = pan.view else { return false }
            let velocity = pan.velocity(in: host)
            guard velocity.y > 0, velocity.y > abs(velocity.x) * 1.4 else { return false }
            if pan.location(in: nil).y <= barBottom { return true }
            return area == .everywhere && isAtTop(under: pan.location(in: host), in: host)
        }

        /// Scrolling waits the moment it takes to see where the finger goes.
        func gestureRecognizer(
            _ recognizer: UIGestureRecognizer,
            shouldBeRequiredToFailBy other: UIGestureRecognizer
        ) -> Bool {
            guard area == .everywhere, let scroller = other.view as? UIScrollView else { return false }
            return other === scroller.panGestureRecognizer
        }

        private func isAtTop(under point: CGPoint, in host: UIView) -> Bool {
            var view = host.hitTest(point, with: nil)
            while let current = view {
                if let scroller = current as? UIScrollView {
                    let isZoomedIn = scroller.zoomScale > scroller.minimumZoomScale + 0.01
                    let isAtTop = scroller.contentOffset.y <= -scroller.adjustedContentInset.top + 1
                    guard !isZoomedIn, isAtTop else { return false }
                }
                if current === host { break }
                view = current.superview
            }
            return true
        }
    }
}

/// Leading-edge swipe right (or trailing-edge swipe left in RTL) to close standalone full-screen covers
/// that are not presented with iOS 18+ `.navigationTransition(.zoom)`.
private struct PocketIonEdgeSwipeCloseGesture: UIGestureRecognizerRepresentable {
    let isEnabled: Bool
    let isRTL: Bool
    let onSwipe: (CGFloat) -> Void
    let onEnd: (Bool) -> Void

    func makeCoordinator(converter: CoordinateSpaceConverter) -> Coordinator { Coordinator() }

    func makeUIGestureRecognizer(context: Context) -> UIScreenEdgePanGestureRecognizer {
        let pan = UIScreenEdgePanGestureRecognizer()
        pan.maximumNumberOfTouches = 1
        pan.delegate = context.coordinator
        update(pan, coordinator: context.coordinator)
        return pan
    }

    func updateUIGestureRecognizer(_ pan: UIScreenEdgePanGestureRecognizer, context: Context) {
        update(pan, coordinator: context.coordinator)
    }

    private func update(_ pan: UIScreenEdgePanGestureRecognizer, coordinator: Coordinator) {
        let expectedEdges: UIRectEdge = isRTL ? .right : .left
        if pan.edges != expectedEdges { pan.edges = expectedEdges }
        pan.isEnabled = isEnabled
        coordinator.isEnabled = isEnabled
        coordinator.isRTL = isRTL
    }

    func handleUIGestureRecognizerAction(_ pan: UIScreenEdgePanGestureRecognizer, context: Context) {
        let translationX = pan.translation(in: pan.view).x
        let velocityX = pan.velocity(in: pan.view).x
        let swiped = max(0, isRTL ? -translationX : translationX)
        let inwardVelocity = isRTL ? -velocityX : velocityX
        switch pan.state {
        case .began, .changed:
            onSwipe(swiped)
        case .ended:
            onEnd(swiped > Self.farEnough || inwardVelocity > Self.fastEnough)
        case .cancelled, .failed:
            onEnd(false)
        default:
            break
        }
    }

    private static let farEnough: CGFloat = 100
    private static let fastEnough: CGFloat = 650

    @MainActor
    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        var isEnabled: Bool = true
        var isRTL: Bool = false

        func gestureRecognizerShouldBegin(_ recognizer: UIGestureRecognizer) -> Bool {
            guard isEnabled,
                  let pan = recognizer as? UIScreenEdgePanGestureRecognizer,
                  let host = pan.view else { return false }
            let velocity = pan.velocity(in: host)
            let inward = isRTL ? -velocity.x : velocity.x
            guard inward > 0, inward >= abs(velocity.y) * 0.8 else { return false }
            return isAtLeadingEdgeOfPagingScroller(under: pan.location(in: host), in: host)
        }

        /// Wait briefly for the edge gesture so `WKWebView` and scrollable content do not hijack a
        /// leading-edge back swipe. Touches away from the physical edge fail immediately on began.
        func gestureRecognizer(
            _ recognizer: UIGestureRecognizer,
            shouldBeRequiredToFailBy other: UIGestureRecognizer
        ) -> Bool {
            guard isEnabled, let scroller = other.view as? UIScrollView else { return false }
            guard other === scroller.panGestureRecognizer else { return false }
            if scroller.isPagingEnabled, !isAtLeadingEdge(scroller) { return false }
            return true
        }

        private func isAtLeadingEdgeOfPagingScroller(under point: CGPoint, in host: UIView) -> Bool {
            var view = host.hitTest(point, with: nil)
            while let current = view {
                if let scroller = current as? UIScrollView, scroller.isPagingEnabled {
                    guard isAtLeadingEdge(scroller) else { return false }
                }
                if current === host { break }
                view = current.superview
            }
            return true
        }

        private func isAtLeadingEdge(_ scroller: UIScrollView) -> Bool {
            if isRTL {
                let maxX = max(
                    -scroller.adjustedContentInset.left,
                    scroller.contentSize.width - scroller.bounds.width + scroller.adjustedContentInset.right
                )
                return scroller.contentOffset.x >= maxX - 1
            }
            return scroller.contentOffset.x <= -scroller.adjustedContentInset.left + 1
        }
    }
}
#endif

private struct PocketIonHasSystemZoomDismissKey: EnvironmentKey {
    static let defaultValue: Bool = false
}

public extension EnvironmentValues {
    /// `true` when iOS 18+ `.navigationTransition(.zoom)` already provides system interactive edge-swipe
    /// dismissal, so `PocketIonFullScreenFrame` avoids installing a duplicate leading-edge gesture.
    var pocketIonHasSystemZoomDismiss: Bool {
        get { self[PocketIonHasSystemZoomDismissKey.self] }
        set { self[PocketIonHasSystemZoomDismissKey.self] = newValue }
    }
}

