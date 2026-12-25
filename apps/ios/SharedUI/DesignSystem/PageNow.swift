import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

public extension View {
    /// Gives the times on this page one clock. It runs only while the page is shown and the app is in front.
    /// A page inside another one uses the clock that is there. Pass `pageNow` where the page hands it on itself.
    func pageNow(_ pageNow: PageNow? = nil, isShown: Bool = true) -> some View {
        modifier(PageNowModifier(given: pageNow, isShown: isShown))
    }
}

private struct PageNowModifier: ViewModifier {
    let given: PageNow?
    let isShown: Bool
    @StateObject private var own = OwnPageNow()
    @Environment(PageNow.self) private var outer: PageNow?
    @State private var isOnScreen = false
    // Not `scenePhase`: a page in its own hosting controller, like the drawer, isn't told about it.
    @State private var isAppInFront = true

    private var usesOuter: Bool { given == nil && outer != nil }

    private var pageNow: PageNow { given ?? outer ?? own.pageNow }

    func body(content: Content) -> some View {
        content
            .environment(pageNow)
            .onAppear { isOnScreen = true }
            .onDisappear { isOnScreen = false }
            #if canImport(UIKit)
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in
                isAppInFront = true
            }
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.willResignActiveNotification)) { _ in
                isAppInFront = false
            }
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.significantTimeChangeNotification)) { _ in
                if !usesOuter { pageNow.clockChanged() }
            }
            #endif
            .onChange(of: isOnScreen && isShown && isAppInFront, initial: true) { _, runs in
                guard !usesOuter else { return }
                if runs { pageNow.start() } else { pageNow.stop() }
            }
    }
}

/// `@StateObject` makes this once for the page, not again each time the page is drawn.
@MainActor
private final class OwnPageNow: ObservableObject {
    lazy var pageNow = PageNow()
}

/// Draws its content again each minute. Put it around the words of a time only, so the rest of the row stays as it is.
public struct AtPageNow<Content: View>: View {
    @Environment(PageNow.self) private var pageNow: PageNow?
    private let content: (PageNow) -> Content

    public init(@ViewBuilder content: @escaping (PageNow) -> Content) {
        self.content = content
    }

    public var body: some View {
        content(pageNow ?? Self.standingStill())
    }

    /// A sheet doesn't get the clock of the page it opens from, so its times would stop without anyone noticing.
    private static func standingStill() -> PageNow {
        assertionFailure("This time never counts on. Put .pageNow() on the root of its page or sheet.")
        return PageNow()
    }
}

/// Words with a time in them: `v2 · 5m ago`. For VoiceOver the time is in full.
public struct TimedText: View {
    private let date: Date?
    private let language: AppLanguage
    private let words: (String?) -> String

    /// `words` gets how long ago `date` was, or nil when there is no time to show.
    public init(_ date: Date?, _ language: AppLanguage, words: @escaping (String?) -> String) {
        self.date = date
        self.language = language
        self.words = words
    }

    /// `parts` and then the time, with a dot between them.
    public init(_ parts: [String], _ date: Date?, _ language: AppLanguage) {
        self.init(date, language) { ago in
            (parts + [ago ?? ""]).filter { !$0.isEmpty }.joined(separator: " · ")
        }
    }

    /// Nothing to show, so the row around it needs no room for it.
    public var isEmpty: Bool {
        words(nil).isEmpty && !(date.map { PocketIonTime.isKnown($0) } ?? false)
    }

    public func string(at page: PageNow, _ style: PocketIonTime.Style = .line) -> String {
        words(page.ago(date, style, language))
    }

    /// The part of `string(at:)` that must not be cut.
    public func time(at page: PageNow) -> String? {
        page.ago(date, .line, language)
    }

    public var body: some View {
        if date == nil {
            line(words(nil), voice: words(nil), time: nil)
        } else {
            AtPageNow { page in
                line(string(at: page), voice: string(at: page, .voice), time: time(at: page))
            }
        }
    }

    @ViewBuilder
    private func line(_ text: String, voice: String, time: String?) -> some View {
        if !text.isEmpty {
            Text(text)
                .contentTransition(.identity)
                .keepsTime(time, in: text)
                .accessibilityLabel(voice)
        }
    }
}

public extension View {
    /// For a text with a time in it. Where it is too long the words are cut and the time stays, and with larger text
    /// it may take twice the lines.
    func keepsTime(_ time: String?, in text: String) -> some View {
        modifier(KeepsTimeModifier(
            hasTime: time.map { text.contains($0) } ?? false,
            endsWithTime: time.map { text.hasSuffix($0) } ?? false
        ))
    }
}

private struct KeepsTimeModifier: ViewModifier {
    let hasTime: Bool
    let endsWithTime: Bool
    @Environment(\.lineLimit) private var lineLimit
    @Environment(\.truncationMode) private var truncationMode
    @Environment(\.dynamicTypeSize) private var typeSize

    func body(content: Content) -> some View {
        content
            .truncationMode(endsWithTime ? .middle : truncationMode)
            .lineLimit(hasTime && typeSize > .large ? lineLimit.map { $0 * 2 } : lineLimit)
    }
}

public extension ContextCandidateItem {
    /// The project and how long ago, `ledger-svc · 2h ago`.
    func timedSubtitle(_ language: AppLanguage) -> TimedText {
        TimedText(updatedAt, language) { subtitleText(ago: $0) }
    }
}

/// Counts while something runs: `0:42`, read out as "42 seconds". Without a known start there is nothing to count.
public struct RunningClock: View {
    private let start: Date?
    private let language: AppLanguage

    public init(since start: Date?, language: AppLanguage) {
        self.start = start
        self.language = language
    }

    public var body: some View {
        if let start, PocketIonTime.isKnown(start) {
            TimelineView(.periodic(from: .now, by: 1)) { context in
                let seconds = Int((PageNow.standsAt ?? context.date).timeIntervalSince(start))
                Text(PocketIonTime.clock(seconds))
                    .monospacedDigit()
                    .contentTransition(.identity)
                    .accessibilityLabel(PocketIonTime.took(seconds, style: .voice, language))
            }
        }
    }
}

/// The time at the right of a row: `5m`, or `0:42` while it runs. Without a time it takes no room.
public struct RowTime: View {
    private enum Source {
        case ago(Date?)
        case running(since: Date?)
    }

    /// It keeps its width, so without a limit a large text would push the title out.
    private static let maxPointSize: CGFloat = 16

    private let id: String
    private let source: Source
    private let language: AppLanguage
    private let leading: CGFloat
    private var state: String?
    private var maxPointSize: CGFloat? = Self.maxPointSize

    public init(id: String, at date: Date?, language: AppLanguage, leading: CGFloat = 0) {
        self.init(id: id, source: .ago(date), language: language, leading: leading)
    }

    /// `state` is only for VoiceOver, before the time: "Not live, 5 minutes ago".
    public init(id: String, at date: Date?, language: AppLanguage, state: String?, maxPointSize: CGFloat?) {
        self.init(id: id, source: .ago(date), language: language, leading: 0)
        self.state = state
        self.maxPointSize = maxPointSize
    }

    public init(id: String, runningSince start: Date?, language: AppLanguage, leading: CGFloat = 0) {
        self.init(id: id, source: .running(since: start), language: language, leading: leading)
    }

    private init(id: String, source: Source, language: AppLanguage, leading: CGFloat) {
        self.id = id
        self.source = source
        self.language = language
        self.leading = leading
    }

    public var body: some View {
        switch source {
        case .ago(let date):
            AtPageNow { page in
                if let text = page.ago(date, .row, language) {
                    label {
                        Text(text)
                            .monospacedDigit()
                            .contentTransition(.identity)
                            .accessibilityLabel(
                                [state, page.ago(date, .voice, language) ?? text].compactMap { $0 }
                                    .joined(separator: language.t(", ", "，"))
                            )
                    }
                }
            }
        case .running(let start):
            if let start, PocketIonTime.isKnown(start) {
                label { RunningClock(since: start, language: language) }
            }
        }
    }

    private func label(@ViewBuilder _ text: () -> some View) -> some View {
        text()
            .pocketIonFont(.footnote, maxPointSize: maxPointSize)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .lineLimit(1)
            .fixedSize()
            .padding(.leading, leading)
            .layoutPriority(1)
            .accessibilityIdentifier("row-time-\(id)")
    }
}
