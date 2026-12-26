import AntigravityData
import SwiftUI

/// Grey rows where a list will be, `PocketIonSpec.Limit.skeletonRows` of them. VoiceOver reads the whole block as one thing.
public struct PocketIonSkeletonListCard: View {
    @Environment(\.appLanguage) private var lang

    /// What is loading, for VoiceOver only: “artifacts”.
    public var label: String
    public var lines: Int
    public var hasLead: Bool
    /// false where the real rows lie on the sheet itself.
    public var isInBox: Bool
    public var minHeight: CGFloat?
    public var fixedHeight: CGFloat?
    public var cornerRadius: CGFloat
    public var identifier: String

    /// `minHeight` and `fixedHeight`: for rows that aren't a `PocketIonListRow`, see `PocketIonSkeletonRow`.
    public init(
        label: String,
        lines: Int,
        hasLead: Bool,
        isInBox: Bool = true,
        minHeight: CGFloat? = nil,
        fixedHeight: CGFloat? = nil,
        cornerRadius: CGFloat = PocketIonRadii.card,
        identifier: String = "loading-bars"
    ) {
        self.label = label
        self.lines = lines
        self.hasLead = hasLead
        self.isInBox = isInBox
        self.minHeight = minHeight
        self.fixedHeight = fixedHeight
        self.cornerRadius = cornerRadius
        self.identifier = identifier
    }

    public var body: some View {
        Group {
            if isInBox {
                PocketIonGroupedCard(cornerRadius: cornerRadius) { rows }
            } else {
                VStack(spacing: 0) { rows }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(PocketIonWords.loading(label, lang))
        .accessibilityAddTraits(.updatesFrequently)
        .accessibilityIdentifier(identifier)
    }

    private var rows: some View {
        ForEach(0..<PocketIonSpec.Limit.skeletonRows, id: \.self) { index in
            PocketIonSkeletonRow(
                index: index,
                lines: lines,
                hasLead: hasLead,
                minHeight: minHeight,
                fixedHeight: fixedHeight
            )
            if isInBox && index < PocketIonSpec.Limit.skeletonRows - 1 {
                PocketIonInsetDivider(
                    leadingInset: hasLead ? PocketIonSpacing.rowDividerInset : PocketIonSpec.Distance.inset
                )
            }
        }
    }
}

/// What a place shows while it waits, then what it waited for. `LoadingPhase` has the times, counted from the moment
/// `isLoading` turns true; nothing runs per frame.
///
/// - First nothing, then `placeholder` (grey bars for a list, a ring for one thing), then `says`, then `wayOut`.
/// - What showed once stays long enough not to flicker, and the content fades in after it.
/// - A wait that is over before anything showed ends without a fade.
public struct PocketIonLoadingContent<Placeholder: View, Content: View>: View {
    private struct Wait: Equatable {
        var isLoading: Bool
        /// Goes up when the way out starts the same work again: the wait is counted from the tap.
        var attempt: Int
    }

    private let isLoading: Bool
    private let atOnce: Bool
    private let says: String?
    private let wayOut: (title: String, action: () -> Void)?
    private let isShowing: Binding<Bool>?
    private let placeholder: Placeholder
    private let content: () -> Content

    /// nil: the content is there.
    @State private var phase: LoadingPhase?
    @State private var shownAt: Date?
    /// Something was here before this wait, so it stays while a wait may still be over in a moment.
    @State private var hasShownContent: Bool
    @State private var attempt = 0

    /// - Parameters:
    ///   - atOnce: in a sheet, whose way up takes the time in which nothing shows
    ///   - says: `PocketIonWords.connectingTo`; nil where the computer's name and state are on the page already
    ///   - wayOut: Retry or Cancel
    ///   - isShowing: true as long as the placeholder has the room, for a list beside this view that must wait with it
    public init(
        isLoading: Bool,
        atOnce: Bool = false,
        says: String? = nil,
        wayOut: (title: String, action: () -> Void)? = nil,
        isShowing: Binding<Bool>? = nil,
        @ViewBuilder placeholder: () -> Placeholder,
        @ViewBuilder content: @escaping () -> Content
    ) {
        self.isLoading = isLoading
        self.atOnce = atOnce
        self.says = says
        self.wayOut = wayOut
        self.isShowing = isShowing
        self.placeholder = placeholder()
        self.content = content
        let start = isLoading ? LoadingPhase.at(waited: 0, atOnce: atOnce) : nil
        self._phase = State(initialValue: start)
        self._shownAt = State(initialValue: start == .shows ? Date() : nil)
        self._hasShownContent = State(initialValue: !isLoading)
    }

    public var body: some View {
        ZStack(alignment: .top) {
            if let visiblePhase, !(visiblePhase == .nothing && hasShownContent) {
                waiting(visiblePhase)
                    .transition(.opacity)
            } else {
                content()
                    .transition(.opacity)
            }
        }
        .task(id: Wait(isLoading: isLoading, attempt: attempt)) {
            if isLoading {
                await followWait()
            } else {
                await finishWait()
            }
        }
    }

    /// `phase` follows `isLoading` one update later: until then the first phase stands in, never the old content.
    private var visiblePhase: LoadingPhase? {
        if isLoading { return phase ?? LoadingPhase.at(waited: 0, atOnce: atOnce) }
        return phase == .nothing ? nil : phase
    }

    private func waiting(_ phase: LoadingPhase) -> some View {
        VStack(spacing: PocketIonSpacing.s12) {
            if phase == .nothing {
                // It takes the room of what will show, so that nothing jumps.
                placeholder.hidden()
            } else {
                placeholder
            }
            if let says, phase == .says || phase == .wayOut {
                Text(says)
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity)
                    .accessibilityIdentifier("loading-says")
            }
            if let wayOut, phase == .wayOut {
                PocketIonCapsuleButton(
                    wayOut.title,
                    role: .secondary,
                    accessibilityIdentifier: "btn-loading-way-out"
                ) {
                    attempt += 1
                    wayOut.action()
                }
            }
        }
    }

    private func followWait() async {
        let clock = ContinuousClock()
        let start = clock.now
        // What still shows from the wait before stays, after a tap on the way out too: it doesn't go and come back.
        let showsAtOnce = atOnce || (phase ?? .nothing) != .nothing
        while !Task.isCancelled {
            let waited = start.duration(to: clock.now)
            let next = LoadingPhase.at(waited: waited / .seconds(1), atOnce: showsAtOnce)
            enter(next)
            guard let end = next.endsAt else { return }
            try? await clock.sleep(until: start.advanced(by: .seconds(end)))
        }
    }

    private func tell(_ shows: Bool) {
        if let isShowing, isShowing.wrappedValue != shows { isShowing.wrappedValue = shows }
    }

    private func enter(_ next: LoadingPhase) {
        tell(next != .nothing)
        guard phase != next else { return }
        if next == .nothing {
            shownAt = nil
        } else if shownAt == nil {
            shownAt = Date()
        }
        if next == .says, let says {
            AccessibilityNotification.Announcement(says).post()
        }
        guard phase != nil, next != .nothing else {
            phase = next
            return
        }
        withAnimation(.easeOut(duration: PocketIonSpec.Motion.Base.fade)) { phase = next }
    }

    private func finishWait() async {
        guard let phase, phase != .nothing else {
            tell(false)
            self.phase = nil
            shownAt = nil
            hasShownContent = true
            return
        }
        let rest = LoadingPhase.hold(shown: shownAt.map { Date().timeIntervalSince($0) })
        if rest > 0 {
            try? await Task.sleep(for: .seconds(rest))
            guard !Task.isCancelled else { return }
        }
        shownAt = nil
        hasShownContent = true
        withAnimation(.easeOut(duration: PocketIonSpec.Motion.Base.fade)) {
            tell(false)
            self.phase = nil
        }
    }
}
